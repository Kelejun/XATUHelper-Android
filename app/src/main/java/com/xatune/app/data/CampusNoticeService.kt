package com.xatune.app.data

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.xatune.app.model.CampusNoticeDetail
import com.xatune.app.model.CampusNoticeItem
import com.xatune.app.model.CampusNoticeListPage
import com.xatune.app.model.CampusNoticeSource
import com.xatune.app.model.CampusNoticeSourceFailure
import com.xatune.app.model.StoredCampusNoticeDetail
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class CampusNoticeAccessRestrictedException : IOException("无权访问此页面")

class CampusNoticeService(
    private val context: Context,
    private val client: OkHttpClient = defaultClient()
) {
    private val gson = Gson()
    private val subscriptionsFile = File(context.filesDir, "campus-notice-subscriptions.json")
    private val itemsFile = File(context.filesDir, "campus-notice-items.json")
    private val readFile = File(context.filesDir, "campus-notice-read.json")
    private val detailsFile = File(context.filesDir, "campus-notice-details.json")

    private val _sources = MutableStateFlow<List<CampusNoticeSource>>(emptyList())
    val sources: StateFlow<List<CampusNoticeSource>> = _sources.asStateFlow()

    private val _subscribedSourceIDs = MutableStateFlow<Set<String>>(emptySet())
    val subscribedSourceIDs: StateFlow<Set<String>> = _subscribedSourceIDs.asStateFlow()

    private val _items = MutableStateFlow<List<CampusNoticeItem>>(emptyList())
    val items: StateFlow<List<CampusNoticeItem>> = _items.asStateFlow()

    private val _readIDs = MutableStateFlow<Set<String>>(emptySet())
    val readIDs: StateFlow<Set<String>> = _readIDs.asStateFlow()

    private val _failures = MutableStateFlow<List<CampusNoticeSourceFailure>>(emptyList())
    val failures: StateFlow<List<CampusNoticeSourceFailure>> = _failures.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private val _isLoadingMore = MutableStateFlow(false)
    val isLoadingMore: StateFlow<Boolean> = _isLoadingMore.asStateFlow()

    private val _needsSubscriptionOnboarding = MutableStateFlow(false)
    val needsSubscriptionOnboarding: StateFlow<Boolean> = _needsSubscriptionOnboarding.asStateFlow()

    private val _nextPageURLBySource = MutableStateFlow<Map<String, String>>(emptyMap())
    val nextPageURLBySource: StateFlow<Map<String, String>> = _nextPageURLBySource.asStateFlow()

    private val detailCache = ConcurrentHashMap<String, CampusNoticeDetail>()
    @Volatile
    private var lastRefreshedAtMillis: Long? = null

    init {
        _sources.value = loadBundledSources()
        if (subscriptionsFile.exists()) {
            val saved = loadJson<List<String>>(subscriptionsFile, object : TypeToken<List<String>>() {})
            _subscribedSourceIDs.value = saved?.toSet() ?: emptySet()
            _needsSubscriptionOnboarding.value = false
        } else {
            _subscribedSourceIDs.value = emptySet()
            _needsSubscriptionOnboarding.value = true
        }
        val cachedItems = loadJson<List<CampusNoticeItem>>(
            itemsFile,
            object : TypeToken<List<CampusNoticeItem>>() {}
        ).orEmpty()
        _items.value = sortItems(cachedItems)

        val cachedRead = loadJson<List<String>>(readFile, object : TypeToken<List<String>>() {}).orEmpty()
        _readIDs.value = cachedRead.toSet()

        val cachedDetails = loadJson<Map<String, StoredCampusNoticeDetail>>(
            detailsFile,
            object : TypeToken<Map<String, StoredCampusNoticeDetail>>() {}
        ).orEmpty()
        cachedDetails.forEach { (k, v) -> detailCache[k] = v.toDetail() }
    }

    val subscribedSources: List<CampusNoticeSource>
        get() {
            val subs = _subscribedSourceIDs.value
            return _sources.value.filter { it.id in subs }
        }

    fun isSubscribed(sourceID: String): Boolean = sourceID in _subscribedSourceIDs.value

    fun setSubscribed(sourceID: String, subscribed: Boolean) {
        val updated = _subscribedSourceIDs.value.toMutableSet()
        if (subscribed) updated.add(sourceID) else updated.remove(sourceID)
        _subscribedSourceIDs.value = updated
        saveJson(subscriptionsFile, updated.toList())
    }

    fun toggleSubscription(sourceID: String) {
        setSubscribed(sourceID, !isSubscribed(sourceID))
    }

    fun completeSubscriptionOnboarding() {
        if (!_needsSubscriptionOnboarding.value) return
        _needsSubscriptionOnboarding.value = false
        saveJson(subscriptionsFile, _subscribedSourceIDs.value.toList())
    }

    fun canLoadMore(sourceID: String? = null): Boolean {
        val nextMap = _nextPageURLBySource.value
        return if (sourceID != null) {
            nextMap[sourceID] != null
        } else {
            _subscribedSourceIDs.value.any { nextMap[it] != null }
        }
    }

    fun markRead(itemID: String) {
        val current = _readIDs.value
        if (itemID in current) return
        val updated = current + itemID
        _readIDs.value = updated
        saveJson(readFile, updated.toList())
    }

    fun isRead(itemID: String): Boolean = itemID in _readIDs.value

    suspend fun refreshIfNeeded() {
        val last = lastRefreshedAtMillis
        if (last != null && System.currentTimeMillis() - last < 180_000L && _items.value.isNotEmpty()) {
            return
        }
        refresh()
    }

    suspend fun refresh() {
        if (_isRefreshing.value) return
        val activeSources = subscribedSources
        if (activeSources.isEmpty()) {
            _items.value = emptyList()
            _failures.value = emptyList()
            return
        }

        _isRefreshing.value = true
        try {
            val semaphore = Semaphore(MAX_CONCURRENT_REQUESTS)
            val results = coroutineScope {
                activeSources.map { source ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            source to fetchListPage(source, source.listURL)
                        }
                    }
                }.awaitAll()
            }

            val fetchedItems = ArrayList<CampusNoticeItem>()
            val newFailures = ArrayList<CampusNoticeSourceFailure>()
            val updatedNextPages = _nextPageURLBySource.value.toMutableMap()

            for ((source, result) in results) {
                result.onSuccess { page ->
                    fetchedItems.addAll(page.items)
                    if (page.nextPageURL != null) {
                        updatedNextPages[source.id] = page.nextPageURL
                    } else {
                        updatedNextPages.remove(source.id)
                    }
                }.onFailure { err ->
                    newFailures.add(
                        CampusNoticeSourceFailure(
                            id = source.id,
                            sourceName = source.shortName,
                            message = friendlyErrorMessage(err)
                        )
                    )
                }
            }

            val failedIDs = newFailures.mapTo(HashSet()) { it.id }
            val succeededIDs = activeSources.mapTo(HashSet()) { it.id } - failedIDs
            val subs = _subscribedSourceIDs.value
            val retainedFromCache = _items.value.filter {
                it.sourceID in subs && it.sourceID !in succeededIDs
            }
            val merged = sortItems(deduplicate(fetchedItems + retainedFromCache))

            _nextPageURLBySource.value = updatedNextPages
            _items.value = merged
            _failures.value = newFailures.sortedBy { it.sourceName }
            lastRefreshedAtMillis = System.currentTimeMillis()
            withContext(Dispatchers.IO) { saveJson(itemsFile, merged) }
        } finally {
            _isRefreshing.value = false
        }
    }

    suspend fun loadMore(sourceID: String? = null) {
        if (_isRefreshing.value || _isLoadingMore.value) return
        val nextMap = _nextPageURLBySource.value
        val targets = subscribedSources.mapNotNull { source ->
            if (sourceID != null && source.id != sourceID) return@mapNotNull null
            val nextUrl = nextMap[source.id] ?: return@mapNotNull null
            source to nextUrl
        }
        if (targets.isEmpty()) return

        _isLoadingMore.value = true
        try {
            val semaphore = Semaphore(MAX_CONCURRENT_REQUESTS)
            val results = coroutineScope {
                targets.map { (source, nextUrl) ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            source to fetchListPage(source, nextUrl)
                        }
                    }
                }.awaitAll()
            }

            val olderItems = ArrayList<CampusNoticeItem>()
            val updatedNextPages = _nextPageURLBySource.value.toMutableMap()

            for ((source, result) in results) {
                result.onSuccess { page ->
                    olderItems.addAll(page.items)
                    if (page.nextPageURL != null) {
                        updatedNextPages[source.id] = page.nextPageURL
                    } else {
                        updatedNextPages.remove(source.id)
                    }
                }
            }

            _nextPageURLBySource.value = updatedNextPages
            if (olderItems.isNotEmpty()) {
                val merged = sortItems(deduplicate(_items.value + olderItems))
                _items.value = merged
                withContext(Dispatchers.IO) { saveJson(itemsFile, merged) }
            }
        } finally {
            _isLoadingMore.value = false
        }
    }

    suspend fun loadDetail(item: CampusNoticeItem, forceRefresh: Boolean = false): CampusNoticeDetail {
        if (!forceRefresh) {
            detailCache[item.id]?.let { return it }
        }
        val html = withContext(Dispatchers.IO) { fetchHTML(item.urlString) }
        val detail = CampusNoticeParser.parseDetail(
            html = html,
            pageURL = item.urlString,
            fallbackTitle = item.title,
            fallbackDate = item.publishedDate,
            sourceName = item.sourceName
        )
        if (detail.isAccessRestricted) {
            return detail
        }
        detailCache[item.id] = detail
        if (detailCache.size > 100) {
            val trimmed = detailCache.entries
                .sortedByDescending { it.value.fetchedAtMillis }
                .take(80)
                .associate { it.key to it.value }
            detailCache.clear()
            detailCache.putAll(trimmed)
        }
        val snapshot = detailCache.mapValues { StoredCampusNoticeDetail.from(it.value) }
        withContext(Dispatchers.IO) { saveJson(detailsFile, snapshot) }
        return detail
    }

    private fun fetchListPage(
        source: CampusNoticeSource,
        urlString: String
    ): Result<CampusNoticeListPage> = runCatching {
        val html = fetchHTML(urlString)
        val page = CampusNoticeParser.parseListPage(html = html, baseURL = urlString, source = source)
        if (page.items.isEmpty() && html.contains("无权访问此页面")) {
            throw CampusNoticeAccessRestrictedException()
        }
        page
    }

    private fun fetchHTML(urlString: String): String {
        val request = Request.Builder()
            .url(urlString)
            .header("User-Agent", MOBILE_USER_AGENT)
            .build()
        client.newCall(request).execute().use { response ->
            if (response.code !in 200..399) {
                throw IOException("HTTP ${response.code}")
            }
            val bytes = response.body?.bytes() ?: ByteArray(0)
            return decodeHtmlBytes(bytes)
        }
    }

    private fun loadBundledSources(): List<CampusNoticeSource> = runCatching {
        context.assets.open("campus-notice-sources.json").bufferedReader(Charsets.UTF_8).use { reader ->
            val type = object : TypeToken<List<CampusNoticeSource>>() {}.type
            gson.fromJson<List<CampusNoticeSource>>(reader, type).orEmpty()
        }
    }.getOrDefault(emptyList())

    private fun <T> loadJson(file: File, typeToken: TypeToken<T>): T? = runCatching {
        if (!file.exists()) return null
        file.readText(Charsets.UTF_8).let { gson.fromJson<T>(it, typeToken.type) }
    }.getOrNull()

    private fun saveJson(file: File, value: Any) {
        runCatching {
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(gson.toJson(value), Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(gson.toJson(value), Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    companion object {
        private const val MAX_CONCURRENT_REQUESTS = 5
        private const val MOBILE_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(12, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()

        internal fun decodeHtmlBytes(bytes: ByteArray): String {
            if (bytes.isEmpty()) return ""
            val utf8Strict = runCatching {
                Charsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString()
            }.getOrNull()
            if (utf8Strict != null) return utf8Strict

            val gb18030 = runCatching {
                Charset.forName("GB18030").decode(ByteBuffer.wrap(bytes)).toString()
            }.getOrNull()
            if (gb18030 != null) return gb18030

            return String(bytes, Charsets.UTF_8)
        }

        internal fun friendlyErrorMessage(error: Throwable): String = when (error) {
            is CampusNoticeAccessRestrictedException -> "需校园网或无权访问"
            is UnknownHostException -> "需校园网访问"
            is SocketTimeoutException, is InterruptedIOException -> "请求超时"
            is NoRouteToHostException, is ConnectException -> "无网络连接"
            else -> "加载失败"
        }

        internal fun deduplicate(items: List<CampusNoticeItem>): List<CampusNoticeItem> {
            val seen = HashSet<String>()
            return items.filter { seen.add(it.id) }
        }

        internal fun sortItems(items: List<CampusNoticeItem>): List<CampusNoticeItem> =
            items.sortedWith(
                compareByDescending<CampusNoticeItem> { it.publishedTimestamp }
                    .thenByDescending { it.sourcePriority }
                    .thenBy { it.originalOrder }
            )
    }
}

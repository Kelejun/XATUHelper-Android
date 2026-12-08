package com.xatune.app.data

import android.content.Context
import android.webkit.CookieManager
import com.xatune.app.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.jsoup.Jsoup
import java.util.concurrent.TimeUnit

class LibraryException(message: String) : Exception(message)

class LibraryService(
    context: Context,
    private val cookies: SchoolCookies,
    private val store: LocalStore,
    private val vault: SecretVault
) {
    private val prefs = context.getSharedPreferences("xatu_library_prefs", Context.MODE_PRIVATE)
    private val sessionMutex = Mutex()
    @Volatile
    private var hasVerifiedSession = false

    private val client: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(cookies)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(45, TimeUnit.SECONDS)
        .addNetworkInterceptor(CasHttps)
        .build()

    private val mutableUserInfo = MutableStateFlow<LibraryUserInfo?>(loadCachedUserInfo())
    val userInfo: StateFlow<LibraryUserInfo?> = mutableUserInfo.asStateFlow()

    private val mutableStats = MutableStateFlow<LibraryUserStats?>(null)
    val stats: StateFlow<LibraryUserStats?> = mutableStats.asStateFlow()

    private val mutableQuotaText = MutableStateFlow<String?>(null)
    val loanQuotaText: StateFlow<String?> = mutableQuotaText.asStateFlow()

    private fun loadCachedUserInfo(): LibraryUserInfo? {
        val raw = prefs.getString("user_info_json", null) ?: return null
        return runCatching { LibraryParser.parseUserInfo(JsonParser.parseString(raw).asJsonObject) }.getOrNull()
    }

    private fun saveCachedUserInfo(obj: JsonObject) {
        prefs.edit().putString("user_info_json", obj.toString()).apply()
        mutableUserInfo.value = LibraryParser.parseUserInfo(obj)
    }

    fun clearSession() {
        hasVerifiedSession = false
        mutableUserInfo.value = null
        mutableStats.value = null
        mutableQuotaText.value = null
        prefs.edit().remove("user_info_json").apply()
    }

    suspend fun ensureSession(forceRefresh: Boolean = false) = withContext(Dispatchers.IO) {
        sessionMutex.withLock {
            if (hasVerifiedSession && !forceRefresh) return@withLock
            val first = performCasTicketExchange()
            if (first.isAuthPage) {
                val secrets = vault.load()
                val isGraduate = store.campusIdentity() == CampusIdentity.GRADUATE
                val creds = if (isGraduate) secrets.casCredentials else secrets.credentials
                val account = creds?.account?.ifBlank { store.account() } ?: store.account()
                val password = creds?.password.orEmpty()
                if (account.isEmpty() || password.isEmpty()) {
                    throw LibraryException(if (isGraduate) "请先绑定统一身份认证" else "请先登录统一身份认证账号")
                }
                performCasLogin(account, password, first.html)
                val second = performCasTicketExchange()
                if (second.isAuthPage) {
                    throw LibraryException("图书馆会话已过期，请刷新重试")
                }
            }
            hasVerifiedSession = true
            runCatching { CookieManager.getInstance().flush() }
        }
    }

    private data class CasExchangeResult(val isAuthPage: Boolean, val html: String)

    private fun performCasTicketExchange(): CasExchangeResult {
        val req = Request.Builder()
            .url(LibraryConstants.CAS_ENTRY_URL)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android) AppleWebKit/537.36 Chrome/130.0 Mobile Safari/537.36")
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            val html = resp.body?.string().orEmpty()
            val finalUrl = resp.request.url
            val isAuth = finalUrl.host.contains("authserver.xatu.edu.cn") && finalUrl.encodedPath.contains("/login")
            return CasExchangeResult(isAuth, html)
        }
    }

    private fun performCasLogin(account: String, password: String, initialHtml: String) {
        val html = initialHtml.ifBlank {
            performCasTicketExchange().html
        }
        if (SchoolNetwork.captchaRequired(html)) {
            throw LibraryException("统一身份认证需要验证码，请先在网页版完成一次登录")
        }
        val document = Jsoup.parse(html)
        val doc = document.selectFirst("form:has(input[name=password])") ?: document
        val salt = doc.selectFirst("#pwdEncryptSalt")?.attr("value")
            ?: throw LibraryException("统一身份认证需要网页验证，请使用网页版登录")
        val execution = doc.selectFirst("#execution, input[name=execution]")?.attr("value")
            ?: throw LibraryException("统一身份认证页面结构异常，请使用网页版登录")

        val form = FormBody.Builder()
        doc.select("input[type=hidden][name]").forEach {
            val name = it.attr("name")
            if (name !in setOf("username", "password", "passwordText", "captcha", "_eventId", "cllt", "dllt", "execution", "rmShown")) {
                form.add(name, it.attr("value"))
            }
        }
        form.add("username", account)
        form.add("password", CasCrypto.encrypt(password, salt))
        form.add("passwordText", "")
        form.add("captcha", "")
        form.add("_eventId", "submit")
        form.add("cllt", "userNameLogin")
        form.add("dllt", "generalLogin")
        form.add("execution", execution)
        form.add("rmShown", "1")

        val postReq = Request.Builder()
            .url(LibraryConstants.CAS_ENTRY_URL)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android) AppleWebKit/537.36 Chrome/130.0 Mobile Safari/537.36")
            .post(form.build())
            .build()
        client.newCall(postReq).execute().use { resp ->
            val resultHtml = resp.body?.string().orEmpty()
            val finalHost = resp.request.url.host
            if (finalHost.contains("authserver.xatu.edu.cn")) {
                if (SchoolNetwork.captchaRequired(resultHtml)) {
                    throw LibraryException("统一身份认证需要验证码，请先在网页版完成一次登录")
                }
                val msg = Jsoup.parse(resultHtml).select("#msg, .auth_error, #errorMsg").text()
                throw LibraryException(msg.ifBlank { "统一身份认证登录未成功，请使用网页版登录" })
            }
        }
    }

    suspend fun fetchUserInfo(): LibraryUserInfo = withContext(Dispatchers.IO) {
        val obj = getJsonObject("/opac/users/info", requiresAuth = true)
        saveCachedUserInfo(obj)
        LibraryParser.parseUserInfo(obj)
    }

    suspend fun fetchUserStats(): LibraryUserStats = withContext(Dispatchers.IO) {
        val obj = getJsonObject("/opac/users/stats", requiresAuth = true)
        val parsed = LibraryParser.parseStats(obj)
        mutableStats.value = parsed
        parsed
    }

    suspend fun fetchLoanQuota(): String = withContext(Dispatchers.IO) {
        val raw = requestApi("GET", "/opac/users/loan_info", requiresAuth = true)
        val root = JsonParser.parseString(raw).asJsonObject
        val code = root.get("code")?.asInt ?: -1
        if (code != 0) {
            val msg = root.get("msg")?.takeIf { !it.isJsonNull }?.asString
            throw LibraryException(msg?.ifBlank { null } ?: "获取借阅额度失败")
        }
        val quota = root.get("data")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
        mutableQuotaText.value = quota
        quota
    }

    suspend fun fetchLoans(page: Int = 1, pageSize: Int = 20): LibraryLoanPage = withContext(Dispatchers.IO) {
        val query = mapOf("page" to page.toString(), "pageSize" to pageSize.toString())
        val loansObj = getJsonObject("/opac/users/loans", query = query, requiresAuth = true)
        val maxMap = runCatching {
            val maxObj = getJsonObject("/opac/users/loan_max_renew_times", query = query, requiresAuth = true)
            LibraryParser.parseMaxRenewMap(maxObj)
        }.getOrDefault(emptyMap())
        LibraryParser.parseLoanPage(loansObj, maxMap)
    }

    suspend fun renewBook(loanId: String): String = withContext(Dispatchers.IO) {
        val body = JsonObject().apply {
            addProperty("loanId", loanId)
            addProperty("source", 1)
        }
        val dataObj = postJsonObject("/opac/users/renew", body, requiresAuth = true)
        dataObj.get("dueDate")?.takeIf { !it.isJsonNull }?.asString.orEmpty().take(10)
    }

    suspend fun renewAllBooks(): LibraryRenewAllResult = withContext(Dispatchers.IO) {
        val body = JsonObject().apply {
            addProperty("source", 1)
            addProperty("type", 0)
        }
        val dataObj = postJsonObject("/opac/users/renew_all", body, requiresAuth = true)
        LibraryRenewAllResult(
            successCount = dataObj.get("successCount")?.asInt ?: 0,
            failureCount = dataObj.get("failureCount")?.asInt ?: 0
        )
    }

    suspend fun fetchLoanHistory(page: Int = 1, pageSize: Int = 20): LibraryHistoryPage = withContext(Dispatchers.IO) {
        val obj = getJsonObject(
            "/opac/users/loan_hists",
            query = mapOf("page" to page.toString(), "pageSize" to pageSize.toString()),
            requiresAuth = true
        )
        LibraryParser.parseHistoryPage(obj)
    }

    suspend fun searchBooks(
        keyword: String,
        field: LibrarySearchField = LibrarySearchField.ALL,
        page: Int = 1,
        pageSize: Int = 20
    ): LibrarySearchPage = withContext(Dispatchers.IO) {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) return@withContext LibrarySearchPage(0, emptyList())
        val payload = JsonObject().apply {
            val queryField = JsonObject().apply {
                addProperty("logic", 0)
                addProperty("field", field.code)
                add("values", JsonArray().apply { add(trimmed) })
                addProperty("operator", "*")
            }
            add("queryFieldList", JsonArray().apply { add(queryField) })
            add("filterFieldList", JsonArray())
            addProperty("page", page)
            addProperty("pageSize", pageSize)
            addProperty("sortField", "relevance")
            addProperty("sortType", "desc")
            addProperty("collapseField", "groupId")
            addProperty("indexName", "idx.opac")
        }
        val dataObj = postJsonObject("/opac/search/", payload, requiresAuth = false)
        LibraryParser.parseSearchPage(dataObj)
    }

    suspend fun fetchBookDetail(bibId: String): LibraryBookDetail = withContext(Dispatchers.IO) {
        val obj = getJsonObject(
            "/opac/bibs/$bibId/infos",
            query = mapOf("detail" to "true", "isMobile" to "1"),
            requiresAuth = false
        )
        LibraryParser.parseBookDetail(bibId, obj)
    }

    suspend fun fetchBookHoldings(bibId: String): List<LibraryHoldingItem> = withContext(Dispatchers.IO) {
        val obj = getJsonObject(
            "/opac/bibs/$bibId/holdings",
            query = mapOf("isMobile" to "1", "relateStat" to "1"),
            requiresAuth = false
        )
        LibraryParser.parseHoldings(obj)
    }

    private suspend fun getJsonObject(
        path: String,
        query: Map<String, String> = emptyMap(),
        requiresAuth: Boolean
    ): JsonObject {
        val raw = requestApi("GET", path, query = query, requiresAuth = requiresAuth)
        val root = JsonParser.parseString(raw).asJsonObject
        val code = root.get("code")?.asInt ?: -1
        if (code != 0) {
            val msg = root.get("msg")?.takeIf { !it.isJsonNull }?.asString
            throw LibraryException(msg?.ifBlank { null } ?: "请求失败")
        }
        return root.get("data")?.takeIf { it.isJsonObject }?.asJsonObject
            ?: throw LibraryException("图书馆返回的数据格式异常")
    }

    private suspend fun postJsonObject(
        path: String,
        body: JsonObject,
        requiresAuth: Boolean
    ): JsonObject {
        val raw = requestApi("POST", path, jsonBody = body.toString(), requiresAuth = requiresAuth)
        val root = JsonParser.parseString(raw).asJsonObject
        val code = root.get("code")?.asInt ?: -1
        if (code != 0) {
            val msg = root.get("msg")?.takeIf { !it.isJsonNull }?.asString
            throw LibraryException(msg?.ifBlank { null } ?: "操作失败")
        }
        return root.get("data")?.takeIf { it.isJsonObject }?.asJsonObject ?: JsonObject()
    }

    private suspend fun requestApi(
        method: String,
        path: String,
        query: Map<String, String> = emptyMap(),
        jsonBody: String? = null,
        requiresAuth: Boolean
    ): String {
        if (requiresAuth) {
            ensureSession()
        }
        val first = performHttp(method, path, query, jsonBody)
        if (isUnauthorized(first.status, first.body, first.finalHost)) {
            hasVerifiedSession = false
            ensureSession(forceRefresh = true)
            val retry = performHttp(method, path, query, jsonBody)
            if (isUnauthorized(retry.status, retry.body, retry.finalHost)) {
                throw LibraryException("图书馆会话已过期，请刷新重试")
            }
            if (retry.status !in 200..299) {
                throw LibraryException("服务暂不可用（HTTP ${retry.status}）")
            }
            return retry.body
        }
        if (first.status !in 200..299) {
            throw LibraryException("服务暂不可用（HTTP ${first.status}）")
        }
        return first.body
    }

    private fun isUnauthorized(status: Int, body: String, finalHost: String): Boolean {
        if (status == 401 || status == 403) return true
        if (finalHost.contains("authserver.xatu.edu.cn")) return true
        val trimmed = body.trimStart()
        return trimmed.startsWith("<!DOCTYPE", ignoreCase = true) || trimmed.startsWith("<html", ignoreCase = true)
    }

    private data class HttpResult(val status: Int, val body: String, val finalHost: String)

    private fun performHttp(
        method: String,
        path: String,
        query: Map<String, String>,
        jsonBody: String?
    ): HttpResult {
        val normalized = if (path.startsWith("/")) path else "/$path"
        val builder = (LibraryConstants.BASE_API_URL + normalized).toHttpUrl().newBuilder()
        query.forEach { (k, v) -> builder.addQueryParameter(k, v) }
        val reqBuilder = Request.Builder()
            .url(builder.build())
            .header("X-Hw-Lang", "chi")
            .header("X-Hw-explorer", "m")
            .header("Accept", "application/json")
        if (method == "POST") {
            val mediaType = "application/json; charset=utf-8".toMediaType()
            reqBuilder.post((jsonBody ?: "{}").toRequestBody(mediaType))
        } else {
            reqBuilder.get()
        }
        client.newCall(reqBuilder.build()).execute().use { resp ->
            val bodyStr = resp.body?.string().orEmpty()
            return HttpResult(resp.code, bodyStr, resp.request.url.host)
        }
    }
}

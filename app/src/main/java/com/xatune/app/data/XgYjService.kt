package com.xatune.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.WebStorage
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.xatune.app.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.net.URLEncoder
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class XgYjException(message: String) : Exception(message)

data class XgYjSessionSnapshot(
    val account: String? = null,
    val password: String? = null,
    val token: String? = null,
    val userInfoRawJson: String? = null
)

interface XgYjSessionStorage {
    fun load(): XgYjSessionSnapshot
    fun save(snapshot: XgYjSessionSnapshot)
    fun clear()
}

internal class EncryptedXgYjSessionStorage(context: Context) : XgYjSessionStorage {
    private val file = File(context.noBackupFilesDir, "xgyj_session.enc")
    private val gson = Gson()

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey("xatu.session.v1", null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(
                    "xatu.session.v1",
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build()
            )
        }.generateKey()
    }

    @Synchronized
    override fun load(): XgYjSessionSnapshot = runCatching {
        if (!file.exists()) return XgYjSessionSnapshot()
        val parts = file.readText().split(":", limit = 2)
        if (parts.size != 2) return XgYjSessionSnapshot()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)))
        val plain = String(cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)), Charsets.UTF_8)
        gson.fromJson(plain, XgYjSessionSnapshot::class.java) ?: XgYjSessionSnapshot()
    }.getOrDefault(XgYjSessionSnapshot())

    @Synchronized
    override fun save(snapshot: XgYjSessionSnapshot) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val plain = gson.toJson(snapshot).toByteArray(Charsets.UTF_8)
        val text = Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(cipher.doFinal(plain), Base64.NO_WRAP)
        val atomic = AtomicFile(file)
        val stream = atomic.startWrite()
        try {
            stream.write(text.toByteArray(Charsets.UTF_8))
            atomic.finishWrite(stream)
        } catch (e: Exception) {
            atomic.failWrite(stream)
            throw e
        }
    }

    @Synchronized
    override fun clear() {
        file.delete()
    }
}

data class XgYjAuthState(
    val account: String? = null,
    val token: String? = null,
    val userInfo: XgYjUserInfo? = null,
    val isConfigured: Boolean = false
)

class XgYjService(
    private val storage: XgYjSessionStorage,
    private val baseUrl: String = XgYjConstants.BASE_URL,
    private val client: OkHttpClient = defaultClient()
) {
    constructor(context: Context) : this(EncryptedXgYjSessionStorage(context.applicationContext))

    private val gson = Gson()
    private val reloginMutex = Mutex()

    @Volatile
    private var snapshot: XgYjSessionSnapshot = storage.load()

    private val mutableAuth = MutableStateFlow(buildAuthState(snapshot))
    val authState: StateFlow<XgYjAuthState> = mutableAuth.asStateFlow()

    private fun buildAuthState(s: XgYjSessionSnapshot): XgYjAuthState {
        val acc = s.account?.takeIf { it.isNotBlank() }
        val tok = s.token?.takeIf { it.isNotBlank() }
        val pwd = s.password?.takeIf { it.isNotEmpty() }
        val info = s.userInfoRawJson?.takeIf { it.isNotBlank() }?.let { raw ->
            parseJsonObject(raw)?.let { XgYjUserInfo.fromJson(it, raw) }
        }
        return XgYjAuthState(
            account = acc,
            token = tok,
            userInfo = info,
            isConfigured = acc != null && (pwd != null || tok != null)
        )
    }

    private fun updateSnapshot(transform: (XgYjSessionSnapshot) -> XgYjSessionSnapshot) {
        val updated = transform(snapshot)
        snapshot = updated
        storage.save(updated)
        mutableAuth.value = buildAuthState(updated)
    }

    fun localStorageSeed(): Map<String, String>? {
        val state = mutableAuth.value
        val tok = state.token?.takeIf { it.isNotEmpty() } ?: return null
        return state.userInfo?.localStorageSeed(tok) ?: mapOf(
            "Token" to tok,
            "schoolId" to XgYjConstants.SCHOOL_ID,
            "schoolName" to XgYjConstants.SCHOOL_NAME,
            "schoologo" to XgYjConstants.SCHOOL_LOGO,
            "appWebsiteNavTitle" to "第二课堂",
            "systemName" to ""
        )
    }

    fun clearSession(clearWebStorage: Boolean = true) {
        snapshot = XgYjSessionSnapshot()
        storage.clear()
        mutableAuth.value = XgYjAuthState()
        if (clearWebStorage) {
            clearXgYjWebData()
        }
    }

    suspend fun login(account: String, password: String): XgYjUserInfo = withContext(Dispatchers.IO) {
        val trimmed = account.trim()
        if (trimmed.isEmpty() || password.isEmpty()) {
            throw XgYjException("请先输入西工印迹账号和密码")
        }
        val newToken = authenticate(trimmed, password)
        updateSnapshot {
            it.copy(account = trimmed, password = password, token = newToken)
        }
        fetchUserInfo()
    }

    suspend fun fetchUserInfo(): XgYjUserInfo = withContext(Dispatchers.IO) {
        val root = requestDataObject("GET", "/student/user/my-info", null)
        val inner = root.get("data")?.takeIf { it.isJsonObject }?.asJsonObject
            ?: throw XgYjException("西工印迹返回的数据格式异常")
        val raw = gson.toJson(inner)
        val info = XgYjUserInfo.fromJson(inner, raw)
        updateSnapshot { it.copy(userInfoRawJson = raw) }
        info
    }

    suspend fun fetchAchievement(): XgYjAchievementSummary = withContext(Dispatchers.IO) {
        val dataObj = requireDataObject("GET", "/student/achievement/detail-app", null)
        XgYjAchievementSummary.fromJson(dataObj)
    }

    suspend fun fetchTranscript(page: Int = 1, pageSize: Int = 30): XgYjPageData<XgYjTranscriptItem> =
        withContext(Dispatchers.IO) {
            val dataObj = requireDataObject(
                "GET",
                "/student/user/transcript",
                mapOf("pageNum" to page, "pageSize" to pageSize, "scoreStatus" to 0)
            )
            parsePage(dataObj) { XgYjTranscriptItem.fromJson(it) }
        }

    suspend fun fetchActivities(
        search: String = "",
        page: Int = 1,
        pageSize: Int = 10
    ): XgYjPageData<XgYjActivityItem> = withContext(Dispatchers.IO) {
        val dataObj = requireDataObject(
            "GET",
            "/page/activity/list",
            mapOf(
                "search" to search,
                "pageNum" to page,
                "pageSize" to pageSize,
                "sortType" to 1,
                "activityTime" to "",
                "classifyId" to 0,
                "status" to "4,5,6,7",
                "level" to 0,
                "organizationName" to "",
                "fieldType" to "activity_iseErollment",
                "keyWord" to "switch"
            )
        )
        parsePage(dataObj) { XgYjActivityItem.fromJson(it) }
    }

    suspend fun fetchMyActivities(page: Int = 1, pageSize: Int = 20): XgYjPageData<XgYjActivityItem> =
        withContext(Dispatchers.IO) {
            val dataObj = requireDataObject(
                "GET",
                "/activity/my-list",
                mapOf(
                    "pageNum" to page,
                    "pageSize" to pageSize,
                    "applyStatus" to "",
                    "status" to "1,3,4,5,6,7,8,9,10,11,12",
                    "queryType" to ""
                )
            )
            parsePage(dataObj) { XgYjActivityItem.fromJson(it) }
        }

    suspend fun fetchWaitSign(page: Int = 1, pageSize: Int = 30): XgYjPageData<XgYjSignItem> =
        withContext(Dispatchers.IO) {
            val dataObj = requireDataObject(
                "GET",
                "/activity/my-sign-in-out-list",
                mapOf(
                    "pageNum" to page,
                    "pageSize" to pageSize,
                    "name" to ""
                )
            )
            parsePage(dataObj) { XgYjSignItem.fromJson(it) }
        }

    suspend fun fetchActivityDetail(id: String): XgYjActivityDetail = withContext(Dispatchers.IO) {
        val identity = runCatching {
            val obj = requireDataObject("GET", "/activity/member/identity", mapOf("activityId" to id))
            obj.flexInt("identity")
        }.getOrNull()
        val path = if (identity == 1) "/activity/detail/participant" else "/activity/detail/non-member"
        val detailObj = requireDataObject("GET", path, mapOf("id" to id))
        XgYjActivityDetail.fromJson(detailObj)
    }

    suspend fun enrollActivity(id: String) = withContext(Dispatchers.IO) {
        requestAction("POST", "/activity/enroll/person", mapOf("id" to id, "personMaterial" to emptyList<Any>()))
    }

    suspend fun cancelActivity(id: String, applyInfo: String = "") = withContext(Dispatchers.IO) {
        requestAction("POST", "/activity/enroll/cancel/person", mapOf("id" to id, "applyInfo" to applyInfo))
    }

    private fun <T> parsePage(obj: JsonObject, mapper: (JsonObject) -> T): XgYjPageData<T> {
        val array: JsonArray? = listOf("list", "records", "rows")
            .firstNotNullOfOrNull { key -> obj.get(key)?.takeIf { it.isJsonArray }?.asJsonArray }
        val items = buildList {
            array?.forEach { el ->
                if (el.isJsonObject) add(mapper(el.asJsonObject))
            }
        }
        val total = obj.flexInt("total") ?: items.size
        return XgYjPageData(list = items, total = total)
    }

    private suspend fun authenticate(account: String, password: String): String {
        val payload = mapOf(
            "schoolCode" to XgYjConstants.SCHOOL_ID,
            "code" to account,
            "password" to password,
            "openId" to ""
        )
        val raw = sendRaw("POST", "/token", payload, authToken = null)
        val root = parseJsonObject(raw) ?: throw XgYjException("西工印迹返回的数据格式异常")
        val code = root.flexInt("code") ?: -1
        val msg = root.flexString("msg")
        val token = root.get("data")?.takeIf { it.isJsonObject }?.asJsonObject?.flexString("access_token")
        if (code != 0 || token.isNullOrEmpty()) {
            throw XgYjException(msg?.takeIf { it.isNotBlank() } ?: "账号或密码错误")
        }
        return token
    }

    private suspend fun ensureLoggedIn(): String {
        snapshot.token?.takeIf { it.isNotEmpty() }?.let { return it }
        return refreshToken(failedToken = null)
    }

    private suspend fun refreshToken(failedToken: String?): String = reloginMutex.withLock {
        val current = snapshot.token?.takeIf { it.isNotEmpty() }
        if (current != null && current != failedToken) {
            return current
        }
        val acc = snapshot.account?.takeIf { it.isNotEmpty() }
            ?: throw XgYjException("请先登录西工印迹账号")
        val pwd = snapshot.password?.takeIf { it.isNotEmpty() }
            ?: throw XgYjException("请先登录西工印迹账号")
        val newToken = authenticate(acc, pwd)
        updateSnapshot { it.copy(token = newToken) }
        if (mutableAuth.value.userInfo == null) {
            runCatching {
                val rawResp = sendRaw("GET", "/student/user/my-info", null, newToken)
                val inner = parseJsonObject(rawResp)?.get("data")?.takeIf { it.isJsonObject }?.asJsonObject
                if (inner != null) {
                    updateSnapshot { it.copy(userInfoRawJson = gson.toJson(inner)) }
                }
            }
        }
        newToken
    }

    private suspend fun requireDataObject(method: String, path: String, params: Map<String, Any?>?): JsonObject {
        val root = requestDataObject(method, path, params)
        val code = root.flexInt("code") ?: -1
        if (code != 0) {
            val msg = root.flexString("msg")?.takeIf { it.isNotBlank() } ?: "请求失败（$code）"
            throw XgYjException(msg)
        }
        return root.get("data")?.takeIf { it.isJsonObject }?.asJsonObject
            ?: throw XgYjException("西工印迹返回的数据格式异常")
    }

    private suspend fun requestAction(method: String, path: String, params: Map<String, Any?>?) {
        val root = requestDataObject(method, path, params)
        val code = root.flexInt("code") ?: -1
        if (code != 0) {
            val msg = root.flexString("msg")?.takeIf { it.isNotBlank() } ?: "操作失败（$code）"
            throw XgYjException(msg)
        }
    }

    private suspend fun requestDataObject(method: String, path: String, params: Map<String, Any?>?): JsonObject {
        val currentToken = ensureLoggedIn()
        val firstRaw = sendRaw(method, path, params, currentToken)
        val firstObj = parseJsonObject(firstRaw) ?: throw XgYjException("西工印迹返回的数据格式异常")
        if (firstObj.flexInt("code") == 10001) {
            updateSnapshot { it.copy(token = null) }
            val refreshed = refreshToken(failedToken = currentToken)
            val retryRaw = sendRaw(method, path, params, refreshed)
            val retryObj = parseJsonObject(retryRaw) ?: throw XgYjException("西工印迹返回的数据格式异常")
            if (retryObj.flexInt("code") == 10001) {
                throw XgYjException("西工印迹登录已过期，请重新登录")
            }
            return retryObj
        }
        return firstObj
    }

    private fun sendRaw(
        method: String,
        path: String,
        params: Map<String, Any?>?,
        authToken: String?
    ): String {
        val normalizedPath = if (path.startsWith("/")) path else "/$path"
        val urlBuilder = (baseUrl.trimEnd('/') + normalizedPath).toHttpUrl().newBuilder()
        val encodedParams = params?.let { map ->
            val json = gson.toJson(map)
            jsEncodeURI(json).replace("+", "%2B")
        }
        if (method == "GET" && encodedParams != null) {
            urlBuilder.addQueryParameter("params", encodedParams)
        }

        val reqBuilder = Request.Builder()
            .url(urlBuilder.build())
            .header("Content-Type", "application/x-www-form-urlencoded")
            .header("Accept", "application/json, text/plain, */*")

        if (!authToken.isNullOrEmpty()) {
            reqBuilder.header("Authorization", authToken)
        }

        if (method == "POST") {
            val bodyString = if (encodedParams != null) {
                "params=${formPercentEncode(encodedParams)}"
            } else {
                ""
            }
            reqBuilder.post(bodyString.toRequestBody("application/x-www-form-urlencoded; charset=utf-8".toMediaType()))
        } else {
            reqBuilder.get()
        }

        client.newCall(reqBuilder.build()).execute().use { resp ->
            if (resp.code == 401) {
                return """{"code":10001,"msg":"unauthorized"}"""
            }
            if (!resp.isSuccessful) {
                throw XgYjException("服务暂不可用（HTTP ${resp.code}）")
            }
            return resp.body?.string() ?: throw XgYjException("西工印迹返回的数据格式异常")
        }
    }

    companion object {
        private val encodeUriUnescaped = buildSet {
            addAll('A'..'Z')
            addAll('a'..'z')
            addAll('0'..'9')
            addAll(listOf(';', ',', '/', '?', ':', '@', '&', '=', '+', '$', '-', '_', '.', '!', '~', '*', '\'', '(', ')', '#'))
        }

        internal fun jsEncodeURI(input: String): String {
            val sb = StringBuilder(input.length)
            val bytes = input.toByteArray(Charsets.UTF_8)
            var i = 0
            while (i < input.length) {
                val ch = input[i]
                if (ch.code < 128 && ch in encodeUriUnescaped) {
                    sb.append(ch)
                    i++
                } else {
                    val cp = input.codePointAt(i)
                    val charCount = Character.charCount(cp)
                    val utf8 = input.substring(i, i + charCount).toByteArray(Charsets.UTF_8)
                    for (b in utf8) {
                        sb.append('%')
                        sb.append(String.format("%02X", b.toInt() and 0xFF))
                    }
                    i += charCount
                }
            }
            return sb.toString()
        }

        internal fun formPercentEncode(input: String): String =
            URLEncoder.encode(input, "UTF-8").replace("+", "%20")

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .build()

        fun clearXgYjWebData() {
            runCatching {
                WebStorage.getInstance().deleteOrigin(XgYjConstants.WEB_ORIGIN)
            }
            runCatching {
                val cm = CookieManager.getInstance()
                val existing = cm.getCookie(XgYjConstants.WEB_ORIGIN)
                if (!existing.isNullOrBlank()) {
                    existing.split(";").forEach { pair ->
                        val name = pair.substringBefore('=').trim()
                        if (name.isNotEmpty()) {
                            cm.setCookie(XgYjConstants.WEB_ORIGIN, "$name=; Max-Age=0; Path=/")
                        }
                    }
                    cm.flush()
                }
            }
        }
    }
}

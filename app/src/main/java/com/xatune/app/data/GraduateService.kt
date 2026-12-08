package com.xatune.app.data

import com.xatune.app.model.*
import okhttp3.CookieJar
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.concurrent.TimeUnit

data class GraduateLoginSession(
    val hiddenFields: List<Pair<String, String>>,
    val captchaBytes: ByteArray
)

data class GraduateTimetableResult(
    val courses: List<Course>,
    val semesters: List<Semester>,
    val currentSemesterId: String
)

/** 西安工业大学研究生管理信息系统（http://yjsy.xatu.edu.cn/pyxx/）网络服务。 */
class GraduateService(
    private val cookies: CookieJar,
    base: String = DEFAULT_BASE,
    private val clearCookiesAction: () -> Unit = {}
) {
    private val baseUrl = base.trimEnd('/')
    private val loginUrl = "$baseUrl/login.aspx"
    private val defaultUrl = "$baseUrl/Default.aspx"
    private val captchaBaseUrl = "$baseUrl/PageTemplate/NsoftPage/yzm/createyzm.aspx"
    private val allowedHosts = setOfNotNull(
        baseUrl.toHttpUrlOrNull()?.host,
        "yjsy.xatu.edu.cn",
        "222.25.2.89"
    )

    @Volatile
    internal var sessionCheck: () -> Unit = {}

    private val client = OkHttpClient.Builder()
        .cookieJar(cookies)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(45, TimeUnit.SECONDS)
        .addNetworkInterceptor { chain ->
            val request = chain.request()
            if (request.url.host !in allowedHosts) {
                throw IOException("认证跳转到了未支持的地址，请稍后重试")
            }
            chain.proceed(
                request.newBuilder()
                    .header("User-Agent", USER_AGENT)
                    .build()
            )
        }
        .build()

    fun prepareLoginSession(): GraduateLoginSession {
        clearCookiesAction()
        val (pageBytes, charset, landedUrl) = getBytes(loginUrl, referer = null)
        val html = decodeHtml(pageBytes, charset)
        val landedPath = landedUrl.toHttpUrlOrNull()?.encodedPath?.lowercase()
        if (landedPath != null && !landedPath.contains("login.aspx") && !GraduateParser.isLoginPage(html, landedUrl)) {
            throw ParseFailure("研究生系统登录页返回异常")
        }
        val hidden = GraduateParser.extractHiddenInputs(html)
        if (hidden.isEmpty()) throw ParseFailure("无法读取研究生系统登录参数")

        val captchaUrl = "$captchaBaseUrl?id=${System.currentTimeMillis()}"
        val (captchaBytes, _, _) = getBytes(captchaUrl, referer = loginUrl)
        if (captchaBytes.isEmpty()) throw ParseFailure("无法获取验证码图片")
        return GraduateLoginSession(hiddenFields = hidden, captchaBytes = captchaBytes)
    }

    fun login(
        username: String,
        password: String,
        captcha: String,
        session: GraduateLoginSession
    ) {
        val cleanUser = username.trim()
        val cleanCaptcha = captcha.trim()
        if (cleanUser.isEmpty() || password.isEmpty()) {
            throw IllegalStateException("请输入学号和密码")
        }
        if (cleanCaptcha.isEmpty()) {
            throw IllegalStateException("请输入验证码")
        }

        val pairs = buildList {
            addAll(session.hiddenFields)
            add("ctl00\$txtusername" to cleanUser)
            add("ctl00\$txtpassword" to password)
            add("ctl00\$txtyzm" to cleanCaptcha)
            add("ctl00\$ImageButton1.x" to "10")
            add("ctl00\$ImageButton1.y" to "10")
        }
        val (bytes, charset, landedUrl) = postForm(loginUrl, pairs, referer = loginUrl)
        val html = decodeHtml(bytes, charset)
        val landedPath = landedUrl.toHttpUrlOrNull()?.encodedPath?.lowercase().orEmpty()
        val succeeded = landedPath.contains("default.aspx") ||
            (!GraduateParser.isLoginPage(html, landedUrl) &&
                ("topbanner.aspx" in html || "leftmenu.aspx" in html || "PageFrame" in html))
        if (!succeeded) {
            val reason = GraduateParser.extractLoginError(html) ?: "账号、密码或验证码错误"
            lastError = reason
            throw IllegalStateException(reason)
        }
    }

    fun fetchTimetable(studentId: String, semesterId: String? = null): GraduateTimetableResult {
        val url = baseUrl.toHttpUrl().newBuilder()
            .addPathSegments("pygl/kbcx_xs.aspx")
            .addQueryParameter("xh", studentId)
            .build()
            .toString()
        val (initialBytes, initialCharset, initialLandedUrl) = getBytes(url, referer = defaultUrl)
        val initialHtml = decodeHtml(initialBytes, initialCharset)
        lastTimetableRawLength = initialHtml.length

        if (GraduateParser.isLoginPage(initialHtml, initialLandedUrl)) {
            throw SessionExpired()
        }

        val form = GraduateParser.extractTimetableForm(initialHtml)
        val defaultSemesterId = form.selectedSemesterId
        var finalHtml = initialHtml

        val target = semesterId?.trim()?.takeIf { it.isNotEmpty() }
        if (target != null && target != defaultSemesterId && form.semesterFieldName != null) {
            val pairs = buildList {
                addAll(form.hiddenFields)
                add(form.semesterFieldName to target)
                form.queryButtonName?.let { btnName ->
                    add(btnName to (form.queryButtonValue ?: "查询"))
                }
            }
            val (postBytes, postCharset, postLandedUrl) = postForm(url, pairs, referer = url)
            val postHtml = decodeHtml(postBytes, postCharset)
            lastTimetableRawLength = postHtml.length
            if (GraduateParser.isLoginPage(postHtml, postLandedUrl)) {
                throw SessionExpired()
            }
            finalHtml = postHtml
        }

        val courses = GraduateParser.parseTimetable(finalHtml)
        val resolvedSemesters = form.semesters.ifEmpty {
            listOf(Semester(id = defaultSemesterId.ifEmpty { "current" }, name = "当前学期"))
        }
        val resolvedCurrentId = defaultSemesterId.ifEmpty { resolvedSemesters.firstOrNull()?.id.orEmpty() }
        return GraduateTimetableResult(
            courses = courses,
            semesters = resolvedSemesters,
            currentSemesterId = resolvedCurrentId
        )
    }

    fun fetchGrades(studentId: String): GradePage {
        val url = baseUrl.toHttpUrl().newBuilder()
            .addPathSegments("grgl/xskccjcx.aspx")
            .addQueryParameter("xh", studentId)
            .build()
            .toString()
        val (bytes, charset, landedUrl) = getBytes(url, referer = defaultUrl)
        val html = decodeHtml(bytes, charset)
        lastGradeRawLength = html.length

        if (GraduateParser.isLoginPage(html, landedUrl)) {
            throw SessionExpired()
        }

        return GraduateParser.parseGrades(html)
    }

    private fun getBytes(url: String, referer: String?): Triple<ByteArray, Charset?, String> {
        val builder = Request.Builder().url(url)
        if (!referer.isNullOrEmpty()) builder.header("Referer", referer)
        return execute(builder.build())
    }

    private fun postForm(url: String, pairs: List<Pair<String, String>>, referer: String): Triple<ByteArray, Charset?, String> {
        val body = encodeForm(pairs).toRequestBody(FORM_MEDIA_TYPE)
        val request = Request.Builder()
            .url(url)
            .post(body)
            .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            .header("Referer", referer)
            .build()
        return execute(request)
    }

    private fun execute(request: Request): Triple<ByteArray, Charset?, String> {
        sessionCheck()
        val response = try {
            client.newCall(request).execute()
        } catch (e: IOException) {
            lastError = e.message ?: "网络请求失败"
            throw e
        }
        return response.use { res ->
            sessionCheck()
            if (!res.isSuccessful) {
                val msg = "研究生系统返回 HTTP ${res.code}，请稍后重试"
                lastError = msg
                throw IOException(msg)
            }
            val bytes = res.body?.bytes() ?: throw ParseFailure("研究生系统没有返回内容")
            val charset = res.body?.contentType()?.charset()
            sessionCheck()
            Triple(bytes, charset, res.request.url.toString())
        }
    }

    companion object {
        const val DEFAULT_BASE = "http://yjsy.xatu.edu.cn/pyxx"
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android) AppleWebKit/537.36 Chrome/130.0 Mobile Safari/537.36 XATUHelper/0.1"
        private val FORM_MEDIA_TYPE = "application/x-www-form-urlencoded; charset=UTF-8".toMediaType()
        private val GB18030: Charset = Charset.forName("GB18030")

        @Volatile
        var lastError: String = ""

        @Volatile
        var lastTimetableRawLength: Int = 0

        @Volatile
        var lastGradeRawLength: Int = 0

        internal fun decodeHtml(bytes: ByteArray, explicitCharset: Charset? = null): String {
            if (explicitCharset != null) {
                return String(bytes, explicitCharset)
            }
            val strictUtf8 = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            return runCatching {
                strictUtf8.decode(ByteBuffer.wrap(bytes)).toString()
            }.getOrElse {
                String(bytes, GB18030)
            }
        }

        internal fun encodeForm(pairs: List<Pair<String, String>>): String =
            pairs.joinToString("&") { (key, value) ->
                "${percentEncode(key)}=${percentEncode(value)}"
            }

        private fun percentEncode(raw: String): String {
            val bytes = raw.toByteArray(Charsets.UTF_8)
            val sb = StringBuilder(bytes.size)
            for (b in bytes) {
                val code = b.toInt() and 0xFF
                val isUnreserved = (code in 'A'.code..'Z'.code) ||
                    (code in 'a'.code..'z'.code) ||
                    (code in '0'.code..'9'.code) ||
                    code == '-'.code || code == '.'.code || code == '_'.code || code == '~'.code
                if (isUnreserved) {
                    sb.append(code.toChar())
                } else {
                    sb.append('%')
                    sb.append(HEX[code ushr 4])
                    sb.append(HEX[code and 0x0F])
                }
            }
            return sb.toString()
        }

        private val HEX = charArrayOf('0', '1', '2', '3', '4', '5', '6', '7', '8', '9', 'A', 'B', 'C', 'D', 'E', 'F')
    }
}

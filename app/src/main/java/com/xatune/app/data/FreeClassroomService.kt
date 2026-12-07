package com.xatune.app.data

import com.xatune.app.model.FreeClassroomOptions
import com.xatune.app.model.FreeClassroomParser
import com.xatune.app.model.FreeClassroomQuery
import com.xatune.app.model.FreeClassroomQueryMode
import com.xatune.app.model.FreeClassroomSearchResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class FreeClassroomService(
    private val cookies: CookieJar,
    base: String = SchoolUrls.eams,
    private val loginUrl: String = SchoolUrls.login,
    private val warmupRetryDelayMs: Long = 350L,
    private val rateLimitRetryDelayMs: Long = 800L
) {
    private val baseUrl = base.trimEnd('/') + "/"
    private val allowedHosts = setOf(loginUrl.toHttpUrl().host, baseUrl.toHttpUrl().host)

    private val client: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(cookies)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(45, TimeUnit.SECONDS)
        .addNetworkInterceptor(CasHttps)
        .addNetworkInterceptor { chain ->
            val request = chain.request()
            if (request.url.host !in allowedHosts) {
                throw IOException("认证跳转到了未支持的地址，请使用网页登录")
            }
            chain.proceed(
                request.newBuilder()
                    .header("User-Agent", USER_AGENT)
                    .build()
            )
        }
        .build()

    suspend fun fetchOptions(semesterId: String = ""): FreeClassroomOptions {
        ensureSemesterCookie(semesterId)
        val html = fetchFreeActionPage(allowWarmRetry = true)
        return FreeClassroomParser.parseOptions(html)
    }

    suspend fun search(
        query: FreeClassroomQuery,
        semesterId: String = ""
    ): FreeClassroomSearchResult {
        ensureSemesterCookie(semesterId)

        val dateString = query.formattedDate()
        val (timeBegin, timeEnd) = when (query.mode) {
            FreeClassroomQueryMode.PERIOD -> {
                query.clampedStartPeriod.toString() to query.clampedEndPeriod.toString()
            }
            FreeClassroomQueryMode.TIME -> {
                query.startTime to query.endTime
            }
        }

        val formPairs = buildList {
            if (query.typeId.isNotEmpty()) add("classroom.type.id" to query.typeId)
            add("classroom.campus.id" to query.campusId)
            if (query.buildingId.isNotEmpty()) add("classroom.building.id" to query.buildingId)
            query.minSeats?.let { add("seats" to it.toString()) }
            val trimmedKeyword = query.keyword.trim()
            if (trimmedKeyword.isNotEmpty()) add("classroom.name" to trimmedKeyword)
            add("cycleTime.cycleCount" to "1")
            add("cycleTime.cycleType" to "1")
            add("cycleTime.dateBegin" to dateString)
            add("cycleTime.dateEnd" to dateString)
            add("roomApplyTimeType" to query.mode.wire)
            add("timeBegin" to timeBegin)
            add("timeEnd" to timeEnd)
            add("pageNo" to maxOf(1, query.pageNo).toString())
            add("pageSize" to maxOf(1, query.pageSize).toString())
            if (query.orderBy.isNotEmpty()) add("orderBy" to query.orderBy)
        }

        val body = encodeFormBody(formPairs).toRequestBody(FORM_MEDIA_TYPE)
        val request = Request.Builder()
            .url(baseUrl + "classroom/apply/free!search.action")
            .post(body)
            .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Referer", baseUrl + "classroom/apply/free.action")
            .build()

        var (html, statusCode) = performRequest(request)

        if (statusCode == 500) {
            warmCourseTableSession()
            try {
                fetchFreeActionPage(allowWarmRetry = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SessionExpired) {
                throw e
            } catch (_: Exception) {
            }
            if (warmupRetryDelayMs > 0L) delay(warmupRetryDelayMs)
            val retried = performRequest(request)
            html = retried.first
            statusCode = retried.second
        }

        if (statusCode == 200 && RATE_LIMIT_TEXT in html) {
            if (rateLimitRetryDelayMs > 0L) delay(rateLimitRetryDelayMs)
            val retried = performRequest(request)
            html = retried.first
            statusCode = retried.second
        }

        if (statusCode !in 200..299) {
            throw IOException("学校服务返回 HTTP $statusCode，请稍后重试")
        }
        if (RATE_LIMIT_TEXT in html) {
            throw IOException("请求过于频繁，请稍后再试")
        }

        return FreeClassroomParser.parseSearchResult(html)
    }

    private fun fetchFreeActionPage(allowWarmRetry: Boolean): String {
        val request = Request.Builder()
            .url(baseUrl + "classroom/apply/free.action")
            .get()
            .build()
        var (html, statusCode) = performRequest(request)
        if (statusCode == 500 && allowWarmRetry) {
            warmCourseTableSession()
            val retried = performRequest(request)
            html = retried.first
            statusCode = retried.second
        }
        if (statusCode !in 200..299) {
            throw IOException("学校服务返回 HTTP $statusCode，请稍后重试")
        }
        return html
    }

    private fun warmCourseTableSession() {
        val request = Request.Builder()
            .url(baseUrl + "courseTableForStd.action")
            .get()
            .build()
        performRequest(request)
    }

    private fun ensureSemesterCookie(semesterId: String) {
        val trimmed = semesterId.trim()
        if (trimmed.isEmpty()) return
        val eamsUrl = baseUrl.toHttpUrl()
        val existing = cookies.loadForRequest(eamsUrl)
        if (existing.any { it.name == "semester.id" && it.value.isNotBlank() }) return
        val cookie = Cookie.Builder()
            .name("semester.id")
            .value(trimmed)
            .hostOnlyDomain(eamsUrl.host)
            .path("/eams")
            .build()
        cookies.saveFromResponse(eamsUrl, listOf(cookie))
    }

    private fun performRequest(request: Request): Pair<String, Int> {
        val response = try {
            client.newCall(request).execute()
        } catch (_: java.net.ProtocolException) {
            throw SessionExpired()
        }
        response.use { res ->
            val html = res.body?.string().orEmpty()
            val finalUrl = res.request.url
            if (finalUrl.host.contains("authserver", ignoreCase = true) ||
                finalUrl.host != baseUrl.toHttpUrl().host ||
                EamsParser.isLogin(html) ||
                html.contains("id=\"pwdEncryptSalt\"") ||
                html.contains("loginExt.action") ||
                html.contains("name=\"password\"")
            ) {
                throw SessionExpired()
            }
            return html to res.code
        }
    }

    companion object {
        private const val RATE_LIMIT_TEXT = "请不要过快点击"
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android) AppleWebKit/537.36 Chrome/130.0 Mobile Safari/537.36 XATUHelper/0.1"
        private val FORM_MEDIA_TYPE = "application/x-www-form-urlencoded; charset=UTF-8".toMediaType()

        internal fun encodeFormBody(pairs: List<Pair<String, String>>): String =
            pairs.joinToString("&") { (key, value) ->
                "${URLEncoder.encode(key, "UTF-8")}=${URLEncoder.encode(value, "UTF-8")}"
            }
    }
}

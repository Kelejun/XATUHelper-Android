package com.xatune.app

import com.xatune.app.data.GraduateService
import com.xatune.app.data.SessionExpired
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import java.net.URLDecoder
import java.nio.charset.Charset

class GraduateServiceTest {
    private class InMemoryCookieJar : CookieJar {
        val stored = mutableListOf<Cookie>()

        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            cookies.forEach { incoming ->
                stored.removeAll {
                    it.name == incoming.name && it.domain == incoming.domain && it.path == incoming.path
                }
                stored.add(incoming)
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> =
            stored.filter { it.matches(url) }
    }

    @Test
    fun loginSessionPreparesCookiesPercentEncodesViewStateAndHandlesErrors() {
        val server = MockWebServer()
        server.start()
        try {
            val jar = InMemoryCookieJar()
            var clearedCount = 0
            val service = GraduateService(
                cookies = jar,
                base = server.url("/pyxx").toString().trimEnd('/'),
                clearCookiesAction = {
                    clearedCount++
                    jar.stored.clear()
                }
            )

            val loginPageHtml = """
                <form method="post" action="login.aspx">
                    <input type="hidden" name="__VIEWSTATE" value="/wEP+abc/def=" />
                    <input type="hidden" name="__EVENTVALIDATION" value="EV+123=" />
                    <input name="ctl00${'$'}txtusername" type="text" />
                </form>
            """.trimIndent()
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .addHeader("Set-Cookie", "ASP.NET_SessionId=sess123; path=/")
                    .setBody(loginPageHtml)
            )
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("PNG_BYTES")
            )

            val session = service.prepareLoginSession()
            assertEquals(1, clearedCount)
            assertEquals("PNG_BYTES", String(session.captchaBytes))

            val getLoginReq = server.takeRequest()
            assertEquals("/pyxx/login.aspx", getLoginReq.path)
            val getCaptchaReq = server.takeRequest()
            assertTrue(getCaptchaReq.path!!.startsWith("/pyxx/PageTemplate/NsoftPage/yzm/createyzm.aspx?id="))
            assertTrue(getCaptchaReq.getHeader("Referer")!!.endsWith("/pyxx/login.aspx"))
            assertTrue(getCaptchaReq.getHeader("Cookie")?.contains("ASP.NET_SessionId=sess123") == true)

            // 1) Alert error on wrong captcha
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("<input name=\"ctl00\$txtusername\" /><script>alert('验证码输入有误！');</script>")
            )
            val error = runCatching {
                service.login("2612310392T", "pass+123", "abcd", session)
            }.exceptionOrNull()
            assertNotNull(error)
            assertTrue(error!!.message!!.contains("验证码输入有误"))

            val failedPost = server.takeRequest()
            val body = failedPost.body.readUtf8()
            assertTrue(body.contains("__VIEWSTATE=%2FwEP%2Babc%2Fdef%3D"))
            assertTrue(body.contains("ctl00%24txtusername=2612310392T"))
            assertTrue(body.contains("ctl00%24ImageButton1.x=10"))

            // 2) Successful redirect to Default.aspx
            server.enqueue(
                MockResponse()
                    .setResponseCode(302)
                    .addHeader("Location", "/pyxx/Default.aspx")
            )
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("<html><frameset><frame src=\"topbanner.aspx\" /></frameset></html>")
            )
            service.login("2612310392T", "pass+123", "1234", session)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun timetableRequiresRefererSupportsSemesterSwitchGb18030AndSessionExpired() {
        val server = MockWebServer()
        server.start()
        try {
            val jar = InMemoryCookieJar()
            val service = GraduateService(
                cookies = jar,
                base = server.url("/pyxx").toString().trimEnd('/')
            )

            val initialHtml = """
                <form method="post" action="kbcx_xs.aspx?xh=2612310392T">
                <input type="hidden" name="__VIEWSTATE" value="VS1" />
                <select name="ctl00${'$'}MainContent${'$'}ddlXQ">
                    <option value="2026-2027-1" selected="selected">2026-2027秋学期</option>
                    <option value="2026-2027-2">2026-2027春学期</option>
                </select>
                <input type="submit" name="ctl00${'$'}MainContent${'$'}btnCX" value="查询" />
                <table>
                    <tr><th>星期一</th></tr>
                    <tr><td>课程:数值分析<br/>(教1-202)<br/>1-8周:连续周 星期一 1-2节<br/>主讲教师:王教授</td></tr>
                </table>
                </form>
            """.trimIndent()
            val switchedHtml = initialHtml.replace("数值分析", "矩阵论")

            // Enqueue GB18030 bytes without charset header to verify fallback decoder
            val gb18030 = Charset.forName("GB18030")
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody(okio.Buffer().write(initialHtml.toByteArray(gb18030)))
            )
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody(switchedHtml)
            )

            val switched = service.fetchTimetable("2612310392T", semesterId = "2026-2027-2")
            assertEquals("2026-2027-1", switched.currentSemesterId)
            assertEquals(2, switched.semesters.size)
            assertEquals("矩阵论", switched.courses.first().name)

            val firstGet = server.takeRequest()
            assertEquals("/pyxx/pygl/kbcx_xs.aspx?xh=2612310392T", firstGet.path)
            assertTrue(firstGet.getHeader("Referer")!!.endsWith("/pyxx/Default.aspx"))

            val secondPost = server.takeRequest()
            val decodedPostBody = URLDecoder.decode(secondPost.body.readUtf8(), "UTF-8")
            assertTrue(decodedPostBody.contains("ctl00\$MainContent\$ddlXQ=2026-2027-2"))
            assertTrue(decodedPostBody.contains("ctl00\$MainContent\$btnCX=查询"))

            // Redirected back to login.aspx -> SessionExpired
            server.enqueue(
                MockResponse()
                    .setResponseCode(302)
                    .addHeader("Location", "/pyxx/login.aspx")
            )
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("<input name=\"ctl00\$txtusername\" />")
            )
            val expired = runCatching {
                service.fetchGrades("2612310392T")
            }.exceptionOrNull()
            assertTrue(expired is SessionExpired)
        } finally {
            server.shutdown()
        }
    }
}

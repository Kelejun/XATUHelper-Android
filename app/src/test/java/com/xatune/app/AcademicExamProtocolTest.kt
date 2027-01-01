package com.xatune.app

import com.xatune.app.data.AcademicParser
import com.xatune.app.data.SchoolNetwork
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AcademicExamProtocolTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private class MemoryCookieJar : CookieJar {
        val saved = mutableListOf<Cookie>()
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            cookies.forEach { cookie ->
                saved.removeAll { it.name == cookie.name && it.domain == cookie.domain && it.path == cookie.path }
                saved.add(cookie)
            }
        }
        override fun loadForRequest(url: HttpUrl): List<Cookie> =
            saved.filter { url.encodedPath.startsWith(it.path) }
    }

    private fun network(jar: CookieJar) = SchoolNetwork(
        cookies = jar,
        base = server.url("/eams/").toString(),
        loginUrl = server.url("/authserver/login").toString(),
        minPathIntervalMs = 0L,
        rateLimitBackoffMs = listOf(10L, 10L)
    )

    @Test
    fun examsParser_handlesNineColumnXatuTable() {
        val html = """
            <table>
              <thead>
                <tr>
                  <th>课程序号</th><th>课程名称</th><th>考试类别</th><th>考试日期</th>
                  <th>考试安排</th><th>考试地点</th><th>考场座位号</th><th>考试情况</th><th>其它说明</th>
                </tr>
              </thead>
              <tbody>
                <tr>
                  <td>CS101.01</td><td>数据结构</td><td>期末考试</td><td>2027-01-12</td>
                  <td>09:00~11:00</td><td><a href="#">教3-204</a></td><td>15</td><td>缓考</td><td>请带学生证</td>
                </tr>
              </tbody>
            </table>
        """.trimIndent()

        val exams = AcademicParser.exams(html)
        assertEquals(1, exams.size)
        val exam = exams.single()
        assertEquals("CS101.01", exam.code)
        assertEquals("数据结构", exam.course)
        assertEquals("期末考试", exam.name)
        assertEquals("2027-01-12 09:00~11:00", exam.time)
        assertEquals("教3-204", exam.room)
        assertEquals("15", exam.seat)
        assertEquals("缓考 · 请带学生证", exam.note)
    }

    @Test
    fun examsResult_warmsOn500SkipsPlaceholderZeroAndCapturesTemplate500() {
        val jar = MemoryCookieJar()
        val shellHtml = """
            <form id="semesterForm">
              <select name="examBatch.id">
                <option value="0" selected>...</option>
                <option value="1502">期末考查课</option>
                <option value="1503">期末考试课</option>
              </select>
            </form>
        """.trimIndent()
        val examTableHtml = """
            <table>
              <thead>
                <tr>
                  <th>课程序号</th><th>课程名称</th><th>考试类别</th><th>考试日期</th>
                  <th>考试安排</th><th>考试地点</th><th>考场座位号</th><th>考试情况</th><th>其它说明</th>
                </tr>
              </thead>
              <tbody>
                <tr>
                  <td>MA102</td><td>高等数学</td><td>期末</td><td>2027-01-15</td>
                  <td>14:00~16:00</td><td>教2-101</td><td>08</td><td>正常</td><td></td>
                </tr>
              </tbody>
            </table>
        """.trimIndent()

        // 1. stdExamTable.action -> 500
        server.enqueue(MockResponse().setResponseCode(500).setBody("server error"))
        // 2. warm courseTableForStd.action -> 200
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>ok</html>"))
        // 3. retry stdExamTable.action -> 200
        server.enqueue(MockResponse().setResponseCode(200).setBody(shellHtml))
        // 4. batch 1502 -> FreeMarker template 500
        server.enqueue(MockResponse().setResponseCode(500).setBody("freemarker.core.InvalidReferenceException examActivity.startAt examTable.ftl"))
        // 5. batch 1503 -> rate limited once, then 200
        server.enqueue(MockResponse().setResponseCode(200).setBody("<div>请不要过快点击</div>"))
        server.enqueue(MockResponse().setResponseCode(200).setBody(examTableHtml))

        val result = network(jar).examsResult("90")

        assertEquals(listOf("期末考查课"), result.serverErrorBatches)
        assertEquals(1, result.exams.size)
        assertEquals("高等数学", result.exams.single().course)
        assertTrue(jar.saved.any { it.name == "semester.id" && it.value == "90" && it.path == "/eams" })

        val requests = List(6) { server.takeRequest() }
        assertTrue(requests[0].path!!.contains("stdExamTable.action"))
        assertTrue(requests[1].path!!.contains("courseTableForStd.action"))
        assertTrue(requests[2].path!!.contains("stdExamTable.action"))
        assertTrue(requests[3].path!!.contains("examBatch.id=1502"))
        assertFalse(requests[3].path!!.contains("semester.id"))
        assertEquals("XMLHttpRequest", requests[3].getHeader("X-Requested-With"))
        assertTrue(requests[4].path!!.contains("examBatch.id=1503"))
        assertTrue(requests[5].path!!.contains("examBatch.id=1503"))
    }
}

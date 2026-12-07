package com.xatune.app

import com.xatune.app.data.FreeClassroomService
import com.xatune.app.data.SessionExpired
import com.xatune.app.model.FreeClassroomOption
import com.xatune.app.model.FreeClassroomParser
import com.xatune.app.model.FreeClassroomQuery
import com.xatune.app.model.FreeClassroomQueryMode
import com.xatune.app.model.FreeClassroomScheduleHelper
import com.xatune.app.model.SchoolZone
import kotlinx.coroutines.runBlocking
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZonedDateTime

class FreeClassroomTest {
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
    fun parseOptionsParsesSelectElementsAndFallsBackWhenMissing() {
        val html = """
            <form id="actionForm" name="actionForm" action="/eams/classroom/apply/free!search.action" method="post">
              <select id="type" name="classroom.type.id">
                <option value="">...</option>
                <option value="1">普通</option>
                <option value="2">多媒体</option>
                <option value="101">多媒体（圣理工国际专用）</option>
              </select>
              <select id="campus" name="classroom.campus.id">
                <option value="">...</option>
                <option value="1">金花</option>
                <option value="4">未央</option>
                <option value="22">XJCL试读</option>
              </select>
              <select id="building" name="classroom.building.id">
                <option value="">...</option>
                <option value="8">教1楼</option>
                <option value="7">教2楼</option>
                <option value="15">工1楼</option>
              </select>
            </form>
        """.trimIndent()

        val options = FreeClassroomParser.parseOptions(html)
        assertEquals(3, options.campuses.size)
        assertEquals(FreeClassroomOption(id = "4", name = "未央"), options.campuses[1])
        assertEquals(3, options.types.size)
        assertEquals("多媒体（圣理工国际专用）", options.types[2].name)
        assertEquals(3, options.buildings.size)
        assertEquals(FreeClassroomOption(id = "7", name = "教2楼"), options.buildings[1])

        val fallback = FreeClassroomParser.parseOptions("<html><body>empty</body></html>")
        assertTrue(fallback.campuses.isNotEmpty())
        assertTrue(fallback.buildings.isNotEmpty())
        assertTrue(fallback.types.isNotEmpty())
        assertEquals("未央", fallback.campuses.first().name)
    }

    @Test
    fun parseSearchResultHandlesCapturedHtmlAndEmptyTable() {
        val html = """
            <div class="grid">
            <div id="grid15320024301_bar1" class="gridbar">
              <div class="toolbar-title"></div>
              <div class="gridbar-items" id="grid15320024301_bar1_items"></div>
              <div id="grid15320024301_bar1_page" class="girdbar-pgbar">
                <span title="点击改变每页数据量" style="padding: 0px 2px;"><strong>1</strong> - <strong>20</strong> of <strong>543</strong></span>
                <a href="javascript:void(0)" style="padding: 0px 2px;">后页›</a>
                <a href="javascript:void(0)" style="padding: 0px 2px;">末页»</a>
              </div>
            </div>
            <table id="grid15320024301" class="gridtable">
            <thead class="gridhead">
            <tr>
            <th width="10%">序号</th>
            <th width="20%" class="gridhead-sortable" id="classroom.name">名称</th>
            <th width="30%" class="gridhead-sortable" id="classroom.building">教学楼</th>
            <th width="15%" class="gridhead-sortable" id="classroom.campus">校区</th>
            <th width="15%" class="gridhead-sortable" id="classroom.type.name">教室设备配置</th>
            <th width="10%" class="gridhead-sortable" id="classroom.capacity">容量</th>
            </tr>
            </thead>
            <tbody id="grid15320024301_data">
            <tr class="griddata-even"><td>1</td><td>中试基础</td><td>中试基地</td><td>未央</td><td>实验室</td><td>        1
            </td></tr>
            <tr class="griddata-odd"><td>2</td><td>教2-101</td><td>教2楼</td><td>未央</td><td>多媒体</td><td>        120
            </td></tr>
            <tr class="griddata-even"><td>3</td><td>教3-205</td><td>教3楼</td><td>未央</td><td>普通</td><td>        64
            </td></tr>
            </tbody>
            </table>
            </div>
        """.trimIndent()

        val result = FreeClassroomParser.parseSearchResult(html, fetchedAtMillis = 1234L)
        assertEquals(543, result.totalCount)
        assertEquals(3, result.items.size)
        assertEquals(1234L, result.fetchedAtMillis)

        assertEquals("中试基础", result.items[0].name)
        assertEquals("中试基地", result.items[0].building)
        assertEquals("未央", result.items[0].campus)
        assertEquals("实验室", result.items[0].type)
        assertEquals(1, result.items[0].capacity)

        assertEquals("教2-101", result.items[1].name)
        assertEquals(120, result.items[1].capacity)
        assertEquals("教3-205", result.items[2].name)
        assertEquals(64, result.items[2].capacity)

        val emptyHtml = """
            <div class="grid">
            <table id="grid1" class="gridtable">
            <thead class="gridhead"><tr><th>序号</th><th>名称</th><th>教学楼</th><th>校区</th><th>教室设备配置</th><th>容量</th></tr></thead>
            <tbody id="grid1_data"></tbody>
            </table>
            </div>
        """.trimIndent()
        val emptyResult = FreeClassroomParser.parseSearchResult(emptyHtml)
        assertTrue(emptyResult.items.isEmpty())
        assertEquals(0, emptyResult.totalCount)
    }

    @Test
    fun defaultScheduleSelectionMatchesBeijingScheduleRules() {
        fun makeTime(hour: Int, minute: Int): ZonedDateTime =
            ZonedDateTime.of(2026, 12, 7, hour, minute, 0, 0, SchoolZone)

        val morning = FreeClassroomScheduleHelper.defaultSelection(makeTime(8, 30))
        assertEquals(LocalDate.of(2026, 12, 7), morning.date)
        assertEquals(1, morning.startPeriod)
        assertEquals(2, morning.endPeriod)

        val period4 = FreeClassroomScheduleHelper.defaultSelection(makeTime(11, 30))
        assertEquals(LocalDate.of(2026, 12, 7), period4.date)
        assertEquals(4, period4.startPeriod)
        assertEquals(4, period4.endPeriod)

        val afternoon = FreeClassroomScheduleHelper.defaultSelection(makeTime(16, 18))
        assertEquals(LocalDate.of(2026, 12, 7), afternoon.date)
        assertEquals(7, afternoon.startPeriod)
        assertEquals(8, afternoon.endPeriod)

        val night = FreeClassroomScheduleHelper.defaultSelection(makeTime(22, 0))
        assertEquals(LocalDate.of(2026, 12, 8), night.date)
        assertEquals(1, night.startPeriod)
        assertEquals(2, night.endPeriod)
    }

    @Test
    fun buildingSortRankOrdersCampusBuildingsCorrectly() {
        val sorted = listOf("中试基地", "工2楼", "教6楼", "教2楼", "教三楼", "教1楼")
            .sortedBy { FreeClassroomScheduleHelper.buildingSortRank(it) }
        assertEquals(listOf("教1楼", "教2楼", "教6楼", "教三楼", "工2楼", "中试基地"), sorted)
    }

    @Test
    fun searchInjectsSemesterCookieSendsHeadersAndOmitsEmptyOptionalFields() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val base = server.url("/eams/").toString()
            val login = server.url("/authserver/login").toString()
            val jar = InMemoryCookieJar()
            server.enqueue(
                MockResponse().setBody(
                    """
                    <table class="gridtable">
                    <tbody id="grid_data">
                    <tr class="griddata-even"><td>1</td><td>教2-101</td><td>教2楼</td><td>未央</td><td>多媒体</td><td>120</td></tr>
                    </tbody>
                    </table>
                    """.trimIndent()
                )
            )

            val service = FreeClassroomService(
                cookies = jar,
                base = base,
                loginUrl = login,
                warmupRetryDelayMs = 0L,
                rateLimitRetryDelayMs = 0L
            )

            val query = FreeClassroomQuery(
                date = LocalDate.of(2026, 12, 7),
                mode = FreeClassroomQueryMode.PERIOD,
                startPeriod = 3,
                endPeriod = 4,
                campusId = ""
            )
            val result = service.search(query, semesterId = "102")
            assertEquals(1, result.items.size)
            assertEquals("教2-101", result.items.first().name)

            val recorded = server.takeRequest()
            assertEquals("POST", recorded.method)
            assertEquals("/eams/classroom/apply/free!search.action", recorded.path)
            assertEquals("XMLHttpRequest", recorded.getHeader("X-Requested-With"))
            assertEquals(base + "classroom/apply/free.action", recorded.getHeader("Referer"))
            assertTrue(recorded.getHeader("Content-Type").orEmpty().contains("application/x-www-form-urlencoded"))
            assertTrue(recorded.getHeader("Cookie").orEmpty().contains("semester.id=102"))

            val body = recorded.body.readUtf8()
            assertTrue(body.contains("classroom.campus.id="))
            assertFalse(body.contains("classroom.type.id="))
            assertFalse(body.contains("classroom.building.id="))
            assertFalse(body.contains("seats="))
            assertFalse(body.contains("classroom.name="))
            assertTrue(body.contains("cycleTime.dateBegin=2026-12-07"))
            assertTrue(body.contains("roomApplyTimeType=0"))
            assertTrue(body.contains("timeBegin=3"))
            assertTrue(body.contains("timeEnd=4"))
            assertTrue(body.contains("pageSize=1000"))
        }
    }

    @Test
    fun searchRecoversFromHttp500ViaCourseTableAndFreePageWarmup() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val base = server.url("/eams/").toString()
            val login = server.url("/authserver/login").toString()
            val jar = InMemoryCookieJar()

            server.enqueue(MockResponse().setResponseCode(500).setBody("<div id='exceptionStack'>NPE</div>"))
            server.enqueue(MockResponse().setBody("<html>courseTable</html>"))
            server.enqueue(MockResponse().setBody("<select id='campus'><option value='4'>未央</option></select>"))
            server.enqueue(
                MockResponse().setBody(
                    """
                    <table class="gridtable"><tbody>
                    <tr class="griddata-odd"><td>1</td><td>教1-101</td><td>教1楼</td><td>未央</td><td>普通</td><td>80</td></tr>
                    </tbody></table>
                    """.trimIndent()
                )
            )

            val service = FreeClassroomService(
                cookies = jar,
                base = base,
                loginUrl = login,
                warmupRetryDelayMs = 0L,
                rateLimitRetryDelayMs = 0L
            )
            val result = service.search(FreeClassroomQuery(date = LocalDate.of(2026, 12, 7)))
            assertEquals(1, result.items.size)
            assertEquals("教1-101", result.items.first().name)

            assertEquals(4, server.requestCount)
            assertEquals("/eams/classroom/apply/free!search.action", server.takeRequest().path)
            assertEquals("/eams/courseTableForStd.action", server.takeRequest().path)
            assertEquals("/eams/classroom/apply/free.action", server.takeRequest().path)
            assertEquals("/eams/classroom/apply/free!search.action", server.takeRequest().path)
        }
    }

    @Test
    fun searchRetriesOnceOnRateLimitNotice() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val base = server.url("/eams/").toString()
            val login = server.url("/authserver/login").toString()

            server.enqueue(MockResponse().setResponseCode(200).setBody("请不要过快点击"))
            server.enqueue(
                MockResponse().setBody(
                    """
                    <table class="gridtable"><tbody>
                    <tr class="griddata-even"><td>1</td><td>教3-201</td><td>教3楼</td><td>未央</td><td>多媒体</td><td>90</td></tr>
                    </tbody></table>
                    """.trimIndent()
                )
            )

            val service = FreeClassroomService(
                cookies = InMemoryCookieJar(),
                base = base,
                loginUrl = login,
                warmupRetryDelayMs = 0L,
                rateLimitRetryDelayMs = 0L
            )
            val result = service.search(FreeClassroomQuery(date = LocalDate.of(2026, 12, 7)))
            assertEquals(1, result.items.size)
            assertEquals("教3-201", result.items.first().name)
            assertEquals(2, server.requestCount)
        }
    }

    @Test
    fun searchThrowsSessionExpiredOnCasOrEamsLoginPage() {
        MockWebServer().use { server ->
            server.start()
            val base = server.url("/eams/").toString()
            val login = server.url("/authserver/login").toString()
            val service = FreeClassroomService(
                cookies = InMemoryCookieJar(),
                base = base,
                loginUrl = login,
                warmupRetryDelayMs = 0L,
                rateLimitRetryDelayMs = 0L
            )

            server.enqueue(MockResponse().setBody("<input id=\"pwdEncryptSalt\" value=\"123\" />"))
            assertThrows(SessionExpired::class.java) {
                runBlocking { service.search(FreeClassroomQuery(date = LocalDate.of(2026, 12, 7))) }
            }

            server.enqueue(MockResponse().setBody("<form action=\"loginExt.action\"><input name=\"password\" /></form>"))
            assertThrows(SessionExpired::class.java) {
                runBlocking { service.fetchOptions() }
            }
        }
    }
}

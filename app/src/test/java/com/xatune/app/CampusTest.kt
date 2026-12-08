package com.xatune.app

import com.xatune.app.data.*
import com.xatune.app.model.*
import com.xatune.app.ui.CampusController
import com.xatune.app.ui.CampusGateway
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.*
import okhttp3.mockwebserver.*
import org.junit.Assert.*
import org.junit.Test
import java.time.*

class CampusTest {
    @Test fun buildingThreeReminderUsesTenTenWhileOtherBuildingsUseTenTwenty() {
        val now = ZonedDateTime.of(2026, 11, 2, 8, 0, 0, 0, SchoolZone)
        val courses = listOf("教3-101", "教1-101").flatMapIndexed { index, room ->
            (3..4).map { period -> Course("c$index", "课程$index", "", room, 1, period, listOf(1)) }
        }
        val table = Timetable("fixture", Semester("s", "学期"), TableKind.STUDENT, courses, 12, "2026-11-02", 0)
        val reminders = ReminderPlanner.plan(table, emptyList(), ReminderSettings(classes = true, classLead = 30), now)
        assertEquals(2, reminders.size)
        val special = reminders.single { "教3-101" in it.body }
        val ordinary = reminders.single { "教1-101" in it.body }
        assertEquals(now.withHour(9).withMinute(40).toInstant().toEpochMilli(), special.at)
        assertEquals(now.withHour(9).withMinute(50).toInstant().toEpochMilli(), ordinary.at)
        assertTrue(special.body.startsWith("10:10–11:40"))
        assertTrue(ordinary.body.startsWith("10:20–12:00"))
    }
    @Test fun correctedPeriodsUseFortyFiveMinutesAndScheduleRemindersAtActualStarts() {
        val now = ZonedDateTime.of(2026, 11, 2, 8, 0, 0, 0, SchoolZone)
        val ranges = mapOf(2 to "09:15–10:00", 4 to "11:15–12:00", 6 to "14:55–15:40", 8 to "16:55–17:40")
        val courses = ranges.keys.map { Course("c$it", "课程$it", "", "教1-101", 1, it, listOf(1)) }
        val table = Timetable("fixture", Semester("s", "学期"), TableKind.STUDENT, courses, 12, "2026-11-02", 0)
        val reminders = ReminderPlanner.plan(table, emptyList(), ReminderSettings(classes = true, classLead = 30), now)
        assertEquals(4, reminders.size)
        ranges.forEach { (period, range) ->
            assertEquals(range.substringBefore('–'), Periods.gridStartLabel(period))
            val reminder = reminders.single { it.title == "下一节课：课程$period" }
            assertTrue(reminder.body.startsWith(range))
            val start = LocalTime.parse(range.substringBefore('–'))
            val end = LocalTime.parse(range.substringAfter('–'))
            assertEquals(45L, Duration.between(start, end).toMinutes())
            assertEquals(now.toLocalDate().atTime(start).atZone(SchoolZone).minusMinutes(30).toInstant().toEpochMilli(), reminder.at)
        }
    }
    private class Jar : CookieJar {
        val values = mutableListOf<Cookie>()
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) { cookies.forEach { incoming -> values.removeAll { it.name == incoming.name && it.domain == incoming.domain && it.path == incoming.path }; if (incoming.expiresAt > System.currentTimeMillis()) values.add(incoming) } }
        override fun loadForRequest(url: HttpUrl) = values.filter { it.matches(url) }
    }
    @Test fun electricityUsesDecimalMoneyNotCumulativeConsumption() {
        assertEquals("53.87", balanceAmount("9183.18", "9237.05"))
        assertEquals("0.20", balanceAmount("0.10", "0.30"))
        assertEquals("-1.00", balanceAmount("12", "11"))
        assertEquals("5.00", balanceAmount("5", null))
        assertThrows(IllegalArgumentException::class.java) { balanceAmount("bad", "2") }
    }
    @Test fun usageNeverTreatsRechargesOrMissingDaysAsConsumption() {
        assertEquals("2.50", dailyDeduction(DailyBalance("2026-11-01", "10.00"), DailyBalance("2026-11-02", "7.50"))!!.toPlainString())
        assertNull(dailyDeduction(DailyBalance("2026-11-01", "10"), DailyBalance("2026-11-02", "50")))
        assertNull(dailyDeduction(DailyBalance("2026-11-01", "10"), DailyBalance("2026-11-03", "7")))
    }
    @Test fun tokenMayBeInQueryOrSpaFragment() {
        assertEquals("abc+123", PayNetwork.tokenFromUrl("https://example/cas/#/middle_page?token=abc%2B123&idserial=1"))
        assertEquals("token", PayNetwork.tokenFromUrl("https://example/?token=token"))
        assertNull(PayNetwork.tokenFromUrl("https://example/?ticket=secret"))
    }
    @Test fun paymentApiRenewsOnceAndOnlyCallsReadOnlyEndpoints() {
        MockWebServer().use { server ->
            server.start()
            val root = server.url("/").toString()
            val network = PayNetwork(Jar(), root, server.url("/auth").toString())
            server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", root + "#/middle_page?token=first"))
            server.enqueue(MockResponse().setBody("""{"messageCode":"50014"}"""))
            server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", root + "#/middle_page?token=second"))
            server.enqueue(MockResponse().setBody("""{"messageCode":"0","data":[{"id":"p","projectName":"电费","proModelUrl":"electric"}]}"""))
            assertEquals("p", network.projects().single().id)
            assertTrue(server.takeRequest().path!!.startsWith("/auth?service="))
            val old = server.takeRequest(); assertEquals("first", old.getHeader("X-Token")); assertEquals("GET", old.method)
            server.takeRequest()
            val fresh = server.takeRequest(); assertEquals("second", fresh.getHeader("X-Token")); assertEquals("/api/pay/project/getAllProjectList", fresh.path)
        }
    }
    @Test fun dormRequestsCarryAllHierarchyIdsAndBalanceIsCalculated() {
        MockWebServer().use { server ->
            server.start(); val jar = Jar(); val root = server.url("/")
            jar.saveFromResponse(root, listOf(Cookie.Builder().name("datalook_reimbursement_token").value("fixture").hostOnlyDomain(root.host).path("/").build()))
            val net = PayNetwork(jar, root.toString(), server.url("/auth").toString())
            server.enqueue(MockResponse().setBody("""{"messageCode":0,"data":[{"oddl":9183.18,"suml":9237.05}]}"""))
            val dorm = Dorm(CampusOption("p","P","E017"),CampusOption("a","A"),CampusOption("b","B"),CampusOption("r","R"))
            assertEquals("53.87", net.balance(dorm))
            val request = server.takeRequest(); val body = request.body.readUtf8()
            assertTrue(body.contains("\"projectId\":\"p\"")); assertTrue(body.contains("\"roomid\":\"r\""))
            assertFalse(body.contains("\"jsonData\""))
            assertEquals("/api/pay/web/payEleCostController/querySydl", request.path)
        }
    }
    @Test fun building16E051UsesNestedJsonDataAndAmountUnit() {
        MockWebServer().use { server ->
            server.start(); val jar = Jar(); val root = server.url("/")
            jar.saveFromResponse(root, listOf(Cookie.Builder().name("datalook_reimbursement_token").value("fixture").hostOnlyDomain(root.host).path("/").build()))
            val net = PayNetwork(jar, root.toString(), server.url("/auth").toString())
            server.enqueue(MockResponse().setBody("""{"messageCode":"0","data":[{"id":"p17","projectName":"电费充值","proModelUrl":"electric","factoryCode":"E017"},{"id":"p51","projectName":"16公寓电费充值","proModelUrl":"electric","factoryCode":"E051"}]}"""))
            server.enqueue(MockResponse().setBody("""{"messageCode":"0","data":[{"buildid":"B1","buildname":"16号楼"}]}"""))
            server.enqueue(MockResponse().setBody("""{"messageCode":"0","data":[{"roomid":"H101","roomname":"16-101"}]}"""))
            server.enqueue(MockResponse().setBody("""{"messageCode":"0","data":[{"oddl":48.6,"suml":null}]}"""))

            val projects = net.projects()
            assertEquals(2, projects.size)
            val ordinary = projects[0]
            val building16 = projects[1]
            assertEquals("E017", ordinary.factoryCode)
            assertFalse(ordinary.usesNestedJsonData)
            assertEquals("E051", building16.factoryCode)
            assertTrue(building16.usesNestedJsonData)

            val buildings = net.buildings(building16.id, "1", building16.factoryCode)
            assertEquals("B1", buildings.single().id)
            val rooms = net.rooms(building16.id, "1", "B1", building16.factoryCode)
            assertEquals("H101", rooms.single().id)
            val dorm16 = Dorm(building16, CampusOption("1", "未央"), buildings.single(), rooms.single())
            assertTrue(dorm16.isAmountBalance)
            assertEquals("元", dorm16.balanceUnit)
            assertEquals("剩余金额", dorm16.balanceLabel)
            assertEquals("余额偏低，请及时充值", dorm16.lowBalanceNotice)
            assertEquals("48.60", net.balance(dorm16))

            // Legacy dorm without factoryCode defaults to ordinary kWh balance.
            val legacy = Dorm(CampusOption("p17", "电费充值"), CampusOption("1", "未央"), CampusOption("B2", "9号楼"), CampusOption("R1", "9328"))
            assertFalse(legacy.isAmountBalance)
            assertEquals("度", legacy.balanceUnit)
            assertEquals("剩余电量", legacy.balanceLabel)

            server.takeRequest() // getAllProjectList
            val buildReq = server.takeRequest().body.readUtf8()
            assertTrue(buildReq.contains("\"projectId\":\"p51\""))
            assertTrue(buildReq.contains("\"jsonData\""))
            assertTrue(buildReq.contains("\"areaid\":\"1\""))
            val roomReq = server.takeRequest().body.readUtf8()
            assertTrue(roomReq.contains("\"jsonData\""))
            assertTrue(roomReq.contains("\"buildid\":\"B1\""))
            val balReq = server.takeRequest().body.readUtf8()
            assertTrue(balReq.contains("\"jsonData\""))
            assertTrue(balReq.contains("\"roomid\":\"H101\""))
        }
    }
    @Test fun calendarSelectsOfficialContentAndImageInsteadOfLogo() {
        val page = CalendarParser.latest("<a href='/info/1001/2001.htm'>2026-2027学年校历</a>")
        assertEquals("https://jwcw.xatu.edu.cn/info/1001/2001.htm", page)
        assertEquals("https://jwcw.xatu.edu.cn/__local/calendar.png", CalendarParser.image("<img src='/logo.png'><img src='/__local/calendar.png'>", page))
    }
    @Test fun ocrRangesInferCrossYearAndRejectInvalidDates() {
        val spans = CalendarParser.semesters("第一学期2026年9月7日至1月20日；第二学期2027年2月20日—7月10日")
        assertEquals(2, spans.size); assertEquals("2027-01-20", spans[0].end)
        assertTrue(CalendarParser.semesters("2026年2月30日至7月1日").isEmpty())
        assertTrue(CalendarParser.semesters("国庆节2026年10月1日至10月7日").isEmpty())
        val calendar = SchoolCalendar("", "", "", "", "", spans, 0)
        assertEquals("2027-01-21", nextBreak(calendar, LocalDate.parse("2026-11-01"))!!.start.toString())
    }
    @Test fun summerRangeUsesFirstStartAndRemainsActiveThroughLastDay() {
        val spans = CalendarParser.semesters("2026年8月31日－2027年1月15日；2027年3月1日—2027年7月16日")
        val calendar = SchoolCalendar("", "", "", "", "", spans, 0, "2027-08-29")
        assertEquals(listOf(SchoolBreak("寒假", LocalDate.parse("2027-01-16"), LocalDate.parse("2027-02-28")), SchoolBreak("暑假", LocalDate.parse("2027-07-17"), LocalDate.parse("2027-08-29"))), schoolBreaks(calendar))
        assertEquals("暑假", nextBreak(calendar, LocalDate.parse("2027-08-29"))?.title)
        assertNull(nextBreak(calendar, LocalDate.parse("2027-08-30")))
        assertEquals(LocalDate.parse("2027-08-29"), schoolBreaks(calendar.copy(coverageEnd = null)).last().end)
        assertEquals("暑假", nextBreak(calendar.copy(coverageEnd = null), LocalDate.parse("2027-08-01"))?.title)
    }
    @Test fun gridEndIgnoresWeekNumbersAndFooterDates() {
        fun cell(text: String, x: Int, y: Int) = CalendarParser.Cell(text, x, y, x + 20, y + 20)
        val spans = listOf(SemesterSpan("第二学期", "2027-03-01", "2027-07-16"))
        val grid = listOf(cell("7月", 600, 100), cell("8月", 800, 100), cell("28", 920, 260), cell("22", 860, 300), cell("29", 920, 300), cell("周次", 20, 340), cell("26", 920, 340), cell("2027年7月16日", 500, 400))
        assertEquals("2027-08-29", CalendarParser.coverageEnd(grid, spans))
        assertNull(CalendarParser.coverageEnd(grid.filter { it.text != "周次" }, spans))
        assertEquals("https://jwcw.xatu.edu.cn/original.jpg", CalendarParser.image("<img src='/__local/thumb.jpg' orisrc='/original.jpg'>", CalendarParser.index))
    }
    private val now = ZonedDateTime.of(2026, 11, 2, 7, 0, 0, 0, SchoolZone)
    private fun table(kind: TableKind = TableKind.STUDENT): Timetable = Timetable("fixture", Semester("1","S"), kind, listOf(Course("c","课程","老师","教1",1,1,listOf(1)),Course("c","课程","老师","教1",1,2,listOf(2))),12,"2026-11-02",0)
    @Test fun reminderMergesOnlyActualPeriodsAndRespectsCurrentWeek() {
        val result = ReminderPlanner.plan(table(), emptyList(), ReminderSettings(classes = true), now)
        assertEquals(1, result.size)
        assertEquals(now.withHour(7).withMinute(50).toInstant().toEpochMilli(), result.single().at)
        assertTrue(result.single().body.startsWith("08:20–09:05"))
    }
    @Test fun classTablesAndDisabledTypesNeverScheduleLessons() {
        assertTrue(ReminderPlanner.plan(table(TableKind.CLASS), emptyList(), ReminderSettings(classes = true), now).isEmpty())
        assertTrue(ReminderPlanner.plan(table(), emptyList(), ReminderSettings(), now).isEmpty())
    }
    @Test fun examHasThreeIndependentFutureReminders() {
        val exam = Exam("e","考试课","c","","2026-11-04 09:00–11:00","教1","12","")
        val planned = ReminderPlanner.plan(null, listOf(exam), ReminderSettings(exams = true), now)
        assertEquals(3, planned.size)
        assertEquals(listOf("明天考试：考试课","今天考试：考试课","快考试了：考试课"), planned.map { it.title })
        assertEquals(1, ReminderPlanner.plan(null, listOf(exam), ReminderSettings(exams = true, eve = false, morning = false), now).size)
    }
    @Test fun locationIsRestrictedToTheCurrentHttpsCheckinOrigin() {
        val policy = com.xatune.app.ui.CampusLinks
        assertTrue(policy.mayLocate("checkin","https://ehall.xatu.edu.cn/","https://ehall.xatu.edu.cn/xsfw/"))
        assertFalse(policy.mayLocate("leave","https://ehall.xatu.edu.cn/","https://ehall.xatu.edu.cn/"))
        assertFalse(policy.mayLocate("checkin","https://ehall.xatu.edu.cn.evil.example/","https://ehall.xatu.edu.cn/"))
        assertFalse(policy.mayLocate("checkin","https://ehall.xatu.edu.cn/","https://authserver.xatu.edu.cn/"))
        assertFalse(policy.mayLocate("checkin","https://ehall.xatu.edu.cn:8443/","https://ehall.xatu.edu.cn/"))
    }
    @Test fun campusNetworkAllowsOnlyTheSchoolsLegacyHttpServices() {
        val policy = com.xatune.app.data.SchoolUrls
        assertTrue(policy.trusted("http://self.xatu.edu.cn/Self/sso_login?ticket=fixture"))
        assertTrue(policy.trusted("http://self.xatu.edu.cn:80/Self/dashboard"))
        assertTrue(policy.trusted("https://self.xatu.edu.cn/Self/sso/packageChange"))
        assertTrue(policy.trusted("http://jwgl2018.xatu.edu.cn/eams/"))
        assertFalse(policy.trusted("http://self.xatu.edu.cn.evil.example/Self/"))
        assertFalse(policy.trusted("http://evil.self.xatu.edu.cn/Self/"))
        assertFalse(policy.trusted("http://self.xatu.edu.cn:8080/Self/"))
        assertFalse(policy.trusted("http://authserver.xatu.edu.cn/authserver/login"))
    }
    @Test fun historicDatesAndPastRemindersAreNotRescheduled() {
        val historic = table().copy(monday = "2025-09-01")
        assertTrue(ReminderPlanner.plan(historic, emptyList(), ReminderSettings(classes = true), now).isEmpty())
        val exam = Exam("e","考试课","c","","2026-11-01 09:00","教1","","")
        assertTrue(ReminderPlanner.plan(null, listOf(exam), ReminderSettings(exams = true), now).isEmpty())
    }
    @Test fun classRemindersRecordBlockEndTimestampIncludingBuildingThree() {
        val morning = ZonedDateTime.of(2026, 11, 2, 8, 0, 0, 0, SchoolZone)
        val courses = listOf("教3-201", "教1-201").flatMapIndexed { index, room ->
            (3..4).map { period -> Course("c$index", "课程$index", "", room, 1, period, listOf(1)) }
        }
        val table = Timetable("fixture", Semester("s", "学期"), TableKind.STUDENT, courses, 12, "2026-11-02", 0)
        val exam = Exam("e", "考试课", "c", "", "2026-11-04 09:00–11:00", "教1", "12", "")
        val planned = ReminderPlanner.plan(table, listOf(exam), ReminderSettings(classes = true, exams = true), morning)
        val special = planned.single { "教3-201" in it.body }
        val ordinary = planned.single { "教1-201" in it.body }
        assertEquals(ZonedDateTime.of(2026, 11, 2, 11, 40, 0, 0, SchoolZone).toInstant().toEpochMilli(), special.expiresAt)
        assertEquals(ZonedDateTime.of(2026, 11, 2, 12, 0, 0, 0, SchoolZone).toInstant().toEpochMilli(), ordinary.expiresAt)
        assertTrue(planned.filter { !it.id.startsWith("class|") }.all { it.expiresAt == null })
    }
    @Test fun expiredClassNotificationDetectionSupportsExplicitAndLegacyNotifications() {
        val tag = "class|s|c1|1|3|教3-201|老师|2026-11-02"
        val endsAt = ZonedDateTime.of(2026, 11, 2, 11, 40, 0, 0, SchoolZone).toInstant().toEpochMilli()
        val beforeStart = ZonedDateTime.of(2026, 11, 2, 10, 0, 0, 0, SchoolZone).toInstant().toEpochMilli()
        val inClass = ZonedDateTime.of(2026, 11, 2, 11, 39, 59, 0, SchoolZone).toInstant().toEpochMilli()
        val afterClass = ZonedDateTime.of(2026, 11, 2, 11, 40, 1, 0, SchoolZone).toInstant().toEpochMilli()
        assertFalse(ClassNotificationExpiry.isExpired(tag, endsAt, "10:10–11:40 · 教3-201", beforeStart))
        assertFalse(ClassNotificationExpiry.isExpired(tag, endsAt, "10:10–11:40 · 教3-201", inClass))
        assertTrue(ClassNotificationExpiry.isExpired(tag, endsAt, "10:10–11:40 · 教3-201", endsAt))
        assertTrue(ClassNotificationExpiry.isExpired(tag, endsAt, "10:10–11:40 · 教3-201", afterClass))
        // Legacy notifications without explicit timestamp recover end time from tag date and body range.
        assertFalse(ClassNotificationExpiry.isExpired(tag, null, "10:10–11:40 · 教3-201", inClass))
        assertTrue(ClassNotificationExpiry.isExpired(tag, null, "10:10–11:40 · 教3-201", endsAt))
        // Exam notifications and malformed tags are never cleared.
        assertFalse(ClassNotificationExpiry.isExpired("e|before", endsAt, "09:00–11:00 · 教1", afterClass))
        assertFalse(ClassNotificationExpiry.isExpired("class|s|bad", null, "no time", afterClass))
    }
    @Test fun classAndExamReminderPromptsStayIndependentAndSaveOnlyOnConfirm() {
        val initial = ReminderSettings(classes = false, classLead = 30, exams = false, eve = true, morning = true, before = true, examLead = 30)

        // Declining class prompt discards edited lead time and leaves both switches off.
        val declinedClass = ReminderPrompt.apply(initial, ReminderPromptKind.CLASSES, confirm = false, draft = initial.copy(classLead = 15))
        assertEquals(initial, declinedClass)

        // Confirming class prompt enables only class reminders with chosen lead time; exam reminders stay untouched.
        val confirmedClass = ReminderPrompt.apply(initial, ReminderPromptKind.CLASSES, confirm = true, draft = initial.copy(classLead = 15, exams = true, examLead = 10))
        assertTrue(confirmedClass.classes)
        assertEquals(15, confirmedClass.classLead)
        assertFalse(confirmedClass.exams)
        assertEquals(30, confirmedClass.examLead)

        // Declining exam prompt discards edited exam options.
        val declinedExam = ReminderPrompt.apply(confirmedClass, ReminderPromptKind.EXAMS, confirm = false, draft = confirmedClass.copy(eve = false, examLead = 45))
        assertEquals(confirmedClass, declinedExam)

        // Confirming exam prompt enables exam reminders with chosen options without altering class settings.
        val confirmedExam = ReminderPrompt.apply(confirmedClass, ReminderPromptKind.EXAMS, confirm = true, draft = confirmedClass.copy(classes = false, classLead = 60, eve = false, examLead = 45))
        assertTrue(confirmedExam.classes)
        assertEquals(15, confirmedExam.classLead)
        assertTrue(confirmedExam.exams)
        assertFalse(confirmedExam.eve)
        assertEquals(45, confirmedExam.examLead)
    }

    private class FakeCampusGateway(
        private val storedAccount: String,
        private val identity: CampusIdentity = CampusIdentity.GRADUATE,
        private val casBound: Boolean = true,
        private val projectList: List<CampusOption> = listOf(CampusOption("p1", "学生公寓电费"))
    ) : CampusGateway {
        override suspend fun appMode(): AppMode = AppMode.CAMPUS
        override suspend fun campusIdentity(): CampusIdentity = identity
        override suspend fun account(): String = storedAccount
        override fun isGraduateCasBound(account: String): Boolean = casBound && account == storedAccount
        override suspend fun selectedDorm(account: String): Dorm? = null
        override suspend fun electricity(account: String): Electricity? = null
        override suspend fun autoElectricity(account: String): Boolean = true
        override suspend fun reminders(account: String): ReminderSettings = ReminderSettings()
        override suspend fun history(account: String, dormKey: String): List<DailyBalance> = emptyList()
        override suspend fun calendar(): SchoolCalendar? = null
        override suspend fun originalCalendar(): SchoolCalendar? = null
        override suspend fun applyCorrection(raw: SchoolCalendar): SchoolCalendar = raw
        override suspend fun saveCalendarCorrection(imageUrl: String, draft: CalendarCorrection): SchoolCalendar = error("unused")
        override suspend fun shouldRefreshCalendar(): Boolean = false
        override suspend fun refreshCalendar(): SchoolCalendar = error("unused")
        override suspend fun automaticCalendar(): SchoolCalendar? = null
        override suspend fun projects(account: String): List<CampusOption> = projectList
        override suspend fun areas(account: String, project: String): List<CampusOption> = emptyList()
        override suspend fun buildings(account: String, project: String, area: String, factoryCode: String?): List<CampusOption> = emptyList()
        override suspend fun rooms(account: String, project: String, area: String, building: String, factoryCode: String?): List<CampusOption> = emptyList()
        override suspend fun saveDorm(account: String, dorm: Dorm) {}
        override suspend fun clearDorm(account: String) {}
        override suspend fun refreshElectricity(account: String): Electricity = error("unused")
        override suspend fun recordElectricity(account: String, value: Electricity) {}
        override suspend fun <T> extra(key: String, type: Class<T>): T? = null
        override suspend fun setExtra(key: String, value: Any?) {}
    }

    @Test fun selectDormResolvesAccountFromStoreEvenWhenLoadWasSkipped() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val controller = CampusController(FakeCampusGateway(storedAccount = "2612310392T"), scope) {}
            assertEquals("", controller.state.value.account)
            controller.selectDorm()
            withTimeout(2000) {
                while (controller.state.value.busy) delay(10)
            }
            assertEquals("2612310392T", controller.state.value.account)
            assertTrue(controller.state.value.selecting)
            assertEquals("p1", controller.state.value.projects.single().id)
            assertNull(controller.state.value.error)
        } finally {
            scope.cancel()
        }
    }

    @Test fun selectDormShowsErrorInsteadOfSilentNoOpWhenGraduateCasUnbound() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val controller = CampusController(FakeCampusGateway(storedAccount = "2612310392T", casBound = false), scope) {}
            controller.selectDorm()
            withTimeout(2000) {
                while (controller.state.value.busy) delay(10)
            }
            assertFalse(controller.state.value.selecting)
            assertEquals("请先绑定统一身份认证", controller.state.value.error)
        } finally {
            scope.cancel()
        }
    }
}

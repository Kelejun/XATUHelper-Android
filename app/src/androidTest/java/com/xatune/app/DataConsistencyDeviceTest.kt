package com.xatune.app

import androidx.test.platform.app.InstrumentationRegistry
import com.xatune.app.data.*
import com.xatune.app.model.*
import com.xatune.app.ui.*
import kotlinx.coroutines.*
import okhttp3.mockwebserver.*
import org.junit.*
import org.junit.Assert.*
import java.net.URLDecoder
import java.time.LocalTime
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

class DataConsistencyDeviceTest {
    private val app get() = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as HelperApplication
    private val account = "consistency-fixture"
    @Before fun seed() = runBlocking {
        check(BuildConfig.APPLICATION_ID.endsWith(".qa"))
        app.repository.logout()
        app.store.select(account, "101", TableKind.STUDENT)
        app.store.extra("current:$account", "101")
    }
    @After fun cleanup() = runBlocking { app.repository.logout() }
    @Test fun lateAcademicResponseCannotPersistOrReloginAfterInvalidation() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("<table><tr><th>课程名称</th><th>日期</th><th>时间</th></tr><tr><td>旧考试</td><td>2026/12/01</td><td>09:00</td></tr></table>").setBodyDelay(800, TimeUnit.MILLISECONDS))
            server.start()
            val repository = TimetableRepository(app.store, SecretVault(app), app.cookies, SchoolNetwork(app.cookies, server.url("/eams/").toString(), server.url("/login").toString()))
            val task = async(Dispatchers.IO) { repository.refreshAcademic(account, AcademicKind.EXAMS, "101") }
            assertNotNull(server.takeRequest(5, TimeUnit.SECONDS)); repository.invalidateSession()
            try { task.await(); fail("Old response must be cancelled") } catch (_: CancellationException) { }
            assertNull(app.store.academic(account, AcademicKind.EXAMS, "101")); assertEquals(1, server.requestCount)
        }
    }
    @Test fun lateExpiredResponseDoesNotAttemptRecovery() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("<form id='casLoginForm'><input name='username'><input name='password'></form>").setBodyDelay(700, TimeUnit.MILLISECONDS))
            server.start()
            val repository = TimetableRepository(app.store, SecretVault(app), app.cookies, SchoolNetwork(app.cookies, server.url("/eams/").toString(), server.url("/login").toString()))
            val task = async(Dispatchers.IO) { repository.refreshAcademic(account, AcademicKind.EXAMS, "101") }
            assertNotNull(server.takeRequest(5, TimeUnit.SECONDS)); repository.invalidateSession()
            try { task.await(); fail("Old failure must be cancelled") } catch (_: CancellationException) { }
            assertEquals(1, server.requestCount)
        }
    }
    @Test fun scopedCachesAndDormHistoriesRemainIndependent() = runBlocking {
        val current = AcademicSnapshot(exams = listOf(Exam("e", "当前考试", "", "", "2026-12-01 09:00", "", "", "")))
        app.store.saveAcademic(account, AcademicKind.EXAMS, "101", current)
        app.store.saveAcademic(account, AcademicKind.EXAMS, "99", AcademicSnapshot())
        assertEquals("当前考试", app.store.academic(account, AcademicKind.EXAMS, "101")!!.exams.single().course)
        assertNull(app.store.academic("other", AcademicKind.EXAMS, "101")); assertNull(app.store.academic(account, AcademicKind.EXAMS, "all"))
        val a = Dorm(CampusOption("p", "P"), CampusOption("a", "A"), CampusOption("b", "B"), CampusOption("1", "1"))
        val b = a.copy(room = CampusOption("2", "2"))
        app.store.record(account, Electricity(a, "10", 1)); app.store.record(account, Electricity(b, "20", 2))
        app.campusRepository.saveDorm(account, a); app.store.extra("electric:$account", Electricity(a, "10", 1))
        app.campusRepository.saveDorm(account, b)
        assertNull(app.campusRepository.electricity(account)); assertEquals("10", app.store.history(account, a.key).single().balance); assertEquals("20", app.store.history(account, b.key).single().balance)
    }

    @Test fun homeStaysOnCurrentStudentSemesterWhenBrowsingPastFutureOrClassTable() = runBlocking {
        val today = schoolToday()
        val pastStart = mondayOf(today).minusWeeks(30)
        val pastEnd = pastStart.plusWeeks(20)
        val currentStart = mondayOf(today).minusWeeks(2)
        val currentEnd = currentStart.plusWeeks(18)
        val futureStart = mondayOf(today).plusWeeks(24)
        val futureEnd = futureStart.plusWeeks(18)
        val dayIndex = today.dayOfWeek.value - 1
        val mask = "0" + "1".repeat(20)

        val pollutedServerSemester = AtomicReference("102")
        val refreshedCurrent = AtomicBoolean(false)

        fun parseForm(body: String): Map<String, String> = body.split("&")
            .filter { "=" in it }
            .associate {
                val (k, v) = it.split("=", limit = 2)
                URLDecoder.decode(k, "UTF-8") to URLDecoder.decode(v, "UTF-8")
            }

        fun courseHtml(title: String): String = """
            var table0 = new CourseTable(2026, 84); var unitCount = 12;
            var actTeachers = [{name:"张老师"}];
            new TaskActivity("1","张老师","C100","$title(C100)","r1","教1-101","$mask",null);
            index=$dayIndex*unitCount+0;
        """.trimIndent()

        val semestersJson = """
            {semesters:{y0:[
              {id:101,schoolYear:"2025-2026",name:"2",startDate:"$pastStart",endDate:"$pastEnd"},
              {id:102,schoolYear:"2026-2027",name:"1",startDate:"$currentStart",endDate:"$currentEnd"},
              {id:103,schoolYear:"2026-2027",name:"2",startDate:"$futureStart",endDate:"$futureEnd"}
            ]}}
        """.trimIndent()

        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.path.orEmpty()
                    val body = request.body.readUtf8()
                    return when {
                        path.contains("courseTableForStd!courseTable.action") -> {
                            val form = parseForm(body)
                            val semId = form["semester.id"].orEmpty()
                            val kind = form["setting.kind"].orEmpty()
                            pollutedServerSemester.set(semId)
                            val title = when (semId to kind) {
                                "102" to "std" -> if (refreshedCurrent.get()) "当前学生课程-已刷新" else "当前学生课程"
                                "101" to "std" -> "历史学期课程"
                                "103" to "std" -> "未来学期课程"
                                "102" to "class" -> "班级课表课程"
                                else -> "未知课程"
                            }
                            MockResponse().setBody(courseHtml(title))
                        }
                        path.contains("courseTableForStd.action") -> MockResponse().setBody(
                            """<div id='semesterBar7Semester'></div><script>semesterCalendar({value:"${pollutedServerSemester.get()}"}); add("ids","111"); add("ids","222");</script>"""
                        )
                        path.contains("dataQuery.action") -> {
                            val form = parseForm(body)
                            if (form["dataType"] == "projectId") MockResponse().setBody("1")
                            else MockResponse().setBody(semestersJson)
                        }
                        else -> MockResponse().setResponseCode(404)
                    }
                }
            }
            server.start()

            val repository = TimetableRepository(
                app.store,
                SecretVault(app),
                app.cookies,
                SchoolNetwork(app.cookies, server.url("/eams/").toString(), server.url("/login").toString())
            )
            app.store.setAppMode(AppMode.CAMPUS)
            app.store.setCampusIdentity(CampusIdentity.UNDERGRADUATE)
            app.store.select(account, "102", TableKind.STUDENT)
            repository.refresh(account, "102", TableKind.STUDENT)

            val instrumentation = InstrumentationRegistry.getInstrumentation()
            lateinit var model: HelperViewModel
            instrumentation.runOnMainSync { model = HelperViewModel(repository) }

            suspend fun awaitState(timeoutMs: Long = 10_000, predicate: (UiState) -> Boolean) {
                val deadline = System.currentTimeMillis() + timeoutMs
                while (System.currentTimeMillis() < deadline) {
                    if (predicate(model.state.value)) return
                    delay(40)
                }
                fail("Timed out waiting for UiState; current=${model.state.value}")
            }

            awaitState { !it.starting && !it.busy && it.currentTable != null }
            assertEquals("102", model.state.value.currentSemester)
            assertEquals(TableKind.STUDENT, model.state.value.currentTable?.kind)
            assertTrue(model.state.value.currentTable?.courses?.any { it.name == "当前学生课程" } == true)

            instrumentation.runOnMainSync { model.select("101", TableKind.STUDENT) }
            awaitState { !it.busy && it.selectedSemester == "101" && it.table?.courses?.any { c -> c.name == "历史学期课程" } == true }
            assertEquals("102", model.state.value.currentSemester)
            assertEquals("102", model.state.value.currentTable?.semester?.id)
            assertEquals(TableKind.STUDENT, model.state.value.currentTable?.kind)
            assertTrue(model.state.value.currentTable?.courses?.any { it.name == "当前学生课程" } == true)
            assertTrue(
                homeSchedule(model.state.value.currentTable, true, today, LocalTime.of(7, 0))
                    .courses.any { it.name == "当前学生课程" }
            )

            instrumentation.runOnMainSync { model.select("103", TableKind.STUDENT) }
            awaitState { !it.busy && it.selectedSemester == "103" && it.table?.courses?.any { c -> c.name == "未来学期课程" } == true }
            assertEquals("102", model.state.value.currentSemester)
            assertEquals("102", model.state.value.currentTable?.semester?.id)
            assertTrue(model.state.value.currentTable?.courses?.any { it.name == "当前学生课程" } == true)

            instrumentation.runOnMainSync { model.select("102", TableKind.CLASS) }
            awaitState { !it.busy && it.kind == TableKind.CLASS && it.table?.courses?.any { c -> c.name == "班级课表课程" } == true }
            assertEquals(TableKind.CLASS, model.state.value.table?.kind)
            assertEquals(TableKind.STUDENT, model.state.value.currentTable?.kind)
            assertTrue(model.state.value.currentTable?.courses?.any { it.name == "当前学生课程" } == true)
            assertFalse(model.state.value.currentTable?.courses?.any { it.name == "班级课表课程" } == true)

            refreshedCurrent.set(true)
            instrumentation.runOnMainSync { model.refreshHome() }
            awaitState { !it.busy && it.currentTable?.courses?.any { c -> c.name == "当前学生课程-已刷新" } == true }
            assertEquals("102", model.state.value.selectedSemester)
            assertEquals(TableKind.CLASS, model.state.value.kind)
            assertTrue(model.state.value.table?.courses?.any { it.name == "班级课表课程" } == true)
            assertEquals(TableKind.STUDENT, model.state.value.currentTable?.kind)

            lateinit var restarted: HelperViewModel
            instrumentation.runOnMainSync { restarted = HelperViewModel(repository) }
            val deadline = System.currentTimeMillis() + 10_000
            while (System.currentTimeMillis() < deadline && restarted.state.value.starting) {
                delay(40)
            }
            assertFalse(restarted.state.value.starting)
            assertEquals("102", restarted.state.value.currentSemester)
            assertEquals(TableKind.CLASS, restarted.state.value.kind)
            assertEquals(TableKind.STUDENT, restarted.state.value.currentTable?.kind)
            assertTrue(restarted.state.value.currentTable?.courses?.any { it.name == "当前学生课程-已刷新" } == true)
        }
    }

    @Test fun undatedPastFutureSemesterLoadsWithoutCalibrationAndReturnToCurrentStudentRestoresWeek() = runBlocking {
        val today = schoolToday()
        val currentStart = mondayOf(today).minusWeeks(2)
        val currentEnd = currentStart.plusWeeks(18)
        val dayIndex = today.dayOfWeek.value - 1
        val currentMask = "0" + "1".repeat(20)
        val pastWeek4Mask = "000011"
        val serverSemester = AtomicReference("102")

        fun parseForm(body: String): Map<String, String> = body.split("&")
            .filter { "=" in it }
            .associate {
                val (k, v) = it.split("=", limit = 2)
                URLDecoder.decode(k, "UTF-8") to URLDecoder.decode(v, "UTF-8")
            }

        fun courseHtml(title: String, mask: String): String = """
            var table0 = new CourseTable(2026, 84); var unitCount = 12;
            var actTeachers = [{name:"李老师"}];
            new TaskActivity("1","李老师","C200","$title(C200)","r1","教2-201","$mask",null);
            index=$dayIndex*unitCount+0;
        """.trimIndent()

        val semestersJson = """
            {semesters:{y0:[
              {id:101,schoolYear:"2024-2025",name:"2"},
              {id:102,schoolYear:"2026-2027",name:"1",startDate:"$currentStart",endDate:"$currentEnd"},
              {id:103,schoolYear:"2027-2028",name:"1"}
            ]}}
        """.trimIndent()

        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.path.orEmpty()
                    val body = request.body.readUtf8()
                    return when {
                        path.contains("courseTableForStd!courseTable.action") -> {
                            val form = parseForm(body)
                            val semId = form["semester.id"].orEmpty()
                            val kind = form["setting.kind"].orEmpty()
                            serverSemester.set(semId)
                            when (semId to kind) {
                                "101" to "std" -> MockResponse().setBody(courseHtml("无日期历史课程", pastWeek4Mask))
                                "103" to "class" -> MockResponse().setBody(courseHtml("无日期未来班级课程", currentMask))
                                "102" to "class" -> MockResponse().setBody(courseHtml("本学期班级课程", currentMask))
                                else -> MockResponse().setBody(courseHtml("本学期学生课程", currentMask))
                            }
                        }
                        path.contains("courseTableForStd.action") -> MockResponse().setBody(
                            """<div id='semesterBar7Semester'></div><script>semesterCalendar({value:"${serverSemester.get()}"}); add("ids","111"); add("ids","222");</script>"""
                        )
                        path.contains("dataQuery.action") -> {
                            val form = parseForm(body)
                            if (form["dataType"] == "projectId") MockResponse().setBody("1")
                            else MockResponse().setBody(semestersJson)
                        }
                        else -> MockResponse().setResponseCode(404)
                    }
                }
            }
            server.start()

            val repository = TimetableRepository(
                app.store,
                SecretVault(app),
                app.cookies,
                SchoolNetwork(app.cookies, server.url("/eams/").toString(), server.url("/login").toString())
            )
            app.store.setAppMode(AppMode.CAMPUS)
            app.store.setCampusIdentity(CampusIdentity.UNDERGRADUATE)
            app.store.select(account, "102", TableKind.STUDENT)
            repository.refresh(account, "102", TableKind.STUDENT)

            val instrumentation = InstrumentationRegistry.getInstrumentation()
            lateinit var model: HelperViewModel
            instrumentation.runOnMainSync { model = HelperViewModel(repository) }

            suspend fun awaitState(timeoutMs: Long = 10_000, predicate: (UiState) -> Boolean) {
                val deadline = System.currentTimeMillis() + timeoutMs
                while (System.currentTimeMillis() < deadline) {
                    if (predicate(model.state.value)) return
                    delay(40)
                }
                fail("Timed out waiting for UiState; current=${model.state.value}")
            }

            awaitState { !it.starting && !it.busy && it.currentTable != null }
            val expectedCurrentWeek = weekOf(currentStart, today)

            // Past semester without startDate loads cleanly without calibration error and omits dates.
            instrumentation.runOnMainSync { model.select("101", TableKind.STUDENT) }
            awaitState { !it.busy && it.selectedSemester == "101" && it.table?.courses?.any { c -> c.name == "无日期历史课程" } == true }
            assertNull(model.state.value.error)
            assertEquals("", model.state.value.table?.monday)
            assertNull(model.state.value.table?.parsedMonday())
            assertEquals(4, model.state.value.week)
            assertEquals("102", model.state.value.currentTable?.semester?.id)

            // Future semester class table without startDate also loads cleanly without dates.
            instrumentation.runOnMainSync { model.select("103", TableKind.CLASS) }
            awaitState { !it.busy && it.selectedSemester == "103" && it.kind == TableKind.CLASS && it.table?.courses?.any { c -> c.name == "无日期未来班级课程" } == true }
            assertNull(model.state.value.error)
            assertNull(model.state.value.table?.parsedMonday())

            // Return to current student timetable switches semester + kind + week.
            instrumentation.runOnMainSync { model.returnToCurrentStudent() }
            awaitState { !it.busy && it.selectedSemester == "102" && it.kind == TableKind.STUDENT && it.table?.courses?.any { c -> c.name == "本学期学生课程" } == true }
            assertEquals(currentStart, model.state.value.table?.parsedMonday())
            assertEquals(expectedCurrentWeek, model.state.value.week)

            // Viewing current semester class timetable on another week also returns to student timetable + current week.
            instrumentation.runOnMainSync { model.select("102", TableKind.CLASS) }
            awaitState { !it.busy && it.kind == TableKind.CLASS && it.table?.courses?.any { c -> c.name == "本学期班级课程" } == true }
            instrumentation.runOnMainSync { model.changeWeek(15) }
            awaitState { it.week == 15 }
            instrumentation.runOnMainSync { model.returnToCurrentStudent() }
            awaitState { !it.busy && it.selectedSemester == "102" && it.kind == TableKind.STUDENT }
            assertEquals(expectedCurrentWeek, model.state.value.week)
        }
    }
}

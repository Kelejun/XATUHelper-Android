package com.xatune.app

import com.xatune.app.data.ChaoxingClient
import com.xatune.app.data.ChaoxingCookie
import com.xatune.app.data.ChaoxingCookieHelper
import com.xatune.app.data.ChaoxingStore
import com.xatune.app.data.ChaoxingSyncEngine
import com.xatune.app.data.InMemoryChaoxingCredentialVault
import com.xatune.app.model.ChaoxingAccountSnapshot
import com.xatune.app.model.ChaoxingCourseProgress
import com.xatune.app.model.ChaoxingRawTask
import com.xatune.app.model.ChaoxingTaskStatus
import com.xatune.app.model.ChaoxingURLs
import com.xatune.app.model.ScheduleItem
import com.xatune.app.model.ScheduleItemKind
import com.xatune.app.model.ScheduleItemSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** 从 iOS ChaoxingTests.swift 移植的 JVM 单元测试（不依赖网络）。 */
class ChaoxingTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun parseRemainingHandlesUnitsAndEmpty() {
        assertNull(ChaoxingClient.parseRemaining(null))
        assertNull(ChaoxingClient.parseRemaining(""))
        assertNull(ChaoxingClient.parseRemaining("已结束"))
        assertEquals(2L * 86_400 + 3L * 3_600 + 15L * 60, ChaoxingClient.parseRemaining("2天3小时15分钟"))
        assertEquals(45L * 60, ChaoxingClient.parseRemaining("45分钟"))
        assertEquals(5L * 3_600, ChaoxingClient.parseRemaining("5小时"))
    }

    @Test
    fun parseHomeworkExtractsFieldsAndEntities() {
        val html = """
            <ul>
              <li data="https://mooc1-api.chaoxing.com/mooc-ans/android/mtaskmsgspecial?taskrefId=1001&amp;courseId=2001&amp;clazzId=3001">
                <div aria-label="作业名称第3章习题 &amp; 实验作业状态未提交所属课程《高等数学》剩余时间2天3小时"></div>
              </li>
              <li data="https://mooc1-api.chaoxing.com/mooc-ans/android/mtaskmsgspecial?taskrefId=1002&amp;courseId=2002">
                <div aria-label="作业名称阶段测验报告作业状态待批阅所属课程《计算机网络》"></div>
              </li>
            </ul>
        """.trimIndent()
        val tasks = ChaoxingClient.parseHomework(html)
        assertEquals(2, tasks.size)

        val first = tasks[0]
        assertEquals(1001L, first.taskRefID)
        assertEquals(2001L, first.courseID)
        assertEquals("第3章习题 & 实验", first.title)
        assertEquals("高等数学", first.courseName)
        assertEquals(ChaoxingTaskStatus.NOT_STARTED, first.status)
        assertFalse(first.status.isStudentActionDone)
        assertEquals(2L * 86_400 + 3L * 3_600, first.remainingSeconds)
        assertEquals(
            "https://mooc1-api.chaoxing.com/mooc-ans/android/mtaskmsgspecial?taskrefId=1001&courseId=2001&clazzId=3001",
            first.sourceURL
        )
        assertFalse(first.isExam)

        val second = tasks[1]
        assertEquals(1002L, second.taskRefID)
        assertEquals(ChaoxingTaskStatus.IN_PROGRESS, second.status)
        assertTrue(second.status.isStudentActionDone)
        assertNull(second.remainingSeconds)
    }

    @Test
    fun parseExamsExtractsFields() {
        val html = """
            <ul>
              <li data="/exam-ans/exam/phone/task-exam?taskrefId=5001&amp;courseId=2001">
                <div class="tit" aria-label='考试名称：信号与系统期中测试;
                  考试状态：未交;
                  剩余时间：1天4小时30分钟
                '></div>
              </li>
              <li data="/exam-ans/exam/phone/task-exam?taskrefId=5002&courseId=2002">
                <div class="tit" aria-label='考试名称：大学英语期末; 考试状态：已完成; '></div>
              </li>
            </ul>
        """.trimIndent()
        val exams = ChaoxingClient.parseExams(html)
        assertEquals(2, exams.size)

        val first = exams[0]
        assertEquals(5001L, first.taskRefID)
        assertEquals(2001L, first.courseID)
        assertEquals("信号与系统期中测试", first.title)
        assertEquals(ChaoxingTaskStatus.NOT_STARTED, first.status)
        assertEquals(86_400L + 4L * 3_600 + 30L * 60, first.remainingSeconds)
        assertEquals(
            "https://mooc1-api.chaoxing.com/exam-ans/exam/phone/task-exam?taskrefId=5001&courseId=2001",
            first.sourceURL
        )
        assertTrue(first.isExam)

        val second = exams[1]
        assertEquals(5002L, second.taskRefID)
        assertEquals(ChaoxingTaskStatus.COMPLETED, second.status)
        assertTrue(second.status.isStudentActionDone)
        assertNull(second.remainingSeconds)
    }

    @Test
    fun parseCoursesKeepsTripleOrderingAndRetired() {
        val json = """
            {
              "result": 1,
              "channelList": [
                {
                  "content": {
                    "id": 153050293,
                    "cpi": 500602665,
                    "name": "2026-2027-1-通信",
                    "course": {
                      "data": [{ "id": 244459960, "name": "信号与系统" }]
                    }
                  }
                },
                {
                  "content": {
                    "id": 888,
                    "cpi": 999,
                    "name": "已结课班级",
                    "isretire": 1,
                    "course": {
                      "data": [{ "id": 777, "name": "" }]
                    }
                  }
                },
                {
                  "content": {
                    "id": 0,
                    "cpi": 999,
                    "name": "无效三元组",
                    "course": { "data": [{ "id": 123, "name": "无效课" }] }
                  }
                }
              ]
            }
        """.trimIndent()
        val courses = ChaoxingClient.parseCourses(json)
        assertEquals(2, courses.size)

        // 三元组不错位：clazzId=content.id, courseId=course.data[0].id, personId=content.cpi
        assertEquals(153050293L, courses[0].clazzID)
        assertEquals(244459960L, courses[0].courseID)
        assertEquals(500602665L, courses[0].personID)
        assertEquals("信号与系统", courses[0].courseName)
        assertFalse(courses[0].isRetired)
        assertEquals(
            "https://mooc1-2.chaoxing.com/visit/stucoursemiddle?courseid=244459960&clazzid=153050293&vc=1&cpi=500602665",
            courses[0].coursePageURL
        )

        assertEquals("已结课班级", courses[1].courseName)
        assertTrue(courses[1].isRetired)
    }

    @Test
    fun parseTaskPointsCountsOnlyLeafChapters() {
        // 1. 缺失「待完成任务点」区块 -> 0
        val emptyResult = ChaoxingClient.parseTaskPoints("<html><title>信号与系统-首页</title></html>")
        assertEquals(0, emptyResult.pendingTotal)
        assertTrue(emptyResult.leaves.isEmpty())

        // 2. 混合结构（父层有汇总计数但有更深子节点时跳过；无 jobCount 的节点不误吸后续计数）
        val nestedHTML = """
            <span class="charter">待完成任务点</span>
            <div class="timeline">
              <div class="units">
                <h2 class="levelfirst clearfix">
                  <span class="chapterNumber">第2章</span>
                  <span class="articlename" title="信号分析"></span>
                </h2>
                <div class="leveltwo">
                  <span class="chapterNumber">2.1</span>
                  <span class="articlename" title="LTI系统响应"></span>
                  <input type="hidden" value="2" class="knowledgeJobCount"/>
                </div>
                <div class="leveltwo">
                  <span class="chapterNumber">2.2</span>
                  <span class="articlename" title="频域分析"></span>
                  <input type="hidden" value="3" class="knowledgeJobCount"/>
                  <div class="levelthree">
                    <span class="chapterNumber">2.2.1</span>
                    <span class="articlename" title="频率响应"></span>
                    <input type="hidden" value="1" class="knowledgeJobCount"/>
                  </div>
                  <div class="levelthree">
                    <span class="chapterNumber">2.2.2</span>
                    <span class="articlename" title="滤波器"></span>
                    <input type="hidden" value="2" class="knowledgeJobCount"/>
                  </div>
                </div>
              </div>
              <div class="units">
                <h2 class="levelfirst clearfix">
                  <span class="chapterNumber">第3章</span>
                  <span class="articlename" title="拉普拉斯变换"></span>
                  <input type="hidden" value="4" class="knowledgeJobCount"/>
                </h2>
                <div class="leveltwo">
                  <span class="chapterNumber">3.1</span>
                  <span class="articlename" title="已完成小节"></span>
                </div>
                <div class="leveltwo">
                  <span class="chapterNumber">3.2</span>
                  <span class="articlename" title="收敛域"></span>
                  <input type="hidden" value="4" class="knowledgeJobCount"/>
                </div>
              </div>
            </div>
        """.trimIndent()
        val parsed = ChaoxingClient.parseTaskPoints(nestedHTML)
        assertEquals(2 + 1 + 2 + 4, parsed.pendingTotal)
        assertEquals(listOf("2.1", "2.2.1", "2.2.2", "3.2"), parsed.leaves.map { it.chapterNumber })
        assertEquals(listOf(2, 1, 2, 4), parsed.leaves.map { it.pendingCount })
    }

    @Test
    fun taskStatusMapping() {
        assertEquals(ChaoxingTaskStatus.NOT_STARTED, ChaoxingTaskStatus.parse("未提交"))
        assertEquals(ChaoxingTaskStatus.NOT_STARTED, ChaoxingTaskStatus.parse("未交"))
        assertEquals(ChaoxingTaskStatus.IN_PROGRESS, ChaoxingTaskStatus.parse("待批阅"))
        assertEquals(ChaoxingTaskStatus.COMPLETED, ChaoxingTaskStatus.parse("已批阅"))
        assertEquals(ChaoxingTaskStatus.COMPLETED, ChaoxingTaskStatus.parse("已完成"))
        assertEquals(ChaoxingTaskStatus.COMPLETED, ChaoxingTaskStatus.parse("已结束"))
        assertEquals(ChaoxingTaskStatus.UNKNOWN, ChaoxingTaskStatus.parse("其他"))
        assertFalse(ChaoxingTaskStatus.NOT_STARTED.isStudentActionDone)
        assertTrue(ChaoxingTaskStatus.IN_PROGRESS.isStudentActionDone)
        assertTrue(ChaoxingTaskStatus.COMPLETED.isStudentActionDone)
        assertFalse(ChaoxingTaskStatus.UNKNOWN.isStudentActionDone)
    }

    @Test
    fun cookieHelperExtractsByPriorityAndParsesPastedHeader() {
        val now = 1_797_200_000_000L
        val passportJSESSION = ChaoxingCookie(
            name = "JSESSIONID",
            value = "passport-session",
            domain = "passport2.chaoxing.com"
        )
        val moocJSESSION = ChaoxingCookie(
            name = "JSESSIONID",
            value = "mooc-session",
            domain = "mooc1-api.chaoxing.com"
        )
        val uidCookie = ChaoxingCookie(
            name = "_uid",
            value = "12345678",
            domain = ".chaoxing.com"
        )
        val unrelated = ChaoxingCookie(
            name = "other",
            value = "abc",
            domain = ".example.com"
        )
        val expiredUID = ChaoxingCookie(
            name = "_uid",
            value = "expired",
            domain = "passport2.chaoxing.com",
            expiresAt = now - 1000L
        )

        val session = ChaoxingCookieHelper.extractSession(
            listOf(passportJSESSION, moocJSESSION, uidCookie, unrelated, expiredUID),
            now
        )
        assertNotNull(session)
        assertEquals("12345678", session!!.uid)
        assertTrue(session.cookieHeader.contains("JSESSIONID=mooc-session"))
        assertFalse(session.cookieHeader.contains("other=abc"))
        // 域名优先级：mooc1-api(6) 高于 passport2(1)
        assertEquals(6, ChaoxingCookieHelper.priorityOf("mooc1-api.chaoxing.com"))
        assertTrue(ChaoxingCookieHelper.isChaoxingDomain(".chaoxing.com"))
        assertFalse(ChaoxingCookieHelper.isChaoxingDomain("evilchaoxing.com"))

        val pasted = ChaoxingCookieHelper.parsePastedCookieHeader(
            "Cookie: \"_uid=987654; vc3=xyz\nUID=987654\""
        )
        assertNotNull(pasted)
        assertEquals("987654", pasted!!.uid)
        assertEquals("_uid=987654; vc3=xyz; UID=987654", pasted.cookieHeader)
        assertNull(ChaoxingCookieHelper.parsePastedCookieHeader("vc3=only_no_uid"))

        val made = ChaoxingCookieHelper.makeHTTPCookies("_uid=987654; vc3=xyz")
        assertEquals(2, made.size)
        assertEquals(".chaoxing.com", made[0].domain)
        assertEquals("_uid", made[0].name)
        assertEquals("987654", made[0].value)
        assertFalse(made[0].hostOnly)
    }

    @Test
    fun mergePreservesManualItemsNotesAndCompletion() {
        val baseDate = 1_797_200_000_000L
        val manual = ScheduleItem(id = "manual-1", kind = ScheduleItemKind.EVENT, title = "班会", startDate = baseDate)
        val oldManualCompletedHW = ScheduleItem(
            id = "cx-work-1001",
            kind = ScheduleItemKind.HOMEWORK,
            title = "旧作业",
            courseName = "高等数学",
            note = "我的笔记",
            isCompleted = true,
            manualCompleted = true,
            source = ScheduleItemSource.CHAOXING,
            externalID = "work:1001"
        )
        val oldClearedCourse = ScheduleItem(
            id = "cx-course-244-153",
            kind = ScheduleItemKind.ONLINE_STUDY,
            title = "概率论 任务点",
            courseName = "概率论",
            remainingTaskCount = 5,
            isCompleted = false,
            source = ScheduleItemSource.CHAOXING,
            externalID = "course:244-153"
        )

        val tasks = listOf(
            ChaoxingRawTask(
                taskRefID = 1001,
                courseID = 2001,
                title = "第3章习题",
                courseName = "高等数学",
                rawStatus = "未提交",
                status = ChaoxingTaskStatus.NOT_STARTED,
                remainingSeconds = 3600L * 5,
                sourceURL = "https://mooc1-api.chaoxing.com/work/1001",
                isExam = false
            ),
            ChaoxingRawTask(
                taskRefID = 1002,
                courseID = 2001,
                title = "第4章习题",
                courseName = "高等数学",
                rawStatus = "待批阅",
                status = ChaoxingTaskStatus.IN_PROGRESS,
                remainingSeconds = null,
                sourceURL = "https://mooc1-api.chaoxing.com/work/1002",
                isExam = false
            )
        )
        val exams = listOf(
            ChaoxingRawTask(
                taskRefID = 5001,
                courseID = 244,
                title = "概率论阶段考",
                courseName = "概率论阶段考",
                rawStatus = "未交",
                status = ChaoxingTaskStatus.NOT_STARTED,
                remainingSeconds = 86_400L,
                sourceURL = "https://mooc1-api.chaoxing.com/exam/5001",
                isExam = true
            )
        )
        val courses = listOf(
            ChaoxingCourseProgress(
                courseID = 244,
                clazzID = 153,
                personID = 901,
                courseName = "概率论",
                clazzName = "2026秋",
                isRetired = false,
                pendingTaskPoints = 0,
                leaves = emptyList()
            ),
            ChaoxingCourseProgress(
                courseID = 2001,
                clazzID = 3001,
                personID = 902,
                courseName = "高等数学",
                clazzName = "高数1班",
                isRetired = false,
                pendingTaskPoints = 13,
                leaves = emptyList()
            )
        )

        val merged = ChaoxingSyncEngine.merge(
            existing = listOf(manual, oldManualCompletedHW, oldClearedCourse),
            homework = tasks,
            exams = exams,
            courses = courses,
            measuredAt = baseDate,
            tasksSucceeded = true,
            coursesSucceeded = true
        )

        // 手动条目保留
        assertTrue(merged.any { it.id == "manual-1" })

        // 手动完成不回退，且保留笔记、写入相对基准
        val hw1001 = merged.first { it.externalID == "work:1001" }
        assertTrue(hw1001.isCompleted && hw1001.manualCompleted)
        assertEquals("我的笔记", hw1001.note)
        assertEquals(baseDate, hw1001.deadlineAnchor)
        assertEquals(3600L * 5, hw1001.remainingSecondsAtSync)
        assertEquals(baseDate + 3600L * 5 * 1000L, hw1001.resolvedDeadline)

        // 待批阅视为学生侧完成
        val hw1002 = merged.first { it.externalID == "work:1002" }
        assertTrue(hw1002.isCompleted)
        assertEquals("待批阅", hw1002.remoteStatusText)

        // 考试通过 courseID 回填课程名
        val exam5001 = merged.first { it.externalID == "exam:5001" }
        assertEquals(ScheduleItemKind.ONLINE_EXAM, exam5001.kind)
        assertEquals("概率论", exam5001.courseName)

        // 课程任务点汇总为 1 条，不拆分叶子
        val mathCourse = merged.first { it.externalID == "course:2001-3001" }
        assertEquals(ScheduleItemKind.ONLINE_STUDY, mathCourse.kind)
        assertEquals(13, mathCourse.remainingTaskCount)
        assertFalse(mathCourse.isCompleted)

        // 任务点归零后自动标为已完成
        val probCourse = merged.first { it.externalID == "course:244-153" }
        assertTrue(probCourse.isCompleted)
        assertEquals(0, probCourse.remainingTaskCount)

        // 失败时保留旧缓存
        val keptOnFail = ChaoxingSyncEngine.merge(
            existing = merged,
            homework = emptyList(),
            exams = emptyList(),
            courses = emptyList(),
            measuredAt = baseDate + 600_000L,
            tasksSucceeded = false,
            coursesSucceeded = false
        )
        assertEquals(merged.size, keptOnFail.size)
    }

    @Test
    fun autoSyncThrottleAndManualDeadlinePreservation() {
        val now = 1_797_300_000_000L
        assertTrue(ChaoxingSyncEngine.shouldAutoSync(null, now))
        assertFalse(ChaoxingSyncEngine.shouldAutoSync(now - 59L * 60 * 1000, now))
        assertTrue(ChaoxingSyncEngine.shouldAutoSync(now - 60L * 60 * 1000, now))

        val customDeadline = now + 48L * 3600 * 1000
        val manualDDLTask = ScheduleItem(
            id = "cx-work-2001",
            kind = ScheduleItemKind.HOMEWORK,
            title = "定制截止时间作业",
            courseName = "高等数学",
            deadline = customDeadline,
            manualDeadline = true,
            source = ScheduleItemSource.CHAOXING,
            externalID = "work:2001"
        )
        val clearedDDLTask = ScheduleItem(
            id = "cx-work-2002",
            kind = ScheduleItemKind.HOMEWORK,
            title = "用户主动清空截止时间",
            courseName = "高等数学",
            deadline = null,
            manualDeadline = true,
            source = ScheduleItemSource.CHAOXING,
            externalID = "work:2002"
        )
        val autoDDLTask = ScheduleItem(
            id = "cx-work-2003",
            kind = ScheduleItemKind.HOMEWORK,
            title = "跟随远端作业",
            courseName = "高等数学",
            deadline = now + 3600L * 1000,
            manualDeadline = false,
            source = ScheduleItemSource.CHAOXING,
            externalID = "work:2003"
        )

        val remoteTasks = listOf(
            ChaoxingRawTask(
                taskRefID = 2001,
                courseID = 1,
                title = "定制截止时间作业",
                courseName = "高等数学",
                rawStatus = "未提交",
                status = ChaoxingTaskStatus.NOT_STARTED,
                remainingSeconds = 7200,
                sourceURL = "https://mooc1-api.chaoxing.com/work/2001",
                isExam = false
            ),
            ChaoxingRawTask(
                taskRefID = 2002,
                courseID = 1,
                title = "用户主动清空截止时间",
                courseName = "高等数学",
                rawStatus = "未提交",
                status = ChaoxingTaskStatus.NOT_STARTED,
                remainingSeconds = 7200,
                sourceURL = "https://mooc1-api.chaoxing.com/work/2002",
                isExam = false
            ),
            ChaoxingRawTask(
                taskRefID = 2003,
                courseID = 1,
                title = "跟随远端作业",
                courseName = "高等数学",
                rawStatus = "未提交",
                status = ChaoxingTaskStatus.NOT_STARTED,
                remainingSeconds = 10800,
                sourceURL = "https://mooc1-api.chaoxing.com/work/2003",
                isExam = false
            )
        )

        val merged = ChaoxingSyncEngine.merge(
            existing = listOf(manualDDLTask, clearedDDLTask, autoDDLTask),
            homework = remoteTasks,
            exams = emptyList(),
            courses = emptyList(),
            measuredAt = now,
            tasksSucceeded = true,
            coursesSucceeded = true
        )

        val item2001 = merged.first { it.externalID == "work:2001" }
        assertTrue(item2001.manualDeadline)
        assertEquals(customDeadline, item2001.resolvedDeadline)

        val item2002 = merged.first { it.externalID == "work:2002" }
        assertTrue(item2002.manualDeadline)
        assertNull(item2002.resolvedDeadline)

        val item2003 = merged.first { it.externalID == "work:2003" }
        assertFalse(item2003.manualDeadline)
        assertEquals(now + 10800L * 1000, item2003.resolvedDeadline)
    }

    @Test
    fun urlsRequireCompleteTriple() {
        assertNull(ChaoxingURLs.coursePageURL(0, 1, 1))
        assertNull(ChaoxingURLs.coursePageURL(1, 0, 1))
        assertNull(ChaoxingURLs.coursePageURL(1, 1, 0))
        assertEquals(
            "https://mooc1-2.chaoxing.com/visit/stucoursemiddle?courseid=1&clazzid=2&vc=1&cpi=3",
            ChaoxingURLs.coursePageURL(1, 2, 3)
        )
    }

    @Test
    fun storeRoundTripsSnapshotAndHandlesMissingFields() {
        val file = tempFolder.newFile("chaoxing-state.json")
        file.writeText("{}")
        val store = ChaoxingStore(file)

        assertNull(store.snapshot("acc"))
        val snapshot = ChaoxingAccountSnapshot(
            syncedAt = 1_797_200_000_000L,
            courses = listOf(
                ChaoxingCourseProgress(
                    courseID = 244,
                    clazzID = 153,
                    personID = 901,
                    courseName = "概率论",
                    clazzName = "2026秋",
                    isRetired = false,
                    pendingTaskPoints = 5,
                    leaves = listOf(
                        com.xatune.app.model.ChaoxingTaskPointLeaf("2.1", "LTI系统响应", 2)
                    )
                )
            ),
            warnings = listOf("高数：任务点读取失败"),
            accountHint = "hint"
        )
        store.save("acc", snapshot)
        assertEquals(snapshot, ChaoxingStore(file).snapshot("acc"))

        store.clear("acc")
        assertNull(ChaoxingStore(file).snapshot("acc"))

        // 缺失字段的旧 JSON 不应产生 null 列表
        file.writeText("""{"old":{"syncedAt":1797200000000}}""")
        val old = ChaoxingStore(file).snapshot("old")
        assertEquals(ChaoxingAccountSnapshot(syncedAt = 1_797_200_000_000L), old)
    }

    @Test
    fun inMemoryCredentialVaultStoresAndClearsCookie() {
        val vault = InMemoryChaoxingCredentialVault()
        assertNull(vault.cookie("acc"))
        vault.saveCookie("acc", "_uid=1; vc3=2")
        assertEquals("_uid=1; vc3=2", vault.cookie("acc"))
        vault.saveCookie("acc", "")
        assertNull(vault.cookie("acc"))
        vault.saveCookie("acc", "_uid=1")
        vault.clearCookie("acc")
        assertNull(vault.cookie("acc"))
    }
}

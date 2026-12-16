package com.xatune.app

import com.xatune.app.data.ChaoxingCookieHelper
import com.xatune.app.data.ChaoxingParser
import com.xatune.app.data.ChaoxingSyncEngine
import com.xatune.app.model.*
import org.junit.Assert.*
import org.junit.Test
import java.time.ZonedDateTime

class ChaoxingTest {
    @Test
    fun parseRemainingHandlesValidEmptyAndZeroInputs() {
        assertNull(ChaoxingParser.parseRemainingSeconds(null))
        assertNull(ChaoxingParser.parseRemainingSeconds(""))
        assertNull(ChaoxingParser.parseRemainingSeconds("已结束"))
        assertEquals(
            (2 * 86_400 + 3 * 3_600 + 15 * 60).toDouble(),
            ChaoxingParser.parseRemainingSeconds("2天3小时15分钟")!!,
            0.01
        )
        assertEquals((45 * 60).toDouble(), ChaoxingParser.parseRemainingSeconds("45分钟")!!, 0.01)
        assertEquals((5 * 3_600).toDouble(), ChaoxingParser.parseRemainingSeconds("5小时")!!, 0.01)
    }

    @Test
    fun parseHomeworkDecodesEntitiesTrimsBookBracketsAndMapsStatus() {
        val html = """
            <ul>
              <li data="https://mooc1-api.chaoxing.com/mooc-ans/android/mtaskmsgspecial?courseId=101&amp;taskrefId=501"
                  aria-label="作业名称第1章&amp;练习作业状态未提交所属课程《数据结构》剩余时间1天2小时30分钟"></li>
              <li data="https://mooc1-api.chaoxing.com/mooc-ans/android/mtaskmsgspecial?courseId=102&taskrefId=502"
                  aria-label="作业名称实验报告作业状态待批阅所属课程《操作系统》"></li>
            </ul>
        """.trimIndent()
        val parsed = ChaoxingParser.parseHomework(html)
        assertEquals(2, parsed.size)

        val w1 = parsed[0]
        assertEquals(501L, w1.taskRefId)
        assertEquals(101L, w1.courseId)
        assertEquals("第1章&练习", w1.title)
        assertEquals("数据结构", w1.courseName)
        assertEquals(ChaoxingTaskStatus.NOT_STARTED, w1.status)
        assertFalse(w1.status.isStudentActionDone)
        assertEquals((86_400 + 2 * 3_600 + 30 * 60).toDouble(), w1.remainingSeconds!!, 0.01)
        assertEquals("https://mooc1-api.chaoxing.com/mooc-ans/android/mtaskmsgspecial?courseId=101&taskrefId=501", w1.sourceUrl)

        val w2 = parsed[1]
        assertEquals(ChaoxingTaskStatus.IN_PROGRESS, w2.status)
        assertTrue(w2.status.isStudentActionDone)
        assertNull(w2.remainingSeconds)
    }

    @Test
    fun parseExamsParsesMultiLineSingleQuotesAndPrefixesUrl() {
        val html = """
            <ul>
              <li data="/exam-ans/exam/phone/task-exam?courseId=88&amp;taskrefId=901"
                  aria-label='考试名称：期中测验;
                  考试状态：未交;
                  剩余时间：12小时30分钟'></li>
              <li data="/exam-ans/exam/phone/task-exam?courseId=89&taskrefId=902"
                  aria-label='考试名称：期末考; 考试状态：已完成; '></li>
            </ul>
        """.trimIndent()
        val parsed = ChaoxingParser.parseExams(html)
        assertEquals(2, parsed.size)
        assertTrue(parsed[0].isExam)
        assertEquals(901L, parsed[0].taskRefId)
        assertEquals(88L, parsed[0].courseId)
        assertEquals("期中测验", parsed[0].title)
        assertEquals(ChaoxingTaskStatus.NOT_STARTED, parsed[0].status)
        assertEquals("https://mooc1-api.chaoxing.com/exam-ans/exam/phone/task-exam?courseId=88&taskrefId=901", parsed[0].sourceUrl)
        assertEquals(ChaoxingTaskStatus.COMPLETED, parsed[1].status)
    }

    @Test
    fun parseCoursesUsesContentStateForRetiredAndIgnoresIsretireOrEnddate() {
        val json = """
            {
              "channelList": [
                {"cpi":200,"content":{"id":10,"name":"默认班","state":0,"isretire":1,"course":{"data":[{"id":1,"name":"高等数学","enddate":1700000000000}]}}},
                {"content":{"id":11,"cpi":201,"name":"结课班名","state":1,"isretire":0,"course":{"data":[{"id":2,"name":""}]}}},
                {"content":{"id":0,"cpi":202,"name":"无效","state":0,"course":{"data":[{"id":3,"name":"无效课"}]}}}
              ]
            }
        """.trimIndent()
        val courses = ChaoxingParser.parseCourses(json)
        assertEquals(2, courses.size)
        assertEquals("高等数学", courses[0].courseName)
        assertFalse(courses[0].isRetired)
        assertEquals(200L, courses[0].personId)
        assertEquals("https://mooc1-2.chaoxing.com/visit/stucoursemiddle?courseid=1&clazzid=10&vc=1&cpi=200", courses[0].coursePageUrl)
        assertTrue(courses[1].isRetired)
        assertEquals("结课班名", courses[1].courseName)
    }

    @Test
    fun parseTaskPointsFiltersParentSummariesAndGuardsCompletedSiblings() {
        assertEquals(0 to emptyList<ChaoxingTaskPointLeaf>(), ChaoxingParser.parseTaskPoints("<html>无任务点</html>"))

        val html = """
            <div>待完成任务点</div>
            <div class="units">
              <div class="levelfirst"><span class="chapterNumber">2</span><span class="articlename" title="第2章"></span>
                <input type="hidden" value="5" class="knowledgeJobCount"/></div>
              <div class="leveltwo"><span class="chapterNumber">2.1</span><span class="articlename" title="第一节"></span>
                <input type="hidden" value="2" class="knowledgeJobCount"/></div>
              <div class="leveltwo"><span class="chapterNumber">2.2</span><span class="articlename" title="第二节"></span>
                <input type="hidden" value="3" class="knowledgeJobCount"/></div>
              <div class="levelthree"><span class="chapterNumber">2.2.1</span><span class="articlename" title="子节A"></span>
                <input type="hidden" value="1" class="knowledgeJobCount"/></div>
              <div class="levelthree"><span class="chapterNumber">2.2.2</span><span class="articlename" title="子节B"></span>
                <input type="hidden" value="2" class="knowledgeJobCount"/></div>
            </div>
            <div class="units">
              <div class="levelfirst"><span class="chapterNumber">3</span><span class="articlename" title="第3章"></span>
                <input type="hidden" value="4" class="knowledgeJobCount"/></div>
              <div class="leveltwo"><span class="chapterNumber">3.1</span><span class="articlename" title="已完成小节"></span></div>
              <div class="leveltwo"><span class="chapterNumber">3.2</span><span class="articlename" title="待学小节"></span>
                <input type="hidden" value="4" class="knowledgeJobCount"/></div>
            </div>
        """.trimIndent()
        val (total, leaves) = ChaoxingParser.parseTaskPoints(html)
        assertEquals(9, total)
        assertEquals(listOf("2.1", "2.2.1", "2.2.2", "3.2"), leaves.map { it.chapterNumber })
    }

    @Test
    fun cookieHelperRespectsDomainPriorityAndParsesPastedCookie() {
        val session = ChaoxingCookieHelper.extractSession(
            listOf(
                ChaoxingCookieRecord("JSESSIONID", "old-passport", "passport2.chaoxing.com"),
                ChaoxingCookieRecord("JSESSIONID", "api-session", "mooc1-api.chaoxing.com"),
                ChaoxingCookieRecord("_uid", "123456", ".chaoxing.com"),
                ChaoxingCookieRecord("other", "ignored", "example.com")
            )
        )
        assertNotNull(session)
        assertEquals("123456", session!!.second)
        assertTrue(session.first.contains("JSESSIONID=api-session"))
        assertFalse(session.first.contains("example.com"))
        assertFalse(session.first.contains("other="))

        val pasted = ChaoxingCookieHelper.parsePastedCookieHeader("Cookie: \"_uid=9988; fid=100\nJSESSIONID=abc\"")
        assertNotNull(pasted)
        assertEquals("9988", pasted!!.second)
        assertEquals("_uid=9988; fid=100; JSESSIONID=abc", pasted.first)
        assertNull(ChaoxingCookieHelper.parsePastedCookieHeader("fid=100; JSESSIONID=abc"))
    }

    @Test
    fun mergeEngineHonorsManualFlagsBackfillsExamsAggregatesCoursesAndAutoSyncThrottle() {
        val measured = ZonedDateTime.of(2026, 12, 14, 10, 0, 0, 0, SchoolZone).toInstant().toEpochMilli()
        assertTrue(ChaoxingSyncEngine.shouldAutoSync(null, measured))
        assertFalse(ChaoxingSyncEngine.shouldAutoSync(measured - 59 * 60_000L, measured))
        assertTrue(ChaoxingSyncEngine.shouldAutoSync(measured - 60 * 60_000L, measured))

        val customDdl = measured + 5 * 86_400_000L
        val existing = listOf(
            ScheduleItem(id = "manual-1", kind = ScheduleItemKind.EVENT, title = "手动日程", source = ScheduleItemSource.MANUAL),
            ScheduleItem(
                id = "cx-work-1",
                kind = ScheduleItemKind.HOMEWORK,
                title = "作业1",
                note = "用户备注",
                isCompleted = true,
                manualCompleted = true,
                deadlineMillis = customDdl,
                manualDeadline = true,
                source = ScheduleItemSource.CHAOXING,
                externalId = "work:1"
            ),
            ScheduleItem(
                id = "cx-work-cleared",
                kind = ScheduleItemKind.HOMEWORK,
                title = "被清空截止时间",
                deadlineMillis = null,
                manualDeadline = true,
                source = ScheduleItemSource.CHAOXING,
                externalId = "work:2"
            ),
            ScheduleItem(
                id = "cx-course-10-20",
                kind = ScheduleItemKind.ONLINE_STUDY,
                title = "旧课程 任务点",
                remainingTaskCount = 5,
                source = ScheduleItemSource.CHAOXING,
                externalId = "course:10-20"
            )
        )

        val homework = listOf(
            ChaoxingRawTask(1L, 100L, "作业1", "高数", "未提交", ChaoxingTaskStatus.NOT_STARTED, 3600.0, "u1", false),
            ChaoxingRawTask(2L, 100L, "被清空截止时间", "高数", "未提交", ChaoxingTaskStatus.NOT_STARTED, 7200.0, "u2", false),
            ChaoxingRawTask(3L, 100L, "作业3", "高数", "待批阅", ChaoxingTaskStatus.IN_PROGRESS, null, "u3", false)
        )
        val exams = listOf(
            ChaoxingRawTask(9L, 300L, "期中考试", "期中考试", "未交", ChaoxingTaskStatus.NOT_STARTED, 86400.0, "e1", true)
        )
        val courses = listOf(
            ChaoxingCourseProgress(courseId = 10L, clazzId = 20L, personId = 1L, courseName = "旧课程", isRetired = false, pendingTaskPoints = 0, pendingLeaves = emptyList()),
            ChaoxingCourseProgress(courseId = 300L, clazzId = 400L, personId = 1L, courseName = "离散数学", isRetired = false, pendingTaskPoints = 13, pendingLeaves = emptyList())
        )

        val merged = ChaoxingSyncEngine.merge(existing, homework, exams, courses, tasksSucceeded = true, coursesSucceeded = true, measuredAtMillis = measured)
        assertTrue(merged.any { it.id == "manual-1" })

        val w1 = merged.first { it.externalId == "work:1" }
        assertTrue(w1.isCompleted)
        assertTrue(w1.manualCompleted)
        assertEquals("用户备注", w1.note)
        assertEquals(customDdl, w1.resolvedDeadlineMillis)

        val w2 = merged.first { it.externalId == "work:2" }
        assertNull(w2.resolvedDeadlineMillis)
        assertTrue(w2.manualDeadline)

        val w3 = merged.first { it.externalId == "work:3" }
        assertTrue(w3.isCompleted)

        val examItem = merged.first { it.externalId == "exam:9" }
        assertEquals("离散数学", examItem.courseName)
        assertEquals(measured + 86_400_000L, examItem.resolvedDeadlineMillis)

        val clearedCourse = merged.first { it.externalId == "course:10-20" }
        assertTrue(clearedCourse.isCompleted)
        assertEquals(0, clearedCourse.remainingTaskCount)

        val pendingCourse = merged.first { it.externalId == "course:300-400" }
        assertEquals(ScheduleItemKind.ONLINE_STUDY, pendingCourse.kind)
        assertEquals(13, pendingCourse.remainingTaskCount)

        // Silent anchor refresh during manualDeadline == true preserves user deadline while keeping syncedChaoxingDeadlineMillis fresh
        assertEquals(measured, w1.deadlineAnchorMillis)
        assertEquals(3600.0, w1.remainingSecondsAtSync!!, 0.01)
        assertEquals(measured + 3_600_000L, w1.syncedChaoxingDeadlineMillis)
        assertEquals(customDdl, w1.resolvedDeadlineMillis)

        // Failure retains old cached items
        val retained = ChaoxingSyncEngine.merge(merged, emptyList(), emptyList(), emptyList(), tasksSucceeded = false, coursesSucceeded = false, measuredAtMillis = measured)
        assertEquals(merged.map { it.id }.toSet(), retained.map { it.id }.toSet())
    }

    @Test
    fun classifyCoursesFiltersByTimetableActiveTasksManualOverridesAndRetired() {
        val c1 = ChaoxingCourseInfo(1L, 10L, 100L, "1班", "数据结构(A)", isRetired = false)
        val c2 = ChaoxingCourseInfo(2L, 20L, 100L, "1班", "计算机网络", isRetired = false)
        val c3 = ChaoxingCourseInfo(3L, 30L, 100L, "1班", "旧学期课", isRetired = false)
        val c4 = ChaoxingCourseInfo(4L, 40L, 100L, "1班", "已结课课程", isRetired = true)

        val reasons = ChaoxingSyncEngine.classifyCourses(
            courses = listOf(c1, c2, c3, c4),
            timetableCourseNames = listOf("数据结构（A）"),
            activeTaskCourseIds = setOf(2L),
            trackedCourseIds = setOf(c4.id),
            excludedCourseIds = setOf(c2.id)
        )
        assertEquals(ChaoxingCourseSyncReason.CURRENT_TIMETABLE, reasons[c1.id])
        assertEquals(ChaoxingCourseSyncReason.EXCLUDED, reasons[c2.id])
        assertEquals(ChaoxingCourseSyncReason.INACTIVE_HISTORY, reasons[c3.id])
        assertEquals(ChaoxingCourseSyncReason.PINNED, reasons[c4.id])
    }

    @Test
    fun parseCourseActivitiesAndMergeGroupTasksAndDiscussions() {
        val now = ZonedDateTime.of(2026, 12, 16, 12, 0, 0, 0, SchoolZone).toInstant().toEpochMilli()
        val futureEnd = now + 2 * 86_400_000L
        val recentPastEnd = now - 2 * 86_400_000L
        val oldPastEnd = now - 10 * 86_400_000L
        val course = ChaoxingCourseInfo(101L, 201L, 301L, "1班", "软件工程", isRetired = false)
        val json = """
            {
              "result": 1,
              "data": {
                "activeList": [
                  {"id": 5001, "activeType": 35, "nameOne": "期末分组项目", "status": 1, "endTime": $futureEnd},
                  {"id": 5002, "activeType": 5, "nameOne": "架构讨论", "status": 1, "endTime": $recentPastEnd},
                  {"id": 5003, "activeType": 5, "nameOne": "很久以前的讨论", "status": 2, "endTime": $oldPastEnd},
                  {"id": 5004, "activeType": 2, "nameOne": "签到", "status": 1}
                ]
              }
            }
        """.trimIndent()
        val activities = ChaoxingParser.parseCourseActivities(
            jsonText = json,
            courseId = course.courseId,
            clazzId = course.clazzId,
            courseName = course.courseName,
            fid = "1000",
            personId = course.personId
        )
        assertEquals(3, activities.size)
        assertEquals(ChaoxingActivityKind.GROUP_TASK, activities[0].kind)
        assertEquals(ChaoxingActivityKind.TOPIC_DISCUSS, activities[1].kind)
        assertEquals(ChaoxingTaskStatus.COMPLETED, activities[2].status)

        val merged = ChaoxingSyncEngine.merge(
            existingItems = emptyList(),
            homework = emptyList(),
            exams = emptyList(),
            courses = emptyList(),
            tasksSucceeded = true,
            coursesSucceeded = true,
            measuredAtMillis = now,
            activities = activities,
            activitiesSucceeded = true
        )
        // 5003 ended > 7 days ago and is newly discovered -> filtered out
        assertEquals(2, merged.size)
        val groupItem = merged.first { it.externalId == "group:5001" }
        assertEquals("分组任务", groupItem.displayTypeLabel)
        assertEquals("分组任务", groupItem.displayShortTypeLabel)
        assertEquals(futureEnd, groupItem.resolvedDeadlineMillis)

        val discussItem = merged.first { it.externalId == "discuss:5002" }
        assertEquals("主题讨论", discussItem.displayTypeLabel)
        assertEquals("主题讨论", discussItem.displayShortTypeLabel)
    }

    @Test
    fun parseGroupTaskStatusAndTopicDiscussUrl() {
        val submitted = """{"result":1,"data":{"taskGroupInfo":{"submitStatus":1,"ifMark":0}}}"""
        assertEquals(true to false, ChaoxingParser.parseGroupTaskSubmissionStatus(submitted))
        val marked = """{"result":1,"data":{"taskGroupInfo":{"submitStatus":1,"ifMarkGroup":1}}}"""
        assertEquals(true to true, ChaoxingParser.parseGroupTaskSubmissionStatus(marked))
        val notSubmitted = """{"result":1,"data":{"taskGroupInfo":{"submitStatus":0,"stusubnum":0},"pptUserAttend":{"status":0}}}"""
        assertEquals(false to false, ChaoxingParser.parseGroupTaskSubmissionStatus(notSubmitted))

        val baseUrl = ChaoxingURLs.REFERER_API + "bbscircle/topic?cpi=&id=99"
        val discussJson = """{"result":1,"data":{"topicV3Url":"$baseUrl"}}"""
        val url = ChaoxingParser.parseTopicDiscussUrl(discussJson, personId = 777L)
        assertEquals(ChaoxingURLs.REFERER_API + "bbscircle/topic?cpi=777&id=99", url)
    }
}

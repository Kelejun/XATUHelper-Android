package com.xatune.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xatune.app.model.ScheduleItem
import com.xatune.app.model.ScheduleItemKind
import com.xatune.app.model.SchoolZone
import com.xatune.app.ui.HelperViewModel
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.ZonedDateTime

@RunWith(AndroidJUnit4::class)
class ScheduleAndChaoxingDeviceTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private lateinit var model: HelperViewModel
    private val createdIds = mutableListOf<String>()

    @Before
    fun setUp() {
        check(BuildConfig.APPLICATION_ID.endsWith(".qa"))
        wakeQaDevice()
        compose.runOnUiThread {
            compose.activity.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (android.os.Build.VERSION.SDK_INT >= 27) {
                compose.activity.setShowWhenLocked(true)
                compose.activity.setTurnScreenOn(true)
            }
            model = ViewModelProvider(compose.activity)[HelperViewModel::class.java]
        }
        compose.waitUntil(10_000) { !model.state.value.starting && !model.state.value.busy }
        if (model.state.value.isStandalone) {
            compose.runOnIdle { model.leaveStandaloneMode() }
            compose.waitUntil(10_000) { !model.state.value.isStandalone && !model.state.value.busy }
        }
        if (model.state.value.account.isNotBlank()) {
            compose.runOnIdle { model.logout() }
            compose.waitUntil(10_000) { model.state.value.account.isBlank() && !model.state.value.busy }
        }
        compose.runOnIdle {
            model.state.value.scheduleItems
                .filter { it.title == "真机验证高数作业" || it.title == "真机自定义六级" }
                .forEach { model.deleteScheduleItem(it.id) }
        }
        compose.waitForIdle()
    }

    @After
    fun tearDown() {
        compose.runOnIdle {
            createdIds.forEach { model.deleteScheduleItem(it) }
            if (model.state.value.isStandalone) {
                model.leaveStandaloneMode()
            } else if (model.state.value.account.isNotBlank()) {
                model.logout()
            }
        }
    }

    @Test
    fun scheduleHubDdlBoardHomeCourseDetailExamAndSettingsWorkOnDevice() {
        // Enter demo campus mode so we have courses + official exams + full UI
        compose.waitUntil(15_000) { compose.onAllNodesWithTag("demo").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("demo").performScrollTo().performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("tab1").fetchSemanticsNodes().isNotEmpty() }

        // 1. Switch to Tab 1 and verify Timetable | Schedule hub segment
        compose.onNodeWithTag("tab1").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("hubSegmentSchedule").fetchSemanticsNodes().isNotEmpty() }

        // Check CourseDetailSheet has "为此课程添加作业 / DDL"
        compose.onNodeWithTag("hubSegmentTimetable").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("高等数学").fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithText("高等数学").onFirst().performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("courseAddHomeworkButton").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("courseAddHomeworkButton").assertIsDisplayed().performClick()

        // 2. Editor Sheet opened prefilled for HOMEWORK -> create a DDL item
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("scheduleEditorSheet").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("scheduleTitleInput").performTextInput("真机验证高数作业")
        compose.onNodeWithTag("scheduleEditorSave").performClick()
        compose.waitUntil(5_000) {
            model.state.value.scheduleItems.any { it.title == "真机验证高数作业" }
        }
        model.state.value.scheduleItems.firstOrNull { it.title == "真机验证高数作业" }?.let { createdIds.add(it.id) }

        // 3. Switch to Schedule -> DDL Board and verify item is displayed
        compose.onNodeWithTag("hubSegmentSchedule").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("scheduleScreen").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("scheduleMode_deadlines").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("ddlBoardList").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("真机验证高数作业").assertIsDisplayed()

        // 4. Verify HomeScreen renders "近期 DDL" card with the item
        compose.onNodeWithTag("tab0").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("home").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("近期 DDL").assertIsDisplayed()
        compose.onAllNodesWithText("真机验证高数作业").onFirst().assertIsDisplayed()

        // 5. Verify Exam screen supports adding a custom exam
        compose.onNodeWithTag("tab2").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("考试安排").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("考试安排").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("addExamButton").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("addExamButton").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("scheduleTitleInput").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("scheduleTitleInput").performTextInput("真机自定义六级")
        compose.onNodeWithTag("scheduleEditorSave").performClick()
        compose.waitUntil(5_000) {
            model.state.value.scheduleItems.any { it.title == "真机自定义六级" }
        }
        model.state.value.scheduleItems.firstOrNull { it.title == "真机自定义六级" }?.let { createdIds.add(it.id) }
        compose.onNodeWithText("真机自定义六级").assertIsDisplayed()

        // Back to Campus -> Settings -> 日程设置
        compose.onNodeWithContentDescription("返回").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithContentDescription("设置").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("设置").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("settings").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("settings").performScrollToNode(hasText("日程"))
        compose.onNodeWithText("日程").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("includeOnlineExamSwitch").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("includeOnlineExamSwitch").performClick()
        compose.waitForIdle()
        assertTrue(model.state.value.includeOnlineExamInNextExam)
        // Restore switch to false
        compose.onNodeWithTag("includeOnlineExamSwitch").performClick()
        compose.waitForIdle()
        assertFalse(model.state.value.includeOnlineExamInNextExam)
    }

    @Test
    fun standaloneModeExposesExamScheduleAndWidgets() {
        compose.waitUntil(15_000) { compose.onAllNodesWithTag("enterStandalone").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("enterStandalone").performScrollTo().performClick()
        compose.waitUntil(10_000) { model.state.value.isStandalone && !model.state.value.busy }

        // Standalone Home displays Exam card even when empty
        compose.waitUntil(5_000) { compose.onAllNodesWithText("考试安排").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("考试安排").assertIsDisplayed()

        // Standalone Settings displays 日程, 学习通同步, 提醒, 桌面小组件
        compose.onNodeWithTag("tab2").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("settings").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("settings").performScrollToNode(hasText("日程"))
        compose.onNodeWithText("日程").assertIsDisplayed()
        compose.onNodeWithTag("settings").performScrollToNode(hasText("学习通同步"))
        compose.onNodeWithText("学习通同步").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("chaoxingSyncScreen").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("未连接学习通").assertIsDisplayed()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("settings").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("settings").performScrollToNode(hasText("桌面小组件"))
        compose.onNodeWithText("桌面小组件").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("DDL 与待办").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("DDL 与待办").assertIsDisplayed()
        compose.onNodeWithText("考试倒计时").assertIsDisplayed()
    }
}

package com.xatune.app

import com.xatune.app.data.GraduateParser
import com.xatune.app.model.SchoolCalendar
import com.xatune.app.model.SemesterSpan
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class GraduateParserTest {
    @Test
    fun detectsLoginPageHiddenInputsAndAlertErrors() {
        val loginHtml = """
            <form method="post" action="login.aspx" id="Form1">
            <input type="hidden" name="__VIEWSTATE" id="__VIEWSTATE" value="/wEPDwULLTEyMzQ1+abc=" />
            <input type="hidden" value="DEF&amp;123" name="__EVENTVALIDATION" />
            <input name="ctl00${'$'}txtusername" type="text" id="ctl00_txtusername" />
            <img id="myCode" src="PageTemplate/NsoftPage/yzm/createyzm.aspx?id=123" />
            </form>
            <script>alert('验证码输入有误！');</script>
        """.trimIndent()

        assertTrue(GraduateParser.isLoginPage(loginHtml, "http://yjsy.xatu.edu.cn/pyxx/login.aspx"))
        assertFalse(
            GraduateParser.isLoginPage(
                "<html><body>Default</body></html>",
                "http://yjsy.xatu.edu.cn/pyxx/pygl/kbcx_xs.aspx"
            )
        )

        val hidden = GraduateParser.extractHiddenInputs(loginHtml)
        assertEquals(2, hidden.size)
        assertEquals("/wEPDwULLTEyMzQ1+abc=", hidden.first { it.first == "__VIEWSTATE" }.second)
        assertEquals("DEF&123", hidden.first { it.first == "__EVENTVALIDATION" }.second)
        assertEquals("验证码输入有误！", GraduateParser.extractLoginError(loginHtml))
    }

    @Test
    fun extractsTimetableFormAndParsesStackedCoursesWeekParityAndIgnoresUnscheduled() {
        val timetableHtml = """
            <form method="post" action="kbcx_xs.aspx?xh=2612310392T" id="form1">
            <input type="hidden" name="__VIEWSTATE" value="VS123" />
            <select name="ctl00${'$'}MainContent${'$'}ddlXQ" id="ddlXQ">
                <option value="2026-2027-1" selected="selected">2026-2027秋学期</option>
                <option value="2026-2027-2">2026-2027春学期</option>
            </select>
            <input type="submit" name="ctl00${'$'}MainContent${'$'}btnCX" value="查询" />
            <table>
                <tr><th></th><th>节次</th><th>星期一</th><th>星期二</th><th>星期三</th><th>星期四</th><th>星期五</th><th>星期六</th><th>星期日</th></tr>
                <tr>
                    <td rowspan="4">上午</td><td>1</td>
                    <td rowspan="4">课程:AI 辅助创意设计<br/>班级:设计2601<br/>(教2-410)<br/>3-8周:连续周 星期一 1-4节<br/>主讲教师:胡广锐</td>
                    <td rowspan="4">课程:设计方法<br/>(教4-312)<br/>2-8周:双周 星期二 1-4节<br/>主讲教师:丁西蓓</td>
                    <td rowspan="4">课程:设计概论<br/>(教2-411)<br/>9-12周:连续周 星期三 1-4节<br/>主讲教师:杨华<br/>课程:设计史<br/>(教2-411)<br/>3-6周:连续周 星期三 1-4节<br/>主讲教师:齐江华</td>
                    <td></td><td></td><td></td><td></td>
                </tr>
                <tr><td>2</td><td></td><td></td><td></td><td></td></tr>
                <tr><td>3</td><td></td>
                    <td rowspan="2">课程:新时代中国特色社会主义理论与实践<br/>班级:1班经管、建工、设计<br/>(教1-401)<br/>1-14周:连续周 星期五 3-4节<br/>主讲教师:陈泊蓉</td>
                    <td></td><td></td>
                </tr>
                <tr><td>4</td><td></td><td></td><td></td></tr>
            </table>
            <div>未安排具体时间的课表</div>
            <table>
                <tr><th>班级名称</th><th>课程名称</th><th>主讲教师</th><th>上课地点</th><th>上课时段</th></tr>
                <tr><td>通识写作</td><td>通识写作：怎样进行学术表达</td><td>周晨</td><td></td><td>第1-20周:连续周重复</td></tr>
            </table>
            </form>
        """.trimIndent()

        val form = GraduateParser.extractTimetableForm(timetableHtml)
        assertEquals(2, form.semesters.size)
        assertEquals("2026-2027-1", form.selectedSemesterId)
        assertEquals("2026-2027秋学期", form.semesters[0].name)
        assertEquals("ctl00\$MainContent\$ddlXQ", form.semesterFieldName)
        assertEquals("ctl00\$MainContent\$btnCX", form.queryButtonName)

        val courses = GraduateParser.parseTimetable(timetableHtml)
        val aiMon = courses.filter { it.name == "AI 辅助创意设计" }
        assertEquals(4, aiMon.size)
        assertTrue(aiMon.all { it.day == 1 && it.room == "教2-410" && it.teacher == "胡广锐" && it.weeks == listOf(3, 4, 5, 6, 7, 8) })

        val methodTue = courses.filter { it.name == "设计方法" }
        assertEquals(4, methodTue.size)
        assertEquals(listOf(2, 4, 6, 8), methodTue[0].weeks)

        val wedIntro = courses.filter { it.name == "设计概论" }
        val wedHistory = courses.filter { it.name == "设计史" }
        assertEquals(4, wedIntro.size)
        assertEquals(4, wedHistory.size)
        assertEquals(listOf(9, 10, 11, 12), wedIntro[0].weeks)
        assertEquals(listOf(3, 4, 5, 6), wedHistory[0].weeks)

        val friTheory = courses.filter { it.name == "新时代中国特色社会主义理论与实践" }
        assertEquals(2, friTheory.size)
        assertEquals(setOf(3, 4), friTheory.map { it.period }.toSet())
        assertEquals(5, friTheory[0].day)
        assertEquals("教1-401", friTheory[0].room)

        assertFalse(courses.any { "通识写作" in it.name })
    }

    @Test
    fun parsesEmptyAndPopulatedDualPaneGrades() {
        val emptyGradesHtml = """
            <table>
                <tr><th colspan="4">学位课程</th><th colspan="4">选修课程</th></tr>
                <tr><th>课程</th><th>课程学分</th><th>选修学期</th><th>成绩</th><th>课程</th><th>课程学分</th><th>选修学期</th><th>成绩</th></tr>
                <tr><td colspan="4">没查询到相关内容</td><td colspan="4">没查询到相关内容</td></tr>
                <tr><td colspan="2">学位学分</td><td colspan="2">0.0</td><td colspan="2">选修学分</td><td colspan="2">0.0</td></tr>
                <tr><td colspan="2">已修学分</td><td colspan="2">0.0</td><td colspan="2">应修学分</td><td colspan="2">40.0</td></tr>
            </table>
        """.trimIndent()
        val emptyResult = GraduateParser.parseGrades(emptyGradesHtml)
        assertTrue(emptyResult.grades.isEmpty())
        assertNull(emptyResult.summary.count)
        assertNull(emptyResult.summary.credits)

        val populatedGradesHtml = """
            <table>
                <tr><th colspan="4">学位课程</th><th colspan="4">选修课程</th></tr>
                <tr><th>课程</th><th>课程学分</th><th>选修学期</th><th>成绩</th><th>课程</th><th>课程学分</th><th>选修学期</th><th>成绩</th></tr>
                <tr><td>综合英语（专硕）</td><td>2.0</td><td>2026-2027秋学期</td><td>88</td><td>设计方法</td><td>2.0</td><td>2026-2027秋学期</td><td>92</td></tr>
                <tr><td>设计史</td><td>2.0</td><td>2026-2027秋学期</td><td>85</td><td colspan="4">没查询到相关内容</td></tr>
                <tr><td colspan="2">已修学分</td><td colspan="2">6.0</td><td colspan="2">应修学分</td><td colspan="2">40.0</td></tr>
            </table>
        """.trimIndent()
        val populated = GraduateParser.parseGrades(populatedGradesHtml)
        assertEquals(3, populated.grades.size)
        assertEquals("综合英语（专硕）", populated.grades[0].course)
        assertEquals("学位课程", populated.grades[0].code)
        assertEquals("88", populated.grades[0].score)
        assertEquals("", populated.grades[0].gpa)
        assertEquals("设计方法", populated.grades[1].course)
        assertEquals("选修课程", populated.grades[1].code)
        assertEquals("92", populated.grades[1].score)
        assertEquals(3, populated.summary.count)
        assertEquals(6.0, populated.summary.credits ?: 0.0, 0.001)
        assertNull(populated.summary.gpa)
    }

    @Test
    fun infersGraduateSemesterMondayFromCalendarOrDefault() {
        assertEquals(
            LocalDate.of(2026, 9, 7),
            GraduateParser.inferGraduateSemesterMonday("2026-2027秋学期")
        )
        assertEquals(
            LocalDate.of(2027, 3, 1),
            GraduateParser.inferGraduateSemesterMonday("2026-2027春学期")
        )
        val cal = SchoolCalendar(
            title = "测试校历",
            pageUrl = "",
            imageUrl = "",
            imagePath = "",
            rawText = "",
            semesters = listOf(SemesterSpan("第二学期", "2027-02-24", "2027-07-10")),
            fetchedAt = 1L
        )
        assertEquals(
            LocalDate.of(2027, 2, 22),
            GraduateParser.inferGraduateSemesterMonday("2026-2027春学期", listOf(cal))
        )
    }
}

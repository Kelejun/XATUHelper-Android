package com.xatune.app.data

import com.xatune.app.model.*
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

data class GraduateTimetableForm(
    val semesters: List<Semester>,
    val selectedSemesterId: String,
    val semesterFieldName: String?,
    val queryButtonName: String?,
    val queryButtonValue: String?,
    val hiddenFields: List<Pair<String, String>>
)

/** 西安工业大学研究生管理信息系统（南京南软 ASP.NET WebForms）HTML 解析器。 */
object GraduateParser {
    private val inputTagRegex = Regex("""<input\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val selectRegex = Regex("""<select\b([^>]*)>(.*?)</select>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val optionRegex = Regex("""<option\b([^>]*)>(.*?)</option>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val buttonRegex = Regex("""<button\b([^>]*)>(.*?)</button>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val selectedRegex = Regex("""\bselected\b""", RegexOption.IGNORE_CASE)
    private val semesterTextRegex = Regex("""\d{4}\s*[-–]\s*\d{4}""")
    private val trRegex = Regex("""<tr\b[^>]*>(.*?)</tr>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val thRegex = Regex("""<th\b[^>]*>(.*?)</th>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val tdWithAttrRegex = Regex("""<td\b([^>]*)>(.*?)</td>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val brRegex = Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE)
    private val blockCloseRegex = Regex("""</(p|div|tr|li|span)>""", RegexOption.IGNORE_CASE)
    private val anyTagRegex = Regex("""<[^>]+>""")
    private val whitespaceRegex = Regex("""\s+""")
    private val dayPeriodRegex = Regex("""(星期[一二三四五六日天])\s*(\d+)(?:\s*[-–~]\s*(\d+))?\s*节""")
    private val weeksRegex = Regex("""(?:第)?(\d+(?:\s*[-–~]\s*\d+)?(?:\s*[,，]\s*\d+(?:\s*[-–~]\s*\d+)?)*)\s*周(?:\s*[:：]\s*([^\s\n]+))?""")
    private val roomSuffixRegex = Regex("""\(([^()]+)\)\s*$""")
    private val courseLabelTailRegex = Regex("""\s*(班级:|主讲教师:).*$""")

    private val loginErrorPatterns = listOf(
        Regex("""alert\(\s*'([^']*)'\s*\)"""),
        Regex("""alert\(\s*"([^"]*)"\s*\)"""),
        Regex("""id="ctl00_lbl[^"]*"[^>]*>(.*?)</""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)),
        Regex("""class="[^"]*error[^"]*"[^>]*>(.*?)</""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    )

    private val ignoredGradeCourses = setOf(
        "课程", "没查询到相关内容", "暂无数据", "学分", "成绩",
        "学号", "姓名", "学位学分", "选修学分", "已修学分", "应修学分",
        "教学实践", "社会实践", "学术报告", "开题报告"
    )

    fun isLoginPage(html: String, responseUrl: String? = null): Boolean {
        val path = responseUrl?.substringBefore('?')?.lowercase()
        if (path != null && path.contains("login.aspx")) return true
        return "ctl00\$txtusername" in html ||
            "ctl00_txtusername" in html ||
            "createyzm.aspx" in html ||
            "请重新登录" in html ||
            "登录超时" in html
    }

    fun extractHiddenInputs(html: String): List<Pair<String, String>> {
        val result = mutableListOf<Pair<String, String>>()
        for (match in inputTagRegex.findAll(html)) {
            val tag = match.value
            val type = attribute("type", tag)?.lowercase() ?: "text"
            if (type != "hidden") continue
            val name = attribute("name", tag)?.takeIf { it.isNotEmpty() } ?: continue
            val rawValue = attribute("value", tag) ?: ""
            result.add(decodeHtml(name) to decodeHtml(rawValue))
        }
        return result
    }

    fun extractLoginError(html: String): String? {
        for (pattern in loginErrorPatterns) {
            val raw = pattern.find(html)?.groupValues?.getOrNull(1) ?: continue
            val cleaned = decodeHtml(anyTagRegex.replace(raw, "")).trim()
            if (cleaned.isNotEmpty()) return cleaned
        }
        return null
    }

    fun extractTimetableForm(html: String): GraduateTimetableForm {
        val hidden = extractHiddenInputs(html)
        var semesters = emptyList<Semester>()
        var selectedSemesterId = ""
        var semesterFieldName: String? = null

        for (block in selectRegex.findAll(html)) {
            val attrs = block.groupValues[1]
            val body = block.groupValues[2]
            val fieldName = attribute("name", "<select $attrs>")
            val options = parseSelectOptions(body)
            val semesterOptions = options.filter {
                "学期" in it.text || semesterTextRegex.containsMatchIn(it.text)
            }
            if (semesterOptions.isEmpty()) continue

            semesterFieldName = fieldName?.let(::decodeHtml)
            semesters = semesterOptions.map { makeSemester(it.value, it.text) }
            selectedSemesterId = semesterOptions.firstOrNull { it.isSelected }?.value
                ?: semesters.firstOrNull()?.id.orEmpty()
            break
        }

        var queryButtonName: String? = null
        var queryButtonValue: String? = null
        for (match in inputTagRegex.findAll(html)) {
            val tag = match.value
            val type = attribute("type", tag)?.lowercase().orEmpty()
            if (type != "submit" && type != "button" && type != "image") continue
            val value = decodeHtml(attribute("value", tag).orEmpty())
            val name = decodeHtml(attribute("name", tag).orEmpty())
            if ("查询" in value ||
                name.contains("search", ignoreCase = true) ||
                name.contains("query", ignoreCase = true) ||
                name.contains("cx", ignoreCase = true)
            ) {
                queryButtonName = name.ifEmpty { null }
                queryButtonValue = value.ifEmpty { "查询" }
                break
            }
        }
        if (queryButtonName == null) {
            for (block in buttonRegex.findAll(html)) {
                val text = decodeHtml(anyTagRegex.replace(block.groupValues[2], "")).trim()
                if ("查询" in text) {
                    val name = attribute("name", "<button ${block.groupValues[1]}>")
                    if (name != null) {
                        queryButtonName = decodeHtml(name)
                        queryButtonValue = text
                        break
                    }
                }
            }
        }

        return GraduateTimetableForm(
            semesters = semesters,
            selectedSemesterId = selectedSemesterId,
            semesterFieldName = semesterFieldName,
            queryButtonName = queryButtonName,
            queryButtonValue = queryButtonValue,
            hiddenFields = hidden
        )
    }

    fun parseTimetable(html: String): List<Course> {
        val unscheduledIndex = html.indexOf("未安排具体时间")
        val primarySection = if (unscheduledIndex >= 0) html.substring(0, unscheduledIndex) else html

        val mondayIndex = primarySection.lastIndexOf("星期一")
        val searchRegion = if (mondayIndex >= 0) {
            val tableStart = primarySection.lastIndexOf("<table", startIndex = mondayIndex, ignoreCase = true)
            if (tableStart >= 0) primarySection.substring(tableStart) else primarySection
        } else {
            primarySection
        }

        val endTable = searchRegion.indexOf("</table>", ignoreCase = true)
        val gridHtml = if (endTable >= 0) searchRegion.substring(0, endTable + "</table>".length) else searchRegion

        val merged = linkedMapOf<String, Course>()
        for (cellMatch in tdWithAttrRegex.findAll(gridHtml)) {
            val text = cellPlainText(cellMatch.groupValues[2])
            if ("课程:" !in text && "课程：" !in text) continue
            for (block in splitCourseBlocks(text)) {
                val items = parseCourseBlock(block) ?: continue
                for (item in items) {
                    val mergeKey = "${item.key}|${item.day}|${item.period}|${item.room}|${item.teacher}"
                    val existing = merged[mergeKey]
                    merged[mergeKey] = if (existing != null) {
                        existing.copy(weeks = (existing.weeks + item.weeks).distinct().sorted())
                    } else {
                        item
                    }
                }
            }
        }
        return merged.values.toList()
    }

    fun parseGrades(html: String): GradePage {
        val grades = mutableListOf<Grade>()
        val seenIds = mutableSetOf<String>()
        var currentSingleCategory = "学位课程"

        for (rowMatch in trRegex.findAll(html)) {
            val rowHtml = rowMatch.groupValues[1]
            val headerCells = thRegex.findAll(rowHtml)
                .map { decodeHtml(anyTagRegex.replace(it.groupValues[1], "")) }
                .toList()
            if (headerCells.any { "选修课程" in it } && headerCells.none { "学位课程" in it }) {
                currentSingleCategory = "选修课程"
            } else if (headerCells.any { "学位课程" in it } && headerCells.none { "选修课程" in it }) {
                currentSingleCategory = "学位课程"
            }

            val rawCells = tdWithAttrRegex.findAll(rowHtml).toList()
            if (rawCells.isEmpty()) continue

            data class GridCell(val colStart: Int, val colspan: Int, val text: String)
            val gridCells = mutableListOf<GridCell>()
            var colCursor = 0
            for (cellMatch in rawCells) {
                val attrs = cellMatch.groupValues[1]
                val spanText = attribute("colspan", "<td $attrs>")
                val span = maxOf(1, spanText?.toIntOrNull() ?: 1)
                val text = normalizeWhitespace(decodeHtml(anyTagRegex.replace(cellMatch.groupValues[2], "")))
                gridCells.add(GridCell(colCursor, span, text))
                colCursor += span
            }

            if (gridCells.size == 1) {
                val text = gridCells[0].text
                if ("选修课程" in text) currentSingleCategory = "选修课程"
                else if ("学位课程" in text) currentSingleCategory = "学位课程"
                continue
            }

            val isDualPane = colCursor >= 8
            if (isDualPane) {
                val leftCells = gridCells.filter { it.colStart < 4 && it.colspan == 1 }.map { it.text }
                if (leftCells.size == 4) {
                    makeGradeRecord(leftCells, "学位课程", seenIds)?.let(grades::add)
                }
                val rightCells = gridCells.filter { it.colStart >= 4 && it.colspan == 1 }.map { it.text }
                if (rightCells.size == 4) {
                    makeGradeRecord(rightCells, "选修课程", seenIds)?.let(grades::add)
                }
            } else if (gridCells.size == 4 && gridCells.all { it.colspan == 1 }) {
                makeGradeRecord(gridCells.map { it.text }, currentSingleCategory, seenIds)?.let(grades::add)
            }
        }

        val plain = normalizeWhitespace(decodeHtml(anyTagRegex.replace(html, "")))
        val earnedCredits = extractMetric("已修学分", plain)
        val computedCredits = grades.sumOf { it.credit.toDoubleOrNull() ?: 0.0 }
        val totalCredits = earnedCredits ?: if (grades.isEmpty()) null else computedCredits

        val summary = if (grades.isEmpty() && (earnedCredits ?: 0.0) == 0.0) {
            GradeSummary(null, null, null)
        } else {
            GradeSummary(count = grades.size, credits = totalCredits, gpa = null)
        }
        return GradePage(grades, summary)
    }

    fun inferGraduateSemesterMonday(
        semesterName: String,
        calendars: List<SchoolCalendar> = emptyList(),
        today: LocalDate = schoolToday()
    ): LocalDate {
        val yearMatch = semesterTextRegex.find(semesterName)
        val normalizedYear = yearMatch?.value?.replace(" ", "")?.replace("–", "-")
        val isAutumn = "秋" in semesterName || "第一" in semesterName || "1" in semesterName.removePrefix(yearMatch?.value.orEmpty())
        val isSpring = "春" in semesterName || "第二" in semesterName || "2" in semesterName.removePrefix(yearMatch?.value.orEmpty())

        if (normalizedYear != null) {
            val startYear = normalizedYear.substringBefore('-').toIntOrNull()
            val endYear = normalizedYear.substringAfter('-').toIntOrNull()
            val allSpans = calendars.flatMap { it.semesters }
            if (startYear != null && endYear != null) {
                val matchedCalendar = allSpans.firstNotNullOfOrNull { span ->
                    val startDate = runCatching { LocalDate.parse(span.start) }.getOrNull() ?: return@firstNotNullOfOrNull null
                    when {
                        isAutumn && startDate.year == startYear && startDate.monthValue in 8..10 -> mondayOf(startDate)
                        isSpring && startDate.year == endYear && startDate.monthValue in 2..4 -> mondayOf(startDate)
                        else -> null
                    }
                }
                if (matchedCalendar != null) return matchedCalendar
                if (isAutumn) {
                    return LocalDate.of(startYear, 9, 1).with(TemporalAdjusters.nextOrSame(DayOfWeek.MONDAY))
                }
                if (isSpring) {
                    return mondayOf(LocalDate.of(endYear, 3, 1))
                }
            }
        }
        return mondayOf(today)
    }

    private data class SelectOption(val value: String, val text: String, val isSelected: Boolean)

    private fun parseSelectOptions(body: String): List<SelectOption> =
        optionRegex.findAll(body).map { match ->
            val attrs = match.groupValues[1]
            val tag = "<option $attrs>"
            val text = normalizeWhitespace(decodeHtml(anyTagRegex.replace(match.groupValues[2], "")))
            val value = decodeHtml(attribute("value", tag) ?: text)
            val isSelected = selectedRegex.containsMatchIn(attrs)
            SelectOption(value = value, text = text, isSelected = isSelected)
        }.toList()

    private fun makeSemester(id: String, name: String): Semester {
        val cleaned = normalizeWhitespace(name)
        val match = semesterTextRegex.find(cleaned)
        val year = match?.value?.replace(" ", "")?.replace("–", "-")
        val tail = match?.let { cleaned.substring(it.range.last + 1).trim() }?.takeIf { it.isNotEmpty() }
        val formatted = if (year != null && tail != null) "$year$tail" else cleaned
        return Semester(id = id, name = formatted, startDate = null)
    }

    private fun splitCourseBlocks(cellText: String): List<String> {
        val normalized = cellText
            .replace("课程：", "课程:")
            .replace("班级：", "班级:")
            .replace("主讲教师：", "主讲教师:")
        val indices = mutableListOf<Int>()
        var cursor = normalized.indexOf("课程:")
        while (cursor >= 0) {
            indices.add(cursor)
            cursor = normalized.indexOf("课程:", cursor + 3)
        }
        if (indices.isEmpty()) return emptyList()
        return indices.mapIndexedNotNull { idx, start ->
            val end = if (idx + 1 < indices.size) indices[idx + 1] else normalized.length
            normalized.substring(start, end).trim().takeIf { it.isNotEmpty() }
        }
    }

    private fun parseCourseBlock(block: String): List<Course>? {
        val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val joined = lines.joinToString("\n")

        val rawNameLine = joined.lines().firstOrNull { it.startsWith("课程:") }?.removePrefix("课程:") ?: return null
        val courseName = courseLabelTailRegex.replace(rawNameLine, "").trim()
        if (courseName.isEmpty()) return null

        val teacher = joined.lines()
            .firstOrNull { it.startsWith("主讲教师:") }
            ?.removePrefix("主讲教师:")
            ?.trim()
            .orEmpty()

        val dpMatch = dayPeriodRegex.find(joined) ?: return null
        val day = parseWeekday(dpMatch.groupValues[1]) ?: return null
        val startPeriod = dpMatch.groupValues[2].toIntOrNull() ?: return null
        val endPeriod = dpMatch.groupValues[3].takeIf { it.isNotEmpty() }?.toIntOrNull() ?: startPeriod
        val lowerPeriod = maxOf(1, minOf(startPeriod, endPeriod))
        val upperPeriod = minOf(PeriodScheduleConfig.MAX_PERIOD_COUNT, maxOf(startPeriod, endPeriod))
        if (lowerPeriod > upperPeriod) return null

        val weeks = parseWeeks(joined)
        if (weeks.isEmpty()) return null

        val room = extractRoom(lines)
        val courseKey = normalizedCourseKey(courseName)
        val isRemote = "线上" in room || "网络" in room

        return (lowerPeriod..upperPeriod).map { period ->
            Course(
                key = courseKey,
                name = courseName,
                teacher = teacher,
                room = room,
                day = day,
                period = period,
                weeks = weeks,
                isRemote = isRemote,
                isPlaceholder = false
            )
        }
    }

    private fun extractRoom(lines: List<String>): String {
        for (line in lines) {
            if (line.startsWith("课程:") || line.startsWith("主讲教师:")) continue
            if ("周" in line && "星期" in line) continue
            if (line.startsWith("(") && line.endsWith(")") && line.length > 2) {
                return line.substring(1, line.length - 1).trim()
            }
        }
        for (line in lines) {
            if (line.startsWith("课程:") || line.startsWith("主讲教师:")) continue
            val match = roomSuffixRegex.findAll(line).lastOrNull() ?: continue
            val trimmed = match.groupValues[1].trim()
            if (trimmed.isNotEmpty() && trimmed != "专硕" && trimmed != "学硕") {
                return trimmed
            }
        }
        return ""
    }

    private fun parseWeekday(text: String): Int? = when (text) {
        "星期一" -> 1
        "星期二" -> 2
        "星期三" -> 3
        "星期四" -> 4
        "星期五" -> 5
        "星期六" -> 6
        "星期日", "星期天" -> 7
        else -> null
    }

    private fun parseWeeks(text: String): List<Int> {
        val weeks = sortedSetOf<Int>()
        for (match in weeksRegex.findAll(text)) {
            val expr = match.groupValues[1]
            if (expr.isEmpty()) continue
            val qualifier = match.groupValues[2]
            val isOdd = "单" in qualifier
            val isEven = "双" in qualifier

            for (part in expr.split(',', '，')) {
                val trimmed = part.trim()
                val bounds = trimmed.split('-', '–', '~').mapNotNull { it.trim().toIntOrNull() }
                if (bounds.size == 2) {
                    val lo = maxOf(1, minOf(bounds[0], bounds[1]))
                    val hi = minOf(30, maxOf(bounds[0], bounds[1]))
                    for (w in lo..hi) {
                        if (isOdd && w % 2 == 0) continue
                        if (isEven && w % 2 != 0) continue
                        weeks.add(w)
                    }
                } else if (bounds.size == 1) {
                    val single = bounds[0]
                    if (single in 1..30) {
                        if (isOdd && single % 2 == 0) continue
                        if (isEven && single % 2 != 0) continue
                        weeks.add(single)
                    }
                }
            }
        }
        return weeks.toList()
    }

    private fun normalizedCourseKey(name: String): String =
        whitespaceRegex.replace(name, "").ifEmpty { name }

    private fun makeGradeRecord(
        cells: List<String>,
        category: String,
        seenIds: MutableSet<String>
    ): Grade? {
        if (cells.size < 4) return null
        val course = cells[0]
        val credit = cells[1]
        val term = cells[2]
        val score = cells[3]
        if (course.isEmpty()) return null
        if (course in ignoredGradeCourses || "没查询到相关内容" in course || "学分:" in course) return null

        val baseId = "grad-$category-$term-$course"
        var uniqueId = baseId
        var index = 2
        while (!seenIds.add(uniqueId)) {
            uniqueId = "$baseId-$index"
            index++
        }
        return Grade(
            id = uniqueId,
            course = course,
            code = category,
            credit = credit,
            score = score,
            gpa = "",
            term = term,
            parts = emptyList()
        )
    }

    private fun extractMetric(label: String, text: String): Double? {
        val pattern = Regex("""${Regex.escape(label)}\s*[:：]?\s*(\d+(?:\.\d+)?)""")
        return pattern.find(text)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
    }

    private fun attribute(name: String, tag: String): String? {
        val escaped = Regex.escape(name)
        val pattern = Regex("""\b$escaped\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""", RegexOption.IGNORE_CASE)
        val match = pattern.find(tag) ?: return null
        for (i in 1..3) {
            val value = match.groupValues[i]
            if (value.isNotEmpty()) return value
        }
        val emptyPattern = Regex("""\b$escaped\s*=\s*(?:""|'')""", RegexOption.IGNORE_CASE)
        return if (emptyPattern.containsMatchIn(tag)) "" else null
    }

    private fun cellPlainText(html: String): String {
        val withNewlines = blockCloseRegex.replace(brRegex.replace(html, "\n"), "\n")
        val stripped = anyTagRegex.replace(withNewlines, "")
        val decoded = decodeHtml(stripped)
        return decoded.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
    }

    private fun normalizeWhitespace(text: String): String =
        whitespaceRegex.replace(text, " ").trim()

    private fun decodeHtml(text: String): String = text
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
}

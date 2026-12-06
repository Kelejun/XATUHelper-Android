package com.xatune.app.model

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive

/**
 * AI 识图导入课表：提供 XATune 专用提示词与高容错 JSON 解析器（与 iOS 端契约一致）。
 */
object AITimetableImport {
    const val SCHEMA_VERSION = "xatune-ai-v1"

    val PROMPT: String = """
请仔细识别我发送的学期完整课表图片，并将所有信息整理为下面规定的单个 JSON 对象。只输出这个 JSON 对象本身：不要任何开场白、解释说明、Markdown 标记或代码块围栏。

【总体格式要求】
1. 只输出一个合法 JSON 对象，以 { 开头、以 } 结尾，使用英文半角标点，不要注释，不要尾随逗号。
2. 未在图中出现或无法确认的可选字段请直接省略，不要写 null、空字符串，也不要猜测编造。
3. 课程名、地点、教师中避免出现未转义的英文双引号。

【顶层字段】
- "schema": 固定写 "xatune-ai-v1"
- "school": 学校全称（字符串，图中未出现则省略）
- "semester": 学期名称，如 "2026-2027学年第一学期"（字符串，图中未出现则省略）
- "weekOneMonday": 第 1 周周一日期，格式 "YYYY-MM-DD"（字符串，仅图中明确标出开学日期或第 1 周日期时填写，否则省略）
- "timeSlots": 作息时间数组（仅图中明确标出每节上下课时间时填写，否则省略）。每项为 {"period": 节次数字, "start": "HH:mm", "end": "HH:mm"}，24 小时制，从第 1 节开始依次排列。
- "courses": 课程数组（必填；若图片无法识别出任何课程则输出空数组 []）

【courses 单条课程字段】
- "name": 课程全称（必填，字符串，保留图中的括号、数字与英文）
- "day": 星期（必填，整数：1=周一，2=周二，3=周三，4=周四，5=周五，6=周六，7=周日）
- "startPeriod": 开始小节（必填，整数，从 1 开始）
- "endPeriod": 结束小节（必填，整数，需满足 startPeriod <= endPeriod <= 16）
- "weeks": 上课周次（必填，字符串，如 "1-16"、"1-8,10-16"、"1-16单"、"2-16双"）
- "room": 上课地点/教室（可选，字符串，没有则省略）
- "teacher": 任课教师（可选，字符串，没有则省略）

【节次与连堂规则】
- 若图片按大节排布（1 大节 = 2 小节）：第 1 大节=1-2，第 2 大节=3-4，第 3 大节=5-6，第 4 大节=7-8，第 5 大节=9-10，第 6 大节=11-12；若行头写明 1-2 节、3-4 节则按行头对应；若每行 1 小节则直接用行号。
- 连堂合并：同一天、同一门课、周次/教室/教师完全相同且节次连续时，合并为一条，startPeriod 取最早、endPeriod 取最晚；中间隔了空节或其他课不要合并。
- 同格多课拆分为多条；没有明确星期和节次的条目不要输出。

【周次规则】
- 连续周写 "1-16"，离散周写 "1,3,5"，混合写 "1-8,10-16"，范围左侧须 <= 右侧。
- 仅当图中明确标注单周/奇数周时在范围后加 "单"（如 "1-16单"），明确标注双周/偶数周时加 "双"（如 "2-16双"）。表头如 "1-8周课表" 表示范围 "1-8"，不是单周。

【输出示例】
{"schema":"xatune-ai-v1","school":"示例大学","semester":"2026-2027学年第一学期","weekOneMonday":"2026-08-31","timeSlots":[{"period":1,"start":"08:00","end":"08:45"},{"period":2,"start":"08:55","end":"09:40"}],"courses":[{"name":"高等数学(上)","day":1,"startPeriod":1,"endPeriod":2,"weeks":"1-16","room":"教A101","teacher":"张三"},{"name":"大学英语(4)","day":3,"startPeriod":3,"endPeriod":4,"weeks":"1-8,10-16","room":"B202"},{"name":"物理实验","day":2,"startPeriod":5,"endPeriod":8,"weeks":"1-16单"}]}

现在请根据图片直接输出合法 JSON 对象。
""".trimIndent()

    data class ParsedPayload(
        val schoolName: String?,
        val result: UniversalImportResult
    )

    enum class ParseError(val defaultMessage: String) {
        EMPTY_INPUT("请先粘贴 AI 返回的内容"),
        NO_JSON_FOUND("未在粘贴内容中找到有效的 JSON 数据，请确认已完整复制 AI 的回复"),
        INVALID_JSON("JSON 格式解析失败，请检查是否复制完整，或让 AI 重新输出纯 JSON"),
        EMPTY_COURSES("未识别到有效课程，请确认截图包含完整学期课表后重试")
    }

    class ParseException(val error: ParseError) : Exception(error.defaultMessage)

    fun parse(rawInput: String): ParsedPayload {
        val trimmed = rawInput.replace("\uFEFF", "").trim()
        if (trimmed.isEmpty()) throw ParseException(ParseError.EMPTY_INPUT)

        val candidate = extractJSONCandidate(trimmed)
            ?.takeIf { it.isNotEmpty() }
            ?: throw ParseException(ParseError.NO_JSON_FOUND)

        val root = decodeJSONElement(candidate)

        var schoolName: String? = null
        var semesterName: String? = null
        var weekOneMonday: String? = null
        var timeSlots: List<ImportedTimeSlotDraft> = emptyList()
        var rawCourses: JsonArray? = null

        when {
            root.isJsonObject -> {
                val obj = root.asJsonObject
                schoolName = cleanOptionalText(
                    firstString(obj, listOf("school", "schoolName", "university", "college")),
                    24
                )
                semesterName = cleanOptionalText(
                    firstString(obj, listOf("semester", "semesterName", "term", "termName")),
                    40
                )
                firstString(obj, listOf("weekOneMonday", "firstWeekMonday", "startDate", "semesterStartDate"))?.let {
                    weekOneMonday = normalizeDateToMonday(it)
                }
                firstArray(obj, listOf("timeSlots", "schedule", "periods", "times"))?.let {
                    timeSlots = parseTimeSlots(it)
                }
                rawCourses = firstArray(obj, listOf("courses", "items", "list", "timetable", "classes"))
            }
            root.isJsonArray -> {
                rawCourses = root.asJsonArray
            }
            else -> throw ParseException(ParseError.INVALID_JSON)
        }

        val parsedCourses = rawCourses?.let(::parseCourses).orEmpty()
        if (parsedCourses.isEmpty()) throw ParseException(ParseError.EMPTY_COURSES)

        val result = UniversalImportResult(
            status = UniversalImportStatus.OK,
            message = "AI 解析成功，共识别 ${parsedCourses.size} 条课程安排",
            semesterName = semesterName,
            weekOneMonday = weekOneMonday,
            terms = emptyList(),
            courses = parsedCourses,
            timeSlots = timeSlots
        )
        return ParsedPayload(schoolName = schoolName, result = result)
    }

    private fun decodeJSONElement(candidate: String): JsonElement {
        runCatching { JsonParser.parseString(candidate) }
            .getOrNull()
            ?.takeIf { it.isJsonObject || it.isJsonArray }
            ?.let { return it }

        val cleaned = sanitizeCommonJSONIssues(candidate)
        runCatching { JsonParser.parseString(cleaned) }
            .getOrNull()
            ?.takeIf { it.isJsonObject || it.isJsonArray }
            ?.let { return it }

        throw ParseException(ParseError.INVALID_JSON)
    }

    private fun extractJSONCandidate(text: String): String? {
        var working = text
        val fenceStart = working.indexOf("```")
        if (fenceStart >= 0) {
            val afterFenceStart = fenceStart + 3
            val newline = working.indexOf('\n', afterFenceStart)
            val contentStart = if (newline >= 0) newline + 1 else afterFenceStart
            val fenceEnd = working.indexOf("```", contentStart)
            if (fenceEnd > contentStart) {
                working = working.substring(contentStart, fenceEnd).trim()
            }
        }

        val startIdx = working.indexOfFirst { it == '{' || it == '[' }
        if (startIdx < 0) return null
        val openChar = working[startIdx]
        val closeChar = if (openChar == '{') '}' else ']'

        var depth = 0
        var inString = false
        var escaped = false
        for (i in startIdx until working.length) {
            val ch = working[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inString = false
                }
            } else {
                when (ch) {
                    '"' -> inString = true
                    openChar -> depth++
                    closeChar -> {
                        depth--
                        if (depth == 0) {
                            return working.substring(startIdx, i + 1)
                        }
                    }
                }
            }
        }
        return working.substring(startIdx)
    }

    private fun sanitizeCommonJSONIssues(json: String): String {
        val sb = StringBuilder(json.length)
        var inString = false
        var escaped = false
        var i = 0
        while (i < json.length) {
            val ch = json[i]
            if (inString) {
                sb.append(ch)
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inString = false
                }
                i++
                continue
            }
            if (ch == '"') {
                inString = true
                sb.append(ch)
                i++
                continue
            }
            if (ch == ',') {
                var j = i + 1
                while (j < json.length && json[j].isWhitespace()) j++
                if (j < json.length && (json[j] == '}' || json[j] == ']')) {
                    i++
                    continue
                }
            }
            sb.append(ch)
            i++
        }
        return sb.toString()
    }

    private fun parseCourses(rawItems: JsonArray): List<ImportedCourseDraft> {
        val maxPeriod = PeriodScheduleConfig.MAX_PERIOD_COUNT
        val drafts = mutableListOf<ImportedCourseDraft>()
        for (item in rawItems) {
            if (!item.isJsonObject) continue
            val obj = item.asJsonObject
            val name = firstString(obj, listOf("name", "courseName", "title", "n"))?.trim().orEmpty()
            if (name.isEmpty()) continue

            val day = parseDay(firstElement(obj, listOf("day", "weekday", "dayOfWeek", "d")))
            if (day == null || day !in 1..7) continue

            val (startPeriod, endPeriod) = parsePeriodRange(obj, maxPeriod) ?: continue
            val weeks = parseWeeks(firstElement(obj, listOf("weeks", "week", "w")))
            if (weeks.isEmpty()) continue

            val room = firstString(obj, listOf("room", "location", "classroom", "position", "l"))?.trim().orEmpty()
            val teacher = firstString(obj, listOf("teacher", "instructor", "t"))?.trim().orEmpty()

            drafts.add(
                ImportedCourseDraft(
                    name = name,
                    teacher = teacher,
                    room = room,
                    day = day,
                    startPeriod = startPeriod,
                    endPeriod = endPeriod,
                    weeks = weeks
                )
            )
        }
        return drafts
    }

    private fun parsePeriodRange(obj: JsonObject, maxPeriod: Int): Pair<Int, Int>? {
        val start = parseInt(firstElement(obj, listOf("startPeriod", "startSection", "start", "s")))
        if (start != null) {
            val end = parseInt(firstElement(obj, listOf("endPeriod", "endSection", "end", "e"))) ?: start
            if (start < 1 || end < start || end > maxPeriod) return null
            return start to end
        }
        val sections = firstArray(obj, listOf("sections", "periods")) ?: return null
        val nums = sections.mapNotNull(::parseInt).filter { it in 1..maxPeriod }.sorted()
        val first = nums.firstOrNull() ?: return null
        val last = nums.lastOrNull() ?: return null
        return first to last
    }

    private fun parseTimeSlots(rawSlots: JsonArray): List<ImportedTimeSlotDraft> {
        val result = mutableListOf<ImportedTimeSlotDraft>()
        rawSlots.forEachIndexed { index, item ->
            when {
                item.isJsonObject -> {
                    val obj = item.asJsonObject
                    val period = parseInt(firstElement(obj, listOf("period", "node", "index", "p"))) ?: (index + 1)
                    val rawStart = firstString(obj, listOf("start", "startTime", "s")) ?: return@forEachIndexed
                    val rawEnd = firstString(obj, listOf("end", "endTime", "e")) ?: return@forEachIndexed
                    val startMin = PeriodScheduleConfig.parseMinutes(rawStart) ?: return@forEachIndexed
                    val endMin = PeriodScheduleConfig.parseMinutes(rawEnd) ?: return@forEachIndexed
                    if (endMin <= startMin) return@forEachIndexed
                    result.add(
                        ImportedTimeSlotDraft(
                            period = period,
                            start = PeriodScheduleConfig.formatMinutes(startMin),
                            end = PeriodScheduleConfig.formatMinutes(endMin)
                        )
                    )
                }
                item.isJsonArray -> {
                    val arr = item.asJsonArray
                    if (arr.size() < 2) return@forEachIndexed
                    val rawStart = asString(arr[0]) ?: return@forEachIndexed
                    val rawEnd = asString(arr[1]) ?: return@forEachIndexed
                    val startMin = PeriodScheduleConfig.parseMinutes(rawStart) ?: return@forEachIndexed
                    val endMin = PeriodScheduleConfig.parseMinutes(rawEnd) ?: return@forEachIndexed
                    if (endMin <= startMin) return@forEachIndexed
                    result.add(
                        ImportedTimeSlotDraft(
                            period = index + 1,
                            start = PeriodScheduleConfig.formatMinutes(startMin),
                            end = PeriodScheduleConfig.formatMinutes(endMin)
                        )
                    )
                }
            }
        }
        return result.sortedBy { it.period }
    }

    fun parseWeeks(element: JsonElement?): List<Int> {
        if (element == null || element.isJsonNull) return emptyList()
        if (element.isJsonArray) {
            return element.asJsonArray
                .mapNotNull(::parseInt)
                .filter { it in 1..30 }
                .distinct()
                .sorted()
        }
        parseInt(element)?.let { single ->
            return if (single in 1..30) listOf(single) else emptyList()
        }
        val raw = asString(element) ?: return emptyList()
        return parseWeeksString(raw)
    }

    fun parseWeeksString(raw: String): List<Int> {
        val normalized = raw
            .replace('，', ',')
            .replace('、', ',')
            .replace('；', ',')
            .replace(';', ',')
            .replace('～', '-')
            .replace('~', '-')
            .replace('—', '-')
            .replace('–', '-')
            .replace("至", "-")
            .replace("到", "-")
            .trim()
        if (normalized.isEmpty()) return emptyList()

        val result = linkedSetOf<Int>()
        for (rawPart in normalized.split(',')) {
            var token = rawPart.trim()
            if (token.isEmpty()) continue
            val lower = token.lowercase()
            val isOdd = token.contains('单') || token.contains('奇') || lower.contains("odd")
            val isEven = token.contains('双') || token.contains('偶') || lower.contains("even")

            token = token
                .replace("第", "")
                .replace("周", "")
                .replace("奇数", "")
                .replace("偶数", "")
                .replace("单", "")
                .replace("双", "")
                .replace("奇", "")
                .replace("偶", "")
                .replace("(", "")
                .replace(")", "")
                .replace("（", "")
                .replace("）", "")
                .replace(Regex("(?i)odd"), "")
                .replace(Regex("(?i)even"), "")
                .trim()

            if ('-' in token) {
                val bounds = token.split('-').mapNotNull { it.trim().toIntOrNull() }
                if (bounds.size != 2) continue
                val low = bounds[0].coerceAtLeast(1)
                val high = bounds[1].coerceAtMost(30)
                if (low > high) continue
                for (w in low..high) {
                    if (isOdd && w % 2 == 0) continue
                    if (isEven && w % 2 != 0) continue
                    result.add(w)
                }
            } else {
                val single = token.toIntOrNull() ?: continue
                if (single !in 1..30) continue
                if (isOdd && single % 2 == 0) continue
                if (isEven && single % 2 != 0) continue
                result.add(single)
            }
        }
        return result.sorted()
    }

    private fun parseDay(element: JsonElement?): Int? {
        parseInt(element)?.let { return if (it in 1..7) it else null }
        val text = asString(element)?.trim().orEmpty()
        if (text.isEmpty()) return null
        val cleaned = text.replace("星期", "").replace("周", "").trim().lowercase()
        return when (cleaned) {
            "1", "一", "mon", "monday" -> 1
            "2", "二", "tue", "tuesday" -> 2
            "3", "三", "wed", "wednesday" -> 3
            "4", "四", "thu", "thursday" -> 4
            "5", "五", "fri", "friday" -> 5
            "6", "六", "sat", "saturday" -> 6
            "7", "日", "天", "sun", "sunday" -> 7
            else -> null
        }
    }

    private fun normalizeDateToMonday(raw: String): String? {
        val cleaned = raw.trim().replace('/', '-').replace('.', '-')
        val parts = cleaned.split('-')
        if (parts.size != 3) return null
        val year = parts[0].toIntOrNull() ?: return null
        val month = parts[1].toIntOrNull() ?: return null
        val day = parts[2].toIntOrNull() ?: return null
        if (year !in 2000..2100 || month !in 1..12 || day !in 1..31) return null
        val formatted = "%04d-%02d-%02d".format(year, month, day)
        return PeerTimetable.normalizeWeekOneMonday(formatted)
    }

    private fun firstElement(obj: JsonObject, keys: List<String>): JsonElement? {
        for (key in keys) {
            val el = obj.get(key)
            if (el != null && !el.isJsonNull) return el
        }
        return null
    }

    private fun firstString(obj: JsonObject, keys: List<String>): String? =
        asString(firstElement(obj, keys))

    private fun firstArray(obj: JsonObject, keys: List<String>): JsonArray? {
        val el = firstElement(obj, keys) ?: return null
        return if (el.isJsonArray) el.asJsonArray else null
    }

    private fun asString(el: JsonElement?): String? {
        if (el == null || !el.isJsonPrimitive) return null
        val prim: JsonPrimitive = el.asJsonPrimitive
        return if (prim.isString) prim.asString else null
    }

    private fun parseInt(el: JsonElement?): Int? {
        if (el == null || !el.isJsonPrimitive) return null
        val prim = el.asJsonPrimitive
        if (prim.isBoolean) return null
        if (prim.isNumber) return runCatching { prim.asInt }.getOrNull()
        if (prim.isString) return prim.asString.trim().toIntOrNull()
        return null
    }

    private fun cleanOptionalText(raw: String?, maxLength: Int): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        return if (trimmed.length <= maxLength) trimmed else trimmed.take(maxLength)
    }
}

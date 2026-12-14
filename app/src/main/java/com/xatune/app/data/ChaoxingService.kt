package com.xatune.app.data

import com.google.gson.JsonElement
import com.google.gson.JsonParser
import com.xatune.app.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

object ChaoxingCookieHelper {
    private val domainPriorityMap = mapOf(
        "mooc1-api.chaoxing.com" to 6,
        "mooc1-2.chaoxing.com" to 5,
        "mooc1.chaoxing.com" to 4,
        ".chaoxing.com" to 3,
        "chaoxing.com" to 3,
        "i.chaoxing.com" to 2,
        "passport2.chaoxing.com" to 1
    )

    val cookieProbeUrls = listOf(
        "https://passport2.chaoxing.com/",
        "https://i.chaoxing.com/",
        "https://chaoxing.com/",
        "https://mooc1.chaoxing.com/",
        "https://mooc1-2.chaoxing.com/",
        "https://mooc1-api.chaoxing.com/"
    )

    fun isChaoxingDomain(domain: String): Boolean {
        val normalized = domain.trim().lowercase()
        val bare = normalized.removePrefix(".")
        return bare == "chaoxing.com" || bare.endsWith(".chaoxing.com")
    }

    fun domainPriority(domain: String): Int {
        val lower = domain.trim().lowercase()
        return domainPriorityMap[lower] ?: if (lower.startsWith(".")) 2 else 1
    }

    fun extractSession(cookies: List<ChaoxingCookieRecord>): Pair<String, String>? {
        val bestByName = mutableMapOf<String, Pair<ChaoxingCookieRecord, Int>>()
        for (cookie in cookies) {
            if (!isChaoxingDomain(cookie.domain) || cookie.isExpired) continue
            val name = cookie.name.trim()
            if (name.isEmpty()) continue
            val priority = domainPriority(cookie.domain)
            val existing = bestByName[name]
            if (existing == null || priority > existing.second) {
                bestByName[name] = cookie.copy(name = name) to priority
            }
        }
        val uid = bestByName["_uid"]?.first?.value?.trim().orEmpty()
        if (uid.isEmpty()) return null
        val header = bestByName.keys.sorted().joinToString("; ") { name ->
            val value = bestByName.getValue(name).first.value
            "$name=$value"
        }
        if (header.isEmpty()) return null
        return header to uid
    }

    fun extractFromWebViewCookies(perUrlCookies: Map<String, String?>): Pair<String, String>? {
        val records = mutableListOf<ChaoxingCookieRecord>()
        for ((url, rawHeader) in perUrlCookies) {
            if (rawHeader.isNullOrBlank()) continue
            val host = runCatching { java.net.URI(url).host.orEmpty() }.getOrDefault("")
            if (host.isEmpty()) continue
            for (rawPart in rawHeader.split(';')) {
                val part = rawPart.trim()
                val eq = part.indexOf('=')
                if (eq <= 0) continue
                val name = part.substring(0, eq).trim()
                val value = part.substring(eq + 1).trim()
                if (name.isNotEmpty() && value.isNotEmpty()) {
                    records += ChaoxingCookieRecord(name = name, value = value, domain = host)
                }
            }
        }
        return extractSession(records)
    }

    fun parsePastedCookieHeader(raw: String): Pair<String, String>? {
        var text = raw.trim()
        if (text.lowercase().startsWith("cookie:")) {
            text = text.substring("cookie:".length).trim()
        }
        text = text.trim('"', '\'')
        val parts = text.replace("\r\n", "\n").split(';', '\n')
        val pairs = linkedMapOf<String, String>()
        for (rawPart in parts) {
            val part = rawPart.trim()
            val eq = part.indexOf('=')
            if (eq <= 0) continue
            val name = part.substring(0, eq).trim()
            val value = part.substring(eq + 1).trim().trim('"', '\'')
            if (name.isEmpty() || value.isEmpty()) continue
            pairs[name] = value
        }
        val uid = pairs["_uid"]?.takeIf { it.isNotEmpty() } ?: return null
        val normalized = pairs.entries.joinToString("; ") { "${it.key}=${it.value}" }
        if (normalized.isEmpty()) return null
        return normalized to uid
    }

    fun cookieEntriesForWebView(cookieHeader: String): List<String> {
        return cookieHeader.split(';')
            .mapNotNull { raw ->
                val part = raw.trim()
                val eq = part.indexOf('=')
                if (eq <= 0) return@mapNotNull null
                val name = part.substring(0, eq).trim()
                val value = part.substring(eq + 1).trim()
                if (name.isEmpty()) null else "$name=$value; Domain=.chaoxing.com; Path=/"
            }
    }
}

object ChaoxingParser {
    private val homeworkLiRegex = Regex(
        """<li[^>]*data="(https://mooc1-api\.chaoxing\.com/mooc-ans/android/mtaskmsgspecial[^"]*)"[^>]*>"""
    )
    private val homeworkAriaRegex = Regex(
        """aria-label="作业名称(.+?)作业状态(.+?)所属课程(.+?)(?:剩余时间(.+?))?""""
    )
    private val examBlockRegex = Regex(
        """<li[^>]*data="(/exam-ans/exam/phone/task-exam\?[^"]*)"[\s\S]{0,800}?aria-label='考试名称：(.+?);\s*考试状态：(.+?);\s*(?:剩余时间：(.+?))?\s*'"""
    )
    private val levelFirstRegex = Regex("""class="levelfirst[^"]*"""")
    private val levelTwoRegex = Regex("""class="leveltwo[^"]*"""")
    private val levelThreeRegex = Regex("""class="levelthree[^"]*"""")
    private val articleNameRegex = Regex("""<span class="articlename"[^>]*title="([^"]*)"""")
    private val chapterNumberRegex = Regex("""<span class="chapterNumber">\s*([^<]*?)\s*</span>""")
    private val jobCountRegex = Regex("""<input type="hidden" value="(\d+)" class="knowledgeJobCount"""")
    private val daysRegex = Regex("""(\d+)天""")
    private val hoursRegex = Regex("""(\d+)小时""")
    private val minutesRegex = Regex("""(\d+)分钟""")

    fun decodeHtmlEntities(text: String): String = text
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&nbsp;", " ")

    fun parseRemainingSeconds(text: String?): Double? {
        if (text.isNullOrBlank()) return null
        val days = daysRegex.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        val hours = hoursRegex.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        val minutes = minutesRegex.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        if (days <= 0 && hours <= 0 && minutes <= 0) return null
        return (days * 86_400 + hours * 3_600 + minutes * 60).toDouble()
    }

    private fun queryLong(url: String, key: String): Long {
        val regex = Regex("""[?&]${Regex.escape(key)}=(\d+)""")
        return regex.find(url)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
    }

    fun parseHomework(html: String): List<ChaoxingRawTask> {
        val results = mutableListOf<ChaoxingRawTask>()
        for (match in homeworkLiRegex.findAll(html)) {
            val rawUrl = decodeHtmlEntities(match.groupValues[1])
            val taskRefId = queryLong(rawUrl, "taskrefId")
            val courseId = queryLong(rawUrl, "courseId")
            if (taskRefId <= 0L) continue

            val start = match.range.first
            val maxEnd = minOf(html.length, start + 2500)
            val endLi = html.indexOf("</li>", startIndex = start)
            val sliceEnd = if (endLi in start until maxEnd) minOf(maxEnd, endLi + 5) else maxEnd
            val slice = html.substring(start, sliceEnd)

            val aria = homeworkAriaRegex.find(slice) ?: continue
            val title = decodeHtmlEntities(aria.groupValues[1]).trim()
            val rawStatus = decodeHtmlEntities(aria.groupValues[2]).trim()
            val courseName = decodeHtmlEntities(aria.groupValues[3]).trim { it.isWhitespace() || it == '《' || it == '》' }
            val remainingText = aria.groups[4]?.value?.let { decodeHtmlEntities(it) }

            results += ChaoxingRawTask(
                taskRefId = taskRefId,
                courseId = courseId,
                title = title,
                courseName = courseName,
                rawStatus = rawStatus,
                status = ChaoxingTaskStatus.parse(rawStatus),
                remainingSeconds = parseRemainingSeconds(remainingText),
                sourceUrl = rawUrl,
                isExam = false
            )
        }
        return results
    }

    fun parseExams(html: String): List<ChaoxingRawTask> {
        val results = mutableListOf<ChaoxingRawTask>()
        for (match in examBlockRegex.findAll(html)) {
            val path = decodeHtmlEntities(match.groupValues[1])
            val taskRefId = queryLong(path, "taskrefId")
            val courseId = queryLong(path, "courseId")
            if (taskRefId <= 0L) continue

            val title = decodeHtmlEntities(match.groupValues[2]).trim()
            val rawStatus = decodeHtmlEntities(match.groupValues[3]).trim()
            val remainingText = match.groups[4]?.value?.let { decodeHtmlEntities(it) }

            results += ChaoxingRawTask(
                taskRefId = taskRefId,
                courseId = courseId,
                title = title,
                courseName = title,
                rawStatus = rawStatus,
                status = ChaoxingTaskStatus.parse(rawStatus),
                remainingSeconds = parseRemainingSeconds(remainingText),
                sourceUrl = "https://mooc1-api.chaoxing.com$path",
                isExam = true
            )
        }
        return results
    }

    private fun readLong(element: JsonElement?): Long {
        if (element == null || element.isJsonNull || !element.isJsonPrimitive) return 0L
        val primitive = element.asJsonPrimitive
        return when {
            primitive.isNumber -> runCatching { primitive.asLong }.getOrDefault(0L)
            primitive.isString -> primitive.asString.trim().toLongOrNull() ?: 0L
            else -> 0L
        }
    }

    private fun readString(element: JsonElement?): String {
        if (element == null || element.isJsonNull || !element.isJsonPrimitive) return ""
        return runCatching { element.asString.trim() }.getOrDefault("")
    }

    fun parseCourses(jsonText: String): List<ChaoxingCourseInfo> {
        val root = runCatching { JsonParser.parseString(jsonText).asJsonObject }.getOrNull() ?: return emptyList()
        val channels = root.getAsJsonArray("channelList") ?: return emptyList()

        val list = mutableListOf<ChaoxingCourseInfo>()
        val seen = mutableSetOf<String>()

        for (channelEl in channels) {
            if (!channelEl.isJsonObject) continue
            val content = channelEl.asJsonObject.getAsJsonObject("content") ?: continue
            val clazzId = readLong(content.get("id"))
            val personId = readLong(content.get("cpi"))
            val clazzName = readString(content.get("name"))
            val isRetired = readLong(content.get("isretire")) == 1L

            var courseId = 0L
            var courseName = ""
            val courseObj = content.getAsJsonObject("course")
            val dataArr = courseObj?.getAsJsonArray("data")
            val first = dataArr?.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject
            if (first != null) {
                courseId = readLong(first.get("id"))
                courseName = readString(first.get("name"))
            }

            if (clazzId <= 0L || courseId <= 0L || personId <= 0L) continue
            val key = "$courseId-$clazzId"
            if (!seen.add(key)) continue

            val resolvedName = courseName.ifEmpty { clazzName }
            list += ChaoxingCourseInfo(
                courseId = courseId,
                clazzId = clazzId,
                personId = personId,
                clazzName = clazzName,
                courseName = resolvedName,
                isRetired = isRetired
            )
        }
        return list
    }

    fun parseTaskPoints(html: String): Pair<Int, List<ChaoxingTaskPointLeaf>> {
        val startIdx = html.indexOf("待完成任务点")
        if (startIdx < 0) return 0 to emptyList()

        val block = html.substring(startIdx)
        val unitParts = block.split("<div class=\"units\">")
        if (unitParts.size <= 1) return 0 to emptyList()

        data class RawNode(val pos: Int, val depth: Int)
        data class NodeMark(val pos: Int, val depth: Int, val number: String, val name: String, val count: Int)

        val leaves = mutableListOf<ChaoxingTaskPointLeaf>()
        for (unit in unitParts.drop(1)) {
            val rawNodes = mutableListOf<RawNode>()
            for ((regex, depth) in listOf(levelFirstRegex to 1, levelTwoRegex to 2, levelThreeRegex to 3)) {
                for (m in regex.findAll(unit)) {
                    rawNodes += RawNode(m.range.first, depth)
                }
            }
            rawNodes.sortBy { it.pos }

            val marks = mutableListOf<NodeMark>()
            for (idx in rawNodes.indices) {
                val node = rawNodes[idx]
                val nextPos = if (idx + 1 < rawNodes.size) rawNodes[idx + 1].pos else unit.length
                val sliceEnd = minOf(unit.length, node.pos + minOf(4000, maxOf(0, nextPos - node.pos)))
                if (sliceEnd <= node.pos) continue
                val slice = unit.substring(node.pos, sliceEnd)

                val count = jobCountRegex.find(slice)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: continue
                val number = chapterNumberRegex.find(slice)?.groupValues?.getOrNull(1)
                    ?.let { decodeHtmlEntities(it).trim() }.orEmpty()
                val name = articleNameRegex.find(slice)?.groupValues?.getOrNull(1)
                    ?.let { decodeHtmlEntities(it).trim() }.orEmpty()

                marks += NodeMark(node.pos, node.depth, number, name, count)
            }

            for (idx in marks.indices) {
                val mark = marks[idx]
                val hasDeeperChild = idx + 1 < marks.size && marks[idx + 1].depth > mark.depth
                if (hasDeeperChild || mark.count <= 0) continue
                leaves += ChaoxingTaskPointLeaf(
                    chapterNumber = mark.number,
                    name = mark.name,
                    pendingCount = mark.count
                )
            }
        }

        val total = leaves.sumOf { it.pendingCount }
        return total to leaves
    }
}

class ChaoxingClient(
    private val client: OkHttpClient = defaultClient()
) {
    suspend fun verifySession(cookieHeader: String): Boolean {
        val text = getString(ChaoxingURLs.COURSE_LIST_URL, ChaoxingURLs.REFERER_API, cookieHeader)
        val obj = runCatching { JsonParser.parseString(text).asJsonObject }.getOrNull() ?: return false
        return obj.get("channelList")?.isJsonArray == true
    }

    suspend fun fetchHomework(cookieHeader: String): List<ChaoxingRawTask> {
        val html = getString(ChaoxingURLs.HOMEWORK_LIST_URL, ChaoxingURLs.REFERER_API, cookieHeader)
        return ChaoxingParser.parseHomework(html)
    }

    suspend fun fetchExams(cookieHeader: String): List<ChaoxingRawTask> {
        val html = getString(ChaoxingURLs.EXAM_LIST_URL, ChaoxingURLs.REFERER_API, cookieHeader)
        return ChaoxingParser.parseExams(html)
    }

    suspend fun fetchCourses(cookieHeader: String): List<ChaoxingCourseInfo> {
        val json = getString(ChaoxingURLs.COURSE_LIST_URL, ChaoxingURLs.REFERER_API, cookieHeader)
        return ChaoxingParser.parseCourses(json)
    }

    suspend fun fetchPendingTaskPoints(
        cookieHeader: String,
        courseId: Long,
        clazzId: Long,
        personId: Long
    ): Pair<Int, List<ChaoxingTaskPointLeaf>> {
        val url = ChaoxingURLs.coursePageUrl(courseId, clazzId, personId)
            ?: throw ChaoxingException.InvalidCourseTriple
        val html = getString(url, ChaoxingURLs.REFERER_COURSE, cookieHeader)
        return ChaoxingParser.parseTaskPoints(html)
    }

    private suspend fun getString(url: String, referer: String, cookieHeader: String): String =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(url)
                .get()
                .header("Cookie", cookieHeader)
                .header("User-Agent", ChaoxingURLs.DESKTOP_USER_AGENT)
                .header("Referer", referer)
                .build()
            val response = try {
                client.newCall(request).execute()
            } catch (e: Exception) {
                throw ChaoxingException.Network(e.message.orEmpty())
            }
            response.use { res ->
                val finalUrl = res.request.url.toString()
                if ("passport2.chaoxing.com/login" in finalUrl) {
                    throw ChaoxingException.AuthExpired
                }
                val body = res.body?.string().orEmpty()
                if ("<title>登录</title>" in body || "passport2.chaoxing.com/login" in body) {
                    throw ChaoxingException.AuthExpired
                }
                if (!res.isSuccessful) {
                    throw ChaoxingException.HttpStatus(res.code)
                }
                body
            }
        }

    companion object {
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .cookieJar(CookieJar.NO_COOKIES)
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }
}

data class ChaoxingSyncResult(
    val homework: List<ChaoxingRawTask>,
    val exams: List<ChaoxingRawTask>,
    val courses: List<ChaoxingCourseProgress>,
    val tasksSucceeded: Boolean,
    val coursesSucceeded: Boolean,
    val warnings: List<String>,
    val measuredAtMillis: Long
)

object ChaoxingSyncEngine {
    const val AUTO_SYNC_MIN_INTERVAL_MS = 3_600_000L

    fun shouldAutoSync(lastSyncedAtMillis: Long?, nowMillis: Long = System.currentTimeMillis()): Boolean {
        val last = lastSyncedAtMillis ?: return true
        return (nowMillis - last) >= AUTO_SYNC_MIN_INTERVAL_MS
    }

    suspend fun syncAll(
        client: ChaoxingClient,
        cookieHeader: String,
        previousCourses: List<ChaoxingCourseProgress> = emptyList(),
        measuredAtMillis: Long = System.currentTimeMillis(),
        onProgress: (String) -> Unit = {}
    ): ChaoxingSyncResult {
        val warnings = mutableListOf<String>()
        var homework = emptyList<ChaoxingRawTask>()
        var exams = emptyList<ChaoxingRawTask>()
        var homeworkSucceeded = false
        var examsSucceeded = false

        onProgress("正在读取学习通作业列表…")
        try {
            homework = client.fetchHomework(cookieHeader)
            homeworkSucceeded = true
        } catch (e: ChaoxingException.AuthExpired) {
            throw e
        } catch (e: Throwable) {
            warnings += "作业列表读取失败（${e.message ?: "网络异常"}）"
        }

        onProgress("正在读取学习通考试列表…")
        try {
            exams = client.fetchExams(cookieHeader)
            examsSucceeded = true
        } catch (e: ChaoxingException.AuthExpired) {
            throw e
        } catch (e: Throwable) {
            warnings += "考试列表读取失败（${e.message ?: "网络异常"}）"
        }

        onProgress("正在读取学习通课程列表…")
        var courseList = emptyList<ChaoxingCourseInfo>()
        var coursesSucceeded = false
        try {
            courseList = client.fetchCourses(cookieHeader)
            coursesSucceeded = true
        } catch (e: ChaoxingException.AuthExpired) {
            throw e
        } catch (e: Throwable) {
            warnings += "课程列表读取失败（${e.message ?: "网络异常"}）"
        }

        val previousByKey = previousCourses.associateBy { "${it.courseId}-${it.clazzId}" }
        val progressList = mutableListOf<ChaoxingCourseProgress>()

        if (coursesSucceeded) {
            for ((index, course) in courseList.withIndex()) {
                onProgress("正在扫描课程任务点（${index + 1}/${courseList.size}）：${course.courseName}")
                try {
                    val (pending, leaves) = client.fetchPendingTaskPoints(
                        cookieHeader = cookieHeader,
                        courseId = course.courseId,
                        clazzId = course.clazzId,
                        personId = course.personId
                    )
                    progressList += ChaoxingCourseProgress(
                        courseId = course.courseId,
                        clazzId = course.clazzId,
                        personId = course.personId,
                        courseName = course.courseName,
                        isRetired = course.isRetired,
                        pendingTaskPoints = pending,
                        pendingLeaves = leaves
                    )
                } catch (e: ChaoxingException.AuthExpired) {
                    throw e
                } catch (e: Throwable) {
                    warnings += "${course.courseName}：任务点读取失败（${e.message ?: "网络异常"}）"
                    val cached = previousByKey[course.id]
                    if (cached != null) {
                        progressList += if (cached.personId <= 0L) cached.copy(personId = course.personId) else cached
                    } else {
                        progressList += ChaoxingCourseProgress(
                            courseId = course.courseId,
                            clazzId = course.clazzId,
                            personId = course.personId,
                            courseName = course.courseName,
                            isRetired = course.isRetired,
                            pendingTaskPoints = 0,
                            pendingLeaves = emptyList()
                        )
                    }
                }
            }
        } else {
            progressList += previousCourses
        }

        val finalHomework = if (homeworkSucceeded) homework else emptyList()
        val finalExams = if (examsSucceeded) exams else emptyList()
        return ChaoxingSyncResult(
            homework = finalHomework,
            exams = finalExams,
            courses = progressList,
            tasksSucceeded = homeworkSucceeded && examsSucceeded,
            coursesSucceeded = coursesSucceeded,
            warnings = warnings,
            measuredAtMillis = measuredAtMillis
        )
    }

    fun merge(
        existingItems: List<ScheduleItem>,
        homework: List<ChaoxingRawTask>,
        exams: List<ChaoxingRawTask>,
        courses: List<ChaoxingCourseProgress>,
        tasksSucceeded: Boolean,
        coursesSucceeded: Boolean,
        measuredAtMillis: Long = System.currentTimeMillis()
    ): List<ScheduleItem> {
        val manualItems = existingItems.map { it.normalized() }.filter { it.source == ScheduleItemSource.MANUAL }
        val chaoxingItems = existingItems.map { it.normalized() }.filter { it.source == ScheduleItemSource.CHAOXING }

        val existingByExternalId = chaoxingItems.mapNotNull { item ->
            item.externalId?.takeIf { it.isNotEmpty() }?.let { it to item }
        }.toMap()
        val oldCourseItems = chaoxingItems.filter { it.externalId?.startsWith("course:") == true }
        val oldTaskItems = chaoxingItems.filter { it.externalId?.startsWith("course:") != true }

        val courseNameById = mutableMapOf<Long, String>()
        for (c in courses) {
            val name = c.courseName.trim()
            if (c.courseId > 0L && name.isNotEmpty() && courseNameById[c.courseId] == null) {
                courseNameById[c.courseId] = name
            }
        }

        val merged = mutableListOf<ScheduleItem>()
        merged += manualItems

        if (tasksSucceeded) {
            val seenExtIds = mutableSetOf<String>()
            for (task in homework + exams) {
                val extId = if (task.isExam) "exam:${task.taskRefId}" else "work:${task.taskRefId}"
                if (!seenExtIds.add(extId)) continue
                val existing = existingByExternalId[extId]
                val kind = if (task.isExam) ScheduleItemKind.ONLINE_EXAM else ScheduleItemKind.HOMEWORK
                val resolvedCourseName = if (task.isExam) {
                    courseNameById[task.courseId] ?: task.courseName
                } else {
                    task.courseName
                }

                val manualDone = existing?.manualCompleted == true
                val remoteDone = task.status.isStudentActionDone
                val isCompleted = if (manualDone) true else remoteDone
                val completedAt = if (isCompleted) existing?.completedAtMillis ?: measuredAtMillis else null

                val manualDeadline = existing?.manualDeadline == true
                val deadlineMillis: Long?
                val anchorMillis: Long?
                val remainingSec: Double?
                if (manualDeadline) {
                    deadlineMillis = existing?.deadlineMillis
                    anchorMillis = existing?.deadlineAnchorMillis
                    remainingSec = existing?.remainingSecondsAtSync
                } else if (task.remainingSeconds != null) {
                    deadlineMillis = measuredAtMillis + (task.remainingSeconds * 1000.0).toLong()
                    anchorMillis = measuredAtMillis
                    remainingSec = task.remainingSeconds
                } else {
                    deadlineMillis = existing?.deadlineMillis
                    anchorMillis = null
                    remainingSec = null
                }

                val defaultId = if (task.isExam) "cx-exam-${task.taskRefId}" else "cx-work-${task.taskRefId}"
                merged += ScheduleItem(
                    id = existing?.id ?: defaultId,
                    kind = kind,
                    title = task.title,
                    courseName = resolvedCourseName,
                    startMillis = existing?.startMillis,
                    endMillis = existing?.endMillis,
                    deadlineMillis = deadlineMillis,
                    deadlineAnchorMillis = anchorMillis,
                    remainingSecondsAtSync = remainingSec,
                    remoteStatusText = task.rawStatus,
                    isAllDay = false,
                    location = "学习通",
                    seat = "",
                    durationMinutes = existing?.durationMinutes,
                    remainingTaskCount = null,
                    note = existing?.note.orEmpty(),
                    isCompleted = isCompleted,
                    completedAtMillis = completedAt,
                    manualCompleted = manualDone,
                    manualDeadline = manualDeadline,
                    source = ScheduleItemSource.CHAOXING,
                    externalId = extId,
                    sourceUrl = task.sourceUrl,
                    createdAtMillis = existing?.createdAtMillis ?: measuredAtMillis,
                    updatedAtMillis = measuredAtMillis
                )
            }
        } else {
            merged += oldTaskItems
        }

        if (coursesSucceeded) {
            val seenCourses = mutableSetOf<String>()
            for (course in courses) {
                val extId = "course:${course.courseId}-${course.clazzId}"
                if (!seenCourses.add(extId)) continue
                val existing = existingByExternalId[extId]
                val courseUrl = course.coursePageUrl ?: existing?.sourceUrl

                if (course.pendingTaskPoints > 0) {
                    val manualDone = existing?.manualCompleted == true
                    val manualDeadline = existing?.manualDeadline == true
                    merged += ScheduleItem(
                        id = existing?.id ?: "cx-course-${course.courseId}-${course.clazzId}",
                        kind = ScheduleItemKind.ONLINE_STUDY,
                        title = "${course.courseName} 任务点",
                        courseName = course.courseName,
                        startMillis = existing?.startMillis,
                        endMillis = existing?.endMillis,
                        deadlineMillis = existing?.deadlineMillis,
                        deadlineAnchorMillis = existing?.deadlineAnchorMillis,
                        remainingSecondsAtSync = existing?.remainingSecondsAtSync,
                        remoteStatusText = "待完成任务点",
                        isAllDay = false,
                        location = "学习通",
                        seat = "",
                        durationMinutes = null,
                        remainingTaskCount = course.pendingTaskPoints,
                        note = existing?.note.orEmpty(),
                        isCompleted = manualDone,
                        completedAtMillis = if (manualDone) existing?.completedAtMillis ?: measuredAtMillis else null,
                        manualCompleted = manualDone,
                        manualDeadline = manualDeadline,
                        source = ScheduleItemSource.CHAOXING,
                        externalId = extId,
                        sourceUrl = courseUrl,
                        createdAtMillis = existing?.createdAtMillis ?: measuredAtMillis,
                        updatedAtMillis = measuredAtMillis
                    )
                } else if (existing != null) {
                    merged += existing.copy(
                        title = "${course.courseName} 任务点",
                        courseName = course.courseName,
                        remainingTaskCount = 0,
                        remoteStatusText = "已完成",
                        location = "学习通",
                        isCompleted = true,
                        completedAtMillis = existing.completedAtMillis ?: measuredAtMillis,
                        sourceUrl = courseUrl,
                        updatedAtMillis = measuredAtMillis
                    )
                }
            }
        } else {
            merged += oldCourseItems
        }

        return ScheduleStore.sorted(merged)
    }
}

data class ChaoxingUiState(
    val accountKey: String = "",
    val isConnected: Boolean = false,
    val isSyncing: Boolean = false,
    val progressText: String? = null,
    val authExpired: Boolean = false,
    val error: String? = null,
    val snapshot: ChaoxingAccountSnapshot = ChaoxingAccountSnapshot()
)

class ChaoxingController(
    private val stateStore: ChaoxingStateStorage,
    private val credentialStore: ChaoxingCredentialStorage,
    private val scheduleStore: ScheduleStorage,
    private val client: ChaoxingClient = ChaoxingClient()
) {
    private val syncMutex = Mutex()
    private val mutableState = MutableStateFlow(ChaoxingUiState())
    val state: StateFlow<ChaoxingUiState> = mutableState.asStateFlow()

    fun reload(accountKey: String) {
        if (accountKey.isBlank()) {
            clearMemory()
            return
        }
        val cookie = credentialStore.loadCookie(accountKey)
        val snapshot = stateStore.load(accountKey)
        mutableState.value = ChaoxingUiState(
            accountKey = accountKey,
            isConnected = !cookie.isNullOrBlank(),
            isSyncing = false,
            progressText = null,
            authExpired = false,
            error = null,
            snapshot = snapshot
        )
    }

    fun clearMemory() {
        mutableState.value = ChaoxingUiState()
    }

    fun cookieFor(accountKey: String): String? =
        if (accountKey.isBlank()) null else credentialStore.loadCookie(accountKey)

    suspend fun verifySession(cookieHeader: String): Boolean =
        runCatching { client.verifySession(cookieHeader) }.getOrDefault(false)

    suspend fun completeLogin(
        accountKey: String,
        cookieHeader: String,
        uidHint: String?
    ): List<ScheduleItem>? {
        if (accountKey.isBlank()) return null
        credentialStore.saveCookie(accountKey, cookieHeader)
        val currentSnap = stateStore.load(accountKey)
        val nextSnap = currentSnap.copy(accountHint = uidHint?.takeIf { it.isNotBlank() } ?: currentSnap.accountHint)
        stateStore.save(accountKey, nextSnap)
        mutableState.update {
            it.copy(
                accountKey = accountKey,
                isConnected = true,
                authExpired = false,
                error = null,
                snapshot = nextSnap
            )
        }
        return sync(accountKey, force = true)
    }

    suspend fun sync(accountKey: String, force: Boolean): List<ScheduleItem>? = syncMutex.withLock {
        if (accountKey.isBlank()) return@withLock null
        val cookie = credentialStore.loadCookie(accountKey)
        if (cookie.isNullOrBlank()) {
            mutableState.update { it.copy(isConnected = false) }
            return@withLock null
        }
        val currentSnap = stateStore.load(accountKey)
        val now = System.currentTimeMillis()
        if (!force && !ChaoxingSyncEngine.shouldAutoSync(currentSnap.syncedAtMillis, now)) {
            return@withLock null
        }

        mutableState.update {
            it.copy(
                accountKey = accountKey,
                isSyncing = true,
                progressText = "正在连接学习通…",
                error = null
            )
        }

        return try {
            val result = ChaoxingSyncEngine.syncAll(
                client = client,
                cookieHeader = cookie,
                previousCourses = currentSnap.courses,
                measuredAtMillis = now,
                onProgress = { msg ->
                    mutableState.update { it.copy(progressText = msg) }
                }
            )
            val existingItems = scheduleStore.load(accountKey)
            val mergedItems = ChaoxingSyncEngine.merge(
                existingItems = existingItems,
                homework = result.homework,
                exams = result.exams,
                courses = result.courses,
                tasksSucceeded = result.tasksSucceeded,
                coursesSucceeded = result.coursesSucceeded,
                measuredAtMillis = result.measuredAtMillis
            )
            scheduleStore.save(accountKey, mergedItems)
            val nextSnap = ChaoxingAccountSnapshot(
                syncedAtMillis = result.measuredAtMillis,
                courses = result.courses,
                warnings = result.warnings,
                accountHint = currentSnap.accountHint
            )
            stateStore.save(accountKey, nextSnap)
            mutableState.update {
                it.copy(
                    accountKey = accountKey,
                    isConnected = true,
                    isSyncing = false,
                    progressText = null,
                    authExpired = false,
                    error = null,
                    snapshot = nextSnap
                )
            }
            mergedItems
        } catch (e: ChaoxingException.AuthExpired) {
            credentialStore.deleteCookie(accountKey)
            mutableState.update {
                it.copy(
                    accountKey = accountKey,
                    isConnected = false,
                    isSyncing = false,
                    progressText = null,
                    authExpired = true,
                    error = e.message
                )
            }
            null
        } catch (e: Throwable) {
            mutableState.update {
                it.copy(
                    accountKey = accountKey,
                    isSyncing = false,
                    progressText = null,
                    error = e.message ?: "学习通同步失败"
                )
            }
            null
        }
    }

    suspend fun disconnect(accountKey: String, removeSyncedItems: Boolean): List<ScheduleItem>? = syncMutex.withLock {
        if (accountKey.isBlank()) return@withLock null
        credentialStore.deleteCookie(accountKey)
        stateStore.clear(accountKey)
        val updatedItems = if (removeSyncedItems) {
            val filtered = scheduleStore.load(accountKey)
                .filterNot { it.source == ScheduleItemSource.CHAOXING }
            scheduleStore.save(accountKey, filtered)
            filtered
        } else {
            null
        }
        mutableState.update {
            it.copy(
                accountKey = accountKey,
                isConnected = false,
                isSyncing = false,
                progressText = null,
                authExpired = false,
                error = null,
                snapshot = ChaoxingAccountSnapshot()
            )
        }
        updatedItems
    }
}

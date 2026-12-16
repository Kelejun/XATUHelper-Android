package com.xatune.app.data

import com.google.gson.JsonElement
import com.google.gson.JsonParser
import com.xatune.app.model.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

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

    fun cookieValue(name: String, cookieHeader: String): String? {
        for (rawPart in cookieHeader.split(';')) {
            val part = rawPart.trim()
            val eq = part.indexOf('=')
            if (eq <= 0) continue
            val key = part.substring(0, eq).trim()
            if (key != name) continue
            val value = part.substring(eq + 1).trim()
            if (value.isNotEmpty()) return value
        }
        return null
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

    private fun parseOptionalEpochMillis(element: JsonElement?): Long? {
        val value = readLong(element)
        return when {
            value > 1_000_000_000_000L -> value
            value > 1_000_000_000L -> value * 1_000L
            else -> null
        }
    }

    private fun hasNonEmptyValue(element: JsonElement?): Boolean {
        if (element == null || element.isJsonNull) return false
        if (element.isJsonPrimitive) {
            val p = element.asJsonPrimitive
            return when {
                p.isString -> p.asString.trim().isNotEmpty()
                p.isNumber -> runCatching { p.asLong > 0L }.getOrDefault(false)
                p.isBoolean -> p.asBoolean
                else -> false
            }
        }
        return true
    }

    /**
     * 解析 `backclazzdata?view=json&rss=1` 课程列表 JSON；
     * 以 `content.state == 1` 判定已结课（`content.isretire` 为退课相关字段而非结课标记），不做预过滤。
     */
    fun parseCourses(jsonText: String): List<ChaoxingCourseInfo> {
        val root = runCatching { JsonParser.parseString(jsonText).asJsonObject }.getOrNull() ?: return emptyList()
        val channels = root.getAsJsonArray("channelList") ?: return emptyList()

        val list = mutableListOf<ChaoxingCourseInfo>()
        val seen = mutableSetOf<String>()

        for (channelEl in channels) {
            if (!channelEl.isJsonObject) continue
            val channelObj = channelEl.asJsonObject
            val content = channelObj.getAsJsonObject("content") ?: continue
            val clazzId = readLong(content.get("id"))
            val contentCpi = readLong(content.get("cpi"))
            val personId = if (contentCpi > 0L) contentCpi else readLong(channelObj.get("cpi"))
            val clazzName = readString(content.get("name"))
            val isRetired = readLong(content.get("state")) == 1L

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

            val endDateMillis = parseOptionalEpochMillis(content.get("enddate"))
            val resolvedName = courseName.ifEmpty { clazzName }
            list += ChaoxingCourseInfo(
                courseId = courseId,
                clazzId = clazzId,
                personId = personId,
                clazzName = clazzName,
                courseName = resolvedName,
                isRetired = isRetired,
                endDateMillis = endDateMillis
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

    fun parseCourseActivities(
        jsonText: String,
        courseId: Long,
        clazzId: Long,
        courseName: String,
        fid: String,
        personId: Long
    ): List<ChaoxingRawActivity> {
        val root = runCatching { JsonParser.parseString(jsonText).asJsonObject }.getOrNull() ?: return emptyList()
        val dataObj = root.getAsJsonObject("data") ?: return emptyList()
        val activeList = dataObj.getAsJsonArray("activeList") ?: return emptyList()

        val results = mutableListOf<ChaoxingRawActivity>()
        val seen = mutableSetOf<Long>()

        for (el in activeList) {
            if (!el.isJsonObject) continue
            val item = el.asJsonObject
            val activeId = readLong(item.get("id"))
            if (activeId <= 0L || !seen.add(activeId)) continue

            val activeType = readLong(item.get("activeType")).toInt()
            val resolvedType = if (activeType > 0) activeType else readLong(item.get("type")).toInt()
            val kind = ChaoxingActivityKind.fromActiveType(resolvedType) ?: continue

            val rawTitle = readString(item.get("nameOne"))
            val title = decodeHtmlEntities(rawTitle.ifEmpty { kind.label })
            val rawRemaining = readString(item.get("nameFour"))
            val statusNum = readLong(item.get("status"))
            val startDateMillis = parseOptionalEpochMillis(item.get("startTime"))
            val endDateMillis = parseOptionalEpochMillis(item.get("endTime"))

            val status: ChaoxingTaskStatus
            val rawStatus: String
            if (statusNum == 2L) {
                status = ChaoxingTaskStatus.COMPLETED
                rawStatus = "${kind.label} · 已结束"
            } else {
                status = ChaoxingTaskStatus.NOT_STARTED
                rawStatus = if (kind == ChaoxingActivityKind.GROUP_TASK) "分组任务 · 未提交" else "主题讨论 · 进行中"
            }

            val fallbackUrl = when (kind) {
                ChaoxingActivityKind.GROUP_TASK ->
                    ChaoxingURLs.groupTaskDetailUrl(activeId, courseId, clazzId, fid).orEmpty()
                ChaoxingActivityKind.TOPIC_DISCUSS ->
                    ChaoxingURLs.activeListPageUrl(courseId, clazzId, personId).orEmpty()
            }

            results += ChaoxingRawActivity(
                activeId = activeId,
                courseId = courseId,
                clazzId = clazzId,
                kind = kind,
                title = title,
                courseName = courseName,
                rawStatus = rawStatus,
                status = status,
                startDateMillis = startDateMillis,
                endDateMillis = endDateMillis,
                remainingSeconds = parseRemainingSeconds(rawRemaining),
                sourceUrl = fallbackUrl
            )
        }
        return results
    }

    fun parseGroupTaskSubmissionStatus(jsonText: String): Pair<Boolean, Boolean> {
        val root = runCatching { JsonParser.parseString(jsonText).asJsonObject }.getOrNull() ?: return false to false
        val dataObj = root.getAsJsonObject("data") ?: return false to false

        val groupInfo = dataObj.getAsJsonObject("taskGroupInfo")
        val userAttend = dataObj.getAsJsonObject("pptUserAttend")

        val hasGroupSubmitTime = hasNonEmptyValue(groupInfo?.get("submitTime"))
        val groupSubmitted = readLong(groupInfo?.get("submitStatus")) > 0L ||
            readLong(groupInfo?.get("stusubnum")) > 0L ||
            hasGroupSubmitTime

        val hasUserSubmitTime = hasNonEmptyValue(userAttend?.get("submittime"))
        val userSubmitted = readLong(userAttend?.get("status")) > 0L || hasUserSubmitTime

        val isMarked = readLong(groupInfo?.get("ifMark")) > 0L || readLong(groupInfo?.get("ifMarkGroup")) > 0L
        return (groupSubmitted || userSubmitted) to isMarked
    }

    fun parseTopicDiscussUrl(jsonText: String, personId: Long): String? {
        val root = runCatching { JsonParser.parseString(jsonText).asJsonObject }.getOrNull() ?: return null
        val dataObj = root.getAsJsonObject("data") ?: return null
        var rawUrl = readString(dataObj.get("topicV3Url"))
        if (rawUrl.isEmpty()) return null
        if (personId > 0L) {
            if ("cpi=&" in rawUrl) {
                rawUrl = rawUrl.replace("cpi=&", "cpi=$personId&")
            } else if (rawUrl.endsWith("cpi=")) {
                rawUrl += personId.toString()
            }
        }
        return rawUrl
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

    suspend fun fetchCourseActivities(
        cookieHeader: String,
        courseId: Long,
        clazzId: Long,
        personId: Long,
        courseName: String,
        fid: String,
        uid: String?
    ): List<ChaoxingRawActivity> {
        val listUrl = ChaoxingURLs.activeListUrl(courseId, clazzId, fid) ?: return emptyList()
        val json = getString(listUrl, ChaoxingURLs.REFERER_MOBILE, cookieHeader)
        val activities = ChaoxingParser.parseCourseActivities(
            jsonText = json,
            courseId = courseId,
            clazzId = clazzId,
            courseName = courseName,
            fid = fid,
            personId = personId
        ).toMutableList()

        for (idx in activities.indices) {
            val activity = activities[idx]
            if (activity.status != ChaoxingTaskStatus.NOT_STARTED) continue
            when (activity.kind) {
                ChaoxingActivityKind.GROUP_TASK -> {
                    val puid = uid?.takeIf { it.isNotBlank() } ?: continue
                    val infoUrl = ChaoxingURLs.groupTaskMyInfoUrl(activity.activeId, puid) ?: continue
                    try {
                        val infoJson = getString(infoUrl, ChaoxingURLs.REFERER_MOBILE, cookieHeader)
                        val (submitted, isMarked) = ChaoxingParser.parseGroupTaskSubmissionStatus(infoJson)
                        if (submitted) {
                            activities[idx] = activity.copy(
                                status = ChaoxingTaskStatus.COMPLETED,
                                rawStatus = if (isMarked) "分组任务 · 已批阅" else "分组任务 · 已提交"
                            )
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: ChaoxingException.AuthExpired) {
                        throw e
                    } catch (_: Throwable) {
                        // 单条分组详情失败时保留“未提交”兜底，不中断课程同步
                    }
                }
                ChaoxingActivityKind.TOPIC_DISCUSS -> {
                    val topicUrl = ChaoxingURLs.topicDiscussInfoUrl(activity.activeId) ?: continue
                    try {
                        val topicJson = getString(topicUrl, ChaoxingURLs.REFERER_MOBILE, cookieHeader)
                        val resolvedUrl = ChaoxingParser.parseTopicDiscussUrl(topicJson, personId)
                        if (!resolvedUrl.isNullOrBlank()) {
                            activities[idx] = activity.copy(sourceUrl = resolvedUrl)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: ChaoxingException.AuthExpired) {
                        throw e
                    } catch (_: Throwable) {
                        // 主题讨论跳转信息失败时保留课程任务列表兜底链接
                    }
                }
            }
        }
        return activities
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
    val activities: List<ChaoxingRawActivity> = emptyList(),
    val tasksSucceeded: Boolean,
    val coursesSucceeded: Boolean,
    val warnings: List<String>,
    val measuredAtMillis: Long,
    val activeTaskCourseIds: Set<Long> = emptySet(),
    val fetchedCourseIds: Set<String> = emptySet(),
    val skippedCourseCount: Int = 0
)

object ChaoxingSyncEngine {
    const val AUTO_SYNC_MIN_INTERVAL_MS = 3_600_000L
    const val FALLBACK_COURSE_LIMIT = 15
    const val MAX_CONCURRENT_COURSE_FETCHES = 3

    private val semesterPrefixRegex = Regex(
        """^\s*(?:20\d{2}(?:[-—~]20\d{2})?(?:[-—]?\d)?(?:秋|春|夏|冬|上|下)?[-—_\s·:：]*)+"""
    )
    private val bracketAnnotationRegex = Regex(
        """(\([^)]*\)|（[^）]*）|\[[^\]]*\]|【[^】]*】)"""
    )
    private val trailingLevelRegex = Regex(
        """(?:iii|iv|ii|[abc1234iⅠⅡⅢⅣ一二三四])$"""
    )
    private val punctuationAndSpaceRegex = Regex("""[\s\-_·:：/《》]+""")

    fun shouldAutoSync(lastSyncedAtMillis: Long?, nowMillis: Long = System.currentTimeMillis()): Boolean {
        val last = lastSyncedAtMillis ?: return true
        return (nowMillis - last) >= AUTO_SYNC_MIN_INTERVAL_MS
    }

    fun normalizeCourseName(raw: String): String {
        var text = raw.trim().lowercase()
        if (text.isEmpty()) return ""
        text = semesterPrefixRegex.replace(text, "")
        text = bracketAnnotationRegex.replace(text, "")
        text = punctuationAndSpaceRegex.replace(text, "")
        val match = trailingLevelRegex.find(text)
        if (match != null && match.range.first >= 2) {
            text = text.substring(0, match.range.first)
        }
        return text
    }

    fun matchesTimetable(courseName: String, normalizedTimetableNames: Set<String>): Boolean {
        val norm = normalizeCourseName(courseName)
        if (norm.isEmpty()) return false
        if (norm in normalizedTimetableNames) return true
        if (norm.length < 3) return false
        return normalizedTimetableNames.any { candidate ->
            candidate.length >= 3 && (norm.contains(candidate) || candidate.contains(norm))
        }
    }

    fun activeTaskCourseIds(tasks: List<ChaoxingRawTask>): Set<Long> =
        tasks.mapNotNull { task ->
            if (task.courseId > 0L && (!task.status.isStudentActionDone || task.remainingSeconds != null)) {
                task.courseId
            } else {
                null
            }
        }.toSet()

    fun classifyCourses(
        courses: List<ChaoxingCourseInfo>,
        activeTaskCourseIds: Set<Long>,
        timetableCourseNames: List<String>,
        trackedCourseIds: Set<String>,
        excludedCourseIds: Set<String>,
        includeAllActive: Boolean = false
    ): Map<String, ChaoxingCourseSyncReason> {
        val normalizedTimetable = timetableCourseNames
            .map(::normalizeCourseName)
            .filter { it.isNotEmpty() }
            .toSet()

        val reasons = linkedMapOf<String, ChaoxingCourseSyncReason>()
        var hasExplicitAnchor = false

        for (course in courses) {
            val reason = when {
                course.id in excludedCourseIds -> ChaoxingCourseSyncReason.EXCLUDED
                course.id in trackedCourseIds -> {
                    hasExplicitAnchor = true
                    ChaoxingCourseSyncReason.PINNED
                }
                course.courseId in activeTaskCourseIds -> {
                    hasExplicitAnchor = true
                    ChaoxingCourseSyncReason.ACTIVE_TASK
                }
                course.isRetired -> ChaoxingCourseSyncReason.RETIRED
                includeAllActive -> ChaoxingCourseSyncReason.FALLBACK_RECENT
                matchesTimetable(course.courseName, normalizedTimetable) -> {
                    hasExplicitAnchor = true
                    ChaoxingCourseSyncReason.CURRENT_TIMETABLE
                }
                else -> ChaoxingCourseSyncReason.INACTIVE_HISTORY
            }
            reasons[course.id] = reason
        }

        if (!includeAllActive && !hasExplicitAnchor) {
            var promoted = 0
            for (course in courses) {
                if (reasons[course.id] == ChaoxingCourseSyncReason.INACTIVE_HISTORY) {
                    if (promoted >= FALLBACK_COURSE_LIMIT) break
                    reasons[course.id] = ChaoxingCourseSyncReason.FALLBACK_RECENT
                    promoted++
                }
            }
        }

        return reasons
    }

    suspend fun syncAll(
        client: ChaoxingClient,
        cookieHeader: String,
        previousCourses: List<ChaoxingCourseProgress> = emptyList(),
        timetableCourseNames: List<String> = emptyList(),
        trackedCourseIds: Set<String> = emptySet(),
        excludedCourseIds: Set<String> = emptySet(),
        includeAllActive: Boolean = false,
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
        } catch (e: CancellationException) {
            throw e
        } catch (e: ChaoxingException.AuthExpired) {
            throw e
        } catch (e: Throwable) {
            warnings += "作业列表读取失败（${e.message ?: "网络异常"}）"
        }

        onProgress("正在读取学习通考试列表…")
        try {
            exams = client.fetchExams(cookieHeader)
            examsSucceeded = true
        } catch (e: CancellationException) {
            throw e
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
        } catch (e: CancellationException) {
            throw e
        } catch (e: ChaoxingException.AuthExpired) {
            throw e
        } catch (e: Throwable) {
            warnings += "课程列表读取失败（${e.message ?: "网络异常"}）"
        }

        val activeIds = activeTaskCourseIds(homework + exams)
        val previousByKey = previousCourses.associateBy { it.id }
        val progressList = mutableListOf<ChaoxingCourseProgress>()
        val allActivities = mutableListOf<ChaoxingRawActivity>()
        var fetchedCourseIds = emptySet<String>()
        var skippedCourseCount = 0

        if (coursesSucceeded) {
            val reasons = classifyCourses(
                courses = courseList,
                activeTaskCourseIds = activeIds,
                timetableCourseNames = timetableCourseNames,
                trackedCourseIds = trackedCourseIds,
                excludedCourseIds = excludedCourseIds,
                includeAllActive = includeAllActive
            )
            val targetIndices = courseList.indices.filter { reasons[courseList[it].id]?.shouldFetch == true }
            fetchedCourseIds = targetIndices.map { courseList[it].id }.toSet()
            skippedCourseCount = (courseList.size - targetIndices.size).coerceAtLeast(0)

            if (skippedCourseCount > 0 && targetIndices.isNotEmpty()) {
                onProgress("已筛选 ${targetIndices.size}/${courseList.size} 门活跃课程…")
            }

            val fid = ChaoxingCookieHelper.cookieValue("fid", cookieHeader) ?: "0"
            val uid = ChaoxingCookieHelper.cookieValue("_uid", cookieHeader)

            data class CourseFetchOutput(
                val index: Int,
                val progress: ChaoxingCourseProgress?,
                val activities: List<ChaoxingRawActivity>,
                val warnings: List<String>
            )

            val fetchedByIndex = mutableMapOf<Int, CourseFetchOutput>()
            if (targetIndices.isNotEmpty()) {
                val semaphore = Semaphore(MAX_CONCURRENT_COURSE_FETCHES)
                val completedCounter = AtomicInteger(0)
                val totalTargets = targetIndices.size

                val outputs = coroutineScope {
                    targetIndices.map { idx ->
                        async {
                            semaphore.withPermit {
                                val course = courseList[idx]
                                val cached = previousByKey[course.id]
                                val courseWarnings = mutableListOf<String>()
                                var resolvedProgress: ChaoxingCourseProgress? = null

                                try {
                                    val (pending, leaves) = client.fetchPendingTaskPoints(
                                        cookieHeader = cookieHeader,
                                        courseId = course.courseId,
                                        clazzId = course.clazzId,
                                        personId = course.personId
                                    )
                                    resolvedProgress = ChaoxingCourseProgress(
                                        courseId = course.courseId,
                                        clazzId = course.clazzId,
                                        personId = course.personId,
                                        courseName = course.courseName,
                                        clazzName = course.clazzName,
                                        isRetired = course.isRetired,
                                        pendingTaskPoints = pending,
                                        pendingLeaves = leaves,
                                        lastCheckedAtMillis = measuredAtMillis
                                    )
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: ChaoxingException.AuthExpired) {
                                    throw e
                                } catch (e: Throwable) {
                                    courseWarnings += "${course.courseName}：任务点读取失败（${e.message ?: "网络异常"}）"
                                    if (cached != null) {
                                        resolvedProgress = cached.copy(
                                            personId = if (cached.personId <= 0L) course.personId else cached.personId,
                                            courseName = course.courseName,
                                            clazzName = course.clazzName,
                                            isRetired = course.isRetired,
                                            lastCheckedAtMillis = measuredAtMillis
                                        )
                                    }
                                }

                                var courseActivities = emptyList<ChaoxingRawActivity>()
                                try {
                                    courseActivities = client.fetchCourseActivities(
                                        cookieHeader = cookieHeader,
                                        courseId = course.courseId,
                                        clazzId = course.clazzId,
                                        personId = course.personId,
                                        courseName = course.courseName,
                                        fid = fid,
                                        uid = uid
                                    )
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: ChaoxingException.AuthExpired) {
                                    throw e
                                } catch (e: Throwable) {
                                    courseWarnings += "${course.courseName}：分组/讨论读取失败（${e.message ?: "网络异常"}）"
                                }

                                val done = completedCounter.incrementAndGet()
                                onProgress("正在读取课程任务与活动 $done/$totalTargets：${course.courseName}")
                                CourseFetchOutput(idx, resolvedProgress, courseActivities, courseWarnings)
                            }
                        }
                    }.awaitAll()
                }
                for (out in outputs) {
                    fetchedByIndex[out.index] = out
                }
            }

            for ((index, course) in courseList.withIndex()) {
                val out = fetchedByIndex[index]
                if (out != null) {
                    warnings += out.warnings
                    allActivities += out.activities
                }
                val fetchedProgress = out?.progress
                if (fetchedProgress != null) {
                    progressList += fetchedProgress
                } else {
                    val cached = previousByKey[course.id]
                    progressList += ChaoxingCourseProgress(
                        courseId = course.courseId,
                        clazzId = course.clazzId,
                        personId = course.personId,
                        courseName = course.courseName,
                        clazzName = course.clazzName,
                        isRetired = course.isRetired,
                        pendingTaskPoints = 0,
                        pendingLeaves = emptyList(),
                        lastCheckedAtMillis = cached?.lastCheckedAtMillis
                    )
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
            activities = allActivities,
            tasksSucceeded = homeworkSucceeded && examsSucceeded,
            coursesSucceeded = coursesSucceeded,
            warnings = warnings,
            measuredAtMillis = measuredAtMillis,
            activeTaskCourseIds = activeIds,
            fetchedCourseIds = fetchedCourseIds,
            skippedCourseCount = skippedCourseCount
        )
    }

    fun merge(
        existingItems: List<ScheduleItem>,
        homework: List<ChaoxingRawTask>,
        exams: List<ChaoxingRawTask>,
        courses: List<ChaoxingCourseProgress>,
        tasksSucceeded: Boolean,
        coursesSucceeded: Boolean,
        measuredAtMillis: Long = System.currentTimeMillis(),
        syncedCourseIds: Set<String>? = null,
        activities: List<ChaoxingRawActivity> = emptyList(),
        activitiesSucceeded: Boolean = true
    ): List<ScheduleItem> {
        val normalizedExisting = existingItems.map { it.normalized() }
        val manualItems = normalizedExisting.filter { it.source == ScheduleItemSource.MANUAL }
        val chaoxingItems = normalizedExisting.filter { it.source == ScheduleItemSource.CHAOXING }

        val existingByExternalId = mutableMapOf<String, ScheduleItem>()
        val oldCourseItems = mutableListOf<ScheduleItem>()
        val oldActivityItems = mutableListOf<ScheduleItem>()
        val oldTaskItems = mutableListOf<ScheduleItem>()

        for (item in chaoxingItems) {
            val extId = item.externalId
            if (!extId.isNullOrEmpty()) {
                existingByExternalId[extId] = item
                when {
                    extId.startsWith("course:") -> oldCourseItems += item
                    extId.startsWith("group:") || extId.startsWith("discuss:") -> oldActivityItems += item
                    else -> oldTaskItems += item
                }
            } else {
                oldTaskItems += item
            }
        }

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
                    if (task.remainingSeconds != null) {
                        anchorMillis = measuredAtMillis
                        remainingSec = task.remainingSeconds
                    } else if (remoteDone) {
                        anchorMillis = existing?.deadlineAnchorMillis
                        remainingSec = existing?.remainingSecondsAtSync
                    } else {
                        anchorMillis = null
                        remainingSec = null
                    }
                } else if (task.remainingSeconds != null) {
                    deadlineMillis = measuredAtMillis + (task.remainingSeconds * 1000.0).toLong()
                    anchorMillis = measuredAtMillis
                    remainingSec = task.remainingSeconds
                } else if (remoteDone) {
                    deadlineMillis = existing?.deadlineMillis
                    anchorMillis = existing?.deadlineAnchorMillis
                    remainingSec = existing?.remainingSecondsAtSync
                } else {
                    deadlineMillis = null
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
                if (syncedCourseIds != null && course.id !in syncedCourseIds) continue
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
                        startMillis = null,
                        endMillis = null,
                        deadlineMillis = if (manualDeadline) existing?.deadlineMillis else null,
                        deadlineAnchorMillis = null,
                        remainingSecondsAtSync = null,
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

        if (activitiesSucceeded) {
            val recentEndedCutoff = measuredAtMillis - 7L * 86_400_000L
            val seenActivityExtIds = mutableSetOf<String>()
            for (activity in activities) {
                val prefix = activity.kind.externalIdPrefix
                val extId = "$prefix:${activity.activeId}"
                if (!seenActivityExtIds.add(extId)) continue

                val existing = existingByExternalId[extId]
                if (existing == null && activity.status == ChaoxingTaskStatus.COMPLETED) {
                    val endMs = activity.endDateMillis
                    if (endMs == null || endMs < recentEndedCutoff) {
                        continue
                    }
                }

                val remoteDeadline = activity.endDateMillis
                    ?: activity.remainingSeconds?.let { measuredAtMillis + (it * 1000.0).toLong() }
                val remoteRemaining = remoteDeadline?.let { (it - measuredAtMillis) / 1000.0 }
                val manualDeadline = existing?.manualDeadline == true
                val remoteDone = activity.status.isStudentActionDone

                val deadlineMillis: Long?
                val anchorMillis: Long?
                val remainingSec: Double?
                if (manualDeadline) {
                    deadlineMillis = existing?.deadlineMillis
                    if (remoteRemaining != null) {
                        anchorMillis = measuredAtMillis
                        remainingSec = remoteRemaining
                    } else if (remoteDone) {
                        anchorMillis = existing?.deadlineAnchorMillis
                        remainingSec = existing?.remainingSecondsAtSync
                    } else {
                        anchorMillis = null
                        remainingSec = null
                    }
                } else if (remoteDeadline != null && remoteRemaining != null) {
                    deadlineMillis = remoteDeadline
                    anchorMillis = measuredAtMillis
                    remainingSec = remoteRemaining
                } else if (remoteDone) {
                    deadlineMillis = existing?.deadlineMillis
                    anchorMillis = existing?.deadlineAnchorMillis
                    remainingSec = existing?.remainingSecondsAtSync
                } else {
                    deadlineMillis = null
                    anchorMillis = null
                    remainingSec = null
                }

                val manualDone = existing?.manualCompleted == true
                val isCompleted = if (manualDone) true else remoteDone
                val completedAt = if (isCompleted) existing?.completedAtMillis ?: measuredAtMillis else null

                merged += ScheduleItem(
                    id = existing?.id ?: "cx-$prefix-${activity.activeId}",
                    kind = ScheduleItemKind.HOMEWORK,
                    title = activity.title,
                    courseName = activity.courseName,
                    startMillis = existing?.startMillis ?: activity.startDateMillis,
                    endMillis = existing?.endMillis,
                    deadlineMillis = deadlineMillis,
                    deadlineAnchorMillis = anchorMillis,
                    remainingSecondsAtSync = remainingSec,
                    remoteStatusText = activity.rawStatus,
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
                    sourceUrl = activity.sourceUrl,
                    createdAtMillis = existing?.createdAtMillis ?: measuredAtMillis,
                    updatedAtMillis = measuredAtMillis
                )
            }
        } else {
            merged += oldActivityItems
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
        uidHint: String?,
        timetableCourseNames: List<String> = emptyList()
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
        return sync(accountKey, force = true, timetableCourseNames = timetableCourseNames)
    }

    suspend fun sync(
        accountKey: String,
        force: Boolean,
        timetableCourseNames: List<String> = emptyList(),
        includeAllActive: Boolean = false
    ): List<ScheduleItem>? = syncMutex.withLock {
        if (accountKey.isBlank()) return@withLock null
        val cookie = credentialStore.loadCookie(accountKey)
        if (cookie.isNullOrBlank()) {
            mutableState.update { it.copy(isConnected = false) }
            return@withLock null
        }
        val currentSnap = stateStore.load(accountKey)
        val now = System.currentTimeMillis()
        if (!force && !includeAllActive && !ChaoxingSyncEngine.shouldAutoSync(currentSnap.syncedAtMillis, now)) {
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
                timetableCourseNames = timetableCourseNames,
                trackedCourseIds = currentSnap.trackedCourseIds.toSet(),
                excludedCourseIds = currentSnap.excludedCourseIds.toSet(),
                includeAllActive = includeAllActive,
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
                measuredAtMillis = result.measuredAtMillis,
                syncedCourseIds = if (result.coursesSucceeded) result.fetchedCourseIds else null,
                activities = result.activities,
                activitiesSucceeded = result.coursesSucceeded
            )
            scheduleStore.save(accountKey, mergedItems)
            val nextSnap = ChaoxingAccountSnapshot(
                syncedAtMillis = result.measuredAtMillis,
                courses = result.courses,
                warnings = result.warnings,
                accountHint = currentSnap.accountHint,
                trackedCourseIds = currentSnap.trackedCourseIds,
                excludedCourseIds = currentSnap.excludedCourseIds,
                activeTaskCourseIds = result.activeTaskCourseIds.sorted()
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

    /** 仅拉取作业与考试列表用于轻量回补（例如历史条目缺少同步时间锚点时的恢复）。 */
    suspend fun syncTasksOnly(accountKey: String): List<ScheduleItem>? = syncMutex.withLock {
        if (accountKey.isBlank()) return@withLock null
        val cookie = credentialStore.loadCookie(accountKey) ?: return@withLock null
        val currentSnap = stateStore.load(accountKey)
        val now = System.currentTimeMillis()
        return try {
            val homework = client.fetchHomework(cookie)
            val exams = client.fetchExams(cookie)
            val existingItems = scheduleStore.load(accountKey)
            val mergedItems = ChaoxingSyncEngine.merge(
                existingItems = existingItems,
                homework = homework,
                exams = exams,
                courses = currentSnap.courses,
                tasksSucceeded = true,
                coursesSucceeded = false,
                measuredAtMillis = now,
                syncedCourseIds = null,
                activities = emptyList(),
                activitiesSucceeded = false
            )
            scheduleStore.save(accountKey, mergedItems)
            mergedItems
        } catch (e: ChaoxingException.AuthExpired) {
            credentialStore.deleteCookie(accountKey)
            mutableState.update {
                it.copy(
                    accountKey = accountKey,
                    isConnected = false,
                    authExpired = true,
                    error = e.message
                )
            }
            null
        } catch (_: Throwable) {
            null
        }
    }

    fun courseSyncReasons(timetableCourseNames: List<String>): Map<String, ChaoxingCourseSyncReason> {
        val snap = mutableState.value.snapshot
        val infos = snap.courses.map {
            ChaoxingCourseInfo(
                courseId = it.courseId,
                clazzId = it.clazzId,
                personId = it.personId,
                clazzName = it.clazzName,
                courseName = it.courseName,
                isRetired = it.isRetired
            )
        }
        return ChaoxingSyncEngine.classifyCourses(
            courses = infos,
            activeTaskCourseIds = snap.activeTaskCourseIds.toSet(),
            timetableCourseNames = timetableCourseNames,
            trackedCourseIds = snap.trackedCourseIds.toSet(),
            excludedCourseIds = snap.excludedCourseIds.toSet(),
            includeAllActive = false
        )
    }

    fun setCourseSyncEnabled(accountKey: String, courseKey: String, enabled: Boolean) {
        if (accountKey.isBlank()) return
        val currentSnap = stateStore.load(accountKey)
        val tracked = currentSnap.trackedCourseIds.toMutableSet()
        val excluded = currentSnap.excludedCourseIds.toMutableSet()
        if (enabled) {
            tracked += courseKey
            excluded -= courseKey
        } else {
            excluded += courseKey
            tracked -= courseKey
        }
        val nextSnap = currentSnap.copy(
            trackedCourseIds = tracked.sorted(),
            excludedCourseIds = excluded.sorted()
        )
        stateStore.save(accountKey, nextSnap)
        mutableState.update { it.copy(snapshot = nextSnap) }
    }

    fun resetCourseSelection(accountKey: String) {
        if (accountKey.isBlank()) return
        val currentSnap = stateStore.load(accountKey)
        val nextSnap = currentSnap.copy(
            trackedCourseIds = emptyList(),
            excludedCourseIds = emptyList()
        )
        stateStore.save(accountKey, nextSnap)
        mutableState.update { it.copy(snapshot = nextSnap) }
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

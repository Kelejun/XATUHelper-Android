package com.xatune.app.data

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.xatune.app.model.ChaoxingCourseInfo
import com.xatune.app.model.ChaoxingCourseProgress
import com.xatune.app.model.ChaoxingError
import com.xatune.app.model.ChaoxingRawTask
import com.xatune.app.model.ChaoxingTaskPointLeaf
import com.xatune.app.model.ChaoxingTaskStatus
import com.xatune.app.model.ChaoxingURLs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/** 单个学习通 Cookie（Android 侧轻量等价物，时间使用 epoch millis）。 */
data class ChaoxingCookie(
    val name: String,
    val value: String,
    val domain: String,
    val path: String = "/",
    val expiresAt: Long? = null,
    val hostOnly: Boolean = false
)

/** 提取 / 粘贴解析得到的学习通会话。 */
data class ChaoxingCookieSession(
    val cookieHeader: String,
    val uid: String
)

/** 解析任务点 HTML 的结果。 */
data class ChaoxingTaskPoints(
    val pendingTotal: Int,
    val leaves: List<ChaoxingTaskPointLeaf>
)

/** `fetchAll` 的完整抓取结果（含逐课任务点与告警）。 */
data class ChaoxingFetchResult(
    val homework: List<ChaoxingRawTask>,
    val exams: List<ChaoxingRawTask>,
    val courses: List<ChaoxingCourseProgress>,
    val warnings: List<String>,
    val measuredAt: Long
)

/**
 * 学习通 Cookie 提取、粘贴解析与 WebView 注入辅助工具。
 * 行为与 iOS ChaoxingCookieHelper 一致。
 */
object ChaoxingCookieHelper {
    private val domainPriority: Map<String, Int> = mapOf(
        "mooc1-api.chaoxing.com" to 6,
        "mooc1-2.chaoxing.com" to 5,
        "mooc1.chaoxing.com" to 4,
        ".chaoxing.com" to 3,
        "chaoxing.com" to 3,
        "i.chaoxing.com" to 2,
        "passport2.chaoxing.com" to 1
    )

    /** 查询某域名的优先级（测试与调试用）。 */
    @JvmStatic
    fun priorityOf(domain: String): Int {
        val normalized = domain.lowercase()
        return domainPriority[normalized] ?: if (normalized.startsWith(".")) 2 else 1
    }

    @JvmStatic
    fun isChaoxingDomain(domain: String): Boolean {
        val normalized = domain.trim().lowercase()
        val bare = if (normalized.startsWith(".")) normalized.drop(1) else normalized
        return bare == "chaoxing.com" || bare.endsWith(".chaoxing.com")
    }

    /**
     * 从一组 Cookie 中按域名优先级去重提取学习通 Cookie 头与 `_uid`。
     * 同名 Cookie 保留优先级更高者；过期 Cookie 忽略；无 `_uid` 返回 null。
     */
    @JvmStatic
    @JvmOverloads
    fun extractSession(
        cookies: List<ChaoxingCookie>,
        now: Long = System.currentTimeMillis()
    ): ChaoxingCookieSession? {
        val bestByName = LinkedHashMap<String, Pair<ChaoxingCookie, Int>>()
        for (cookie in cookies) {
            if (!isChaoxingDomain(cookie.domain)) continue
            val expires = cookie.expiresAt
            if (expires != null && expires <= now) continue
            val domain = cookie.domain.lowercase()
            val priority = domainPriority[domain] ?: if (domain.startsWith(".")) 2 else 1
            val existing = bestByName[cookie.name]
            if (existing != null) {
                if (priority > existing.second) {
                    bestByName[cookie.name] = cookie to priority
                }
            } else {
                bestByName[cookie.name] = cookie to priority
            }
        }

        val uidCookie = bestByName["_uid"]?.first ?: return null
        val uid = uidCookie.value
        if (uid.trim().isEmpty()) return null

        val header = bestByName.keys
            .sorted()
            .mapNotNull { name ->
                val value = bestByName[name]?.first?.value ?: return@mapNotNull null
                "$name=$value"
            }
            .joinToString("; ")
        if (header.isEmpty()) return null
        return ChaoxingCookieSession(header, uid)
    }

    /**
     * 解析用户手工粘贴的 Cookie 字符串（支持 `;` / 换行分隔、`Cookie:` 前缀、引号包裹）。
     * 名称顺序按首次出现顺序保留，重复名称取最后一次的值。
     */
    @JvmStatic
    fun parsePastedCookieHeader(raw: String): ChaoxingCookieSession? {
        var text = raw.trim()
        if (text.lowercase().startsWith("cookie:")) {
            text = text.substring("cookie:".length).trim()
        }
        text = text.trim { it == '\\' || it == '"' || it == '\'' }

        val parts = text.replace("\r\n", "\n").split(Regex("[;\\n]"))
        val pairs = LinkedHashMap<String, String>()
        val orderedNames = mutableListOf<String>()
        for (rawPart in parts) {
            val part = rawPart.trim()
            val eqIndex = part.indexOf('=')
            if (eqIndex < 0) continue
            val name = part.substring(0, eqIndex).trim()
            var value = part.substring(eqIndex + 1).trim()
            value = value.trim { it == '\\' || it == '"' || it == '\'' }
            if (name.isEmpty() || value.isEmpty()) continue
            if (!pairs.containsKey(name)) {
                orderedNames.add(name)
            }
            pairs[name] = value
        }

        val uid = pairs["_uid"]
        if (uid.isNullOrEmpty()) return null
        val normalized = orderedNames.mapNotNull { name -> pairs[name]?.let { "$name=$it" } }
            .joinToString("; ")
        if (normalized.isEmpty()) return null
        return ChaoxingCookieSession(normalized, uid)
    }

    /**
     * 把持久化 Cookie 头还原为 `.chaoxing.com` 作用域的 Cookie，供内嵌 WebView 注入。
     */
    @JvmStatic
    fun makeHTTPCookies(cookieHeader: String): List<ChaoxingCookie> {
        val result = mutableListOf<ChaoxingCookie>()
        for (rawPart in cookieHeader.split(";")) {
            val part = rawPart.trim()
            val eqIndex = part.indexOf('=')
            if (eqIndex < 0) continue
            val name = part.substring(0, eqIndex).trim()
            val value = part.substring(eqIndex + 1).trim()
            if (name.isEmpty()) continue
            result.add(
                ChaoxingCookie(
                    name = name,
                    value = value,
                    domain = ".chaoxing.com",
                    path = "/",
                    expiresAt = null,
                    hostOnly = false
                )
            )
        }
        return result
    }

    /** 把原始 Cookie 头（如 Android CookieManager.getCookie 的返回值）拆成 Cookie 列表。 */
    @JvmStatic
    @JvmOverloads
    fun cookiesFromRawHeader(raw: String, domain: String = ".chaoxing.com"): List<ChaoxingCookie> =
        makeHTTPCookies(raw).map { it.copy(domain = domain, hostOnly = !domain.startsWith(".")) }

    /**
     * Android WebView CookieManager 适配：读取指定 URL 当前可见的 Cookie 头并转为列表。
     * 注意：CookieManager 返回的头不含域名信息，统一按 `domain` 域名保存。
     */
    @JvmStatic
    @JvmOverloads
    fun fromCookieManager(
        cookieManager: android.webkit.CookieManager,
        url: String = ChaoxingURLs.COURSE_LIST_URL,
        domain: String = ".chaoxing.com"
    ): List<ChaoxingCookie> {
        val raw = cookieManager.getCookie(url) ?: return emptyList()
        return cookiesFromRawHeader(raw, domain)
    }
}

private data class ChaoxingTaskMark(
    val depth: Int,
    val chapterNumber: String,
    val name: String,
    val count: Int
)

/**
 * 超星学习通接口客户端及离线 HTML/JSON 解析器。
 * 网络请求使用独立的 OkHttpClient（无共享 CookieJar），请求头与 iOS 完全一致。
 */
class ChaoxingClient(private val http: OkHttpClient = OkHttpClient()) {
    companion object {
        const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        private val homeworkLiRegex = Regex(
            "<li[^>]*data=\"(https://mooc1-api\\.chaoxing\\.com/mooc-ans/android/mtaskmsgspecial[^\"]*)\"[^>]*>"
        )
        private val homeworkAriaRegex = Regex(
            "aria-label=\"作业名称(.+?)作业状态(.+?)所属课程(.+?)(?:剩余时间(.+?))?\""
        )
        private val examBlockRegex = Regex(
            "<li[^>]*data=\"(/exam-ans/exam/phone/task-exam\\?[^\"]*)\"[\\s\\S]{0,800}?aria-label='考试名称：(.+?);\\s*考试状态：(.+?);\\s*(?:剩余时间：(.+?))?\\s*'"
        )
        private val levelFirstRegex = Regex("class=\"levelfirst[^\"]*\"")
        private val levelTwoRegex = Regex("class=\"leveltwo[^\"]*\"")
        private val levelThreeRegex = Regex("class=\"levelthree[^\"]*\"")
        private val articleNameRegex = Regex("<span class=\"articlename\"[^>]*title=\"([^\"]*)\"")
        private val chapterNumberRegex = Regex("<span class=\"chapterNumber\">\\s*([^<]*?)\\s*</span>")
        private val jobCountRegex = Regex("<input type=\"hidden\" value=\"(\\d+)\" class=\"knowledgeJobCount\"")
        private val daysRegex = Regex("(\\d+)天")
        private val hoursRegex = Regex("(\\d+)小时")
        private val minutesRegex = Regex("(\\d+)分钟")

        /** 解析 `/work/stu-work` 返回的服务端渲染 HTML。 */
        @JvmStatic
        fun parseHomework(html: String): List<ChaoxingRawTask> {
            val results = mutableListOf<ChaoxingRawTask>()
            for (match in homeworkLiRegex.findAll(html)) {
                val rawURL = decodeHTMLEntities(match.groupValues[1])
                val taskRefID = queryInt64(rawURL, "taskrefId")
                val courseID = queryInt64(rawURL, "courseId")
                if (taskRefID <= 0L) continue

                val start = match.range.first
                val remainingLength = html.length - start
                val window = minOf(remainingLength, 2500)
                val endLiIndex = html.indexOf("</li>", start)
                    .takeIf { it >= 0 && it + 5 <= start + window }
                val sliceLength = if (endLiIndex != null) {
                    minOf(2500, (endLiIndex - start) + 5)
                } else {
                    minOf(2500, remainingLength)
                }
                val slice = html.substring(start, start + sliceLength)

                val ariaMatch = homeworkAriaRegex.find(slice) ?: continue
                val title = decodeHTMLEntities(ariaMatch.groupValues[1]).trim()
                val rawStatus = decodeHTMLEntities(ariaMatch.groupValues[2]).trim()
                val rawCourse = decodeHTMLEntities(ariaMatch.groupValues[3])
                    .trim { it.isWhitespace() || it == '《' || it == '》' }
                val remainingText: String? = ariaMatch.groups[4]?.value?.let { decodeHTMLEntities(it) }

                results.add(
                    ChaoxingRawTask(
                        taskRefID = taskRefID,
                        courseID = courseID,
                        title = title,
                        courseName = rawCourse,
                        rawStatus = rawStatus,
                        status = ChaoxingTaskStatus.parse(rawStatus),
                        remainingSeconds = parseRemaining(remainingText),
                        sourceURL = rawURL,
                        isExam = false
                    )
                )
            }
            return results
        }

        /** 解析 `/exam-ans/exam/phone/examcode` 返回的服务端渲染 HTML。 */
        @JvmStatic
        fun parseExams(html: String): List<ChaoxingRawTask> {
            val results = mutableListOf<ChaoxingRawTask>()
            for (match in examBlockRegex.findAll(html)) {
                val path = decodeHTMLEntities(match.groupValues[1])
                val taskRefID = queryInt64(path, "taskrefId")
                val courseID = queryInt64(path, "courseId")
                if (taskRefID <= 0L) continue

                val title = decodeHTMLEntities(match.groupValues[2]).trim()
                val rawStatus = decodeHTMLEntities(match.groupValues[3]).trim()
                val remainingText: String? = match.groups[4]?.value?.let { decodeHTMLEntities(it) }

                results.add(
                    ChaoxingRawTask(
                        taskRefID = taskRefID,
                        courseID = courseID,
                        title = title,
                        courseName = title,
                        rawStatus = rawStatus,
                        status = ChaoxingTaskStatus.parse(rawStatus),
                        remainingSeconds = parseRemaining(remainingText),
                        sourceURL = "https://mooc1-api.chaoxing.com$path",
                        isExam = true
                    )
                )
            }
            return results
        }

        /** 将“剩余 X 天 X 小时 X 分钟”解析为秒数；缺失或全 0 返回 null。 */
        @JvmStatic
        fun parseRemaining(text: String?): Long? {
            if (text == null || text.trim().isEmpty()) return null
            val days = firstInt(daysRegex, text)
            val hours = firstInt(hoursRegex, text)
            val minutes = firstInt(minutesRegex, text)
            if (days <= 0 && hours <= 0 && minutes <= 0) return null
            return days * 86_400L + hours * 3_600L + minutes * 60L
        }

        /** 解析 `backclazzdata?view=json&rss=1` 课程列表 JSON；不对 `isretire` 做预过滤。 */
        @JvmStatic
        fun parseCourses(json: String): List<ChaoxingCourseInfo> {
            val root = try {
                JsonParser.parseString(json)
            } catch (e: Exception) {
                return emptyList()
            }
            if (!root.isJsonObject) return emptyList()
            val channelListEl = root.asJsonObject.get("channelList") ?: return emptyList()
            if (!channelListEl.isJsonArray) return emptyList()

            val list = mutableListOf<ChaoxingCourseInfo>()
            val seen = mutableSetOf<String>()

            for (channelEl in channelListEl.asJsonArray) {
                if (!channelEl.isJsonObject) continue
                val contentEl = channelEl.asJsonObject.get("content") ?: continue
                if (!contentEl.isJsonObject) continue
                val content = contentEl.asJsonObject

                val clazzID = readInt64(content.get("id"))
                val personID = readInt64(content.get("cpi"))
                val clazzName = stringOrEmpty(content.get("name")).trim()
                val isRetired = readInt64(content.get("isretire")) == 1L

                var courseID = 0L
                var courseName = ""
                val courseEl = content.get("course")
                if (courseEl != null && courseEl.isJsonObject) {
                    val dataEl = courseEl.asJsonObject.get("data")
                    if (dataEl != null && dataEl.isJsonArray) {
                        val dataArray = dataEl.asJsonArray
                        if (dataArray.size() > 0 && dataArray.all { it.isJsonObject }) {
                            val first = dataArray[0].asJsonObject
                            courseID = readInt64(first.get("id"))
                            courseName = stringOrEmpty(first.get("name")).trim()
                        }
                    }
                }

                if (clazzID <= 0L || courseID <= 0L || personID <= 0L) continue
                val key = "$courseID-$clazzID"
                if (!seen.add(key)) continue

                val resolvedName = if (courseName.isEmpty()) clazzName else courseName
                list.add(
                    ChaoxingCourseInfo(
                        courseID = courseID,
                        clazzID = clazzID,
                        personID = personID,
                        clazzName = clazzName,
                        courseName = resolvedName,
                        isRetired = isRetired
                    )
                )
            }
            return list
        }

        /** ByteArray 重载，便于直接传入 HTTP 响应体。 */
        @JvmStatic
        fun parseCourses(jsonData: ByteArray): List<ChaoxingCourseInfo> =
            parseCourses(String(jsonData, Charsets.UTF_8))

        /** 解析课程首页“待完成任务点”章节树，严格按文档位置排序并只统计叶子章节。 */
        @JvmStatic
        fun parseTaskPoints(html: String): ChaoxingTaskPoints {
            val startIndex = html.indexOf("待完成任务点")
            if (startIndex < 0) return ChaoxingTaskPoints(0, emptyList())

            val block = html.substring(startIndex)
            val unitParts = block.split("<div class=\"units\">")
            if (unitParts.size <= 1) return ChaoxingTaskPoints(0, emptyList())

            val leaves = mutableListOf<ChaoxingTaskPointLeaf>()

            for (unit in unitParts.drop(1)) {
                val rawNodes = mutableListOf<Pair<Int, Int>>()
                val nodeRegexes = listOf(
                    levelFirstRegex to 1,
                    levelTwoRegex to 2,
                    levelThreeRegex to 3
                )
                for ((regex, depth) in nodeRegexes) {
                    for (m in regex.findAll(unit)) {
                        rawNodes.add(m.range.first to depth)
                    }
                }
                // 按 HTML 文档出现顺序排序，确保下一节点边界准确且父子关系不倒置。
                rawNodes.sortBy { it.first }

                val marks = mutableListOf<ChaoxingTaskMark>()
                for (idx in rawNodes.indices) {
                    val node = rawNodes[idx]
                    val nextPos = if (idx + 1 < rawNodes.size) rawNodes[idx + 1].first else unit.length
                    val sliceLength = maxOf(0, minOf(4000, nextPos - node.first))
                    if (sliceLength <= 0) continue
                    val slice = unit.substring(node.first, node.first + sliceLength)

                    val countMatch = jobCountRegex.find(slice) ?: continue
                    val count = countMatch.groupValues[1].toIntOrNull() ?: continue

                    val number = chapterNumberRegex.find(slice)
                        ?.let { decodeHTMLEntities(it.groupValues[1]).trim() }
                        ?: ""
                    val name = articleNameRegex.find(slice)
                        ?.let { decodeHTMLEntities(it.groupValues[1]).trim() }
                        ?: ""

                    marks.add(ChaoxingTaskMark(node.second, number, name, count))
                }

                for (idx in marks.indices) {
                    val mark = marks[idx]
                    val hasDeeperChild = (idx + 1 < marks.size) && (marks[idx + 1].depth > mark.depth)
                    if (hasDeeperChild || mark.count <= 0) continue
                    leaves.add(
                        ChaoxingTaskPointLeaf(
                            chapterNumber = mark.chapterNumber,
                            name = mark.name,
                            pendingCount = mark.count
                        )
                    )
                }
            }

            val total = leaves.sumOf { it.pendingCount }
            return ChaoxingTaskPoints(total, leaves)
        }

        /** 判断响应体是否为带有 `channelList` 数组的课程列表 JSON。 */
        @JvmStatic
        fun hasChannelList(json: String): Boolean {
            return try {
                val root = JsonParser.parseString(json)
                root.isJsonObject && root.asJsonObject.get("channelList")?.isJsonArray == true
            } catch (e: Exception) {
                false
            }
        }

        private fun firstInt(regex: Regex, text: String): Int {
            val match = regex.find(text) ?: return 0
            return match.groupValues[1].toIntOrNull() ?: 0
        }

        private fun queryInt64(url: String, key: String): Long {
            val regex = Regex("[?&]${Regex.escape(key)}=(\\d+)")
            val match = regex.find(url) ?: return 0L
            return match.groupValues[1].toLongOrNull() ?: 0L
        }

        private fun readInt64(raw: JsonElement?): Long {
            if (raw == null || raw.isJsonNull) return 0L
            if (!raw.isJsonPrimitive) return 0L
            val primitive = raw.asJsonPrimitive
            return when {
                primitive.isBoolean -> if (primitive.asBoolean) 1L else 0L
                primitive.isNumber -> try {
                    primitive.asLong
                } catch (e: Exception) {
                    0L
                }
                primitive.isString -> primitive.asString.trim().toLongOrNull() ?: 0L
                else -> 0L
            }
        }

        private fun stringOrEmpty(raw: JsonElement?): String {
            if (raw == null || raw.isJsonNull || !raw.isJsonPrimitive) return ""
            val primitive = raw.asJsonPrimitive
            return if (primitive.isString) primitive.asString else ""
        }

        @JvmStatic
        fun decodeHTMLEntities(text: String): String {
            return text
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&apos;", "'")
                .replace("&nbsp;", " ")
        }
    }

    /**
     * 隔离客户端：继承传入 base 的连接配置，但强制无 CookieJar 且跟随重定向，
     * 避免与 App 其他网络会话共享 Cookie。
     */
    private val isolated: OkHttpClient = http.newBuilder()
        .cookieJar(CookieJar.NO_COOKIES)
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    /**
     * 同步 GET 请求；鉴权失效抛 [ChaoxingError.AuthExpired]，非 2xx 抛 [ChaoxingError.HttpStatus]，
     * 网络异常抛 [ChaoxingError.Network]。
     */
    fun get(url: String, cookieHeader: String, referer: String): String {
        val request = Request.Builder()
            .url(url)
            .get()
            .header("Cookie", cookieHeader)
            .header("User-Agent", DESKTOP_USER_AGENT)
            .header("Referer", referer)
            .build()

        val response = try {
            isolated.newCall(request).execute()
        } catch (e: IOException) {
            throw ChaoxingError.Network(e.message.orEmpty())
        }

        response.use { resp ->
            val finalURL = resp.request.url.toString()
            if (finalURL.contains("passport2.chaoxing.com/login")) {
                throw ChaoxingError.AuthExpired
            }

            val bodyBytes = try {
                resp.body?.bytes() ?: ByteArray(0)
            } catch (e: IOException) {
                throw ChaoxingError.Network(e.message.orEmpty())
            }
            val text = String(bodyBytes, Charsets.UTF_8)
            if (text.contains("<title>登录</title>") || text.contains("passport2.chaoxing.com/login")) {
                throw ChaoxingError.AuthExpired
            }

            if (resp.code !in 200..299) {
                throw ChaoxingError.HttpStatus(resp.code)
            }
            return text
        }
    }

    /** 在 IO 线程执行 [get]。 */
    suspend fun getAsync(url: String, cookieHeader: String, referer: String): String =
        withContext(Dispatchers.IO) {
            get(url, cookieHeader, referer)
        }
}

/**
 * 学习通高级服务：封装列表与任务点接口，所有网络调用串行执行。
 */
class ChaoxingService(private val client: ChaoxingClient = ChaoxingClient()) {

    suspend fun fetchHomework(cookieHeader: String): List<ChaoxingRawTask> {
        val html = client.getAsync(
            ChaoxingURLs.HOMEWORK_LIST_URL,
            cookieHeader,
            ChaoxingURLs.HOMEWORK_LIST_REFERER
        )
        return ChaoxingClient.parseHomework(html)
    }

    suspend fun fetchExams(cookieHeader: String): List<ChaoxingRawTask> {
        val html = client.getAsync(
            ChaoxingURLs.EXAM_LIST_URL,
            cookieHeader,
            ChaoxingURLs.EXAM_LIST_REFERER
        )
        return ChaoxingClient.parseExams(html)
    }

    suspend fun fetchCourses(cookieHeader: String): List<ChaoxingCourseInfo> {
        val text = client.getAsync(
            ChaoxingURLs.COURSE_LIST_URL,
            cookieHeader,
            ChaoxingURLs.COURSE_LIST_REFERER
        )
        return ChaoxingClient.parseCourses(text)
    }

    suspend fun fetchPendingTaskPoints(
        cookieHeader: String,
        courseID: Long,
        clazzID: Long,
        personID: Long
    ): ChaoxingTaskPoints {
        val url = ChaoxingURLs.coursePageURL(courseID, clazzID, personID)
            ?: throw ChaoxingError.InvalidCourseTriple
        val html = client.getAsync(url, cookieHeader, ChaoxingURLs.COURSE_PAGE_REFERER)
        return ChaoxingClient.parseTaskPoints(html)
    }

    /**
     * 探测当前 Cookie 是否真实有效（请求课程列表 JSON 并检查 `channelList`）。
     * 网络/鉴权错误统一返回 false，不向外抛出（与“是否可用”的语义一致）。
     */
    suspend fun verifySession(cookieHeader: String): Boolean {
        val text = try {
            client.getAsync(
                ChaoxingURLs.COURSE_LIST_URL,
                cookieHeader,
                ChaoxingURLs.COURSE_LIST_REFERER
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return false
        }
        return ChaoxingClient.hasChannelList(text)
    }

    /**
     * 串行执行学习通同步：作业列表 -> 考试列表 -> 课程列表 -> 逐课未完成任务点。
     * 单门课程任务点读取失败会记录告警，并优先保留 `previousCourses` 中该课程的缓存；
     * 鉴权失效立即向上抛出。
     */
    suspend fun fetchAll(
        cookieHeader: String,
        previousCourses: List<ChaoxingCourseProgress> = emptyList(),
        now: Long = System.currentTimeMillis(),
        onProgress: ((String) -> Unit)? = null
    ): ChaoxingFetchResult {
        onProgress?.invoke("正在读取学习通作业列表…")
        val homework = fetchHomework(cookieHeader)

        onProgress?.invoke("正在读取学习通考试列表…")
        val exams = fetchExams(cookieHeader)

        onProgress?.invoke("正在读取学习通课程列表…")
        val courses = fetchCourses(cookieHeader)

        val warnings = mutableListOf<String>()
        val progressList = mutableListOf<ChaoxingCourseProgress>()

        for ((index, course) in courses.withIndex()) {
            currentCoroutineContext().ensureActive()
            onProgress?.invoke("正在读取课程任务点 ${index + 1}/${courses.size}：${course.courseName}")
            try {
                val points = fetchPendingTaskPoints(
                    cookieHeader,
                    course.courseID,
                    course.clazzID,
                    course.personID
                )
                progressList.add(
                    ChaoxingCourseProgress(
                        courseID = course.courseID,
                        clazzID = course.clazzID,
                        personID = course.personID,
                        courseName = course.courseName,
                        clazzName = course.clazzName,
                        isRetired = course.isRetired,
                        pendingTaskPoints = points.pendingTotal,
                        leaves = points.leaves
                    )
                )
            } catch (e: ChaoxingError.AuthExpired) {
                throw e
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                warnings.add("${course.courseName}：任务点读取失败（${e.message ?: e.toString()}）")
                val cached = previousCourses.firstOrNull {
                    it.courseID == course.courseID && it.clazzID == course.clazzID
                }
                if (cached != null) {
                    val preserved = if (cached.personID <= 0) {
                        cached.copy(personID = course.personID)
                    } else {
                        cached
                    }
                    progressList.add(preserved)
                }
            }
        }

        return ChaoxingFetchResult(
            homework = homework,
            exams = exams,
            courses = progressList,
            warnings = warnings,
            measuredAt = now
        )
    }
}

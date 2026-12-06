package com.xatune.app.model

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

object XgYjConstants {
    const val SCHOOL_ID = "10699"
    const val SCHOOL_NAME = "西安工业大学"
    const val SCHOOL_LOGO = "https://gytx-2ketang.oss-cn-hangzhou.aliyuncs.com/logo/xatu_logo.png"
    const val BASE_URL = "https://win.9xueqi.com/api/app/client/v1"
    const val WEB_ORIGIN = "https://win.9xueqi.com"
    const val HOME_URL = "https://win.9xueqi.com/#/home"
    const val LOGIN_URL = "https://win.9xueqi.com/#/login"
}

data class XgYjUserInfo(
    val id: String = "",
    val name: String = "",
    val code: String = "",
    val avatar: String = "",
    val schoolId: String = XgYjConstants.SCHOOL_ID,
    val schoolName: String = XgYjConstants.SCHOOL_NAME,
    val schoolShortName: String = "",
    val collegeName: String = "",
    val grade: String = "",
    val majorName: String = "",
    val identity: String = "",
    val status: String = "",
    val hourUnit: String = "",
    val waysConvert: String = "",
    val organizationName: String = "",
    val rawJson: String = ""
) {
    val scoreUnit: String
        get() = if (waysConvert == "3") "分数" else "学分"

    val effectiveHourUnit: String
        get() = hourUnit.ifEmpty { "学时" }

    /** 生成注入 WebView localStorage 的键值对，使网页免登进入西工大主页。 */
    fun localStorageSeed(token: String): Map<String, String> = buildMap {
        put("Token", token)
        put("schoolId", schoolId.ifEmpty { XgYjConstants.SCHOOL_ID })
        put("schoolName", schoolName.ifEmpty { XgYjConstants.SCHOOL_NAME })
        put("schoolShortName", schoolShortName)
        put("schoologo", XgYjConstants.SCHOOL_LOGO)
        put("appWebsiteNavTitle", "第二课堂")
        put("systemName", "")
        put("userId", id)
        put("name", name)
        put("avatar", avatar)
        put("stuCode", code)
        put("collegeName", collegeName)
        put("grade", grade)
        put("majorName", majorName)
        put("identity", identity)
        put("isRegister", status)
        put("schoolHourunit", hourUnit)
        put("scoreUnit", scoreUnit)
        put("organizationName", organizationName)
        if (rawJson.isNotEmpty()) {
            put("resv", rawJson)
        }
    }

    companion object {
        fun fromJson(obj: JsonObject, rawJson: String): XgYjUserInfo = XgYjUserInfo(
            id = obj.flexString("id") ?: "",
            name = obj.flexString("name") ?: "",
            code = obj.flexString("code") ?: "",
            avatar = obj.flexString("avatar") ?: "",
            schoolId = obj.flexString("schoolId")?.ifEmpty { null } ?: XgYjConstants.SCHOOL_ID,
            schoolName = obj.flexString("schoolName")?.ifEmpty { null } ?: XgYjConstants.SCHOOL_NAME,
            schoolShortName = obj.flexString("schoolShortName") ?: "",
            collegeName = obj.flexString("collegeName") ?: "",
            grade = obj.flexString("grade") ?: "",
            majorName = obj.flexString("majorName") ?: "",
            identity = obj.flexString("identity") ?: "",
            status = obj.flexString("status") ?: "",
            hourUnit = obj.flexString("hourUnit") ?: "",
            waysConvert = obj.flexString("waysConvert") ?: "",
            organizationName = obj.flexString("organizationName") ?: "",
            rawJson = rawJson
        )
    }
}

data class XgYjAchievementModule(
    val id: String,
    val name: String,
    val earned: Double,
    val target: Double,
    val earnedText: String,
    val targetText: String
) {
    companion object {
        fun fromJson(obj: JsonObject): XgYjAchievementModule {
            val rawName = obj.firstFlexString("name", "classifyName", "title", "moduleName") ?: "未分类"
            val rawId = obj.firstFlexString("id", "classifyId") ?: rawName
            val e = obj.firstFlexDouble("userValue", "score", "hours", "credit", "hasScore", "getScore", "alreadyScore", "completeScore") ?: 0.0
            val t = obj.firstFlexDouble("minHours", "needScore", "targetScore", "standardScore", "minScore", "requireScore", "limitScore") ?: 0.0
            val eText = obj.firstFlexString("userValue", "score", "hours", "credit", "hasScore", "getScore") ?: XgYjFormat.number(e)
            val tText = if (t > 0) XgYjFormat.number(t) else ""
            return XgYjAchievementModule(
                id = rawId,
                name = rawName,
                earned = e,
                target = t,
                earnedText = eText,
                targetText = tText
            )
        }
    }
}

data class XgYjAchievementSummary(
    val totalScore: String,
    val totalHours: String,
    val requiredScore: String,
    val modules: List<XgYjAchievementModule>
) {
    companion object {
        private val moduleKeys = listOf("tags", "classifyList", "classifys", "modules", "list", "detailList", "itemList", "items")

        fun fromJson(obj: JsonObject): XgYjAchievementSummary {
            val parsed = mutableListOf<XgYjAchievementModule>()
            for (key in moduleKeys) {
                val arr = obj.get(key)?.takeIf { it.isJsonArray }?.asJsonArray ?: continue
                if (arr.size() > 0) {
                    arr.forEach { el ->
                        if (el.isJsonObject) parsed.add(XgYjAchievementModule.fromJson(el.asJsonObject))
                    }
                    if (parsed.isNotEmpty()) break
                }
            }

            val userNode = obj.get("user")?.takeIf { it.isJsonObject }?.asJsonObject
            val userHoursText = userNode?.firstFlexString("hours", "totalHours", "credit")
            val userScoreText = userNode?.firstFlexString("score", "totalScore")

            val tagEarnedSum = parsed.sumOf { it.earned }
            val tagTargetSum = parsed.sumOf { it.target }

            val resolvedHours = userHoursText
                ?: obj.firstFlexString("totalHours", "hours", "allHours", "sumHours", "hour")
                ?: if (tagEarnedSum > 0) XgYjFormat.number(tagEarnedSum) else "0"
            val resolvedScore = userHoursText
                ?: userScoreText
                ?: obj.firstFlexString("totalScore", "score", "credit", "allScore", "sumScore")
                ?: resolvedHours
            val required = obj.firstFlexString("needScore", "requiredScore", "targetScore", "minScore", "standardScore")
                ?: if (tagTargetSum > 0) XgYjFormat.number(tagTargetSum) else ""

            return XgYjAchievementSummary(
                totalScore = resolvedScore,
                totalHours = resolvedHours,
                requiredScore = required,
                modules = parsed
            )
        }
    }
}

data class XgYjTranscriptItem(
    val id: String,
    val classifyName: String,
    val earned: Double,
    val target: Double,
    val earnedText: String,
    val targetText: String,
    val isQualified: Boolean
) {
    val statusText: String
        get() = when {
            isQualified || (target > 0 && earned >= target) -> "已修满"
            target > 0 -> "还差 ${XgYjFormat.number(maxOf(0.0, target - earned))}"
            else -> ""
        }

    companion object {
        fun fromJson(obj: JsonObject): XgYjTranscriptItem {
            val name = obj.firstFlexString("classifyName", "classify", "typeName", "moduleName", "name") ?: "未分类"
            val id = obj.firstFlexString("id", "classifyId") ?: name
            val e = obj.firstFlexDouble("rtHours", "hours", "score", "credit", "getScore", "grantScore") ?: 0.0
            val t = obj.firstFlexDouble("minHours", "needScore", "targetScore", "standardScore") ?: 0.0
            val eText = obj.firstFlexString("rtHours", "hours", "score", "credit") ?: XgYjFormat.number(e)
            val tText = if (t > 0) XgYjFormat.number(t) else ""
            val qualInt = obj.firstFlexInt("isQualified") ?: 0
            return XgYjTranscriptItem(
                id = id,
                classifyName = name,
                earned = e,
                target = t,
                earnedText = eText,
                targetText = tText,
                isQualified = qualInt == 1 || (t > 0 && e >= t)
            )
        }
    }
}

data class XgYjActivityItem(
    val id: String,
    val name: String,
    val logo: String,
    val classifyName: String,
    val organizerName: String,
    val address: String,
    val startTime: String,
    val endTime: String,
    val enrollStartTime: String,
    val enrollEndTime: String,
    val hoursText: String,
    val statusCode: Int?,
    val applyStatusCode: Int?,
    val enrollCount: Int?,
    val limitCount: Int?
) {
    val statusLabel: String
        get() = when (statusCode) {
            4 -> "报名中"
            5 -> "待开始"
            6 -> "进行中"
            7 -> "已结束"
            else -> ""
        }

    companion object {
        fun fromJson(obj: JsonObject): XgYjActivityItem = XgYjActivityItem(
            id = obj.firstFlexString("id", "activityId") ?: UUID.randomUUID().toString(),
            name = obj.firstFlexString("name", "activityName", "title") ?: "未命名活动",
            logo = obj.firstFlexString("logo", "cover", "img") ?: "",
            classifyName = obj.firstFlexString("classifyName", "classify", "typeName") ?: "",
            organizerName = obj.firstFlexString("organizationName", "organizerName", "sponsorName") ?: "",
            address = obj.firstFlexString("address", "place", "location", "activityAddress") ?: "",
            startTime = XgYjFormat.dateText(obj.firstFlexString("startTime", "activityStartTime", "beginTime") ?: ""),
            endTime = XgYjFormat.dateText(obj.firstFlexString("endTime", "activityEndTime") ?: ""),
            enrollStartTime = XgYjFormat.dateText(obj.firstFlexString("enrollStartTime") ?: ""),
            enrollEndTime = XgYjFormat.dateText(obj.firstFlexString("enrollEndTime") ?: ""),
            hoursText = obj.firstFlexString("hours", "hour", "score", "credit", "giveHours") ?: "",
            statusCode = obj.firstFlexInt("status", "activityStatus"),
            applyStatusCode = obj.firstFlexInt("applyStatus"),
            enrollCount = obj.firstFlexInt("enrollCount", "applyCount", "joinCount", "peopleCount"),
            limitCount = obj.firstFlexInt("peopleLimit", "limitCount", "maxCount", "quota", "allowUserCount")
        )
    }
}

data class XgYjActivityDetail(
    val id: String,
    val name: String,
    val logo: String,
    val introduceHtml: String,
    val address: String,
    val startTime: String,
    val endTime: String,
    val enrollStartTime: String,
    val enrollEndTime: String,
    val classifyName: String,
    val hoursText: String,
    val contact: String,
    val manager: String,
    val organizerRaw: String,
    val activityStatus: Int?,
    val applyStatus: Int?,
    val enrollMaterial: Int,
    val enrollCount: Int?,
    val limitCount: Int?,
    val isSigner: Int?
) {
    val plainIntroduce: String
        get() = XgYjFormat.stripHtml(introduceHtml)

    val webRoute: String
        get() = if (applyStatus != null) {
            "https://win.9xueqi.com/#/activityShowNormal/$id"
        } else {
            "https://win.9xueqi.com/#/ActivityShow/$id"
        }

    companion object {
        fun fromJson(obj: JsonObject): XgYjActivityDetail = XgYjActivityDetail(
            id = obj.firstFlexString("id", "activityId") ?: "",
            name = obj.firstFlexString("name", "activityName", "title") ?: "活动详情",
            logo = obj.firstFlexString("logo", "cover", "img") ?: "",
            introduceHtml = obj.firstFlexString("introduce", "content", "description", "detail") ?: "",
            address = obj.firstFlexString("address", "place", "location", "activityAddress") ?: "",
            startTime = XgYjFormat.dateText(obj.firstFlexString("startTime", "activityStartTime", "beginTime") ?: ""),
            endTime = XgYjFormat.dateText(obj.firstFlexString("endTime", "activityEndTime") ?: ""),
            enrollStartTime = XgYjFormat.dateText(obj.firstFlexString("enrollStartTime") ?: ""),
            enrollEndTime = XgYjFormat.dateText(obj.firstFlexString("enrollEndTime") ?: ""),
            classifyName = obj.firstFlexString("classifyName", "classify", "typeName") ?: "",
            hoursText = obj.firstFlexString("hours", "hour", "score", "credit", "giveHours") ?: "",
            contact = obj.firstFlexString("contact", "phone", "tel") ?: "",
            manager = obj.firstFlexString("manager", "managerName", "leader") ?: "",
            organizerRaw = obj.firstFlexString("organizationName", "organizerName", "organizer") ?: "",
            activityStatus = obj.firstFlexInt("activityStatus", "status"),
            applyStatus = obj.firstFlexInt("applyStatus"),
            enrollMaterial = obj.firstFlexInt("enrollMaterial") ?: 0,
            enrollCount = obj.firstFlexInt("enrollCount", "applyCount", "joinCount", "peopleCount"),
            limitCount = obj.firstFlexInt("peopleLimit", "limitCount", "maxCount", "quota", "allowUserCount"),
            isSigner = obj.firstFlexInt("isSigner")
        )
    }
}

data class XgYjSignItem(
    val id: String,
    val activityId: String,
    val name: String,
    val address: String,
    val startTime: String,
    val endTime: String,
    val signStatusText: String
) {
    companion object {
        fun fromJson(obj: JsonObject): XgYjSignItem {
            val aid = obj.firstFlexString("activityId", "id") ?: ""
            return XgYjSignItem(
                id = obj.firstFlexString("id", "activityId") ?: UUID.randomUUID().toString(),
                activityId = aid,
                name = obj.firstFlexString("name", "activityName", "title") ?: "待签到活动",
                address = obj.firstFlexString("address", "place", "location") ?: "",
                startTime = XgYjFormat.dateText(obj.firstFlexString("startTime", "activityStartTime", "signStartTime") ?: ""),
                endTime = XgYjFormat.dateText(obj.firstFlexString("endTime", "activityEndTime", "signEndTime") ?: ""),
                signStatusText = obj.firstFlexString("signStatusName", "statusName", "typeName") ?: "待签到"
            )
        }
    }
}

data class XgYjPageData<T>(
    val list: List<T>,
    val total: Int
)

object XgYjFormat {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val dateFormatter = DateTimeFormatter.ofPattern("yyyy.MM.dd HH:mm", Locale.CHINA)

    fun dateText(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val num = trimmed.toDoubleOrNull()
        if (num != null && num > 0) {
            val millis = if (num >= 1_000_000_000_000.0) num.toLong() else (num * 1000.0).toLong()
            if (millis >= 1_000_000_000_000L) {
                return Instant.ofEpochMilli(millis).atZone(zone).format(dateFormatter)
            }
        }
        return trimmed
    }

    fun number(value: Double): String {
        val rounded = Math.round(value).toDouble()
        if (kotlin.math.abs(value - rounded) < 1e-9) {
            return rounded.toLong().toString()
        }
        return String.format(Locale.US, "%.2f", value)
            .replace(Regex("0+$"), "")
            .replace(Regex("\\.$"), "")
    }

    fun stripHtml(html: String): String {
        if (html.isEmpty()) return ""
        return html
            .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("</p>|</div>|</li>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("<[^>]+>"), "")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
    }
}

internal fun JsonObject.flexString(key: String): String? {
    val el: JsonElement = get(key) ?: return null
    if (el.isJsonNull || !el.isJsonPrimitive) return null
    val p = el.asJsonPrimitive
    return when {
        p.isString -> p.asString
        p.isNumber -> {
            val d = p.asDouble
            val l = d.toLong()
            if (d == l.toDouble()) l.toString() else XgYjFormat.number(d)
        }
        p.isBoolean -> if (p.asBoolean) "1" else "0"
        else -> null
    }
}

internal fun JsonObject.flexInt(key: String): Int? {
    val el: JsonElement = get(key) ?: return null
    if (el.isJsonNull || !el.isJsonPrimitive) return null
    val p = el.asJsonPrimitive
    return when {
        p.isNumber -> p.asDouble.toInt()
        p.isString -> p.asString.toIntOrNull()
        else -> null
    }
}

internal fun JsonObject.flexDouble(key: String): Double? {
    val el: JsonElement = get(key) ?: return null
    if (el.isJsonNull || !el.isJsonPrimitive) return null
    val p = el.asJsonPrimitive
    return when {
        p.isNumber -> p.asDouble
        p.isString -> p.asString.toDoubleOrNull()
        else -> null
    }
}

internal fun JsonObject.firstFlexString(vararg keys: String): String? {
    for (k in keys) {
        val v = flexString(k)
        if (!v.isNullOrEmpty()) return v
    }
    return null
}

internal fun JsonObject.firstFlexInt(vararg keys: String): Int? {
    for (k in keys) {
        val v = flexInt(k)
        if (v != null) return v
    }
    return null
}

internal fun JsonObject.firstFlexDouble(vararg keys: String): Double? {
    for (k in keys) {
        val v = flexDouble(k)
        if (v != null) return v
    }
    return null
}

internal fun parseJsonObject(raw: String): JsonObject? =
    runCatching { JsonParser.parseString(raw).takeIf { it.isJsonObject }?.asJsonObject }.getOrNull()

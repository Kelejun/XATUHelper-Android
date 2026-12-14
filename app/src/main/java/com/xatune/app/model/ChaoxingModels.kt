package com.xatune.app.model

import com.google.gson.annotations.SerializedName

object ChaoxingURLs {
    const val LOGIN_URL = "https://passport2.chaoxing.com/login?loginType=4&newversion=true&refer=https://i.chaoxing.com"
    const val HOMEWORK_LIST_URL = "https://mooc1-api.chaoxing.com/work/stu-work"
    const val EXAM_LIST_URL = "https://mooc1-api.chaoxing.com/exam-ans/exam/phone/examcode"
    const val COURSE_LIST_URL = "https://mooc1-api.chaoxing.com/mycourse/backclazzdata?view=json&rss=1"
    const val COURSE_PAGE_BASE_URL = "https://mooc1-2.chaoxing.com/visit/stucoursemiddle"
    const val REFERER_API = "https://mooc1-api.chaoxing.com/"
    const val REFERER_COURSE = "https://mooc1-2.chaoxing.com/"
    const val DESKTOP_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    fun coursePageUrl(courseId: Long, clazzId: Long, personId: Long): String? {
        if (courseId <= 0L || clazzId <= 0L || personId <= 0L) return null
        return "$COURSE_PAGE_BASE_URL?courseid=$courseId&clazzid=$clazzId&vc=1&cpi=$personId"
    }
}

enum class ChaoxingTaskStatus(val wireName: String) {
    @SerializedName("notStarted")
    NOT_STARTED("notStarted"),

    @SerializedName("inProgress")
    IN_PROGRESS("inProgress"),

    @SerializedName("completed")
    COMPLETED("completed"),

    @SerializedName("unknown")
    UNKNOWN("unknown");

    val isStudentActionDone: Boolean
        get() = this == COMPLETED || this == IN_PROGRESS

    companion object {
        fun parse(rawStatus: String): ChaoxingTaskStatus = when (rawStatus.trim()) {
            "未提交", "未交" -> NOT_STARTED
            "待批阅" -> IN_PROGRESS
            "已批阅", "已完成", "已结束" -> COMPLETED
            else -> UNKNOWN
        }
    }
}

data class ChaoxingRawTask(
    val taskRefId: Long,
    val courseId: Long,
    val title: String,
    val courseName: String,
    val rawStatus: String,
    val status: ChaoxingTaskStatus,
    val remainingSeconds: Double?,
    val sourceUrl: String,
    val isExam: Boolean
)

data class ChaoxingCourseInfo(
    val courseId: Long,
    val clazzId: Long,
    val personId: Long,
    val clazzName: String,
    val courseName: String,
    val isRetired: Boolean = false
) {
    val id: String get() = "$courseId-$clazzId"
    val coursePageUrl: String? get() = ChaoxingURLs.coursePageUrl(courseId, clazzId, personId)
}

data class ChaoxingTaskPointLeaf(
    val chapterNumber: String,
    val name: String,
    val pendingCount: Int
)

data class ChaoxingCourseProgress(
    val courseId: Long = 0L,
    val clazzId: Long = 0L,
    val personId: Long = 0L,
    val courseName: String = "",
    val isRetired: Boolean = false,
    val pendingTaskPoints: Int = 0,
    val pendingLeaves: List<ChaoxingTaskPointLeaf> = emptyList()
) {
    val id: String get() = "$courseId-$clazzId"
    val coursePageUrl: String? get() = ChaoxingURLs.coursePageUrl(courseId, clazzId, personId)

    @Suppress("USELESS_ELVIS")
    fun normalized(): ChaoxingCourseProgress = copy(
        courseName = (courseName as String?) ?: "",
        pendingLeaves = (pendingLeaves as List<ChaoxingTaskPointLeaf>?) ?: emptyList()
    )
}

data class ChaoxingAccountSnapshot(
    val syncedAtMillis: Long? = null,
    val courses: List<ChaoxingCourseProgress> = emptyList(),
    val warnings: List<String> = emptyList(),
    val accountHint: String? = null
) {
    @Suppress("USELESS_ELVIS")
    fun normalized(): ChaoxingAccountSnapshot = copy(
        courses = ((courses as List<ChaoxingCourseProgress>?) ?: emptyList()).map { it.normalized() },
        warnings = (warnings as List<String>?) ?: emptyList()
    )
}

data class ChaoxingCookieRecord(
    val name: String,
    val value: String,
    val domain: String,
    val isExpired: Boolean = false
)

sealed class ChaoxingException(message: String) : Exception(message) {
    data object NotLoggedIn : ChaoxingException("尚未登录学习通")
    data object AuthExpired : ChaoxingException("学习通登录态已失效，请重新登录")
    data class HttpStatus(val code: Int) : ChaoxingException("学习通接口返回状态码 $code")
    data object InvalidCourseTriple : ChaoxingException("课程标识不完整，无法读取任务点")
    data class Network(val detail: String) : ChaoxingException(detail.ifBlank { "学习通网络请求失败" })
}

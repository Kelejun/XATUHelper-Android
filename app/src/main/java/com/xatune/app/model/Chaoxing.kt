package com.xatune.app.model

/**
 * 学习通（超星）相关站点地址集中管理。
 * 与 iOS ChaoxingModels.swift 中的 ChaoxingURLs 一一对应。
 */
object ChaoxingURLs {
    const val LOGIN_URL =
        "https://passport2.chaoxing.com/login?loginType=4&newversion=true&refer=https://i.chaoxing.com"
    const val HOMEWORK_LIST_URL = "https://mooc1-api.chaoxing.com/work/stu-work"
    const val EXAM_LIST_URL = "https://mooc1-api.chaoxing.com/exam-ans/exam/phone/examcode"
    const val COURSE_LIST_URL = "https://mooc1-api.chaoxing.com/mycourse/backclazzdata?view=json&rss=1"

    const val HOMEWORK_LIST_REFERER = "https://mooc1-api.chaoxing.com/"
    const val EXAM_LIST_REFERER = "https://mooc1-api.chaoxing.com/"
    const val COURSE_LIST_REFERER = "https://mooc1-api.chaoxing.com/"
    const val COURSE_PAGE_REFERER = "https://mooc1-2.chaoxing.com/"

    // iOS 原属性名为 loginURL / homeworkListURL 等，保留同义别名方便对照迁移。
    const val loginURL: String = LOGIN_URL
    const val homeworkListURL: String = HOMEWORK_LIST_URL
    const val examListURL: String = EXAM_LIST_URL
    const val courseListURL: String = COURSE_LIST_URL

    /**
     * 课程首页地址：courseID / clazzID / personID 三元组缺一不可。
     * 任一值 <= 0 时返回 null。
     */
    @JvmStatic
    fun coursePageURL(courseID: Long, clazzID: Long, personID: Long): String? {
        if (courseID <= 0L || clazzID <= 0L || personID <= 0L) return null
        return "https://mooc1-2.chaoxing.com/visit/stucoursemiddle?courseid=$courseID&clazzid=$clazzID&vc=1&cpi=$personID"
    }

    /** iOS 命名 coursePage 的别名。 */
    @JvmStatic
    fun coursePage(courseID: Long, clazzID: Long, personID: Long): String? =
        coursePageURL(courseID, clazzID, personID)
}

/**
 * 学习通作业/考试页面状态映射。
 * 对应 iOS ChaoxingTaskStatus。
 */
enum class ChaoxingTaskStatus {
    NOT_STARTED,
    IN_PROGRESS,
    COMPLETED,
    UNKNOWN;

    /** 学生侧动作是否已完成（“待批阅”表示已提交等待批改，避免继续触发逾期警报）。 */
    val isStudentActionDone: Boolean
        get() = this == COMPLETED || this == IN_PROGRESS

    companion object {
        @JvmStatic
        fun parse(raw: String?): ChaoxingTaskStatus {
            val trimmed = raw?.trim().orEmpty()
            return when (trimmed) {
                "未提交", "未交" -> NOT_STARTED
                "待批阅" -> IN_PROGRESS
                "已批阅", "已完成", "已结束" -> COMPLETED
                else -> UNKNOWN
            }
        }
    }
}

/** 学习通列表页抓取到的原始作业或考试条目。 */
data class ChaoxingRawTask(
    val taskRefID: Long,
    val courseID: Long,
    val title: String,
    val courseName: String,
    val rawStatus: String,
    val status: ChaoxingTaskStatus,
    val remainingSeconds: Long? = null,
    val sourceURL: String = "",
    val isExam: Boolean = false
)

/** 课程下某个叶子章节的未完成任务点明细。 */
data class ChaoxingTaskPointLeaf(
    val chapterNumber: String,
    val name: String,
    val pendingCount: Int
) {
    val id: String
        get() = "$chapterNumber|$name"
}

/** 来自 backclazzdata 的学习通课程三元组信息。 */
data class ChaoxingCourseInfo(
    val courseID: Long,
    val clazzID: Long,
    val personID: Long,
    val clazzName: String,
    val courseName: String,
    val isRetired: Boolean = false
) {
    val id: String
        get() = "$courseID-$clazzID"

    val coursePageURL: String?
        get() = ChaoxingURLs.coursePageURL(courseID, clazzID, personID)
}

/** 一门课程的未完成任务点汇总及其叶子章节明细。 */
data class ChaoxingCourseProgress(
    val courseID: Long,
    val clazzID: Long,
    val personID: Long,
    val courseName: String,
    val clazzName: String,
    val isRetired: Boolean = false,
    val pendingTaskPoints: Int = 0,
    val leaves: List<ChaoxingTaskPointLeaf> = emptyList()
) {
    val id: String
        get() = "$courseID-$clazzID"

    val coursePageURL: String?
        get() = ChaoxingURLs.coursePageURL(courseID, clazzID, personID)
}

/**
 * 按账号归档的学习通课程进度与最近同步快照。
 * 时间统一使用 epoch millis（与 ScheduleItem 一致）。
 */
data class ChaoxingAccountSnapshot(
    val syncedAt: Long? = null,
    val courses: List<ChaoxingCourseProgress> = emptyList(),
    val warnings: List<String> = emptyList(),
    val accountHint: String? = null
)

/**
 * 学习通接口与认证相关错误；中文提示文案与 iOS ChaoxingError 一致。
 */
sealed class ChaoxingError(message: String) : Exception(message) {
    object NotLoggedIn : ChaoxingError("尚未登录学习通")
    object AuthExpired : ChaoxingError("学习通登录态已失效，请重新登录")
    data class HttpStatus(val code: Int) : ChaoxingError("学习通接口返回状态码 $code")
    object InvalidCourseTriple : ChaoxingError("课程标识不完整，无法读取任务点")
    data class Network(val detail: String) :
        ChaoxingError(if (detail.isEmpty()) "学习通网络请求失败" else detail)

    /** 与 iOS `localizedDescription` / `errorDescription` 等价的展示文案。 */
    val userMessage: String
        get() = message ?: "学习通网络请求失败"
}

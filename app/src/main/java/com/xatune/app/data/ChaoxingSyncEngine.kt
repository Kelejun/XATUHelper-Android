package com.xatune.app.data

import com.xatune.app.model.ChaoxingAccountSnapshot
import com.xatune.app.model.ChaoxingCourseProgress
import com.xatune.app.model.ChaoxingRawTask
import com.xatune.app.model.ScheduleItem
import com.xatune.app.model.ScheduleItemKind
import com.xatune.app.model.ScheduleItemSource

/** 一次学习通同步的结果：合并后的日程与账号快照。 */
data class ChaoxingSyncOutcome(
    val items: List<ScheduleItem>,
    val snapshot: ChaoxingAccountSnapshot
)

/**
 * 学习通全量同步与本地 ScheduleItem 合并引擎（纯逻辑，无 UI 依赖）。
 * 与 iOS ChaoxingSyncEngine 行为一致。
 */
object ChaoxingSyncEngine {
    /** 自动同步最小间隔：每小时最多自动 1 次。 */
    const val AUTO_SYNC_MINIMUM_INTERVAL_SECONDS: Long = 3600L

    /**
     * 是否允许自动同步。`lastSyncAt` 与 `now` 均为 epoch millis；未同步过返回 true。
     */
    @JvmStatic
    @JvmOverloads
    fun shouldAutoSync(lastSyncAt: Long?, now: Long = System.currentTimeMillis()): Boolean {
        if (lastSyncAt == null) return true
        return now - lastSyncAt >= AUTO_SYNC_MINIMUM_INTERVAL_SECONDS * 1000L
    }

    /**
     * 串行执行学习通全量同步并合并到既有日程。
     *
     * @param cookie 学习通 Cookie 头
     * @param now 测量基准时刻（epoch millis），也用于相对截止时间锚点
     * @param existingItems 当前本地全部日程（手动条目会被保留）
     * @param previousCourses 上次课程进度缓存（单课任务点失败时回填）
     * @param onProgress 进度文案回调（主线程回调由调用方保证）
     * @param service 可注入的服务，便于测试
     */
    @JvmStatic
    @JvmOverloads
    suspend fun syncAll(
        cookie: String,
        now: Long = System.currentTimeMillis(),
        existingItems: List<ScheduleItem> = emptyList(),
        previousCourses: List<ChaoxingCourseProgress> = emptyList(),
        onProgress: ((String) -> Unit)? = null,
        service: ChaoxingService = ChaoxingService()
    ): ChaoxingSyncOutcome {
        val fetched = service.fetchAll(
            cookieHeader = cookie,
            previousCourses = previousCourses,
            now = now,
            onProgress = onProgress
        )
        val merged = merge(
            existing = existingItems,
            homework = fetched.homework,
            exams = fetched.exams,
            courses = fetched.courses,
            measuredAt = fetched.measuredAt,
            tasksSucceeded = true,
            coursesSucceeded = true
        )
        val snapshot = ChaoxingAccountSnapshot(
            syncedAt = fetched.measuredAt,
            courses = fetched.courses,
            warnings = fetched.warnings,
            accountHint = null
        )
        return ChaoxingSyncOutcome(merged, snapshot)
    }

    /**
     * 将学习通同步结果与既有日程合并，保留全部手动条目、用户备注和手动完成状态。
     * 纯函数，不读写存储；排序规则与 ScheduleStore 一致。
     *
     * @param courseNameByID 可选的课程 ID -> 课程名覆盖表（默认由 `courses` 推导）
     */
    @JvmStatic
    @JvmOverloads
    fun merge(
        existing: List<ScheduleItem>,
        homework: List<ChaoxingRawTask>,
        exams: List<ChaoxingRawTask>,
        courses: List<ChaoxingCourseProgress>,
        measuredAt: Long,
        tasksSucceeded: Boolean,
        coursesSucceeded: Boolean,
        courseNameByID: Map<Long, String>? = null
    ): List<ScheduleItem> {
        val result = mutableListOf<ScheduleItem>()
        result.addAll(existing.filter { it.source == ScheduleItemSource.MANUAL })

        val existingByExternalID = mutableMapOf<String, ScheduleItem>()
        val oldTaskItems = mutableListOf<ScheduleItem>()
        val oldCourseItems = mutableListOf<ScheduleItem>()

        for (item in existing) {
            if (item.source != ScheduleItemSource.CHAOXING) continue
            val extID = item.externalID
            if (!extID.isNullOrEmpty()) {
                existingByExternalID[extID] = item
                if (extID.startsWith("course:")) {
                    oldCourseItems.add(item)
                } else {
                    oldTaskItems.add(item)
                }
            } else {
                oldTaskItems.add(item)
            }
        }

        val courseNames = mutableMapOf<Long, String>()
        for (course in courses) {
            if (course.courseName.isNotEmpty()) {
                courseNames[course.courseID] = course.courseName
            }
        }
        courseNameByID?.let { override ->
            for ((key, value) in override) {
                if (value.isNotEmpty()) courseNames[key] = value
            }
        }

        if (tasksSucceeded) {
            val seenTaskExtIDs = mutableSetOf<String>()
            for (task in homework + exams) {
                val prefix = if (task.isExam) "exam" else "work"
                val extID = "$prefix:${task.taskRefID}"
                if (!seenTaskExtIDs.add(extID)) continue

                val existingItem = existingByExternalID[extID]
                val itemID = existingItem?.id ?: "cx-$prefix-${task.taskRefID}"
                val resolvedCourseName: String = if (task.isExam) {
                    courseNames[task.courseID] ?: task.courseName
                } else {
                    task.courseName
                }

                val preserveManualDeadline = existingItem?.manualDeadline == true
                val computedDeadline: Long?
                val anchor: Long?
                val remaining: Long?
                if (preserveManualDeadline) {
                    computedDeadline = existingItem?.deadline
                    anchor = existingItem?.deadlineAnchor
                    remaining = existingItem?.remainingSecondsAtSync
                } else if (task.remainingSeconds != null) {
                    val left = task.remainingSeconds ?: 0L
                    computedDeadline = measuredAt + left * 1000L
                    anchor = measuredAt
                    remaining = left
                } else {
                    computedDeadline = existingItem?.deadline
                    anchor = null
                    remaining = null
                }

                val remoteDone = task.status.isStudentActionDone
                val manualDone = existingItem?.manualCompleted ?: false
                val isCompleted = if (manualDone) true else remoteDone
                val completedAt: Long? =
                    if (isCompleted) (existingItem?.completedAt ?: measuredAt) else null

                result.add(
                    ScheduleItem(
                        id = itemID,
                        kind = if (task.isExam) ScheduleItemKind.ONLINE_EXAM else ScheduleItemKind.HOMEWORK,
                        title = task.title,
                        courseName = resolvedCourseName,
                        startDate = existingItem?.startDate,
                        endDate = existingItem?.endDate,
                        deadline = computedDeadline,
                        deadlineAnchor = anchor,
                        remainingSecondsAtSync = remaining,
                        remoteStatusText = task.rawStatus,
                        isAllDay = false,
                        location = "学习通",
                        seat = "",
                        durationMinutes = existingItem?.durationMinutes,
                        remainingTaskCount = null,
                        note = existingItem?.note ?: "",
                        isCompleted = isCompleted,
                        completedAt = completedAt,
                        manualCompleted = manualDone,
                        manualDeadline = preserveManualDeadline,
                        source = ScheduleItemSource.CHAOXING,
                        externalID = extID,
                        sourceURL = task.sourceURL,
                        createdAt = existingItem?.createdAt ?: measuredAt,
                        updatedAt = measuredAt
                    )
                )
            }
        } else {
            result.addAll(oldTaskItems)
        }

        if (coursesSucceeded) {
            val seenCourseExtIDs = mutableSetOf<String>()
            for (course in courses) {
                val extID = "course:${course.courseID}-${course.clazzID}"
                if (!seenCourseExtIDs.add(extID)) continue

                val existingItem = existingByExternalID[extID]
                if (course.pendingTaskPoints > 0) {
                    val manualDone = existingItem?.manualCompleted ?: false
                    val completedAt: Long? =
                        if (manualDone) (existingItem?.completedAt ?: measuredAt) else null
                    result.add(
                        ScheduleItem(
                            id = existingItem?.id
                                ?: "cx-course-${course.courseID}-${course.clazzID}",
                            kind = ScheduleItemKind.ONLINE_STUDY,
                            title = "${course.courseName} 任务点",
                            courseName = course.courseName,
                            startDate = null,
                            endDate = null,
                            deadline = existingItem?.deadline,
                            deadlineAnchor = null,
                            remainingSecondsAtSync = null,
                            remoteStatusText = "待完成任务点",
                            isAllDay = false,
                            location = "学习通",
                            seat = "",
                            durationMinutes = null,
                            remainingTaskCount = course.pendingTaskPoints,
                            note = existingItem?.note ?: "",
                            isCompleted = manualDone,
                            completedAt = completedAt,
                            manualCompleted = manualDone,
                            manualDeadline = existingItem?.manualDeadline ?: false,
                            source = ScheduleItemSource.CHAOXING,
                            externalID = extID,
                            sourceURL = course.coursePageURL ?: existingItem?.sourceURL,
                            createdAt = existingItem?.createdAt ?: measuredAt,
                            updatedAt = measuredAt
                        )
                    )
                } else if (existingItem != null) {
                    result.add(
                        existingItem.copy(
                            title = "${course.courseName} 任务点",
                            courseName = course.courseName,
                            location = "学习通",
                            remainingTaskCount = 0,
                            remoteStatusText = "已完成",
                            isCompleted = true,
                            completedAt = existingItem.completedAt ?: measuredAt,
                            sourceURL = course.coursePageURL ?: existingItem.sourceURL,
                            updatedAt = measuredAt
                        )
                    )
                }
            }
        } else {
            result.addAll(oldCourseItems)
        }

        return sorted(result)
    }

    /** 与 iOS ScheduleStore.sorted 一致的排序：生效截止时间（无则 createdAt）→ createdAt → id。 */
    @JvmStatic
    fun sorted(items: List<ScheduleItem>): List<ScheduleItem> =
        items.sortedWith(
            compareBy<ScheduleItem>(
                { it.effectiveDeadline ?: it.createdAt },
                { it.createdAt },
                { it.id }
            )
        )
}

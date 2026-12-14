package com.xatune.app.model

import com.google.gson.annotations.SerializedName
import java.time.LocalDate
import java.util.UUID

const val STANDALONE_ACCOUNT_ID = "__standalone__"

enum class AppMode {
    @SerializedName("unauthenticated")
    UNAUTHENTICATED,

    @SerializedName("campus")
    CAMPUS,

    @SerializedName("standalone")
    STANDALONE;

    companion object {
        fun fromStored(raw: String?): AppMode? = when (raw?.trim()?.lowercase()) {
            "unauthenticated" -> UNAUTHENTICATED
            "campus" -> CAMPUS
            "standalone" -> STANDALONE
            else -> null
        }
    }
}

enum class CampusIdentity(val title: String) {
    @SerializedName("undergraduate")
    UNDERGRADUATE("本科生"),

    @SerializedName("graduate")
    GRADUATE("研究生");

    companion object {
        fun fromStored(raw: String?): CampusIdentity = when (raw?.trim()?.lowercase()) {
            "graduate" -> GRADUATE
            else -> UNDERGRADUATE
        }
    }
}

enum class StandaloneImportMode {
    NEW_SEMESTER,
    OVERWRITE_CURRENT
}

data class StandaloneSemester(
    val id: String,
    val name: String,
    val weekOneMonday: String,
    val courses: List<Course> = emptyList(),
    val updatedAt: Long? = null
) {
    fun asSemester(): Semester {
        val trimmed = name.trim()
        return Semester(
            id = id,
            name = trimmed.ifEmpty { "当前学期" },
            startDate = weekOneMonday
        )
    }

    fun toBaseTimetable(periodCount: Int): Timetable {
        val semester = asSemester()
        val monday = runCatching { mondayOf(LocalDate.parse(weekOneMonday)) }
            .getOrElse { mondayOf(schoolToday()) }
        return Timetable(
            account = STANDALONE_ACCOUNT_ID,
            semester = semester,
            kind = TableKind.STUDENT,
            courses = courses,
            unitCount = PeriodScheduleConfig.clampedCount(periodCount),
            monday = monday.toString(),
            fetchedAt = updatedAt ?: 0L,
            includesHiddenCourses = true
        )
    }
}

data class StandaloneWorkspace(
    val schoolName: String? = null,
    val semesters: List<StandaloneSemester> = emptyList(),
    val selectedSemesterId: String = "",
    val periodSchedule: PeriodScheduleConfig = PeriodScheduleConfig.standaloneDefault
) {
    val selectedSemester: StandaloneSemester
        get() = semesters.firstOrNull { it.id == selectedSemesterId } ?: semesters.first()

    fun currentSemester(today: LocalDate = schoolToday()): StandaloneSemester {
        if (semesters.size <= 1) return selectedSemester
        val resolvedId = SemesterMatcher.resolveCurrentSemesterId(
            semesters = semesters.map { it.asSemester() },
            serverSemesterId = selectedSemesterId,
            calendarSpans = emptyList(),
            today = today
        )
        return semesters.firstOrNull { it.id == resolvedId } ?: selectedSemester
    }

    fun normalized(today: LocalDate = schoolToday()): StandaloneWorkspace {
        val safeSchedule = periodSchedule.copy(allowsJiaoSanEarly = false).normalized()
        if (semesters.isEmpty()) {
            val fallback = initial(today)
            return fallback.copy(
                schoolName = schoolName?.trim()?.ifEmpty { null },
                periodSchedule = safeSchedule
            )
        }
        val normalizedSemesters = semesters.map { item ->
            val monday = runCatching { mondayOf(LocalDate.parse(item.weekOneMonday)) }
                .getOrElse { mondayOf(today) }
            val trimmedName = item.name.trim()
            item.copy(
                name = trimmedName.ifEmpty { defaultSemesterName(monday) },
                weekOneMonday = monday.toString()
            )
        }
        val validSelected = if (normalizedSemesters.any { it.id == selectedSemesterId }) {
            selectedSemesterId
        } else {
            normalizedSemesters.first().id
        }
        return copy(
            schoolName = schoolName?.trim()?.ifEmpty { null },
            semesters = normalizedSemesters,
            selectedSemesterId = validSelected,
            periodSchedule = safeSchedule
        )
    }

    fun withSelectedSemester(id: String): StandaloneWorkspace =
        if (semesters.any { it.id == id }) copy(selectedSemesterId = id) else this

    fun withAddedSemester(
        name: String,
        weekOneMonday: LocalDate,
        courses: List<Course> = emptyList(),
        select: Boolean = true,
        updatedAt: Long? = null
    ): Pair<StandaloneWorkspace, StandaloneSemester> {
        val monday = mondayOf(weekOneMonday)
        val trimmed = name.trim()
        val created = StandaloneSemester(
            id = "term-" + UUID.randomUUID().toString().replace("-", "").take(8).lowercase(),
            name = trimmed.ifEmpty { defaultSemesterName(monday) },
            weekOneMonday = monday.toString(),
            courses = courses,
            updatedAt = updatedAt
        )
        val next = copy(
            semesters = semesters + created,
            selectedSemesterId = if (select) created.id else selectedSemesterId
        )
        return next to created
    }

    fun withUpdatedSemester(id: String, name: String, weekOneMonday: LocalDate): StandaloneWorkspace {
        val monday = mondayOf(weekOneMonday)
        val trimmed = name.trim()
        return copy(
            semesters = semesters.map { item ->
                if (item.id == id) {
                    item.copy(
                        name = trimmed.ifEmpty { item.name },
                        weekOneMonday = monday.toString()
                    )
                } else {
                    item
                }
            }
        )
    }

    fun withDeletedSemester(id: String): StandaloneWorkspace? {
        if (semesters.size <= 1 || semesters.none { it.id == id }) return null
        val remaining = semesters.filterNot { it.id == id }
        val nextSelected = if (selectedSemesterId == id) remaining.first().id else selectedSemesterId
        return copy(semesters = remaining, selectedSemesterId = nextSelected)
    }

    fun withWeekOneMonday(semesterId: String, monday: LocalDate): StandaloneWorkspace {
        val aligned = mondayOf(monday).toString()
        return copy(
            semesters = semesters.map { item ->
                if (item.id == semesterId) item.copy(weekOneMonday = aligned) else item
            }
        )
    }

    fun withPeriodSchedule(config: PeriodScheduleConfig): StandaloneWorkspace =
        copy(periodSchedule = config.copy(allowsJiaoSanEarly = false).normalized())

    fun withImport(
        schoolName: String?,
        semesterName: String,
        mode: StandaloneImportMode,
        weekOneMonday: LocalDate,
        courses: List<Course>,
        periodSchedule: PeriodScheduleConfig?,
        nowMillis: Long = System.currentTimeMillis(),
        today: LocalDate = schoolToday()
    ): Pair<StandaloneWorkspace, String> {
        var workspace = normalized(today)
        val cleanSchool = schoolName?.trim()?.ifEmpty { null }
        if (cleanSchool != null) {
            workspace = workspace.copy(schoolName = cleanSchool)
        }
        if (periodSchedule != null) {
            workspace = workspace.withPeriodSchedule(periodSchedule)
        }
        val maxPeriod = courses.maxOfOrNull { it.period } ?: 0
        if (maxPeriod > workspace.periodSchedule.periodCount) {
            workspace = workspace.copy(
                periodSchedule = workspace.periodSchedule.resized(maxPeriod)
            )
        }
        val alignedMonday = mondayOf(weekOneMonday)
        val cleanSemesterName = semesterName.trim()
        return when (mode) {
            StandaloneImportMode.NEW_SEMESTER -> {
                val (next, created) = workspace.withAddedSemester(
                    name = cleanSemesterName.ifEmpty { defaultSemesterName(alignedMonday) },
                    weekOneMonday = alignedMonday,
                    courses = courses,
                    select = true,
                    updatedAt = nowMillis
                )
                next to created.id
            }
            StandaloneImportMode.OVERWRITE_CURRENT -> {
                val targetId = workspace.selectedSemesterId
                val hasTarget = workspace.semesters.any { it.id == targetId }
                if (!hasTarget) {
                    val (next, created) = workspace.withAddedSemester(
                        name = cleanSemesterName.ifEmpty { defaultSemesterName(alignedMonday) },
                        weekOneMonday = alignedMonday,
                        courses = courses,
                        select = true,
                        updatedAt = nowMillis
                    )
                    next to created.id
                } else {
                    val updated = workspace.copy(
                        semesters = workspace.semesters.map { item ->
                            if (item.id == targetId) {
                                item.copy(
                                    name = cleanSemesterName.ifEmpty { item.name },
                                    weekOneMonday = alignedMonday.toString(),
                                    courses = courses,
                                    updatedAt = nowMillis
                                )
                            } else {
                                item
                            }
                        }
                    )
                    updated to targetId
                }
            }
        }
    }

    companion object {
        fun defaultSemesterName(date: LocalDate = schoolToday()): String {
            val year = date.year
            val month = date.monthValue
            return when {
                month >= 8 -> "$year-${year + 1}学年 第1学期"
                month >= 2 -> "${year - 1}-$year 学年 第2学期".replace(" ", "")
                else -> "${year - 1}-${year}学年 第1学期"
            }
        }

        fun initial(today: LocalDate = schoolToday()): StandaloneWorkspace {
            val monday = mondayOf(today)
            val semester = StandaloneSemester(
                id = "term-" + UUID.randomUUID().toString().replace("-", "").take(8).lowercase(),
                name = defaultSemesterName(today),
                weekOneMonday = monday.toString(),
                courses = emptyList(),
                updatedAt = null
            )
            return StandaloneWorkspace(
                schoolName = null,
                semesters = listOf(semester),
                selectedSemesterId = semester.id,
                periodSchedule = PeriodScheduleConfig.standaloneDefault
            )
        }
    }
}

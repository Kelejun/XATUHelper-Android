package com.xatune.app.model

import com.google.gson.annotations.SerializedName
import java.time.LocalDate
import kotlin.math.abs

enum class TimetableEngineID(
    val wireId: String,
    val displayName: String,
    val shortName: String
) {
    @SerializedName("zf_new")
    ZF_NEW("zf_new", "新正方教务", "新正方"),

    @SerializedName("qiangzhi")
    QIANGZHI("qiangzhi", "强智教务", "强智"),

    @SerializedName("wisedu")
    WISEDU("wisedu", "金智教务（今日校园）", "金智"),

    @SerializedName("eams_old")
    EAMS_OLD("eams_old", "树维教务（经典版）", "树维"),

    @SerializedName("eams_new")
    EAMS_NEW("eams_new", "新树维教务", "新树维"),

    @SerializedName("ly")
    LY("ly", "联奕教务", "联奕"),

    @SerializedName("urp")
    URP("urp", "URP 综合教务", "URP"),

    @SerializedName("kingosoft")
    KINGOSOFT("kingosoft", "青果教务", "青果"),

    @SerializedName("chaoxing")
    CHAOXING("chaoxing", "超星教务", "超星"),

    @SerializedName("zf_old")
    ZF_OLD("zf_old", "旧正方教务（WebForms）", "旧正方");

    companion object {
        fun fromWire(raw: String?): TimetableEngineID? =
            entries.firstOrNull { it.wireId.equals(raw?.trim(), ignoreCase = true) }
    }
}

enum class SchoolAdapterCategory(val displayName: String) {
    @SerializedName("bachelor")
    BACHELOR("本专科"),

    @SerializedName("postgraduate")
    POSTGRADUATE("研究生"),

    @SerializedName("general")
    GENERAL("通用")
}

data class SchoolAdapterEntry(
    val adapterId: String,
    val name: String,
    val category: SchoolAdapterCategory,
    val url: String,
    val engine: TimetableEngineID? = null,
    val hasDedicatedScript: Boolean? = null,
    val maintainer: String,
    val sourcePath: String,
    val description: String
) {
    val hasDedicatedAdapter: Boolean
        get() = (hasDedicatedScript ?: sourcePath.isNotBlank()) && sourcePath.isNotBlank()

    val summaryShortName: String
        get() = if (hasDedicatedAdapter) {
            engine?.let { "专属适配（${it.shortName}）" } ?: "专属适配"
        } else {
            engine?.shortName ?: "通用教务"
        }

    val summaryDisplayName: String
        get() = if (hasDedicatedAdapter) {
            engine?.let { "本校专属适配 · ${it.displayName}" } ?: "本校专属适配"
        } else {
            engine?.displayName ?: "通用教务"
        }
}

sealed interface UniversalImportMode {
    val shortName: String
    val displayName: String

    data class Dedicated(val sourcePath: String) : UniversalImportMode {
        override val shortName: String = "专属适配"
        override val displayName: String = "本校专属适配"
    }

    data class Universal(val engine: TimetableEngineID) : UniversalImportMode {
        override val shortName: String get() = engine.shortName
        override val displayName: String get() = engine.displayName
    }
}

data class SchoolEntry(
    val id: String,
    val name: String,
    val initial: String,
    val pinyin: String,
    val initials: String,
    val adapters: List<SchoolAdapterEntry>
)

data class GenericTemplateEntry(
    val engine: TimetableEngineID,
    val name: String,
    val maintainer: String,
    val sourcePath: String
)

data class SchoolIndexMetadata(
    val schemaVersion: Int,
    val sourceRepository: String,
    val sourceCommit: String,
    val sourceLicense: String,
    val generatedAt: String,
    val schoolCount: Int,
    val adapterCount: Int
)

data class SchoolIndexDocument(
    val metadata: SchoolIndexMetadata,
    val genericTemplates: List<GenericTemplateEntry>,
    val schools: List<SchoolEntry>
)

data class UniversalEngineEntry(
    val id: TimetableEngineID,
    val displayName: String,
    val shortName: String,
    val script: String
)

data class UniversalEngineBundle(
    val schemaVersion: Int,
    val common: String,
    val shiguangShim: String? = null,
    val engines: List<UniversalEngineEntry>
)

data class SchoolScriptsBundle(
    val schemaVersion: Int,
    val sourceRepository: String? = null,
    val sourceCommit: String? = null,
    val generatedAt: String? = null,
    val scriptCount: Int? = null,
    val scripts: Map<String, String> = emptyMap()
)

data class ContributorAttribution(
    val name: String,
    val schools: List<String>,
    val adapterCount: Int
)

enum class UniversalImportStatus {
    @SerializedName("ok")
    OK,

    @SerializedName("need_term")
    NEED_TERM,

    @SerializedName("error")
    ERROR
}

data class ImportedTermOption(
    val id: String,
    val name: String,
    val isCurrent: Boolean? = null
)

data class ImportedCourseDraft(
    val name: String,
    val teacher: String,
    val room: String,
    val day: Int,
    val startPeriod: Int,
    val endPeriod: Int,
    val weeks: List<Int>
)

data class ImportedTimeSlotDraft(
    val period: Int,
    val start: String,
    val end: String
)

data class UniversalImportResult(
    val status: UniversalImportStatus,
    val message: String = "",
    val semesterName: String? = null,
    val weekOneMonday: String? = null,
    val terms: List<ImportedTermOption> = emptyList(),
    val courses: List<ImportedCourseDraft> = emptyList(),
    val timeSlots: List<ImportedTimeSlotDraft> = emptyList()
) {
    fun toCourses(): List<Course> {
        val result = mutableListOf<Course>()
        val seen = mutableSetOf<String>()

        courses.forEachIndexed { draftIndex, draft ->
            val name = draft.name.trim()
            val teacher = draft.teacher.trim()
            val room = draft.room.trim()
            val weeks = draft.weeks.filter { it in 1..30 }.distinct().sorted()
            if (name.isEmpty() ||
                draft.day !in 1..7 ||
                draft.startPeriod < 1 ||
                draft.endPeriod < draft.startPeriod ||
                draft.endPeriod > PeriodScheduleConfig.MAX_PERIOD_COUNT ||
                weeks.isEmpty()
            ) {
                return@forEachIndexed
            }

            val rawHash = "$name|$teacher|$room".hashCode()
            val courseKey = "imp-${if (rawHash == Int.MIN_VALUE) 0 else abs(rawHash)}"
            val isRemote = listOf("线上", "网络", "网课", "雨课堂").any { it in room }

            for (period in draft.startPeriod..draft.endPeriod) {
                val dedupeKey = "$name|$teacher|$room|${draft.day}|$period|${weeks.joinToString(",")}"
                if (!seen.add(dedupeKey)) continue
                result.add(
                    Course(
                        key = courseKey,
                        name = name,
                        teacher = teacher,
                        room = room,
                        day = draft.day,
                        period = period,
                        weeks = weeks,
                        localId = "import-$draftIndex-${draft.day}-$period-${result.size}",
                        isRemote = isRemote,
                        isPlaceholder = false
                    )
                )
            }
        }
        return result
    }

    fun toPeriodScheduleConfig(): PeriodScheduleConfig? {
        if (timeSlots.size < PeriodScheduleConfig.MIN_PERIOD_COUNT) return null
        val slots = timeSlots
            .sortedBy { it.period }
            .take(PeriodScheduleConfig.MAX_PERIOD_COUNT)
            .mapIndexed { index, item ->
                PeriodSlot(
                    period = index + 1,
                    start = item.start.trim(),
                    end = item.end.trim()
                )
            }
        val config = PeriodScheduleConfig(slots = slots, allowsJiaoSanEarly = false)
        return if (config.hasValidRanges) config.normalized() else null
    }

    fun parsedWeekOneMonday(): LocalDate? {
        val raw = weekOneMonday?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val parsed = runCatching { LocalDate.parse(raw) }.getOrNull() ?: return null
        return mondayOf(parsed)
    }
}

data class UniversalImportTarget(
    val id: String,
    val schoolId: String? = null,
    val schoolName: String? = null,
    val displayTitle: String,
    val adapterName: String,
    val urlString: String,
    val engine: TimetableEngineID? = null,
    val hasDedicatedScript: Boolean = false,
    val maintainer: String? = null,
    val sourcePath: String? = null
) {
    val defaultMode: UniversalImportMode
        get() = if (hasDedicatedScript && !sourcePath.isNullOrBlank()) {
            UniversalImportMode.Dedicated(sourcePath)
        } else {
            UniversalImportMode.Universal(engine ?: TimetableEngineID.ZF_NEW)
        }
}

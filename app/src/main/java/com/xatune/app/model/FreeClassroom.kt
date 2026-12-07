package com.xatune.app.model

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

data class FreeClassroomOption(
    val id: String,
    val name: String
)

data class FreeClassroomOptions(
    val campuses: List<FreeClassroomOption>,
    val buildings: List<FreeClassroomOption>,
    val types: List<FreeClassroomOption>
) {
    companion object {
        val fallback = FreeClassroomOptions(
            campuses = listOf(
                FreeClassroomOption(id = "4", name = "未央"),
                FreeClassroomOption(id = "1", name = "金花"),
                FreeClassroomOption(id = "22", name = "XJCL试读")
            ),
            buildings = listOf(
                FreeClassroomOption(id = "8", name = "教1楼"),
                FreeClassroomOption(id = "7", name = "教2楼"),
                FreeClassroomOption(id = "6", name = "教3楼"),
                FreeClassroomOption(id = "5", name = "教4楼"),
                FreeClassroomOption(id = "4", name = "教5楼"),
                FreeClassroomOption(id = "3", name = "教6楼"),
                FreeClassroomOption(id = "82", name = "教7楼"),
                FreeClassroomOption(id = "83", name = "教8楼"),
                FreeClassroomOption(id = "81", name = "教9楼"),
                FreeClassroomOption(id = "15", name = "工1楼"),
                FreeClassroomOption(id = "14", name = "工2楼"),
                FreeClassroomOption(id = "13", name = "工3楼"),
                FreeClassroomOption(id = "12", name = "工4楼"),
                FreeClassroomOption(id = "11", name = "工5楼"),
                FreeClassroomOption(id = "10", name = "工6楼"),
                FreeClassroomOption(id = "9", name = "工7楼"),
                FreeClassroomOption(id = "24", name = "教一楼"),
                FreeClassroomOption(id = "22", name = "教二楼"),
                FreeClassroomOption(id = "23", name = "教三楼"),
                FreeClassroomOption(id = "19", name = "教四楼"),
                FreeClassroomOption(id = "21", name = "教五楼"),
                FreeClassroomOption(id = "20", name = "教六楼"),
                FreeClassroomOption(id = "17", name = "金花行政楼"),
                FreeClassroomOption(id = "121", name = "大学生活动中心"),
                FreeClassroomOption(id = "2", name = "未央实验室"),
                FreeClassroomOption(id = "61", name = "未央室内体育馆"),
                FreeClassroomOption(id = "1", name = "未央操场"),
                FreeClassroomOption(id = "18", name = "金花操场"),
                FreeClassroomOption(id = "16", name = "中试基地"),
                FreeClassroomOption(id = "41", name = "在线平台_未央"),
                FreeClassroomOption(id = "42", name = "在线平台_金花")
            ),
            types = listOf(
                FreeClassroomOption(id = "2", name = "多媒体"),
                FreeClassroomOption(id = "1", name = "普通"),
                FreeClassroomOption(id = "10", name = "计算机房"),
                FreeClassroomOption(id = "3", name = "语音室"),
                FreeClassroomOption(id = "5", name = "实验室"),
                FreeClassroomOption(id = "4", name = "画室"),
                FreeClassroomOption(id = "6", name = "实习工厂"),
                FreeClassroomOption(id = "7", name = "物理实验室"),
                FreeClassroomOption(id = "8", name = "电工实验室"),
                FreeClassroomOption(id = "11", name = "电子实验室"),
                FreeClassroomOption(id = "13", name = "设计室"),
                FreeClassroomOption(id = "14", name = "专用教室"),
                FreeClassroomOption(id = "15", name = "专业合班"),
                FreeClassroomOption(id = "101", name = "多媒体（圣理工国际专用）"),
                FreeClassroomOption(id = "81", name = "室内体育"),
                FreeClassroomOption(id = "12", name = "操场"),
                FreeClassroomOption(id = "41", name = "办公室"),
                FreeClassroomOption(id = "61", name = "虚拟场地")
            )
        )
    }
}

enum class FreeClassroomQueryMode(val wire: String, val title: String) {
    PERIOD("0", "按节次"),
    TIME("1", "按时间")
}

data class FreeClassroomQuery(
    val date: LocalDate,
    val mode: FreeClassroomQueryMode = FreeClassroomQueryMode.PERIOD,
    val startPeriod: Int = 1,
    val endPeriod: Int = 2,
    val startTime: String = "08:20",
    val endTime: String = "10:00",
    val campusId: String = "4",
    val buildingId: String = "",
    val typeId: String = "",
    val minSeats: Int? = null,
    val keyword: String = "",
    val pageNo: Int = 1,
    val pageSize: Int = 1000,
    val orderBy: String = "classroom.name asc"
) {
    val clampedStartPeriod: Int get() = startPeriod.coerceIn(1, 12)
    val clampedEndPeriod: Int get() = endPeriod.coerceIn(clampedStartPeriod, 12)

    fun formattedDate(): String = date.format(DateTimeFormatter.ISO_LOCAL_DATE)
}

data class FreeClassroom(
    val id: String,
    val name: String,
    val building: String,
    val campus: String,
    val type: String,
    val capacity: Int
)

data class FreeClassroomSearchResult(
    val items: List<FreeClassroom>,
    val totalCount: Int,
    val fetchedAtMillis: Long
)

data class DefaultFreeClassroomSelection(
    val date: LocalDate,
    val startPeriod: Int,
    val endPeriod: Int
)

object FreeClassroomScheduleHelper {
    private val jiaoArabicRegex = Regex("""^教(\d+)楼$""")
    private val jiaoChineseRegex = Regex("""^教([一二三四五六七八九])楼$""")
    private val gongArabicRegex = Regex("""^工(\d+)楼$""")
    private val chineseDigits = mapOf(
        "一" to 1, "二" to 2, "三" to 3, "四" to 4, "五" to 5,
        "六" to 6, "七" to 7, "八" to 8, "九" to 9
    )
    private val naturalChunkRegex = Regex("""(\d+|\D+)""")

    /**
     * Derives the default query date and period range in Beijing time based on the first 12 periods.
     * Even periods query only that single period so recently freed classrooms are not excluded.
     */
    fun defaultSelection(
        now: ZonedDateTime = ZonedDateTime.now(SchoolZone),
        schedule: PeriodScheduleConfig = PeriodScheduleConfig.xatuDefault
    ): DefaultFreeClassroomSelection {
        val beijingNow = now.withZoneSameInstant(SchoolZone)
        val slots = schedule.normalized().slots.take(12)
        val nowMinutes = beijingNow.hour * 60 + beijingNow.minute
        val today = beijingNow.toLocalDate()

        for (slot in slots) {
            val endMinutes = PeriodScheduleConfig.parseMinutes(slot.end) ?: continue
            if (endMinutes > nowMinutes) {
                val period = slot.period.coerceIn(1, 12)
                return if (period % 2 == 1) {
                    DefaultFreeClassroomSelection(today, period, minOf(period + 1, 12))
                } else {
                    DefaultFreeClassroomSelection(today, period, period)
                }
            }
        }

        return DefaultFreeClassroomSelection(today.plusDays(1), 1, 2)
    }

    data class BuildingSortRank(
        val group: Int,
        val number: Int,
        val name: String
    ) : Comparable<BuildingSortRank> {
        override fun compareTo(other: BuildingSortRank): Int =
            compareValuesBy(this, other, { it.group }, { it.number }, { it.name })
    }

    /** Orders buildings as 教1~教9 -> 教一~教六 -> 工1~工7 -> others by name. */
    fun buildingSortRank(building: String): BuildingSortRank {
        val trimmed = building.trim()
        jiaoArabicRegex.find(trimmed)?.groupValues?.get(1)?.toIntOrNull()?.let { num ->
            return BuildingSortRank(0, num, trimmed)
        }
        jiaoChineseRegex.find(trimmed)?.groupValues?.get(1)?.let { ch ->
            chineseDigits[ch]?.let { num ->
                return BuildingSortRank(1, num, trimmed)
            }
        }
        gongArabicRegex.find(trimmed)?.groupValues?.get(1)?.toIntOrNull()?.let { num ->
            return BuildingSortRank(2, num, trimmed)
        }
        return BuildingSortRank(3, 0, trimmed)
    }

    fun compareNatural(a: String, b: String): Int {
        val chunksA = naturalChunkRegex.findAll(a).map { it.value }.toList()
        val chunksB = naturalChunkRegex.findAll(b).map { it.value }.toList()
        val count = minOf(chunksA.size, chunksB.size)
        for (i in 0 until count) {
            val ca = chunksA[i]
            val cb = chunksB[i]
            val isNumA = ca.isNotEmpty() && ca[0].isDigit()
            val isNumB = cb.isNotEmpty() && cb[0].isDigit()
            val cmp = if (isNumA && isNumB) {
                compareNumericChunks(ca, cb)
            } else {
                ca.compareTo(cb, ignoreCase = true)
            }
            if (cmp != 0) return cmp
        }
        return chunksA.size.compareTo(chunksB.size)
    }

    private fun compareNumericChunks(a: String, b: String): Int {
        val trimA = a.trimStart('0')
        val trimB = b.trimStart('0')
        if (trimA.length != trimB.length) return trimA.length.compareTo(trimB.length)
        val valCmp = trimA.compareTo(trimB)
        if (valCmp != 0) return valCmp
        return a.length.compareTo(b.length)
    }
}

object FreeClassroomParser {
    private val whitespaceRegex = Regex("""\s+""")
    private val digitsRegex = Regex("""(\d+)""")
    private val pagerTotalRegex = Regex(
        """of\s*<strong>\s*(\d+)\s*</strong>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    fun parseOptions(html: String): FreeClassroomOptions {
        val doc = Jsoup.parse(html)
        val campuses = parseSelectOptions(
            doc.selectFirst("select#campus, select[name=classroom.campus.id]")
        )
        val buildings = parseSelectOptions(
            doc.selectFirst("select#building, select[name=classroom.building.id]")
        )
        val types = parseSelectOptions(
            doc.selectFirst("select#type, select[name=classroom.type.id]")
        )

        return FreeClassroomOptions(
            campuses = campuses.ifEmpty { FreeClassroomOptions.fallback.campuses },
            buildings = buildings.ifEmpty { FreeClassroomOptions.fallback.buildings },
            types = types.ifEmpty { FreeClassroomOptions.fallback.types }
        )
    }

    fun parseSearchResult(
        html: String,
        fetchedAtMillis: Long = System.currentTimeMillis()
    ): FreeClassroomSearchResult {
        val doc = Jsoup.parse(html)
        val table = doc.selectFirst("table.gridtable") ?: doc.selectFirst("table")

        var nameColumn = 1
        var buildingColumn = 2
        var campusColumn = 3
        var typeColumn = 4
        var capacityColumn = 5

        val thead = table?.selectFirst("thead")
        if (thead != null) {
            val headers = thead.select("th").map { cleanText(it.text()) }
            if (headers.isNotEmpty()) {
                headers.indexOfFirst { "名称" in it }.takeIf { it >= 0 }?.let { nameColumn = it }
                headers.indexOfFirst { "教学楼" in it }.takeIf { it >= 0 }?.let { buildingColumn = it }
                headers.indexOfFirst { "校区" in it }.takeIf { it >= 0 }?.let { campusColumn = it }
                headers.indexOfFirst { "设备" in it || "类型" in it }.takeIf { it >= 0 }?.let { typeColumn = it }
                headers.indexOfFirst { "容量" in it }.takeIf { it >= 0 }?.let { capacityColumn = it }
            }
        }

        val rowElements = table?.selectFirst("tbody")?.select("tr") ?: table?.select("tr").orEmpty()
        val items = mutableListOf<FreeClassroom>()
        val seenIds = mutableSetOf<String>()

        for (row in rowElements) {
            val hasGridDataClass = row.hasClass("griddata-even") || row.hasClass("griddata-odd")
            val cells = row.select("td").map { cleanText(it.text()) }
            val minCells = if (hasGridDataClass) 5 else 6
            if (cells.size < minCells) continue

            val name = cells.getOrNull(nameColumn).orEmpty()
            if (name.isEmpty()) continue

            val building = cells.getOrNull(buildingColumn).orEmpty()
            val campus = cells.getOrNull(campusColumn).orEmpty()
            val type = cells.getOrNull(typeColumn).orEmpty()
            val rawCapacity = cells.getOrNull(capacityColumn).orEmpty()
            val capacity = digitsRegex.find(rawCapacity)?.groupValues?.get(1)?.toIntOrNull() ?: 0

            val baseId = "$campus|$building|$name"
            val resolvedId = if (seenIds.add(baseId)) {
                baseId
            } else {
                "$baseId|${items.size}".also { seenIds.add(it) }
            }

            items.add(
                FreeClassroom(
                    id = resolvedId,
                    name = name,
                    building = building,
                    campus = campus,
                    type = type,
                    capacity = capacity
                )
            )
        }

        val totalFromPager = pagerTotalRegex.find(html)?.groupValues?.get(1)?.toIntOrNull()
        val totalCount = maxOf(totalFromPager ?: items.size, items.size)

        return FreeClassroomSearchResult(
            items = items,
            totalCount = totalCount,
            fetchedAtMillis = fetchedAtMillis
        )
    }

    private fun parseSelectOptions(select: Element?): List<FreeClassroomOption> {
        if (select == null) return emptyList()
        val options = mutableListOf<FreeClassroomOption>()
        val seen = mutableSetOf<String>()

        for (option in select.select("option")) {
            val value = cleanText(option.attr("value"))
            val label = cleanText(option.text())
            if (value.isEmpty() || label.isEmpty() || label == "...") continue
            if (seen.add(value)) {
                options.add(FreeClassroomOption(id = value, name = label))
            }
        }

        return options
    }

    private fun cleanText(raw: String): String =
        raw.replace('\u00a0', ' ')
            .replace(whitespaceRegex, " ")
            .trim()
}

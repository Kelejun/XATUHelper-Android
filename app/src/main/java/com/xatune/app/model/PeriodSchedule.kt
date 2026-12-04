package com.xatune.app.model

import java.util.Locale

data class PeriodSlot(
    val period: Int,
    val start: String,
    val end: String
)

data class PeriodScheduleConfig(
    val slots: List<PeriodSlot>,
    val allowsJiaoSanEarly: Boolean
) {
    val periodCount: Int get() = slots.size

    val hasValidRanges: Boolean
        get() = slots.isNotEmpty() && slots.all { slot ->
            val startMin = parseMinutes(slot.start) ?: return@all false
            val endMin = parseMinutes(slot.end) ?: return@all false
            endMin > startMin
        }

    fun normalized(): PeriodScheduleConfig {
        val sorted = slots.sortedBy { it.period }
        val source = if (sorted.isEmpty()) standaloneDefault.slots else sorted
        val capped = source.take(MAX_PERIOD_COUNT)
        val normalizedSlots = capped.mapIndexed { index, slot ->
            PeriodSlot(
                period = index + 1,
                start = slot.start.trim(),
                end = slot.end.trim()
            )
        }
        return if (normalizedSlots.size < MIN_PERIOD_COUNT) {
            PeriodScheduleConfig(normalizedSlots, allowsJiaoSanEarly).resized(MIN_PERIOD_COUNT)
        } else {
            PeriodScheduleConfig(normalizedSlots, allowsJiaoSanEarly)
        }
    }

    fun resized(count: Int): PeriodScheduleConfig {
        val target = clampedCount(count)
        val sorted = slots.sortedBy { it.period }
        val base = if (sorted.isEmpty()) standaloneDefault.slots else sorted
        val next = mutableListOf<PeriodSlot>()
        for (index in 0 until minOf(target, base.size)) {
            val item = base[index]
            next.add(PeriodSlot(period = index + 1, start = item.start, end = item.end))
        }
        while (next.size < target) {
            val previousEnd = next.lastOrNull()?.let { parseMinutes(it.end) } ?: (8 * 60 - 10)
            val startMin = minOf(previousEnd + 10, 23 * 60 + 50)
            val endMin = minOf(maxOf(startMin + 45, startMin + 1), 23 * 60 + 59)
            next.add(
                PeriodSlot(
                    period = next.size + 1,
                    start = formatMinutes(startMin),
                    end = formatMinutes(endMin)
                )
            )
        }
        return PeriodScheduleConfig(slots = next, allowsJiaoSanEarly = allowsJiaoSanEarly)
    }

    companion object {
        const val MIN_PERIOD_COUNT = 6
        const val MAX_PERIOD_COUNT = 16

        private val defaultWeiyangStarts = listOf(
            "08:20", "09:15", "10:20", "11:15",
            "14:00", "14:55", "16:00", "16:55",
            "18:10", "19:05", "20:00", "20:55"
        )
        private val defaultWeiyangEnds = listOf(
            "09:05", "10:00", "11:05", "12:00",
            "14:45", "15:40", "16:45", "17:40",
            "18:55", "19:50", "20:45", "21:40"
        )

        val xatuDefault: PeriodScheduleConfig = PeriodScheduleConfig(
            slots = defaultWeiyangStarts.indices.map { index ->
                PeriodSlot(
                    period = index + 1,
                    start = defaultWeiyangStarts[index],
                    end = defaultWeiyangEnds[index]
                )
            },
            allowsJiaoSanEarly = true
        )

        val standaloneDefault: PeriodScheduleConfig = PeriodScheduleConfig(
            slots = listOf(
                PeriodSlot(1, "08:00", "08:45"),
                PeriodSlot(2, "08:55", "09:40"),
                PeriodSlot(3, "10:00", "10:45"),
                PeriodSlot(4, "10:55", "11:40"),
                PeriodSlot(5, "14:00", "14:45"),
                PeriodSlot(6, "14:55", "15:40"),
                PeriodSlot(7, "16:00", "16:45"),
                PeriodSlot(8, "16:55", "17:40"),
                PeriodSlot(9, "19:00", "19:45"),
                PeriodSlot(10, "19:55", "20:40"),
                PeriodSlot(11, "20:50", "21:35"),
                PeriodSlot(12, "21:45", "22:30")
            ),
            allowsJiaoSanEarly = false
        )

        fun clampedCount(count: Int): Int = count.coerceIn(MIN_PERIOD_COUNT, MAX_PERIOD_COUNT)

        fun parseMinutes(hm: String): Int? {
            val parts = hm.trim().split(":")
            if (parts.size != 2) return null
            val hour = parts[0].toIntOrNull() ?: return null
            val minute = parts[1].toIntOrNull() ?: return null
            if (hour !in 0..23 || minute !in 0..59) return null
            return hour * 60 + minute
        }

        fun formatMinutes(totalMinutes: Int): String {
            val clamped = totalMinutes.coerceIn(0, 23 * 60 + 59)
            return String.format(Locale.US, "%02d:%02d", clamped / 60, clamped % 60)
        }

        fun generated(
            count: Int,
            firstStartMinutes: Int,
            classDuration: Int,
            breakDuration: Int,
            lunchAfter: Int = 4,
            lunchStartMinutes: Int = 14 * 60,
            eveningAfter: Int = 8,
            eveningStartMinutes: Int = 19 * 60,
            allowsJiaoSanEarly: Boolean = false
        ): PeriodScheduleConfig {
            val target = clampedCount(count)
            val safeClass = maxOf(15, classDuration)
            val safeBreak = maxOf(0, breakDuration)
            val slots = mutableListOf<PeriodSlot>()
            var cursor = firstStartMinutes.coerceIn(0, 23 * 60)

            for (index in 1..target) {
                if (index > 1) {
                    cursor = when (index) {
                        lunchAfter + 1 -> maxOf(cursor + safeBreak, lunchStartMinutes)
                        eveningAfter + 1 -> maxOf(cursor + safeBreak, eveningStartMinutes)
                        else -> cursor + safeBreak
                    }
                }
                val startMin = minOf(cursor, 23 * 60 + 58)
                val endMin = minOf(maxOf(startMin + safeClass, startMin + 1), 23 * 60 + 59)
                slots.add(
                    PeriodSlot(
                        period = index,
                        start = formatMinutes(startMin),
                        end = formatMinutes(endMin)
                    )
                )
                cursor = endMin
            }
            return PeriodScheduleConfig(slots = slots, allowsJiaoSanEarly = allowsJiaoSanEarly)
        }
    }
}

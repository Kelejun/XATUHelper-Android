package com.xatune.app.model

enum class HomeCardKind(
    val wireId: String,
    val title: String,
    val subtitle: String,
    val isPrimaryColumn: Boolean
) {
    FOCUS_COURSE(
        wireId = "focusCourse",
        title = "当前 / 下一节课",
        subtitle = "正在上课或即将开始的焦点卡片",
        isPrimaryColumn = true
    ),
    TODAY_SCHEDULE(
        wireId = "todaySchedule",
        title = "今日 / 明日日程",
        subtitle = "剩余课程、考试与日程时间线",
        isPrimaryColumn = true
    ),
    UPCOMING_DEADLINES(
        wireId = "upcomingDeadlines",
        title = "近期待办",
        subtitle = "临近截止与逾期的作业和任务",
        isPrimaryColumn = true
    ),
    ELECTRICITY(
        wireId = "electricity",
        title = "宿舍电费",
        subtitle = "宿舍剩余电量或余额",
        isPrimaryColumn = false
    ),
    HOLIDAY(
        wireId = "holiday",
        title = "假期 / 开学倒计时",
        subtitle = "距离下一次放假或开学的天数",
        isPrimaryColumn = false
    ),
    NEXT_EXAM(
        wireId = "nextExam",
        title = "下一场考试",
        subtitle = "最近一场待考科目与倒计时",
        isPrimaryColumn = false
    );

    fun isAvailable(standaloneMode: Boolean): Boolean = when (this) {
        ELECTRICITY, HOLIDAY -> !standaloneMode
        FOCUS_COURSE, TODAY_SCHEDULE, UPCOMING_DEADLINES, NEXT_EXAM -> true
    }

    companion object {
        fun fromWire(raw: String): HomeCardKind? = entries.firstOrNull { it.wireId == raw }
    }
}

object HomeCardLayoutConfig {
    const val ORDER_STORAGE_KEY = "homeCards.order"
    const val HIDDEN_STORAGE_KEY = "homeCards.hidden"
    val defaultOrderRaw: String = HomeCardKind.entries.joinToString(",") { it.wireId }

    fun resolvedOrder(raw: String?): List<HomeCardKind> {
        val result = mutableListOf<HomeCardKind>()
        val seen = mutableSetOf<HomeCardKind>()
        raw.orEmpty().split(",").forEach { token ->
            val kind = HomeCardKind.fromWire(token.trim())
            if (kind != null && seen.add(kind)) {
                result.add(kind)
            }
        }
        HomeCardKind.entries.forEach { kind ->
            if (seen.add(kind)) {
                result.add(kind)
            }
        }
        return result
    }

    fun encodeOrder(kinds: List<HomeCardKind>): String {
        val result = mutableListOf<HomeCardKind>()
        val seen = mutableSetOf<HomeCardKind>()
        kinds.forEach { kind ->
            if (seen.add(kind)) {
                result.add(kind)
            }
        }
        HomeCardKind.entries.forEach { kind ->
            if (seen.add(kind)) {
                result.add(kind)
            }
        }
        return result.joinToString(",") { it.wireId }
    }

    fun resolvedHidden(raw: String?): Set<HomeCardKind> {
        val result = mutableSetOf<HomeCardKind>()
        raw.orEmpty().split(",").forEach { token ->
            val kind = HomeCardKind.fromWire(token.trim())
            if (kind != null) {
                result.add(kind)
            }
        }
        return result
    }

    fun encodeHidden(hidden: Set<HomeCardKind>): String =
        HomeCardKind.entries
            .filter { it in hidden }
            .joinToString(",") { it.wireId }

    fun mergeVisibleOrder(
        fullOrder: List<HomeCardKind>,
        visibleOrder: List<HomeCardKind>,
        standaloneMode: Boolean
    ): List<HomeCardKind> {
        val iterator = visibleOrder.iterator()
        return fullOrder.map { kind ->
            if (kind.isAvailable(standaloneMode) && iterator.hasNext()) {
                iterator.next()
            } else {
                kind
            }
        }
    }

    fun groupForCompactLayout(
        visibleCards: List<HomeCardKind>,
        canPair: Boolean
    ): List<List<HomeCardKind>> {
        val groups = mutableListOf<List<HomeCardKind>>()
        var index = 0
        while (index < visibleCards.size) {
            val current = visibleCards[index]
            if (canPair && index + 1 < visibleCards.size) {
                val next = visibleCards[index + 1]
                val isPair = (current == HomeCardKind.ELECTRICITY && next == HomeCardKind.HOLIDAY) ||
                    (current == HomeCardKind.HOLIDAY && next == HomeCardKind.ELECTRICITY)
                if (isPair) {
                    groups.add(listOf(current, next))
                    index += 2
                    continue
                }
            }
            groups.add(listOf(current))
            index += 1
        }
        return groups
    }
}

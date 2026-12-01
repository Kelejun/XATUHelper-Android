package com.xatune.app.ui

import androidx.compose.ui.graphics.Color

/** 多人课表成员主题色：高辨识度，兼顾浅色与深色模式可读性。 */
object PeerPalette {
    val colors: List<Color> = listOf(
        Color(0xFF2980E6), // 蓝（默认留给「我」）
        Color(0xFFE65761), // 珊瑚红
        Color(0xFF24A873), // 翠绿
        Color(0xFFE6851F), // 琥珀橙
        Color(0xFF8A59DB), // 紫罗兰
        Color(0xFF1A9EAD), // 青绿
        Color(0xFFD64D9E), // 玫粉
        Color(0xFF576BE0)  // 靛蓝
    )

    const val SELF_COLOR_INDEX = 0

    fun color(index: Int): Color {
        if (colors.isEmpty()) return Color(0xFF2980E6)
        val safe = Math.floorMod(index, colors.size)
        return colors[safe]
    }

    /** 为新导入的好友挑选一个尽量不与已有成员重复的颜色下标（跳过 0 号「我」的默认色） */
    fun suggestedColorIndex(used: Set<Int>): Int {
        for (index in 1 until colors.size) {
            if (index !in used) return index
        }
        return maxOf(1, (used.size % (colors.size - 1)) + 1)
    }
}

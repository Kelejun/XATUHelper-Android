package com.xatune.app

import com.xatune.app.model.CampusPinnedConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CampusPinnedConfigTest {

    private val undergradKeys = listOf(
        "exams", "grades", "plan", "calendar",
        "electricity", "netfee", "checkin", "leave",
        "library", "xgyj", "campusNotices", "freeClassroom",
        "ehall", "eams"
    )
    private val gradKeys = listOf(
        "exams", "grades", "calendar",
        "electricity", "netfee", "leave",
        "library", "campusNotices",
        "ehall", "yjsy"
    )

    @Test
    fun resolvePinned_returnsDefaultsWhenBlank() {
        assertEquals(
            listOf("electricity", "freeClassroom", "exams", "grades"),
            CampusPinnedConfig.resolvePinned("", undergradKeys, isGraduate = false)
        )
        assertEquals(
            listOf("electricity", "exams", "grades", "library"),
            CampusPinnedConfig.resolvePinned(null, gradKeys, isGraduate = true)
        )
    }

    @Test
    fun resolvePinned_returnsEmptyWhenNoneToken() {
        assertEquals(
            emptyList<String>(),
            CampusPinnedConfig.resolvePinned(CampusPinnedConfig.NONE_PINNED_TOKEN, undergradKeys, isGraduate = false)
        )
    }

    @Test
    fun resolvePinned_filtersInvalidDeduplicatesAndCapsAtFour() {
        val resolved = CampusPinnedConfig.resolvePinned(
            raw = "freeClassroom, unknown, grades, grades, library, exams, calendar",
            availableKeys = gradKeys,
            isGraduate = true
        )
        assertEquals(listOf("grades", "library", "exams", "calendar"), resolved)
    }

    @Test
    fun encodePinned_usesNoneTokenForEmpty() {
        assertEquals(CampusPinnedConfig.NONE_PINNED_TOKEN, CampusPinnedConfig.encodePinned(emptyList()))
        assertEquals("a,b,c,d", CampusPinnedConfig.encodePinned(listOf("a", "b", "a", "c", "d", "e")))
    }

    @Test
    fun togglePinned_addsRemovesAndRespectsMaxLimit() {
        val initial = listOf("exams", "grades", "electricity")
        val added = CampusPinnedConfig.togglePinned(initial, "library")
        assertEquals(listOf("exams", "grades", "electricity", "library"), added)

        val blocked = CampusPinnedConfig.togglePinned(added, "plan")
        assertEquals(added, blocked)

        val removed = CampusPinnedConfig.togglePinned(added, "grades")
        assertEquals(listOf("exams", "electricity", "library"), removed)
    }

    @Test
    fun movePinnedToFront_movesExistingEntryToZero() {
        val list = listOf("exams", "grades", "electricity", "library")
        assertEquals(
            listOf("electricity", "exams", "grades", "library"),
            CampusPinnedConfig.movePinnedToFront(list, "electricity")
        )
        assertEquals(list, CampusPinnedConfig.movePinnedToFront(list, "exams"))
        assertEquals(list, CampusPinnedConfig.movePinnedToFront(list, "missing"))
    }

    @Test
    fun matchesSearch_supportsChineseEnglishKeywords() {
        assertTrue(CampusPinnedConfig.matchesSearch("GPA", "成绩", "成绩", "每学期的课程成绩", "绩点 gpa 分数"))
        assertTrue(CampusPinnedConfig.matchesSearch("自习", "空教室", "空教室", "实时查询空闲自习教室", "自习 教室"))
        assertTrue(CampusPinnedConfig.matchesSearch("  ", "成绩", "成绩", "", ""))
        assertFalse(CampusPinnedConfig.matchesSearch("电费", "图书馆", "图书馆", "馆藏检索", "借书"))
    }
}

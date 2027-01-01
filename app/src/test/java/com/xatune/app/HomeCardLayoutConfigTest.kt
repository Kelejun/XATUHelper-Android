package com.xatune.app

import com.xatune.app.model.HomeCardKind
import com.xatune.app.model.HomeCardLayoutConfig
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeCardLayoutConfigTest {

    @Test
    fun resolvedOrder_deduplicatesAndFillsMissing() {
        val resolved = HomeCardLayoutConfig.resolvedOrder("nextExam, unknown, nextExam, holiday")
        assertEquals(
            listOf(
                HomeCardKind.NEXT_EXAM,
                HomeCardKind.HOLIDAY,
                HomeCardKind.FOCUS_COURSE,
                HomeCardKind.TODAY_SCHEDULE,
                HomeCardKind.UPCOMING_DEADLINES,
                HomeCardKind.ELECTRICITY
            ),
            resolved
        )
    }

    @Test
    fun encodeAndResolveHidden_roundTripsInStableOrder() {
        val hidden = setOf(HomeCardKind.NEXT_EXAM, HomeCardKind.FOCUS_COURSE)
        val encoded = HomeCardLayoutConfig.encodeHidden(hidden)
        assertEquals("focusCourse,nextExam", encoded)
        assertEquals(hidden, HomeCardLayoutConfig.resolvedHidden(encoded))
    }

    @Test
    fun mergeVisibleOrder_preservesUnavailablePositionsInStandaloneMode() {
        val fullOrder = listOf(
            HomeCardKind.FOCUS_COURSE,
            HomeCardKind.ELECTRICITY,
            HomeCardKind.TODAY_SCHEDULE,
            HomeCardKind.HOLIDAY,
            HomeCardKind.UPCOMING_DEADLINES,
            HomeCardKind.NEXT_EXAM
        )
        val reorderedVisible = listOf(
            HomeCardKind.NEXT_EXAM,
            HomeCardKind.UPCOMING_DEADLINES,
            HomeCardKind.TODAY_SCHEDULE,
            HomeCardKind.FOCUS_COURSE
        )
        val merged = HomeCardLayoutConfig.mergeVisibleOrder(
            fullOrder = fullOrder,
            visibleOrder = reorderedVisible,
            standaloneMode = true
        )
        assertEquals(
            listOf(
                HomeCardKind.NEXT_EXAM,
                HomeCardKind.ELECTRICITY,
                HomeCardKind.UPCOMING_DEADLINES,
                HomeCardKind.HOLIDAY,
                HomeCardKind.TODAY_SCHEDULE,
                HomeCardKind.FOCUS_COURSE
            ),
            merged
        )
    }

    @Test
    fun groupForCompactLayout_pairsAdjacentElectricityAndHolidayRespectingOrder() {
        val forward = HomeCardLayoutConfig.groupForCompactLayout(
            listOf(
                HomeCardKind.FOCUS_COURSE,
                HomeCardKind.ELECTRICITY,
                HomeCardKind.HOLIDAY,
                HomeCardKind.NEXT_EXAM
            ),
            canPair = true
        )
        assertEquals(
            listOf(
                listOf(HomeCardKind.FOCUS_COURSE),
                listOf(HomeCardKind.ELECTRICITY, HomeCardKind.HOLIDAY),
                listOf(HomeCardKind.NEXT_EXAM)
            ),
            forward
        )

        val reversed = HomeCardLayoutConfig.groupForCompactLayout(
            listOf(
                HomeCardKind.HOLIDAY,
                HomeCardKind.ELECTRICITY,
                HomeCardKind.NEXT_EXAM
            ),
            canPair = true
        )
        assertEquals(
            listOf(
                listOf(HomeCardKind.HOLIDAY, HomeCardKind.ELECTRICITY),
                listOf(HomeCardKind.NEXT_EXAM)
            ),
            reversed
        )

        val separated = HomeCardLayoutConfig.groupForCompactLayout(
            listOf(
                HomeCardKind.ELECTRICITY,
                HomeCardKind.NEXT_EXAM,
                HomeCardKind.HOLIDAY
            ),
            canPair = true
        )
        assertEquals(
            listOf(
                listOf(HomeCardKind.ELECTRICITY),
                listOf(HomeCardKind.NEXT_EXAM),
                listOf(HomeCardKind.HOLIDAY)
            ),
            separated
        )

        val disabled = HomeCardLayoutConfig.groupForCompactLayout(
            listOf(HomeCardKind.ELECTRICITY, HomeCardKind.HOLIDAY),
            canPair = false
        )
        assertEquals(
            listOf(listOf(HomeCardKind.ELECTRICITY), listOf(HomeCardKind.HOLIDAY)),
            disabled
        )
    }
}

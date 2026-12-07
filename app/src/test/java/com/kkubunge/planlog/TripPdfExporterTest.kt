package com.kkubunge.planlog

import com.kkubunge.planlog.export.TripPdfExporter
import com.kkubunge.planlog.model.TravelSpot
import com.kkubunge.planlog.model.TripPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TripPdfExporterTest {

    @Test
    fun safePdfFileNameSanitizesInvalidCharacters() {
        val fileName = TripPdfExporter.buildSafePdfFileName("제주: 2박/3일 *감성* 여행?", "2026-05-01")
        assertTrue(fileName.startsWith("PlanLog_"))
        assertTrue(fileName.endsWith("_2026-05-01.pdf"))
        assertFalse(fileName.contains(":"))
        assertFalse(fileName.contains("/"))
        assertFalse(fileName.contains("*"))
        assertFalse(fileName.contains("?"))
    }

    @Test
    fun safePdfFileNameHandlesBlankTitle() {
        val fileName = TripPdfExporter.buildSafePdfFileName("   ", "2026-05-01")
        assertEquals("PlanLog_여행일정_2026-05-01.pdf", fileName)
    }

    @Test
    fun dayCostSummaryAggregatesByDay() {
        val trip = TripPlan(
            title = "테스트",
            destination = "서울",
            startDate = "2026-05-01",
            dayCount = 2,
            spots = listOf(
                TravelSpot(dayNumber = 1, title = "장소1", estimatedCostWon = 15000L),
                TravelSpot(dayNumber = 1, title = "장소2", estimatedCostWon = 25000L),
                TravelSpot(dayNumber = 2, title = "장소3", estimatedCostWon = 10000L),
            ),
        )
        val summary = TripPdfExporter.buildDayCostSummary(trip)
        assertEquals(listOf(1 to 40000L, 2 to 10000L), summary)
    }
}

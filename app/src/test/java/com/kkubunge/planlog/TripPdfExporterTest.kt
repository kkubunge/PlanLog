package com.kkubunge.planlog

import com.kkubunge.planlog.export.PdfMapRenderer
import com.kkubunge.planlog.export.TripPdfExporter
import com.kkubunge.planlog.model.TravelSpot
import com.kkubunge.planlog.model.TripPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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

    @Test
    fun pdfMapViewportReturnsNullForEmptyCoords() {
        assertNull(PdfMapRenderer.computeDayMapViewport(emptyList(), 1046, 332))
    }

    @Test
    fun pdfMapViewportCentersSingleCoordinate() {
        val vp = PdfMapRenderer.computeDayMapViewport(
            coords = listOf(37.5665 to 126.9780),
            widthPx = 1046,
            heightPx = 332,
        )
        assertNotNull(vp)
        val (px, py) = PdfMapRenderer.projectToPixel(37.5665, 126.9780, vp!!)
        assertEquals(523f, px, 0.5f)
        assertEquals(166f, py, 0.5f)
    }

    @Test
    fun pdfMapViewportFitsMultipleSpotsInsidePaddingBounds() {
        val seoulCoords = listOf(
            37.5796 to 126.9770, // 경복궁
            37.5636 to 126.9826, // 명동
            37.5512 to 126.9882, // 남산타워
        )
        val seoulVp = PdfMapRenderer.computeDayMapViewport(seoulCoords, 1046, 332, paddingPx = 56)
        assertNotNull(seoulVp)
        for ((lat, lng) in seoulCoords) {
            val (px, py) = PdfMapRenderer.projectToPixel(lat, lng, seoulVp!!)
            assertTrue("px=$px out of bounds", px in 50f..996f)
            assertTrue("py=$py out of bounds", py in 50f..282f)
        }

        val wideCoords = listOf(
            37.5665 to 126.9780, // 서울
            35.1796 to 129.0756, // 부산
        )
        val wideVp = PdfMapRenderer.computeDayMapViewport(wideCoords, 1046, 332, paddingPx = 56)
        assertNotNull(wideVp)
        assertTrue(wideVp!!.zoom < seoulVp!!.zoom)
    }
}

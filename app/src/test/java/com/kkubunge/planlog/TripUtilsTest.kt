package com.kkubunge.planlog

import com.kkubunge.planlog.util.GeoDistanceUtils
import com.kkubunge.planlog.util.TripDateUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TripUtilsTest {

    @Test
    fun addDaysAndPeriodFormatting() {
        assertEquals("2026-05-03", TripDateUtils.addDays("2026-05-01", 2))
        val period = TripDateUtils.formatTripPeriod("2026-05-01", 3)
        assertTrue(period.contains("2박 3일"))
    }

    @Test
    fun haversineDistanceCheck() {
        // 서울시청 <-> 광화문광장 약 700~900m 내외
        val dist = GeoDistanceUtils.distanceMeters(37.5665, 126.9780, 37.5724, 126.9769)
        assertTrue(dist in 500..1000)
        assertEquals("850m", GeoDistanceUtils.formatDistanceKorean(850))
        assertEquals("2.4km", GeoDistanceUtils.formatDistanceKorean(2400))
    }

    @Test
    fun formatWonCheck() {
        assertEquals("0원", TripDateUtils.formatWon(0L))
        assertEquals("25,000원", TripDateUtils.formatWon(25000L))
        assertEquals("15만원", TripDateUtils.formatCompactWon(150_000L))
    }
}

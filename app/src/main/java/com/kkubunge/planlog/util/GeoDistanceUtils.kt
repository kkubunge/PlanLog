package com.kkubunge.planlog.util

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

object GeoDistanceUtils {

    private const val EARTH_RADIUS_METERS = 6_371_000.0

    fun distanceMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Int {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLng / 2) * sin(dLng / 2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return (EARTH_RADIUS_METERS * c).roundToInt()
    }

    fun formatDistanceKorean(meters: Int): String {
        if (meters < 1000) return "${meters}m"
        val km = meters / 1000.0
        return if (km >= 10.0) {
            "${km.roundToInt()}km"
        } else {
            String.format(java.util.Locale.US, "%.1fkm", km)
        }
    }

    fun estimateMoveText(meters: Int, travelMode: String): String {
        val distLabel = formatDistanceKorean(meters)
        val cleanMode = travelMode.takeIf { it in setOf("transit", "driving", "walking") } ?: "transit"
        val minutes = when (cleanMode) {
            "walking" -> (meters / 65.0).roundToInt().coerceAtLeast(1)
            "driving" -> (meters / 550.0).roundToInt().coerceAtLeast(3)
            else -> (meters / 420.0).roundToInt().coerceAtLeast(4)
        }
        val modeLabel = when (cleanMode) {
            "walking" -> "도보"
            "driving" -> "차량"
            else -> "대중교통"
        }
        return "$distLabel · $modeLabel 약 ${TripDateUtils.formatHoursMinutes(minutes)}"
    }
}

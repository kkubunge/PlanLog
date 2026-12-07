package com.kkubunge.planlog.maps

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.kkubunge.planlog.model.TravelSpot
import java.net.URLEncoder

object GoogleMapsHelper {

    private const val GOOGLE_MAPS_PACKAGE = "com.google.android.apps.maps"

    fun openSpot(context: Context, spot: TravelSpot) {
        val encodedTitle = encode(spot.title)
        val uri = when {
            spot.hasCoordinates -> {
                val lat = spot.latitude!!
                val lng = spot.longitude!!
                Uri.parse("geo:$lat,$lng?q=$lat,$lng($encodedTitle)")
            }
            spot.googleMapsUrl.isNotBlank() -> Uri.parse(spot.googleMapsUrl)
            else -> {
                val q = encode(listOf(spot.title, spot.address).filter { it.isNotBlank() }.joinToString(" "))
                Uri.parse("https://www.google.com/maps/search/?api=1&query=$q")
            }
        }
        launchGoogleMaps(context, uri) {
            val webQuery = if (spot.hasCoordinates) {
                "${spot.latitude},${spot.longitude}"
            } else {
                encode(listOf(spot.title, spot.address).filter { it.isNotBlank() }.joinToString(" "))
            }
            Uri.parse("https://www.google.com/maps/search/?api=1&query=$webQuery")
        }
    }

    fun openDirections(
        context: Context,
        from: TravelSpot,
        to: TravelSpot,
        travelMode: String = "transit",
    ) {
        val origin = spotQueryString(from)
        val destination = spotQueryString(to)
        val mode = travelMode.takeIf { it in setOf("driving", "walking", "transit", "bicycling") } ?: "transit"
        val url = "https://www.google.com/maps/dir/?api=1&origin=${encode(origin)}&destination=${encode(destination)}&travelmode=$mode"
        launchGoogleMaps(context, Uri.parse(url)) { Uri.parse(url) }
    }

    fun openDayRoute(
        context: Context,
        daySpots: List<TravelSpot>,
        travelMode: String = "transit",
    ) {
        val valid = daySpots.filter { it.hasCoordinates || it.address.isNotBlank() || it.title.isNotBlank() }
        if (valid.isEmpty()) {
            Toast.makeText(context, "경로를 열 수 있는 장소가 없습니다.", Toast.LENGTH_SHORT).show()
            return
        }
        if (valid.size == 1) {
            openSpot(context, valid.first())
            return
        }

        val origin = spotQueryString(valid.first())
        val destination = spotQueryString(valid.last())
        // Google Maps URL 공식 스펙상 중간 경유지(waypoints)는 최대 9개까지 지원
        val waypoints = valid.subList(1, valid.lastIndex)
            .take(9)
            .joinToString("|") { spotQueryString(it) }
        val mode = travelMode.takeIf { it in setOf("driving", "walking", "transit", "bicycling") } ?: "transit"

        val url = buildString {
            append("https://www.google.com/maps/dir/?api=1")
            append("&origin=").append(encode(origin))
            append("&destination=").append(encode(destination))
            if (waypoints.isNotBlank()) {
                append("&waypoints=").append(encode(waypoints))
            }
            append("&travelmode=").append(mode)
        }
        launchGoogleMaps(context, Uri.parse(url)) { Uri.parse(url) }
    }

    private fun spotQueryString(spot: TravelSpot): String {
        return if (spot.hasCoordinates) {
            "${spot.latitude},${spot.longitude}"
        } else {
            listOf(spot.title, spot.address).filter { it.isNotBlank() }.joinToString(" ")
        }
    }

    private fun launchGoogleMaps(
        context: Context,
        primaryUri: Uri,
        webFallback: () -> Uri,
    ) {
        val mapsIntent = Intent(Intent.ACTION_VIEW, primaryUri).apply {
            setPackage(GOOGLE_MAPS_PACKAGE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val startedMaps = runCatching {
            context.startActivity(mapsIntent)
            true
        }.getOrDefault(false)

        if (startedMaps) return

        val browserIntent = Intent(Intent.ACTION_VIEW, webFallback()).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            context.startActivity(browserIntent)
        }.onFailure {
            Toast.makeText(context, "지도 또는 브라우저를 열 수 없습니다.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
}

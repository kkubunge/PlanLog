package com.kkubunge.planlog.maps

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLDecoder
import java.util.concurrent.TimeUnit

data class ParsedGoogleMapsPlace(
    val title: String,
    val latitude: Double?,
    val longitude: Double?,
    val sourceUrl: String,
)

object GoogleMapsLinkParser {

    private val urlRegex = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)
    private val atCoordRegex = Regex("""@(-?\d+(?:\.\d+)?),(-?\d+(?:\.\d+)?)""")
    private val bangCoordRegex = Regex("""!3d(-?\d+(?:\.\d+)?)!4d(-?\d+(?:\.\d+)?)""")
    private val queryCoordRegex = Regex("""[?&](?:q|query|ll|center)=(-?\d+(?:\.\d+)?),(-?\d+(?:\.\d+)?)""")
    private val placeNameRegex = Regex("""/maps/place/([^/]+)""")

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    fun extractFirstUrl(text: String): String? {
        return urlRegex.find(text)?.value?.trimEnd('.', ',', ')', ']', '"', '\'')
    }

    fun isShortGoogleMapsUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("maps.app.goo.gl/") || lower.contains("goo.gl/maps/")
    }

    suspend fun parseSharedText(rawText: String): ParsedGoogleMapsPlace? = withContext(Dispatchers.IO) {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return@withContext null

        val extractedUrl = extractFirstUrl(trimmed) ?: ""
        val resolvedUrl = if (extractedUrl.isNotBlank() && isShortGoogleMapsUrl(extractedUrl)) {
            resolveRedirectUrl(extractedUrl) ?: extractedUrl
        } else {
            extractedUrl
        }

        val coords = extractCoordinates(resolvedUrl).let {
            if (it != null) it else extractCoordinates(trimmed)
        }
        val title = extractTitle(trimmed, resolvedUrl)

        if (coords == null && resolvedUrl.isBlank() && title.isBlank()) {
            return@withContext null
        }

        ParsedGoogleMapsPlace(
            title = title.ifBlank { "구글 지도 공유 장소" },
            latitude = coords?.first,
            longitude = coords?.second,
            sourceUrl = resolvedUrl.ifBlank { extractedUrl },
        )
    }

    fun parseStatic(rawText: String): ParsedGoogleMapsPlace? {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return null
        val extractedUrl = extractFirstUrl(trimmed) ?: ""
        val coords = extractCoordinates(extractedUrl) ?: extractCoordinates(trimmed)
        val title = extractTitle(trimmed, extractedUrl)
        if (coords == null && extractedUrl.isBlank()) return null
        return ParsedGoogleMapsPlace(
            title = title.ifBlank { "구글 지도 공유 장소" },
            latitude = coords?.first,
            longitude = coords?.second,
            sourceUrl = extractedUrl,
        )
    }

    fun extractCoordinates(text: String): Pair<Double, Double>? {
        if (text.isBlank()) return null
        // !3d<lat>!4d<lng> 가 실제 핀 좌표이므로 @<camera>보다 우선한다.
        val candidates = listOf(
            bangCoordRegex.find(text),
            queryCoordRegex.find(text),
            atCoordRegex.find(text),
        )
        for (match in candidates) {
            if (match != null) {
                val lat = match.groupValues[1].toDoubleOrNull()
                val lng = match.groupValues[2].toDoubleOrNull()
                if (lat != null && lng != null && lat in -90.0..90.0 && lng in -180.0..180.0) {
                    return lat to lng
                }
            }
        }
        return null
    }

    fun extractTitle(rawText: String, resolvedUrl: String): String {
        val urlPlaceMatch = placeNameRegex.find(resolvedUrl)
        if (urlPlaceMatch != null) {
            val encoded = urlPlaceMatch.groupValues[1].replace('+', ' ')
            val decoded = runCatching { URLDecoder.decode(encoded, "UTF-8") }.getOrDefault(encoded).trim()
            if (decoded.isNotBlank() && !decoded.matches(Regex("""-?\d+\.\d+,-?\d+\.\d+"""))) {
                return decoded
            }
        }

        // Google Maps 앱 공유 텍스트는 보통 "장소명\n주소\nhttps://maps.app.goo.gl/..." 형식
        val lines = rawText
            .lines()
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.startsWith("http", ignoreCase = true) }

        return lines.firstOrNull().orEmpty().take(80)
    }

    private fun resolveRedirectUrl(shortUrl: String): String? {
        return runCatching {
            val req = Request.Builder()
                .url(shortUrl)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) PlanLog/1.0")
                .build()
            client.newCall(req).execute().use { resp ->
                resp.request.url.toString()
            }
        }.getOrNull()
    }
}

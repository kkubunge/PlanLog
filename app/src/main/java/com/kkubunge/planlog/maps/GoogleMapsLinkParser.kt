package com.kkubunge.planlog.maps

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLDecoder
import java.util.concurrent.TimeUnit

data class ParsedGoogleMapsPlace(
    val title: String,
    val address: String = "",
    val latitude: Double?,
    val longitude: Double?,
    val sourceUrl: String,
)

private data class ResolvedRedirectInfo(
    val finalUrl: String,
    val ogTitle: String = "",
    val ogDescription: String = "",
    val htmlCoords: Pair<Double, Double>? = null,
)

object GoogleMapsLinkParser {

    private val urlRegex = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)
    private val atCoordRegex = Regex("""@(-?\d+(?:\.\d+)?),(-?\d+(?:\.\d+)?)""")
    private val bangCoordRegex = Regex("""!3d(-?\d+(?:\.\d+)?)!4d(-?\d+(?:\.\d+)?)""")
    private val queryCoordRegex = Regex("""[?&](?:q|query|ll|center)=(-?\d+(?:\.\d+)?)(?:,|%2[Cc])(-?\d+(?:\.\d+)?)""")
    private val queryTextRegex = Regex("""[?&](?:q|query)=([^&#]+)""")
    private val placeNameRegex = Regex("""/maps/place/([^/?#]+)""")
    private val coordsOnlyRegex = Regex("""-?\d+\.\d+\s*,\s*-?\d+\.\d+""")
    private val metaTagRegex = Regex("""<meta\s+[^>]+>""", RegexOption.IGNORE_CASE)
    private val contentAttrRegex = Regex("""content\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val propertyOrNameRegex = Regex("""(?:property|name|itemprop)\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val staticMapCenterRegex = Regex("""(?:center|markers)=[^&"']*?(-?\d+\.\d+)(?:,|%2[Cc])(-?\d+\.\d+)""")
    private val embeddedArrayCoordRegex = Regex("""\[null\s*,\s*null\s*,\s*(-?\d+\.\d+)\s*,\s*(-?\d+\.\d+)\]""")

    // 일본 우편번호(〒123-4567), 영문/해외 도로명 번호+쉼표 주소(1312 Fukasawa, Gotemba, ...), 한국 행정구역 주소 분리용 패턴
    private val japanPostalSplitRegex = Regex("""^(.+?)\s+(〒\d{3}-\d{4}.*)$""")
    private val intlStreetSplitRegex = Regex("""^(.+?)\s+(\d+[^,\s]*(?:\s+[^,\s]+){1,4}\s*,.*)$""")
    private val koreanAddressSplitRegex = Regex(
        """^(.+?)\s+((?:대한민국\s+)?(?:서울(?:특별시|시)?|부산(?:광역시|시)?|대구(?:광역시|시)?|인천(?:광역시|시)?|광주(?:광역시|시)?|대전(?:광역시|시)?|울산(?:광역시|시)?|세종(?:특별자치시)?|경기(?:도)?|강원(?:특별자치도|도)?|충청북도|충북|충청남도|충남|전북(?:특별자치도)?|전라북도|전라남도|전남|경상북도|경북|경상남도|경남|제주(?:특별자치도|도)?)\s+.+)$""",
    )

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

    suspend fun parseSharedText(rawText: String, subject: String = ""): ParsedGoogleMapsPlace? = withContext(Dispatchers.IO) {
        val trimmed = rawText.trim()
        val cleanSubject = subject.trim()
        if (trimmed.isEmpty() && cleanSubject.isEmpty()) return@withContext null

        val extractedUrl = extractFirstUrl(trimmed) ?: ""
        val redirectInfo = if (extractedUrl.isNotBlank() && isShortGoogleMapsUrl(extractedUrl)) {
            resolveRedirectInfo(extractedUrl)
        } else {
            null
        }
        val resolvedUrl = redirectInfo?.finalUrl?.ifBlank { extractedUrl } ?: extractedUrl

        val coords = extractCoordinates(resolvedUrl)
            ?: extractCoordinates(trimmed)
            ?: redirectInfo?.htmlCoords
        val (title, address) = extractTitleAndAddress(
            rawText = trimmed,
            resolvedUrl = resolvedUrl,
            subject = cleanSubject,
            ogTitle = redirectInfo?.ogTitle.orEmpty(),
            ogDescription = redirectInfo?.ogDescription.orEmpty(),
        )

        if (coords == null && resolvedUrl.isBlank() && title.isBlank()) {
            return@withContext null
        }

        ParsedGoogleMapsPlace(
            title = title.ifBlank { "구글 지도 공유 장소" },
            address = address,
            latitude = coords?.first,
            longitude = coords?.second,
            sourceUrl = resolvedUrl.ifBlank { extractedUrl },
        )
    }

    fun parseStatic(rawText: String, subject: String = ""): ParsedGoogleMapsPlace? {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return null
        val extractedUrl = extractFirstUrl(trimmed) ?: ""
        val coords = extractCoordinates(extractedUrl) ?: extractCoordinates(trimmed)
        val (title, address) = extractTitleAndAddress(
            rawText = trimmed,
            resolvedUrl = extractedUrl,
            subject = subject.trim(),
        )
        if (coords == null && extractedUrl.isBlank()) return null
        return ParsedGoogleMapsPlace(
            title = title.ifBlank { "구글 지도 공유 장소" },
            address = address,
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
                if (isValidCoordinate(lat, lng)) {
                    return lat!! to lng!!
                }
            }
        }
        return null
    }

    fun extractCoordinatesFromHtml(html: String): Pair<Double, Double>? {
        if (html.isBlank()) return null
        val ogImage = extractMetaContent(html, setOf("og:image", "image"))
        if (ogImage.isNotBlank()) {
            staticMapCenterRegex.find(ogImage)?.let { m ->
                val lat = m.groupValues[1].toDoubleOrNull()
                val lng = m.groupValues[2].toDoubleOrNull()
                if (isValidCoordinate(lat, lng)) return lat!! to lng!!
            }
        }
        val htmlCandidates = listOf(
            bangCoordRegex.find(html),
            staticMapCenterRegex.find(html),
            embeddedArrayCoordRegex.find(html),
            atCoordRegex.find(html),
        )
        for (match in htmlCandidates) {
            if (match != null) {
                val lat = match.groupValues[1].toDoubleOrNull()
                val lng = match.groupValues[2].toDoubleOrNull()
                if (isValidCoordinate(lat, lng)) return lat!! to lng!!
            }
        }
        return null
    }

    private fun isValidCoordinate(lat: Double?, lng: Double?): Boolean {
        return lat != null && lng != null &&
            lat in -90.0..90.0 && lng in -180.0..180.0 &&
            !(lat == 0.0 && lng == 0.0)
    }

    fun extractTitle(rawText: String, resolvedUrl: String): String {
        return extractTitleAndAddress(rawText, resolvedUrl).first
    }

    fun extractTitleAndAddress(
        rawText: String,
        resolvedUrl: String,
        subject: String = "",
        ogTitle: String = "",
        ogDescription: String = "",
    ): Pair<String, String> {
        val cleanSubject = sanitizeCandidate(subject)
            .takeUnless { isGenericGoogleLabel(it) || it.startsWith("http", ignoreCase = true) }
            .orEmpty()

        // 1. 공유 텍스트에서 URL을 제거한 비어있지 않은 줄 추출
        val nonUrlLines = rawText
            .lines()
            .map { line -> urlRegex.replace(line, "").trim() }
            .filter { it.isNotBlank() && !coordsOnlyRegex.matches(it) }

        val textLineTitle: String
        val textLineAddress: String
        when {
            nonUrlLines.size >= 2 -> {
                textLineTitle = nonUrlLines.first()
                textLineAddress = nonUrlLines.drop(1).joinToString(" ").trim()
            }
            nonUrlLines.size == 1 -> {
                val split = splitPlaceNameAndAddress(nonUrlLines.first(), cleanSubject)
                textLineTitle = split.first
                textLineAddress = split.second
            }
            else -> {
                textLineTitle = ""
                textLineAddress = ""
            }
        }

        // 2. HTML og:title (예: "고텐바 프리미엄 아웃렛 · 1312 Fukasawa, Gotemba, Shizuoka 412-0023 일본")
        val cleanedOg = stripGoogleMapsSuffix(sanitizeCandidate(ogTitle))
        val (ogName, ogAddr) = if (cleanedOg.isNotBlank() && !isGenericGoogleLabel(cleanedOg)) {
            splitPlaceNameAndAddress(cleanedOg, cleanSubject.ifBlank { textLineTitle })
        } else {
            "" to ""
        }

        // 3. 리다이렉트된 Google Maps URL의 /maps/place/<...> 또는 ?q=<...>
        val rawUrlPlace = extractDecodedUrlPlace(resolvedUrl)
        val hintForUrl = listOf(cleanSubject, textLineTitle, ogName).firstOrNull { it.isNotBlank() }.orEmpty()
        val (urlName, urlAddr) = if (rawUrlPlace.isNotBlank()) {
            splitPlaceNameAndAddress(rawUrlPlace, hintForUrl)
        } else {
            "" to ""
        }

        // 4. og:description 에 주소만 담겨 있는 경우 보조 활용
        val cleanedOgDesc = sanitizeCandidate(ogDescription)
            .takeIf { it.isNotBlank() && !isGenericGoogleLabel(it) && looksLikeAddress(it) }
            .orEmpty()

        // 가장 깔끔한 제목 선택 (주소가 섞이지 않은 순수 장소명 우선)
        val bestTitle = listOf(
            cleanSubject,
            textLineTitle,
            ogName,
            urlName,
        ).firstOrNull { it.isNotBlank() }.orEmpty().take(80)

        // 가장 구체적인 주소 선택
        val bestAddress = listOf(
            textLineAddress,
            ogAddr,
            urlAddr,
            cleanedOgDesc,
        ).firstOrNull { it.isNotBlank() && !it.equals(bestTitle, ignoreCase = true) }
            .orEmpty()
            .take(180)

        return bestTitle to bestAddress
    }

    fun splitPlaceNameAndAddress(combined: String, hintTitle: String = ""): Pair<String, String> {
        val text = combined.trim()
        if (text.isEmpty()) return "" to ""

        // 힌트 제목(예: EXTRA_SUBJECT)으로 시작하고 뒤에 주소가 붙어 있는 경우
        val cleanHint = hintTitle.trim()
        if (cleanHint.isNotEmpty() && text.length > cleanHint.length + 2 &&
            text.startsWith(cleanHint, ignoreCase = true)
        ) {
            val rest = text.substring(cleanHint.length).trimStart(' ', ',', '·', '•', '-', '\u00B7').trim()
            if (rest.isNotBlank()) {
                return cleanHint to rest
            }
        }

        // 중점(·) 구분자 (Google Maps og:title 표준 형식: "장소명 · 주소")
        val dotIndex = text.indexOf(" · ").takeIf { it > 0 } ?: text.indexOf("·").takeIf { it > 0 }
        if (dotIndex != null) {
            val left = text.substring(0, dotIndex).trim()
            val right = text.substring(dotIndex + 1).trimStart('·', ' ').trim()
            if (left.isNotBlank() && right.isNotBlank()) {
                return left to right
            }
        }

        // 일본 우편번호 시작 (예: "고텐바 아웃렛 〒412-0023 ...")
        japanPostalSplitRegex.matchEntire(text)?.let { m ->
            val left = m.groupValues[1].trim().trimEnd(',')
            val right = m.groupValues[2].trim()
            if (left.isNotBlank() && right.isNotBlank()) return left to right
        }

        // 한국 행정구역 주소 시작 (예: "경복궁 서울특별시 종로구 사직로 161")
        koreanAddressSplitRegex.matchEntire(text)?.let { m ->
            val left = m.groupValues[1].trim().trimEnd(',')
            val right = m.groupValues[2].trim()
            if (left.isNotBlank() && right.isNotBlank()) return left to right
        }

        // 첫 쉼표 기준: "장소명, 상세주소..."
        val commaIndex = text.indexOf(',')
        if (commaIndex > 0) {
            val beforeComma = text.substring(0, commaIndex).trim()
            val afterComma = text.substring(commaIndex + 1).trim()

            // 첫 쉼표 앞에 이미 "장소명 1312 Fukasawa"처럼 번지+도로명이 붙어 있는 경우 우선 분리
            intlStreetSplitRegex.matchEntire(text)?.let { m ->
                val left = m.groupValues[1].trim().trimEnd(',')
                val right = m.groupValues[2].trim()
                if (left.isNotBlank() && right.isNotBlank()) return left to right
            }

            // "고텐바 프리미엄 아웃렛, 1312 Fukasawa, Gotemba..." 형태
            if (beforeComma.isNotBlank() && afterComma.isNotBlank() && looksLikeAddress(afterComma)) {
                return beforeComma to afterComma
            }
        }

        return text to ""
    }

    private fun extractDecodedUrlPlace(url: String): String {
        if (url.isBlank()) return ""
        val rawSegment = placeNameRegex.find(url)?.groupValues?.getOrNull(1)
            ?: queryTextRegex.find(url)?.groupValues?.getOrNull(1)
            ?: return ""
        val decoded = runCatching { URLDecoder.decode(rawSegment.replace('+', ' '), "UTF-8") }
            .getOrDefault(rawSegment.replace('+', ' '))
            .trim()
        if (decoded.isBlank() || coordsOnlyRegex.matches(decoded)) return ""
        return decoded
    }

    private fun looksLikeAddress(value: String): Boolean {
        val v = value.trim()
        if (v.length < 4) return false
        if (v.contains(',')) return true
        if (v.any { it.isDigit() }) return true
        val addressKeywords = listOf("시 ", "구 ", "군 ", "동 ", "로 ", "길 ", "도 ", "일본", "대한민국", "Japan", "Korea", "〒")
        return addressKeywords.any { v.contains(it, ignoreCase = true) }
    }

    private fun isGenericGoogleLabel(value: String): Boolean {
        val lower = value.trim().lowercase()
        return lower.isEmpty() ||
            lower == "google maps" ||
            lower == "google 지도" ||
            lower == "구글 지도" ||
            lower == "maps"
    }

    private fun stripGoogleMapsSuffix(value: String): String {
        return value
            .replace(Regex("""\s*[-–—|]\s*Google\s*(Maps|지도)\s*$""", RegexOption.IGNORE_CASE), "")
            .trim()
    }

    private fun sanitizeCandidate(value: String): String {
        return value
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&#x27;", "'")
            .replace("&#183;", "·")
            .replace("&middot;", "·")
            .trim()
    }

    private fun extractMetaContent(html: String, targetKeys: Set<String>): String {
        for (match in metaTagRegex.findAll(html)) {
            val tag = match.value
            val key = propertyOrNameRegex.find(tag)?.groupValues?.getOrNull(1)?.lowercase() ?: continue
            if (key in targetKeys) {
                val content = contentAttrRegex.find(tag)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                if (content.isNotBlank()) return sanitizeCandidate(content)
            }
        }
        return ""
    }

    private fun resolveRedirectInfo(shortUrl: String): ResolvedRedirectInfo? {
        return runCatching {
            val req = Request.Builder()
                .url(shortUrl)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) PlanLog/1.0")
                .header("Accept-Language", "ko-KR,ko;q=0.9,en;q=0.8")
                .build()
            client.newCall(req).execute().use { resp ->
                val finalUrl = resp.request.url.toString()
                val contentType = resp.header("Content-Type").orEmpty()
                val htmlHead = if (contentType.contains("html", ignoreCase = true)) {
                    runCatching {
                        val reader = resp.body?.charStream()
                        if (reader != null) {
                            val maxChars = 65536
                            val sb = StringBuilder(8192)
                            val buf = CharArray(4096)
                            while (sb.length < maxChars) {
                                val read = reader.read(buf, 0, minOf(buf.size, maxChars - sb.length))
                                if (read <= 0) break
                                sb.append(buf, 0, read)
                            }
                            sb.toString()
                        } else {
                            ""
                        }
                    }.getOrDefault("")
                } else {
                    ""
                }
                val ogTitle = if (htmlHead.isNotEmpty()) {
                    extractMetaContent(htmlHead, setOf("og:title", "name"))
                } else {
                    ""
                }
                val ogDesc = if (htmlHead.isNotEmpty()) {
                    extractMetaContent(htmlHead, setOf("og:description", "description"))
                } else {
                    ""
                }
                val htmlCoords = if (htmlHead.isNotEmpty()) {
                    extractCoordinatesFromHtml(htmlHead)
                } else {
                    null
                }
                ResolvedRedirectInfo(
                    finalUrl = finalUrl,
                    ogTitle = ogTitle,
                    ogDescription = ogDesc,
                    htmlCoords = htmlCoords,
                )
            }
        }.getOrNull()
    }
}

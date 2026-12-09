package com.kkubunge.planlog.network

import android.content.Context
import android.location.Geocoder
import com.kkubunge.planlog.BuildConfig
import com.kkubunge.planlog.model.PlaceSearchResult
import com.kkubunge.planlog.model.SpotCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLDecoder
import java.util.Locale
import java.util.concurrent.TimeUnit

class PlaceSearchClient(private val appContext: Context) {

    private val json = Json { ignoreUnknownKeys = true }

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    suspend fun searchPlaces(
        query: String,
        customTourApiKey: String = "",
    ): List<PlaceSearchResult> = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.length < 2) return@withContext emptyList()

        val tourKey = customTourApiKey.trim().ifBlank { BuildConfig.DEFAULT_TOUR_API_KEY }

        val (tourResults, osmResults) = coroutineScope {
            val tourJob = async {
                if (tourKey.isNotBlank()) searchTourApi(clean, tourKey) else emptyList()
            }
            val osmJob = async { searchNominatim(clean) }
            tourJob.await() to osmJob.await()
        }

        val combined = (tourResults + osmResults).distinctBy {
            "${it.name.lowercase()}_${it.latitude?.let { v -> (v * 1000).toInt() }}_${it.longitude?.let { v -> (v * 1000).toInt() }}"
        }

        if (combined.isNotEmpty()) {
            return@withContext combined.take(15)
        }

        searchAndroidGeocoder(clean)
    }

    suspend fun reverseGeocode(latitude: Double, longitude: Double): String =
        reverseGeocodePlace(latitude, longitude).second

    /**
     * 주소 또는 장소명으로 위도/경도 좌표를 조회한다. (기기 Geocoder 우선 → Nominatim 폴백)
     */
    suspend fun geocodeCoordinates(title: String, address: String): Pair<Double, Double>? = withContext(Dispatchers.IO) {
        val cleanAddr = address.trim()
        val cleanTitle = title.trim()
        val addrWithoutKoreanCountry = cleanAddr
            .replace(Regex("""\s+(?:일본|대한민국|한국)$"""), "")
            .trim()
        val queries = listOf(
            cleanAddr,
            addrWithoutKoreanCountry,
            listOf(cleanTitle, cleanAddr).filter { it.isNotBlank() }.joinToString(" "),
            cleanTitle,
        ).map { it.trim() }.filter { it.length >= 2 }.distinct()

        for (q in queries) {
            val geoCoord = runCatching {
                @Suppress("DEPRECATION")
                val found = Geocoder(appContext, Locale.KOREA).getFromLocationName(q, 1)?.firstOrNull()
                if (found != null && !(found.latitude == 0.0 && found.longitude == 0.0)) {
                    found.latitude to found.longitude
                } else {
                    null
                }
            }.getOrNull()
            if (geoCoord != null) return@withContext geoCoord

            val osmCoord = searchNominatim(q).firstOrNull {
                it.latitude != null && it.longitude != null && !(it.latitude == 0.0 && it.longitude == 0.0)
            }?.let { it.latitude!! to it.longitude!! }
            if (osmCoord != null) return@withContext osmCoord
        }
        null
    }

    /**
     * 좌표로부터 실제 POI 장소명(있을 경우)과 전체 주소를 함께 조회한다.
     * 번지수나 국가명 같은 무의미한 문자열은 장소명에서 제외한다.
     */
    suspend fun reverseGeocodePlace(latitude: Double, longitude: Double): Pair<String, String> = withContext(Dispatchers.IO) {
        val (geocoderAddr, reverseInfo) = coroutineScope {
            val geoJob = async {
                runCatching {
                    @Suppress("DEPRECATION")
                    Geocoder(appContext, Locale.KOREA).getFromLocation(latitude, longitude, 1)?.firstOrNull()
                }.getOrNull()
            }
            val osmJob = async { fetchNominatimReversePlace(latitude, longitude) }
            geoJob.await() to osmJob.await()
        }
        val geocoderLine = geocoderAddr?.getAddressLine(0)?.trim().orEmpty()

        val resolvedAddress = geocoderLine.ifBlank { reverseInfo?.address.orEmpty() }
        val geocoderFeature = geocoderAddr?.featureName?.trim()
            ?.takeIf {
                it != geocoderAddr.subThoroughfare &&
                    it != geocoderAddr.postalCode &&
                    !isMeaninglessPlaceName(it, resolvedAddress)
            }.orEmpty()

        val resolvedName = listOfNotNull(
            reverseInfo?.name?.takeIf { !isMeaninglessPlaceName(it, resolvedAddress) },
            geocoderFeature.takeIf { it.isNotBlank() },
        ).firstOrNull().orEmpty()

        resolvedName to resolvedAddress
    }

    private data class ReversePlaceInfo(
        val name: String,
        val address: String,
        val category: SpotCategory? = null,
    )

    private fun fetchNominatimReversePlace(latitude: Double, longitude: Double): ReversePlaceInfo? {
        return runCatching {
            val url = "https://nominatim.openstreetmap.org/reverse".toHttpUrl().newBuilder()
                .addQueryParameter("format", "jsonv2")
                .addQueryParameter("lat", latitude.toString())
                .addQueryParameter("lon", longitude.toString())
                .addQueryParameter("zoom", "18")
                .addQueryParameter("addressdetails", "1")
                .addQueryParameter("namedetails", "1")
                .addQueryParameter("accept-language", "ko,en")
                .build()
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "PlanLogAndroid/1.0 (https://github.com/kkubunge/PlanLog)")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                val displayName = obj["display_name"]?.jsonPrimitive?.content?.trim().orEmpty()
                val namedetails = obj["namedetails"] as? JsonObject
                val addressObj = obj["address"] as? JsonObject

                val poiAddressKeys = listOf(
                    "shop", "mall", "department_store", "tourism", "amenity",
                    "leisure", "hotel", "attraction", "railway", "station",
                    "aeroway", "building", "park",
                )
                val candidates = buildList {
                    add(namedetails?.get("name:ko")?.jsonPrimitive?.content)
                    add(obj["name"]?.jsonPrimitive?.content)
                    add(namedetails?.get("name")?.jsonPrimitive?.content)
                    add(namedetails?.get("name:en")?.jsonPrimitive?.content)
                    poiAddressKeys.forEach { key ->
                        add(addressObj?.get(key)?.jsonPrimitive?.content)
                    }
                }
                val poiName = candidates
                    .mapNotNull { it?.trim() }
                    .firstOrNull { !isMeaninglessPlaceName(it, displayName) }
                    .orEmpty()

                val clazz = obj["class"]?.jsonPrimitive?.content.orEmpty().lowercase()
                val type = obj["type"]?.jsonPrimitive?.content.orEmpty().lowercase()
                val category = if (clazz.isBlank() && type.isBlank()) null else mapOsmCategory(clazz, type)

                ReversePlaceInfo(
                    name = poiName,
                    address = displayName,
                    category = category,
                )
            }
        }.getOrNull()
    }

    private fun searchTourApi(keyword: String, rawApiKey: String): List<PlaceSearchResult> {
        return runCatching {
            val decodedKey = runCatching { URLDecoder.decode(rawApiKey.trim(), "UTF-8") }
                .getOrDefault(rawApiKey.trim())

            val url = "https://apis.data.go.kr/B551011/KorService2/searchKeyword2".toHttpUrl().newBuilder()
                .addQueryParameter("serviceKey", decodedKey)
                .addQueryParameter("MobileOS", "AND")
                .addQueryParameter("MobileApp", "PlanLog")
                .addQueryParameter("_type", "json")
                .addQueryParameter("numOfRows", "10")
                .addQueryParameter("pageNo", "1")
                .addQueryParameter("keyword", keyword)
                .build()

            val req = Request.Builder().url(url).build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val body = resp.body?.string().orEmpty().trim()
                if (!body.startsWith("{")) return@use emptyList()
                val root = json.parseToJsonElement(body).jsonObject
                val itemsNode = root["response"]?.jsonObject
                    ?.get("body")?.jsonObject
                    ?.get("items")?.jsonObject
                    ?.get("item") ?: return@use emptyList()

                val items = when (itemsNode) {
                    is JsonArray -> itemsNode.mapNotNull { it as? JsonObject }
                    is JsonObject -> listOf(itemsNode)
                    else -> emptyList()
                }

                items.mapNotNull { obj ->
                    val title = obj["title"]?.jsonPrimitive?.content?.trim().orEmpty()
                    if (title.isBlank()) return@mapNotNull null
                    val addr1 = obj["addr1"]?.jsonPrimitive?.content?.trim().orEmpty()
                    val addr2 = obj["addr2"]?.jsonPrimitive?.content?.trim().orEmpty()
                    val fullAddr = listOf(addr1, addr2).filter { it.isNotBlank() }.joinToString(" ")
                    val lat = obj["mapy"]?.jsonPrimitive?.content?.toDoubleOrNull()
                    val lng = obj["mapx"]?.jsonPrimitive?.content?.toDoubleOrNull()
                    val ctype = obj["contenttypeid"]?.jsonPrimitive?.content.orEmpty()
                    val rawImg = obj["firstimage"]?.jsonPrimitive?.content?.trim().orEmpty()
                    val imageUrl = if (rawImg.startsWith("http://")) {
                        "https://" + rawImg.removePrefix("http://")
                    } else {
                        rawImg
                    }
                    PlaceSearchResult(
                        name = title,
                        address = fullAddr,
                        latitude = lat,
                        longitude = lng,
                        category = mapTourContentType(ctype),
                        imageUrl = imageUrl,
                        source = "한국관광공사",
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun searchNominatim(keyword: String): List<PlaceSearchResult> {
        return runCatching {
            val url = "https://nominatim.openstreetmap.org/search".toHttpUrl().newBuilder()
                .addQueryParameter("format", "jsonv2")
                .addQueryParameter("q", keyword)
                .addQueryParameter("limit", "8")
                .addQueryParameter("addressdetails", "1")
                .addQueryParameter("accept-language", "ko,en")
                .build()

            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "PlanLogAndroid/1.0 (https://github.com/kkubunge/PlanLog)")
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val arr = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonArray
                arr.mapNotNull { el ->
                    val obj = el as? JsonObject ?: return@mapNotNull null
                    val displayName = obj["display_name"]?.jsonPrimitive?.content?.trim().orEmpty()
                    val rawName = obj["name"]?.jsonPrimitive?.content?.trim().orEmpty()
                        .ifBlank { displayName.substringBefore(",").trim() }
                    val name = if (isMeaninglessPlaceName(rawName, displayName)) keyword else rawName
                    if (name.isBlank()) return@mapNotNull null
                    val lat = obj["lat"]?.jsonPrimitive?.content?.toDoubleOrNull()
                    val lng = obj["lon"]?.jsonPrimitive?.content?.toDoubleOrNull()
                    val type = obj["type"]?.jsonPrimitive?.content.orEmpty().lowercase()
                    val clazz = obj["class"]?.jsonPrimitive?.content.orEmpty().lowercase()
                    PlaceSearchResult(
                        name = name,
                        address = displayName,
                        latitude = lat,
                        longitude = lng,
                        category = mapOsmCategory(clazz, type),
                        source = "OSM",
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun searchAndroidGeocoder(keyword: String): List<PlaceSearchResult> {
        return runCatching {
            @Suppress("DEPRECATION")
            val list = Geocoder(appContext, Locale.KOREA).getFromLocationName(keyword, 5).orEmpty()
            list.take(5).mapIndexedNotNull { idx, addr ->
                val line = addr.getAddressLine(0).orEmpty()
                val rawFeature = addr.featureName
                val featureInvalid = rawFeature.isNullOrBlank() ||
                    rawFeature == addr.subThoroughfare ||
                    rawFeature == addr.postalCode ||
                    isMeaninglessPlaceName(rawFeature, line)

                // 번지수만 나온 경우 상위 결과는 역지오코딩으로 실제 POI 이름(예: 이온몰 후지노미야)을 보강
                val reverseInfo = if (featureInvalid && idx < 2) {
                    fetchNominatimReversePlace(addr.latitude, addr.longitude)
                } else {
                    null
                }

                val title = resolveGeocoderPlaceName(
                    featureName = rawFeature,
                    addressLine = line,
                    keyword = keyword,
                    reversePoiName = reverseInfo?.name,
                    subThoroughfare = addr.subThoroughfare,
                    postalCode = addr.postalCode,
                )
                PlaceSearchResult(
                    name = title,
                    address = line.ifBlank { reverseInfo?.address.orEmpty() },
                    latitude = addr.latitude,
                    longitude = addr.longitude,
                    category = reverseInfo?.category ?: SpotCategory.SIGHTSEEING,
                    source = "기기검색",
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun mapTourContentType(contentTypeId: String): SpotCategory = when (contentTypeId.trim()) {
        "12", "14", "15" -> SpotCategory.SIGHTSEEING
        "28" -> SpotCategory.ACTIVITY
        "32" -> SpotCategory.HOTEL
        "38" -> SpotCategory.SHOPPING
        "39" -> SpotCategory.FOOD
        else -> SpotCategory.SIGHTSEEING
    }

    private fun mapOsmCategory(clazz: String, type: String): SpotCategory = when {
        type in setOf("restaurant", "fast_food", "food_court") -> SpotCategory.FOOD
        type in setOf("cafe", "bakery", "coffee_shop") -> SpotCategory.CAFE
        type in setOf("hotel", "hostel", "guest_house", "resort", "motel") -> SpotCategory.HOTEL
        clazz == "shop" || type in setOf("mall", "department_store", "marketplace") -> SpotCategory.SHOPPING
        type in setOf("station", "airport", "bus_station", "ferry_terminal") -> SpotCategory.TRANSPORT
        clazz == "leisure" -> SpotCategory.ACTIVITY
        else -> SpotCategory.SIGHTSEEING
    }
}

private val MEANINGLESS_NUMERIC_REGEX = Regex("""^[\d\s\-~#.,/()]+$""")
private val MEANINGLESS_POSTAL_REGEX = Regex("""^(?:〒|우)?\s*\d[\d\-]*[A-Za-z]?$""")
private val MEANINGLESS_LOT_REGEX = Regex("""^\d+(?:-\d+)?\s*(?:번지|번길|호|층|동|가|丁目|番地|号)$""")
private val MEANINGLESS_COUNTRY_SET = setOf(
    "일본", "대한민국", "한국", "미국", "중국", "대만", "베트남", "태국",
    "japan", "south korea", "korea", "united states", "usa",
)

/**
 * 지오코더가 반환한 문자열이 번지수, 우편번호, 국가명 등 장소 이름으로 쓰기 부적합한 값인지 판별한다.
 */
internal fun isMeaninglessPlaceName(candidate: String?, addressLine: String = ""): Boolean {
    val trimmed = candidate?.trim().orEmpty()
    if (trimmed.isEmpty()) return true
    if (addressLine.isNotBlank() && trimmed.equals(addressLine.trim(), ignoreCase = true)) return true
    if (MEANINGLESS_NUMERIC_REGEX.matches(trimmed)) return true
    if (MEANINGLESS_POSTAL_REGEX.matches(trimmed)) return true
    if (MEANINGLESS_LOT_REGEX.matches(trimmed)) return true
    if (trimmed.lowercase(Locale.ROOT) in MEANINGLESS_COUNTRY_SET) return true
    return false
}

/**
 * 기기 지오코더 결과에서 실제 POI 이름, 유효한 featureName, 사용자 검색어 순으로 최적의 장소 이름을 결정한다.
 */
internal fun resolveGeocoderPlaceName(
    featureName: String?,
    addressLine: String,
    keyword: String,
    reversePoiName: String? = null,
    subThoroughfare: String? = null,
    postalCode: String? = null,
): String {
    val poi = reversePoiName?.trim().orEmpty()
    if (!isMeaninglessPlaceName(poi, addressLine)) return poi

    val feature = featureName?.trim().orEmpty()
    val matchesLotOrPostal = (!subThoroughfare.isNullOrBlank() && feature == subThoroughfare.trim()) ||
        (!postalCode.isNullOrBlank() && feature == postalCode.trim())
    if (!matchesLotOrPostal && !isMeaninglessPlaceName(feature, addressLine)) return feature

    val cleanKeyword = keyword.trim()
    if (cleanKeyword.isNotEmpty()) return cleanKeyword

    return addressLine.substringBefore(",").trim().ifBlank { addressLine.trim() }
}

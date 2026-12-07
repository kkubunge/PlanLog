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

    suspend fun reverseGeocode(latitude: Double, longitude: Double): String = withContext(Dispatchers.IO) {
        val geocoderResult = runCatching {
            @Suppress("DEPRECATION")
            val list = Geocoder(appContext, Locale.KOREA).getFromLocation(latitude, longitude, 1)
            val addr = list?.firstOrNull()
            addr?.getAddressLine(0)?.takeIf { it.isNotBlank() }
        }.getOrNull()
        if (!geocoderResult.isNullOrBlank()) return@withContext geocoderResult

        runCatching {
            val url = "https://nominatim.openstreetmap.org/reverse".toHttpUrl().newBuilder()
                .addQueryParameter("format", "jsonv2")
                .addQueryParameter("lat", latitude.toString())
                .addQueryParameter("lon", longitude.toString())
                .addQueryParameter("accept-language", "ko,en")
                .build()
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "PlanLogAndroid/1.0 (https://github.com/kkubunge/PlanLog)")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use ""
                val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                obj["display_name"]?.jsonPrimitive?.content.orEmpty()
            }
        }.getOrDefault("")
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
                    val name = obj["name"]?.jsonPrimitive?.content?.trim().orEmpty()
                        .ifBlank { displayName.substringBefore(",").trim() }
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
            list.mapNotNull { addr ->
                val line = addr.getAddressLine(0).orEmpty()
                val title = addr.featureName?.takeIf { it.isNotBlank() && it != line } ?: keyword
                PlaceSearchResult(
                    name = title,
                    address = line,
                    latitude = addr.latitude,
                    longitude = addr.longitude,
                    category = SpotCategory.SIGHTSEEING,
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

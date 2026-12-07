package com.kkubunge.planlog.network

import com.kkubunge.planlog.BuildConfig
import com.kkubunge.planlog.model.ChecklistItem
import com.kkubunge.planlog.model.SpotCategory
import com.kkubunge.planlog.model.TravelSpot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class GeneratedTripPlanResult(
    val title: String,
    val summary: String,
    val spots: List<TravelSpot>,
    val checklist: List<ChecklistItem>,
)

class AiTripPlannerClient {

    private val json = Json { ignoreUnknownKeys = true }

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(75, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    suspend fun generateTripPlan(
        destination: String,
        dayCount: Int,
        travelerCount: Int,
        themes: List<String>,
        extraRequest: String,
        customApiKey: String = "",
    ): Result<GeneratedTripPlanResult> = withContext(Dispatchers.IO) {
        runCatching {
            val apiKey = customApiKey.trim().ifBlank { BuildConfig.DEFAULT_GEMINI_API_KEY }.trim()
            require(apiKey.isNotEmpty()) { "Gemini API 키가 설정되지 않았습니다. 설정에서 API 키를 입력해 주세요." }

            val themeText = themes.ifEmpty { listOf("인기 명소", "맛집 투어") }.joinToString(", ")
            val prompt = """
                너는 한국 여행 플래너 앱 '위시빈' 스타일의 여행 동선 전문가야.
                아래 조건에 맞는 현실적이고 이동 동선이 매끄러운 ${dayCount}일 여행 일정을 JSON으로만 만들어줘.

                조건:
                - 목적지: $destination
                - 일정: ${dayCount}일 (${travelerCount}명)
                - 선호 테마: $themeText
                - 추가 요청: ${extraRequest.ifBlank { "없음" }}

                규칙:
                1. 각 일차(1..$dayCount)마다 3~5개의 장소를 시간순으로 배치해.
                2. 각 장소에는 실제 위도(latitude)와 경도(longitude)를 최대한 정확하게 숫자로 넣어줘.
                3. category는 반드시 다음 중 하나만 사용해: SIGHTSEEING, FOOD, CAFE, HOTEL, SHOPPING, TRANSPORT, ACTIVITY, ETC
                4. startTime은 "HH:mm" 형식, durationMinutes는 정수(분), estimatedCostWon은 ${travelerCount}명 기준 예상 경비 정수(원)로 적어.
                5. 마크다운 코드블록 없이 순수 JSON 객체 하나만 출력해:
                {
                  "title": "여행 제목",
                  "summary": "한줄 요약",
                  "spots": [
                    {
                      "dayNumber": 1,
                      "title": "장소명",
                      "category": "SIGHTSEEING",
                      "startTime": "10:00",
                      "durationMinutes": 90,
                      "address": "도로명 또는 지역 주소",
                      "latitude": 33.5162,
                      "longitude": 126.5120,
                      "estimatedCostWon": 20000,
                      "memo": "방문 팁"
                    }
                  ],
                  "checklist": ["준비물1", "준비물2"]
                }
            """.trimIndent()

            val requestBody = buildJsonObject {
                put("contents", buildJsonArray {
                    add(buildJsonObject {
                        put("role", "user")
                        put("parts", buildJsonArray {
                            add(buildJsonObject { put("text", prompt) })
                        })
                    })
                })
                put("generationConfig", buildJsonObject {
                    put("temperature", 0.35)
                    put("responseMimeType", "application/json")
                })
            }.toString()

            val rawText = callGemini(requestBody, apiKey)
                ?: error("AI 응답을 받지 못했습니다. 잠시 후 다시 시도해 주세요.")

            AiPlanParser.parse(rawText, destination, dayCount)
                ?: error("AI가 생성한 일정 형식을 해석하지 못했습니다.")
        }
    }

    private fun callGemini(bodyJson: String, rawApiKey: String): String? {
        val endpoints = selectEndpointsForApiKey(resolveGeminiEndpoints(rawApiKey), rawApiKey)
        val mediaType = "application/json; charset=utf-8".toMediaType()

        for (endpoint in endpoints) {
            val req = Request.Builder()
                .url(endpoint)
                .header("x-goog-api-key", rawApiKey)
                .post(bodyJson.toRequestBody(mediaType))
                .build()

            val text = runCatching {
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    extractText(resp.body?.string().orEmpty())
                }
            }.getOrNull()

            if (!text.isNullOrBlank()) return text
        }
        return null
    }

    private fun extractText(rawResponse: String): String? {
        return runCatching {
            val root = json.parseToJsonElement(rawResponse).jsonObject
            val candidates = root["candidates"] as? JsonArray ?: return null
            val first = candidates.firstOrNull() as? JsonObject ?: return null
            val content = first["content"] as? JsonObject ?: return null
            val parts = content["parts"] as? JsonArray ?: return null
            parts.mapNotNull { (it as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull }
                .joinToString("\n")
                .takeIf { it.isNotBlank() }
        }.getOrNull()
    }
}

internal fun resolveGeminiEndpoints(apiKey: String): List<String> {
    val cleanKey = apiKey.trim()
    if (cleanKey.isEmpty()) return emptyList()
    val encodedKey = URLEncoder.encode(cleanKey, "UTF-8")
    return listOf(
        "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent?key=$encodedKey",
        "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=$encodedKey",
        "https://aiplatform.googleapis.com/v1/publishers/google/models/gemini-3.5-flash-lite:generateContent?key=$encodedKey",
    )
}

internal fun selectEndpointsForApiKey(endpoints: List<String>, rawApiKey: String): List<String> {
    val cleanKey = rawApiKey.trim()
    if (endpoints.isEmpty() || cleanKey.isEmpty()) return endpoints
    return if (cleanKey.startsWith("AIza")) {
        endpoints.filter { it.contains("generativelanguage.googleapis.com") }.ifEmpty { endpoints }
    } else {
        endpoints
    }
}

object AiPlanParser {

    private val json = Json { ignoreUnknownKeys = true }

    fun parse(rawText: String, fallbackDestination: String, maxDays: Int): GeneratedTripPlanResult? {
        val clean = rawText.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val start = clean.indexOf('{')
        val end = clean.lastIndexOf('}')
        if (start < 0 || end <= start) return null

        return runCatching {
            val obj = json.parseToJsonElement(clean.substring(start, end + 1)).jsonObject
            val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                .ifBlank { "$fallbackDestination ${maxDays}일 여행" }
            val summary = obj["summary"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()

            val spotsArr = obj["spots"]?.jsonArray.orEmpty()
            val dayOrderCounter = mutableMapOf<Int, Int>()
            val spots = spotsArr.mapNotNull { el ->
                val item = el as? JsonObject ?: return@mapNotNull null
                val spotTitle = item["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (spotTitle.isBlank()) return@mapNotNull null
                val day = (item["dayNumber"]?.jsonPrimitive?.intOrNull ?: 1).coerceIn(1, maxDays.coerceAtLeast(1))
                val order = dayOrderCounter.getOrDefault(day, 0)
                dayOrderCounter[day] = order + 1

                val catName = item["category"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().uppercase()
                val category = SpotCategory.entries.firstOrNull { it.name == catName } ?: SpotCategory.SIGHTSEEING

                TravelSpot(
                    dayNumber = day,
                    orderIndex = order,
                    title = spotTitle,
                    category = category,
                    startTime = item["startTime"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "10:00" },
                    durationMinutes = (item["durationMinutes"]?.jsonPrimitive?.intOrNull ?: 60).coerceIn(15, 600),
                    address = item["address"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty(),
                    latitude = item["latitude"]?.jsonPrimitive?.doubleOrNull,
                    longitude = item["longitude"]?.jsonPrimitive?.doubleOrNull,
                    estimatedCostWon = (item["estimatedCostWon"]?.jsonPrimitive?.longOrNull ?: 0L).coerceAtLeast(0L),
                    memo = item["memo"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty(),
                )
            }

            if (spots.isEmpty()) return@runCatching null

            val checklist = obj["checklist"]?.jsonArray.orEmpty().mapNotNull { el ->
                val text = el.jsonPrimitive.contentOrNull?.trim().orEmpty()
                if (text.isBlank()) null else ChecklistItem(title = text, category = "AI 추천")
            }

            GeneratedTripPlanResult(
                title = title,
                summary = summary,
                spots = spots,
                checklist = checklist,
            )
        }.getOrNull()
    }
}

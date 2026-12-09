package com.kkubunge.planlog.network

import com.kkubunge.planlog.BuildConfig
import com.kkubunge.planlog.model.ChecklistItem
import com.kkubunge.planlog.model.SpotCategory
import com.kkubunge.planlog.model.TravelSpot
import com.kkubunge.planlog.model.TripPlan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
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
import java.util.UUID
import java.util.concurrent.TimeUnit

data class GeneratedTripPlanResult(
    val title: String,
    val summary: String,
    val spots: List<TravelSpot>,
    val checklist: List<ChecklistItem>,
)

data class AiTripRevisionProposal(
    val changeSummary: String,
    val updatedTitle: String? = null,
    val updatedNotes: String? = null,
    val updatedDayCount: Int? = null,
    val spots: List<TravelSpot>? = null,
    val checklist: List<ChecklistItem>? = null,
)

data class AiAssistResponse(
    val reply: String,
    val proposal: AiTripRevisionProposal? = null,
)

data class AiChatTurn(
    val id: String = UUID.randomUUID().toString(),
    val isUser: Boolean,
    val message: String,
    val proposal: AiTripRevisionProposal? = null,
    val isApplied: Boolean = false,
    val timestampMs: Long = System.currentTimeMillis(),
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

    suspend fun assistRefineTrip(
        currentTrip: TripPlan,
        selectedDay: Int,
        history: List<AiChatTurn>,
        userPrompt: String,
        customApiKey: String = "",
    ): Result<AiAssistResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val apiKey = customApiKey.trim().ifBlank { BuildConfig.DEFAULT_GEMINI_API_KEY }.trim()
            require(apiKey.isNotEmpty()) { "Gemini API 키가 설정되지 않았습니다. 설정에서 API 키를 입력해 주세요." }

            val cleanPrompt = userPrompt.trim()
            require(cleanPrompt.isNotEmpty()) { "요청 내용을 입력해 주세요." }

            val tripContext = buildString {
                appendLine("- 제목: ${currentTrip.title}")
                appendLine("- 목적지: ${currentTrip.destination}")
                appendLine("- 시작일: ${currentTrip.startDate} / 총 ${currentTrip.dayCount}일 / ${currentTrip.travelerCount}명")
                appendLine("- 예산: ${currentTrip.budgetWon}원")
                if (currentTrip.notes.isNotBlank()) appendLine("- 메모: ${currentTrip.notes}")
                appendLine("- 현재 보고 있는 탭: ${if (selectedDay == 0) "전체 일정" else "Day $selectedDay"}")
                appendLine("- 현재 장소 목록:")
                for (day in 1..currentTrip.dayCount.coerceAtLeast(1)) {
                    val daySpots = currentTrip.spotsForDay(day)
                    if (daySpots.isEmpty()) {
                        appendLine("  * Day $day: (비어 있음)")
                    } else {
                        daySpots.forEachIndexed { idx, s ->
                            appendLine(
                                "  * Day $day #${idx + 1} [id=${s.id}] ${s.startTime} ${s.title} (${s.category.name}, 주소=${s.address}, 좌표=${s.latitude},${s.longitude}, 경비=${s.estimatedCostWon}, 이동=${s.nextTravelMode}, 메모=${s.memo})",
                            )
                        }
                    }
                }
                if (currentTrip.checklist.isNotEmpty()) {
                    appendLine("- 준비물: ${currentTrip.checklist.joinToString(", ") { it.title }}")
                }
            }

            val historyBlock = history.takeLast(8).joinToString("\n") { turn ->
                val role = if (turn.isUser) "사용자" else "AI"
                "$role: ${turn.message}"
            }

            val prompt = """
                너는 여행 플래너 앱 'PlanLog'의 친절하고 실용적인 AI 여행 코치야.
                사용자가 현재 여행 일정을 보면서 프롬프트로 수정을 요청하거나 여행 조언을 구하고 있어.

                [현재 여행 일정]
                $tripContext

                [최근 대화]
                ${historyBlock.ifBlank { "없음" }}

                [새 사용자 요청]
                $cleanPrompt

                규칙:
                1. 단순 질문·추천·팁 상담이면 shouldUpdatePlan을 false로, spots와 checklist는 null로 두고 reply에만 충실하게 한국어로 답변해.
                2. 일정 추가/수정/삭제/순서 재배치/맛집 교체/경비 절감/준비물 추가 등 계획 변경 요청이면 shouldUpdatePlan을 true로 두고, 변경 요약(changeSummary)과 함께 반영할 전체 spots 배열(기존 유지할 장소는 반드시 원래 id와 정보를 유지!) 또는 checklist를 JSON으로 반환해.
                3. category는 반드시 다음 중 하나만 사용: SIGHTSEEING, FOOD, CAFE, HOTEL, SHOPPING, TRANSPORT, ACTIVITY, ETC
                4. nextTravelMode는 "transit", "driving", "walking" 중 하나를 사용해.
                5. 반드시 마크다운 코드블록 없이 순수 JSON 객체 하나만 출력해:
                {
                  "reply": "사용자에게 보여줄 친절한 답변",
                  "shouldUpdatePlan": true,
                  "changeSummary": "변경 요약 한 줄",
                  "updatedTitle": null,
                  "updatedNotes": null,
                  "updatedDayCount": null,
                  "spots": [
                    {
                      "id": "기존 id 또는 새 id",
                      "dayNumber": 1,
                      "title": "장소명",
                      "category": "FOOD",
                      "startTime": "12:00",
                      "address": "주소",
                      "latitude": 33.5162,
                      "longitude": 126.5120,
                      "estimatedCostWon": 30000,
                      "nextTravelMode": "transit",
                      "memo": "팁"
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

            AiPlanParser.parseRevision(rawText, currentTrip)
                ?: AiAssistResponse(reply = rawText.trim(), proposal = null)
        }
    }

    private fun callGemini(bodyJson: String, rawApiKey: String): String? {
        val endpoints = selectEndpointsForApiKey(resolveGeminiEndpoints(rawApiKey), rawApiKey)
        val mediaType = "application/json; charset=utf-8".toMediaType()
        var lastErrorMsg: String? = null

        for (endpoint in endpoints) {
            val req = Request.Builder()
                .url(endpoint)
                .header("x-goog-api-key", rawApiKey)
                .post(bodyJson.toRequestBody(mediaType))
                .build()

            val attempt = runCatching {
                httpClient.newCall(req).execute().use { resp ->
                    val respBody = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        val apiErr = runCatching {
                            json.parseToJsonElement(respBody).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                        }.getOrNull()
                        lastErrorMsg = when (resp.code) {
                            400 -> "AI 요청 형식 오류 (HTTP 400${apiErr?.let { ": $it" }.orEmpty()})"
                            401, 403 -> "Gemini API 키 인증에 실패했습니다. 설정에서 API 키를 확인해 주세요. (HTTP ${resp.code})"
                            429 -> "Gemini API 요청 한도를 초과했습니다. 잠시 후 다시 시도해 주세요. (HTTP 429)"
                            else -> "AI 서버 오류 (HTTP ${resp.code}${apiErr?.let { ": $it" }.orEmpty()})"
                        }
                        return@use null
                    }
                    extractText(respBody)
                }
            }.onFailure { err ->
                lastErrorMsg = "네트워크 오류: ${err.message ?: "연결할 수 없습니다."}"
            }.getOrNull()

            if (!attempt.isNullOrBlank()) return attempt
        }
        if (!lastErrorMsg.isNullOrBlank()) {
            throw IllegalStateException(lastErrorMsg)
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
        "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=$encodedKey",
        "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash-lite:generateContent?key=$encodedKey",
        "https://aiplatform.googleapis.com/v1/publishers/google/models/gemini-2.5-flash:generateContent?key=$encodedKey",
        "https://aiplatform.googleapis.com/v1/publishers/google/models/gemini-2.5-flash-lite:generateContent?key=$encodedKey",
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

    fun parseRevision(rawText: String, currentTrip: TripPlan): AiAssistResponse? {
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
            val reply = obj["reply"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                .ifBlank { obj["changeSummary"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty() }
                .ifBlank { "일정 검토를 완료했습니다." }
            val shouldUpdate = obj["shouldUpdatePlan"]?.jsonPrimitive?.booleanOrNull ?: false

            if (!shouldUpdate) {
                return@runCatching AiAssistResponse(reply = reply, proposal = null)
            }

            val updatedTitle = obj["updatedTitle"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
            val updatedNotes = obj["updatedNotes"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
            val updatedDayCount = obj["updatedDayCount"]?.jsonPrimitive?.intOrNull?.coerceIn(1, 30)
            val maxDays = updatedDayCount ?: currentTrip.dayCount.coerceAtLeast(1)

            val existingById = currentTrip.spots.associateBy { it.id }
            val existingByTitle = currentTrip.spots.associateBy { it.title.trim().lowercase() }

            val spotsEl = obj["spots"]
            val parsedSpots = if (spotsEl is JsonArray) {
                val dayOrderCounter = mutableMapOf<Int, Int>()
                spotsEl.mapNotNull { el ->
                    val item = el as? JsonObject ?: return@mapNotNull null
                    val spotTitle = item["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    if (spotTitle.isBlank()) return@mapNotNull null
                    val rawId = item["id"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    val matched = existingById[rawId] ?: existingByTitle[spotTitle.lowercase()]
                    val day = (item["dayNumber"]?.jsonPrimitive?.intOrNull ?: matched?.dayNumber ?: 1).coerceIn(1, maxDays)
                    val order = dayOrderCounter.getOrDefault(day, 0)
                    dayOrderCounter[day] = order + 1

                    val catName = item["category"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().uppercase()
                    val category = SpotCategory.entries.firstOrNull { it.name == catName }
                        ?: matched?.category
                        ?: SpotCategory.SIGHTSEEING
                    val rawMode = item["nextTravelMode"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().lowercase()
                    val nextMode = rawMode.takeIf { it in setOf("transit", "driving", "walking") }
                        ?: matched?.nextTravelMode
                        ?: "transit"

                    TravelSpot(
                        id = matched?.id ?: rawId.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
                        dayNumber = day,
                        orderIndex = order,
                        title = spotTitle,
                        category = category,
                        startTime = item["startTime"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                            .ifBlank { matched?.startTime ?: "10:00" },
                        durationMinutes = matched?.durationMinutes ?: 60,
                        address = item["address"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                            .ifBlank { matched?.address.orEmpty() },
                        latitude = item["latitude"]?.jsonPrimitive?.doubleOrNull ?: matched?.latitude,
                        longitude = item["longitude"]?.jsonPrimitive?.doubleOrNull ?: matched?.longitude,
                        estimatedCostWon = (item["estimatedCostWon"]?.jsonPrimitive?.longOrNull
                            ?: matched?.estimatedCostWon
                            ?: 0L).coerceAtLeast(0L),
                        memo = item["memo"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                            .ifBlank { matched?.memo.orEmpty() },
                        imageUrl = matched?.imageUrl.orEmpty(),
                        googleMapsUrl = matched?.googleMapsUrl.orEmpty(),
                        isCompleted = matched?.isCompleted ?: false,
                        nextTravelMode = nextMode,
                        memoImages = matched?.memoImages.orEmpty(),
                    )
                }.takeIf { it.isNotEmpty() }
            } else {
                null
            }

            val checklistEl = obj["checklist"]
            val parsedChecklist = if (checklistEl is JsonArray) {
                val existingCheck = currentTrip.checklist.associateBy { it.title.trim().lowercase() }
                checklistEl.mapNotNull { el ->
                    val text = el.jsonPrimitive.contentOrNull?.trim().orEmpty()
                    if (text.isBlank()) null
                    else existingCheck[text.lowercase()] ?: ChecklistItem(title = text, category = "AI 추천")
                }.takeIf { it.isNotEmpty() }
            } else {
                null
            }

            if (parsedSpots == null && parsedChecklist == null && updatedTitle == null && updatedNotes == null && updatedDayCount == null) {
                return@runCatching AiAssistResponse(reply = reply, proposal = null)
            }

            val summary = obj["changeSummary"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                .ifBlank { "AI 일정 수정 제안" }

            AiAssistResponse(
                reply = reply,
                proposal = AiTripRevisionProposal(
                    changeSummary = summary,
                    updatedTitle = updatedTitle,
                    updatedNotes = updatedNotes,
                    updatedDayCount = updatedDayCount,
                    spots = parsedSpots,
                    checklist = parsedChecklist,
                ),
            )
        }.getOrNull()
    }
}

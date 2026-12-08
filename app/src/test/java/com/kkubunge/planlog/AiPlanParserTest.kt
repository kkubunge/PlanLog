package com.kkubunge.planlog

import com.kkubunge.planlog.model.SpotCategory
import com.kkubunge.planlog.model.TravelSpot
import com.kkubunge.planlog.model.TripPlan
import com.kkubunge.planlog.network.AiPlanParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiPlanParserTest {

    @Test
    fun parseMarkdownFencedJsonPlan() {
        val raw = """
            ```json
            {
              "title": "강릉 1박 2일 바다 힐링",
              "summary": "커피와 해변을 즐기는 코스",
              "spots": [
                {
                  "dayNumber": 1,
                  "title": "안목해변 커피거리",
                  "category": "CAFE",
                  "startTime": "11:00",
                  "durationMinutes": 90,
                  "address": "강원특별자치도 강릉시 창해로14번길 20-1",
                  "latitude": 37.7726,
                  "longitude": 128.9473,
                  "estimatedCostWon": 18000,
                  "memo": "오션뷰 카페 추천"
                },
                {
                  "dayNumber": 2,
                  "title": "정동진 모래시계공원",
                  "category": "SIGHTSEEING",
                  "startTime": "09:30",
                  "durationMinutes": 60,
                  "address": "강원특별자치도 강릉시 강동면 정동진리",
                  "latitude": 37.6908,
                  "longitude": 129.0332,
                  "estimatedCostWon": 5000,
                  "memo": "아침 산책"
                }
              ],
              "checklist": ["선글라스", "편한 운동화"]
            }
            ```
        """.trimIndent()

        val parsed = AiPlanParser.parse(raw, "강릉", 2)
        assertNotNull(parsed)
        assertEquals("강릉 1박 2일 바다 힐링", parsed!!.title)
        assertEquals(2, parsed.spots.size)
        assertEquals(SpotCategory.CAFE, parsed.spots[0].category)
        assertEquals(2, parsed.spots[1].dayNumber)
        assertEquals(2, parsed.checklist.size)
    }

    @Test
    fun parseRevisionPreservesLocalMemoImagesAndFlags() {
        val currentTrip = TripPlan(
            id = "trip-1",
            title = "제주 여행",
            destination = "제주",
            startDate = "2026-05-01",
            dayCount = 2,
            spots = listOf(
                TravelSpot(
                    id = "s1",
                    dayNumber = 1,
                    title = "기존 카페",
                    category = SpotCategory.CAFE,
                    isCompleted = true,
                    nextTravelMode = "driving",
                    memoImages = listOf("data:image/jpeg;base64,KEEP_ME"),
                ),
            ),
        )

        val revisionJson = """
            {
              "reply": "기존 카페를 유지하고 맛집을 추가했습니다.",
              "shouldUpdatePlan": true,
              "changeSummary": "Day 1 맛집 1곳 추가",
              "spots": [
                {
                  "id": "s1",
                  "dayNumber": 1,
                  "title": "기존 카페",
                  "category": "CAFE",
                  "startTime": "10:00",
                  "estimatedCostWon": 15000
                },
                {
                  "id": "new-1",
                  "dayNumber": 1,
                  "title": "해산물 맛집",
                  "category": "FOOD",
                  "startTime": "12:30",
                  "estimatedCostWon": 40000,
                  "nextTravelMode": "walking"
                }
              ]
            }
        """.trimIndent()

        val result = AiPlanParser.parseRevision(revisionJson, currentTrip)
        assertNotNull(result)
        assertNotNull(result!!.proposal)
        val spots = result.proposal!!.spots!!
        assertEquals(2, spots.size)
        assertTrue(spots[0].isCompleted)
        assertEquals("driving", spots[0].nextTravelMode)
        assertEquals(listOf("data:image/jpeg;base64,KEEP_ME"), spots[0].memoImages)
        assertEquals("walking", spots[1].nextTravelMode)
    }

    @Test
    fun parseRevisionAdviceOnlyReturnsNullProposal() {
        val currentTrip = TripPlan(title = "부산", destination = "부산", startDate = "2026-05-01", dayCount = 2)
        val adviceJson = """
            {
              "reply": "광안리 근처에서는 회센터나 돼지국밥 거리를 추천합니다.",
              "shouldUpdatePlan": false
            }
        """.trimIndent()
        val result = AiPlanParser.parseRevision(adviceJson, currentTrip)
        assertNotNull(result)
        assertNull(result!!.proposal)
        assertTrue(result.reply.contains("광안리"))
    }
}

package com.kkubunge.planlog

import com.kkubunge.planlog.model.SpotCategory
import com.kkubunge.planlog.network.AiPlanParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
}

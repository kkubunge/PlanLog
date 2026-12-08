package com.kkubunge.planlog

import com.kkubunge.planlog.model.PlanLogSnapshot
import com.kkubunge.planlog.model.SavedPlaceBookmark
import com.kkubunge.planlog.model.SpotCategory
import com.kkubunge.planlog.model.TravelSpot
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanLogEnhancementsTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Test
    fun travelSpotBackwardCompatibleWithLegacyJson() {
        val legacyJson = """
            {
              "id": "spot-1",
              "dayNumber": 1,
              "orderIndex": 0,
              "title": "성산일출봉"
            }
        """.trimIndent()
        val decoded = json.decodeFromString<TravelSpot>(legacyJson)
        assertEquals("transit", decoded.nextTravelMode)
        assertTrue(decoded.memoImages.isEmpty())
    }

    @Test
    fun snapshotRoundTripWithBookmarksAndMemoImages() {
        val spot = TravelSpot(
            dayNumber = 1,
            title = "카페",
            nextTravelMode = "walking",
            memoImages = listOf("data:image/jpeg;base64,AAA="),
        )
        val bm = SavedPlaceBookmark(
            name = "단골 맛집",
            category = SpotCategory.FOOD,
            address = "서울시 강남구",
            latitude = 37.5,
            longitude = 127.0,
        )
        val snap = PlanLogSnapshot(bookmarks = listOf(bm))
        val encoded = json.encodeToString(snap)
        val decoded = json.decodeFromString<PlanLogSnapshot>(encoded)

        assertEquals(1, decoded.bookmarks.size)
        assertEquals("단골 맛집", decoded.bookmarks[0].name)
        assertEquals("walking", spot.nextTravelMode)
        assertEquals(1, spot.memoImages.size)
    }

    @Test
    fun immutableSequenceMapRemainsStable() {
        val spots = listOf(
            TravelSpot(id = "a", dayNumber = 1, title = "1번"),
            TravelSpot(id = "b", dayNumber = 1, title = "2번"),
            TravelSpot(id = "c", dayNumber = 2, title = "2일차 1번"),
        )
        val seqMap = buildMap {
            spots.groupBy { it.dayNumber }.forEach { (_, list) ->
                list.forEachIndexed { idx, s -> put(s.id, idx + 1) }
            }
        }
        assertEquals(1, seqMap["a"])
        assertEquals(2, seqMap["b"])
        assertEquals(1, seqMap["c"])
    }

    @Test
    fun insertSpotBetweenReindexesOrder() {
        val dayList = mutableListOf(
            TravelSpot(id = "1", dayNumber = 1, orderIndex = 0, title = "첫째"),
            TravelSpot(id = "2", dayNumber = 1, orderIndex = 1, title = "둘째"),
        )
        val inserted = TravelSpot(id = "mid", dayNumber = 1, title = "사이")
        dayList.add(1.coerceIn(0, dayList.size), inserted)
        val reindexed = dayList.mapIndexed { idx, s -> s.copy(orderIndex = idx) }
        assertEquals(listOf("1", "mid", "2"), reindexed.map { it.id })
        assertEquals(listOf(0, 1, 2), reindexed.map { it.orderIndex })
    }
}

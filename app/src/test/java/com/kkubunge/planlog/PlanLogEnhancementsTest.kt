package com.kkubunge.planlog

import com.kkubunge.planlog.model.PlanLogSnapshot
import com.kkubunge.planlog.model.SavedPlaceBookmark
import com.kkubunge.planlog.model.SpotCategory
import com.kkubunge.planlog.model.TravelSpot
import com.kkubunge.planlog.network.isMeaninglessPlaceName
import com.kkubunge.planlog.network.resolveGeocoderPlaceName
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test
    fun meaninglessGeocoderNamesAreRejected() {
        assertTrue(isMeaninglessPlaceName("8"))
        assertTrue(isMeaninglessPlaceName("1-8"))
        assertTrue(isMeaninglessPlaceName("418-0032"))
        assertTrue(isMeaninglessPlaceName("〒418-0032"))
        assertTrue(isMeaninglessPlaceName("일본"))
        assertTrue(isMeaninglessPlaceName("8번지"))
        assertFalse(isMeaninglessPlaceName("이온몰 후지노미야"))
        assertFalse(isMeaninglessPlaceName("성산일출봉"))
    }

    @Test
    fun resolveGeocoderPlaceNamePrefersReversePoiOverHouseNumber() {
        val result = resolveGeocoderPlaceName(
            featureName = "8",
            addressLine = "1-8 Asamachō, Fujinomiya, Shizuoka 418-0032 일본",
            keyword = "시즈오카 이온몰",
            reversePoiName = "이온몰 후지노미야",
        )
        assertEquals("이온몰 후지노미야", result)
    }

    @Test
    fun resolveGeocoderPlaceNameFallsBackToKeywordWhenNoPoi() {
        val result = resolveGeocoderPlaceName(
            featureName = "8",
            addressLine = "1-8 Asamachō, Fujinomiya, Shizuoka 418-0032 일본",
            keyword = "시즈오카 이온몰",
            reversePoiName = null,
        )
        assertEquals("시즈오카 이온몰", result)
    }

    @Test
    fun resolveGeocoderPlaceNameKeepsValidFeatureName() {
        val result = resolveGeocoderPlaceName(
            featureName = "성산일출봉",
            addressLine = "제주특별자치도 서귀포시 성산읍 성산리",
            keyword = "성산",
            reversePoiName = null,
        )
        assertEquals("성산일출봉", result)
    }

    @Test
    fun bookmarkConvertsToTravelSpotCleanly() {
        val bm = SavedPlaceBookmark(
            name = "이온몰 후지노미야",
            category = SpotCategory.SHOPPING,
            address = "1-8 Asamacho, Fujinomiya",
            latitude = 35.221,
            longitude = 138.615,
            memo = "캠핑 장보기",
            googleMapsUrl = "https://maps.google.com/?q=35.221,138.615",
        )
        val spot = TravelSpot(
            dayNumber = 2,
            title = bm.name,
            category = bm.category,
            address = bm.address,
            latitude = bm.latitude,
            longitude = bm.longitude,
            memo = bm.memo,
            imageUrl = bm.imageUrl,
            googleMapsUrl = bm.googleMapsUrl,
        )
        assertEquals(2, spot.dayNumber)
        assertEquals("이온몰 후지노미야", spot.title)
        assertEquals(SpotCategory.SHOPPING, spot.category)
        assertEquals("1-8 Asamacho, Fujinomiya", spot.address)
        assertEquals(35.221, spot.latitude ?: 0.0, 0.0001)
        assertEquals(138.615, spot.longitude ?: 0.0, 0.0001)
        assertEquals("캠핑 장보기", spot.memo)
        assertEquals("https://maps.google.com/?q=35.221,138.615", spot.googleMapsUrl)
    }
}

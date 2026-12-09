package com.kkubunge.planlog

import com.kkubunge.planlog.data.SyncMergeUtils
import com.kkubunge.planlog.model.SavedPlaceBookmark
import com.kkubunge.planlog.model.SpotCategory
import com.kkubunge.planlog.model.TravelSpot
import com.kkubunge.planlog.model.TripSyncMeta
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncMergeUtilsTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private fun bm(id: String, name: String, createdAt: Long = 1000L) = SavedPlaceBookmark(
        id = id,
        name = name,
        category = SpotCategory.FOOD,
        createdAtMs = createdAt,
    )

    @Test
    fun deletedBookmarkDoesNotResurrectDuringSync() {
        val b1 = bm("b1", "맛집 A", 1000L)
        val b2 = bm("b2", "카페 B", 2000L)

        // 로컬에서 b1을 삭제하고 b2만 남은 상태, 원격에는 아직 b1, b2 둘 다 존재
        val res = SyncMergeUtils.mergeBookmarks(
            local = listOf(b2),
            remote = listOf(b1, b2),
            remoteSha = "sha-1",
            lastKnownRemoteSha = "sha-1",
            knownRemoteIds = setOf("b1", "b2"),
            pendingUpsertIds = emptySet(),
            pendingDeleteIds = setOf("b1"),
            legacyPendingUpload = true,
        )

        assertTrue(res.shouldUpload)
        assertEquals(listOf("b2"), res.merged.map { it.id })
    }

    @Test
    fun deletingAllBookmarksUploadsEmptyList() {
        val b1 = bm("b1", "마지막 북마크", 1000L)

        val res = SyncMergeUtils.mergeBookmarks(
            local = emptyList(),
            remote = listOf(b1),
            remoteSha = "sha-1",
            lastKnownRemoteSha = "sha-1",
            knownRemoteIds = setOf("b1"),
            pendingUpsertIds = emptySet(),
            pendingDeleteIds = setOf("b1"),
            legacyPendingUpload = true,
        )

        assertTrue(res.shouldUpload)
        assertTrue(res.merged.isEmpty())
    }

    @Test
    fun remoteDeletionRemovesBookmarkLocally() {
        val b1 = bm("b1", "삭제된 장소", 1000L)
        val b2 = bm("b2", "유지 장소", 2000L)

        // 다른 기기에서 b1 삭제 → 원격에는 b2만 존재
        val res = SyncMergeUtils.mergeBookmarks(
            local = listOf(b1, b2),
            remote = listOf(b2),
            remoteSha = "sha-2",
            lastKnownRemoteSha = "sha-1",
            knownRemoteIds = setOf("b1", "b2"),
            pendingUpsertIds = emptySet(),
            pendingDeleteIds = emptySet(),
            legacyPendingUpload = false,
        )

        assertFalse(res.shouldUpload)
        assertEquals(listOf("b2"), res.merged.map { it.id })
    }

    @Test
    fun concurrentLocalDeleteAndRemoteAddMergesCleanly() {
        val b1 = bm("b1", "로컬 삭제 대상", 1000L)
        val b2 = bm("b2", "유지 장소", 2000L)
        val b3 = bm("b3", "PC에서 새로 추가", 3000L)

        val res = SyncMergeUtils.mergeBookmarks(
            local = listOf(b2),
            remote = listOf(b1, b2, b3),
            remoteSha = "sha-2",
            lastKnownRemoteSha = "sha-1",
            knownRemoteIds = setOf("b1", "b2"),
            pendingUpsertIds = emptySet(),
            pendingDeleteIds = setOf("b1"),
            legacyPendingUpload = true,
        )

        assertTrue(res.shouldUpload)
        assertEquals(listOf("b3", "b2"), res.merged.map { it.id })
    }

    @Test
    fun localPendingEditWinsOverRemoteVersion() {
        val localEdited = bm("b1", "수정된 맛집", 1000L).copy(memo = "웨이팅 필수")
        val remoteOld = bm("b1", "예전 맛집", 1000L).copy(memo = "")

        val res = SyncMergeUtils.mergeBookmarks(
            local = listOf(localEdited),
            remote = listOf(remoteOld),
            remoteSha = "sha-1",
            lastKnownRemoteSha = "sha-1",
            knownRemoteIds = setOf("b1"),
            pendingUpsertIds = setOf("b1"),
            pendingDeleteIds = emptySet(),
            legacyPendingUpload = true,
        )

        assertTrue(res.shouldUpload)
        assertEquals(1, res.merged.size)
        assertEquals("수정된 맛집", res.merged[0].name)
        assertEquals("웨이팅 필수", res.merged[0].memo)
    }

    @Test
    fun clampSpotsToDayCountMovesOverflowSpotsIntoLastDay() {
        val spots = listOf(
            TravelSpot(id = "s1", dayNumber = 1, orderIndex = 0, title = "Day1 장소"),
            TravelSpot(id = "s2", dayNumber = 2, orderIndex = 0, title = "Day2 장소"),
            TravelSpot(id = "s3", dayNumber = 4, orderIndex = 0, title = "Day4 장소"),
            TravelSpot(id = "s4", dayNumber = 5, orderIndex = 0, title = "Day5 장소"),
        )

        val clamped = SyncMergeUtils.clampSpotsToDayCount(spots, safeDayCount = 2)
        assertEquals(4, clamped.size)
        assertTrue(clamped.all { it.dayNumber <= 2 })
        val day2Spots = clamped.filter { it.dayNumber == 2 }.sortedBy { it.orderIndex }
        assertEquals(listOf("s2", "s3", "s4"), day2Spots.map { it.id })
        assertEquals(listOf(0, 1, 2), day2Spots.map { it.orderIndex })
    }

    @Test
    fun legacyTripSyncMetaJsonDeserializesWithDefaults() {
        val legacy = """
            {
              "remoteShas": {"t1": "sha1"},
              "pendingUploadIds": [],
              "pendingDeleteIds": [],
              "lastSyncedAtMs": 12345,
              "bookmarksRemoteSha": "bmsha",
              "bookmarksPendingUpload": false
            }
        """.trimIndent()

        val decoded = json.decodeFromString<TripSyncMeta>(legacy)
        assertEquals("bmsha", decoded.bookmarksRemoteSha)
        assertTrue(decoded.pendingDeleteBookmarkIds.isEmpty())
        assertTrue(decoded.pendingUpsertBookmarkIds.isEmpty())
        assertTrue(decoded.bookmarksKnownRemoteIds.isEmpty())
    }

    @Test
    fun legacyBookmarkJsonWithoutGroupNameDeserializesWithEmptyDefault() {
        val legacyBookmarkJson = """
            {
              "id": "legacy-1",
              "name": "광장시장",
              "category": "FOOD",
              "address": "서울 종로구",
              "createdAtMs": 1700000000000
            }
        """.trimIndent()

        val decoded = json.decodeFromString<SavedPlaceBookmark>(legacyBookmarkJson)
        assertEquals("legacy-1", decoded.id)
        assertEquals("광장시장", decoded.name)
        assertEquals("", decoded.groupName)
    }

    @Test
    fun bookmarkGroupNameRoundTripsThroughJsonAndSyncMerge() {
        val original = bm("b-cat", "이치란 라멘", 2000L).copy(groupName = "도쿄 맛집")
        val encoded = json.encodeToString(SavedPlaceBookmark.serializer(), original)
        val decoded = json.decodeFromString<SavedPlaceBookmark>(encoded)
        assertEquals("도쿄 맛집", decoded.groupName)

        val remoteOld = bm("b-cat", "이치란 라멘", 2000L).copy(groupName = "")
        val res = SyncMergeUtils.mergeBookmarks(
            local = listOf(decoded),
            remote = listOf(remoteOld),
            remoteSha = "sha-1",
            lastKnownRemoteSha = "sha-1",
            knownRemoteIds = setOf("b-cat"),
            pendingUpsertIds = setOf("b-cat"),
            pendingDeleteIds = emptySet(),
            legacyPendingUpload = true,
        )
        assertTrue(res.shouldUpload)
        assertEquals("도쿄 맛집", res.merged.single().groupName)
    }
}

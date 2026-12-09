package com.kkubunge.planlog.model

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class SpotCategory(val label: String) {
    SIGHTSEEING("관광지"),
    FOOD("맛집"),
    CAFE("카페"),
    HOTEL("숙소"),
    SHOPPING("쇼핑"),
    TRANSPORT("교통/이동"),
    ACTIVITY("액티비티"),
    ETC("기타"),
}

@Serializable
data class TravelSpot(
    val id: String = UUID.randomUUID().toString(),
    val dayNumber: Int = 1,
    val orderIndex: Int = 0,
    val title: String,
    val category: SpotCategory = SpotCategory.SIGHTSEEING,
    val startTime: String = "09:30",
    val durationMinutes: Int = 60,
    val address: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
    val estimatedCostWon: Long = 0L,
    val memo: String = "",
    val imageUrl: String = "",
    val googleMapsUrl: String = "",
    val isCompleted: Boolean = false,
    val nextTravelMode: String = "transit", // transit, driving, walking
    val memoImages: List<String> = emptyList(), // data:image/jpeg;base64,...
) {
    val hasCoordinates: Boolean
        get() = latitude != null && longitude != null && !(latitude == 0.0 && longitude == 0.0)
}

@Serializable
data class ChecklistItem(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val category: String = "일반",
    val isChecked: Boolean = false,
)

@Serializable
data class TripPlan(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val destination: String,
    val startDate: String, // yyyy-MM-dd
    val dayCount: Int = 3,
    val travelerCount: Int = 2,
    val budgetWon: Long = 0L,
    val coverColorIndex: Int = 0,
    val notes: String = "",
    val spots: List<TravelSpot> = emptyList(),
    val checklist: List<ChecklistItem> = emptyList(),
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
) {
    fun spotsForDay(day: Int): List<TravelSpot> =
        spots.filter { it.dayNumber == day }.sortedWith(compareBy({ it.orderIndex }, { it.startTime }))

    val totalEstimatedCostWon: Long
        get() = spots.sumOf { it.estimatedCostWon }
}

@Serializable
data class AppSettings(
    val autoCheckUpdates: Boolean = true,
    val skippedUpdateVersionCode: Int = 0,
    val customTourApiKey: String = "",
    val customGeminiApiKey: String = "",
    val defaultTravelMode: String = "transit", // transit, driving, walking
    val syncRepo: String = "kkubunge/PlanLog-Data",
    val syncBranch: String = "main",
    val syncToken: String = "",
    val deviceName: String = "",
    val autoSyncOnResume: Boolean = true,
)

@Serializable
data class SetupPayload(
    val repo: String,
    val branch: String = "main",
    val token: String,
)

@Serializable
data class TripSyncMeta(
    val remoteShas: Map<String, String> = emptyMap(),
    val pendingUploadIds: Set<String> = emptySet(),
    val pendingDeleteIds: Set<String> = emptySet(),
    val lastSyncedAtMs: Long = 0L,
    val bookmarksRemoteSha: String = "",
    val bookmarksPendingUpload: Boolean = false,
    val pendingDeleteBookmarkIds: Set<String> = emptySet(),
    val pendingUpsertBookmarkIds: Set<String> = emptySet(),
    val bookmarksKnownRemoteIds: Set<String> = emptySet(),
)

data class BackupImportResult(
    val importedTrips: Int,
    val importedBookmarks: Int,
)

sealed interface SyncStatus {
    data object NeedsConfig : SyncStatus
    data object Idle : SyncStatus
    data class Syncing(val message: String) : SyncStatus
    data class Success(val syncedAtMillis: Long, val tripCount: Int) : SyncStatus
    data class Error(val message: String) : SyncStatus
}

@Serializable
data class SavedPlaceBookmark(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val category: SpotCategory = SpotCategory.SIGHTSEEING,
    val groupName: String = "",
    val address: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
    val memo: String = "",
    val imageUrl: String = "",
    val googleMapsUrl: String = "",
    val createdAtMs: Long = System.currentTimeMillis(),
)

@Serializable
data class PlanLogSnapshot(
    val trips: List<TripPlan> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val bookmarks: List<SavedPlaceBookmark> = emptyList(),
)

data class PlaceSearchResult(
    val name: String,
    val address: String,
    val latitude: Double?,
    val longitude: Double?,
    val category: SpotCategory = SpotCategory.SIGHTSEEING,
    val imageUrl: String = "",
    val source: String = "",
)

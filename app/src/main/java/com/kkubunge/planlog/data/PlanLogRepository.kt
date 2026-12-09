package com.kkubunge.planlog.data

import android.content.Context
import android.os.Build
import com.kkubunge.planlog.BuildConfig
import com.kkubunge.planlog.model.AppSettings
import com.kkubunge.planlog.model.BackupImportResult
import com.kkubunge.planlog.model.ChecklistItem
import com.kkubunge.planlog.model.PlanLogSnapshot
import com.kkubunge.planlog.model.SavedPlaceBookmark
import com.kkubunge.planlog.model.SetupPayload
import com.kkubunge.planlog.model.SpotCategory
import com.kkubunge.planlog.model.SyncStatus
import com.kkubunge.planlog.model.TravelSpot
import com.kkubunge.planlog.model.TripPlan
import com.kkubunge.planlog.model.TripSyncMeta
import com.kkubunge.planlog.network.AiTripRevisionProposal
import com.kkubunge.planlog.network.GitHubSyncClient
import com.kkubunge.planlog.network.RepoConnectionInfo
import com.kkubunge.planlog.util.TripDateUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

class PlanLogRepository(
    private val appContext: Context,
    private val syncClient: GitHubSyncClient = GitHubSyncClient(),
) {

    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncMutex = Mutex()
    private val stateLock = Any()
    private var autoPushJob: Job? = null

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    private val storageFile: File
        get() = File(appContext.filesDir, "planlog_data.json")

    private val syncMetaFile: File
        get() = File(appContext.filesDir, "planlog_sync_meta.json")

    private val _trips = MutableStateFlow<List<TripPlan>>(emptyList())
    val trips: StateFlow<List<TripPlan>> = _trips.asStateFlow()

    private val _settings = MutableStateFlow(AppSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _bookmarks = MutableStateFlow<List<SavedPlaceBookmark>>(emptyList())
    val bookmarks: StateFlow<List<SavedPlaceBookmark>> = _bookmarks.asStateFlow()

    private val _syncMeta = MutableStateFlow(TripSyncMeta())

    private val _syncStatus = MutableStateFlow<SyncStatus>(SyncStatus.Idle)
    val syncStatus: StateFlow<SyncStatus> = _syncStatus.asStateFlow()

    private val _lastSyncedAt = MutableStateFlow(0L)
    val lastSyncedAt: StateFlow<Long> = _lastSyncedAt.asStateFlow()

    init {
        loadFromDisk()
    }

    private fun loadFromDisk() {
        val meta = if (syncMetaFile.exists()) {
            runCatching {
                json.decodeFromString<TripSyncMeta>(syncMetaFile.readText(Charsets.UTF_8))
            }.getOrDefault(TripSyncMeta())
        } else {
            TripSyncMeta()
        }
        _syncMeta.value = meta
        _lastSyncedAt.value = meta.lastSyncedAtMs

        val file = storageFile
        if (!file.exists()) {
            val sample = listOf(createDefaultSampleTrip())
            _trips.value = sample
            _settings.value = AppSettings(
                syncRepo = BuildConfig.DEFAULT_DATA_REPO,
                syncBranch = BuildConfig.DEFAULT_DATA_BRANCH,
                deviceName = defaultDeviceName(),
            )
            persistSnapshot()
        } else {
            val parsed = runCatching {
                val raw = file.readText(Charsets.UTF_8)
                json.decodeFromString<PlanLogSnapshot>(raw)
            }.getOrNull()

            if (parsed != null) {
                _trips.value = parsed.trips.sortedByDescending { it.updatedAtMs }
                _bookmarks.value = parsed.bookmarks.sortedByDescending { it.createdAtMs }
                _settings.value = parsed.settings.let { s ->
                    s.copy(
                        syncRepo = s.syncRepo.ifBlank { BuildConfig.DEFAULT_DATA_REPO },
                        syncBranch = s.syncBranch.ifBlank { BuildConfig.DEFAULT_DATA_BRANCH },
                        deviceName = s.deviceName.ifBlank { defaultDeviceName() },
                    )
                }
            } else {
                _trips.value = emptyList()
                _settings.value = AppSettings(
                    syncRepo = BuildConfig.DEFAULT_DATA_REPO,
                    syncBranch = BuildConfig.DEFAULT_DATA_BRANCH,
                    deviceName = defaultDeviceName(),
                )
            }
        }

        _syncStatus.value = if (_settings.value.syncToken.isBlank()) {
            SyncStatus.NeedsConfig
        } else {
            SyncStatus.Idle
        }
    }

    @Synchronized
    private fun persistSnapshot() {
        val snapshot = PlanLogSnapshot(
            trips = _trips.value,
            settings = _settings.value,
            bookmarks = _bookmarks.value,
        )
        runCatching {
            val target = storageFile
            val tmp = File(appContext.filesDir, "planlog_data.json.tmp")
            tmp.writeText(json.encodeToString(snapshot), Charsets.UTF_8)
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }
    }

    @Synchronized
    private fun persistSyncMeta() {
        runCatching {
            val target = syncMetaFile
            val tmp = File(appContext.filesDir, "planlog_sync_meta.json.tmp")
            tmp.writeText(json.encodeToString(_syncMeta.value), Charsets.UTF_8)
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }
    }

    fun getTrip(tripId: String): TripPlan? = _trips.value.firstOrNull { it.id == tripId }

    fun createTrip(
        title: String,
        destination: String,
        startDate: String,
        dayCount: Int,
        travelerCount: Int,
        budgetWon: Long,
        coverColorIndex: Int,
        notes: String = "",
        initialSpots: List<TravelSpot> = emptyList(),
        initialChecklist: List<ChecklistItem> = defaultChecklistItems(),
    ): TripPlan {
        val now = System.currentTimeMillis()
        val trip = TripPlan(
            id = UUID.randomUUID().toString(),
            title = title.trim().ifBlank { "$destination 여행" },
            destination = destination.trim().ifBlank { "여행지" },
            startDate = startDate.ifBlank { TripDateUtils.todayIso() },
            dayCount = dayCount.coerceIn(1, 30),
            travelerCount = travelerCount.coerceIn(1, 30),
            budgetWon = budgetWon.coerceAtLeast(0L),
            coverColorIndex = coverColorIndex,
            notes = notes.trim(),
            spots = normalizeSpotOrder(initialSpots),
            checklist = initialChecklist,
            createdAtMs = now,
            updatedAtMs = now,
        )
        synchronized(stateLock) {
            _trips.value = listOf(trip) + _trips.value
            persistSnapshot()
            _syncMeta.value = _syncMeta.value.copy(
                pendingUploadIds = _syncMeta.value.pendingUploadIds + trip.id,
                pendingDeleteIds = _syncMeta.value.pendingDeleteIds - trip.id,
            )
            persistSyncMeta()
        }
        scheduleAutoPush()
        return trip
    }

    fun updateTripMeta(
        tripId: String,
        title: String,
        destination: String,
        startDate: String,
        dayCount: Int,
        travelerCount: Int,
        budgetWon: Long,
        coverColorIndex: Int,
        notes: String,
    ) {
        updateTrip(tripId) { trip ->
            val safeDays = dayCount.coerceIn(1, 30)
            val clampedSpots = SyncMergeUtils.clampSpotsToDayCount(trip.spots, safeDays)
            trip.copy(
                title = title.trim().ifBlank { trip.title },
                destination = destination.trim().ifBlank { trip.destination },
                startDate = startDate.ifBlank { trip.startDate },
                dayCount = safeDays,
                travelerCount = travelerCount.coerceIn(1, 30),
                budgetWon = budgetWon.coerceAtLeast(0L),
                coverColorIndex = coverColorIndex,
                notes = notes.trim(),
                spots = clampedSpots,
                updatedAtMs = System.currentTimeMillis(),
            )
        }
    }

    fun deleteTrip(tripId: String) {
        synchronized(stateLock) {
            _trips.value = _trips.value.filterNot { it.id == tripId }
            persistSnapshot()
            _syncMeta.value = _syncMeta.value.copy(
                pendingUploadIds = _syncMeta.value.pendingUploadIds - tripId,
                pendingDeleteIds = _syncMeta.value.pendingDeleteIds + tripId,
            )
            persistSyncMeta()
        }
        scheduleAutoPush()
    }

    fun addDayToTrip(tripId: String) {
        updateTrip(tripId) { trip ->
            trip.copy(
                dayCount = (trip.dayCount + 1).coerceAtMost(30),
                updatedAtMs = System.currentTimeMillis(),
            )
        }
    }

    fun applyAiRevision(tripId: String, proposal: AiTripRevisionProposal): TripPlan? {
        val previous = getTrip(tripId) ?: return null
        updateTrip(tripId) { trip ->
            val nextSpots = proposal.spots?.let { normalizeSpotOrder(it) } ?: trip.spots
            val maxSpotDay = nextSpots.maxOfOrNull { it.dayNumber } ?: 1
            val nextDayCount = maxOf(proposal.updatedDayCount ?: trip.dayCount, maxSpotDay).coerceIn(1, 30)
            trip.copy(
                title = proposal.updatedTitle?.takeIf { it.isNotBlank() } ?: trip.title,
                notes = proposal.updatedNotes?.takeIf { it.isNotBlank() } ?: trip.notes,
                dayCount = nextDayCount,
                spots = nextSpots,
                checklist = proposal.checklist ?: trip.checklist,
                updatedAtMs = System.currentTimeMillis(),
            )
        }
        return previous
    }

    fun restoreTripSnapshot(snapshot: TripPlan) {
        updateTrip(snapshot.id) {
            snapshot.copy(updatedAtMs = System.currentTimeMillis())
        }
    }

    fun upsertSpot(tripId: String, spot: TravelSpot, insertAtIndex: Int? = null) {
        updateTrip(tripId) { trip ->
            val existingSpot = trip.spots.firstOrNull { it.id == spot.id }
            val updatedSpots = if (existingSpot != null) {
                val movedToDifferentDay = existingSpot.dayNumber != spot.dayNumber
                val adjustedSpot = if (movedToDifferentDay) {
                    val nextOrder = (trip.spots
                        .filter { it.dayNumber == spot.dayNumber && it.id != spot.id }
                        .maxOfOrNull { it.orderIndex } ?: -1) + 1
                    spot.copy(orderIndex = nextOrder)
                } else {
                    spot
                }
                trip.spots.map { if (it.id == spot.id) adjustedSpot else it }
            } else if (insertAtIndex != null) {
                val dayList = trip.spotsForDay(spot.dayNumber).toMutableList()
                val safeIndex = insertAtIndex.coerceIn(0, dayList.size)
                dayList.add(safeIndex, spot)
                val reindexedDay = dayList.mapIndexed { idx, s -> s.copy(orderIndex = idx) }
                trip.spots.filter { it.dayNumber != spot.dayNumber } + reindexedDay
            } else {
                val nextOrder = (trip.spots.filter { it.dayNumber == spot.dayNumber }.maxOfOrNull { it.orderIndex } ?: -1) + 1
                trip.spots + spot.copy(orderIndex = nextOrder)
            }
            val maxDay = maxOf(trip.dayCount, spot.dayNumber)
            trip.copy(
                dayCount = maxDay,
                spots = normalizeSpotOrder(updatedSpots),
                updatedAtMs = System.currentTimeMillis(),
            )
        }
    }

    fun deleteSpot(tripId: String, spotId: String) {
        updateTrip(tripId) { trip ->
            trip.copy(
                spots = normalizeSpotOrder(trip.spots.filterNot { it.id == spotId }),
                updatedAtMs = System.currentTimeMillis(),
            )
        }
    }

    fun toggleSpotCompleted(tripId: String, spotId: String) {
        updateTrip(tripId) { trip ->
            trip.copy(
                spots = trip.spots.map {
                    if (it.id == spotId) it.copy(isCompleted = !it.isCompleted) else it
                },
                updatedAtMs = System.currentTimeMillis(),
            )
        }
    }

    fun updateSpotTravelMode(tripId: String, spotId: String, travelMode: String) {
        val cleanMode = travelMode.takeIf { it in setOf("transit", "driving", "walking") } ?: "transit"
        updateTrip(tripId) { trip ->
            trip.copy(
                spots = trip.spots.map {
                    if (it.id == spotId) it.copy(nextTravelMode = cleanMode) else it
                },
                updatedAtMs = System.currentTimeMillis(),
            )
        }
    }

    fun addBookmark(bookmark: SavedPlaceBookmark) {
        val cleanName = bookmark.name.trim()
        if (cleanName.isEmpty()) return
        val normalized = bookmark.copy(
            name = cleanName,
            groupName = bookmark.groupName.trim(),
            address = bookmark.address.trim(),
            memo = bookmark.memo.trim(),
        )
        synchronized(stateLock) {
            val displacedIds = _bookmarks.value
                .filter {
                    it.id != normalized.id &&
                        it.name.equals(cleanName, ignoreCase = true) &&
                        it.address == normalized.address
                }
                .map { it.id }
                .toSet()
            val remaining = _bookmarks.value.filterNot {
                it.id == normalized.id || it.id in displacedIds
            }
            _bookmarks.value = (listOf(normalized) + remaining).sortedByDescending { it.createdAtMs }
            persistSnapshot()
            _syncMeta.value = _syncMeta.value.copy(
                bookmarksPendingUpload = true,
                pendingUpsertBookmarkIds = (_syncMeta.value.pendingUpsertBookmarkIds - displacedIds) + normalized.id,
                pendingDeleteBookmarkIds = (_syncMeta.value.pendingDeleteBookmarkIds - normalized.id) + displacedIds,
            )
            persistSyncMeta()
        }
        scheduleAutoPush()
    }

    fun renameBookmarkGroup(oldGroupName: String, newGroupName: String) {
        val oldClean = oldGroupName.trim()
        val newClean = newGroupName.trim()
        if (oldClean.isEmpty() || oldClean == newClean) return
        var changed = false
        synchronized(stateLock) {
            val updatedIds = mutableSetOf<String>()
            val updated = _bookmarks.value.map { bm ->
                if (bm.groupName.trim() == oldClean) {
                    changed = true
                    updatedIds.add(bm.id)
                    bm.copy(groupName = newClean)
                } else {
                    bm
                }
            }
            if (changed) {
                _bookmarks.value = updated
                persistSnapshot()
                _syncMeta.value = _syncMeta.value.copy(
                    bookmarksPendingUpload = true,
                    pendingUpsertBookmarkIds = _syncMeta.value.pendingUpsertBookmarkIds + updatedIds,
                )
                persistSyncMeta()
            }
        }
        if (changed) {
            scheduleAutoPush()
        }
    }

    fun deleteBookmark(bookmarkId: String) {
        synchronized(stateLock) {
            _bookmarks.value = _bookmarks.value.filterNot { it.id == bookmarkId }
            persistSnapshot()
            _syncMeta.value = _syncMeta.value.copy(
                bookmarksPendingUpload = true,
                pendingDeleteBookmarkIds = _syncMeta.value.pendingDeleteBookmarkIds + bookmarkId,
                pendingUpsertBookmarkIds = _syncMeta.value.pendingUpsertBookmarkIds - bookmarkId,
            )
            persistSyncMeta()
        }
        scheduleAutoPush()
    }

    fun moveSpotOrder(tripId: String, spotId: String, moveUp: Boolean) {
        updateTrip(tripId) { trip ->
            val target = trip.spots.firstOrNull { it.id == spotId } ?: return@updateTrip trip
            val dayList = trip.spotsForDay(target.dayNumber).toMutableList()
            val idx = dayList.indexOfFirst { it.id == spotId }
            if (idx < 0) return@updateTrip trip
            val swapIdx = if (moveUp) idx - 1 else idx + 1
            if (swapIdx !in dayList.indices) return@updateTrip trip

            val tmp = dayList[idx]
            dayList[idx] = dayList[swapIdx]
            dayList[swapIdx] = tmp

            val reindexedDay = dayList.mapIndexed { index, item -> item.copy(orderIndex = index) }
            val otherSpots = trip.spots.filter { it.dayNumber != target.dayNumber }
            trip.copy(
                spots = normalizeSpotOrder(otherSpots + reindexedDay),
                updatedAtMs = System.currentTimeMillis(),
            )
        }
    }

    fun addChecklistItem(tripId: String, title: String, category: String = "일반") {
        val clean = title.trim()
        if (clean.isEmpty()) return
        updateTrip(tripId) { trip ->
            trip.copy(
                checklist = trip.checklist + ChecklistItem(title = clean, category = category),
                updatedAtMs = System.currentTimeMillis(),
            )
        }
    }

    fun addRecommendedChecklist(tripId: String) {
        updateTrip(tripId) { trip ->
            val existingTitles = trip.checklist.map { it.title }.toSet()
            val additions = defaultChecklistItems().filterNot { it.title in existingTitles }
            trip.copy(
                checklist = trip.checklist + additions,
                updatedAtMs = System.currentTimeMillis(),
            )
        }
    }

    fun toggleChecklistItem(tripId: String, itemId: String) {
        updateTrip(tripId) { trip ->
            trip.copy(
                checklist = trip.checklist.map {
                    if (it.id == itemId) it.copy(isChecked = !it.isChecked) else it
                },
                updatedAtMs = System.currentTimeMillis(),
            )
        }
    }

    fun deleteChecklistItem(tripId: String, itemId: String) {
        updateTrip(tripId) { trip ->
            trip.copy(
                checklist = trip.checklist.filterNot { it.id == itemId },
                updatedAtMs = System.currentTimeMillis(),
            )
        }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val updated = transform(_settings.value).let { s ->
            s.copy(
                syncRepo = s.syncRepo.trim().ifBlank { BuildConfig.DEFAULT_DATA_REPO },
                syncBranch = s.syncBranch.trim().ifBlank { BuildConfig.DEFAULT_DATA_BRANCH },
                syncToken = s.syncToken.trim(),
                deviceName = s.deviceName.trim().ifBlank { defaultDeviceName() },
            )
        }
        _settings.value = updated
        persistSnapshot()
        if (updated.syncToken.isBlank()) {
            _syncStatus.value = SyncStatus.NeedsConfig
        } else if (_syncStatus.value is SyncStatus.NeedsConfig) {
            _syncStatus.value = SyncStatus.Idle
        }
    }

    fun applySetupPayload(payload: SetupPayload) {
        updateSettings { s ->
            s.copy(
                syncRepo = payload.repo.trim(),
                syncBranch = payload.branch.trim().ifBlank { BuildConfig.DEFAULT_DATA_BRANCH },
                syncToken = payload.token.trim(),
            )
        }
    }

    suspend fun testSyncConnection(repo: String, token: String): Result<RepoConnectionInfo> {
        return withContext(Dispatchers.IO) {
            syncClient.testConnection(repo, token)
        }
    }

    suspend fun createPrivateSyncRepo(repoInput: String, token: String): Result<RepoConnectionInfo> {
        return withContext(Dispatchers.IO) {
            syncClient.createPrivateRepo(repoInput, token)
        }
    }

    fun triggerAutoSyncIfNeeded() {
        val s = _settings.value
        if (!s.autoSyncOnResume || s.syncToken.isBlank() || s.syncRepo.isBlank()) return
        if (syncMutex.isLocked) return
        syncScope.launch {
            syncNow()
        }
    }

    suspend fun syncNow(): Result<Int> = withContext(Dispatchers.IO) {
        val currentSettings = _settings.value
        if (currentSettings.syncToken.isBlank() || currentSettings.syncRepo.isBlank()) {
            _syncStatus.value = SyncStatus.NeedsConfig
            return@withContext Result.failure(IllegalStateException("PC 연동 설정(GitHub 토큰)이 필요합니다."))
        }

        syncMutex.withLock {
            _syncStatus.value = SyncStatus.Syncing("원격 저장소와 동기화 중...")
            var needsFollowUpPush = false
            val syncResult = runCatching {
                val repo = currentSettings.syncRepo
                val branch = currentSettings.syncBranch
                val token = currentSettings.syncToken

                val (startTrips, startBookmarks, startMeta) = synchronized(stateLock) {
                    Triple(_trips.value, _bookmarks.value, _syncMeta.value)
                }
                val startTripUpdatedAt = startTrips.associate { it.id to it.updatedAtMs }
                var meta = startMeta

                // 1. 대기 중인 여행 삭제 처리 (실패 시 대기 목록 유지)
                if (meta.pendingDeleteIds.isNotEmpty()) {
                    for (delId in meta.pendingDeleteIds.toList()) {
                        syncClient.deleteTripFile(
                            repo = repo,
                            branch = branch,
                            tripId = delId,
                            knownSha = meta.remoteShas[delId],
                            message = "Delete trip $delId from ${currentSettings.deviceName}",
                            token = token,
                        ).getOrThrow()
                        meta = meta.copy(
                            remoteShas = meta.remoteShas - delId,
                            pendingDeleteIds = meta.pendingDeleteIds - delId,
                        )
                    }
                    synchronized(stateLock) {
                        val cur = _syncMeta.value
                        val newlyAddedDeletes = cur.pendingDeleteIds - startMeta.pendingDeleteIds
                        _syncMeta.value = cur.copy(
                            remoteShas = meta.remoteShas,
                            pendingDeleteIds = meta.pendingDeleteIds + newlyAddedDeletes,
                        )
                        persistSyncMeta()
                    }
                }

                // 2. 원격 트리 조회
                val remoteTree = syncClient.fetchTripTree(repo, branch, token).getOrThrow()
                val localMap = startTrips.associateBy { it.id }.toMutableMap()
                val newRemoteShas = meta.remoteShas.toMutableMap()

                // 3. 원격에서 새로 생겼거나 변경된 여행 다운로드
                val toDownload = remoteTree.filter { (tripId, sha) ->
                    tripId !in meta.pendingDeleteIds && meta.remoteShas[tripId] != sha
                }

                if (toDownload.isNotEmpty()) {
                    _syncStatus.value = SyncStatus.Syncing("여행 ${toDownload.size}건 내려받는 중...")
                    val downloaded = coroutineScope {
                        toDownload.map { (tripId, sha) ->
                            async {
                                val remoteTrip = syncClient.fetchTripByBlobSha(repo, sha, token).getOrThrow()
                                Triple(tripId, sha, remoteTrip)
                            }
                        }.awaitAll()
                    }
                    for ((tripId, sha, remoteTrip) in downloaded) {
                        val localTrip = localMap[tripId]
                        val isPendingLocal = tripId in meta.pendingUploadIds
                        if (localTrip == null || !isPendingLocal || remoteTrip.updatedAtMs >= localTrip.updatedAtMs) {
                            localMap[tripId] = remoteTrip
                            meta = meta.copy(pendingUploadIds = meta.pendingUploadIds - tripId)
                        }
                        newRemoteShas[tripId] = sha
                    }
                }

                // 4. 이전에 동기화됐지만 원격에서 삭제된 여행은 로컬에서도 제거
                for (knownId in meta.remoteShas.keys) {
                    if (knownId !in remoteTree && knownId !in meta.pendingUploadIds) {
                        localMap.remove(knownId)
                        newRemoteShas.remove(knownId)
                    }
                }

                // 5. 로컬 전용 신규 여행 또는 수정 대기 여행 업로드
                val uploadTargets = localMap.values.filter { trip ->
                    trip.id in meta.pendingUploadIds || trip.id !in remoteTree
                }
                if (uploadTargets.isNotEmpty()) {
                    _syncStatus.value = SyncStatus.Syncing("여행 ${uploadTargets.size}건 업로드 중...")
                    for (trip in uploadTargets) {
                        val sha = syncClient.putTripFile(
                            repo = repo,
                            branch = branch,
                            trip = trip,
                            message = "Sync trip ${trip.title} from ${currentSettings.deviceName}",
                            token = token,
                            existingSha = remoteTree[trip.id],
                        ).getOrThrow()
                        newRemoteShas[trip.id] = sha
                        meta = meta.copy(pendingUploadIds = meta.pendingUploadIds - trip.id)
                    }
                }

                // 6. 북마크(bookmarks.json) 양방향 동기화 (삭제 tombstone 반영)
                val remoteBookmarksPair = syncClient.fetchBookmarksFile(repo, branch, token).getOrThrow()
                val remoteBmSha = remoteBookmarksPair?.first.orEmpty()
                val remoteBmList = remoteBookmarksPair?.second

                val bmMerge = SyncMergeUtils.mergeBookmarks(
                    local = startBookmarks,
                    remote = remoteBmList,
                    remoteSha = remoteBmSha,
                    lastKnownRemoteSha = meta.bookmarksRemoteSha,
                    knownRemoteIds = meta.bookmarksKnownRemoteIds,
                    pendingUpsertIds = meta.pendingUpsertBookmarkIds,
                    pendingDeleteIds = meta.pendingDeleteBookmarkIds,
                    legacyPendingUpload = meta.bookmarksPendingUpload,
                )

                val nextBookmarksSha = if (bmMerge.shouldUpload) {
                    syncClient.putBookmarksFile(
                        repo = repo,
                        branch = branch,
                        bookmarks = bmMerge.merged,
                        message = "Sync bookmarks from ${currentSettings.deviceName}",
                        token = token,
                        existingSha = remoteBmSha.takeIf { it.isNotBlank() },
                    ).getOrThrow()
                } else {
                    remoteBmSha.ifBlank { meta.bookmarksRemoteSha }
                }
                val syncedRemoteBookmarkIds = bmMerge.merged.map { it.id }.toSet()

                val now = System.currentTimeMillis()
                val finalTripCount = synchronized(stateLock) {
                    val currentMeta = _syncMeta.value
                    val concurrentDeletedTrips = currentMeta.pendingDeleteIds - startMeta.pendingDeleteIds
                    val concurrentUploadedTrips = currentMeta.pendingUploadIds - startMeta.pendingUploadIds

                    val finalTripMap = localMap.toMutableMap()
                    for (delId in concurrentDeletedTrips) {
                        finalTripMap.remove(delId)
                    }
                    for (curTrip in _trips.value) {
                        if (curTrip.id in concurrentDeletedTrips) continue
                        val startUpdated = startTripUpdatedAt[curTrip.id] ?: -1L
                        if (curTrip.id in concurrentUploadedTrips || curTrip.updatedAtMs > startUpdated) {
                            finalTripMap[curTrip.id] = curTrip
                        }
                    }
                    _trips.value = finalTripMap.values.sortedByDescending { it.updatedAtMs }

                    val concurrentDeletedBms = currentMeta.pendingDeleteBookmarkIds - startMeta.pendingDeleteBookmarkIds
                    val concurrentUpsertedBms = currentMeta.pendingUpsertBookmarkIds - startMeta.pendingUpsertBookmarkIds
                    val finalBmMap = bmMerge.merged.associateBy { it.id }.toMutableMap()
                    for (delBmId in concurrentDeletedBms) {
                        finalBmMap.remove(delBmId)
                    }
                    for (curBm in _bookmarks.value) {
                        if (curBm.id in concurrentUpsertedBms && curBm.id !in concurrentDeletedBms) {
                            finalBmMap[curBm.id] = curBm
                        }
                    }
                    _bookmarks.value = finalBmMap.values.sortedByDescending { it.createdAtMs }

                    val hasConcurrentBm = concurrentDeletedBms.isNotEmpty() || concurrentUpsertedBms.isNotEmpty()
                    val hasConcurrentTrips = concurrentDeletedTrips.isNotEmpty() || concurrentUploadedTrips.isNotEmpty()
                    needsFollowUpPush = hasConcurrentBm || hasConcurrentTrips

                    persistSnapshot()

                    _syncMeta.value = meta.copy(
                        remoteShas = newRemoteShas,
                        pendingUploadIds = meta.pendingUploadIds + concurrentUploadedTrips,
                        pendingDeleteIds = meta.pendingDeleteIds + concurrentDeletedTrips,
                        lastSyncedAtMs = now,
                        bookmarksRemoteSha = nextBookmarksSha,
                        bookmarksPendingUpload = hasConcurrentBm,
                        pendingDeleteBookmarkIds = concurrentDeletedBms,
                        pendingUpsertBookmarkIds = concurrentUpsertedBms,
                        bookmarksKnownRemoteIds = syncedRemoteBookmarkIds,
                    )
                    persistSyncMeta()
                    _trips.value.size
                }

                _lastSyncedAt.value = now
                _syncStatus.value = SyncStatus.Success(now, finalTripCount)
                finalTripCount
            }.onFailure { err ->
                _syncStatus.value = SyncStatus.Error(err.message ?: "동기화 실패")
            }

            if (needsFollowUpPush && syncResult.isSuccess) {
                scheduleAutoPush()
            }
            syncResult
        }
    }

    private fun scheduleAutoPush() {
        val s = _settings.value
        if (s.syncToken.isBlank() || s.syncRepo.isBlank()) return
        autoPushJob?.cancel()
        autoPushJob = syncScope.launch {
            delay(1200L)
            syncNow()
        }
    }

    private fun defaultDeviceName(): String {
        val manufacturer = Build.MANUFACTURER?.trim().orEmpty()
        val model = Build.MODEL?.trim().orEmpty()
        return if (model.startsWith(manufacturer, ignoreCase = true)) {
            model
        } else {
            "$manufacturer $model".trim()
        }.ifBlank { "Android" }
    }

    fun exportTripsJson(): String = synchronized(stateLock) {
        val snapshot = PlanLogSnapshot(
            trips = _trips.value,
            settings = AppSettings(),
            bookmarks = _bookmarks.value,
        )
        json.encodeToString(snapshot)
    }

    fun importTripsJson(rawJson: String): Result<BackupImportResult> = runCatching {
        val imported = json.decodeFromString<PlanLogSnapshot>(rawJson)
        val result = synchronized(stateLock) {
            val existingTripIds = _trips.value.map { it.id }.toSet()
            val newTrips = imported.trips.filterNot { it.id in existingTripIds }
            if (newTrips.isNotEmpty()) {
                _trips.value = (newTrips + _trips.value).sortedByDescending { it.updatedAtMs }
            }

            val existingBmIds = _bookmarks.value.map { it.id }.toSet()
            val newBookmarks = imported.bookmarks.filterNot { it.id in existingBmIds }
            if (newBookmarks.isNotEmpty()) {
                _bookmarks.value = (newBookmarks + _bookmarks.value).sortedByDescending { it.createdAtMs }
            }

            if (newTrips.isNotEmpty() || newBookmarks.isNotEmpty()) {
                persistSnapshot()
                val newTripIdSet = newTrips.map { it.id }.toSet()
                val newBmIdSet = newBookmarks.map { it.id }.toSet()
                _syncMeta.value = _syncMeta.value.copy(
                    pendingUploadIds = _syncMeta.value.pendingUploadIds + newTripIdSet,
                    pendingDeleteIds = _syncMeta.value.pendingDeleteIds - newTripIdSet,
                    bookmarksPendingUpload = _syncMeta.value.bookmarksPendingUpload || newBmIdSet.isNotEmpty(),
                    pendingUpsertBookmarkIds = _syncMeta.value.pendingUpsertBookmarkIds + newBmIdSet,
                    pendingDeleteBookmarkIds = _syncMeta.value.pendingDeleteBookmarkIds - newBmIdSet,
                )
                persistSyncMeta()
            }
            BackupImportResult(
                importedTrips = newTrips.size,
                importedBookmarks = newBookmarks.size,
            )
        }
        if (result.importedTrips > 0 || result.importedBookmarks > 0) {
            scheduleAutoPush()
        }
        result
    }

    fun resetAllData() {
        synchronized(stateLock) {
            val sample = createDefaultSampleTrip()
            val oldTripIds = _trips.value.map { it.id }.toSet() - sample.id
            val oldBmIds = _bookmarks.value.map { it.id }.toSet()
            _trips.value = listOf(sample)
            _bookmarks.value = emptyList()
            persistSnapshot()
            _syncMeta.value = _syncMeta.value.copy(
                pendingUploadIds = setOf(sample.id),
                pendingDeleteIds = (_syncMeta.value.pendingDeleteIds + oldTripIds) - sample.id,
                bookmarksPendingUpload = true,
                pendingDeleteBookmarkIds = _syncMeta.value.pendingDeleteBookmarkIds + oldBmIds,
                pendingUpsertBookmarkIds = emptySet(),
            )
            persistSyncMeta()
        }
        scheduleAutoPush()
    }

    private fun updateTrip(tripId: String, transform: (TripPlan) -> TripPlan) {
        synchronized(stateLock) {
            val updated = _trips.value.map { if (it.id == tripId) transform(it) else it }
                .sortedByDescending { it.updatedAtMs }
            _trips.value = updated
            persistSnapshot()
            _syncMeta.value = _syncMeta.value.copy(
                pendingUploadIds = _syncMeta.value.pendingUploadIds + tripId,
                pendingDeleteIds = _syncMeta.value.pendingDeleteIds - tripId,
            )
            persistSyncMeta()
        }
        scheduleAutoPush()
    }

    private fun normalizeSpotOrder(spots: List<TravelSpot>): List<TravelSpot> =
        SyncMergeUtils.normalizeSpotOrder(spots)

    companion object {
        fun defaultChecklistItems(): List<ChecklistItem> = listOf(
            ChecklistItem(title = "신분증 / 운전면허증", category = "필수"),
            ChecklistItem(title = "보조배터리 & 충전 케이블", category = "전자기기"),
            ChecklistItem(title = "선크림 & 선글라스", category = "의류/잡화"),
            ChecklistItem(title = "상비약 & 밴드", category = "의약"),
            ChecklistItem(title = "숙소 예약 확인증", category = "예약"),
        )

        fun createDefaultSampleTrip(): TripPlan {
            val start = TripDateUtils.addDays(TripDateUtils.todayIso(), 7)
            val now = System.currentTimeMillis()
            return TripPlan(
                id = "sample-jeju-2n3d",
                title = "제주 2박 3일 감성 드라이브",
                destination = "제주도",
                startDate = start,
                dayCount = 3,
                travelerCount = 2,
                budgetWon = 650_000L,
                coverColorIndex = 0,
                notes = "위시빈 스타일 예시 일정입니다. 장소를 눌러 구글맵 열기·길찾기·수정을 바로 체험해 보세요!",
                spots = listOf(
                    TravelSpot(
                        dayNumber = 1,
                        orderIndex = 0,
                        title = "제주국제공항 렌터카 하우스",
                        category = SpotCategory.TRANSPORT,
                        startTime = "10:00",
                        durationMinutes = 40,
                        address = "제주특별자치도 제주시 공항로 2",
                        latitude = 33.50705,
                        longitude = 126.49278,
                        estimatedCostWon = 140_000L,
                        memo = "렌터카 인수 및 외관 사진 촬영",
                    ),
                    TravelSpot(
                        dayNumber = 1,
                        orderIndex = 1,
                        title = "용두암 & 해안도로 산책",
                        category = SpotCategory.SIGHTSEEING,
                        startTime = "11:10",
                        durationMinutes = 60,
                        address = "제주특별자치도 제주시 용두암길 15",
                        latitude = 33.51621,
                        longitude = 126.51205,
                        estimatedCostWon = 0L,
                        memo = "바다 뷰 산책 후 애월 방향으로 이동",
                    ),
                    TravelSpot(
                        dayNumber = 1,
                        orderIndex = 2,
                        title = "애월 한담해변 오션뷰 카페",
                        category = SpotCategory.CAFE,
                        startTime = "14:00",
                        durationMinutes = 80,
                        address = "제주특별자치도 제주시 애월읍 애월로1길",
                        latitude = 33.46224,
                        longitude = 126.31065,
                        estimatedCostWon = 22_000L,
                        memo = "아이스 아메리카노 & 한라봉 디저트",
                    ),
                    TravelSpot(
                        dayNumber = 1,
                        orderIndex = 3,
                        title = "협재 해수욕장 일몰 & 흑돼지 저녁",
                        category = SpotCategory.FOOD,
                        startTime = "17:30",
                        durationMinutes = 110,
                        address = "제주특별자치도 제주시 한림읍 협재리 2497-1",
                        latitude = 33.39419,
                        longitude = 126.23978,
                        estimatedCostWon = 88_000L,
                        memo = "비양도 노을 감상 후 저녁 식사",
                    ),
                    TravelSpot(
                        dayNumber = 2,
                        orderIndex = 0,
                        title = "오설록 티 뮤지엄",
                        category = SpotCategory.SIGHTSEEING,
                        startTime = "10:00",
                        durationMinutes = 90,
                        address = "제주특별자치도 서귀포시 안덕면 신화역사로 15",
                        latitude = 33.30589,
                        longitude = 126.28941,
                        estimatedCostWon = 18_000L,
                        memo = "녹차밭 포토존 & 말차 아이스크림",
                    ),
                    TravelSpot(
                        dayNumber = 2,
                        orderIndex = 1,
                        title = "천지연 폭포 & 서귀포 올레시장",
                        category = SpotCategory.FOOD,
                        startTime = "13:00",
                        durationMinutes = 120,
                        address = "제주특별자치도 서귀포시 남성중로 2-15",
                        latitude = 33.24695,
                        longitude = 126.55442,
                        estimatedCostWon = 45_000L,
                        memo = "산책 후 올레시장에서 점심·간식 투어",
                    ),
                    TravelSpot(
                        dayNumber = 2,
                        orderIndex = 2,
                        title = "성산일출봉 & 광치기해변",
                        category = SpotCategory.SIGHTSEEING,
                        startTime = "16:20",
                        durationMinutes = 100,
                        address = "제주특별자치도 서귀포시 성산읍 일출로 284-12",
                        latitude = 33.45806,
                        longitude = 126.94250,
                        estimatedCostWon = 10_000L,
                        memo = "일출봉 전망 감상",
                    ),
                    TravelSpot(
                        dayNumber = 3,
                        orderIndex = 0,
                        title = "함덕 해수욕장 & 서우봉",
                        category = SpotCategory.ACTIVITY,
                        startTime = "10:30",
                        durationMinutes = 90,
                        address = "제주특별자치도 제주시 조천읍 조함해안로 525",
                        latitude = 33.54346,
                        longitude = 126.66928,
                        estimatedCostWon = 24_000L,
                        memo = "에메랄드빛 바다 산책 후 기념품 구매",
                    ),
                    TravelSpot(
                        dayNumber = 3,
                        orderIndex = 1,
                        title = "동문재래시장 기념품 쇼핑 & 공항 복귀",
                        category = SpotCategory.SHOPPING,
                        startTime = "13:30",
                        durationMinutes = 90,
                        address = "제주특별자치도 제주시 관덕로14길 20",
                        latitude = 33.51215,
                        longitude = 126.52842,
                        estimatedCostWon = 55_000L,
                        memo = "오메기떡, 감귤 초콜릿 구매 후 렌터카 반납",
                    ),
                ),
                checklist = defaultChecklistItems(),
                createdAtMs = now,
                updatedAtMs = now,
            )
        }
    }
}

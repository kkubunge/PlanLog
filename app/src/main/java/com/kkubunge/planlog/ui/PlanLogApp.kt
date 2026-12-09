package com.kkubunge.planlog.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Alignment
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kkubunge.planlog.data.PlanLogRepository
import com.kkubunge.planlog.export.PdfExportResult
import com.kkubunge.planlog.export.TripPdfExporter
import com.kkubunge.planlog.maps.GoogleMapsLinkParser
import com.kkubunge.planlog.maps.ParsedGoogleMapsPlace
import com.kkubunge.planlog.model.SavedPlaceBookmark
import com.kkubunge.planlog.model.SpotCategory
import com.kkubunge.planlog.model.TravelSpot
import com.kkubunge.planlog.model.TripPlan
import com.kkubunge.planlog.network.AiChatTurn
import com.kkubunge.planlog.network.AiTripPlannerClient
import com.kkubunge.planlog.network.PlaceSearchClient
import com.kkubunge.planlog.ui.bookmarks.BookmarksScreen
import com.kkubunge.planlog.ui.detail.TripDetailScreen
import com.kkubunge.planlog.ui.settings.SettingsScreen
import com.kkubunge.planlog.ui.theme.PlanLogTheme
import com.kkubunge.planlog.ui.trips.TripsScreen
import com.kkubunge.planlog.update.AppUpdater
import com.kkubunge.planlog.util.SetupCodeCodec
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

private sealed interface AppScreen {
    data object Trips : AppScreen
    data object Bookmarks : AppScreen
    data class TripDetail(val tripId: String) : AppScreen
    data object Settings : AppScreen
}

@Composable
fun PlanLogApp(
    repository: PlanLogRepository,
    updater: AppUpdater,
    placeSearchClient: PlaceSearchClient,
    aiTripPlannerClient: AiTripPlannerClient,
    sharedTextFlow: StateFlow<SharedMapTextPayload?>,
    onConsumeSharedText: () -> Unit,
    setupDeepLinkFlow: StateFlow<String?>,
    onConsumeSetupDeepLink: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val trips by repository.trips.collectAsStateWithLifecycle()
    val bookmarks by repository.bookmarks.collectAsStateWithLifecycle()
    val settings by repository.settings.collectAsStateWithLifecycle()
    val syncStatus by repository.syncStatus.collectAsStateWithLifecycle()
    val lastSyncedAt by repository.lastSyncedAt.collectAsStateWithLifecycle()
    val updateState by updater.state.collectAsStateWithLifecycle()
    val sharedPayload by sharedTextFlow.collectAsStateWithLifecycle()
    val setupDeepLink by setupDeepLinkFlow.collectAsStateWithLifecycle()

    var currentScreen by remember { mutableStateOf<AppScreen>(AppScreen.Trips) }
    var isGeneratingAi by remember { mutableStateOf(false) }
    var aiErrorMessage by remember { mutableStateOf<String?>(null) }
    var parsedSharedPlace by remember { mutableStateOf<ParsedGoogleMapsPlace?>(null) }
    var isExportingPdf by remember { mutableStateOf(false) }
    var pdfExportResult by remember { mutableStateOf<Pair<String, PdfExportResult>?>(null) }
    var pdfExportError by remember { mutableStateOf<String?>(null) }
    var aiChatByTripId by remember { mutableStateOf<Map<String, List<AiChatTurn>>>(emptyMap()) }
    var isAiAssisting by remember { mutableStateOf(false) }
    var undoSnapshotByTripId by remember { mutableStateOf<Map<String, TripPlan>>(emptyMap()) }

    fun exportTripAsPdf(trip: com.kkubunge.planlog.model.TripPlan) {
        if (isExportingPdf) return
        scope.launch {
            isExportingPdf = true
            pdfExportError = null
            val res = TripPdfExporter.exportTripToPdf(context, trip, settings.defaultTravelMode)
            isExportingPdf = false
            res.fold(
                onSuccess = { exported -> pdfExportResult = trip.title to exported },
                onFailure = { err -> pdfExportError = err.message ?: "PDF 생성 중 오류가 발생했습니다." },
            )
        }
    }

    LaunchedEffect(Unit) {
        if (settings.autoCheckUpdates) {
            updater.checkForUpdate(silentIfUpToDate = true)
        }
    }

    LaunchedEffect(sharedPayload?.requestId) {
        val payload = sharedPayload ?: return@LaunchedEffect
        val parsed = GoogleMapsLinkParser.parseSharedText(payload.rawText, payload.subject)
        onConsumeSharedText()
        if (parsed != null) {
            var enriched = parsed
            // 구글맵 단축 링크에 좌표가 누락된 경우 주소/장소명으로 자동 지오코딩 보강
            if (enriched.latitude == null || enriched.longitude == null) {
                val geocoded = runCatching {
                    placeSearchClient.geocodeCoordinates(enriched.title, enriched.address)
                }.getOrNull()
                if (geocoded != null) {
                    enriched = enriched.copy(latitude = geocoded.first, longitude = geocoded.second)
                }
            }
            if (
                (enriched.address.isBlank() || enriched.title == "구글 지도 공유 장소") &&
                enriched.latitude != null &&
                enriched.longitude != null
            ) {
                val (revName, revAddr) = runCatching {
                    placeSearchClient.reverseGeocodePlace(enriched.latitude!!, enriched.longitude!!)
                }.getOrDefault("" to "")
                enriched = enriched.copy(
                    title = if (enriched.title == "구글 지도 공유 장소" && revName.isNotBlank()) revName else enriched.title,
                    address = enriched.address.ifBlank { revAddr },
                )
            }
            parsedSharedPlace = enriched
        }
    }

    LaunchedEffect(setupDeepLink) {
        val raw = setupDeepLink ?: return@LaunchedEffect
        onConsumeSetupDeepLink()
        val parsed = SetupCodeCodec.decode(raw)
        if (parsed != null) {
            repository.applySetupPayload(parsed)
            Toast.makeText(context, "PC 연동 설정이 적용되었습니다. 동기화를 시작합니다.", Toast.LENGTH_SHORT).show()
            repository.syncNow()
        } else {
            Toast.makeText(context, "유효하지 않은 PlanLog 연결 링크입니다.", Toast.LENGTH_SHORT).show()
        }
    }

    PlanLogTheme {
        when (val screen = currentScreen) {
            is AppScreen.Trips -> {
                TripsScreen(
                    trips = trips,
                    bookmarkCount = bookmarks.size,
                    syncStatus = syncStatus,
                    lastSyncedAt = lastSyncedAt,
                    updateState = updateState,
                    skippedVersionCode = settings.skippedUpdateVersionCode,
                    isGeneratingAi = isGeneratingAi,
                    aiErrorMessage = aiErrorMessage,
                    onOpenTrip = { tripId -> currentScreen = AppScreen.TripDetail(tripId) },
                    onOpenBookmarks = { currentScreen = AppScreen.Bookmarks },
                    onSyncNow = {
                        scope.launch { repository.syncNow() }
                    },
                    onCreateTrip = { title, dest, date, days, travelers, budget, colorIdx, notes ->
                        val created = repository.createTrip(
                            title = title,
                            destination = dest,
                            startDate = date,
                            dayCount = days,
                            travelerCount = travelers,
                            budgetWon = budget,
                            coverColorIndex = colorIdx,
                            notes = notes,
                        )
                        currentScreen = AppScreen.TripDetail(created.id)
                    },
                    onUpdateTrip = { tripId, title, dest, date, days, travelers, budget, colorIdx, notes ->
                        repository.updateTripMeta(tripId, title, dest, date, days, travelers, budget, colorIdx, notes)
                    },
                    onDeleteTrip = { tripId -> repository.deleteTrip(tripId) },
                    onExportTripPdf = { trip -> exportTripAsPdf(trip) },
                    onGenerateAiTrip = { dest, date, days, travelers, themes, extra ->
                        scope.launch {
                            isGeneratingAi = true
                            aiErrorMessage = null
                            val result = aiTripPlannerClient.generateTripPlan(
                                destination = dest,
                                dayCount = days,
                                travelerCount = travelers,
                                themes = themes,
                                extraRequest = extra,
                                customApiKey = settings.customGeminiApiKey,
                            )
                            isGeneratingAi = false
                            result.fold(
                                onSuccess = { generated ->
                                    val created = repository.createTrip(
                                        title = generated.title,
                                        destination = dest,
                                        startDate = date,
                                        dayCount = days,
                                        travelerCount = travelers,
                                        budgetWon = 0L,
                                        coverColorIndex = (trips.size) % 5,
                                        notes = generated.summary,
                                        initialSpots = generated.spots,
                                        initialChecklist = generated.checklist.ifEmpty {
                                            PlanLogRepository.defaultChecklistItems()
                                        },
                                    )
                                    currentScreen = AppScreen.TripDetail(created.id)
                                },
                                onFailure = { err ->
                                    aiErrorMessage = err.message ?: "AI 일정 생성 중 오류가 발생했습니다."
                                },
                            )
                        }
                    },
                    onClearAiError = { aiErrorMessage = null },
                    onOpenSettings = { currentScreen = AppScreen.Settings },
                    onStartUpdate = { updater.startDownloadAndInstall(it) },
                    onRetryInstall = { info, path -> updater.triggerInstallAgain(info, path) },
                    onOpenPermissionSettings = { updater.openUnknownSourcesSettings(context) },
                    onSkipUpdateVersion = { code ->
                        repository.updateSettings { it.copy(skippedUpdateVersionCode = code) }
                    },
                )
            }

            is AppScreen.Bookmarks -> {
                BackHandler { currentScreen = AppScreen.Trips }
                BookmarksScreen(
                    bookmarks = bookmarks,
                    trips = trips,
                    customTourApiKey = settings.customTourApiKey,
                    placeSearchClient = placeSearchClient,
                    onBack = { currentScreen = AppScreen.Trips },
                    onSaveBookmark = { bm ->
                        repository.addBookmark(bm)
                        Toast.makeText(context, "'${bm.name}' 북마크에 저장되었습니다.", Toast.LENGTH_SHORT).show()
                    },
                    onDeleteBookmark = { id -> repository.deleteBookmark(id) },
                    onRenameBookmarkGroup = { oldName, newName ->
                        repository.renameBookmarkGroup(oldName, newName)
                        val msg = if (newName.isBlank()) "'$oldName' 카테고리를 해제했습니다." else "'$oldName' → '$newName' 변경됨"
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    },
                    onAddBookmarkToTrip = { tripId, dayNumber, bm ->
                        repository.upsertSpot(
                            tripId,
                            TravelSpot(
                                dayNumber = dayNumber,
                                title = bm.name,
                                category = bm.category,
                                address = bm.address,
                                latitude = bm.latitude,
                                longitude = bm.longitude,
                                memo = bm.memo,
                                imageUrl = bm.imageUrl,
                                googleMapsUrl = bm.googleMapsUrl,
                                nextTravelMode = settings.defaultTravelMode,
                            ),
                        )
                        Toast.makeText(context, "'${bm.name}'을(를) Day $dayNumber 일정에 추가했습니다.", Toast.LENGTH_SHORT).show()
                    },
                )
            }

            is AppScreen.TripDetail -> {
                BackHandler { currentScreen = AppScreen.Trips }
                val trip = trips.firstOrNull { it.id == screen.tripId }
                if (trip == null) {
                    currentScreen = AppScreen.Trips
                } else {
                    TripDetailScreen(
                        trip = trip,
                        customTourApiKey = settings.customTourApiKey,
                        defaultTravelMode = settings.defaultTravelMode,
                        placeSearchClient = placeSearchClient,
                        bookmarks = bookmarks,
                        onSaveBookmark = { repository.addBookmark(it) },
                        onDeleteBookmark = { repository.deleteBookmark(it) },
                        onBack = { currentScreen = AppScreen.Trips },
                        onUpdateTripMeta = { title, dest, date, days, travelers, budget, colorIdx, notes ->
                            repository.updateTripMeta(trip.id, title, dest, date, days, travelers, budget, colorIdx, notes)
                        },
                        onAddDay = { repository.addDayToTrip(trip.id) },
                        onUpsertSpot = { spot, insertAt -> repository.upsertSpot(trip.id, spot, insertAt) },
                        onDeleteSpot = { spotId -> repository.deleteSpot(trip.id, spotId) },
                        onToggleSpotCompleted = { spotId -> repository.toggleSpotCompleted(trip.id, spotId) },
                        onChangeSpotTravelMode = { spotId, mode -> repository.updateSpotTravelMode(trip.id, spotId, mode) },
                        onMoveSpotOrder = { spotId, up -> repository.moveSpotOrder(trip.id, spotId, up) },
                        onAddChecklistItem = { title -> repository.addChecklistItem(trip.id, title) },
                        onAddRecommendedChecklist = { repository.addRecommendedChecklist(trip.id) },
                        onToggleChecklistItem = { itemId -> repository.toggleChecklistItem(trip.id, itemId) },
                        onDeleteChecklistItem = { itemId -> repository.deleteChecklistItem(trip.id, itemId) },
                        onExportPdf = { exportTripAsPdf(trip) },
                        aiChatHistory = aiChatByTripId[trip.id].orEmpty(),
                        isAiAssisting = isAiAssisting,
                        canUndoAiApply = undoSnapshotByTripId.containsKey(trip.id),
                        onSendAiPrompt = { prompt, focusDay ->
                            val currentHistory = aiChatByTripId[trip.id].orEmpty()
                            val userTurn = AiChatTurn(isUser = true, message = prompt)
                            aiChatByTripId = aiChatByTripId + (trip.id to (currentHistory + userTurn))
                            scope.launch {
                                isAiAssisting = true
                                val latestTrip = repository.getTrip(trip.id) ?: trip
                                val res = aiTripPlannerClient.assistRefineTrip(
                                    currentTrip = latestTrip,
                                    selectedDay = focusDay,
                                    history = currentHistory,
                                    userPrompt = prompt,
                                    customApiKey = settings.customGeminiApiKey,
                                )
                                isAiAssisting = false
                                val aiTurn = res.fold(
                                    onSuccess = { assist ->
                                        AiChatTurn(
                                            isUser = false,
                                            message = assist.reply,
                                            proposal = assist.proposal,
                                        )
                                    },
                                    onFailure = { err ->
                                        AiChatTurn(
                                            isUser = false,
                                            message = "요청 처리 중 오류가 발생했습니다: ${err.message ?: "알 수 없는 오류"}",
                                        )
                                    },
                                )
                                val latestHistory = aiChatByTripId[trip.id].orEmpty()
                                aiChatByTripId = aiChatByTripId + (trip.id to (latestHistory + aiTurn))
                            }
                        },
                        onApplyAiProposal = { turnId, proposal ->
                            val prevSnapshot = repository.applyAiRevision(trip.id, proposal)
                            if (prevSnapshot != null) {
                                undoSnapshotByTripId = undoSnapshotByTripId + (trip.id to prevSnapshot)
                            }
                            val updatedTurns = aiChatByTripId[trip.id].orEmpty().map {
                                if (it.id == turnId) it.copy(isApplied = true) else it
                            }
                            aiChatByTripId = aiChatByTripId + (trip.id to updatedTurns)
                            Toast.makeText(context, "AI 수정안이 일정에 적용되었습니다.", Toast.LENGTH_SHORT).show()
                        },
                        onUndoAiApply = {
                            val prev = undoSnapshotByTripId[trip.id]
                            if (prev != null) {
                                repository.restoreTripSnapshot(prev)
                                undoSnapshotByTripId = undoSnapshotByTripId - trip.id
                                Toast.makeText(context, "AI 적용 직전 일정으로 되돌렸습니다.", Toast.LENGTH_SHORT).show()
                            }
                        },
                    )
                }
            }

            is AppScreen.Settings -> {
                BackHandler { currentScreen = AppScreen.Trips }
                SettingsScreen(
                    settings = settings,
                    syncStatus = syncStatus,
                    repository = repository,
                    updateState = updateState,
                    onBack = { currentScreen = AppScreen.Trips },
                    onCheckUpdate = { updater.checkForUpdate(silentIfUpToDate = false) },
                    onStartUpdate = { updater.startDownloadAndInstall(it) },
                    onRetryInstall = { info, path -> updater.triggerInstallAgain(info, path) },
                    onOpenPermissionSettings = { updater.openUnknownSourcesSettings(context) },
                    onUpdateSettings = { repository.updateSettings(it) },
                    onExportJson = { repository.exportTripsJson() },
                    onImportJson = { repository.importTripsJson(it) },
                    onResetData = { repository.resetAllData() },
                )
            }
        }

        parsedSharedPlace?.let { shared ->
            val existingBookmarkGroups = remember(bookmarks) {
                bookmarks.map { it.groupName.trim() }.filter { it.isNotEmpty() }.distinct().sortedBy { it.lowercase() }
            }
            SharedPlaceImportDialog(
                shared = shared,
                trips = trips,
                existingBookmarkGroups = existingBookmarkGroups,
                onDismiss = { parsedSharedPlace = null },
                onImport = { targetTripId, dayNum, customTitle, customAddress ->
                    val spot = TravelSpot(
                        dayNumber = dayNum,
                        title = customTitle.ifBlank { shared.title },
                        category = SpotCategory.SIGHTSEEING,
                        address = customAddress.trim().ifBlank { shared.address },
                        latitude = shared.latitude,
                        longitude = shared.longitude,
                        googleMapsUrl = shared.sourceUrl,
                        memo = "Google Maps에서 공유됨",
                        nextTravelMode = settings.defaultTravelMode,
                    )
                    repository.upsertSpot(targetTripId, spot)
                    parsedSharedPlace = null
                    currentScreen = AppScreen.TripDetail(targetTripId)
                },
                onSaveToBookmark = { customTitle, customAddress, groupName ->
                    val bm = SavedPlaceBookmark(
                        name = customTitle.ifBlank { shared.title },
                        category = SpotCategory.SIGHTSEEING,
                        groupName = groupName.trim(),
                        address = customAddress.trim().ifBlank { shared.address },
                        latitude = shared.latitude,
                        longitude = shared.longitude,
                        googleMapsUrl = shared.sourceUrl,
                        memo = "Google Maps에서 공유됨",
                    )
                    repository.addBookmark(bm)
                    parsedSharedPlace = null
                    Toast.makeText(context, "'${bm.name}' 북마크에 저장되었습니다.", Toast.LENGTH_SHORT).show()
                    currentScreen = AppScreen.Bookmarks
                },
            )
        }

        if (isExportingPdf) {
            AlertDialog(
                onDismissRequest = {},
                title = { Text("일정표 PDF 생성 중", fontWeight = FontWeight.Bold) },
                text = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                        Text("일차별 동선 지도와 함께 A4 일정표 PDF를 만들고 있어요...")
                    }
                },
                confirmButton = {},
            )
        }

        pdfExportResult?.let { (tripTitle, result) ->
            val kbText = String.format(java.util.Locale.US, "%.1f KB", result.fileSizeBytes / 1024.0)
            AlertDialog(
                onDismissRequest = { pdfExportResult = null },
                title = { Text("PDF 내려받기 완료", fontWeight = FontWeight.Bold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "저장 위치: ${result.savedLocationLabel}",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "총 ${result.pageCount}페이지 · $kbText",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            OutlinedButton(
                                onClick = { TripPdfExporter.sharePdf(context, result.shareFilePath, tripTitle) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("공유")
                            }
                            Button(
                                onClick = { TripPdfExporter.openPdf(context, result.shareFilePath) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("PDF 열기")
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { pdfExportResult = null }) {
                        Text("닫기")
                    }
                },
            )
        }

        pdfExportError?.let { errMsg ->
            AlertDialog(
                onDismissRequest = { pdfExportError = null },
                title = { Text("PDF 내려받기 실패", fontWeight = FontWeight.Bold) },
                text = { Text(errMsg) },
                confirmButton = {
                    TextButton(onClick = { pdfExportError = null }) {
                        Text("확인")
                    }
                },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SharedPlaceImportDialog(
    shared: ParsedGoogleMapsPlace,
    trips: List<com.kkubunge.planlog.model.TripPlan>,
    existingBookmarkGroups: List<String>,
    onDismiss: () -> Unit,
    onImport: (tripId: String, dayNumber: Int, title: String, address: String) -> Unit,
    onSaveToBookmark: (title: String, address: String, groupName: String) -> Unit,
) {
    var title by remember(shared) { mutableStateOf(shared.title) }
    var address by remember(shared) { mutableStateOf(shared.address) }
    var bookmarkGroup by remember(shared) { mutableStateOf("") }
    var selectedTripId by remember(trips) { mutableStateOf(trips.firstOrNull()?.id.orEmpty()) }
    val selectedTrip = trips.firstOrNull { it.id == selectedTripId }
    var selectedDay by remember(selectedTripId) { mutableIntStateOf(1) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("구글 지도 장소 가져오기", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("장소 이름") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    label = { Text("주소") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = bookmarkGroup,
                    onValueChange = { bookmarkGroup = it },
                    label = { Text("북마크 카테고리 (선택, 예: 제주도)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (existingBookmarkGroups.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        existingBookmarkGroups.take(6).forEach { g ->
                            FilterChip(
                                selected = bookmarkGroup.trim() == g,
                                onClick = { bookmarkGroup = if (bookmarkGroup.trim() == g) "" else g },
                                label = { Text(g) },
                            )
                        }
                    }
                }
                if (shared.latitude != null && shared.longitude != null) {
                    Text(
                        text = String.format(java.util.Locale.US, "좌표 인식됨: %.5f, %.5f", shared.latitude, shared.longitude),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
                if (trips.isEmpty()) {
                    Text("먼저 여행을 하나 생성해 주세요.", style = MaterialTheme.typography.bodySmall)
                } else {
                    Text("추가할 여행 선택", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        trips.forEach { t ->
                            FilterChip(
                                selected = t.id == selectedTripId,
                                onClick = {
                                    selectedTripId = t.id
                                    selectedDay = 1
                                },
                                label = { Text(t.title) },
                            )
                        }
                    }
                    if (selectedTrip != null) {
                        Text("일차 선택", style = MaterialTheme.typography.labelMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (d in 1..selectedTrip.dayCount) {
                                FilterChip(
                                    selected = d == selectedDay,
                                    onClick = { selectedDay = d },
                                    label = { Text("Day $d") },
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    enabled = title.trim().isNotEmpty(),
                    onClick = { onSaveToBookmark(title.trim(), address.trim(), bookmarkGroup.trim()) },
                ) {
                    Text("북마크 저장")
                }
                Button(
                    enabled = selectedTrip != null && title.trim().isNotEmpty(),
                    onClick = { onImport(selectedTripId, selectedDay, title.trim(), address.trim()) },
                ) {
                    Text("일정에 추가")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("취소") }
        },
    )
}

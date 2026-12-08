package com.kkubunge.planlog.ui.trips

import android.app.DatePickerDialog
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FlightTakeoff
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kkubunge.planlog.maps.GoogleMapsHelper
import com.kkubunge.planlog.model.PlaceSearchResult
import com.kkubunge.planlog.model.SavedPlaceBookmark
import com.kkubunge.planlog.model.SpotCategory
import com.kkubunge.planlog.model.SyncStatus
import com.kkubunge.planlog.model.TravelSpot
import com.kkubunge.planlog.model.TripPlan
import com.kkubunge.planlog.network.PlaceSearchClient
import com.kkubunge.planlog.ui.components.UpdateBannerCard
import com.kkubunge.planlog.ui.theme.TripCoverColors
import com.kkubunge.planlog.update.RemoteVersionInfo
import com.kkubunge.planlog.update.UpdateUiState
import com.kkubunge.planlog.util.TripDateUtils
import kotlinx.coroutines.launch
import java.util.Calendar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TripsScreen(
    trips: List<TripPlan>,
    bookmarks: List<SavedPlaceBookmark>,
    customTourApiKey: String,
    placeSearchClient: PlaceSearchClient,
    syncStatus: SyncStatus,
    lastSyncedAt: Long,
    updateState: UpdateUiState,
    skippedVersionCode: Int,
    isGeneratingAi: Boolean,
    aiErrorMessage: String?,
    onOpenTrip: (String) -> Unit,
    onSyncNow: () -> Unit,
    onSaveBookmark: (SavedPlaceBookmark) -> Unit,
    onDeleteBookmark: (String) -> Unit,
    onCreateTrip: (
        title: String,
        destination: String,
        startDate: String,
        dayCount: Int,
        travelerCount: Int,
        budgetWon: Long,
        coverColorIndex: Int,
        notes: String,
    ) -> Unit,
    onUpdateTrip: (
        tripId: String,
        title: String,
        destination: String,
        startDate: String,
        dayCount: Int,
        travelerCount: Int,
        budgetWon: Long,
        coverColorIndex: Int,
        notes: String,
    ) -> Unit,
    onDeleteTrip: (String) -> Unit,
    onExportTripPdf: (TripPlan) -> Unit,
    onGenerateAiTrip: (
        destination: String,
        startDate: String,
        dayCount: Int,
        travelerCount: Int,
        themes: List<String>,
        extraRequest: String,
    ) -> Unit,
    onClearAiError: () -> Unit,
    onOpenSettings: () -> Unit,
    onStartUpdate: (RemoteVersionInfo) -> Unit,
    onRetryInstall: (RemoteVersionInfo, String) -> Unit,
    onOpenPermissionSettings: () -> Unit,
    onSkipUpdateVersion: (Int) -> Unit,
) {
    var showCreateDialog by remember { mutableStateOf(false) }
    var editingTrip by remember { mutableStateOf<TripPlan?>(null) }
    var deletingTrip by remember { mutableStateOf<TripPlan?>(null) }
    var showAiDialog by remember { mutableStateOf(false) }
    var showBookmarkManager by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.FlightTakeoff,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = "PlanLog",
                            fontWeight = FontWeight.ExtraBold,
                        )
                    }
                },
                actions = {
                    val isSyncing = syncStatus is SyncStatus.Syncing
                    IconButton(
                        enabled = !isSyncing,
                        onClick = {
                            if (syncStatus is SyncStatus.NeedsConfig) {
                                onOpenSettings()
                            } else {
                                onSyncNow()
                            }
                        },
                    ) {
                        if (isSyncing) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.Sync, contentDescription = "PC 동기화")
                        }
                    }
                    IconButton(onClick = { showBookmarkManager = true }) {
                        Icon(Icons.Default.Bookmarks, contentDescription = "장소 북마크")
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Default.Settings, contentDescription = "설정")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showCreateDialog = true },
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("새 여행 만들기") },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                UpdateBannerCard(
                    updateState = updateState,
                    skippedVersionCode = skippedVersionCode,
                    onStartUpdate = onStartUpdate,
                    onRetryInstall = onRetryInstall,
                    onOpenPermissionSettings = onOpenPermissionSettings,
                    onSkipVersion = onSkipUpdateVersion,
                )
            }

            item {
                HeroPlannerCard(
                    tripCount = trips.size,
                    totalSpots = trips.sumOf { it.spots.size },
                    isGeneratingAi = isGeneratingAi,
                    onOpenAiGenerator = { showAiDialog = true },
                    onCreateTrip = { showCreateDialog = true },
                )
            }

            item {
                SyncStatusBanner(
                    syncStatus = syncStatus,
                    lastSyncedAt = lastSyncedAt,
                    onSyncNow = onSyncNow,
                    onOpenSettings = onOpenSettings,
                )
            }

            if (trips.isEmpty()) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(28.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Place,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(36.dp),
                            )
                            Text(
                                text = "아직 등록된 여행이 없어요",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "새 여행을 직접 만들거나 AI 일정 추천으로 데일리 코스를 바로 시작해 보세요.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                items(trips, key = { it.id }) { trip ->
                    TripCard(
                        trip = trip,
                        onClick = { onOpenTrip(trip.id) },
                        onExportPdf = { onExportTripPdf(trip) },
                        onEdit = { editingTrip = trip },
                        onDelete = { deletingTrip = trip },
                    )
                }
            }
        }
    }

    if (showCreateDialog) {
        TripEditorDialog(
            initialTrip = null,
            onDismiss = { showCreateDialog = false },
            onSave = { title, dest, date, days, travelers, budget, colorIdx, notes ->
                onCreateTrip(title, dest, date, days, travelers, budget, colorIdx, notes)
                showCreateDialog = false
            },
        )
    }

    editingTrip?.let { target ->
        TripEditorDialog(
            initialTrip = target,
            onDismiss = { editingTrip = null },
            onSave = { title, dest, date, days, travelers, budget, colorIdx, notes ->
                onUpdateTrip(target.id, title, dest, date, days, travelers, budget, colorIdx, notes)
                editingTrip = null
            },
        )
    }

    deletingTrip?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingTrip = null },
            title = { Text("여행 일정 삭제") },
            text = { Text("'${target.title}' 일정과 등록된 장소(${target.spots.size}곳)를 삭제할까요?") },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteTrip(target.id)
                        deletingTrip = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) {
                    Text("삭제")
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingTrip = null }) {
                    Text("취소")
                }
            },
        )
    }

    if (showAiDialog) {
        AiTripGeneratorDialog(
            isGenerating = isGeneratingAi,
            errorMessage = aiErrorMessage,
            onDismiss = {
                onClearAiError()
                showAiDialog = false
            },
            onGenerate = { dest, date, days, travelers, themes, extra ->
                onGenerateAiTrip(dest, date, days, travelers, themes, extra)
            },
        )
    }

    if (showBookmarkManager) {
        BookmarkManagerDialog(
            bookmarks = bookmarks,
            customTourApiKey = customTourApiKey,
            placeSearchClient = placeSearchClient,
            onSaveBookmark = onSaveBookmark,
            onDeleteBookmark = onDeleteBookmark,
            onDismiss = { showBookmarkManager = false },
        )
    }
}

@Composable
private fun BookmarkManagerDialog(
    bookmarks: List<SavedPlaceBookmark>,
    customTourApiKey: String,
    placeSearchClient: PlaceSearchClient,
    onSaveBookmark: (SavedPlaceBookmark) -> Unit,
    onDeleteBookmark: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var searchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<PlaceSearchResult>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }
    var manualName by remember { mutableStateOf("") }
    var manualAddress by remember { mutableStateOf("") }

    fun runPlaceSearch() {
        val q = searchQuery.trim()
        if (q.length < 2) return
        scope.launch {
            isSearching = true
            searchResults = placeSearchClient.searchPlaces(q, customTourApiKey)
            isSearching = false
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("저장된 장소 북마크 (${bookmarks.size})", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    label = { Text("장소 검색해서 북마크 추가") },
                    singleLine = true,
                    trailingIcon = {
                        if (isSearching) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            IconButton(onClick = { runPlaceSearch() }) {
                                Icon(Icons.Default.Search, contentDescription = "검색")
                            }
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { runPlaceSearch() }),
                    modifier = Modifier.fillMaxWidth(),
                )

                if (searchResults.isNotEmpty()) {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp),
                    ) {
                        items(searchResults.take(5)) { item ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onSaveBookmark(
                                            SavedPlaceBookmark(
                                                name = item.name,
                                                category = item.category,
                                                address = item.address,
                                                latitude = item.latitude,
                                                longitude = item.longitude,
                                                imageUrl = item.imageUrl,
                                            ),
                                        )
                                        searchResults = emptyList()
                                        searchQuery = ""
                                    },
                            ) {
                                Column(modifier = Modifier.padding(8.dp)) {
                                    Text("+ ${item.name} (${item.source})", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                    if (item.address.isNotBlank()) {
                                        Text(item.address, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = manualName,
                        onValueChange = { manualName = it },
                        label = { Text("직접 이름") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        enabled = manualName.trim().isNotEmpty(),
                        onClick = {
                            onSaveBookmark(
                                SavedPlaceBookmark(
                                    name = manualName.trim(),
                                    category = SpotCategory.SIGHTSEEING,
                                    address = manualAddress.trim(),
                                ),
                            )
                            manualName = ""
                            manualAddress = ""
                        },
                    ) { Text("저장") }
                }

                if (bookmarks.isEmpty()) {
                    Text("아직 저장된 장소 북마크가 없습니다.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp),
                    ) {
                        items(bookmarks, key = { it.id }) { bm ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.padding(10.dp),
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(bm.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                                        if (bm.address.isNotBlank()) {
                                            Text(
                                                bm.address,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    Row {
                                        IconButton(
                                            onClick = {
                                                GoogleMapsHelper.openSpot(
                                                    context,
                                                    TravelSpot(
                                                        title = bm.name,
                                                        address = bm.address,
                                                        latitude = bm.latitude,
                                                        longitude = bm.longitude,
                                                        googleMapsUrl = bm.googleMapsUrl,
                                                    ),
                                                )
                                            },
                                            modifier = Modifier.size(30.dp),
                                        ) {
                                            Icon(Icons.Default.OpenInNew, contentDescription = "구글맵", modifier = Modifier.size(16.dp))
                                        }
                                        IconButton(onClick = { onDeleteBookmark(bm.id) }, modifier = Modifier.size(30.dp)) {
                                            Icon(Icons.Default.DeleteOutline, contentDescription = "삭제", modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("닫기") }
        },
    )
}

@Composable
private fun SyncStatusBanner(
    syncStatus: SyncStatus,
    lastSyncedAt: Long,
    onSyncNow: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val isSyncing = syncStatus is SyncStatus.Syncing
    val label = when (syncStatus) {
        is SyncStatus.NeedsConfig -> "PC와 실시간 연동하기 · 눌러서 GitHub 연결"
        is SyncStatus.Syncing -> syncStatus.message
        is SyncStatus.Error -> "동기화 오류: ${syncStatus.message}"
        is SyncStatus.Success -> {
            val timeStr = java.text.SimpleDateFormat("HH:mm", java.util.Locale.KOREA)
                .format(java.util.Date(syncStatus.syncedAtMillis))
            "PC 연동됨 · 최근 동기화 $timeStr (${syncStatus.tripCount}건)"
        }
        is SyncStatus.Idle -> {
            if (lastSyncedAt > 0L) {
                val timeStr = java.text.SimpleDateFormat("HH:mm", java.util.Locale.KOREA)
                    .format(java.util.Date(lastSyncedAt))
                "PC 연동됨 · 최근 동기화 $timeStr"
            } else {
                "PC 연동 준비됨 · 눌러서 동기화"
            }
        }
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = when (syncStatus) {
            is SyncStatus.Error -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
            is SyncStatus.NeedsConfig -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
            else -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        },
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                if (syncStatus is SyncStatus.NeedsConfig) onOpenSettings() else onSyncNow()
            },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                if (isSyncing) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Icon(
                        imageVector = Icons.Default.Sync,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = if (syncStatus is SyncStatus.NeedsConfig) "연결" else "동기화",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun HeroPlannerCard(
    tripCount: Int,
    totalSpots: Int,
    isGeneratingAi: Boolean,
    onOpenAiGenerator: () -> Unit,
    onCreateTrip: () -> Unit,
) {
    ElevatedCard(
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(
                        colors = listOf(Color(0xFF154E7A), Color(0xFF1D6FA5), Color(0xFF2A9D8F)),
                    ),
                )
                .padding(18.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "내 손안의 데일리 여행 보드",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
                Text(
                    text = "현재 ${tripCount}개의 여행 · 총 ${totalSpots}곳의 장소가 계획되어 있어요.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.88f),
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Button(
                        onClick = onOpenAiGenerator,
                        enabled = !isGeneratingAi,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color.White,
                            contentColor = Color(0xFF154E7A),
                        ),
                        modifier = Modifier.weight(1f),
                    ) {
                        if (isGeneratingAi) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("AI 생성 중...", fontWeight = FontWeight.Bold)
                        } else {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("AI 일정 만들기", fontWeight = FontWeight.Bold)
                        }
                    }
                    OutlinedButton(
                        onClick = onCreateTrip,
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.7f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                    ) {
                        Text("직접 작성")
                    }
                }
            }
        }
    }
}

@Composable
private fun TripCard(
    trip: TripPlan,
    onClick: () -> Unit,
    onExportPdf: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val coverColor = TripCoverColors[trip.coverColorIndex.coerceIn(0, TripCoverColors.lastIndex)]
    val dDay = TripDateUtils.formatDDay(trip.startDate, trip.dayCount)

    ElevatedCard(
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(coverColor)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Surface(
                            color = Color.White.copy(alpha = 0.22f),
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Text(
                                text = dDay,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                        Text(
                            text = trip.destination,
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.92f),
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row {
                        IconButton(onClick = onExportPdf, modifier = Modifier.size(30.dp)) {
                            Icon(
                                imageVector = Icons.Default.PictureAsPdf,
                                contentDescription = "일정 PDF 내려받기",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        IconButton(onClick = onEdit, modifier = Modifier.size(30.dp)) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = "여행 수정",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        IconButton(onClick = onDelete, modifier = Modifier.size(30.dp)) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = "여행 삭제",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = trip.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.CalendarMonth,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = TripDateUtils.formatTripPeriod(trip.startDate, trip.dayCount),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "장소 ${trip.spots.size}곳",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "인원 ${trip.travelerCount}명",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (trip.totalEstimatedCostWon > 0L) {
                        Text(
                            text = "예상 ${TripDateUtils.formatCompactWon(trip.totalEstimatedCostWon)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.secondary,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun TripEditorDialog(
    initialTrip: TripPlan?,
    onDismiss: () -> Unit,
    onSave: (
        title: String,
        destination: String,
        startDate: String,
        dayCount: Int,
        travelerCount: Int,
        budgetWon: Long,
        coverColorIndex: Int,
        notes: String,
    ) -> Unit,
) {
    val context = LocalContext.current
    var title by remember { mutableStateOf(initialTrip?.title ?: "") }
    var destination by remember { mutableStateOf(initialTrip?.destination ?: "") }
    var startDate by remember { mutableStateOf(initialTrip?.startDate ?: TripDateUtils.todayIso()) }
    var dayCount by remember { mutableIntStateOf(initialTrip?.dayCount ?: 3) }
    var travelerCount by remember { mutableIntStateOf(initialTrip?.travelerCount ?: 2) }
    var budgetText by remember {
        mutableStateOf(if ((initialTrip?.budgetWon ?: 0L) > 0L) initialTrip!!.budgetWon.toString() else "")
    }
    var coverColorIndex by remember { mutableIntStateOf(initialTrip?.coverColorIndex ?: 0) }
    var notes by remember { mutableStateOf(initialTrip?.notes ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initialTrip == null) "새 여행 만들기" else "여행 정보 수정", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("여행 제목 (예: 부산 2박 3일 먹방)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = destination,
                    onValueChange = { destination = it },
                    label = { Text("목적지 (예: 부산, 도쿄, 제주)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column {
                        Text("출발일", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(TripDateUtils.formatFullDate(startDate), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(onClick = {
                        val cal = TripDateUtils.parseCalendar(startDate) ?: Calendar.getInstance()
                        DatePickerDialog(
                            context,
                            { _, y, m, d ->
                                startDate = String.format(java.util.Locale.US, "%04d-%02d-%02d", y, m + 1, d)
                            },
                            cal.get(Calendar.YEAR),
                            cal.get(Calendar.MONTH),
                            cal.get(Calendar.DAY_OF_MONTH),
                        ).show()
                    }) {
                        Text("날짜 선택")
                    }
                }

                StepperRow(
                    label = "여행 일수",
                    valueText = "${dayCount}일 (${(dayCount - 1).coerceAtLeast(0)}박 ${dayCount}일)",
                    onMinus = { if (dayCount > 1) dayCount-- },
                    onPlus = { if (dayCount < 21) dayCount++ },
                )

                StepperRow(
                    label = "여행 인원",
                    valueText = "${travelerCount}명",
                    onMinus = { if (travelerCount > 1) travelerCount-- },
                    onPlus = { if (travelerCount < 20) travelerCount++ },
                )

                OutlinedTextField(
                    value = budgetText,
                    onValueChange = { budgetText = it.filter { ch -> ch.isDigit() } },
                    label = { Text("총 목표 예산 (원, 선택)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("커버 컬러", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TripCoverColors.forEachIndexed { idx, color ->
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(color)
                                    .border(
                                        width = if (idx == coverColorIndex) 3.dp else 0.dp,
                                        color = if (idx == coverColorIndex) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                                        shape = CircleShape,
                                    )
                                    .clickable { coverColorIndex = idx },
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("여행 메모") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val safeDest = destination.trim().ifBlank { "여행지" }
                    val safeTitle = title.trim().ifBlank { "$safeDest ${dayCount}일 여행" }
                    onSave(
                        safeTitle,
                        safeDest,
                        startDate,
                        dayCount,
                        travelerCount,
                        budgetText.toLongOrNull() ?: 0L,
                        coverColorIndex,
                        notes,
                    )
                },
            ) {
                Text("저장")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("취소")
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiTripGeneratorDialog(
    isGenerating: Boolean,
    errorMessage: String?,
    onDismiss: () -> Unit,
    onGenerate: (
        destination: String,
        startDate: String,
        dayCount: Int,
        travelerCount: Int,
        themes: List<String>,
        extraRequest: String,
    ) -> Unit,
) {
    val context = LocalContext.current
    var destination by remember { mutableStateOf("") }
    var startDate by remember { mutableStateOf(TripDateUtils.todayIso()) }
    var dayCount by remember { mutableIntStateOf(3) }
    var travelerCount by remember { mutableIntStateOf(2) }
    val selectedThemes = remember { mutableStateListOf("맛집 투어", "인기 명소") }
    var extraRequest by remember { mutableStateOf("") }

    val themeOptions = listOf("인기 명소", "맛집 투어", "감성 카페", "자연 힐링", "쇼핑", "가족 여행", "커플 데이트")

    AlertDialog(
        onDismissRequest = { if (!isGenerating) onDismiss() },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("AI 데일리 일정 자동 생성", fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = destination,
                    onValueChange = { destination = it },
                    label = { Text("어디로 떠나시나요? (예: 강릉, 오사카, 경주)") },
                    singleLine = true,
                    enabled = !isGenerating,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("출발일: ${TripDateUtils.formatFullDate(startDate)}", style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(
                        enabled = !isGenerating,
                        onClick = {
                            val cal = TripDateUtils.parseCalendar(startDate) ?: Calendar.getInstance()
                            DatePickerDialog(
                                context,
                                { _, y, m, d ->
                                    startDate = String.format(java.util.Locale.US, "%04d-%02d-%02d", y, m + 1, d)
                                },
                                cal.get(Calendar.YEAR),
                                cal.get(Calendar.MONTH),
                                cal.get(Calendar.DAY_OF_MONTH),
                            ).show()
                        },
                    ) {
                        Text("날짜 변경")
                    }
                }
                StepperRow(
                    label = "일정 길이",
                    valueText = "${dayCount}일",
                    onMinus = { if (!isGenerating && dayCount > 1) dayCount-- },
                    onPlus = { if (!isGenerating && dayCount < 10) dayCount++ },
                )
                StepperRow(
                    label = "인원",
                    valueText = "${travelerCount}명",
                    onMinus = { if (!isGenerating && travelerCount > 1) travelerCount-- },
                    onPlus = { if (!isGenerating && travelerCount < 15) travelerCount++ },
                )

                Text("여행 테마", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    themeOptions.forEach { theme ->
                        val selected = theme in selectedThemes
                        FilterChip(
                            selected = selected,
                            enabled = !isGenerating,
                            onClick = {
                                if (selected) selectedThemes.remove(theme) else selectedThemes.add(theme)
                            },
                            label = { Text(theme) },
                        )
                    }
                }

                OutlinedTextField(
                    value = extraRequest,
                    onValueChange = { extraRequest = it },
                    label = { Text("추가 요청 (예: 뚜벅이, 아이 동반, 숙소 근처)") },
                    maxLines = 2,
                    enabled = !isGenerating,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (!errorMessage.isNullOrBlank()) {
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !isGenerating && destination.trim().isNotEmpty(),
                onClick = {
                    onGenerate(
                        destination.trim(),
                        startDate,
                        dayCount,
                        travelerCount,
                        selectedThemes.toList(),
                        extraRequest.trim(),
                    )
                },
            ) {
                if (isGenerating) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("생성 중...")
                } else {
                    Text("일정 생성하기")
                }
            }
        },
        dismissButton = {
            TextButton(enabled = !isGenerating, onClick = onDismiss) {
                Text("닫기")
            }
        },
    )
}

@Composable
private fun StepperRow(
    label: String,
    valueText: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            IconButton(onClick = onMinus, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Default.Remove, contentDescription = "감소")
            }
            Text(valueText, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
            IconButton(onClick = onPlus, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Default.Add, contentDescription = "증가")
            }
        }
    }
}

package com.kkubunge.planlog.ui.detail

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.kkubunge.planlog.maps.GoogleMapsHelper
import com.kkubunge.planlog.maps.GoogleMapsLinkParser
import com.kkubunge.planlog.model.ChecklistItem
import com.kkubunge.planlog.model.SavedPlaceBookmark
import com.kkubunge.planlog.model.TravelSpot
import com.kkubunge.planlog.model.TripPlan
import com.kkubunge.planlog.network.AiChatTurn
import com.kkubunge.planlog.network.AiTripRevisionProposal
import com.kkubunge.planlog.network.PlaceSearchClient
import com.kkubunge.planlog.ui.components.PlanLogMapView
import com.kkubunge.planlog.ui.editor.SpotEditorSheet
import com.kkubunge.planlog.ui.trips.TripEditorDialog
import com.kkubunge.planlog.util.GeoDistanceUtils
import com.kkubunge.planlog.util.MemoImageCompressor
import com.kkubunge.planlog.util.TripDateUtils
import kotlinx.coroutines.launch

private enum class DetailSubTab(val label: String) {
    TIMELINE("일정"),
    MAP("지도"),
    BUDGET_CHECKLIST("경비·준비물"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TripDetailScreen(
    trip: TripPlan,
    customTourApiKey: String,
    defaultTravelMode: String = "transit",
    placeSearchClient: PlaceSearchClient,
    bookmarks: List<SavedPlaceBookmark>,
    onSaveBookmark: (SavedPlaceBookmark) -> Unit,
    onDeleteBookmark: (String) -> Unit,
    onBack: () -> Unit,
    onUpdateTripMeta: (
        title: String,
        destination: String,
        startDate: String,
        dayCount: Int,
        travelerCount: Int,
        budgetWon: Long,
        coverColorIndex: Int,
        notes: String,
    ) -> Unit,
    onAddDay: () -> Unit,
    onUpsertSpot: (TravelSpot, Int?) -> Unit,
    onDeleteSpot: (String) -> Unit,
    onToggleSpotCompleted: (String) -> Unit,
    onChangeSpotTravelMode: (String, String) -> Unit,
    onMoveSpotOrder: (String, Boolean) -> Unit,
    onAddChecklistItem: (String) -> Unit,
    onAddRecommendedChecklist: () -> Unit,
    onToggleChecklistItem: (String) -> Unit,
    onDeleteChecklistItem: (String) -> Unit,
    onExportPdf: () -> Unit,
    aiChatHistory: List<AiChatTurn>,
    isAiAssisting: Boolean,
    canUndoAiApply: Boolean,
    onSendAiPrompt: (String, Int) -> Unit,
    onApplyAiProposal: (String, AiTripRevisionProposal) -> Unit,
    onUndoAiApply: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // 0 = 전체 일차, 1..dayCount = 특정 일차
    var selectedDay by remember(trip.id) { mutableIntStateOf(if (trip.dayCount >= 1) 1 else 0) }
    var currentTab by remember(trip.id) { mutableStateOf(DetailSubTab.TIMELINE) }
    var showInlineMap by remember { mutableStateOf(true) }
    var showEditTripDialog by remember { mutableStateOf(false) }
    var editingSpot by remember { mutableStateOf<TravelSpot?>(null) }
    var deletingSpot by remember { mutableStateOf<TravelSpot?>(null) }
    var showAddSpotSheet by remember { mutableStateOf(false) }
    var insertAtOrderIndex by remember { mutableStateOf<Int?>(null) }
    var previewPhotoDataUrl by remember { mutableStateOf<String?>(null) }
    var showAiAssistant by remember { mutableStateOf(false) }

    val pageCount = trip.dayCount.coerceAtLeast(1) + 1
    val pagerState = rememberPagerState(
        initialPage = selectedDay.coerceIn(0, pageCount - 1),
        pageCount = { pageCount },
    )

    LaunchedEffect(pagerState.settledPage) {
        if (selectedDay != pagerState.settledPage) {
            selectedDay = pagerState.settledPage
        }
    }

    LaunchedEffect(selectedDay, pageCount) {
        val target = selectedDay.coerceIn(0, pageCount - 1)
        if (pagerState.currentPage != target) {
            pagerState.animateScrollToPage(target)
        }
    }

    val displayedSpots = remember(trip, selectedDay) {
        if (selectedDay == 0) {
            (1..trip.dayCount).flatMap { day -> trip.spotsForDay(day) }
        } else {
            trip.spotsForDay(selectedDay)
        }
    }

    // 주소나 구글맵 링크는 있는데 좌표가 비어 있는 장소(예: 공유 단축 링크)를 자동으로 지오코딩해 지도에 즉시 반영
    val attemptedCoordResolveKeys = remember(trip.id) { mutableSetOf<String>() }
    val missingCoordSignature = remember(trip.spots) {
        trip.spots
            .filter { !it.hasCoordinates && (it.address.isNotBlank() || it.googleMapsUrl.isNotBlank() || it.title.isNotBlank()) }
            .map { "${it.id}|${it.title}|${it.address}|${it.googleMapsUrl}" }
    }
    LaunchedEffect(trip.id, missingCoordSignature) {
        val candidates = trip.spots.filter {
            !it.hasCoordinates && (it.address.isNotBlank() || it.googleMapsUrl.isNotBlank() || it.title.isNotBlank())
        }
        for (spot in candidates) {
            val attemptKey = "${spot.id}|${spot.title}|${spot.address}|${spot.googleMapsUrl}"
            if (!attemptedCoordResolveKeys.add(attemptKey)) continue

            var resolvedLatLng: Pair<Double, Double>? = null
            if (spot.googleMapsUrl.isNotBlank()) {
                val parsed = runCatching { GoogleMapsLinkParser.parseSharedText(spot.googleMapsUrl) }.getOrNull()
                if (parsed?.latitude != null && parsed.longitude != null) {
                    resolvedLatLng = parsed.latitude to parsed.longitude
                }
            }
            if (resolvedLatLng == null) {
                resolvedLatLng = runCatching {
                    placeSearchClient.geocodeCoordinates(spot.title, spot.address)
                }.getOrNull()
            }
            if (resolvedLatLng != null) {
                onUpsertSpot(
                    spot.copy(
                        latitude = resolvedLatLng.first,
                        longitude = resolvedLatLng.second,
                    ),
                    null,
                )
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "뒤로")
                    }
                },
                title = {
                    Column {
                        Text(
                            text = trip.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${trip.destination} · ${TripDateUtils.formatTripPeriod(trip.startDate, trip.dayCount)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showAiAssistant = true }) {
                        Icon(
                            Icons.Default.AutoAwesome,
                            contentDescription = "AI 일정 도우미",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    IconButton(
                        onClick = {
                            insertAtOrderIndex = null
                            editingSpot = null
                            showAddSpotSheet = true
                        },
                    ) {
                        Icon(
                            Icons.Default.Add,
                            contentDescription = "장소 추가",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    IconButton(onClick = onExportPdf) {
                        Icon(
                            Icons.Default.PictureAsPdf,
                            contentDescription = "일정 PDF 내려받기",
                            tint = MaterialTheme.colorScheme.secondary,
                        )
                    }
                    IconButton(
                        onClick = {
                            val firstMode = displayedSpots.firstOrNull()?.nextTravelMode ?: "transit"
                            GoogleMapsHelper.openDayRoute(context, displayedSpots, firstMode)
                        },
                    ) {
                        Icon(Icons.Default.Route, contentDescription = "구글맵 전체 경로", tint = MaterialTheme.colorScheme.primary)
                    }
                    IconButton(onClick = { showEditTripDialog = true }) {
                        Icon(Icons.Default.Edit, contentDescription = "여행 정보 수정")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = currentTab == DetailSubTab.TIMELINE,
                    onClick = { currentTab = DetailSubTab.TIMELINE },
                    icon = { Icon(Icons.Default.Timeline, contentDescription = null) },
                    label = { Text(DetailSubTab.TIMELINE.label) },
                )
                NavigationBarItem(
                    selected = currentTab == DetailSubTab.MAP,
                    onClick = { currentTab = DetailSubTab.MAP },
                    icon = { Icon(Icons.Default.Map, contentDescription = null) },
                    label = { Text(DetailSubTab.MAP.label) },
                )
                NavigationBarItem(
                    selected = currentTab == DetailSubTab.BUDGET_CHECKLIST,
                    onClick = { currentTab = DetailSubTab.BUDGET_CHECKLIST },
                    icon = { Icon(Icons.Default.Checklist, contentDescription = null) },
                    label = { Text(DetailSubTab.BUDGET_CHECKLIST.label) },
                )
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            if (currentTab != DetailSubTab.BUDGET_CHECKLIST) {
                DaySelectorBar(
                    trip = trip,
                    selectedDay = selectedDay,
                    onSelectDay = { day ->
                        selectedDay = day
                        scope.launch { pagerState.animateScrollToPage(day.coerceIn(0, pageCount - 1)) }
                    },
                    onAddDay = {
                        if (trip.dayCount >= 30) {
                            Toast.makeText(context, "여행 일수는 최대 30일까지 추가할 수 있습니다.", Toast.LENGTH_SHORT).show()
                        } else {
                            onAddDay()
                            selectedDay = (trip.dayCount + 1).coerceAtMost(30)
                        }
                    },
                )
            }

            when (currentTab) {
                DetailSubTab.TIMELINE -> {
                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val density = LocalDensity.current
                        val maxW = with(density) { maxWidth.toPx() }
                        val maxH = with(density) { maxHeight.toPx() }
                        val btnW = with(density) { 126.dp.toPx() }
                        val btnH = with(density) { 46.dp.toPx() }
                        val pad = with(density) { 14.dp.toPx() }

                        var btnOffsetX by remember(maxW) {
                            mutableFloatStateOf((maxW - btnW - pad).coerceAtLeast(0f))
                        }
                        var btnOffsetY by remember(maxH) {
                            mutableFloatStateOf((maxH - btnH - pad).coerceAtLeast(0f))
                        }

                        Column(modifier = Modifier.fillMaxSize()) {
                            // 상단 접이식 동선 지도는 Pager 바깥에 배치해 지도 팬/줌 제스처와 좌우 스와이프가 충돌하지 않도록 함
                            InlineMapHeaderCard(
                                selectedDay = selectedDay,
                                displayedSpots = displayedSpots,
                                showInlineMap = showInlineMap,
                                onToggleInlineMap = { showInlineMap = !showInlineMap },
                            )

                            HorizontalPager(
                                state = pagerState,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                            ) { pageDay ->
                                val pageSpots = remember(trip, pageDay) {
                                    if (pageDay == 0) {
                                        (1..trip.dayCount).flatMap { day -> trip.spotsForDay(day) }
                                    } else {
                                        trip.spotsForDay(pageDay)
                                    }
                                }
                                TimelinePageContent(
                                    trip = trip,
                                    selectedDay = pageDay,
                                    displayedSpots = pageSpots,
                                    onAddSpotAtEnd = {
                                        insertAtOrderIndex = null
                                        editingSpot = null
                                        showAddSpotSheet = true
                                    },
                                    onInsertSpotBetween = { targetDay, insertIdx ->
                                        selectedDay = targetDay
                                        insertAtOrderIndex = insertIdx
                                        editingSpot = null
                                        showAddSpotSheet = true
                                    },
                                    onEditSpot = { editingSpot = it },
                                    onDeleteSpot = { spotId ->
                                        deletingSpot = trip.spots.firstOrNull { it.id == spotId }
                                    },
                                    onToggleCompleted = onToggleSpotCompleted,
                                    onChangeTravelMode = onChangeSpotTravelMode,
                                    onMoveSpotOrder = onMoveSpotOrder,
                                    onOpenSpotMaps = { GoogleMapsHelper.openSpot(context, it) },
                                    onOpenDirections = { from, to ->
                                        GoogleMapsHelper.openDirections(context, from, to, from.nextTravelMode)
                                    },
                                    onSaveSpotBookmark = { spot ->
                                        onSaveBookmark(
                                            SavedPlaceBookmark(
                                                name = spot.title,
                                                category = spot.category,
                                                groupName = trip.destination.trim(),
                                                address = spot.address,
                                                latitude = spot.latitude,
                                                longitude = spot.longitude,
                                                memo = spot.memo,
                                                imageUrl = spot.imageUrl,
                                                googleMapsUrl = spot.googleMapsUrl,
                                            ),
                                        )
                                        Toast.makeText(context, "'${spot.title}' 북마크 저장됨 (${trip.destination.ifBlank { "미분류" }})", Toast.LENGTH_SHORT).show()
                                    },
                                    onPreviewPhoto = { previewPhotoDataUrl = it },
                                )
                            }
                        }

                        // 일정 탭에서만 보이며 사용자가 자유롭게 드래그 이동 가능한 장소 추가 버튼
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (selectedDay > 0) TripDateUtils.dayColor(selectedDay) else MaterialTheme.colorScheme.primary,
                            shadowElevation = 6.dp,
                            modifier = Modifier
                                .offset { IntOffset(btnOffsetX.roundToInt(), btnOffsetY.roundToInt()) }
                                .pointerInput(maxW, maxH) {
                                    detectDragGestures { change, dragAmount ->
                                        change.consume()
                                        btnOffsetX = (btnOffsetX + dragAmount.x).coerceIn(8f, (maxW - btnW - 8f).coerceAtLeast(8f))
                                        btnOffsetY = (btnOffsetY + dragAmount.y).coerceIn(8f, (maxH - btnH - 8f).coerceAtLeast(8f))
                                    }
                                }
                                .clickable {
                                    insertAtOrderIndex = null
                                    editingSpot = null
                                    showAddSpotSheet = true
                                },
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = "장소 추가",
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = if (selectedDay == 0) "장소 추가" else "Day $selectedDay 추가",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                )
                            }
                        }
                    }
                }

                DetailSubTab.MAP -> {
                    FullMapTabContent(
                        selectedDay = selectedDay,
                        spots = displayedSpots,
                        onOpenSpotMaps = { GoogleMapsHelper.openSpot(context, it) },
                        onOpenDayRoute = {
                            val mode = displayedSpots.firstOrNull()?.nextTravelMode ?: "transit"
                            GoogleMapsHelper.openDayRoute(context, displayedSpots, mode)
                        },
                        onEditSpot = { editingSpot = it },
                    )
                }

                DetailSubTab.BUDGET_CHECKLIST -> {
                    BudgetAndChecklistTab(
                        trip = trip,
                        onAddChecklistItem = onAddChecklistItem,
                        onAddRecommendedChecklist = onAddRecommendedChecklist,
                        onToggleChecklistItem = onToggleChecklistItem,
                        onDeleteChecklistItem = onDeleteChecklistItem,
                        onExportPdf = onExportPdf,
                    )
                }
            }
        }
    }

    if (showEditTripDialog) {
        TripEditorDialog(
            initialTrip = trip,
            onDismiss = { showEditTripDialog = false },
            onSave = { title, dest, date, days, travelers, budget, colorIdx, notes ->
                onUpdateTripMeta(title, dest, date, days, travelers, budget, colorIdx, notes)
                if (selectedDay > days) selectedDay = days
                showEditTripDialog = false
            },
        )
    }

    if (showAddSpotSheet || editingSpot != null) {
        SpotEditorSheet(
            dayCount = trip.dayCount,
            initialDay = if (selectedDay > 0) selectedDay else 1,
            initialSpot = editingSpot,
            customTourApiKey = customTourApiKey,
            defaultTravelMode = defaultTravelMode,
            placeSearchClient = placeSearchClient,
            bookmarks = bookmarks,
            defaultBookmarkGroup = trip.destination.trim(),
            onSaveBookmark = onSaveBookmark,
            onDeleteBookmark = onDeleteBookmark,
            onDismiss = {
                showAddSpotSheet = false
                editingSpot = null
                insertAtOrderIndex = null
            },
            onSave = { spot ->
                val targetIdx = if (editingSpot == null) insertAtOrderIndex else null
                onUpsertSpot(spot, targetIdx)
                selectedDay = spot.dayNumber
                showAddSpotSheet = false
                editingSpot = null
                insertAtOrderIndex = null
            },
        )
    }

    if (showAiAssistant) {
        AiTripAssistantDialog(
            trip = trip,
            selectedDay = selectedDay,
            history = aiChatHistory,
            isLoading = isAiAssisting,
            canUndo = canUndoAiApply,
            onSendPrompt = { prompt -> onSendAiPrompt(prompt, selectedDay) },
            onApplyProposal = onApplyAiProposal,
            onUndoLastApply = onUndoAiApply,
            onDismiss = { showAiAssistant = false },
        )
    }

    deletingSpot?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingSpot = null },
            title = { Text("장소 삭제", fontWeight = FontWeight.Bold) },
            text = { Text("'${target.title}'을(를) Day ${target.dayNumber} 일정에서 삭제할까요?") },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteSpot(target.id)
                        deletingSpot = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) {
                    Text("삭제")
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingSpot = null }) { Text("취소") }
            },
        )
    }

    previewPhotoDataUrl?.let { dataUrl ->
        val bmp = remember(dataUrl) { MemoImageCompressor.decodeDataUrlToImageBitmap(dataUrl) }
        Dialog(
            onDismissRequest = { previewPhotoDataUrl = null },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.92f))
                    .clickable { previewPhotoDataUrl = null },
                contentAlignment = Alignment.Center,
            ) {
                if (bmp != null) {
                    Image(
                        bitmap = bmp,
                        contentDescription = "첨부 사진 확대",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                    )
                }
                IconButton(
                    onClick = { previewPhotoDataUrl = null },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(16.dp),
                ) {
                    Icon(Icons.Default.Close, contentDescription = "닫기", tint = Color.White)
                }
            }
        }
    }
}

@Composable
private fun InlineMapHeaderCard(
    selectedDay: Int,
    displayedSpots: List<TravelSpot>,
    showInlineMap: Boolean,
    onToggleInlineMap: () -> Unit,
) {
    val coordSpots = remember(displayedSpots) { displayedSpots.filter { it.hasCoordinates } }
    ElevatedCard(
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleInlineMap)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Map,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(17.dp),
                    )
                    Text(
                        text = if (selectedDay == 0) "전체 동선 지도" else "Day $selectedDay 동선 지도",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "(${coordSpots.size}곳)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(
                    imageVector = if (showInlineMap) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = "지도 접기/펼치기",
                )
            }

            AnimatedVisibility(visible = showInlineMap) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(145.dp),
                ) {
                    PlanLogMapView(
                        spots = displayedSpots,
                        showSelectedOverlay = false,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}

@Composable
private fun DaySelectorBar(
    trip: TripPlan,
    selectedDay: Int,
    onSelectDay: (Int) -> Unit,
    onAddDay: () -> Unit,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(selectedDay) {
        listState.animateScrollToItem(selectedDay.coerceIn(0, trip.dayCount))
    }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        LazyRow(
            state = listState,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                val isAll = selectedDay == 0
                DayPill(
                    label = "전체 (${trip.spots.size})",
                    selected = isAll,
                    color = MaterialTheme.colorScheme.primary,
                    onClick = { onSelectDay(0) },
                )
            }
            items((1..trip.dayCount).toList()) { day ->
                val count = trip.spotsForDay(day).size
                DayPill(
                    label = "${TripDateUtils.formatDayLabel(trip.startDate, day)} ($count)",
                    selected = selectedDay == day,
                    color = TripDateUtils.dayColor(day),
                    onClick = { onSelectDay(day) },
                )
            }
            item {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.clickable(onClick = onAddDay),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(3.dp))
                        Text("Day 추가", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun DayPill(
    label: String,
    selected: Boolean,
    color: Color,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (selected) color else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
        )
    }
}

@Composable
private fun TimelinePageContent(
    trip: TripPlan,
    selectedDay: Int,
    displayedSpots: List<TravelSpot>,
    onAddSpotAtEnd: () -> Unit,
    onInsertSpotBetween: (Int, Int) -> Unit,
    onEditSpot: (TravelSpot) -> Unit,
    onDeleteSpot: (String) -> Unit,
    onToggleCompleted: (String) -> Unit,
    onChangeTravelMode: (String, String) -> Unit,
    onMoveSpotOrder: (String, Boolean) -> Unit,
    onOpenSpotMaps: (TravelSpot) -> Unit,
    onOpenDirections: (TravelSpot, TravelSpot) -> Unit,
    onSaveSpotBookmark: (TravelSpot) -> Unit,
    onPreviewPhoto: (String) -> Unit,
) {
    // 스크롤 시 item 재구성에도 순번이 절대 흔들리지 않도록 불변 맵으로 사전 계산
    val spotSeqMap = remember(displayedSpots) {
        buildMap {
            displayedSpots.groupBy { it.dayNumber }.forEach { (_, list) ->
                list.forEachIndexed { idx, s -> put(s.id, idx + 1) }
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 74.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (trip.notes.isNotBlank() && selectedDay <= 1) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = trip.notes,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
        }

        if (displayedSpots.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(24.dp),
                    ) {
                        Text(
                            text = if (selectedDay == 0) "등록된 장소가 없습니다" else "Day $selectedDay 일정이 비어 있어요",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "좌우로 스와이프해 다른 일차를 보거나 아래 버튼으로 장소를 등록해 보세요.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        OutlinedButton(onClick = onAddSpotAtEnd) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (selectedDay == 0) "장소 추가" else "Day $selectedDay 장소 추가")
                        }
                    }
                }
            }
        } else {
            itemsIndexed(displayedSpots, key = { _, s -> s.id }) { idx, spot ->
                val prevSpot = displayedSpots.getOrNull(idx - 1)
                if (selectedDay == 0 && (prevSpot == null || prevSpot.dayNumber != spot.dayNumber)) {
                    DaySectionHeader(
                        dayLabel = TripDateUtils.formatDayLabel(trip.startDate, spot.dayNumber),
                        dayColor = TripDateUtils.dayColor(spot.dayNumber),
                        daySpots = trip.spotsForDay(spot.dayNumber),
                    )
                }

                val seq = spotSeqMap[spot.id] ?: 1
                val daySiblings = trip.spotsForDay(spot.dayNumber)
                val dayIdx = daySiblings.indexOfFirst { it.id == spot.id }

                SpotTimelineCard(
                    spot = spot,
                    seqNumber = seq,
                    dayColor = TripDateUtils.dayColor(spot.dayNumber),
                    canMoveUp = dayIdx > 0,
                    canMoveDown = dayIdx in 0 until daySiblings.lastIndex,
                    onToggleCompleted = { onToggleCompleted(spot.id) },
                    onOpenGoogleMaps = { onOpenSpotMaps(spot) },
                    onSaveBookmark = { onSaveSpotBookmark(spot) },
                    onEdit = { onEditSpot(spot) },
                    onDelete = { onDeleteSpot(spot.id) },
                    onMoveUp = { onMoveSpotOrder(spot.id, true) },
                    onMoveDown = { onMoveSpotOrder(spot.id, false) },
                    onPreviewPhoto = onPreviewPhoto,
                )

                val nextSpot = displayedSpots.getOrNull(idx + 1)
                if (nextSpot != null && nextSpot.dayNumber == spot.dayNumber) {
                    BetweenSpotsConnector(
                        from = spot,
                        to = nextSpot,
                        onInsertBetween = { onInsertSpotBetween(spot.dayNumber, dayIdx + 1) },
                        onChangeTravelMode = { newMode -> onChangeTravelMode(spot.id, newMode) },
                        onOpenDirections = { onOpenDirections(spot, nextSpot) },
                    )
                }
            }
        }
    }
}

@Composable
private fun DaySectionHeader(
    dayLabel: String,
    dayColor: Color,
    daySpots: List<TravelSpot>,
) {
    val context = LocalContext.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(dayColor),
            )
            Text(
                text = dayLabel,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.ExtraBold,
                color = dayColor,
            )
        }
        TextButton(onClick = {
            val mode = daySpots.firstOrNull()?.nextTravelMode ?: "transit"
            GoogleMapsHelper.openDayRoute(context, daySpots, mode)
        }) {
            Text("이 날 구글맵 경로")
        }
    }
}

@Composable
private fun SpotTimelineCard(
    spot: TravelSpot,
    seqNumber: Int,
    dayColor: Color,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onToggleCompleted: () -> Unit,
    onOpenGoogleMaps: () -> Unit,
    onSaveBookmark: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onPreviewPhoto: (String) -> Unit,
) {
    ElevatedCard(
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.width(42.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(if (spot.isCompleted) dayColor.copy(alpha = 0.45f) else dayColor),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "$seqNumber",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                }
                Text(
                    text = spot.startTime,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (spot.durationMinutes > 0) {
                    Text(
                        text = "${spot.durationMinutes}분",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Surface(
                        color = dayColor.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(6.dp),
                    ) {
                        Text(
                            text = spot.category.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = dayColor,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    Checkbox(
                        checked = spot.isCompleted,
                        onCheckedChange = { onToggleCompleted() },
                        modifier = Modifier.size(22.dp),
                    )
                }

                Text(
                    text = spot.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    textDecoration = if (spot.isCompleted) TextDecoration.LineThrough else TextDecoration.None,
                    color = if (spot.isCompleted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                )

                if (spot.address.isNotBlank()) {
                    Text(
                        text = spot.address,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (spot.imageUrl.isNotBlank()) {
                    AsyncImage(
                        model = spot.imageUrl,
                        contentDescription = spot.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(110.dp)
                            .clip(RoundedCornerShape(10.dp)),
                    )
                }

                if (spot.memo.isNotBlank()) {
                    Text(
                        text = spot.memo,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                    )
                }

                if (spot.memoImages.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(spot.memoImages) { dataUrl ->
                            val bmp = remember(dataUrl) { MemoImageCompressor.decodeDataUrlToImageBitmap(dataUrl) }
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp,
                                    contentDescription = "메모 첨부 사진",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { onPreviewPhoto(dataUrl) },
                                )
                            }
                        }
                    }
                }

                if (spot.estimatedCostWon > 0L) {
                    Text(
                        text = "예상 경비: ${TripDateUtils.formatWon(spot.estimatedCostWon)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.clickable(onClick = onOpenGoogleMaps),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.OpenInNew,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "구글맵",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onSaveBookmark, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Default.BookmarkAdd, contentDescription = "북마크 저장", modifier = Modifier.size(18.dp))
                        }
                        if (canMoveUp) {
                            IconButton(onClick = onMoveUp, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Default.ArrowUpward, contentDescription = "위로", modifier = Modifier.size(18.dp))
                            }
                        }
                        if (canMoveDown) {
                            IconButton(onClick = onMoveDown, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Default.ArrowDownward, contentDescription = "아래로", modifier = Modifier.size(18.dp))
                            }
                        }
                        IconButton(onClick = onEdit, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Default.Edit, contentDescription = "수정", modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
                            Icon(
                                Icons.Default.DeleteOutline,
                                contentDescription = "삭제",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BetweenSpotsConnector(
    from: TravelSpot,
    to: TravelSpot,
    onInsertBetween: () -> Unit,
    onChangeTravelMode: (String) -> Unit,
    onOpenDirections: () -> Unit,
) {
    val activeMode = from.nextTravelMode.takeIf { it in setOf("transit", "driving", "walking") } ?: "transit"
    val distText = if (from.hasCoordinates && to.hasCoordinates) {
        val meters = GeoDistanceUtils.distanceMeters(from.latitude!!, from.longitude!!, to.latitude!!, to.longitude!!)
        GeoDistanceUtils.estimateMoveText(meters, activeMode)
    } else {
        when (activeMode) {
            "driving" -> "차량 이동"
            "walking" -> "도보 이동"
            else -> "대중교통 이동"
        }
    }

    val modes = listOf(
        "transit" to "대중교통",
        "driving" to "차량",
        "walking" to "도보",
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 26.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .width(2.dp)
                        .height(16.dp)
                        .background(MaterialTheme.colorScheme.outlineVariant),
                )
                Text(
                    text = distText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                    modifier = Modifier.clickable(onClick = onInsertBetween),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "사이에 장소 추가",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(13.dp),
                        )
                        Spacer(modifier = Modifier.width(2.dp))
                        Text(
                            text = "추가",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    modifier = Modifier.clickable(onClick = onOpenDirections),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Directions,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(13.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "구글맵 길찾기",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(start = 10.dp),
        ) {
            modes.forEach { (mode, label) ->
                val selected = activeMode == mode
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                    border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.clickable { onChangeTravelMode(mode) },
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun FullMapTabContent(
    selectedDay: Int,
    spots: List<TravelSpot>,
    onOpenSpotMaps: (TravelSpot) -> Unit,
    onOpenDayRoute: () -> Unit,
    onEditSpot: (TravelSpot) -> Unit,
) {
    val context = LocalContext.current
    val coordSpots = remember(spots) { spots.filter { it.hasCoordinates } }
    val spotSeqMap = remember(spots) {
        buildMap {
            spots.groupBy { it.dayNumber }.forEach { (_, list) ->
                list.forEachIndexed { idx, s -> put(s.id, idx + 1) }
            }
        }
    }
    var focusSpotId by remember(coordSpots) { mutableStateOf(coordSpots.firstOrNull()?.id) }
    var focusKey by remember { mutableIntStateOf(0) }

    Column(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            PlanLogMapView(
                spots = spots,
                focusSpotId = focusSpotId,
                focusRequestKey = focusKey,
                onSpotClick = { focusSpotId = it.id },
                onOpenInGoogleMaps = onOpenSpotMaps,
                modifier = Modifier.fillMaxSize(),
            )
            Button(
                onClick = onOpenDayRoute,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(12.dp),
            ) {
                Icon(Icons.Default.Route, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (selectedDay == 0) "구글맵 전체 경로" else "구글맵 Day $selectedDay 경로")
            }
        }

        if (spots.isNotEmpty()) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(spots, key = { _, s -> s.id }) { idx, spot ->
                        val isSelected = spot.hasCoordinates && spot.id == focusSpotId
                        val dayColor = TripDateUtils.dayColor(spot.dayNumber)
                        val seq = spotSeqMap[spot.id] ?: (idx + 1)
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSelected) dayColor else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            border = if (!spot.hasCoordinates) {
                                BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f))
                            } else {
                                null
                            },
                            modifier = Modifier
                                .width(200.dp)
                                .clickable {
                                    if (spot.hasCoordinates) {
                                        focusSpotId = spot.id
                                        focusKey++
                                    } else {
                                        onEditSpot(spot)
                                    }
                                },
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = "#$seq · ${spot.title}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = if (spot.hasCoordinates) {
                                        "Day ${spot.dayNumber} · ${spot.startTime} · ${spot.category.label}"
                                    } else {
                                        "위치 미지정 · 탭하여 좌표 지정"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = when {
                                        isSelected -> Color.White.copy(alpha = 0.85f)
                                        !spot.hasCoordinates -> MaterialTheme.colorScheme.error
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val next = spots.getOrNull(idx + 1)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = "구글맵",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isSelected) Color.White else MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.clickable { onOpenSpotMaps(spot) },
                                    )
                                    if (next != null) {
                                        Text(
                                            text = "다음 길찾기",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isSelected) Color.White else MaterialTheme.colorScheme.secondary,
                                            modifier = Modifier.clickable {
                                                GoogleMapsHelper.openDirections(context, spot, next, spot.nextTravelMode)
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BudgetAndChecklistTab(
    trip: TripPlan,
    onAddChecklistItem: (String) -> Unit,
    onAddRecommendedChecklist: () -> Unit,
    onToggleChecklistItem: (String) -> Unit,
    onDeleteChecklistItem: (String) -> Unit,
    onExportPdf: () -> Unit,
) {
    var newItemText by remember { mutableStateOf("") }
    val totalCost = trip.totalEstimatedCostWon
    val perPerson = if (trip.travelerCount > 0) totalCost / trip.travelerCount else totalCost

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            OutlinedButton(
                onClick = onExportPdf,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Default.PictureAsPdf, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text("이 여행 일정표 PDF로 내려받기")
            }
        }

        item {
            ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("예상 여행 경비 요약", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column {
                            Text("총 예상 지출", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                text = TripDateUtils.formatWon(totalCost),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("1인당 (${trip.travelerCount}명 기준)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                text = TripDateUtils.formatWon(perPerson),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    if (trip.budgetWon > 0L) {
                        val ratio = (totalCost.toFloat() / trip.budgetWon.toFloat()).coerceIn(0f, 1f)
                        LinearProgressIndicator(
                            progress = { ratio },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = "목표 예산 ${TripDateUtils.formatWon(trip.budgetWon)} 중 ${(ratio * 100).toInt()}% 사용 예상",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    HorizontalDivider()
                    for (day in 1..trip.dayCount) {
                        val dayCost = trip.spotsForDay(day).sumOf { it.estimatedCostWon }
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Day $day", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                            Text(TripDateUtils.formatWon(dayCost), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }

        item {
            ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "여행 준비물 체크리스트 (${trip.checklist.count { it.isChecked }}/${trip.checklist.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        TextButton(onClick = onAddRecommendedChecklist) {
                            Text("기본 추천 추가")
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        OutlinedTextField(
                            value = newItemText,
                            onValueChange = { newItemText = it },
                            label = { Text("준비물 추가 (예: 멀티어댑터)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            enabled = newItemText.trim().isNotEmpty(),
                            onClick = {
                                onAddChecklistItem(newItemText.trim())
                                newItemText = ""
                            },
                        ) {
                            Text("추가")
                        }
                    }
                }
            }
        }

        items(trip.checklist, key = { it.id }) { item ->
            ChecklistRow(
                item = item,
                onToggle = { onToggleChecklistItem(item.id) },
                onDelete = { onDeleteChecklistItem(item.id) },
            )
        }
    }
}

@Composable
private fun ChecklistRow(
    item: ChecklistItem,
    onToggle: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
                .padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            Checkbox(checked = item.isChecked, onCheckedChange = { onToggle() })
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.bodyMedium,
                    textDecoration = if (item.isChecked) TextDecoration.LineThrough else TextDecoration.None,
                    color = if (item.isChecked) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                )
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.DeleteOutline, contentDescription = "삭제", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

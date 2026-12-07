package com.kkubunge.planlog.ui.detail

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Checklist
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
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.kkubunge.planlog.maps.GoogleMapsHelper
import com.kkubunge.planlog.model.ChecklistItem
import com.kkubunge.planlog.model.TravelSpot
import com.kkubunge.planlog.model.TripPlan
import com.kkubunge.planlog.network.PlaceSearchClient
import com.kkubunge.planlog.ui.components.PlanLogMapView
import com.kkubunge.planlog.ui.editor.SpotEditorSheet
import com.kkubunge.planlog.ui.trips.TripEditorDialog
import com.kkubunge.planlog.util.GeoDistanceUtils
import com.kkubunge.planlog.util.TripDateUtils

private enum class DetailSubTab(val label: String) {
    TIMELINE("일정"),
    MAP("지도"),
    BUDGET_CHECKLIST("경비·준비물"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TripDetailScreen(
    trip: TripPlan,
    travelMode: String,
    customTourApiKey: String,
    placeSearchClient: PlaceSearchClient,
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
    onUpsertSpot: (TravelSpot) -> Unit,
    onDeleteSpot: (String) -> Unit,
    onToggleSpotCompleted: (String) -> Unit,
    onMoveSpotOrder: (String, Boolean) -> Unit,
    onAddChecklistItem: (String) -> Unit,
    onAddRecommendedChecklist: () -> Unit,
    onToggleChecklistItem: (String) -> Unit,
    onDeleteChecklistItem: (String) -> Unit,
    onExportPdf: () -> Unit,
) {
    val context = LocalContext.current
    // 0 = 전체 일차, 1..dayCount = 특정 일차
    var selectedDay by remember(trip.id) { mutableIntStateOf(if (trip.dayCount >= 1) 1 else 0) }
    var currentTab by remember(trip.id) { mutableStateOf(DetailSubTab.TIMELINE) }
    var showInlineMap by remember { mutableStateOf(true) }
    var showEditTripDialog by remember { mutableStateOf(false) }
    var editingSpot by remember { mutableStateOf<TravelSpot?>(null) }
    var showAddSpotSheet by remember { mutableStateOf(false) }

    val displayedSpots = remember(trip, selectedDay) {
        if (selectedDay == 0) {
            (1..trip.dayCount).flatMap { day -> trip.spotsForDay(day) }
        } else {
            trip.spotsForDay(selectedDay)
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
                    IconButton(onClick = onExportPdf) {
                        Icon(
                            Icons.Default.PictureAsPdf,
                            contentDescription = "일정 PDF 내려받기",
                            tint = MaterialTheme.colorScheme.secondary,
                        )
                    }
                    IconButton(
                        onClick = {
                            val routeSpots = if (selectedDay == 0) trip.spotsForDay(1) else displayedSpots
                            GoogleMapsHelper.openDayRoute(context, routeSpots, travelMode)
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
        floatingActionButton = {
            if (currentTab != DetailSubTab.BUDGET_CHECKLIST) {
                ExtendedFloatingActionButton(
                    onClick = { showAddSpotSheet = true },
                    icon = { Icon(Icons.Default.Add, contentDescription = null) },
                    text = {
                        Text(if (selectedDay == 0) "장소 추가" else "Day $selectedDay 추가")
                    },
                    containerColor = if (selectedDay > 0) TripDateUtils.dayColor(selectedDay) else MaterialTheme.colorScheme.primary,
                    contentColor = Color.White,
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
                    onSelectDay = { selectedDay = it },
                    onAddDay = {
                        onAddDay()
                        selectedDay = trip.dayCount + 1
                    },
                )
            }

            when (currentTab) {
                DetailSubTab.TIMELINE -> {
                    TimelineTabContent(
                        trip = trip,
                        selectedDay = selectedDay,
                        displayedSpots = displayedSpots,
                        travelMode = travelMode,
                        showInlineMap = showInlineMap,
                        onToggleInlineMap = { showInlineMap = !showInlineMap },
                        onExpandMapTab = { currentTab = DetailSubTab.MAP },
                        onOpenGoogleRoute = {
                            val target = if (selectedDay == 0) trip.spotsForDay(1) else displayedSpots
                            GoogleMapsHelper.openDayRoute(context, target, travelMode)
                        },
                        onEditSpot = { editingSpot = it },
                        onDeleteSpot = onDeleteSpot,
                        onToggleCompleted = onToggleSpotCompleted,
                        onMoveSpotOrder = onMoveSpotOrder,
                        onOpenSpotMaps = { GoogleMapsHelper.openSpot(context, it) },
                        onOpenDirections = { from, to ->
                            GoogleMapsHelper.openDirections(context, from, to, travelMode)
                        },
                    )
                }

                DetailSubTab.MAP -> {
                    FullMapTabContent(
                        selectedDay = selectedDay,
                        spots = displayedSpots,
                        travelMode = travelMode,
                        onOpenSpotMaps = { GoogleMapsHelper.openSpot(context, it) },
                        onOpenDayRoute = { GoogleMapsHelper.openDayRoute(context, displayedSpots, travelMode) },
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
            placeSearchClient = placeSearchClient,
            onDismiss = {
                showAddSpotSheet = false
                editingSpot = null
            },
            onSave = { spot ->
                onUpsertSpot(spot)
                selectedDay = spot.dayNumber
                showAddSpotSheet = false
                editingSpot = null
            },
        )
    }
}

@Composable
private fun DaySelectorBar(
    trip: TripPlan,
    selectedDay: Int,
    onSelectDay: (Int) -> Unit,
    onAddDay: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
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
private fun TimelineTabContent(
    trip: TripPlan,
    selectedDay: Int,
    displayedSpots: List<TravelSpot>,
    travelMode: String,
    showInlineMap: Boolean,
    onToggleInlineMap: () -> Unit,
    onExpandMapTab: () -> Unit,
    onOpenGoogleRoute: () -> Unit,
    onEditSpot: (TravelSpot) -> Unit,
    onDeleteSpot: (String) -> Unit,
    onToggleCompleted: (String) -> Unit,
    onMoveSpotOrder: (String, Boolean) -> Unit,
    onOpenSpotMaps: (TravelSpot) -> Unit,
    onOpenDirections: (TravelSpot, TravelSpot) -> Unit,
) {
    val coordSpots = remember(displayedSpots) { displayedSpots.filter { it.hasCoordinates } }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 92.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 상단 접이식 미니 지도 + 구글맵 전체 경로 바
        item {
            ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onToggleInlineMap)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Map,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = if (selectedDay == 0) "전체 동선 지도" else "Day $selectedDay 동선 지도",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "(${coordSpots.size}곳 좌표)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = onOpenGoogleRoute) {
                                Text("구글맵 경로")
                            }
                            Icon(
                                imageVector = if (showInlineMap) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = "지도 접기/펼치기",
                            )
                        }
                    }

                    AnimatedVisibility(visible = showInlineMap) {
                        Column {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(205.dp),
                            ) {
                                PlanLogMapView(
                                    spots = displayedSpots,
                                    onOpenInGoogleMaps = onOpenSpotMaps,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            Row(
                                horizontalArrangement = Arrangement.End,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                TextButton(onClick = onExpandMapTab) {
                                    Text("지도 크게 보기 →")
                                }
                            }
                        }
                    }
                }
            }
        }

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
                            text = "오른쪽 아래 [+ 추가] 버튼으로 장소를 검색하거나 구글맵 링크를 붙여넣어 보세요.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            val daySeqCounters = mutableMapOf<Int, Int>()
            itemsIndexed(displayedSpots, key = { _, s -> s.id }) { idx, spot ->
                val prevSpot = displayedSpots.getOrNull(idx - 1)
                if (selectedDay == 0 && (prevSpot == null || prevSpot.dayNumber != spot.dayNumber)) {
                    DaySectionHeader(
                        dayLabel = TripDateUtils.formatDayLabel(trip.startDate, spot.dayNumber),
                        dayColor = TripDateUtils.dayColor(spot.dayNumber),
                        daySpots = trip.spotsForDay(spot.dayNumber),
                        onOpenDayRoute = { dayList ->
                            // DaySectionHeader 내부에서 호출
                        },
                    )
                }

                val seq = daySeqCounters.getOrDefault(spot.dayNumber, 0) + 1
                daySeqCounters[spot.dayNumber] = seq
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
                    onEdit = { onEditSpot(spot) },
                    onDelete = { onDeleteSpot(spot.id) },
                    onMoveUp = { onMoveSpotOrder(spot.id, true) },
                    onMoveDown = { onMoveSpotOrder(spot.id, false) },
                )

                val nextSpot = displayedSpots.getOrNull(idx + 1)
                if (nextSpot != null && nextSpot.dayNumber == spot.dayNumber) {
                    BetweenSpotsConnector(
                        from = spot,
                        to = nextSpot,
                        travelMode = travelMode,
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
    onOpenDayRoute: (List<TravelSpot>) -> Unit,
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
            onOpenDayRoute(daySpots)
            GoogleMapsHelper.openDayRoute(context, daySpots)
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
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
) {
    ElevatedCard(
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 왼쪽 순서 번호 배지 + 시간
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
            }

            // 본문
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp),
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
                        Text(
                            text = TripDateUtils.formatDuration(spot.durationMinutes),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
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

                if (spot.estimatedCostWon > 0L) {
                    Text(
                        text = "예상 경비: ${TripDateUtils.formatWon(spot.estimatedCostWon)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                // 하단 액션 바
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
                        if (canMoveUp) {
                            IconButton(onClick = onMoveUp, modifier = Modifier.size(30.dp)) {
                                Icon(Icons.Default.ArrowUpward, contentDescription = "위로", modifier = Modifier.size(16.dp))
                            }
                        }
                        if (canMoveDown) {
                            IconButton(onClick = onMoveDown, modifier = Modifier.size(30.dp)) {
                                Icon(Icons.Default.ArrowDownward, contentDescription = "아래로", modifier = Modifier.size(16.dp))
                            }
                        }
                        IconButton(onClick = onEdit, modifier = Modifier.size(30.dp)) {
                            Icon(Icons.Default.Edit, contentDescription = "수정", modifier = Modifier.size(16.dp))
                        }
                        IconButton(onClick = onDelete, modifier = Modifier.size(30.dp)) {
                            Icon(
                                Icons.Default.DeleteOutline,
                                contentDescription = "삭제",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp),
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
    travelMode: String,
    onOpenDirections: () -> Unit,
) {
    val distText = if (from.hasCoordinates && to.hasCoordinates) {
        val meters = GeoDistanceUtils.distanceMeters(from.latitude!!, from.longitude!!, to.latitude!!, to.longitude!!)
        GeoDistanceUtils.estimateMoveText(meters, travelMode)
    } else {
        "다음 장소 이동"
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 26.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                modifier = Modifier
                    .width(2.dp)
                    .height(18.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant),
            )
            Text(
                text = distText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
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

@Composable
private fun FullMapTabContent(
    selectedDay: Int,
    spots: List<TravelSpot>,
    travelMode: String,
    onOpenSpotMaps: (TravelSpot) -> Unit,
    onOpenDayRoute: () -> Unit,
) {
    val context = LocalContext.current
    val coordSpots = remember(spots) { spots.filter { it.hasCoordinates } }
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

        if (coordSpots.isNotEmpty()) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(coordSpots, key = { _, s -> s.id }) { idx, spot ->
                        val isSelected = spot.id == focusSpotId
                        val dayColor = TripDateUtils.dayColor(spot.dayNumber)
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSelected) dayColor else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier
                                .width(195.dp)
                                .clickable {
                                    focusSpotId = spot.id
                                    focusKey++
                                },
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = "Day ${spot.dayNumber} · ${spot.title}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${spot.startTime} · ${spot.category.label}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isSelected) Color.White.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                val next = coordSpots.getOrNull(idx + 1)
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
                                                GoogleMapsHelper.openDirections(context, spot, next, travelMode)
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

package com.kkubunge.planlog.ui.bookmarks

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kkubunge.planlog.maps.GoogleMapsHelper
import com.kkubunge.planlog.maps.GoogleMapsLinkParser
import com.kkubunge.planlog.model.PlaceSearchResult
import com.kkubunge.planlog.model.SavedPlaceBookmark
import com.kkubunge.planlog.model.SpotCategory
import com.kkubunge.planlog.model.TravelSpot
import com.kkubunge.planlog.model.TripPlan
import com.kkubunge.planlog.network.PlaceSearchClient
import com.kkubunge.planlog.ui.components.PlanLogMapView
import com.kkubunge.planlog.ui.editor.MapLocationPickerDialog
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookmarksScreen(
    bookmarks: List<SavedPlaceBookmark>,
    trips: List<TripPlan>,
    customTourApiKey: String,
    placeSearchClient: PlaceSearchClient,
    onBack: () -> Unit,
    onSaveBookmark: (SavedPlaceBookmark) -> Unit,
    onDeleteBookmark: (String) -> Unit,
    onRenameBookmarkGroup: (oldName: String, newName: String) -> Unit = { _, _ -> },
    onAddBookmarkToTrip: (tripId: String, dayNumber: Int, bookmark: SavedPlaceBookmark) -> Unit,
) {
    val context = LocalContext.current
    var filterQuery by remember { mutableStateOf("") }
    // null = 전체, "" = 미분류, 그 외 = 특정 사용자 북마크 카테고리
    var selectedGroup by remember { mutableStateOf<String?>(null) }
    var selectedCategory by remember { mutableStateOf<SpotCategory?>(null) }

    var showEditor by remember { mutableStateOf(false) }
    var editingBookmark by remember { mutableStateOf<SavedPlaceBookmark?>(null) }
    var deletingBookmark by remember { mutableStateOf<SavedPlaceBookmark?>(null) }
    var addingToTripBookmark by remember { mutableStateOf<SavedPlaceBookmark?>(null) }
    var showGroupManager by remember { mutableStateOf(false) }

    val groupCounts = remember(bookmarks) {
        bookmarks
            .map { it.groupName.trim() }
            .filter { it.isNotEmpty() }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedBy { it.key.lowercase() }
            .map { it.key to it.value }
    }
    val existingGroups = remember(groupCounts) { groupCounts.map { it.first } }
    val uncategorizedCount = remember(bookmarks) { bookmarks.count { it.groupName.trim().isEmpty() } }

    // 선택했던 카테고리가 삭제/이름변경되어 더 이상 없으면 전체로 복귀
    val effectiveSelectedGroup = when {
        selectedGroup == null -> null
        selectedGroup!!.isEmpty() -> if (uncategorizedCount > 0) "" else null
        selectedGroup in existingGroups -> selectedGroup
        else -> null
    }

    val filtered = remember(bookmarks, filterQuery, effectiveSelectedGroup, selectedCategory) {
        val q = filterQuery.trim().lowercase()
        bookmarks.filter { bm ->
            val matchGroup = when (effectiveSelectedGroup) {
                null -> true
                "" -> bm.groupName.trim().isEmpty()
                else -> bm.groupName.trim() == effectiveSelectedGroup
            }
            val matchCat = selectedCategory == null || bm.category == selectedCategory
            val matchText = q.isEmpty() ||
                bm.name.lowercase().contains(q) ||
                bm.groupName.lowercase().contains(q) ||
                bm.address.lowercase().contains(q) ||
                bm.memo.lowercase().contains(q)
            matchGroup && matchCat && matchText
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
                    Text(
                        text = "장소 북마크 (${bookmarks.size})",
                        fontWeight = FontWeight.ExtraBold,
                    )
                },
                actions = {
                    if (groupCounts.isNotEmpty()) {
                        TextButton(onClick = { showGroupManager = true }) {
                            Icon(Icons.Default.Folder, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("카테고리 관리")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        bottomBar = {
            Surface(
                tonalElevation = 3.dp,
                shadowElevation = 8.dp,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Button(
                        onClick = {
                            editingBookmark = null
                            showEditor = true
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                    ) {
                        Icon(Icons.Default.AddLocationAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("새 장소 북마크 저장", fontWeight = FontWeight.Bold)
                    }
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            OutlinedTextField(
                value = filterQuery,
                onValueChange = { filterQuery = it },
                placeholder = { Text("저장된 장소 이름·카테고리·주소·메모 검색") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (filterQuery.isNotEmpty()) {
                        IconButton(onClick = { filterQuery = "" }) {
                            Icon(Icons.Default.Close, contentDescription = "지우기")
                        }
                    }
                },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            )

            // 사용자 지정 북마크 카테고리(폴더) 필터 바
            if (groupCounts.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    item {
                        FilterChip(
                            selected = effectiveSelectedGroup == null,
                            onClick = { selectedGroup = null },
                            leadingIcon = {
                                Icon(Icons.Default.Folder, contentDescription = null, modifier = Modifier.size(15.dp))
                            },
                            label = { Text("전체 (${bookmarks.size})") },
                        )
                    }
                    items(groupCounts, key = { it.first }) { (group, cnt) ->
                        FilterChip(
                            selected = effectiveSelectedGroup == group,
                            onClick = { selectedGroup = if (effectiveSelectedGroup == group) null else group },
                            label = { Text("$group ($cnt)") },
                        )
                    }
                    if (uncategorizedCount > 0) {
                        item {
                            FilterChip(
                                selected = effectiveSelectedGroup == "",
                                onClick = { selectedGroup = if (effectiveSelectedGroup == "") null else "" },
                                label = { Text("미분류 ($uncategorizedCount)") },
                            )
                        }
                    }
                }
            }

            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                item {
                    FilterChip(
                        selected = selectedCategory == null,
                        onClick = { selectedCategory = null },
                        label = { Text("전체 유형") },
                    )
                }
                items(SpotCategory.entries) { cat ->
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = if (selectedCategory == cat) null else cat },
                        label = { Text(cat.label) },
                    )
                }
            }

            if (filtered.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(28.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Bookmarks,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(38.dp),
                            )
                            Text(
                                text = if (bookmarks.isEmpty()) "아직 저장된 장소가 없어요" else "검색 조건에 맞는 장소가 없어요",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "일정과 관계없이 가고 싶은 장소를 미리 저장해 두면, 여행 일정 작성 시 바로 불러와 사용할 수 있어요.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (bookmarks.isEmpty()) {
                                Button(
                                    onClick = {
                                        editingBookmark = null
                                        showEditor = true
                                    },
                                ) {
                                    Icon(Icons.Default.AddLocationAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("첫 장소 저장하기")
                                }
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(filtered, key = { it.id }) { bm ->
                        BookmarkItemCard(
                            bookmark = bm,
                            canAddToTrip = trips.isNotEmpty(),
                            onAddToTrip = { addingToTripBookmark = bm },
                            onOpenGoogleMaps = {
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
                            onEdit = {
                                editingBookmark = bm
                                showEditor = true
                            },
                            onDelete = { deletingBookmark = bm },
                        )
                    }
                }
            }
        }
    }

    if (showEditor) {
        BookmarkEditorDialog(
            initialBookmark = editingBookmark,
            existingGroups = existingGroups,
            defaultGroupName = effectiveSelectedGroup.orEmpty(),
            customTourApiKey = customTourApiKey,
            placeSearchClient = placeSearchClient,
            onDismiss = {
                showEditor = false
                editingBookmark = null
            },
            onSave = { saved ->
                onSaveBookmark(saved)
                showEditor = false
                editingBookmark = null
            },
        )
    }

    if (showGroupManager) {
        BookmarkGroupManageDialog(
            groupCounts = groupCounts,
            onRename = onRenameBookmarkGroup,
            onDismiss = { showGroupManager = false },
        )
    }

    deletingBookmark?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingBookmark = null },
            title = { Text("장소 북마크 삭제", fontWeight = FontWeight.Bold) },
            text = { Text("'${target.name}'을(를) 북마크에서 삭제할까요?") },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteBookmark(target.id)
                        deletingBookmark = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) {
                    Text("삭제")
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingBookmark = null }) { Text("취소") }
            },
        )
    }

    addingToTripBookmark?.let { target ->
        AddBookmarkToTripDialog(
            bookmark = target,
            trips = trips,
            onDismiss = { addingToTripBookmark = null },
            onConfirm = { tripId, day ->
                onAddBookmarkToTrip(tripId, day, target)
                addingToTripBookmark = null
            },
        )
    }
}

@Composable
private fun BookmarkGroupManageDialog(
    groupCounts: List<Pair<String, Int>>,
    onRename: (oldName: String, newName: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var renamingTarget by remember { mutableStateOf<String?>(null) }
    var renameInput by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("북마크 카테고리 관리", fontWeight = FontWeight.Bold) },
        text = {
            if (groupCounts.isEmpty()) {
                Text("등록된 카테고리가 없습니다.", style = MaterialTheme.typography.bodySmall)
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 300.dp),
                ) {
                    items(groupCounts, key = { it.first }) { (groupName, count) ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(
                                        Icons.Default.Folder,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = "$groupName ($count)",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Row {
                                    IconButton(
                                        onClick = {
                                            renamingTarget = groupName
                                            renameInput = groupName
                                        },
                                        modifier = Modifier.size(34.dp),
                                    ) {
                                        Icon(Icons.Default.Edit, contentDescription = "이름 변경", modifier = Modifier.size(17.dp))
                                    }
                                    IconButton(
                                        onClick = { onRename(groupName, "") },
                                        modifier = Modifier.size(34.dp),
                                    ) {
                                        Icon(
                                            Icons.Default.DeleteOutline,
                                            contentDescription = "카테고리 해제",
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(17.dp),
                                        )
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

    renamingTarget?.let { oldName ->
        AlertDialog(
            onDismissRequest = { renamingTarget = null },
            title = { Text("카테고리 이름 변경", fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = renameInput,
                    onValueChange = { renameInput = it },
                    label = { Text("새 카테고리 이름") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    enabled = renameInput.trim().isNotEmpty(),
                    onClick = {
                        onRename(oldName, renameInput.trim())
                        renamingTarget = null
                    },
                ) { Text("변경") }
            },
            dismissButton = {
                TextButton(onClick = { renamingTarget = null }) { Text("취소") }
            },
        )
    }
}

@Composable
private fun BookmarkItemCard(
    bookmark: SavedPlaceBookmark,
    canAddToTrip: Boolean,
    onAddToTrip: () -> Unit,
    onOpenGoogleMaps: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    ElevatedCard(
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (bookmark.groupName.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Folder,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(12.dp),
                                )
                                Text(
                                    text = bookmark.groupName,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                    ) {
                        Text(
                            text = bookmark.category.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }

                if (bookmark.latitude != null && bookmark.longitude != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.LocationOn,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "좌표 저장됨",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                }
            }

            Text(
                text = bookmark.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )

            if (bookmark.address.isNotBlank()) {
                Text(
                    text = bookmark.address,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (bookmark.memo.isNotBlank()) {
                Text(
                    text = bookmark.memo,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                OutlinedButton(
                    enabled = canAddToTrip,
                    onClick = onAddToTrip,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Icon(Icons.Default.EventAvailable, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (canAddToTrip) "일정에 넣기" else "여행 없음",
                        style = MaterialTheme.typography.labelMedium,
                    )
                }

                Row {
                    IconButton(onClick = onOpenGoogleMaps) {
                        Icon(Icons.Default.OpenInNew, contentDescription = "구글맵 열기", modifier = Modifier.size(19.dp))
                    }
                    IconButton(onClick = onEdit) {
                        Icon(Icons.Default.Edit, contentDescription = "북마크 수정", modifier = Modifier.size(19.dp))
                    }
                    IconButton(onClick = onDelete) {
                        Icon(
                            Icons.Default.DeleteOutline,
                            contentDescription = "북마크 삭제",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun BookmarkEditorDialog(
    initialBookmark: SavedPlaceBookmark?,
    existingGroups: List<String>,
    defaultGroupName: String = "",
    customTourApiKey: String,
    placeSearchClient: PlaceSearchClient,
    onDismiss: () -> Unit,
    onSave: (SavedPlaceBookmark) -> Unit,
) {
    val context = LocalContext.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var title by remember(initialBookmark) { mutableStateOf(initialBookmark?.name.orEmpty()) }
    var groupName by remember(initialBookmark, defaultGroupName) {
        mutableStateOf(initialBookmark?.groupName ?: defaultGroupName)
    }
    var category by remember(initialBookmark) { mutableStateOf(initialBookmark?.category ?: SpotCategory.SIGHTSEEING) }
    var address by remember(initialBookmark) { mutableStateOf(initialBookmark?.address.orEmpty()) }
    var latitude by remember(initialBookmark) { mutableStateOf(initialBookmark?.latitude) }
    var longitude by remember(initialBookmark) { mutableStateOf(initialBookmark?.longitude) }
    var memo by remember(initialBookmark) { mutableStateOf(initialBookmark?.memo.orEmpty()) }
    var imageUrl by remember(initialBookmark) { mutableStateOf(initialBookmark?.imageUrl.orEmpty()) }
    var googleMapsUrl by remember(initialBookmark) { mutableStateOf(initialBookmark?.googleMapsUrl.orEmpty()) }

    var searchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<PlaceSearchResult>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    var showMapPicker by remember { mutableStateOf(false) }
    var showLinkDialog by remember { mutableStateOf(false) }
    var previewMapFocusKey by remember { mutableIntStateOf(0) }

    fun runSearch() {
        val q = searchQuery.trim()
        if (q.length < 2) {
            Toast.makeText(context, "검색어를 2글자 이상 입력해 주세요.", Toast.LENGTH_SHORT).show()
            return
        }
        scope.launch {
            isSearching = true
            searchResults = placeSearchClient.searchPlaces(q, customTourApiKey)
            isSearching = false
            if (searchResults.isEmpty()) {
                statusMessage = "검색 결과가 없습니다. '지도에서 찾기'를 눌러 직접 핀을 찍어 보세요."
            } else {
                statusMessage = null
            }
        }
    }

    fun submitSave() {
        if (title.trim().isEmpty()) {
            Toast.makeText(context, "장소 이름을 입력해 주세요.", Toast.LENGTH_SHORT).show()
            return
        }
        onSave(
            SavedPlaceBookmark(
                id = initialBookmark?.id ?: UUID.randomUUID().toString(),
                name = title.trim(),
                category = category,
                groupName = groupName.trim(),
                address = address.trim(),
                latitude = latitude,
                longitude = longitude,
                memo = memo.trim(),
                imageUrl = imageUrl,
                googleMapsUrl = googleMapsUrl,
                createdAtMs = initialBookmark?.createdAtMs ?: System.currentTimeMillis(),
            ),
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Default.Close, contentDescription = "닫기")
                        }
                    },
                    title = {
                        Text(
                            text = if (initialBookmark == null) "새 장소 북마크 저장" else "북마크 수정",
                            fontWeight = FontWeight.Bold,
                        )
                    },
                    actions = {
                        TextButton(
                            enabled = title.trim().isNotEmpty(),
                            onClick = { submitSave() },
                        ) {
                            Text("저장", fontWeight = FontWeight.Bold)
                        }
                    },
                )
            },
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .navigationBarsPadding()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    label = { Text("장소 검색 (국내·해외)") },
                    placeholder = { Text("예: 시즈오카 이온몰, 성산일출봉") },
                    singleLine = true,
                    trailingIcon = {
                        if (isSearching) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            IconButton(onClick = { runSearch() }) {
                                Icon(Icons.Default.Search, contentDescription = "검색")
                            }
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { runSearch() }),
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    OutlinedButton(
                        onClick = { showMapPicker = true },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Default.AddLocationAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("지도에서 찾기", style = MaterialTheme.typography.labelMedium)
                    }
                    OutlinedButton(
                        onClick = { showLinkDialog = true },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("구글맵 링크", style = MaterialTheme.typography.labelMedium)
                    }
                }

                statusMessage?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }

                if (searchResults.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 180.dp),
                        ) {
                            items(searchResults) { item ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            title = item.name
                                            address = item.address
                                            latitude = item.latitude
                                            longitude = item.longitude
                                            category = item.category
                                            if (item.imageUrl.isNotBlank()) imageUrl = item.imageUrl
                                            previewMapFocusKey++
                                            searchResults = emptyList()
                                            statusMessage = "'${item.name}' 위치가 입력되었습니다."
                                        }
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${item.name} (${item.source})",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (item.address.isNotBlank()) {
                                            Text(
                                                text = item.address,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                HorizontalDivider()

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("장소 이름 *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = groupName,
                    onValueChange = { groupName = it },
                    label = { Text("북마크 카테고리 / 폴더 (선택)") },
                    placeholder = { Text("예: 제주도, 도쿄, 시즈오카, 꼭 갈 맛집") },
                    leadingIcon = { Icon(Icons.Default.Folder, contentDescription = null) },
                    trailingIcon = {
                        if (groupName.isNotEmpty()) {
                            IconButton(onClick = { groupName = "" }) {
                                Icon(Icons.Default.Close, contentDescription = "지우기")
                            }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                val quickGroups = remember(existingGroups) {
                    (existingGroups + listOf("가고 싶은 곳", "맛집 리스트", "숙소 후보"))
                        .distinct()
                        .take(8)
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    quickGroups.forEach { g ->
                        FilterChip(
                            selected = groupName.trim() == g,
                            onClick = { groupName = if (groupName.trim() == g) "" else g },
                            label = { Text(g) },
                        )
                    }
                }

                Text("장소 유형", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    SpotCategory.entries.forEach { cat ->
                        FilterChip(
                            selected = cat == category,
                            onClick = { category = cat },
                            label = { Text(cat.label) },
                        )
                    }
                }

                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    label = { Text("주소") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (latitude != null && longitude != null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    text = String.format(Locale.US, "선택된 위치 (%.5f, %.5f)", latitude, longitude),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.tertiary,
                                )
                                TextButton(onClick = { showMapPicker = true }) {
                                    Text("지도에서 조정")
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(135.dp),
                            ) {
                                PlanLogMapView(
                                    spots = emptyList(),
                                    pickedPin = latitude!! to longitude!!,
                                    pinFocusKey = previewMapFocusKey,
                                    showSelectedOverlay = false,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = memo,
                    onValueChange = { memo = it },
                    label = { Text("메모 / 추천 메뉴 / 팁") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )

                Button(
                    enabled = title.trim().isNotEmpty(),
                    onClick = { submitSave() },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.Check, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (initialBookmark == null) "북마크에 저장하기" else "수정 완료")
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    if (showMapPicker) {
        MapLocationPickerDialog(
            initialQuery = searchQuery.ifBlank { title },
            initialLat = latitude ?: 37.5665,
            initialLng = longitude ?: 126.9780,
            customTourApiKey = customTourApiKey,
            placeSearchClient = placeSearchClient,
            onDismiss = { showMapPicker = false },
            onConfirm = { picked ->
                latitude = picked.latitude
                longitude = picked.longitude
                previewMapFocusKey++
                if (picked.address.isNotBlank()) address = picked.address
                if (picked.name.isNotBlank() && (title.isBlank() || picked.isFromSearch)) title = picked.name
                if (picked.category != null) category = picked.category
                if (picked.imageUrl.isNotBlank() && imageUrl.isBlank()) imageUrl = picked.imageUrl
                showMapPicker = false
                statusMessage = "지도에서 선택한 위치가 반영되었습니다."
            },
        )
    }

    if (showLinkDialog) {
        var linkInput by remember { mutableStateOf(clipboard.getText()?.text.orEmpty()) }
        var isParsing by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { if (!isParsing) showLinkDialog = false },
            title = { Text("구글맵 링크로 북마크 불러오기", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Google Maps에서 '공유 → 링크 복사'한 텍스트나 URL을 붙여넣으세요.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = linkInput,
                        onValueChange = { linkInput = it },
                        label = { Text("Google Maps URL 또는 공유 텍스트") },
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = !isParsing && linkInput.isNotBlank(),
                    onClick = {
                        scope.launch {
                            isParsing = true
                            val parsed = GoogleMapsLinkParser.parseSharedText(linkInput)
                            if (parsed != null) {
                                if (parsed.title.isNotBlank()) title = parsed.title
                                if (parsed.address.isNotBlank()) address = parsed.address
                                val resolvedLatLng = if (parsed.latitude != null && parsed.longitude != null) {
                                    parsed.latitude to parsed.longitude
                                } else {
                                    placeSearchClient.geocodeCoordinates(parsed.title, parsed.address)
                                }
                                if (resolvedLatLng != null) {
                                    latitude = resolvedLatLng.first
                                    longitude = resolvedLatLng.second
                                    previewMapFocusKey++
                                    if (address.isBlank() || title.isBlank() || title == "구글 지도 공유 장소") {
                                        val (resolvedName, resolvedAddr) = placeSearchClient.reverseGeocodePlace(
                                            resolvedLatLng.first,
                                            resolvedLatLng.second,
                                        )
                                        if ((title.isBlank() || title == "구글 지도 공유 장소") && resolvedName.isNotBlank()) {
                                            title = resolvedName
                                        }
                                        if (address.isBlank() && resolvedAddr.isNotBlank()) {
                                            address = resolvedAddr
                                        }
                                    }
                                }
                                if (parsed.sourceUrl.isNotBlank()) googleMapsUrl = parsed.sourceUrl
                                statusMessage = "구글 지도 링크에서 장소 정보를 가져왔습니다."
                            } else {
                                statusMessage = "좌표나 장소 정보를 찾지 못했습니다."
                            }
                            isParsing = false
                            showLinkDialog = false
                        }
                    },
                ) {
                    Text(if (isParsing) "해석 중..." else "적용")
                }
            },
            dismissButton = {
                TextButton(enabled = !isParsing, onClick = { showLinkDialog = false }) { Text("취소") }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddBookmarkToTripDialog(
    bookmark: SavedPlaceBookmark,
    trips: List<TripPlan>,
    onDismiss: () -> Unit,
    onConfirm: (tripId: String, dayNumber: Int) -> Unit,
) {
    var selectedTripId by remember(trips) { mutableStateOf(trips.firstOrNull()?.id.orEmpty()) }
    val selectedTrip = trips.firstOrNull { it.id == selectedTripId }
    var selectedDay by remember(selectedTripId) { mutableIntStateOf(1) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("'${bookmark.name}' 일정에 넣기", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
        },
        confirmButton = {
            Button(
                enabled = selectedTrip != null,
                onClick = { onConfirm(selectedTripId, selectedDay) },
            ) {
                Text("일정에 추가")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("취소") }
        },
    )
}

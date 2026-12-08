package com.kkubunge.planlog.ui.editor

import android.app.TimePickerDialog
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kkubunge.planlog.maps.GoogleMapsLinkParser
import com.kkubunge.planlog.model.PlaceSearchResult
import com.kkubunge.planlog.model.SavedPlaceBookmark
import com.kkubunge.planlog.model.SpotCategory
import com.kkubunge.planlog.model.TravelSpot
import com.kkubunge.planlog.network.PlaceSearchClient
import com.kkubunge.planlog.ui.components.PlanLogMapView
import com.kkubunge.planlog.util.MemoImageCompressor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SpotEditorSheet(
    dayCount: Int,
    initialDay: Int,
    initialSpot: TravelSpot?,
    customTourApiKey: String,
    placeSearchClient: PlaceSearchClient,
    bookmarks: List<SavedPlaceBookmark>,
    onSaveBookmark: (SavedPlaceBookmark) -> Unit,
    onDeleteBookmark: (String) -> Unit,
    onDismiss: () -> Unit,
    onSave: (TravelSpot) -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var searchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<PlaceSearchResult>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }

    var dayNumber by remember { mutableIntStateOf(initialSpot?.dayNumber ?: initialDay.coerceIn(1, dayCount.coerceAtLeast(1))) }
    var title by remember { mutableStateOf(initialSpot?.title ?: "") }
    var category by remember { mutableStateOf(initialSpot?.category ?: SpotCategory.SIGHTSEEING) }
    var startTime by remember { mutableStateOf(initialSpot?.startTime ?: "10:00") }
    var address by remember { mutableStateOf(initialSpot?.address ?: "") }
    var latitude by remember { mutableStateOf(initialSpot?.latitude) }
    var longitude by remember { mutableStateOf(initialSpot?.longitude) }
    var costText by remember {
        mutableStateOf(if ((initialSpot?.estimatedCostWon ?: 0L) > 0L) initialSpot!!.estimatedCostWon.toString() else "")
    }
    var memo by remember { mutableStateOf(initialSpot?.memo ?: "") }
    var imageUrl by remember { mutableStateOf(initialSpot?.imageUrl ?: "") }
    var googleMapsUrl by remember { mutableStateOf(initialSpot?.googleMapsUrl ?: "") }
    val memoImages = remember(initialSpot?.id) {
        mutableStateListOf<String>().apply { addAll(initialSpot?.memoImages.orEmpty()) }
    }

    var showMapPicker by remember { mutableStateOf(false) }
    var showLinkDialog by remember { mutableStateOf(false) }
    var showBookmarkPicker by remember { mutableStateOf(false) }
    var linkStatusMessage by remember { mutableStateOf<String?>(null) }

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents(),
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val remain = (6 - memoImages.size).coerceAtLeast(0)
            val targets = uris.take(remain)
            val compressed = withContext(Dispatchers.IO) {
                targets.mapNotNull { uri -> MemoImageCompressor.compressUriToDataUrl(context, uri) }
            }
            memoImages.addAll(compressed)
            if (uris.size > remain) {
                Toast.makeText(context, "메모 사진은 최대 6장까지 첨부할 수 있습니다.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun runSearch() {
        val q = searchQuery.trim()
        if (q.length < 2) return
        scope.launch {
            isSearching = true
            searchResults = placeSearchClient.searchPlaces(q, customTourApiKey)
            isSearching = false
        }
    }

    // 아래로 스크롤/드래그해도 절대 닫히지 않도록 고정 전체화면 Dialog 사용
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
        ),
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Default.Close, contentDescription = "닫기")
                        }
                    },
                    title = {
                        Text(
                            text = if (initialSpot == null) "일정 장소 추가" else "장소 수정",
                            fontWeight = FontWeight.Bold,
                        )
                    },
                    actions = {
                        TextButton(
                            enabled = title.trim().isNotEmpty(),
                            onClick = {
                                val saved = TravelSpot(
                                    id = initialSpot?.id ?: UUID.randomUUID().toString(),
                                    dayNumber = dayNumber,
                                    orderIndex = initialSpot?.orderIndex ?: 0,
                                    title = title.trim(),
                                    category = category,
                                    startTime = startTime,
                                    durationMinutes = initialSpot?.durationMinutes ?: 60,
                                    address = address.trim(),
                                    latitude = latitude,
                                    longitude = longitude,
                                    estimatedCostWon = costText.toLongOrNull() ?: 0L,
                                    memo = memo.trim(),
                                    imageUrl = imageUrl,
                                    googleMapsUrl = googleMapsUrl,
                                    isCompleted = initialSpot?.isCompleted ?: false,
                                    nextTravelMode = initialSpot?.nextTravelMode ?: "transit",
                                    memoImages = memoImages.toList(),
                                )
                                onSave(saved)
                            },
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
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    label = { Text("장소 검색 (관광지, 맛집, 카페, 해외 도시 등)") },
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

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { showBookmarkPicker = true },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Default.Bookmarks, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("북마크(${bookmarks.size})", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { showMapPicker = true },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Default.AddLocationAlt, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("지도 찍기", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { showLinkDialog = true },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("구글맵 링크", maxLines = 1)
                    }
                }

                if (!linkStatusMessage.isNullOrBlank()) {
                    Text(
                        text = linkStatusMessage!!,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }

                if (searchResults.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "검색 결과 (${searchResults.size}건) — 눌러서 선택",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            searchResults.take(6).forEach { item ->
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            title = item.name
                                            if (item.address.isNotBlank()) address = item.address
                                            if (item.latitude != null && item.longitude != null) {
                                                latitude = item.latitude
                                                longitude = item.longitude
                                            }
                                            category = item.category
                                            if (item.imageUrl.isNotBlank()) imageUrl = item.imageUrl
                                            searchResults = emptyList()
                                        },
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Row(
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Text(
                                                text = item.name,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            Text(
                                                text = item.source,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                        }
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

                Text("일차 선택", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    for (d in 1..dayCount.coerceAtLeast(1)) {
                        FilterChip(
                            selected = d == dayNumber,
                            onClick = { dayNumber = d },
                            label = { Text("Day $d") },
                        )
                    }
                }

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("장소 이름 *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Text("카테고리", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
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

                OutlinedButton(
                    onClick = {
                        val parts = startTime.split(":")
                        val h = parts.getOrNull(0)?.toIntOrNull() ?: 10
                        val m = parts.getOrNull(1)?.toIntOrNull() ?: 0
                        TimePickerDialog(
                            context,
                            { _, selH, selM ->
                                startTime = String.format(Locale.US, "%02d:%02d", selH, selM)
                            },
                            h,
                            m,
                            true,
                        ).show()
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("시작 시간: $startTime")
                }

                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    label = { Text("주소") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (latitude != null && longitude != null) {
                    Text(
                        text = String.format(Locale.US, "GPS 좌표 연결됨: %.5f, %.5f", latitude, longitude),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }

                OutlinedTextField(
                    value = costText,
                    onValueChange = { costText = it.filter { ch -> ch.isDigit() } },
                    label = { Text("예상 경비 (원)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = memo,
                    onValueChange = { memo = it },
                    label = { Text("메모 / 예약번호 / 팁") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )

                // 메모 그림 파일 첨부
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "메모 사진 첨부 (${memoImages.size}/6)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        enabled = memoImages.size < 6,
                        onClick = { imagePickerLauncher.launch("image/*") },
                    ) {
                        Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("그림/사진 추가")
                    }
                }

                if (memoImages.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(memoImages) { idx, dataUrl ->
                            val bmp = remember(dataUrl) { MemoImageCompressor.decodeDataUrlToImageBitmap(dataUrl) }
                            Box(
                                modifier = Modifier
                                    .size(84.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                            ) {
                                if (bmp != null) {
                                    Image(
                                        bitmap = bmp,
                                        contentDescription = "메모 첨부 이미지",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(4.dp)
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.65f))
                                        .clickable { memoImages.removeAt(idx) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "삭제",
                                        tint = Color.White,
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                OutlinedButton(
                    enabled = title.trim().isNotEmpty(),
                    onClick = {
                        onSaveBookmark(
                            SavedPlaceBookmark(
                                name = title.trim(),
                                category = category,
                                address = address.trim(),
                                latitude = latitude,
                                longitude = longitude,
                                memo = memo.trim(),
                                imageUrl = imageUrl,
                                googleMapsUrl = googleMapsUrl,
                            ),
                        )
                        linkStatusMessage = "'${title.trim()}' 장소를 북마크에 따로 저장했습니다."
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("이 장소 북마크에 따로 저장하기")
                }

                Button(
                    enabled = title.trim().isNotEmpty(),
                    onClick = {
                        val saved = TravelSpot(
                            id = initialSpot?.id ?: UUID.randomUUID().toString(),
                            dayNumber = dayNumber,
                            orderIndex = initialSpot?.orderIndex ?: 0,
                            title = title.trim(),
                            category = category,
                            startTime = startTime,
                            durationMinutes = initialSpot?.durationMinutes ?: 60,
                            address = address.trim(),
                            latitude = latitude,
                            longitude = longitude,
                            estimatedCostWon = costText.toLongOrNull() ?: 0L,
                            memo = memo.trim(),
                            imageUrl = imageUrl,
                            googleMapsUrl = googleMapsUrl,
                            isCompleted = initialSpot?.isCompleted ?: false,
                            nextTravelMode = initialSpot?.nextTravelMode ?: "transit",
                            memoImages = memoImages.toList(),
                        )
                        onSave(saved)
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.Check, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (initialSpot == null) "일정에 추가하기" else "수정 완료")
                }
                Spacer(modifier = Modifier.height(20.dp))
            }
        }
    }

    if (showMapPicker) {
        MapLocationPickerDialog(
            initialLat = latitude ?: 37.5665,
            initialLng = longitude ?: 126.9780,
            onDismiss = { showMapPicker = false },
            onConfirm = { pickedLat, pickedLng ->
                latitude = pickedLat
                longitude = pickedLng
                showMapPicker = false
                scope.launch {
                    val resolvedAddr = placeSearchClient.reverseGeocode(pickedLat, pickedLng)
                    if (resolvedAddr.isNotBlank()) {
                        address = resolvedAddr
                        if (title.isBlank()) {
                            title = resolvedAddr.substringAfterLast(" ").ifBlank { "지도 선택 장소" }
                        }
                    }
                    linkStatusMessage = "지도에서 선택한 위치가 반영되었습니다."
                }
            },
        )
    }

    if (showLinkDialog) {
        var linkInput by remember { mutableStateOf(clipboard.getText()?.text.orEmpty()) }
        var isParsing by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { if (!isParsing) showLinkDialog = false },
            title = { Text("구글맵 링크로 장소 불러오기", fontWeight = FontWeight.Bold) },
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
                            isParsing = false
                            if (parsed != null) {
                                if (parsed.title.isNotBlank()) title = parsed.title
                                if (parsed.latitude != null && parsed.longitude != null) {
                                    latitude = parsed.latitude
                                    longitude = parsed.longitude
                                    val resolvedAddr = placeSearchClient.reverseGeocode(parsed.latitude, parsed.longitude)
                                    if (resolvedAddr.isNotBlank() && address.isBlank()) {
                                        address = resolvedAddr
                                    }
                                }
                                if (parsed.sourceUrl.isNotBlank()) googleMapsUrl = parsed.sourceUrl
                                linkStatusMessage = "구글 지도 링크에서 장소 정보를 가져왔습니다."
                                showLinkDialog = false
                            } else {
                                linkStatusMessage = "좌표나 장소 정보를 찾지 못했습니다."
                                showLinkDialog = false
                            }
                        }
                    },
                ) {
                    Text(if (isParsing) "해석 중..." else "적용")
                }
            },
            dismissButton = {
                TextButton(enabled = !isParsing, onClick = { showLinkDialog = false }) {
                    Text("취소")
                }
            },
        )
    }

    if (showBookmarkPicker) {
        BookmarkPickerDialog(
            bookmarks = bookmarks,
            onDismiss = { showBookmarkPicker = false },
            onSelect = { bm ->
                title = bm.name
                category = bm.category
                if (bm.address.isNotBlank()) address = bm.address
                if (bm.latitude != null && bm.longitude != null) {
                    latitude = bm.latitude
                    longitude = bm.longitude
                }
                if (bm.memo.isNotBlank()) memo = bm.memo
                if (bm.imageUrl.isNotBlank()) imageUrl = bm.imageUrl
                if (bm.googleMapsUrl.isNotBlank()) googleMapsUrl = bm.googleMapsUrl
                showBookmarkPicker = false
                linkStatusMessage = "북마크 '${bm.name}' 정보를 불러왔습니다."
            },
            onDelete = onDeleteBookmark,
        )
    }
}

@Composable
private fun BookmarkPickerDialog(
    bookmarks: List<SavedPlaceBookmark>,
    onDismiss: () -> Unit,
    onSelect: (SavedPlaceBookmark) -> Unit,
    onDelete: (String) -> Unit,
) {
    var filterQuery by remember { mutableStateOf("") }
    val filtered = remember(bookmarks, filterQuery) {
        val q = filterQuery.trim().lowercase()
        if (q.isEmpty()) bookmarks else bookmarks.filter {
            it.name.lowercase().contains(q) || it.address.lowercase().contains(q)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("저장된 장소 북마크 불러오기", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = filterQuery,
                    onValueChange = { filterQuery = it },
                    label = { Text("북마크 검색") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (filtered.isEmpty()) {
                    Text(
                        text = "저장된 장소 북마크가 없습니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(280.dp),
                    ) {
                        items(filtered, key = { it.id }) { bm ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelect(bm) },
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.padding(10.dp),
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(bm.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                                        Text(
                                            text = listOf(bm.category.label, bm.address).filter { it.isNotBlank() }.joinToString(" · "),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    IconButton(onClick = { onDelete(bm.id) }, modifier = Modifier.size(30.dp)) {
                                        Icon(Icons.Default.DeleteOutline, contentDescription = "삭제", modifier = Modifier.size(16.dp))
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
fun MapLocationPickerDialog(
    initialLat: Double,
    initialLng: Double,
    onDismiss: () -> Unit,
    onConfirm: (Double, Double) -> Unit,
) {
    var pickedPin by remember { mutableStateOf(initialLat to initialLng) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("지도에서 위치 찍기", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            text = String.format(Locale.US, "지도를 탭해 핀 이동 (%.5f, %.5f)", pickedPin.first, pickedPin.second),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = onDismiss) { Text("취소") }
                    Button(onClick = { onConfirm(pickedPin.first, pickedPin.second) }) { Text("이 위치 선택") }
                }
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    PlanLogMapView(
                        spots = emptyList(),
                        pickedPin = pickedPin,
                        onMapTap = { lat, lng -> pickedPin = lat to lng },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}

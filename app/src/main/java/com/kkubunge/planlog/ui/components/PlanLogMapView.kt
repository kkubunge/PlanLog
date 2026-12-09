package com.kkubunge.planlog.ui.components

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.kkubunge.planlog.model.TravelSpot
import com.kkubunge.planlog.util.TripDateUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sinh
import kotlin.math.tan

private object MapTileLoader {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    private val semaphore = Semaphore(4)
    private val cache = object : LruCache<String, ImageBitmap>(300) {}
    private val failedKeyTimestamps = mutableMapOf<String, Long>()
    private const val FAILED_RETRY_COOLDOWN_MS = 30_000L

    fun getCached(z: Int, x: Int, y: Int): ImageBitmap? = cache.get("$z/$x/$y")

    suspend fun loadTile(z: Int, x: Int, y: Int): ImageBitmap? = withContext(Dispatchers.IO) {
        val key = "$z/$x/$y"
        cache.get(key)?.let { return@withContext it }
        val now = System.currentTimeMillis()
        synchronized(failedKeyTimestamps) {
            val failedAt = failedKeyTimestamps[key]
            if (failedAt != null && now - failedAt < FAILED_RETRY_COOLDOWN_MS) {
                return@withContext null
            }
        }

        val maxIdx = 1 shl z
        if (y < 0 || y >= maxIdx) return@withContext null
        val wrappedX = ((x % maxIdx) + maxIdx) % maxIdx

        semaphore.withPermit {
            cache.get(key)?.let { return@withPermit it }
            val urls = listOf(
                "https://mt1.google.com/vt/lyrs=m&hl=ko&scale=2&x=$wrappedX&y=$y&z=$z",
                "https://tile.openstreetmap.org/$z/$wrappedX/$y.png",
                "https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/$z/$y/$wrappedX",
            )
            for (url in urls) {
                val bmp = runCatching {
                    val req = Request.Builder()
                        .url(url)
                        .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) PlanLog/1.0")
                        .build()
                    httpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use null
                        val bytes = resp.body?.bytes() ?: return@use null
                        if (bytes.size < 250) return@use null
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                    }
                }.getOrNull()
                if (bmp != null) {
                    synchronized(failedKeyTimestamps) { failedKeyTimestamps.remove(key) }
                    cache.put(key, bmp)
                    return@withPermit bmp
                }
            }
            synchronized(failedKeyTimestamps) { failedKeyTimestamps[key] = System.currentTimeMillis() }
            null
        }
    }
}

private fun lngToWorldX(lng: Double): Double = ((lng + 180.0) / 360.0).coerceIn(0.0, 1.0)

private fun latToWorldY(lat: Double): Double {
    val clamped = lat.coerceIn(-85.0511, 85.0511)
    val rad = Math.toRadians(clamped)
    return ((1.0 - ln(tan(rad) + 1.0 / cos(rad)) / PI) / 2.0).coerceIn(0.0, 1.0)
}

private fun worldXToLng(wx: Double): Double = (wx.coerceIn(0.0, 1.0) * 360.0) - 180.0

private fun worldYToLat(wy: Double): Double {
    val n = PI - 2.0 * PI * wy.coerceIn(0.0, 1.0)
    return Math.toDegrees(atan(sinh(n)))
}

private fun fitSpotsBounds(
    spots: List<TravelSpot>,
    widthPx: Float,
    heightPx: Float,
    baseTilePx: Float,
    defaultLat: Double = 37.5665,
    defaultLng: Double = 126.9780,
): Triple<Double, Double, Double> {
    if (spots.isEmpty()) {
        return Triple(lngToWorldX(defaultLng), latToWorldY(defaultLat), 12.2)
    }
    val minWx = spots.minOf { lngToWorldX(it.longitude!!) }
    val maxWx = spots.maxOf { lngToWorldX(it.longitude!!) }
    val minWy = spots.minOf { latToWorldY(it.latitude!!) }
    val maxWy = spots.maxOf { latToWorldY(it.latitude!!) }
    val centerWx = (minWx + maxWx) / 2.0
    val centerWy = (minWy + maxWy) / 2.0

    val spanX = (maxWx - minWx).coerceAtLeast(1e-6)
    val spanY = (maxWy - minWy).coerceAtLeast(1e-6)
    if (spots.size == 1 || (spanX < 1e-5 && spanY < 1e-5)) {
        return Triple(centerWx, centerWy, 14.5)
    }

    val availW = (widthPx * 0.74f).coerceAtLeast(120f)
    val availH = (heightPx * 0.68f).coerceAtLeast(120f)
    val zoomX = ln(availW / (baseTilePx * spanX)) / ln(2.0)
    val zoomY = ln(availH / (baseTilePx * spanY)) / ln(2.0)
    val fitZ = minOf(zoomX, zoomY).coerceIn(4.0, 15.8)
    return Triple(centerWx, centerWy, fitZ)
}

@Composable
fun PlanLogMapView(
    spots: List<TravelSpot>,
    focusSpotId: String? = null,
    focusRequestKey: Int = 0,
    pickedPin: Pair<Double, Double>? = null,
    pinFocusKey: Int = 0,
    showSelectedOverlay: Boolean = true,
    onSpotClick: ((TravelSpot) -> Unit)? = null,
    onOpenInGoogleMaps: ((TravelSpot) -> Unit)? = null,
    onMapTap: ((Double, Double) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val validSpots = remember(spots) {
        spots.filter { it.hasCoordinates }
    }
    // 좌표·순서 변화 시에만 카메라를 자동 맞춤하여 완료 체크/메모 수정 등으로 줌/패닝이 리셋되지 않도록 함
    val coordSignature = remember(validSpots) {
        validSpots.map { Triple(it.id, it.latitude, it.longitude) }
    }
    val density = LocalDensity.current
    val baseTilePx = with(density) { 210.dp.toPx() }

    BoxWithConstraints(
        modifier = modifier
            .clipToBounds()
            .background(Color(0xFFE9EDF2)),
    ) {
        val widthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val heightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)

        val initLat = pickedPin?.first ?: validSpots.firstOrNull()?.latitude ?: 37.5665
        val initLng = pickedPin?.second ?: validSpots.firstOrNull()?.longitude ?: 126.9780

        var zoomLevel by remember { mutableDoubleStateOf(12.2) }
        var centerWx by remember { mutableDoubleStateOf(lngToWorldX(initLng)) }
        var centerWy by remember { mutableDoubleStateOf(latToWorldY(initLat)) }
        var selectedSpotId by remember(coordSignature) { mutableIntStateOf(0) }
        var activeSpotId by remember(coordSignature) { androidx.compose.runtime.mutableStateOf(validSpots.firstOrNull()?.id) }
        var tileRedrawTick by remember { mutableIntStateOf(0) }

        val hasPickedPin = pickedPin != null
        LaunchedEffect(coordSignature, hasPickedPin, widthPx, heightPx) {
            if (pickedPin != null) {
                centerWx = lngToWorldX(pickedPin.second)
                centerWy = latToWorldY(pickedPin.first)
                zoomLevel = 14.5
            } else {
                val (cWx, cWy, fitZ) = fitSpotsBounds(validSpots, widthPx, heightPx, baseTilePx)
                centerWx = cWx
                centerWy = cWy
                zoomLevel = fitZ
            }
            if (activeSpotId == null || validSpots.none { it.id == activeSpotId }) {
                activeSpotId = validSpots.firstOrNull()?.id
            }
            selectedSpotId++
        }

        LaunchedEffect(focusSpotId, focusRequestKey) {
            val targetId = focusSpotId ?: return@LaunchedEffect
            val target = validSpots.firstOrNull { it.id == targetId } ?: return@LaunchedEffect
            activeSpotId = target.id
            centerWx = lngToWorldX(target.longitude!!)
            centerWy = latToWorldY(target.latitude!!)
            if (zoomLevel < 14.2) zoomLevel = 14.2
        }

        LaunchedEffect(pinFocusKey) {
            val pin = pickedPin ?: return@LaunchedEffect
            if (pinFocusKey > 0) {
                centerWx = lngToWorldX(pin.second)
                centerWy = latToWorldY(pin.first)
                if (zoomLevel < 14.8) zoomLevel = 14.8
            }
        }

        val tileZ = floor(zoomLevel).toInt().coerceIn(3, 18)
        val worldSizePx = baseTilePx * 2.0.pow(zoomLevel)
        val tileDisplayPx = (worldSizePx / (1 shl tileZ).toDouble()).toFloat()
        val halfW = widthPx / 2f
        val halfH = heightPx / 2f

        val cxTile = centerWx * (1 shl tileZ)
        val cyTile = centerWy * (1 shl tileZ)
        val minTileX = floor(cxTile - halfW / tileDisplayPx).toInt() - 1
        val maxTileX = ceil(cxTile + halfW / tileDisplayPx).toInt() + 1
        val minTileY = floor(cyTile - halfH / tileDisplayPx).toInt().coerceAtLeast(0)
        val maxTileY = ceil(cyTile + halfH / tileDisplayPx).toInt().coerceAtMost((1 shl tileZ) - 1)

        LaunchedEffect(tileZ, minTileX, maxTileX, minTileY, maxTileY) {
            for (tx in minTileX..maxTileX) {
                for (ty in minTileY..maxTileY) {
                    if (MapTileLoader.getCached(tileZ, tx, ty) == null) {
                        launch {
                            val loaded = MapTileLoader.loadTile(tileZ, tx, ty)
                            if (loaded != null) tileRedrawTick++
                        }
                    }
                }
            }
        }

        val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(14f, 9f), 0f) }

        val gestureMod = Modifier
            .fillMaxSize()
            .pointerInput(widthPx, heightPx) {
                detectTransformGestures { centroid, pan, gestureZoom, _ ->
                    val oldWorldPx = baseTilePx * 2.0.pow(zoomLevel)
                    val anchorWx = centerWx + (centroid.x - halfW) / oldWorldPx
                    val anchorWy = centerWy + (centroid.y - halfH) / oldWorldPx

                    val newZoom = (zoomLevel + ln(gestureZoom.toDouble()) / ln(2.0)).coerceIn(3.5, 18.2)
                    val newWorldPx = baseTilePx * 2.0.pow(newZoom)

                    centerWx = (anchorWx - (centroid.x + pan.x - halfW) / newWorldPx).coerceIn(0.0, 1.0)
                    centerWy = (anchorWy - (centroid.y + pan.y - halfH) / newWorldPx).coerceIn(0.02, 0.98)
                    zoomLevel = newZoom
                }
            }
            .let { mod ->
                if (onMapTap != null) {
                    mod.pointerInput(onMapTap, widthPx, heightPx) {
                        detectTapGestures { offset ->
                            val currentWorldPx = baseTilePx * 2.0.pow(zoomLevel)
                            val tapWx = centerWx + (offset.x - halfW) / currentWorldPx
                            val tapWy = centerWy + (offset.y - halfH) / currentWorldPx
                            onMapTap(worldYToLat(tapWy), worldXToLng(tapWx))
                        }
                    }
                } else {
                    mod
                }
            }

        Canvas(modifier = gestureMod) {
            @Suppress("UNUSED_VARIABLE")
            val redraw = tileRedrawTick

            val gridStep = tileDisplayPx / 2f
            if (gridStep >= 16f) {
                var gx = 0f
                while (gx < size.width) {
                    drawLine(Color.Black.copy(alpha = 0.04f), Offset(gx, 0f), Offset(gx, size.height), 1f)
                    gx += gridStep
                }
                var gy = 0f
                while (gy < size.height) {
                    drawLine(Color.Black.copy(alpha = 0.04f), Offset(0f, gy), Offset(size.width, gy), 1f)
                    gy += gridStep
                }
            }

            val tileIntSize = IntSize(ceil(tileDisplayPx).toInt() + 1, ceil(tileDisplayPx).toInt() + 1)
            for (tx in minTileX..maxTileX) {
                for (ty in minTileY..maxTileY) {
                    val bmp = MapTileLoader.getCached(tileZ, tx, ty) ?: continue
                    val left = (halfW + (tx - cxTile) * tileDisplayPx).roundToInt()
                    val top = (halfH + (ty - cyTile) * tileDisplayPx).roundToInt()
                    drawImage(
                        image = bmp,
                        dstOffset = IntOffset(left, top),
                        dstSize = tileIntSize,
                        filterQuality = FilterQuality.High,
                    )
                }
            }

            // 같은 일차 내 순서대로 경로 점선 연결
            validSpots.groupBy { it.dayNumber }.forEach { (day, daySpots) ->
                if (daySpots.size > 1) {
                    val lineColor = TripDateUtils.dayColor(day)
                    val pts = daySpots.map { s ->
                        Offset(
                            x = (halfW + (lngToWorldX(s.longitude!!) - centerWx) * worldSizePx).toFloat(),
                            y = (halfH + (latToWorldY(s.latitude!!) - centerWy) * worldSizePx).toFloat(),
                        )
                    }
                    for (i in 0 until pts.lastIndex) {
                        drawLine(
                            color = lineColor,
                            start = pts[i],
                            end = pts[i + 1],
                            strokeWidth = 6f,
                            cap = StrokeCap.Round,
                            pathEffect = dashEffect,
                        )
                    }
                }
            }
        }

        // 일차별 번호 마커 (불변 맵으로 계산하여 재컴포지션 시 번호 변동 방지)
        val spotSeqMap = remember(validSpots) {
            buildMap {
                validSpots.groupBy { it.dayNumber }.forEach { (_, list) ->
                    list.forEachIndexed { idx, s -> put(s.id, idx + 1) }
                }
            }
        }
        validSpots.forEach { spot ->
            val seq = spotSeqMap[spot.id] ?: 1

            val px = (halfW + (lngToWorldX(spot.longitude!!) - centerWx) * worldSizePx).toFloat()
            val py = (halfH + (latToWorldY(spot.latitude!!) - centerWy) * worldSizePx).toFloat()
            if (px in -40f..(widthPx + 40f) && py in -40f..(heightPx + 40f)) {
                val isSelected = spot.id == activeSpotId
                val pinSizeDp = if (isSelected) 32.dp else 26.dp
                val pinSizePx = with(density) { pinSizeDp.toPx() }
                val dayColor = TripDateUtils.dayColor(spot.dayNumber)
                Box(
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                x = (px - pinSizePx / 2f).roundToInt(),
                                y = (py - pinSizePx / 2f).roundToInt(),
                            )
                        }
                        .size(pinSizeDp)
                        .clip(CircleShape)
                        .background(dayColor)
                        .border(if (isSelected) 3.dp else 2.dp, Color.White, CircleShape)
                        .clickable {
                            activeSpotId = spot.id
                            onSpotClick?.invoke(spot)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "$seq",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                }
            }
        }

        // 지도에서 직접 찍은 위치 핀
        if (pickedPin != null) {
            val px = (halfW + (lngToWorldX(pickedPin.second) - centerWx) * worldSizePx).toFloat()
            val py = (halfH + (latToWorldY(pickedPin.first) - centerWy) * worldSizePx).toFloat()
            val pinSizePx = with(density) { 36.dp.toPx() }
            Icon(
                imageVector = Icons.Default.Place,
                contentDescription = "선택 위치",
                tint = Color(0xFFE76F51),
                modifier = Modifier
                    .offset {
                        IntOffset(
                            x = (px - pinSizePx / 2f).roundToInt(),
                            y = (py - pinSizePx).roundToInt(),
                        )
                    }
                    .size(36.dp),
            )
        }

        // 선택된 스팟 말풍선 + 구글맵 바로 열기
        val activeSpot = validSpots.firstOrNull { it.id == activeSpotId }
        if (showSelectedOverlay && activeSpot != null && onMapTap == null) {
            Surface(
                color = Color(0xFF13202E).copy(alpha = 0.86f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Column(modifier = Modifier.weight(1f, fill = false)) {
                        Text(
                            text = "Day ${activeSpot.dayNumber} · ${activeSpot.title}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = listOf(activeSpot.startTime, activeSpot.category.label, activeSpot.address)
                                .filter { it.isNotBlank() }
                                .joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.8f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (onOpenInGoogleMaps != null) {
                        Surface(
                            color = MaterialTheme.colorScheme.primary,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.clickable { onOpenInGoogleMaps(activeSpot) },
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Map,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "구글맵",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }
            }
        }

        // 우측 하단 줌/전체맞춤 컨트롤
        Column(
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(10.dp),
        ) {
            MapIconBtn(
                icon = Icons.Default.Add,
                contentDescription = "확대",
                onClick = { zoomLevel = (zoomLevel + 1.0).coerceAtMost(18.2) },
            )
            MapIconBtn(
                icon = Icons.Default.Remove,
                contentDescription = "축소",
                onClick = { zoomLevel = (zoomLevel - 1.0).coerceAtLeast(3.5) },
            )
            if (validSpots.isNotEmpty()) {
                MapIconBtn(
                    icon = Icons.Default.CenterFocusStrong,
                    contentDescription = "전체 위치 맞춤",
                    onClick = {
                        val (cWx, cWy, fitZ) = fitSpotsBounds(validSpots, widthPx, heightPx, baseTilePx)
                        centerWx = cWx
                        centerWy = cWy
                        zoomLevel = fitZ
                    },
                )
            }
        }
    }
}

@Composable
private fun MapIconBtn(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    Surface(
        color = Color(0xFF13202E).copy(alpha = 0.78f),
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
        modifier = Modifier
            .size(34.dp)
            .clickable(onClick = onClick),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = Color.White,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

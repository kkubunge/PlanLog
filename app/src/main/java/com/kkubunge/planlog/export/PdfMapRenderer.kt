package com.kkubunge.planlog.export

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.ui.graphics.toArgb
import com.kkubunge.planlog.model.TravelSpot
import com.kkubunge.planlog.util.TripDateUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin

data class PdfMapViewport(
    val zoom: Int,
    val centerWorldX: Double,
    val centerWorldY: Double,
    val widthPx: Int,
    val heightPx: Int,
)

private data class IndexedCoordSpot(
    val seq: Int,
    val lat: Double,
    val lng: Double,
    val title: String,
)

private data class LoadedMapTile(
    val tileX: Int,
    val tileY: Int,
    val bitmap: Bitmap?,
)

object PdfMapRenderer {

    private const val TILE_SIZE = 256.0
    private const val MIN_LAT = -85.05112878
    private const val MAX_LAT = 85.05112878
    private const val MIN_ZOOM = 2
    private const val MAX_ZOOM = 16
    private const val SINGLE_SPOT_ZOOM = 14
    private const val USER_AGENT = "PlanLog/1.0 (Android PDF Map Renderer)"

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    fun latLngToWorldPixel(lat: Double, lng: Double, zoom: Int): Pair<Double, Double> {
        val clampedLat = lat.coerceIn(MIN_LAT, MAX_LAT)
        val scale = TILE_SIZE * 2.0.pow(zoom)
        val x = (lng + 180.0) / 360.0 * scale
        val sinLat = sin(Math.toRadians(clampedLat))
        val y = (0.5 - ln((1.0 + sinLat) / (1.0 - sinLat)) / (4.0 * PI)) * scale
        return x to y
    }

    fun computeDayMapViewport(
        coords: List<Pair<Double, Double>>,
        widthPx: Int,
        heightPx: Int,
        paddingPx: Int = 56,
    ): PdfMapViewport? {
        if (coords.isEmpty() || widthPx <= 0 || heightPx <= 0) return null

        if (coords.size == 1) {
            val (lat, lng) = coords[0]
            val (wx, wy) = latLngToWorldPixel(lat, lng, SINGLE_SPOT_ZOOM)
            return PdfMapViewport(
                zoom = SINGLE_SPOT_ZOOM,
                centerWorldX = wx,
                centerWorldY = wy,
                widthPx = widthPx,
                heightPx = heightPx,
            )
        }

        val usableW = (widthPx - paddingPx * 2).coerceAtLeast(64).toDouble()
        val usableH = (heightPx - paddingPx * 2).coerceAtLeast(64).toDouble()

        var chosenZoom = MIN_ZOOM
        var bestCenterX = 0.0
        var bestCenterY = 0.0

        for (z in MAX_ZOOM downTo MIN_ZOOM) {
            var minX = Double.POSITIVE_INFINITY
            var maxX = Double.NEGATIVE_INFINITY
            var minY = Double.POSITIVE_INFINITY
            var maxY = Double.NEGATIVE_INFINITY

            for ((lat, lng) in coords) {
                val (wx, wy) = latLngToWorldPixel(lat, lng, z)
                if (wx < minX) minX = wx
                if (wx > maxX) maxX = wx
                if (wy < minY) minY = wy
                if (wy > maxY) maxY = wy
            }

            val spanX = maxX - minX
            val spanY = maxY - minY
            if ((spanX <= usableW && spanY <= usableH) || z == MIN_ZOOM) {
                chosenZoom = if (spanX < 1.0 && spanY < 1.0) SINGLE_SPOT_ZOOM else z
                if (chosenZoom != z) {
                    val (wx, wy) = latLngToWorldPixel(coords[0].first, coords[0].second, chosenZoom)
                    bestCenterX = wx
                    bestCenterY = wy
                } else {
                    bestCenterX = (minX + maxX) / 2.0
                    bestCenterY = (minY + maxY) / 2.0
                }
                break
            }
        }

        return PdfMapViewport(
            zoom = chosenZoom,
            centerWorldX = bestCenterX,
            centerWorldY = bestCenterY,
            widthPx = widthPx,
            heightPx = heightPx,
        )
    }

    fun projectToPixel(lat: Double, lng: Double, viewport: PdfMapViewport): Pair<Float, Float> {
        val (wx, wy) = latLngToWorldPixel(lat, lng, viewport.zoom)
        val px = (wx - viewport.centerWorldX + viewport.widthPx / 2.0).toFloat()
        val py = (wy - viewport.centerWorldY + viewport.heightPx / 2.0).toFloat()
        return px to py
    }

    suspend fun renderDayRouteBitmap(
        dayNumber: Int,
        daySpots: List<TravelSpot>,
        widthPx: Int = 1046,
        heightPx: Int = 332,
    ): Bitmap? = withContext(Dispatchers.IO) {
        val indexedSpots = daySpots.mapIndexedNotNull { idx, spot ->
            if (spot.hasCoordinates) {
                IndexedCoordSpot(
                    seq = idx + 1,
                    lat = spot.latitude!!,
                    lng = spot.longitude!!,
                    title = spot.title,
                )
            } else {
                null
            }
        }
        if (indexedSpots.isEmpty()) return@withContext null

        val viewport = computeDayMapViewport(
            coords = indexedSpots.map { it.lat to it.lng },
            widthPx = widthPx,
            heightPx = heightPx,
            paddingPx = 56,
        ) ?: return@withContext null

        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // 오프라인/타일 실패 시에도 깔끔한 격자 배경 유지
        canvas.drawColor(Color.rgb(234, 240, 246))
        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(218, 226, 236)
            strokeWidth = 1f
        }
        var gx = 48f
        while (gx < widthPx) {
            canvas.drawLine(gx, 0f, gx, heightPx.toFloat(), gridPaint)
            gx += 48f
        }
        var gy = 48f
        while (gy < heightPx) {
            canvas.drawLine(0f, gy, widthPx.toFloat(), gy, gridPaint)
            gy += 48f
        }

        // 필요한 타일 범위 계산 후 병렬 다운로드
        val leftWorld = viewport.centerWorldX - widthPx / 2.0
        val topWorld = viewport.centerWorldY - heightPx / 2.0
        val rightWorld = viewport.centerWorldX + widthPx / 2.0
        val bottomWorld = viewport.centerWorldY + heightPx / 2.0

        val minTileX = floor(leftWorld / TILE_SIZE).toInt()
        val maxTileX = floor(rightWorld / TILE_SIZE).toInt()
        val maxTileIndex = (1 shl viewport.zoom) - 1
        val minTileY = floor(topWorld / TILE_SIZE).toInt().coerceIn(0, maxTileIndex)
        val maxTileY = floor(bottomWorld / TILE_SIZE).toInt().coerceIn(0, maxTileIndex)

        val tileCoords = mutableListOf<Pair<Int, Int>>()
        for (ty in minTileY..maxTileY) {
            for (tx in minTileX..maxTileX) {
                tileCoords.add(tx to ty)
            }
        }

        val loadedTiles = coroutineScope {
            val semaphore = Semaphore(6)
            tileCoords.map { (tx, ty) ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        LoadedMapTile(tx, ty, fetchTileBitmap(viewport.zoom, tx, ty))
                    }
                }
            }.awaitAll()
        }

        val tilePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        for (tile in loadedTiles) {
            val tileBmp = tile.bitmap ?: continue
            try {
                val destLeft = (tile.tileX * TILE_SIZE - leftWorld).toFloat()
                val destTop = (tile.tileY * TILE_SIZE - topWorld).toFloat()
                val dst = RectF(
                    destLeft,
                    destTop,
                    destLeft + TILE_SIZE.toFloat(),
                    destTop + TILE_SIZE.toFloat(),
                )
                canvas.drawBitmap(tileBmp, null, dst, tilePaint)
            } finally {
                tileBmp.recycle()
            }
        }

        val dayColorInt = TripDateUtils.dayColor(dayNumber).toArgb()
        val projectedPoints = indexedSpots.map { spot ->
            val (px, py) = projectToPixel(spot.lat, spot.lng, viewport)
            spot to (px to py)
        }

        // 동선 점선 경로 (흰색 외곽선 + 일차 색상 점선)
        if (projectedPoints.size >= 2) {
            val path = Path().apply {
                val first = projectedPoints.first().second
                moveTo(first.first, first.second)
                for (i in 1 until projectedPoints.size) {
                    val pt = projectedPoints[i].second
                    lineTo(pt.first, pt.second)
                }
            }
            val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                color = Color.argb(235, 255, 255, 255)
                strokeWidth = 9.5f
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            val routePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                color = dayColorInt
                strokeWidth = 5.5f
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                pathEffect = DashPathEffect(floatArrayOf(15f, 10f), 0f)
            }
            canvas.drawPath(path, haloPaint)
            canvas.drawPath(path, routePaint)
        }

        // 순번 원형 핀 (타임라인 실제 순번과 1:1 일치)
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(72, 0, 0, 0)
        }
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
        }
        val pinFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = dayColorInt
        }
        val pinTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }

        for ((spot, pt) in projectedPoints) {
            val cx = pt.first.coerceIn(22f, widthPx - 22f)
            val cy = pt.second.coerceIn(22f, heightPx - 22f)
            canvas.drawCircle(cx, cy + 3f, 17f, shadowPaint)
            canvas.drawCircle(cx, cy, 16.5f, ringPaint)
            canvas.drawCircle(cx, cy, 13.2f, pinFillPaint)

            val label = spot.seq.toString()
            pinTextPaint.textSize = if (label.length >= 3) 12.5f else 15f
            val baselineY = cy - (pinTextPaint.descent() + pinTextPaint.ascent()) / 2f
            canvas.drawText(label, cx, baselineY, pinTextPaint)
        }

        // 좌측 하단 Day 동선 배지
        val pillLabel = "Day $dayNumber 동선 (${indexedSpots.size}곳)"
        val pillTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 18.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val textW = pillTextPaint.measureText(pillLabel)
        val pillH = 38f
        val pillLeft = 14f
        val pillBottom = heightPx - 14f
        val pillTop = pillBottom - pillH
        val pillRight = pillLeft + 26f + textW + 16f
        val pillBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(208, 15, 23, 42)
        }
        canvas.drawRoundRect(
            RectF(pillLeft, pillTop, pillRight, pillBottom),
            pillH / 2f,
            pillH / 2f,
            pillBgPaint,
        )
        canvas.drawCircle(pillLeft + 16f, pillTop + pillH / 2f, 5.5f, pinFillPaint)
        val pillTextY = (pillTop + pillH / 2f) - (pillTextPaint.descent() + pillTextPaint.ascent()) / 2f
        canvas.drawText(pillLabel, pillLeft + 28f, pillTextY, pillTextPaint)

        bitmap
    }

    private fun fetchTileBitmap(zoom: Int, rawX: Int, y: Int): Bitmap? {
        val tileCount = 1 shl zoom
        if (y < 0 || y >= tileCount) return null
        val wrappedX = ((rawX % tileCount) + tileCount) % tileCount
        val urls = listOf(
            "https://mt1.google.com/vt/lyrs=m&hl=ko&scale=2&x=$wrappedX&y=$y&z=$zoom",
            "https://tile.openstreetmap.org/$zoom/$wrappedX/$y.png",
            "https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/$zoom/$y/$wrappedX",
        )
        for (url in urls) {
            val bmp = runCatching {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", USER_AGENT)
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching null
                    val bytes = resp.body?.bytes() ?: return@runCatching null
                    if (bytes.isEmpty()) return@runCatching null
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                }
            }.getOrNull()
            if (bmp != null) return bmp
        }
        return null
    }
}

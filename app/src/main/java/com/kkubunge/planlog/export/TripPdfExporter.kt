package com.kkubunge.planlog.export

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.widget.Toast
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.FileProvider
import com.kkubunge.planlog.model.TravelSpot
import com.kkubunge.planlog.model.TripPlan
import com.kkubunge.planlog.ui.theme.TripCoverColors
import com.kkubunge.planlog.util.GeoDistanceUtils
import com.kkubunge.planlog.util.MemoImageCompressor
import com.kkubunge.planlog.util.TripDateUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

data class PdfExportResult(
    val fileName: String,
    val savedLocationLabel: String,
    val shareFilePath: String,
    val pageCount: Int,
    val fileSizeBytes: Long,
)

object TripPdfExporter {

    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN_X = 36f
    private const val CONTENT_WIDTH = PAGE_WIDTH - MARGIN_X * 2f
    private const val BOTTOM_LIMIT = PAGE_HEIGHT - 44f

    fun buildSafePdfFileName(title: String, startDate: String): String {
        val cleanedTitle = title.trim()
            .replace(Regex("""[\\/:*?"<>|\r\n]+"""), " ")
            .replace(Regex("""\s+"""), "_")
            .trim('_')
            .take(36)
            .ifBlank { "여행일정" }
        val cleanedDate = startDate.trim()
            .replace(Regex("""[^0-9\-]"""), "")
            .take(10)
        return if (cleanedDate.isNotBlank()) {
            "PlanLog_${cleanedTitle}_${cleanedDate}.pdf"
        } else {
            "PlanLog_${cleanedTitle}.pdf"
        }
    }

    fun buildDayCostSummary(trip: TripPlan): List<Pair<Int, Long>> {
        return (1..trip.dayCount.coerceAtLeast(1)).map { day ->
            day to trip.spotsForDay(day).sumOf { it.estimatedCostWon }
        }
    }

    suspend fun exportTripToPdf(
        context: Context,
        trip: TripPlan,
        travelMode: String = "transit",
    ): Result<PdfExportResult> = withContext(Dispatchers.IO) {
        runCatching {
            val fileName = buildSafePdfFileName(trip.title, trip.startDate)
            val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val cachePdfFile = File(exportsDir, fileName)

            val dayMaps: Map<Int, Bitmap?> = coroutineScope {
                (1..trip.dayCount.coerceAtLeast(1)).map { day ->
                    async(Dispatchers.IO) {
                        val daySpots = trip.spotsForDay(day)
                        val bmp = runCatching {
                            PdfMapRenderer.renderDayRouteBitmap(dayNumber = day, daySpots = daySpots)
                        }.getOrNull()
                        day to bmp
                    }
                }.awaitAll().toMap()
            }

            val document = PdfDocument()
            val pageCount = try {
                renderDocument(document, trip, travelMode, dayMaps)
                FileOutputStream(cachePdfFile).use { out ->
                    document.writeTo(out)
                }
                document.pages.size
            } finally {
                document.close()
                dayMaps.values.forEach { bmp ->
                    if (bmp != null && !bmp.isRecycled) {
                        bmp.recycle()
                    }
                }
            }

            val savedLabel = copyToPublicLocation(context, cachePdfFile, fileName)
            PdfExportResult(
                fileName = fileName,
                savedLocationLabel = savedLabel,
                shareFilePath = cachePdfFile.absolutePath,
                pageCount = pageCount,
                fileSizeBytes = cachePdfFile.length(),
            )
        }
    }

    fun openPdf(context: Context, shareFilePath: String) {
        val file = File(shareFilePath)
        if (!file.exists()) {
            Toast.makeText(context, "PDF 파일을 찾을 수 없습니다.", Toast.LENGTH_SHORT).show()
            return
        }
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/pdf")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            context.startActivity(intent)
        }.onFailure {
            Toast.makeText(context, "PDF를 열 수 있는 앱이 설치되어 있지 않습니다.", Toast.LENGTH_SHORT).show()
        }
    }

    fun sharePdf(context: Context, shareFilePath: String, tripTitle: String) {
        val file = File(shareFilePath)
        if (!file.exists()) {
            Toast.makeText(context, "PDF 파일을 찾을 수 없습니다.", Toast.LENGTH_SHORT).show()
            return
        }
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_SUBJECT, "$tripTitle - PlanLog 여행 일정표")
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, "여행 일정 PDF 공유").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            context.startActivity(chooser)
        }.onFailure {
            Toast.makeText(context, "PDF 공유 창을 열 수 없습니다.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun copyToPublicLocation(context: Context, sourceFile: File, fileName: String): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/PlanLog")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                runCatching {
                    resolver.openOutputStream(uri)?.use { out ->
                        sourceFile.inputStream().use { input -> input.copyTo(out) }
                    }
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    return "다운로드/PlanLog/$fileName"
                }.onFailure {
                    resolver.delete(uri, null, null)
                }
            }
        }

        val fallbackDir = File(
            context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: context.filesDir,
            "PlanLog",
        ).apply { mkdirs() }
        val target = File(fallbackDir, fileName)
        sourceFile.copyTo(target, overwrite = true)
        return "문서/PlanLog/$fileName"
    }

    private fun renderDocument(
        document: PdfDocument,
        trip: TripPlan,
        travelMode: String,
        dayMaps: Map<Int, Bitmap?> = emptyMap(),
    ) {
        val coverColorInt = TripCoverColors[trip.coverColorIndex.coerceIn(0, TripCoverColors.lastIndex)].toArgb()
        val writer = PdfPageWriter(document)
        writer.startNewPage()

        // 1. 상단 커버 헤더 배너 (긴 제목에도 겹치지 않도록 동적 높이 계산)
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 18f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subBannerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(235, 255, 255, 255)
            textSize = 10.5f
        }
        val bannerTextW = CONTENT_WIDTH - 32f
        val titleLayout = createLayout(trip.title, titlePaint, bannerTextW)
        val periodLine = "${trip.destination}  ·  ${TripDateUtils.formatTripPeriod(trip.startDate, trip.dayCount)}  ·  ${trip.travelerCount}명"
        val periodLayout = createLayout(periodLine, subBannerPaint, bannerTextW)

        val totalCost = trip.totalEstimatedCostWon
        val perPerson = if (trip.travelerCount > 0) totalCost / trip.travelerCount else totalCost
        val summaryLine = "총 장소 ${trip.spots.size}곳  ·  예상 경비 ${TripDateUtils.formatWon(totalCost)} (1인 ${TripDateUtils.formatWon(perPerson)})"
        val summaryLayout = createLayout(summaryLine, subBannerPaint, bannerTextW)

        val headerHeight = (14f + titleLayout.height + 8f + periodLayout.height + 5f + summaryLayout.height + 14f).coerceAtLeast(100f)
        val bannerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = coverColorInt }
        writer.canvas.drawRoundRect(
            RectF(MARGIN_X, writer.y, PAGE_WIDTH - MARGIN_X, writer.y + headerHeight),
            12f,
            12f,
            bannerPaint,
        )

        var bannerY = writer.y + 14f
        drawLayout(writer.canvas, titleLayout, MARGIN_X + 16f, bannerY)
        bannerY += titleLayout.height + 8f
        drawLayout(writer.canvas, periodLayout, MARGIN_X + 16f, bannerY)
        bannerY += periodLayout.height + 5f
        drawLayout(writer.canvas, summaryLayout, MARGIN_X + 16f, bannerY)
        writer.y += headerHeight + 14f

        // 여행 메모 (긴 메모도 페이지 단위로 분할)
        if (trip.notes.isNotBlank()) {
            val notePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(45, 55, 72)
                textSize = 10f
            }
            val paragraphs = trip.notes.lines().filter { it.isNotBlank() }.ifEmpty { listOf(trip.notes) }
            val noteBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(239, 246, 255) }
            for (para in paragraphs) {
                val paraLayout = createLayout(para, notePaint, CONTENT_WIDTH - 20f)
                val boxH = paraLayout.height + 14f
                writer.ensureSpace(boxH + 6f)
                writer.canvas.drawRoundRect(
                    RectF(MARGIN_X, writer.y, PAGE_WIDTH - MARGIN_X, writer.y + boxH),
                    8f,
                    8f,
                    noteBg,
                )
                drawLayout(writer.canvas, paraLayout, MARGIN_X + 10f, writer.y + 7f)
                writer.y += boxH + 6f
            }
            writer.y += 6f
        }

        // 2. 일차별 타임라인 (일차별 동선 지도 포함)
        val dayMapHeight = 166f
        for (day in 1..trip.dayCount.coerceAtLeast(1)) {
            val daySpots = trip.spotsForDay(day)
            val dayColorInt = TripDateUtils.dayColor(day).toArgb()
            val dayCost = daySpots.sumOf { it.estimatedCostWon }
            val dayMapBitmap = dayMaps[day]?.takeIf { !it.isRecycled }

            val requiredHeadSpace = if (dayMapBitmap != null) 30f + dayMapHeight + 12f else 56f
            writer.ensureSpace(requiredHeadSpace)
            drawDayHeader(writer.canvas, writer.y, trip.startDate, day, dayColorInt, daySpots.size, dayCost)
            writer.y += 30f

            if (dayMapBitmap != null) {
                drawDayRouteMap(writer.canvas, writer.y, dayMapBitmap, dayMapHeight)
                writer.y += dayMapHeight + 10f
            }

            if (daySpots.isEmpty()) {
                val emptyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.rgb(120, 130, 145)
                    textSize = 9.5f
                }
                writer.canvas.drawText("등록된 일정이 없습니다.", MARGIN_X + 8f, writer.y + 12f, emptyPaint)
                writer.y += 26f
                continue
            }

            daySpots.forEachIndexed { idx, spot ->
                val cardHeight = measureSpotCardHeight(spot)
                writer.ensureSpace(cardHeight + 18f)
                drawSpotCard(writer.canvas, writer.y, idx + 1, spot, dayColorInt)
                writer.y += cardHeight + 6f

                val next = daySpots.getOrNull(idx + 1)
                if (next != null) {
                    writer.ensureSpace(18f)
                    drawConnectorLine(writer.canvas, writer.y, spot, next, spot.nextTravelMode.ifBlank { travelMode })
                    writer.y += 16f
                }
            }
            writer.y += 8f
        }

        // 3. 경비 요약
        val dayCosts = buildDayCostSummary(trip)
        val costSectionHeight = 52f + dayCosts.size * 16f
        writer.ensureSpace(costSectionHeight)
        drawSectionTitle(writer.canvas, writer.y, "예상 경비 요약")
        writer.y += 22f

        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(30, 41, 59)
            textSize = 10f
        }
        val boldBodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(15, 23, 42)
            textSize = 10f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        if (trip.budgetWon > 0L) {
            writer.canvas.drawText(
                "목표 예산: ${TripDateUtils.formatWon(trip.budgetWon)}   /   총 예상 지출: ${TripDateUtils.formatWon(totalCost)}",
                MARGIN_X + 4f,
                writer.y + 12f,
                boldBodyPaint,
            )
            writer.y += 18f
        }
        dayCosts.forEach { (day, cost) ->
            writer.ensureSpace(18f)
            writer.canvas.drawText(
                "• Day $day 예상 지출: ${TripDateUtils.formatWon(cost)}",
                MARGIN_X + 8f,
                writer.y + 12f,
                bodyPaint,
            )
            writer.y += 16f
        }
        writer.y += 10f

        // 4. 준비물 체크리스트 (긴 항목 자동 줄바꿈)
        if (trip.checklist.isNotEmpty()) {
            writer.ensureSpace(44f)
            drawSectionTitle(writer.canvas, writer.y, "준비물 체크리스트 (${trip.checklist.count { it.isChecked }}/${trip.checklist.size})")
            writer.y += 22f

            trip.checklist.forEach { item ->
                val mark = if (item.isChecked) "[완료]" else "[  ]"
                val itemLayout = createLayout("$mark  ${item.title}", bodyPaint, CONTENT_WIDTH - 16f)
                val rowH = itemLayout.height + 5f
                writer.ensureSpace(rowH)
                drawLayout(writer.canvas, itemLayout, MARGIN_X + 8f, writer.y)
                writer.y += rowH
            }
        }

        writer.finishCurrentPage()
    }

    private fun drawSectionTitle(canvas: Canvas, y: Float, title: String) {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(15, 41, 66)
            textSize = 12.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val linePaint = Paint().apply {
            color = Color.rgb(203, 213, 225)
            strokeWidth = 1f
        }
        canvas.drawText(title, MARGIN_X, y + 13f, paint)
        canvas.drawLine(MARGIN_X, y + 18f, PAGE_WIDTH - MARGIN_X, y + 18f, linePaint)
    }

    private fun drawDayHeader(
        canvas: Canvas,
        y: Float,
        startDate: String,
        day: Int,
        dayColorInt: Int,
        spotCount: Int,
        dayCost: Long,
    ) {
        val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = dayColorInt }
        canvas.drawRoundRect(RectF(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + 24f), 6f, 6f, pillPaint)

        val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 10.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val rightPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(235, 255, 255, 255)
            textSize = 9.5f
            textAlign = Paint.Align.RIGHT
        }
        val dayText = "${TripDateUtils.formatDayLabel(startDate, day)}  (${spotCount}곳)"
        canvas.drawText(dayText, MARGIN_X + 10f, y + 15.5f, labelPaint)
        if (dayCost > 0L) {
            canvas.drawText(TripDateUtils.formatWon(dayCost), PAGE_WIDTH - MARGIN_X - 10f, y + 15.5f, rightPaint)
        }
    }

    private fun drawDayRouteMap(
        canvas: Canvas,
        y: Float,
        mapBitmap: Bitmap,
        mapHeight: Float,
    ) {
        val rect = RectF(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + mapHeight)
        val clipPath = Path().apply {
            addRoundRect(rect, 8f, 8f, Path.Direction.CW)
        }
        val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.save()
        canvas.clipPath(clipPath)
        canvas.drawBitmap(mapBitmap, null, rect, imgPaint)
        canvas.restore()

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(203, 213, 225)
            style = Paint.Style.STROKE
            strokeWidth = 1f
        }
        canvas.drawRoundRect(rect, 8f, 8f, borderPaint)
    }

    private fun measureMemoImagesHeight(imageCount: Int): Float {
        if (imageCount <= 0) return 0f
        val capped = imageCount.coerceAtMost(6)
        val rows = (capped + 2) / 3
        val thumbSize = 72f
        val gap = 6f
        return rows * thumbSize + (rows - 1) * gap + 6f
    }

    private fun measureSpotCardHeight(spot: TravelSpot): Float {
        val textW = CONTENT_WIDTH - 64f
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 11f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 9.2f }

        var h = 24f // 상단 메타 줄 (카테고리/시간/체류시간)
        val displayTitle = if (spot.isCompleted) "[완료] ${spot.title}" else spot.title
        h += createLayout(displayTitle, titlePaint, textW).height + 4f
        if (spot.address.isNotBlank()) {
            h += createLayout(spot.address, subPaint, textW).height + 3f
        }
        if (spot.memo.isNotBlank()) {
            h += createLayout(spot.memo, subPaint, textW).height + 3f
        }
        if (spot.memoImages.isNotEmpty()) {
            h += measureMemoImagesHeight(spot.memoImages.size)
        }
        if (spot.estimatedCostWon > 0L) {
            h += 14f
        }
        return h.coerceAtLeast(46f) + 8f
    }

    private fun drawSpotCard(
        canvas: Canvas,
        y: Float,
        seq: Int,
        spot: TravelSpot,
        dayColorInt: Int,
    ) {
        val cardH = measureSpotCardHeight(spot)
        val cardRect = RectF(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + cardH)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(250, 251, 253) }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(218, 224, 232)
            style = Paint.Style.STROKE
            strokeWidth = 1f
        }
        canvas.drawRoundRect(cardRect, 8f, 8f, bgPaint)
        canvas.drawRoundRect(cardRect, 8f, 8f, borderPaint)

        // 순번 원형 배지
        val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = dayColorInt }
        val cx = MARGIN_X + 20f
        val cy = y + 20f
        canvas.drawCircle(cx, cy, 10f, circlePaint)
        val seqPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 9.5f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText("$seq", cx, cy + 3.5f, seqPaint)

        val contentX = MARGIN_X + 42f
        val textW = CONTENT_WIDTH - 64f
        var curY = y + 8f

        val metaPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = dayColorInt
            textSize = 9f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val durationPart = if (spot.durationMinutes > 0) "  ·  ${spot.durationMinutes}분" else ""
        val metaText = "${spot.startTime}  ·  ${spot.category.label}$durationPart"
        canvas.drawText(metaText, contentX, curY + 9f, metaPaint)
        curY += 16f

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(23, 32, 42)
            textSize = 11f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val displayTitle = if (spot.isCompleted) "[완료] ${spot.title}" else spot.title
        val titleLayout = createLayout(displayTitle, titlePaint, textW)
        drawLayout(canvas, titleLayout, contentX, curY)
        curY += titleLayout.height + 4f

        val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(86, 99, 112)
            textSize = 9.2f
        }
        if (spot.address.isNotBlank()) {
            val addrLayout = createLayout(spot.address, subPaint, textW)
            drawLayout(canvas, addrLayout, contentX, curY)
            curY += addrLayout.height + 3f
        }
        if (spot.memo.isNotBlank()) {
            val memoPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(55, 65, 81)
                textSize = 9.2f
            }
            val memoLayout = createLayout(spot.memo, memoPaint, textW)
            drawLayout(canvas, memoLayout, contentX, curY)
            curY += memoLayout.height + 3f
        }
        if (spot.memoImages.isNotEmpty()) {
            val thumbSize = 72f
            val gap = 6f
            val imgs = spot.memoImages.take(6)
            val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            imgs.forEachIndexed { idx, dataUrl ->
                val col = idx % 3
                val row = idx / 3
                val left = contentX + col * (thumbSize + gap)
                val top = curY + 2f + row * (thumbSize + gap)
                val dst = RectF(left, top, left + thumbSize, top + thumbSize)
                val bmp = MemoImageCompressor.decodeDataUrlToBitmap(dataUrl)
                if (bmp != null) {
                    val side = minOf(bmp.width, bmp.height)
                    val sx = (bmp.width - side) / 2
                    val sy = (bmp.height - side) / 2
                    val src = Rect(sx, sy, sx + side, sy + side)
                    canvas.drawBitmap(bmp, src, dst, imgPaint)
                    bmp.recycle()
                }
            }
            curY += measureMemoImagesHeight(imgs.size)
        }
        if (spot.estimatedCostWon > 0L) {
            val costPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(217, 70, 50)
                textSize = 9f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            canvas.drawText("예상 경비: ${TripDateUtils.formatWon(spot.estimatedCostWon)}", contentX, curY + 9f, costPaint)
        }
    }

    private fun drawConnectorLine(
        canvas: Canvas,
        y: Float,
        from: TravelSpot,
        to: TravelSpot,
        travelMode: String,
    ) {
        val text = if (from.hasCoordinates && to.hasCoordinates) {
            val meters = GeoDistanceUtils.distanceMeters(from.latitude!!, from.longitude!!, to.latitude!!, to.longitude!!)
            "↓ 이동: ${GeoDistanceUtils.estimateMoveText(meters, travelMode)}"
        } else {
            "↓ 다음 장소로 이동"
        }
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(100, 116, 139)
            textSize = 8.8f
        }
        canvas.drawText(text, MARGIN_X + 42f, y + 10f, paint)
    }

    private fun createLayout(text: String, paint: TextPaint, width: Float): StaticLayout {
        val safeW = width.toInt().coerceAtLeast(40)
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, safeW)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(2f, 1f)
            .setIncludePad(false)
            .build()
    }

    private fun drawLayout(canvas: Canvas, layout: StaticLayout, x: Float, y: Float) {
        canvas.save()
        canvas.translate(x, y)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun drawStaticText(canvas: Canvas, text: String, paint: TextPaint, x: Float, y: Float, width: Float) {
        drawLayout(canvas, createLayout(text, paint, width), x, y)
    }

    private class PdfPageWriter(private val document: PdfDocument) {
        private var currentPage: PdfDocument.Page? = null
        private var pageNumber = 0
        var y: Float = 36f

        val canvas: Canvas
            get() = currentPage!!.canvas

        fun startNewPage() {
            finishCurrentPage()
            pageNumber++
            val info = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
            currentPage = document.startPage(info)
            y = 32f
        }

        fun ensureSpace(neededHeight: Float) {
            if (y + neededHeight > BOTTOM_LIMIT) {
                startNewPage()
            }
        }

        fun finishCurrentPage() {
            val page = currentPage ?: return
            val footerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(148, 163, 184)
                textSize = 8.5f
                textAlign = Paint.Align.CENTER
            }
            page.canvas.drawText(
                "PlanLog 여행 일정표  ·  Page $pageNumber",
                PAGE_WIDTH / 2f,
                PAGE_HEIGHT - 18f,
                footerPaint,
            )
            document.finishPage(page)
            currentPage = null
        }
    }
}

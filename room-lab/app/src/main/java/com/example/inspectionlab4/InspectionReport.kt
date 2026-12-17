package com.example.inspectionlab4

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 巡检报告图片生成与保存。
 *
 * - 使用 Android 原生 Canvas 绘制固定浅色版式（白底 + 品牌深绿头部），不依赖 Compose 截图或第三方库；
 * - 包含设备、巡检点、巡检时间、巡检员、巡检结果、记录编号、备注与可用照片（最多 3 张）；
 * - 照片缺失时绘制占位块，不影响报告生成；
 * - Android 10+ 通过 MediaStore 写入相册（Pictures/InspectionReports，无需存储权限）；
 *   Android 9 及以下写入公共 Pictures 目录（调用方需先申请 WRITE_EXTERNAL_STORAGE）。
 */

private val REPORT_BG = 0xFFF3F0E8.toInt()
private val REPORT_WHITE = 0xFFFFFFFF.toInt()
private val REPORT_HERO = 0xFF0E4D45.toInt()
private val REPORT_ACCENT = 0xFFC8F169.toInt()
private val REPORT_ON_ACCENT = 0xFF0E3B35.toInt()
private val REPORT_INK = 0xFF14211E.toInt()
private val REPORT_INK2 = 0xFF4D5C57.toInt()
private val REPORT_INK3 = 0xFF627068.toInt()
private val REPORT_LINE = 0xFFE1DCCF.toInt()
private val REPORT_DIVIDER = 0xFFEAE5DA.toInt()
private val REPORT_MUTED = 0xFFEBE7DC.toInt()
private val REPORT_OK_TEXT = 0xFF0F5B3B.toInt()
private val REPORT_DANGER_TEXT = 0xFF8C2617.toInt()
private val REPORT_DANGER_SOFT = 0xFFFBE3DE.toInt()
private val REPORT_ON_HERO_SOFT = 0xB3FFFFFF.toInt()
private val REPORT_ON_HERO_FAINT = 0x0EFFFFFF

private const val REPORT_WIDTH = 1080
private const val REPORT_MAX_HEIGHT = 3600
private const val REPORT_ALBUM = "InspectionReports"

/** 报告图片文件名：巡检报告_设备名_时间戳.png，设备名中的非法字符会被替换，保证各版本文件系统可用。 */
internal fun reportFileName(record: InspectionRecord, now: Long = System.currentTimeMillis()): String {
    val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date(now))
    val device = record.deviceName.replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_").take(20).ifBlank { "设备" }
    return "巡检报告_${device}_$stamp.png"
}

/**
 * 生成巡检报告图片（调用方应在 IO 线程执行，使用完毕后 recycle）。
 * 固定浅色版式，保证在不同主题下导出的报告观感一致，也便于打印/转发。
 */
internal fun buildReportBitmap(context: Context, record: InspectionRecord): Bitmap {
    val width = REPORT_WIDTH
    val margin = 56f
    val contentW = width - margin * 2f
    val cardPad = 40f

    val bitmap = Bitmap.createBitmap(width, REPORT_MAX_HEIGHT, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawColor(REPORT_BG)

    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }
    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isSubpixelText = true }

    fun typeface(bold: Boolean, medium: Boolean): Typeface = when {
        bold -> Typeface.create("sans-serif", Typeface.BOLD)
        medium -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
        else -> Typeface.create("sans-serif", Typeface.NORMAL)
    }

    fun measure(text: String, size: Float, bold: Boolean = false, medium: Boolean = false): Float {
        textPaint.textSize = size
        textPaint.typeface = typeface(bold, medium)
        return textPaint.measureText(text)
    }

    fun wrap(
        text: String,
        size: Float,
        bold: Boolean = false,
        medium: Boolean = false,
        maxWidth: Float,
    ): List<String> {
        textPaint.textSize = size
        textPaint.typeface = typeface(bold, medium)
        val result = ArrayList<String>()
        text.split('\n').forEach { paragraph ->
            if (paragraph.isEmpty()) {
                result.add("")
                return@forEach
            }
            var rest = paragraph
            while (rest.isNotEmpty()) {
                val count = textPaint.breakText(rest, true, maxWidth, null).coerceAtLeast(1)
                result.add(rest.substring(0, count))
                rest = rest.substring(count)
            }
        }
        return if (result.isEmpty()) listOf("") else result
    }

    fun drawText(
        text: String,
        x: Float,
        baseline: Float,
        size: Float,
        color: Int,
        bold: Boolean = false,
        medium: Boolean = false,
        align: Paint.Align = Paint.Align.LEFT,
    ) {
        textPaint.textSize = size
        textPaint.color = color
        textPaint.typeface = typeface(bold, medium)
        textPaint.textAlign = align
        canvas.drawText(text, x, baseline, textPaint)
    }

    fun rrect(left: Float, top: Float, right: Float, bottom: Float, radius: Float, color: Int) {
        fill.color = color
        canvas.drawRoundRect(RectF(left, top, right, bottom), radius, radius, fill)
    }

    fun card(left: Float, top: Float, right: Float, bottom: Float) {
        rrect(left, top, right, bottom, 36f, REPORT_WHITE)
        stroke.color = REPORT_LINE
        stroke.strokeWidth = 2f
        canvas.drawRoundRect(RectF(left + 1f, top + 1f, right - 1f, bottom - 1f), 36f, 36f, stroke)
    }

    fun divider(x1: Float, x2: Float, yPos: Float) {
        stroke.color = REPORT_DIVIDER
        stroke.strokeWidth = 2f
        canvas.drawLine(x1, yPos, x2, yPos, stroke)
    }

    val timeText = formatReportTime(record.recordedAt, "yyyy年M月d日 HH:mm")
    var y = margin

    // ---------- 1. 品牌深绿主卡：标题胶囊 + 结果 + 设备 + 巡检点 + 时间/巡检员 ----------
    val devLines = wrap(record.deviceName.ifBlank { "未命名设备" }, 58f, bold = true, maxWidth = contentW - 80f)
    val locLines = wrap("巡检点：" + record.location.ifBlank { "未填写" }, 30f, maxWidth = contentW - 80f)
    val metaLines = wrap(
        "$timeText  ·  巡检员 ${record.inspectorName.ifBlank { "未填写" }}",
        28f,
        maxWidth = contentW - 80f,
    )
    val heroTop = y
    val heroHeight = 36f + 48f + 24f + devLines.size * 74f + 10f + locLines.size * 42f + 18f +
        metaLines.size * 40f + 34f
    val heroPath = Path().apply {
        addRoundRect(RectF(margin, heroTop, margin + contentW, heroTop + heroHeight), 44f, 44f, Path.Direction.CW)
    }
    canvas.save()
    canvas.clipPath(heroPath)
    fill.color = REPORT_HERO
    canvas.drawRect(margin, heroTop, margin + contentW, heroTop + heroHeight, fill)
    // 右上角同心细环装饰：低透明度提亮深绿底
    stroke.color = REPORT_ON_HERO_FAINT
    stroke.strokeWidth = 2f
    canvas.drawCircle(margin + contentW - 10f, heroTop + 10f, 150f, stroke)
    canvas.drawCircle(margin + contentW - 10f, heroTop + 10f, 100f, stroke)
    canvas.restore()

    val topRowY = heroTop + 36f
    val pillText = "巡检报告"
    val pillTw = measure(pillText, 28f, bold = true)
    rrect(margin + cardPad, topRowY, margin + cardPad + pillTw + 44f, topRowY + 48f, 24f, 0x26FFFFFF)
    drawText(pillText, margin + cardPad + 22f, topRowY + 33f, 28f, REPORT_ACCENT, bold = true)

    val statusText = if (record.isIssue()) "异常" else "正常"
    val statusTw = measure(statusText, 28f, bold = true)
    val statusLeft = margin + contentW - cardPad - (statusTw + 44f)
    rrect(
        statusLeft,
        topRowY,
        statusLeft + statusTw + 44f,
        topRowY + 48f,
        24f,
        if (record.isIssue()) REPORT_DANGER_SOFT else REPORT_ACCENT,
    )
    drawText(
        statusText,
        statusLeft + 22f,
        topRowY + 33f,
        28f,
        if (record.isIssue()) REPORT_DANGER_TEXT else REPORT_ON_ACCENT,
        bold = true,
    )

    var cy = topRowY + 48f + 24f
    devLines.forEachIndexed { index, line ->
        drawText(line, margin + cardPad, cy + index * 74f + 56f, 58f, REPORT_WHITE, bold = true)
    }
    cy += devLines.size * 74f + 10f
    locLines.forEachIndexed { index, line ->
        drawText(line, margin + cardPad, cy + index * 42f + 32f, 30f, REPORT_ON_HERO_SOFT)
    }
    cy += locLines.size * 42f + 18f
    metaLines.forEachIndexed { index, line ->
        drawText(line, margin + cardPad, cy + index * 40f + 29f, 28f, REPORT_ON_HERO_SOFT)
    }
    y = heroTop + heroHeight + 24f

    // ---------- 2. 巡检信息卡 ----------
    val infoRows: List<Triple<String, String, Int?>> = listOf(
        Triple("巡检点", record.location.ifBlank { "未填写" }, null),
        Triple("巡检时间", timeText, null),
        Triple("巡检员", record.inspectorName.ifBlank { "未填写" }, null),
        Triple(
            "巡检结果",
            if (record.isIssue()) "异常" else "正常",
            if (record.isIssue()) REPORT_DANGER_TEXT else REPORT_OK_TEXT,
        ),
        Triple("记录编号", "#${record.id}", null),
    )
    val valueMaxWidth = contentW - cardPad * 2f - 170f
    val rowData = infoRows.map { row ->
        Pair(row, wrap(row.second, 32f, medium = true, maxWidth = valueMaxWidth))
    }
    val infoRowHeights = rowData.map { maxOf(88f, it.second.size * 46f + 28f) }
    val infoHeight = 24f + infoRowHeights.sum()
    val infoTop = y
    card(margin, infoTop, margin + contentW, infoTop + infoHeight)
    var ry = infoTop + 12f
    rowData.forEachIndexed { index, (row, lines) ->
        val h = infoRowHeights[index]
        val baseline = ry + (h - (lines.size - 1) * 46f) / 2f + 11f
        drawText(row.first, margin + cardPad, baseline, 30f, REPORT_INK2)
        val valueColor = row.third ?: REPORT_INK
        val vx = margin + cardPad + 170f
        lines.forEachIndexed { lineIndex, line ->
            drawText(line, vx, baseline + lineIndex * 46f, 32f, valueColor, medium = true)
        }
        if (index < rowData.lastIndex) {
            divider(margin + cardPad, margin + contentW - cardPad, ry + h)
        }
        ry += h
    }
    y = infoTop + infoHeight + 24f

    // ---------- 3. 巡检备注卡 ----------
    val noteText = record.note.trim()
    val noteLines = if (noteText.isEmpty()) listOf("无备注") else wrap(noteText, 32f, maxWidth = contentW - cardPad * 2f)
    val noteHeight = 32f + 44f + 12f + noteLines.size * 50f + 34f
    val noteTop = y
    card(margin, noteTop, margin + contentW, noteTop + noteHeight)
    drawText("巡检备注", margin + cardPad, noteTop + 32f + 34f, 34f, REPORT_INK, bold = true)
    val noteTextTop = noteTop + 32f + 44f + 12f
    noteLines.forEachIndexed { index, line ->
        drawText(
            line,
            margin + cardPad,
            noteTextTop + index * 50f + 34f,
            32f,
            if (noteText.isEmpty()) REPORT_INK3 else REPORT_INK2,
        )
    }
    y = noteTop + noteHeight + 24f

    // ---------- 4. 现场照片卡（最多 3 张，等宽圆角缩略图） ----------
    val photoNames = record.photos().take(3)
    val innerW = contentW - cardPad * 2f
    val gap = 24f
    val cell = (innerW - gap * 2f) / 3f
    val photoAreaH = if (photoNames.isEmpty()) 96f else cell
    val photosHeight = 32f + 44f + 18f + photoAreaH + 34f
    val photosTop = y
    card(margin, photosTop, margin + contentW, photosTop + photosHeight)
    drawText("现场照片", margin + cardPad, photosTop + 32f + 32f, 34f, REPORT_INK, bold = true)
    drawText(
        "${photoNames.size} / 3",
        margin + contentW - cardPad,
        photosTop + 32f + 32f,
        28f,
        REPORT_INK3,
        align = Paint.Align.RIGHT,
    )
    val photoY = photosTop + 32f + 44f + 18f
    if (photoNames.isEmpty()) {
        rrect(margin + cardPad, photoY, margin + cardPad + innerW, photoY + 96f, 24f, REPORT_BG)
        drawText("本次巡检未上传照片", margin + cardPad + 28f, photoY + 58f, 30f, REPORT_INK3)
    } else {
        photoNames.forEachIndexed { index, name ->
            val left = margin + cardPad + index * (cell + gap)
            val photo = loadReportPhoto(context, name)
            if (photo != null) {
                canvas.save()
                val cellPath = Path().apply {
                    addRoundRect(RectF(left, photoY, left + cell, photoY + cell), 24f, 24f, Path.Direction.CW)
                }
                canvas.clipPath(cellPath)
                canvas.drawBitmap(photo, null, RectF(left, photoY, left + cell, photoY + cell), bitmapPaint)
                canvas.restore()
                photo.recycle()
            } else {
                rrect(left, photoY, left + cell, photoY + cell, 24f, REPORT_MUTED)
                drawText(
                    "照片缺失",
                    left + cell / 2f,
                    photoY + cell / 2f + 10f,
                    28f,
                    REPORT_INK3,
                    align = Paint.Align.CENTER,
                )
            }
        }
    }
    y = photosTop + photosHeight + 24f

    // ---------- 5. 页脚 ----------
    val footerTop = y + 8f
    val centerX = width / 2f
    drawText("校园设备巡检 · 巡检报告", centerX, footerTop + 26f, 26f, REPORT_INK3, medium = true, align = Paint.Align.CENTER)
    drawText(
        "生成于 " + formatReportTime(System.currentTimeMillis(), "yyyy-MM-dd HH:mm"),
        centerX,
        footerTop + 26f + 38f,
        24f,
        REPORT_INK3,
        align = Paint.Align.CENTER,
    )
    val totalHeight = (footerTop + 26f + 38f + 30f + margin).toInt().coerceIn(1, REPORT_MAX_HEIGHT)
    val result = Bitmap.createBitmap(bitmap, 0, 0, width, totalHeight)
    bitmap.recycle()
    return result
}

private fun formatReportTime(millis: Long, pattern: String): String =
    SimpleDateFormat(pattern, Locale.SIMPLIFIED_CHINESE).format(Date(millis))

/** 按需采样读取照片（最长边约 600px 足够 280px 缩略图使用）；文件缺失或解码失败返回 null。 */
private fun loadReportPhoto(context: Context, name: String, maxSide: Int = 600): Bitmap? {
    return try {
        val path = photoFile(context, name).path
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide * 2) sample *= 2
        BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
    } catch (_: Exception) {
        null
    } catch (_: OutOfMemoryError) {
        null
    }
}

/**
 * 将巡检报告图片保存到系统相册（Pictures/InspectionReports）：
 * - Android 10+（API 29）：MediaStore.Images + RELATIVE_PATH + IS_PENDING，无需存储权限，失败时清理占位记录；
 * - Android 9 及以下：写入公共 Pictures 目录并触发媒体扫描；调用方需确保已获得 WRITE_EXTERNAL_STORAGE。
 *
 * @return true 表示保存成功；false 表示无权限、目录不可写或写入失败（不抛出）。
 */
internal fun saveReportImage(context: Context, bitmap: Bitmap, displayName: String): Boolean {
    return try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$REPORT_ALBUM")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
            val written = try {
                resolver.openOutputStream(uri)?.use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) } ?: false
            } catch (_: Exception) {
                false
            }
            if (!written) {
                runCatching { resolver.delete(uri, null, null) }
                return false
            }
            val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
            true
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), REPORT_ALBUM)
            if (!dir.isDirectory && !dir.mkdirs()) return false
            val file = File(dir, displayName)
            FileOutputStream(file).use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
            MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf("image/png"), null)
            true
        }
    } catch (_: SecurityException) {
        false
    } catch (_: Exception) {
        false
    }
}

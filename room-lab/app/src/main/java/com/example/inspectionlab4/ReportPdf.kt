package com.example.inspectionlab4

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import java.io.ByteArrayOutputStream

/**
 * 巡检报告 PDF 导出（Android 原生 [PdfDocument] + Canvas 绘制，不引入第三方依赖）。
 *
 * 固定使用浅色报告版式（米色纸面 + 深绿主色 + 柠檬绿点缀），与「保存巡检报告图片」的视觉保持一致；
 * 中文依赖系统字体（sans-serif），A4 尺寸（595×842 pt），内容超过一页时自动分页并带页脚页码。
 *
 * 报告内容严格来自 [AnalysisReport] 中由 Kotlin 计算好的统计数字：
 *  - 报告名称、生成时间、统计范围
 *  - 总体统计（总巡检 / 正常 / 异常 / 异常率 / 涉及设备）
 *  - 各实验室巡检情况 + 各实验室异常率排名
 *  - 高频异常设备（排名 / 设备名称 / 编号 / 所属实验室 / 巡检次数 / 异常次数 / 异常率）
 *  - 重点异常情况分析、下周巡检建议（大模型或本地规则生成，只能解释统计数字）
 *  - 数据来源与统计口径（含维修工单说明、设备档案提醒、空数据说明）
 */
internal fun buildReportPdfBytes(report: AnalysisReport): ByteArray {
    // 第一遍：只测量页数（页脚需要「第 N / 总 M 页」）
    val probeDoc = PdfDocument()
    val totalPages = ReportPdfWriter(probeDoc, report, 0).render()
    probeDoc.close()

    val doc = PdfDocument()
    val writer = ReportPdfWriter(doc, report, totalPages)
    writer.render()
    val out = ByteArrayOutputStream()
    doc.writeTo(out)
    doc.close()
    return out.toByteArray()
}

private const val PAGE_W = 595
private const val PAGE_H = 842
private const val PAGE_MARGIN = 36f
private const val CONTENT_W = PAGE_W - PAGE_MARGIN * 2f
private const val FOOTER_H = 28f
private const val CONTENT_BOTTOM = PAGE_H - PAGE_MARGIN - FOOTER_H

private val C_PRIMARY = 0xFF0E4D45.toInt()
private val C_PRIMARY_SOFT = 0xFFE3EFEA.toInt()
private val C_ACCENT = 0xFFC8F169.toInt()
private val C_PAGE = 0xFFFFFFFF.toInt()
private val C_CARD = 0xFFF7F5EF.toInt()
private val C_BORDER = 0xFFE1DCCF.toInt()
private val C_TEXT = 0xFF1B2622.toInt()
private val C_SECONDARY = 0xFF5A6660.toInt()
private val C_TERTIARY = 0xFF7A857F.toInt()
private val C_SUCCESS = 0xFF2C7A4B.toInt()
private val C_DANGER = 0xFFB3402A.toInt()
private val C_SOFT_GREEN = 0xFFEDF5F1.toInt()

private fun pdfPaint(
    size: Float,
    color: Int = C_TEXT,
    bold: Boolean = false,
    align: Paint.Align = Paint.Align.LEFT,
): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    textSize = size
    this.color = color
    textAlign = align
    typeface = Typeface.create("sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
}

private class ReportPdfWriter(
    private val doc: PdfDocument,
    private val report: AnalysisReport,
    private val totalPages: Int,
) {
    private var page: PdfDocument.Page? = null
    private var canvas: Canvas? = null
    private var pageNo = 0
    private var y = 0f

    /** 始终取当前页的 Canvas（换页后旧 Canvas 不能再绘制）。 */
    private val c: Canvas get() = canvas ?: error("PDF 页面尚未开始")

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    fun render(): Int {
        newPage(first = true)
        drawHero()
        drawOverall()
        drawLabTable()
        drawLabRateRanking()
        drawDeviceTable()
        drawParagraphSection("重点异常情况分析", report.analysis)
        drawParagraphSection("下周巡检建议", report.suggestions)
        drawSources()
        finishPage()
        return pageNo
    }

    // ---------------- 页面管理 ----------------

    private fun newPage(first: Boolean = false) {
        finishPage()
        pageNo += 1
        val info = PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageNo).create()
        val p = doc.startPage(info)
        page = p
        val c = p.canvas
        canvas = c
        c.drawColor(C_PAGE)
        if (!first) {
            val title = pdfPaint(9.5f, C_PRIMARY, bold = true)
            c.drawText("校园设备巡检报告（续）", PAGE_MARGIN, PAGE_MARGIN + 8f, title)
            val time = pdfPaint(8f, C_TERTIARY, align = Paint.Align.RIGHT)
            c.drawText(report.title, PAGE_W - PAGE_MARGIN, PAGE_MARGIN + 8f, time)
            stroke.color = C_BORDER
            stroke.strokeWidth = 0.6f
            c.drawLine(PAGE_MARGIN, PAGE_MARGIN + 14f, PAGE_W - PAGE_MARGIN, PAGE_MARGIN + 14f, stroke)
            y = PAGE_MARGIN + 28f
        } else {
            y = PAGE_MARGIN
        }
    }

    private fun finishPage() {
        val p = page ?: return
        val c = canvas ?: return
        drawFooter(c)
        doc.finishPage(p)
        page = null
        canvas = null
    }

    private fun drawFooter(c: Canvas) {
        val lineY = PAGE_H - PAGE_MARGIN - 4f
        stroke.color = C_BORDER
        stroke.strokeWidth = 0.6f
        c.drawLine(PAGE_MARGIN, lineY, PAGE_W - PAGE_MARGIN, lineY, stroke)
        val left = pdfPaint(7.8f, C_TERTIARY)
        c.drawText("校园设备巡检 · 巡检报告", PAGE_MARGIN, lineY + 12f, left)
        val right = pdfPaint(7.8f, C_TERTIARY, align = Paint.Align.RIGHT)
        val pageText = if (totalPages > 0) "第 $pageNo / 共 $totalPages 页" else "第 $pageNo 页"
        c.drawText(pageText, PAGE_W - PAGE_MARGIN, lineY + 12f, right)
    }

    /** 若剩余高度不足 [height] 则换页，返回是否换过页。 */
    private fun ensure(height: Float): Boolean {
        if (y + height > CONTENT_BOTTOM && (canvas != null && y > PAGE_MARGIN + 30f)) {
            newPage()
            return true
        }
        return false
    }

    private fun roundedRect(c: Canvas, left: Float, top: Float, right: Float, bottom: Float, radius: Float, color: Int, borderColor: Int? = null) {
        fill.color = color
        c.drawRoundRect(RectF(left, top, right, bottom), radius, radius, fill)
        if (borderColor != null) {
            stroke.color = borderColor
            stroke.strokeWidth = 0.8f
            c.drawRoundRect(RectF(left, top, right, bottom), radius, radius, stroke)
        }
    }

    private fun drawWrapped(
        c: Canvas,
        text: String,
        paint: Paint,
        left: Float,
        top: Float,
        maxWidth: Float,
        lineHeight: Float,
        maxLines: Int = Int.MAX_VALUE,
    ): Int {
        val lines = wrapLines(text, paint, maxWidth)
        val shown = if (lines.size > maxLines) lines.take(maxLines) else lines
        shown.forEachIndexed { index, line ->
            val baseline = top + lineHeight * (index + 1) - (lineHeight - paint.textSize) / 2f - paint.textSize * 0.12f
            c.drawText(line, left, baseline, paint)
        }
        return shown.size
    }

    private fun wrapLines(text: String, paint: Paint, maxWidth: Float): List<String> {
        if (text.isEmpty()) return listOf("")
        val out = ArrayList<String>()
        for (para in text.split('\n')) {
            if (para.isEmpty()) {
                out += ""
                continue
            }
            var rest = para
            while (rest.isNotEmpty()) {
                val count = paint.breakText(rest, true, maxWidth, null)
                if (count <= 0) {
                    out += rest.take(1)
                    rest = rest.drop(1)
                } else {
                    out += rest.substring(0, count)
                    rest = rest.substring(count)
                }
            }
        }
        return out
    }

    // ---------------- 内容块 ----------------

    private fun drawHero() {
        val heroTop = y
        val titlePaint = pdfPaint(19f, Color.WHITE, bold = true)
        val titleLines = wrapLines(report.title, titlePaint, CONTENT_W - 32f)
        val titleTop = heroTop + 42f
        val lineH = 25f
        val titleCount = minOf(titleLines.size, 2)
        val afterTitle = titleTop + lineH * titleCount
        val rangeTop = afterTitle + 6f
        val genTop = rangeTop + 16f
        val heroBottom = genTop + 20f
        roundedRect(c, PAGE_MARGIN, heroTop, PAGE_MARGIN + CONTENT_W, heroBottom, 12f, C_PRIMARY)

        // 装饰圆环
        stroke.color = Color.argb(26, 255, 255, 255)
        stroke.strokeWidth = 12f
        c.drawCircle(PAGE_MARGIN + CONTENT_W - 26f, heroTop + 14f, 74f, stroke)
        stroke.strokeWidth = 8f
        c.drawCircle(PAGE_MARGIN + CONTENT_W - 26f, heroTop + 14f, 118f, stroke)

        val label = pdfPaint(8.2f, C_ACCENT, bold = true)
        c.drawText("CAMPUS ROUNDS  ·  巡检报告", PAGE_MARGIN + 16f, heroTop + 22f, label)

        // 右上角「异常率」胶囊
        val rateText = "总体异常率 ${formatPercent(report.stats.overall.abnormalRate)}"
        val pillPaint = pdfPaint(8.2f, C_PRIMARY, bold = true)
        val pillW = pillPaint.measureText(rateText) + 18f
        roundedRect(c, PAGE_MARGIN + CONTENT_W - pillW - 14f, heroTop + 12f, PAGE_MARGIN + CONTENT_W - 14f, heroTop + 29f, 8.5f, C_ACCENT)
        c.drawText(rateText, PAGE_MARGIN + CONTENT_W - pillW - 14f + 9f, heroTop + 24.5f, pillPaint)

        titleLines.take(2).forEachIndexed { index, line ->
            c.drawText(line, PAGE_MARGIN + 16f, titleTop + lineH * index + lineH - 6f, titlePaint)
        }
        val rangePaint = pdfPaint(9.2f, 0xFFE6F2EF.toInt())
        c.drawText("统计范围：${report.window.label}（${report.window.rangeLabel}）", PAGE_MARGIN + 16f, rangeTop + 10f, rangePaint)
        val genPaint = pdfPaint(8.2f, 0xFFB9D3CC.toInt())
        c.drawText(
            "生成时间：${formatAnalyticsDateTime(report.generatedAt)}  ·  分析来源：${report.analysisSource.label}",
            PAGE_MARGIN + 16f,
            genTop + 10f,
            genPaint,
        )
        y = heroBottom + 14f
    }

    private fun sectionTitle(text: String, subtitle: String? = null) {
        ensure(30f)
        val c = canvas ?: return
        fill.color = C_ACCENT
        c.drawRoundRect(RectF(PAGE_MARGIN, y + 3f, PAGE_MARGIN + 3.5f, y + 14f), 1.8f, 1.8f, fill)
        val p = pdfPaint(12.5f, C_PRIMARY, bold = true)
        c.drawText(text, PAGE_MARGIN + 11f, y + 13.5f, p)
        if (subtitle != null) {
            val sp = pdfPaint(8f, C_TERTIARY, align = Paint.Align.RIGHT)
            c.drawText(subtitle, PAGE_MARGIN + CONTENT_W, y + 13f, sp)
        }
        y += 22f
    }

    private fun drawOverall() {
        sectionTitle("总体统计", "统计周期：${report.window.label}")
        val o = report.stats.overall
        val items = listOf(
            Triple("总巡检次数", o.total.toString(), C_PRIMARY),
            Triple("正常巡检", o.normal.toString(), C_SUCCESS),
            Triple("异常巡检", o.abnormal.toString(), C_DANGER),
            Triple("异常率", formatPercent(o.abnormalRate), if (o.abnormal > 0) C_DANGER else C_PRIMARY),
            Triple("涉及设备", o.deviceCount.toString() + " 台", C_PRIMARY),
        )
        val gap = 8f
        val boxW = (CONTENT_W - gap * (items.size - 1)) / items.size
        val boxH = 56f
        ensure(boxH + 8f)
        items.forEachIndexed { index, (label, value, color) ->
            val left = PAGE_MARGIN + index * (boxW + gap)
            roundedRect(c, left, y, left + boxW, y + boxH, 9f, C_CARD, C_BORDER)
            val lp = pdfPaint(7.8f, C_SECONDARY)
            c.drawText(label, left + 8f, y + 15f, lp)
            val valueSize = when {
                value.length >= 6 -> 11.5f
                value.length >= 5 -> 13f
                value.length >= 4 -> 15f
                else -> 17f
            }
            val vp = pdfPaint(valueSize, color, bold = true)
            c.drawText(value, left + 8f, y + 38f, vp)
        }
        y += boxH + 8f
        val note = if (report.stats.isEmpty) {
            "统计周期内没有任何巡检记录，所有统计项均为 0 或「暂无数据」。"
        } else {
            "统计周期内共涉及 ${o.deviceCount} 台设备，其中异常次数大于 0 的设备 ${report.stats.highFrequencyDevices.size} 台。"
        }
        val np = pdfPaint(8.2f, C_SECONDARY)
        val lines = wrapLines(note, np, CONTENT_W)
        ensure(lines.size * 12f + 4f)
        drawWrapped(c, note, np, PAGE_MARGIN, y, CONTENT_W, 12f)
        y += lines.size * 12f + 10f
    }

    private fun drawTable(
        headers: List<String>,
        widths: List<Float>,
        rows: List<List<String>>,
        emptyText: String,
        fontSize: Float = 8.6f,
        rightAlignCols: Set<Int> = emptySet(),
    ) {
        val headerPaint = pdfPaint(fontSize, C_PRIMARY, bold = true)
        val cellPaint = pdfPaint(fontSize, C_TEXT)
        val lineH = fontSize + 3f
        val padH = 6f

        fun cellWidth(index: Int) = widths[index] - padH * 2f

        fun drawHeader() {
            val h = 24f
            roundedRect(c, PAGE_MARGIN, y, PAGE_MARGIN + CONTENT_W, y + h, 6f, C_PRIMARY)
            var x = PAGE_MARGIN
            headers.forEachIndexed { index, text ->
                val align = if (index in rightAlignCols) Paint.Align.RIGHT else Paint.Align.LEFT
                val p = pdfPaint(fontSize, Color.WHITE, bold = true, align = align)
                val tx = if (align == Paint.Align.RIGHT) x + widths[index] - padH else x + padH
                val baseline = y + h / 2f + fontSize * 0.36f
                c.drawText(text, tx, baseline, p)
                x += widths[index]
            }
            y += h
        }

        ensure(24f + lineH + 10f)
        drawHeader()
        if (rows.isEmpty()) {
            ensure(30f)
            val p = pdfPaint(fontSize, C_TERTIARY)
            c.drawText(emptyText, PAGE_MARGIN + padH, y + 18f, p)
            y += 28f
            return
        }
        rows.forEachIndexed { rowIndex, cells ->
            val wrapped = cells.mapIndexed { index, text -> wrapLines(text, cellPaint, cellWidth(index)) }
            val lineCount = wrapped.maxOf { it.size }.coerceAtLeast(1)
            val rowH = lineCount * lineH + 9f
            if (ensure(rowH)) {
                drawHeader()
            }
            if (rowIndex % 2 == 1) {
                fill.color = C_CARD
                c.drawRect(PAGE_MARGIN, y, PAGE_MARGIN + CONTENT_W, y + rowH, fill)
            }
            var x = PAGE_MARGIN
            wrapped.forEachIndexed { col, lines ->
                val align = if (col in rightAlignCols) Paint.Align.RIGHT else Paint.Align.LEFT
                val p = pdfPaint(fontSize, C_TEXT, align = align)
                val tx = if (align == Paint.Align.RIGHT) x + widths[col] - padH else x + padH
                lines.forEachIndexed { li, line ->
                    val baseline = y + 4.5f + lineH * li + lineH - 3f
                    c.drawText(line, tx, baseline, p)
                }
                x += widths[col]
            }
            y += rowH
        }
        stroke.color = C_BORDER
        stroke.strokeWidth = 0.6f
        y += 6f
    }

    private fun drawLabTable() {
        sectionTitle("各实验室巡检情况", "按巡检次数降序")
        val labs = report.stats.labsByCount
        val widths = listOf(34f, 177f, 78f, 78f, 78f, 78f)
        drawTable(
            headers = listOf("排名", "实验室", "巡检次数", "正常次数", "异常次数", "异常率"),
            widths = widths,
            rows = labs.mapIndexed { index, lab ->
                listOf(
                    (index + 1).toString(),
                    lab.lab,
                    lab.total.toString(),
                    lab.normal.toString(),
                    lab.abnormal.toString(),
                    formatPercent(lab.abnormalRate),
                )
            },
            emptyText = "统计周期内暂无实验室巡检数据。",
            rightAlignCols = setOf(2, 3, 4, 5),
        )
    }

    private fun drawLabRateRanking() {
        sectionTitle("各实验室异常率排名", "按异常率降序")
        val labs = report.stats.labsByAbnormalRate
        if (labs.isEmpty()) {
            ensure(24f)
            val p = pdfPaint(8.6f, C_TERTIARY)
            c.drawText("统计周期内暂无实验室巡检数据，无法计算异常率排名。", PAGE_MARGIN, y + 14f, p)
            y += 26f
            return
        }
        val namePaint = pdfPaint(9.2f, C_TEXT, bold = true)
        val detailPaint = pdfPaint(8.4f, C_SECONDARY, align = Paint.Align.RIGHT)
        val rankPaint = pdfPaint(8.6f, C_TERTIARY, bold = true)
        labs.forEachIndexed { index, lab ->
            ensure(24f)
            if (index % 2 == 1) {
                fill.color = C_CARD
                c.drawRoundRect(RectF(PAGE_MARGIN, y, PAGE_MARGIN + CONTENT_W, y + 22f), 5f, 5f, fill)
            }
            c.drawText((index + 1).toString().padStart(2, ' '), PAGE_MARGIN + 8f, y + 14.5f, rankPaint)
            c.drawText(lab.lab, PAGE_MARGIN + 26f, y + 14.5f, namePaint)
            val detail = "异常率 ${formatPercent(lab.abnormalRate)}（异常 ${lab.abnormal} 次 / 巡检 ${lab.total} 次）"
            c.drawText(detail, PAGE_MARGIN + CONTENT_W - 8f, y + 14.5f, detailPaint)
            y += 22f
        }
        y += 10f
    }

    private fun drawDeviceTable() {
        sectionTitle("高频异常设备", "按异常次数降序")
        val devices = report.stats.highFrequencyDevices
        val widths = listOf(30f, 138f, 86f, 118f, 44f, 44f, 63f)
        drawTable(
            headers = listOf("排名", "设备名称", "设备编号", "所属实验室", "巡检", "异常", "异常率"),
            widths = widths,
            rows = devices.mapIndexed { index, device ->
                listOf(
                    (index + 1).toString(),
                    device.name,
                    device.code,
                    device.lab,
                    device.total.toString(),
                    device.abnormal.toString(),
                    formatPercent(device.abnormalRate),
                )
            },
            emptyText = "统计周期内暂无异常设备（没有异常次数大于 0 的设备）。",
            rightAlignCols = setOf(4, 5, 6),
        )
    }

    private fun drawParagraphSection(title: String, body: String) {
        sectionTitle(title)
        val p = pdfPaint(9.3f, C_TEXT)
        val lineH = 15f
        val lines = wrapLines(body, p, CONTENT_W - 2f)
        var index = 0
        while (index < lines.size) {
            ensure(lineH)
            val baseline = y + 11.5f
            c.drawText(lines[index], PAGE_MARGIN, baseline, p)
            y += lineH
            index += 1
        }
        y += 8f
    }

    private fun drawSources() {
        val notes = buildList {
            add(report.sourceNote)
            add(report.caliberNote)
            add(report.maintenanceNote)
            if (report.deviceReminder.isNotBlank()) add(report.deviceReminder)
            if (report.stats.isEmpty) add(REPORT_EMPTY_NOTE)
        }
        val p = pdfPaint(7.8f, C_SECONDARY)
        val lineH = 11.2f
        val pad = 10f
        val allLines = notes.flatMap { note -> wrapLines(note, p, CONTENT_W - pad * 2f) + listOf("") }.dropLast(1)
        val needed = pad * 2f + allLines.size * lineH + 18f
        if (needed <= CONTENT_BOTTOM - (PAGE_MARGIN + 34f)) {
            ensure(needed)
            val top = y
            roundedRect(c, PAGE_MARGIN, top, PAGE_MARGIN + CONTENT_W, top + needed, 10f, C_CARD, C_BORDER)
            val titlePaint = pdfPaint(8.6f, C_PRIMARY, bold = true)
            c.drawText("数据来源与统计口径", PAGE_MARGIN + pad, top + 16f, titlePaint)
            var ty = top + 16f + 9f
            allLines.forEach { line ->
                if (line.isNotEmpty()) c.drawText(line, PAGE_MARGIN + pad, ty + 8f, p)
                ty += lineH
            }
            y = top + needed + 8f
            return
        }
        // 极高概率不会走到这里；兜底按普通段落分页绘制
        sectionTitle("数据来源与统计口径")
        val lines = allLines
        var index = 0
        while (index < lines.size) {
            ensure(lineH)
            if (lines[index].isNotEmpty()) c.drawText(lines[index], PAGE_MARGIN, y + 8f, p)
            y += lineH
            index += 1
        }
        y += 8f
    }
}

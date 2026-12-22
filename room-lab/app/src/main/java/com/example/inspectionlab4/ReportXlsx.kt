package com.example.inspectionlab4

import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 巡检报告 Excel（.xlsx）导出。
 *
 * 使用纯 Kotlin 手写最小 OOXML 包（zip + 若干 XML），不引入第三方依赖，也不依赖 Android API，
 * 因此可以在 JVM 单元测试里直接验证。包含 4 个工作表：
 *  - 报告概览：报告名称、统计范围、生成时间、数据来源、统计口径、维修工单说明
 *  - 总体统计：总巡检次数 / 正常次数 / 异常次数 / 异常率 / 涉及设备数量
 *  - 实验室统计：按异常率降序（排名、实验室、巡检次数、正常次数、异常次数、异常率）
 *  - 设备异常统计：高频异常设备（排名、设备名称、设备编号、所属实验室、巡检次数、异常次数、异常率、最近巡检时间）
 *
 * 计数类单元格写入 `<v>` 数值（t 缺省即 number），异常率写入 0..1 的小数并套用 0.0% 数字格式，
 * 因此全部统计数字在 Excel 中是真实数值类型，可直接参与排序、求和与图表。
 */
internal fun buildReportXlsx(report: AnalysisReport): ByteArray {
    val overview = buildOverviewSheet(report)
    val overall = buildOverallSheet(report)
    val labs = buildLabSheet(report)
    val devices = buildDeviceSheet(report)

    val sheets = listOf(
        "xl/worksheets/sheet1.xml" to renderSheet(overview),
        "xl/worksheets/sheet2.xml" to renderSheet(overall),
        "xl/worksheets/sheet3.xml" to renderSheet(labs),
        "xl/worksheets/sheet4.xml" to renderSheet(devices),
    )

    val contentTypes = buildString {
        append(XML_DECL)
        append("<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">")
        append("<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>")
        append("<Default Extension=\"xml\" ContentType=\"application/xml\"/>")
        append("<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>")
        append("<Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>")
        sheets.forEachIndexed { index, _ ->
            append("<Override PartName=\"/xl/worksheets/sheet${index + 1}.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>")
        }
        append("</Types>")
    }

    val rootRels = XML_DECL +
        "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
        "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/>" +
        "</Relationships>"

    val workbook = buildString {
        append(XML_DECL)
        append("<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" ")
        append("xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">")
        append("<sheets>")
        sheets.forEachIndexed { index, (_, _) ->
            append("<sheet name=\"${escapeXml(sheetNames[index])}\" sheetId=\"${index + 1}\" r:id=\"rId${index + 1}\"/>")
        }
        append("</sheets></workbook>")
    }

    val workbookRels = buildString {
        append(XML_DECL)
        append("<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">")
        sheets.forEachIndexed { index, (path, _) ->
            append("<Relationship Id=\"rId${index + 1}\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"${path.removePrefix("xl/")}\"/>")
        }
        append("<Relationship Id=\"rId5\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>")
        append("</Relationships>")
    }

    val out = ByteArrayOutputStream()
    ZipOutputStream(out).use { zip ->
        fun put(name: String, content: String) {
            zip.putNextEntry(ZipEntry(name))
            zip.write(content.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        put("[Content_Types].xml", contentTypes)
        put("_rels/.rels", rootRels)
        put("xl/workbook.xml", workbook)
        put("xl/_rels/workbook.xml.rels", workbookRels)
        put("xl/styles.xml", STYLES_XML)
        sheets.forEach { (path, xml) -> put(path, xml) }
    }
    return out.toByteArray()
}

private val sheetNames = listOf("报告概览", "总体统计", "实验室统计", "设备异常统计")

private const val XML_DECL = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"

// 样式索引（与 STYLES_XML 中 cellXfs 顺序一致）
private const val STYLE_TITLE = 1
private const val STYLE_HEADER = 2
private const val STYLE_TEXT = 3
private const val STYLE_NUMBER = 4
private const val STYLE_PERCENT = 5
private const val STYLE_LABEL = 6
private const val STYLE_NOTE = 7
private const val STYLE_PLAIN_WRAP = 8

private sealed class XCell {
    data class Text(val text: String, val style: Int) : XCell()
    data class RealNumber(val value: String, val style: Int) : XCell()
}

private class XlsxSheet(
    val name: String,
    val widths: List<Double>,
    val freezeHeader: Boolean = false,
) {
    /** 行：（可选行高 px，单元格列表）。 */
    val rows = mutableListOf<Pair<Int?, List<XCell>>>()
    var autoFilterMaxCol: String? = null
    var autoFilterLastRow: Int = 0
    val merges = mutableListOf<String>()

    fun addRow(height: Int? = null, vararg cells: XCell) {
        rows += height to cells.toList()
    }

    fun addNote(text: String, columnCount: Int) {
        val r = rows.size + 1
        rows += null to listOf(XCell.Text(text, STYLE_NOTE))
        merges += "A$r:${columnLetter(columnCount)}$r"
    }
}

private fun buildOverviewSheet(report: AnalysisReport): XlsxSheet {
    val sheet = XlsxSheet("报告概览", widths = listOf(20.0, 110.0))
    sheet.addRow(26, XCell.Text(report.title, STYLE_TITLE))
    sheet.addRow(null)
    sheet.addRow(null, XCell.Text("项目", STYLE_HEADER), XCell.Text("内容", STYLE_HEADER))
    sheet.addRow(null, XCell.Text("报告名称", STYLE_LABEL), XCell.Text(report.title, STYLE_PLAIN_WRAP))
    sheet.addRow(
        null,
        XCell.Text("统计范围", STYLE_LABEL),
        XCell.Text("${report.window.label}（${report.window.rangeLabel}）", STYLE_PLAIN_WRAP),
    )
    sheet.addRow(
        null,
        XCell.Text("生成时间", STYLE_LABEL),
        XCell.Text(formatAnalyticsDateTime(report.generatedAt), STYLE_PLAIN_WRAP),
    )
    sheet.addRow(
        null,
        XCell.Text("分析来源", STYLE_LABEL),
        XCell.Text(report.analysisSource.label, STYLE_PLAIN_WRAP),
    )
    sheet.addRow(null, XCell.Text("数据来源", STYLE_LABEL), XCell.Text(report.sourceNote, STYLE_PLAIN_WRAP))
    sheet.addRow(null, XCell.Text("统计口径", STYLE_LABEL), XCell.Text(report.caliberNote, STYLE_PLAIN_WRAP))
    sheet.addRow(null, XCell.Text("维修工单", STYLE_LABEL), XCell.Text(report.maintenanceNote, STYLE_PLAIN_WRAP))
    if (report.deviceReminder.isNotBlank()) {
        sheet.addRow(
            null,
            XCell.Text("设备档案提醒", STYLE_LABEL),
            XCell.Text(report.deviceReminder, STYLE_PLAIN_WRAP),
        )
    }
    sheet.addRow(null)
    sheet.addRow(null, XCell.Text("重点异常情况分析", STYLE_LABEL))
    sheet.addRow(null, XCell.Text(report.analysis, STYLE_PLAIN_WRAP))
    sheet.addRow(null)
    sheet.addRow(null, XCell.Text("下周巡检建议", STYLE_LABEL))
    sheet.addRow(null, XCell.Text(report.suggestions, STYLE_PLAIN_WRAP))
    return sheet
}

private fun buildOverallSheet(report: AnalysisReport): XlsxSheet {
    val o = report.stats.overall
    val sheet = XlsxSheet("总体统计", widths = listOf(24.0, 16.0, 14.0), freezeHeader = true)
    sheet.addRow(24, XCell.Text("指标", STYLE_HEADER), XCell.Text("数值", STYLE_HEADER), XCell.Text("单位", STYLE_HEADER))
    sheet.addRow(null, XCell.Text("总巡检次数", STYLE_TEXT), XCell.RealNumber(o.total.toString(), STYLE_NUMBER), XCell.Text("次", STYLE_TEXT))
    sheet.addRow(null, XCell.Text("正常巡检次数", STYLE_TEXT), XCell.RealNumber(o.normal.toString(), STYLE_NUMBER), XCell.Text("次", STYLE_TEXT))
    sheet.addRow(null, XCell.Text("异常巡检次数", STYLE_TEXT), XCell.RealNumber(o.abnormal.toString(), STYLE_NUMBER), XCell.Text("次", STYLE_TEXT))
    if (o.abnormalRate == null) {
        sheet.addRow(null, XCell.Text("异常率", STYLE_TEXT), XCell.Text("暂无数据", STYLE_TEXT), XCell.Text("—", STYLE_TEXT))
    } else {
        sheet.addRow(null, XCell.Text("异常率", STYLE_TEXT), XCell.RealNumber(decimal(o.abnormalRate), STYLE_PERCENT), XCell.Text("—", STYLE_TEXT))
    }
    sheet.addRow(null, XCell.Text("涉及设备数量", STYLE_TEXT), XCell.RealNumber(o.deviceCount.toString(), STYLE_NUMBER), XCell.Text("台", STYLE_TEXT))
    sheet.autoFilterMaxCol = "C"
    sheet.autoFilterLastRow = 1 + 5
    sheet.addNote(
        "统计范围：${report.window.label}（${report.window.rangeLabel}）；生成时间：${formatAnalyticsDateTime(report.generatedAt)}；" +
            "异常率 = 异常巡检记录数 ÷ 总巡检记录数 × 100%，分母为 0 时显示「暂无数据」。",
        columnCount = 3,
    )
    return sheet
}

private fun buildLabSheet(report: AnalysisReport): XlsxSheet {
    val sheet = XlsxSheet(
        "实验室统计",
        widths = listOf(8.0, 26.0, 12.0, 12.0, 12.0, 12.0),
        freezeHeader = true,
    )
    sheet.addRow(
        24,
        XCell.Text("排名", STYLE_HEADER),
        XCell.Text("实验室", STYLE_HEADER),
        XCell.Text("巡检次数", STYLE_HEADER),
        XCell.Text("正常次数", STYLE_HEADER),
        XCell.Text("异常次数", STYLE_HEADER),
        XCell.Text("异常率", STYLE_HEADER),
    )
    val labs = report.stats.labsByAbnormalRate
    if (labs.isEmpty()) {
        sheet.addRow(
            null,
            XCell.Text("暂无数据", STYLE_TEXT),
            XCell.Text("统计周期内暂无实验室巡检数据", STYLE_TEXT),
            XCell.Text("0", STYLE_NUMBER),
            XCell.Text("0", STYLE_NUMBER),
            XCell.Text("0", STYLE_NUMBER),
            XCell.Text("暂无数据", STYLE_TEXT),
        )
    } else {
        labs.forEachIndexed { index, lab ->
            sheet.addRow(
                null,
                XCell.RealNumber((index + 1).toString(), STYLE_NUMBER),
                XCell.Text(lab.lab, STYLE_TEXT),
                XCell.RealNumber(lab.total.toString(), STYLE_NUMBER),
                XCell.RealNumber(lab.normal.toString(), STYLE_NUMBER),
                XCell.RealNumber(lab.abnormal.toString(), STYLE_NUMBER),
                if (lab.abnormalRate == null) {
                    XCell.Text("暂无数据", STYLE_TEXT)
                } else {
                    XCell.RealNumber(decimal(lab.abnormalRate), STYLE_PERCENT)
                },
            )
        }
    }
    sheet.autoFilterMaxCol = "F"
    sheet.autoFilterLastRow = 1 + maxOf(1, labs.size)
    sheet.addNote(
        "按异常率降序排列（异常率相同按异常次数、巡检次数降序，再按实验室名称升序）；异常率 = 异常巡检记录数 ÷ 总巡检记录数 × 100%。",
        columnCount = 6,
    )
    return sheet
}

private fun buildDeviceSheet(report: AnalysisReport): XlsxSheet {
    val sheet = XlsxSheet(
        "设备异常统计",
        widths = listOf(8.0, 24.0, 16.0, 20.0, 12.0, 12.0, 12.0, 18.0),
        freezeHeader = true,
    )
    sheet.addRow(
        24,
        XCell.Text("排名", STYLE_HEADER),
        XCell.Text("设备名称", STYLE_HEADER),
        XCell.Text("设备编号", STYLE_HEADER),
        XCell.Text("所属实验室", STYLE_HEADER),
        XCell.Text("巡检次数", STYLE_HEADER),
        XCell.Text("异常次数", STYLE_HEADER),
        XCell.Text("异常率", STYLE_HEADER),
        XCell.Text("最近巡检时间", STYLE_HEADER),
    )
    val devices = report.stats.highFrequencyDevices
    if (devices.isEmpty()) {
        sheet.addRow(
            null,
            XCell.Text("—", STYLE_NUMBER),
            XCell.Text("统计周期内暂无异常设备", STYLE_TEXT),
            XCell.Text("—", STYLE_TEXT),
            XCell.Text("—", STYLE_TEXT),
            XCell.Text("0", STYLE_NUMBER),
            XCell.Text("0", STYLE_NUMBER),
            XCell.Text("暂无数据", STYLE_TEXT),
            XCell.Text("—", STYLE_TEXT),
        )
    } else {
        devices.forEachIndexed { index, device ->
            sheet.addRow(
                null,
                XCell.RealNumber((index + 1).toString(), STYLE_NUMBER),
                XCell.Text(device.name, STYLE_TEXT),
                XCell.Text(device.code, STYLE_TEXT),
                XCell.Text(device.lab, STYLE_TEXT),
                XCell.RealNumber(device.total.toString(), STYLE_NUMBER),
                XCell.RealNumber(device.abnormal.toString(), STYLE_NUMBER),
                run {
                    val rate = device.abnormalRate
                    if (rate == null) XCell.Text("暂无数据", STYLE_TEXT) else XCell.RealNumber(decimal(rate), STYLE_PERCENT)
                },
                XCell.Text(formatAnalyticsDateTime(device.lastRecordedAt), STYLE_TEXT),
            )
        }
    }
    sheet.autoFilterMaxCol = "H"
    sheet.autoFilterLastRow = 1 + maxOf(1, devices.size)
    sheet.addNote(
        "高频异常设备 = 统计周期内异常次数 > 0 的设备，按异常次数降序、巡检次数降序、最近巡检时间降序排列；" +
            "设备归属优先按 deviceId 关联设备档案，旧记录按「设备名称 + 实验室位置前缀」兼容匹配；未建档设备编号显示「未建档」。",
        columnCount = 8,
    )
    return sheet
}

private fun renderSheet(sheet: XlsxSheet): String = buildString {
    append(XML_DECL)
    append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">")
    if (sheet.freezeHeader && sheet.rows.size > 1) {
        append("<sheetViews><sheetView workbookViewId=\"0\">")
        append("<pane ySplit=\"1\" topLeftCell=\"A2\" activePane=\"bottomLeft\" state=\"frozen\"/>")
        append("</sheetView></sheetViews>")
    }
    if (sheet.widths.isNotEmpty()) {
        append("<cols>")
        sheet.widths.forEachIndexed { index, width ->
            append("<col min=\"${index + 1}\" max=\"${index + 1}\" width=\"$width\" customWidth=\"1\"/>")
        }
        append("</cols>")
    }
    append("<sheetData>")
    sheet.rows.forEachIndexed { rowIndex, (height, cells) ->
        val r = rowIndex + 1
        append("<row r=\"$r\"")
        if (height != null) append(" ht=\"$height\" customHeight=\"1\"")
        append(">")
        cells.forEachIndexed { colIndex, cell ->
            val ref = "${columnLetter(colIndex + 1)}$r"
            when (cell) {
                is XCell.Text -> append("<c r=\"$ref\" s=\"${cell.style}\" t=\"inlineStr\"><is><t xml:space=\"preserve\">${escapeXml(cell.text)}</t></is></c>")
                is XCell.RealNumber -> append("<c r=\"$ref\" s=\"${cell.style}\"><v>${cell.value}</v></c>")
            }
        }
        append("</row>")
    }
    append("</sheetData>")
    sheet.autoFilterMaxCol?.let { maxCol ->
        append("<autoFilter ref=\"A1:$maxCol${sheet.autoFilterLastRow}\"/>")
    }
    if (sheet.merges.isNotEmpty()) {
        append("<mergeCells count=\"${sheet.merges.size}\">")
        sheet.merges.forEach { append("<mergeCell ref=\"$it\"/>") }
        append("</mergeCells>")
    }
    append("</worksheet>")
}

private fun columnLetter(index: Int): String {
    var n = index
    val sb = StringBuilder()
    while (n > 0) {
        val rem = (n - 1) % 26
        sb.insert(0, ('A' + rem))
        n = (n - 1) / 26
    }
    return sb.toString()
}

private fun decimal(value: Double): String = String.format(Locale.US, "%.6f", value)

private fun escapeXml(raw: String): String = buildString(raw.length + 16) {
    for (ch in raw) {
        when (ch) {
            '&' -> append("&amp;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '"' -> append("&quot;")
            '\'' -> append("&apos;")
            '\n' -> append("&#10;")
            '\r' -> {}
            '\t' -> append("&#9;")
            else -> if (ch >= ' ' || ch == '\n' || ch == '\t') append(ch)
        }
    }
}

private val STYLES_XML: String = buildString {
    append(XML_DECL)
    append("<styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">")
    append("<numFmts count=\"1\"><numFmt numFmtId=\"164\" formatCode=\"0.0%\"/></numFmts>")
    append("<fonts count=\"4\">")
    append("<font><sz val=\"11\"/><color rgb=\"FF1F2A27\"/><name val=\"Microsoft YaHei\"/></font>")
    append("<font><b/><sz val=\"11\"/><color rgb=\"FFFFFFFF\"/><name val=\"Microsoft YaHei\"/></font>")
    append("<font><b/><sz val=\"15\"/><color rgb=\"FF0E4D45\"/><name val=\"Microsoft YaHei\"/></font>")
    append("<font><b/><sz val=\"11\"/><color rgb=\"FF1F2A27\"/><name val=\"Microsoft YaHei\"/></font>")
    append("</fonts>")
    append("<fills count=\"3\">")
    append("<fill><patternFill patternType=\"none\"/></fill>")
    append("<fill><patternFill patternType=\"gray125\"/></fill>")
    append("<fill><patternFill patternType=\"solid\"><fgColor rgb=\"FF0E4D45\"/><bgColor indexed=\"64\"/></patternFill></fill>")
    append("</fills>")
    append("<borders count=\"2\">")
    append("<border><left/><right/><top/><bottom/><diagonal/></border>")
    append("<border><left style=\"thin\"><color rgb=\"FFD9DED9\"/></left><right style=\"thin\"><color rgb=\"FFD9DED9\"/></right><top style=\"thin\"><color rgb=\"FFD9DED9\"/></top><bottom style=\"thin\"><color rgb=\"FFD9DED9\"/></bottom><diagonal/></border>")
    append("</borders>")
    append("<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>")
    append("<cellXfs count=\"9\">")
    append("<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/>")
    append("<xf numFmtId=\"0\" fontId=\"2\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\" applyAlignment=\"1\"><alignment horizontal=\"left\" vertical=\"center\"/></xf>")
    append("<xf numFmtId=\"0\" fontId=\"1\" fillId=\"2\" borderId=\"1\" xfId=\"0\" applyFont=\"1\" applyFill=\"1\" applyBorder=\"1\" applyAlignment=\"1\"><alignment horizontal=\"center\" vertical=\"center\" wrapText=\"1\"/></xf>")
    append("<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"1\" xfId=\"0\" applyBorder=\"1\" applyAlignment=\"1\"><alignment horizontal=\"left\" vertical=\"center\" wrapText=\"1\"/></xf>")
    append("<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"1\" xfId=\"0\" applyBorder=\"1\" applyAlignment=\"1\"><alignment horizontal=\"center\" vertical=\"center\"/></xf>")
    append("<xf numFmtId=\"164\" fontId=\"0\" fillId=\"0\" borderId=\"1\" xfId=\"0\" applyNumberFormat=\"1\" applyBorder=\"1\" applyAlignment=\"1\"><alignment horizontal=\"center\" vertical=\"center\"/></xf>")
    append("<xf numFmtId=\"0\" fontId=\"3\" fillId=\"0\" borderId=\"1\" xfId=\"0\" applyFont=\"1\" applyBorder=\"1\" applyAlignment=\"1\"><alignment horizontal=\"left\" vertical=\"center\"/></xf>")
    append("<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyAlignment=\"1\"><alignment horizontal=\"left\" vertical=\"center\" wrapText=\"1\"/></xf>")
    append("<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyAlignment=\"1\"><alignment horizontal=\"left\" vertical=\"center\"/></xf>")
    append("</cellXfs>")
    append("<cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles>")
    append("</styleSheet>")
}

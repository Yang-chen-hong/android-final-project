package com.example.inspectionlab4

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.Calendar
import java.util.TimeZone
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

/**
 * AI 巡检报告 Excel（.xlsx）导出的 JVM 单元测试：
 * 校验生成的是合法 zip + 合法 XML，包含 4 个工作表，统计数字写入真实数值单元格（t 缺省 + <v>），
 * 异常率写入 0..1 小数并套用百分比格式，文本做 XML 转义。
 */
class ReportExportTest {

    private val shanghai: TimeZone = TimeZone.getTimeZone("Asia/Shanghai")

    private fun now(): Long = Calendar.getInstance(shanghai).apply {
        clear()
        set(2026, 11, 17, 10, 0, 0)
    }.timeInMillis

    private fun sampleReport(): AnalysisReport {
        val at = now()
        val devices = listOf(
            Device("dev-a", "EQ-A203-01", "投影仪", "A203 多媒体教室", "A203 第1巡检点", 3, DeviceStatus.NORMAL),
            Device("dev-b", "EQ-B102-01", "主机", "B102 计算机实验室", "B102 第1巡检点", 2, DeviceStatus.FAULT),
        )
        fun rec(id: Long, deviceId: String?, name: String, location: String, offset: Long, abnormal: Boolean?) = InspectionRecord(
            id = id,
            taskId = "t$id",
            deviceName = name,
            location = location,
            inspectorName = "Ming",
            recordedAt = at - offset,
            note = "",
            photoNames = "",
            isAbnormal = abnormal,
            deviceId = deviceId,
        )
        val records = listOf(
            rec(1, "dev-a", "投影仪", "A203 第1巡检点", 1_000, false),
            rec(2, "dev-a", "投影仪", "A203 第1巡检点", 2_000, true),
            rec(3, "dev-b", "主机", "B102 第1巡检点", 3_000, true),
        )
        val stats = computeInspectionStats(records, devices, TimeWindows.lastDays(7, at), at)
        return AnalysisReport(
            title = "校园设备巡检报告 · 最近 7 天",
            generatedAt = at,
            window = stats.window,
            stats = stats,
            analysis = "分析文本 <&> 含特殊字符",
            suggestions = "建议一\n建议二",
            analysisSource = NarrativeSource.LOCAL_RULE,
            deviceReminder = "设备档案提醒",
        )
    }

    @Test
    fun xlsx_isValidZipWithFourSheetsAndRealNumericCells() {
        val report = sampleReport()
        val bytes = buildReportXlsx(report)
        assertTrue(bytes.isNotEmpty())

        val entries = linkedMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entries[entry.name] = zip.readBytes().toString(Charsets.UTF_8)
            }
        }
        listOf(
            "[Content_Types].xml",
            "_rels/.rels",
            "xl/workbook.xml",
            "xl/_rels/workbook.xml.rels",
            "xl/styles.xml",
            "xl/worksheets/sheet1.xml",
            "xl/worksheets/sheet2.xml",
            "xl/worksheets/sheet3.xml",
            "xl/worksheets/sheet4.xml",
        ).forEach { name ->
            assertNotNull("缺少 zip 条目 $name", entries[name])
            // 每个 XML 都必须是良构 XML
            DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(ByteArrayInputStream(entries.getValue(name).toByteArray(Charsets.UTF_8)))
        }

        // 4 个工作表名称
        val workbook = entries.getValue("xl/workbook.xml")
        listOf("报告概览", "总体统计", "实验室统计", "设备异常统计").forEach { sheet ->
            assertTrue("workbook 缺少工作表 $sheet", workbook.contains("name=\"$sheet\""))
        }
        assertEquals(4, Regex("<sheet ").findAll(workbook).count())

        // 总体统计：3 次巡检、2 次异常、异常率 2/3（真实数值类型）
        val overall = entries.getValue("xl/worksheets/sheet2.xml")
        assertTrue(overall.contains("<v>3</v>"))
        assertTrue(overall.contains("<v>2</v>"))
        assertTrue(overall.contains("<v>0.666667</v>"))
        assertTrue("异常率单元格应套用百分比样式", overall.contains("<c r=\"B5\" s=\"5\"><v>0.666667</v></c>"))

        // 实验室统计：A203 巡检 2 次 / 异常 1 次，异常率 0.5；B102 巡检 1 次 / 异常 1 次
        val labs = entries.getValue("xl/worksheets/sheet3.xml")
        assertTrue(labs.contains("A203 多媒体教室"))
        assertTrue(labs.contains("B102 计算机实验室"))
        assertTrue(labs.contains("<v>0.500000</v>"))
        assertTrue(labs.contains("<v>1.000000</v>"))
        // 实验室按异常率降序：B102（100%）在第一行，A203（50%）在第二行
        assertTrue(labs.indexOf("B102 计算机实验室") < labs.indexOf("A203 多媒体教室"))

        // 设备异常统计：高频异常设备（投影仪 2 次巡检 1 次异常、主机 1 次巡检 1 次异常）
        val devices = entries.getValue("xl/worksheets/sheet4.xml")
        assertTrue(devices.contains("投影仪"))
        assertTrue(devices.contains("EQ-A203-01"))
        assertTrue(devices.contains("主机"))
        assertTrue(devices.contains("EQ-B102-01"))
        assertTrue(devices.contains("<v>0.500000</v>"))

        // 文本 XML 转义 + 建议换行符保留
        val overview = entries.getValue("xl/worksheets/sheet1.xml")
        assertTrue(overview.contains("分析文本 &lt;&amp;&gt; 含特殊字符"))
        assertTrue(overview.contains("建议一&#10;建议二"))

        // 百分比数字格式已定义
        assertTrue(entries.getValue("xl/styles.xml").contains("formatCode=\"0.0%\""))
    }

    @Test
    fun xlsx_handlesEmptyStatsWithoutFakeNumbers() {
        val at = now()
        val stats = computeInspectionStats(emptyList(), emptyList(), TimeWindows.lastDays(7, at), at)
        val report = AnalysisReport(
            title = "校园设备巡检报告 · 最近 7 天",
            generatedAt = at,
            window = stats.window,
            stats = stats,
            analysis = "暂无数据",
            suggestions = "暂无数据",
            analysisSource = NarrativeSource.LOCAL_RULE,
            deviceReminder = "",
        )
        val bytes = buildReportXlsx(report)
        val entries = linkedMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entries[entry.name] = zip.readBytes().toString(Charsets.UTF_8)
            }
        }
        val overall = entries.getValue("xl/worksheets/sheet2.xml")
        assertTrue(overall.contains("暂无数据"))
        assertFalse("空数据时异常率不应写入伪造数值", overall.contains("<v>0.000000</v>"))
        assertTrue(entries.getValue("xl/worksheets/sheet3.xml").contains("统计周期内暂无实验室巡检数据"))
        assertTrue(entries.getValue("xl/worksheets/sheet4.xml").contains("统计周期内暂无异常设备"))
    }
}

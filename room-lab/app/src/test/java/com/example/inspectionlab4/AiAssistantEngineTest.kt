package com.example.inspectionlab4

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/**
 * AI 巡检助手的统计口径 / 问题识别 / 问答与报告生成单元测试（纯 JVM，不依赖 Android 运行时与网络）。
 * 关键断言：真实统计数字由代码计算、旧记录 isAbnormal 为 NULL 时按备注推断、deviceId 优先 + 旧记录兼容匹配、
 * 空数据不出假数字、大模型只做解释且失败时自动降级。
 */
class AiAssistantEngineTest {

    private val shanghai: TimeZone = TimeZone.getTimeZone("Asia/Shanghai")
    private lateinit var originalZone: TimeZone
    private val day = 24L * 60 * 60 * 1000

    /** 2026-12-17（周四）10:00，Asia/Shanghai。 */
    private val now: Long = ms(2026, 12, 17, 10, 0)

    @Before
    fun setUp() {
        originalZone = TimeZone.getDefault()
        TimeZone.setDefault(shanghai)
    }

    @After
    fun tearDown() {
        TimeZone.setDefault(originalZone)
    }

    private fun ms(year: Int, month: Int, dayOfMonth: Int, hour: Int = 10, minute: Int = 0): Long =
        Calendar.getInstance(shanghai).apply {
            clear()
            set(year, month - 1, dayOfMonth, hour, minute, 0)
        }.timeInMillis

    private val devices = listOf(
        Device("dev-a203-projector", "EQ-A203-01", "投影仪", "A203 多媒体教室", "A203 第1巡检点", 3, DeviceStatus.NORMAL),
        Device("dev-a204-power", "EQ-A204-01", "实验台电源", "A204 电气实训室", "A204 第1巡检点", 2, DeviceStatus.NORMAL),
        Device("dev-a204-ac", "EQ-A204-02", "实验台空调", "A204 电气实训室", "A204 第2巡检点", 4, DeviceStatus.NORMAL),
        Device("dev-b102-host", "EQ-B102-01", "主机", "B102 计算机实验室", "B102 第1巡检点", 2, DeviceStatus.FAULT),
    )

    private fun rec(
        id: Long,
        deviceId: String?,
        name: String,
        location: String,
        at: Long,
        note: String = "",
        abnormal: Boolean? = null,
        inspector: String = "Ming",
    ) = InspectionRecord(
        id = id,
        taskId = "task-$id",
        deviceName = name,
        location = location,
        inspectorName = inspector,
        recordedAt = at,
        note = note,
        photoNames = "",
        isAbnormal = abnormal,
        deviceId = deviceId,
    )

    private val records = listOf(
        rec(1, "dev-a203-projector", "投影仪", "A203 第1巡检点", now - 2 * day, abnormal = false), // 12-15 正常
        rec(2, "dev-a203-projector", "投影仪", "A203 第1巡检点", now - 1 * day, note = "风扇异响", abnormal = true), // 12-16 异常
        rec(3, "dev-a204-power", "实验台电源", "A204 第1巡检点", now - 3 * day, abnormal = false), // 12-14 正常
        rec(4, "dev-a204-power", "实验台电源", "A204 第1巡检点", now - 2 * day, note = "接线松动", abnormal = true), // 12-15 异常
        // 旧记录：deviceId 为空，按「设备名称 + 位置前缀 A203」兼容匹配到投影仪档案；isAbnormal 为空，按备注「异常」推断
        rec(5, null, "投影仪", "A203 第1巡检点", now - 20 * day, note = "设备异常，无法开机", abnormal = null),
        // 未建档设备（旧记录），备注没有异常关键词 → 正常
        rec(6, null, "东侧实验台多功能供电控制设备及安全保护模块", "A203 第3巡检点", now - 5 * day, note = "运行正常", abnormal = null),
        // 同名「投影仪」但在 B102 位置：不能误关联到 A203 的投影仪档案
        rec(7, null, "投影仪", "B102 第1巡检点", now - 15 * day, note = "画面偏色", abnormal = false),
        // 30 天窗口之外的异常记录（主机 B102）
        rec(8, "dev-b102-host", "主机", "B102 第1巡检点", now - 60 * day, note = "无法启动", abnormal = true),
    )

    // ---------------- 统计引擎 ----------------

    @Test
    fun overallStats_areComputedFromRealRecords() {
        val stats = computeInspectionStats(records, devices, TimeWindows.lastDays(30, now), now)
        assertEquals(7, stats.overall.total) // r1..r7，r8 在 30 天外
        assertEquals(4, stats.overall.normal)
        assertEquals(3, stats.overall.abnormal) // r2、r4、r5（旧记录按备注推断）
        assertEquals(4, stats.overall.deviceCount) // 投影仪(A203)、实验台电源(A204)、投影仪@B102、未建档 A203
        assertEquals("42.9%", formatPercent(stats.overall.abnormalRate))
        assertEquals(3.0 / 7.0, stats.overall.abnormalRate!!, 1e-9)
    }

    @Test
    fun labStats_rankByAbnormalRate_andLegacyLabMapping() {
        val stats = computeInspectionStats(records, devices, TimeWindows.lastDays(30, now), now)
        assertEquals(
            listOf("A203 多媒体教室", "A204 电气实训室", "B102 计算机实验室"),
            stats.labsByAbnormalRate.map { it.lab },
        )
        val a203 = stats.labsByAbnormalRate[0]
        assertEquals(4, a203.total) // r1,r2,r5,r6
        assertEquals(2, a203.normal)
        assertEquals(2, a203.abnormal) // r2 + r5（旧记录 note 推断）
        assertEquals("50.0%", formatPercent(a203.abnormalRate))
        val a204 = stats.labsByAbnormalRate[1]
        assertEquals(2, a204.total)
        assertEquals(1, a204.abnormal)
        val b102 = stats.labsByAbnormalRate[2]
        assertEquals(1, b102.total)
        assertEquals(0, b102.abnormal)
        assertEquals("0.0%", formatPercent(b102.abnormalRate))
        // 按巡检次数排名与按异常率排名分别排序
        assertEquals(listOf("A203 多媒体教室", "A204 电气实训室", "B102 计算机实验室"), stats.labsByCount.map { it.lab })
    }

    @Test
    fun deviceStats_preferDeviceId_andMatchLegacyByLocationPrefix() {
        val stats = computeInspectionStats(records, devices, TimeWindows.lastDays(30, now), now)
        assertEquals(4, stats.devices.size)
        val projector = stats.devices.first { it.deviceId == "dev-a203-projector" }
        assertEquals("EQ-A203-01", projector.code)
        assertEquals("A203 多媒体教室", projector.lab)
        assertEquals(3, projector.total) // r1,r2（deviceId）+ r5（旧记录兼容）
        assertEquals(2, projector.abnormal)
        assertEquals(now - 1 * day, projector.lastRecordedAt)
        // 旧记录同名但位置前缀不同 → 独立统计，不能并入档案设备
        val legacyProjector = stats.devices.first { it.deviceId == null && it.name == "投影仪" }
        assertEquals("B102 计算机实验室", legacyProjector.lab)
        assertEquals(1, legacyProjector.total)
        assertEquals(0, legacyProjector.abnormal)
        // 未建档设备
        val unarchived = stats.devices.first { it.deviceId == null && it.name.startsWith("东侧实验台") }
        assertEquals("A203 多媒体教室", unarchived.lab)
        assertEquals(1, unarchived.total)
        // 高频异常设备只包含出现过异常的设备，按异常次数降序
        assertEquals(listOf("投影仪", "实验台电源"), stats.highFrequencyDevices.map { it.name })
        assertEquals(2, stats.highFrequencyDevices[0].abnormal)
        assertEquals(3, stats.highFrequencyDevices[0].total)
        assertEquals(1, stats.highFrequencyDevices[1].abnormal)
        assertEquals("EQ-A204-01", stats.highFrequencyDevices[1].code)
        // B102 主机在 30 天内没有记录，不进入设备统计
        assertTrue(stats.devices.none { it.deviceId == "dev-b102-host" })
    }

    @Test
    fun emptyData_rateIsNullAndStatsEmpty() {
        val stats = computeInspectionStats(emptyList(), devices, TimeWindows.lastDays(30, now), now)
        assertTrue(stats.isEmpty)
        assertEquals(0, stats.overall.total)
        assertEquals(0, stats.overall.deviceCount)
        assertNull(stats.overall.abnormalRate)
        assertEquals("暂无数据", formatPercent(stats.overall.abnormalRate))
        assertTrue(stats.labsByAbnormalRate.isEmpty())
        assertTrue(stats.highFrequencyDevices.isEmpty())
        assertTrue(stats.abnormalRecords.isEmpty())
    }

    @Test
    fun windows_coverWeekMonthAndCustomRange() {
        val thisWeek = TimeWindows.thisWeek(now)
        assertEquals(ms(2026, 12, 14, 0, 0), thisWeek.startMillis) // 周一 00:00
        assertEquals(ms(2026, 12, 17, 23, 59) + 59_999, thisWeek.endMillis)
        val last7 = TimeWindows.lastDays(7, now)
        // 「最近 7 天」含今天：今天往前 6 天的 00:00 至今天 23:59:59.999
        assertEquals(ms(2026, 12, 11, 0, 0), last7.startMillis)
        assertEquals(ms(2026, 12, 17, 23, 59) + 59_999, last7.endMillis)
        val thisMonth = TimeWindows.thisMonth(now)
        assertEquals(ms(2026, 12, 1, 0, 0), thisMonth.startMillis)
        val lastMonth = TimeWindows.lastMonth(now)
        assertEquals(ms(2026, 11, 1, 0, 0), lastMonth.startMillis)
        assertEquals(ms(2026, 11, 30, 23, 59) + 59_999, lastMonth.endMillis)
        val custom = TimeWindows.custom(ms(2026, 12, 1, 0, 0), ms(2026, 12, 7, 0, 0))
        assertEquals("2026年12月1日 至 2026年12月7日", custom.rangeLabel)
    }

    // ---------------- 自然语言问题识别 ----------------

    @Test
    fun quickQuestions_mapToExpectedIntentAndWindow() {
        assertEquals(
            AssistantIntent.LabAbnormalRateRank(TimeWindows.lastDays(30, now)),
            parseAssistantQuestion("最近一个月哪个实验室异常率最高？", devices, now),
        )
        assertEquals(
            AssistantIntent.AbnormalCount(TimeWindows.lastDays(7, now)),
            parseAssistantQuestion("最近一周有多少异常记录？", devices, now),
        )
        assertEquals(
            AssistantIntent.HighFrequencyDevices(TimeWindows.lastDays(30, now)),
            parseAssistantQuestion("哪些设备异常次数最多？", devices, now),
        )
        assertEquals(
            AssistantIntent.LabInspectionCountRank(TimeWindows.lastDays(30, now)),
            parseAssistantQuestion("哪个实验室巡检次数最多？", devices, now),
        )
        assertEquals(
            AssistantIntent.GenerateReport(TimeWindows.thisWeek(now)),
            parseAssistantQuestion("帮我生成本周巡检报告。", devices, now),
        )
    }

    @Test
    fun reports_supportPresetsAndCustomRange() {
        assertEquals(
            AssistantIntent.GenerateReport(TimeWindows.lastDays(7, now)),
            parseAssistantQuestion("帮我生成最近7天巡检报告。", devices, now),
        )
        assertEquals(
            AssistantIntent.GenerateReport(TimeWindows.lastDays(30, now)),
            parseAssistantQuestion("帮我生成最近30天巡检报告。", devices, now),
        )
        assertEquals(
            AssistantIntent.GenerateReport(TimeWindows.thisMonth(now)),
            parseAssistantQuestion("帮我生成本月巡检报告。", devices, now),
        )
        val custom = parseAssistantQuestion("帮我生成 2026-12-01 至 2026-12-07 的巡检报告", devices, now)
        assertEquals(AssistantIntent.GenerateReport(TimeWindows.custom(ms(2026, 12, 1, 0, 0), ms(2026, 12, 7, 0, 0))), custom)
    }

    @Test
    fun labAndDeviceQuestions_areParsed() {
        assertEquals(
            AssistantIntent.LabStats(TimeWindows.lastDays(30, now), "A203"),
            parseAssistantQuestion("A203 实验室最近的巡检情况怎么样？", devices, now),
        )
        assertEquals(
            AssistantIntent.DeviceHistory(TimeWindows.allTime(now), "投影仪"),
            parseAssistantQuestion("投影仪最近巡检情况怎么样？", devices, now),
        )
        assertEquals(
            AssistantIntent.DeviceHistory(TimeWindows.allTime(now), "EQ-A203-01"),
            parseAssistantQuestion("EQ-A203-01 的历史巡检记录", devices, now),
        )
        assertEquals(
            AssistantIntent.DeviceHistory(TimeWindows.allTime(now), "东侧实验台多功能供电控制设备及安全保护模块"),
            parseAssistantQuestion("东侧实验台多功能供电控制设备及安全保护模块的历史巡检", devices, now),
        )
        assertEquals(
            AssistantIntent.Summary(TimeWindows.lastDays(90, now)),
            parseAssistantQuestion("最近 90 天巡检总结", devices, now),
        )
        assertEquals(
            AssistantIntent.AbnormalCount(TimeWindows.thisMonth(now)),
            parseAssistantQuestion("本月设备异常发生了几次？", devices, now),
        )
    }

    @Test
    fun unrecognizedQuestion_returnsUnknown() {
        assertEquals(AssistantIntent.Unknown, parseAssistantQuestion("今天天气怎么样？", devices, now))
        assertEquals(AssistantIntent.Unknown, parseAssistantQuestion("帮我订一张机票", devices, now))
    }

    // ---------------- 问答引擎 ----------------

    @Test
    fun labAbnormalRankAnswer_usesRealNumbers() = runBlocking {
        val engine = AssistantEngine(narrator = null)
        val answer = engine.answer("最近一个月哪个实验室异常率最高？", records, devices, now)
        assertEquals("实验室异常率排名", answer.intent.label)
        assertNotNull(answer.statsCard)
        val card = answer.statsCard!!
        assertEquals("实验室异常率排名", card.title)
        assertEquals(listOf("7", "4", "3", "42.9%"), card.metrics.map { it.value })
        assertEquals(3, card.rows.size)
        assertEquals("A203 多媒体教室", card.rows[0].title)
        assertEquals("50.0%", card.rows[0].value)
        assertTrue(card.rows[0].highlighted)
        assertTrue(answer.objectiveText.contains("异常率最高的是 A203 多媒体教室"))
        assertTrue(answer.objectiveText.contains("50.0%"))
        assertEquals(NarrativeSource.LOCAL_RULE, answer.analysisSource)
        assertTrue(answer.analysis!!.contains("A203 多媒体教室"))
        assertTrue(answer.sourceNote.contains("inspection_records"))
        assertFalse(answer.sourceNote.contains("编造"))
    }

    @Test
    fun abnormalCountAnswer_usesRealNumbers() = runBlocking {
        val engine = AssistantEngine(narrator = null)
        val answer = engine.answer("最近一周有多少异常记录？", records, devices, now)
        // 最近 7 天：12-10 10:00 之后 → r1(12-15), r2(12-16), r3(12-14), r4(12-15), r6(12-12) = 5 条，异常 r2、r4 = 2 条
        val card = answer.statsCard!!
        assertEquals("异常巡检记录统计", card.title)
        assertEquals(listOf("2", "5", "3", "40.0%"), card.metrics.map { it.value })
        assertEquals(2, card.rows.size)
        assertEquals("投影仪", card.rows[0].title)
        assertTrue(answer.objectiveText.contains("异常巡检 2 次"))
    }

    @Test
    fun highFrequencyDevicesAnswer_listsTopDevices() = runBlocking {
        val engine = AssistantEngine(narrator = null)
        val answer = engine.answer("哪些设备异常次数最多？", records, devices, now)
        val card = answer.statsCard!!
        assertEquals("高频异常设备排名", card.title)
        assertEquals(listOf("投影仪", "实验台电源"), card.rows.map { it.title })
        assertEquals("异常 2 次", card.rows[0].value)
        assertEquals("异常 1 次", card.rows[1].value)
        assertTrue(card.rows[0].subtitle.contains("EQ-A203-01"))
        assertTrue(answer.objectiveText.contains("异常次数最多的是 投影仪"))
    }

    @Test
    fun labStatsAnswer_reportsRealLabAndDevices() = runBlocking {
        val engine = AssistantEngine(narrator = null)
        val answer = engine.answer("A203 实验室最近的巡检情况怎么样？", records, devices, now)
        val card = answer.statsCard!!
        assertEquals("实验室巡检情况 · A203 多媒体教室", card.title)
        assertEquals(listOf("4", "2", "2", "50.0%"), card.metrics.map { it.value })
        assertTrue(card.rows.any { it.title == "投影仪" && it.value == "异常 2 次" })
        assertTrue(answer.objectiveText.contains("A203 多媒体教室 共巡检 4 次"))
    }

    @Test
    fun labStatsAnswer_forLabWithoutRecordsInWindow_isEmptyNotZeroRate() = runBlocking {
        val engine = AssistantEngine(narrator = null)
        val answer = engine.answer("B102 实验室最近一周巡检情况", records, devices, now)
        val card = answer.statsCard!!
        assertEquals("实验室巡检情况 · B102 计算机实验室", card.title)
        assertTrue(card.empty)
        assertEquals(listOf("0", "0", "0", "暂无数据"), card.metrics.map { it.value })
        assertTrue(answer.objectiveText.contains("暂无巡检记录"))
        assertEquals(NarrativeSource.LOCAL_RULE, answer.analysisSource)
    }

    @Test
    fun deviceHistoryAnswer_matchesDeviceIdAndLegacyRecords() = runBlocking {
        val engine = AssistantEngine(narrator = null)
        val answer = engine.answer("投影仪最近巡检情况怎么样？", records, devices, now)
        val card = answer.statsCard!!
        assertEquals("设备巡检历史 · 投影仪", card.title)
        // 全部历史：r1(正常) + r2(异常) + r5(旧记录按备注推断异常)；B102 的同名投影仪不算
        assertEquals(listOf("3", "1", "2", "66.7%"), card.metrics.map { it.value })
        assertEquals(3, card.rows.size)
        assertTrue(card.rows.first().highlighted) // 最近一条 r2 为异常
        assertTrue(answer.objectiveText.contains("最近一次巡检时间：2026年12月16日"))
    }

    @Test
    fun deviceHistoryAnswer_forUnarchivedLegacyDevice() = runBlocking {
        val engine = AssistantEngine(narrator = null)
        val answer = engine.answer("东侧实验台多功能供电控制设备及安全保护模块的历史巡检", records, devices, now)
        val card = answer.statsCard!!
        assertEquals("设备巡检历史 · 东侧实验台多功能供电控制设备及安全保护模块", card.title)
        assertEquals(listOf("1", "1", "0", "0.0%"), card.metrics.map { it.value })
        assertTrue(card.footnote!!.contains("设备档案中没有名为"))
        assertTrue(card.footnote!!.contains("补充建档"))
    }

    @Test
    fun ambiguousDeviceAnswer_doesNotMergeTwoDevices() = runBlocking {
        val engine = AssistantEngine(narrator = null)
        val answer = engine.answer("实验台的历史巡检", records, devices, now)
        val card = answer.statsCard!!
        assertEquals("匹配到多台设备", card.title)
        assertEquals(listOf("实验台电源", "实验台空调"), card.rows.map { it.title })
        assertEquals(NarrativeSource.LOCAL_RULE, answer.analysisSource)
    }

    @Test
    fun unknownAnswer_isClearAndDoesNotInventData() = runBlocking {
        val engine = AssistantEngine(narrator = null)
        val answer = engine.answer("帮我订一张机票", records, devices, now)
        assertNull(answer.statsCard)
        assertNull(answer.stats)
        assertNull(answer.analysis)
        assertTrue(answer.objectiveText.contains("没有识别"))
        assertTrue(answer.sourceNote.contains("不会编造"))
    }

    @Test
    fun reportAnswer_containsAllRequiredSectionsAndFixedNotes() = runBlocking {
        val engine = AssistantEngine(narrator = null)
        val answer = engine.answer("帮我生成本周巡检报告。", records, devices, now)
        val report = answer.report
        assertNotNull(report)
        report!!
        assertEquals("校园设备巡检报告 · 本周", report.title)
        assertEquals(now, report.generatedAt)
        assertEquals("week", report.window.key)
        // 本周（12-14 周一 ~ 12-17）：r1、r2、r3、r4
        assertEquals(4, report.stats.overall.total)
        assertEquals(2, report.stats.overall.normal)
        assertEquals(2, report.stats.overall.abnormal)
        assertEquals("50.0%", formatPercent(report.stats.overall.abnormalRate))
        assertEquals("A203 多媒体教室", report.stats.labsByAbnormalRate.first().lab)
        assertEquals("投影仪", report.stats.highFrequencyDevices.first().name)
        assertTrue(report.analysis.isNotBlank())
        assertTrue(report.suggestions.isNotBlank())
        assertEquals(NarrativeSource.LOCAL_RULE, report.analysisSource)
        assertEquals("当前版本未接入独立维修工单数据，无法统计未解决维修工单数量。", report.maintenanceNote)
        assertTrue(report.sourceNote.contains("inspection_records"))
        assertTrue(report.caliberNote.contains("isAbnormal"))
        assertTrue(report.caliberNote.contains("deviceId"))
        assertTrue(answer.objectiveText.contains("校园设备巡检报告 · 本周"))
        assertTrue(answer.objectiveText.contains("PDF"))
    }

    @Test
    fun emptyReport_saysNoDataAndDoesNotCallModel() = runBlocking {
        val narrator = FakeNarrator(chat = "模型分析", report = ReportNarrative("模型分析", "模型建议"))
        val engine = AssistantEngine(narrator = narrator)
        val answer = engine.answer("帮我生成本周巡检报告。", emptyList(), devices, now)
        val report = answer.report!!
        assertTrue(report.stats.isEmpty)
        assertEquals(0, report.stats.overall.total)
        assertEquals("暂无数据", formatPercent(report.stats.overall.abnormalRate))
        assertTrue(report.analysis.contains("没有巡检记录"))
        assertEquals(NarrativeSource.LOCAL_RULE, report.analysisSource)
        assertEquals(0, narrator.reportCalls)
        assertEquals(0, narrator.chatCalls)
    }

    @Test
    fun largeModelAnalysis_isUsedWhenAvailable_andNumbersStayFromCode() = runBlocking {
        val narrator = FakeNarrator(
            chat = "AI 分析：A203 多媒体教室异常率最高。",
            report = ReportNarrative("AI 重点异常分析", "AI 下周建议"),
        )
        val engine = AssistantEngine(narrator = narrator)
        val chat = engine.answer("最近一个月哪个实验室异常率最高？", records, devices, now)
        assertEquals("AI 分析：A203 多媒体教室异常率最高。", chat.analysis)
        assertEquals(NarrativeSource.LARGE_MODEL, chat.analysisSource)
        // 统计卡片仍然是代码计算的真实数字
        assertEquals(listOf("7", "4", "3", "42.9%"), chat.statsCard!!.metrics.map { it.value })
        assertEquals(1, narrator.chatCalls)
        val report = engine.answer("帮我生成本周巡检报告。", records, devices, now).report!!
        assertEquals("AI 重点异常分析", report.analysis)
        assertEquals("AI 下周建议", report.suggestions)
        assertEquals(NarrativeSource.LARGE_MODEL, report.analysisSource)
        assertEquals(4, report.stats.overall.total)
        assertEquals(1, narrator.reportCalls)
    }

    @Test
    fun largeModelFailure_fallsBackToLocalRules() = runBlocking {
        val narrator = FakeNarrator(chat = null, report = null, fail = true)
        val engine = AssistantEngine(narrator = narrator)
        val chat = engine.answer("最近一周有多少异常记录？", records, devices, now)
        assertEquals(NarrativeSource.LOCAL_RULE, chat.analysisSource)
        assertTrue(chat.analysis!!.contains("大模型服务当前未接入或暂不可用"))
        assertEquals(listOf("2", "5", "3", "40.0%"), chat.statsCard!!.metrics.map { it.value })
        val report = engine.answer("帮我生成本周巡检报告。", records, devices, now).report!!
        assertEquals(NarrativeSource.LOCAL_RULE, report.analysisSource)
        assertEquals(1, narrator.chatCalls)
        assertEquals(1, narrator.reportCalls)
    }

    private class FakeNarrator(
        private val chat: String?,
        private val report: ReportNarrative?,
        private val fail: Boolean = false,
    ) : AiNarrator {
        var chatCalls = 0
        var reportCalls = 0

        override suspend fun chatAnalysis(question: String, intentLabel: String, statsText: String): String? {
            chatCalls++
            if (fail) throw IllegalStateException("network down")
            return chat
        }

        override suspend fun reportNarrative(question: String, statsText: String): ReportNarrative? {
            reportCalls++
            if (fail) throw IllegalStateException("network down")
            return report
        }
    }
}

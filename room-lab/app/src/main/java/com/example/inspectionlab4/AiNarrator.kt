package com.example.inspectionlab4

import org.json.JSONObject

/**
 * AI 分析/建议层（可插拔）。
 *
 * - 统计数字永远由 [computeInspectionStats] 用本地代码计算；
 * - 大模型只拿到「程序算好的结构化统计文本」，只负责解释、总结与建议，不能改数字、不能查数据库、不能执行 SQL；
 * - 是否接入大模型由后端 `backend/server.py` 决定（环境变量 AI_API_KEY 等），Android 端不保存也不硬编码任何 API Key；
 * - 后端未配置/调用失败/超时时，[BackendAiNarrator] 返回 null，由 [AssistantEngine] 自动降级为 [LocalReportNarrator] 与本地规则分析。
 */

internal enum class NarrativeSource(val label: String) {
    LARGE_MODEL("大模型分析"),
    LOCAL_RULE("本地规则分析"),
}

internal data class ReportNarrative(
    val analysis: String,
    val suggestions: String,
)

internal interface AiNarrator {
    /** 对一次数据问答给出分析/建议文本；返回 null 表示未接通大模型或调用失败。 */
    suspend fun chatAnalysis(question: String, intentLabel: String, statsText: String): String?

    /** 为报告生成「重点异常情况分析」与「下周巡检建议」；返回 null 表示未接通或失败。 */
    suspend fun reportNarrative(question: String, statsText: String): ReportNarrative?
}

/** 通过电脑端后端 `/api/ai/analyze` 调用大模型（API Key 只存在电脑端，不进入 APK）。 */
internal class BackendAiNarrator : AiNarrator {
    override suspend fun chatAnalysis(question: String, intentLabel: String, statsText: String): String? {
        val payload = JSONObject().apply {
            put("mode", "chat")
            put("question", question.take(300))
            put("intent", intentLabel)
            put("stats", statsText.take(8000))
        }.toString()
        val response = requestAiAnalysis(payload) ?: return null
        if (!response.optBoolean("ok", false)) return null
        return response.optString("text").trim().takeIf { it.isNotEmpty() }
    }

    override suspend fun reportNarrative(question: String, statsText: String): ReportNarrative? {
        val payload = JSONObject().apply {
            put("mode", "report")
            put("question", question.take(300))
            put("intent", "生成巡检报告")
            put("stats", statsText.take(8000))
        }.toString()
        val response = requestAiAnalysis(payload) ?: return null
        if (!response.optBoolean("ok", false)) return null
        val analysis = response.optString("analysis").trim()
        val suggestions = response.optString("suggestions").trim()
        if (analysis.isEmpty() || suggestions.isEmpty()) return null
        return ReportNarrative(analysis = analysis, suggestions = suggestions)
    }
}

// ---------------- 报告数据模型与固定说明 ----------------

internal const val REPORT_MAINTENANCE_NOTE: String = "当前版本未接入独立维修工单数据，无法统计未解决维修工单数量。"

internal const val REPORT_SOURCE_NOTE: String =
    "数据来源：本机 Room 数据库中的真实巡检记录（inspection_records）与设备档案（devices）；" +
        "所有统计数字由应用内 Kotlin 代码实时计算并核对，未使用固定演示数字，也未由大模型生成、修改或补充。"

internal const val REPORT_CALIBER_NOTE: String =
    "统计口径：异常率 = 异常巡检记录数 ÷ 总巡检记录数 × 100%（分母为 0 时显示「暂无数据」）；" +
        "异常判定与历史记录页「异常」筛选完全一致：优先使用 isAbnormal 字段，旧记录该字段为空时按备注关键词推断；" +
        "设备归属优先按 deviceId 关联设备档案，旧记录没有 deviceId 时按「设备名称 + 实验室位置前缀」兼容匹配；" +
        "同一设备在统计周期内只计一次。巡检记录只读统计，不会修改或删除任何数据。"

internal const val REPORT_EMPTY_NOTE: String = "统计周期内没有任何巡检记录，所有统计项均为 0 或「暂无数据」；异常记录不等同于未解决维修工单。"

internal data class AnalysisReport(
    /** 报告名称，如「校园设备巡检报告 · 本周」。 */
    val title: String,
    val generatedAt: Long,
    val window: TimeWindow,
    val stats: InspectionStats,
    /** 重点异常情况分析（大模型或本地规则生成，只能解释统计数字）。 */
    val analysis: String,
    /** 下周巡检建议（大模型或本地规则生成）。 */
    val suggestions: String,
    val analysisSource: NarrativeSource,
    val sourceNote: String = REPORT_SOURCE_NOTE,
    val caliberNote: String = REPORT_CALIBER_NOTE,
    val maintenanceNote: String = REPORT_MAINTENANCE_NOTE,
    /** 设备档案状态提醒（来自设备档案，不属于巡检统计口径）。 */
    val deviceReminder: String,
)

// ---------------- 发给大模型的统计文本（由代码生成，是唯一数据源） ----------------

/**
 * 把代码算好的统计结果整理成结构化文本，发给大模型做「解释、总结、建议」。
 * 文本中所有数字都来自 [InspectionStats]；不包含可识别的巡检员姓名，也不包含原始数据库导出。
 */
internal fun buildStatsPromptText(
    intentLabel: String,
    stats: InspectionStats,
    devices: List<Device>,
    focusLines: List<String> = emptyList(),
): String = buildString {
    val o = stats.overall
    appendLine("【问题类型】$intentLabel")
    appendLine("【统计周期】${stats.window.label}（${stats.window.rangeLabel}）")
    appendLine(
        "【总体统计】总巡检次数：${o.total} 次；正常巡检次数：${o.normal} 次；异常巡检次数：${o.abnormal} 次；" +
            "异常率：${formatPercent(o.abnormalRate)}；涉及设备数量：${o.deviceCount} 台"
    )
    appendLine("【各实验室巡检情况（按异常率降序）】")
    if (stats.labsByAbnormalRate.isEmpty()) {
        appendLine("（统计周期内暂无实验室巡检数据）")
    } else {
        stats.labsByAbnormalRate.take(15).forEachIndexed { index, lab ->
            appendLine(
                "${index + 1}. ${lab.lab}：巡检 ${lab.total} 次，正常 ${lab.normal} 次，异常 ${lab.abnormal} 次，" +
                    "异常率 ${formatPercent(lab.abnormalRate)}"
            )
        }
        if (stats.labsByAbnormalRate.size > 15) {
            appendLine("（其余 ${stats.labsByAbnormalRate.size - 15} 个实验室未列出）")
        }
    }
    appendLine("【各实验室巡检次数排名（按巡检次数降序）】")
    if (stats.labsByCount.isEmpty()) {
        appendLine("（统计周期内暂无实验室巡检数据）")
    } else {
        stats.labsByCount.take(8).forEachIndexed { index, lab ->
            appendLine("${index + 1}. ${lab.lab}：巡检 ${lab.total} 次（其中异常 ${lab.abnormal} 次）")
        }
    }
    appendLine("【高频异常设备（按异常次数降序）】")
    if (stats.highFrequencyDevices.isEmpty()) {
        appendLine("（统计周期内没有异常巡检记录，无高频异常设备）")
    } else {
        stats.highFrequencyDevices.take(8).forEachIndexed { index, device ->
            appendLine(
                "${index + 1}. ${device.name}（编号 ${device.code}，${device.lab}）：巡检 ${device.total} 次，" +
                    "异常 ${device.abnormal} 次，异常率 ${formatPercent(device.abnormalRate)}，" +
                    "最近巡检 ${formatAnalyticsDateTime(device.lastRecordedAt)}"
            )
        }
    }
    appendLine("【异常巡检记录明细（按时间倒序，最多 8 条）】")
    if (stats.abnormalRecords.isEmpty()) {
        appendLine("（无异常巡检记录）")
    } else {
        stats.abnormalRecords.take(8).forEach { record ->
            appendLine(
                "- ${formatAnalyticsDateTime(record.recordedAt)}｜设备：${record.deviceName}｜位置：${record.location}｜" +
                    "结果：异常｜备注：${summarizeNote(record.note, 60)}"
            )
        }
    }
    if (focusLines.isNotEmpty()) {
        appendLine("【与问题直接相关的明细】")
        focusLines.forEach { appendLine(it) }
    }
    appendLine("【设备档案状态提醒（来自设备档案，不计入巡检统计口径）】")
    appendLine(deviceArchiveReminderText(devices))
    appendLine("【维修工单说明】$REPORT_MAINTENANCE_NOTE")
    if (stats.isEmpty) {
        appendLine("【空数据说明】统计周期内没有任何巡检记录，所有统计项均为 0 或「暂无数据」，不存在可分析的异常，请勿编造任何数据。")
    }
}

// ---------------- 本地规则叙述（无大模型时兜底；也是离线可用的默认分析） ----------------

internal object LocalReportNarrator {

    /** 重点异常情况分析：只复述真实统计与异常记录明细。 */
    fun analysis(stats: InspectionStats): String {
        val o = stats.overall
        if (stats.isEmpty) {
            return "统计周期内没有巡检记录，暂无异常数据可供分析；报告中的统计项均为 0 或「暂无数据」。"
        }
        val lines = ArrayList<String>()
        lines += "统计周期内共完成 ${o.total} 次巡检（正常 ${o.normal} 次、异常 ${o.abnormal} 次），" +
            "总体异常率 ${formatPercent(o.abnormalRate)}，涉及 ${o.deviceCount} 台设备。"
        if (o.abnormal == 0) {
            lines += "未发现异常巡检记录，设备运行状态整体正常。"
            return lines.joinToString("\n")
        }
        val abnormalLabs = stats.labsByAbnormalRate.filter { it.abnormal > 0 }
        if (abnormalLabs.isNotEmpty()) {
            val top = abnormalLabs.take(3).joinToString("；") { lab ->
                "${lab.lab} 异常 ${lab.abnormal} 次 / 巡检 ${lab.total} 次（异常率 ${formatPercent(lab.abnormalRate)}）"
            }
            val more = if (abnormalLabs.size > 3) "；其余 ${abnormalLabs.size - 3} 个实验室也有异常记录" else ""
            lines += "异常记录集中在 ${abnormalLabs.size} 个实验室：$top$more。"
        }
        val topDevices = stats.highFrequencyDevices.take(3)
        if (topDevices.isNotEmpty()) {
            val items = topDevices.joinToString("；") { device ->
                "${device.name}（${device.code}，${device.lab}）异常 ${device.abnormal} 次 / 巡检 ${device.total} 次"
            }
            lines += "异常次数最多的设备：$items。"
        }
        val recent = stats.abnormalRecords.take(3)
        if (recent.isNotEmpty()) {
            val items = recent.joinToString("；") { record ->
                "${formatAnalyticsMinute(record.recordedAt)} ${record.deviceName}（${record.location}），备注：${summarizeNote(record.note, 28)}"
            }
            lines += "最近的异常记录：$items。"
        }
        val rest = stats.highFrequencyDevices.drop(3)
        if (rest.isNotEmpty()) {
            lines += "其余 ${rest.size} 台设备在统计周期内也出现过异常，建议在下次巡检时复核备注与照片。"
        }
        return lines.joinToString("\n")
    }

    /** 下周巡检建议：基于异常率最高的实验室、高频异常设备、设备档案状态给出。 */
    fun suggestions(stats: InspectionStats, devices: List<Device>): String {
        val o = stats.overall
        if (stats.isEmpty) {
            return "1. 建议先完成巡检任务并保存记录，再生成报告以获得可分析的数据。\n" +
                "2. 本周期暂无异常记录，无需安排异常复查；保持常规巡检节奏即可。"
        }
        val tips = ArrayList<String>()
        val topLab = stats.labsByAbnormalRate.firstOrNull { it.abnormal > 0 }
        if (topLab != null) {
            tips += "优先复查 ${topLab.lab}：异常率 ${formatPercent(topLab.abnormalRate)}（异常 ${topLab.abnormal} 次 / 巡检 ${topLab.total} 次），建议下周安排一次专项复检，核对异常设备与备注。"
        } else {
            tips += "各实验室异常率均为 0，建议下周按常规计划完成全部设备的巡检，并保持备注与照片记录完整。"
        }
        val high = stats.highFrequencyDevices
        if (high.isNotEmpty()) {
            val repeated = high.filter { it.abnormal >= 2 }
            if (repeated.isNotEmpty()) {
                tips += "对反复异常的设备安排复检或维修：${repeated.joinToString("、") { "${it.name}（异常 ${it.abnormal} 次）" }}。"
            }
            val single = high.filter { it.abnormal == 1 }
            if (single.isNotEmpty()) {
                tips += "对出现过 1 次异常的设备在下次巡检时重点复核：${single.joinToString("、") { it.name }}。"
            }
        }
        val archive = abnormalArchiveDevices(devices)
        if (archive.isNotEmpty()) {
            tips += "设备档案中标记为${archive.joinToString("、") { "${deviceStatusLabel(it.status)}（${it.name}，${it.code}）" }}，" +
                "建议下周优先安排检查（档案状态来自设备档案，不属于巡检统计）。"
        } else {
            tips += "设备档案中当前没有故障待修或维修保养中的设备，可结合本周期异常记录安排例行复查。"
        }
        tips += "当前版本未接入独立维修工单数据，异常记录不等同于未解决维修工单；现场发现的问题建议线下登记并跟踪处理结果。"
        return tips.mapIndexed { index, tip -> "${index + 1}. $tip" }.joinToString("\n")
    }
}

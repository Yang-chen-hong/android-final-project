package com.example.inspectionlab4

/**
 * AI 巡检助手引擎：把「受控自然语言问题」变成真实数据查询与 AI 分析。
 *
 * 处理流程（每一步都由代码控制，大模型不接触数据库、不执行 SQL、不改任何记录）：
 * 1. [parseAssistantQuestion] 识别意图与时间范围（规则式，可控）；
 * 2. [computeInspectionStats] 过滤本机 Room 中的真实巡检记录并计算统计指标；
 * 3. 用代码拼出「客观结论 + 统计卡片」；
 * 4. 把代码算好的统计文本交给可插拔的 [AiNarrator]（大模型）做解释、总结与建议，
 *    大模型未接入/失败/超时时自动降级为本地规则分析；
 * 5. 报告模式额外生成 [AnalysisReport]，供页面展示与 PDF / Excel 导出。
 */

internal enum class MetricTone { NEUTRAL, PRIMARY, SUCCESS, WARNING, DANGER }

internal data class MetricItem(
    val label: String,
    val value: String,
    val unit: String = "",
    val tone: MetricTone = MetricTone.NEUTRAL,
)

internal data class StatRow(
    val rank: String?,
    val title: String,
    val subtitle: String,
    val value: String,
    val highlighted: Boolean = false,
)

/** 统计结果卡片：全部数字来自 [computeInspectionStats] 的真实统计。 */
internal data class StatsCardData(
    val title: String,
    val scope: String,
    val metrics: List<MetricItem>,
    val rows: List<StatRow> = emptyList(),
    val empty: Boolean = false,
    val emptyText: String = "",
    val footnote: String? = null,
)

/** 一次问答的完整结果：客观结论（代码）+ 统计卡片（代码）+ AI 分析/建议（大模型或本地规则）。 */
internal data class AssistantAnswer(
    val question: String,
    val intent: AssistantIntent,
    val objectiveText: String,
    val statsCard: StatsCardData?,
    val stats: InspectionStats?,
    val analysis: String?,
    val analysisSource: NarrativeSource?,
    val sourceNote: String,
    /** 仅报告模式非空。 */
    val report: AnalysisReport?,
)

/** 助手问答的数据来源说明（与报告内的口径说明保持一致）。 */
internal const val CHAT_SOURCE_NOTE: String =
    "数据来源：本机 Room 数据库中的真实巡检记录（inspection_records）与设备档案（devices），由本地 Kotlin 代码实时统计；" +
        "异常判定口径与历史记录页「异常」筛选一致（优先 isAbnormal，旧记录为空时按备注关键词推断），" +
        "设备归属优先按 deviceId 关联，旧记录按「设备名称 + 实验室位置前缀」兼容匹配。" +
        "统计卡片与客观结论中的数字均为代码计算结果「AI 只负责解释、总结与建议，不参与计算」；" +
        "异常记录不等同于未解决维修工单。"

private const val EMPTY_DATA_ANALYSIS = "统计周期内暂无巡检记录（暂无数据），无法给出基于数据的分析建议；建议先完成巡检并保存记录后再提问，或换一个时间范围。"
private const val AI_UNAVAILABLE_SUFFIX = "\n\n（大模型服务当前未接入或暂不可用，以上为本地规则分析。）"

internal class AssistantEngine(
    private val narrator: AiNarrator? = BackendAiNarrator(),
) {
    /** 回答一个自然语言问题。只读：不写数据库、不修改任何记录、不拼接 SQL。 */
    suspend fun answer(
        question: String,
        records: List<InspectionRecord>,
        devices: List<Device>,
        now: Long = System.currentTimeMillis(),
    ): AssistantAnswer {
        val q = question.trim()
        val intent = parseAssistantQuestion(q, devices, now)
        if (intent is AssistantIntent.Unknown) {
            return AssistantAnswer(
                question = q,
                intent = intent,
                objectiveText = "抱歉，我暂时没有识别这个问题。\n${AssistantQuickQuestions.capabilityHint}",
                statsCard = null,
                stats = null,
                analysis = null,
                analysisSource = null,
                sourceNote = "提示：我只基于本机真实巡检数据回答受控问题，不会编造数据、不执行任意 SQL，也不会修改或删除任何巡检记录。你可以点击快捷问题，或换一种说法再问。",
                report = null,
            )
        }
        val stats = computeInspectionStats(records, devices, intent.windowOrAll(now), now)
        if (intent is AssistantIntent.GenerateReport) {
            val report = buildReport(q, intent, stats, devices, now)
            return AssistantAnswer(
                question = q,
                intent = intent,
                objectiveText = reportSummaryText(report),
                statsCard = null,
                stats = stats,
                analysis = null,
                analysisSource = report.analysisSource,
                sourceNote = REPORT_SOURCE_NOTE,
                report = report,
            )
        }
        val built = buildChat(intent, stats, devices, now)
        var analysis: String = built.localAnalysis
        var source: NarrativeSource = NarrativeSource.LOCAL_RULE
        if (built.askAi && narrator != null) {
            val statsText = buildStatsPromptText(intent.label, stats, devices, built.focusLines)
            val aiText = try {
                narrator.chatAnalysis(q, intent.label, statsText)
            } catch (_: Exception) {
                null
            }
            if (!aiText.isNullOrBlank()) {
                analysis = aiText.trim()
                source = NarrativeSource.LARGE_MODEL
            } else {
                analysis = analysis.trim() + AI_UNAVAILABLE_SUFFIX
            }
        }
        return AssistantAnswer(
            question = q,
            intent = intent,
            objectiveText = built.objectiveText,
            statsCard = built.statsCard,
            stats = stats,
            analysis = analysis,
            analysisSource = source,
            sourceNote = CHAT_SOURCE_NOTE,
            report = null,
        )
    }

    private suspend fun buildReport(
        question: String,
        intent: AssistantIntent.GenerateReport,
        stats: InspectionStats,
        devices: List<Device>,
        now: Long,
    ): AnalysisReport {
        var analysis = LocalReportNarrator.analysis(stats)
        var suggestions = LocalReportNarrator.suggestions(stats, devices)
        var source = NarrativeSource.LOCAL_RULE
        // 空数据时不调用大模型，避免模型在无数据时编造内容。
        if (narrator != null && !stats.isEmpty) {
            val prompt = buildStatsPromptText(intent.label, stats, devices)
            val narrative = try {
                narrator.reportNarrative(question, prompt)
            } catch (_: Exception) {
                null
            }
            if (narrative != null && narrative.analysis.isNotBlank() && narrative.suggestions.isNotBlank()) {
                analysis = narrative.analysis.trim()
                suggestions = narrative.suggestions.trim()
                source = NarrativeSource.LARGE_MODEL
            }
        }
        return AnalysisReport(
            title = "校园设备巡检报告 · ${stats.window.label}",
            generatedAt = now,
            window = stats.window,
            stats = stats,
            analysis = analysis,
            suggestions = suggestions,
            analysisSource = source,
            deviceReminder = deviceArchiveReminderText(devices),
        )
    }

    private fun reportSummaryText(report: AnalysisReport): String {
        val o = report.stats.overall
        val prefix = if (report.stats.isEmpty) {
            "已生成「${report.title}」：统计周期（${report.window.rangeLabel}）内暂无巡检记录（暂无数据），报告中的统计项均为 0 或「暂无数据」。"
        } else {
            "已基于本机真实巡检记录生成「${report.title}」：统计周期 ${report.window.rangeLabel}，" +
                "共巡检 ${o.total} 次（正常 ${o.normal} 次、异常 ${o.abnormal} 次，异常率 ${formatPercent(o.abnormalRate)}），" +
                "涉及 ${o.deviceCount} 台设备、${report.stats.labsByCount.size} 个有记录的实验室。"
        }
        return "$prefix\n点击下方「查看 / 导出巡检报告」可查看完整报告，并保存或分享 PDF、Excel 文件。"
    }

    // ---------------- 各意图的「客观结论 + 统计卡片 + 本地规则分析」 ----------------

    private data class ChatBuild(
        val objectiveText: String,
        val statsCard: StatsCardData?,
        val localAnalysis: String,
        val focusLines: List<String> = emptyList(),
        val askAi: Boolean = false,
    )

    private fun buildChat(
        intent: AssistantIntent,
        stats: InspectionStats,
        devices: List<Device>,
        now: Long,
    ): ChatBuild = when (intent) {
        is AssistantIntent.LabAbnormalRateRank -> labAbnormalRank(stats)
        is AssistantIntent.LabInspectionCountRank -> labCountRank(stats)
        is AssistantIntent.AbnormalCount -> abnormalCount(stats)
        is AssistantIntent.HighFrequencyDevices -> highFrequencyDevices(stats)
        is AssistantIntent.Summary -> summary(stats)
        is AssistantIntent.LabStats -> labStats(intent.labQuery, stats, devices)
        is AssistantIntent.DeviceHistory -> deviceHistory(intent.deviceQuery, stats, devices)
        is AssistantIntent.GenerateReport -> ChatBuild(
            objectiveText = "",
            statsCard = null,
            localAnalysis = LocalReportNarrator.analysis(stats),
        )
        AssistantIntent.Unknown -> ChatBuild("", null, "")
    }

    private fun labAbnormalRank(stats: InspectionStats): ChatBuild {
        val scope = scopeText(stats)
        if (stats.isEmpty) {
            return ChatBuild(
                objectiveText = "统计周期（$scope）内暂无巡检记录（暂无数据），无法计算实验室异常率。",
                statsCard = StatsCardData(
                    title = "实验室异常率排名",
                    scope = scope,
                    metrics = zeroMetrics(),
                    empty = true,
                    emptyText = "统计周期内暂无巡检记录（暂无数据）。",
                    footnote = "异常率 = 异常巡检记录数 ÷ 总巡检记录数 × 100%，分母为 0 时显示暂无数据。",
                ),
                localAnalysis = EMPTY_DATA_ANALYSIS,
            )
        }
        val o = stats.overall
        val top = stats.labsByAbnormalRate.first()
        val rows = stats.labsByAbnormalRate.take(5).mapIndexed { index, lab ->
            StatRow(
                rank = "${index + 1}",
                title = lab.lab,
                subtitle = "巡检 ${lab.total} 次 · 正常 ${lab.normal} 次 · 异常 ${lab.abnormal} 次",
                value = formatPercent(lab.abnormalRate),
                highlighted = index == 0 && lab.abnormal > 0,
            )
        }
        val footnote = if (stats.labsByAbnormalRate.size > 5) {
            "共 ${stats.labsByAbnormalRate.size} 个有记录的实验室，仅展示异常率最高的前 5 个；完整数据可生成报告查看。"
        } else {
            "共 ${stats.labsByAbnormalRate.size} 个有记录的实验室，按异常率从高到低排列。"
        }
        val conclusion = if (top.abnormal > 0) {
            "按异常率从高到低，异常率最高的是 ${top.lab}，异常率 ${formatPercent(top.abnormalRate)}（异常 ${top.abnormal} 次 / 巡检 ${top.total} 次）。"
        } else {
            "各实验室均未出现异常记录（异常率 0.0%），其中巡检次数最多的是 ${top.lab}（巡检 ${top.total} 次）。"
        }
        val local = if (o.abnormal == 0) {
            "统计周期内各实验室均未出现异常记录，设备运行整体平稳；建议保持现有巡检频率，继续完整记录备注与照片，便于后续趋势对比。"
        } else {
            val relation = if ((top.abnormalRate ?: 0.0) > (o.abnormalRate ?: 0.0) + 1e-9) {
                "高于总体异常率 ${formatPercent(o.abnormalRate)}"
            } else {
                "与总体异常率 ${formatPercent(o.abnormalRate)} 持平"
            }
            val second = stats.labsByAbnormalRate.getOrNull(1)?.takeIf { it.abnormal > 0 }
            val topDevice = stats.highFrequencyDevices.firstOrNull()
            buildString {
                append("建议优先关注 ${top.lab}：该实验室统计周期内巡检 ${top.total} 次、异常 ${top.abnormal} 次，异常率 ${formatPercent(top.abnormalRate)}，$relation。")
                if (second != null) {
                    append("其次关注 ${second.lab}（异常 ${second.abnormal} 次 / 巡检 ${second.total} 次，异常率 ${formatPercent(second.abnormalRate)}）。")
                }
                if (topDevice != null) {
                    append("可结合异常记录明细核对原因，并优先复查高频异常设备 ${topDevice.name}（异常 ${topDevice.abnormal} 次）。")
                }
            }
        }
        return ChatBuild(
            objectiveText = "统计周期（$scope）内共巡检 ${o.total} 次、异常 ${o.abnormal} 次，总体异常率 ${formatPercent(o.abnormalRate)}。$conclusion",
            statsCard = StatsCardData(
                title = "实验室异常率排名",
                scope = scope,
                metrics = overallMetrics(stats),
                rows = rows,
                footnote = footnote,
            ),
            localAnalysis = local,
            askAi = true,
        )
    }

    private fun labCountRank(stats: InspectionStats): ChatBuild {
        val scope = scopeText(stats)
        if (stats.isEmpty) {
            return ChatBuild(
                objectiveText = "统计周期（$scope）内暂无巡检记录（暂无数据），无法统计实验室巡检次数。",
                statsCard = StatsCardData(
                    title = "实验室巡检次数排名",
                    scope = scope,
                    metrics = zeroMetrics(),
                    empty = true,
                    emptyText = "统计周期内暂无巡检记录（暂无数据）。",
                    footnote = "巡检次数按巡检记录条数统计，同一实验室多条记录分别计数。",
                ),
                localAnalysis = EMPTY_DATA_ANALYSIS,
            )
        }
        val o = stats.overall
        val top = stats.labsByCount.first()
        val last = stats.labsByCount.last()
        val rows = stats.labsByCount.take(5).mapIndexed { index, lab ->
            StatRow(
                rank = "${index + 1}",
                title = lab.lab,
                subtitle = "正常 ${lab.normal} 次 · 异常 ${lab.abnormal} 次 · 异常率 ${formatPercent(lab.abnormalRate)}",
                value = "巡检 ${lab.total} 次",
                highlighted = index == 0,
            )
        }
        val footnote = if (stats.labsByCount.size > 5) {
            "共 ${stats.labsByCount.size} 个有记录的实验室，仅展示巡检次数最多的前 5 个；完整数据可生成报告查看。"
        } else {
            "共 ${stats.labsByCount.size} 个有记录的实验室，按巡检次数从高到低排列。"
        }
        val local = if (stats.labsByCount.size == 1) {
            "统计周期内仅有 ${top.lab} 有巡检记录（${top.total} 次）；建议关注其他实验室是否也需要安排巡检，并结合该实验室异常率 ${formatPercent(top.abnormalRate)} 判断是否需要复查。"
        } else {
            "巡检次数最多的是 ${top.lab}（${top.total} 次），巡检次数最少的是 ${last.lab}（${last.total} 次）。" +
                "建议在巡检覆盖较少的实验室适当增加巡检频次，并结合各实验室异常率安排复查。"
        }
        return ChatBuild(
            objectiveText = "统计周期（$scope）内共巡检 ${o.total} 次，涉及 ${stats.labsByCount.size} 个有记录的实验室。" +
                "按巡检次数从高到低，巡检次数最多的是 ${top.lab}，共 ${top.total} 次（正常 ${top.normal} 次、异常 ${top.abnormal} 次，异常率 ${formatPercent(top.abnormalRate)}）。",
            statsCard = StatsCardData(
                title = "实验室巡检次数排名",
                scope = scope,
                metrics = overallMetrics(stats),
                rows = rows,
                footnote = footnote,
            ),
            localAnalysis = local,
            askAi = true,
        )
    }

    private fun abnormalCount(stats: InspectionStats): ChatBuild {
        val scope = scopeText(stats)
        if (stats.isEmpty) {
            return ChatBuild(
                objectiveText = "统计周期（$scope）内暂无巡检记录（暂无数据），无法统计异常记录数。",
                statsCard = StatsCardData(
                    title = "异常巡检记录统计",
                    scope = scope,
                    metrics = zeroMetrics(),
                    empty = true,
                    emptyText = "统计周期内暂无巡检记录（暂无数据）。",
                    footnote = "异常判定口径与历史记录页「异常」筛选一致。",
                ),
                localAnalysis = EMPTY_DATA_ANALYSIS,
            )
        }
        val o = stats.overall
        val recent = stats.abnormalRecords.take(3)
        val rows = recent.map { record ->
            StatRow(
                rank = null,
                title = record.deviceName,
                subtitle = "${formatAnalyticsDateTime(record.recordedAt)} · ${record.location.ifBlank { "未填写位置" }}",
                value = "异常",
                highlighted = true,
            )
        }
        val footnote = if (o.abnormal == 0) {
            "统计周期内未出现异常巡检记录。"
        } else {
            "展示最近 ${rows.size} 条异常记录（按巡检时间倒序），记录总数为 ${o.abnormal} 条。"
        }
        val local = if (o.abnormal == 0) {
            "统计周期内没有异常记录，整体运行平稳；建议保持现有巡检频率，并完整记录备注与照片，便于后续对比。"
        } else {
            val devicesPart = stats.highFrequencyDevices.take(3).joinToString("、") { "${it.name}（${it.abnormal} 次）" }
            val latest = stats.abnormalRecords.first()
            "异常记录共 ${o.abnormal} 条，来自 ${stats.highFrequencyDevices.size} 台设备，其中 $devicesPart 出现次数最多；" +
                "最近一条异常记录是 ${formatAnalyticsMinute(latest.recordedAt)} 的 ${latest.deviceName}（备注：${summarizeNote(latest.note, 24)}）。" +
                "建议核对这些记录的备注与照片，确认异常原因，并在下次巡检中重点复查。"
        }
        return ChatBuild(
            objectiveText = "统计周期（$scope）内共巡检 ${o.total} 次，其中异常巡检 ${o.abnormal} 次、正常巡检 ${o.normal} 次，异常率 ${formatPercent(o.abnormalRate)}。",
            statsCard = StatsCardData(
                title = "异常巡检记录统计",
                scope = scope,
                metrics = listOf(
                    MetricItem("异常记录", "${o.abnormal}", "条", if (o.abnormal > 0) MetricTone.DANGER else MetricTone.NEUTRAL),
                    MetricItem("总巡检", "${o.total}", "次", MetricTone.PRIMARY),
                    MetricItem("正常巡检", "${o.normal}", "次", MetricTone.SUCCESS),
                    MetricItem("异常率", formatPercent(o.abnormalRate), "", if (o.abnormal > 0) MetricTone.WARNING else MetricTone.NEUTRAL),
                ),
                rows = rows,
                footnote = footnote,
            ),
            localAnalysis = local,
            askAi = true,
        )
    }

    private fun highFrequencyDevices(stats: InspectionStats): ChatBuild {
        val scope = scopeText(stats)
        if (stats.isEmpty) {
            return ChatBuild(
                objectiveText = "统计周期（$scope）内暂无巡检记录（暂无数据），无法统计设备异常次数。",
                statsCard = StatsCardData(
                    title = "高频异常设备排名",
                    scope = scope,
                    metrics = zeroMetrics(),
                    empty = true,
                    emptyText = "统计周期内暂无巡检记录（暂无数据）。",
                    footnote = "设备归属优先按 deviceId 关联，旧记录按「设备名称 + 实验室位置前缀」兼容匹配。",
                ),
                localAnalysis = EMPTY_DATA_ANALYSIS,
            )
        }
        val o = stats.overall
        val high = stats.highFrequencyDevices
        if (high.isEmpty()) {
            return ChatBuild(
                objectiveText = "统计周期（$scope）内共巡检 ${o.total} 次、涉及 ${o.deviceCount} 台设备，未出现异常巡检记录，没有高频异常设备。",
                statsCard = StatsCardData(
                    title = "高频异常设备排名",
                    scope = scope,
                    metrics = listOf(
                        MetricItem("涉及设备", "${o.deviceCount}", "台", MetricTone.PRIMARY),
                        MetricItem("有异常设备", "0", "台", MetricTone.NEUTRAL),
                        MetricItem("异常记录", "${o.abnormal}", "条", MetricTone.NEUTRAL),
                        MetricItem("总体异常率", formatPercent(o.abnormalRate), "", MetricTone.NEUTRAL),
                    ),
                    rows = emptyList(),
                    footnote = "统计周期内没有异常巡检记录，暂无高频异常设备。",
                ),
                localAnalysis = "统计周期内没有设备出现异常记录，各设备运行平稳；建议保持常规巡检，并继续完整记录备注与照片。",
                askAi = true,
            )
        }
        val rows = high.take(5).mapIndexed { index, device ->
            StatRow(
                rank = "${index + 1}",
                title = device.name,
                subtitle = "编号 ${device.code} · ${device.lab} · 巡检 ${device.total} 次",
                value = "异常 ${device.abnormal} 次",
                highlighted = index == 0,
            )
        }
        val footnote = if (high.size > 5) {
            "共 ${high.size} 台设备出现过异常，仅展示异常次数最多的前 5 台；完整名单可生成报告查看。"
        } else {
            "共 ${high.size} 台设备出现过异常，按异常次数从高到低排列。"
        }
        val top3 = high.take(3).joinToString("；") { "${it.name}（异常 ${it.abnormal} 次 / 巡检 ${it.total} 次）" }
        val repeated = high.filter { it.abnormal >= 2 }
        val single = high.filter { it.abnormal == 1 }
        val local = buildString {
            append("建议把 ${high.take(3).joinToString("、") { "${it.name}（异常 ${it.abnormal} 次）" }} 列为下次巡检的重点复查对象。")
            if (repeated.isNotEmpty()) {
                append("异常次数 ≥ 2 的设备（${repeated.joinToString("、") { it.name }}）建议安排复检或维修；")
            }
            if (single.isNotEmpty()) {
                append("仅出现 1 次异常的设备（${single.joinToString("、") { it.name }}）建议核对备注与照片，确认是否为偶发情况。")
            }
        }
        return ChatBuild(
            objectiveText = "统计周期（$scope）内共巡检 ${o.total} 次、涉及 ${o.deviceCount} 台设备，其中 ${high.size} 台设备出现过异常。" +
                "异常次数最多的是 $top3。",
            statsCard = StatsCardData(
                title = "高频异常设备排名",
                scope = scope,
                metrics = listOf(
                    MetricItem("涉及设备", "${o.deviceCount}", "台", MetricTone.PRIMARY),
                    MetricItem("有异常设备", "${high.size}", "台", MetricTone.DANGER),
                    MetricItem("异常记录", "${o.abnormal}", "条", MetricTone.WARNING),
                    MetricItem("总体异常率", formatPercent(o.abnormalRate), "", MetricTone.NEUTRAL),
                ),
                rows = rows,
                footnote = footnote,
            ),
            localAnalysis = local,
            askAi = true,
        )
    }

    private fun summary(stats: InspectionStats): ChatBuild {
        val scope = scopeText(stats)
        if (stats.isEmpty) {
            return ChatBuild(
                objectiveText = "统计周期（$scope）内暂无巡检记录（暂无数据），无法生成本周期的巡检情况总结。",
                statsCard = StatsCardData(
                    title = "巡检情况总结",
                    scope = scope,
                    metrics = zeroMetrics(),
                    empty = true,
                    emptyText = "统计周期内暂无巡检记录（暂无数据）。",
                    footnote = "可换一个更长的时间范围后重新提问。",
                ),
                localAnalysis = EMPTY_DATA_ANALYSIS,
            )
        }
        val o = stats.overall
        val topLab = stats.labsByAbnormalRate.firstOrNull { it.abnormal > 0 }
        val topDevice = stats.highFrequencyDevices.firstOrNull()
        val objective = if (o.abnormal > 0 && topLab != null) {
            "统计周期（$scope）内共完成 ${o.total} 次巡检（正常 ${o.normal} 次、异常 ${o.abnormal} 次），总体异常率 ${formatPercent(o.abnormalRate)}，" +
                "涉及 ${o.deviceCount} 台设备、${stats.labsByCount.size} 个有记录的实验室。" +
                "异常率最高的实验室是 ${topLab.lab}（${formatPercent(topLab.abnormalRate)}）" +
                (topDevice?.let { "，异常次数最多的设备是 ${it.name}（异常 ${it.abnormal} 次）" } ?: "") + "。"
        } else {
            "统计周期（$scope）内共完成 ${o.total} 次巡检（正常 ${o.normal} 次、异常 ${o.abnormal} 次），总体异常率 ${formatPercent(o.abnormalRate)}，" +
                "涉及 ${o.deviceCount} 台设备、${stats.labsByCount.size} 个有记录的实验室。统计周期内未出现异常巡检记录，设备运行整体平稳。"
        }
        val rows = stats.labsByAbnormalRate.take(3).mapIndexed { index, lab ->
            StatRow(
                rank = "${index + 1}",
                title = lab.lab,
                subtitle = "巡检 ${lab.total} 次 · 异常 ${lab.abnormal} 次",
                value = formatPercent(lab.abnormalRate),
                highlighted = index == 0 && lab.abnormal > 0,
            )
        }
        val local = if (o.abnormal == 0) {
            "统计周期内无异常记录，整体运行平稳；建议保持现有巡检覆盖，并关注设备档案中故障待修或维修保养中的设备。"
        } else {
            val labPart = topLab?.let { "优先复查 ${it.lab}（异常率 ${formatPercent(it.abnormalRate)}，异常 ${it.abnormal} 次 / 巡检 ${it.total} 次）" } ?: ""
            val devicePart = topDevice?.let { "对 ${it.name}（异常 ${it.abnormal} 次）安排复检" } ?: ""
            val joined = listOf(labPart, devicePart).filter { it.isNotEmpty() }.joinToString("；")
            "建议$joined；同时核对异常记录的备注与照片，并在下次巡检中重点复核出现异常的设备。"
        }
        return ChatBuild(
            objectiveText = objective,
            statsCard = StatsCardData(
                title = "巡检情况总结",
                scope = scope,
                metrics = overallMetrics(stats),
                rows = rows,
                footnote = "展示异常率最高的前 3 个实验室（共 ${stats.labsByCount.size} 个有记录的实验室）；异常率 = 异常巡检记录数 ÷ 总巡检记录数 × 100%。",
            ),
            localAnalysis = local,
            askAi = true,
        )
    }

    private fun labStats(query: String, stats: InspectionStats, devices: List<Device>): ChatBuild {
        val scope = scopeText(stats)
        val labRecord = findLabInStats(stats, query)
        if (labRecord != null) {
            val labDevices = stats.devices.filter { it.lab == labRecord.lab }
            val topDevice = labDevices.firstOrNull { it.abnormal > 0 }
            val objective = "统计周期（$scope）内 ${labRecord.lab} 共巡检 ${labRecord.total} 次（正常 ${labRecord.normal} 次、异常 ${labRecord.abnormal} 次），" +
                "异常率 ${formatPercent(labRecord.abnormalRate)}；共涉及 ${labDevices.size} 台设备。" +
                if (topDevice != null) {
                    "其中异常次数最多的是 ${topDevice.name}（异常 ${topDevice.abnormal} 次 / 巡检 ${topDevice.total} 次）。"
                } else {
                    "该实验室统计周期内未出现异常记录。"
                }
            val rows = labDevices.take(5).mapIndexed { index, device ->
                StatRow(
                    rank = "${index + 1}",
                    title = device.name,
                    subtitle = "编号 ${device.code} · 巡检 ${device.total} 次",
                    value = "异常 ${device.abnormal} 次",
                    highlighted = index == 0 && device.abnormal > 0,
                )
            }
            val abnormalDevices = labDevices.filter { it.abnormal > 0 }
            val local = if (abnormalDevices.isEmpty()) {
                "该实验室统计周期内未出现异常，整体状态良好；建议保持现有巡检节奏，并继续完整记录备注与照片。"
            } else {
                val names = abnormalDevices.take(3).joinToString("、") { "${it.name}（异常 ${it.abnormal} 次 / 巡检 ${it.total} 次）" }
                "建议重点关注 $names；核对异常记录的备注与照片，并在下次巡检时安排复查。"
            }
            val focusLines = buildList {
                if (labRecord.abnormal > 0 && labRecord.prefix.isNotBlank()) {
                    add("实验室 ${labRecord.lab} 的异常记录（按时间倒序，最多 8 条）：")
                    val labAbnormal = stats.abnormalRecords.filter { it.location.startsWith(labRecord.prefix) }
                    if (labAbnormal.isEmpty()) {
                        add("（统计周期内没有可归属到该实验室位置的异常记录明细）")
                    } else {
                        labAbnormal.take(8).forEach { r ->
                            add("- ${formatAnalyticsDateTime(r.recordedAt)}｜设备：${r.deviceName}｜位置：${r.location}｜备注：${summarizeNote(r.note, 50)}")
                        }
                    }
                }
                add("实验室 ${labRecord.lab} 的设备巡检明细：")
                labDevices.forEach { d ->
                    add("- ${d.name}（${d.code}）：巡检 ${d.total} 次，异常 ${d.abnormal} 次，最近巡检 ${formatAnalyticsMinute(d.lastRecordedAt)}")
                }
            }
            return ChatBuild(
                objectiveText = objective,
                statsCard = StatsCardData(
                    title = "实验室巡检情况 · ${labRecord.lab}",
                    scope = scope,
                    metrics = listOf(
                        MetricItem("巡检次数", "${labRecord.total}", "次", MetricTone.PRIMARY),
                        MetricItem("正常", "${labRecord.normal}", "次", MetricTone.SUCCESS),
                        MetricItem("异常", "${labRecord.abnormal}", "次", if (labRecord.abnormal > 0) MetricTone.DANGER else MetricTone.NEUTRAL),
                        MetricItem("异常率", formatPercent(labRecord.abnormalRate), "", if (labRecord.abnormal > 0) MetricTone.WARNING else MetricTone.NEUTRAL),
                    ),
                    rows = rows,
                    footnote = if (labDevices.size > 5) {
                        "共涉及 ${labDevices.size} 台设备，按异常次数降序展示前 5 台；设备归属优先按 deviceId、旧记录按「设备名称 + 位置前缀」匹配。"
                    } else {
                        "共涉及 ${labDevices.size} 台设备，按异常次数降序排列；设备归属优先按 deviceId、旧记录按「设备名称 + 位置前缀」匹配。"
                    },
                ),
                localAnalysis = local,
                focusLines = focusLines,
                askAi = true,
            )
        }
        val labelPair = findLabLabelInDevices(devices, query)
        if (labelPair != null) {
            val labName = labelPair.second
            return ChatBuild(
                objectiveText = "$labName 在统计周期（$scope）内暂无巡检记录（暂无数据），无法计算巡检次数与异常率。",
                statsCard = StatsCardData(
                    title = "实验室巡检情况 · $labName",
                    scope = scope,
                    metrics = listOf(
                        MetricItem("巡检次数", "0", "次", MetricTone.NEUTRAL),
                        MetricItem("正常", "0", "次", MetricTone.NEUTRAL),
                        MetricItem("异常", "0", "次", MetricTone.NEUTRAL),
                        MetricItem("异常率", "暂无数据", "", MetricTone.NEUTRAL),
                    ),
                    empty = true,
                    emptyText = "该实验室在统计周期内暂无巡检记录（暂无数据）。",
                    footnote = "设备档案中有该实验室的设备，但所选时间范围内没有巡检记录；可换一个更长的时间范围，或先完成该实验室的巡检。",
                ),
                localAnalysis = "该实验室在所选时间范围内没有巡检记录，暂无数据可供分析；建议先完成巡检并保存记录，或换一个更长的时间范围后重新提问。",
            )
        }
        val known = stats.labsByCount.joinToString("、") { it.lab }.ifEmpty { "暂无" }
        val archive = devices.map { it.lab }.distinct().joinToString("、").ifEmpty { "暂无" }
        return ChatBuild(
            objectiveText = "没有找到与「$query」匹配的实验室。\n统计周期内有巡检记录的实验室：$known；设备档案中的实验室：$archive。\n请换一个实验室编号或名称（例如 A203、A204 电气实训室）再试。",
            statsCard = null,
            localAnalysis = "请确认实验室名称或编号后重新提问；如果不确定，可以在「设备档案」中查看各实验室的设备。",
        )
    }

    private fun deviceHistory(query: String, stats: InspectionStats, devices: List<Device>): ChatBuild {
        val scope = scopeText(stats)
        val matches = findDevicesByQuery(devices, query)
        if (matches.size > 1) {
            val rows = matches.map { device ->
                val stat = stats.devices.firstOrNull { it.deviceId == device.id }
                StatRow(
                    rank = null,
                    title = device.name,
                    subtitle = "编号 ${device.code} · ${device.lab}",
                    value = if (stat != null) "巡检 ${stat.total} 次 · 异常 ${stat.abnormal} 次" else "统计周期内无记录",
                )
            }
            val totalSum = matches.sumOf { d -> stats.devices.firstOrNull { it.deviceId == d.id }?.total ?: 0 }
            val abnormalSum = matches.sumOf { d -> stats.devices.firstOrNull { it.deviceId == d.id }?.abnormal ?: 0 }
            val withData = matches.count { d -> stats.devices.any { it.deviceId == d.id } }
            return ChatBuild(
                objectiveText = "关键词「$query」匹配到 ${matches.size} 台设备：${matches.joinToString("、") { "${it.name}（${it.code}）" }}。\n" +
                    "请补充更完整的设备名称或直接使用设备编号（如 ${matches.first().code}）重新提问。",
                statsCard = StatsCardData(
                    title = "匹配到多台设备",
                    scope = scope,
                    metrics = listOf(
                        MetricItem("匹配设备", "${matches.size}", "台", MetricTone.PRIMARY),
                        MetricItem("有记录设备", "$withData", "台", MetricTone.NEUTRAL),
                        MetricItem("巡检合计", "$totalSum", "次", MetricTone.SUCCESS),
                        MetricItem("异常合计", "$abnormalSum", "次", if (abnormalSum > 0) MetricTone.DANGER else MetricTone.NEUTRAL),
                    ),
                    rows = rows,
                    footnote = "为避免把不同设备的数据混在一起，本次没有自动选择其中一台；请用完整设备名称或编号重新提问。",
                ),
                localAnalysis = "关键词匹配到多台设备，本次没有生成分析建议；请用完整设备名称或设备编号重新提问。",
            )
        }
        if (matches.size == 1) {
            val device = matches.first()
            val deviceRecords = stats.records.filter { recordMatchesDevice(it, device) }.sortedByDescending { it.recordedAt }
            val total = deviceRecords.size
            val abnormal = deviceRecords.count { it.isIssue() }
            val normal = total - abnormal
            val rate = if (total == 0) null else abnormal.toDouble() / total
            val deviceStat = stats.devices.firstOrNull { it.deviceId == device.id }
            if (total == 0) {
                return ChatBuild(
                    objectiveText = "设备「${device.name}」（${device.code}，${device.lab}）在统计周期（$scope）内暂无巡检记录（暂无数据）。" +
                        "设备档案状态：${deviceStatusLabel(device.status)}，使用年限 ${device.serviceYears} 年。",
                    statsCard = StatsCardData(
                        title = "设备巡检历史 · ${device.name}",
                        scope = scope,
                        metrics = listOf(
                            MetricItem("巡检次数", "0", "次", MetricTone.NEUTRAL),
                            MetricItem("正常", "0", "次", MetricTone.NEUTRAL),
                            MetricItem("异常", "0", "次", MetricTone.NEUTRAL),
                            MetricItem("异常率", "暂无数据", "", MetricTone.NEUTRAL),
                        ),
                        empty = true,
                        emptyText = "该设备在统计周期内暂无巡检记录（暂无数据）。",
                        footnote = "设备档案：编号 ${device.code} · ${device.lab} · ${device.location} · 使用年限 ${device.serviceYears} 年 · 当前状态 ${deviceStatusLabel(device.status)}",
                    ),
                    localAnalysis = "该设备在所选时间范围内没有巡检记录，无法分析历史趋势；可以换一个更长的时间范围（默认查询全部历史），或先完成一次巡检。",
                )
            }
            val rows = deviceRecords.take(5).map { r ->
                StatRow(
                    rank = null,
                    title = formatAnalyticsMinute(r.recordedAt),
                    subtitle = "${r.location.ifBlank { "未填写位置" }} · 巡检员 ${r.inspectorName.ifBlank { "未记录" }} · ${summarizeNote(r.note, 22)}",
                    value = if (r.isIssue()) "异常" else "正常",
                    highlighted = r.isIssue(),
                )
            }
            val lastAbnormal = deviceRecords.firstOrNull { it.isIssue() }
            val local = if (abnormal == 0) {
                "该设备统计周期内未出现异常，运行状态正常，建议保持常规巡检。"
            } else {
                "该设备在统计周期内出现 ${abnormal} 次异常（最近一次异常：${formatAnalyticsMinute(lastAbnormal?.recordedAt ?: deviceRecords.first().recordedAt)}），" +
                    "建议核对异常备注与照片并安排复检；若复检仍异常，建议登记维修并持续跟踪处理结果。"
            }
            val focusLines = buildList {
                add("设备档案：编号 ${device.code}，${device.lab}，${device.location}，使用年限 ${device.serviceYears} 年，当前状态 ${deviceStatusLabel(device.status)}；" +
                    "设备档案最近巡检时间（全部历史）：${deviceStat?.lastRecordedAt?.let { formatAnalyticsMinute(it) } ?: "暂无"}")
                add("该设备在统计周期内的巡检记录（按时间倒序，最多 10 条）：")
                deviceRecords.take(10).forEach { r ->
                    add("- ${formatAnalyticsDateTime(r.recordedAt)}｜结果：${if (r.isIssue()) "异常" else "正常"}｜位置：${r.location}｜备注：${summarizeNote(r.note, 60)}")
                }
            }
            return ChatBuild(
                objectiveText = "设备「${device.name}」（${device.code}，${device.lab}）在统计周期（$scope）内共巡检 $total 次（正常 $normal 次、异常 $abnormal 次），" +
                    "异常率 ${formatPercent(rate)}；最近一次巡检时间：${formatAnalyticsMinute(deviceRecords.first().recordedAt)}。",
                statsCard = StatsCardData(
                    title = "设备巡检历史 · ${device.name}",
                    scope = scope,
                    metrics = listOf(
                        MetricItem("巡检次数", "$total", "次", MetricTone.PRIMARY),
                        MetricItem("正常", "$normal", "次", MetricTone.SUCCESS),
                        MetricItem("异常", "$abnormal", "次", if (abnormal > 0) MetricTone.DANGER else MetricTone.NEUTRAL),
                        MetricItem("异常率", formatPercent(rate), "", if (abnormal > 0) MetricTone.WARNING else MetricTone.NEUTRAL),
                    ),
                    rows = rows,
                    footnote = if (total > 5) {
                        "共 $total 条记录，仅展示最近 5 条；分析覆盖统计周期内全部 $total 条记录。"
                    } else {
                        "共 $total 条记录，按巡检时间倒序排列；设备归属优先按 deviceId、旧记录按「设备名称 + 位置前缀」匹配。"
                    },
                ),
                localAnalysis = local,
                focusLines = focusLines,
                askAi = true,
            )
        }
        // 设备档案里没有匹配项：按巡检记录里的设备名称做兼容匹配（旧记录/未建档设备，仅统计周期内记录）。
        val legacyNames = stats.records.map { it.deviceName }.distinct().filter { it.contains(query, ignoreCase = true) }
        if (legacyNames.size == 1) {
            val name = legacyNames.first()
            val recs = stats.records.filter { it.deviceName == name }.sortedByDescending { it.recordedAt }
            val total = recs.size
            val abnormal = recs.count { it.isIssue() }
            val normal = total - abnormal
            val rate = if (total == 0) null else abnormal.toDouble() / total
            val prefix = recs.firstOrNull()?.location?.trim()?.substringBefore(' ') ?: ""
            val labDisplay = if (prefix.isBlank()) UNKNOWN_LAB else "$prefix 实验室"
            val rows = recs.take(5).map { r ->
                StatRow(
                    rank = null,
                    title = formatAnalyticsMinute(r.recordedAt),
                    subtitle = "${r.location.ifBlank { "未填写位置" }} · 巡检员 ${r.inspectorName.ifBlank { "未记录" }} · ${summarizeNote(r.note, 22)}",
                    value = if (r.isIssue()) "异常" else "正常",
                    highlighted = r.isIssue(),
                )
            }
            val local = if (abnormal == 0) {
                "该设备（未建档）在统计周期内未出现异常，运行状态正常；建议在设备档案中补充建档，便于二维码巡检与后续统计。"
            } else {
                "该设备（未建档）在统计周期内出现 ${abnormal} 次异常（最近一次异常：${formatAnalyticsMinute(recs.first { it.isIssue() }.recordedAt)}），" +
                    "建议核对备注与照片并安排复查；同时建议在设备档案中补充建档，便于后续二维码巡检与统计。"
            }
            val focusLines = buildList {
                add("设备「$name」未在设备档案中建档，仅按巡检记录中的设备名称匹配；所属实验室（按位置前缀推断）：$labDisplay")
                add("该设备的巡检记录（按时间倒序，最多 10 条）：")
                recs.take(10).forEach { r ->
                    add("- ${formatAnalyticsDateTime(r.recordedAt)}｜结果：${if (r.isIssue()) "异常" else "正常"}｜位置：${r.location}｜备注：${summarizeNote(r.note, 60)}")
                }
            }
            return ChatBuild(
                objectiveText = "设备「$name」未在设备档案中建档，按巡检记录中的设备名称匹配：统计周期（$scope）内巡检 $total 次（正常 $normal 次、异常 $abnormal 次），" +
                    "异常率 ${formatPercent(rate)}；最近一次巡检时间：${formatAnalyticsMinute(recs.first().recordedAt)}。",
                statsCard = StatsCardData(
                    title = "设备巡检历史 · $name",
                    scope = scope,
                    metrics = listOf(
                        MetricItem("巡检次数", "$total", "次", MetricTone.PRIMARY),
                        MetricItem("正常", "$normal", "次", MetricTone.SUCCESS),
                        MetricItem("异常", "$abnormal", "次", if (abnormal > 0) MetricTone.DANGER else MetricTone.NEUTRAL),
                        MetricItem("异常率", formatPercent(rate), "", if (abnormal > 0) MetricTone.WARNING else MetricTone.NEUTRAL),
                    ),
                    rows = rows,
                    footnote = "设备档案中没有名为「$name」的设备，本回答按旧巡检记录中的设备名称匹配；建议在设备档案中补充建档以获得二维码与档案信息。",
                ),
                localAnalysis = local,
                focusLines = focusLines,
                askAi = true,
            )
        }
        if (legacyNames.size > 1) {
            val rows = legacyNames.take(5).map { name ->
                val recs = stats.records.filter { it.deviceName == name }
                val ab = recs.count { it.isIssue() }
                StatRow(
                    rank = null,
                    title = name,
                    subtitle = "未建档设备 · 按巡检记录名称匹配",
                    value = "巡检 ${recs.size} 次 · 异常 $ab 次",
                )
            }
            return ChatBuild(
                objectiveText = "关键词「$query」匹配到 ${legacyNames.size} 台未建档设备：${legacyNames.joinToString("、")}。\n请补充更完整的设备名称后重新提问。",
                statsCard = StatsCardData(
                    title = "匹配到多台设备",
                    scope = scope,
                    metrics = listOf(
                        MetricItem("匹配设备", "${legacyNames.size}", "台", MetricTone.PRIMARY),
                        MetricItem("巡检合计", "${legacyNames.sumOf { n -> stats.records.count { it.deviceName == n } }}", "次", MetricTone.SUCCESS),
                        MetricItem("异常合计", "${legacyNames.sumOf { n -> stats.records.count { it.deviceName == n && it.isIssue() } }}", "次", MetricTone.DANGER),
                        MetricItem("总巡检", "${stats.overall.total}", "次", MetricTone.NEUTRAL),
                    ),
                    rows = rows,
                    footnote = "这些名称来自巡检记录，设备档案中暂无对应设备；本次没有自动选择其中一台。",
                ),
                localAnalysis = "关键词匹配到多台未建档设备，本次没有生成分析建议；请补充完整设备名称后重新提问。",
            )
        }
        val archiveNames = if (devices.isEmpty()) {
            "暂无设备档案"
        } else {
            devices.take(8).joinToString("、") { "${it.name}（${it.code}）" } + if (devices.size > 8) " 等 ${devices.size} 台" else ""
        }
        return ChatBuild(
            objectiveText = "没有找到与「$query」匹配的设备或巡检记录。设备档案中现有：$archiveNames。\n请使用设备名称或编号（如 EQ-A203-01）重新提问。",
            statsCard = null,
            localAnalysis = "请确认设备名称或编号后重新提问；如果不确定设备名称，可以在「设备档案」中查看。",
        )
    }
}

// ---------------- 引擎内部工具 ----------------

private fun scopeText(stats: InspectionStats): String = "${stats.window.label}（${stats.window.rangeLabel}）"

private fun overallMetrics(stats: InspectionStats): List<MetricItem> {
    val o = stats.overall
    return listOf(
        MetricItem("总巡检", "${o.total}", "次", MetricTone.PRIMARY),
        MetricItem("正常巡检", "${o.normal}", "次", MetricTone.SUCCESS),
        MetricItem("异常巡检", "${o.abnormal}", "次", if (o.abnormal > 0) MetricTone.DANGER else MetricTone.NEUTRAL),
        MetricItem("异常率", formatPercent(o.abnormalRate), "", if (o.abnormal > 0) MetricTone.WARNING else MetricTone.NEUTRAL),
    )
}

private fun zeroMetrics(): List<MetricItem> = listOf(
    MetricItem("总巡检", "0", "次", MetricTone.NEUTRAL),
    MetricItem("正常巡检", "0", "次", MetricTone.NEUTRAL),
    MetricItem("异常巡检", "0", "次", MetricTone.NEUTRAL),
    MetricItem("异常率", "暂无数据", "", MetricTone.NEUTRAL),
)

/** 与 [computeInspectionStats] 相同的设备归属规则：优先 deviceId，旧记录按「设备名称 + 实验室位置前缀」兼容匹配。 */
private fun recordMatchesDevice(record: InspectionRecord, device: Device): Boolean {
    if (record.deviceId != null) return record.deviceId == device.id
    val prefix = device.legacyLocationPrefix()
    return prefix.isNotEmpty() && record.deviceName == device.name && record.location.startsWith(prefix)
}

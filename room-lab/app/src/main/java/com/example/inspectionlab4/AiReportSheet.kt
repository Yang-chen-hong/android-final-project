package com.example.inspectionlab4

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 当前正在执行的报告导出动作（区分保存 / 分享，用于按钮 loading 状态）。 */
private data class ReportExportAction(val kind: ReportExportKind, val share: Boolean)

/**
 * 巡检报告全屏弹层：展示报告完整内容，并支持保存 / 分享 PDF 与 Excel。
 *
 * 报告内容（[AnalysisReport]）全部来自本机真实巡检数据；此处只负责渲染与导出，不修改任何数据。
 */
@Composable
internal fun AiReportSheet(report: AnalysisReport, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var running by remember { mutableStateOf<ReportExportAction?>(null) }
    var pendingSaveKind by remember { mutableStateOf<ReportExportKind?>(null) }
    var snack by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(snack) {
        if (snack != null) {
            delay(3200)
            snack = null
        }
    }

    fun saveToDownloads(kind: ReportExportKind) {
        if (running != null) return
        running = ReportExportAction(kind, share = false)
        scope.launch {
            val ok = try {
                withContext(Dispatchers.IO) {
                    runCatching { saveReportFileToDownloads(context, report, kind) }.getOrDefault(false)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
            running = null
            snack = if (ok) {
                "${kind.label} 已保存到「下载/InspectionReports」"
            } else {
                "${kind.label} 保存失败，请检查存储空间后重试"
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val kind = pendingSaveKind
        pendingSaveKind = null
        when {
            !granted -> snack = "未授予存储权限，无法保存${kind?.label ?: "报告"}文件"
            kind != null -> saveToDownloads(kind)
        }
    }

    fun onSaveClick(kind: ReportExportKind) {
        if (running != null) return
        // Android 10 以下写入公共「下载」目录需要存储权限；Android 10+ 通过 MediaStore 写入，无需权限
        val needsPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        if (needsPermission) {
            pendingSaveKind = kind
            permissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            saveToDownloads(kind)
        }
    }

    fun shareReport(kind: ReportExportKind) {
        if (running != null) return
        running = ReportExportAction(kind, share = true)
        scope.launch {
            val file = try {
                withContext(Dispatchers.IO) {
                    runCatching { exportReportFile(context, report, kind) }.getOrNull()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            running = null
            if (file == null || !file.isFile) {
                snack = "${kind.label} 文件生成失败，请重试"
            } else {
                val shared = runCatching {
                    shareReportFile(context, file, kind, reportExportSubject(report))
                }.getOrDefault(false)
                if (!shared) snack = "分享失败，请重试"
            }
        }
    }

    Dialog(
        onDismissRequest = { if (running == null) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(AppColors.PageBackground)
                .systemBarsPadding(),
        ) {
            Column(Modifier.fillMaxSize()) {
                AppTopBar(
                    title = "巡检报告",
                    subtitle = report.title,
                    onBack = { if (running == null) onDismiss() },
                )
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp)
                        .padding(top = 4.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ReportHeroCard(report)
                    ReportOverallCard(report)
                    ReportLabTableCard(report)
                    ReportLabRankCard(report)
                    ReportDeviceRankCard(report)
                    ReportAnalysisCard(report)
                    ReportDeviceReminderCard(report)
                    ReportSourceCard(report)
                    Text(
                        "提示：以上内容由本机巡检数据实时统计生成，导出后可保存或分享 PDF、Excel 文件。",
                        style = AppText.Caption,
                        color = AppColors.TextTertiary,
                    )
                }
                ReportExportBar(
                    running = running,
                    snack = snack,
                    onDismissSnack = { snack = null },
                    onSave = { onSaveClick(it) },
                    onShare = { shareReport(it) },
                )
            }
        }
    }
}

// ---------------- 报告各区块 ----------------

@Composable
private fun ReportHeroCard(report: AnalysisReport) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(AppColors.Hero)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(AppColors.Accent),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(R.drawable.ic_sparkle),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = AppColors.OnAccent,
                )
            }
            Text("CAMPUS ROUNDS · 巡检报告", style = AppText.Eyebrow, color = AppColors.Accent)
        }
        Text(
            report.title,
            style = AppText.Title,
            color = AppColors.OnHero,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            "统计周期：${report.window.rangeLabel}",
            style = AppText.CaptionMedium,
            color = AppColors.OnHeroSecondary,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HeroChip("生成时间 ${formatAnalyticsMinute(report.generatedAt)}")
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HeroChip("分析来源：${report.analysisSource.label}")
            HeroChip("本机数据 · 只读统计")
        }
    }
}

@Composable
private fun HeroChip(text: String) {
    Text(
        text,
        style = AppText.CaptionMedium,
        color = AppColors.OnHeroSecondary,
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.10f))
            .padding(horizontal = 9.dp, vertical = 5.dp),
    )
}

@Composable
private fun ReportOverallCard(report: AnalysisReport) {
    val o = report.stats.overall
    val metrics = listOf(
        MetricItem("总巡检", "${o.total}", "次", MetricTone.PRIMARY),
        MetricItem("正常巡检", "${o.normal}", "次", MetricTone.SUCCESS),
        MetricItem("异常巡检", "${o.abnormal}", "次", if (o.abnormal > 0) MetricTone.DANGER else MetricTone.NEUTRAL),
        MetricItem("总体异常率", formatPercent(o.abnormalRate), "", if (o.abnormal > 0) MetricTone.WARNING else MetricTone.NEUTRAL),
        MetricItem("涉及设备", "${o.deviceCount}", "台", MetricTone.PRIMARY),
    )
    AppCard(contentPadding = PaddingValues(14.dp), verticalSpacing = 10.dp) {
        SectionHeader("总体统计", iconRes = R.drawable.ic_list)
        AiMetricGrid(metrics)
        if (report.stats.isEmpty) {
            Text(
                REPORT_EMPTY_NOTE,
                style = AppText.Caption,
                color = AppColors.TextSecondary,
            )
        } else {
            Text(
                "统计范围：${report.window.rangeLabel}；共 ${o.total} 条巡检记录，异常判定与历史记录页「异常」筛选一致。",
                style = AppText.Caption,
                color = AppColors.TextTertiary,
            )
        }
    }
}

@Composable
private fun ReportLabTableCard(report: AnalysisReport) {
    val labs = report.stats.labsByCount
    AppCard(contentPadding = PaddingValues(14.dp), verticalSpacing = 8.dp) {
        SectionHeader(
            "各实验室统计",
            iconRes = R.drawable.ic_list,
            trailing = { Text("共 ${labs.size} 个", style = AppText.Caption, color = AppColors.TextTertiary) },
        )
        if (labs.isEmpty()) {
            Text(
                "统计周期内暂无实验室巡检记录（暂无数据）。",
                style = AppText.Caption,
                color = AppColors.TextSecondary,
            )
        } else {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("实验室", style = AppText.Label, color = AppColors.TextTertiary, modifier = Modifier.weight(1.5f))
                Text("巡检", style = AppText.Label, color = AppColors.TextTertiary, modifier = Modifier.weight(0.6f), textAlign = TextAlign.End)
                Text("正常", style = AppText.Label, color = AppColors.TextTertiary, modifier = Modifier.weight(0.6f), textAlign = TextAlign.End)
                Text("异常", style = AppText.Label, color = AppColors.TextTertiary, modifier = Modifier.weight(0.6f), textAlign = TextAlign.End)
                Text("异常率", style = AppText.Label, color = AppColors.TextTertiary, modifier = Modifier.weight(0.9f), textAlign = TextAlign.End)
            }
            labs.forEach { lab ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(AppColors.Muted.copy(alpha = 0.5f))
                        .padding(horizontal = 6.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        lab.lab,
                        style = AppText.CaptionMedium,
                        color = AppColors.TextPrimary,
                        modifier = Modifier.weight(1.5f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "${lab.total}",
                        style = AppText.num(AppText.CaptionMedium, FontWeight.SemiBold),
                        color = AppColors.TextPrimary,
                        modifier = Modifier.weight(0.6f),
                        textAlign = TextAlign.End,
                    )
                    Text(
                        "${lab.normal}",
                        style = AppText.num(AppText.CaptionMedium),
                        color = AppColors.TextPrimary,
                        modifier = Modifier.weight(0.6f),
                        textAlign = TextAlign.End,
                    )
                    Text(
                        "${lab.abnormal}",
                        style = AppText.num(AppText.CaptionMedium, FontWeight.SemiBold),
                        color = if (lab.abnormal > 0) AppColors.DangerStrong else AppColors.TextPrimary,
                        modifier = Modifier.weight(0.6f),
                        textAlign = TextAlign.End,
                    )
                    Text(
                        formatPercent(lab.abnormalRate),
                        style = AppText.num(AppText.CaptionMedium, FontWeight.SemiBold),
                        color = if (lab.abnormal > 0) AppColors.DangerStrong else AppColors.TextPrimary,
                        modifier = Modifier.weight(0.9f),
                        textAlign = TextAlign.End,
                    )
                }
            }
            Text(
                "异常率 = 异常巡检记录数 ÷ 总巡检记录数 × 100%；分母为 0 时显示「暂无数据」。",
                style = AppText.Caption,
                color = AppColors.TextTertiary,
            )
        }
    }
}

@Composable
private fun ReportLabRankCard(report: AnalysisReport) {
    val ranked = report.stats.labsByAbnormalRate
    AppCard(contentPadding = PaddingValues(14.dp), verticalSpacing = 10.dp) {
        SectionHeader("实验室异常率排名", iconRes = R.drawable.ic_list)
        if (ranked.isEmpty()) {
            Text(
                "统计周期内暂无实验室巡检记录（暂无数据）。",
                style = AppText.Caption,
                color = AppColors.TextSecondary,
            )
        } else {
            ranked.forEachIndexed { index, lab ->
                AiStatRowView(
                    StatRow(
                        rank = "${index + 1}",
                        title = lab.lab,
                        subtitle = "巡检 ${lab.total} 次 · 异常 ${lab.abnormal} 次",
                        value = formatPercent(lab.abnormalRate),
                        highlighted = index == 0 && lab.abnormal > 0,
                    ),
                )
            }
            Text(
                "按异常率从高到低排列；异常率相同时按异常次数、巡检次数从高到低排列。异常率分母为 0 时显示「暂无数据」。",
                style = AppText.Caption,
                color = AppColors.TextTertiary,
            )
        }
    }
}

@Composable
private fun ReportDeviceRankCard(report: AnalysisReport) {
    val high = report.stats.highFrequencyDevices
    AppCard(contentPadding = PaddingValues(14.dp), verticalSpacing = 10.dp) {
        SectionHeader(
            "高频异常设备排名",
            iconRes = R.drawable.ic_monitor,
            trailing = { Text("共 ${high.size} 台", style = AppText.Caption, color = AppColors.TextTertiary) },
        )
        if (high.isEmpty()) {
            Text(
                "统计周期内没有异常巡检记录，暂无高频异常设备。",
                style = AppText.Caption,
                color = AppColors.TextSecondary,
            )
        } else {
            high.take(10).forEachIndexed { index, device ->
                AiStatRowView(
                    StatRow(
                        rank = "${index + 1}",
                        title = device.name,
                        subtitle = "编号 ${device.code} · ${device.lab} · 巡检 ${device.total} 次",
                        value = "异常 ${device.abnormal} 次",
                        highlighted = index == 0,
                    ),
                )
            }
            Text(
                if (high.size > 10) {
                    "仅统计统计周期内异常次数大于 0 的设备，按异常次数从高到低排列；此处展示前 10 台（共 ${high.size} 台）。"
                } else {
                    "仅统计统计周期内异常次数大于 0 的设备，按异常次数从高到低排列。"
                },
                style = AppText.Caption,
                color = AppColors.TextTertiary,
            )
        }
    }
}

@Composable
private fun ReportAnalysisCard(report: AnalysisReport) {
    AppCard(contentPadding = PaddingValues(14.dp), verticalSpacing = 10.dp) {
        SectionHeader(
            "重点异常情况分析",
            iconRes = R.drawable.ic_sparkle,
            trailing = { SourceTag(report.analysisSource) },
        )
        Text(report.analysis, style = AppText.Body, color = AppColors.TextPrimary)
        HorizontalDivider(thickness = 1.dp, color = AppColors.Border)
        SectionHeader("下周巡检建议", iconRes = R.drawable.ic_check_circle)
        Text(report.suggestions, style = AppText.Body, color = AppColors.TextPrimary)
        Text(
            "以上分析建议由${report.analysisSource.label}基于左侧（上方）统计数字生成，仅解释统计结果，不回写任何数据。",
            style = AppText.Caption,
            color = AppColors.TextTertiary,
        )
    }
}

@Composable
private fun ReportDeviceReminderCard(report: AnalysisReport) {
    if (report.deviceReminder.isBlank()) return
    AppCard(contentPadding = PaddingValues(14.dp), verticalSpacing = 8.dp) {
        SectionHeader("设备档案状态提醒", iconRes = R.drawable.ic_info)
        Text(report.deviceReminder, style = AppText.Caption, color = AppColors.TextSecondary)
    }
}

@Composable
private fun ReportSourceCard(report: AnalysisReport) {
    AppCard(contentPadding = PaddingValues(14.dp), verticalSpacing = 8.dp) {
        SectionHeader("数据来源与统计口径", iconRes = R.drawable.ic_info)
        Text(report.sourceNote, style = AppText.Caption, color = AppColors.TextSecondary)
        Text(report.caliberNote, style = AppText.Caption, color = AppColors.TextSecondary)
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(AppColors.PendingSoft.copy(alpha = 0.7f))
                .padding(10.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Icon(
                painterResource(R.drawable.ic_info),
                contentDescription = null,
                modifier = Modifier.padding(top = 1.dp).size(14.dp),
                tint = AppColors.PendingStrong,
            )
            Text(
                report.maintenanceNote,
                style = AppText.CaptionMedium,
                color = AppColors.PendingStrong,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

// ---------------- 底部导出栏 ----------------

@Composable
private fun ReportExportBar(
    running: ReportExportAction?,
    snack: String?,
    onDismissSnack: () -> Unit,
    onSave: (ReportExportKind) -> Unit,
    onShare: (ReportExportKind) -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(AppColors.CardBackground),
    ) {
        HorizontalDivider(thickness = 1.dp, color = AppColors.Border)
        if (snack != null) {
            AppSnackbar(
                text = snack,
                modifier = Modifier.padding(horizontal = 16.dp).padding(top = 10.dp),
                actionText = "知道了",
                onAction = onDismissSnack,
            )
        }
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrimaryButton(
                    text = "保存 PDF",
                    modifier = Modifier.weight(1f),
                    enabled = running == null,
                    loading = running == ReportExportAction(ReportExportKind.PDF, share = false),
                    leadingIconRes = R.drawable.ic_download,
                    onClick = { onSave(ReportExportKind.PDF) },
                )
                PrimaryButton(
                    text = "分享 PDF",
                    modifier = Modifier.weight(1f),
                    enabled = running == null,
                    loading = running == ReportExportAction(ReportExportKind.PDF, share = true),
                    leadingIconRes = R.drawable.ic_share,
                    tone = AppButtonTone.SOFT,
                    onClick = { onShare(ReportExportKind.PDF) },
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrimaryButton(
                    text = "保存 Excel",
                    modifier = Modifier.weight(1f),
                    enabled = running == null,
                    loading = running == ReportExportAction(ReportExportKind.XLSX, share = false),
                    leadingIconRes = R.drawable.ic_download,
                    tone = AppButtonTone.SOFT,
                    onClick = { onSave(ReportExportKind.XLSX) },
                )
                PrimaryButton(
                    text = "分享 Excel",
                    modifier = Modifier.weight(1f),
                    enabled = running == null,
                    loading = running == ReportExportAction(ReportExportKind.XLSX, share = true),
                    leadingIconRes = R.drawable.ic_share,
                    tone = AppButtonTone.GHOST,
                    onClick = { onShare(ReportExportKind.XLSX) },
                )
            }
        }
    }
}

package com.example.inspectionlab4

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import androidx.compose.foundation.clickable
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun Long.formatTime(pattern: String): String =
    SimpleDateFormat(pattern, Locale.SIMPLIFIED_CHINESE).format(Date(this))

/**
 * 历史记录（对应 Figma `History.tsx`）。
 *
 * - 数据仍来自 `dao.observeAll()`（Room Flow），排序/分组仅在前端展示层做
 * - 时间线：TimelineRow（连接线自节点向下绘制）
 * - 日期筛选：ModalBottomSheet + WheelPicker（惯性滑动 + 吸附）
 * - 分组折叠：StackGroup 复用叠卡交互
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InspectionHistoryScreen(dao: InspectionRecordDao, onOpen: (Long) -> Unit) {
    val records by remember(dao) { dao.observeAll() }.collectAsState(initial = null)
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("all") }
    var inspector by rememberSaveable { mutableStateOf("all") }
    var dateFilter by rememberSaveable { mutableStateOf("all") }
    var wheelOpen by remember { mutableStateOf(false) }
    var wheelIndex by remember { mutableStateOf(0) }

    val all = records.orEmpty()
    val sorted = all.sortedByDescending { it.recordedAt }
    val days = sorted.map { it.recordedAt.formatTime("yyyy年M月d日") }.distinct()
    val keyword = query.trim()
    // chips 的计数基于「关键词 + 日期」后的集合，不把「有照片」自身算进去，
    // 否则选中「有照片」后另一个 chip 的数字会自相矛盾。
    val scoped = sorted.filter { record ->
        val day = record.recordedAt.formatTime("yyyy年M月d日")
        val matchesKeyword = keyword.isEmpty() ||
            record.deviceName.contains(keyword, ignoreCase = true) ||
            record.location.contains(keyword, ignoreCase = true) ||
            record.note.contains(keyword, ignoreCase = true) ||
            record.inspectorName.contains(keyword, ignoreCase = true)
        matchesKeyword && (dateFilter == "all" || day == dateFilter)
    }
    val inspectorNames = all.map { it.inspectorName.ifBlank { "未设置" } }.distinct()
    val filtered = scoped.filter { record ->
        (filter == "all" || record.photos().isNotEmpty()) &&
            (inspector == "all" || record.inspectorName.ifBlank { "未设置" } == inspector)
    }
    val today = sorted.firstOrNull()?.recordedAt?.formatTime("yyyy年M月d日")
    val grouped = filtered.groupBy { it.recordedAt.formatTime("yyyy年M月d日") }

    Column(Modifier.fillMaxSize().background(AppColors.PageBackground)) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = AppDimens.PagePadding, end = AppDimens.PagePadding, top = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("历史记录", style = MaterialTheme.typography.displaySmall, color = AppColors.TextPrimary)
                    Text(
                        "查看每次巡检的现场记录与照片",
                        style = MaterialTheme.typography.bodySmall,
                        color = AppColors.TextSecondary,
                    )
                }
            }

            item {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    HistoryStat("记录总数", all.size.toString(), "条", Modifier.weight(1f))
                    HistoryStat(
                        "最近巡检",
                        sorted.firstOrNull()?.recordedAt?.formatTime("HH:mm") ?: "—",
                        "",
                        Modifier.weight(1f),
                    )
                    HistoryStat(
                        "日期范围",
                        days.lastOrNull()?.substringAfter("年") ?: "—",
                        "",
                        Modifier.weight(1f),
                    )
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    AppSearchField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = "搜索设备 / 位置 / 备注 / 巡检员",
                    )
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        AppFilterChips(
                            items = listOf(
                                AppChip("all", "全部", count = scoped.size),
                                AppChip("photo", "有照片", count = scoped.count { it.photos().isNotEmpty() }),
                            ),
                            selected = filter,
                            onSelect = { filter = it },
                            modifier = Modifier.weight(1f),
                        )
                        // 日期筛选入口
                        Row(
                            Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(AppColors.CardBackground)
                                .clickable {
                                    wheelIndex = if (dateFilter == "all") 0 else (days.indexOf(dateFilter) + 1).coerceAtLeast(0)
                                    wheelOpen = true
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_calendar),
                                contentDescription = null,
                                modifier = Modifier.height(15.dp),
                                tint = AppColors.TextSecondary,
                            )
                            Text(
                                if (dateFilter == "all") "日期" else dateFilter.substringAfter("年"),
                                style = MaterialTheme.typography.titleSmall,
                                color = AppColors.TextSecondary,
                            )
                        }
                    }
                    if (inspectorNames.size > 1) {
                        AppFilterChips(
                            items = listOf(AppChip("all", "全部巡检员")) + inspectorNames.map { AppChip("i:$it", it) },
                            selected = if (inspector == "all") "all" else "i:$inspector",
                            onSelect = { inspector = if (it == "all") "all" else it.removePrefix("i:") },
                        )
                    }
                }
            }

            when {
                records == null -> items(3) {
                    SkeletonCard(lines = 2)
                }

                filtered.isEmpty() -> item {
                    MessagePanel(
                        text = if (all.isEmpty()) "暂无巡检记录" else "没有符合条件的记录",
                        iconRes = if (all.isEmpty()) R.drawable.ic_note else R.drawable.ic_search,
                        actionText = if (all.isEmpty()) null else "清除筛选",
                        onAction = if (all.isEmpty()) null else {
                            {
                                query = ""
                                filter = "all"
                                dateFilter = "all"
                            }
                        },
                    )
                }

                else -> {
                    grouped.entries.toList().forEachIndexed { groupIndex, (day, entries) ->
                        val first = entries.first()
                        val filtering = query.isNotBlank() || filter != "all" || dateFilter != "all"
                        val isToday = day == today
                        val dayLabel = (if (isToday) "今天" else first.recordedAt.formatTime("EEEE")) +
                            " · " + first.recordedAt.formatTime("M月d日")
                        item(key = "group-$day") {
                            StackGroup(
                                title = dayLabel,
                                hint = if (isToday) "今日巡检" else null,
                                items = entries,
                                unit = "条",
                                // Figma：第一组默认展开，其余收起；筛选时强制全部展开
                                initiallyExpanded = groupIndex == 0,
                                forceOpen = filtering,
                                gap = 0.dp,
                            ) { record ->
                                TimelineRow(
                                    title = record.deviceName,
                                    subtitle = record.location +
                                        if (record.inspectorName.isNotBlank()) " · ${record.inspectorName}" else "",
                                    note = record.note.ifBlank {
                                        "${record.photos().size} 张照片"
                                    },
                                    trailing = record.recordedAt.formatTime("HH:mm"),
                                    thumbnail = record.photos().firstOrNull(),
                                    badge = "已完成",
                                    isFirst = record.id == entries.first().id,
                                    isLast = record.id == entries.last().id,
                                    onClick = { onOpen(record.id) },
                                    modifier = Modifier.testTag("history_${record.id}"),
                                )
                            }
                        }
                    }
                    item {
                        Text(
                            "已显示全部 ${filtered.size} 条记录",
                            style = MaterialTheme.typography.labelMedium,
                            color = AppColors.TextTertiary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        )
                    }
                }
            }
        }
    }

    if (wheelOpen) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { wheelOpen = false },
            sheetState = sheetState,
            containerColor = AppColors.CardBackground,
        ) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("按日期筛选", style = MaterialTheme.typography.titleLarge, color = AppColors.TextPrimary)
                Text(
                    "选择要查看的巡检日期，默认展示全部",
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.TextSecondary,
                )
                WheelPicker(
                    items = listOf(WheelItem("全部日期")) + days.map { day ->
                        WheelItem(day, "${all.count { it.recordedAt.formatTime("yyyy年M月d日") == day }} 条")
                    },
                    selected = wheelIndex,
                    onSelected = { wheelIndex = it },
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    TextButton(
                        onClick = {
                            wheelIndex = 0
                            dateFilter = "all"
                            wheelOpen = false
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("重置", color = AppColors.TextSecondary)
                    }
                    PrimaryButton(
                        text = "应用",
                        modifier = Modifier.weight(2f),
                        onClick = {
                            dateFilter = if (wheelIndex <= 0) "all" else days[wheelIndex - 1]
                            wheelOpen = false
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun HistoryStat(label: String, value: String, unit: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(AppDimens.CardCorner))
            .background(AppColors.CardBackground)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = AppColors.TextTertiary)
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, style = MaterialTheme.typography.titleLarge, color = AppColors.TextPrimary)
            if (unit.isNotEmpty()) {
                Text(
                    " $unit",
                    style = MaterialTheme.typography.labelSmall,
                    color = AppColors.TextTertiary,
                    modifier = Modifier.padding(bottom = 2.dp),
                )
            }
        }
    }
}

/**
 * 巡检详情（对应 Figma `Detail.tsx`）。
 *
 * 只做展示层：数据仍通过 `dao.observeById(id)` 观察，照片仍用 `PhotoStrip`（已换 PhotoViewer）。
 */
@Composable
fun InspectionDetailScreen(dao: InspectionRecordDao, id: Long, onBack: () -> Unit) {
    val record by dao.observeById(id).collectAsState(initial = null)
    Column(Modifier.fillMaxSize().background(AppColors.PageBackground)) {
        PageHeading("巡检详情", onBack)
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = AppDimens.PagePadding, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(AppDimens.CardGap),
        ) {
            val item = record
            if (item == null) {
                MessagePanel("正在读取巡检记录…", iconRes = R.drawable.ic_refresh)
            } else {
                val allRecords by dao.observeAll().collectAsState(initial = null)
                val photos = item.photos()
                val history = allRecords.orEmpty()
                    .filter { it.deviceName == item.deviceName && it.id != item.id }
                    .sortedByDescending { it.recordedAt }

                // 顶部：状态标签 + 设备名 + 时间 · 巡检员（Figma Detail 头卡）
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(AppDimens.CardCorner))
                        .background(AppColors.Hero)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    StatusTag("已完成", TagTone.DONE)
                    Text(
                        item.deviceName,
                        style = MaterialTheme.typography.titleLarge,
                        color = AppColors.OnHero,
                        modifier = Modifier.testTag("detail_device"),
                    )
                    Text(
                        item.recordedAt.formatTime("M月d日 HH:mm") +
                            " · " + item.inspectorName.ifBlank { "未填写巡检员" },
                        style = MaterialTheme.typography.bodySmall,
                        color = AppColors.OnHeroSecondary,
                    )
                }

                AppCard {
                    SectionHeader("设备信息", iconRes = R.drawable.ic_note)
                    DetailRow("设备名称", item.deviceName)
                    DetailRow("巡检点", item.location.ifBlank { "未填写" })
                    DetailRow("记录编号", "#${item.id}")
                }

                AppCard {
                    SectionHeader("巡检信息", iconRes = R.drawable.ic_location)
                    DetailRow("巡检时间", item.recordedAt.formatTime("yyyy年M月d日 HH:mm"))
                    DetailRow("巡检员", item.inspectorName.ifBlank { "未填写" })
                    DetailRow("巡检地址", item.location.ifBlank { "未填写" })
                }

                AppCard {
                    SectionHeader("备注", iconRes = R.drawable.ic_note)
                    Text(
                        item.note.ifBlank { "无备注" },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (item.note.isBlank()) AppColors.TextTertiary else AppColors.TextPrimary,
                        modifier = Modifier.testTag("detail_note"),
                    )
                }

                AppCard {
                    SectionHeader(
                        text = "现场照片",
                        iconRes = R.drawable.ic_camera,
                        trailing = {
                            Text(
                                "${photos.size} / 3",
                                style = MaterialTheme.typography.labelMedium,
                                color = AppColors.TextTertiary,
                            )
                        },
                    )
                    if (photos.isEmpty()) {
                        Text(
                            "本次巡检未上传照片",
                            style = MaterialTheme.typography.bodySmall,
                            color = AppColors.TextSecondary,
                        )
                    } else {
                        DetailPhotoGrid(photos)
                    }
                }

                if (history.isNotEmpty()) {
                    AppCard {
                        SectionHeader(
                            text = "其他巡检记录",
                            iconRes = R.drawable.ic_nav_history,
                            trailing = {
                                Text(
                                    "${history.size} 条",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = AppColors.TextTertiary,
                                )
                            },
                        )
                        history.take(5).forEach { other ->
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    Modifier
                                        .padding(top = 6.dp)
                                        .size(6.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(AppColors.Primary),
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        other.recordedAt.formatTime("M月d日 HH:mm") +
                                            " · " + other.inspectorName.ifBlank { "未填写" },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = AppColors.TextPrimary,
                                    )
                                    Text(
                                        other.note.ifBlank { "无备注" },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = AppColors.TextTertiary,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 详情页照片网格：两列，点击进入全屏预览。 */
@Composable
private fun DetailPhotoGrid(photos: List<String>) {
    var preview by remember { mutableStateOf<Int?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        photos.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { name ->
                    val index = photos.indexOf(name)
                    Box(
                        Modifier
                            .weight(1f)
                            .aspectRatio(4f / 3f)
                            .clip(RoundedCornerShape(AppDimens.RadiusMd))
                            .clickable { preview = index }
                            .testTag("detail_photo_$index"),
                    ) {
                        StoredPhoto(
                            name = name,
                            description = "现场照片 ${index + 1}",
                            modifier = Modifier.fillMaxSize(),
                            maxSide = 720,
                            scale = ContentScale.Crop,
                        )
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
    preview?.let { start ->
        PhotoViewer(names = photos, startIndex = start, onClose = { preview = null })
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = AppColors.TextSecondary,
            modifier = Modifier.width(72.dp),
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            color = AppColors.TextPrimary,
            modifier = Modifier.weight(1f),
        )
    }
}

internal fun InspectionRecord.photos(): List<String> =
    photoNames.lineSequence().filter(String::isNotBlank).toList()

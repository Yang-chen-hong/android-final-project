package com.example.inspectionlab4

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

private const val DAY_PATTERN = "yyyy年M月d日"

/**
 * 日期格式化缓存：一次重组会格式化几十次（分组 key、筛选谓词、chips 计数、行时间等），
 * 每次 new SimpleDateFormat 开销不小。这里按「线程 + pattern」复用 formatter（页面只在主线程使用）。
 */
private val dateFormatters: ThreadLocal<MutableMap<String, SimpleDateFormat>> =
    ThreadLocal.withInitial { mutableMapOf() }

private fun Long.formatTime(pattern: String): String {
    val formatter = dateFormatters.get()!!.getOrPut(pattern) {
        SimpleDateFormat(pattern, Locale.SIMPLIFIED_CHINESE)
    }
    return formatter.format(Date(this))
}

/** 当天的日期 key（用于「今天」标签）。 */
private fun todayDayKey(): String = Calendar.getInstance().timeInMillis.formatTime(DAY_PATTERN)

/** 昨天的日期 key：用 Calendar.add(DAY_OF_YEAR, -1) 而非 now-24h，跨夏令时也落在正确的日历日。 */
private fun yesterdayDayKey(): String =
    Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }.timeInMillis.formatTime(DAY_PATTERN)

/** 距离下一个本地零点还有多少毫秒，用于跨零点刷新「今天 / 昨天」标签。 */
private fun millisUntilNextLocalDay(): Long {
    val now = Calendar.getInstance()
    val next = (now.clone() as Calendar).apply {
        add(Calendar.DAY_OF_YEAR, 1)
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    return (next.timeInMillis - now.timeInMillis).coerceAtLeast(1_000L)
}

private val IssueKeyword = Regex("异常|故障")

/**
 * 被否定 / 已处理的异常表述：无异常、未发现异常、未见异常、没有异常、无明显异常、无任何异常、
 * 未出现异常、未检查出异常、排除故障、异常已排除/已解决/已处理（不含「处理中」）等。
 */
private val NegatedIssue = Regex(
    """(?:无|并未|并无|未|没有|没|未见|未发现|未出现|未查到|未检查出|未检查到|未检测到|未检测出|不存在|排除|无明显|未见明显|未发现明显|未出现明显|无任何|无任何明显)[^，。；、,.;\s]{0,2}?(?:异常|故障)""" +
        """|(?:异常|故障)[，,\s]?(?:均|已经|已全部|已)?(?:排除|消除|解决|修复|整改|处理(?!中))"""
)

/**
 * 记录表没有独立「异常」字段，异常标记只能从备注推断：
 * 仅当备注里出现**未被否定**的「异常 / 故障」时视为异常；「无异常」「未发现异常」「设备正常」等不再误标。
 */
private fun noteHasIssue(note: String): Boolean {
    if (note.isBlank()) return false
    return IssueKeyword.containsMatchIn(NegatedIssue.replace(note, ""))
}

/**
 * 历史记录（对应 Figma `History.tsx`）。
 *
 * - 数据仍来自 `dao.observeAll()`（Room Flow），排序/分组仅在前端展示层做
 * - 按真实日期分组（今天 / 昨天 / M月d日），最新在前；第一组默认展开，其余收起，组头吸顶
 * - 筛选（关键词 / 有照片 / 日期 / 巡检员）生效时未手动收起的组默认展开，不产生空分组；
 *   组头点击始终即时生效（覆盖优先）；跨零点自动刷新「今天 / 昨天」；所选日期失效时回退「全部」
 * - 行样式为 Figma 记录卡（TimelineRow），点击进入详情
 * - 日期筛选：ModalBottomSheet + WheelPicker（惯性滑动 + 吸附）
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun InspectionHistoryScreen(dao: InspectionRecordDao, onOpen: (Long) -> Unit) {
    val records by remember(dao) { dao.observeAll() }.collectAsState(initial = null)
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("all") }
    var inspector by rememberSaveable { mutableStateOf("all") }
    var dateFilter by rememberSaveable { mutableStateOf("all") }
    var wheelOpen by remember { mutableStateOf(false) }
    var wheelIndex by remember { mutableStateOf(0) }
    // 日期的展开/收起覆盖：用户点过的日期以覆盖值为准（筛选期间也可收起/展开）；
    // 未覆盖时筛选生效或第一组默认展开，其余收起。
    val expandedOverrides = remember { mutableStateMapOf<String, Boolean>() }
    // 跨零点自动刷新「今天 / 昨天」标签：等到下一个本地零点后更新日期 key。
    var todayKey by remember { mutableStateOf(todayDayKey()) }
    var yesterdayKey by remember { mutableStateOf(yesterdayDayKey()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(millisUntilNextLocalDay())
            todayKey = todayDayKey()
            yesterdayKey = yesterdayDayKey()
        }
    }

    val all = records.orEmpty()
    val sorted = all.sortedByDescending { it.recordedAt }
    val days = sorted.map { it.recordedAt.formatTime(DAY_PATTERN) }.distinct()
    // 日期筛选兜底：所选日期在进程恢复 / 记录被删后可能已不存在，此时按「全部」处理，避免空白列表与越界。
    val activeDateFilter = if (dateFilter == "all" || dateFilter in days) dateFilter else "all"
    // 已不存在的日期分组不再保留展开/收起覆盖（同一天之后重新出现时恢复默认展开规则）。
    LaunchedEffect(days) {
        val alive = days.toSet()
        expandedOverrides.keys.toList().forEach { day ->
            if (day !in alive) expandedOverrides.remove(day)
        }
    }
    val keyword = query.trim()
    // chips 的计数基于「关键词 + 日期」后的集合，不把「有照片」自身算进去，
    // 否则选中「有照片」后另一个 chip 的数字会自相矛盾。
    val scoped = sorted.filter { record ->
        val day = record.recordedAt.formatTime(DAY_PATTERN)
        val matchesKeyword = keyword.isEmpty() ||
            record.deviceName.contains(keyword, ignoreCase = true) ||
            record.location.contains(keyword, ignoreCase = true) ||
            record.note.contains(keyword, ignoreCase = true) ||
            record.inspectorName.contains(keyword, ignoreCase = true)
        matchesKeyword && (activeDateFilter == "all" || day == activeDateFilter)
    }
    val inspectorNames = all.map { it.inspectorName.ifBlank { "未设置" } }.distinct()
    val filtered = scoped.filter { record ->
        (filter == "all" || record.photos().isNotEmpty()) &&
            (inspector == "all" || record.inspectorName.ifBlank { "未设置" } == inspector)
    }
    // sorted 降序 + groupBy 保持首次出现顺序 → 最新日期在前
    val groups = filtered.groupBy { it.recordedAt.formatTime(DAY_PATTERN) }.entries.toList()
    val hasFilter = query.isNotBlank() || filter != "all" || activeDateFilter != "all" || inspector != "all"
    // 每组展开状态统一计算：覆盖优先（点击即时生效）；未覆盖时筛选生效或第一组默认展开。
    val expandedByDay: Map<String, Boolean> = groups.mapIndexed { index, entry ->
        entry.key to (expandedOverrides[entry.key] ?: (hasFilter || index == 0))
    }.toMap()
    // 页脚据实统计：有收起的分组时不再声称「已显示全部」。
    val visibleCount = groups.sumOf { (day, entries) -> if (expandedByDay[day] == true) entries.size else 0 }
    val allGroupsExpanded = visibleCount == filtered.size

    Column(Modifier.fillMaxSize().background(AppColors.PageBackground)) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = AppDimens.PagePadding, end = AppDimens.PagePadding, top = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "header") {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("历史记录", style = AppText.Display, color = AppColors.TextPrimary)
                    Text(
                        "查看每次巡检的现场记录与照片",
                        style = AppText.Caption,
                        color = AppColors.TextSecondary,
                    )
                }
            }

            item(key = "stats") {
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

            item(key = "filters") {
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
                                    wheelIndex = if (activeDateFilter == "all") 0 else (days.indexOf(activeDateFilter) + 1).coerceAtLeast(0)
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
                                if (activeDateFilter == "all") "日期" else activeDateFilter.substringAfter("年"),
                                style = AppText.ButtonSmall,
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

                filtered.isEmpty() -> item(key = "empty") {
                    MessagePanel(
                        text = if (all.isEmpty()) "暂无巡检记录" else "没有符合条件的记录",
                        iconRes = if (all.isEmpty()) R.drawable.ic_note else R.drawable.ic_search,
                        actionText = if (all.isEmpty()) null else "清除筛选",
                        onAction = if (all.isEmpty()) null else {
                            {
                                query = ""
                                filter = "all"
                                dateFilter = "all"
                                inspector = "all"
                            }
                        },
                    )
                }

                else -> {
                    groups.forEachIndexed { groupIndex, (day, entries) ->
                        val first = entries.first()
                        val expanded = expandedByDay[day] ?: (groupIndex == 0)
                        val isToday = day == todayKey
                        val isYesterday = day == yesterdayKey
                        val label = when {
                            isToday -> "今天"
                            isYesterday -> "昨天"
                            else -> day.substringAfter("年")
                        }
                        val caption = first.recordedAt.formatTime("EEE")
                        stickyHeader(key = "group-$day") {
                            HistoryGroupHeader(
                                label = label,
                                caption = caption,
                                count = entries.size,
                                expanded = expanded,
                                // 有筛选时分组恒为展开态：此时点组头只写覆盖值会让组头看着「没反应」，
                                // 清空筛选后又突然收起。因此筛选期间禁用组头折叠，保持语义一致。
                                togglable = !hasFilter,
                                onToggle = { expandedOverrides[day] = !expanded },
                                modifier = Modifier.testTag("history_group_$day"),
                            )
                        }
                        if (expanded) {
                            items(entries, key = { it.id }) { record ->
                                TimelineRow(
                                    title = record.deviceName,
                                    subtitle = record.location +
                                        if (record.inspectorName.isNotBlank()) " · ${record.inspectorName}" else "",
                                    note = record.note,
                                    time = record.recordedAt.formatTime("HH:mm"),
                                    thumbnail = record.photos().firstOrNull(),
                                    photoCount = record.photos().size,
                                    // 记录表暂无独立「异常」字段：仅在备注出现未被否定的「异常/故障」时展示异常 pill。
                                    hasIssue = noteHasIssue(record.note),
                                    onClick = { onOpen(record.id) },
                                    modifier = Modifier.testTag("history_${record.id}"),
                                )
                            }
                        }
                    }
                    item(key = "footer") {
                        Text(
                            if (allGroupsExpanded) {
                                "已显示全部 ${filtered.size} 条记录"
                            } else {
                                // 有分组处于收起状态：如实告知当前可见条数，避免误导为「全部」。
                                "已显示 $visibleCount / ${filtered.size} 条记录 · 点击日期展开其余"
                            },
                            style = AppText.num(AppText.Caption),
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
        // 日期列表可能因记录增删而变化：索引统一收敛到 [0, days.size]，避免 days[wheelIndex - 1] 越界。
        val safeWheelIndex = wheelIndex.coerceIn(0, days.size)
        ModalBottomSheet(
            onDismissRequest = { wheelOpen = false },
            sheetState = sheetState,
            containerColor = AppColors.CardBackground,
        ) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("按日期筛选", style = AppText.Title, color = AppColors.TextPrimary)
                Text(
                    "选择要查看的巡检日期，默认展示全部",
                    style = AppText.Caption,
                    color = AppColors.TextSecondary,
                )
                WheelPicker(
                    items = listOf(WheelItem("全部日期")) + days.map { day ->
                        WheelItem(day, "${all.count { it.recordedAt.formatTime(DAY_PATTERN) == day }} 条")
                    },
                    selected = safeWheelIndex,
                    onSelected = { wheelIndex = it.coerceIn(0, days.size) },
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
                            dateFilter = if (safeWheelIndex <= 0) "all" else days.getOrNull(safeWheelIndex - 1) ?: "all"
                            wheelOpen = false
                        },
                    )
                }
            }
        }
    }
}

/**
 * 吸顶日期组头：今天 / 昨天 / M月d日 + 周几 + 条数 + 36dp 展开/收起按钮。
 * 背景必须不透明以遮挡滚到其下方的行。
 */
@Composable
private fun HistoryGroupHeader(
    label: String,
    caption: String,
    count: Int,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    togglable: Boolean = true,
) {
    Row(
        modifier
            .fillMaxWidth()
            .background(AppColors.PageBackground)
            .padding(top = 2.dp, bottom = 8.dp)
            .clickable(enabled = togglable, onClick = onToggle),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = AppText.Section, color = AppColors.TextPrimary)
        Spacer(Modifier.width(8.dp))
        Text(caption, style = AppText.Caption, color = AppColors.TextSecondary)
        Spacer(Modifier.width(8.dp))
        Text("$count 条", style = AppText.num(AppText.Caption), color = AppColors.TextTertiary)
        Spacer(Modifier.weight(1f))
        Box(
            Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(AppColors.CardBackground),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_chevron_down),
                contentDescription = if (expanded) "收起该日期" else "展开该日期",
                tint = AppColors.TextSecondary,
                modifier = Modifier.size(16.dp).rotate(if (expanded) 180f else 0f),
            )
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
        Text(label, style = AppText.Caption, color = AppColors.TextSecondary)
        Spacer(Modifier.height(3.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, style = AppText.metric(22f), color = AppColors.TextPrimary)
            if (unit.isNotEmpty()) {
                Text(
                    " $unit",
                    style = AppText.UnitSans,
                    color = AppColors.TextSecondary,
                    modifier = Modifier.padding(bottom = 3.dp),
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
                        style = AppText.Title,
                        color = AppColors.OnHero,
                        modifier = Modifier.testTag("detail_device"),
                    )
                    Text(
                        item.recordedAt.formatTime("M月d日 HH:mm") +
                            " · " + item.inspectorName.ifBlank { "未填写巡检员" },
                        style = AppText.num(AppText.Caption),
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
                        style = AppText.Body,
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
                                style = AppText.metric(12f),
                                color = AppColors.TextTertiary,
                            )
                        },
                    )
                    if (photos.isEmpty()) {
                        Text(
                            "本次巡检未上传照片",
                            style = AppText.Caption,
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
                                    style = AppText.num(AppText.Caption),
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
                                        style = AppText.num(AppText.Caption),
                                        color = AppColors.TextPrimary,
                                    )
                                    Text(
                                        other.note.ifBlank { "无备注" },
                                        style = AppText.Caption,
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
            style = AppText.Caption,
            color = AppColors.TextSecondary,
            modifier = Modifier.width(72.dp),
        )
        Text(
            value,
            style = AppText.Compact,
            color = AppColors.TextPrimary,
            modifier = Modifier.weight(1f),
        )
    }
}

internal fun InspectionRecord.photos(): List<String> =
    photoNames.lineSequence().filter(String::isNotBlank).toList()

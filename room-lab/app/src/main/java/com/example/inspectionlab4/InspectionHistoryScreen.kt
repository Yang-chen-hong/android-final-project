package com.example.inspectionlab4

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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

/**
 * 历史记录（对应 Figma `History.tsx`）。
 *
 * - 数据仍来自 `dao.observeAll()`（Room Flow），排序/分组仅在前端展示层做
 * - 按真实日期分组（今天 / 昨天 / M月d日），最新在前；第一组默认展开，其余收起，组头吸顶
 * - 筛选（关键词 / 有照片 / 巡检结果 / 日期 / 巡检员）生效时未手动收起的组默认展开，不产生空分组；
 *   组头点击始终即时生效（覆盖优先）；跨零点自动刷新「今天 / 昨天」；所选日期失效时回退「全部」
 * - 行样式为 Figma 记录卡（TimelineRow），点击进入详情
 * - 日期筛选：ModalBottomSheet + WheelPicker（惯性滑动 + 吸附）
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InspectionHistoryScreen(dao: InspectionRecordDao, onOpen: (Long) -> Unit) {
    val records by remember(dao) { dao.observeAll() }.collectAsState(initial = null)
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("all") }
    /** 巡检结果筛选："all" 全部 / "normal" 正常 / "abnormal" 异常 */
    var result by rememberSaveable { mutableStateOf("all") }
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
    // 除「巡检结果」外的其他筛选先叠加，结果芯片的计数与实际可见记录保持一致。
    val beforeResult = scoped.filter { record ->
        (filter == "all" || record.photos().isNotEmpty()) &&
            (inspector == "all" || record.inspectorName.ifBlank { "未设置" } == inspector)
    }
    val normalCount = beforeResult.count { !it.isIssue() }
    val abnormalCount = beforeResult.size - normalCount
    val filtered = when (result) {
        "normal" -> beforeResult.filter { !it.isIssue() }
        "abnormal" -> beforeResult.filter { it.isIssue() }
        else -> beforeResult
    }
    // sorted 降序 + groupBy 保持首次出现顺序 → 最新日期在前
    val groups = filtered.groupBy { it.recordedAt.formatTime(DAY_PATTERN) }.entries.toList()
    val hasFilter = query.isNotBlank() || filter != "all" || result != "all" || activeDateFilter != "all" || inspector != "all"
    // 每组展开状态统一计算：覆盖优先（点击即时生效）；未覆盖时筛选生效或第一组默认展开。
    val expandedByDay: Map<String, Boolean> = groups.mapIndexed { index, entry ->
        entry.key to (expandedOverrides[entry.key] ?: (hasFilter || index == 0))
    }.toMap()
    // 页脚据实统计：收起的日期组仍会露出首卡（叠卡），所以按「展开全组 / 仅首卡」计数。
    val visibleCount = groups.sumOf { (day, entries) -> if (expandedByDay[day] == true) entries.size else 1 }
    val allGroupsExpanded = visibleCount == filtered.size

    Column(Modifier.fillMaxSize().background(AppColors.PageBackground)) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = AppDimens.PagePadding, end = AppDimens.PagePadding, top = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "header") {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        "历史记录",
                        style = AppText.Display,
                        color = AppColors.TextPrimary,
                        modifier = Modifier.semantics { heading() },
                    )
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
                // 芯片行外层仍有 48dp 热区，视觉更紧凑时用更小的行间距避免空隙过大。
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    AppSearchField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = "搜索设备 / 位置 / 备注 / 巡检员",
                    )
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        AppFilterChips(
                            items = listOf(
                                AppChip("all", "全部", count = scoped.size),
                                AppChip("photo", "有照片", count = scoped.count { it.photos().isNotEmpty() }),
                            ),
                            selected = filter,
                            onSelect = { filter = it },
                            modifier = Modifier.weight(1f),
                            compact = true,
                        )
                        // 日期筛选入口（外层 48dp 热区，视觉胶囊与筛选芯片同高）
                        Box(
                            Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .clickable(
                                    role = Role.Button,
                                    onClickLabel = "按日期筛选记录",
                                ) {
                                    wheelIndex = if (activeDateFilter == "all") 0 else (days.indexOf(activeDateFilter) + 1).coerceAtLeast(0)
                                    wheelOpen = true
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Row(
                                Modifier
                                    .height(36.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(AppColors.CardBackground)
                                    .padding(horizontal = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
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
                    }
                    // 巡检结果筛选：与关键词 / 有照片 / 日期 / 巡检员叠加；计数基于其他已生效筛选。
                    AppFilterChips(
                        items = listOf(
                            AppChip("all", "全部", count = beforeResult.size),
                            AppChip("normal", "正常", count = normalCount),
                            AppChip("abnormal", "异常", count = abnormalCount),
                        ),
                        selected = result,
                        onSelect = { result = it },
                        compact = true,
                    )
                    if (inspectorNames.size > 1) {
                        AppFilterChips(
                            items = listOf(AppChip("all", "全部巡检员")) + inspectorNames.map { AppChip("i:$it", it) },
                            selected = if (inspector == "all") "all" else "i:$inspector",
                            onSelect = { inspector = if (it == "all") "all" else it.removePrefix("i:") },
                            compact = true,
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
                                result = "all"
                                dateFilter = "all"
                                inspector = "all"
                            }
                        },
                    )
                }

                else -> {
                    groups.forEachIndexed { groupIndex, (day, entries) ->
                        val first = entries.first()
                        val isToday = day == todayKey
                        val isYesterday = day == yesterdayKey
                        val label = when {
                            isToday -> "今天"
                            isYesterday -> "昨天"
                            else -> day.substringAfter("年")
                        }
                        val caption = first.recordedAt.formatTime("EEE")
                        // 与巡检页一致：每个日期组是一叠卡，收起时只露首卡 + 两层叠卡边缘，
                        // 展开时其余记录逐张滑出。有筛选时整组恒展开（StackGroup 的 forceOpen）。
                        item(key = "group-$day") {
                            StackGroup(
                                title = label,
                                hint = caption,
                                items = entries,
                                unit = "条",
                                initiallyExpanded = groupIndex == 0,
                                forceOpen = hasFilter,
                                expandedState = expandedByDay[day],
                                onExpandedChange = { expandedOverrides[day] = it },
                                modifier = Modifier.testTag("history_group_$day"),
                            ) { record ->
                                TimelineRow(
                                    title = record.deviceName,
                                    subtitle = record.location +
                                        if (record.inspectorName.isNotBlank()) " · ${record.inspectorName}" else "",
                                    note = record.note,
                                    time = record.recordedAt.formatTime("HH:mm"),
                                    thumbnail = record.photos().firstOrNull(),
                                    photoCount = record.photos().size,
                                    // v4 起优先使用持久化的 isAbnormal；旧记录（null）回退备注推断，与详情页同一判定。
                                    hasIssue = record.isIssue(),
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
                Text(
                    "按日期筛选",
                    style = AppText.Title,
                    color = AppColors.TextPrimary,
                    modifier = Modifier.semantics { heading() },
                )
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
 * 只做展示层：数据仍通过 `dao.observeById(id)` 观察，照片仍用 [StoredPhoto]（点击进入 PhotoViewer）。
 */
@Composable
fun InspectionDetailScreen(dao: InspectionRecordDao, id: Long, onBack: () -> Unit) {
    val record by dao.observeById(id).collectAsState(initial = null)
    val item = record
    var shareOpen by remember { mutableStateOf(false) }
    val onShare: (() -> Unit)? = if (item != null) {
        { shareOpen = true }
    } else {
        null
    }
    Column(Modifier.fillMaxSize().background(AppColors.PageBackground)) {
        DetailTopBar(onBack = onBack, onShare = onShare)
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = AppDimens.PagePadding)
                .padding(top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(AppDimens.CardGap),
        ) {
            if (item == null) {
                MessagePanel("正在读取巡检记录…", iconRes = R.drawable.ic_refresh)
            } else {
                val allRecords by dao.observeAll().collectAsState(initial = null)
                val photos = item.photos()
                val history = allRecords.orEmpty()
                    .filter { it.deviceName == item.deviceName && it.id != item.id }
                    .sortedByDescending { it.recordedAt }

                // 顶部：状态卡（深绿主卡，整页视觉重点）
                DetailHeroCard(
                    deviceName = item.deviceName,
                    time = item.recordedAt.formatTime("M月d日 HH:mm"),
                    inspector = item.inspectorName.ifBlank { "未填写巡检员" },
                )

                // 设备信息：安静卡（弱描边、无阴影）
                DetailInfoCard(
                    title = "设备信息",
                    iconRes = R.drawable.ic_qr_scan,
                    quiet = true,
                ) {
                    DetailFieldRow(
                        iconRes = R.drawable.ic_monitor,
                        label = "设备名称",
                        value = item.deviceName,
                    )
                    DetailInfoDivider()
                    DetailFieldRow(
                        iconRes = R.drawable.ic_pin,
                        label = "巡检点",
                        value = item.location.ifBlank { "未填写" },
                    )
                    DetailInfoDivider()
                    DetailFieldRow(
                        iconRes = R.drawable.ic_flag,
                        label = "记录编号",
                        value = "#${item.id}",
                        mono = true,
                    )
                }

                // 巡检信息：主卡，时间用数字字体突出
                DetailInfoCard(
                    title = "巡检信息",
                    iconRes = R.drawable.ic_nav_inspection,
                ) {
                    DetailFieldRow(
                        iconRes = R.drawable.ic_calendar,
                        label = "巡检时间",
                        value = item.recordedAt.formatTime("yyyy年M月d日 HH:mm"),
                        emphasize = true,
                        valueColor = AppColors.PrimaryDark,
                    )
                    DetailInfoDivider()
                    DetailFieldRow(
                        iconRes = R.drawable.ic_person,
                        label = "巡检员",
                        value = item.inspectorName.ifBlank { "未填写" },
                    )
                    DetailInfoDivider()
                    DetailFieldRow(
                        iconRes = R.drawable.ic_location,
                        label = "巡检地址",
                        value = item.location.ifBlank { "未填写" },
                    )
                    DetailInfoDivider()
                    DetailFieldRow(
                        iconRes = if (item.isIssue()) R.drawable.ic_warning else R.drawable.ic_check,
                        label = "巡检结果",
                        value = if (item.isIssue()) "异常" else "正常",
                        emphasize = true,
                        valueColor = if (item.isIssue()) AppColors.Danger else AppColors.SuccessStrong,
                    )
                }

                // 备注：软底阅读卡
                DetailNoteCard(note = item.note)

                // 现场照片
                DetailPhotoCard(photos = photos)

                if (history.isNotEmpty()) {
                    DetailHistoryCard(
                        records = history.take(5),
                        total = history.size,
                        formatTime = { it.formatTime("M月d日 HH:mm") },
                    )
                }
            }
        }
    }
    if (shareOpen && item != null) {
        ShareCenterSheet(record = item, onDismiss = { shareOpen = false })
    }
}

/** 巡检详情页专用顶栏：40dp 圆形返回钮 + 20 号标题 + 底部留白，与下方主卡衔接。 */
@Composable
private fun DetailTopBar(onBack: () -> Unit, onShare: (() -> Unit)?) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(AppColors.PageBackground)
            .padding(horizontal = AppDimens.PagePadding)
            .padding(top = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier
                .size(48.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClickLabel = "返回", onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(AppColors.Muted),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(R.drawable.ic_arrow_back),
                    contentDescription = "返回",
                    modifier = Modifier.size(19.dp),
                    tint = AppColors.TextPrimary,
                )
            }
        }
        Text(
            "巡检详情",
            style = AppText.Title,
            color = AppColors.TextPrimary,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        if (onShare != null) {
            // 48dp 触控区域，视觉为 40dp 圆形按钮，与左侧返回钮对称。
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClickLabel = "分享巡检记录", onClick = onShare),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(AppColors.Muted),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_share),
                        contentDescription = "分享巡检记录",
                        modifier = Modifier.size(19.dp),
                        tint = AppColors.TextPrimary,
                    )
                }
            }
        }
    }
}

/** 深绿完成状态主卡：自绘对勾徽章 + 设备名（最醒目） + 时间 · 巡检员，右上角轻装饰环。 */
@Composable
private fun DetailHeroCard(deviceName: String, time: String, inspector: String) {
    val shape = RoundedCornerShape(AppDimens.CardCorner)
    Box(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(AppColors.Hero)
            .drawBehind {
                // 右上角两枚同心细环：低透明度提亮深绿底，不做渐变/阴影
                val ring = Color.White.copy(alpha = 0.055f)
                val center = Offset(size.width - 6.dp.toPx(), 6.dp.toPx())
                drawCircle(color = ring, radius = 92.dp.toPx(), center = center, style = Stroke(width = 1.2.dp.toPx()))
                drawCircle(color = ring, radius = 62.dp.toPx(), center = center, style = Stroke(width = 1.2.dp.toPx()))
                drawCircle(color = Color.White.copy(alpha = 0.035f), radius = 4.dp.toPx(), center = Offset(size.width - 26.dp.toPx(), 58.dp.toPx()))
                drawCircle(color = Color.White.copy(alpha = 0.04f), radius = 2.dp.toPx(), center = Offset(size.width - 96.dp.toPx(), 26.dp.toPx()))
                // 底部一条 28dp 宽的柠檬绿细线，呼应品牌色
                drawRoundRect(
                    color = AppColors.Accent.copy(alpha = 0.9f),
                    topLeft = Offset(18.dp.toPx(), size.height - 4.dp.toPx()),
                    size = Size(28.dp.toPx(), 1.5.dp.toPx()),
                    cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx()),
                )
            }
            .padding(horizontal = 18.dp)
            .padding(top = 18.dp, bottom = 20.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // 完成徽章：深绿半透明胶囊 + 柠檬绿对勾圆点
            Row(
                Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color.White.copy(alpha = 0.10f))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(999.dp))
                    .padding(start = 4.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    Modifier
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(AppColors.Accent),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_check),
                        contentDescription = null,
                        modifier = Modifier.size(11.dp),
                        tint = AppColors.OnAccent,
                    )
                }
                Text(
                    "巡检已完成",
                    style = AppText.CaptionBold,
                    color = AppColors.OnHero,
                )
            }
            Text(
                deviceName,
                style = AppText.Title,
                color = AppColors.OnHero,
                modifier = Modifier.testTag("detail_device"),
            )
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    painterResource(R.drawable.ic_clock),
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = AppColors.OnHeroSecondary,
                )
                Text(
                    time,
                    style = AppText.num(AppText.Caption),
                    color = AppColors.OnHero.copy(alpha = 0.92f),
                )
                Box(
                    Modifier
                        .padding(horizontal = 2.dp)
                        .size(3.dp)
                        .clip(CircleShape)
                        .background(AppColors.OnHeroTertiary),
                )
                Icon(
                    painterResource(R.drawable.ic_person),
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = AppColors.OnHeroSecondary,
                )
                Text(
                    inspector,
                    style = AppText.CaptionMedium,
                    color = AppColors.OnHero.copy(alpha = 0.92f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** 信息卡通用外框：主卡带克制阴影，quiet 卡用弱描边区分层次。 */
@Composable
private fun DetailInfoCard(
    title: String,
    iconRes: Int,
    quiet: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(AppDimens.CardCorner)
    Column(
        Modifier
            .fillMaxWidth()
            .then(
                if (quiet) {
                    Modifier
                        .background(AppColors.CardBackground, shape)
                        .border(1.dp, AppColors.Border, shape)
                } else {
                    Modifier
                        .appShadow(AppShadows.Card, shape)
                        .background(AppColors.CardBackground, shape)
                }
            )
            .padding(horizontal = 16.dp)
            .padding(top = 14.dp, bottom = 6.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                Modifier
                    .size(26.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (quiet) AppColors.Muted else AppColors.PrimarySoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(iconRes),
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = if (quiet) AppColors.TextSecondary else AppColors.OnPrimarySoft,
                )
            }
            Text(
                title,
                style = AppText.Section,
                color = AppColors.TextPrimary,
                modifier = Modifier.weight(1f),
            )
        }
        content()
    }
}

/** 信息行：左标签（弱化小字、等宽对齐）+ 右内容（主信息）。 */
@Composable
private fun DetailFieldRow(
    iconRes: Int,
    label: String,
    value: String,
    emphasize: Boolean = false,
    valueColor: Color? = null,
    mono: Boolean = false,
) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            painterResource(iconRes),
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = AppColors.TextTertiary,
        )
        Text(
            label,
            style = AppText.CaptionMedium,
            color = AppColors.TextSecondary,
            modifier = Modifier.width(64.dp),
        )
        Text(
            value,
            style = when {
                mono -> AppText.num(AppText.Compact)
                emphasize -> AppText.num(AppText.Compact, FontWeight.SemiBold)
                else -> AppText.Compact
            },
            color = valueColor ?: AppColors.TextPrimary,
            modifier = Modifier.weight(1f),
        )
    }
}

/** 行间 1dp 细线：从图标列起缩进，不贴卡片边缘。 */
@Composable
private fun DetailInfoDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 26.dp),
        color = AppColors.Border,
        thickness = 1.dp,
    )
}

/** 备注卡：软底阅读区，有备注用 Body 正文，无备注用浅底提示。 */
@Composable
private fun DetailNoteCard(note: String) {
    val shape = RoundedCornerShape(AppDimens.CardCorner)
    Column(
        Modifier
            .fillMaxWidth()
            .appShadow(AppShadows.Card, shape)
            .background(AppColors.CardBackground, shape)
            .padding(16.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                painterResource(R.drawable.ic_note),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = AppColors.PrimaryDark,
            )
            Text("备注", style = AppText.Section, color = AppColors.TextPrimary)
            Spacer(Modifier.weight(1f))
            Text(
                if (note.isBlank()) "未填写" else "共 ${note.length} 字",
                style = AppText.num(AppText.Caption),
                color = AppColors.TextTertiary,
            )
        }
        Spacer(Modifier.height(10.dp))
        if (note.isBlank()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(AppDimens.RadiusMd))
                    .background(AppColors.Muted.copy(alpha = 0.55f))
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    painterResource(R.drawable.ic_note),
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    tint = AppColors.TextTertiary,
                )
                Text(
                    "无备注",
                    style = AppText.Caption,
                    color = AppColors.TextTertiary,
                    modifier = Modifier.weight(1f).testTag("detail_note"),
                )
            }
        } else {
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(AppDimens.RadiusMd))
                    .background(AppColors.Muted.copy(alpha = 0.55f))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                Text(
                    note,
                    style = AppText.Body,
                    color = AppColors.TextPrimary,
                    modifier = Modifier.testTag("detail_note"),
                )
            }
        }
    }
}

/** 现场照片卡：数量胶囊 + 统一圆角缩略图网格（最多 3 张，等宽），无照片时克制空状态。 */
@Composable
private fun DetailPhotoCard(photos: List<String>) {
    val shape = RoundedCornerShape(AppDimens.CardCorner)
    val count = photos.size
    Column(
        Modifier
            .fillMaxWidth()
            .appShadow(AppShadows.Card, shape)
            .background(AppColors.CardBackground, shape)
            .padding(16.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                painterResource(R.drawable.ic_camera),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = AppColors.PrimaryDark,
            )
            Text(
                "现场照片",
                style = AppText.Section,
                color = AppColors.TextPrimary,
                modifier = Modifier.weight(1f),
            )
            Box(
                Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (count > 0) AppColors.PrimarySoft else AppColors.Muted)
                    .padding(horizontal = 9.dp, vertical = 3.dp),
            ) {
                Text(
                    "$count / 3",
                    style = AppText.metric(12f),
                    color = if (count > 0) AppColors.OnPrimarySoft else AppColors.TextSecondary,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        if (photos.isEmpty()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(AppDimens.RadiusMd))
                    .background(AppColors.Muted.copy(alpha = 0.55f))
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(AppColors.Muted),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_gallery),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = AppColors.TextTertiary,
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text("本次巡检未上传照片", style = AppText.CaptionMedium, color = AppColors.TextSecondary)
                    Text("可在填写巡检时通过拍照或相册补充现场照片", style = AppText.Caption, color = AppColors.TextTertiary)
                }
            }
        } else {
            DetailPhotoGrid(photos)
        }
    }
}

/** 详情页照片网格：一行最多 3 格等宽，统一圆角与间距，点击进入全屏预览。 */
@Composable
private fun DetailPhotoGrid(photos: List<String>) {
    var preview by remember { mutableStateOf<Int?>(null) }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        photos.forEachIndexed { index, name ->
            val shape = RoundedCornerShape(AppDimens.RadiusMd)
            Box(
                Modifier
                    .weight(1f)
                    .aspectRatio(1f)
                    .clip(shape)
                    .background(AppColors.Muted)
                    .border(1.dp, Color.Black.copy(alpha = 0.08f), shape)
                    .clickable(role = Role.Button) { preview = index }
                    .testTag("detail_photo_$index"),
            ) {
                StoredPhoto(
                    name = name,
                    description = "现场照片 ${index + 1}",
                    modifier = Modifier.fillMaxSize(),
                    maxSide = 720,
                    scale = ContentScale.Crop,
                )
                Text(
                    "${index + 1}",
                    style = AppText.metric(10f),
                    color = Color.White,
                    modifier = Modifier
                        .clearAndSetSemantics {}
                        .align(Alignment.BottomStart)
                        .padding(5.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color(0x8C000000))
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                )
            }
        }
        // 不足 3 张时用占位撑齐，保证每格等宽
        repeat(3 - photos.size) {
            Spacer(Modifier.weight(1f))
        }
    }
    preview?.let { start ->
        PhotoViewer(names = photos, startIndex = start, onClose = { preview = null })
    }
}

/** 其他巡检记录卡：时间线式列表（圆点 + 连接线 + 时间/巡检员 + 备注首行）。 */
@Composable
private fun DetailHistoryCard(
    records: List<InspectionRecord>,
    total: Int,
    formatTime: (Long) -> String,
) {
    val shape = RoundedCornerShape(AppDimens.CardCorner)
    Column(
        Modifier
            .fillMaxWidth()
            .background(AppColors.CardBackground, shape)
            .border(1.dp, AppColors.Border, shape)
            .padding(16.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                painterResource(R.drawable.ic_nav_history),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = AppColors.PrimaryDark,
            )
            Text(
                "其他巡检记录",
                style = AppText.Section,
                color = AppColors.TextPrimary,
                modifier = Modifier.weight(1f),
            )
            Text(
                "$total 条",
                style = AppText.num(AppText.Caption),
                color = AppColors.TextTertiary,
            )
        }
        Spacer(Modifier.height(10.dp))
        records.forEachIndexed { index, other ->
            val last = index == records.lastIndex
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(
                    Modifier.width(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(Modifier.height(5.dp))
                    Box(
                        Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (index == 0) AppColors.Primary else AppColors.BorderStrong),
                    )
                    if (!last) {
                        Box(
                            Modifier
                                .padding(top = 3.dp)
                                .width(1.5.dp)
                                .height(38.dp)
                                .background(AppColors.Border),
                        )
                    }
                }
                Column(
                    Modifier.weight(1f).padding(bottom = if (last) 0.dp else 2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            formatTime(other.recordedAt),
                            style = AppText.num(AppText.Caption, FontWeight.SemiBold),
                            color = AppColors.TextPrimary,
                        )
                        Text(
                            other.inspectorName.ifBlank { "未填写" },
                            style = AppText.Caption,
                            color = AppColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        other.note.ifBlank { "无备注" },
                        style = AppText.Caption,
                        color = AppColors.TextTertiary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

internal fun InspectionRecord.photos(): List<String> =
    photoNames.lineSequence().filter(String::isNotBlank).toList()

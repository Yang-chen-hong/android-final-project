package com.example.inspectionlab4

import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 首页（对应 Figma `Home.tsx`）。
 *
 * 数据源全部沿用现有实现：
 * - 设备列表：`InspectionController.state`（真实网络）
 * - 完成状态：`InspectionRecordDao.observeRecordedTaskIds()`（Room Flow）
 * - 巡检员：`InspectorNameStore.observe()`（DataStore）
 *
 * 交互：进度环与完成数量联动、搜索/筛选与列表及数量联动、叠卡展开。
 */
@Composable
fun InspectionScreen(
    controller: InspectionController,
    recordDao: InspectionRecordDao,
    onOpen: (InspectionTask) -> Unit,
    onOpenScan: () -> Unit = {},
    onOpenAi: () -> Unit = {},
) {
    val recordedTaskIds by remember(recordDao) { recordDao.observeRecordedTaskIds() }
        .collectAsState(initial = emptyList())
    val recordedTasks = remember(recordedTaskIds) { recordedTaskIds.toSet() }
    val state = controller.state
    val loading = state.phase == LoadPhase.LOADING
    val context = LocalContext.current
    val inspectorName by remember { InspectorNameStore.observe(context) }.collectAsState(initial = "")

    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("all") }
    val scope = rememberCoroutineScope()
    var editingInspector by rememberSaveable { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    if (settingsOpen) {
        SettingsSheet(dao = recordDao, onDismiss = { settingsOpen = false })
    }
    var draftInspector by rememberSaveable { mutableStateOf("") }
    val toastState = rememberToastState()

    val tasks = if (state.phase == LoadPhase.SUCCESS) state.tasks else emptyList()
    val total = tasks.size
    val done = tasks.count { it.id in recordedTasks }
    val pending = total - done
    val pct = if (total == 0) 0f else done.toFloat() / total
    val flat = query.isNotBlank() || filter != "all"

    // 每台设备最近一次巡检时间（真实 Room 数据，不伪造）
    val records by remember(recordDao) { recordDao.observeAll() }.collectAsState(initial = null)
    val lastRecordByTask = remember(records) {
        records.orEmpty().groupBy { it.taskId }.mapValues { (_, list) ->
            list.maxByOrNull { it.recordedAt }
        }
    }

    // 全部完成 → 2.6s 庆祝横幅（对应 Figma 的 celebrate）
    var celebrate by remember { mutableStateOf(false) }
    var previousPending by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(pending, total) {
        val previous = previousPending
        if (previous != null && previous > 0 && pending == 0 && total > 0) {
            celebrate = true
            delay(2600)
            celebrate = false
        }
        previousPending = pending
    }

    val keyword = query.trim()
    val searched = tasks.filter { task ->
        keyword.isEmpty() ||
            task.deviceName.contains(keyword, ignoreCase = true) ||
            task.location.contains(keyword, ignoreCase = true) ||
            task.id.contains(keyword, ignoreCase = true)
    }
    val shown = searched.filter { task ->
        when (filter) {
            "todo" -> task.id !in recordedTasks
            "done" -> task.id in recordedTasks
            else -> true
        }
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize().background(AppColors.PageBackground),
            contentPadding = PaddingValues(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
        item {
            HomeHero(
                onOpenScan = onOpenScan,
                onOpenSettings = { settingsOpen = true },
                inspectorName = inspectorName,
                editingInspector = editingInspector,
                draftInspector = draftInspector,
                onDraft = { draftInspector = it },
                onToggleEdit = {
                    editingInspector = !editingInspector
                    draftInspector = ""
                },
                onSaveInspector = {
                    val name = draftInspector.trim()
                    if (name.isNotEmpty()) {
                        scope.launch {
                            InspectorNameStore.save(context, name)
                            editingInspector = false
                            draftInspector = ""
                            toastState.show("当前巡检员已更新为 $name")
                        }
                    }
                },
            )
        }

        // 进度浮起卡：与 Figma 一致，向上叠在 Hero 上
        item {
            ProgressPanel(
                room = controller.room,
                total = total,
                done = done,
                pending = pending,
                pct = pct,
                modifier = Modifier
                    .padding(horizontal = AppDimens.PagePadding)
                    .offset(y = (-36).dp),
            )
        }

        // 全部完成时的庆祝横幅（2.6s 自动消失，对应 Figma 的 celebrate）
        if (celebrate) {
            item {
                AppCelebrateBanner(
                    text = "本轮 $total 台设备全部巡检完成",
                    modifier = Modifier.padding(horizontal = AppDimens.PagePadding),
                )
            }
        }

        // AI 巡检助手入口：本机真实数据统计 / 大模型解释 / 报告导出
        item {
            AppCard(
                onClick = onOpenAi,
                modifier = Modifier
                    .padding(horizontal = AppDimens.PagePadding)
                    .testTag("ai_assistant_entry"),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    IconTile(
                        iconRes = R.drawable.ic_sparkle,
                        size = 42.dp,
                        tint = AppColors.OnAccent,
                        container = AppColors.PrimaryDark,
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("AI 巡检助手", style = AppText.Card, color = AppColors.TextPrimary)
                        Text(
                            "提问统计、分析异常，生成可导出的巡检报告",
                            style = AppText.Caption,
                            color = AppColors.TextSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Icon(
                        painterResource(R.drawable.ic_chevron_right),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = AppColors.TextTertiary,
                    )
                }
            }
        }

        item {
            QueryCard(
                room = controller.room,
                onRoomChange = controller::selectRoom,
                loading = loading,
                onQuery = { controller.load() },
                onCancel = controller::cancel,
            )
        }

        if (state.phase != LoadPhase.SUCCESS && !loading) {
            item {
                Box(Modifier.padding(horizontal = AppDimens.PagePadding)) {
                    TextButton(onClick = {
                        onOpen(InspectionTask("demo-projector", "投影仪（本地示例）", "A203", "待巡检"))
                    }) { Text("打开本地示例设备", color = AppColors.Primary) }
                }
            }
        }

        when (state.phase) {
            LoadPhase.INITIAL -> item {
                Box(Modifier.padding(horizontal = AppDimens.PagePadding)) {
                    AppEmptyState(
                        text = "输入教室后查询",
                        hint = state.message.ifEmpty { "输入教室编号（例如 A203）后开始查询巡检任务" },
                        iconRes = R.drawable.ic_search,
                    )
                }
            }

            LoadPhase.LOADING -> items(3) { index ->
                SkeletonCard(Modifier.padding(horizontal = AppDimens.PagePadding), lines = if (index == 2) 1 else 2)
            }

            LoadPhase.EMPTY -> item {
                Box(Modifier.padding(horizontal = AppDimens.PagePadding)) {
                    AppEmptyState(
                        text = "该教室暂无巡检任务",
                        hint = "换一个教室编号再查询",
                        iconRes = R.drawable.ic_info,
                    )
                }
            }

            LoadPhase.ERROR -> item {
                Box(Modifier.padding(horizontal = AppDimens.PagePadding)) {
                    AppErrorState(
                        text = "查询失败：${state.message}",
                        onAction = { controller.load(retry = true) },
                    )
                }
            }

            LoadPhase.SUCCESS -> {
                if (total == 0) {
                    item {
                        Box(Modifier.padding(horizontal = AppDimens.PagePadding)) {
                            AppEmptyState(
                                text = "该教室暂无巡检任务",
                                hint = "换一个教室编号再查询",
                                iconRes = R.drawable.ic_info,
                            )
                        }
                    }
                } else {
                    item {
                        Column(
                            Modifier.padding(horizontal = AppDimens.PagePadding).riseIn(2),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            AppSearchField(
                                value = query,
                                onValueChange = { query = it },
                                placeholder = "搜索设备名称 / 位置 / 编号",
                            )
                            AppFilterChips(
                                items = listOf(
                                    AppChip("all", "全部", count = total),
                                    AppChip("todo", "待巡检", count = pending),
                                    AppChip("done", "已完成", count = done),
                                ),
                                selected = filter,
                                onSelect = { filter = it },
                            )
                        }
                    }

                    if (flat) {
                        item {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = AppDimens.PagePadding),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "筛选结果",
                                    style = AppText.Card,
                                    color = AppColors.TextPrimary,
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "共 ${shown.size} 台",
                                    style = AppText.Caption,
                                    color = AppColors.TextTertiary,
                                )
                                Spacer(Modifier.weight(1f))
                                Box(
                                    Modifier
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .clickable(role = Role.Button) {
                                            query = ""
                                            filter = "all"
                                        }
                                        .padding(horizontal = 10.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        "清除筛选",
                                        style = AppText.ButtonSmall,
                                        color = AppColors.Primary,
                                    )
                                }
                            }
                        }
                        if (shown.isEmpty()) {
                            item {
                                Box(Modifier.padding(horizontal = AppDimens.PagePadding)) {
                                    AppEmptyState(
                                        text = "没有符合条件的设备",
                                        hint = "试试其他关键词或筛选条件",
                                        actionText = "清除筛选",
                                        onAction = {
                                            query = ""
                                            filter = "all"
                                        },
                                    )
                                }
                            }
                        } else {
                            items(shown, key = { it.id }) { task ->
                                TaskCard(
                                    task = task,
                                    done = task.id in recordedTasks,
                                    recent = lastRecordByTask[task.id]?.let { recentLabel(it.recordedAt) },
                                    modifier = Modifier.padding(horizontal = AppDimens.PagePadding),
                                    onClick = { onOpen(task) },
                                )
                            }
                        }
                    } else {
                        val todoTasks = searched.filter { it.id !in recordedTasks }
                        val doneTasks = searched.filter { it.id in recordedTasks }
                        item {
                            StackGroup(
                                title = "待巡检",
                                hint = "按巡检点顺序",
                                items = todoTasks,
                                initiallyExpanded = true,
                                modifier = Modifier.padding(horizontal = AppDimens.PagePadding),
                            ) { task ->
                                TaskCard(task = task, done = false, onClick = { onOpen(task) })
                            }
                        }
                        item {
                            StackGroup(
                                title = "已完成",
                                hint = "可展开查看",
                                items = doneTasks,
                                initiallyExpanded = false,
                                modifier = Modifier.padding(horizontal = AppDimens.PagePadding),
                            ) { task ->
                                TaskCard(
                                    task = task,
                                    done = true,
                                    recent = lastRecordByTask[task.id]?.let { recentLabel(it.recordedAt) },
                                    onClick = { onOpen(task) },
                                )
                            }
                        }
                    }
                }
            }
        }
        }

        AppToastHost(
            state = toastState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = AppDimens.PagePadding, vertical = 20.dp),
        )
    }
}

/** 深绿头部：品牌行、标题、巡检员卡（可就地修改）。进度卡浮在下方（见 [ProgressPanel]）。 */
@Composable
private fun HomeHero(
    inspectorName: String,
    editingInspector: Boolean,
    draftInspector: String,
    onDraft: (String) -> Unit,
    onToggleEdit: () -> Unit,
    onSaveInspector: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenScan: () -> Unit,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(bottomStart = AppDimens.RadiusXl, bottomEnd = AppDimens.RadiusXl))
            .background(AppColors.Hero),
    ) {
        // 右上角装饰同心圆（对应 Figma hero 的 SVG 装饰层）
        Canvas(Modifier.fillMaxSize()) {
            val center = Offset(size.width - 8.dp.toPx(), 4.dp.toPx())
            listOf(64.dp, 104.dp, 146.dp).forEachIndexed { index, radius ->
                drawCircle(
                    color = Color.White.copy(alpha = 0.11f - index * 0.025f),
                    radius = radius.toPx(),
                    center = center,
                    style = Stroke(width = 1.dp.toPx()),
                )
            }
        }
        Column(
            Modifier
                .padding(horizontal = AppDimens.PagePadding)
                .padding(top = 18.dp, bottom = 56.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier
                        .size(26.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(AppColors.Accent),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_note),
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                        tint = AppColors.OnAccent,
                    )
                }
                Text(
                    "CAMPUS ROUNDS",
                    style = AppText.Eyebrow,
                    color = AppColors.Accent,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClickLabel = "扫描设备二维码", onClick = onOpenScan)
                        .testTag("qr_scan_entry"),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_qr_scan),
                            contentDescription = "扫码巡检",
                            modifier = Modifier.size(18.dp),
                            tint = AppColors.OnHero,
                        )
                    }
                }
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClickLabel = "打开设置", onClick = onOpenSettings)
                        .testTag("settings_entry"),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_settings),
                            contentDescription = "设置",
                            modifier = Modifier.size(18.dp),
                            tint = AppColors.OnHero,
                        )
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "设备巡检",
                    style = AppText.Display,
                    color = AppColors.OnHero,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    "校园设备巡检 · 选择教室后查询任务",
                    style = AppText.Caption,
                    color = AppColors.OnHeroSecondary,
                )
            }

            // 巡检员卡：对应 Figma 的「修改 / 取消」内联编辑
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(AppDimens.RadiusLg))
                    .background(Color.White.copy(alpha = 0.10f))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).background(AppColors.Accent),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_person),
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = AppColors.OnAccent,
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            "当前巡检员",
                            style = AppText.Caption,
                            color = AppColors.OnHeroSecondary,
                        )
                        Text(
                            inspectorName.ifBlank { "未设置" },
                            style = AppText.Card,
                            color = AppColors.OnHero,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("saved_inspector_name"),
                        )
                    }
                    Row(
                        Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color.White.copy(alpha = if (editingInspector) 0.24f else 0.14f))
                            .clickable(
                                role = Role.Button,
                                onClickLabel = if (editingInspector) "取消编辑巡检员姓名" else "修改巡检员姓名",
                                onClick = onToggleEdit,
                            )
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                            .testTag("edit_inspector_name"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            painterResource(if (editingInspector) R.drawable.ic_close else R.drawable.ic_edit),
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = AppColors.OnHero,
                        )
                        Text(
                            if (editingInspector) "取消" else "修改",
                            style = AppText.ButtonSmall,
                            color = AppColors.OnHero,
                        )
                    }
                }
                if (editingInspector) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = draftInspector,
                            onValueChange = onDraft,
                            placeholder = {
                                Text(
                                    "输入巡检员姓名",
                                    style = AppText.Placeholder,
                                    color = AppColors.OnHeroTertiary,
                                )
                            },
                            textStyle = AppText.Field,
                            singleLine = true,
                            shape = RoundedCornerShape(AppDimens.RadiusMd),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = AppColors.OnHero,
                                unfocusedTextColor = AppColors.OnHero,
                                focusedContainerColor = Color.White.copy(alpha = 0.08f),
                                unfocusedContainerColor = Color.White.copy(alpha = 0.08f),
                                cursorColor = AppColors.Accent,
                                focusedBorderColor = AppColors.Accent,
                                unfocusedBorderColor = Color.White.copy(alpha = 0.35f),
                            ),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { onSaveInspector() }),
                            modifier = Modifier.weight(1f).testTag("inspector_name_input"),
                        )
                        PrimaryButton(
                            text = "保存",
                            tone = AppButtonTone.LIME,
                            enabled = draftInspector.isNotBlank(),
                            modifier = Modifier.testTag("save_inspector_name"),
                            onClick = onSaveInspector,
                        )
                    }
                }
            }

        }
    }
}

/** 浮在 Hero 上的进度卡：环 + 完成率、教室/状态行、三项统计。 */
@Composable
private fun ProgressPanel(
    room: String,
    total: Int,
    done: Int,
    pending: Int,
    pct: Float,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(AppDimens.RadiusXl)
    Column(
        modifier
            .fillMaxWidth()
            .appShadow(AppShadows.Float, shape)
            .clip(shape)
            .background(AppColors.CardBackground)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ProgressRing(
                progress = pct,
                size = 104.dp,
                stroke = 10.dp,
                trackColor = AppColors.Muted,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.clearAndSetSemantics {
                        contentDescription = "完成率 ${(pct * 100).roundToInt()}%"
                    },
                ) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            (pct * 100).roundToInt().toString(),
                            style = AppText.metric(28f),
                            color = AppColors.TextPrimary,
                        )
                        Text(
                            "%",
                            style = AppText.MetricUnit,
                            color = AppColors.TextSecondary,
                            modifier = Modifier.padding(bottom = 3.dp),
                        )
                    }
                    Text(
                        "完成率",
                        style = AppText.Caption,
                        color = AppColors.TextSecondary,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    if (room.isBlank()) "未选择教室" else "$room · 今日巡检",
                    style = AppText.Caption,
                    color = AppColors.TextSecondary,
                )
                val status = when {
                    total == 0 -> "尚未载入设备"
                    pending == 0 -> "全部完成"
                    else -> "进行中 · 还有 $pending 台"
                }
                val statusColor = when {
                    total == 0 -> AppColors.TextTertiary
                    pending == 0 -> AppColors.Success
                    else -> AppColors.Pending
                }
                Text(status, style = AppText.Section, color = statusColor)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile("已完成", done, AppColors.Primary, Modifier.weight(1f))
                    StatTile("待完成", pending, AppColors.PendingStrong, Modifier.weight(1f))
                    StatTile("总数", total, AppColors.TextPrimary, Modifier.weight(1f))
                }
            }
        }
    }
}

/** 进度卡内的统计小格（Figma 的 `bg-sunk` 三格）。 */
@Composable
private fun StatTile(label: String, value: Int, color: Color, modifier: Modifier = Modifier) {
    val animated by animateIntAsState(
        targetValue = value,
        animationSpec = tween(600, easing = AppMotion.Ease),
        label = "stat_$label",
    )
    Column(
        modifier
            .clip(RoundedCornerShape(AppDimens.RadiusMd))
            .background(AppColors.Muted)
            .clearAndSetSemantics { contentDescription = "$label $value 台" }
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(animated.toString(), style = AppText.metric(21f), color = color)
        Text(label, style = AppText.Caption, color = AppColors.TextSecondary, modifier = Modifier.padding(top = 1.dp))
    }
}

/** 全部完成庆祝横幅（Figma `celebrate`）。 */
@Composable
private fun AppCelebrateBanner(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(AppDimens.RadiusLg))
            .background(AppColors.SuccessSoft)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            painterResource(R.drawable.ic_check_circle),
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = AppColors.Success,
        )
        Text(
            text,
            style = AppText.ButtonSmall,
            color = AppColors.SuccessStrong,
            modifier = Modifier.weight(1f),
        )
    }
}

/** 教室查询卡。 */
@Composable
private fun QueryCard(
    room: String,
    onRoomChange: (String) -> Unit,
    loading: Boolean,
    onQuery: () -> Unit,
    onCancel: () -> Unit,
) {
    AppCard(Modifier.padding(horizontal = AppDimens.PagePadding)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedTextField(
                value = room,
                onValueChange = onRoomChange,
                label = { Text("教室（如 A203）", style = AppText.CaptionMedium) },
                textStyle = AppText.FieldMono,
                leadingIcon = {
                    Icon(
                        painterResource(R.drawable.ic_pin),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = AppColors.TextTertiary,
                    )
                },
                enabled = !loading,
                singleLine = true,
                shape = RoundedCornerShape(AppDimens.FieldCorner),
                colors = appFieldColors(),
                modifier = Modifier.weight(1f).testTag("room"),
            )
            PrimaryButton(
                text = "查询",
                enabled = !loading && room.isNotBlank(),
                loading = loading,
                modifier = Modifier.testTag("load"),
                onClick = onQuery,
            )
        }
        if (loading) {
            LinearProgressIndicator(
                Modifier.fillMaxWidth(),
                color = AppColors.Primary,
                trackColor = AppColors.PrimarySoft,
            )
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onCancel) { Text("取消查询", color = AppColors.Primary) }
            }
        }
    }
}

/** 设备卡：图标块 + 名称/位置 + 最近巡检 + 状态胶囊 + 箭头。 */
@Composable
private fun TaskCard(
    task: InspectionTask,
    done: Boolean,
    modifier: Modifier = Modifier,
    recent: String? = null,
    onClick: () -> Unit,
) {
    val status = if (done) "已完成" else "待巡检"
    AppCard(
        onClick = onClick,
        modifier = modifier.testTag("task_${task.id}"),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
        verticalSpacing = 0.dp,
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            IconTile(
                iconRes = R.drawable.ic_nav_inspection,
                tint = if (done) AppColors.OnAccent else AppColors.Accent,
                container = if (done) AppColors.Success else AppColors.Primary,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    task.deviceName,
                    style = AppText.Card,
                    color = AppColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    task.location,
                    style = AppText.Caption,
                    color = AppColors.TextSecondary,
                )
                if (recent != null) {
                    Text(
                        "最近巡检 $recent",
                        style = AppText.num(AppText.Caption),
                        color = AppColors.TextTertiary,
                    )
                }
            }
            StatusTag(status, if (done) TagTone.DONE else TagTone.PENDING)
            Icon(
                painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = AppColors.TextTertiary,
            )
        }
    }
}

/** 最近巡检时间文案：今天显示「今天 HH:mm」，其他日期显示「M/d HH:mm」。 */
private fun recentLabel(millis: Long): String {
    val now = Calendar.getInstance()
    val target = Calendar.getInstance().apply { timeInMillis = millis }
    val pattern = if (
        now.get(Calendar.YEAR) == target.get(Calendar.YEAR) &&
        now.get(Calendar.DAY_OF_YEAR) == target.get(Calendar.DAY_OF_YEAR)
    ) "今天 HH:mm" else "M/d HH:mm"
    return SimpleDateFormat(pattern, Locale.getDefault()).format(Date(millis))
}

package com.example.inspectionlab4

import android.widget.Toast
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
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
    var draftInspector by rememberSaveable { mutableStateOf("") }

    val tasks = if (state.phase == LoadPhase.SUCCESS) state.tasks else emptyList()
    val total = tasks.size
    val done = tasks.count { it.id in recordedTasks }
    val pending = total - done
    val pct = if (total == 0) 0f else done.toFloat() / total
    val flat = query.isNotBlank() || filter != "all"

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

    LazyColumn(
        Modifier.fillMaxSize().background(AppColors.PageBackground),
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            HomeHero(
                inspectorName = inspectorName,
                total = total,
                done = done,
                pending = pending,
                pct = pct,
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
                            Toast.makeText(context, "当前巡检员已更新为 $name", Toast.LENGTH_SHORT).show()
                        }
                    }
                },
            )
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
                    MessagePanel(state.message.ifEmpty { "输入教室后查询巡检任务。" })
                }
            }

            LoadPhase.LOADING -> items(3) { index ->
                SkeletonCard(Modifier.padding(horizontal = AppDimens.PagePadding), lines = if (index == 2) 1 else 2)
            }

            LoadPhase.EMPTY -> item {
                Box(Modifier.padding(horizontal = AppDimens.PagePadding)) {
                    MessagePanel("该教室暂无巡检任务", iconRes = R.drawable.ic_info)
                }
            }

            LoadPhase.ERROR -> item {
                Box(Modifier.padding(horizontal = AppDimens.PagePadding)) {
                    MessagePanel(
                        text = "查询失败：${state.message}",
                        isError = true,
                        iconRes = R.drawable.ic_warning,
                        actionText = "重试",
                        onAction = { controller.load(retry = true) },
                    )
                }
            }

            LoadPhase.SUCCESS -> {
                if (total == 0) {
                    item {
                        Box(Modifier.padding(horizontal = AppDimens.PagePadding)) {
                            MessagePanel("该教室暂无巡检任务", iconRes = R.drawable.ic_info)
                        }
                    }
                } else {
                    item {
                        Column(
                            Modifier.padding(horizontal = AppDimens.PagePadding),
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
                        if (shown.isEmpty()) {
                            item {
                                Box(Modifier.padding(horizontal = AppDimens.PagePadding)) {
                                    MessagePanel("没有符合条件的设备", iconRes = R.drawable.ic_search)
                                }
                            }
                        } else {
                            items(shown, key = { it.id }) { task ->
                                TaskCard(
                                    task = task,
                                    done = task.id in recordedTasks,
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
                                items = doneTasks,
                                initiallyExpanded = false,
                                modifier = Modifier.padding(horizontal = AppDimens.PagePadding),
                            ) { task ->
                                TaskCard(task = task, done = true, onClick = { onOpen(task) })
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 深绿头部：品牌标签、标题、巡检员卡（可就地修改）、进度环与三项统计。 */
@Composable
private fun HomeHero(
    inspectorName: String,
    total: Int,
    done: Int,
    pending: Int,
    pct: Float,
    editingInspector: Boolean,
    draftInspector: String,
    onDraft: (String) -> Unit,
    onToggleEdit: () -> Unit,
    onSaveInspector: () -> Unit,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(bottomStart = AppDimens.RadiusXl, bottomEnd = AppDimens.RadiusXl))
            .background(AppColors.Hero)
            .padding(horizontal = AppDimens.PagePadding, vertical = 18.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(
                "CAMPUS ROUNDS",
                style = MaterialTheme.typography.labelSmall,
                color = AppColors.OnHeroTertiary,
                letterSpacing = 2.sp,
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("设备巡检", style = MaterialTheme.typography.displaySmall, color = AppColors.OnHero)
                Text(
                    "校园设备巡检 · 选择教室后查询任务",
                    style = MaterialTheme.typography.bodySmall,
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
                            style = MaterialTheme.typography.labelSmall,
                            color = AppColors.OnHeroTertiary,
                        )
                        Text(
                            inspectorName.ifBlank { "未设置" },
                            style = MaterialTheme.typography.titleMedium,
                            color = AppColors.OnHero,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("saved_inspector_name"),
                        )
                    }
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color.White.copy(alpha = if (editingInspector) 0.24f else 0.14f))
                            .clickable(onClick = onToggleEdit)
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
                            style = MaterialTheme.typography.labelMedium,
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
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = AppColors.OnHeroTertiary,
                                )
                            },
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

            if (total > 0) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    ProgressRing(progress = pct, size = 96.dp, stroke = 9.dp) {
                        Text(
                            "${(pct * 100).roundToInt()}%",
                            style = MaterialTheme.typography.titleLarge,
                            color = AppColors.OnHero,
                        )
                    }
                    Row(
                        Modifier.weight(1f),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        HeroStat("已完成", done, AppColors.Accent)
                        HeroStat("待完成", pending, AppColors.OnHero)
                        HeroStat("总数", total, AppColors.OnHero)
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroStat(label: String, value: Int, color: Color) {
    val animated by androidx.compose.animation.core.animateIntAsState(
        targetValue = value,
        animationSpec = tween(600, easing = AppMotion.Ease),
        label = "stat_$label",
    )
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            animated.toString(),
            style = MaterialTheme.typography.headlineSmall,
            color = color,
        )
        Text(label, style = MaterialTheme.typography.labelSmall, color = AppColors.OnHeroTertiary)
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
        SectionHeader("查询教室", iconRes = R.drawable.ic_search)
        OutlinedTextField(
            value = room,
            onValueChange = onRoomChange,
            label = { Text("教室（例如 A203、A204）") },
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
            modifier = Modifier.fillMaxWidth().testTag("room"),
        )
        PrimaryButton(
            text = "查询设备",
            enabled = !loading && room.isNotBlank(),
            loading = loading,
            leadingIconRes = R.drawable.ic_search,
            modifier = Modifier.fillMaxWidth().testTag("load"),
            onClick = onQuery,
        )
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

/** 设备卡：图标块 + 名称/位置 + 状态胶囊 + 箭头。 */
@Composable
private fun TaskCard(
    task: InspectionTask,
    done: Boolean,
    modifier: Modifier = Modifier,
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
                    style = MaterialTheme.typography.titleMedium,
                    color = AppColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    task.location,
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.TextSecondary,
                )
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

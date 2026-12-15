package com.example.inspectionlab4

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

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

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = AppDimens.PagePadding, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(AppDimens.CardGap),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "设备巡检",
                    style = MaterialTheme.typography.headlineMedium,
                    color = AppColors.TextPrimary,
                )
                Text(
                    "校园设备巡检 · 选择教室后查询巡检任务",
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.TextSecondary,
                )
            }
        }

        item {
            AppCard {
                SectionHeader("巡检员设置", iconRes = R.drawable.ic_person)
                InspectorNameSettings()
            }
        }

        item {
            AppCard {
                SectionHeader("查询教室", iconRes = R.drawable.ic_search)
                OutlinedTextField(
                    value = controller.room,
                    onValueChange = controller::selectRoom,
                    label = { Text("教室（例如 A203、A204）") },
                    leadingIcon = {
                        Icon(painterResource(R.drawable.ic_location), null, Modifier.size(18.dp), tint = AppColors.TextTertiary)
                    },
                    enabled = !loading,
                    singleLine = true,
                    shape = RoundedCornerShape(AppDimens.FieldCorner),
                    colors = appFieldColors(),
                    modifier = Modifier.fillMaxWidth().testTag("room"),
                )
                PrimaryButton(
                    text = "查询设备",
                    enabled = !loading && controller.room.isNotBlank(),
                    loading = loading,
                    leadingIconRes = R.drawable.ic_search,
                    modifier = Modifier.fillMaxWidth().testTag("load"),
                    onClick = { controller.load() },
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
                        TextButton(onClick = controller::cancel) { Text("取消查询") }
                    }
                }
            }
        }

        if (state.phase != LoadPhase.SUCCESS && !loading) {
            item {
                TextButton(onClick = {
                    onOpen(InspectionTask("demo-projector", "投影仪（本地示例）", "A203", "待巡检"))
                }) { Text("打开本地示例设备") }
            }
        }

        when (state.phase) {
            LoadPhase.INITIAL -> item {
                MessagePanel(state.message.ifEmpty { "输入教室后查询巡检任务。" })
            }

            LoadPhase.LOADING -> item {
                MessagePanel("正在查询该教室设备…", iconRes = R.drawable.ic_refresh)
            }

            LoadPhase.EMPTY -> item {
                MessagePanel("该教室暂无巡检任务")
            }

            LoadPhase.ERROR -> item {
                MessagePanel(
                    text = "查询失败：${state.message}",
                    isError = true,
                    iconRes = R.drawable.ic_warning,
                    actionText = "重试",
                    onAction = { controller.load(retry = true) },
                )
            }

            LoadPhase.SUCCESS -> {
                item {
                    SectionHeader(
                        text = "设备列表",
                        trailing = {
                            Text(
                                "${state.tasks.size} 台",
                                style = MaterialTheme.typography.bodySmall,
                                color = AppColors.TextSecondary,
                            )
                        },
                    )
                }
                items(state.tasks, key = { it.id }) { task ->
                    val status = if (task.id in recordedTasks) "已完成" else task.status
                    DeviceCard(task = task, status = status, onClick = { onOpen(task) })
                }
            }
        }
    }
}

@Composable
private fun DeviceCard(task: InspectionTask, status: String, onClick: () -> Unit) {
    val tone = when (status) {
        "已完成" -> TagTone.DONE
        "待巡检" -> TagTone.PENDING
        else -> TagTone.NEUTRAL
    }
    AppCard(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
        verticalSpacing = 0.dp,
        modifier = Modifier.testTag("task_${task.id}"),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    task.deviceName,
                    style = MaterialTheme.typography.titleMedium,
                    color = AppColors.TextPrimary,
                )
                Text(
                    task.location,
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.TextSecondary,
                )
            }
            StatusTag(status, tone)
            Icon(
                painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = AppColors.TextTertiary,
            )
        }
    }
}

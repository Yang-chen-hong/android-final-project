package com.example.campusinspection.ui.list

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.campusinspection.data.Classrooms
import com.example.campusinspection.data.InspectionTask
import com.example.campusinspection.data.InspectionUiState
import com.example.campusinspection.data.LoadPhase
import com.example.campusinspection.data.loadInspectionTasks
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
fun TaskListScreen(
    onBack: () -> Unit,
    onTaskClick: (InspectionTask, String) -> Unit
) {
    var room by remember { mutableStateOf(Classrooms.ALL.first()) }
    var state by remember { mutableStateOf(InspectionUiState()) }
    var job by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()

    fun load() {
        job?.cancel()
        state = InspectionUiState(LoadPhase.LOADING)
        job = scope.launch {
            state = try {
                val tasks = loadInspectionTasks(room)
                if (tasks.isEmpty()) {
                    InspectionUiState(LoadPhase.EMPTY)
                } else {
                    InspectionUiState(LoadPhase.SUCCESS, tasks = tasks)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                InspectionUiState(LoadPhase.ERROR, message = e.message ?: "未知错误")
            }
        }
    }

    LaunchedEffect(Unit) { load() }

    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("巡检任务", style = MaterialTheme.typography.headlineSmall)
                TextButton(onClick = onBack) { Text("返回首页") }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Classrooms.ALL.forEach { item ->
                    FilterChip(
                        selected = room == item,
                        onClick = {
                            room = item
                            load()
                        },
                        label = { Text(item) }
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(onClick = { load() }, enabled = state.phase != LoadPhase.LOADING) {
                    Text("加载 $room")
                }
                if (state.phase == LoadPhase.LOADING) {
                    OutlinedButton(onClick = {
                        job?.cancel()
                        state = InspectionUiState(message = "请求已取消，可重新加载")
                    }) { Text("取消请求") }
                }
            }

            HorizontalDivider()

            when (state.phase) {
                LoadPhase.INITIAL -> Text(
                    state.message.ifEmpty { "请选择教室并加载任务" },
                    style = MaterialTheme.typography.bodyMedium
                )

                LoadPhase.LOADING -> {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("正在加载 $room，请稍候…", style = MaterialTheme.typography.bodySmall)
                }

                LoadPhase.EMPTY -> Text("$room 暂无巡检任务", style = MaterialTheme.typography.bodyMedium)

                LoadPhase.ERROR -> {
                    Text(
                        "加载失败：${state.message}",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        "请确认教师电脑上的接口服务已启动（默认 8765 端口）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(onClick = { load() }) { Text("重试") }
                }

                LoadPhase.SUCCESS -> {
                    val done = state.tasks.count { it.status == "已完成" }
                    Text(
                        "$room · 共${state.tasks.size}项 · 已完成${done}项 · 待巡检${state.tasks.size - done}项",
                        style = MaterialTheme.typography.titleSmall
                    )
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(state.tasks, key = { it.id }) { task ->
                            TaskCard(task, onClick = { onTaskClick(task, room) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TaskCard(task: InspectionTask, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = task.deviceName,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = task.status,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (task.status == "已完成") MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = "${task.id} · ${task.location}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

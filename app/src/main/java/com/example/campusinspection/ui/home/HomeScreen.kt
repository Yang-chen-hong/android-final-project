package com.example.campusinspection.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.campusinspection.data.prefs.InspectorPrefs
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(
    onInspect: () -> Unit,
    onHistory: () -> Unit,
    onTrack: () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { InspectorPrefs(context) }
    val savedName by prefs.name.collectAsState(initial = "")
    val scope = rememberCoroutineScope()

    var input by remember { mutableStateOf("") }
    var tip by remember { mutableStateOf("") }

    LaunchedEffect(savedName) {
        if (savedName.isNotEmpty() && input.isBlank()) input = savedName
    }

    Surface(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("校园设备巡检", style = MaterialTheme.typography.headlineMedium)
            Text(
                "智能终端应用 · 综合大作业",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(
                    Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("巡检员", style = MaterialTheme.typography.titleSmall)
                    OutlinedTextField(
                        value = input,
                        onValueChange = {
                            input = it
                            tip = ""
                        },
                        label = { Text("姓名") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = {
                                val name = input.trim()
                                if (name.isEmpty()) {
                                    tip = "请先填写姓名"
                                } else {
                                    scope.launch {
                                        prefs.save(name)
                                        tip = "已保存，重启后仍会保留"
                                    }
                                }
                            }
                        ) { Text("保存姓名") }
                        Text(
                            text = if (savedName.isEmpty()) "尚未设置巡检员" else "当前：$savedName",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (tip.isNotEmpty()) {
                        Text(tip, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }

            Text("功能入口", style = MaterialTheme.typography.titleMedium)

            EntryCard(
                title = "设备巡检",
                desc = "选择教室 → 查询设备 → 填写记录并保存",
                onClick = onInspect
            )
            EntryCard(
                title = "巡检历史",
                desc = "查看已保存的巡检记录与详情",
                onClick = onHistory
            )
            EntryCard(
                title = "定位与轨迹",
                desc = "开始连续定位，绘制轨迹并保存回看",
                onClick = onTrack
            )

            Spacer(Modifier.height(8.dp))
            Text(
                "提示：定位轨迹需要授予位置权限；设备查询需要教师电脑上的接口服务已启动。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun EntryCard(title: String, desc: String, onClick: () -> Unit) {
    ElevatedCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.elevatedCardColors()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                desc,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

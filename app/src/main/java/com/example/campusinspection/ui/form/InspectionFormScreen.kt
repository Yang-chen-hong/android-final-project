package com.example.campusinspection.ui.form

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import com.example.campusinspection.data.local.AppDatabase
import com.example.campusinspection.data.local.InspectionRecordEntity
import com.example.campusinspection.data.prefs.InspectorPrefs
import kotlinx.coroutines.launch

@Composable
fun InspectionFormScreen(
    taskId: String,
    room: String,
    deviceName: String,
    defaultAddress: String,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { InspectorPrefs(context) }
    val inspector by prefs.name.collectAsState(initial = "")
    val dao = remember { AppDatabase.get(context).inspectionDao() }
    val scope = rememberCoroutineScope()

    var address by remember { mutableStateOf(defaultAddress) }
    var note by remember { mutableStateOf("") }
    var statusTip by remember { mutableStateOf("") }

    Surface(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("巡检记录", style = MaterialTheme.typography.headlineSmall)
                TextButton(onClick = onBack) { Text("返回") }
            }

            Text(deviceName, style = MaterialTheme.typography.titleMedium)
            Text(
                "$taskId · $room · 巡检员：${inspector.ifBlank { "未设置" }}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedTextField(
                value = address,
                onValueChange = { address = it },
                label = { Text("设备地址") },
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("巡检备注") },
                minLines = 3,
                modifier = Modifier.fillMaxWidth()
            )

            // TODO 成员A：在此补充拍照 / 相册选图与缩略图预览（最多 3 张）
            Text(
                "现场照片：待接入（拍照 / 相册）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Button(
                onClick = {
                    scope.launch {
                        dao.insert(
                            InspectionRecordEntity(
                                taskId = taskId,
                                room = room,
                                deviceName = deviceName,
                                address = address.trim(),
                                note = note.trim(),
                                inspector = inspector.ifBlank { "未设置" },
                                createdAt = System.currentTimeMillis()
                            )
                        )
                        statusTip = "已保存，可在「巡检历史」中查看"
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("保存记录") }

            if (statusTip.isNotEmpty()) {
                Text(statusTip, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

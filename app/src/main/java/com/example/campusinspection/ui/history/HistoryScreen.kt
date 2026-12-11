package com.example.campusinspection.ui.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.campusinspection.data.local.AppDatabase
import com.example.campusinspection.data.local.InspectionRecordEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val timeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA)

@Composable
fun HistoryScreen(
    onBack: () -> Unit,
    onOpenRecord: (Long) -> Unit
) {
    val context = LocalContext.current
    val dao = remember { AppDatabase.get(context).inspectionDao() }
    val records by dao.observeAll().collectAsState(initial = emptyList())

    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("巡检历史", style = MaterialTheme.typography.headlineSmall)
                TextButton(onClick = onBack) { Text("返回首页") }
            }

            if (records.isEmpty()) {
                Text("暂无记录，先去完成一次巡检吧", style = MaterialTheme.typography.bodyMedium)
            } else {
                Text("共 ${records.size} 条记录", style = MaterialTheme.typography.bodySmall)
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(records, key = { it.id }) { record ->
                        HistoryCard(record, onClick = { onOpenRecord(record.id) })
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryCard(record: InspectionRecordEntity, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(record.deviceName, style = MaterialTheme.typography.titleSmall)
            Text(
                "${record.room} · ${timeFormat.format(Date(record.createdAt))} · ${record.inspector}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun HistoryDetailScreen(recordId: Long, onBack: () -> Unit) {
    val context = LocalContext.current
    val dao = remember { AppDatabase.get(context).inspectionDao() }
    var record by remember { mutableStateOf<InspectionRecordEntity?>(null) }

    LaunchedEffect(recordId) {
        record = dao.findById(recordId)
    }

    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("记录详情", style = MaterialTheme.typography.headlineSmall)
                TextButton(onClick = onBack) { Text("返回") }
            }

            val item = record
            if (item == null) {
                Text("记录不存在", style = MaterialTheme.typography.bodyMedium)
            } else {
                Text(item.deviceName, style = MaterialTheme.typography.titleMedium)
                DetailRow("任务编号", item.taskId)
                DetailRow("教室", item.room)
                DetailRow("设备地址", item.address)
                DetailRow("巡检员", item.inspector)
                DetailRow("巡检时间", timeFormat.format(Date(item.createdAt)))
                DetailRow("备注", item.note.ifBlank { "（未填写）" })
                // TODO 成员A：在这里回看保存的照片缩略图
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            label,
            modifier = Modifier.weight(0.3f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            value,
            modifier = Modifier.weight(0.7f),
            style = MaterialTheme.typography.bodyMedium
        )
    }
}

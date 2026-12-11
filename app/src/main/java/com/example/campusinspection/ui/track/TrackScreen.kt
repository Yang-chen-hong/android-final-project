package com.example.campusinspection.ui.track

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.campusinspection.data.local.AppDatabase
import com.example.campusinspection.data.local.TrackEntity
import com.example.campusinspection.data.local.TrackPointEntity
import com.example.campusinspection.data.prefs.InspectorPrefs
import com.example.campusinspection.location.TrackPoint
import com.example.campusinspection.location.TrackRecorder
import com.example.campusinspection.map.AmapTrackMap
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun TrackScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { InspectorPrefs(context) }
    val inspector by prefs.name.collectAsState(initial = "")
    val dao = remember { AppDatabase.get(context).trackDao() }
    val recorder = remember { TrackRecorder(context) }
    val scope = rememberCoroutineScope()

    var permissionGranted by remember { mutableStateOf(recorder.hasPermission()) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        permissionGranted = recorder.hasPermission()
    }
    LaunchedEffect(Unit) {
        if (!permissionGranted) {
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    val tracks by dao.observeTracks().collectAsState(initial = emptyList())
    var previewId by remember { mutableStateOf<Long?>(null) }
    var previewPoints by remember { mutableStateOf<List<TrackPoint>>(emptyList()) }
    LaunchedEffect(previewId) {
        val id = previewId
        previewPoints = if (id == null) {
            emptyList()
        } else {
            dao.pointsOf(id).map {
                TrackPoint(it.latitude, it.longitude, it.timeMillis, it.accuracy)
            }
        }
    }
    val displayPoints = if (previewId == null) recorder.points else previewPoints

    var elapsed by remember { mutableStateOf(0L) }
    LaunchedEffect(recorder.recording, recorder.points.size) {
        while (recorder.recording) {
            elapsed = recorder.elapsedMillis()
            delay(1000L)
        }
        elapsed = recorder.elapsedMillis()
    }

    var showSaveDialog by remember { mutableStateOf(false) }
    var trackName by remember { mutableStateOf("") }
    var savedTip by remember { mutableStateOf("") }

    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("定位与轨迹", style = MaterialTheme.typography.headlineSmall)
                TextButton(onClick = onBack) { Text("返回首页") }
            }

            Text(
                text = if (previewId != null) "正在回看历史轨迹" else recorder.message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Box(
                Modifier
                    .fillMaxWidth()
                    .height(240.dp)
                    .clip(RoundedCornerShape(14.dp))
            ) {
                AmapTrackMap(points = displayPoints, modifier = Modifier.fillMaxSize())
                if (displayPoints.isEmpty()) {
                    Text(
                        "开始记录后在此绘制轨迹",
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(8.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                StatItem("采样点", "${displayPoints.size} 个")
                StatItem(
                    "距离",
                    formatDistance(
                        if (previewId == null) recorder.distanceMeters() else distanceOf(previewPoints)
                    )
                )
                StatItem("时长", formatDuration(if (previewId == null) elapsed else 0L))
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = !recorder.recording && permissionGranted,
                    onClick = {
                        previewId = null
                        savedTip = ""
                        recorder.start()
                    }
                ) { Text("开始记录") }

                OutlinedButton(
                    enabled = recorder.recording,
                    onClick = {
                        recorder.stop()
                        trackName = "校园轨迹 ${trackTimeFormat.format(Date(System.currentTimeMillis()))}"
                        showSaveDialog = true
                    }
                ) { Text("结束并保存") }

                OutlinedButton(
                    enabled = !recorder.recording && recorder.points.isNotEmpty(),
                    onClick = { recorder.clear() }
                ) { Text("清空") }
            }

            if (!permissionGranted) {
                Text(
                    "未授予位置权限，无法开始记录。请点击开始记录重新授权。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            if (savedTip.isNotEmpty()) {
                Text(savedTip, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }

            HorizontalDivider()
            Text("历史轨迹（点击回看）", style = MaterialTheme.typography.titleSmall)

            if (tracks.isEmpty()) {
                Text("暂无保存的轨迹", style = MaterialTheme.typography.bodySmall)
            } else {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(tracks, key = { it.id }) { track ->
                        TrackRow(
                            track = track,
                            selected = previewId == track.id,
                            enabled = !recorder.recording,
                            onClick = { previewId = if (previewId == track.id) null else track.id }
                        )
                    }
                }
            }
        }
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            title = { Text("保存轨迹") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = trackName,
                        onValueChange = { trackName = it },
                        label = { Text("轨迹名称") },
                        singleLine = true
                    )
                    Text(
                        "共 ${recorder.points.size} 个采样点，${formatDistance(recorder.distanceMeters())}",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val name = trackName.ifBlank { "未命名轨迹" }
                    val snapshot = recorder.points
                    val started = recorder.startedAt
                    val ended = recorder.endedAt
                    val distance = recorder.distanceMeters()
                    scope.launch {
                        val trackId = dao.insertTrack(
                            TrackEntity(
                                name = name,
                                inspector = inspector.ifBlank { "未设置" },
                                startedAt = started,
                                endedAt = ended,
                                distanceMeters = distance,
                                pointCount = snapshot.size
                            )
                        )
                        dao.insertPoints(
                            snapshot.map {
                                TrackPointEntity(
                                    trackId = trackId,
                                    latitude = it.latitude,
                                    longitude = it.longitude,
                                    timeMillis = it.timeMillis,
                                    accuracy = it.accuracy
                                )
                            }
                        )
                        savedTip = "已保存「$name」，可在下方历史轨迹中回看"
                        showSaveDialog = false
                        recorder.clear()
                    }
                }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun StatItem(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleMedium)
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun TrackRow(
    track: TrackEntity,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        enabled = enabled,
        colors = if (selected) {
            CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        } else {
            CardDefaults.cardColors()
        },
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(track.name, style = MaterialTheme.typography.titleSmall)
            Text(
                "${trackTimeFormat.format(Date(track.startedAt))} · ${track.pointCount} 点 · " +
                    formatDistance(track.distanceMeters) + " · ${track.inspector}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private val trackTimeFormat = SimpleDateFormat("MM-dd HH:mm", Locale.CHINA)

private fun formatDistance(meters: Double): String =
    if (meters >= 1000) {
        String.format(Locale.CHINA, "%.2f km", meters / 1000)
    } else {
        String.format(Locale.CHINA, "%.0f m", meters)
    }

private fun formatDuration(millis: Long): String {
    val totalSeconds = millis / 1000
    return String.format(Locale.CHINA, "%02d:%02d", totalSeconds / 60, totalSeconds % 60)
}

private fun distanceOf(points: List<TrackPoint>): Double {
    var total = 0.0
    points.zipWithNext { a, b ->
        val result = FloatArray(1)
        android.location.Location.distanceBetween(
            a.latitude, a.longitude, b.latitude, b.longitude, result
        )
        total += result[0]
    }
    return total
}

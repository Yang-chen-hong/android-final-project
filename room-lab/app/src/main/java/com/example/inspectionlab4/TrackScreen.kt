package com.example.inspectionlab4

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 定位与轨迹页：授权 → 开始/结束连续定位 → 保存轨迹 → 地图回看。 */
@Composable
fun TrackScreen() {
    val context = LocalContext.current
    val inspectorFlow = remember { InspectorNameStore.observe(context) }
    val inspector by inspectorFlow.collectAsState(initial = "未设置")
    val dao = remember { InspectionDatabase.get(context).trackDao() }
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

    Column(
        Modifier
            .fillMaxSize()
            .background(AppColors.PageBackground)
            .padding(horizontal = AppDimens.PagePadding, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "定位与轨迹",
                    style = MaterialTheme.typography.headlineMedium,
                    color = AppColors.TextPrimary,
                )
                Text(
                    "真实定位记录的校园巡检路线",
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.TextSecondary,
                )
            }
            StatusTag(
                text = if (recorder.recording) "记录中" else if (previewId != null) "回看" else "待机",
                tone = if (recorder.recording) TagTone.DONE else TagTone.NEUTRAL
            )
        }

        Box(
            Modifier
                .fillMaxWidth()
                .height(300.dp)
                .clip(RoundedCornerShape(AppDimens.CardCorner))
                .background(AppColors.Muted)
        ) {
            AmapTrackMap(points = displayPoints, modifier = Modifier.fillMaxSize())
            if (displayPoints.isEmpty()) {
                Text(
                    "开始记录后在此绘制轨迹",
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(8.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.TextSecondary
                )
            }
            // 地图浮层：距离 / 时长（对应 Figma 轨迹页的浮动统计卡）
            Row(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TrackFloatStat(
                    label = "距离",
                    value = formatDistance(
                        if (previewId == null) recorder.distanceMeters() else distanceOf(previewPoints)
                    ),
                )
                TrackFloatStat(
                    label = "时长",
                    value = formatDuration(if (previewId == null) elapsed else 0L),
                )
            }
            // 左下状态浮层
            Row(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(10.dp)
                    .clip(RoundedCornerShape(AppDimens.RadiusMd))
                    .background(Color.White.copy(alpha = 0.92f))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    painterResource(R.drawable.ic_target),
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = AppColors.Primary
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (previewId != null) "正在回看历史轨迹" else recorder.message,
                    style = MaterialTheme.typography.labelMedium,
                    color = AppColors.TextSecondary
                )
            }
        }

        AppCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp), verticalSpacing = 0.dp) {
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
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PrimaryButton(
                text = "开始记录",
                enabled = !recorder.recording && permissionGranted,
                leadingIconRes = R.drawable.ic_play,
                modifier = Modifier.weight(1f),
                onClick = {
                    previewId = null
                    savedTip = ""
                    recorder.start()
                },
            )

            PrimaryButton(
                text = "结束并保存",
                enabled = recorder.recording,
                leadingIconRes = R.drawable.ic_stop,
                tone = AppButtonTone.SOFT,
                modifier = Modifier.weight(1f),
                onClick = {
                    recorder.stop()
                    trackName = "校园轨迹 ${trackTimeFormat.format(Date(System.currentTimeMillis()))}"
                    showSaveDialog = true
                },
            )
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(
                enabled = !recorder.recording && recorder.points.isNotEmpty(),
                onClick = { recorder.clear() }
            ) { Text("清空", color = AppColors.TextSecondary) }
        }

        if (!permissionGranted) {
            MessagePanel(
                text = "未授予位置权限，无法开始记录。请点击开始记录重新授权。",
                isError = true,
                iconRes = R.drawable.ic_warning
            )
        }
        if (savedTip.isNotEmpty()) {
            AppSnackbar(text = savedTip)
        }

        Text(
            "历史轨迹（点击回看）",
            style = MaterialTheme.typography.titleMedium,
            color = AppColors.TextPrimary
        )

        if (tracks.isEmpty()) {
            MessagePanel("暂无保存的轨迹", iconRes = R.drawable.ic_info)
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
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
                                inspector = inspector,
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
        Text(
            value,
            style = MaterialTheme.typography.titleLarge,
            color = AppColors.TextPrimary
        )
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = AppColors.TextTertiary
        )
    }
}

/** 地图上的浮动统计小卡。 */
@Composable
private fun TrackFloatStat(label: String, value: String) {
    Column(
        Modifier
            .clip(RoundedCornerShape(AppDimens.RadiusMd))
            .background(AppColors.CardBackground.copy(alpha = 0.94f))
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = AppColors.TextTertiary)
        Text(value, style = MaterialTheme.typography.titleSmall, color = AppColors.TextPrimary)
    }
}

@Composable
private fun TrackRow(
    track: TrackEntity,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    AppCard(
        onClick = { if (enabled) onClick() },
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(12.dp),
        verticalSpacing = 0.dp
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            IconTile(
                iconRes = R.drawable.ic_nav_track,
                tint = if (selected) AppColors.OnAccent else AppColors.Accent,
                container = if (selected) AppColors.Success else AppColors.Primary,
                size = 40.dp
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    track.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = AppColors.TextPrimary
                )
                Text(
                    "${trackTimeFormat.format(Date(track.startedAt))} · ${track.pointCount} 点 · " +
                        formatDistance(track.distanceMeters) + " · ${track.inspector}",
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.TextSecondary
                )
            }
            if (selected) {
                Icon(
                    painterResource(R.drawable.ic_check),
                    contentDescription = "正在回看",
                    modifier = Modifier.size(18.dp),
                    tint = AppColors.Success
                )
            }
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

package com.example.inspectionlab4

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 定位与轨迹页（对应 Figma `screens/Track.tsx`）。
 *
 * 布局：整页是**一个** [LazyColumn]（地图 Hero → 圆角抽屉 → 历史轨迹列表 → 页脚），
 * 列表与地图共享同一滚动容器，保存多条轨迹后可一路滚到底部，不存在嵌套滚动冲突。
 *
 * 业务保持真实：高德地图 + 本机 GPS 记录/回放，不使用模拟轨迹；Figma 里的
 * 「模拟定位 / 示意地图」文案与装饰性图层按钮在真实数据场景下改为真实文案与真实反馈。
 */
@Composable
fun TrackScreen() {
    val context = LocalContext.current
    val inspectorFlow = remember { InspectorNameStore.observe(context) }
    val inspector by inspectorFlow.collectAsState(initial = "未设置")
    val dao = remember { InspectionDatabase.get(context).trackDao() }
    val recorder = remember { TrackRecorder(context) }
    val scope = rememberCoroutineScope()
    val toastState = rememberToastState()

    // 不在进入页面时打扰式弹权限：未授权时页面展示说明面板，用户点「开始记录」时再走系统授权，
    // 授权通过后自动开始记录（见 permissionLauncher 回调），符合 Figma 的首屏无弹窗状态。
    var permissionGranted by remember { mutableStateOf(recorder.hasPermission()) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        permissionGranted = recorder.hasPermission()
        // 用户刚刚在系统弹窗里点了允许：直接开始记录，不必再点一次「开始记录」
        if (permissionGranted && !recorder.recording) {
            toastState.hide()
            if (!recorder.start()) {
                toastState.show(
                    recorder.message.ifBlank { "无法开始记录，请检查系统定位服务" },
                    error = true
                )
            }
        }
    }

    val tracks by dao.observeTracks().collectAsState(initial = emptyList())

    // ---- 回放状态（真实历史轨迹）----
    var replayId by remember { mutableStateOf<Long?>(null) }
    var replayPoints by remember { mutableStateOf<List<TrackPoint>>(emptyList()) }
    var replayIndex by remember { mutableStateOf(0) }
    var replayPlaying by remember { mutableStateOf(false) }
    // 回放累计距离：进入回放时预计算一次，tick 时 O(1) 读取（避免每 80ms 重新 O(n²) 求距离）
    var replayCumDist by remember { mutableStateOf<List<Double>>(emptyList()) }
    LaunchedEffect(replayId) {
        val id = replayId
        if (id == null) {
            replayPoints = emptyList()
            replayCumDist = emptyList()
            replayIndex = 0
            replayPlaying = false
        } else {
            val loaded = dao.pointsOf(id).map {
                TrackPoint(it.latitude, it.longitude, it.timeMillis, it.accuracy)
            }
            replayPoints = loaded
            replayCumDist = cumulativeDistances(loaded)
            replayIndex = 0
            replayPlaying = loaded.size > 1
            if (loaded.isEmpty()) {
                // 没有任何采样点的历史轨迹无法回放：给出明确反馈并退出回放态
                toastState.show("该轨迹没有采样点，无法回放", error = true)
                replayId = null
            }
        }
    }
    LaunchedEffect(replayId, replayPlaying) {
        if (replayId == null || !replayPlaying) return@LaunchedEffect
        while (replayPlaying && replayIndex < replayPoints.size - 1) {
            delay(80L)
            replayIndex += 1
        }
        if (replayPlaying && replayIndex >= replayPoints.size - 1) {
            replayPlaying = false
        }
    }
    val replayTrack = tracks.firstOrNull { it.id == replayId }
    val replayTotal = replayPoints.size
    val replayFinished = replayId != null && replayTotal > 0 && replayIndex >= replayTotal - 1

    fun startReplay(id: Long) {
        replayId = id
        replayIndex = 0
        replayPlaying = true
    }

    fun stopReplay() {
        replayId = null
        replayPoints = emptyList()
        replayIndex = 0
        replayPlaying = false
    }

    // ---- 记录状态 ----
    var elapsed by remember { mutableStateOf(0L) }
    LaunchedEffect(recorder.recording, recorder.points.size) {
        while (recorder.recording) {
            elapsed = recorder.elapsedMillis()
            delay(1000L)
        }
        elapsed = recorder.elapsedMillis()
    }

    // 离开页面时释放定位监听（避免继续占用 GPS 的后台监听器泄漏）；未保存的点不跨页保留
    DisposableEffect(Unit) {
        onDispose {
            if (recorder.recording) {
                recorder.stop()
            }
            recorder.clear()
        }
    }

    // 最近一次「保存成功」的摘要（用于 Figma 的「轨迹已保存 · 距离 · 时长 [回放]」条）。
    // savedNow 只在真正写入 Room 成功后置 true；取消保存 / 保存失败 / 点击历史回放
    // 都不会伪造“已保存”横幅（取消后保留采样点，页面提示“未保存，可重新开始或清空”）。
    var savedNow by remember { mutableStateOf(false) }
    var savedTrackId by remember { mutableStateOf<Long?>(null) }
    var savedDistMeters by remember { mutableStateOf(0.0) }
    var savedSecs by remember { mutableStateOf(0L) }

    var showSaveDialog by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }
    var trackName by remember { mutableStateOf("") }

    // ---- 历史轨迹管理（重命名 / 删除 / GPX 导出）----
    var renameTarget by remember { mutableStateOf<TrackEntity?>(null) }
    var renameText by remember { mutableStateOf("") }
    var renameError by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<TrackEntity?>(null) }
    var deleting by remember { mutableStateOf(false) }
    var exportingId by remember { mutableStateOf<Long?>(null) }
    var pendingExport by remember { mutableStateOf<PendingTrackExport?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(TRACK_GPX_MIME_TYPE)
    ) { uri ->
        val request = pendingExport
        pendingExport = null
        if (uri != null && request != null) {
            scope.launch {
                val result = runCatching {
                    withContext(Dispatchers.IO) {
                        val output = context.contentResolver.openOutputStream(uri)
                            ?: error("无法打开导出文件")
                        output.bufferedWriter(Charsets.UTF_8).use { writer ->
                            writer.write(request.content)
                        }
                    }
                }
                result.onSuccess {
                    toastState.show("已导出 ${request.fileName}")
                }.onFailure { error ->
                    toastState.show(
                        "导出失败：${error.message ?: "无法写入文件"}",
                        error = true,
                    )
                }
            }
        }
    }

    fun exportTrack(track: TrackEntity) {
        if (exportingId != null) return
        if (track.pointCount <= 0) {
            toastState.show("该轨迹没有采样点，无法导出 GPX", error = true)
            return
        }
        exportingId = track.id
        scope.launch {
            try {
                val points = dao.pointsOf(track.id)
                if (points.isEmpty()) {
                    toastState.show("该轨迹没有采样点，无法导出 GPX", error = true)
                } else {
                    val request = withContext(Dispatchers.IO) {
                        PendingTrackExport(
                            fileName = buildTrackGpxFileName(track),
                            content = buildTrackGpx(track, points),
                        )
                    }
                    pendingExport = request
                    exportLauncher.launch(request.fileName)
                }
            } catch (_: Exception) {
                toastState.show("准备导出失败，请重试", error = true)
            } finally {
                exportingId = null
            }
        }
    }

    val hasPending = recorder.points.isNotEmpty() && !recorder.recording
    val ended = savedNow || hasPending
    val recording = recorder.recording
    val shownPoints = if (replayId != null) {
        replayPoints.subList(0, (replayIndex + 1).coerceAtMost(replayPoints.size))
    } else recorder.points

    val statPts = if (replayId != null) shownPoints.size else recorder.points.size
    val statDistMeters = when {
        replayId != null -> replayCumDist.getOrElse(replayIndex) { 0.0 }
        else -> recorder.distanceMeters()
    }
    val statSecs: Long = when {
        replayId != null -> {
            val total = replayTotal
            val fullMs = replayTrack?.let { (it.endedAt - it.startedAt).coerceAtLeast(0L) } ?: 0L
            if (total <= 1) 0L else fullMs * replayIndex / (total - 1) / 1000L
        }
        else -> elapsed / 1000L
    }
    val (distValue, distUnit) = splitDistance(statDistMeters)

    val statusText: String
    val statusColor: Color
    when {
        replayId != null && replayFinished -> {
            statusText = "回放完成"; statusColor = AppColors.Success
        }
        replayId != null && replayPlaying -> {
            statusText = "回放中"; statusColor = AppColors.PrimaryDark
        }
        replayId != null -> {
            statusText = "回放已暂停"; statusColor = AppColors.PrimaryDark
        }
        recording -> {
            statusText = "记录中 · 定位中"; statusColor = AppColors.Danger
        }
        savedNow -> {
            statusText = "记录已结束"; statusColor = AppColors.Success
        }
        hasPending -> {
            // 已结束但未保存（取消保存 / 保存失败）：不冒充“已结束已保存”
            statusText = "待保存"; statusColor = AppColors.Pending
        }
        else -> {
            statusText = "未开始记录"; statusColor = AppColors.TextTertiary
        }
    }

    Box(Modifier.fillMaxSize().background(AppColors.PageBackground)) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().testTag("track_list"),
            contentPadding = PaddingValues(bottom = 28.dp),
        ) {
            // 1) 地图 Hero（372dp，全宽、无裁切；状态胶囊与统计卡浮在地图上）
            item(key = "hero") {
                TrackMapHero(
                    points = shownPoints,
                    statusText = statusText,
                    statusColor = statusColor,
                    pulsing = recording,
                    pts = statPts,
                    distValue = distValue,
                    distUnit = distUnit,
                    secs = statSecs,
                    onLocate = {
                        if (replayId != null) {
                            if (replayTotal > 0) {
                                replayIndex = replayTotal - 1
                                replayPlaying = false
                                toastState.show("已回到轨迹的最新位置")
                            }
                        } else if (shownPoints.isNotEmpty()) {
                            toastState.show("地图已跟随最新轨迹点")
                        } else {
                            toastState.show("暂无定位点，开始记录后显示")
                        }
                    },
                    onLayers = { toastState.show("当前使用高德实时地图图层") },
                )
            }

            // 2) 圆角抽屉：与地图重叠 24dp（Figma -mt-6 rounded-t-[28px]）
            item(key = "sheet") {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .overlapTop(24.dp)
                        .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                        .background(AppColors.PageBackground)
                        .padding(horizontal = AppPageHPadding)
                        .padding(top = 20.dp),
                ) {
                    Box(
                        Modifier
                            .align(Alignment.CenterHorizontally)
                            .padding(bottom = 16.dp)
                            .size(width = 40.dp, height = 4.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(AppColors.TextTertiary.copy(alpha = 0.4f)),
                    )
                    if (replayId != null && replayTrack != null) {
                        ReplayCard(
                            name = replayTrack.name,
                            playing = replayPlaying,
                            finished = replayFinished,
                            index = replayIndex,
                            total = replayTotal,
                            fullDistance = formatDistance(replayCumDist.lastOrNull() ?: 0.0),
                            onToggle = {
                                if (replayFinished) {
                                    replayIndex = 0
                                    replayPlaying = true
                                } else {
                                    replayPlaying = !replayPlaying
                                }
                            },
                            onSeek = { target ->
                                replayIndex = target.coerceIn(0, max(0, replayTotal - 1))
                                replayPlaying = false
                            },
                            onExit = { stopReplay() },
                        )
                    } else {
                        // 主/次操作按钮（Figma size=lg, gap 10dp）
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (recording) {
                                PrimaryButton(
                                    text = "结束并保存",
                                    leadingIconRes = R.drawable.ic_stop,
                                    tone = AppButtonTone.DANGER,
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        recorder.stop()
                                        trackName = "校园轨迹 " + trackTimeFormat.format(Date(System.currentTimeMillis()))
                                        saveError = null
                                        showSaveDialog = true
                                    },
                                )
                            } else {
                                PrimaryButton(
                                    text = if (ended) "重新开始记录" else "开始记录",
                                    leadingIconRes = R.drawable.ic_play,
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        stopReplay()
                                        savedNow = false
                                        savedTrackId = null
                                        toastState.hide()
                                        permissionGranted = recorder.hasPermission()
                                        if (!permissionGranted) {
                                            // 权限被拒 / 被系统设置撤销：重新走系统授权，而不是静默无反应
                                            permissionLauncher.launch(
                                                arrayOf(
                                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                                )
                                            )
                                        } else if (!recorder.start()) {
                                            // 定位服务关闭等失败原因直接反馈给用户（不进入记录态）
                                            toastState.show(
                                                recorder.message.ifBlank { "无法开始记录，请检查系统定位服务" },
                                                error = true
                                            )
                                        }
                                    },
                                )
                            }
                            PrimaryButton(
                                text = "清空",
                                leadingIconRes = R.drawable.ic_delete,
                                tone = AppButtonTone.SOFT,
                                enabled = !recording && (hasPending || savedNow),
                                onClick = {
                                    stopReplay()
                                    savedNow = false
                                    savedTrackId = null
                                    savedDistMeters = 0.0
                                    savedSecs = 0L
                                    recorder.clear()
                                    toastState.hide()
                                },
                            )
                        }
                        if (!permissionGranted) {
                            Spacer(Modifier.height(10.dp))
                            MessagePanel(
                                text = "未授予位置权限，无法开始记录。请点击「开始记录」重新授权。",
                                isError = true,
                                iconRes = R.drawable.ic_warning,
                            )
                        } else if (recording) {
                            Spacer(Modifier.height(10.dp))
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                PulsingDot(AppColors.Danger)
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "正在记录真实定位轨迹，结束后将保存到历史",
                                    style = AppText.Caption,
                                    color = AppColors.TextSecondary,
                                )
                            }
                        } else if (savedNow) {
                            Spacer(Modifier.height(12.dp))
                            SavedBanner(
                                text = "轨迹已保存 · ${formatDistance(savedDistMeters)} · ${formatDuration(savedSecs * 1000L)}",
                                onReplay = {
                                    savedTrackId?.let { startReplay(it) }
                                },
                            )
                        } else if (hasPending) {
                            // 取消保存：不显示“已保存”，保留采样点并明确告知未保存状态
                            Spacer(Modifier.height(10.dp))
                            Text(
                                "记录已结束但尚未保存，可重新开始或清空",
                                style = AppText.Caption,
                                color = AppColors.TextSecondary,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                "点击“开始记录”将使用本机定位记录真实行进轨迹。",
                                style = AppText.Caption,
                                color = AppColors.TextSecondary,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }

            // 3) 历史轨迹标题
            item(key = "history_header") {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AppPageHPadding + 4.dp)
                        .padding(top = 24.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("历史轨迹", style = AppText.Section, color = AppColors.TextPrimary)
                    Text("点击卡片回放 · 可管理", style = AppText.Caption, color = AppColors.TextSecondary)
                }
            }

            // 4) 历史轨迹列表：左 44dp 深绿播放块 + 中 名称/开始时间 + 右 距离/时长·点数（右对齐）
            if (tracks.isEmpty()) {
                item(key = "history_empty") {
                    TrackEmptyState(
                        modifier = Modifier.padding(horizontal = AppPageHPadding),
                    )
                }
            } else {
                items(tracks, key = { it.id }) { track ->
                    val on = replayId == track.id
                    Column(Modifier.padding(horizontal = AppPageHPadding)) {
                        TrackHistoryCard(
                            track = track,
                            selected = on,
                            playing = on && replayPlaying,
                            enabled = !recording,
                            exporting = exportingId == track.id,
                            onClick = {
                                if (!recording) {
                                    if (track.pointCount <= 0) {
                                        toastState.show("该轨迹没有采样点，无法回放", error = true)
                                    } else {
                                        startReplay(track.id)
                                        toastState.hide()
                                    }
                                }
                            },
                            onExport = { exportTrack(track) },
                            onRename = {
                                renameTarget = track
                                renameText = track.name
                                renameError = null
                            },
                            onDelete = { deleteTarget = track },
                        )
                        Spacer(Modifier.height(10.dp))
                    }
                }
            }

            // 5) 页脚说明
            item(key = "footer") {
                Text(
                    "轨迹、距离与时长均来自本机真实定位记录",
                    style = AppText.Caption,
                    color = AppColors.TextTertiary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AppPageHPadding)
                        .padding(top = 8.dp, bottom = 8.dp),
                )
            }
        }

        // 轻提示浮层：不占布局、自动消失（2.6s），不阻挡列表滚动
        AppToastHost(
            state = toastState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = AppPageHPadding, vertical = 16.dp),
        )
    }

    // 保存轨迹对话框（真实写入 Room：TrackEntity + TrackPointEntity）
    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { if (!saving) showSaveDialog = false },
            containerColor = AppColors.Elevated,
            titleContentColor = AppColors.TextPrimary,
            textContentColor = AppColors.TextSecondary,
            title = { Text("保存轨迹", style = AppText.Title, color = AppColors.TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = trackName,
                        onValueChange = { trackName = it },
                        label = { Text("轨迹名称", style = AppText.CaptionMedium) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        textStyle = AppText.Field.copy(color = AppColors.TextPrimary),
                    )
                    Text(
                        "共 ${recorder.points.size} 个采样点，${formatDistance(recorder.distanceMeters())}",
                        style = AppText.num(AppText.Caption),
                        color = AppColors.TextSecondary,
                    )
                    saveError?.let { err ->
                        // 保存失败：对话框内明确展示错误并保留采样点，用户可直接重试
                        Text(
                            err,
                            style = AppText.Caption,
                            color = AppColors.Danger,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !saving,
                    onClick = {
                        if (saving) return@TextButton
                        saving = true
                        saveError = null
                        val name = trackName.ifBlank { "未命名轨迹" }
                        val snapshot = recorder.points
                        val started = recorder.startedAt
                        val endedAt = recorder.endedAt
                        val distance = recorder.distanceMeters()
                        val secs = (endedAt - started).coerceAtLeast(0L) / 1000L
                        scope.launch {
                            try {
                                // 防重复提交：saving=true 期间保存按钮禁用；写入顺序先主表后点表
                                val trackId = dao.insertTrack(
                                    TrackEntity(
                                        name = name,
                                        inspector = inspector,
                                        startedAt = started,
                                        endedAt = endedAt,
                                        distanceMeters = distance,
                                        pointCount = snapshot.size,
                                    )
                                )
                                dao.insertPoints(
                                    snapshot.map {
                                        TrackPointEntity(
                                            trackId = trackId,
                                            latitude = it.latitude,
                                            longitude = it.longitude,
                                            timeMillis = it.timeMillis,
                                            accuracy = it.accuracy,
                                        )
                                    }
                                )
                                showSaveDialog = false
                                recorder.clear()
                                savedNow = true
                                savedTrackId = trackId
                                savedDistMeters = distance
                                savedSecs = secs
                                toastState.show("已保存「$name」，可在下方历史轨迹中回看")
                            } catch (_: Exception) {
                                // 保存失败：不显示“已保存”，保留未保存采样点，对话框内提示并可重试
                                saveError = "保存失败，请重试（采样点仍保留，可直接再次点击保存）"
                                toastState.show("保存失败，请重试", error = true)
                            } finally {
                                saving = false
                            }
                        }
                    }
                ) {
                    Text(
                        if (saving) "保存中…" else "保存",
                        style = AppText.Button,
                        color = AppColors.Primary,
                    )
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !saving,
                    onClick = {
                        showSaveDialog = false
                        saveError = null
                    }
                ) {
                    Text("取消", style = AppText.Button, color = AppColors.TextSecondary)
                }
            },
        )
    }

    // 重命名历史轨迹
    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = {
                if (!renaming) {
                    renameTarget = null
                    renameError = null
                }
            },
            containerColor = AppColors.Elevated,
            titleContentColor = AppColors.TextPrimary,
            textContentColor = AppColors.TextSecondary,
            title = { Text("重命名轨迹", style = AppText.Title, color = AppColors.TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = renameText,
                        onValueChange = {
                            renameText = it.take(MAX_TRACK_NAME_LENGTH)
                            renameError = null
                        },
                        label = { Text("轨迹名称", style = AppText.CaptionMedium) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        textStyle = AppText.Field.copy(color = AppColors.TextPrimary),
                    )
                    Text(
                        "${renameText.length} / $MAX_TRACK_NAME_LENGTH",
                        style = AppText.Caption,
                        color = AppColors.TextTertiary,
                    )
                    renameError?.let { error ->
                        Text(
                            error,
                            style = AppText.Caption,
                            color = AppColors.Danger,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !renaming,
                    onClick = {
                        if (renaming) return@TextButton
                        val newName = renameText.trim()
                        when {
                            newName.isEmpty() -> renameError = "轨迹名称不能为空"
                            newName.length > MAX_TRACK_NAME_LENGTH ->
                                renameError = "轨迹名称最多 $MAX_TRACK_NAME_LENGTH 个字符"
                            else -> {
                                renaming = true
                                renameError = null
                                scope.launch {
                                    try {
                                        val updated = dao.renameTrack(target.id, newName)
                                        if (updated > 0) {
                                            renameTarget = null
                                            toastState.show("已重命名为「$newName」")
                                        } else {
                                            renameError = "该轨迹已不存在"
                                        }
                                    } catch (_: Exception) {
                                        renameError = "重命名失败，请重试"
                                    } finally {
                                        renaming = false
                                    }
                                }
                            }
                        }
                    },
                ) {
                    Text(
                        if (renaming) "保存中…" else "保存",
                        style = AppText.Button,
                        color = AppColors.Primary,
                    )
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !renaming,
                    onClick = {
                        renameTarget = null
                        renameError = null
                    },
                ) {
                    Text("取消", style = AppText.Button, color = AppColors.TextSecondary)
                }
            },
        )
    }

    // 删除历史轨迹（Room 外键级联删除采样点）
    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { if (!deleting) deleteTarget = null },
            containerColor = AppColors.Elevated,
            titleContentColor = AppColors.TextPrimary,
            textContentColor = AppColors.TextSecondary,
            title = { Text("删除轨迹？", style = AppText.Title, color = AppColors.TextPrimary) },
            text = {
                Text(
                    "将删除「${target.name}」及 ${target.pointCount} 个采样点，删除后无法恢复。",
                    style = AppText.Body,
                    color = AppColors.TextSecondary,
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !deleting,
                    onClick = {
                        if (deleting) return@TextButton
                        deleting = true
                        scope.launch {
                            try {
                                if (replayId == target.id) stopReplay()
                                val deleted = dao.deleteTrack(target.id)
                                if (deleted > 0) {
                                    if (savedTrackId == target.id) {
                                        savedNow = false
                                        savedTrackId = null
                                        savedDistMeters = 0.0
                                        savedSecs = 0L
                                    }
                                    toastState.show("已删除轨迹「${target.name}」")
                                } else {
                                    toastState.show("该轨迹已不存在", error = true)
                                }
                                deleteTarget = null
                            } catch (_: Exception) {
                                toastState.show("删除失败，请重试", error = true)
                            } finally {
                                deleting = false
                            }
                        }
                    },
                ) {
                    Text(
                        if (deleting) "删除中…" else "删除",
                        style = AppText.Button,
                        color = AppColors.Danger,
                    )
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !deleting,
                    onClick = { deleteTarget = null },
                ) {
                    Text("取消", style = AppText.Button, color = AppColors.TextSecondary)
                }
            },
        )
    }
}

private val AppPageHPadding = 16.dp
private const val MAX_TRACK_NAME_LENGTH = 60

private data class PendingTrackExport(
    val fileName: String,
    val content: String,
)

/** 让卡片向上重叠 [offset] 并相应减少自身占位高度（对应 Figma 负 margin，如 `-mt-6`）。 */
private fun Modifier.overlapTop(offset: Dp): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    val shift = offset.roundToPx().coerceAtMost(placeable.height)
    layout(placeable.width, placeable.height - shift) {
        placeable.placeRelative(0, -shift)
    }
}

/** 地图 Hero：全宽 372dp 高德地图 + 顶部渐变遮罩 + 标题 + 状态胶囊 + 右侧地图工具 + 底部三张统计卡。 */
@Composable
private fun TrackMapHero(
    points: List<TrackPoint>,
    statusText: String,
    statusColor: Color,
    pulsing: Boolean,
    pts: Int,
    distValue: String,
    distUnit: String,
    secs: Long,
    onLocate: () -> Unit,
    onLayers: () -> Unit,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(372.dp)
            .background(AppColors.Muted),
    ) {
        AmapTrackMap(points = points, modifier = Modifier.fillMaxSize())

        // 顶部渐变遮罩：保证浅色主题下标题在地图/深色底图上仍然可读（Figma h-28 渐变）
        Box(
            Modifier
                .fillMaxWidth()
                .height(118.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            AppColors.PageBackground.copy(alpha = 0.92f),
                            AppColors.PageBackground.copy(alpha = 0.35f),
                            Color.Transparent,
                        )
                    )
                ),
        )

        // 标题行
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = AppPageHPadding)
                .padding(top = 22.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                "定位与轨迹",
                style = AppText.Display,
                color = AppColors.TextPrimary,
                modifier = Modifier.semantics { heading() },
            )
            Row(
                Modifier
                    .padding(top = 4.dp)
                    .appShadow(AppShadows.Card, RoundedCornerShape(999.dp))
                    .clip(RoundedCornerShape(999.dp))
                    .background(AppColors.CardBackground.copy(alpha = 0.9f))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    painterResource(R.drawable.ic_location),
                    contentDescription = null,
                    modifier = Modifier.size(12.dp),
                    tint = AppColors.Primary,
                )
                Text("高德地图", style = AppText.Caption, color = AppColors.TextSecondary)
            }
        }

        // 状态胶囊
        Row(
            Modifier
                .align(Alignment.TopStart)
                .padding(start = AppPageHPadding, top = 82.dp)
                .appShadow(AppShadows.Card, RoundedCornerShape(999.dp))
                .clip(RoundedCornerShape(999.dp))
                .background(AppColors.CardBackground.copy(alpha = 0.95f))
                .semantics { liveRegion = LiveRegionMode.Polite }
                .padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (pulsing) {
                PulsingDot(statusColor)
            } else {
                Box(Modifier.size(10.dp).clip(CircleShape).background(statusColor))
            }
            Text(statusText, style = AppText.ButtonSmall, color = AppColors.TextPrimary)
        }

        // 地图工具（Figma 右上 2 个 44dp 按钮）：回到最新轨迹点 / 图层说明
        Column(
            Modifier
                .align(Alignment.TopEnd)
                .padding(end = 12.dp, top = 80.dp)
                .appShadow(AppShadows.Card, RoundedCornerShape(16.dp))
                .clip(RoundedCornerShape(16.dp))
                .background(AppColors.CardBackground.copy(alpha = 0.95f)),
        ) {
            Box(
                Modifier
                    .size(48.dp)
                    .clickable(role = Role.Button, onClick = onLocate),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(R.drawable.ic_target),
                    contentDescription = "回到最新位置",
                    modifier = Modifier.size(20.dp),
                    tint = AppColors.TextSecondary,
                )
            }
            // 固定 48dp 宽：若用 fillMaxWidth，会把外层 wrap-content 的 Column 撑成整屏宽（图块铺满整行）
            Box(Modifier.width(48.dp).height(1.dp).background(AppColors.Border))
            Box(
                Modifier
                    .size(48.dp)
                    .clickable(role = Role.Button, onClick = onLayers),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(R.drawable.ic_layers),
                    contentDescription = "图层说明",
                    modifier = Modifier.size(20.dp),
                    tint = AppColors.TextSecondary,
                )
            }
        }

        // 底部三张统计卡（Figma bottom-10，三列等分）
        Row(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = AppPageHPadding)
                .padding(bottom = 40.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TrackStatCard(
                modifier = Modifier.weight(1f),
                iconRes = R.drawable.ic_nav_track,
                label = "轨迹点",
                value = pts.toString(),
                unit = "个",
            )
            TrackStatCard(
                modifier = Modifier.weight(1f),
                iconRes = R.drawable.ic_ruler,
                label = "已记录距离",
                value = distValue,
                unit = distUnit,
            )
            TrackStatCard(
                modifier = Modifier.weight(1f),
                iconRes = R.drawable.ic_clock,
                label = "记录时长",
                value = formatDuration(secs * 1000L),
                unit = "",
            )
        }

        // 无轨迹时在地图上给出轻提示（不伪造轨迹）
        if (points.isEmpty() && !pulsing) {
            Row(
                Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(999.dp))
                    .background(AppColors.CardBackground.copy(alpha = 0.92f))
                    .appShadow(AppShadows.Card, RoundedCornerShape(999.dp))
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    painterResource(R.drawable.ic_target),
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = AppColors.Primary,
                )
                Text("开始记录后将在此绘制真实轨迹", style = AppText.Caption, color = AppColors.TextSecondary)
            }
        }
    }
}

/** 地图上的浮动统计卡：标题 caption + 数字 metric 22 + 单位 12/500。 */
@Composable
private fun TrackStatCard(
    modifier: Modifier,
    iconRes: Int,
    label: String,
    value: String,
    unit: String,
) {
    val shape = RoundedCornerShape(16.dp)
    // 数值 + 单位必须单行：三列等宽卡片仅约 100dp 宽，长距离（如 1064.80 km）在 22sp 下会
    // 把单位挤到第二行；按字符数逐级缩小字号并禁止换行，保证单位始终贴在数值右侧。
    val valueStyle = when {
        value.length >= 7 -> AppText.metric(15f)
        value.length >= 6 -> AppText.metric(17f)
        value.length >= 5 -> AppText.metric(19f)
        else -> AppText.metric(22f)
    }
    Column(
        modifier
            .appShadow(AppShadows.Float, shape)
            .clip(shape)
            .background(AppColors.CardBackground.copy(alpha = 0.95f))
            .padding(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(
                painterResource(iconRes),
                contentDescription = null,
                modifier = Modifier.size(13.dp),
                tint = AppColors.TextSecondary,
            )
            Text(label, style = AppText.Caption, color = AppColors.TextSecondary, maxLines = 1)
        }
        Row(
            Modifier.padding(top = 4.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                value,
                style = valueStyle,
                color = AppColors.TextPrimary,
                maxLines = 1,
                softWrap = false,
            )
            if (unit.isNotEmpty()) {
                Text(
                    unit,
                    style = AppText.UnitSans,
                    color = AppColors.TextSecondary,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(bottom = 2.dp),
                )
            }
        }
    }
}

/** 记录中的呼吸圆点（Figma `animate-pulse` 10dp 圆点）。 */
@Composable
private fun PulsingDot(color: Color) {
    val transition = rememberInfiniteTransition(label = "pulse")
    val alpha by transition.animateFloat(
        initialValue = 1f,
        targetValue = 0.35f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
        label = "pulseAlpha",
    )
    Box(Modifier.size(10.dp).alpha(alpha).clip(CircleShape).background(color))
}

/**
 * 保存成功摘要条（Figma `mode === 'ended'`）：oksoft 圆角条 + check + 距离/时长 + 回放按钮。
 * 它只描述当前会话的结果，不会像旧版 AlertDialog/深色提示那样长期占据页面顶部。
 */
@Composable
private fun SavedBanner(text: String, onReplay: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(AppColors.SuccessSoft)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            painterResource(R.drawable.ic_check),
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = AppColors.Success,
        )
        Text(
            text,
            style = AppText.ButtonSmall,
            color = AppColors.Success,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Row(
            Modifier
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(AppColors.CardBackground)
                .clickable(role = Role.Button, onClick = onReplay)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("回放", style = AppText.ButtonSmall, color = AppColors.TextPrimary)
        }
    }
}

/** 回放卡（Figma 深绿 hero 卡）：轨迹名称 + 退出回放 + 播放/暂停/重播 + 进度条 + 完成提示。 */
@Composable
private fun ReplayCard(
    name: String,
    playing: Boolean,
    finished: Boolean,
    index: Int,
    total: Int,
    fullDistance: String,
    onToggle: () -> Unit,
    onSeek: (Int) -> Unit,
    onExit: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(AppColors.Hero)
            .padding(16.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("轨迹回放", style = AppText.Caption, color = AppColors.OnHeroSecondary)
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color.White.copy(alpha = 0.15f))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("真实轨迹", style = AppText.Label, color = AppColors.Accent)
                    }
                }
                Text(
                    name,
                    style = AppText.Card,
                    color = AppColors.OnHero,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Box(
                Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color.White.copy(alpha = 0.15f))
                    .clickable(role = Role.Button, onClickLabel = "退出回放", onClick = onExit)
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("退出回放", style = AppText.ButtonSmall, color = AppColors.OnHero)
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(AppColors.Accent)
                    .clickable(role = Role.Button, onClick = onToggle),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(
                        when {
                            playing -> R.drawable.ic_pause
                            finished -> R.drawable.ic_refresh
                            else -> R.drawable.ic_play
                        }
                    ),
                    contentDescription = if (playing) "暂停回放" else if (finished) "重新回放" else "播放回放",
                    modifier = Modifier.size(22.dp),
                    tint = AppColors.OnAccent,
                )
            }
            Slider(
                value = index.toFloat(),
                onValueChange = { onSeek(it.roundToInt()) },
                valueRange = 0f..max(1, total - 1).toFloat(),
                modifier = Modifier
                    .weight(1f)
                    .semantics {
                        stateDescription = "回放进度 ${if (total <= 1) 0 else index * 100 / (total - 1)}%"
                    },
                colors = SliderDefaults.colors(
                    thumbColor = AppColors.Accent,
                    activeTrackColor = AppColors.Accent,
                    inactiveTrackColor = Color.White.copy(alpha = 0.25f),
                ),
            )
        }
        if (finished) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White.copy(alpha = 0.12f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    painterResource(R.drawable.ic_check),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = AppColors.Accent,
                )
                Text(
                    "回放完成，已显示完整路线 · $fullDistance",
                    style = AppText.ButtonSmall,
                    color = AppColors.OnHero,
                )
            }
        }
    }
}

/**
 * 历史轨迹卡（对应 Figma `Track.tsx:140-144`）。
 *
 * 左：44dp 深绿圆角播放块；中：名称（可省略）+「MM-dd HH:mm 开始」；右：距离（上）
 * 与「时长 · N 点」（下），整列右对齐。中间列 `weight(1f)` + 名称 `maxLines=1`，
 * 长名称只会省略，不会压到右侧统计；右侧统计为独立 Column（`horizontalAlignment = End`），
 * 两行均 `maxLines = 1` + `softWrap = false`，不会被左侧长名称挤换行。
 */
@Composable
private fun TrackHistoryCard(
    track: TrackEntity,
    selected: Boolean,
    playing: Boolean,
    enabled: Boolean,
    exporting: Boolean,
    onClick: () -> Unit,
    onExport: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    val interaction = remember { MutableInteractionSource() }
    val bg = if (selected) AppColors.PrimarySoft else AppColors.CardBackground
    Column(
        Modifier
            .fillMaxWidth()
            .pressScale(interaction)
            .appShadow(AppShadows.Card, shape)
            .clip(shape)
            .background(bg)
            .then(
                if (selected) Modifier.border(2.dp, AppColors.PrimaryDark, shape) else Modifier
            )
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(
                    interactionSource = interaction,
                    indication = null,
                    enabled = enabled,
                    role = Role.Button,
                    onClick = onClick,
                )
                .semantics {
                    if (selected) {
                        stateDescription = if (playing) "正在回放" else "已选中，等待回放"
                    }
                }
                .padding(14.dp)
                .testTag(if (selected) "track_card_selected" else "track_card"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 左：固定 44dp 播放块（Figma size-11 rounded-xl bg-brand text-lime）
            Box(
                Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(AppColors.Primary),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(if (selected && playing) R.drawable.ic_pause else R.drawable.ic_play),
                    contentDescription = if (selected && playing) "暂停回放" else "回放轨迹",
                    modifier = Modifier.size(18.dp),
                    tint = AppColors.Accent,
                )
            }
            // 中：名称 + 开始时间，weight 吃掉剩余宽度并强制省略
            Column(Modifier.weight(1f)) {
                Text(
                    track.name,
                    style = AppText.Card,
                    color = AppColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${trackTimeFormat.format(Date(track.startedAt))} 开始",
                    style = AppText.num(AppText.Caption),
                    color = AppColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            // 右：统计信息独立成列、整体右对齐；距离在上，时长 · 点数在下
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    formatDistance(track.distanceMeters),
                    style = AppText.num(AppText.ButtonSmall, FontWeight.SemiBold),
                    color = AppColors.TextPrimary,
                    maxLines = 1,
                    softWrap = false,
                )
                Text(
                    "${formatDuration(track.endedAt - track.startedAt)} · ${track.pointCount} 点",
                    style = AppText.num(AppText.Caption, FontWeight.Medium),
                    color = AppColors.TextSecondary,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 12.dp),
            thickness = 1.dp,
            color = AppColors.Border.copy(alpha = 0.65f),
        )
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(
                onClick = onExport,
                enabled = enabled && !exporting,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
            ) {
                Text(
                    if (exporting) "导出中…" else "导出 GPX",
                    style = AppText.ButtonSmall,
                    color = if (enabled && !exporting) AppColors.Primary else AppColors.TextTertiary,
                )
            }
            TextButton(
                onClick = onRename,
                enabled = enabled,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
            ) {
                Text(
                    "重命名",
                    style = AppText.ButtonSmall,
                    color = if (enabled) AppColors.Primary else AppColors.TextTertiary,
                )
            }
            TextButton(
                onClick = onDelete,
                enabled = enabled,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
            ) {
                Text(
                    "删除",
                    style = AppText.ButtonSmall,
                    color = if (enabled) AppColors.Danger else AppColors.TextTertiary,
                )
            }
        }
    }
}

/** 无历史轨迹时的空状态（Figma EmptyState，icon route）。 */
@Composable
private fun TrackEmptyState(modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(24.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .border(1.dp, AppColors.TextTertiary.copy(alpha = 0.4f), shape)
            .padding(horizontal = 24.dp, vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(AppColors.PrimarySoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_nav_track),
                contentDescription = null,
                modifier = Modifier.size(26.dp),
                tint = AppColors.OnPrimarySoft,
            )
        }
        Text(
            "还没有历史轨迹",
            style = AppText.Card,
            color = AppColors.TextPrimary,
            modifier = Modifier.padding(top = 16.dp),
        )
        Text(
            "开始并结束一次记录后，轨迹会保存在这里，可随时回放。",
            style = AppText.Caption,
            color = AppColors.TextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

private val trackTimeFormat = SimpleDateFormat("MM-dd HH:mm", Locale.CHINA)

private fun formatDistance(meters: Double): String =
    if (meters >= 1000) {
        String.format(Locale.CHINA, "%.2f km", meters / 1000)
    } else {
        String.format(Locale.CHINA, "%.0f m", meters)
    }

/** 距离拆成「数值 + 单位」，数值用 Space Grotesk，单位用 Noto 12/500（Figma `t-metric` + `font-sans`）。 */
private fun splitDistance(meters: Double): Pair<String, String> =
    if (meters >= 1000) {
        String.format(Locale.CHINA, "%.2f", meters / 1000) to "km"
    } else {
        meters.roundToInt().toString() to "m"
    }

private fun formatDuration(millis: Long): String {
    val totalSeconds = (millis / 1000).coerceAtLeast(0L)
    return String.format(Locale.CHINA, "%02d:%02d", totalSeconds / 60, totalSeconds % 60)
}

/** 预计算累计距离：下标 i 表示从第 0 个点到第 i 个点的累计米数（用于回放进度条/统计 O(1) 读取）。 */
private fun cumulativeDistances(points: List<TrackPoint>): List<Double> {
    if (points.isEmpty()) return emptyList()
    val out = ArrayList<Double>(points.size)
    var acc = 0.0
    out.add(0.0)
    for (i in 1 until points.size) {
        val a = points[i - 1]
        val b = points[i]
        val result = FloatArray(1)
        android.location.Location.distanceBetween(
            a.latitude, a.longitude, b.latitude, b.longitude, result
        )
        acc += result[0]
        out.add(acc)
    }
    return out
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

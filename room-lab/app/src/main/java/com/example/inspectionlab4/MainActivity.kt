package com.example.inspectionlab4

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.hypot
import kotlin.math.max

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            // 主题：先同步系统深色状态与已保存的模式，再交给 InspectionTheme 计算配色
            val savedMode by remember { observeTheme(applicationContext) }
                .collectAsState(initial = null)
            val systemDark = isSystemInDarkTheme()
            if (AppTheme.systemDark != systemDark) AppTheme.systemDark = systemDark
            savedMode?.let { if (AppTheme.mode != it) AppTheme.mode = it }
            InspectionTheme {
                val db = InspectionDatabase.get(applicationContext)
                InspectionApp(db.recordDao(), db.deviceDao())
            }
        }
    }
}

private val taskSaver = Saver<InspectionTask?, ArrayList<String>>(
    save = { task ->
        task?.let {
            arrayListOf(
                it.id, it.deviceName, it.location, it.status,
                it.deviceId ?: "", if (it.initialAbnormal) "1" else "0",
            )
        }
    },
    restore = {
        InspectionTask(
            it[0], it[1], it[2], it[3],
            deviceId = it.getOrNull(4)?.ifEmpty { null },
            initialAbnormal = it.getOrNull(5) == "1",
        )
    },
)

/** 底部导航配置：图标使用 res/drawable 内的 Material 矢量图，尺寸统一。 */
private data class BottomNavItem(val index: Int, val label: String, val iconRes: Int)

private val bottomNavItems = listOf(
    BottomNavItem(0, "巡检", R.drawable.ic_nav_inspection),
    BottomNavItem(1, "历史记录", R.drawable.ic_nav_history),
    BottomNavItem(2, "轨迹", R.drawable.ic_nav_track),
)

/** 一次待执行的圆形扩散转场。 */
private data class PendingReveal(val tab: Int)

private const val TAG = "Reveal"

@Composable
fun InspectionApp(recordDao: InspectionRecordDao, deviceDao: DeviceDao) {
    val scope = rememberCoroutineScope()
    val controller = remember(scope) { InspectionController(scope) }
    var tab by rememberSaveable { mutableStateOf(0) }
    var task by rememberSaveable(stateSaver = taskSaver) { mutableStateOf<InspectionTask?>(null) }
    var detailId by rememberSaveable { mutableStateOf<Long?>(null) }
    // 二维码智能巡检导航状态：设备详情 / 扫码 / 设备档案列表
    var deviceId by rememberSaveable { mutableStateOf<String?>(null) }
    var scanOpen by rememberSaveable { mutableStateOf(false) }
    var devicesOpen by rememberSaveable { mutableStateOf(false) }
    var aiOpen by rememberSaveable { mutableStateOf(false) }
    // 保留每个 tab 的滚动位置与输入内容，切页不丢状态。
    val tabStateHolder = rememberSaveableStateHolder()

    // 首次启动播种演示设备档案（INSERT OR IGNORE：幂等，不覆盖已有档案；失败不阻塞页面）
    LaunchedEffect(deviceDao) {
        withContext(Dispatchers.IO) { runCatching { seedDemoDevices(deviceDao) } }
    }

    // ---- 圆形扩散转场状态 ----
    val capture = rememberGraphicsLayer()
    var pending by remember { mutableStateOf<PendingReveal?>(null) }
    var snapshot by remember { mutableStateOf<ImageBitmap?>(null) }
    var revealOrigin by remember { mutableStateOf(Offset.Zero) }
    var contentOrigin by remember { mutableStateOf(Offset.Zero) }
    val progress = remember { Animatable(0f) }

    /** 抓旧页 → 切页 → 圆形扩散；失败时直接切页，保证导航永远可用。 */
    val reduceMotion = rememberReduceMotion()
    LaunchedEffect(pending) {
        val request = pending ?: return@LaunchedEffect
        // 系统关闭动画（无障碍设置）时不做转场，对应 Figma 的 prefers-reduced-motion 分支
        if (reduceMotion) {
            tab = request.tab
            pending = null
            return@LaunchedEffect
        }
        val bitmap = runCatching {
            // 等两帧：第一帧完成 capture.record，第二帧取图
            withFrameNanos { }
            withFrameNanos { }
            capture.toImageBitmap()
        }.onFailure { Log.w(TAG, "圆形转场抓帧失败，降级为直接切页", it) }.getOrNull()
        if (bitmap != null) {
            snapshot = bitmap
            tab = request.tab
            progress.snapTo(0f)
            progress.animateTo(1f, tween(AppMotion.Complex, easing = AppMotion.Ease))
            snapshot = null
        } else {
            tab = request.tab
        }
        pending = null
        progress.snapTo(0f)
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        // 只避让状态栏/导航栏与刘海；IME 不再参与外壳布局，底部导航因此不会被键盘顶起。
        // 表单页自己用 imePadding() 处理键盘遮挡（对应 Figma 只调整 footer 内边距）。
        Column(Modifier.systemBarsPadding().displayCutoutPadding().fillMaxSize()) {
            val selectedTask = task
            val selectedId = detailId
            val selectedDeviceId = deviceId
            val scanVisible = scanOpen
            val devicesVisible = devicesOpen
            val aiVisible = aiOpen
            when {
                selectedId != null -> {
                    BackHandler { detailId = null }
                    InspectionDetailScreen(recordDao, selectedId) { detailId = null }
                }
                selectedTask != null -> InspectionForm(
                    task = selectedTask,
                    dao = recordDao,
                    onBack = { task = null },
                    onSaved = { id ->
                        tab = 1
                        task = null
                        detailId = id
                    },
                )
                selectedDeviceId != null -> {
                    BackHandler { deviceId = null }
                    DeviceDetailScreen(
                        deviceId = selectedDeviceId,
                        deviceDao = deviceDao,
                        recordDao = recordDao,
                        onBack = { deviceId = null },
                        onInspect = { task = it },
                        onOpenRecord = { detailId = it },
                    )
                }
                scanVisible -> {
                    BackHandler { scanOpen = false }
                    QrScanScreen(
                        deviceDao = deviceDao,
                        onBack = { scanOpen = false },
                        onFound = { found ->
                            scanOpen = false
                            deviceId = found
                        },
                        onOpenDevices = {
                            scanOpen = false
                            devicesOpen = true
                        },
                    )
                }
                devicesVisible -> {
                    BackHandler { devicesOpen = false }
                    DeviceListScreen(
                        deviceDao = deviceDao,
                        onBack = { devicesOpen = false },
                        onOpenDevice = { id ->
                            devicesOpen = false
                            deviceId = id
                        },
                    )
                }
                aiVisible -> {
                    BackHandler { aiOpen = false }
                    AiAssistantScreen(
                        recordDao = recordDao,
                        deviceDao = deviceDao,
                        onBack = { aiOpen = false },
                    )
                }
                else -> {
                    Box(
                        Modifier
                            .weight(1f)
                            .onGloballyPositioned { contentOrigin = it.positionInRoot() }
                            .drawWithContent {
                                if (pending != null) {
                                    capture.record { this@drawWithContent.drawContent() }
                                    drawLayer(capture)
                                } else {
                                    drawContent()
                                }
                            },
                    ) {
                        // 旧页截图：缩小到 0.97 并降到 60% 透明度
                        snapshot?.let { bitmap ->
                            Image(
                                bitmap = bitmap,
                                contentDescription = null,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        val p = progress.value
                                        scaleX = 1f - 0.03f * p
                                        scaleY = scaleX
                                        alpha = 1f - 0.4f * p
                                    },
                            )
                        }
                        // 新页：以点击点为圆心做圆形裁剪扩散
                        Box(
                            Modifier
                                .fillMaxSize()
                                .then(
                                    if (snapshot != null) Modifier.drawWithContent {
                                        val p = progress.value
                                        val ox = revealOrigin.x.coerceIn(0f, size.width)
                                        val oy = revealOrigin.y.coerceIn(0f, size.height)
                                        val radius = hypot(
                                            max(ox, size.width - ox),
                                            max(oy, size.height - oy),
                                        ) * p
                                        val path = Path().apply {
                                            addOval(
                                                Rect(
                                                    center = Offset(ox, oy),
                                                    radius = radius,
                                                )
                                            )
                                        }
                                        clipPath(path) { this@drawWithContent.drawContent() }
                                    } else Modifier
                                ),
                        ) {
                            tabStateHolder.SaveableStateProvider(tab) {
                                when (tab) {
                                    0 -> InspectionScreen(
                                        controller,
                                        recordDao,
                                        onOpen = { task = it },
                                        onOpenScan = { scanOpen = true },
                                        onOpenAi = { aiOpen = true },
                                    )
                                    1 -> InspectionHistoryScreen(recordDao, onOpen = { detailId = it })
                                    else -> TrackScreen()
                                }
                            }
                        }
                    }
                    AppBottomBar(current = tab, onSelect = { index, position ->
                        if (index != tab && pending == null && snapshot == null) {
                            revealOrigin = position - contentOrigin
                            pending = PendingReveal(index)
                        }
                    })
                }
            }
        }
    }
}

@Composable
private fun AppBottomBar(current: Int, onSelect: (Int, Offset) -> Unit) {
    HorizontalDivider(thickness = 1.dp, color = AppColors.Border)
    NavigationBar(
        containerColor = AppColors.CardBackground,
        tonalElevation = 0.dp,
    ) {
        bottomNavItems.forEach { item ->
            var bounds by remember { mutableStateOf<Rect?>(null) }
            NavigationBarItem(
                modifier = Modifier.onGloballyPositioned { bounds = it.boundsInRoot() },
                selected = current == item.index,
                onClick = { onSelect(item.index, bounds?.center ?: Offset.Zero) },
                icon = {
                    Icon(
                        painter = painterResource(item.iconRes),
                        // label 已由 NavigationBarItem 朗读，图标不再重复描述
                        contentDescription = null,
                        modifier = Modifier.size(22.dp),
                    )
                },
                label = {
                    Text(
                        item.label,
                        style = if (current == item.index) AppText.NavLabelActive else AppText.NavLabel,
                    )
                },
                alwaysShowLabel = true,
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = AppColors.Primary,
                    selectedTextColor = AppColors.Primary,
                    indicatorColor = AppColors.PrimarySoft,
                    unselectedIconColor = AppColors.TextTertiary,
                    unselectedTextColor = AppColors.TextSecondary,
                ),
            )
        }
    }
}

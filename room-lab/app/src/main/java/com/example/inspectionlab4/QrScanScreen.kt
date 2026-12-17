package com.example.inspectionlab4

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** 一次扫描事件：raw 为二维码原始内容，seq 单调递增以保证相同内容再次上报也能被处理。 */
private data class ScanEvent(val raw: String, val seq: Long)

/**
 * 独立的二维码扫描入口：CameraX 实时预览 + ML Kit Barcode Scanning（离线 QR 识别）。
 *
 * 处理流程：
 * 1. 相机权限：首次进入自动申请；拒绝后提供「重新授权 / 去系统设置」，并可跳转设备档案列表（无需相机）。
 * 2. 实时识别：只订阅 QR 码；同一帧结果节流（不同内容立即上报，相同内容 ≥1.8s 才重复上报），
 *    通过扫描锁避免并发查询与重复识别。
 * 3. 识别成功：按二维码内容（设备唯一 ID）查询本地 Room 设备档案；
 *    - 命中 → [onFound] 进入设备详情（不在此处拼装任何档案信息）；
 *    - 未命中/空内容 → 留在本页并给出明确提示，绝不错误关联设备；同一无效码持续出现在画面时不重复提示。
 */
@Composable
fun QrScanScreen(
    deviceDao: DeviceDao,
    onBack: () -> Unit,
    onFound: (String) -> Unit,
    onOpenDevices: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val mainExecutor = remember { ContextCompat.getMainExecutor(context) }

    // ---- 相机权限 ----
    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var deniedOnce by rememberSaveable { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasPermission = granted
        if (granted) deniedOnce = false else deniedOnce = true
    }
    // 首次进入自动申请一次；之后由用户点击「重新授权」触发
    LaunchedEffect(Unit) {
        if (!hasPermission) permissionLauncher.launch(Manifest.permission.CAMERA)
    }
    // 从系统设置返回时重新检查权限
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED
                if (granted) hasPermission = true
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // ---- 扫描状态 ----
    var scanEvent by remember { mutableStateOf<ScanEvent?>(null) }
    var handled by remember { mutableStateOf(false) }       // 已识别到有效设备，忽略后续帧
    var busyLookup by remember { mutableStateOf(false) }    // 正在查库（扫描锁）
    var errorText by remember { mutableStateOf<String?>(null) }
    var errorRaw by remember { mutableStateOf("") }         // 当前提示对应的二维码内容，避免同一无效码反复提示
    var cameraError by remember { mutableStateOf<String?>(null) }
    var cameraRetry by remember { mutableStateOf(0) }

    LaunchedEffect(scanEvent) {
        val event = scanEvent ?: return@LaunchedEffect
        if (handled || busyLookup) return@LaunchedEffect
        val code = event.raw.trim()
        if (code == errorRaw && errorText != null) return@LaunchedEffect
        if (code.isEmpty()) {
            errorRaw = ""
            errorText = "无法识别的二维码，请对准设备上的二维码后重试。"
            return@LaunchedEffect
        }
        busyLookup = true
        val device = withContext(Dispatchers.IO) {
            runCatching { deviceDao.findById(code) }.getOrNull()
        }
        busyLookup = false
        if (device != null) {
            handled = true
            errorText = null
            onFound(device.id)
        } else {
            errorRaw = code
            errorText = "未找到该设备：二维码内容为「${code.take(40)}」，请确认扫描的是本应用内的设备二维码。"
        }
    }

    // ---- 相机与识别器 ----
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val scanner = remember {
        BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                .build()
        )
    }
    DisposableEffect(Unit) {
        onDispose {
            runCatching { analysisExecutor.shutdown() }
            runCatching { scanner.close() }
        }
    }

    val cameraVisible = hasPermission && cameraError == null
    DisposableEffect(hasPermission, cameraRetry, lifecycleOwner) {
        if (!hasPermission) {
            onDispose { }
        } else {
            var active = true
            var provider: ProcessCameraProvider? = null
            cameraError = null
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener({
                if (!active) return@addListener
                try {
                    val p = future.get()
                    provider = p
                    val preview = Preview.Builder().build().also {
                        it.setSurfaceProvider(previewView.surfaceProvider)
                    }
                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                        .build()
                    analysis.setAnalyzer(
                        analysisExecutor,
                        QrCodeAnalyzer(
                            scanner = scanner,
                            onCode = { raw, seq ->
                                mainExecutor.execute {
                                    if (!handled) scanEvent = ScanEvent(raw, seq)
                                }
                            },
                        ),
                    )
                    p.unbindAll()
                    p.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        analysis,
                    )
                } catch (_: Exception) {
                    if (active) cameraError = "相机启动失败，请检查相机是否被其他应用占用后重试。"
                }
            }, mainExecutor)
            onDispose {
                active = false
                runCatching { provider?.unbindAll() }
            }
        }
    }

    val openSystemSettings: () -> Unit = {
        runCatching {
            context.startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", context.packageName, null),
                )
            )
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(if (cameraVisible) Color.Black else AppColors.PageBackground),
    ) {
        if (cameraVisible) {
            // 1) 相机预览
            AndroidView(
                factory = { previewView },
                modifier = Modifier.fillMaxSize().testTag("qr_preview"),
            )
            // 2) 取景框与框外暗化
            ScanFrameOverlay(Modifier.fillMaxSize())
            // 3) 顶部渐变 + 返回 / 标题
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(96.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Black.copy(alpha = 0.66f), Color.Transparent)
                        )
                    ),
            )
            Row(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
                    .padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClickLabel = "返回上一页", onClick = onBack)
                        .testTag("qr_scan_back"),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.35f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_arrow_back),
                            contentDescription = "返回",
                            modifier = Modifier.size(20.dp),
                            tint = Color.White,
                        )
                    }
                }
                Text(
                    "扫描设备二维码",
                    style = AppText.Section,
                    color = Color.White,
                    modifier = Modifier.weight(1f),
                )
            }
            // 4) 底部状态提示 + 设备档案入口
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = AppDimens.PagePadding)
                    .padding(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(AppDimens.CardCorner))
                        .background(Color(0xE6191F1D))
                        .semantics(mergeDescendants = true) {
                            liveRegion = LiveRegionMode.Polite
                        }
                        .padding(16.dp)
                        .testTag("qr_scan_status"),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        when {
                            busyLookup -> CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                color = AppColors.Accent,
                                strokeWidth = 2.dp,
                            )
                            errorText != null -> Icon(
                                painterResource(R.drawable.ic_warning),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = Color(0xFFFFB4A9),
                            )
                            else -> Icon(
                                painterResource(R.drawable.ic_qr_scan),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = AppColors.Accent,
                            )
                        }
                        Text(
                            when {
                                busyLookup -> "正在查找设备…"
                                errorText != null -> "未识别到设备"
                                else -> "将设备二维码放入取景框内"
                            },
                            style = AppText.Value,
                            color = Color.White,
                        )
                    }
                    Text(
                        errorText
                            ?: "识别成功后自动进入对应设备详情；若设备档案不存在会给出提示，不会错误关联设备。",
                        style = AppText.Caption,
                        color = if (errorText != null) Color(0xFFFFB4A9) else Color.White.copy(alpha = 0.78f),
                    )
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Row(
                        Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color(0x99191F1D))
                            .clickable(
                                role = Role.Button,
                                onClickLabel = "打开设备档案列表",
                                onClick = onOpenDevices,
                            )
                            .padding(horizontal = 18.dp, vertical = 10.dp)
                            .testTag("qr_open_devices"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_list),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = Color.White,
                        )
                        Text(
                            "无法扫码？查看设备档案",
                            style = AppText.ButtonSmall,
                            color = Color.White,
                        )
                    }
                }
            }
        } else {
            // 无相机权限 / 相机启动失败：使用页面底色，保留完整操作路径
            Column(Modifier.fillMaxSize()) {
                AppTopBar(
                    title = "扫描设备二维码",
                    subtitle = "设备二维码智能巡检",
                    onBack = onBack,
                )
                Column(
                    Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = AppDimens.PagePadding)
                        .padding(top = 24.dp, bottom = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (cameraError != null) {
                        IconTile(
                            iconRes = R.drawable.ic_warning,
                            tint = AppColors.DangerStrong,
                            container = AppColors.DangerSoft,
                            size = 56.dp,
                            corner = AppDimens.RadiusLg,
                        )
                        Text("相机启动失败", style = AppText.Title, color = AppColors.TextPrimary)
                        Text(
                            cameraError.orEmpty(),
                            style = AppText.Body,
                            color = AppColors.TextSecondary,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(4.dp))
                        PrimaryButton(
                            text = "重试",
                            modifier = Modifier.fillMaxWidth(),
                            leadingIconRes = R.drawable.ic_refresh,
                            tone = AppButtonTone.PRIMARY,
                            onClick = { cameraRetry += 1 },
                        )
                    } else {
                        IconTile(
                            iconRes = R.drawable.ic_camera,
                            tint = AppColors.OnAccent,
                            container = AppColors.Primary,
                            size = 56.dp,
                            corner = AppDimens.RadiusLg,
                        )
                        Text("需要相机权限", style = AppText.Title, color = AppColors.TextPrimary)
                        Text(
                            "扫描设备二维码需要使用相机，仅用于实时识别二维码，不会保存或上传画面。\n也可以不开启相机，直接在设备档案中选择设备。",
                            style = AppText.Body,
                            color = AppColors.TextSecondary,
                            textAlign = TextAlign.Center,
                        )
                        if (deniedOnce) {
                            Text(
                                "如果系统不再弹出授权框，请点击「去系统设置」手动开启相机权限。",
                                style = AppText.Caption,
                                color = AppColors.TextTertiary,
                                textAlign = TextAlign.Center,
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        PrimaryButton(
                            text = "重新授权",
                            modifier = Modifier.fillMaxWidth(),
                            leadingIconRes = R.drawable.ic_camera,
                            tone = AppButtonTone.PRIMARY,
                            onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                        )
                        if (deniedOnce) {
                            PrimaryButton(
                                text = "去系统设置",
                                modifier = Modifier.fillMaxWidth(),
                                leadingIconRes = R.drawable.ic_settings,
                                tone = AppButtonTone.GHOST,
                                onClick = openSystemSettings,
                            )
                        }
                    }
                    PrimaryButton(
                        text = "查看设备档案",
                        modifier = Modifier.fillMaxWidth(),
                        leadingIconRes = R.drawable.ic_list,
                        tone = AppButtonTone.SOFT,
                        onClick = onOpenDevices,
                    )
                }
            }
        }
    }
}

/**
 * 取景框覆盖层：框外半透明暗化 + 白色细描边 + 四角品牌柠檬绿圆角强调。
 * 不使用颜色单独表达状态，仅作视觉引导。
 */
@Composable
private fun ScanFrameOverlay(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val side = minOf(size.width * 0.68f, size.height * 0.36f)
        val left = (size.width - side) / 2f
        val top = size.height * 0.20f
        val corner = 24.dp.toPx()

        // 框外暗化（EvenOdd 挖空取景框）
        val outside = Path().apply {
            fillType = PathFillType.EvenOdd
            addRect(Rect(0f, 0f, size.width, size.height))
            addRoundRect(RoundRect(Rect(left, top, left + side, top + side), CornerRadius(corner)))
        }
        drawPath(outside, Color.Black.copy(alpha = 0.55f))

        // 白色细描边
        drawRoundRect(
            color = Color.White.copy(alpha = 0.9f),
            topLeft = Offset(left, top),
            size = Size(side, side),
            cornerRadius = CornerRadius(corner),
            style = Stroke(width = 2.dp.toPx()),
        )
        // 四角强调弧线（柠檬绿）
        val arcSize = Size(corner * 2f, corner * 2f)
        val arcStroke = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round)
        drawArc(AppColors.Accent, 180f, 90f, false, Offset(left, top), arcSize, style = arcStroke)
        drawArc(AppColors.Accent, 270f, 90f, false, Offset(left + side - corner * 2f, top), arcSize, style = arcStroke)
        drawArc(
            AppColors.Accent, 0f, 90f, false,
            Offset(left + side - corner * 2f, top + side - corner * 2f), arcSize, style = arcStroke,
        )
        drawArc(AppColors.Accent, 90f, 90f, false, Offset(left, top + side - corner * 2f), arcSize, style = arcStroke)
    }
}

/**
 * ML Kit 二维码分析器：
 * - 单帧处理锁，避免堆积；KEEP_ONLY_LATEST 丢帧保证实时性；
 * - 相同内容 1.8 秒内不重复上报，不同内容立即上报；
 * - 成功/失败/完成都会关闭 ImageProxy，避免相机卡死。
 */
private class QrCodeAnalyzer(
    private val scanner: BarcodeScanner,
    private val onCode: (String, Long) -> Unit,
) : ImageAnalysis.Analyzer {
    private val working = AtomicBoolean(false)
    private var lastRaw = ""
    private var lastAt = 0L
    private var seq = 0L

    override fun analyze(image: ImageProxy) {
        if (!working.compareAndSet(false, true)) {
            image.close()
            return
        }
        val mediaImage = image.image
        if (mediaImage == null) {
            working.set(false)
            image.close()
            return
        }
        val input = try {
            InputImage.fromMediaImage(mediaImage, image.imageInfo.rotationDegrees)
        } catch (_: Exception) {
            working.set(false)
            image.close()
            return
        }
        scanner.process(input)
            .addOnSuccessListener { barcodes ->
                val raw = barcodes.firstOrNull { it.format == Barcode.FORMAT_QR_CODE }?.rawValue
                if (raw != null) {
                    val now = SystemClock.uptimeMillis()
                    if (raw != lastRaw || now - lastAt > 1800L) {
                        lastRaw = raw
                        lastAt = now
                        seq += 1
                        onCode(raw, seq)
                    }
                }
            }
            .addOnCompleteListener {
                working.set(false)
                runCatching { image.close() }
            }
    }
}

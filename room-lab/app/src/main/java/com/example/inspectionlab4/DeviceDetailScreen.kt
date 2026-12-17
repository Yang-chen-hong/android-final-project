package com.example.inspectionlab4

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun formatDeviceTime(millis: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(millis))

/**
 * 设备详情页（二维码智能巡检）。
 *
 * 展示：设备档案（编号/名称/实验室/位置/使用年限/当前状态/最近巡检时间/历史异常次数）、
 * 设备二维码（仅编码设备唯一 ID，可保存/分享）、「正常巡检」与「异常上报」入口（复用 InspectionForm，
 * 自动携带设备 ID/名称/位置）、以及该设备的历史巡检记录（点击进入现有记录详情）。
 */
@Composable
fun DeviceDetailScreen(
    deviceId: String,
    deviceDao: DeviceDao,
    recordDao: InspectionRecordDao,
    onBack: () -> Unit,
    onInspect: (InspectionTask) -> Unit,
    onOpenRecord: (Long) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // 设备档案：随 Room 变化；loaded 用于区分「读取中」与「设备不存在」
    var device by remember(deviceDao, deviceId) { mutableStateOf<Device?>(null) }
    var loaded by remember(deviceDao, deviceId) { mutableStateOf(false) }
    LaunchedEffect(deviceDao, deviceId) {
        deviceDao.observeById(deviceId).collect { value ->
            device = value
            loaded = true
        }
    }

    val current = device
    // 设备历史：priority deviceId；旧记录按名称 + 实验室前缀兼容匹配（避免同名设备跨实验室误关联）
    val recordsFlow = remember(recordDao, deviceId, current?.name, current?.lab) {
        if (current == null) {
            null
        } else {
            recordDao.observeByDevice(
                deviceId = deviceId,
                deviceName = current.name,
                labPrefix = current.legacyLocationPrefix() + "%",
            )
        }
    }
    val records by (recordsFlow ?: flowOf(emptyList())).collectAsState(initial = emptyList())

    var message by remember { mutableStateOf<String?>(null) }
    var savingQr by remember { mutableStateOf(false) }
    // 保存二维码时的权限回调（Android 9 及以下需要 WRITE_EXTERNAL_STORAGE）
    var pendingSave by remember { mutableStateOf<Device?>(null) }
    LaunchedEffect(message) {
        if (message != null) {
            delay(2800)
            message = null
        }
    }

    val performSaveQr: (Device) -> Unit = { target ->
        if (!savingQr) {
            savingQr = true
            scope.launch {
                val text = withContext(Dispatchers.IO) { saveDeviceQr(context, target) }
                savingQr = false
                message = text
            }
        }
    }

    val storagePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val target = pendingSave
        pendingSave = null
        if (granted && target != null) {
            performSaveQr(target)
        } else if (!granted) {
            message = "未授予存储权限，无法保存二维码图片"
        }
    }

    val onSaveQr: () -> Unit = {
        val target = current
        if (target != null && !savingQr) {
            val needsPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
                PackageManager.PERMISSION_GRANTED
            if (needsPermission) {
                pendingSave = target
                storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            } else {
                performSaveQr(target)
            }
        }
    }

    val onShareQr: () -> Unit = {
        val target = current
        if (target != null) {
            scope.launch {
                val file = withContext(Dispatchers.IO) { prepareDeviceQrFile(context, target) }
                val ok = file != null && shareDeviceQr(context, target, file)
                if (!ok) message = "分享失败，请重试"
            }
        }
    }

    Box(Modifier.fillMaxSize().background(AppColors.PageBackground)) {
        if (!loaded) {
            // 读取瞬间的空白占位，避免闪现「未找到设备」
            Box(Modifier.fillMaxSize())
        } else if (current == null) {
            Column(Modifier.fillMaxSize()) {
                AppTopBar(title = "设备详情", subtitle = "设备档案", onBack = onBack)
                AppEmptyState(
                    text = "未找到该设备",
                    hint = "设备档案可能已被移除，请返回后重新扫码或从设备档案列表选择。",
                    iconRes = R.drawable.ic_monitor,
                    actionText = "返回",
                    onAction = onBack,
                    modifier = Modifier.padding(horizontal = AppDimens.PagePadding, vertical = 12.dp),
                )
            }
        } else {
            val qrBitmap = remember(current.id) { generateQrBitmap(qrContent(current.id), 720) }
            val issueCount = records.count { it.isIssue() }
            val lastRecordAt = records.firstOrNull()?.recordedAt

            Column(Modifier.fillMaxSize()) {
                AppTopBar(title = "设备详情", subtitle = "设备档案与巡检", onBack = onBack)
                Column(
                    Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = AppDimens.PagePadding)
                        .padding(top = 4.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(AppDimens.CardGap),
                ) {
                    // 1) 深绿品牌头卡：名称、编号、位置、实验室、状态
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(AppDimens.CardCorner))
                            .background(AppColors.Hero)
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            IconTile(
                                iconRes = R.drawable.ic_monitor,
                                tint = AppColors.OnAccent,
                                container = AppColors.PrimaryDark,
                                size = 44.dp,
                            )
                            Column(
                                Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Text(
                                    current.name,
                                    style = AppText.Title,
                                    color = AppColors.OnHero,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        current.code,
                                        style = AppText.num(AppText.Label),
                                        color = AppColors.OnHero,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(Color.White.copy(alpha = 0.14f))
                                            .padding(horizontal = 8.dp, vertical = 3.dp),
                                    )
                                    Icon(
                                        painterResource(R.drawable.ic_location),
                                        contentDescription = null,
                                        modifier = Modifier.size(12.dp),
                                        tint = AppColors.OnHeroTertiary,
                                    )
                                    Text(
                                        current.location,
                                        style = AppText.Caption,
                                        color = AppColors.OnHeroSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                }
                            }
                        }
                        HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            DeviceStatusBadge(current.status)
                            Text(
                                current.lab,
                                style = AppText.Caption,
                                color = AppColors.OnHeroSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    // 2) 设备二维码卡：只编码设备唯一 ID，支持保存 / 系统分享
                    AppCard(contentPadding = PaddingValues(16.dp), verticalSpacing = 12.dp) {
                        SectionHeader(
                            text = "设备二维码",
                            iconRes = R.drawable.ic_qr_scan,
                            trailing = { StatusTag("仅含设备 ID", TagTone.NEUTRAL) },
                        )
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(20.dp))
                                .background(AppColors.PrimarySoft)
                                .padding(12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Color.White)
                                    .border(1.dp, AppColors.Border, RoundedCornerShape(16.dp))
                                    .padding(10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (qrBitmap != null) {
                                    Image(
                                        bitmap = qrBitmap.asImageBitmap(),
                                        contentDescription = "设备${current.name}的二维码，可扫码进入本设备详情",
                                        modifier = Modifier.size(200.dp).testTag("device_qr_image"),
                                    )
                                } else {
                                    Column(
                                        Modifier.size(200.dp),
                                        verticalArrangement = Arrangement.Center,
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                    ) {
                                        Icon(
                                            painterResource(R.drawable.ic_warning),
                                            contentDescription = null,
                                            modifier = Modifier.size(24.dp),
                                            tint = AppColors.Danger,
                                        )
                                        Spacer(Modifier.height(6.dp))
                                        Text(
                                            "二维码生成失败",
                                            style = AppText.Caption,
                                            color = AppColors.TextSecondary,
                                        )
                                    }
                                }
                            }
                        }
                        Text(
                            "二维码内容仅包含设备唯一 ID（${current.id}），不含名称、位置等档案信息；扫码后自动进入本设备。",
                            style = AppText.Caption,
                            color = AppColors.TextSecondary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            PrimaryButton(
                                text = if (savingQr) "保存中…" else "保存二维码",
                                modifier = Modifier.weight(1f),
                                enabled = !savingQr,
                                loading = savingQr,
                                leadingIconRes = R.drawable.ic_download,
                                tone = AppButtonTone.SOFT,
                                onClick = onSaveQr,
                            )
                            PrimaryButton(
                                text = "分享二维码",
                                modifier = Modifier.weight(1f),
                                leadingIconRes = R.drawable.ic_share,
                                tone = AppButtonTone.GHOST,
                                onClick = onShareQr,
                            )
                        }
                    }

                    // 3) 巡检入口：复用现有巡检表单，自动关联当前设备
                    AppCard(contentPadding = PaddingValues(16.dp), verticalSpacing = 12.dp) {
                        SectionHeader(text = "设备巡检", iconRes = R.drawable.ic_nav_inspection)
                        Text(
                            "巡检将自动关联本设备（${current.code} · ${current.location}），无需重复选择设备；保存后记录会出现在下方历史中。",
                            style = AppText.Caption,
                            color = AppColors.TextSecondary,
                        )
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            PrimaryButton(
                                text = "正常巡检",
                                modifier = Modifier.weight(1f),
                                leadingIconRes = R.drawable.ic_check_circle,
                                tone = AppButtonTone.PRIMARY,
                                onClick = { onInspect(current.toInspectionTask(abnormal = false)) },
                            )
                            PrimaryButton(
                                text = "异常上报",
                                modifier = Modifier.weight(1f),
                                leadingIconRes = R.drawable.ic_warning,
                                tone = AppButtonTone.DANGER,
                                onClick = { onInspect(current.toInspectionTask(abnormal = true)) },
                            )
                        }
                        Text(
                            "「异常上报」会预置表单中的「标记为异常」开关，保存后首页与历史记录将显示异常状态。",
                            style = AppText.Caption,
                            color = AppColors.TextTertiary,
                        )
                    }

                    // 4) 设备档案信息
                    AppCard(contentPadding = PaddingValues(16.dp), verticalSpacing = 0.dp) {
                        SectionHeader(text = "设备档案", iconRes = R.drawable.ic_list)
                        Spacer(Modifier.height(4.dp))
                        DeviceInfoRow("设备编号") {
                            Text(
                                current.code,
                                style = AppText.num(AppText.Value),
                                color = AppColors.TextPrimary,
                            )
                        }
                        DeviceInfoDivider()
                        DeviceInfoRow("设备名称") {
                            Text(current.name, style = AppText.Value, color = AppColors.TextPrimary)
                        }
                        DeviceInfoDivider()
                        DeviceInfoRow("所属实验室") {
                            Text(current.lab, style = AppText.Value, color = AppColors.TextPrimary)
                        }
                        DeviceInfoDivider()
                        DeviceInfoRow("设备位置") {
                            Text(current.location, style = AppText.Value, color = AppColors.TextPrimary)
                        }
                        DeviceInfoDivider()
                        DeviceInfoRow("使用年限") {
                            Text("${current.serviceYears} 年", style = AppText.Value, color = AppColors.TextPrimary)
                        }
                        DeviceInfoDivider()
                        DeviceInfoRow("当前状态") {
                            DeviceStatusBadge(current.status)
                        }
                        DeviceInfoDivider()
                        DeviceInfoRow("最近巡检时间") {
                            Text(
                                lastRecordAt?.let { formatDeviceTime(it) } ?: "暂无巡检记录",
                                style = AppText.Value,
                                color = if (lastRecordAt != null) AppColors.TextPrimary else AppColors.TextTertiary,
                            )
                        }
                        DeviceInfoDivider()
                        DeviceInfoRow("历史异常次数") {
                            Text(
                                "$issueCount 次",
                                style = AppText.Value,
                                color = if (issueCount > 0) AppColors.DangerStrong else AppColors.TextPrimary,
                            )
                        }
                    }

                    // 5) 该设备的历史巡检记录
                    AppCard(contentPadding = PaddingValues(16.dp), verticalSpacing = 0.dp) {
                        SectionHeader(
                            text = "历史巡检记录",
                            iconRes = R.drawable.ic_nav_history,
                            trailing = {
                                Text(
                                    "共 ${records.size} 条",
                                    style = AppText.Caption,
                                    color = AppColors.TextSecondary,
                                )
                            },
                        )
                        Spacer(Modifier.height(6.dp))
                        if (records.isEmpty()) {
                            Text(
                                "该设备暂无巡检记录。点击上方「正常巡检」或「异常上报」开始第一次巡检，保存后会显示在这里。",
                                style = AppText.Caption,
                                color = AppColors.TextSecondary,
                                modifier = Modifier.padding(vertical = 8.dp),
                            )
                        } else {
                            records.forEachIndexed { index, record ->
                                if (index > 0) DeviceInfoDivider()
                                DeviceHistoryRow(record = record, onClick = { onOpenRecord(record.id) })
                            }
                        }
                    }
                }
            }
        }

        // 底部提示条（保存/分享结果，带 liveRegion）
        if (message != null) {
            AppSnackbar(
                text = message.orEmpty(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = AppDimens.PagePadding, vertical = 16.dp),
            )
        }
    }
}

/** 设备状态徽标：图标 + 文案 + 颜色三重区分，不依赖颜色单独表达。 */
@Composable
private fun DeviceStatusBadge(status: String, modifier: Modifier = Modifier) {
    val label = deviceStatusLabel(status)
    val container = when (status) {
        DeviceStatus.NORMAL -> AppColors.SuccessSoft
        DeviceStatus.FAULT -> AppColors.DangerSoft
        DeviceStatus.MAINTENANCE -> AppColors.PendingSoft
        else -> AppColors.Muted
    }
    val content = when (status) {
        DeviceStatus.NORMAL -> AppColors.SuccessStrong
        DeviceStatus.FAULT -> AppColors.DangerStrong
        DeviceStatus.MAINTENANCE -> AppColors.PendingStrong
        else -> AppColors.TextSecondary
    }
    val iconRes = when (status) {
        DeviceStatus.NORMAL -> R.drawable.ic_check_circle
        DeviceStatus.FAULT -> R.drawable.ic_warning
        DeviceStatus.MAINTENANCE -> R.drawable.ic_refresh
        else -> R.drawable.ic_info
    }
    Row(
        modifier
            .clip(RoundedCornerShape(999.dp))
            .background(container)
            .padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(painterResource(iconRes), contentDescription = null, modifier = Modifier.size(12.dp), tint = content)
        Text(label, style = AppText.CaptionBold, color = content)
    }
}

/** 条件列表项：左字段名 + 右值；语义合并为一条朗读。 */
@Composable
private fun DeviceInfoRow(label: String, content: @Composable () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .semantics(mergeDescendants = true) {}
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            label,
            style = AppText.Caption,
            color = AppColors.TextSecondary,
            modifier = Modifier.width(88.dp),
        )
        content()
    }
}

@Composable
private fun DeviceInfoDivider() {
    HorizontalDivider(thickness = 1.dp, color = AppColors.Border.copy(alpha = 0.7f))
}

/** 设备历史巡检记录行（点击进入现有记录详情）。 */
@Composable
private fun DeviceHistoryRow(record: InspectionRecord, onClick: () -> Unit) {
    val issue = record.isIssue()
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(AppDimens.RadiusMd))
            .clickable(role = Role.Button, onClickLabel = "查看巡检记录详情", onClick = onClick)
            .semantics(mergeDescendants = true) {}
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        IconTile(
            iconRes = if (record.photos().isNotEmpty()) R.drawable.ic_gallery else R.drawable.ic_note,
            tint = if (issue) AppColors.DangerStrong else AppColors.Primary,
            container = if (issue) AppColors.DangerSoft else AppColors.PrimarySoft,
            size = 38.dp,
            corner = AppDimens.RadiusMd,
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                "${formatDeviceTime(record.recordedAt)} · ${record.inspectorName.ifBlank { "未填写巡检员" }}",
                style = AppText.Caption,
                color = AppColors.TextSecondary,
            )
            Text(
                record.note.trim().ifEmpty { "无备注" },
                style = AppText.Compact,
                color = AppColors.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(
            Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(if (issue) AppColors.DangerSoft else AppColors.SuccessSoft)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(
                painterResource(if (issue) R.drawable.ic_warning else R.drawable.ic_check_circle),
                contentDescription = null,
                modifier = Modifier.size(11.dp),
                tint = if (issue) AppColors.DangerStrong else AppColors.SuccessStrong,
            )
            Text(
                if (issue) "异常" else "正常",
                style = AppText.CaptionBold,
                color = if (issue) AppColors.DangerStrong else AppColors.SuccessStrong,
            )
        }
        Icon(
            painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = AppColors.TextTertiary,
        )
    }
}

/**
 * 设备档案列表（扫码页 / 首页入口的无相机备用入口）：
 * 展示所有本地设备档案（首次启动自动播种演示数据），点击进入设备详情。
 */
@Composable
fun DeviceListScreen(
    deviceDao: DeviceDao,
    onBack: () -> Unit,
    onOpenDevice: (String) -> Unit,
) {
    val devices by remember(deviceDao) { deviceDao.observeAll() }.collectAsState(initial = emptyList())
    Column(Modifier.fillMaxSize().background(AppColors.PageBackground)) {
        AppTopBar(title = "设备档案", subtitle = "共 ${devices.size} 台设备", onBack = onBack)
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = AppDimens.PagePadding,
                end = AppDimens.PagePadding,
                top = 6.dp,
                bottom = 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(AppDimens.CardGap),
        ) {
            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(AppDimens.RadiusMd))
                        .background(AppColors.PrimarySoft)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        painterResource(R.drawable.ic_info),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = AppColors.OnPrimarySoft,
                    )
                    Text(
                        "演示设备档案在首次启动时写入本地数据库。点击设备可查看档案、展示或分享二维码，并发起巡检。",
                        style = AppText.Caption,
                        color = AppColors.OnPrimarySoft,
                    )
                }
            }
            items(devices, key = { it.id }) { device ->
                DeviceListRow(device = device, onClick = { onOpenDevice(device.id) })
            }
            if (devices.isEmpty()) {
                item {
                    AppEmptyState(
                        text = "暂无设备档案",
                        hint = "请返回后重试；首次启动会自动写入演示设备。",
                        iconRes = R.drawable.ic_monitor,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun DeviceListRow(device: Device, onClick: () -> Unit) {
    AppCard(
        onClick = onClick,
        modifier = Modifier.semantics {
            contentDescription =
                "设备${device.name}，编号${device.code}，${deviceStatusLabel(device.status)}，${device.lab}，${device.location}"
        },
        contentPadding = PaddingValues(14.dp),
        verticalSpacing = 0.dp,
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            IconTile(
                iconRes = R.drawable.ic_monitor,
                tint = AppColors.Primary,
                container = AppColors.PrimarySoft,
                size = 40.dp,
                corner = AppDimens.RadiusMd,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    device.name,
                    style = AppText.Card,
                    color = AppColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        device.code,
                        style = AppText.num(AppText.Caption),
                        color = AppColors.Primary,
                    )
                    Text("·", style = AppText.Caption, color = AppColors.TextTertiary)
                    Text(
                        device.location,
                        style = AppText.Caption,
                        color = AppColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
            }
            DeviceStatusBadge(device.status)
            Icon(
                painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = AppColors.TextTertiary,
            )
        }
    }
}

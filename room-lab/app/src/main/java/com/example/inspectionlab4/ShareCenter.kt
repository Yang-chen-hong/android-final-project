package com.example.inspectionlab4

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 自定义分享中心（底部弹层）。
 *
 * - 展示当前巡检记录的真实预览（设备 / 巡检点 / 时间 / 巡检员 / 结果 / 备注 / 照片缩略图），详情可展开收起；
 * - 通过 PackageManager 动态查询系统里真实可接收当前内容的应用（真实名称与图标），点击直接分享；
 * - 提供复制巡检文本、保存报告图片、系统分享兜底入口；
 * - 点击照片缩略图进入 PhotoViewer 多图浏览；关闭弹层自然回到巡检详情页。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ShareCenterSheet(record: InspectionRecord, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val snackbarHostState = remember { SnackbarHostState() }

    val photos = remember(record.photoNames) { record.photos() }
    val shareUris = remember(record.id, record.photoNames) { recordShareUris(context, record) }
    val targets = remember(record.id, shareUris.size) { queryShareTargets(context, shareUris.size) }
    val targetIcons = remember(targets) {
        val density = context.resources.displayMetrics.density
        val px = (40f * density).roundToInt().coerceAtLeast(96)
        targets.associate { target ->
            target.packageName to target.icon?.let { drawable ->
                runCatching { drawable.toBitmap(px, px, Bitmap.Config.ARGB_8888).asImageBitmap() }.getOrNull()
            }
        }
    }

    var expanded by rememberSaveable { mutableStateOf(true) }
    var viewingPhoto by remember { mutableStateOf<Int?>(null) }
    var saving by remember { mutableStateOf(false) }

    fun snack(message: String) {
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(message)
        }
    }

    val copyText: () -> Unit = {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val copied = try {
            clipboard?.setPrimaryClip(ClipData.newPlainText("巡检记录", buildShareText(record, shareUris.size)))
            clipboard != null
        } catch (_: Exception) {
            false
        }
        snack(if (copied) "已复制巡检记录文本" else "复制失败，请重试")
    }

    val saveReport: () -> Unit = {
        if (!saving) {
            saving = true
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    val report = try {
                        buildReportBitmap(context, record)
                    } catch (_: Exception) {
                        null
                    } ?: return@withContext false
                    try {
                        saveReportImage(context, report, reportFileName(record))
                    } finally {
                        report.recycle()
                    }
                }
                saving = false
                snack(if (ok) "巡检报告图片已保存到相册" else "保存失败，请检查存储空间后重试")
            }
        }
    }

    // Android 9 及以下保存到公共相册需要 WRITE_EXTERNAL_STORAGE；Android 10+ 走 MediaStore 无需权限。
    val storagePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) saveReport() else snack("未授予存储权限，无法保存报告图片")
    }

    val onSaveClick: () -> Unit = {
        val needsPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        if (needsPermission) {
            storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            saveReport()
        }
    }

    val onSystemShare: () -> Unit = {
        if (!shareRecord(context, record)) snack("分享失败，请重试")
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = AppColors.PageBackground,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = { ShareSheetHandle() },
    ) {
        Box(Modifier.fillMaxWidth()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = AppDimens.PagePadding)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // 标题栏：标题 + 说明 + 48dp 圆形关闭钮
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "分享巡检记录",
                            style = AppText.Title,
                            color = AppColors.TextPrimary,
                            modifier = Modifier.semantics { heading() },
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "选择应用直接发送，或复制文本、保存报告图片",
                            style = AppText.Caption,
                            color = AppColors.TextSecondary,
                        )
                    }
                    Box(
                        Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable(role = Role.Button, onClickLabel = "关闭分享", onClick = onDismiss),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(AppColors.Muted),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_close),
                                contentDescription = "关闭分享",
                                modifier = Modifier.size(18.dp),
                                tint = AppColors.TextPrimary,
                            )
                        }
                    }
                }

                // 真实巡检记录预览卡（详情可展开 / 收起）
                SharePreviewCard(
                    record = record,
                    photos = photos,
                    expanded = expanded,
                    onToggleExpand = { expanded = !expanded },
                    onPhotoClick = { viewingPhoto = it },
                )

                // 真实可分享应用
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            "直接分享到",
                            style = AppText.Section,
                            color = AppColors.TextPrimary,
                            modifier = Modifier.weight(1f),
                        )
                        if (targets.isNotEmpty()) {
                            Text(
                                "${targets.size} 个应用",
                                style = AppText.Caption,
                                color = AppColors.TextTertiary,
                            )
                        }
                    }
                    if (targets.isEmpty()) {
                        val emptyShape = RoundedCornerShape(AppDimens.CardCorner)
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(emptyShape)
                                .background(AppColors.CardBackground, emptyShape)
                                .border(1.dp, AppColors.Border, emptyShape)
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                "未发现可直接接收当前内容的应用",
                                style = AppText.BodyEmphasis,
                                color = AppColors.TextPrimary,
                            )
                            Text(
                                "可点击下方「更多应用（系统分享）」，或复制巡检文本、保存报告图片。",
                                style = AppText.Caption,
                                color = AppColors.TextSecondary,
                            )
                        }
                    } else {
                        Text(
                            if (shareUris.isEmpty()) {
                                "以下应用支持接收纯文本内容"
                            } else {
                                "以下应用支持接收 ${shareUris.size} 张图片与文字内容"
                            },
                            style = AppText.Caption,
                            color = AppColors.TextTertiary,
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            targets.chunked(4).forEach { rowTargets ->
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    rowTargets.forEach { target ->
                                        ShareAppCell(
                                            target = target,
                                            icon = targetIcons[target.packageName],
                                            modifier = Modifier.weight(1f),
                                            onClick = {
                                                if (!shareRecordWithTarget(context, record, target)) {
                                                    snack("无法直接分享到「${target.label}」，可改用下方系统分享")
                                                }
                                            },
                                        )
                                    }
                                    repeat(4 - rowTargets.size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                        }
                    }
                }

                // 复制 / 保存报告 / 系统分享兜底
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ShareActionRow(
                        iconRes = R.drawable.ic_copy,
                        title = "复制巡检文本",
                        subtitle = "复制完整巡检记录文本到剪贴板，可粘贴到任意应用",
                        onClick = copyText,
                    )
                    ShareActionRow(
                        iconRes = R.drawable.ic_download,
                        title = "保存巡检报告图片",
                        subtitle = "生成含巡检信息与照片的报告图，保存到系统相册",
                        loading = saving,
                        enabled = !saving,
                        onClick = onSaveClick,
                    )
                    ShareActionRow(
                        iconRes = R.drawable.ic_share,
                        title = "更多应用（系统分享）",
                        subtitle = "打开系统分享面板，选择其他应用",
                        onClick = onSystemShare,
                    )
                }
            }

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 8.dp),
            ) { data ->
                AppSnackbar(
                    text = data.visuals.message,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    viewingPhoto?.let { start ->
        if (start in photos.indices) {
            PhotoViewer(
                names = photos,
                startIndex = start,
                onClose = { viewingPhoto = null },
            )
        }
    }
}

@Composable
private fun ShareSheetHandle() {
    Box(
        Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(width = 40.dp, height = 4.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(AppColors.TextTertiary.copy(alpha = 0.5f)),
        )
    }
}

/** 记录预览卡：头部设备与结果常显，下方详情（备注 / 照片缩略图）可展开收起。 */
@Composable
private fun SharePreviewCard(
    record: InspectionRecord,
    photos: List<String>,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onPhotoClick: (Int) -> Unit,
) {
    val shape = RoundedCornerShape(20.dp)
    val shownPhotos = photos.take(3)
    val arrowRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        label = "share_expand_arrow",
    )
    Column(
        Modifier
            .fillMaxWidth()
            .appShadow(AppShadows.Card, shape)
            .background(AppColors.CardBackground, shape)
            .border(1.dp, AppColors.Border, shape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 设备 + 巡检点 + 结果状态（图标 + 文字，不只依赖颜色）
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            IconTile(iconRes = R.drawable.ic_monitor, size = 44.dp, corner = AppDimens.RadiusMd)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    record.deviceName.ifBlank { "未命名设备" },
                    style = AppText.Section,
                    color = AppColors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        painterResource(R.drawable.ic_pin),
                        contentDescription = null,
                        modifier = Modifier.size(13.dp),
                        tint = AppColors.TextTertiary,
                    )
                    Text(
                        record.location.ifBlank { "未填写巡检点" },
                        style = AppText.Caption,
                        color = AppColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            ShareResultPill(isIssue = record.isIssue())
        }

        HorizontalDivider(thickness = 1.dp, color = AppColors.Border)

        // 巡检时间 + 巡检员
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    painterResource(R.drawable.ic_clock),
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = AppColors.TextTertiary,
                )
                Text(
                    formatShareTime(record.recordedAt),
                    style = AppText.num(AppText.Caption),
                    color = AppColors.TextSecondary,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    painterResource(R.drawable.ic_person),
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = AppColors.TextTertiary,
                )
                Text(
                    "巡检员 ${record.inspectorName.ifBlank { "未填写" }}",
                    style = AppText.CaptionMedium,
                    color = AppColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // 可展开详情：巡检备注 + 现场照片缩略图
        AnimatedVisibility(visible = expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                HorizontalDivider(thickness = 1.dp, color = AppColors.Border)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("巡检备注", style = AppText.Label, color = AppColors.TextTertiary)
                    Text(
                        record.note.ifBlank { "无备注" },
                        style = AppText.Compact,
                        color = if (record.note.isBlank()) AppColors.TextTertiary else AppColors.TextPrimary,
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "现场照片",
                            style = AppText.Label,
                            color = AppColors.TextTertiary,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            "${photos.size} / 3",
                            style = AppText.num(AppText.Caption),
                            color = AppColors.TextTertiary,
                        )
                    }
                    if (shownPhotos.isEmpty()) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(AppDimens.RadiusMd))
                                .background(AppColors.Muted.copy(alpha = 0.55f))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_gallery),
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                                tint = AppColors.TextTertiary,
                            )
                            Text(
                                "本次巡检未上传照片",
                                style = AppText.Caption,
                                color = AppColors.TextSecondary,
                            )
                        }
                    } else {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            shownPhotos.forEachIndexed { index, name ->
                                val thumbShape = RoundedCornerShape(AppDimens.RadiusMd)
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .aspectRatio(1f)
                                        .clip(thumbShape)
                                        .background(AppColors.Muted)
                                        .border(1.dp, Color.Black.copy(alpha = 0.08f), thumbShape)
                                        .clickable(
                                            role = Role.Button,
                                            onClickLabel = "查看大图",
                                        ) { onPhotoClick(index) }
                                        .testTag("share_photo_$index"),
                                ) {
                                    StoredPhoto(
                                        name = name,
                                        description = "现场照片 ${index + 1}，点击查看大图",
                                        modifier = Modifier.fillMaxSize(),
                                        maxSide = 720,
                                    )
                                }
                            }
                            repeat(3 - shownPhotos.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }

        // 展开 / 收起
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(AppDimens.RadiusMd))
                .background(AppColors.Muted.copy(alpha = 0.55f))
                .clickable(
                    role = Role.Button,
                    onClickLabel = if (expanded) "收起报告详情" else "展开报告详情",
                    onClick = onToggleExpand,
                )
                .semantics { stateDescription = if (expanded) "已展开" else "已收起" },
            contentAlignment = Alignment.Center,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    if (expanded) "收起报告详情" else "展开报告详情",
                    style = AppText.CaptionBold,
                    color = AppColors.OnPrimarySoft,
                )
                Icon(
                    painterResource(R.drawable.ic_chevron_down),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp).rotate(arrowRotation),
                    tint = AppColors.OnPrimarySoft,
                )
            }
        }
    }
}

/** 巡检结果胶囊：正常 / 异常用图标 + 文字共同表达，不只依赖颜色。 */
@Composable
private fun ShareResultPill(isIssue: Boolean) {
    val background = if (isIssue) AppColors.DangerSoft else AppColors.SuccessSoft
    val foreground = if (isIssue) AppColors.DangerStrong else AppColors.SuccessStrong
    Row(
        Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(background)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            painterResource(if (isIssue) R.drawable.ic_warning else R.drawable.ic_check),
            contentDescription = null,
            modifier = Modifier.size(12.dp),
            tint = foreground,
        )
        Text(
            if (isIssue) "异常" else "正常",
            style = AppText.CaptionBold,
            color = foreground,
        )
    }
}

/**
 * 应用图标格：真实应用图标 + 名称，整格可点（≥48dp 触控区域）。
 * 读屏合并为「应用名，分享到该应用」，点击动作播报「分享」。
 */
@Composable
private fun ShareAppCell(
    target: ShareTarget,
    icon: ImageBitmap?,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Column(
        modifier
            .clip(RoundedCornerShape(AppDimens.RadiusMd))
            .clickable(role = Role.Button, onClickLabel = "分享到${target.label}", onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = "${target.label}，分享到该应用"
            }
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier
                .size(50.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(AppColors.CardBackground)
                .border(1.dp, AppColors.Border, RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (icon != null) {
                Image(
                    bitmap = icon,
                    contentDescription = null,
                    modifier = Modifier.size(32.dp),
                )
            } else {
                // 极少数 ROM 取不到图标时用应用名首字占位，不伪造通用图标
                Text(
                    target.label.take(1),
                    style = AppText.Section,
                    color = AppColors.OnPrimarySoft,
                    modifier = Modifier.semantics {
                        contentDescription = "${target.label} 的应用图标"
                    },
                )
            }
        }
        Text(
            target.label,
            style = AppText.CaptionMedium,
            color = AppColors.TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

/** 操作行：图标 + 标题 + 说明 + 右侧箭头，整行 ≥48dp 可点。 */
@Composable
private fun ShareActionRow(
    iconRes: Int,
    title: String,
    subtitle: String,
    loading: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(AppDimens.CardCorner)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .clip(shape)
            .background(AppColors.CardBackground, shape)
            .border(1.dp, AppColors.Border, shape)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = title, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(AppColors.PrimarySoft),
            contentAlignment = Alignment.Center,
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = AppColors.OnPrimarySoft,
                    strokeWidth = 2.dp,
                )
            } else {
                Icon(
                    painterResource(iconRes),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = AppColors.OnPrimarySoft,
                )
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                if (loading) "正在保存报告图片…" else title,
                style = AppText.BodyEmphasis,
                color = if (enabled) AppColors.TextPrimary else AppColors.TextTertiary,
            )
            Text(
                subtitle,
                style = AppText.Caption,
                color = AppColors.TextTertiary,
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

private fun formatShareTime(millis: Long): String =
    SimpleDateFormat("yyyy年M月d日 HH:mm", Locale.SIMPLIFIED_CHINESE).format(Date(millis))

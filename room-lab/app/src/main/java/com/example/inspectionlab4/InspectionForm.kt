package com.example.inspectionlab4

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.util.UUID

private const val MAX_PHOTOS = 3
private const val MAX_NOTE = 200

/**
 * 统一的页面顶栏（巡检表单、拍照页、记录详情共用）。
 * 视觉对齐 Figma AppBar：40dp 圆形返回钮 + 标题，背景与页面一致。
 */
@Composable
internal fun PageHeading(title: String, onBack: () -> Unit, subtitle: String? = null) {
    AppTopBar(
        title = title,
        subtitle = subtitle,
        onBack = onBack,
        modifier = Modifier.background(AppColors.PageBackground),
    )
}

/**
 * 填写巡检页专用顶栏：与 [AppTopBar] 相比，标题用 Figma 的 Title 层级（20 号），
 * 巡检点副标题前加定位图标并单行省略。仅本页使用，不影响巡检详情页。
 */
@Composable
private fun FormTopBar(location: String, onBack: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(AppColors.PageBackground)
            .padding(horizontal = AppDimens.PagePadding)
            .padding(top = 8.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier
                .size(48.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onBack),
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
                    painterResource(R.drawable.ic_arrow_back),
                    contentDescription = "返回",
                    modifier = Modifier.size(19.dp),
                    tint = AppColors.TextPrimary,
                )
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                "填写巡检",
                style = AppText.Title,
                color = AppColors.TextPrimary,
                maxLines = 1,
                modifier = Modifier.semantics { heading() },
            )
            Spacer(Modifier.height(3.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    painterResource(R.drawable.ic_location),
                    contentDescription = null,
                    modifier = Modifier.size(13.dp),
                    tint = AppColors.TextTertiary,
                )
                Text(
                    location,
                    style = AppText.Caption,
                    color = AppColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 表单内输入框颜色：未聚焦淡暖灰底 + 轻描边，聚焦白底 + 2dp 品牌绿环。只用于本页。 */
@Composable
private fun formFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = AppColors.Primary,
    unfocusedBorderColor = AppColors.Border,
    disabledBorderColor = AppColors.Border,
    cursorColor = AppColors.Primary,
    focusedTextColor = AppColors.TextPrimary,
    unfocusedTextColor = AppColors.TextPrimary,
    disabledTextColor = AppColors.TextTertiary,
    focusedPlaceholderColor = AppColors.TextSecondary,
    unfocusedPlaceholderColor = AppColors.TextSecondary,
    disabledPlaceholderColor = AppColors.TextTertiary,
)

/**
 * 输入框底托：未聚焦 `Muted/70` 暖灰底 + 1dp `Border` 细描边，聚焦 `CardBackground` 白底 + 2dp 品牌绿环。
 * [error] 为 true（备注达到上限）时描边换成危险红。
 */
@Composable
private fun FormFieldBox(
    focused: Boolean,
    modifier: Modifier = Modifier,
    error: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(AppDimens.FieldCorner)
    val borderColor = when {
        error -> AppColors.Danger
        focused -> AppColors.Primary
        else -> AppColors.Border
    }
    Box(
        modifier
            .clip(shape)
            .background(if (focused) AppColors.CardBackground else AppColors.Muted.copy(alpha = 0.70f))
            .border(if (focused || error) 2.dp else 1.dp, borderColor, shape),
    ) { content() }
}

@Composable
fun InspectionForm(task: InspectionTask, dao: InspectionRecordDao, onBack: () -> Unit, onSaved: (Long) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val inspectorName by remember(context) {
        InspectorNameStore.observe(context)
    }.collectAsState(initial = "读取中…")
    var note by rememberSaveable(task.id) { mutableStateOf("") }
    var address by rememberSaveable(task.id) { mutableStateOf(task.location) }
    var photos by rememberSaveable(task.id) { mutableStateOf(arrayListOf<String>()) }
    var cameraOpen by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var saveState by remember { mutableStateOf(SaveState.IDLE) }
    var removedPhotos by remember(task.id) { mutableStateOf(arrayListOf<String>()) }
    var undoPhoto by remember { mutableStateOf<String?>(null) }
    // 异常标记：随记录保存到 isAbnormal；设备详情「异常上报」入口会预置为开启
    var abnormal by rememberSaveable(task.id) { mutableStateOf(task.initialAbnormal) }
    val records by remember(dao) { dao.observeAll() }.collectAsState(initial = null)
    val lastRecord = records.orEmpty().filter { it.taskId == task.id }.maxByOrNull { it.recordedAt }
    val noteShake = remember { Animatable(0f) }
    val gps = rememberGpsState()
    val remaining = MAX_PHOTOS - photos.size

    fun addPhotos(sources: List<() -> InputStream?>) {
        if (busy || remaining == 0 || sources.isEmpty()) return
        busy = true
        scope.launch {
            try {
                val imported = withContext(Dispatchers.IO) {
                    // TODO 2: Calculate how many of the incoming sources fit in the remaining slots.
                    val accepted = sources.take(remaining)
                    accepted.mapNotNull { source ->
                        try {
                            savePhoto(context, source)
                        } catch (error: CancellationException) {
                            throw error
                        } catch (_: Exception) {
                            null
                        }
                    }
                }
                photos = ArrayList(photos + imported)
                message = when {
                    imported.size < minOf(remaining, sources.size) -> "部分照片无法读取，请重试"
                    sources.size > remaining -> "本次最多保存 3 张照片"
                    else -> null
                }
            } finally {
                busy = false
            }
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) cameraOpen = true else message = "请授予相机权限，或从相册选择照片"
    }
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(MAX_PHOTOS)
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            val sources = uris.map { uri ->
                {
                    context.contentResolver.openInputStream(uri)
                }
            }
            addPhotos(sources)
        }
    }
    val discard: () -> Unit = {
        if (!busy) {
            photos.forEach { photoFile(context, it).delete() }
            removedPhotos.forEach { photoFile(context, it).delete() }
            onBack()
        }
    }
    BackHandler { if (cameraOpen) cameraOpen = false else discard() }
    if (cameraOpen) {
        InspectionCamera(
            remaining = remaining,
            onBack = { cameraOpen = false },
            onPhoto = { bytes ->
                cameraOpen = false
                addPhotos(listOf({ bytes.inputStream() }))
            },
        )
        return
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().background(AppColors.PageBackground).imePadding()) {
            FormTopBar(location = task.location, onBack = discard)
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = AppDimens.PagePadding)
                    .padding(top = 6.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(AppDimens.CardGap),
            ) {
                // 设备信息区（Figma 深绿主卡）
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
                            iconRes = R.drawable.ic_nav_inspection,
                            tint = AppColors.OnAccent,
                            container = AppColors.PrimaryDark,
                            size = 44.dp,
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                task.deviceName,
                                style = AppText.Title,
                                color = AppColors.OnHero,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    painterResource(R.drawable.ic_pin),
                                    contentDescription = null,
                                    modifier = Modifier.size(12.dp),
                                    tint = AppColors.OnHeroTertiary,
                                )
                                Text(
                                    task.location,
                                    style = AppText.Caption,
                                    color = AppColors.OnHeroSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    HorizontalDivider(color = Color.White.copy(alpha = 0.15f), thickness = 1.dp)
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_person),
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            tint = AppColors.OnHeroSecondary,
                        )
                        Text(
                            inspectorName,
                            style = AppText.Value,
                            color = AppColors.OnHero.copy(alpha = 0.9f),
                            modifier = Modifier.weight(1f).testTag("inspector_name"),
                        )
                        Icon(
                            painterResource(R.drawable.ic_clock),
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            tint = AppColors.OnHeroTertiary,
                        )
                        Text(
                            lastRecord?.let { formRecentLabel(it.recordedAt) } ?: "暂无巡检记录",
                            style = AppText.num(AppText.Caption),
                            color = AppColors.OnHeroTertiary,
                            modifier = Modifier.testTag("last_record"),
                        )
                    }
                }

                // 现场照片区
                AppCard {
                    SectionHeader(
                        text = "现场照片",
                        iconRes = R.drawable.ic_camera,
                        trailing = {
                            val full = remaining == 0
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(if (full) AppColors.Primary else AppColors.Muted)
                                    .padding(horizontal = 10.dp, vertical = 3.dp),
                            ) {
                                Text(
                                    "${photos.size} / $MAX_PHOTOS",
                                    style = AppText.metric(12.5f),
                                    color = if (full) AppColors.Accent else AppColors.TextSecondary,
                                    modifier = Modifier.testTag("photo_count"),
                                )
                            }
                        },
                    )
                    if (photos.isEmpty()) {
                        Text(
                            "还没有现场照片。建议拍摄设备整体与关键细节，作为巡检证据。",
                            style = AppText.Caption,
                            color = AppColors.TextSecondary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(AppDimens.RadiusMd))
                                .background(AppColors.Muted.copy(alpha = 0.6f))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                    PhotoGrid(
                        photos = photos,
                        onRemove = { name ->
                            if (!busy) {
                                photos = ArrayList(photos - name)
                                removedPhotos = ArrayList(removedPhotos + name)
                                undoPhoto = name
                            }
                        },
                    )
                    if (remaining == 0) {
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
                                painterResource(R.drawable.ic_check_circle),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = AppColors.OnPrimarySoft,
                            )
                            Text(
                                "已达到 $MAX_PHOTOS 张上限，无法继续添加；如需更换请先删除一张",
                                style = AppText.CaptionMedium,
                                color = AppColors.OnPrimarySoft,
                            )
                        }
                    }
                    if (remaining > 0) {
                        Row(
                            Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            PhotoActionCard(
                                iconRes = R.drawable.ic_camera,
                                title = "App 内拍照",
                                subtitle = "还可添加 $remaining 张",
                                enabled = !busy && remaining > 0,
                                filled = true,
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                                onClick = {
                                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                                        cameraOpen = true
                                    } else {
                                        permission.launch(Manifest.permission.CAMERA)
                                    }
                                },
                            )
                            PhotoActionCard(
                                iconRes = R.drawable.ic_gallery,
                                title = "从相册选择",
                                subtitle = "最多 $MAX_PHOTOS 张",
                                enabled = !busy && remaining > 0,
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                                onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                            )
                        }
                    }
                }

                // 备注 / 异常标记（对应 Figma「备注与地址」卡）
                AppCard(contentPadding = PaddingValues(16.dp), verticalSpacing = 0.dp) {
                    NoteField(
                        value = note,
                        onValueChange = { note = it.take(MAX_NOTE) },
                        enabled = !busy,
                        shakeX = noteShake.value,
                        onLimitReached = {
                            scope.launch {
                                noteShake.snapTo(0f)
                                noteShake.animateTo(
                                    targetValue = 0f,
                                    animationSpec = keyframes {
                                        durationMillis = 320
                                        -7f at 40
                                        7f at 90
                                        -5f at 140
                                        4f at 190
                                        0f at 240
                                    },
                                )
                            }
                        },
                    )
                    Spacer(Modifier.height(16.dp))
                    AbnormalCard(
                        checked = abnormal,
                        onCheckedChange = { abnormal = it },
                        enabled = !busy,
                    )
                }

                // 巡检地址与定位（对应 Figma「巡检地址与定位」卡）
                AppCard(contentPadding = PaddingValues(16.dp), verticalSpacing = 0.dp) {
                    AddressField(
                        value = address,
                        onValueChange = { address = it },
                        enabled = !busy,
                    )
                    Spacer(Modifier.height(12.dp))
                    GpsStatusCard(state = gps, modifier = Modifier.testTag("gps_card"))
                }
            }

            // 固定底栏：错误/成功文案 + 保存按钮（对应 Figma 的 form footer）
            FormFooter(
                saveState = saveState,
                message = message,
                enabled = !busy && address.isNotBlank(),
                modifier = Modifier.testTag("form_footer"),
                onSave = {
                    busy = true
                    message = null
                    undoPhoto = null
                    saveState = SaveState.SAVING
                    scope.launch {
                        try {
                            val record = InspectionRecord(
                                taskId = task.id,
                                deviceName = task.deviceName,
                                location = address,
                                inspectorName = inspectorName,
                                note = note,
                                photoNames = photos.joinToString("\n"),
                                isAbnormal = abnormal,
                                deviceId = task.deviceId,
                            )

                            // 保存到 Room 数据库
                            val recordId = withContext(Dispatchers.IO) {
                                dao.insert(record)
                            }

                            // 保存成功：先播放成功反馈（对勾 + 粒子），再跳转详情
                            saveState = SaveState.SUCCESS
                            delay(AppMotion.SuccessHold.toLong())
                            onSaved(recordId)
                        } catch (error: CancellationException) {
                            throw error
                        } catch (_: Exception) {
                            saveState = SaveState.ERROR
                            message = "保存失败，请重试"
                            busy = false
                        }
                    }
                },
            )
        }


        // 照片删除撤销（对应 Figma 的删除 snackbar + 撤销）
        if (undoPhoto != null) {
            AppSnackbar(
                text = "已删除 1 张照片",
                actionText = "撤销",
                onAction = {
                    val name = undoPhoto
                    if (name != null) {
                        photos = ArrayList(photos + name)
                        removedPhotos = ArrayList(removedPhotos - name)
                    }
                    undoPhoto = null
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = AppDimens.PagePadding)
                    .padding(bottom = 96.dp)
                    .testTag("undo_photo"),
            )
        }
        LaunchedEffect(undoPhoto) {
            if (undoPhoto != null) {
                delay(6000)
                undoPhoto = null
            }
        }
    }
}

/** 表单底部固定区：错误横幅 / 成功文案 + 保存按钮。 */
@Composable
private fun FormFooter(
    saveState: SaveState,
    message: String?,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onSave: () -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .background(AppColors.PageBackground)
            .navigationBarsPadding(),
    ) {
        HorizontalDivider(color = AppColors.Border, thickness = 1.dp)
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = AppDimens.PagePadding)
                .padding(top = 12.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
        if (saveState == SaveState.ERROR && message != null) {
            AppErrorState(text = message, onAction = null)
        } else if (saveState == SaveState.SUCCESS) {
            Text(
                "巡检记录已保存",
                style = AppText.ButtonSmall,
                color = AppColors.SuccessStrong,
                modifier = Modifier
                    .testTag("save_success_text")
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        AnimatedSaveButton(
            state = saveState,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().testTag("save"),
            onClick = onSave,
        )
        }
    }
}

/** 三格照片网格：已选照片可预览、删除，空位显示占位格。 */
@Composable
private fun PhotoGrid(photos: List<String>, onRemove: (String) -> Unit) {
    var previewIndex by remember { mutableStateOf<Int?>(null) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        repeat(MAX_PHOTOS) { index ->
            val name = photos.getOrNull(index)
            Box(Modifier.weight(1f).aspectRatio(1f)) {
                if (name == null) {
                    EmptyPhotoSlot(next = index == photos.size)
                } else {
                    PhotoTile(
                        name = name,
                        index = index,
                        onPreview = { previewIndex = index },
                        onRemove = { onRemove(name) },
                    )
                }
            }
        }
    }
    previewIndex?.let { index ->
        if (index < photos.size) {
            PhotoViewer(
                names = photos,
                startIndex = index,
                onClose = { previewIndex = null },
                onDelete = { name ->
                    previewIndex = null
                    onRemove(name)
                },
            )
        }
    }
}

@Composable
private fun PhotoTile(name: String, index: Int, onPreview: () -> Unit, onRemove: () -> Unit) {
    val appear = remember(name) { Animatable(0.88f) }
    LaunchedEffect(name) { appear.animateTo(1f, tween(AppMotion.Base, easing = AppMotion.EaseSpring)) }
    Box(Modifier.fillMaxSize().graphicsLayer { scaleX = appear.value; scaleY = appear.value }) {
        Box(
            Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(AppDimens.FieldCorner))
                .background(AppColors.Muted)
                .border(1.dp, Color.Black.copy(alpha = 0.10f), RoundedCornerShape(AppDimens.FieldCorner))
                .clickable(role = Role.Button, onClickLabel = "查看大图", onClick = onPreview),
        ) {
            StoredPhoto(name, "现场照片 ${index + 1}", Modifier.fillMaxSize(), 320)
            Text(
                "${index + 1}",
                style = AppText.metric(10.5f),
                color = Color.White,
                modifier = Modifier
                    .clearAndSetSemantics {}
                    .align(Alignment.BottomStart)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0x8C000000))
                    .padding(horizontal = 5.dp, vertical = 1.dp),
            )
        }
        // 删除钮骑在照片右上角外侧，带 2dp 底色描边；不随照片出现动画缩放。
        // 触控区扩大到 48dp，视觉仍是 28dp 圆钮。
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .offset(x = 16.dp, y = (-16).dp)
                .zIndex(1f)
                .size(48.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onRemove),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(AppColors.TextPrimary)
                    .border(2.dp, AppColors.CardBackground, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(R.drawable.ic_close),
                    contentDescription = "删除第 ${index + 1} 张照片",
                    modifier = Modifier.size(13.dp),
                    tint = AppColors.PageBackground,
                )
            }
        }
    }
}

/**
 * 空照片位：虚线框占位。next=true 为下一个将要填入的位置（品牌绿提示 + 加号），其余为弱化的「待添加」。
 */
@Composable
private fun EmptyPhotoSlot(next: Boolean = false) {
    val shape = RoundedCornerShape(AppDimens.FieldCorner)
    val border = if (next) AppColors.PrimaryDark.copy(alpha = 0.70f) else AppColors.BorderStrong.copy(alpha = 0.55f)
    val container = if (next) AppColors.PrimarySoft.copy(alpha = 0.70f) else AppColors.Muted.copy(alpha = 0.35f)
    val tint = if (next) AppColors.OnPrimarySoft else AppColors.TextTertiary
    Box(
        Modifier
            .fillMaxSize()
            .clip(shape)
            .background(container)
            .drawBehind {
                val stroke = 1.5.dp.toPx()
                val inset = stroke / 2f
                drawRoundRect(
                    color = border,
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - stroke, size.height - stroke),
                    cornerRadius = CornerRadius(AppDimens.FieldCorner.toPx() - inset, AppDimens.FieldCorner.toPx() - inset),
                    style = Stroke(
                        width = stroke,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()), 0f),
                    ),
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                painterResource(if (next) R.drawable.ic_add else R.drawable.ic_gallery),
                contentDescription = null,
                modifier = Modifier.size(if (next) 22.dp else 18.dp),
                tint = tint,
            )
            Text(
                if (next) "添加" else "待添加",
                style = AppText.CaptionMedium,
                color = tint,
            )
        }
    }
}

/**
 * 照片操作卡（拍照 / 相册）：横向布局。filled=true 为主操作（品牌绿实心 + 柠檬绿图标底），
 * 否则为白底描边卡 + 软绿图标底。
 */
@Composable
private fun PhotoActionCard(
    iconRes: Int,
    title: String,
    subtitle: String,
    enabled: Boolean,
    filled: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(AppDimens.CardCorner)
    val container = when {
        !enabled -> AppColors.Muted
        filled -> AppColors.Primary
        else -> AppColors.CardBackground
    }
    val titleColor = when {
        !enabled -> AppColors.TextTertiary
        filled -> Color.White
        else -> AppColors.TextPrimary
    }
    val subtitleColor = when {
        !enabled -> AppColors.TextTertiary
        filled -> Color.White.copy(alpha = 0.72f)
        else -> AppColors.TextSecondary
    }
    Card(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 68.dp),
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = container),
        border = if (!filled && enabled) BorderStroke(1.dp, AppColors.Border) else null,
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            IconBadge(
                iconRes = iconRes,
                tint = when {
                    !enabled -> AppColors.TextTertiary
                    filled -> AppColors.OnAccent
                    else -> AppColors.OnPrimarySoft
                },
                container = when {
                    !enabled -> AppColors.CardBackground.copy(alpha = 0.45f)
                    filled -> AppColors.Accent
                    else -> AppColors.PrimarySoft
                },
                size = 36.dp,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    title,
                    style = AppText.Button,
                    color = titleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    subtitle,
                    style = AppText.Caption,
                    color = subtitleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 备注区：标题行 + 带「选填」标签的多行输入框 + 输入框右下角的真实字数统计。 */
@Composable
private fun NoteField(
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    shakeX: Float,
    onLimitReached: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val length = value.length
    val atLimit = length >= MAX_NOTE
    val nearLimit = length >= MAX_NOTE - 20
    val isError = atLimit || nearLimit
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            painterResource(R.drawable.ic_note),
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = AppColors.PrimaryDark,
        )
        Text("备注", style = AppText.Section, color = AppColors.TextPrimary)
        Text("选填", style = AppText.Caption, color = AppColors.TextTertiary)
    }
    Spacer(Modifier.height(8.dp))
    FormFieldBox(
        focused = focused,
        error = isError,
        modifier = Modifier.fillMaxWidth().offset(x = shakeX.dp),
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = { raw ->
                val next = raw.take(MAX_NOTE)
                if (next.length == MAX_NOTE && value.length < MAX_NOTE) onLimitReached()
                onValueChange(next)
            },
            modifier = Modifier.fillMaxWidth().testTag("note"),
            enabled = enabled,
            interactionSource = interaction,
            textStyle = AppText.Field.copy(color = if (enabled) AppColors.TextPrimary else AppColors.TextTertiary),
            placeholder = { Text("记录设备状态、异常现象或后续跟进事项", style = AppText.Placeholder) },
            minLines = 3,
            maxLines = 5,
            shape = RoundedCornerShape(AppDimens.FieldCorner),
            colors = formFieldColors().copy(
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                disabledContainerColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                disabledIndicatorColor = Color.Transparent,
            ),
        )
        // 输入框内部底行：左侧上限提示（满额/接近上限）、右侧真实字数统计，随输入动态变化。
        Row(
            Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                when {
                    atLimit -> "已达 $MAX_NOTE 字上限，无法继续输入"
                    nearLimit -> "即将达到字数上限"
                    else -> ""
                },
                style = AppText.Caption,
                color = if (atLimit) AppColors.Danger else AppColors.PendingStrong,
                maxLines = 1,
            )
            Text(
                "$length / $MAX_NOTE",
                style = AppText.num(AppText.metric(11f)),
                color = when {
                    atLimit -> AppColors.Danger
                    nearLimit -> AppColors.PendingStrong
                    else -> AppColors.TextTertiary
                },
                modifier = Modifier.testTag("note_count"),
            )
        }
    }
}

/**
 * 标记为异常：独立的白色圆角卡。
 * 左侧浅暖灰方形圆角容器里的警告图标 + 中间标题/说明 + 右侧轻量开关；开启时仅图标底换成浅红，不改整卡底色。
 */
@Composable
private fun AbnormalCard(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean,
) {
    val shape = RoundedCornerShape(AppDimens.FieldCorner)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(AppColors.CardBackground)
            .border(1.dp, if (checked) AppColors.Danger.copy(alpha = 0.35f) else AppColors.Border, shape)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(if (checked) AppColors.DangerSoft else AppColors.Muted),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_warning),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = if (checked) AppColors.Danger else AppColors.TextTertiary,
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                "标记为异常",
                style = AppText.Value.copy(fontWeight = FontWeight.Bold),
                color = AppColors.TextPrimary,
            )
            Text(
                "发现故障或隐患时开启，首页将显示异常状态",
                style = AppText.Caption,
                color = AppColors.TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        // 开关只作视觉呈现：整卡是唯一的 toggleable 语义节点，避免 TalkBack 重复朗读。
        Box(
            Modifier
                .testTag("abnormal_switch")
                .alpha(if (enabled) 1f else 0.5f),
            contentAlignment = Alignment.Center,
        ) {
            AppSwitch(
                checked = checked,
                onCheckedChange = {},
                interactive = false,
            )
        }
    }
}

/**
 * 巡检地址输入框：保留「巡检地址」标题；浅暖灰底 + 细边框；左侧定位图标放在浅绿方形圆角容器里；
 * 右侧清除按钮带浅灰圆形底板；地址单行输入，过长自动在左侧截断，不会与右侧按钮重叠。
 */
@Composable
private fun AddressField(
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Text("巡检地址", style = AppText.CaptionMedium, color = AppColors.TextSecondary)
    Spacer(Modifier.height(6.dp))
    FormFieldBox(focused = focused, modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = AppDimens.FieldHeight)
                .padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(AppColors.PrimarySoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(R.drawable.ic_location),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = AppColors.PrimaryDark,
                )
            }
            Box(Modifier.weight(1f).heightIn(min = 40.dp), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) {
                    Text(
                        "填写巡检地址",
                        style = AppText.Placeholder,
                        color = AppColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clearAndSetSemantics {},
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("address")
                        .semantics { contentDescription = "巡检地址" },
                    enabled = enabled,
                    singleLine = true,
                    interactionSource = interaction,
                    textStyle = AppText.Field.copy(
                        color = if (enabled) AppColors.TextPrimary else AppColors.TextTertiary,
                    ),
                    cursorBrush = SolidColor(AppColors.Primary),
                )
            }
            // 触控区 48dp（视觉仍是 28dp 圆钮，靠右 10dp 对齐原位置）
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(enabled = enabled && value.isNotEmpty(), role = Role.Button) {
                        onValueChange("")
                    }
                    .semantics {
                        if (enabled && value.isNotEmpty()) contentDescription = "清除地址"
                    }
                    .testTag("address_clear"),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .offset(x = 10.dp)
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(AppColors.TextPrimary.copy(alpha = 0.08f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_close),
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = if (value.isEmpty()) AppColors.TextTertiary.copy(alpha = 0.45f) else AppColors.TextSecondary,
                    )
                }
            }
        }
    }
}

internal fun photoFile(context: Context, name: String): File =
    File(File(context.filesDir, "inspection-photos"), name)

private fun savePhoto(context: Context, source: () -> InputStream?): String {
    val name = UUID.randomUUID().toString()
    val file = photoFile(context, name)
    file.parentFile?.mkdirs()
    try {
        checkNotNull(source()).use { input -> file.outputStream().use { input.copyTo(it) } }
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, options)
        check(options.outWidth > 0 && options.outHeight > 0)
        return name
    } catch (error: Exception) {
        file.delete()
        throw error
    }
}

@Composable
internal fun PhotoStrip(photos: List<String>, onRemove: ((String) -> Unit)? = null) {
    var selected by remember { mutableStateOf<Int?>(null) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        photos.forEachIndexed { index, name ->
            Box(Modifier.weight(1f).aspectRatio(1f)) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(AppDimens.FieldCorner))
                        .background(AppColors.Muted)
                        .clickable(role = Role.Button, onClickLabel = "查看大图") { selected = index },
                ) {
                    StoredPhoto(name, "现场照片 ${index + 1}", Modifier.fillMaxSize(), 320)
                }
                if (onRemove != null) {
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 8.dp, y = (-8).dp)
                            .zIndex(1f)
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable(role = Role.Button) { onRemove(name) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(AppColors.TextPrimary),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_close),
                                contentDescription = "删除第 ${index + 1} 张照片",
                                modifier = Modifier.size(13.dp),
                                tint = AppColors.PageBackground,
                            )
                        }
                    }
                }
            }
        }
    }
    selected?.let { index ->
        if (index < photos.size) {
            PhotoViewer(
                names = photos,
                startIndex = index,
                onClose = { selected = null },
                onDelete = onRemove?.let { remove -> { name -> selected = null; remove(name) } },
            )
        }
    }
}

@Composable
internal fun StoredPhoto(name: String, description: String?, modifier: Modifier, maxSide: Int,
                        scale: ContentScale = ContentScale.Crop) {
    val context = LocalContext.current
    val bitmap by produceState<ImageBitmap?>(null, name, maxSide) {
        value = withContext(Dispatchers.IO) {
            val path = photoFile(context, name).path
            val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, size)
            var sample = 1
            while (maxOf(size.outWidth, size.outHeight) / sample > maxSide * 2) sample *= 2
            BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
        }
    }
    val image = bitmap
    if (image != null) Image(image, description, modifier, contentScale = scale)
    else Box(modifier, contentAlignment = Alignment.Center) { Text("照片预览") }
}


/** 表单用的最近巡检时间文案。 */
private fun formRecentLabel(millis: Long): String {
    val now = java.util.Calendar.getInstance()
    val target = java.util.Calendar.getInstance().apply { timeInMillis = millis }
    val pattern = if (
        now.get(java.util.Calendar.YEAR) == target.get(java.util.Calendar.YEAR) &&
        now.get(java.util.Calendar.DAY_OF_YEAR) == target.get(java.util.Calendar.DAY_OF_YEAR)
    ) "今天 HH:mm" else "M/d HH:mm"
    return java.text.SimpleDateFormat(pattern, java.util.Locale.getDefault())
        .format(java.util.Date(millis))
}

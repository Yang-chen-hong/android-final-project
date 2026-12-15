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
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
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

/**
 * 统一的页面顶栏（巡检表单、拍照页、记录详情共用）。
 * 视觉对齐 Figma AppBar：40dp 圆形返回钮 + 标题，背景与页面一致。
 */
@Composable
internal fun PageHeading(title: String, onBack: () -> Unit) {
    AppTopBar(
        title = title,
        onBack = onBack,
        modifier = Modifier.background(AppColors.PageBackground),
    )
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
            onBack()
        }
    }
    BackHandler { if (cameraOpen) cameraOpen = false else discard() }
    if (cameraOpen) {
        InspectionCamera(
            onBack = { cameraOpen = false },
            onPhoto = { bytes ->
                cameraOpen = false
                addPhotos(listOf({ bytes.inputStream() }))
            },
        )
        return
    }

    Column(Modifier.fillMaxSize().background(AppColors.PageBackground).imePadding()) {
        PageHeading("填写巡检", discard)
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = AppDimens.PagePadding, vertical = AppDimens.CardGap),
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
                            style = MaterialTheme.typography.titleLarge,
                            color = AppColors.OnHero,
                        )
                        Text(
                            task.location,
                            style = MaterialTheme.typography.bodySmall,
                            color = AppColors.OnHeroSecondary,
                        )
                    }
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(AppDimens.RadiusMd))
                        .background(Color.White.copy(alpha = 0.10f))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        painterResource(R.drawable.ic_person),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = AppColors.OnHeroSecondary,
                    )
                    Text(
                        "巡检员：$inspectorName",
                        style = MaterialTheme.typography.bodyMedium,
                        color = AppColors.OnHero,
                        modifier = Modifier.weight(1f).testTag("inspector_name"),
                    )
                }
            }

            // 现场照片区
            AppCard {
                SectionHeader(
                    text = "现场照片",
                    iconRes = R.drawable.ic_camera,
                    trailing = {
                        Text(
                            "${photos.size} / $MAX_PHOTOS",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (remaining == 0) AppColors.SuccessStrong else AppColors.TextSecondary,
                            modifier = Modifier.testTag("photo_count"),
                        )
                    },
                )
                PhotoGrid(
                    photos = photos,
                    onRemove = { name ->
                        if (!busy) {
                            photos = ArrayList(photos - name)
                            photoFile(context, name).delete()
                        }
                    },
                )
                if (remaining == 0) {
                    Text(
                        "已达到 $MAX_PHOTOS 张上限，删除后可重新添加",
                        style = MaterialTheme.typography.bodySmall,
                        color = AppColors.TextSecondary,
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PhotoActionCard(
                        iconRes = R.drawable.ic_camera,
                        title = "App 内拍照",
                        subtitle = "还可添加 $remaining 张",
                        enabled = !busy && remaining > 0,
                        filled = true,
                        modifier = Modifier.weight(1f),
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
                        modifier = Modifier.weight(1f),
                        onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    )
                }
            }

            // 备注 / 地址 / 定位状态
            AppCard {
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(200) },
                    modifier = Modifier.fillMaxWidth().testTag("note"),
                    enabled = !busy,
                    label = { Text("备注") },
                    placeholder = { Text("记录设备状态、异常情况等") },
                    supportingText = { Text("${note.length} / 200") },
                    minLines = 3,
                    maxLines = 5,
                    shape = RoundedCornerShape(AppDimens.FieldCorner),
                    colors = appFieldColors(),
                )
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    modifier = Modifier.fillMaxWidth().testTag("address"),
                    enabled = !busy,
                    label = { Text("巡检地址") },
                    singleLine = true,
                    leadingIcon = {
                        Icon(
                            painterResource(R.drawable.ic_location),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = AppColors.TextTertiary,
                        )
                    },
                    shape = RoundedCornerShape(AppDimens.FieldCorner),
                    colors = appFieldColors(),
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(AppDimens.RadiusMd))
                        .background(AppColors.Muted)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        painterResource(R.drawable.ic_target),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = AppColors.TextTertiary,
                    )
                    Text(
                        "定位状态 · 待接入（地址请手动填写）",
                        style = MaterialTheme.typography.bodySmall,
                        color = AppColors.TextSecondary,
                        modifier = Modifier.weight(1f),
                    )
                    StatusTag("待接入", TagTone.NEUTRAL)
                }
            }

            message?.let {
                MessagePanel(
                    text = it,
                    isError = true,
                    iconRes = R.drawable.ic_warning,
                )
            }

            AnimatedSaveButton(
                state = saveState,
                enabled = !busy && address.isNotBlank(),
                modifier = Modifier.fillMaxWidth().testTag("save"),
                onClick = {
                    busy = true
                    message = null
                    saveState = SaveState.SAVING
                    scope.launch {
                        try {
                            val record = InspectionRecord(
                                taskId = task.id,
                                deviceName = task.deviceName,
                                location = address,
                                inspectorName = inspectorName,
                                note = note,
                                photoNames = photos.joinToString("\n")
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
            Spacer(Modifier.height(4.dp))
        }
    }
}

/** 三格照片网格：已选照片可预览、删除，空位显示占位格。 */
@Composable
private fun PhotoGrid(photos: List<String>, onRemove: (String) -> Unit) {
    var previewIndex by remember { mutableStateOf<Int?>(null) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        repeat(MAX_PHOTOS) { index ->
            val name = photos.getOrNull(index)
            Box(Modifier.weight(1f).aspectRatio(1f)) {
                if (name == null) {
                    EmptyPhotoSlot()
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
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { scaleX = appear.value; scaleY = appear.value }
            .clip(RoundedCornerShape(AppDimens.FieldCorner))
            .background(AppColors.Muted)
            .clickable(onClick = onPreview),
    ) {
        StoredPhoto(name, "现场照片 ${index + 1}", Modifier.fillMaxSize(), 320)
        // 左上角序号角标（Figma 照片格右下角序号）
        Text(
            "${index + 1}",
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(4.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color(0x8C000000))
                .padding(horizontal = 5.dp, vertical = 1.dp),
        )
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .padding(4.dp)
                .size(24.dp)
                .clip(CircleShape)
                .background(AppColors.TextPrimary)
                .clickable(onClick = onRemove),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_close),
                contentDescription = "删除照片",
                modifier = Modifier.size(13.dp),
                tint = AppColors.PageBackground,
            )
        }
    }
}

@Composable
private fun EmptyPhotoSlot() {
    Column(
        Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(AppDimens.FieldCorner))
            .background(AppColors.PageBackground)
            .border(1.dp, AppColors.Border, RoundedCornerShape(AppDimens.FieldCorner)),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            painterResource(R.drawable.ic_gallery),
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = AppColors.TextTertiary,
        )
        Spacer(Modifier.height(4.dp))
        Text("待添加", style = MaterialTheme.typography.labelSmall, color = AppColors.TextTertiary)
    }
}

/** 统一的照片操作卡片（拍照 / 相册）。filled=true 时为 Figma 的主色实心卡。 */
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
    val container = when {
        !enabled -> AppColors.Muted
        filled -> AppColors.Primary
        else -> AppColors.Muted
    }
    val titleColor = when {
        !enabled -> AppColors.TextTertiary
        filled -> Color.White
        else -> AppColors.TextPrimary
    }
    val subtitleColor = when {
        !enabled -> AppColors.TextTertiary
        filled -> Color.White.copy(alpha = 0.75f)
        else -> AppColors.TextSecondary
    }
    Card(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = RoundedCornerShape(AppDimens.CardCorner),
        colors = CardDefaults.cardColors(containerColor = container),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 12.dp, horizontal = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            IconBadge(
                iconRes = iconRes,
                tint = when {
                    !enabled -> AppColors.TextTertiary
                    filled -> AppColors.OnAccent
                    else -> AppColors.OnPrimarySoft
                },
                container = when {
                    !enabled -> AppColors.Muted
                    filled -> AppColors.Accent
                    else -> AppColors.PrimarySoft
                },
                size = 34.dp,
            )
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                color = titleColor,
            )
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = subtitleColor)
        }
    }
}

private fun photoFile(context: Context, name: String): File =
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
                        .clickable { selected = index },
                ) {
                    StoredPhoto(name, "现场照片 ${index + 1}", Modifier.fillMaxSize(), 320)
                }
                if (onRemove != null) {
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(4.dp)
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(AppColors.TextPrimary)
                            .clickable { onRemove(name) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_close),
                            contentDescription = "删除照片",
                            modifier = Modifier.size(13.dp),
                            tint = AppColors.PageBackground,
                        )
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
internal fun StoredPhoto(name: String, description: String, modifier: Modifier, maxSide: Int,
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

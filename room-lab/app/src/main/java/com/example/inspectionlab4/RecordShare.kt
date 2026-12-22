package com.example.inspectionlab4

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.core.content.FileProvider
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 巡检照片文件以 UUID 命名、没有扩展名，FileProvider 默认会把 MIME 推断成
 * application/octet-stream。这里改为按文件头识别真实图片格式，返回具体的
 * image/jpeg、image/png、image/webp 等类型，而不是通配的 image 类型，
 * 让系统分享面板与目标应用能正常解码并显示真实照片缩略图。
 */
class ShareFileProvider : FileProvider() {
    override fun getType(uri: Uri): String {
        // AI 巡检助手导出的报告文件有明确扩展名，优先按扩展名返回 MIME，避免被当作图片嗅探。
        val name = uri.lastPathSegment?.lowercase(Locale.US).orEmpty()
        if (name.endsWith(".pdf")) return "application/pdf"
        if (name.endsWith(".xlsx")) {
            return "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        }
        return try {
            context?.contentResolver?.openInputStream(uri)?.use { input ->
                val header = ByteArray(12)
                val read = input.read(header)
                if (read > 0) sniffImageMime(header, read) else "image/jpeg"
            } ?: "image/jpeg"
        } catch (_: Exception) {
            "image/jpeg"
        }
    }
}

/** 根据文件头魔数识别照片真实格式，不依赖文件名扩展名。 */
private fun sniffImageMime(header: ByteArray, length: Int): String {
    fun at(index: Int): Int = header[index].toInt() and 0xFF
    if (length >= 3 && at(0) == 0xFF && at(1) == 0xD8 && at(2) == 0xFF) return "image/jpeg"
    if (length >= 8 && at(0) == 0x89 && at(1) == 0x50 && at(2) == 0x4E && at(3) == 0x47) return "image/png"
    if (length >= 12 && at(0) == 0x52 && at(1) == 0x49 && at(2) == 0x46 && at(3) == 0x46 &&
        at(8) == 0x57 && at(9) == 0x45 && at(10) == 0x42 && at(11) == 0x50
    ) {
        return "image/webp"
    }
    if (length >= 4 && at(0) == 0x47 && at(1) == 0x49 && at(2) == 0x46 && at(3) == 0x38) return "image/gif"
    if (length >= 12 && at(4) == 0x66 && at(5) == 0x74 && at(6) == 0x79 && at(7) == 0x70) {
        val brand = String(header, 8, 4, Charsets.US_ASCII)
        if (brand == "heic" || brand == "heix" || brand == "hevc" || brand == "mif1" || brand == "msf1") {
            return "image/heif"
        }
    }
    if (length >= 2 && at(0) == 0x42 && at(1) == 0x4D) return "image/bmp"
    return "image/jpeg"
}

/** 分享/邮件主题：记录类型 + 设备，地点存在时补充巡检点。 */
internal fun buildShareSubject(record: InspectionRecord): String {
    val location = record.location.trim()
    return if (location.isEmpty()) {
        "巡检记录 · ${record.deviceName}"
    } else {
        "巡检记录 · ${record.deviceName}（$location）"
    }
}

/** 生成分享文本：首行标题，随后为清晰的逐行字段，便于在聊天、邮件中直接阅读。 */
internal fun buildShareText(record: InspectionRecord, photoCount: Int): String {
    val formatter = SimpleDateFormat("yyyy年M月d日 HH:mm", Locale.SIMPLIFIED_CHINESE)
    return buildString {
        appendLine("【巡检记录】${record.deviceName}")
        appendLine("巡检点：${record.location.ifBlank { "未填写" }}")
        appendLine("巡检时间：${formatter.format(Date(record.recordedAt))}")
        appendLine("巡检员：${record.inspectorName.ifBlank { "未填写" }}")
        appendLine("巡检结果：${if (record.isIssue()) "异常" else "正常"}")
        appendLine("备注：${record.note.ifBlank { "无" }}")
        append("照片：${if (photoCount > 0) "$photoCount 张" else "无"}")
    }
}

/**
 * 解析当前记录可分享的图片 URI（经 FileProvider 授权）：
 * 跳过照片文件缺失或内容为空的情况，URI 获取失败也不抛出，调用方按实际数量决定分享形态。
 */
internal fun recordShareUris(context: Context, record: InspectionRecord): List<Uri> {
    val authority = "${context.packageName}.fileprovider"
    return record.photos().mapNotNull { name ->
        val file = photoFile(context, name)
        if (!file.isFile || file.length() <= 0L) {
            null
        } else {
            try {
                FileProvider.getUriForFile(context, authority, file)
            } catch (_: IllegalArgumentException) {
                null
            } catch (_: Exception) {
                null
            }
        }
    }
}

/** 纯文本分享 Intent（ACTION_SEND text/plain）。 */
private fun buildTextShareIntent(text: String, subject: String): Intent =
    Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, text)
    }

/** 单张图片分享 Intent：ACTION_SEND + 真实图片 MIME + 文本；ClipData 与读权限一起授权。 */
private fun buildSingleImageShareIntent(context: Context, uri: Uri, text: String, subject: String): Intent =
    Intent(Intent.ACTION_SEND).apply {
        type = context.contentResolver.getType(uri) ?: "image/*"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, text)
        clipData = ClipData.newUri(context.contentResolver, subject, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

/** 多张图片分享 Intent：ACTION_SEND_MULTIPLE + 图片通配 MIME + 文本；ClipData 列出全部 URI 保证授权。 */
private fun buildMultiImageShareIntent(context: Context, uris: List<Uri>, text: String, subject: String): Intent =
    Intent(Intent.ACTION_SEND_MULTIPLE).apply {
        type = "image/*"
        putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, text)
        clipData = ClipData.newUri(context.contentResolver, subject, uris.first()).apply {
            uris.drop(1).forEach { addItem(ClipData.Item(it)) }
        }
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

/**
 * 一键分享巡检记录（系统原生 Sharesheet，作为自定义分享中心的备用入口）：
 * - 有可用照片时同时分享图片与文本（单张用 ACTION_SEND，多张用 ACTION_SEND_MULTIPLE），通过 FileProvider 授权读取；
 * - 照片全部缺失 / 取 URI 失败时自动退化为纯文本分享；
 * - 分享失败（无可用应用或其他异常）用 Toast 提示，不抛出到调用方。
 *
 * @return 是否成功拉起系统分享面板。
 */
internal fun shareRecord(context: Context, record: InspectionRecord): Boolean {
    val uris = recordShareUris(context, record)
    val text = buildShareText(record, uris.size)
    val subject = buildShareSubject(record)
    val send = when {
        uris.isEmpty() -> buildTextShareIntent(text, subject)
        uris.size == 1 -> buildSingleImageShareIntent(context, uris.first(), text, subject)
        else -> buildMultiImageShareIntent(context, uris, text, subject)
    }
    return try {
        val chooser = Intent.createChooser(send, subject)
        chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(chooser)
        true
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "未找到可用于分享的应用", Toast.LENGTH_SHORT).show()
        false
    } catch (_: Exception) {
        Toast.makeText(context, "分享失败，请重试", Toast.LENGTH_SHORT).show()
        false
    }
}

/**
 * 系统中真实可接收分享的应用：应用名、真实图标来自 PackageManager，
 * 内容能力来自对纯文本、单图图片、多图图片三种 Intent 的查询结果，不做硬编码。
 */
internal data class ShareTarget(
    val packageName: String,
    val label: String,
    val icon: Drawable?,
    val supportsText: Boolean,
    val supportsSingleImage: Boolean,
    val supportsMultipleImages: Boolean,
)

private class MutableShareTarget(
    val packageName: String,
    val label: String,
    val icon: Drawable?,
) {
    var supportsText = false
    var supportsSingleImage = false
    var supportsMultipleImages = false

    fun toShareTarget() = ShareTarget(
        packageName = packageName,
        label = label,
        icon = icon,
        supportsText = supportsText,
        supportsSingleImage = supportsSingleImage,
        supportsMultipleImages = supportsMultipleImages,
    )
}

/**
 * 动态查询能直接接收当前巡检记录的应用列表（Android 11+ 依赖 Manifest 的 <queries> 可见性声明）：
 * - 按当前照片数量（0 张 → 纯文本；1 张 → 单图；多张 → 多图）筛选真正支持对应内容的应用；
 * - 合并三种 Intent 的查询结果并去重，排除本应用自身；
 * - 优先展示同时支持文本与图片的应用，其余按应用名排序。
 */
internal fun queryShareTargets(context: Context, photoCount: Int): List<ShareTarget> {
    val pm = context.packageManager
    val ownPackage = context.packageName
    val merged = LinkedHashMap<String, MutableShareTarget>()

    fun query(intent: Intent, onFound: (MutableShareTarget) -> Unit) {
        val resolved = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(intent, 0)
            }
        } catch (_: Exception) {
            emptyList()
        }
        resolved.forEach { info ->
            val packageName = info.activityInfo?.packageName ?: return@forEach
            if (packageName == ownPackage) return@forEach
            val label = runCatching { info.loadLabel(pm).toString() }.getOrNull().orEmpty()
            val icon = runCatching { info.loadIcon(pm) }.getOrNull()
            val target = merged.getOrPut(packageName) {
                MutableShareTarget(packageName, label.ifBlank { packageName }, icon)
            }
            onFound(target)
        }
    }

    query(Intent(Intent.ACTION_SEND).setType("text/plain")) { it.supportsText = true }
    query(Intent(Intent.ACTION_SEND).setType("image/*")) { it.supportsSingleImage = true }
    query(Intent(Intent.ACTION_SEND_MULTIPLE).setType("image/*")) { it.supportsMultipleImages = true }

    val candidates = merged.values.filter { target ->
        when {
            photoCount <= 0 -> target.supportsText
            photoCount == 1 -> target.supportsSingleImage
            else -> target.supportsMultipleImages
        }
    }
    return candidates
        .map { it.toShareTarget() }
        .sortedWith(
            compareByDescending<ShareTarget> { target ->
                when {
                    photoCount <= 0 -> target.supportsText
                    photoCount == 1 -> target.supportsText && target.supportsSingleImage
                    else -> target.supportsSingleImage && target.supportsMultipleImages
                }
            }.thenBy { it.label.lowercase(Locale.getDefault()) }
        )
}

/**
 * 直接分享到用户选定的应用（不经过系统 Chooser）。
 * 依据目标应用的真实能力与当前可用照片决定分享形态：多图 → 单图 → 纯文本逐级降级，
 * 图片 URI 与读取授权通过 Intent + ClipData 传递；缺失照片自动退化为纯文本或首张图片。
 *
 * @return true 表示成功拉起目标应用；false 表示目标不可用或分享失败，由调用方提示并引导使用系统分享。
 */
internal fun shareRecordWithTarget(context: Context, record: InspectionRecord, target: ShareTarget): Boolean {
    val uris = recordShareUris(context, record)
    val text = buildShareText(record, uris.size)
    val subject = buildShareSubject(record)
    val send = when {
        uris.isEmpty() || (!target.supportsSingleImage && !target.supportsMultipleImages) ->
            buildTextShareIntent(text, subject)

        uris.size == 1 ->
            if (target.supportsSingleImage) {
                buildSingleImageShareIntent(context, uris.first(), text, subject)
            } else {
                buildTextShareIntent(text, subject)
            }

        else -> when {
            target.supportsMultipleImages -> buildMultiImageShareIntent(context, uris, text, subject)
            target.supportsSingleImage -> buildSingleImageShareIntent(context, uris.first(), text, subject)
            else -> buildTextShareIntent(text, subject)
        }
    }
    send.setPackage(target.packageName)
    return try {
        context.startActivity(send)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    } catch (_: Exception) {
        false
    }
}

package com.example.inspectionlab4

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.io.File
import java.io.FileOutputStream

/**
 * 设备二维码内容：只写入设备唯一且稳定的 ID（如 `dev-a203-projector`），
 * 不写入设备名称、位置等档案信息；扫码端凭 ID 查询本地 Room 设备档案。
 */
internal fun qrContent(deviceId: String): String = deviceId.trim()

/** 二维码前景色（品牌深绿）；背景固定纯白，保证浅色/深色主题下都能被相机稳定识别。 */
private const val QR_FOREGROUND = 0xFF0E4D45.toInt()
private const val QR_BACKGROUND = 0xFFFFFFFF.toInt()

/**
 * 用 ZXing 生成标准 QR 码位图（带 2 模块静区、M 级纠错）。
 * @return 失败（内容为空/编码异常）返回 null，不抛出。
 */
internal fun generateQrBitmap(
    content: String,
    sizePx: Int = 720,
    foreground: Int = QR_FOREGROUND,
    background: Int = QR_BACKGROUND,
): Bitmap? {
    if (content.isBlank() || sizePx <= 0) return null
    return runCatching {
        val hints = mapOf(
            EncodeHintType.MARGIN to 2,
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
        )
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
        val width = matrix.width
        val height = matrix.height
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            val offset = y * width
            for (x in 0 until width) {
                pixels[offset + x] = if (matrix.get(x, y)) foreground else background
            }
        }
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, width, 0, 0, width, height)
        }
    }.getOrNull()
}

/** 文件名安全化：设备编号/ID 只允许字母数字和连字符下划线。 */
private fun safeQrName(raw: String): String =
    raw.replace(Regex("[^A-Za-z0-9_-]"), "_").ifEmpty { "device" }

/** 保存二维码图片到相册（复用巡检报告的保存逻辑与相册目录 InspectionReports）。 */
internal suspend fun saveDeviceQr(context: Context, device: Device): String {
    val bitmap = generateQrBitmap(qrContent(device.id), 900) ?: return "二维码生成失败，请重试"
    return try {
        val ok = saveReportImage(
            context,
            bitmap,
            "设备二维码_${safeQrName(device.code)}_${System.currentTimeMillis()}.png",
        )
        if (ok) "设备二维码已保存到相册" else "保存失败，请检查存储空间后重试"
    } catch (_: Exception) {
        "保存失败，请检查存储空间后重试"
    } finally {
        bitmap.recycle()
    }
}

/**
 * 把设备二维码图片写入 `filesDir/qr-codes/qr_<id>.png`（IO 线程调用），用于系统分享。
 * @return 写入成功返回文件；生成/写入失败返回 null。
 */
internal fun prepareDeviceQrFile(context: Context, device: Device): File? {
    return try {
        val dir = File(context.filesDir, "qr-codes").apply { mkdirs() }
        val file = File(dir, "qr_${safeQrName(device.id)}.png")
        val bitmap = generateQrBitmap(qrContent(device.id), 900) ?: return null
        try {
            FileOutputStream(file).use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
        } finally {
            bitmap.recycle()
        }
        file
    } catch (_: Exception) {
        null
    }
}

/**
 * 通过 FileProvider 以系统分享面板分享已写好的二维码图片（主线程调用）。
 * 仅分享二维码图片，文本附带设备名称/编号/位置，不写入完整档案数据。
 * @return true 表示已拉起系统分享面板；false 表示生成/写入/分享失败。
 */
internal fun shareDeviceQr(context: Context, device: Device, file: File): Boolean {
    return try {
        val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "设备二维码 · ${device.name}")
            putExtra(
                Intent.EXTRA_TEXT,
                "设备：${device.name}\n设备编号：${device.code}\n所属实验室：${device.lab}\n" +
                    "设备位置：${device.location}\n使用校园设备巡检 App 扫描二维码即可查看设备档案。",
            )
            clipData = ClipData.newUri(context.contentResolver, "设备二维码", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, "分享设备二维码"))
        true
    } catch (_: Exception) {
        false
    }
}

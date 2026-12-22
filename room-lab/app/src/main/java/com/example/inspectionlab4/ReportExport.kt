package com.example.inspectionlab4

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File

/** 巡检报告可导出的文件类型。 */
internal enum class ReportExportKind(val extension: String, val mimeType: String, val label: String) {
    PDF("pdf", "application/pdf", "PDF"),
    XLSX("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "Excel"),
}

/** App 私有报告目录（filesDir/inspection-reports，经 ShareFileProvider 的 inspection_reports 路径共享）。 */
internal const val REPORT_EXPORT_DIR = "inspection-reports"

/** 保存到「下载」时使用的子目录名。 */
private const val REPORT_DOWNLOAD_SUBDIR = "InspectionReports"

/** 报告导出的文件基础名：巡检报告_<统计范围>_<yyyyMMdd_HHmmss>。 */
internal fun reportExportBaseName(report: AnalysisReport): String {
    val stamp = formatAnalyticsTime(report.generatedAt, "yyyyMMdd_HHmmss")
    val scope = report.window.label.replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_")
    return "巡检报告_${scope}_$stamp"
}

/** 报告分享/保存时的主题文案。 */
internal fun reportExportSubject(report: AnalysisReport): String = "校园设备巡检报告 · ${report.window.label}"

/** 根据报告内容生成导出文件的字节；生成失败（例如极端情况下内存不足）返回 null。 */
internal fun buildReportExportBytes(report: AnalysisReport, kind: ReportExportKind): ByteArray? = runCatching {
    when (kind) {
        ReportExportKind.PDF -> buildReportPdfBytes(report)
        ReportExportKind.XLSX -> buildReportXlsx(report)
    }
}.getOrNull()

/** 把报告写入 App 私有目录，返回文件；失败返回 null。该文件可用于分享。 */
internal fun exportReportFile(context: Context, report: AnalysisReport, kind: ReportExportKind): File? {
    val bytes = buildReportExportBytes(report, kind) ?: return null
    return runCatching {
        val dir = File(context.filesDir, REPORT_EXPORT_DIR)
        if (!dir.exists() && !dir.mkdirs()) return null
        val file = File(dir, "${reportExportBaseName(report)}.${kind.extension}")
        file.outputStream().use { it.write(bytes) }
        file
    }.getOrNull()
}

/**
 * 把报告保存到公共「下载/InspectionReports」目录。
 * - Android 10+ 走 MediaStore.Downloads（无需存储权限）
 * - Android 9 及以下写公共 Downloads 目录，需要 WRITE_EXTERNAL_STORAGE（调用方负责申请）
 */
internal fun saveReportFileToDownloads(context: Context, report: AnalysisReport, kind: ReportExportKind): Boolean {
    val bytes = buildReportExportBytes(report, kind) ?: return false
    val displayName = "${reportExportBaseName(report)}.${kind.extension}"
    return runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                put(MediaStore.Downloads.MIME_TYPE, kind.mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + REPORT_DOWNLOAD_SUBDIR)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return false
            try {
                val stream = resolver.openOutputStream(uri) ?: return false
                stream.use { it.write(bytes) }
                val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                resolver.update(uri, done, null, null)
                true
            } catch (_: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                false
            }
        } else {
            @Suppress("DEPRECATION")
            val publicDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val dir = File(publicDir, REPORT_DOWNLOAD_SUBDIR)
            if (!dir.exists() && !dir.mkdirs()) return false
            val file = File(dir, displayName)
            file.outputStream().use { it.write(bytes) }
            MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf(kind.mimeType), null)
            true
        }
    }.getOrDefault(false)
}

/** 通过系统分享面板分享已生成的报告文件（FileProvider + 读权限授权）。 */
internal fun shareReportFile(context: Context, file: File, kind: ReportExportKind, subject: String): Boolean {
    return try {
        val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = kind.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, "校园设备巡检报告（${kind.label}）：${file.name}")
            clipData = ClipData.newUri(context.contentResolver, file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(send, "分享${kind.label}报告").apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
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

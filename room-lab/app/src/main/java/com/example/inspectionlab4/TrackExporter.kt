package com.example.inspectionlab4

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

internal const val TRACK_GPX_MIME_TYPE = "application/gpx+xml"

/** 生成适合系统文件选择器使用的 GPX 文件名。 */
internal fun buildTrackGpxFileName(track: TrackEntity): String {
    val safeName = track.name
        .trim()
        .replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "_")
        .replace(Regex("_+"), "_")
        .trim('.', ' ')
        .take(40)
        .ifBlank { "track" }
    val startedAt = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US)
        .format(Date(track.startedAt))
    return "${safeName}_$startedAt.gpx"
}

/**
 * 将 Room 中保存的 WGS-84 轨迹点导出为标准 GPX 1.1。
 * GPX 使用 WGS-84，因此不需要转换为高德底图使用的 GCJ-02。
 */
internal fun buildTrackGpx(
    track: TrackEntity,
    points: List<TrackPointEntity>,
): String {
    val utcTime = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }
    return buildString {
        appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        appendLine("""<gpx version="1.1" creator="CampusInspectionRoomLab" xmlns="http://www.topografix.com/GPX/1/1">""")
        appendLine("  <metadata>")
        appendLine("    <name>${escapeXml(track.name)}</name>")
        appendLine("    <time>${utcTime.format(Date(track.startedAt))}</time>")
        appendLine("  </metadata>")
        appendLine("  <trk>")
        appendLine("    <name>${escapeXml(track.name)}</name>")
        appendLine("    <trkseg>")
        points.forEach { point ->
            append("      <trkpt lat=\"")
            append(String.format(Locale.US, "%.8f", point.latitude))
            append("\" lon=\"")
            append(String.format(Locale.US, "%.8f", point.longitude))
            appendLine("\">")
            appendLine("        <time>${utcTime.format(Date(point.timeMillis))}</time>")
            appendLine("      </trkpt>")
        }
        appendLine("    </trkseg>")
        appendLine("  </trk>")
        appendLine("</gpx>")
    }
}

private fun escapeXml(value: String): String = buildString(value.length) {
    value.forEach { char ->
        when (char) {
            '&' -> append("&amp;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '"' -> append("&quot;")
            '\'' -> append("&apos;")
            else -> append(char)
        }
    }
}

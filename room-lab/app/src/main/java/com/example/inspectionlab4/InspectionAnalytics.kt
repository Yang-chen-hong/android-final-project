package com.example.inspectionlab4

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 本地数据分析引擎（纯 Kotlin，无 Android / Room 依赖，可做 JVM 单元测试）。
 *
 * 设计原则：
 * - 所有统计数字都由本文件基于真实 `InspectionRecord` 与 `Device` 数据计算，不读外部数据、不写死演示数字；
 * - 异常判定统一复用 [isIssue]（与历史记录页「异常」筛选完全一致：优先 isAbnormal，旧记录为 NULL 时按备注推断）；
 * - 设备归属优先按 deviceId 关联设备档案，旧记录没有 deviceId 时沿用
 *   [InspectionRecordDao.observeByDevice] 的兼容规则（设备名称一致 + 位置以该设备实验室前缀开头）；
 * - 异常率 = 异常巡检记录数 ÷ 总巡检记录数 × 100%，分母为 0 时返回 null（界面显示「暂无数据」）。
 */

internal const val UNKNOWN_LAB = "未知实验室"

/** 统计时间范围（闭区间）。 */
internal data class TimeWindow(
    val key: String,
    val label: String,
    val startMillis: Long,
    val endMillis: Long,
) {
    val isAllTime: Boolean get() = startMillis <= 0L

    /** 例：「2026年11月19日 至 2026年12月18日」；全部时间显示「全部历史记录」。 */
    val rangeLabel: String
        get() = if (isAllTime) {
            "全部历史记录"
        } else {
            "${formatAnalyticsDate(startMillis)} 至 ${formatAnalyticsDate(endMillis)}"
        }
}

/** 日期选项（供自定义时间范围的滚轮选择）。 */
internal data class DateOption(
    val label: String,
    val dayStart: Long,
    val isoDate: String,
)

internal fun startOfDay(millis: Long): Long {
    val cal = Calendar.getInstance()
    cal.timeInMillis = millis
    cal.set(Calendar.HOUR_OF_DAY, 0)
    cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    return cal.timeInMillis
}

internal fun endOfDay(millis: Long): Long {
    val cal = Calendar.getInstance()
    cal.timeInMillis = millis
    cal.set(Calendar.HOUR_OF_DAY, 23)
    cal.set(Calendar.MINUTE, 59)
    cal.set(Calendar.SECOND, 59)
    cal.set(Calendar.MILLISECOND, 999)
    return cal.timeInMillis
}

internal fun addDays(millis: Long, days: Int): Long {
    val cal = Calendar.getInstance()
    cal.timeInMillis = millis
    cal.add(Calendar.DAY_OF_YEAR, days)
    return cal.timeInMillis
}

/** 某年某月某日 00:00:00.000；非法日期返回 null。月份从 1 开始。 */
internal fun dayStartOf(year: Int, month: Int, day: Int): Long? {
    if (month !in 1..12 || day !in 1..31 || year !in 1970..9999) return null
    return try {
        val cal = Calendar.getInstance()
        cal.isLenient = false
        cal.clear()
        cal.set(year, month - 1, day, 0, 0, 0)
        cal.timeInMillis
    } catch (e: Exception) {
        null
    }
}

internal object TimeWindows {
    fun allTime(now: Long = System.currentTimeMillis()): TimeWindow =
        TimeWindow("all", "全部时间", 0L, endOfDay(now))

    fun lastDays(days: Int, now: Long = System.currentTimeMillis()): TimeWindow {
        val count = days.coerceIn(1, 3650)
        val start = addDays(startOfDay(now), -(count - 1))
        return TimeWindow("last${count}d", "最近${count}天", start, endOfDay(now))
    }

    /** 本周：周一 00:00（含）至今天 23:59:59.999。 */
    fun thisWeek(now: Long = System.currentTimeMillis()): TimeWindow {
        val cal = Calendar.getInstance()
        cal.timeInMillis = startOfDay(now)
        cal.firstDayOfWeek = Calendar.MONDAY
        cal.set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
        return TimeWindow("week", "本周", cal.timeInMillis, endOfDay(now))
    }

    /** 上周：上周一 00:00 至上周日 23:59:59.999。 */
    fun lastWeek(now: Long = System.currentTimeMillis()): TimeWindow {
        val monday = thisWeek(now).startMillis
        val start = addDays(monday, -7)
        val end = monday - 1L
        return TimeWindow("lastWeek", "上周", start, end)
    }

    /** 本月：本月 1 日 00:00 至今天 23:59:59.999。 */
    fun thisMonth(now: Long = System.currentTimeMillis()): TimeWindow {
        val cal = Calendar.getInstance()
        cal.timeInMillis = startOfDay(now)
        cal.set(Calendar.DAY_OF_MONTH, 1)
        return TimeWindow("month", "本月", cal.timeInMillis, endOfDay(now))
    }

    /** 上个月：上月 1 日 00:00 至上月最后一天 23:59:59.999。 */
    fun lastMonth(now: Long = System.currentTimeMillis()): TimeWindow {
        val cal = Calendar.getInstance()
        cal.timeInMillis = startOfDay(now)
        cal.set(Calendar.DAY_OF_MONTH, 1)
        cal.add(Calendar.MONTH, -1)
        val start = cal.timeInMillis
        cal.add(Calendar.MONTH, 1)
        val end = cal.timeInMillis - 1L
        return TimeWindow("lastMonth", "上个月", start, end)
    }

    /** 今年：今年 1 月 1 日 00:00 至今天 23:59:59.999。 */
    fun thisYear(now: Long = System.currentTimeMillis()): TimeWindow {
        val cal = Calendar.getInstance()
        cal.timeInMillis = startOfDay(now)
        cal.set(Calendar.DAY_OF_MONTH, 1)
        cal.set(Calendar.MONTH, Calendar.JANUARY)
        return TimeWindow("year", "今年", cal.timeInMillis, endOfDay(now))
    }

    /** 自定义范围：按自然日对齐（开始日 00:00 至结束日 23:59:59.999）。 */
    fun custom(startDayMillis: Long, endDayMillis: Long): TimeWindow {
        val start = startOfDay(minOf(startDayMillis, endDayMillis))
        val end = endOfDay(maxOf(startDayMillis, endDayMillis))
        return TimeWindow("custom", "自定义时间范围", start, end)
    }
}

/** 生成最近 [days] 天（含今天）的日期选项，按时间正序（旧 → 新）。 */
internal fun recentDateOptions(now: Long = System.currentTimeMillis(), days: Int = 366): List<DateOption> {
    val today = startOfDay(now)
    val count = days.coerceIn(1, 3660)
    return (count - 1 downTo 0).map { offset ->
        val day = addDays(today, -offset)
        DateOption(
            label = formatAnalyticsDate(day),
            dayStart = day,
            isoDate = formatAnalyticsIsoDate(day),
        )
    }
}

internal data class OverallStats(
    val total: Int,
    val normal: Int,
    val abnormal: Int,
    /** 0..1；总数为 0 时为 null。 */
    val abnormalRate: Double?,
    val deviceCount: Int,
)

internal data class LabStats(
    /** 位置前缀，如 A203（用于与设备档案 location 前缀对齐）。 */
    val prefix: String,
    /** 展示名，如「A203 多媒体教室」。 */
    val lab: String,
    val total: Int,
    val normal: Int,
    val abnormal: Int,
    val abnormalRate: Double?,
)

internal data class DeviceInspectionStats(
    /** 能通过 deviceId 关联到设备档案时的设备 ID；纯旧记录匹配或未建档设备为 null。 */
    val deviceId: String?,
    val name: String,
    /** 设备编号；未建档设备为「未建档」。 */
    val code: String,
    val lab: String,
    val total: Int,
    val abnormal: Int,
    val lastRecordedAt: Long,
) {
    val normal: Int get() = total - abnormal
    val abnormalRate: Double? get() = if (total <= 0) null else abnormal.toDouble() / total
}

internal data class InspectionStats(
    val window: TimeWindow,
    val generatedAt: Long,
    val overall: OverallStats,
    /** 各实验室统计：按异常率降序、异常次数降序、巡检次数降序、实验室名升序。 */
    val labsByAbnormalRate: List<LabStats>,
    /** 各实验室统计：按巡检次数降序、异常次数降序、实验室名升序。 */
    val labsByCount: List<LabStats>,
    /** 统计周期内涉及的全部设备：按异常次数降序、巡检次数降序、最近巡检时间降序、名称升序。 */
    val devices: List<DeviceInspectionStats>,
    /** 异常次数 > 0 的设备（顺序同 [devices]）。 */
    val highFrequencyDevices: List<DeviceInspectionStats>,
    /** 统计周期内的异常记录（按时间倒序）。 */
    val abnormalRecords: List<InspectionRecord>,
    /** 统计周期内的全部记录（按时间倒序）。 */
    val records: List<InspectionRecord>,
) {
    val isEmpty: Boolean get() = overall.total == 0
}

/**
 * 基于真实巡检记录与设备档案计算统计结果（只读，不修改任何入参）。
 *
 * @param records Room `inspection_records` 表全部记录（任意顺序）
 * @param devices Room `devices` 表全部设备档案
 * @param window 统计时间范围（闭区间，按 recordedAt 过滤）
 */
internal fun computeInspectionStats(
    records: List<InspectionRecord>,
    devices: List<Device>,
    window: TimeWindow,
    now: Long = System.currentTimeMillis(),
): InspectionStats {
    val inWindow = records.filter { it.recordedAt in window.startMillis..window.endMillis }
    val deviceById = devices.associateBy { it.id }

    // 位置前缀 -> 设备档案里的实验室展示名（按设备编号稳定取第一条）
    val labDisplayByPrefix = LinkedHashMap<String, String>()
    devices.sortedBy { it.code }.forEach { device ->
        val prefix = device.legacyLocationPrefix()
        if (prefix.isNotEmpty() && prefix !in labDisplayByPrefix) {
            labDisplayByPrefix[prefix] = device.lab.trim().ifEmpty { "$prefix 实验室" }
        }
    }

    // 与 InspectionRecordDao.observeByDevice 相同的兼容规则：
    // 有 deviceId 时只按 deviceId 关联；deviceId 为空时按「设备名称一致 + 位置以设备实验室前缀开头」匹配。
    fun matchDevice(record: InspectionRecord): Device? {
        val id = record.deviceId
        if (id != null) return deviceById[id]
        return devices.firstOrNull { device ->
            val prefix = device.legacyLocationPrefix()
            prefix.isNotEmpty() && device.name == record.deviceName && record.location.startsWith(prefix)
        }
    }

    fun labOf(record: InspectionRecord, device: Device?): String {
        if (device != null) {
            val lab = device.lab.trim()
            if (lab.isNotEmpty()) return lab
        }
        val prefix = record.location.trim().substringBefore(' ').trim()
        if (prefix.isEmpty()) return UNKNOWN_LAB
        return labDisplayByPrefix[prefix] ?: "$prefix 实验室"
    }

    val matchedByRecord: Map<InspectionRecord, Device?> = inWindow.associateWith { matchDevice(it) }

    val overallAbnormal = inWindow.count { it.isIssue() }
    val overallTotal = inWindow.size
    val deviceKeys = HashSet<String>()
    inWindow.forEach { record ->
        val device = matchedByRecord[record]
        val lab = labOf(record, device)
        val key = if (device != null) "id:${device.id}" else "legacy:${record.deviceName.trim()}@$lab"
        deviceKeys.add(key)
    }
    val overall = OverallStats(
        total = overallTotal,
        normal = overallTotal - overallAbnormal,
        abnormal = overallAbnormal,
        abnormalRate = if (overallTotal == 0) null else overallAbnormal.toDouble() / overallTotal,
        deviceCount = deviceKeys.size,
    )

    // ---- 实验室统计 ----
    val labGroups = LinkedHashMap<String, MutableList<InspectionRecord>>()
    for (record in inWindow) {
        val lab = labOf(record, matchedByRecord[record])
        labGroups.getOrPut(lab) { ArrayList() }.add(record)
    }
    val prefixByLab = HashMap<String, String>()
    for (record in inWindow) {
        val device = matchedByRecord[record]
        val lab = labOf(record, device)
        val prefix = if (device != null) device.legacyLocationPrefix() else record.location.trim().substringBefore(' ').trim()
        if (prefix.isNotEmpty() && lab !in prefixByLab) prefixByLab[lab] = prefix
    }
    val labs = labGroups.map { (lab, list) ->
        val abnormal = list.count { it.isIssue() }
        val total = list.size
        LabStats(
            prefix = prefixByLab[lab].orEmpty(),
            lab = lab,
            total = total,
            normal = total - abnormal,
            abnormal = abnormal,
            abnormalRate = if (total == 0) null else abnormal.toDouble() / total,
        )
    }
    val labsByRate = labs.sortedWith(
        compareByDescending<LabStats> { it.abnormalRate ?: -1.0 }
            .thenByDescending { it.abnormal }
            .thenByDescending { it.total }
            .thenBy { it.lab },
    )
    val labsByCount = labs.sortedWith(
        compareByDescending<LabStats> { it.total }
            .thenByDescending { it.abnormal }
            .thenBy { it.lab },
    )

    // ---- 设备统计 ----
    data class DeviceAgg(
        val key: String,
        val device: Device?,
        val fallbackName: String,
        val fallbackLab: String,
        var total: Int = 0,
        var abnormal: Int = 0,
        var lastRecordedAt: Long = Long.MIN_VALUE,
    )

    val deviceGroups = LinkedHashMap<String, DeviceAgg>()
    for (record in inWindow) {
        val device = matchedByRecord[record]
        val lab = labOf(record, device)
        val key = if (device != null) "id:${device.id}" else "legacy:${record.deviceName.trim()}@$lab"
        val agg = deviceGroups.getOrPut(key) {
            DeviceAgg(
                key = key,
                device = device,
                fallbackName = record.deviceName.trim().ifEmpty { "未命名设备" },
                fallbackLab = lab,
            )
        }
        agg.total += 1
        if (record.isIssue()) agg.abnormal += 1
        if (record.recordedAt > agg.lastRecordedAt) agg.lastRecordedAt = record.recordedAt
    }
    val deviceStats = deviceGroups.values.map { agg ->
        val device = agg.device
        DeviceInspectionStats(
            deviceId = device?.id,
            name = device?.name ?: agg.fallbackName,
            code = device?.code ?: "未建档",
            lab = device?.lab?.trim()?.takeIf { it.isNotEmpty() } ?: agg.fallbackLab,
            total = agg.total,
            abnormal = agg.abnormal,
            lastRecordedAt = agg.lastRecordedAt,
        )
    }.sortedWith(
        compareByDescending<DeviceInspectionStats> { it.abnormal }
            .thenByDescending { it.total }
            .thenByDescending { it.lastRecordedAt }
            .thenBy { it.name },
    )
    val highFrequency = deviceStats.filter { it.abnormal > 0 }

    val sortedRecords = inWindow.sortedWith(
        compareByDescending<InspectionRecord> { it.recordedAt }.thenByDescending { it.id },
    )
    val abnormalRecords = sortedRecords.filter { it.isIssue() }

    return InspectionStats(
        window = window,
        generatedAt = now,
        overall = overall,
        labsByAbnormalRate = labsByRate,
        labsByCount = labsByCount,
        devices = deviceStats,
        highFrequencyDevices = highFrequency,
        abnormalRecords = abnormalRecords,
        records = sortedRecords,
    )
}

/** 在统计结果中查找指定实验室：先按前缀精确匹配，再按展示名包含匹配。 */
internal fun findLabInStats(stats: InspectionStats, query: String): LabStats? {
    val q = query.trim()
    if (q.isEmpty()) return null
    return stats.labsByAbnormalRate.firstOrNull { it.prefix.equals(q, ignoreCase = true) }
        ?: stats.labsByAbnormalRate.firstOrNull { it.lab.equals(q, ignoreCase = true) }
        ?: stats.labsByAbnormalRate.firstOrNull { it.lab.contains(q, ignoreCase = true) }
}

/**
 * 当统计周期内该实验室没有记录时，用设备档案补出实验室展示名。
 * @return Pair(前缀, 展示名)；设备档案里也找不到时返回 null。
 */
internal fun findLabLabelInDevices(devices: List<Device>, query: String): Pair<String, String>? {
    val q = query.trim()
    if (q.isEmpty()) return null
    val sorted = devices.sortedBy { it.code }
    val matched = sorted.firstOrNull { it.legacyLocationPrefix().equals(q, ignoreCase = true) }
        ?: sorted.firstOrNull { it.lab.trim().equals(q, ignoreCase = true) }
        ?: sorted.firstOrNull { it.lab.contains(q, ignoreCase = true) }
        ?: return null
    return matched.legacyLocationPrefix() to matched.lab.trim().ifEmpty { "${matched.legacyLocationPrefix()} 实验室" }
}

/** 查找设备：编号精确匹配优先，其次名称精确匹配，最后名称包含（返回全部命中，供提示选择）。 */
internal fun findDevicesByQuery(devices: List<Device>, query: String): List<Device> {
    val q = query.trim()
    if (q.isEmpty()) return emptyList()
    val byCode = devices.filter { it.code.equals(q, ignoreCase = true) }
    if (byCode.isNotEmpty()) return byCode.sortedBy { it.code }
    val byNameExact = devices.filter { it.name.equals(q, ignoreCase = true) }
    if (byNameExact.isNotEmpty()) return byNameExact.sortedBy { it.code }
    return devices.filter { it.name.contains(q, ignoreCase = true) }.sortedBy { it.code }
}

/** 设备档案中处于非正常状态的设备（故障待修 / 维修保养中），用于报告建议中的「档案提醒」。 */
internal fun abnormalArchiveDevices(devices: List<Device>): List<Device> =
    devices.filter { it.status == DeviceStatus.FAULT || it.status == DeviceStatus.MAINTENANCE }
        .sortedBy { it.code }

/** 设备档案状态提醒（明确属于设备档案，不是巡检统计口径）。 */
internal fun deviceArchiveReminderText(devices: List<Device>): String {
    val list = abnormalArchiveDevices(devices)
    if (list.isEmpty()) return "设备档案中当前没有「故障待修」或「维修保养中」的设备。"
    val items = list.joinToString("；") { device ->
        "${deviceStatusLabel(device.status)}：${device.name}（${device.code}，${device.lab}）"
    }
    return "设备档案中当前有 ${list.size} 台非正常状态设备 —— $items。"
}

// ---------------- 格式化工具 ----------------

internal fun formatAnalyticsTime(millis: Long, pattern: String): String =
    SimpleDateFormat(pattern, Locale.getDefault()).format(Date(millis))

internal fun formatAnalyticsDate(millis: Long): String =
    formatAnalyticsTime(millis, "yyyy年M月d日")

internal fun formatAnalyticsMinute(millis: Long): String =
    formatAnalyticsTime(millis, "yyyy年M月d日 HH:mm")

internal fun formatAnalyticsDateTime(millis: Long): String =
    formatAnalyticsTime(millis, "yyyy-MM-dd HH:mm")

internal fun formatAnalyticsIsoDate(millis: Long): String =
    formatAnalyticsTime(millis, "yyyy-MM-dd")

/** 比例（0..1）格式化为百分比文本；null 表示分母为 0 → 「暂无数据」。 */
internal fun formatPercent(rate: Double?): String =
    if (rate == null) "暂无数据" else String.format(Locale.US, "%.1f%%", rate * 100.0)

/** 由异常数与总数计算百分比文本（总数 0 → 「暂无数据」）。 */
internal fun formatRateRatio(abnormal: Int, total: Int): String =
    if (total <= 0) "暂无数据" else String.format(Locale.US, "%.1f%%", abnormal * 100.0 / total)

/** 把备注压成一行摘要（最多 [maxLength] 字），用于统计卡片与报告中的异常记录摘录。 */
internal fun summarizeNote(note: String, maxLength: Int = 40): String {
    val oneLine = note.replace(Regex("\\s+"), " ").trim()
    if (oneLine.isEmpty()) return "无备注"
    return if (oneLine.length <= maxLength) oneLine else oneLine.take(maxLength) + "…"
}

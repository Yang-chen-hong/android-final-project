package com.example.inspectionlab4

/**
 * 受控的自然语言问题识别（规则式 NLU，纯 Kotlin，可做 JVM 单元测试）。
 *
 * 只把用户问题映射到有限的「查询意图 + 时间范围 (+ 实验室 / 设备)」，永远不拼接 SQL，
 * 也永远不会把用户输入直接交给大模型去查数据：真实统计由 [computeInspectionStats] 完成。
 */

internal sealed interface AssistantIntent {
    data class LabAbnormalRateRank(val window: TimeWindow) : AssistantIntent
    data class AbnormalCount(val window: TimeWindow) : AssistantIntent
    data class HighFrequencyDevices(val window: TimeWindow) : AssistantIntent
    data class LabInspectionCountRank(val window: TimeWindow) : AssistantIntent
    data class LabStats(val window: TimeWindow, val labQuery: String) : AssistantIntent
    data class DeviceHistory(val window: TimeWindow, val deviceQuery: String) : AssistantIntent
    data class Summary(val window: TimeWindow) : AssistantIntent
    data class GenerateReport(val window: TimeWindow) : AssistantIntent
    data object Unknown : AssistantIntent
}

internal val AssistantIntent.label: String
    get() = when (this) {
        is AssistantIntent.LabAbnormalRateRank -> "实验室异常率排名"
        is AssistantIntent.AbnormalCount -> "时间段异常次数"
        is AssistantIntent.HighFrequencyDevices -> "高频异常设备"
        is AssistantIntent.LabInspectionCountRank -> "实验室巡检次数排名"
        is AssistantIntent.LabStats -> "指定实验室统计"
        is AssistantIntent.DeviceHistory -> "指定设备历史巡检"
        is AssistantIntent.Summary -> "时间范围巡检总结"
        is AssistantIntent.GenerateReport -> "生成巡检报告"
        AssistantIntent.Unknown -> "未识别问题"
    }

/** 取意图携带的时间范围；未知意图回退到全部时间（仅用于安全地构造统计对象，不会展示给用户）。 */
internal fun AssistantIntent.windowOrAll(now: Long): TimeWindow = when (this) {
    is AssistantIntent.LabAbnormalRateRank -> window
    is AssistantIntent.AbnormalCount -> window
    is AssistantIntent.HighFrequencyDevices -> window
    is AssistantIntent.LabInspectionCountRank -> window
    is AssistantIntent.LabStats -> window
    is AssistantIntent.DeviceHistory -> window
    is AssistantIntent.Summary -> window
    is AssistantIntent.GenerateReport -> window
    AssistantIntent.Unknown -> TimeWindows.allTime(now)
}

internal object AssistantQuickQuestions {
    /** 快捷问题入口（首页欢迎区与输入框上方横向快捷条共用）。 */
    val all: List<String> = listOf(
        "最近一个月哪个实验室异常率最高？",
        "最近一周有多少异常记录？",
        "哪些设备异常次数最多？",
        "哪个实验室巡检次数最多？",
        "帮我生成本周巡检报告。",
    )

    /** 能力说明（未识别问题时的引导文案）。 */
    val capabilityHint: String =
        "我可以基于本机真实的巡检记录回答这些问题：某个时间范围内哪个实验室异常率最高、有多少条异常记录、" +
            "哪些设备异常次数最多、哪个实验室巡检次数最多、指定实验室的巡检情况、指定设备的历史巡检，以及生成巡检报告（本周 / 最近7天 / 最近30天 / 本月 / 自定义时间范围）。"
}

internal object ReportPresets {
    /** 快速生成报告的预设（标签 + 发送给助手的问题）。 */
    val items: List<Pair<String, String>> = listOf(
        "本周" to "帮我生成本周巡检报告。",
        "最近7天" to "帮我生成最近7天巡检报告。",
        "最近30天" to "帮我生成最近30天巡检报告。",
        "本月" to "帮我生成本月巡检报告。",
    )
}

private const val CN_NUMERALS = "0-9一二两三四五六七八九十"
private val CUSTOM_RANGE_REGEX = Regex(
    """(\d{4})\s*[-/年]\s*(\d{1,2})\s*[-/月]\s*(\d{1,2})\s*日?\s*(?:至|到|~|—|–)\s*(\d{4})\s*[-/年]\s*(\d{1,2})\s*[-/月]\s*(\d{1,2})\s*日?"""
)
private val DAYS_AGO_REGEX = Regex("""(?:最近|近|过去|这)\s*([$CN_NUMERALS]+)\s*天""")
private val WEEKS_AGO_REGEX = Regex("""(?:最近|近|过去|这)?\s*([$CN_NUMERALS]+)\s*个?(?:周|星期)(?:内|以来)?""")
private val MONTHS_AGO_REGEX = Regex("""(?:最近|近|过去|这)?\s*(?<![年\d])([$CN_NUMERALS]+)\s*个?月(?:内|以来)?""")
private val ROOM_CODE_REGEX = Regex("""(?<![A-Za-z0-9-])([A-Za-z]\d{2,4})(?![A-Za-z0-9-])""")
private val DEVICE_CODE_REGEX = Regex("""(?<![A-Za-z0-9-])([A-Za-z]{2,}-[A-Za-z0-9]+(?:-[A-Za-z0-9]+)*)(?![A-Za-z0-9-])""")
private val LAB_PHRASE_REGEX = Regex("""([\u4e00-\u9fa5]{1,6}(?:实验室|实训室|机房|教室))""")
private val GENERIC_HISTORY_DEVICE_REGEX = Regex(
    """(?:帮我|请)?(?:查一下|查询|查看|看看|查查)?\s*(?:设备)?\s*([\u4e00-\u9fa5A-Za-z0-9_-]{1,24}?)\s*(?:的)?\s*(?:历史巡检|巡检历史|巡检记录|历史记录)"""
)
private val GENERIC_SITUATION_DEVICE_REGEX = Regex(
    """(?:帮我|请)?(?:查一下|查询|查看|看看|查查)?\s*(?:设备)?\s*([\u4e00-\u9fa5A-Za-z0-9_-]{1,24}?)\s*(?:的)?\s*(?:最近|近期|历史)?\s*巡检情况"""
)

/** 解析一个问题：识别意图、时间范围、实验室/设备线索。永远返回一个 [AssistantIntent]（识别不了为 Unknown）。 */
internal fun parseAssistantQuestion(
    question: String,
    devices: List<Device>,
    now: Long = System.currentTimeMillis(),
): AssistantIntent {
    val raw = question.trim()
    if (raw.isEmpty()) return AssistantIntent.Unknown

    val customWindow = parseCustomWindow(raw)
    val window = customWindow ?: parseRelativeWindow(raw, now)
    val defaultLast30 = TimeWindows.lastDays(30, now)
    val defaultLast7 = TimeWindows.lastDays(7, now)

    // 报告：任何包含「报告」的问题都走报告生成（生成报告是最完整的回答）。
    if (raw.contains("报告")) {
        return AssistantIntent.GenerateReport(window ?: TimeWindows.thisWeek(now))
    }

    val hasLabWord = containsAny(raw, "实验室", "实训室", "机房", "教室")
    val labHint = extractLabHint(raw, devices)
    val hasLabContext = hasLabWord || labHint != null
    val explicitDevice = extractExplicitDeviceHint(raw, devices)
    val asksWhichDevice = containsAny(raw, "哪些设备", "哪个设备", "哪台设备", "哪几个设备")

    // 1) 实验室排名
    if (hasLabWord && containsAny(raw, "哪个", "排名", "最高", "最多", "排序", "排行") && !asksWhichDevice) {
        val asksCount = containsAny(raw, "巡检次数", "次数最多", "巡检最多", "巡检频次", "巡检数量", "巡检最多")
        val asksAbnormal = containsAny(raw, "异常", "异常率")
        when {
            asksAbnormal && !asksCount -> return AssistantIntent.LabAbnormalRateRank(window ?: defaultLast30)
            asksCount -> return AssistantIntent.LabInspectionCountRank(window ?: defaultLast30)
            asksAbnormal -> return AssistantIntent.LabAbnormalRateRank(window ?: defaultLast30)
        }
    }

    // 2) 高频异常设备
    if (raw.contains("异常") && containsAny(raw, "设备", "机台") &&
        containsAny(raw, "哪些", "哪个", "最多", "排名", "高频", "排行", "前几", "top", "TOP", "次数最高")
    ) {
        return AssistantIntent.HighFrequencyDevices(window ?: defaultLast30)
    }

    // 3) 指定实验室 / 指定设备
    val historyKeyword = containsAny(raw, "历史巡检", "巡检历史", "历史记录", "巡检记录", "巡检情况", "巡检历史记录")
    if (hasLabContext && labHint != null && explicitDevice == null && !asksWhichDevice) {
        return AssistantIntent.LabStats(window ?: defaultLast30, labHint)
    }
    if (explicitDevice != null && (historyKeyword || containsAny(raw, "怎么样", "如何", "情况", "历史", "巡检"))) {
        return AssistantIntent.DeviceHistory(window ?: TimeWindows.allTime(now), explicitDevice)
    }
    if (historyKeyword && explicitDevice == null) {
        val generic = extractGenericDeviceHint(raw)
        if (generic != null) {
            return AssistantIntent.DeviceHistory(window ?: TimeWindows.allTime(now), generic)
        }
    }

    // 4) 异常次数 / 异常记录数量（指定实验室/设备已在上面分流）
    if (raw.contains("异常") && containsAny(raw, "多少", "几次", "数量", "次数", "几条", "几起", "发生", "总计", "合计", "共", "记录")) {
        return AssistantIntent.AbnormalCount(window ?: defaultLast7)
    }

    // 5) 时间范围巡检总结
    if (containsAny(raw, "总结", "概况", "总体", "整体", "统计", "巡检情况", "巡检记录", "巡检概述", "巡检怎么样", "巡检如何", "最近怎么样") ||
        (window != null && raw.contains("巡检"))
    ) {
        return AssistantIntent.Summary(window ?: defaultLast30)
    }

    // 6) 兜底：问题里只提到了实验室或设备
    if (hasLabContext && labHint != null && explicitDevice == null) {
        return AssistantIntent.LabStats(window ?: defaultLast30, labHint)
    }
    if (explicitDevice != null) {
        return AssistantIntent.DeviceHistory(window ?: TimeWindows.allTime(now), explicitDevice)
    }

    return AssistantIntent.Unknown
}

// ---------------- 时间范围 ----------------

private fun parseCustomWindow(raw: String): TimeWindow? {
    val match = CUSTOM_RANGE_REGEX.find(raw) ?: return null
    val values = match.destructured
    val start = dayStartOf(values.component1().toInt(), values.component2().toInt(), values.component3().toInt()) ?: return null
    val end = dayStartOf(values.component4().toInt(), values.component5().toInt(), values.component6().toInt()) ?: return null
    return TimeWindows.custom(start, end)
}

internal fun parseRelativeWindow(raw: String, now: Long = System.currentTimeMillis()): TimeWindow? {
    if (containsAny(raw, "上周", "上星期")) return TimeWindows.lastWeek(now)
    if (containsAny(raw, "上个月", "上月")) return TimeWindows.lastMonth(now)
    if (containsAny(raw, "本周", "这周", "本星期", "这星期")) return TimeWindows.thisWeek(now)
    if (containsAny(raw, "本月", "这个月", "当月")) return TimeWindows.thisMonth(now)
    if (containsAny(raw, "今年", "本年度", "今年以来")) return TimeWindows.thisYear(now)

    DAYS_AGO_REGEX.find(raw)?.let { match ->
        parseSmallNumber(match.groupValues[1])?.let { days ->
            if (days in 1..3650) return TimeWindows.lastDays(days, now)
        }
    }
    WEEKS_AGO_REGEX.find(raw)?.let { match ->
        parseSmallNumber(match.groupValues[1])?.let { weeks ->
            if (weeks in 1..520) return TimeWindows.lastDays(weeks * 7, now)
        }
    }
    MONTHS_AGO_REGEX.find(raw)?.let { match ->
        parseSmallNumber(match.groupValues[1])?.let { months ->
            if (months in 1..120) return TimeWindows.lastDays(months * 30, now)
        }
    }
    if (containsAny(raw, "最近半年", "近半年", "过去半年")) return TimeWindows.lastDays(180, now)
    if (containsAny(raw, "最近一年", "近一年", "过去一年")) return TimeWindows.lastDays(365, now)
    if (containsAny(raw, "今天", "今日", "当天")) return TimeWindows.lastDays(1, now)
    return null
}

private fun parseSmallNumber(text: String): Int? {
    text.toIntOrNull()?.let { return it }
    val digits = mapOf(
        '一' to 1, '二' to 2, '两' to 2, '三' to 3, '四' to 4,
        '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9,
    )
    return when {
        text == "十" -> 10
        text.length == 2 && text[0] == '十' -> digits[text[1]]?.let { 10 + it }
        text.length == 2 && text[1] == '十' -> digits[text[0]]?.let { it * 10 }
        text.length == 3 && text[1] == '十' -> {
            val tens = digits[text[0]]
            val ones = digits[text[2]]
            if (tens != null && ones != null) tens * 10 + ones else null
        }
        text.length == 1 -> digits[text[0]]
        else -> null
    }
}

// ---------------- 实验室 / 设备线索 ----------------

private fun extractLabHint(raw: String, devices: List<Device>): String? {
    ROOM_CODE_REGEX.find(raw)?.let { return it.groupValues[1].uppercase() }
    val sorted = devices.sortedByDescending { it.lab.length }
    for (device in sorted) {
        val lab = device.lab.trim()
        if (lab.length >= 2 && raw.contains(lab, ignoreCase = true)) return lab
        val tail = lab.substringAfter(' ', "")
        if (tail.length >= 2 && raw.contains(tail, ignoreCase = true)) return tail
    }
    val phrase = LAB_PHRASE_REGEX.find(raw)?.groupValues?.get(1) ?: return null
    val cleaned = phrase.removePrefix("哪个").removePrefix("哪些").removePrefix("这个").removePrefix("那个")
        .removePrefix("该").removePrefix("每个").removePrefix("所有").removePrefix("各")
    if (cleaned.length < 2 || cleaned == "实验室" || cleaned == "实训室" || cleaned == "机房" || cleaned == "教室") return null
    return cleaned
}

/** 明确的设备线索：设备编号（如 EQ-A203-01）或已知设备名称（取最长匹配）。 */
private fun extractExplicitDeviceHint(raw: String, devices: List<Device>): String? {
    DEVICE_CODE_REGEX.find(raw)?.let { return it.groupValues[1] }
    return devices.sortedByDescending { it.name.length }
        .firstOrNull { it.name.isNotBlank() && raw.contains(it.name, ignoreCase = true) }?.name
}

private fun extractGenericDeviceHint(raw: String): String? {
    val candidates = listOfNotNull(
        GENERIC_HISTORY_DEVICE_REGEX.find(raw)?.groupValues?.get(1),
        GENERIC_SITUATION_DEVICE_REGEX.find(raw)?.groupValues?.get(1),
    )
    for (candidate in candidates) {
        normalizeDeviceHint(candidate)?.let { return it }
    }
    return null
}

private val DEVICE_HINT_STRIP_PREFIXES = listOf(
    "帮我查一下", "帮我查询", "帮我查看", "帮我看看", "帮我查", "帮我", "请帮我",
    "查一下", "查询", "查看", "看看", "查查", "请问", "请", "关于", "一下", "查",
)
private val DEVICE_HINT_FORBIDDEN = listOf(
    "最近", "近期", "过去", "总结", "统计", "情况", "巡检", "记录", "异常", "报告",
    "多少", "哪个", "哪些", "本周", "本月", "上周", "上个月", "今年",
    "一共", "总体", "整体", "分析", "怎么", "如何", "历史", "数据", "期间", "这段",
    "一下", "帮我", "请问", "所有", "全部", "每台", "各", "哪台", "这周", "这个月", "天", "周", "月", "年",
    // 注意：不能把「设备」「实验」整体列为禁用词，否则「东侧实验台…设备」「实验台电源」等真实设备名会被过滤；
    // 改为在 normalizeDeviceHint 里只拒绝「设备」「实验室」这类泛称。
)

private fun normalizeDeviceHint(candidate: String): String? {
    var text = candidate.trim().trim('的', '，', ',', '。', '.', ' ', '？', '?')
    var changed = true
    while (changed) {
        changed = false
        for (prefix in DEVICE_HINT_STRIP_PREFIXES) {
            if (text.startsWith(prefix)) {
                text = text.removePrefix(prefix).trim().trim('的', ' ')
                changed = true
            }
        }
    }
    text = text.trim('的', ' ')
    if (text.length !in 2..24) return null
    if (text.any { it.isWhitespace() }) return null
    if (text in setOf("设备", "实验室", "实训室", "机房", "教室", "巡检", "记录")) return null
    if (text.contains("实验室") || text.contains("巡检") || text.contains("记录")) return null
    if (DEVICE_HINT_FORBIDDEN.any { text.contains(it) }) return null
    return text
}

private fun containsAny(text: String, vararg keys: String): Boolean = keys.any { text.contains(it) }

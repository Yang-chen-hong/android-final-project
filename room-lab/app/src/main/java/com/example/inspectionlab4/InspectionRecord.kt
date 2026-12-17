package com.example.inspectionlab4

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "inspection_records")
data class InspectionRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val taskId: String,
    val deviceName: String,
    val location: String,
    val inspectorName: String,
    val recordedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue = "''") val note: String = "",
    @ColumnInfo(defaultValue = "''") val photoNames: String = "",
    /**
     * 巡检结果异常标记（v4 起持久化）：true 异常 / false 正常 / null 旧记录（回退备注推断）。
     */
    @ColumnInfo(defaultValue = "NULL") val isAbnormal: Boolean? = null,
    /**
     * 关联的设备档案唯一 ID（v5 起持久化）：设备详情 / 扫码发起的巡检会写入；
     * 旧记录与普通网络任务为 null，设备历史按名称 + 实验室前缀兼容匹配。
     */
    @ColumnInfo(defaultValue = "NULL") val deviceId: String? = null,
)

private val IssueKeyword = Regex("异常|故障")

/**
 * 被否定 / 已处理的异常表述：无异常、未发现异常、未见异常、没有异常、无明显异常、无任何异常、
 * 未出现异常、未检查出异常、排除故障、异常已排除/已解决/已处理（不含「处理中」）等。
 */
private val NegatedIssue = Regex(
    """(?:无|并未|并无|未|没有|没|未见|未发现|未出现|未查到|未检查出|未检查到|未检测到|未检测出|不存在|排除|无明显|未见明显|未发现明显|未出现明显|无任何|无任何明显)[^，。；、,.;\s]{0,2}?(?:异常|故障)""" +
        """|(?:异常|故障)[，,\s]?(?:均|已经|已全部|已)?(?:排除|消除|解决|修复|整改|处理(?!中))"""
)

/**
 * 旧记录（isAbnormal 为 null）的异常推断：仅当备注里出现**未被否定**的「异常 / 故障」时视为异常；
 * 「无异常」「未发现异常」「设备正常」等不再误标。
 */
internal fun noteHasIssue(note: String): Boolean {
    if (note.isBlank()) return false
    return IssueKeyword.containsMatchIn(NegatedIssue.replace(note, ""))
}

/**
 * 巡检结果统一判定：v4 起以持久化的 isAbnormal 为准；旧记录为 null 时回退备注推断。
 * 列表异常标记、详情页「巡检结果」与分享文本共用此函数。
 */
internal fun InspectionRecord.isIssue(): Boolean = isAbnormal ?: noteHasIssue(note)

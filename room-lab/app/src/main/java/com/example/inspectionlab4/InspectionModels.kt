package com.example.inspectionlab4

data class InspectionTask(
    val id: String,
    val deviceName: String,
    val location: String,
    val status: String,
    /** 关联的设备档案唯一 ID（由设备档案 / 扫码发起的巡检任务写入；普通网络任务为 null）。 */
    val deviceId: String? = null,
    /** 进入表单时是否预置「标记为异常」（设备详情「异常上报」入口为 true）。 */
    val initialAbnormal: Boolean = false,
)

enum class LoadPhase { INITIAL, LOADING, SUCCESS, EMPTY, ERROR }

data class InspectionUiState(
    val phase: LoadPhase = LoadPhase.INITIAL,
    val tasks: List<InspectionTask> = emptyList(),
    val message: String = ""
)

enum class DemoScenario(val value: String, val label: String) {
    NORMAL("normal", "正常"), EMPTY("empty", "空数据"),
    ERROR("error", "500错误"), RETRY("retry", "失败后重试"),
    SLOW("slow", "延迟"), MALFORMED("malformed", "格式错误")
}

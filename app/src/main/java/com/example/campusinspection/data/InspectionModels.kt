package com.example.campusinspection.data

data class InspectionTask(
    val id: String,
    val deviceName: String,
    val location: String,
    val status: String
)

enum class LoadPhase { INITIAL, LOADING, SUCCESS, EMPTY, ERROR }

data class InspectionUiState(
    val phase: LoadPhase = LoadPhase.INITIAL,
    val tasks: List<InspectionTask> = emptyList(),
    val message: String = ""
)

/** 教师接口支持的教室。 */
object Classrooms {
    val ALL = listOf("A203", "A204")
}

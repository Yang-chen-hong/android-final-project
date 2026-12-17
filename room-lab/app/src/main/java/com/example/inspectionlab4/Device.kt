package com.example.inspectionlab4

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** 设备当前状态（持久化为字符串，便于后续扩展；UI 通过 [deviceStatusLabel] 统一展示）。 */
object DeviceStatus {
    const val NORMAL = "normal"           // 运行正常
    const val FAULT = "fault"             // 故障待修
    const val MAINTENANCE = "maintenance" // 维修保养中
}

fun deviceStatusLabel(status: String): String = when (status) {
    DeviceStatus.NORMAL -> "运行正常"
    DeviceStatus.FAULT -> "故障待修"
    DeviceStatus.MAINTENANCE -> "维修保养中"
    else -> "状态未知"
}

/**
 * 设备档案（v5 新增表 `devices`）。
 *
 * - [id] 为设备唯一且稳定的标识（二维码内容只写入 id），不使用设备名称作为唯一标识；
 * - [code] 为设备编号（如 EQ-A203-01），在设备档案内唯一（唯一索引）；
 * - 与巡检记录通过 `InspectionRecord.deviceId` 关联；旧记录没有 deviceId 时按名称 + 实验室前缀兼容匹配。
 */
@Entity(tableName = "devices", indices = [Index(value = ["code"], unique = true)])
data class Device(
    @PrimaryKey val id: String,
    val code: String,
    val name: String,
    val lab: String,
    val location: String,
    /** 使用年限（年）。 */
    val serviceYears: Int,
    val status: String,
)

@Dao
interface DeviceDao {
    @Query("SELECT * FROM devices ORDER BY code ASC")
    fun observeAll(): Flow<List<Device>>

    @Query("SELECT * FROM devices WHERE id = :id LIMIT 1")
    fun observeById(id: String): Flow<Device?>

    /** 扫码后按二维码内容（设备唯一 ID）查询本地设备档案；不存在返回 null。 */
    @Query("SELECT * FROM devices WHERE id = :id LIMIT 1")
    suspend fun findById(id: String): Device?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(devices: List<Device>)
}

/**
 * 演示设备档案（固定 ID，首次启动按 IGNORE 写入；已存在则不覆盖，重复启动幂等）。
 * 设备名称与现有网络任务及历史演示记录保持一致，便于旧巡检记录按名称 + 实验室兼容归属。
 */
internal val DemoDevices: List<Device> = listOf(
    Device("dev-a203-projector", "EQ-A203-01", "投影仪", "A203 多媒体教室", "A203 第1巡检点", 3, DeviceStatus.NORMAL),
    Device("dev-a203-ac", "EQ-A203-02", "空调机组", "A203 多媒体教室", "A203 第2巡检点", 5, DeviceStatus.NORMAL),
    Device("dev-a203-switch", "EQ-A203-03", "网络交换机", "A203 多媒体教室", "A203 第8巡检点", 4, DeviceStatus.NORMAL),
    Device("dev-a203-extinguisher", "EQ-A203-04", "灭火器", "A203 多媒体教室", "A203 第6巡检点", 2, DeviceStatus.NORMAL),
    Device("dev-a204-power", "EQ-A204-01", "实验台电源", "A204 电气实训室", "A204 第1巡检点", 2, DeviceStatus.NORMAL),
    Device("dev-a204-vent", "EQ-A204-02", "通风设备", "A204 电气实训室", "A204 第2巡检点", 4, DeviceStatus.NORMAL),
    Device("dev-a204-emergency", "EQ-A204-03", "消防应急照明", "A204 电气实训室", "A204 第3巡检点", 6, DeviceStatus.MAINTENANCE),
    Device("dev-a204-sensor", "EQ-A204-04", "实验室温湿度传感器", "A204 电气实训室", "A204 第4巡检点", 1, DeviceStatus.NORMAL),
    Device("dev-a204-window", "EQ-A204-05", "门窗状态传感器", "A204 电气实训室", "A204 第5巡检点", 1, DeviceStatus.NORMAL),
    Device("dev-b102-host", "EQ-B102-01", "主机", "B102 计算机实验室", "B102 第1巡检点", 2, DeviceStatus.FAULT),
    Device("dev-b102-monitor", "EQ-B102-02", "显示器", "B102 计算机实验室", "B102 第2巡检点", 2, DeviceStatus.NORMAL),
    Device("dev-c304-switch", "EQ-C304-01", "交换机", "C304 网络机房", "C304 第1巡检点", 5, DeviceStatus.NORMAL),
    Device("dev-c304-router", "EQ-C304-02", "路由器", "C304 网络机房", "C304 第2巡检点", 5, DeviceStatus.NORMAL),
)

/** 首次启动播种演示设备；使用 INSERT OR IGNORE，不覆盖已有档案，可重复调用。 */
internal suspend fun seedDemoDevices(dao: DeviceDao) {
    dao.insertAll(DemoDevices)
}

/** 旧记录兼容匹配用的位置前缀：取实验室名称的第一段（如 "A203 多媒体教室" → "A203"）。 */
internal fun Device.legacyLocationPrefix(): String = lab.trim().substringBefore(' ')

/**
 * 由设备档案生成巡检任务，复用现有 [InspectionForm]：
 * 自动携带设备 ID、设备名称与设备位置，用户无需重复填写；异常上报时预置「标记为异常」开关。
 */
fun Device.toInspectionTask(abnormal: Boolean = false): InspectionTask = InspectionTask(
    id = "device-$id",
    deviceName = name,
    location = location,
    status = "待巡检",
    deviceId = id,
    initialAbnormal = abnormal,
)

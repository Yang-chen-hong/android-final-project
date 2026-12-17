package com.example.inspectionlab4

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface InspectionRecordDao {
    @Insert
    suspend fun insert(record: InspectionRecord): Long

    @Query("SELECT * FROM inspection_records WHERE id = :id")
    fun observeById(id: Long): Flow<InspectionRecord?>

    @Query("SELECT DISTINCT taskId FROM inspection_records")
    fun observeRecordedTaskIds(): Flow<List<String>>

    @Query("SELECT * FROM inspection_records ORDER BY recordedAt DESC, id DESC")
    fun observeAll(): Flow<List<InspectionRecord>>

    /**
     * 某设备的巡检历史：优先匹配已持久化的 deviceId；
     * 旧记录（deviceId 为 NULL）按设备名称 + 实验室位置前缀兼容归属，避免同名设备跨实验室误关联。
     */
    @Query(
        "SELECT * FROM inspection_records " +
            "WHERE deviceId = :deviceId " +
            "OR (deviceId IS NULL AND deviceName = :deviceName AND location LIKE :labPrefix) " +
            "ORDER BY recordedAt DESC, id DESC"
    )
    fun observeByDevice(deviceId: String, deviceName: String, labPrefix: String): Flow<List<InspectionRecord>>
}


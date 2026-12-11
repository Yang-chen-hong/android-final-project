package com.example.campusinspection.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** 一次巡检保存下来的记录。 */
@Entity(tableName = "inspection_records")
data class InspectionRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val taskId: String,
    val room: String,
    val deviceName: String,
    val address: String,
    val note: String,
    val inspector: String,
    val createdAt: Long
)

/** 一条轨迹的汇总信息。 */
@Entity(tableName = "tracks")
data class TrackEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val inspector: String,
    val startedAt: Long,
    val endedAt: Long,
    val distanceMeters: Double,
    val pointCount: Int
)

/** 轨迹中的单个采样点，坐标为 GPS 原始的 WGS-84。 */
@Entity(
    tableName = "track_points",
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["trackId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("trackId")]
)
data class TrackPointEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val trackId: Long,
    val latitude: Double,
    val longitude: Double,
    val timeMillis: Long,
    val accuracy: Float
)

package com.example.campusinspection.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface InspectionDao {
    @Insert
    suspend fun insert(record: InspectionRecordEntity): Long

    @Query("SELECT * FROM inspection_records ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<InspectionRecordEntity>>

    @Query("SELECT * FROM inspection_records WHERE id = :id")
    suspend fun findById(id: Long): InspectionRecordEntity?
}

@Dao
interface TrackDao {
    @Insert
    suspend fun insertTrack(track: TrackEntity): Long

    @Insert
    suspend fun insertPoints(points: List<TrackPointEntity>)

    @Query("SELECT * FROM tracks ORDER BY startedAt DESC")
    fun observeTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM track_points WHERE trackId = :trackId ORDER BY timeMillis")
    suspend fun pointsOf(trackId: Long): List<TrackPointEntity>
}

package com.example.inspectionlab4

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [InspectionRecord::class, TrackEntity::class, TrackPointEntity::class, Device::class],
    version = 5,
    exportSchema = false
)
abstract class InspectionDatabase : RoomDatabase() {
    abstract fun recordDao(): InspectionRecordDao
    abstract fun trackDao(): TrackDao
    abstract fun deviceDao(): DeviceDao

    companion object {
        private val addInspectionDetails = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE inspection_records ADD COLUMN note TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE inspection_records ADD COLUMN photoNames TEXT NOT NULL DEFAULT ''")
            }
        }

        private val addTrackTables = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `tracks` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`name` TEXT NOT NULL, " +
                        "`inspector` TEXT NOT NULL, " +
                        "`startedAt` INTEGER NOT NULL, " +
                        "`endedAt` INTEGER NOT NULL, " +
                        "`distanceMeters` REAL NOT NULL, " +
                        "`pointCount` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `track_points` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`trackId` INTEGER NOT NULL, " +
                        "`latitude` REAL NOT NULL, " +
                        "`longitude` REAL NOT NULL, " +
                        "`timeMillis` INTEGER NOT NULL, " +
                        "`accuracy` REAL NOT NULL, " +
                        "FOREIGN KEY(`trackId`) REFERENCES `tracks`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE CASCADE )"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_track_points_trackId` ON `track_points` (`trackId`)"
                )
            }
        }

        private val addAbnormalFlag = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 仅追加可空列，不重建表、不改动既有数据；旧记录该列为 NULL，读取时回退备注推断。
                db.execSQL("ALTER TABLE inspection_records ADD COLUMN isAbnormal INTEGER DEFAULT NULL")
            }
        }

        private val addDeviceArchive = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 非破坏性迁移：新增设备档案表（固定结构 + 编号唯一索引），并在巡检记录上追加可空外键列。
                // 既有巡检记录原样保留；deviceId 为 NULL，设备历史查询时按名称 + 实验室前缀兼容归属。
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `devices` (" +
                        "`id` TEXT NOT NULL, " +
                        "`code` TEXT NOT NULL, " +
                        "`name` TEXT NOT NULL, " +
                        "`lab` TEXT NOT NULL, " +
                        "`location` TEXT NOT NULL, " +
                        "`serviceYears` INTEGER NOT NULL, " +
                        "`status` TEXT NOT NULL, " +
                        "PRIMARY KEY(`id`))"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_devices_code` ON `devices` (`code`)"
                )
                db.execSQL("ALTER TABLE inspection_records ADD COLUMN deviceId TEXT DEFAULT NULL")
            }
        }

        private var instance: InspectionDatabase? = null

        @Synchronized
        fun get(context: Context): InspectionDatabase =
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                InspectionDatabase::class.java,
                "inspection.db",
            ).addMigrations(addInspectionDetails, addTrackTables, addAbnormalFlag, addDeviceArchive).build().also { instance = it }
    }
}

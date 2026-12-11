package com.example.inspectionlab4

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [InspectionRecord::class, TrackEntity::class, TrackPointEntity::class],
    version = 3,
    exportSchema = false
)
abstract class InspectionDatabase : RoomDatabase() {
    abstract fun recordDao(): InspectionRecordDao
    abstract fun trackDao(): TrackDao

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

        private var instance: InspectionDatabase? = null

        @Synchronized
        fun get(context: Context): InspectionDatabase =
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                InspectionDatabase::class.java,
                "inspection.db",
            ).addMigrations(addInspectionDetails, addTrackTables).build().also { instance = it }
    }
}

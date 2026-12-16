package com.example.inspectionlab4

import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Color
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Calendar

/**
 * 多日期历史记录的 Debug 专用测试数据。
 *
 * - 仅在 debug 构建（[isDebug]）可用，不污染正式数据：所有记录用固定 taskId 前缀
 *   `debug-seed-` 标识，清理时按前缀删除，不影响真实巡检记录。
 * - 不修改 Room Entity / DAO / 数据库结构，复用现有 [InspectionRecordDao.insert]。
 * - 覆盖：今天 / 昨天 / 更早三天三个日期；有照片与无照片；不同巡检员、设备与完成时间。
 */
object DebugSeed {
    const val TASK_PREFIX = "debug-seed-"

    fun isDebug(context: Context): Boolean =
        (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

    suspend fun seed(dao: InspectionRecordDao, context: Context) {
        // 先清掉上一次注入的测试记录，避免重复点击后出现重复分组数据
        clear(dao, context)
        withContext(Dispatchers.IO) {
            val photosDir = File(context.filesDir, "inspection-photos").apply { mkdirs() }
            // 生成两张纯色占位图，供「有照片」记录使用，保证缩略图能真实渲染
            val photoGreen = seedPhoto(photosDir, "green", Color.rgb(0x2E, 0x7D, 0x32))
            val photoBlue = seedPhoto(photosDir, "blue", Color.rgb(0x1E, 0x63, 0xB8))

            listOf(
                // 今天：2 条（有照片 + 无照片，不同巡检员/设备）
                rec("投影仪", "A203", "王强", timeAt(0, 9, 15), "运行正常，亮度充足", photoGreen),
                rec("空调机组", "A203", "李梅", timeAt(0, 11, 40), "滤网需清洁", null),
                // 昨天：3 条
                rec("投影仪", "B102", "王强", timeAt(1, 10, 5), "灯泡使用时长偏高", photoBlue),
                rec("显示器", "B102", "赵磊", timeAt(1, 14, 20), "显示正常", null),
                rec("主机", "B102", "李梅", timeAt(1, 16, 45), "", null),
                // 更早（3 天前）：2 条
                rec("交换机", "C304", "赵磊", timeAt(3, 9, 30), "端口松动已紧固", photoGreen),
                rec("路由器", "C304", "王强", timeAt(3, 15, 10), "", null),
            ).forEach { dao.insert(it) }
        }
    }

    suspend fun clear(dao: InspectionRecordDao, context: Context) {
        // 不新增 DAO 方法、不改表结构：复用 Room 既有 openHelper 执行按前缀清理的 SQL。
        withContext(Dispatchers.IO) {
            InspectionDatabase.get(context).openHelper.writableDatabase.execSQL(
                "DELETE FROM inspection_records WHERE taskId LIKE ?",
                arrayOf("$TASK_PREFIX%"),
            )
            File(context.filesDir, "inspection-photos")
                .listFiles()
                ?.filter { it.name.startsWith("debug-seed-") }
                ?.forEach { it.delete() }
        }
    }

    private fun rec(
        device: String,
        location: String,
        inspector: String,
        recordedAt: Long,
        note: String,
        photo: String?,
    ) = InspectionRecord(
        taskId = "$TASK_PREFIX$device-$recordedAt",
        deviceName = device,
        location = location,
        inspectorName = inspector,
        recordedAt = recordedAt,
        note = note,
        photoNames = photo ?: "",
    )

    private fun timeAt(daysAgo: Int, hour: Int, minute: Int): Long {
        val c = Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, -daysAgo)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return c.timeInMillis
    }

    private fun seedPhoto(dir: File, tag: String, color: Int): String {
        val name = "debug-seed-$tag.png"
        val file = File(dir, name)
        if (!file.exists()) {
            val bitmap = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(color)
            FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        return name
    }
}

package com.example.inspectionlab4

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            InspectionTheme {
                InspectionApp(InspectionDatabase.get(applicationContext).recordDao())
            }
        }
    }
}

private val taskSaver = Saver<InspectionTask?, ArrayList<String>>(
    save = { task -> task?.let { arrayListOf(it.id, it.deviceName, it.location, it.status) } },
    restore = { InspectionTask(it[0], it[1], it[2], it[3]) },
)

/** 底部导航配置：图标使用 res/drawable 内的 Material 矢量图，尺寸统一。 */
private data class BottomNavItem(val index: Int, val label: String, val iconRes: Int)

private val bottomNavItems = listOf(
    BottomNavItem(0, "巡检", R.drawable.ic_nav_inspection),
    BottomNavItem(1, "历史记录", R.drawable.ic_nav_history),
    BottomNavItem(2, "轨迹", R.drawable.ic_nav_track),
)

@Composable
fun InspectionApp(recordDao: InspectionRecordDao) {
    val scope = rememberCoroutineScope()
    val controller = remember(scope) { InspectionController(scope) }
    var tab by rememberSaveable { mutableStateOf(0) }
    var task by rememberSaveable(stateSaver = taskSaver) { mutableStateOf<InspectionTask?>(null) }
    var detailId by rememberSaveable { mutableStateOf<Long?>(null) }
    // 保留每个 tab 的滚动位置与输入内容，切页不丢状态。
    val tabStateHolder = rememberSaveableStateHolder()

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.safeDrawingPadding().fillMaxSize()) {
            val selectedTask = task
            val selectedId = detailId
            when {
                selectedId != null -> {
                    BackHandler { detailId = null }
                    InspectionDetailScreen(recordDao, selectedId) { detailId = null }
                }
                selectedTask != null -> InspectionForm(
                    task = selectedTask,
                    dao = recordDao,
                    onBack = { task = null },
                    onSaved = { id ->
                        tab = 1
                        task = null
                        detailId = id
                    },
                )
                else -> {
                    Box(Modifier.weight(1f)) {
                        tabStateHolder.SaveableStateProvider(tab) {
                            when (tab) {
                                0 -> InspectionScreen(controller, recordDao, onOpen = { task = it })
                                1 -> InspectionHistoryScreen(recordDao, onOpen = { detailId = it })
                                else -> TrackScreen()
                            }
                        }
                    }
                    AppBottomBar(current = tab, onSelect = { tab = it })
                }
            }
        }
    }
}

@Composable
private fun AppBottomBar(current: Int, onSelect: (Int) -> Unit) {
    HorizontalDivider(thickness = 1.dp, color = AppColors.Border)
    NavigationBar(
        containerColor = AppColors.CardBackground,
        tonalElevation = 0.dp,
    ) {
        bottomNavItems.forEach { item ->
            NavigationBarItem(
                selected = current == item.index,
                onClick = { onSelect(item.index) },
                icon = {
                    Icon(
                        painter = painterResource(item.iconRes),
                        contentDescription = item.label,
                        modifier = Modifier.size(22.dp),
                    )
                },
                label = {
                    Text(item.label, style = MaterialTheme.typography.labelMedium)
                },
                alwaysShowLabel = true,
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = AppColors.Primary,
                    selectedTextColor = AppColors.Primary,
                    indicatorColor = AppColors.PrimarySoft,
                    unselectedIconColor = AppColors.TextTertiary,
                    unselectedTextColor = AppColors.TextSecondary,
                ),
            )
        }
    }
}

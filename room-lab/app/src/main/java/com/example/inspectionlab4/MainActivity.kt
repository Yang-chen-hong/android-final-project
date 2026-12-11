package com.example.inspectionlab4

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF164BB8))) {
                InspectionApp(InspectionDatabase.get(applicationContext).recordDao())
            }
        }
    }
}

private val taskSaver = Saver<InspectionTask?, ArrayList<String>>(
    save = { task -> task?.let { arrayListOf(it.id, it.deviceName, it.location, it.status) } },
    restore = { InspectionTask(it[0], it[1], it[2], it[3]) },
)

@Composable
fun InspectionApp(recordDao: InspectionRecordDao) {
    val scope = rememberCoroutineScope()
    val controller = remember(scope) { InspectionController(scope) }
    var tab by rememberSaveable { mutableStateOf(0) }
    var task by rememberSaveable(stateSaver = taskSaver) { mutableStateOf<InspectionTask?>(null) }
    var detailId by rememberSaveable { mutableStateOf<Long?>(null) }

    Surface(Modifier.fillMaxSize()) {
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
                        when (tab) {
                            0 -> InspectionScreen(controller, recordDao, onOpen = { task = it })
                            1 -> InspectionHistoryScreen(recordDao, onOpen = { detailId = it })
                            else -> TrackScreen()
                        }
                    }
                    NavigationBar {
                        NavigationBarItem(selected = tab == 0, onClick = { tab = 0 },
                            icon = { Text("▤") }, label = { Text("巡检") })
                        NavigationBarItem(selected = tab == 1, onClick = { tab = 1 },
                            icon = { Text("◷") }, label = { Text("历史记录") })
                        NavigationBarItem(selected = tab == 2, onClick = { tab = 2 },
                            icon = { Text("◎") }, label = { Text("轨迹") })
                    }
                }
            }
        }
    }
}

package com.example.campusinspection.ui.nav

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.campusinspection.data.InspectionTask
import com.example.campusinspection.ui.form.InspectionFormScreen
import com.example.campusinspection.ui.history.HistoryDetailScreen
import com.example.campusinspection.ui.history.HistoryScreen
import com.example.campusinspection.ui.home.HomeScreen
import com.example.campusinspection.ui.list.TaskListScreen
import com.example.campusinspection.ui.track.TrackScreen

object Routes {
    const val HOME = "home"
    const val LIST = "list"
    const val HISTORY = "history"
    const val TRACK = "track"

    const val FORM =
        "form?taskId={taskId}&room={room}&deviceName={deviceName}&address={address}"
    const val HISTORY_DETAIL = "history/{recordId}"

    fun form(task: InspectionTask, room: String): String =
        "form?taskId=${Uri.encode(task.id)}" +
            "&room=${Uri.encode(room)}" +
            "&deviceName=${Uri.encode(task.deviceName)}" +
            "&address=${Uri.encode(task.location)}"
}

@Composable
fun CampusInspectionRoot() {
    val navController = rememberNavController()

    NavHost(navController = navController, startDestination = Routes.HOME) {
        composable(Routes.HOME) {
            HomeScreen(
                onInspect = { navController.navigate(Routes.LIST) },
                onHistory = { navController.navigate(Routes.HISTORY) },
                onTrack = { navController.navigate(Routes.TRACK) }
            )
        }
        composable(Routes.LIST) {
            TaskListScreen(
                onBack = { navController.popBackStack() },
                onTaskClick = { task, room ->
                    navController.navigate(Routes.form(task, room))
                }
            )
        }
        composable(
            route = Routes.FORM,
            arguments = listOf(
                navArgument("taskId") { defaultValue = "" },
                navArgument("room") { defaultValue = "" },
                navArgument("deviceName") { defaultValue = "" },
                navArgument("address") { defaultValue = "" }
            )
        ) { entry ->
            val args = entry.arguments
            InspectionFormScreen(
                taskId = args?.getString("taskId").orEmpty(),
                room = args?.getString("room").orEmpty(),
                deviceName = args?.getString("deviceName").orEmpty(),
                defaultAddress = args?.getString("address").orEmpty(),
                onBack = { navController.popBackStack() }
            )
        }
        composable(Routes.HISTORY) {
            HistoryScreen(
                onBack = { navController.popBackStack() },
                onOpenRecord = { id -> navController.navigate("history/$id") }
            )
        }
        composable(
            route = Routes.HISTORY_DETAIL,
            arguments = listOf(navArgument("recordId") { type = NavType.LongType })
        ) { entry ->
            HistoryDetailScreen(
                recordId = entry.arguments?.getLong("recordId") ?: 0L,
                onBack = { navController.popBackStack() }
            )
        }
        composable(Routes.TRACK) {
            TrackScreen(onBack = { navController.popBackStack() })
        }
    }
}

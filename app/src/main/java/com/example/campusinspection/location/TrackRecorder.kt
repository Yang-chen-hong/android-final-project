package com.example.campusinspection.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat

/** 一次采样得到的轨迹点，保留 GPS 原始的 WGS-84 坐标。 */
data class TrackPoint(
    val latitude: Double,
    val longitude: Double,
    val timeMillis: Long,
    val accuracy: Float
)

/**
 * 轨迹采集器：负责定位权限检查、开始/结束连续定位、采样点去重与距离统计。
 * 使用系统 LocationManager 同时订阅 GPS 与网络定位，无需额外服务依赖。
 */
class TrackRecorder(private val context: Context) {

    private val locationManager =
        context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    var points by mutableStateOf<List<TrackPoint>>(emptyList())
        private set
    var recording by mutableStateOf(false)
        private set
    var message by mutableStateOf("尚未开始记录")
        private set
    var startedAt by mutableStateOf(0L)
        private set
    var endedAt by mutableStateOf(0L)
        private set

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    fun isLocationServiceEnabled(): Boolean =
        locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
            locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (!hasPermission()) {
            message = "缺少定位权限，请先授权"
            return false
        }
        val providers = buildList {
            if (locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                add(LocationManager.GPS_PROVIDER)
            }
            if (locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                add(LocationManager.NETWORK_PROVIDER)
            }
        }
        if (providers.isEmpty()) {
            message = "系统定位服务未开启，请到设置中打开"
            return false
        }

        points = emptyList()
        startedAt = System.currentTimeMillis()
        endedAt = 0L
        recording = true
        providers.forEach { provider ->
            runCatching {
                locationManager.requestLocationUpdates(
                    provider, MIN_TIME_MS, MIN_DISTANCE_M, listener, Looper.getMainLooper()
                )
            }
        }
        message = "正在记录轨迹…"
        return true
    }

    fun stop() {
        if (!recording) return
        recording = false
        endedAt = System.currentTimeMillis()
        runCatching { locationManager.removeUpdates(listener) }
        message = "已停止记录，共 ${points.size} 个点"
    }

    fun clear() {
        points = emptyList()
        startedAt = 0L
        endedAt = 0L
        message = "尚未开始记录"
    }

    /** 轨迹总长度（米），按相邻点球面距离累加。 */
    fun distanceMeters(): Double {
        var total = 0.0
        points.zipWithNext { a, b ->
            total += distanceBetween(a.latitude, a.longitude, b.latitude, b.longitude)
        }
        return total
    }

    fun elapsedMillis(): Long {
        if (startedAt == 0L) return 0L
        val end = if (recording) System.currentTimeMillis() else endedAt
        return (end - startedAt).coerceAtLeast(0L)
    }

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            append(location)
        }

        override fun onProviderEnabled(provider: String) {
            message = "$provider 定位已开启"
        }

        override fun onProviderDisabled(provider: String) {
            message = "$provider 定位已关闭"
        }
    }

    private fun append(location: Location) {
        if (!recording) return
        // 精度过差的点（基站粗略定位）直接丢弃，避免轨迹乱跳
        if (location.accuracy > MAX_ACCURACY_M) return

        val time = if (location.time > 0) location.time else System.currentTimeMillis()
        val last = points.lastOrNull()
        if (last != null) {
            val elapsed = time - last.timeMillis
            if (elapsed < MIN_INTERVAL_MS) return
            val moved = distanceBetween(last.latitude, last.longitude, location.latitude, location.longitude)
            if (elapsed < 4000L && moved < 2.0) return
        }
        points = points + TrackPoint(
            latitude = location.latitude,
            longitude = location.longitude,
            timeMillis = time,
            accuracy = location.accuracy
        )
        message = "已记录 ${points.size} 个点"
    }

    private fun distanceBetween(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val result = FloatArray(1)
        Location.distanceBetween(lat1, lon1, lat2, lon2, result)
        return result[0].toDouble()
    }

    private companion object {
        const val MIN_TIME_MS = 1000L
        const val MIN_DISTANCE_M = 1f
        const val MIN_INTERVAL_MS = 1000L
        const val MAX_ACCURACY_M = 80f
    }
}

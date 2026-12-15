package com.example.inspectionlab4

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** 定位状态机的三个阶段（对应 Figma 表单里的定位卡）。 */
enum class GpsPhase { IDLE, LOADING, OK, FAIL }

/**
 * 真实定位状态持有者：使用系统 [LocationManager] 的单次定位，不伪造坐标。
 * 定位成功只展示精度信息，地址仍由巡检员手动填写（模拟器/无网络时不做反地理编码）。
 */
class GpsState internal constructor() {
    var phase by mutableStateOf(GpsPhase.IDLE)
        internal set
    var accuracy by mutableStateOf<Float?>(null)
        internal set
    var message by mutableStateOf<String?>(null)
        internal set
    internal var onRequest: (() -> Unit)? = null

    /** 触发一次定位（首次会申请权限）。 */
    fun locate() {
        onRequest?.invoke()
    }
}

@Composable
fun rememberGpsState(): GpsState {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state = remember { GpsState() }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            locateOnce(context, scope, state)
        } else {
            state.phase = GpsPhase.FAIL
            state.message = "未授予定位权限，地址请手动填写"
        }
    }

    SideEffect {
        state.onRequest = {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION,
            ) == PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_COARSE_LOCATION,
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                locateOnce(context, scope, state)
            } else {
                permissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
            }
        }
    }
    return state
}

private fun locateOnce(context: Context, scope: CoroutineScope, state: GpsState) {
    if (state.phase == GpsPhase.LOADING) return
    val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    if (manager == null) {
        state.phase = GpsPhase.FAIL
        state.message = "系统定位服务不可用"
        return
    }
    fun fail(text: String) {
        state.phase = GpsPhase.FAIL
        state.message = text
    }

    val provider = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
        .firstOrNull { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
    if (provider == null) {
        fail("定位服务未开启，请在系统设置中开启")
        return
    }

    state.phase = GpsPhase.LOADING
    state.message = null
    val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            state.accuracy = location.accuracy
            state.phase = GpsPhase.OK
            state.message = null
            runCatching { manager.removeUpdates(this) }
        }

        override fun onProviderDisabled(provider: String) {
            fail("定位服务已关闭")
        }

        override fun onProviderEnabled(provider: String) = Unit

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    }
    runCatching {
        @Suppress("DEPRECATION")
        manager.requestSingleUpdate(provider, listener, Looper.getMainLooper())
    }.onFailure { fail("定位请求失败：${it.message ?: "未知原因"}") }

    scope.launch {
        delay(8000)
        if (state.phase == GpsPhase.LOADING) {
            fail("定位超时，请重试")
            runCatching { manager.removeUpdates(listener) }
        }
    }
}

/** 定位状态卡：状态文案 + 标签 + 重定位按钮（对应 Figma 的 GPS 卡）。 */
@Composable
fun GpsStatusCard(state: GpsState, modifier: Modifier = Modifier) {
    val title = when (state.phase) {
        GpsPhase.IDLE -> "定位状态 · 未开始"
        GpsPhase.LOADING -> "正在获取定位…"
        GpsPhase.OK -> "已定位 · 精度 ±${(state.accuracy ?: 0f).roundToInt()} m"
        GpsPhase.FAIL -> state.message ?: "定位失败"
    }
    val tag = when (state.phase) {
        GpsPhase.IDLE -> "未定位"
        GpsPhase.LOADING -> "定位中"
        GpsPhase.OK -> "已定位"
        GpsPhase.FAIL -> "定位失败"
    }
    val tone = when (state.phase) {
        GpsPhase.IDLE -> TagTone.NEUTRAL
        GpsPhase.LOADING -> TagTone.PENDING
        GpsPhase.OK -> TagTone.DONE
        GpsPhase.FAIL -> TagTone.PENDING
    }
    val textColor = when (state.phase) {
        GpsPhase.OK -> AppColors.SuccessStrong
        GpsPhase.FAIL -> AppColors.DangerStrong
        GpsPhase.LOADING -> AppColors.PendingStrong
        GpsPhase.IDLE -> AppColors.TextSecondary
    }
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(AppDimens.RadiusMd))
            .background(AppColors.Muted)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            painterResource(R.drawable.ic_target),
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = if (state.phase == GpsPhase.OK) AppColors.Success else AppColors.TextTertiary,
        )
        Text(
            title,
            style = MaterialTheme.typography.bodySmall,
            color = textColor,
            modifier = Modifier.weight(1f).testTag("gps_status"),
        )
        StatusTag(tag, tone)
        TextButton(
            onClick = { state.locate() },
            modifier = Modifier.testTag("gps_relocate"),
        ) {
            Text(
                if (state.phase == GpsPhase.OK) "重定位" else "定位",
                color = AppColors.Primary,
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

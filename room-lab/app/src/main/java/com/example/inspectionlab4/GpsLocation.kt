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
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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

/**
 * 定位状态卡（对应 Figma 表单的定位状态区）：四种状态复用同一套布局 ——
 * 36dp 圆形图标底托 + 两行文字（标题 + 徽标 / 说明）+ 右侧 44dp 白色胶囊按钮，
 * 只替换配色、图标与文案，保证高度、图标和按钮位置不会因文案变化而跳动。
 */
@Composable
fun GpsStatusCard(state: GpsState, modifier: Modifier = Modifier) {
    val phase = state.phase
    val container = when (phase) {
        GpsPhase.IDLE -> AppColors.Muted.copy(alpha = 0.55f)
        GpsPhase.LOADING -> AppColors.PendingSoft
        GpsPhase.OK -> AppColors.SuccessSoft
        GpsPhase.FAIL -> AppColors.DangerSoft
    }
    val iconTint = when (phase) {
        GpsPhase.IDLE -> AppColors.TextTertiary
        GpsPhase.LOADING -> AppColors.Pending
        GpsPhase.OK -> AppColors.Success
        GpsPhase.FAIL -> AppColors.Danger
    }
    val titleColor = when (phase) {
        GpsPhase.IDLE -> AppColors.TextPrimary
        GpsPhase.LOADING -> AppColors.PendingStrong
        GpsPhase.OK -> AppColors.SuccessStrong
        GpsPhase.FAIL -> AppColors.DangerStrong
    }
    val title = when (phase) {
        GpsPhase.IDLE -> "尚未定位"
        GpsPhase.LOADING -> "正在获取定位…"
        GpsPhase.OK -> "定位成功"
        GpsPhase.FAIL -> "定位失败"
    }
    val detail = when (phase) {
        GpsPhase.IDLE -> "自动定位未成功或被关闭，可点击右侧重新定位"
        GpsPhase.LOADING -> "正在获取当前位置，请稍候…"
        GpsPhase.OK -> {
            val accuracy = state.accuracy?.roundToInt()?.takeIf { it > 0 }
            val base = if (accuracy != null) "精度约 $accuracy 米" else "已获取当前位置"
            "$base · 来自系统 GPS"
        }
        GpsPhase.FAIL -> state.message ?: "定位失败，请检查定位权限与位置服务"
    }
    val actionLabel = when (phase) {
        GpsPhase.IDLE -> "定位"
        GpsPhase.LOADING -> "重定位"
        GpsPhase.OK -> "重定位"
        GpsPhase.FAIL -> "重试"
    }
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(AppDimens.CardCorner))
            .background(container)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 左侧：固定 36dp 白色圆底图标（定位中为旋转进度）
        Box(
            Modifier.size(36.dp).clip(CircleShape).background(AppColors.CardBackground),
            contentAlignment = Alignment.Center,
        ) {
            when (phase) {
                GpsPhase.LOADING -> CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    color = AppColors.Pending,
                    trackColor = AppColors.Pending.copy(alpha = 0.25f),
                    strokeWidth = 2.dp,
                )
                else -> Icon(
                    painterResource(if (phase == GpsPhase.FAIL) R.drawable.ic_warning else R.drawable.ic_target),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = iconTint,
                )
            }
        }
        // 中间：标题 + 轻量徽标一行，说明行固定两行上限；失败时的补充提示独占一行，四种状态主行高度一致
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    title,
                    style = AppText.Compact.copy(fontWeight = FontWeight.Bold),
                    color = titleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).testTag("gps_status"),
                )
                GpsBadge(phase)
            }
            Text(
                detail,
                style = AppText.Caption,
                color = AppColors.TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        // 右侧：固定 48dp 高白色胶囊按钮（icon + 文案），定位中禁用
        Row(
            Modifier
                .height(48.dp)
                .clip(CircleShape)
                .background(AppColors.CardBackground)
                .alpha(if (phase == GpsPhase.LOADING) 0.5f else 1f)
                .clickable(
                    enabled = phase != GpsPhase.LOADING,
                    role = Role.Button,
                ) { state.locate() }
                .padding(horizontal = 12.dp)
                .testTag("gps_relocate"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                painterResource(R.drawable.ic_refresh),
                contentDescription = null,
                modifier = Modifier.size(15.dp),
                tint = AppColors.TextPrimary,
            )
            Text(actionLabel, style = AppText.ButtonSmall, color = AppColors.TextPrimary, maxLines = 1)
        }
    }
    if (phase == GpsPhase.FAIL) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.size(36.dp))
            Text(
                "定位失败不影响保存，可直接手动填写上方巡检地址。",
                style = AppText.Caption,
                color = AppColors.TextSecondary,
                modifier = Modifier.weight(1f),
            )
        }
    }
}


/** 内联状态徽标：定位中「模拟定位」、定位成功「实时 GPS」。轻量描边胶囊，颜色跟随标题。 */
@Composable
private fun GpsBadge(phase: GpsPhase) {
    val label = when (phase) {
        GpsPhase.LOADING -> "模拟定位"
        GpsPhase.OK -> "实时 GPS"
        else -> return
    }
    val color = when (phase) {
        GpsPhase.LOADING -> AppColors.PendingStrong
        GpsPhase.OK -> AppColors.SuccessStrong
        else -> AppColors.TextSecondary
    }
    Text(
        label,
        style = AppText.metric(10f),
        color = color.copy(alpha = 0.8f),
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .border(1.dp, color.copy(alpha = 0.3f), RoundedCornerShape(6.dp))
            .padding(horizontal = 5.dp, vertical = 1.dp),
    )
}

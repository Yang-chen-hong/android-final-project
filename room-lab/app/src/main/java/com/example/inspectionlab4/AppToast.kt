package com.example.inspectionlab4

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * 统一轻量提示（Toast）：用 Compose 实现的浮层提示，替代系统 Toast 与默认 Snackbar。
 *
 * - 不占据页面布局空间（由调用方放在 Box 覆盖层，绝对定位）。
 * - 自动消失（默认 2.6s），带淡入/滑入与淡出动画。
 * - 单例状态：连续 show 只会替换当前内容并重置计时，不会堆叠多条。
 * - 使用 AppText（Noto Sans SC）与 AppColors，圆角/阴影与全局设计一致。
 */
class ToastState {
    var visible by mutableStateOf(false)
        private set
    var message by mutableStateOf("")
        private set
    var isError by mutableStateOf(false)
        private set
    var version by mutableStateOf(0)
        private set

    /** 显示一条提示；[error] 为 true 时使用危险色底与警告图标。 */
    fun show(text: String, error: Boolean = false) {
        message = text
        isError = error
        version++
        visible = true
    }

    fun hide() {
        visible = false
    }
}

@Composable
fun rememberToastState(): ToastState = remember { ToastState() }

/**
 * Toast 覆盖层宿主。调用方需将其放在 Box 覆盖层中并指定对齐方式（如 BottomCenter），
 * 使提示浮在内容之上而不影响列表布局。
 */
@Composable
fun AppToastHost(
    state: ToastState,
    modifier: Modifier = Modifier,
    durationMillis: Long = 2600L,
) {
    LaunchedEffect(state.version) {
        if (state.visible) {
            delay(durationMillis)
            state.hide()
        }
    }
    AnimatedVisibility(
        visible = state.visible,
        modifier = modifier,
        enter = fadeIn(tween(AppMotion.Base, easing = AppMotion.Ease)) +
            slideInVertically(tween(AppMotion.Base, easing = AppMotion.Ease)) { fullHeight -> fullHeight },
        exit = fadeOut(tween(AppMotion.Base, easing = AppMotion.Ease)) +
            slideOutVertically(tween(AppMotion.Base, easing = AppMotion.Ease)) { fullHeight -> fullHeight },
    ) {
        ToastPill(message = state.message, isError = state.isError)
    }
}

@Composable
private fun ToastPill(message: String, isError: Boolean) {
    val shape = RoundedCornerShape(999.dp)
    val accent = if (isError) AppColors.ToastError else AppColors.ToastOk
    Row(
        Modifier
            .widthIn(max = 360.dp)
            .appShadow(AppShadows.Float, shape)
            .clip(shape)
            .background(AppColors.ToastBackground)
            .then(
                if (AppTheme.dark) Modifier.border(1.dp, AppColors.Border, shape) else Modifier
            )
            .semantics { liveRegion = LiveRegionMode.Polite }
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            painterResource(if (isError) R.drawable.ic_warning else R.drawable.ic_check),
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = accent,
        )
        Text(
            message,
            style = AppText.Compact,
            color = AppColors.OnToast,
            maxLines = 2,
            // 超长文案（如很长的轨迹名）最多两行，末尾省略号，禁止被硬裁切
            overflow = TextOverflow.Ellipsis,
        )
    }
}

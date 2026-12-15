package com.example.inspectionlab4

import android.provider.Settings
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

/**
 * 动效令牌：与 Figma Make 源码 `src/tokens.ts` 与 `src/index.css` 的 motion 变量一一对应。
 *
 * ```
 * --dur-micro: 140ms   --dur-base: 240ms   --dur-complex: 400ms
 * --ease: cubic-bezier(0.2, 0.8, 0.2, 1)
 * --ease-spring: cubic-bezier(0.34, 1.56, 0.64, 1)
 * ```
 *
 * 使用方式：
 * ```
 * animateFloatAsState(target, AppMotion.tweenSpec(AppMotion.Base, easing = AppMotion.Ease))
 * ```
 */
object AppMotion {
    /** 微交互：按下反馈、图标切换。 */
    const val Micro = 140

    /** 常规过渡：颜色、透明度、卡片状态。 */
    const val Base = 240

    /** 复杂过渡：圆形扩散转场、叠卡展开、保存按钮形变。 */
    const val Complex = 400

    /** 标准缓动（Figma `--ease`）。 */
    val Ease: Easing = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)

    /** 弹性缓动（Figma `--ease-spring`），用于开关滑块、选中态回弹。 */
    val EaseSpring: Easing = CubicBezierEasing(0.34f, 1.56f, 0.64f, 1f)

    /** 进度环弧长与颜色的过渡时长（Figma `transition: ... 700ms`）。 */
    const val Progress = 700

    /** 时间线连接线绘制时长（Figma `transform 520ms`）。 */
    const val Timeline = 520

    /** 保存按钮成功态停留时长（Figma `setTimeout(onDone, 1100)`）。 */
    const val SuccessHold = 1100

    /**
     * 便捷构造 [TweenSpec]，默认使用 [Base] + [Ease]。
     *
     * @param durationMillis 时长，默认 240ms
     * @param delayMillis 延迟，叠卡逐张出现时使用（Figma 每张 45ms）
     * @param easing 缓动曲线
     */
    fun <T> tweenSpec(
        durationMillis: Int = Base,
        delayMillis: Int = 0,
        easing: Easing = Ease,
    ): TweenSpec<T> = tween(durationMillis = durationMillis, delayMillis = delayMillis, easing = easing)
}

/**
 * 是否应减弱动效：对应 Figma 的 `prefers-reduced-motion`。
 * 读取系统「动画时长缩放」，为 0 时视为关闭动画（无障碍设置）。
 */
@Composable
fun rememberReduceMotion(): Boolean {
    val context = LocalContext.current
    val scale = runCatching {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }.getOrDefault(1f)
    return scale == 0f
}

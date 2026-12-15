package com.example.inspectionlab4

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 环形进度（对应 Figma `ProgressRing.tsx`）。
 *
 * - 弧长 = 周长 × 比例，圆头端点
 * - 颜色随比例从琥珀 `#F0A64E` 插值到荧光绿 `#C8F169`
 * - 弧长与颜色 700ms 过渡（`AppMotion.Progress`）
 */
@Composable
fun ProgressRing(
    progress: Float,
    modifier: Modifier = Modifier,
    size: Dp = 96.dp,
    stroke: Dp = 9.dp,
    trackColor: Color = Color.White.copy(alpha = 0.16f),
    content: @Composable () -> Unit = {},
) {
    val target = progress.coerceIn(0f, 1f)
    val animated by animateFloatAsState(
        targetValue = target,
        animationSpec = tween(AppMotion.Progress, easing = AppMotion.Ease),
        label = "progressRing",
    )
    val arcColor = lerp(Color(0xFFF0A64E), Color(0xFFC8F169), animated)

    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val strokeWidth = stroke.toPx()
            val radius = (this.size.minDimension - strokeWidth) / 2f
            drawCircle(color = trackColor, radius = radius, style = Stroke(strokeWidth))
            drawArc(
                color = arcColor,
                startAngle = -90f,
                sweepAngle = 360f * animated,
                useCenter = false,
                topLeft = Offset(center.x - radius, center.y - radius),
                size = Size(radius * 2f, radius * 2f),
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
            )
        }
        content()
    }
}

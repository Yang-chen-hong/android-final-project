package com.example.inspectionlab4

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.geometry.Offset
import kotlin.math.cos
import kotlin.math.sin

/** 保存按钮状态机（对应 Figma `SaveState`）。 */
enum class SaveState { IDLE, SAVING, SUCCESS, ERROR }

/**
 * 完成反馈按钮（对应 Figma `AnimatedCheckButton.tsx`）。
 *
 * idle → saving（收起为 56dp 圆形 + 旋转环）
 *      → success（变绿，对勾沿线绘制 + 外围 10 个粒子 36° 均布散开）
 *      → error（抖动 + 「保存失败，点击重试」）
 */
@Composable
fun AnimatedSaveButton(
    state: SaveState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    label: String = "保存巡检记录",
    enabled: Boolean = true,
) {
    val round = state == SaveState.SAVING || state == SaveState.SUCCESS
    val shakeX = remember { Animatable(0f) }
    LaunchedEffect(state) {
        if (state == SaveState.ERROR) {
            shakeX.animateTo(
                targetValue = 0f,
                animationSpec = keyframes {
                    durationMillis = 360
                    -7f at 60
                    6f at 120
                    -4f at 200
                    0f at 360
                },
            )
        } else {
            shakeX.snapTo(0f)
        }
    }

    BoxWithConstraints(modifier.fillMaxWidth()) {
        val full = maxWidth
        val width by animateDpAsState(
            targetValue = if (round) 56.dp else full,
            animationSpec = tween(AppMotion.Complex, easing = AppMotion.Ease),
            label = "saveWidth",
        )
        val corner by animateDpAsState(
            targetValue = if (round) 28.dp else 16.dp,
            animationSpec = tween(AppMotion.Complex, easing = AppMotion.Ease),
            label = "saveCorner",
        )
        val container = when (state) {
            SaveState.SUCCESS -> AppColors.Success
            SaveState.ERROR -> AppColors.Danger
            else -> AppColors.Primary
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .width(width)
                    .height(56.dp)
                    .graphicsLayer { translationX = shakeX.value.dp.toPx() }
                    .clip(RoundedCornerShape(corner))
                    .background(container)
                    .clickable(enabled = enabled && !round, role = Role.Button) { onClick() }
                    .semantics { liveRegion = LiveRegionMode.Polite }
                    // 保存中/成功态只有图形没有文字，给 TalkBack 一个可朗读的状态标签
                    .then(
                        when (state) {
                            SaveState.SAVING -> Modifier.semantics { contentDescription = "正在保存巡检记录" }
                            SaveState.SUCCESS -> Modifier.semantics { contentDescription = "保存成功" }
                            else -> Modifier
                        }
                    ),
                contentAlignment = Alignment.Center,
            ) {
                when (state) {
                    SaveState.IDLE, SaveState.ERROR -> Row(
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            painterResource(if (state == SaveState.ERROR) R.drawable.ic_refresh else R.drawable.ic_check),
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = if (state == SaveState.ERROR) Color.White else AppColors.Accent,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (state == SaveState.ERROR) "保存失败，点击重试" else label,
                            style = AppText.Button,
                            color = Color.White,
                        )
                    }

                    SaveState.SAVING -> CircularProgressIndicator(
                        modifier = Modifier.size(26.dp),
                        color = Color.White,
                        strokeWidth = 3.dp,
                    )

                    SaveState.SUCCESS -> SuccessCheck()
                }
            }
        }
    }
}

/** 对勾绘制 + 粒子扩散。 */
@Composable
private fun SuccessCheck() {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(1f, tween(AppMotion.Complex, easing = AppMotion.Ease))
    }
    Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
        // 粒子层
        Canvas(Modifier.size(56.dp)) {
            val p = progress.value
            for (index in 0 until 10) {
                val angle = Math.toRadians(index * 36.0)
                val delay = (index % 3) / 10f
                val local = ((p - delay) / (1f - delay)).coerceIn(0f, 1f)
                val radius = 14.dp.toPx() + 26.dp.toPx() * local
                drawCircle(
                    color = AppColors.Accent.copy(alpha = (1f - local).coerceIn(0f, 1f)),
                    radius = 3.dp.toPx() * (0.6f + 0.4f * (1f - local)),
                    center = Offset(
                        x = center.x + radius * cos(angle).toFloat(),
                        y = center.y + radius * sin(angle).toFloat(),
                    ),
                )
            }
        }
        // 对勾路径绘制
        Canvas(Modifier.size(28.dp)) {
            val path = Path().apply {
                moveTo(size.width * 5.5f / 24f, size.height * 12.5f / 24f)
                lineTo(size.width * 10f / 24f, size.height * 17f / 24f)
                lineTo(size.width * 18.5f / 24f, size.height * 7.5f / 24f)
            }
            val measure = PathMeasure()
            measure.setPath(path, false)
            val drawn = Path()
            measure.getSegment(0f, measure.length * progress.value, drawn, true)
            drawPath(
                path = drawn,
                color = Color.White,
                style = Stroke(
                    width = 3.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                ),
            )
        }
    }
}

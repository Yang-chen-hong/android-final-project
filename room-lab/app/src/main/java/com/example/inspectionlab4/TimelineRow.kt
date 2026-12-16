package com.example.inspectionlab4

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * 时间线行（对应 Figma `Timeline.tsx`）。
 *
 * 连接线以 `scaleY` 方式自节点向下绘制（520ms，`AppMotion.Timeline`），
 * 节点圆点同步放大并带外圈。行为进入组合时触发——历史列表为 LazyColumn，
 * 滚动到可视区域时才会被组合，因此天然是「滚动到哪、画到哪」。
 */
@Composable
fun TimelineRow(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    trailing: String? = null,
    isFirst: Boolean = false,
    isLast: Boolean = false,
    accent: Color = AppColors.Primary,
    thumbnail: String? = null,
    badge: String? = null,
    note: String? = null,
    onClick: () -> Unit,
) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(1f, tween(AppMotion.Timeline, easing = AppMotion.Ease))
    }

    Row(
        modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Canvas(Modifier.width(26.dp).fillMaxHeight()) {
            val x = center.x
            val dotY = 18.dp.toPx()
            val lineWidth = 2.dp.toPx()
            if (!isLast) {
                drawLine(
                    color = AppColors.Border,
                    start = Offset(x, dotY),
                    end = Offset(x, size.height),
                    strokeWidth = lineWidth,
                )
                drawLine(
                    color = accent,
                    start = Offset(x, dotY),
                    end = Offset(x, dotY + (size.height - dotY) * progress.value),
                    strokeWidth = lineWidth,
                )
            }
            val radius = (5.dp + 1.5.dp * progress.value).toPx()
            if (isFirst) {
                drawCircle(color = accent.copy(alpha = 0.14f), radius = radius + 6.dp.toPx(), center = Offset(x, dotY))
            }
            drawCircle(color = Color.White, radius = radius + 2.dp.toPx(), center = Offset(x, dotY))
            drawCircle(color = accent, radius = radius, center = Offset(x, dotY))
        }
        if (thumbnail != null) {
            Box(
                Modifier
                    .padding(start = 4.dp, top = 2.dp)
                    .size(48.dp)
                    .clip(RoundedCornerShape(10.dp)),
            ) {
                StoredPhoto(
                    name = thumbnail,
                    description = "现场照片",
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    maxSide = 240,
                )
            }
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f).padding(start = 4.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    style = AppText.Card,
                    color = AppColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (badge != null) {
                    StatusTag(badge, TagTone.DONE, Modifier.padding(start = 6.dp))
                }
                if (trailing != null) {
                    Text(
                        trailing,
                        style = AppText.num(AppText.Caption, FontWeight.SemiBold),
                        color = AppColors.TextSecondary,
                    )
                }
            }
            Text(
                subtitle,
                style = AppText.Caption,
                color = AppColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
            if (note != null) {
                Text(
                    note,
                    style = AppText.num(AppText.Caption),
                    color = AppColors.TextTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}

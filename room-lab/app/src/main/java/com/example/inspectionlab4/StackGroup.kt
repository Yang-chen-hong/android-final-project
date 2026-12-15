package com.example.inspectionlab4

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

/**
 * 叠卡分组（对应 Figma `StackGroup.tsx`）。
 *
 * 收起态：只显示第一张卡，下方露出两层「叠卡边缘」，并给出「展开其余 N 项」按钮。
 * 展开态：剩余卡片逐张出现，每张延迟 45ms（Figma `i * 45`）。
 *
 * 展开时同组卡片不做二次数据请求，仅做显隐，列表数据仍由调用方传入。
 */
@Composable
fun <T> StackGroup(
    title: String,
    items: List<T>,
    modifier: Modifier = Modifier,
    initiallyExpanded: Boolean = true,
    emptyText: String = "暂无",
    hint: String? = null,
    unit: String = "台",
    forceOpen: Boolean = false,
    itemContent: @Composable (T) -> Unit,
) {
    if (items.isEmpty()) return
    var expandedState by rememberSaveable(title) { mutableStateOf(initiallyExpanded) }
    val expanded = forceOpen || expandedState
    val rest = items.drop(1)

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // 分组头：标题 + 提示 + 数量胶囊 + 折叠箭头（只有一条时不提供折叠）
        Row(
            Modifier
                .fillMaxWidth()
                .then(if (items.size > 1) Modifier.clickable { expandedState = !expandedState } else Modifier)
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = AppColors.TextPrimary)
            if (hint != null) {
                Spacer(Modifier.width(6.dp))
                Text(
                    hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.TextTertiary,
                )
            }
            Spacer(Modifier.weight(1f))
            Text(
                "${items.size} $unit",
                style = MaterialTheme.typography.labelMedium,
                color = AppColors.Primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(AppColors.PrimarySoft)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            )
            if (items.size > 1) {
                Spacer(Modifier.width(6.dp))
                Icon(
                    painterResource(R.drawable.ic_chevron_down),
                    contentDescription = if (expanded) "收起" else "展开",
                    modifier = Modifier
                        .height(20.dp)
                        .graphicsLayer { rotationZ = if (expanded) 180f else 0f },
                    tint = AppColors.TextTertiary,
                )
            }
        }

        // 收起态：首卡 + 两层叠卡边缘
        if (!expanded) {
            itemContent(items.first())
            if (items.size > 1) {
                PeekLayer(horizontal = 14.dp, bottomOffset = 0.dp, color = AppColors.Border)
                PeekLayer(horizontal = 28.dp, bottomOffset = 5.dp, color = AppColors.Muted)
            }
        }

        // 展开态：首卡 + 其余逐张出现
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(tween(AppMotion.Complex, easing = AppMotion.Ease)),
            exit = shrinkVertically(tween(AppMotion.Complex, easing = AppMotion.Ease)),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                itemContent(items.first())
                rest.forEachIndexed { index, item ->
                    AnimatedVisibility(
                        visible = expanded,
                        enter = fadeIn(tween(AppMotion.Base, delayMillis = (index + 1) * 45)) +
                            expandVertically(tween(AppMotion.Base, delayMillis = (index + 1) * 45)),
                        exit = fadeOut(tween(AppMotion.Base)),
                    ) { itemContent(item) }
                }
            }
        }

        // 收起态的展开按钮；展开后改为「收起」。只有一条或强制展开时不显示
        if (items.size > 1 && !forceOpen) {
            Row(
                Modifier.fillMaxWidth().clickable { expandedState = !expandedState }.padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (expanded) "收起" else "展开其余 ${items.size - 1} $unit",
                    style = MaterialTheme.typography.titleSmall,
                    color = AppColors.Primary,
                )
                Spacer(Modifier.width(4.dp))
                Icon(
                    painterResource(R.drawable.ic_chevron_down),
                    contentDescription = null,
                    modifier = Modifier.height(16.dp).graphicsLayer { rotationZ = if (expanded) 180f else 0f },
                    tint = AppColors.Primary,
                )
            }
        }
    }
}

/** 叠卡边缘：仅视觉，用两条收窄的圆角条模拟后方卡片。 */
@Composable
private fun PeekLayer(horizontal: androidx.compose.ui.unit.Dp, bottomOffset: androidx.compose.ui.unit.Dp, color: androidx.compose.ui.graphics.Color) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontal)
            .height(10.dp)
            .clip(RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp))
            .background(color.copy(alpha = 0.55f)),
    )
}

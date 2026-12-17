package com.example.inspectionlab4

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.abs

/** 滚轮条目。 */
data class WheelItem(val label: String, val sub: String? = null)

/**
 * 日期滚轮（对应 Figma `WheelPicker.tsx`）。
 *
 * - 5 行可视区域，单行 46dp
 * - 惯性滚动由 `rememberSnapFlingBehavior` 提供（松手后减速并吸附到最近项）
 * - 视觉复刻：`translateY` 居中 + 每行旋转 `18°`（限 ±60°）+ 缩放 + 透明度
 * - 停止滚动后回调选中项
 *
 * 说明：Figma 用自写物理（摩擦 0.0035 / 橡皮筋 0.35）。Compose 的 snapFling
 * 走的是系统 fling 曲线，手感接近但不逐帧一致；换取的收益是稳定与无障碍支持。
 */
@Composable
fun WheelPicker(
    items: List<WheelItem>,
    selected: Int,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    val rowHeight = 46.dp
    val rowPx = with(LocalDensity.current) { rowHeight.toPx() }
    val state = rememberLazyListState(
        initialFirstVisibleItemIndex = selected.coerceIn(0, items.lastIndex),
    )
    val fling = rememberSnapFlingBehavior(lazyListState = state)

    val center = (state.firstVisibleItemIndex + if (state.firstVisibleItemScrollOffset > rowPx / 2f) 1 else 0)
        .coerceIn(0, items.lastIndex)
    var settled by remember { mutableStateOf(selected) }
    LaunchedEffect(center, state.isScrollInProgress) {
        if (!state.isScrollInProgress && center != settled) {
            settled = center
            onSelected(center)
        }
    }

    val scope = rememberCoroutineScope()
    Box(
        modifier
            .height(rowHeight * 5)
            .semantics {
                contentDescription = "日期滚轮，当前选中 ${items.getOrNull(center)?.label ?: ""}"
            },
    ) {
        // 中间选中高亮条
        Box(
            Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .height(rowHeight)
                .clip(RoundedCornerShape(AppDimens.RadiusMd))
                .background(AppColors.Muted),
        )
        LazyColumn(
            state = state,
            flingBehavior = fling,
            contentPadding = PaddingValues(vertical = rowHeight * 2),
            modifier = Modifier.fillMaxSize(),
        ) {
            itemsIndexed(items) { index, item ->
                val distance = index - center
                val absDistance = abs(distance)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(rowHeight)
                        .graphicsLayer {
                            rotationX = (distance * 18f).coerceIn(-60f, 60f)
                            val scale = 1f - minOf(absDistance, 3) * 0.07f
                            scaleX = scale
                            scaleY = scale
                            alpha = (1f - absDistance * 0.3f).coerceAtLeast(0.15f)
                        }
                        // TalkBack 用户无法做滚动手势：点击条目即滚到中央选中
                        .clickable(
                            role = Role.Button,
                            onClickLabel = "选择 ${item.label}",
                        ) {
                            scope.launch { state.animateScrollToItem(index) }
                        }
                        .semantics { this.selected = absDistance == 0 },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (item.sub != null) "${item.label}  ${item.sub}" else item.label,
                        style = AppText.Card,
                        color = if (absDistance == 0) AppColors.TextPrimary else AppColors.TextSecondary,
                    )
                }
            }
        }
    }
}

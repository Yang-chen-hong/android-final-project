package com.example.inspectionlab4

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * 叠卡分组（对应最新 Figma `StackGroup.tsx`）。
 *
 * 收起：只显示第一张卡，卡片底部露出两层叠卡边缘（Figma `bottom-[7px]` / `bottom-0` 的 40px 圆角层）。
 * 展开：其余卡片按 `translateY(-18px) scale(.96) → 原位` 逐张滑出，延迟 `index*45ms`、320ms；容器 400ms 展开。
 * 收起：按 `(rest.size-index)*30ms` 反向淡出，容器同步收回。
 *
 * 修复记录（旧实现的三处问题）：
 * 1. 首卡在收起/展开两个分支各渲染一份 → 切换瞬间首卡被重建，整组像被重置；
 * 2. 叠层是两个排在卡片下方的独立 Box（Column + 10dp 间距）→ 变成了分离的灰条，看不出叠卡；
 * 3. 展开内容套了两层 AnimatedVisibility，内层在 LazyColumn item 中始终被压成 0 高度，
 *    加上展开后新内容落在视口之外、列表不会滚动 → 用户看到的就是「点了没反应」。
 *    现在改为单层高度动画 + 展开后 `bringIntoView()` 把新内容带进视口。
 */
@Composable
fun <T> StackGroup(
    title: String,
    items: List<T>,
    modifier: Modifier = Modifier,
    initiallyExpanded: Boolean = false,
    emptyText: String = "暂无",
    hint: String? = null,
    unit: String = "台",
    forceOpen: Boolean = false,
    gap: Dp = 10.dp,
    /** 受控展开态：由调用方持有（如历史页按日期保存），跨 LazyColumn 回收后仍保留；null 时用内部 state。 */
    expandedState: Boolean? = null,
    onExpandedChange: ((Boolean) -> Unit)? = null,
    /** 内部 state 的记忆 key（默认用 title）；受控时可不传。 */
    stateKey: Any? = null,
    itemContent: @Composable (T) -> Unit,
) {
    if (items.isEmpty()) return
    // 与 Figma 一致：离开页面后状态重置（Figma 中 Home 卸载后 StackGroup 回到 defaultOpen）
    var internalExpanded by remember(stateKey ?: title) { mutableStateOf(initiallyExpanded) }
    // forceOpen 期间（如历史页筛选态）整组恒为展开，不提供折叠入口，避免「点了组头没反应、清筛选后又突然收起」。
    val toggleEnabled = items.size > 1 && !forceOpen
    val expanded = forceOpen || (expandedState ?: internalExpanded)
    val rest = items.drop(1)
    val reduceMotion = rememberReduceMotion()
    val baseDuration = if (reduceMotion) 0 else AppMotion.Base
    val complexDuration = if (reduceMotion) 0 else AppMotion.Complex

    val chevron by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(baseDuration, easing = AppMotion.Ease),
        label = "stackChevron",
    )
    val peekAlpha by animateFloatAsState(
        targetValue = if (expanded || rest.isEmpty()) 0f else 1f,
        animationSpec = tween(baseDuration, easing = AppMotion.Ease),
        label = "stackPeek",
    )
    val bringIntoView = remember { BringIntoViewRequester() }
    // 只有「用户主动展开」才自动滚动；首屏默认展开时滚动会把页面标题顶出屏幕
    var pendingReveal by remember(stateKey ?: title) { mutableStateOf(false) }
    val onToggle: () -> Unit = {
        pendingReveal = true
        val next = !(expandedState ?: internalExpanded)
        if (onExpandedChange != null) onExpandedChange(next) else internalExpanded = next
    }
    LaunchedEffect(expanded, pendingReveal) {
        if (expanded && pendingReveal) {
            // 等高度展开完成后把新卡片带进视口，否则新内容只会出现在屏幕之外
            delay(complexDuration.toLong() + 80L)
            runCatching { bringIntoView.bringIntoView() }
            pendingReveal = false
        }
    }

    Column(
        modifier
            .fillMaxWidth()
            .bringIntoViewRequester(bringIntoView),
    ) {
        // 分组头：标题 + 提示 + 数量胶囊 + 折叠箭头（只有一条时不提供折叠）
        Row(
            Modifier
                .fillMaxWidth()
                .then(
                    if (toggleEnabled) {
                        Modifier
                            .clickable(
                                role = Role.Button,
                                onClickLabel = if (expanded) "收起分组" else "展开分组",
                                onClick = onToggle,
                            )
                            .semantics {
                                stateDescription = if (expanded) "已展开" else "已收起"
                            }
                            .heightIn(min = 48.dp)
                    } else {
                        Modifier
                    },
                )
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = AppText.Section, color = AppColors.TextPrimary)
            if (hint != null) {
                Spacer(Modifier.width(6.dp))
                Text(
                    hint,
                    style = AppText.Caption,
                    color = AppColors.TextTertiary,
                )
            }
            Spacer(Modifier.weight(1f))
            Text(
                "${items.size} $unit",
                style = AppText.num(AppText.Caption, androidx.compose.ui.text.font.FontWeight.Bold),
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
                    // 展开/收起状态由分组头的 stateDescription 朗读，图标不再重复描述
                    contentDescription = null,
                    modifier = Modifier
                        .height(20.dp)
                        .graphicsLayer { rotationZ = chevron },
                    tint = AppColors.TextSecondary,
                )
            }
        }

        // 首卡 + 叠层：叠层先画（在卡片背后），首卡覆盖其上，只在底部露出两条边缘
        Box(
            Modifier
                .fillMaxWidth()
                .padding(top = 10.dp),
        ) {
            if (rest.isNotEmpty()) {
                StackPeek(
                    horizontalInset = 24.dp,
                    extraBottom = 0.dp,
                    near = false,
                    alpha = peekAlpha * 0.9f,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
                StackPeek(
                    horizontalInset = 12.dp,
                    extraBottom = 7.dp,
                    near = true,
                    alpha = peekAlpha,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    // 收起时给叠层让出 14dp（Figma paddingBottom:14）
                    .padding(bottom = if (!expanded && rest.isNotEmpty()) 14.dp else 0.dp),
            ) {
                itemContent(items.first())
            }
        }

        if (rest.isNotEmpty()) {
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(
                    animationSpec = tween(complexDuration, easing = AppMotion.Ease),
                    expandFrom = Alignment.Top,
                ),
                exit = shrinkVertically(
                    animationSpec = tween(complexDuration, easing = AppMotion.Ease),
                    shrinkTowards = Alignment.Top,
                ),
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = gap),
                    verticalArrangement = Arrangement.spacedBy(gap),
                ) {
                    rest.forEachIndexed { index, item ->
                        val progress = remember { Animatable(if (expanded) 1f else 0f) }
                        LaunchedEffect(expanded) {
                            if (expanded) {
                                delay(index * 45L)
                                progress.animateTo(
                                    1f,
                                    tween(if (reduceMotion) 0 else 320, easing = AppMotion.Ease),
                                )
                            } else {
                                delay((rest.size - index) * 30L)
                                progress.animateTo(0f, tween(baseDuration, easing = AppMotion.Ease))
                            }
                        }
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .graphicsLayer {
                                    alpha = progress.value
                                    translationY = (1f - progress.value) * -18.dp.toPx()
                                    val scale = 0.96f + 0.04f * progress.value
                                    scaleX = scale
                                    scaleY = scale
                                },
                        ) { itemContent(item) }
                    }
                }
            }
        }

        // 展开 / 收起按钮；只有一条或强制展开时不显示
        if (toggleEnabled) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(
                        role = Role.Button,
                        onClickLabel = if (expanded) "收起" else "展开其余 ${items.size - 1} $unit",
                        onClick = onToggle,
                    )
                    .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (expanded) "收起" else "展开其余 ${items.size - 1} $unit",
                    style = AppText.ButtonSmall,
                    color = AppColors.Primary,
                )
                Spacer(Modifier.width(4.dp))
                Icon(
                    painterResource(R.drawable.ic_chevron_down),
                    contentDescription = null,
                    modifier = Modifier
                        .height(16.dp)
                        .graphicsLayer { rotationZ = chevron },
                    tint = AppColors.Primary,
                )
            }
        }
    }
}

/**
 * 叠卡边缘：40dp 高的圆角层，贴在卡片底部，只在卡片下方露出 7dp / 14dp 的一条。
 * 近层用卡片底色 + 描边（Figma `bg-surface shadow-card`），远层用下沉色（`bg-sunk`）。
 */
@Composable
private fun StackPeek(
    horizontalInset: Dp,
    extraBottom: Dp,
    near: Boolean,
    alpha: Float,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .padding(horizontal = horizontalInset)
            .offset(y = extraBottom)
            .fillMaxWidth()
            // 只保留露出的两条 14dp 边缘，避免在透明列表行（历史记录）上盖住文字
            .height(14.dp)
            .graphicsLayer { this.alpha = alpha }
            .then(if (near) Modifier.appShadow(3.dp, RoundedCornerShape(AppDimens.RadiusLg)) else Modifier)
            .clip(RoundedCornerShape(AppDimens.RadiusLg))
            .background(if (near) AppColors.CardBackground else AppColors.Muted)
            .then(
                if (near) {
                    Modifier.border(1.dp, AppColors.Border, RoundedCornerShape(AppDimens.RadiusLg))
                } else {
                    Modifier
                }
            ),
    )
}

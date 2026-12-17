package com.example.inspectionlab4

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** 状态标签色调，只用来区分「已完成 / 待巡检 / 中性」三种信息。 */
enum class TagTone { DONE, PENDING, NEUTRAL }

/** 白底 + 投影 + 16dp 圆角的统一卡片容器（Figma shadow-card）。 */
@Composable
fun AppCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    verticalSpacing: Dp = 10.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(AppDimens.CardCorner)
    val body: @Composable () -> Unit = {
        Column(
            Modifier.padding(contentPadding),
            verticalArrangement = Arrangement.spacedBy(verticalSpacing),
        ) { content() }
    }
    if (onClick == null) {
        Surface(
            modifier = modifier.fillMaxWidth().appShadow(AppShadows.Card, shape),
            shape = shape,
            color = AppColors.CardBackground,
            content = body,
        )
    } else {
        val interaction = remember { MutableInteractionSource() }
        Surface(
            onClick = onClick,
            modifier = modifier
                .fillMaxWidth()
                .pressScale(interaction)
                .appShadow(AppShadows.Card, shape),
            shape = shape,
            color = AppColors.CardBackground,
            interactionSource = interaction,
            content = body,
        )
    }
}

/** 区块标题，可带图标与右侧附加信息。 */
@Composable
fun SectionHeader(
    text: String,
    iconRes: Int? = null,
    modifier: Modifier = Modifier,
    trailing: @Composable (() -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (iconRes != null) {
            Icon(painterResource(iconRes), contentDescription = null, modifier = Modifier.size(18.dp), tint = AppColors.Primary)
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text,
            style = AppText.Section,
            color = AppColors.TextPrimary,
            modifier = Modifier.weight(1f),
        )
        trailing?.invoke()
    }
}

/** 行内状态标签（已完成绿色 / 待巡检橙色）。 */
@Composable
fun StatusTag(text: String, tone: TagTone, modifier: Modifier = Modifier) {
    val background = when (tone) {
        TagTone.DONE -> AppColors.SuccessSoft
        TagTone.PENDING -> AppColors.PendingSoft
        TagTone.NEUTRAL -> AppColors.Muted
    }
    val foreground = when (tone) {
        TagTone.DONE -> AppColors.SuccessStrong
        TagTone.PENDING -> AppColors.PendingStrong
        TagTone.NEUTRAL -> AppColors.TextSecondary
    }
    Row(
        modifier
            .clip(RoundedCornerShape(999.dp))
            .background(background)
            .padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        when (tone) {
            TagTone.DONE -> Icon(painterResource(R.drawable.ic_check_circle), null, Modifier.size(12.dp), tint = foreground)
            TagTone.PENDING -> Icon(painterResource(R.drawable.ic_clock), null, Modifier.size(12.dp), tint = foreground)
            TagTone.NEUTRAL -> Unit
        }
        Text(text, style = AppText.CaptionBold, color = foreground)
    }
}

/** 圆形图标底托，用于分区或操作卡片的视觉锚点。 */
@Composable
fun IconBadge(iconRes: Int, tint: Color = AppColors.Primary, container: Color = AppColors.PrimarySoft, size: Dp = 36.dp) {
    Row(
        Modifier.size(size).clip(CircleShape).background(container),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(iconRes), null, Modifier.size(size / 2), tint = tint)
    }
}

/** 按钮色调：对应 Figma PrimaryButton 的 primary / soft / danger / lime / ghost 变体。 */
enum class AppButtonTone { PRIMARY, SOFT, DANGER, LIME, GHOST }

/** 主操作按钮：52dp 高度、12dp 圆角，支持加载态防重复点击与多种色调。 */
@Composable
fun PrimaryButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    leadingIconRes: Int? = null,
    tone: AppButtonTone = AppButtonTone.PRIMARY,
    onClick: () -> Unit,
) {
    val container = when (tone) {
        AppButtonTone.PRIMARY -> AppColors.Primary
        AppButtonTone.SOFT -> AppColors.PrimarySoft
        AppButtonTone.DANGER -> AppColors.Danger
        AppButtonTone.LIME -> AppColors.Accent
        AppButtonTone.GHOST -> AppColors.Muted
    }
    val content = when (tone) {
        AppButtonTone.SOFT -> AppColors.OnPrimarySoft
        AppButtonTone.LIME -> AppColors.OnAccent
        AppButtonTone.GHOST -> AppColors.TextSecondary
        else -> Color.White
    }
    val interaction = remember { MutableInteractionSource() }
    Button(
        onClick = onClick,
        enabled = enabled && !loading,
        interactionSource = interaction,
        shape = RoundedCornerShape(AppDimens.ButtonCorner),
        colors = ButtonDefaults.buttonColors(
            containerColor = container,
            contentColor = content,
            disabledContainerColor = AppColors.Muted,
            disabledContentColor = AppColors.TextTertiary,
        ),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        modifier = modifier.pressScale(interaction).heightIn(min = AppDimens.FieldHeight),
    ) {
        if (loading) {
            CircularProgressIndicator(Modifier.size(16.dp), color = content, strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
        } else if (leadingIconRes != null) {
            Icon(painterResource(leadingIconRes), null, Modifier.size(18.dp), tint = content)
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = AppText.Button, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** 统一输入框配色，避免每处重复写。 */
@Composable
fun appFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = AppColors.Primary,
    unfocusedBorderColor = AppColors.Border,
    disabledBorderColor = AppColors.Border,
    focusedContainerColor = AppColors.CardBackground,
    unfocusedContainerColor = AppColors.CardBackground,
    disabledContainerColor = AppColors.Muted,
    focusedLabelColor = AppColors.Primary,
    unfocusedLabelColor = AppColors.TextSecondary,
    disabledLabelColor = AppColors.TextTertiary,
    cursorColor = AppColors.Primary,
    focusedTextColor = AppColors.TextPrimary,
    unfocusedTextColor = AppColors.TextPrimary,
    disabledTextColor = AppColors.TextTertiary,
    focusedPlaceholderColor = AppColors.TextTertiary,
    unfocusedPlaceholderColor = AppColors.TextTertiary,
)

/** 信息行：左侧次要标签 + 右侧主信息，用于表单顶部设备信息区。 */
@Composable
fun InfoRow(label: String, value: String, modifier: Modifier = Modifier, labelWidth: Dp = 64.dp) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(
            label,
            style = AppText.Caption,
            color = AppColors.TextSecondary,
            modifier = Modifier.width(labelWidth),
        )
        Text(
            value,
            style = AppText.Value,
            color = AppColors.TextPrimary,
            modifier = Modifier.weight(1f),
        )
    }
}

/** 提示条：用于查询失败、空数据、说明等轻量信息。 */
@Composable
fun MessagePanel(
    text: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    iconRes: Int = R.drawable.ic_info,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val container = if (isError) AppColors.DangerSoft else AppColors.PrimarySoft
    val accent = if (isError) AppColors.Danger else AppColors.OnPrimarySoft
    Card(
        modifier.fillMaxWidth().semantics {
            if (isError) liveRegion = LiveRegionMode.Polite
        },
        shape = RoundedCornerShape(AppDimens.BarCorner),
        colors = CardDefaults.cardColors(containerColor = container),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(painterResource(iconRes), null, Modifier.size(16.dp), tint = accent)
            Text(
                text,
                style = AppText.Caption,
                color = if (isError) Color(0xFF991B1B) else AppColors.OnPrimarySoft,
                modifier = Modifier.weight(1f),
            )
            if (actionText != null && onAction != null) {
                Box(
                    Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(role = Role.Button, onClick = onAction)
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        actionText,
                        style = AppText.ButtonSmall,
                        color = accent,
                    )
                }
            }
        }
    }
}

/**
 * 顶部应用栏（Figma AppBar）：返回圆钮 + 标题/副标题 + 右侧操作。
 * 子页面（填写巡检 / 拍照 / 巡检详情）统一使用。
 */
@Composable
fun AppTopBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = AppDimens.PagePadding, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (onBack != null) {
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(AppColors.Muted),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_arrow_back),
                        contentDescription = "返回",
                        modifier = Modifier.size(20.dp),
                        tint = AppColors.TextPrimary,
                    )
                }
            }
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = AppText.Section, color = AppColors.TextPrimary)
            if (subtitle != null) {
                Text(subtitle, style = AppText.Caption, color = AppColors.TextSecondary)
            }
        }
        trailing?.invoke()
    }
}

/** 搜索框（Figma SearchBar）：46dp 高、Muted 底、12dp 圆角，带清除按钮。 */
@Composable
fun AppSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 46.dp)
            .clip(RoundedCornerShape(AppDimens.ButtonCorner))
            .background(AppColors.Muted)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_search), null, Modifier.size(18.dp), tint = AppColors.TextTertiary)
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) {
                Text(
                    placeholder,
                    style = AppText.Placeholder,
                    color = AppColors.TextTertiary,
                    modifier = Modifier.clearAndSetSemantics {},
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = AppText.Field.copy(color = AppColors.TextPrimary),
                cursorBrush = SolidColor(AppColors.Primary),
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = placeholder },
            )
        }
        if (value.isNotEmpty()) {
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClickLabel = "清除搜索内容") { onValueChange("") },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(R.drawable.ic_close),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = AppColors.TextTertiary,
                )
            }
        }
    }
}

/** 筛选芯片数据：value 为筛选键，count 用于展示数量（可空）。 */
data class AppChip(
    val value: String,
    val label: String,
    val iconRes: Int? = null,
    val count: Int? = null,
)

/**
 * 横向筛选芯片行（Figma FilterChips）：选中即主色实心，未选为白底投影。
 * 数量由调用方按当前数据实时计算后传入，实现「筛选 → 数量」联动。
 */
@Composable
fun AppFilterChips(
    items: List<AppChip>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp),
    ) {
        items.forEach { item ->
            val on = item.value == selected
            // 外层至少 48dp 保证触控热区；compact 仅缩小内部视觉胶囊高度，不缩小热区。
            Box(
                Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(role = Role.Tab) { onSelect(item.value) }
                    .semantics { this.selected = on },
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    Modifier
                        .then(if (compact) Modifier.height(36.dp) else Modifier.heightIn(min = 48.dp))
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (on) AppColors.Primary else AppColors.CardBackground)
                        .then(
                            if (on) Modifier else Modifier.appShadow(2.dp, RoundedCornerShape(999.dp))
                        )
                        .padding(
                            horizontal = if (compact) 11.dp else 14.dp,
                            vertical = if (compact) 0.dp else 8.dp,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 5.dp),
                ) {
                    if (item.iconRes != null) {
                        Icon(
                            painterResource(item.iconRes),
                            null,
                            Modifier.size(14.dp),
                            tint = if (on) Color.White else AppColors.TextSecondary,
                        )
                    }
                    Text(
                        item.label,
                        style = AppText.ButtonSmall,
                        color = if (on) Color.White else AppColors.TextSecondary,
                    )
                    if (item.count != null) {
                        Text(
                            item.count.toString(),
                            style = AppText.metric(11.5f),
                            color = if (on) Color.White.copy(alpha = 0.8f) else AppColors.TextTertiary,
                        )
                    }
                }
            }
        }
    }
}

/** 开关（Figma Switch）：56×32，240ms 弹性滑块。 */
@Composable
fun AppSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    interactive: Boolean = true,
) {
    val thumb by animateDpAsState(
        targetValue = if (checked) 24.dp else 0.dp,
        animationSpec = tween(AppMotion.Base, easing = AppMotion.EaseSpring),
        label = "switchThumb",
    )
    val track by animateColorAsState(
        targetValue = if (checked) AppColors.PrimaryDark else AppColors.Muted,
        animationSpec = tween(AppMotion.Base),
        label = "switchTrack",
    )
    Row(
        modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // interactive=false 时只画外观，交互交给外层（如整卡 toggleable），避免嵌套重复朗读。
        val touchModifier = if (interactive) {
            Modifier
                .width(56.dp)
                .height(48.dp)
                .toggleable(
                    value = checked,
                    onValueChange = onCheckedChange,
                    role = Role.Switch,
                )
        } else {
            Modifier
                .width(56.dp)
                .height(32.dp)
        }
        Box(touchModifier, contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .width(56.dp)
                    .height(32.dp)
                    .clip(CircleShape)
                    .background(track)
                    .border(1.dp, if (checked) Color.Transparent else AppColors.Border, CircleShape),
            ) {
                Box(
                    Modifier
                        .offset(x = 4.dp + thumb, y = 4.dp)
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(Color.White)
                        .appShadow(2.dp, CircleShape),
                )
            }
        }
        if (label != null) {
            Text(label, style = AppText.Value, color = AppColors.TextPrimary)
        }
    }
}

/** 骨架屏占位卡：加载态使用，避免白屏突兀。 */
@Composable
fun SkeletonCard(modifier: Modifier = Modifier, lines: Int = 2) {
    val transition = rememberInfiniteTransition(label = "skeleton")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.75f,
        animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse),
        label = "skeletonAlpha",
    )
    AppCard(modifier = modifier) {
        repeat(lines) { index ->
            Box(
                Modifier
                    .fillMaxWidth(if (index == lines - 1) 0.6f else 1f)
                    .height(14.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .alpha(alpha)
                    .background(AppColors.Muted),
            )
        }
    }
}

/** 轻提示条（Figma Snackbar）：深色底 + 白字，可选操作按钮（撤销）。 */
@Composable
fun AppSnackbar(
    text: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(AppDimens.RadiusMd))
            .background(if (isError) AppColors.Danger else AppColors.TextPrimary)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            painterResource(if (isError) R.drawable.ic_warning else R.drawable.ic_check_circle),
            null,
            Modifier.size(16.dp),
            tint = Color.White,
        )
        Text(text, style = AppText.Compact, color = Color.White, modifier = Modifier.weight(1f))
        if (actionText != null && onAction != null) {
            Box(
                Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(role = Role.Button, onClick = onAction)
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    actionText,
                    style = AppText.Button,
                    color = AppColors.Accent,
                )
            }
        }
    }
}

/** 方形图标底托（Figma 设备/入口卡片的图标块）。 */
@Composable
fun IconTile(
    iconRes: Int,
    modifier: Modifier = Modifier,
    tint: Color = AppColors.Accent,
    container: Color = AppColors.Primary,
    size: Dp = 44.dp,
    corner: Dp = AppDimens.RadiusMd,
) {
    Box(
        modifier.size(size).clip(RoundedCornerShape(corner)).background(container),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(iconRes), null, Modifier.size(size / 2.2f), tint = tint)
    }
}

/** 空状态卡：虚线框 + 图标块 + 说明 + 可选操作（对应 Figma `EmptyState`）。 */
@Composable
fun AppEmptyState(
    text: String,
    modifier: Modifier = Modifier,
    hint: String? = null,
    iconRes: Int = R.drawable.ic_search,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(AppDimens.CardCorner))
            .background(AppColors.PageBackground)
            .border(
                width = 1.dp,
                color = AppColors.Border,
                shape = RoundedCornerShape(AppDimens.CardCorner),
            )
            .padding(horizontal = 20.dp, vertical = 26.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        IconTile(iconRes, tint = AppColors.TextSecondary, container = AppColors.Muted, size = 48.dp)
        Text(text, style = AppText.Card, color = AppColors.TextPrimary)
        if (hint != null) {
            Text(
                hint,
                style = AppText.Caption,
                color = AppColors.TextSecondary,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
        if (actionText != null && onAction != null) {
            TextButton(onClick = onAction) { Text(actionText, color = AppColors.Primary) }
        }
    }
}

/** 错误状态卡：红色描边 + 重试（对应 Figma `ErrorState`）。 */
@Composable
fun AppErrorState(
    text: String,
    modifier: Modifier = Modifier,
    actionText: String = "重试",
    onAction: (() -> Unit)? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(AppDimens.CardCorner))
            .background(AppColors.DangerSoft)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            painterResource(R.drawable.ic_warning),
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = AppColors.Danger,
        )
        Text(
            text,
            style = AppText.Compact,
            color = AppColors.DangerStrong,
            modifier = Modifier.weight(1f),
        )
        if (onAction != null) {
            TextButton(onClick = onAction) { Text(actionText, color = AppColors.Primary) }
        }
    }
}


/**
 * Figma `.press` 交互：按下缩到 97%，松开弹回（spring），抬起时才触发点击。
 * 仅用于可点击的卡片/行，避免给静态容器增加无谓的语义与重绘。
 */
@Composable
fun Modifier.pressScale(interactionSource: MutableInteractionSource): Modifier {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.975f else 1f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 900f),
        label = "press",
    )
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Figma `rise` 入场：淡入 + 从下方 20dp 上移，按 [index] 依次延迟形成错峰。
 * 系统开启「减少动画」时直接就位。
 */
@Composable
fun Modifier.riseIn(index: Int = 0, distance: Dp = 20.dp): Modifier {
    val reduceMotion = rememberReduceMotion()
    val progress = remember { Animatable(if (reduceMotion) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (!reduceMotion) {
            delay((index.coerceAtMost(6) * 55).toLong())
            progress.animateTo(1f, tween(AppMotion.Base, easing = AppMotion.Ease))
        }
    }
    val offsetPx = with(LocalDensity.current) { distance.toPx() }
    return this.graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * offsetPx
    }
}

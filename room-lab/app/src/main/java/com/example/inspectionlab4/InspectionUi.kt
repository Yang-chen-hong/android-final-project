package com.example.inspectionlab4

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Button

/** 状态标签色调，只用来区分「已完成 / 待巡检 / 中性」三种信息。 */
enum class TagTone { DONE, PENDING, NEUTRAL }

/** 白底 + 细边框 + 16dp 圆角的统一卡片容器。 */
@Composable
fun AppCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    verticalSpacing: Dp = 10.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val cardColors = CardDefaults.cardColors(containerColor = AppColors.CardBackground)
    val border = BorderStroke(1.dp, AppColors.Border)
    val shape = RoundedCornerShape(AppDimens.CardCorner)
    val elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    val body: @Composable ColumnScope.() -> Unit = {
        Column(
            Modifier.padding(contentPadding),
            verticalArrangement = Arrangement.spacedBy(verticalSpacing),
            content = content,
        )
    }
    if (onClick == null) {
        Card(modifier.fillMaxWidth(), shape = shape, colors = cardColors, border = border, elevation = elevation, content = body)
    } else {
        Card(onClick = onClick, modifier = modifier.fillMaxWidth(), shape = shape, colors = cardColors, border = border, elevation = elevation, content = body)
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
            style = MaterialTheme.typography.titleMedium,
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
        TagTone.PENDING -> AppColors.Pending
        TagTone.NEUTRAL -> AppColors.TextSecondary
    }
    Row(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .background(background)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (tone == TagTone.DONE) {
            Icon(painterResource(R.drawable.ic_check_circle), null, Modifier.size(12.dp), tint = foreground)
        }
        Text(text, style = MaterialTheme.typography.labelMedium, color = foreground)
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

/** 主操作按钮：主色、12dp 圆角、52dp 高度，支持加载态防重复点击。 */
@Composable
fun PrimaryButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    leadingIconRes: Int? = null,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        enabled = enabled && !loading,
        shape = RoundedCornerShape(AppDimens.ButtonCorner),
        colors = ButtonDefaults.buttonColors(
            containerColor = AppColors.Primary,
            contentColor = Color.White,
            disabledContainerColor = Color(0xFFCBD5E1),
            disabledContentColor = Color.White,
        ),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        modifier = modifier.heightIn(min = AppDimens.FieldHeight),
    ) {
        if (loading) {
            CircularProgressIndicator(Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
        } else if (leadingIconRes != null) {
            Icon(painterResource(leadingIconRes), null, Modifier.size(18.dp), tint = Color.White)
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
)

/** 信息行：左侧次要标签 + 右侧主信息，用于表单顶部设备信息区。 */
@Composable
fun InfoRow(label: String, value: String, modifier: Modifier = Modifier, labelWidth: Dp = 64.dp) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = AppColors.TextSecondary,
            modifier = Modifier.width(labelWidth),
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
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
        modifier.fillMaxWidth(),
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
                style = MaterialTheme.typography.bodySmall,
                color = if (isError) Color(0xFF991B1B) else AppColors.OnPrimarySoft,
                modifier = Modifier.weight(1f),
            )
            if (actionText != null && onAction != null) {
                Text(
                    actionText,
                    style = MaterialTheme.typography.labelLarge,
                    color = accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onAction)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
    }
}

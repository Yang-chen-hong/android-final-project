package com.example.inspectionlab4

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 历史记录行 — Figma `History.tsx` record row.
 *
 * 结构：14dp 内边距卡片 / 56dp 圆角缩略图 / 时间（12·500）+ 异常 pill（仅有异常时）/
 * 设备名 16·700 / 位置·巡检员 12 次要 / 备注（回退「无备注」）/ 右侧照片数 + chevron。
 * 整行可点，按压缩放。
 */
@Composable
fun TimelineRow(
    title: String,
    subtitle: String,
    note: String,
    time: String,
    thumbnail: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    photoCount: Int = 0,
    hasIssue: Boolean = false,
) {
    val shape = RoundedCornerShape(16.dp)
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier
            .fillMaxWidth()
            .appShadow(6.dp, shape)
            .clip(shape)
            .background(AppColors.CardBackground)
            .pressScale(interaction)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClickLabel = "查看巡检详情",
                onClick = onClick,
            )
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 56dp 缩略图 / 无照片时品牌浅底相机图标
        Box(
            Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)).background(AppColors.PrimarySoft),
            contentAlignment = Alignment.Center,
        ) {
            if (thumbnail != null) {
                StoredPhoto(
                    name = thumbnail,
                    // 整行已朗读设备名，缩略图不再重复描述
                    description = null,
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    maxSide = 240,
                    scale = ContentScale.Crop,
                )
            } else {
                Icon(
                    painterResource(R.drawable.ic_camera),
                    contentDescription = null,
                    tint = AppColors.Primary,
                    modifier = Modifier.size(22.dp),
                )
            }
        }

        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    time,
                    style = AppText.num(AppText.Caption, FontWeight.Medium),
                    color = AppColors.TextSecondary,
                )
                if (hasIssue) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(AppColors.DangerSoft)
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    ) {
                        Text(
                            "异常",
                            style = AppText.CaptionBold.copy(fontSize = 11.sp, lineHeight = 15.sp),
                            color = AppColors.DangerStrong,
                        )
                    }
                }
            }
            Text(
                title,
                style = AppText.Card,
                color = AppColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    subtitle,
                    style = AppText.Caption,
                    color = AppColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                note.ifBlank { "无备注" },
                style = AppText.Caption,
                color = if (note.isBlank()) AppColors.TextTertiary else AppColors.TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (photoCount > 0) {
                Text(
                    "$photoCount 张",
                    style = AppText.num(AppText.Caption, FontWeight.Medium),
                    color = AppColors.TextTertiary,
                    modifier = Modifier.widthIn(min = 32.dp),
                )
            }
            Icon(
                painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = AppColors.TextTertiary,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

package com.example.inspectionlab4

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * 设置面板（对应 Figma `SettingsSheet.tsx`）。
 *
 * 只保留真实能力：外观主题切换（浅色 / 深色 / 跟随系统）。
 * Figma 里的「原型调试 · 模拟故障」属于原型演示，Android 版不实现伪造故障。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var mode by remember { mutableStateOf(AppTheme.mode) }
    val versionName = remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "1.0"
    }

    // 如果外部（系统主题变化）改了模式，保持同步
    LaunchedEffect(Unit) { mode = AppTheme.mode }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = AppColors.CardBackground,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("设置", style = MaterialTheme.typography.titleLarge, color = AppColors.TextPrimary)
            Text(
                "外观",
                style = MaterialTheme.typography.labelSmall,
                color = AppColors.TextSecondary,
                modifier = Modifier.padding(top = 4.dp),
            )
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ThemeMode.entries.forEach { item ->
                    ThemeCard(
                        mode = item,
                        selected = mode == item,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (mode != item) {
                                mode = item
                                AppTheme.mode = item
                                scope.launch { ThemeStore.save(context, item) }
                            }
                        },
                    )
                }
            }
            Text(
                "深色模式会即时应用到全部页面，选择会保存在本机。",
                style = MaterialTheme.typography.labelMedium,
                color = AppColors.TextTertiary,
            )

            HorizontalDivider(color = AppColors.Border, modifier = Modifier.padding(vertical = 8.dp))

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("校园设备巡检", style = MaterialTheme.typography.titleSmall, color = AppColors.TextPrimary)
                    Text(
                        "版本 $versionName · 数据保存在本机 Room 数据库",
                        style = MaterialTheme.typography.labelMedium,
                        color = AppColors.TextTertiary,
                    )
                }
                StatusTag("本地", TagTone.NEUTRAL)
            }
        }
    }
}

@Composable
private fun ThemeCard(
    mode: ThemeMode,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val (label, icon) = when (mode) {
        ThemeMode.LIGHT -> "浅色" to R.drawable.ic_sun
        ThemeMode.DARK -> "深色" to R.drawable.ic_moon
        ThemeMode.SYSTEM -> "跟随系统" to R.drawable.ic_monitor
    }
    Column(
        modifier
            .height(72.dp)
            .clip(RoundedCornerShape(AppDimens.CardCorner))
            .background(if (selected) AppColors.Primary else AppColors.Muted)
            .clickable(onClick = onClick)
            .testTag("theme_${mode.name.lowercase()}"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = if (selected) AppColors.OnHero else AppColors.TextSecondary,
        )
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) AppColors.OnHero else AppColors.TextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

/** 读取已保存的主题（启动时调用）。 */
fun observeTheme(context: Context) = ThemeStore.observe(context)

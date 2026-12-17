package com.example.inspectionlab4

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 设置面板（对应 Figma `SettingsSheet.tsx`）。
 *
 * - 外观主题切换（浅色 / 深色 / 跟随系统），真实能力
 * - 关于信息（应用名 / 版本 / 本地数据库）
 * - 仅 debug 构建显示「调试 · 测试数据」注入/清理入口（DebugSeed），release 不出现
 * Figma 里的「原型调试 · 模拟故障」属于原型演示，Android 版不实现伪造故障。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(dao: InspectionRecordDao, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var mode by remember { mutableStateOf(AppTheme.mode) }
    var debugMsg by remember { mutableStateOf<String?>(null) }
    val versionName = remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "1.0"
    }

    // 如果外部（系统主题变化）改了模式，保持同步
    LaunchedEffect(Unit) { mode = AppTheme.mode }
    LaunchedEffect(debugMsg) {
        if (debugMsg != null) {
            delay(2600)
            debugMsg = null
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = AppColors.Elevated,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = { SheetHandle() },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
        ) {
            // 标题 · t-title mb-3
            Text(
                "设置",
                style = AppText.Title,
                color = AppColors.TextPrimary,
                modifier = Modifier.semantics { heading() },
            )
            Spacer(Modifier.height(12.dp))

            // 外观 · t-label mb-2
            Text("外观", style = AppText.Label, color = AppColors.TextSecondary)
            Spacer(Modifier.height(8.dp))

            // 3 列主题卡 · h-72 rounded-2xl gap-2
            Row(Modifier.fillMaxWidth()) {
                ThemeMode.entries.forEachIndexed { index, item ->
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
                    if (index != ThemeMode.entries.lastIndex) Spacer(Modifier.width(8.dp))
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "深色模式会即时应用到全部页面，选择会保存在本机。",
                style = AppText.Caption,
                color = AppColors.TextTertiary,
            )

            Spacer(Modifier.height(20.dp))
            HorizontalDivider(color = AppColors.Border)
            Spacer(Modifier.height(16.dp))

            // 关于 · 应用信息
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("校园设备巡检", style = AppText.Card, color = AppColors.TextPrimary)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "版本 $versionName · 数据保存在本机 Room 数据库",
                        style = AppText.num(AppText.Caption),
                        color = AppColors.TextTertiary,
                    )
                }
                StatusTag("本地", TagTone.NEUTRAL)
            }

            if (DebugSeed.isDebug(context)) {
                Spacer(Modifier.height(16.dp))
                HorizontalDivider(color = AppColors.Border)
                Spacer(Modifier.height(16.dp))
                Text("调试 · 测试数据", style = AppText.Label, color = AppColors.TextSecondary)
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth()) {
                    PrimaryButton(
                        text = "注入多日期记录",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            scope.launch {
                                DebugSeed.seed(dao, context)
                                debugMsg = "已注入多日期测试记录"
                            }
                        },
                    )
                    Spacer(Modifier.width(10.dp))
                    PrimaryButton(
                        text = "清理测试记录",
                        tone = AppButtonTone.SOFT,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            scope.launch {
                                DebugSeed.clear(dao, context)
                                debugMsg = "已清理测试记录"
                            }
                        },
                    )
                }
                debugMsg?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        it,
                        style = AppText.Caption,
                        color = AppColors.SuccessStrong,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
        }
    }
}

/** 顶部拖拽把手：40×4 圆角条，上 8 / 下 16 留白（对应 Figma handle h-7 pt-2）。 */
@Composable
private fun SheetHandle() {
    Box(
        Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(width = 40.dp, height = 4.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(AppColors.TextTertiary.copy(alpha = 0.5f)),
        )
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
            .heightIn(min = 72.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) AppColors.Primary else AppColors.Muted)
            // 单选语义：TalkBack 朗读「已选中」并可点选
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .padding(vertical = 6.dp)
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
        Spacer(Modifier.height(6.dp))
        Text(
            label,
            style = AppText.ButtonSmall,
            color = if (selected) AppColors.OnHero else AppColors.TextSecondary,
            textAlign = TextAlign.Center,
        )
    }
}

/** 读取已保存的主题（启动时调用）。 */
fun observeTheme(context: Context) = ThemeStore.observe(context)

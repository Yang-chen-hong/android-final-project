package com.example.inspectionlab4

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 设计令牌：与 Figma Make 源码 `src/index.css` 的 `:root` 变量逐一对应。
 *
 * 命名规则沿用旧版令牌（[AppColors.Primary] / [AppColors.PageBackground] ...），
 * 只替换数值，保证既有页面调用点零改动即可整体换肤。
 * 新增令牌（Hero / Accent / Info 等）用于后续页面迁移。
 */
object AppColors {
    private val dark: Boolean get() = AppTheme.dark

    // ---- 品牌绿 ----
    val Primary get() = if (dark) Color(0xFF1B6F61) else Color(0xFF0E4D45)          // --c-brand
    val PrimaryDark get() = if (dark) Color(0xFF2A8C7A) else Color(0xFF17695D)      // --c-brand2
    val PrimarySoft get() = if (dark) Color(0xFF16312B) else Color(0xFFDCEBE6)      // --c-brandsoft
    val OnPrimarySoft get() = if (dark) Color(0xFF86DCC0) else Color(0xFF0E4D45)    // --c-brandtext

    /** 首页/详情页深绿头部专用（Figma --c-hero）。 */
    val Hero get() = if (dark) Color(0xFF12382F) else Color(0xFF0E4D45)
    val OnHero get() = if (dark) Color(0xFFEAF2EE) else Color(0xFFFFFFFF)
    val OnHeroSecondary get() = if (dark) Color(0xB3EAF2EE) else Color(0xB3FFFFFF)  // 70%
    val OnHeroTertiary get() = if (dark) Color(0x99EAF2EE) else Color(0x99FFFFFF)   // 60%

    /** 荧光绿强调色（Figma lime / onlime）：头像、图标底、高亮数字。 */
    val Accent get() = Color(0xFFC8F169)
    val OnAccent get() = Color(0xFF0E3B35)

    // ---- 背景与容器 ----
    val PageBackground get() = if (dark) Color(0xFF0B1411) else Color(0xFFF3F0E8)   // --c-bg
    val CardBackground get() = if (dark) Color(0xFF121D19) else Color(0xFFFFFFFF)   // --c-surface
    val Muted get() = if (dark) Color(0xFF0E1814) else Color(0xFFEBE7DC)            // --c-sunk
    val Border get() = if (dark) Color(0xFF26352F) else Color(0xFFE1DCCF)           // --c-line
    val BorderStrong get() = if (dark) Color(0xFF3A4B44) else Color(0xFFC9C3B4)

    // ---- 状态 ----
    val Success get() = if (dark) Color(0xFF62D69C) else Color(0xFF17714A)          // --c-ok
    val SuccessSoft get() = if (dark) Color(0xFF123221) else Color(0xFFDCF1E5)      // --c-oksoft
    val SuccessStrong get() = if (dark) Color(0xFF8BE6B7) else Color(0xFF0F5B3B)

    /** 待巡检：琥珀色系（Figma --c-amber）。 */
    val Pending get() = if (dark) Color(0xFFF0A64E) else Color(0xFFA85A0A)
    val PendingSoft get() = if (dark) Color(0xFF3A2A12) else Color(0xFFFBEBD2)
    /**
     * 浅橙底上的待巡检文字：#A85A0A on #FBEBD2 仅 4.34:1，不满足 AA 正文标准；
     * 该加深色用于小字号文字，对比度 5.2:1。深色模式下反向提亮。
     */
    val PendingStrong get() = if (dark) Color(0xFFF5B86C) else Color(0xFF96500A)

    val Info get() = if (dark) Color(0xFF86BDF3) else Color(0xFF1D5FA8)             // --c-info
    val InfoSoft get() = if (dark) Color(0xFF13293B) else Color(0xFFE1EEF9)         // --c-infosoft

    val Danger get() = if (dark) Color(0xFFFF8D7C) else Color(0xFFB3341F)           // --c-danger
    val DangerSoft get() = if (dark) Color(0xFF3B1D18) else Color(0xFFFBE3DE)       // --c-dangersoft
    val DangerStrong get() = if (dark) Color(0xFFFFA79A) else Color(0xFF8C2617)

    // ---- 文字 ----
    val TextPrimary get() = if (dark) Color(0xFFEAF2EE) else Color(0xFF14211E)      // --c-ink
    val TextSecondary get() = if (dark) Color(0xFFA9B9B2) else Color(0xFF4D5C57)    // --c-ink2
    val TextTertiary get() = if (dark) Color(0xFF83948C) else Color(0xFF627068)     // --c-ink3
}

/**
 * 间距与圆角：数值对应 Figma Tailwind 的 `rounded-xl`(12) / `rounded-2xl`(16) / `rounded-3xl`(24)。
 * 旧成员全部保留，保证既有页面无需修改。
 */
object AppDimens {
    val PagePadding = 16.dp
    val CardCorner = 16.dp      // rounded-2xl
    val ButtonCorner = 12.dp    // rounded-xl
    val FieldCorner = 12.dp     // rounded-xl
    val FieldHeight = 52.dp
    val CardGap = 12.dp
    val SectionGap = 16.dp
    val BarCorner = 12.dp

    // 统一圆角梯度
    val RadiusSm = 8.dp
    val RadiusMd = 12.dp
    val RadiusLg = 16.dp
    val RadiusXl = 24.dp

    /** 卡片内边距（Figma `p-4`）。 */
    val CardPadding = 16.dp
}

/**
 * 阴影等级：对应 Figma `--shadow-card` / `--shadow-float` / `--shadow-modal`。
 *
 * Figma 的阴影是 `0 0 0 1px <line> + 0 6px 18px -10px rgb(20 33 30 / .22)`，
 * Compose 的 [shadow] 不支持负扩散，这里用等值 elevation + 低透明度环境色近似，
 * 描边由页面自行用 [AppColors.Border] border 补齐。
 */
object AppShadows {
    val Card: Dp = 6.dp
    val Float: Dp = 14.dp
    val Modal: Dp = 24.dp
}

/** 统一的卡片投影：`Modifier.appShadow(AppShadows.Card, RoundedCornerShape(AppDimens.CardCorner))`。 */
fun Modifier.appShadow(elevation: Dp = AppShadows.Card, shape: Shape): Modifier = shadow(
    elevation = elevation,
    shape = shape,
    clip = false,
    ambientColor = Color(0x1414211E),
    spotColor = Color(0x3814211E),
)

@Composable
private fun appColorScheme(): ColorScheme {
    val dark = AppTheme.dark
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = AppColors.Primary,
        onPrimary = Color.White,
        primaryContainer = AppColors.PrimarySoft,
        onPrimaryContainer = AppColors.OnPrimarySoft,
        inversePrimary = Color(0xFF86DCC0),
        secondary = AppColors.PrimaryDark,
        onSecondary = Color.White,
        secondaryContainer = AppColors.Muted,
        onSecondaryContainer = AppColors.TextPrimary,
        tertiary = AppColors.Success,
        onTertiary = Color.White,
        tertiaryContainer = AppColors.SuccessSoft,
        onTertiaryContainer = AppColors.SuccessStrong,
        background = AppColors.PageBackground,
        onBackground = AppColors.TextPrimary,
        surface = AppColors.CardBackground,
        onSurface = AppColors.TextPrimary,
        surfaceVariant = AppColors.Muted,
        onSurfaceVariant = AppColors.TextSecondary,
        surfaceTint = AppColors.Primary,
        inverseSurface = AppColors.TextPrimary,
        inverseOnSurface = Color(0xFFEAF2EE),
        error = AppColors.Danger,
        onError = Color.White,
        errorContainer = AppColors.DangerSoft,
        onErrorContainer = AppColors.DangerStrong,
        outline = AppColors.BorderStrong,
        outlineVariant = AppColors.Border,
        scrim = AppColors.TextPrimary,
        surfaceBright = AppColors.CardBackground,
        surfaceDim = AppColors.Muted,
        surfaceContainer = AppColors.CardBackground,
        surfaceContainerHigh = AppColors.Muted,
        surfaceContainerHighest = AppColors.Border,
        surfaceContainerLow = AppColors.CardBackground,
        surfaceContainerLowest = if (dark) Color(0xFF0A120F) else Color.White,
    )
}

/**
 * 字号层级：与 Figma `index.css` 的 `.t-*` 工具类对应。
 * display 30/900 · title 20/800 · section 17/700 · card 16/700 · body 15/1.55 · caption 12 · label 11/700
 */
private val AppTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Black,
        fontSize = 30.sp, lineHeight = 35.sp, letterSpacing = (-0.3).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.ExtraBold,
        fontSize = 24.sp, lineHeight = 32.sp, letterSpacing = (-0.3).sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.ExtraBold,
        fontSize = 20.sp, lineHeight = 26.sp, letterSpacing = (-0.2).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold,
        fontSize = 17.sp, lineHeight = 24.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold,
        fontSize = 16.sp, lineHeight = 22.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp, lineHeight = 20.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Normal,
        fontSize = 15.sp, lineHeight = 23.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Normal,
        fontSize = 14.sp, lineHeight = 21.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Normal,
        fontSize = 12.sp, lineHeight = 17.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp, lineHeight = 20.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium,
        fontSize = 12.sp, lineHeight = 16.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold,
        fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.66.sp,
    ),
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(AppDimens.RadiusSm),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(AppDimens.ButtonCorner),
    large = RoundedCornerShape(AppDimens.CardCorner),
    extraLarge = RoundedCornerShape(AppDimens.RadiusXl),
)

@Composable
fun InspectionTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = appColorScheme(),
        typography = AppTypography,
        shapes = AppShapes,
        content = content,
    )
}

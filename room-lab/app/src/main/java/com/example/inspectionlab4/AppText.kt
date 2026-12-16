package com.example.inspectionlab4

import androidx.compose.material3.Typography
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextAlign

/**
 * 字体与文字层级，1:1 对齐最新 Figma `src/index.css` 的 Typography token。
 *
 * Figma 字体：
 *  - `--font-sans: 'Noto Sans SC'`（400/500/700/900）
 *  - `--font-num: 'Space Grotesk'`（500/600/700，用于数字/时间/日期/计数）
 *
 * Android 侧直接用 Google Fonts 原始 TTF，按本项目实际字符集裁剪后放进
 * `res/font/`（体积约 1.07MB，见 `D:/atmp/fonts/build_fonts.py`）：渲染字体与
 * Figma 完全一致，避免了系统字体在 900（Black）上回退成 Bold 的问题。
 * 未收录的字符（巡检员姓名、备注等用户输入）由系统 Noto Sans CJK 兜底，
 * 同族同设计，不会出现方块或明显跳字。
 *
 * 行高/字距按 CSS token 换算：`line-height: 1.15/1.3/1.35/1.55/1.4/1.2`，
 * `letter-spacing: -0.01em / 0.06em / -0.02em`，并关闭 Android 额外字体留白
 * （`includeFontPadding = false`），让行盒与浏览器一致。
 */
object AppFonts {
    /** Figma `--font-sans`。 */
    val Sans = FontFamily(
        Font(R.font.noto_sans_sc_regular, FontWeight.Normal),
        Font(R.font.noto_sans_sc_medium, FontWeight.Medium),
        Font(R.font.noto_sans_sc_bold, FontWeight.Bold),
        Font(R.font.noto_sans_sc_black, FontWeight.Black),
    )

    /** Figma `--font-num`（Space Grotesk）。 */
    val Num = FontFamily(
        Font(R.font.space_grotesk_medium, FontWeight.Medium),
        Font(R.font.space_grotesk_semibold, FontWeight.SemiBold),
        Font(R.font.space_grotesk_bold, FontWeight.Bold),
    )
}

private val TightLineBox = LineHeightStyle(
    alignment = LineHeightStyle.Alignment.Center,
    trim = LineHeightStyle.Trim.None,
)

private fun sans(
    size: Float,
    lineHeight: Float,
    weight: FontWeight = FontWeight.Normal,
    letterSpacingEm: Float = 0f,
) = TextStyle(
    fontFamily = AppFonts.Sans,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = lineHeight.sp,
    letterSpacing = letterSpacingEm.em,
    lineHeightStyle = TightLineBox,
    platformStyle = PlatformTextStyle(includeFontPadding = false),
)

object AppText {
    /** `.t-display`：30/1.15/900/-0.01em —— 首页与历史页大标题。 */
    val Display = sans(30f, 34.5f, FontWeight.Black, -0.01f)

    /** `.t-title`：20/1.3/800 —— 明细页设备名、设置面板标题（Noto 无 800，浏览器取 900）。 */
    val Title = sans(20f, 26f, FontWeight.Black)

    /** `.t-section`：17/1.35/700 —— 区块标题、群组标题。 */
    val Section = sans(17f, 22.95f, FontWeight.Bold)

    /** `.t-card`：16/1.35/700 —— 卡片主标题（设备名等）。 */
    val Card = sans(16f, 21.6f, FontWeight.Bold)

    /** `.t-body`：15/1.55/400。 */
    val Body = sans(15f, 23.25f)

    /** `.t-body` 加粗（Figma 里 `t-body` + `font-medium/700` 的场合）。 */
    val BodyEmphasis = sans(15f, 23.25f, FontWeight.Medium)

    /** `.t-caption`：12/1.4/400 —— 辅助说明、日期、单位。 */
    val Caption = sans(12f, 16.8f)

    /** `.t-caption` + `font-medium`：表单标签、说明。 */
    val CaptionMedium = sans(12f, 16.8f, FontWeight.Medium)

    /** `.t-caption` + `font-bold`：状态字、强调辅助文字。 */
    val CaptionBold = sans(12f, 16.8f, FontWeight.Bold)

    /** `.t-label`：11/1.2/700/0.06em —— 眉标、照片计数标签。 */
    val Label = sans(11f, 13.2f, FontWeight.Bold, 0.06f)

    /** 首页眉标 `CAMPUS ROUNDS`：12/700/0.18em。 */
    val Eyebrow = sans(12f, 15.6f, FontWeight.Bold, 0.18f)

    /** 主按钮 15/1.35/700（Figma PrimaryButton `md`）。 */
    val Button = sans(15f, 20f, FontWeight.Bold)

    /** 小按钮 / 筛选胶囊 13.5/1.35/700（Figma `text-[13.5px] font-bold`）。 */
    val ButtonSmall = sans(13.5f, 18f, FontWeight.Bold)

    /** 底部导航文字 11.5（选中 bold / 未选中 medium）。 */
    val NavLabel = sans(11.5f, 16f, FontWeight.Medium)
    val NavLabelActive = NavLabel.copy(fontWeight = FontWeight.Bold)

    /** 输入框内容 16/1.4（Figma TextField `text-[16px]`），代码类输入用等宽数字。 */
    val Field = sans(16f, 22.4f)
    val FieldMono = Field.copy(
        fontFamily = AppFonts.Num,
        fontWeight = FontWeight.SemiBold,
        fontFeatureSettings = "tnum",
    )

    /** 输入框占位符 14/1.4/400。 */
    val Placeholder = sans(14f, 19.6f)

    /** 表单「信息值」14/1.5/500（Figma 明细里的 `t-body font-medium` 紧凑版）。 */
    val Value = sans(14f, 21f, FontWeight.Medium)

    /** 列表副标题 / 紧凑正文 14/1.5/400。 */
    val Compact = sans(14f, 21f)

    /**
     * `.t-metric`：Space Grotesk、700、`tabular-nums`、-0.02em。
     * 尺寸按调用处传入（Figma：进度 28、统计 21/22、计数 13）。
     */
    fun metric(size: Float, weight: FontWeight = FontWeight.Bold): TextStyle = TextStyle(
        fontFamily = AppFonts.Num,
        fontWeight = weight,
        fontSize = size.sp,
        lineHeight = size.sp,
        letterSpacing = (-0.02).em,
        fontFeatureSettings = "tnum",
        lineHeightStyle = TightLineBox,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
    )

    /** `.font-num`：只换数字字体，字号/字重继承基础样式。 */
    fun num(style: TextStyle, weight: FontWeight? = null): TextStyle = style.copy(
        fontFamily = AppFonts.Num,
        fontWeight = weight ?: style.fontWeight,
        fontFeatureSettings = "tnum",
    )

    /** 进度卡完成率单位（Figma `t-metric text-[13px]`）。 */
    val MetricUnit = metric(13f)

    /** 历史/轨迹统计卡单位（Figma `font-sans text-[11.5px] font-medium`）。 */
    val UnitSans = sans(11.5f, 16f, FontWeight.Medium)
}

/** Material 3 插槽 → Figma token 的映射；页面里按语义使用，避免各处自造字号。 */
val AppTypography = Typography(
    displaySmall = AppText.Display,
    headlineMedium = AppText.Title,
    headlineSmall = AppText.Title,
    titleLarge = AppText.Section,
    titleMedium = AppText.Card,
    titleSmall = AppText.Button,
    bodyLarge = AppText.Body,
    bodyMedium = AppText.Compact,
    bodySmall = AppText.Caption,
    labelLarge = AppText.ButtonSmall,
    labelMedium = AppText.CaptionMedium,
    labelSmall = AppText.Label,
)

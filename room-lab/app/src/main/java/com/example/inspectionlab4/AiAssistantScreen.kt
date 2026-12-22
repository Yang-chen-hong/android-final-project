package com.example.inspectionlab4

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * AI 巡检助手（本地统计 + 可选大模型分析 + 报告生成）。
 *
 * 数据只读：记录来自 Room（[InspectionRecordDao]），设备档案来自 Room（[DeviceDao]）；
 * 统计口径由 [AssistantEngine] / [InspectionAnalytics] 统一计算，不写死演示数字。
 */
private sealed interface ChatItem {
    val id: Int
    val question: String

    data class User(override val id: Int, override val question: String) : ChatItem
    data class Pending(override val id: Int, override val question: String) : ChatItem
    data class Answer(
        override val id: Int,
        override val question: String,
        val answer: AssistantAnswer,
    ) : ChatItem

    data class Failure(override val id: Int, override val question: String, val message: String) : ChatItem
}

@Composable
internal fun AiAssistantScreen(
    recordDao: InspectionRecordDao,
    deviceDao: DeviceDao,
    onBack: () -> Unit,
) {
    val records by remember(recordDao) { recordDao.observeAll() }.collectAsState(initial = null)
    val devices by remember(deviceDao) { deviceDao.observeAll() }.collectAsState(initial = emptyList())
    val engine = remember { AssistantEngine() }
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val listState = rememberLazyListState()
    // 键盘弹出/收起会改变聊天列表的可用高度：用 IME Insets 是否可见来感知键盘状态，
    // 仅在键盘弹出时把列表重新定位到最后一条消息，避免可视区域缩小后新回答被裁出视口。
    // 输入栏的位置由页面根布局的 imePadding() 统一处理，不在这里做额外平移。
    val density = LocalDensity.current
    val imeVisible by remember(density) {
        derivedStateOf { WindowInsets.ime.getBottom(density) > 0 }
    }

    var messages by remember { mutableStateOf<List<ChatItem>>(emptyList()) }
    var nextId by remember { mutableIntStateOf(1) }
    var input by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<AnalysisReport?>(null) }
    var customRangeOpen by remember { mutableStateOf(false) }

    fun askQuestion(raw: String) {
        val question = raw.trim()
        if (question.isEmpty() || busy) return
        val userId = nextId++
        val replyId = nextId++
        messages = messages + ChatItem.User(userId, question) + ChatItem.Pending(replyId, question)
        input = ""
        focusManager.clearFocus()
        busy = true
        scope.launch {
            val answer = try {
                withContext(Dispatchers.Default) {
                    engine.answer(question, records.orEmpty(), devices, System.currentTimeMillis())
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            messages = messages.map { item ->
                if (item is ChatItem.Pending && item.id == replyId) {
                    if (answer != null) {
                        ChatItem.Answer(replyId, question, answer)
                    } else {
                        ChatItem.Failure(replyId, question, FRIENDLY_AI_ERROR)
                    }
                } else {
                    item
                }
            }
            busy = false
        }
    }

    /** 原地重算某条回答（保留用户气泡，不重复追加提问）；失败重试与「重新回答」共用。 */
    fun retry(item: ChatItem) {
        if (busy) return
        val question = item.question
        val replyId = item.id
        messages = messages.map { current ->
            if (current.id == replyId) ChatItem.Pending(replyId, question) else current
        }
        busy = true
        scope.launch {
            val answer = try {
                withContext(Dispatchers.Default) {
                    engine.answer(question, records.orEmpty(), devices, System.currentTimeMillis())
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            messages = messages.map { current ->
                if (current is ChatItem.Pending && current.id == replyId) {
                    if (answer != null) {
                        ChatItem.Answer(replyId, question, answer)
                    } else {
                        ChatItem.Failure(replyId, question, FRIENDLY_AI_ERROR)
                    }
                } else {
                    current
                }
            }
            busy = false
        }
    }

    // 新提问 / 新回答出现后滚到最新消息，避免用户错过回答
    LaunchedEffect(messages.size, busy) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    // 键盘弹出后列表可用高度变小：把最新消息重新滚回可视区域；键盘收起时不强制滚动，避免打断阅读。
    LaunchedEffect(imeVisible) {
        if (imeVisible && messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    if (customRangeOpen) {
        AiCustomRangeSheet(
            onDismiss = { customRangeOpen = false },
            onConfirm = { startIso, endIso ->
                customRangeOpen = false
                askQuestion("帮我生成${startIso} 至 ${endIso} 巡检报告。")
            },
        )
    }

    report?.let { current ->
        AiReportSheet(report = current, onDismiss = { report = null })
    }

    // 键盘避让统一放在这一层：外层 MainActivity 根 Column 已用 systemBarsPadding() 消费状态栏/导航栏 Insets，
    // 这里的 imePadding() 只补剩余的 IME 高度（与导航栏不重复），使底部输入栏始终紧贴键盘上沿；
    // 中间 LazyColumn 的 weight(1f) 占据键盘之外的全部剩余高度，键盘弹出时聊天区随之缩小，无需额外 navigationBarsPadding()。
    Column(
        Modifier
            .fillMaxSize()
            .background(AppColors.PageBackground)
            .imePadding(),
    ) {
        AppTopBar(
            title = "AI 巡检助手",
            subtitle = "基于本机真实巡检数据 · 只读分析",
            onBack = onBack,
        )
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (messages.isEmpty()) {
                item(key = "ai_hero") {
                    AssistantHeroCard(recordCount = records?.size, deviceCount = devices.size)
                }
                item(key = "ai_quick_header") {
                    SectionHeader("你可以这样问", iconRes = R.drawable.ic_sparkle)
                }
                items(AssistantQuickQuestions.all, key = { "q_$it" }) { question ->
                    QuickQuestionCard(question = question, enabled = !busy) { askQuestion(question) }
                }
                item(key = "ai_report_header") {
                    SectionHeader("生成巡检报告", iconRes = R.drawable.ic_list)
                }
                item(key = "ai_report_chips") {
                    ReportPresetChips(
                        customLabel = "自定义时间范围",
                        enabled = !busy,
                        onPreset = { askQuestion(it) },
                        onCustom = { customRangeOpen = true },
                    )
                }
                item(key = "ai_welcome_foot") {
                    Text(
                        "提示：AI 助手只回答受控的巡检统计与报告问题；回答中的统计数字由本机真实巡检记录实时计算，不会编造设备、巡检记录或维修工单。",
                        style = AppText.Caption,
                        color = AppColors.TextTertiary,
                    )
                }
            } else {
                items(messages, key = { it.id }) { item ->
                    when (item) {
                        is ChatItem.User -> UserMessage(item.question)
                        is ChatItem.Pending -> PendingMessage()
                        is ChatItem.Answer -> AssistantMessage(
                            item = item,
                            retryEnabled = !busy,
                            onOpenReport = { report = it },
                            onRetry = { retry(item) },
                        )
                        is ChatItem.Failure -> FailureMessage(
                            message = item.message,
                            retryEnabled = !busy,
                            onRetry = { retry(item) },
                        )
                    }
                }
            }
        }
        if (messages.isNotEmpty()) {
            QuickFollowUpRow(
                enabled = !busy,
                onQuick = { askQuestion(it) },
                onCustomReport = { customRangeOpen = true },
            )
        }
        AiInputBar(
            value = input,
            onValueChange = { if (it.length <= 300) input = it },
            busy = busy,
            onSend = { askQuestion(input) },
        )
    }
}

private const val FRIENDLY_AI_ERROR = "分析过程出现异常，请稍后重试；如仍失败，可返回后重新进入 AI 巡检助手。"

// ---------------- 欢迎区 ----------------

@Composable
private fun AssistantHeroCard(recordCount: Int?, deviceCount: Int) {
    val shape = RoundedCornerShape(20.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(AppColors.Hero)
            .padding(18.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(AppColors.Accent),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_sparkle),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = AppColors.OnAccent,
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text("AI 巡检助手", style = AppText.Title, color = AppColors.OnHero)
                    Text(
                        "数据驱动 · 只读分析",
                        style = AppText.CaptionMedium,
                        color = AppColors.OnHeroTertiary,
                    )
                }
            }
            Text(
                "我可以帮你查询巡检统计、分析异常情况，并把结果整理成可导出的巡检报告。所有数字来自本机真实巡检记录，只读分析，不会修改数据。",
                style = AppText.Body,
                color = AppColors.OnHeroSecondary,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HeroInfoPill(
                    iconRes = R.drawable.ic_list,
                    text = if (recordCount == null) "正在读取记录…" else "本机巡检记录 $recordCount 条",
                )
                HeroInfoPill(iconRes = R.drawable.ic_monitor, text = "设备档案 $deviceCount 台")
            }
        }
    }
}

@Composable
private fun HeroInfoPill(iconRes: Int, text: String) {
    Row(
        Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(Color.White.copy(alpha = 0.10f))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(
            painterResource(iconRes),
            contentDescription = null,
            modifier = Modifier.size(13.dp),
            tint = AppColors.OnHeroSecondary,
        )
        Text(text, style = AppText.CaptionMedium, color = AppColors.OnHeroSecondary)
    }
}

@Composable
private fun QuickQuestionCard(question: String, enabled: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(AppColors.CardBackground)
            .border(1.dp, AppColors.Border, shape)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = "提问", onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                painterResource(R.drawable.ic_sparkle),
                contentDescription = null,
                modifier = Modifier.size(15.dp),
                tint = AppColors.Primary,
            )
            Text(
                question,
                style = AppText.Compact,
                color = AppColors.TextPrimary,
                modifier = Modifier.weight(1f),
            )
            Icon(
                painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = AppColors.TextTertiary,
            )
        }
    }
}

@Composable
private fun ReportPresetChips(
    customLabel: String,
    enabled: Boolean,
    onPreset: (String) -> Unit,
    onCustom: () -> Unit,
) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(ReportPresets.items, key = { "preset_${it.first}" }) { preset ->
            ReportChip(
                label = preset.first,
                iconRes = R.drawable.ic_list,
                enabled = enabled,
                onClick = { onPreset(preset.second) },
            )
        }
        item(key = "preset_custom") {
            ReportChip(
                label = customLabel,
                iconRes = R.drawable.ic_calendar,
                enabled = enabled,
                emphasized = true,
                onClick = onCustom,
            )
        }
    }
}

@Composable
private fun ReportChip(
    label: String,
    iconRes: Int,
    enabled: Boolean,
    emphasized: Boolean = false,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(999.dp)
    val container = if (emphasized) AppColors.Primary else AppColors.PrimarySoft
    val tint = if (emphasized) AppColors.OnHero else AppColors.OnPrimarySoft
    Box(
        Modifier
            .heightIn(min = 48.dp)
            .clip(shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier
                .height(36.dp)
                .clip(shape)
                .background(container)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(painterResource(iconRes), contentDescription = null, modifier = Modifier.size(14.dp), tint = tint)
            Text(label, style = AppText.ButtonSmall, color = tint, maxLines = 1)
        }
    }
}

// ---------------- 消息区 ----------------

@Composable
private fun UserMessage(text: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Box(
            Modifier
                .widthIn(max = 300.dp)
                .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomStart = 16.dp, bottomEnd = 4.dp))
                .background(AppColors.Primary)
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Text(text, style = AppText.Body, color = Color.White)
        }
    }
}

@Composable
private fun AssistantAvatarLabel(liveAnnouncement: String? = null) {
    Row(
        Modifier.semantics(mergeDescendants = true) {
            if (liveAnnouncement != null) {
                liveRegion = LiveRegionMode.Polite
                contentDescription = liveAnnouncement
            }
        },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier
                .size(24.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(AppColors.Accent),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_sparkle),
                contentDescription = null,
                modifier = Modifier.size(13.dp),
                tint = AppColors.OnAccent,
            )
        }
        Text("AI 巡检助手", style = AppText.CaptionBold, color = AppColors.TextSecondary)
    }
}

@Composable
private fun PendingMessage() {
    Column(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        AssistantAvatarLabel()
        Row(
            Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(AppColors.CardBackground)
                .border(1.dp, AppColors.Border, RoundedCornerShape(14.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                color = AppColors.Primary,
                strokeWidth = 2.dp,
            )
            Text("正在读取本机巡检记录并分析…", style = AppText.Compact, color = AppColors.TextSecondary)
        }
    }
}

@Composable
private fun FailureMessage(message: String, retryEnabled: Boolean, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        AssistantAvatarLabel()
        AppCard(contentPadding = PaddingValues(14.dp), verticalSpacing = 10.dp) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    painterResource(R.drawable.ic_warning),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = AppColors.Danger,
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("本次分析未完成", style = AppText.Card, color = AppColors.TextPrimary)
                    Text(message, style = AppText.Compact, color = AppColors.TextSecondary)
                }
            }
            PrimaryButton(
                text = "重试",
                modifier = Modifier.fillMaxWidth(),
                enabled = retryEnabled,
                leadingIconRes = R.drawable.ic_refresh,
                tone = AppButtonTone.SOFT,
                onClick = onRetry,
            )
        }
    }
}

@Composable
private fun AssistantMessage(
    item: ChatItem.Answer,
    retryEnabled: Boolean,
    onOpenReport: (AnalysisReport) -> Unit,
    onRetry: () -> Unit,
) {
    val answer = item.answer
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        AssistantAvatarLabel(liveAnnouncement = "AI 巡检助手已生成回答")
        AppCard(contentPadding = PaddingValues(14.dp), verticalSpacing = 10.dp) {
            val hasStructured = answer.statsCard != null || answer.analysis != null || answer.report != null
            if (hasStructured) {
                SectionLabelRow(title = "客观统计结果") {
                    DataBadge("本机真实数据")
                }
            }
            Text(answer.objectiveText, style = AppText.Body, color = AppColors.TextPrimary)
            answer.statsCard?.let { card ->
                StatsCardView(card)
            }
            answer.report?.let { current ->
                ReportSummaryBlock(report = current, enabled = retryEnabled) { onOpenReport(current) }
            }
            if (answer.analysis != null) {
                HorizontalDivider(thickness = 1.dp, color = AppColors.Border)
                SectionLabelRow(title = "AI 分析建议") {
                    answer.analysisSource?.let { SourceTag(it) }
                }
                Text(answer.analysis, style = AppText.Body, color = AppColors.TextPrimary)
            }
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(
                    painterResource(R.drawable.ic_info),
                    contentDescription = null,
                    modifier = Modifier.padding(top = 2.dp).size(13.dp),
                    tint = AppColors.TextTertiary,
                )
                Text(
                    answer.sourceNote,
                    style = AppText.Caption,
                    color = AppColors.TextTertiary,
                    modifier = Modifier.weight(1f),
                )
            }
            if (answer.statsCard == null && answer.analysis == null && answer.report == null) {
                // 未识别问题：无需展示提示以外的内容
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Row(
                        Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(
                                enabled = retryEnabled,
                                role = Role.Button,
                                onClickLabel = "重新回答该问题",
                                onClick = onRetry,
                            )
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_refresh),
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = if (retryEnabled) AppColors.Primary else AppColors.TextTertiary,
                        )
                        Text(
                            "重新回答",
                            style = AppText.CaptionBold,
                            color = if (retryEnabled) AppColors.Primary else AppColors.TextTertiary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionLabelRow(title: String, trailing: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, style = AppText.Label, color = AppColors.TextTertiary)
        Spacer(Modifier.weight(1f))
        trailing()
    }
}

@Composable
private fun DataBadge(text: String) {
    Text(
        text,
        style = AppText.Label,
        color = AppColors.OnPrimarySoft,
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(AppColors.PrimarySoft)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
internal fun SourceTag(source: NarrativeSource) {
    val isAi = source == NarrativeSource.LARGE_MODEL
    Row(
        Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (isAi) AppColors.PrimarySoft else AppColors.Muted)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (isAi) {
            Icon(
                painterResource(R.drawable.ic_sparkle),
                contentDescription = null,
                modifier = Modifier.size(10.dp),
                tint = AppColors.OnPrimarySoft,
            )
        }
        Text(
            source.label,
            style = AppText.Label,
            color = if (isAi) AppColors.OnPrimarySoft else AppColors.TextSecondary,
        )
    }
}

@Composable
private fun StatsCardView(card: StatsCardData) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(AppColors.Muted.copy(alpha = 0.55f))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(card.title, style = AppText.Card, color = AppColors.TextPrimary)
            Text(card.scope, style = AppText.Caption, color = AppColors.TextTertiary)
        }
        if (card.empty) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    painterResource(R.drawable.ic_info),
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    tint = AppColors.TextSecondary,
                )
                Text(
                    card.emptyText.ifEmpty { "统计周期内暂无巡检记录（暂无数据）。" },
                    style = AppText.Compact,
                    color = AppColors.TextSecondary,
                    modifier = Modifier.weight(1f),
                )
            }
        } else {
            AiMetricGrid(card.metrics)
            if (card.rows.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    card.rows.forEach { row -> AiStatRowView(row) }
                }
            }
        }
        card.footnote?.takeIf { it.isNotBlank() }?.let { footnote ->
            Text(footnote, style = AppText.Caption, color = AppColors.TextTertiary)
        }
    }
}

/** 指标网格：两列，自动把最后一个奇数项落到下一行。 */
@Composable
internal fun AiMetricGrid(metrics: List<MetricItem>, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        metrics.chunked(2).forEach { row ->
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                row.forEach { metric ->
                    AiMetricCell(metric, Modifier.weight(1f))
                }
                if (row.size == 1) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun AiMetricCell(metric: MetricItem, modifier: Modifier = Modifier) {
    val valueColor = when (metric.tone) {
        MetricTone.PRIMARY -> AppColors.Primary
        MetricTone.SUCCESS -> AppColors.SuccessStrong
        MetricTone.WARNING -> AppColors.PendingStrong
        MetricTone.DANGER -> AppColors.DangerStrong
        MetricTone.NEUTRAL -> AppColors.TextPrimary
    }
    Column(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(AppColors.CardBackground)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            metric.label,
            style = AppText.Caption,
            color = AppColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                metric.value,
                style = AppText.num(AppText.Section, FontWeight.Bold),
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (metric.unit.isNotEmpty()) {
                Text(
                    metric.unit,
                    style = AppText.Caption,
                    color = AppColors.TextSecondary,
                    modifier = Modifier.padding(bottom = 2.dp),
                )
            }
        }
    }
}

/** 排名/明细行：名次圆标 + 标题与副标题 + 右侧数值。 */
@Composable
internal fun AiStatRowView(row: StatRow, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (row.rank != null) {
            Box(
                Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(if (row.highlighted) AppColors.DangerSoft else AppColors.PrimarySoft),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    row.rank,
                    style = AppText.num(AppText.CaptionBold, FontWeight.Bold),
                    color = if (row.highlighted) AppColors.DangerStrong else AppColors.Primary,
                )
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                row.title,
                style = AppText.num(AppText.Compact, FontWeight.SemiBold),
                color = AppColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (row.subtitle.isNotEmpty()) {
                Text(
                    row.subtitle,
                    style = AppText.Caption,
                    color = AppColors.TextTertiary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (row.value.isNotEmpty()) {
            Text(
                row.value,
                style = AppText.num(AppText.CaptionBold, FontWeight.SemiBold),
                color = if (row.highlighted) AppColors.DangerStrong else AppColors.TextPrimary,
                textAlign = TextAlign.End,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 128.dp),
            )
        }
    }
}

@Composable
private fun ReportSummaryBlock(report: AnalysisReport, enabled: Boolean, onOpen: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(AppColors.PrimarySoft)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(AppColors.Primary),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(R.drawable.ic_list),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = AppColors.Accent,
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    report.title,
                    style = AppText.num(AppText.Compact, FontWeight.SemiBold),
                    color = AppColors.OnPrimarySoft,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "生成时间 ${formatAnalyticsMinute(report.generatedAt)} · 分析来源：${report.analysisSource.label}",
                    style = AppText.Caption,
                    color = AppColors.OnPrimarySoft,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        PrimaryButton(
            text = "查看完整报告",
            modifier = Modifier.fillMaxWidth(),
            enabled = enabled,
            leadingIconRes = R.drawable.ic_sparkle,
            onClick = onOpen,
        )
    }
}

// ---------------- 输入区 ----------------

@Composable
private fun QuickFollowUpRow(
    enabled: Boolean,
    onQuick: (String) -> Unit,
    onCustomReport: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        Row(
            Modifier.padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                painterResource(R.drawable.ic_sparkle),
                contentDescription = null,
                modifier = Modifier.size(12.dp),
                tint = AppColors.Primary,
            )
            Text("继续提问", style = AppText.Label, color = AppColors.TextTertiary)
        }
        LazyRow(
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "quick_custom_report") {
                QuickChip(
                    label = "自定义时间报告",
                    iconRes = R.drawable.ic_calendar,
                    enabled = enabled,
                    emphasized = true,
                    onClick = onCustomReport,
                )
            }
            items(AssistantQuickQuestions.all, key = { "fq_$it" }) { question ->
                QuickChip(
                    label = question,
                    iconRes = null,
                    enabled = enabled,
                    emphasized = false,
                    onClick = { onQuick(question) },
                )
            }
        }
    }
}

@Composable
private fun QuickChip(
    label: String,
    iconRes: Int?,
    enabled: Boolean,
    emphasized: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(999.dp)
    val container = if (emphasized) AppColors.Primary else AppColors.CardBackground
    val tint = if (emphasized) AppColors.OnHero else AppColors.TextSecondary
    Box(
        Modifier
            .heightIn(min = 48.dp)
            .clip(shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier
                .height(36.dp)
                .clip(shape)
                .background(container)
                .then(if (emphasized) Modifier else Modifier.border(1.dp, AppColors.Border, shape))
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (iconRes != null) {
                Icon(
                    painterResource(iconRes),
                    contentDescription = null,
                    modifier = Modifier.size(13.dp),
                    tint = tint,
                )
            }
            Text(label, style = AppText.ButtonSmall, color = tint, maxLines = 1)
        }
    }
}

@Composable
private fun AiInputBar(
    value: String,
    onValueChange: (String) -> Unit,
    busy: Boolean,
    onSend: () -> Unit,
) {
    val canSend = value.isNotBlank() && !busy
    Column(
        Modifier
            .fillMaxWidth()
            .background(AppColors.CardBackground),
    ) {
        HorizontalDivider(thickness = 1.dp, color = AppColors.Border)
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val inputShape = RoundedCornerShape(16.dp)
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(inputShape)
                    .background(AppColors.Muted)
                    .border(1.dp, AppColors.Border, inputShape)
                    .semantics { contentDescription = "输入巡检问题" }
                    .testTag("ai_input"),
                textStyle = AppText.Body.copy(color = AppColors.TextPrimary),
                cursorBrush = SolidColor(AppColors.Primary),
                maxLines = 4,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { if (canSend) onSend() }),
                decorationBox = { innerTextField ->
                    Box(
                        Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (value.isEmpty()) {
                            Text(
                                "问问巡检数据，例如：最近一个月哪个实验室异常率最高？",
                                style = AppText.Placeholder,
                                color = AppColors.TextTertiary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        innerTextField()
                    }
                },
            )
            val sendShape = RoundedCornerShape(14.dp)
            Box(
                Modifier
                    .size(48.dp)
                    .clip(sendShape)
                    .background(if (busy || value.isBlank()) AppColors.Muted else AppColors.Primary)
                    .clickable(enabled = canSend, role = Role.Button, onClickLabel = "发送问题") { onSend() }
                    .semantics {
                        contentDescription = when {
                            busy -> "正在分析，暂不可发送"
                            value.isBlank() -> "发送问题"
                            else -> "发送问题"
                        }
                    }
                    .testTag("ai_send"),
                contentAlignment = Alignment.Center,
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = AppColors.Primary,
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(
                        painterResource(R.drawable.ic_send),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = if (canSend) AppColors.OnHero else AppColors.TextTertiary,
                    )
                }
            }
        }
    }
}

// ---------------- 自定义时间范围 ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AiCustomRangeSheet(
    onDismiss: () -> Unit,
    onConfirm: (startIso: String, endIso: String) -> Unit,
) {
    val now = remember { System.currentTimeMillis() }
    val options = remember(now) { recentDateOptions(now, days = 366) }
    var startIndex by rememberSaveable { mutableIntStateOf((options.size - 7).coerceAtLeast(0)) }
    var endIndex by rememberSaveable { mutableIntStateOf(options.lastIndex) }
    val invalid = startIndex > endIndex
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = AppColors.CardBackground,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = null,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(top = 12.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                Modifier.padding(horizontal = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    "自定义时间范围",
                    style = AppText.Title,
                    color = AppColors.TextPrimary,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    "选择开始日期和结束日期，生成该时间范围的巡检报告。",
                    style = AppText.Caption,
                    color = AppColors.TextSecondary,
                )
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "开始日期",
                        style = AppText.CaptionBold,
                        color = AppColors.TextSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    WheelPicker(
                        items = options.map { WheelItem(it.label) },
                        selected = startIndex,
                        onSelected = { startIndex = it },
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "结束日期",
                        style = AppText.CaptionBold,
                        color = AppColors.TextSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    WheelPicker(
                        items = options.map { WheelItem(it.label) },
                        selected = endIndex,
                        onSelected = { endIndex = it },
                    )
                }
            }
            if (invalid) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                ) {
                    Icon(
                        painterResource(R.drawable.ic_warning),
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                        tint = AppColors.Danger,
                    )
                    Text(
                        "开始日期不能晚于结束日期，请调整后重试。",
                        style = AppText.Caption,
                        color = AppColors.Danger,
                    )
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PrimaryButton(
                    text = "取消",
                    modifier = Modifier.weight(1f),
                    tone = AppButtonTone.SOFT,
                    onClick = onDismiss,
                )
                PrimaryButton(
                    text = "生成报告",
                    modifier = Modifier.weight(2f),
                    enabled = !invalid,
                    onClick = {
                        onConfirm(options[startIndex].isoDate, options[endIndex].isoDate)
                    },
                )
            }
        }
    }
}

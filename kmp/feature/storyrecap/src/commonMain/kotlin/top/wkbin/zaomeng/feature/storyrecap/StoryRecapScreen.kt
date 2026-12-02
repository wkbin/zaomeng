package top.wkbin.zaomeng.feature.storyrecap

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.suqi8.coui.kmp.basic.Button
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardDefaults
import io.github.suqi8.coui.kmp.basic.CircularProgressIndicator
import io.github.suqi8.coui.kmp.basic.EmptyState
import io.github.suqi8.coui.kmp.basic.EmptyStateSizeType
import io.github.suqi8.coui.kmp.basic.HorizontalDivider
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.SnackbarHostState
import io.github.suqi8.coui.kmp.basic.TagView
import io.github.suqi8.coui.kmp.basic.TagViewDefaults
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Refresh
import io.github.suqi8.coui.kmp.icon.extended.Report
import io.github.suqi8.coui.kmp.icon.extended.Share
import io.github.suqi8.coui.kmp.theme.COUITheme
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import org.koin.compose.koinInject
import top.wkbin.zaomeng.data.ChapterRepository
import top.wkbin.zaomeng.data.api.StoryCharacterArcDto
import top.wkbin.zaomeng.data.api.StoryEventDto
import top.wkbin.zaomeng.data.api.StoryQuoteDto
import top.wkbin.zaomeng.data.api.StoryRecapDto
import top.wkbin.zaomeng.data.api.StoryRelationChangeDto
import top.wkbin.zaomeng.platform.NovelConversionForeground
import top.wkbin.zaomeng.platform.rememberNotificationPermissionRequester
import top.wkbin.zaomeng.ui.coui.CouiLoadingView
import top.wkbin.zaomeng.ui.coui.CouiNoticeBanner
import top.wkbin.zaomeng.ui.coui.CouiNoticeTone
import top.wkbin.zaomeng.ui.coui.CouiPageList
import top.wkbin.zaomeng.ui.coui.CouiPageScaffold
import top.wkbin.zaomeng.ui.coui.CouiTopBarStyle
import top.wkbin.zaomeng.ui.coui.isWideWindow
import top.wkbin.zaomeng.ui.theme.AppDimens

@Composable
fun StoryRecapScreen(
    viewModel: StoryRecapViewModel,
    onBack: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val recap = state.session?.storyRecap
    var novelConversionStarted by remember { mutableStateOf(false) }
    var pendingNovelConversion by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val novelConversionForeground: NovelConversionForeground = koinInject()
    val chapterRepository: ChapterRepository = koinInject()

    fun triggerConversion(allowForegroundService: Boolean) {
        if (allowForegroundService && novelConversionForeground.start(viewModel.runId, viewModel.sessionId, "")) {
            novelConversionStarted = true
            return
        }
        novelConversionStarted = true
        coroutineScope.launch {
            runCatching {
                chapterRepository.convertSessionAsNovel(viewModel.runId, viewModel.sessionId, "")
            }.onSuccess {
                snackbarHostState.showSnackbar("已生成小说章节，可在书卷的「章节草稿与创作」中查看。")
            }.onFailure { error ->
                novelConversionStarted = false
                snackbarHostState.showSnackbar(error.message ?: "生成小说章节失败。")
            }
        }
    }

    val requestNotificationPermission = rememberNotificationPermissionRequester { granted ->
        if (pendingNovelConversion) {
            triggerConversion(allowForegroundService = granted)
        }
        pendingNovelConversion = false
    }

    fun startNovelConversion() {
        if (novelConversionForeground.hasNotificationPermission()) {
            triggerConversion(allowForegroundService = true)
        } else {
            pendingNovelConversion = true
            requestNotificationPermission()
        }
    }

    CouiPageScaffold(
        title = "剧情复盘",
        topBarStyle = CouiTopBarStyle.Small,
        onBack = onBack,
        wide = isWideWindow(),
        snackbarHostState = snackbarHostState,
        actions = {
            IconButton(
                onClick = { showExportDialog = true },
                enabled = !state.loading && recap != null && state.projectionStatus != "failed" && state.error.isBlank(),
            ) {
                Icon(COUIIcons.Share, contentDescription = "导出剧场与战报")
            }
            IconButton(
                onClick = viewModel::rebuild,
                enabled = !state.loading && !state.refreshing,
            ) {
                if (state.refreshing) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), size = 20.dp, strokeWidth = 2.dp)
                } else {
                    Icon(COUIIcons.Refresh, contentDescription = "刷新复盘")
                }
            }
        },
    ) { scope ->
        Box(Modifier.fillMaxSize()) {
            when {
                state.loading || (state.projectionStatus == "building" && recap == null) -> CouiLoadingView(
                    message = "正在生成剧情复盘…",
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(scope.contentPadding),
                )

                state.error.isNotBlank() && recap == null -> RecapLoadError(
                    message = state.error,
                    onRetry = viewModel::load,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(scope.contentPadding),
                )

                recap == null -> EmptyRecap(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(scope.contentPadding),
                )

                else -> CouiPageList(
                    scope = scope,
                    horizontalPadding = AppDimens.screenPadding,
                    verticalArrangement = Arrangement.spacedBy(AppDimens.itemSpacing),
                ) {
                    if (state.error.isNotBlank()) {
                        item(key = "projection-error") {
                            CouiNoticeBanner(
                                message = "摘要已过期：${state.error}",
                                tone = CouiNoticeTone.Error,
                                icon = COUIIcons.Report,
                            )
                        }
                    }
                    item(key = "header") { RecapHeader(recap) }
                    if (recap.events.isNotEmpty()) {
                        item(key = "events") { EventTimelineCard(recap.events) }
                    }
                    if (recap.relations.isNotEmpty()) {
                        item(key = "relations") { RelationChangesCard(recap.relations) }
                    }
                    if (recap.characterArcs.isNotEmpty()) {
                        item(key = "arcs") { CharacterArcsCard(recap.characterArcs) }
                    }
                    if (recap.quotes.isNotEmpty()) {
                        item(key = "quotes") { QuoteCard(recap.quotes) }
                    }
                    if (recap.hooks.isNotEmpty()) {
                        item(key = "hooks") { HooksCard(recap.hooks) }
                    }
                    if (recap.nextHint.isNotBlank()) {
                        item(key = "next") { NextHintCard(recap.nextHint) }
                    }
                    item(key = "convert") {
                        NovelConversionCard(
                            started = novelConversionStarted,
                            onClick = ::startNovelConversion,
                        )
                    }
                    item(key = "footer-space") { Spacer(Modifier.height(8.dp)) }
                }
            }
        }

        if (showExportDialog && recap != null && state.projectionStatus != "failed" && state.error.isBlank()) {
            RecapExportDialog(
                recap = recap,
                onDismiss = { showExportDialog = false },
                snackbarHostState = snackbarHostState,
            )
        }
    }
}

@Composable
private fun RecapHeader(recap: StoryRecapDto) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.defaultColors(
            color = COUITheme.colorScheme.containerThemeHalftone,
        ),
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = recap.title.ifBlank { "未命名章节" },
                style = COUITheme.textStyles.displayXS,
                fontWeight = FontWeight.Bold,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = recap.summary,
                style = COUITheme.textStyles.bodyXL,
                color = COUITheme.colorScheme.labelPrimary,
                maxLines = 6,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = listOfNotNull(
                recap.timeHint.takeIf(String::isNotBlank),
                recap.location.takeIf(String::isNotBlank),
                recap.atmosphere.takeIf(String::isNotBlank),
            )
            if (meta.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    meta.forEach { item ->
                        TagView(
                            text = item,
                            colors = TagViewDefaults.tagViewColors(
                                containerColor = COUITheme.colorScheme.cardBackground,
                                contentColor = COUITheme.colorScheme.labelPrimary,
                            ),
                        )
                    }
                }
            }
            HorizontalDivider()
            Text(
                text = listOfNotNull(
                    "${recap.eventCount} 个事件",
                    "${recap.chapterCount} 幕",
                    "${recap.unresolvedHookCount} 条伏笔",
                ).joinToString(" · "),
                style = COUITheme.textStyles.buttonS,
                color = COUITheme.colorScheme.labelPrimary,
            )
        }
    }
}

@Composable
private fun EventTimelineCard(events: List<StoryEventDto>) {
    RecapSectionCard(title = "近期事件") {
        events.forEachIndexed { index, event ->
            if (index > 0) HorizontalDivider()
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    event.title,
                    style = COUITheme.textStyles.bodyM,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                listOf(event.timeHint, event.location)
                    .filter(String::isNotBlank)
                    .takeIf { it.isNotEmpty() }
                    ?.let { meta ->
                        Text(
                            meta.joinToString(" · "),
                            style = COUITheme.textStyles.bodyXS,
                            color = COUITheme.colorScheme.labelSecondary,
                        )
                    }
                event.responses.forEach { response ->
                    Text(
                        "${response.speaker}：${response.message}",
                        style = COUITheme.textStyles.bodyXS,
                        color = COUITheme.colorScheme.labelSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun RelationChangesCard(relations: List<StoryRelationChangeDto>) {
    RecapSectionCard(title = "关系变化") {
        relations.forEachIndexed { index, relation ->
            if (index > 0) HorizontalDivider()
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    relation.label,
                    style = COUITheme.textStyles.bodyM,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val changes = relation.changes.joinToString(" · ") { change ->
                    "${change.label}${if (change.delta > 0) "+" else ""}${change.delta}"
                }
                if (changes.isNotBlank()) {
                    Text(changes, style = COUITheme.textStyles.buttonS, color = COUITheme.colorScheme.primary)
                }
                Text(
                    relation.reason,
                    style = COUITheme.textStyles.bodyXS,
                    color = COUITheme.colorScheme.labelSecondary,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun CharacterArcsCard(arcs: List<StoryCharacterArcDto>) {
    RecapSectionCard(title = "人物状态") {
        arcs.forEachIndexed { index, arc ->
            if (index > 0) HorizontalDivider()
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    arc.name,
                    style = COUITheme.textStyles.bodyM,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    arc.growthSummary,
                    style = COUITheme.textStyles.bodyXS,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
                arc.current.values
                    .filter(String::isNotBlank)
                    .takeIf { it.isNotEmpty() }
                    ?.let { current ->
                        Text(
                            current.joinToString(" · "),
                            style = COUITheme.textStyles.bodyXS,
                            color = COUITheme.colorScheme.labelSecondary,
                        )
                    }
            }
        }
    }
}

@Composable
private fun QuoteCard(quotes: List<StoryQuoteDto>) {
    RecapSectionCard(title = "片段") {
        quotes.forEachIndexed { index, quote ->
            if (index > 0) HorizontalDivider()
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Text(
                    text = quote.speaker,
                    style = COUITheme.textStyles.buttonM,
                    color = COUITheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = quote.message,
                    modifier = Modifier.weight(1f),
                    style = COUITheme.textStyles.bodyM,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun HooksCard(hooks: List<String>) {
    RecapSectionCard(title = "待续伏笔") {
        hooks.forEach { hook ->
            Text(
                text = "· $hook",
                style = COUITheme.textStyles.bodyM,
            )
        }
    }
}

@Composable
private fun NovelConversionCard(
    started: Boolean,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(AppDimens.cardPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = if (started) "小说生成已在后台开始" else "生成本章小说",
                style = COUITheme.textStyles.headlineXS,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = if (started) {
                    "完成后会通过通知提醒你。"
                } else {
                    "把这段对话改写成连贯的小说章节，至少需要 6 轮有效对话。"
                },
                style = COUITheme.textStyles.bodyXS,
                color = COUITheme.colorScheme.labelSecondary,
            )
            if (!started) {
                Button(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
                    Text("开始生成")
                }
            }
        }
    }
}

@Composable
private fun NextHintCard(nextHint: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.defaultColors(
            color = COUITheme.colorScheme.containerThemeHalftone,
        ),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "下一拍",
                style = COUITheme.textStyles.bodyM,
                fontWeight = FontWeight.SemiBold,
                color = COUITheme.colorScheme.labelPrimary,
            )
            Text(
                text = nextHint,
                style = COUITheme.textStyles.bodyM,
                color = COUITheme.colorScheme.labelPrimary,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun RecapSectionCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(AppDimens.cardPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = title,
                style = COUITheme.textStyles.headlineXS,
                fontWeight = FontWeight.SemiBold,
            )
            content()
        }
    }
}

@Composable
private fun EmptyRecap(modifier: Modifier = Modifier) {
    EmptyState(
        title = "这局还没有足够剧情",
        subtitle = "继续聊几轮后，再回来生成剧情复盘。",
        sizeType = EmptyStateSizeType.Small,
        modifier = modifier.padding(24.dp),
    )
}

@Composable
private fun RecapLoadError(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.padding(AppDimens.screenPadding), contentAlignment = Alignment.Center) {
        CouiNoticeBanner(
            message = message,
            tone = CouiNoticeTone.Error,
            icon = COUIIcons.Report,
            actionText = "重新载入",
            onAction = onRetry,
        )
    }
}

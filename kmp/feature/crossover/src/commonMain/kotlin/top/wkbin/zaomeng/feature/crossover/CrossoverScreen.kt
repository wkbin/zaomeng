package top.wkbin.zaomeng.feature.crossover

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.suqi8.coui.kmp.basic.Button
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.Chip
import io.github.suqi8.coui.kmp.basic.CircularProgressIndicator
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.LinearProgressIndicator
import io.github.suqi8.coui.kmp.basic.ProgressIndicatorDefaults
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Info
import io.github.suqi8.coui.kmp.icon.extended.Report
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.theme.COUITheme
import top.wkbin.zaomeng.ui.coui.CouiBottomBar
import top.wkbin.zaomeng.ui.coui.CouiNoticeBanner
import top.wkbin.zaomeng.ui.coui.CouiNoticeTone
import top.wkbin.zaomeng.ui.coui.CouiPageList
import top.wkbin.zaomeng.ui.coui.CouiPageScaffold
import top.wkbin.zaomeng.ui.coui.CouiTextField
import top.wkbin.zaomeng.ui.coui.CouiTopBarStyle
import top.wkbin.zaomeng.ui.coui.isWideWindow
import top.wkbin.zaomeng.ui.theme.AppDimens

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CrossoverScreen(
    viewModel: CrossoverViewModel,
    showBackButton: Boolean = true,
    onBack: () -> Unit,
    onCreated: (String) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.createdRunId) {
        if (state.createdRunId.isNotBlank()) {
            val runId = state.createdRunId
            viewModel.consumeCreatedRun()
            onCreated(runId)
        }
    }
    val canCreate = !state.creating &&
        state.title.isNotBlank() &&
        state.selected.size in 2..CROSSOVER_MAX_PARTICIPANTS &&
        state.selected.map { it.runId }.distinct().size >= 2

    CouiPageScaffold(
        title = "跨书卷共演 Beta",
        topBarStyle = CouiTopBarStyle.Small,
        modifier = Modifier.imePadding(),
        onBack = if (showBackButton) onBack else null,
        wide = isWideWindow(),
        bottomBar = {
            CouiBottomBar {
                if (state.error.isNotBlank()) {
                    CouiNoticeBanner(
                        message = state.error,
                        tone = CouiNoticeTone.Error,
                        icon = COUIIcons.Report,
                    )
                    Spacer(Modifier.height(10.dp))
                }
                Button(
                    onClick = viewModel::create,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = canCreate,
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) {
                    if (state.creating) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            size = 18.dp,
                            strokeWidth = 2.dp,
                            colors = ProgressIndicatorDefaults.loadingViewColors(
                                foregroundColor = COUITheme.colorScheme.onPrimary,
                            ),
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(if (state.creating) "正在创建独立空间..." else "创建共演空间")
                }
            }
        },
    ) { scope ->
        CouiPageList(
            scope = scope,
            verticalArrangement = Arrangement.spacedBy(AppDimens.itemSpacing),
        ) {
            item(key = "beta_notice") {
                CouiNoticeBanner(
                    title = "测试功能 · 结果可能不稳定",
                    message = "人物表现、世界设定和关系演化仍可能偏离预期。创建时只复制人物资料快照，共演产生的聊天、记忆、关系和修正不会写回任何原书卷。",
                    tone = CouiNoticeTone.Accent,
                    icon = COUIIcons.Info,
                    modifier = Modifier.padding(horizontal = AppDimens.screenPadding),
                )
            }
            item(key = "space_settings") {
                PreferenceCategory(title = "空间设置")
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AppDimens.screenPadding),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(AppDimens.cardPadding),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CouiTextField(
                            value = state.title,
                            onValueChange = viewModel::updateTitle,
                            modifier = Modifier.fillMaxWidth(),
                            label = "共演空间名称",
                            singleLine = true,
                        )
                        CouiTextField(
                            value = state.worldSetting,
                            onValueChange = viewModel::updateWorldSetting,
                            modifier = Modifier.fillMaxWidth(),
                            label = "独立世界设定（可选）",
                            singleLine = false,
                            minLines = 3,
                            maxLines = 6,
                        )
                    }
                }
            }
            item(key = "pick_header") {
                PreferenceCategory(title = "选择人物（至少来自 2 本书卷 · ${state.selected.size}/$CROSSOVER_MAX_PARTICIPANTS）")
            }
            if (state.loading) {
                item(key = "loading_runs") {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = AppDimens.screenPadding),
                    )
                }
            } else if (state.runs.size < 2) {
                item(key = "insufficient_runs") {
                    CouiNoticeBanner(
                        title = "暂时无法创建共演空间",
                        message = "至少需要完成 2 本书的人物蒸馏，才能选择不同书卷的人物进行共演。",
                        tone = CouiNoticeTone.Accent,
                        modifier = Modifier.padding(horizontal = AppDimens.screenPadding),
                    )
                }
            }
            items(state.runs, key = { it.runId }) { run ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AppDimens.screenPadding),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(AppDimens.cardPadding),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            run.title,
                            style = COUITheme.textStyles.headlineXS,
                            fontWeight = FontWeight.SemiBold,
                            color = COUITheme.colorScheme.labelPrimary,
                        )
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            run.availableCharacters.forEach { character ->
                                val choice = CrossoverChoice(run.runId, run.title, character)
                                val checked = state.selected.any {
                                    it.runId == run.runId && it.character == character
                                }
                                val enabled = !state.creating &&
                                    (checked || state.selected.size < CROSSOVER_MAX_PARTICIPANTS)
                                Chip(
                                    selected = checked,
                                    onClick = { viewModel.toggle(choice) },
                                    enabled = enabled,
                                    label = character,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

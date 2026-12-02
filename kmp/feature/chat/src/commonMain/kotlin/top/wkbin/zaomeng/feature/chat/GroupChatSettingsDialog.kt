package top.wkbin.zaomeng.feature.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.Chip
import io.github.suqi8.coui.kmp.basic.Switch
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import top.wkbin.zaomeng.data.api.GroupActivationStrategy
import top.wkbin.zaomeng.data.api.GroupChatSettingsDto
import top.wkbin.zaomeng.ui.coui.CouiAlertDialog
import kotlin.math.abs

private val strategyMeta = listOf(
    Triple(GroupActivationStrategy.Natural, "自然顺序", "优先响应被 @ 点名、提及与高健谈度角色。"),
    Triple(GroupActivationStrategy.List, "列表顺序", "按参与者列表顺位依次排班回应。"),
    Triple(GroupActivationStrategy.Pooled, "池化轮转", "自上次用户输入后尚未发言的角色优先。"),
    Triple(GroupActivationStrategy.Manual, "手动点名", "仅被 @ 点名的角色回复，未点名时由 1 人简短接话。"),
)

private val talkativenessPresets = listOf(
    0.2 to "低 (0.2)",
    0.5 to "中 (0.5)",
    0.8 to "高 (0.8)",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GroupChatSettingsDialog(
    participants: List<String>,
    controlledCharacter: String,
    current: GroupChatSettingsDto,
    currentMuted: List<String>,
    saving: Boolean,
    error: String,
    onSave: (GroupChatSettingsDto) -> Unit,
    onDismiss: () -> Unit,
) {
    val baselineMuted = (currentMuted + current.mutedCharacters).distinct()
    var strategy by remember(current) { mutableStateOf(current.activationStrategy) }
    var allowSelf by remember(current) { mutableStateOf(current.allowSelfResponses) }
    var muted by remember(current, currentMuted) { mutableStateOf(baselineMuted.toSet()) }
    var talkativeness by remember(current) { mutableStateOf(current.talkativeness) }

    val draft = GroupChatSettingsDto(
        activationStrategy = strategy,
        allowSelfResponses = allowSelf,
        mutedCharacters = participants.filter { it in muted },
        talkativeness = talkativeness,
    )
    val initialNormalized = current.copy(mutedCharacters = participants.filter { it in baselineMuted })
    val changed = draft != initialNormalized

    CouiAlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = "群聊发言调度",
        confirmText = if (saving) "正在保存…" else "保存",
        confirmEnabled = !saving && changed,
        onConfirm = { onSave(draft) },
        dismissText = "取消",
        onDismiss = { if (!saving) onDismiss() },
        body = {
            Column(
                modifier = Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("发言策略", style = COUITheme.textStyles.bodyXS, color = COUITheme.colorScheme.labelSecondary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    strategyMeta.forEach { (option, label, _) ->
                        Chip(
                            selected = strategy == option,
                            onClick = { strategy = option },
                            label = label,
                            enabled = !saving,
                        )
                    }
                }
                Text(
                    strategyMeta.first { it.first == strategy }.third,
                    style = COUITheme.textStyles.bodyXS,
                    color = COUITheme.colorScheme.labelSecondary,
                )
                SwitchPreference(
                    title = "允许同一角色连续发言",
                    summary = "开启后不跳过上一条刚回复的角色",
                    checked = allowSelf,
                    enabled = !saving,
                    onCheckedChange = { allowSelf = it },
                )
                Text("成员状态与健谈度", style = COUITheme.textStyles.bodyXS, color = COUITheme.colorScheme.labelSecondary)
                participants.filter { it.isNotBlank() && it != controlledCharacter }.forEach { name ->
                    val isMuted = name in muted
                    val currentTalk = talkativeness[name] ?: GroupChatSettingsDto.TALKATIVENESS_DEFAULT
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(name, style = COUITheme.textStyles.buttonM)
                                    Text(
                                        if (isMuted) "已静音（不参与响应）" else "参与对话",
                                        style = COUITheme.textStyles.bodyXS,
                                        color = COUITheme.colorScheme.labelSecondary,
                                    )
                                }
                                Switch(
                                    checked = !isMuted,
                                    onCheckedChange = { active ->
                                        muted = if (active) muted - name else muted + name
                                    },
                                    enabled = !saving,
                                )
                            }
                            if (!isMuted && strategy == GroupActivationStrategy.Natural) {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    talkativenessPresets.forEach { (value, label) ->
                                        Chip(
                                            selected = abs(currentTalk - value) < 0.05,
                                            onClick = { talkativeness = talkativeness + (name to value) },
                                            label = label,
                                            enabled = !saving,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                if (error.isNotBlank()) {
                    Text(error, color = COUITheme.colorScheme.error, style = COUITheme.textStyles.bodyXS)
                }
            }
        },
    )
}

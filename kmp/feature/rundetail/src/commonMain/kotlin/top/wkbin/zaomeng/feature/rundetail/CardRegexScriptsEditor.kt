package top.wkbin.zaomeng.feature.rundetail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.Chip
import io.github.suqi8.coui.kmp.basic.Switch
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.basic.TextField
import io.github.suqi8.coui.kmp.basic.TextFieldMode
import io.github.suqi8.coui.kmp.theme.COUITheme
import top.wkbin.zaomeng.data.api.MAX_REGEX_FIND_LENGTH
import top.wkbin.zaomeng.data.api.MAX_REGEX_REPLACE_LENGTH
import top.wkbin.zaomeng.data.api.MAX_REGEX_SCRIPTS_PER_CARD
import top.wkbin.zaomeng.data.api.MAX_REGEX_SCRIPT_NAME_LENGTH
import top.wkbin.zaomeng.data.api.SillyTavernCardMetadataDto
import top.wkbin.zaomeng.data.api.SillyTavernRegexPlacement
import top.wkbin.zaomeng.data.api.SillyTavernRegexScriptDto
import top.wkbin.zaomeng.data.api.SillyTavernRegexSubstitute
import top.wkbin.zaomeng.data.api.UpdateSillyTavernCardMetadataRequest
import top.wkbin.zaomeng.data.api.isValidSillyTavernRegexPattern
import top.wkbin.zaomeng.ui.coui.CouiAlertDialog

private enum class RegexDisplayMode(val label: String) {
    MarkdownOnly("仅界面显示"),
    PromptOnly("仅提示词"),
    Permanent("永久改写"),
}

private val placementOptions = listOf(
    SillyTavernRegexPlacement.USER_INPUT to "用户输入",
    SillyTavernRegexPlacement.AI_OUTPUT to "AI 输出",
    SillyTavernRegexPlacement.WORLD_INFO to "世界书",
    SillyTavernRegexPlacement.REASONING to "内心独白",
)

@Composable
internal fun CardRegexScriptsEditor(
    metadata: SillyTavernCardMetadataDto,
    save: suspend (UpdateSillyTavernCardMetadataRequest) -> SillyTavernCardMetadataDto,
    onClose: (reload: Boolean) -> Unit,
) {
    val original = metadata.regexScripts
    var scripts by remember(metadata.revision) { mutableStateOf(original) }
    var editingIndex by rememberSaveable(metadata.revision) { mutableStateOf<Int?>(null) }

    CardMetadataSaveDialog(
        title = "角色卡正则脚本",
        saveLabel = "保存脚本",
        canSave = scripts != original,
        onSave = { save(UpdateSillyTavernCardMetadataRequest(metadata.revision, regexScripts = scripts)) },
        onClose = onClose,
    ) { enabled ->
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "共 ${scripts.size} 条 · 已启用 ${scripts.count { !it.disabled }} 条",
                style = COUITheme.textStyles.bodyXS,
                color = COUITheme.colorScheme.labelSecondary,
            )
            if (scripts.size < MAX_REGEX_SCRIPTS_PER_CARD) {
                TextButton(
                    text = "新增脚本",
                    onClick = { editingIndex = -1 },
                    enabled = enabled,
                    minWidth = 0.dp,
                )
            }
        }
        if (scripts.isEmpty()) {
            Text("尚未配置正则脚本。可添加用于清理标签、改写台词或格式化显示的规则。", style = COUITheme.textStyles.bodyM)
        } else {
            scripts.forEachIndexed { index, script ->
                RegexScriptRow(
                    script = script,
                    enabled = enabled,
                    onToggle = { checked ->
                        scripts = scripts.mapIndexed { idx, item ->
                            if (idx == index) item.copy(disabled = !checked) else item
                        }
                    },
                    onEdit = { editingIndex = index },
                    onDelete = {
                        scripts = scripts.filterIndexed { idx, _ -> idx != index }
                    },
                )
            }
        }
    }

    val targetIndex = editingIndex
    if (targetIndex != null) {
        val initial = if (targetIndex in scripts.indices) scripts[targetIndex] else {
            SillyTavernRegexScriptDto(placement = listOf(SillyTavernRegexPlacement.AI_OUTPUT))
        }
        RegexScriptItemDialog(
            initial = initial,
            isNew = targetIndex !in scripts.indices,
            onDismiss = { editingIndex = null },
            onSave = { updated ->
                scripts = if (targetIndex in scripts.indices) {
                    scripts.mapIndexed { idx, item -> if (idx == targetIndex) updated else item }
                } else {
                    scripts + updated
                }
                editingIndex = null
            },
        )
    }
}

@Composable
private fun RegexScriptRow(
    script: SillyTavernRegexScriptDto,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    script.scriptName.ifBlank { "未命名脚本" },
                    style = COUITheme.textStyles.buttonM,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Switch(
                    checked = !script.disabled,
                    onCheckedChange = onToggle,
                    enabled = enabled,
                )
            }
            val modeLabel = when {
                script.markdownOnly -> RegexDisplayMode.MarkdownOnly.label
                script.promptOnly -> RegexDisplayMode.PromptOnly.label
                else -> RegexDisplayMode.Permanent.label
            }
            val placements = script.placement.mapNotNull { code ->
                placementOptions.firstOrNull { it.first == code }?.second
            }.ifEmpty { listOf("未指定作用域") }
            Text(
                "$modeLabel · ${placements.joinToString(" / ")}",
                style = COUITheme.textStyles.bodyXS,
                color = COUITheme.colorScheme.labelSecondary,
            )
            Text(
                "${script.findRegex} -> ${script.replaceString.ifBlank { "<清空>" }}",
                style = COUITheme.textStyles.bodyXS,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(text = "编辑", onClick = onEdit, enabled = enabled, minWidth = 0.dp)
                TextButton(text = "删除", onClick = onDelete, enabled = enabled, minWidth = 0.dp)
            }
        }
    }
}

@Composable
private fun RegexScriptItemDialog(
    initial: SillyTavernRegexScriptDto,
    isNew: Boolean,
    onDismiss: () -> Unit,
    onSave: (SillyTavernRegexScriptDto) -> Unit,
) {
    var name by remember(initial) { mutableStateOf(initial.scriptName) }
    var findRegex by remember(initial) { mutableStateOf(initial.findRegex) }
    var replaceString by remember(initial) { mutableStateOf(initial.replaceString) }
    var placements by remember(initial) { mutableStateOf(initial.placement.toSet()) }
    var mode by remember(initial) {
        mutableStateOf(
            when {
                initial.markdownOnly -> RegexDisplayMode.MarkdownOnly
                initial.promptOnly -> RegexDisplayMode.PromptOnly
                else -> RegexDisplayMode.Permanent
            },
        )
    }

    val invalidName = name.trim().length > MAX_REGEX_SCRIPT_NAME_LENGTH || name.any(Char::isISOControl)
    val invalidPattern = findRegex.isBlank() ||
        findRegex.length > MAX_REGEX_FIND_LENGTH ||
        (initial.substituteRegex == SillyTavernRegexSubstitute.NONE && !isValidSillyTavernRegexPattern(findRegex))
    val invalidReplace = replaceString.length > MAX_REGEX_REPLACE_LENGTH
    val canConfirm = !invalidName && !invalidPattern && !invalidReplace && placements.isNotEmpty()

    CouiAlertDialog(
        onDismissRequest = onDismiss,
        title = if (isNew) "新增正则脚本" else "编辑正则脚本",
        dismissText = "取消",
        onDismiss = onDismiss,
        confirmText = "确定",
        confirmEnabled = canConfirm,
        onConfirm = {
            onSave(
                initial.copy(
                    scriptName = name.trim(),
                    findRegex = findRegex,
                    replaceString = replaceString,
                    placement = placements.toList(),
                    markdownOnly = mode == RegexDisplayMode.MarkdownOnly,
                    promptOnly = mode == RegexDisplayMode.PromptOnly,
                ),
            )
        },
        body = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("名称", style = COUITheme.textStyles.bodyXS)
                TextField(
                    value = name,
                    onValueChange = { name = it },
                    modifier = Modifier.fillMaxWidth(),
                    backgroundMode = TextFieldMode.Line,
                    singleLine = true,
                    isError = invalidName,
                )
                Text("查找正则（支持 /pattern/gi）", style = COUITheme.textStyles.bodyXS)
                TextField(
                    value = findRegex,
                    onValueChange = { findRegex = it },
                    modifier = Modifier.fillMaxWidth(),
                    backgroundMode = TextFieldMode.Line,
                    singleLine = false,
                    maxLines = 3,
                    isError = invalidPattern,
                )
                Text("替换为（可用 {{match}}、$1 或 $<group>）", style = COUITheme.textStyles.bodyXS)
                TextField(
                    value = replaceString,
                    onValueChange = { replaceString = it },
                    modifier = Modifier.fillMaxWidth(),
                    backgroundMode = TextFieldMode.Line,
                    singleLine = false,
                    maxLines = 3,
                    isError = invalidReplace,
                )
                Text("生效位置", style = COUITheme.textStyles.bodyXS)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    placementOptions.forEach { (code, label) ->
                        val selected = code in placements
                        Chip(
                            selected = selected,
                            onClick = { placements = if (selected) placements - code else placements + code },
                            label = label,
                        )
                    }
                }
                Text("作用范围", style = COUITheme.textStyles.bodyXS)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    RegexDisplayMode.entries.forEach { option ->
                        Chip(selected = mode == option, onClick = { mode = option }, label = option.label)
                    }
                }
            }
        },
    )
}

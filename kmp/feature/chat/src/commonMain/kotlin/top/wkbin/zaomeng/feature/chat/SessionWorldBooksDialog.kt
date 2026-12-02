package top.wkbin.zaomeng.feature.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.Chip
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.theme.COUITheme
import top.wkbin.zaomeng.data.api.GlobalWorldBookSummaryDto
import top.wkbin.zaomeng.data.api.SessionWorldBookBindingsDto
import top.wkbin.zaomeng.ui.coui.CouiAlertDialog

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SessionWorldBooksDialog(
    current: SessionWorldBookBindingsDto,
    globalBooks: List<GlobalWorldBookSummaryDto>,
    saving: Boolean,
    error: String,
    onSave: (SessionWorldBookBindingsDto) -> Unit,
    onDismiss: () -> Unit,
) {
    var chatBookId by remember(current) { mutableStateOf(current.chatWorldBookId) }
    var personaBookId by remember(current) { mutableStateOf(current.personaWorldBookId) }
    var disabledGlobalIds by remember(current) { mutableStateOf(current.disabledGlobalBookIds.toSet()) }

    val draft = SessionWorldBookBindingsDto(
        chatWorldBookId = chatBookId,
        personaWorldBookId = personaBookId,
        disabledGlobalBookIds = disabledGlobalIds.sorted(),
    )
    val initialNormalized = current.copy(disabledGlobalBookIds = current.disabledGlobalBookIds.distinct().sorted())
    val changed = draft != initialNormalized
    val enabledGlobalBooks = remember(globalBooks) { globalBooks.filter { it.globalEnabled } }

    CouiAlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = "会话世界书绑定",
        confirmText = if (saving) "正在保存…" else "保存",
        confirmEnabled = !saving && changed,
        onConfirm = { onSave(draft) },
        dismissText = "取消",
        onDismiss = { if (!saving) onDismiss() },
        body = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (error.isNotBlank()) {
                    Text(error, color = COUITheme.colorScheme.error)
                }
                Text(
                    "优先级顺序：会话世界书 > 人设世界书 > 角色卡 / 书卷世界书 > 全局启用槽位。",
                    style = COUITheme.textStyles.bodyXS,
                    color = COUITheme.colorScheme.labelSecondary,
                )
                if (globalBooks.isEmpty()) {
                    Text(
                        "全局世界书库暂无可选世界书。请先在书卷详情「世界书」中将世界书保存至全局库。",
                        style = COUITheme.textStyles.bodyS,
                    )
                } else {
                    Text(
                        "当前聊天专用（Chat Lore）",
                        style = COUITheme.textStyles.bodyXS,
                        color = COUITheme.colorScheme.labelSecondary,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Chip(
                            selected = chatBookId == null,
                            onClick = { chatBookId = null },
                            label = "不绑定",
                            enabled = !saving,
                        )
                        globalBooks.forEach { book ->
                            Chip(
                                selected = chatBookId == book.bookId,
                                onClick = { chatBookId = book.bookId },
                                label = book.name,
                                enabled = !saving,
                            )
                        }
                    }

                    Text(
                        "人设世界书覆盖（Persona Lore）",
                        style = COUITheme.textStyles.bodyXS,
                        color = COUITheme.colorScheme.labelSecondary,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Chip(
                            selected = personaBookId == null,
                            onClick = { personaBookId = null },
                            label = "跟随人设卡",
                            enabled = !saving,
                        )
                        globalBooks.forEach { book ->
                            Chip(
                                selected = personaBookId == book.bookId,
                                onClick = { personaBookId = book.bookId },
                                label = book.name,
                                enabled = !saving,
                            )
                        }
                    }

                    if (enabledGlobalBooks.isNotEmpty()) {
                        Text(
                            "本会话启用的全局世界书槽位",
                            style = COUITheme.textStyles.bodyXS,
                            color = COUITheme.colorScheme.labelSecondary,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            enabledGlobalBooks.forEach { book ->
                                val active = book.bookId !in disabledGlobalIds
                                Chip(
                                    selected = active,
                                    onClick = {
                                        disabledGlobalIds = if (active) {
                                            disabledGlobalIds + book.bookId
                                        } else {
                                            disabledGlobalIds - book.bookId
                                        }
                                    },
                                    label = book.name,
                                    enabled = !saving,
                                )
                            }
                        }
                    }
                }
            }
        },
    )
}

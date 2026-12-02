package top.wkbin.zaomeng.feature.rundetail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.Chip
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.theme.COUITheme
import top.wkbin.zaomeng.data.api.GlobalWorldBookSummaryDto
import top.wkbin.zaomeng.ui.coui.CouiAlertDialog

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WorldBookBindingsDialog(
    globalBooks: List<GlobalWorldBookSummaryDto>,
    boundBookIds: List<String>,
    busy: Boolean,
    error: String,
    onToggleGlobal: (String, Boolean) -> Unit,
    onToggleRunBinding: (String) -> Unit,
    onDeleteGlobal: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    CouiAlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = "全局世界书与书卷绑定",
        confirmText = "关闭",
        confirmEnabled = !busy,
        onConfirm = onDismiss,
        body = {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (error.isNotBlank()) {
                    item { Text(error, color = COUITheme.colorScheme.error) }
                }
                item {
                    Text(
                        "开启「全局启用」会对所有会话生效（可在会话工具中单独屏蔽）；开启「绑定本书卷」仅对该书卷生效。",
                        style = COUITheme.textStyles.bodyXS,
                        color = COUITheme.colorScheme.labelSecondary,
                    )
                }
                if (globalBooks.isEmpty()) {
                    item {
                        Text(
                            "全局世界书库暂无世界书。可在世界书页面右上角菜单将当前世界书保存至全局库。",
                            style = COUITheme.textStyles.bodyS,
                        )
                    }
                }
                items(globalBooks, key = { it.bookId }) { book ->
                    val bound = book.bookId in boundBookIds
                    Card(Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(book.name, style = COUITheme.textStyles.buttonM)
                            Text(
                                buildString {
                                    append("共 ${book.entryCount} 条（启用 ${book.enabledEntryCount} 条）")
                                    if (book.recursionEnabled) append(" · 可递归")
                                },
                                style = COUITheme.textStyles.bodyXS,
                                color = COUITheme.colorScheme.labelSecondary,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Chip(
                                    selected = book.globalEnabled,
                                    onClick = { onToggleGlobal(book.bookId, !book.globalEnabled) },
                                    label = "全局启用",
                                    enabled = !busy,
                                )
                                Chip(
                                    selected = bound,
                                    onClick = { onToggleRunBinding(book.bookId) },
                                    label = "绑定本书卷",
                                    enabled = !busy,
                                )
                                TextButton(
                                    text = "删除",
                                    onClick = { onDeleteGlobal(book.bookId) },
                                    enabled = !busy,
                                    minWidth = 0.dp,
                                    colors = ButtonDefaults.textButtonColors(textColor = COUITheme.colorScheme.error),
                                )
                            }
                        }
                    }
                }
            }
        },
    )
}

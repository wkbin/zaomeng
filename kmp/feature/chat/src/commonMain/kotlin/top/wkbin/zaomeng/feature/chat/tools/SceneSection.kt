package top.wkbin.zaomeng.feature.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.Button
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.TagView
import io.github.suqi8.coui.kmp.basic.TagViewDefaults
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.theme.COUITheme
import top.wkbin.zaomeng.data.api.ReusableCardDto
import top.wkbin.zaomeng.feature.chat.insights.*

@Composable
internal fun SceneRow(
    card: ReusableCardDto,
    recommended: Boolean,
    enabled: Boolean,
    transition: String,
    onSwitch: (String, String, Boolean) -> Unit,
) {
    val title = card.preview.stringValue("title").ifBlank { card.fields.stringValue("title") }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title.ifBlank { "未命名场景" }, fontWeight = FontWeight.Medium)
                val subtitle = listOf(card.preview.stringValue("location"), card.preview.stringValue("atmosphere"))
                    .filter(String::isNotBlank).joinToString(" · ")
                if (subtitle.isNotBlank()) {
                    Text(
                        subtitle,
                        style = COUITheme.textStyles.bodyXS,
                        color = COUITheme.colorScheme.labelSecondary,
                    )
                }
            }
            if (recommended) {
                TagView(
                    text = "推荐",
                    colors = TagViewDefaults.tagViewColors(
                        containerColor = COUITheme.colorScheme.containerThemeHalftone,
                        contentColor = COUITheme.colorScheme.primaryText,
                    ),
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(
                text = "切换",
                onClick = { onSwitch(card.cardId, transition, false) },
                modifier = Modifier.weight(1f),
                enabled = enabled,
            )
            Button(
                onClick = { onSwitch(card.cardId, transition, true) },
                modifier = Modifier.weight(1f),
                enabled = enabled,
                colors = ButtonDefaults.buttonColorsPrimary(),
            ) { Text("切换并续写") }
        }
    }
}

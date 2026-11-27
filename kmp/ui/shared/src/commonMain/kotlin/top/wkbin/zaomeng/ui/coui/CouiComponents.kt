package top.wkbin.zaomeng.ui.coui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.Button
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardDefaults
import io.github.suqi8.coui.kmp.basic.CircularProgressIndicator
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.theme.COUITheme
import top.wkbin.zaomeng.ui.theme.AppDimens

/** Semantic tone for [CouiNoticeBanner], mapped directly to COUI 17 container/content palette pairs. */
enum class CouiNoticeTone {
    Info,
    Accent,
    Warning,
    Error,
    Success,
}

@Composable
fun CouiNoticeTone.containerColor(): Color = when (this) {
    CouiNoticeTone.Info -> COUITheme.colorScheme.containerBlue
    CouiNoticeTone.Accent -> COUITheme.colorScheme.containerThemeHalftone
    CouiNoticeTone.Warning -> COUITheme.colorScheme.containerViolet
    CouiNoticeTone.Error -> COUITheme.colorScheme.containerRed
    CouiNoticeTone.Success -> COUITheme.colorScheme.containerGreen
}

@Composable
fun CouiNoticeTone.contentColor(): Color = when (this) {
    CouiNoticeTone.Info -> COUITheme.colorScheme.blue
    CouiNoticeTone.Accent -> COUITheme.colorScheme.primaryText
    CouiNoticeTone.Warning -> COUITheme.colorScheme.violet
    CouiNoticeTone.Error -> COUITheme.colorScheme.red
    CouiNoticeTone.Success -> COUITheme.colorScheme.green
}

/**
 * Unified COUI semantic banner / status card.
 *
 * Replaces ad-hoc error/info/warning cards across screens so every status surface uses the same
 * COUI container palette, corner radius, spacing, and action hierarchy.
 */
@Composable
fun CouiNoticeBanner(
    message: String,
    modifier: Modifier = Modifier,
    tone: CouiNoticeTone = CouiNoticeTone.Info,
    title: String? = null,
    icon: ImageVector? = null,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
    dismissText: String? = null,
    onDismiss: (() -> Unit)? = null,
    extraContent: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val containerColor = tone.containerColor()
    val accentColor = tone.contentColor()
    val bodyColor = if (tone == CouiNoticeTone.Error) COUITheme.colorScheme.red else COUITheme.colorScheme.labelPrimary
    Card(
        modifier = modifier.fillMaxWidth(),
        insideMargin = PaddingValues(0.dp),
        colors = CardDefaults.defaultColors(
            color = containerColor,
            contentColor = bodyColor,
        ),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(AppDimens.cardPadding),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = if (title == null && extraContent == null && onAction == null) {
                    Alignment.CenterVertically
                } else {
                    Alignment.Top
                },
            ) {
                if (icon != null) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.padding(top = if (title != null) 2.dp else 0.dp).size(20.dp),
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (!title.isNullOrBlank()) {
                        Text(
                            text = title,
                            style = COUITheme.textStyles.headlineXS,
                            fontWeight = FontWeight.SemiBold,
                            color = accentColor,
                        )
                    }
                    if (message.isNotBlank()) {
                        Text(
                            text = message,
                            style = COUITheme.textStyles.bodyM,
                            color = bodyColor,
                        )
                    }
                }
                if (onAction == null && onDismiss != null && dismissText != null && title == null && extraContent == null) {
                    TextButton(
                        text = dismissText,
                        onClick = onDismiss,
                        minWidth = 0.dp,
                        colors = ButtonDefaults.textButtonColors(textColor = accentColor),
                    )
                }
            }
            if (extraContent != null) {
                extraContent()
            }
            val showBottomActions = (actionText != null && onAction != null) ||
                (dismissText != null && onDismiss != null && (title != null || extraContent != null || onAction != null))
            if (showBottomActions) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (dismissText != null && onDismiss != null) {
                        TextButton(
                            text = dismissText,
                            onClick = onDismiss,
                            minWidth = 0.dp,
                            colors = ButtonDefaults.textButtonColors(textColor = accentColor),
                        )
                    }
                    if (actionText != null && onAction != null) {
                        Button(
                            onClick = onAction,
                            minWidth = 0.dp,
                            colors = ButtonDefaults.buttonColorsPrimary(),
                        ) {
                            Text(actionText, style = COUITheme.textStyles.buttonM)
                        }
                    }
                }
            }
        }
    }
}

/** Standard centered COUI loading indicator with primary and optional secondary labels. */
@Composable
fun CouiLoadingView(
    message: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    Box(
        modifier = modifier.fillMaxSize().padding(AppDimens.sectionSpacing),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(size = 40.dp)
            Spacer(Modifier.height(14.dp))
            Text(
                text = message,
                style = COUITheme.textStyles.bodyL,
                color = COUITheme.colorScheme.labelPrimary,
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = subtitle,
                    style = COUITheme.textStyles.bodyXS,
                    color = COUITheme.colorScheme.labelSecondary,
                )
            }
        }
    }
}

/** Standard action row for dialogs or forms that need balanced spacing. */
@Composable
fun CouiActionRow(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

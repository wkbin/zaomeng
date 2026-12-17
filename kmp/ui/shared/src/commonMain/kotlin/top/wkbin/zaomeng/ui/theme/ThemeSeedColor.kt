package top.wkbin.zaomeng.ui.theme

import androidx.compose.ui.graphics.Color
import io.github.suqi8.coui.kmp.theme.COUIThemeColor
import io.github.suqi8.coui.kmp.theme.COUIThemeColors

/** UI 可选主题种子色；持久化只存储其 ARGB 值。 */
enum class ThemeSeedColor(val argb: Long, val displayName: String) {
    DEFAULT(0L, "默认"),
    BLUE(0xFF1A73E8, "蓝"),
    SKY_BLUE(0xFF0099FF, "天蓝"),
    RED(0xFFEA4335, "红"),
    GREEN(0xFF34A853, "绿"),
    YELLOW(0xFFFFB300, "黄"),
    PURPLE(0xFF9333EA, "紫"),
    ORANGE(0xFFFB8C00, "橙"),
    TEAL(0xFF009688, "青"),
    PINK(0xFFE91E63, "粉"),
    BROWN(0xFF795548, "棕"),
    ;

    /** 静态主题使用 COUI 色系，动态主题使用已持久化的 ARGB 种子色。 */
    val couiThemeColor: COUIThemeColor
        get() = when (this) {
            DEFAULT -> COUIThemeColors.Blue
            BLUE -> COUIThemeColors.Blue
            SKY_BLUE -> COUIThemeColors.SkyBlueDefault
            RED -> COUIThemeColors.Red
            GREEN -> COUIThemeColors.Green
            YELLOW -> COUIThemeColors.Yellow
            ORANGE -> COUIThemeColors.Orange
            PURPLE, TEAL, PINK, BROWN -> COUIThemeColor.fromColor(Color(argb))
        }

    companion object {
        fun fromArgb(argb: Long): ThemeSeedColor? = entries.firstOrNull { it.argb == argb }
    }
}

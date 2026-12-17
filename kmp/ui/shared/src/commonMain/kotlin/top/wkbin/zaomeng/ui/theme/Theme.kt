package top.wkbin.zaomeng.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import io.github.suqi8.coui.kmp.effect.LocalCOUIMaterialEffectEnabled
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.theme.COUIThemeColor
import io.github.suqi8.coui.kmp.theme.ColorSchemeMode
import io.github.suqi8.coui.kmp.theme.DarkStyle
import io.github.suqi8.coui.kmp.theme.ThemeColorSpec
import io.github.suqi8.coui.kmp.theme.ThemeController
import io.github.suqi8.coui.kmp.theme.ThemePaletteStyle
import top.wkbin.zaomeng.data.preferences.DarkThemeStyle
import top.wkbin.zaomeng.data.preferences.DynamicColorSpec
import top.wkbin.zaomeng.data.preferences.DynamicPaletteStyle
import top.wkbin.zaomeng.data.preferences.ThemeMode

internal fun DarkThemeStyle.toCouiDarkStyle(): DarkStyle? = when (this) {
    DarkThemeStyle.SYSTEM -> null
    DarkThemeStyle.ENHANCED -> DarkStyle.Enhanced
    DarkThemeStyle.MEDIUM -> DarkStyle.Medium
    DarkThemeStyle.GENTLE -> DarkStyle.Gentle
}

internal fun DynamicPaletteStyle.toCouiPaletteStyle(): ThemePaletteStyle = when (this) {
    DynamicPaletteStyle.CONTENT -> ThemePaletteStyle.Content
    DynamicPaletteStyle.TONAL_SPOT -> ThemePaletteStyle.TonalSpot
    DynamicPaletteStyle.NEUTRAL -> ThemePaletteStyle.Neutral
    DynamicPaletteStyle.VIBRANT -> ThemePaletteStyle.Vibrant
    DynamicPaletteStyle.EXPRESSIVE -> ThemePaletteStyle.Expressive
    DynamicPaletteStyle.RAINBOW -> ThemePaletteStyle.Rainbow
    DynamicPaletteStyle.FRUIT_SALAD -> ThemePaletteStyle.FruitSalad
    DynamicPaletteStyle.MONOCHROME -> ThemePaletteStyle.Monochrome
    DynamicPaletteStyle.FIDELITY -> ThemePaletteStyle.Fidelity
}

internal fun DynamicColorSpec.toCouiColorSpec(): ThemeColorSpec = when (this) {
    DynamicColorSpec.SPEC_2021 -> ThemeColorSpec.Spec2021
    DynamicColorSpec.SPEC_2025 -> ThemeColorSpec.Spec2025
}

/** 应用外观偏好由 COUI 主题控制器解析，系统栏使用同一套色板。 */
@Composable
fun ZaomengTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    darkThemeStyle: DarkThemeStyle = DarkThemeStyle.SYSTEM,
    dynamicColorEnabled: Boolean = false,
    dynamicPaletteStyle: DynamicPaletteStyle = DynamicPaletteStyle.CONTENT,
    dynamicColorSpec: DynamicColorSpec = DynamicColorSpec.SPEC_2021,
    themeSeedColorArgb: Long = 0L,
    content: @Composable () -> Unit,
) {
    val controller = remember(
        themeMode,
        darkThemeStyle,
        dynamicColorEnabled,
        dynamicPaletteStyle,
        dynamicColorSpec,
        themeSeedColorArgb,
    ) {
        val keyColor = if (themeSeedColorArgb != 0L) Color(themeSeedColorArgb) else null
        ThemeController(
            colorSchemeMode = when {
                !dynamicColorEnabled -> when (themeMode) {
                    ThemeMode.SYSTEM -> ColorSchemeMode.System
                    ThemeMode.LIGHT -> ColorSchemeMode.Light
                    ThemeMode.DARK -> ColorSchemeMode.Dark
                }

                else -> when (themeMode) {
                    ThemeMode.SYSTEM -> ColorSchemeMode.MonetSystem
                    ThemeMode.LIGHT -> ColorSchemeMode.MonetLight
                    ThemeMode.DARK -> ColorSchemeMode.MonetDark
                }
            },
            keyColor = keyColor,
            colorSpec = dynamicColorSpec.toCouiColorSpec(),
            paletteStyle = dynamicPaletteStyle.toCouiPaletteStyle(),
            themeColor = keyColor?.takeUnless { dynamicColorEnabled }?.let {
                ThemeSeedColor.fromArgb(themeSeedColorArgb)?.couiThemeColor
                    ?: COUIThemeColor.fromColor(it)
            },
            darkStyle = darkThemeStyle.toCouiDarkStyle(),
        )
    }

    COUITheme(controller = controller) {
        val colors = COUITheme.colorScheme
        applySystemBars(colors.isDark, colors.backgroundWithCard)
        // 打开 COUI 17 的材质层：描边光、内阴影、触摸聚光。
        //
        // COUI 组件内部会用 isRuntimeShaderSupported() 自查能力，不支持的平台（Android 13 以下）
        // 自动退回无材质绘制，因此这里可以直接打开；项目 minSdk 24 不影响。
        // 背景模糊（backdrop blur）另需 coui-blur（要求 minSdk 33），未引入时 COUI 走不透明填充，
        // 需要通透感的悬浮层请用半透明底色（COUI 会自动叠加 ColorOS 的明暗混合层）。
        // COUI 2.3.0 的 COUITheme(controller) 已内置 LocalContentColor 与 PlatformBackProgressSource。
        CompositionLocalProvider(
            LocalCOUIMaterialEffectEnabled provides true,
            content = content,
        )
    }
}

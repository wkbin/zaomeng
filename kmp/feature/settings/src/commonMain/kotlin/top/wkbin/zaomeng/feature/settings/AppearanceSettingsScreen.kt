package top.wkbin.zaomeng.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.preference.ListPreference
import io.github.suqi8.coui.kmp.preference.ListPreferenceEntry
import io.github.suqi8.coui.kmp.preference.MarkPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.preference.SliderPreference
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.theme.DarkStyle
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import top.wkbin.zaomeng.data.preferences.AppPreferencesRepository
import top.wkbin.zaomeng.data.preferences.DarkThemeStyle
import top.wkbin.zaomeng.data.preferences.DynamicColorSpec
import top.wkbin.zaomeng.data.preferences.DynamicPaletteStyle
import top.wkbin.zaomeng.data.preferences.ThemeMode
import top.wkbin.zaomeng.data.preferences.UI_SCALE_DEFAULT
import top.wkbin.zaomeng.data.preferences.UI_SCALE_MAX
import top.wkbin.zaomeng.data.preferences.UI_SCALE_MIN
import top.wkbin.zaomeng.ui.coui.CouiPage
import top.wkbin.zaomeng.ui.coui.CouiTopBarStyle
import top.wkbin.zaomeng.ui.coui.isWideWindow
import top.wkbin.zaomeng.ui.theme.ThemeSeedColor

private val themeColorEntries = ThemeSeedColor.entries.map { ListPreferenceEntry(text = it.displayName) }

val ThemeMode.displayName: String
    get() = when (this) {
        ThemeMode.SYSTEM -> "跟随系统"
        ThemeMode.LIGHT -> "浅色模式"
        ThemeMode.DARK -> "深色模式"
    }

val DarkThemeStyle.displayName: String
    get() = when (this) {
        DarkThemeStyle.SYSTEM -> "跟随系统"
        DarkThemeStyle.ENHANCED -> "增强"
        DarkThemeStyle.MEDIUM -> "适中"
        DarkThemeStyle.GENTLE -> "柔和"
    }

private val darkThemeStyleEntries = DarkThemeStyle.entries.map { ListPreferenceEntry(text = it.displayName) }

val DynamicPaletteStyle.displayName: String
    get() = when (this) {
        DynamicPaletteStyle.CONTENT -> "内容"
        DynamicPaletteStyle.TONAL_SPOT -> "色调点"
        DynamicPaletteStyle.NEUTRAL -> "中性"
        DynamicPaletteStyle.VIBRANT -> "鲜艳"
        DynamicPaletteStyle.EXPRESSIVE -> "表现力"
        DynamicPaletteStyle.RAINBOW -> "彩虹"
        DynamicPaletteStyle.FRUIT_SALAD -> "果漾"
        DynamicPaletteStyle.MONOCHROME -> "单色"
        DynamicPaletteStyle.FIDELITY -> "保真"
    }

private val dynamicPaletteStyleEntries =
    DynamicPaletteStyle.entries.map { ListPreferenceEntry(text = it.displayName) }

val DynamicColorSpec.displayName: String
    get() = when (this) {
        DynamicColorSpec.SPEC_2021 -> "2021 规范"
        DynamicColorSpec.SPEC_2025 -> "2025 规范"
    }

private val dynamicColorSpecEntries =
    DynamicColorSpec.entries.map { ListPreferenceEntry(text = it.displayName) }

private fun DarkStyle.displayName(): String = when (this) {
    DarkStyle.Enhanced -> "增强"
    DarkStyle.Medium -> "适中"
    DarkStyle.Gentle -> "柔和"
}

@Composable
fun AppearanceSettingsScreen(
    onBack: () -> Unit,
    preferencesRepository: AppPreferencesRepository = koinInject(),
) {
    val themeMode by preferencesRepository.themeMode.collectAsStateWithLifecycle(ThemeMode.SYSTEM)
    val darkThemeStyle by preferencesRepository.darkThemeStyle.collectAsStateWithLifecycle(DarkThemeStyle.SYSTEM)
    val themeSeedColorArgb by preferencesRepository.themeSeedColorArgb.collectAsStateWithLifecycle(0L)
    val dynamicColorEnabled by preferencesRepository.dynamicColorEnabled.collectAsStateWithLifecycle(false)
    val dynamicPaletteStyle by preferencesRepository.dynamicPaletteStyle.collectAsStateWithLifecycle(
        DynamicPaletteStyle.CONTENT,
    )
    val dynamicColorSpec by preferencesRepository.dynamicColorSpec.collectAsStateWithLifecycle(
        DynamicColorSpec.SPEC_2021,
    )
    val uiScale by preferencesRepository.uiScale.collectAsStateWithLifecycle(UI_SCALE_DEFAULT)
    val systemDarkStyle = COUITheme.systemDarkStyle
    var uiScaleDraft by remember { mutableFloatStateOf(uiScale) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(uiScale) { uiScaleDraft = uiScale }

    CouiPage(
        title = "外观与主题",
        topBarStyle = CouiTopBarStyle.Small,
        onBack = onBack,
        wide = isWideWindow(),
    ) {
        item(key = "theme_mode") {
            PreferenceCategory(title = "主题模式")
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                CardListGroup {
                    ThemeMode.entries.forEach { mode ->
                        item(key = mode.name) {
                            MarkPreference(
                                title = mode.displayName,
                                summary = when (mode) {
                                    ThemeMode.SYSTEM -> "根据设备当前的系统外观自动切换。"
                                    ThemeMode.LIGHT -> "始终使用浅色界面。"
                                    ThemeMode.DARK -> "始终使用深色界面。"
                                },
                                checked = themeMode == mode,
                                onClick = { scope.launch { preferencesRepository.setThemeMode(mode) } },
                            )
                        }
                    }
                    if (themeMode != ThemeMode.LIGHT) {
                        item(key = "dark_theme_style") {
                            ListPreference(
                                title = "深色风格",
                                summary = when (darkThemeStyle) {
                                    DarkThemeStyle.SYSTEM -> if (systemDarkStyle != null) {
                                        "跟随系统（当前：${systemDarkStyle.displayName()}）"
                                    } else {
                                        "跟随系统，不支持时默认增强（纯黑背景）。"
                                    }
                                    DarkThemeStyle.ENHANCED -> "纯黑背景，对比度最高。"
                                    DarkThemeStyle.MEDIUM -> "深灰背景，层次更柔和。"
                                    DarkThemeStyle.GENTLE -> "浅灰背景，降低夜间眩光。"
                                },
                                entries = darkThemeStyleEntries,
                                selectedIndex = DarkThemeStyle.entries.indexOf(darkThemeStyle),
                                cancelButtonText = "取消",
                                onSelectedIndexChange = { index ->
                                    scope.launch {
                                        preferencesRepository.setDarkThemeStyle(DarkThemeStyle.entries[index])
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
        item(key = "seed_color") {
            PreferenceCategory(title = "配色")
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                CardListGroup {
                    item(key = "theme_seed_color") {
                        ListPreference(
                            title = "主题色",
                            entries = themeColorEntries,
                            selectedIndex = ThemeSeedColor.entries
                                .indexOfFirst { it.argb == themeSeedColorArgb }
                                .let { if (it >= 0) it else 0 },
                            cancelButtonText = "取消",
                            startAction = {
                                Box(Modifier.size(20.dp).background(COUITheme.colorScheme.primary, CircleShape))
                            },
                            onSelectedIndexChange = { index ->
                                scope.launch { preferencesRepository.setThemeSeedColor(ThemeSeedColor.entries[index].argb) }
                            },
                        )
                    }
                    item(key = "dynamic_color") {
                        SwitchPreference(
                            title = "动态取色",
                            summary = "使用主题色生成整套色板；选择默认色时优先跟随系统色板。",
                            checked = dynamicColorEnabled,
                            onCheckedChange = { enabled ->
                                scope.launch { preferencesRepository.setDynamicColorEnabled(enabled) }
                            },
                        )
                    }
                    if (dynamicColorEnabled) {
                        item(key = "dynamic_palette_style") {
                            ListPreference(
                                title = "调色板风格",
                                summary = when (dynamicPaletteStyle) {
                                    DynamicPaletteStyle.CONTENT -> "贴近种子色原色相，层次自然。"
                                    DynamicPaletteStyle.TONAL_SPOT -> "Material 默认平衡风格，支持 2025 规范。"
                                    DynamicPaletteStyle.NEUTRAL -> "低饱和中性风格，支持 2025 规范。"
                                    DynamicPaletteStyle.VIBRANT -> "高饱和明快风格，支持 2025 规范。"
                                    DynamicPaletteStyle.EXPRESSIVE -> "多色相富表现力风格，支持 2025 规范。"
                                    DynamicPaletteStyle.RAINBOW -> "丰富彩色点缀，适合高对比层次。"
                                    DynamicPaletteStyle.FRUIT_SALAD -> "清爽双色搭配，明快活泼。"
                                    DynamicPaletteStyle.MONOCHROME -> "极简灰度单色风格。"
                                    DynamicPaletteStyle.FIDELITY -> "高保真还原主题种子色。"
                                },
                                entries = dynamicPaletteStyleEntries,
                                selectedIndex = DynamicPaletteStyle.entries.indexOf(dynamicPaletteStyle),
                                cancelButtonText = "取消",
                                onSelectedIndexChange = { index ->
                                    scope.launch {
                                        preferencesRepository.setDynamicPaletteStyle(
                                            DynamicPaletteStyle.entries[index],
                                        )
                                    }
                                },
                            )
                        }
                        item(key = "dynamic_color_spec") {
                            ListPreference(
                                title = "色彩规范",
                                summary = when (dynamicColorSpec) {
                                    DynamicColorSpec.SPEC_2021 -> "经典 Material 3（2021）动态取色规范。"
                                    DynamicColorSpec.SPEC_2025 -> if (dynamicPaletteStyle.supportsSpec2025) {
                                        "新版 Material 3（2025）动态取色规范，色彩对比更鲜明。"
                                    } else {
                                        "2025 规范仅支持色调点、中性、鲜艳、表现力风格，当前将自动回退至 2021 规范。"
                                    }
                                },
                                entries = dynamicColorSpecEntries,
                                selectedIndex = DynamicColorSpec.entries.indexOf(dynamicColorSpec),
                                cancelButtonText = "取消",
                                onSelectedIndexChange = { index ->
                                    scope.launch {
                                        preferencesRepository.setDynamicColorSpec(
                                            DynamicColorSpec.entries[index],
                                        )
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
        item(key = "ui_scale") {
            PreferenceCategory(title = "界面缩放")
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                SliderPreference(
                    title = "界面大小",
                    summary = "拖动滑杆调整整个应用的界面大小，不影响系统设置。",
                    value = uiScaleDraft,
                    onValueChange = { uiScaleDraft = it },
                    onValueChangeFinished = {
                        scope.launch { preferencesRepository.setUiScale(uiScaleDraft) }
                    },
                    valueText = "${(uiScaleDraft * 100).toInt()}%",
                    valueRange = UI_SCALE_MIN..UI_SCALE_MAX,
                )
            }
        }
    }
}

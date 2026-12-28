package top.wkbin.zaomeng.app.shared

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.compose.koinInject
import top.wkbin.zaomeng.data.preferences.AppPreferencesRepository
import top.wkbin.zaomeng.data.preferences.DarkThemeStyle
import top.wkbin.zaomeng.data.preferences.DynamicColorSpec
import top.wkbin.zaomeng.data.preferences.DynamicPaletteStyle
import top.wkbin.zaomeng.data.preferences.UI_SCALE_DEFAULT
import top.wkbin.zaomeng.data.preferences.ThemeMode
import top.wkbin.zaomeng.data.update.AppUpdateUiState
import top.wkbin.zaomeng.navigation.ZaomengNavHost
import top.wkbin.zaomeng.ui.theme.ZaomengTheme
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import io.github.suqi8.coui.kmp.theme.COUITheme

/**
 * 跨平台共享 UI 入口：androidApp / desktopApp / iosApp 都渲染这个组合。
 * 更新检查/下载与深链属于平台能力，通过可选参数由平台入口注入（桌面/iOS 使用默认空实现）。
 */
@Composable
fun App(
    appUpdateState: AppUpdateUiState = AppUpdateUiState(),
    onCheckForAppUpdate: ((Boolean) -> Unit)? = null,
    onDownloadAppUpdate: () -> Unit = {},
    startupUpdateCheckDisabled: Boolean = false,
    onStartupUpdateCheckDisabledChange: (Boolean) -> Unit = {},
    launchChaptersRunId: String? = null,
    onChaptersLaunchConsumed: () -> Unit = {},
    /** 主题深浅变化回调（桌面端用于原生标题栏适配）。 */
    onThemeChanged: (Boolean) -> Unit = {},
    /** 平台入口在启动时同步读取的持久化主题，避免首帧闪主题；未提供时用默认值。 */
    initialThemeMode: ThemeMode = ThemeMode.SYSTEM,
    initialDarkThemeStyle: DarkThemeStyle = DarkThemeStyle.SYSTEM,
    initialThemeSeedColorArgb: Long = 0L,
    /** 启动时同步读取的持久化动态取色开关，避免首帧先按静态主题渲染。 */
    initialDynamicColorEnabled: Boolean = false,
    initialDynamicPaletteStyle: DynamicPaletteStyle = DynamicPaletteStyle.CONTENT,
    initialDynamicColorSpec: DynamicColorSpec = DynamicColorSpec.SPEC_2021,
    /** 平台入口在启动时同步读取的持久化界面缩放，避免首帧先按 100% 渲染。 */
    initialUiScale: Float = UI_SCALE_DEFAULT,
    /** Android 内置导航返回处理开关切换回调，由平台入口持久化。 */
    onBuiltInBackHandlingEnabledChange: (Boolean) -> Unit = {},
    /** 平台入口在启动时同步读取的内置导航返回处理开关。 */
    initialBuiltInBackHandlingEnabled: Boolean = true,
    /**
     * 渲染在主题作用域内、导航之外的全屏弹层（启动免责声明、更新提示等）。
     *
     * 使用 `CouiWindowAlertDialog` 渲染到独立窗口。
     */
    overlay: @Composable () -> Unit = {},
) {
    val preferencesRepository: AppPreferencesRepository = koinInject()
    val themeMode by preferencesRepository.themeMode.collectAsStateWithLifecycle(
        initialValue = initialThemeMode,
    )
    val darkThemeStyle by preferencesRepository.darkThemeStyle.collectAsStateWithLifecycle(
        initialValue = initialDarkThemeStyle,
    )
    val themeSeedColorArgb by preferencesRepository.themeSeedColorArgb.collectAsStateWithLifecycle(
        initialValue = initialThemeSeedColorArgb,
    )
    val dynamicColorEnabled by preferencesRepository.dynamicColorEnabled.collectAsStateWithLifecycle(
        initialValue = initialDynamicColorEnabled,
    )
    val dynamicPaletteStyle by preferencesRepository.dynamicPaletteStyle.collectAsStateWithLifecycle(
        initialValue = initialDynamicPaletteStyle,
    )
    val dynamicColorSpec by preferencesRepository.dynamicColorSpec.collectAsStateWithLifecycle(
        initialValue = initialDynamicColorSpec,
    )
    val uiScale by preferencesRepository.uiScale.collectAsStateWithLifecycle(
        initialValue = initialUiScale,
    )
    val builtInBackHandlingEnabled by preferencesRepository.builtInBackHandlingEnabled.collectAsStateWithLifecycle(
        initialValue = initialBuiltInBackHandlingEnabled,
    )
    // Density 同时影响 dp 和 sp，保留系统字体缩放比例。
    val baseDensity = LocalDensity.current
    val scaledDensity = remember(baseDensity, uiScale) {
        Density(
            density = baseDensity.density * uiScale,
            fontScale = baseDensity.fontScale,
        )
    }
    CompositionLocalProvider(LocalDensity provides scaledDensity) {
        ZaomengTheme(
            themeMode = themeMode,
            darkThemeStyle = darkThemeStyle,
            dynamicColorEnabled = dynamicColorEnabled,
            dynamicPaletteStyle = dynamicPaletteStyle,
            dynamicColorSpec = dynamicColorSpec,
            themeSeedColorArgb = themeSeedColorArgb,
        ) {
            val darkTheme = COUITheme.isDark
            LaunchedEffect(darkTheme) { onThemeChanged(darkTheme) }
            ZaomengNavHost(
                appUpdateState = appUpdateState,
                onCheckForAppUpdate = onCheckForAppUpdate,
                onDownloadAppUpdate = onDownloadAppUpdate,
                startupUpdateCheckDisabled = startupUpdateCheckDisabled,
                onStartupUpdateCheckDisabledChange = onStartupUpdateCheckDisabledChange,
                launchChaptersRunId = launchChaptersRunId,
                onChaptersLaunchConsumed = onChaptersLaunchConsumed,
                onBuiltInBackHandlingEnabledChange = onBuiltInBackHandlingEnabledChange,
                builtInBackHandlingEnabled = builtInBackHandlingEnabled,
            )
            overlay()
        }
    }
}

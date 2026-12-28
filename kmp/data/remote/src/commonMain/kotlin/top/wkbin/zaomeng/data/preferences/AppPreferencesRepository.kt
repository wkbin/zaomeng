package top.wkbin.zaomeng.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import okio.IOException

/** 消息字号连续缩放比例：1f 为标准大小。 */
const val CHAT_FONT_SCALE_MIN = 0.8f
const val CHAT_FONT_SCALE_MAX = 1.3f
const val CHAT_FONT_SCALE_DEFAULT = 1f

/** 全局界面缩放（参考 KernelSU pageScale）：1f 为标准大小。 */
const val UI_SCALE_MIN = 0.85f
const val UI_SCALE_MAX = 1.25f
const val UI_SCALE_DEFAULT = 1f

data class ChatDisplayPreferences(
    val fontSizeScale: Float = CHAT_FONT_SCALE_DEFAULT,
    val compactMode: Boolean = false,
    val showModelReasoning: Boolean = false,
    val backgroundImageUri: String = "",
    val backgroundOpacity: Float = 0.35f,
    val backgroundBlurRadius: Float = 0f,
    val ttsEnabled: Boolean = true,
    val ttsSpeechRate: Float = 1.0f,
    val ttsAutoPlayObserve: Boolean = false,
)

data class AppPreferences(
    val defaultCharacters: String = "",
    val autoDistill: Boolean = true,
    val restoreLastLocation: Boolean = true,
    val lastRunId: String = "",
    val lastSessionId: String = "",
    val chatDisplay: ChatDisplayPreferences = ChatDisplayPreferences(),
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val darkThemeStyle: DarkThemeStyle = DarkThemeStyle.SYSTEM,
    val themeSeedColorArgb: Long = 0L,
    val dynamicColorEnabled: Boolean = false,
    val dynamicPaletteStyle: DynamicPaletteStyle = DynamicPaletteStyle.CONTENT,
    val dynamicColorSpec: DynamicColorSpec = DynamicColorSpec.SPEC_2021,
    val uiScale: Float = UI_SCALE_DEFAULT,
    val builtInBackHandlingEnabled: Boolean = true,
    val ttsEnabled: Boolean = true,
    val ttsSpeechRate: Float = 1.0f,
    val ttsAutoPlayObserve: Boolean = false,
)

/** 跨平台偏好仓库：全部平台统一走官方 KMP DataStore（Preferences）。 */
class AppPreferencesRepository(
    private val dataStore: DataStore<Preferences>,
) {
    val preferences: Flow<AppPreferences> = dataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { values ->
            val ttsEnabled = values[KEY_TTS_ENABLED] ?: true
            val ttsSpeechRate = (values[KEY_TTS_SPEECH_RATE] ?: 1.0f).coerceIn(0.5f, 2.0f)
            val ttsAutoPlayObserve = values[KEY_TTS_AUTO_PLAY_OBSERVE] ?: false
            AppPreferences(
                defaultCharacters = values[KEY_DEFAULT_CHARACTERS].orEmpty(),
                autoDistill = values[KEY_AUTO_DISTILL] ?: true,
                restoreLastLocation = values[KEY_RESTORE_LAST_LOCATION] ?: true,
                lastRunId = values[KEY_LAST_RUN_ID].orEmpty(),
                lastSessionId = values[KEY_LAST_SESSION_ID].orEmpty(),
                chatDisplay = ChatDisplayPreferences(
                    fontSizeScale = chatFontScaleFrom(
                        values[KEY_CHAT_FONT_SCALE],
                        values[KEY_CHAT_FONT_SIZE],
                    ),
                    compactMode = values[KEY_CHAT_COMPACT_MODE] ?: false,
                    showModelReasoning = values[KEY_CHAT_SHOW_MODEL_REASONING] ?: false,
                    backgroundImageUri = values[KEY_CHAT_BACKGROUND_IMAGE_URI].orEmpty(),
                    backgroundOpacity = (values[KEY_CHAT_BACKGROUND_OPACITY] ?: 0.35f).coerceIn(0.1f, 1f),
                    backgroundBlurRadius = (values[KEY_CHAT_BACKGROUND_BLUR_RADIUS] ?: 0f).coerceIn(0f, 32f),
                    ttsEnabled = ttsEnabled,
                    ttsSpeechRate = ttsSpeechRate,
                    ttsAutoPlayObserve = ttsAutoPlayObserve,
                ),
                themeMode = ThemeMode.fromStorageValue(values[KEY_THEME_MODE]),
                darkThemeStyle = DarkThemeStyle.fromStorageValue(values[KEY_DARK_THEME_STYLE]),
                themeSeedColorArgb = values[KEY_THEME_SEED_COLOR] ?: 0L,
                dynamicColorEnabled = values[KEY_DYNAMIC_COLOR_ENABLED] ?: false,
                dynamicPaletteStyle = DynamicPaletteStyle.fromStorageValue(values[KEY_DYNAMIC_PALETTE_STYLE]),
                dynamicColorSpec = DynamicColorSpec.fromStorageValue(values[KEY_DYNAMIC_COLOR_SPEC]),
                uiScale = (values[KEY_UI_SCALE] ?: UI_SCALE_DEFAULT).coerceIn(UI_SCALE_MIN, UI_SCALE_MAX),
                // 历史返回手势开关在 UI 下线后统一重置为默认开启，避免旧 false 配置永久锁死内置返回处理。
                builtInBackHandlingEnabled = true,
                ttsEnabled = ttsEnabled,
                ttsSpeechRate = ttsSpeechRate,
                ttsAutoPlayObserve = ttsAutoPlayObserve,
            )
        }

    val chatDisplayPreferences: Flow<ChatDisplayPreferences> = preferences
        .map { it.chatDisplay }
        .distinctUntilChanged()

    val themeMode: Flow<ThemeMode> = preferences
        .map { it.themeMode }
        .distinctUntilChanged()

    val darkThemeStyle: Flow<DarkThemeStyle> = preferences
        .map { it.darkThemeStyle }
        .distinctUntilChanged()

    val themeSeedColorArgb: Flow<Long> = preferences
        .map { it.themeSeedColorArgb }
        .distinctUntilChanged()

    val dynamicColorEnabled: Flow<Boolean> = preferences
        .map { it.dynamicColorEnabled }
        .distinctUntilChanged()

    val dynamicPaletteStyle: Flow<DynamicPaletteStyle> = preferences
        .map { it.dynamicPaletteStyle }
        .distinctUntilChanged()

    val dynamicColorSpec: Flow<DynamicColorSpec> = preferences
        .map { it.dynamicColorSpec }
        .distinctUntilChanged()

    val uiScale: Flow<Float> = preferences
        .map { it.uiScale }
        .distinctUntilChanged()

    val builtInBackHandlingEnabled: Flow<Boolean> = preferences
        .map { it.builtInBackHandlingEnabled }
        .distinctUntilChanged()

    val ttsEnabled: Flow<Boolean> = preferences
        .map { it.ttsEnabled }
        .distinctUntilChanged()

    /**
     * 读取一次偏好快照。平台入口在 UI 组合前调用，先把持久化主题应用上，
     * 避免启动时先按默认主题渲染再跳变（参考 KernelSU 启动即读主题的做法）。
     */
    suspend fun currentPreferences(): AppPreferences = preferences.first()

    suspend fun saveImportDefaults(characters: String, autoDistill: Boolean) {
        dataStore.edit { values ->
            values[KEY_DEFAULT_CHARACTERS] = characters
            values[KEY_AUTO_DISTILL] = autoDistill
        }
    }

    suspend fun rememberRun(runId: String) {
        val normalizedRunId = runId.trim()
        dataStore.edit { values ->
            if (normalizedRunId.isBlank()) {
                values.remove(KEY_LAST_RUN_ID)
            } else {
                values[KEY_LAST_RUN_ID] = normalizedRunId
            }
            values.remove(KEY_LAST_SESSION_ID)
        }
    }

    suspend fun rememberSession(runId: String, sessionId: String) {
        val normalizedRunId = runId.trim()
        val normalizedSessionId = sessionId.trim()
        if (normalizedRunId.isBlank() || normalizedSessionId.isBlank()) return
        dataStore.edit { values ->
            values[KEY_LAST_RUN_ID] = normalizedRunId
            values[KEY_LAST_SESSION_ID] = normalizedSessionId
        }
    }

    suspend fun forgetRun(runId: String) {
        val normalizedRunId = runId.trim()
        dataStore.edit { values ->
            if (values[KEY_LAST_RUN_ID] == normalizedRunId) {
                values.remove(KEY_LAST_RUN_ID)
                values.remove(KEY_LAST_SESSION_ID)
            }
        }
    }

    suspend fun forgetSession(runId: String, sessionId: String) {
        val normalizedRunId = runId.trim()
        val normalizedSessionId = sessionId.trim()
        dataStore.edit { values ->
            if (
                values[KEY_LAST_RUN_ID] == normalizedRunId &&
                values[KEY_LAST_SESSION_ID] == normalizedSessionId
            ) {
                values.remove(KEY_LAST_SESSION_ID)
            }
        }
    }

    suspend fun setChatFontSize(scale: Float) {
        dataStore.edit { values ->
            values[KEY_CHAT_FONT_SCALE] = scale.coerceIn(CHAT_FONT_SCALE_MIN, CHAT_FONT_SCALE_MAX)
        }
    }

    suspend fun setCompactChatMode(enabled: Boolean) {
        dataStore.edit { values -> values[KEY_CHAT_COMPACT_MODE] = enabled }
    }

    suspend fun setShowModelReasoning(enabled: Boolean) {
        dataStore.edit { values -> values[KEY_CHAT_SHOW_MODEL_REASONING] = enabled }
    }

    suspend fun setChatBackgroundImageUri(uri: String) {
        dataStore.edit { values ->
            if (uri.isBlank()) values.remove(KEY_CHAT_BACKGROUND_IMAGE_URI)
            else values[KEY_CHAT_BACKGROUND_IMAGE_URI] = uri
        }
    }

    suspend fun setChatBackgroundOpacity(opacity: Float) {
        dataStore.edit { values ->
            values[KEY_CHAT_BACKGROUND_OPACITY] = opacity.coerceIn(0.1f, 1f)
        }
    }

    suspend fun setChatBackgroundBlurRadius(radius: Float) {
        dataStore.edit { values ->
            values[KEY_CHAT_BACKGROUND_BLUR_RADIUS] = radius.coerceIn(0f, 32f)
        }
    }

    suspend fun saveChatDisplayPreferences(preferences: ChatDisplayPreferences) {
        dataStore.edit { values ->
            values[KEY_CHAT_FONT_SCALE] = preferences.fontSizeScale
                .coerceIn(CHAT_FONT_SCALE_MIN, CHAT_FONT_SCALE_MAX)
            values[KEY_CHAT_COMPACT_MODE] = preferences.compactMode
            values[KEY_CHAT_SHOW_MODEL_REASONING] = preferences.showModelReasoning
            if (preferences.backgroundImageUri.isBlank()) values.remove(KEY_CHAT_BACKGROUND_IMAGE_URI)
            else values[KEY_CHAT_BACKGROUND_IMAGE_URI] = preferences.backgroundImageUri
            values[KEY_CHAT_BACKGROUND_OPACITY] = preferences.backgroundOpacity.coerceIn(0.1f, 1f)
            values[KEY_CHAT_BACKGROUND_BLUR_RADIUS] = preferences.backgroundBlurRadius.coerceIn(0f, 32f)
            values[KEY_TTS_ENABLED] = preferences.ttsEnabled
            values[KEY_TTS_SPEECH_RATE] = preferences.ttsSpeechRate.coerceIn(0.5f, 2.0f)
            values[KEY_TTS_AUTO_PLAY_OBSERVE] = preferences.ttsAutoPlayObserve
        }
    }

    suspend fun setRestoreLastLocation(enabled: Boolean) {
        dataStore.edit { values -> values[KEY_RESTORE_LAST_LOCATION] = enabled }
    }

    suspend fun setThemeMode(themeMode: ThemeMode) {
        dataStore.edit { values -> values[KEY_THEME_MODE] = themeMode.storageValue }
    }

    suspend fun setDarkThemeStyle(style: DarkThemeStyle) {
        dataStore.edit { values -> values[KEY_DARK_THEME_STYLE] = style.storageValue }
    }

    suspend fun setThemeSeedColor(argb: Long) {
        dataStore.edit { values ->
            if (argb == 0L) values.remove(KEY_THEME_SEED_COLOR)
            else values[KEY_THEME_SEED_COLOR] = argb
        }
    }

    suspend fun setDynamicColorEnabled(enabled: Boolean) {
        dataStore.edit { values -> values[KEY_DYNAMIC_COLOR_ENABLED] = enabled }
    }

    suspend fun setDynamicPaletteStyle(style: DynamicPaletteStyle) {
        dataStore.edit { values -> values[KEY_DYNAMIC_PALETTE_STYLE] = style.storageValue }
    }

    suspend fun setDynamicColorSpec(spec: DynamicColorSpec) {
        dataStore.edit { values -> values[KEY_DYNAMIC_COLOR_SPEC] = spec.storageValue }
    }

    suspend fun setUiScale(scale: Float) {
        dataStore.edit { values ->
            values[KEY_UI_SCALE] = scale.coerceIn(UI_SCALE_MIN, UI_SCALE_MAX)
        }
    }

    suspend fun setBuiltInBackHandlingEnabled(enabled: Boolean) {
        dataStore.edit { values ->
            values[KEY_BUILT_IN_BACK_HANDLING_ENABLED] = enabled
            values.remove(KEY_LEGACY_PREDICTIVE_BACK_ENABLED)
        }
    }

    suspend fun setTtsEnabled(enabled: Boolean) {
        dataStore.edit { values -> values[KEY_TTS_ENABLED] = enabled }
    }

    suspend fun setTtsSpeechRate(rate: Float) {
        dataStore.edit { values ->
            values[KEY_TTS_SPEECH_RATE] = rate.coerceIn(0.5f, 2.0f)
        }
    }

    suspend fun setTtsAutoPlayObserve(enabled: Boolean) {
        dataStore.edit { values -> values[KEY_TTS_AUTO_PLAY_OBSERVE] = enabled }
    }

    private companion object {
        val KEY_DEFAULT_CHARACTERS = stringPreferencesKey("default_characters")
        val KEY_AUTO_DISTILL = booleanPreferencesKey("auto_distill")
        val KEY_RESTORE_LAST_LOCATION = booleanPreferencesKey("restore_last_location")
        val KEY_LAST_RUN_ID = stringPreferencesKey("last_run_id")
        val KEY_LAST_SESSION_ID = stringPreferencesKey("last_session_id")
        val KEY_CHAT_FONT_SCALE = floatPreferencesKey("chat_font_scale")
        // 旧版枚举字号（small/standard/large）仅用于迁移读取
        val KEY_CHAT_FONT_SIZE = stringPreferencesKey("chat_font_size")
        val KEY_CHAT_COMPACT_MODE = booleanPreferencesKey("chat_compact_mode")
        val KEY_CHAT_SHOW_MODEL_REASONING = booleanPreferencesKey("chat_show_model_reasoning")
        val KEY_CHAT_BACKGROUND_IMAGE_URI = stringPreferencesKey("chat_background_image_uri")
        val KEY_CHAT_BACKGROUND_OPACITY = floatPreferencesKey("chat_background_opacity")
        val KEY_CHAT_BACKGROUND_BLUR_RADIUS = floatPreferencesKey("chat_background_blur_radius")
        val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        val KEY_DARK_THEME_STYLE = stringPreferencesKey("dark_theme_style")
        val KEY_THEME_SEED_COLOR = longPreferencesKey("theme_seed_color")
        val KEY_DYNAMIC_COLOR_ENABLED = booleanPreferencesKey("dynamic_color_enabled")
        val KEY_DYNAMIC_PALETTE_STYLE = stringPreferencesKey("dynamic_palette_style")
        val KEY_DYNAMIC_COLOR_SPEC = stringPreferencesKey("dynamic_color_spec")
        val KEY_UI_SCALE = floatPreferencesKey("ui_scale")
        val KEY_BUILT_IN_BACK_HANDLING_ENABLED = booleanPreferencesKey("built_in_back_handling_enabled")
        // 兼容旧版本曾用于控制系统预测返回的设置值。
        val KEY_LEGACY_PREDICTIVE_BACK_ENABLED = booleanPreferencesKey("predictive_back_enabled")
        val KEY_TTS_ENABLED = booleanPreferencesKey("tts_enabled")
        val KEY_TTS_SPEECH_RATE = floatPreferencesKey("tts_speech_rate")
        val KEY_TTS_AUTO_PLAY_OBSERVE = booleanPreferencesKey("tts_auto_play_observe")
    }
}

private fun chatFontScaleFrom(scale: Float?, legacy: String?): Float =
    (scale ?: legacyFontScale(legacy)).coerceIn(CHAT_FONT_SCALE_MIN, CHAT_FONT_SCALE_MAX)

private fun legacyFontScale(value: String?): Float = when (value) {
    "small" -> 0.9f
    "large" -> 1.15f
    else -> CHAT_FONT_SCALE_DEFAULT
}

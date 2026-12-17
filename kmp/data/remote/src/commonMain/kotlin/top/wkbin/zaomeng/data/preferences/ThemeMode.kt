package top.wkbin.zaomeng.data.preferences

/** 主题模式（跨平台共享）。动态取色由独立的 dynamicColorEnabled 开关控制。 */
enum class ThemeMode(val storageValue: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark"),
    ;

    companion object {
        fun fromStorageValue(value: String?): ThemeMode =
            entries.firstOrNull { it.storageValue == value } ?: SYSTEM
    }
}

/** 深色模式背景风格（对应 ColorOS 增强 / 适中 / 柔和；跨平台共享）。 */
enum class DarkThemeStyle(val storageValue: String) {
    SYSTEM("system"),
    ENHANCED("enhanced"),
    MEDIUM("medium"),
    GENTLE("gentle"),
    ;

    companion object {
        fun fromStorageValue(value: String?): DarkThemeStyle =
            entries.firstOrNull { it.storageValue == value } ?: SYSTEM
    }
}

/** 动态取色调色板风格（对应 COUI ThemePaletteStyle；跨平台共享）。 */
enum class DynamicPaletteStyle(val storageValue: String) {
    CONTENT("content"),
    TONAL_SPOT("tonal_spot"),
    NEUTRAL("neutral"),
    VIBRANT("vibrant"),
    EXPRESSIVE("expressive"),
    RAINBOW("rainbow"),
    FRUIT_SALAD("fruit_salad"),
    MONOCHROME("monochrome"),
    FIDELITY("fidelity"),
    ;

    /** 是否支持 Material 3 2025 色彩规范（与 COUI ThemeController 保持一致）。 */
    val supportsSpec2025: Boolean
        get() = this == TONAL_SPOT || this == NEUTRAL || this == VIBRANT || this == EXPRESSIVE

    companion object {
        fun fromStorageValue(value: String?): DynamicPaletteStyle =
            entries.firstOrNull { it.storageValue == value } ?: CONTENT
    }
}

/** 动态取色色彩规范（对应 COUI ThemeColorSpec；跨平台共享）。 */
enum class DynamicColorSpec(val storageValue: String) {
    SPEC_2021("spec_2021"),
    SPEC_2025("spec_2025"),
    ;

    companion object {
        fun fromStorageValue(value: String?): DynamicColorSpec =
            entries.firstOrNull { it.storageValue == value } ?: SPEC_2021
    }
}

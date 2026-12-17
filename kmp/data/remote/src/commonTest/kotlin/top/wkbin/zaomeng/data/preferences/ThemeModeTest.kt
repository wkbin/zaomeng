package top.wkbin.zaomeng.data.preferences

import kotlin.test.Test
import kotlin.test.assertEquals

class ThemeModeTest {
    @Test
    fun themeModeRoundTripAndFallback() {
        ThemeMode.entries.forEach { mode ->
            assertEquals(mode, ThemeMode.fromStorageValue(mode.storageValue))
        }
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromStorageValue(null))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromStorageValue("unknown"))
    }

    @Test
    fun darkThemeStyleRoundTripAndFallback() {
        DarkThemeStyle.entries.forEach { style ->
            assertEquals(style, DarkThemeStyle.fromStorageValue(style.storageValue))
        }
        assertEquals(DarkThemeStyle.SYSTEM, DarkThemeStyle.fromStorageValue(null))
        assertEquals(DarkThemeStyle.SYSTEM, DarkThemeStyle.fromStorageValue("unknown"))
    }

    @Test
    fun dynamicPaletteStyleRoundTripAndFallback() {
        DynamicPaletteStyle.entries.forEach { style ->
            assertEquals(style, DynamicPaletteStyle.fromStorageValue(style.storageValue))
        }
        assertEquals(DynamicPaletteStyle.CONTENT, DynamicPaletteStyle.fromStorageValue(null))
        assertEquals(DynamicPaletteStyle.CONTENT, DynamicPaletteStyle.fromStorageValue("unknown"))
    }

    @Test
    fun dynamicColorSpecRoundTripAndFallback() {
        DynamicColorSpec.entries.forEach { spec ->
            assertEquals(spec, DynamicColorSpec.fromStorageValue(spec.storageValue))
        }
        assertEquals(DynamicColorSpec.SPEC_2021, DynamicColorSpec.fromStorageValue(null))
        assertEquals(DynamicColorSpec.SPEC_2021, DynamicColorSpec.fromStorageValue("unknown"))
    }
}

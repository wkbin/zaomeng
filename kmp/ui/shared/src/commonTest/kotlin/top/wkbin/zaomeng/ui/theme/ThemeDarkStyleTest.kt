package top.wkbin.zaomeng.ui.theme

import io.github.suqi8.coui.kmp.theme.COUIThemeColors
import io.github.suqi8.coui.kmp.theme.DarkStyle
import io.github.suqi8.coui.kmp.theme.ThemeColorSpec
import io.github.suqi8.coui.kmp.theme.ThemePaletteStyle
import top.wkbin.zaomeng.data.preferences.DarkThemeStyle
import top.wkbin.zaomeng.data.preferences.DynamicColorSpec
import top.wkbin.zaomeng.data.preferences.DynamicPaletteStyle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ThemeDarkStyleTest {
    @Test
    fun mapsDarkThemeStyleToCouiDarkStyle() {
        assertNull(DarkThemeStyle.SYSTEM.toCouiDarkStyle())
        assertEquals(DarkStyle.Enhanced, DarkThemeStyle.ENHANCED.toCouiDarkStyle())
        assertEquals(DarkStyle.Medium, DarkThemeStyle.MEDIUM.toCouiDarkStyle())
        assertEquals(DarkStyle.Gentle, DarkThemeStyle.GENTLE.toCouiDarkStyle())
    }

    @Test
    fun mapsDynamicPaletteStyleAndColorSpec() {
        assertEquals(ThemePaletteStyle.Content, DynamicPaletteStyle.CONTENT.toCouiPaletteStyle())
        assertEquals(ThemePaletteStyle.TonalSpot, DynamicPaletteStyle.TONAL_SPOT.toCouiPaletteStyle())
        assertEquals(ThemePaletteStyle.Expressive, DynamicPaletteStyle.EXPRESSIVE.toCouiPaletteStyle())
        assertEquals(ThemePaletteStyle.Monochrome, DynamicPaletteStyle.MONOCHROME.toCouiPaletteStyle())
        assertEquals(ThemeColorSpec.Spec2021, DynamicColorSpec.SPEC_2021.toCouiColorSpec())
        assertEquals(ThemeColorSpec.Spec2025, DynamicColorSpec.SPEC_2025.toCouiColorSpec())
    }

    @Test
    fun mapsOfficialCouiThemeColors() {
        assertEquals(COUIThemeColors.SkyBlueDefault, ThemeSeedColor.SKY_BLUE.couiThemeColor)
        assertEquals(COUIThemeColors.Yellow, ThemeSeedColor.YELLOW.couiThemeColor)
    }
}

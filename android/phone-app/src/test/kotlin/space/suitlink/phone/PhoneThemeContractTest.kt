package space.suitlink.phone

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import space.suitlink.phone.ui.contrastRatio
import space.suitlink.phone.ui.hueDistance
import space.suitlink.phone.ui.hueOf
import space.suitlink.phone.ui.resolvePhoneThemeTokens
import space.suitlink.phone.ui.saturationOf
import space.suitlink.protocol.SuitLinkConfig
import space.suitlink.protocol.ThemePreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneThemeContractTest {

    private fun Color.toArgbLong(): Long = toArgb().toLong() and 0xFFFFFFFFL

    @Test
    fun all21PresetsProduceThemeMatchedColorSchemesWithAaContrast() {
        assertEquals(21, ThemePreset.entries.size)

        for (preset in ThemePreset.entries) {
            val tokens = resolvePhoneThemeTokens(SuitLinkConfig(themePreset = preset))
            val cs = tokens.colorScheme

            assertEquals(Color(preset.primaryHex), cs.primary)
            assertEquals(Color(preset.onPrimaryHex), cs.onPrimary)
            assertEquals(Color(preset.trackHex), cs.primaryContainer)
            assertEquals(Color(preset.heroHex), cs.onPrimaryContainer)
            assertEquals(Color(preset.secondaryHex), cs.secondary)
            assertEquals(Color(preset.onSecondaryHex), cs.onSecondary)
            assertEquals(Color(preset.phoneBackgroundHex), cs.background)
            assertEquals(Color(preset.heroHex), cs.onBackground)
            assertEquals(Color(preset.phoneSurfaceHex), cs.surface)
            assertEquals(Color(preset.heroHex), cs.onSurface)
            assertEquals(Color(preset.surfaceHex), cs.surfaceVariant)
            assertEquals(Color(preset.surfaceHex), cs.surfaceContainer)
            assertEquals(Color(preset.trackHex), cs.surfaceContainerHigh)
            assertEquals(Color(preset.textMutedHex), cs.onSurfaceVariant)
            assertEquals(Color(preset.dangerHex), cs.error)

            val onPrimaryRatio = contrastRatio(cs.onPrimary.toArgbLong(), cs.primary.toArgbLong())
            val onSecondaryRatio = contrastRatio(cs.onSecondary.toArgbLong(), cs.secondary.toArgbLong())
            val onBgRatio = contrastRatio(cs.onBackground.toArgbLong(), cs.background.toArgbLong())
            val onSurfaceRatio = contrastRatio(cs.onSurface.toArgbLong(), cs.surface.toArgbLong())
            val onContainerRatio = contrastRatio(cs.onPrimaryContainer.toArgbLong(), cs.primaryContainer.toArgbLong())
            val onErrorRatio = contrastRatio(cs.onError.toArgbLong(), cs.error.toArgbLong())

            assertTrue("${preset.name} onPrimary contrast $onPrimaryRatio < 4.5", onPrimaryRatio >= 4.5f)
            assertTrue("${preset.name} onSecondary contrast $onSecondaryRatio < 4.5", onSecondaryRatio >= 4.5f)
            assertTrue("${preset.name} onBackground contrast $onBgRatio < 4.5", onBgRatio >= 4.5f)
            assertTrue("${preset.name} onSurface contrast $onSurfaceRatio < 4.5", onSurfaceRatio >= 4.5f)
            assertTrue("${preset.name} onPrimaryContainer contrast $onContainerRatio < 4.5", onContainerRatio >= 4.5f)
            assertTrue("${preset.name} onError contrast $onErrorRatio < 4.5", onErrorRatio >= 4.5f)
        }
    }

    @Test
    fun warmAndExoticThemesDoNotLeakClassicCyanNeutrals() {
        val warmOrExotic = listOf(
            ThemePreset.SALVAGE_AMBER,
            ThemePreset.TACTICAL_CRIMSON,
            ThemePreset.ATELIER_PLATINUM,
            ThemePreset.AMETHYST_LATTICE,
            ThemePreset.CRIMSON_ASH,
        )
        for (preset in warmOrExotic) {
            val tokens = resolvePhoneThemeTokens(SuitLinkConfig(themePreset = preset))
            assertNotEquals(Color(0xFF050A0E), tokens.colorScheme.background)
            assertNotEquals(Color(0xFF071017), tokens.colorScheme.surface)
            assertNotEquals(Color(0xFFE6F4F8), tokens.colorScheme.onSurface)
            assertNotEquals(Color(0xFFB3CDD6), tokens.colorScheme.onSurfaceVariant)
            assertNotEquals(Color(0xFF00141A), tokens.colorScheme.onPrimary)
        }
    }

    @Test
    fun customAccentComputesLuminanceSafeOnPrimaryAndSaturationGatedCollisionGuard() {
        // Low-saturation custom accent (S < 0.25) must NOT shift semantic tokens
        val neutralSilver = 0xFFE2E8F0L
        assertTrue(saturationOf(neutralSilver) < 0.25f)
        val lowSatTokens = resolvePhoneThemeTokens(
            SuitLinkConfig(themePreset = ThemePreset.CLASSIC_CYAN, customAccentArgb = neutralSilver),
        )
        assertEquals(Color(ThemePreset.CLASSIC_CYAN.safeHex), lowSatTokens.safe)
        assertEquals(Color(ThemePreset.CLASSIC_CYAN.warningHex), lowSatTokens.warning)
        assertEquals(Color(ThemePreset.CLASSIC_CYAN.dangerHex), lowSatTokens.hazard)
        assertTrue(
            contrastRatio(lowSatTokens.colorScheme.onPrimary.toArgbLong(), neutralSilver) >= 4.5f,
        )

        // Deep saturated blue custom accent must flip onPrimary to high-contrast light ink (>= 4.5:1)
        val deepBlue = 0xFF1D4ED8L
        val deepBlueTokens = resolvePhoneThemeTokens(
            SuitLinkConfig(themePreset = ThemePreset.CLASSIC_CYAN, customAccentArgb = deepBlue),
        )
        assertTrue(
            contrastRatio(deepBlueTokens.colorScheme.onPrimary.toArgbLong(), deepBlue) >= 4.5f,
        )

        // High-saturation crimson accent colliding with Classic Cyan hazard (#FF5A5F) must shift hazard >= 25 deg
        val crimsonCustom = 0xFFFF3B30L
        assertTrue(saturationOf(crimsonCustom) >= 0.25f)
        val crimsonTokens = resolvePhoneThemeTokens(
            SuitLinkConfig(themePreset = ThemePreset.CLASSIC_CYAN, customAccentArgb = crimsonCustom),
        )
        val shiftedHazardArgb = crimsonTokens.hazard.toArgbLong()
        assertNotEquals(ThemePreset.CLASSIC_CYAN.dangerHex, shiftedHazardArgb)
        assertTrue(hueDistance(hueOf(crimsonCustom), hueOf(shiftedHazardArgb)) >= 25f)
        assertEquals(crimsonTokens.hazard, crimsonTokens.colorScheme.error)
        assertTrue(
            contrastRatio(crimsonTokens.colorScheme.onError.toArgbLong(), shiftedHazardArgb) >= 4.5f,
        )

        // High-saturation amber accent colliding with warning (#FF9500) must shift warning >= 25 deg
        val amberCustom = 0xFFFF9800L
        val amberTokens = resolvePhoneThemeTokens(
            SuitLinkConfig(themePreset = ThemePreset.CLASSIC_CYAN, customAccentArgb = amberCustom),
        )
        assertNotEquals(ThemePreset.CLASSIC_CYAN.warningHex, amberTokens.warning.toArgbLong())
        assertTrue(hueDistance(hueOf(amberCustom), hueOf(amberTokens.warning.toArgbLong())) >= 25f)

        // High-saturation emerald accent colliding with safe (#3EE8AC) must shift safe >= 25 deg
        val emeraldCustom = 0xFF34D399L
        val emeraldTokens = resolvePhoneThemeTokens(
            SuitLinkConfig(themePreset = ThemePreset.CLASSIC_CYAN, customAccentArgb = emeraldCustom),
        )
        assertNotEquals(ThemePreset.CLASSIC_CYAN.safeHex, emeraldTokens.safe.toArgbLong())
        assertTrue(hueDistance(hueOf(emeraldCustom), hueOf(emeraldTokens.safe.toArgbLong())) >= 25f)
    }
}

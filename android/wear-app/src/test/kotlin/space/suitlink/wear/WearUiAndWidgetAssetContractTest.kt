package space.suitlink.wear

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import space.suitlink.protocol.PlayerTelemetrySnapshot
import space.suitlink.protocol.SuitLinkConfig
import space.suitlink.protocol.ThemePreset
import space.suitlink.wear.ui.HudPodSlot
import space.suitlink.wear.ui.SuitLinkHudText
import space.suitlink.wear.ui.buildLocationContractPodVertices
import space.suitlink.wear.ui.buildLocationHeroPodVertices
import space.suitlink.wear.ui.buildLocationWingPodVertices
import space.suitlink.wear.ui.buildSixPodVertices
import space.suitlink.wear.ui.buildSystemStatusPodVertices
import space.suitlink.wear.ui.computePodOuterArcAngles
import space.suitlink.wear.ui.contentSlotSpecFor
import space.suitlink.wear.ui.formatLocationHeaderAndTitle
import space.suitlink.wear.ui.rowSpecFor
import space.suitlink.wear.ui.suitLinkPaletteFor
import space.suitlink.wear.widget.WidgetRefreshCoordinator
import space.suitlink.wear.widget.renderWidgetBackdropPixels
import java.io.File
import javax.imageio.ImageIO
import kotlin.coroutines.Continuation
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Verifies bundled Chakra Petch fonts, SuitLink v6 widget/tile raster assets,
 * 2×3 curved pod geometry, and Location header formatting in `wear-app`.
 */
class WearUiAndWidgetAssetContractTest {

    @Test
    fun sixPodGridVerticesClearReticleTicksAreSymmetricAndBottomRowIsSmaller() {
        val topH = rowSpecFor(HudPodSlot.TOP_LEFT).let { it.yBot - it.yTop }
        val midH = rowSpecFor(HudPodSlot.MID_LEFT).let { it.yBot - it.yTop }
        val botH = rowSpecFor(HudPodSlot.BOT_LEFT).let { it.yBot - it.yTop }
        assertTrue("Bottom row ($botH) must be shorter than top ($topH) and mid ($midH)", botH < topH && botH < midH)

        HudPodSlot.entries.forEach { slot ->
            val verts = buildSixPodVertices(slot)
            assertTrue("Expected non-empty vertices for $slot", verts.size >= 60)
            verts.forEach { (x, y) ->
                assertTrue("$slot vertex ($x,$y) must be finite", x.isFinite() && y.isFinite())
                val r = hypot(x - 225.0, y - 225.0)
                assertTrue("$slot vertex ($x,$y) exceeds r=187.5 (r=$r)", r <= 187.5)
            }
        }

        // Verify left/right mirror symmetry for all three rows and embedded outer-arc ribbons
        listOf(
            HudPodSlot.TOP_LEFT to HudPodSlot.TOP_RIGHT,
            HudPodSlot.MID_LEFT to HudPodSlot.MID_RIGHT,
            HudPodSlot.BOT_LEFT to HudPodSlot.BOT_RIGHT,
        ).forEach { (left, right) ->
            val lv = buildSixPodVertices(left)
            val rv = buildSixPodVertices(right)
            assertEquals(lv.size, rv.size)
            lv.zip(rv).forEach { (lp, rp) ->
                assertEquals(450.0 - lp.first, rp.first, 1e-6)
                assertEquals(lp.second, rp.second, 1e-6)
            }

            val (lStart, lSweep) = computePodOuterArcAngles(left)
            val (rStart, rSweep) = computePodOuterArcAngles(right)
            assertTrue("Arc angles must be finite for $left/$right", lStart.isFinite() && lSweep.isFinite() && rStart.isFinite() && rSweep.isFinite())
            assertTrue("Left pod $left arc must sweep upward clockwise (> 0), got $lSweep", lSweep > 5f)
            assertTrue("Right pod $right arc must sweep upward counter-clockwise (< 0), got $rSweep", rSweep < -5f)
            assertEquals("Arc sweep magnitudes must match for $left/$right", lSweep, -rSweep, 0.05f)
        }
    }

    @Test
    fun sixPodContentBoxesClearOuterArcRibbonAndInnerSpineAndScaleProportionately() {
        val cx = 225.0
        val cy = 225.0
        val rIn = 520.0
        val cxIn = 219.0 + kotlin.math.sqrt(rIn * rIn - 149.0 * 149.0)

        HudPodSlot.entries.forEach { slot ->
            val spec = rowSpecFor(slot)
            val signX = when (slot) {
                HudPodSlot.TOP_RIGHT, HudPodSlot.MID_RIGHT, HudPodSlot.BOT_RIGHT -> 1.0
                else -> -1.0
            }
            val boxCx = cx + signX * spec.centroidDx
            val boxCy = cy + spec.centroidDy
            val halfW = spec.boxWidthPx / 2.0
            val halfH = spec.boxHeightPx / 2.0
            val corners = listOf(
                (boxCx - halfW) to (boxCy - halfH),
                (boxCx + halfW) to (boxCy - halfH),
                (boxCx - halfW) to (boxCy + halfH),
                (boxCx + halfW) to (boxCy + halfH),
            )
            corners.forEach { (x, y) ->
                val rOuter = hypot(x - cx, y - cy)
                val inRibbonYSpan = !spec.isBottomSmall && y in (spec.yTop + 16.0)..(spec.yBot - 16.0)
                if (inRibbonYSpan) {
                    assertTrue(
                        "$slot content corner ($x,$y) encroaches on outer-arc ribbon (r=$rOuter > 173.5)",
                        rOuter <= 173.5,
                    )
                } else {
                    val maxR = if (spec.isBottomSmall) 178.5 else 180.0
                    assertTrue(
                        "$slot content corner ($x,$y) too close to outer wall (r=$rOuter > $maxR)",
                        rOuter <= maxR,
                    )
                }
                val innerSpineCx = if (signX < 0.0) cxIn else (450.0 - cxIn)
                val distFromSpineCenter = hypot(x - innerSpineCx, y - cy)
                val spineClearance = distFromSpineCenter - rIn
                assertTrue(
                    "$slot content corner ($x,$y) too close to inner concave spine (clearance=$spineClearance < 4.0)",
                    spineClearance >= 4.0,
                )
            }
        }

        // Verify proportionate unified label typography hierarchy
        assertTrue(
            "miniLabel (${SuitLinkHudText.miniLabel.fontSize}) must be smaller than wingLabel (${SuitLinkHudText.wingLabel.fontSize})",
            SuitLinkHudText.miniLabel.fontSize.value < SuitLinkHudText.wingLabel.fontSize.value,
        )
        assertTrue(
            "wingLabel (${SuitLinkHudText.wingLabel.fontSize}) must be <= podLabel (${SuitLinkHudText.podLabel.fontSize})",
            SuitLinkHudText.wingLabel.fontSize.value <= SuitLinkHudText.podLabel.fontSize.value,
        )
        assertTrue(
            "podLabel (${SuitLinkHudText.podLabel.fontSize}) must be smaller than podValue (${SuitLinkHudText.podValue.fontSize})",
            SuitLinkHudText.podLabel.fontSize.value < SuitLinkHudText.podValue.fontSize.value,
        )
    }

    @Test
    fun noRibbonContentSlotBoxesClearOuterWallAndInnerSpine() {
        val cx = 225.0
        val cy = 225.0
        val rOutWall = 186.0
        val rIn = 520.0
        val cxIn = 219.0 + sqrt(rIn * rIn - 149.0 * 149.0)

        HudPodSlot.entries.forEach { slot ->
            val spec = contentSlotSpecFor(slot, hasProgressRibbon = false)
            val signX = when (slot) {
                HudPodSlot.TOP_RIGHT, HudPodSlot.MID_RIGHT, HudPodSlot.BOT_RIGHT -> 1.0
                else -> -1.0
            }
            val boxCx = cx + signX * spec.centroidDx
            val boxCy = cy + spec.centroidDy
            val halfW = spec.boxWidthPx / 2.0
            val halfH = spec.boxHeightPx / 2.0
            val corners = listOf(
                (boxCx - halfW) to (boxCy - halfH),
                (boxCx + halfW) to (boxCy - halfH),
                (boxCx - halfW) to (boxCy + halfH),
                (boxCx + halfW) to (boxCy + halfH),
            )
            corners.forEach { (x, y) ->
                val outerClearance = rOutWall - hypot(x - cx, y - cy)
                assertTrue(
                    "$slot no-ribbon content corner ($x,$y) too close to outer wall (clearance=$outerClearance < 7.5)",
                    outerClearance >= 7.5,
                )
                val innerSpineCx = if (signX < 0.0) cxIn else (450.0 - cxIn)
                val spineClearance = hypot(x - innerSpineCx, y - cy) - rIn
                assertTrue(
                    "$slot no-ribbon content corner ($x,$y) too close to inner spine (clearance=$spineClearance < 4.0)",
                    spineClearance >= 4.0,
                )
            }
        }
    }

    @Test
    fun sixPodContentSpecsCenterVerticallyAndBalanceRibbonAndNoRibbonRows() {
        val topGeomMidDy = (rowSpecFor(HudPodSlot.TOP_LEFT).let { (it.yTop + it.yBot) / 2.0 }) - 225.0
        val midGeomMidDy = (rowSpecFor(HudPodSlot.MID_LEFT).let { (it.yTop + it.yBot) / 2.0 }) - 225.0
        val botGeomMidDy = (rowSpecFor(HudPodSlot.BOT_LEFT).let { (it.yTop + it.yBot) / 2.0 }) - 225.0

        val topRibbon = rowSpecFor(HudPodSlot.TOP_LEFT)
        val topNoRibbon = contentSlotSpecFor(HudPodSlot.TOP_LEFT, hasProgressRibbon = false)
        assertTrue(
            "TOP ribbon centroidDy (${topRibbon.centroidDy}) must be centered near $topGeomMidDy",
            abs(topRibbon.centroidDy - topGeomMidDy) <= 2.5,
        )
        assertTrue(
            "TOP no-ribbon centroidDy (${topNoRibbon.centroidDy}) must align near $topGeomMidDy",
            abs(topNoRibbon.centroidDy - topGeomMidDy) <= 2.5,
        )
        assertTrue(
            "TOP no-ribbon centroidDx (${topNoRibbon.centroidDx}) must shift outward beyond ribbon (${topRibbon.centroidDx})",
            topNoRibbon.centroidDx > topRibbon.centroidDx,
        )

        val midRibbon = rowSpecFor(HudPodSlot.MID_LEFT)
        val midNoRibbon = contentSlotSpecFor(HudPodSlot.MID_LEFT, hasProgressRibbon = false)
        assertTrue(
            "MID ribbon centroidDy (${midRibbon.centroidDy}) must balance vertical clearance near $midGeomMidDy",
            abs(midRibbon.centroidDy - midGeomMidDy) <= 3.0,
        )
        assertTrue(
            "MID no-ribbon centroidDx (${midNoRibbon.centroidDx}) must shift outward beyond ribbon (${midRibbon.centroidDx})",
            midNoRibbon.centroidDx > midRibbon.centroidDx,
        )

        val botRibbon = rowSpecFor(HudPodSlot.BOT_LEFT)
        val botNoRibbon = contentSlotSpecFor(HudPodSlot.BOT_LEFT, hasProgressRibbon = false)
        assertTrue(
            "BOT ribbon centroidDy (${botRibbon.centroidDy}) must be centered near $botGeomMidDy",
            abs(botRibbon.centroidDy - botGeomMidDy) <= 2.5,
        )
        assertTrue(
            "BOT no-ribbon centroidDx (${botNoRibbon.centroidDx}) must be >= ribbon (${botRibbon.centroidDx}) and >= 87",
            botRibbon.centroidDx >= 87.0f && botNoRibbon.centroidDx >= botRibbon.centroidDx,
        )

        listOf(
            HudPodSlot.TOP_LEFT to HudPodSlot.TOP_RIGHT,
            HudPodSlot.MID_LEFT to HudPodSlot.MID_RIGHT,
            HudPodSlot.BOT_LEFT to HudPodSlot.BOT_RIGHT,
        ).forEach { (left, right) ->
            assertEquals(rowSpecFor(left), rowSpecFor(right))
            assertEquals(
                contentSlotSpecFor(left, hasProgressRibbon = false),
                contentSlotSpecFor(right, hasProgressRibbon = false),
            )
        }
    }

    @Test
    fun locationHeroAndWingPodsMatchStitchGeometryAndSymmetry() {
        val heroVerts = buildLocationHeroPodVertices()
        assertTrue("Expected >= 40 hero pod vertices, got ${heroVerts.size}", heroVerts.size >= 40)
        heroVerts.forEach { (x, y) ->
            assertTrue("Hero vertex ($x,$y) must be finite", x.isFinite() && y.isFinite())
            val r = hypot(x - 225.0, y - 225.0)
            assertTrue("Hero vertex ($x,$y) exceeds r=187.5 (r=$r)", r <= 187.5)
        }
        assertEquals(90.0, heroVerts.minOf { it.second }, 0.05)
        assertEquals(194.0, heroVerts.maxOf { it.second }, 0.05)
        // Confirm top cap curves concentrically downward toward the shoulders
        val heroCenterTopY = heroVerts.filter { kotlin.math.abs(it.first - 225.0) < 2.0 }.minOf { it.second }
        val heroShoulderTopY = heroVerts.filter { it.first < 120.0 && it.second < 130.0 }.minOf { it.second }
        assertTrue("Hero top cap must curve down at shoulders (center=$heroCenterTopY, shoulder=$heroShoulderTopY)", heroShoulderTopY > heroCenterTopY + 3.0)
        // Verify horizontal symmetry of hero pod bounding extents and mirrored vertex distances
        assertEquals(450.0 - heroVerts.minOf { it.first }, heroVerts.maxOf { it.first }, 1e-4)
        heroVerts.forEach { (x, y) ->
            val hasMirror = heroVerts.any { (mx, my) ->
                kotlin.math.abs(mx - (450.0 - x)) < 1e-4 && kotlin.math.abs(my - y) < 1e-4
            }
            assertTrue("Hero vertex ($x,$y) missing horizontal mirror", hasMirror)
        }

        val leftWing = buildLocationWingPodVertices(isRight = false)
        val rightWing = buildLocationWingPodVertices(isRight = true)
        assertTrue("Expected >= 40 left wing vertices, got ${leftWing.size}", leftWing.size >= 40)
        assertEquals(leftWing.size, rightWing.size)

        leftWing.forEach { (x, y) ->
            assertTrue("Left wing vertex ($x,$y) must be finite", x.isFinite() && y.isFinite())
            val r = hypot(x - 225.0, y - 225.0)
            assertTrue("Left wing vertex ($x,$y) exceeds r=187.5 (r=$r)", r <= 187.5)
            assertTrue("Left wing vertex ($x,$y) must satisfy x <= 219.01", x <= 219.01)
        }
        rightWing.forEach { (x, y) ->
            assertTrue("Right wing vertex ($x,$y) must be finite", x.isFinite() && y.isFinite())
            val r = hypot(x - 225.0, y - 225.0)
            assertTrue("Right wing vertex ($x,$y) exceeds r=187.5 (r=$r)", r <= 187.5)
            assertTrue("Right wing vertex ($x,$y) must satisfy x >= 230.99", x >= 230.99)
        }

        assertEquals(204.0, leftWing.minOf { it.second }, 0.05)
        assertEquals(276.0, leftWing.maxOf { it.second }, 0.05)
        assertEquals(204.0, rightWing.minOf { it.second }, 0.05)
        assertEquals(276.0, rightWing.maxOf { it.second }, 0.05)

        leftWing.zip(rightWing).forEach { (lp, rp) ->
            assertEquals(450.0 - lp.first, rp.first, 1e-6)
            assertEquals(lp.second, rp.second, 1e-6)
        }

        // Verify curved bottom Contract Pod (y = 286..356, tapered bezel curve, symmetric)
        val contractVerts = buildLocationContractPodVertices()
        assertTrue("Expected >= 40 contract pod vertices, got ${contractVerts.size}", contractVerts.size >= 40)
        contractVerts.forEach { (x, y) ->
            assertTrue("Contract vertex ($x,$y) must be finite", x.isFinite() && y.isFinite())
            val r = hypot(x - 225.0, y - 225.0)
            assertTrue("Contract vertex ($x,$y) exceeds r=187.5 (r=$r)", r <= 187.5)
        }
        assertEquals(286.0, contractVerts.minOf { it.second }, 0.05)
        assertEquals(356.0, contractVerts.maxOf { it.second }, 0.05)
        // Confirm bottom cap curves concentrically upward toward the shoulders
        val contractCenterBotY = contractVerts.filter { kotlin.math.abs(it.first - 225.0) < 2.0 }.maxOf { it.second }
        val contractShoulderBotY = contractVerts.filter { it.first < 120.0 && it.second > 315.0 }.maxOf { it.second }
        assertTrue("Contract bottom cap must curve up at shoulders (center=$contractCenterBotY, shoulder=$contractShoulderBotY)", contractShoulderBotY < contractCenterBotY - 3.0)
        val topSpan = contractVerts.filter { it.second <= 296.0 }.let { pts -> pts.maxOf { it.first } - pts.minOf { it.first } }
        val botSpan = contractVerts.filter { it.second >= 346.0 }.let { pts -> pts.maxOf { it.first } - pts.minOf { it.first } }
        assertTrue("Contract pod must taper inward along lower bezel (top=$topSpan, bot=$botSpan)", topSpan > botSpan)
        contractVerts.forEach { (x, y) ->
            val hasMirror = contractVerts.any { (mx, my) ->
                kotlin.math.abs(mx - (450.0 - x)) < 1e-4 && kotlin.math.abs(my - y) < 1e-4
            }
            assertTrue("Contract vertex ($x,$y) missing horizontal mirror", hasMirror)
        }
    }

    @Test
    fun systemStatusPodMatchesCurvedBezelSymmetry() {
        val verts = buildSystemStatusPodVertices()
        assertTrue("Expected >= 40 system status pod vertices, got ${verts.size}", verts.size >= 40)
        verts.forEach { (x, y) ->
            assertTrue("System pod vertex ($x,$y) must be finite", x.isFinite() && y.isFinite())
            val r = hypot(x - 225.0, y - 225.0)
            assertTrue("System pod vertex ($x,$y) exceeds r=187.5 (r=$r)", r <= 187.5)
        }
        assertEquals(148.0, verts.minOf { it.second }, 0.05)
        assertEquals(302.0, verts.maxOf { it.second }, 0.05)
        verts.forEach { (x, y) ->
            val hasHMirror = verts.any { (mx, my) ->
                kotlin.math.abs(mx - (450.0 - x)) < 1e-4 && kotlin.math.abs(my - y) < 1e-4
            }
            assertTrue("System pod vertex ($x,$y) missing horizontal mirror", hasHMirror)
            val hasVMirror = verts.any { (mx, my) ->
                kotlin.math.abs(mx - x) < 1e-4 && kotlin.math.abs(my - (450.0 - y)) < 1e-4
            }
            assertTrue("System pod vertex ($x,$y) missing vertical mirror", hasVMirror)
        }
    }

    @Test
    fun formatLocationHeaderAndTitleSplitsSystemAndLocalCleanly() {
        val both = formatLocationHeaderAndTitle(
            PlayerTelemetrySnapshot(locationSystem = "Stanton", locationLocal = "Area18"),
        )
        assertEquals("STANTON", both.first)
        assertEquals("AREA18", both.second)

        val localOnly = formatLocationHeaderAndTitle(
            PlayerTelemetrySnapshot(locationSystem = null, locationLocal = "New Babbage Spaceport"),
        )
        assertNull(localOnly.first)
        assertEquals("NEW BABBAGE SPACEPORT", localOnly.second)

        val sysOnly = formatLocationHeaderAndTitle(
            PlayerTelemetrySnapshot(locationSystem = "Pyro", locationLocal = " "),
        )
        assertNull(sysOnly.first)
        assertEquals("PYRO", sysOnly.second)

        val none = formatLocationHeaderAndTitle(PlayerTelemetrySnapshot())
        assertNull(none.first)
        assertEquals(PlayerTelemetrySnapshot.NO_DATA, none.second)
    }

    @Test
    fun wearAppBundlesAllThreeChakraPetchStaticFonts() {
        val fontDir = File(wearAppResDir(), "font")
        listOf(
            "chakra_petch_medium.ttf",
            "chakra_petch_semibold.ttf",
            "chakra_petch_bold.ttf",
        ).forEach { name ->
            val file = File(fontDir, name)
            assertTrue("Missing font ${file.path}", file.exists())
            assertTrue("Font ${file.path} must be non-empty", file.length() > 10_000L)
        }
    }

    @Test
    fun widgetBackdropAndPickerPreviewsMatchDimensionsAndUnmaskedContract() {
        val drawableDir = File(wearAppResDir(), "drawable-nodpi")

        assertFalse(
            "Static suitlink_widget_bg.png must be removed in favor of procedural backdrop rendering",
            File(drawableDir, "suitlink_widget_bg.png").exists(),
        )

        val smallFile = File(drawableDir, "suitlink_widget_preview_small.png")
        val smallImg = ImageIO.read(smallFile)
        assertNotNull("Unreadable PNG: ${smallFile.path}", smallImg)
        assertEquals(448, smallImg.width)
        assertEquals(168, smallImg.height)
        assertUnmaskedRectangularCorners(smallFile.name, smallImg)

        val largeFile = File(drawableDir, "suitlink_widget_preview_large.png")
        val largeImg = ImageIO.read(largeFile)
        assertNotNull("Unreadable PNG: ${largeFile.path}", largeImg)
        assertEquals(464, largeImg.width)
        assertEquals(288, largeImg.height)
        assertUnmaskedRectangularCorners(largeFile.name, largeImg)

        val tileFile = File(drawableDir, "suitlink_tile_preview.png")
        val tileImg = ImageIO.read(tileFile)
        assertNotNull("Unreadable PNG: ${tileFile.path}", tileImg)
        assertEquals(400, tileImg.width)
        assertEquals(400, tileImg.height)
    }

    @Test
    fun suitLinkPaletteDerivesNonCyanTokensForWarmAndExoticThemes() {
        val cyanPalette = suitLinkPaletteFor(SuitLinkConfig(themePreset = ThemePreset.CLASSIC_CYAN))
        val warmAndExoticPresets = listOf(
            ThemePreset.SALVAGE_AMBER,
            ThemePreset.TACTICAL_CRIMSON,
            ThemePreset.OBSIDIAN_BRONZE,
            ThemePreset.CRIMSON_ASH,
            ThemePreset.TOURING_COPPER,
            ThemePreset.QUARRY_YELLOW,
            ThemePreset.AMETHYST_LATTICE,
        )

        for (preset in warmAndExoticPresets) {
            val palette = suitLinkPaletteFor(SuitLinkConfig(themePreset = preset))
            assertEquals(Color(preset.radialCenterHex), palette.radialCenter)
            assertEquals(Color(preset.dotColorHex), palette.dotColor)
            assertEquals(Color(preset.textPrimaryHex), palette.textPrimary)
            assertEquals(Color(preset.textSecondaryHex), palette.textSecondary)
            assertEquals(Color(preset.textMutedHex), palette.textMuted)
            assertEquals(Color(preset.ambientBorderHex), palette.ambientBorder)

            assertNotEquals("${preset.name} radialCenter must differ from CLASSIC_CYAN", cyanPalette.radialCenter, palette.radialCenter)
            assertNotEquals("${preset.name} dotColor must differ from CLASSIC_CYAN", cyanPalette.dotColor, palette.dotColor)
            assertNotEquals("${preset.name} textPrimary must differ from CLASSIC_CYAN", cyanPalette.textPrimary, palette.textPrimary)
            assertNotEquals("${preset.name} textSecondary must differ from CLASSIC_CYAN", cyanPalette.textSecondary, palette.textSecondary)
            assertNotEquals("${preset.name} textMuted must differ from CLASSIC_CYAN", cyanPalette.textMuted, palette.textMuted)
            assertNotEquals("${preset.name} ambientBorder must differ from CLASSIC_CYAN", cyanPalette.ambientBorder, palette.ambientBorder)
        }
    }

    @Test
    fun customAccentUsesSaturationGatedCollisionGuardAndLuminanceSafeOnPrimary() {
        val basePreset = ThemePreset.CLASSIC_CYAN

        // Saturated crimson accent (S >= 0.25f) collides with hazard #FF5A5F -> must shift hazard away
        val saturatedCrimson = 0xFFFF2E3AL
        val crimsonPalette = suitLinkPaletteFor(
            SuitLinkConfig(themePreset = basePreset, customAccentArgb = saturatedCrimson),
        )
        assertEquals(Color(saturatedCrimson), crimsonPalette.accent)
        assertNotEquals(
            "Saturated crimson custom accent must shift colliding hazard color",
            Color(basePreset.dangerHex),
            crimsonPalette.hazard,
        )
        assertTrue(
            "Shifted hazard must maintain >= 25 deg hue separation from crimson accent",
            hueDistanceDeg(hueOf(crimsonPalette.accent), hueOf(crimsonPalette.hazard)) >= 25f,
        )
        assertTrue(
            "onPrimary contrast against crimson accent must be >= 4.5:1",
            contrastRatio(crimsonPalette.onPrimary, crimsonPalette.accent) >= 4.5f,
        )

        // Achromatic silver/white accent (S < 0.25f) -> semantic tokens remain unshifted
        val achromaticSilver = 0xFFE6ECF2L
        val silverPalette = suitLinkPaletteFor(
            SuitLinkConfig(themePreset = basePreset, customAccentArgb = achromaticSilver),
        )
        assertEquals(Color(achromaticSilver), silverPalette.accent)
        assertEquals(Color(basePreset.safeHex), silverPalette.safe)
        assertEquals(Color(basePreset.warningHex), silverPalette.warning)
        assertEquals(Color(basePreset.dangerHex), silverPalette.hazard)
        assertTrue(
            "onPrimary contrast against bright silver accent must be >= 4.5:1",
            contrastRatio(silverPalette.onPrimary, silverPalette.accent) >= 4.5f,
        )

        // Dark custom accent -> light onPrimary with >= 4.5:1 contrast
        val darkIndigo = 0xFF1A237EL
        val darkPalette = suitLinkPaletteFor(
            SuitLinkConfig(themePreset = basePreset, customAccentArgb = darkIndigo),
        )
        assertTrue(
            "onPrimary contrast against dark indigo accent must be >= 4.5:1",
            contrastRatio(darkPalette.onPrimary, darkPalette.accent) >= 4.5f,
        )
    }

    @Test
    fun proceduralWidgetBackdropRendersThemedArgbBuffersAndRefreshOnConfigChangeExists() {
        val width = 464
        val height = 288
        val cyan = suitLinkPaletteFor(SuitLinkConfig(themePreset = ThemePreset.CLASSIC_CYAN))
        val amber = suitLinkPaletteFor(SuitLinkConfig(themePreset = ThemePreset.SALVAGE_AMBER))
        val crimson = suitLinkPaletteFor(SuitLinkConfig(themePreset = ThemePreset.TACTICAL_CRIMSON))

        val cyanPixels = renderWidgetBackdropPixels(
            width = width,
            height = height,
            radialCenterArgb = cyan.radialCenter.toArgb(),
            radialMidArgb = cyan.radialMid.toArgb(),
            dotColorArgb = cyan.dotColor.toArgb(),
            density = 2f,
        )
        val amberPixels = renderWidgetBackdropPixels(
            width = width,
            height = height,
            radialCenterArgb = amber.radialCenter.toArgb(),
            radialMidArgb = amber.radialMid.toArgb(),
            dotColorArgb = amber.dotColor.toArgb(),
            density = 2f,
        )
        val crimsonPixels = renderWidgetBackdropPixels(
            width = width,
            height = height,
            radialCenterArgb = crimson.radialCenter.toArgb(),
            radialMidArgb = crimson.radialMid.toArgb(),
            dotColorArgb = crimson.dotColor.toArgb(),
            density = 2f,
        )

        assertEquals(width * height, cyanPixels.size)
        assertEquals(width * height, amberPixels.size)
        assertEquals(width * height, crimsonPixels.size)
        assertFalse("CLASSIC_CYAN and SALVAGE_AMBER widget backdrops must differ", cyanPixels.contentEquals(amberPixels))
        assertFalse("CLASSIC_CYAN and TACTICAL_CRIMSON widget backdrops must differ", cyanPixels.contentEquals(crimsonPixels))
        assertFalse("SALVAGE_AMBER and TACTICAL_CRIMSON widget backdrops must differ", amberPixels.contentEquals(crimsonPixels))

        // Corner pixels fade to black outer canvas, all pixels opaque
        assertEquals(0xFF000000.toInt(), cyanPixels[0])
        assertEquals(0xFF000000.toInt(), amberPixels[width * height - 1])
        assertTrue("Center pixel of amber backdrop must be warm (R > B)", ((amberPixels[(height / 2) * width + (width / 2)] ushr 16) and 0xFF) > (amberPixels[(height / 2) * width + (width / 2)] and 0xFF))

        // Verify WidgetRefreshCoordinator.refreshOnConfigChange suspend function signature exists and safely handles null/mock fallback on JVM
        val refreshMethod = WidgetRefreshCoordinator::class.java.declaredMethods.firstOrNull { method ->
            method.name == "refreshOnConfigChange" &&
                method.parameterTypes.contentEquals(
                    arrayOf(android.content.Context::class.java, Continuation::class.java),
                )
        }
        assertNotNull("Expected suspend fun WidgetRefreshCoordinator.refreshOnConfigChange(Context)", refreshMethod)
        // Also verify direct Kotlin function reference compiles and runs safely without Play Services
        runBlocking {
            val fn: suspend (android.content.Context) -> Unit = WidgetRefreshCoordinator::refreshOnConfigChange
            fn(WearBridgeStateContractTest.fakeContext)
        }
    }

    @Test
    fun complicationDrawablesRemainMonochromeWhiteWithoutColorRampInServices() {
        val drawableDir = File(wearAppResDir(), "drawable")
        val complicationIcons = drawableDir.listFiles { file ->
            file.name.startsWith("ic_complication_") && file.name.endsWith(".xml")
        }?.toList().orEmpty()
        assertEquals("Expected 19 monochrome complication vector drawables", 19, complicationIcons.size)

        val hexColorRegex = Regex("""#([0-9A-Fa-f]{6,8})""")
        complicationIcons.forEach { file ->
            val xml = file.readText()
            val colors = hexColorRegex.findAll(xml).map { it.groupValues[1].uppercase() }.toList()
            assertTrue(
                "${file.name} must define #FFFFFF color",
                colors.any { it == "FFFFFF" || (it.length == 8 && it.endsWith("FFFFFF") && !it.startsWith("00")) },
            )
            assertTrue(
                "${file.name} must use pure monochrome #FFFFFF (with optional alpha or #00000000 transparent), found $colors",
                colors.all {
                    it == "FFFFFF" ||
                        (it.length == 8 && (it.endsWith("FFFFFF") || it.startsWith("00")))
                },
            )
        }

        val servicesFile = File(
            wearAppResDir().parentFile!!,
            "kotlin/space/suitlink/wear/complications/SuitLinkComplicationServices.kt",
        )
        assertTrue("Missing ${servicesFile.path}", servicesFile.exists())
        val servicesSource = servicesFile.readText()
        assertFalse(
            "SuitLinkComplicationServices.kt must not set ColorRamp on RangedValueComplicationData",
            servicesSource.contains("ColorRamp") || servicesSource.contains("setColorRamp"),
        )
    }

    private fun assertUnmaskedRectangularCorners(name: String, img: java.awt.image.BufferedImage) {
        val corners = listOf(
            0 to 0,
            img.width - 1 to 0,
            0 to img.height - 1,
            img.width - 1 to img.height - 1,
        )
        corners.forEach { (x, y) ->
            val alpha = (img.getRGB(x, y) ushr 24) and 0xFF
            assertEquals("$name corner ($x,$y) must be opaque (unmasked rectangular preview)", 255, alpha)
        }
    }

    private fun contrastRatio(a: Color, b: Color): Float {
        val la = a.luminance()
        val lb = b.luminance()
        val lighter = max(la, lb)
        val darker = min(la, lb)
        return (lighter + 0.05f) / (darker + 0.05f)
    }

    private fun hueOf(color: Color): Float {
        val maxVal = max(color.red, max(color.green, color.blue))
        val minVal = min(color.red, min(color.green, color.blue))
        val delta = maxVal - minVal
        val h = when {
            delta <= 1e-6f -> 0f
            maxVal == color.red -> ((color.green - color.blue) / delta).let { if (it < 0f) it + 6f else it } * 60f
            maxVal == color.green -> (((color.blue - color.red) / delta) + 2f) * 60f
            else -> (((color.red - color.green) / delta) + 4f) * 60f
        }
        return h % 360f
    }

    private fun hueDistanceDeg(h1: Float, h2: Float): Float {
        val d = abs(h1 - h2) % 360f
        return min(d, 360f - d)
    }

    private fun wearAppResDir(): File {
        var dir: File? = File(".").canonicalFile
        while (dir != null) {
            val candidate = File(dir, "android/wear-app/src/main/res")
            if (candidate.exists()) return candidate
            dir = dir.parentFile
        }
        error("Could not locate android/wear-app/src/main/res from ${File(".").canonicalPath}")
    }
}

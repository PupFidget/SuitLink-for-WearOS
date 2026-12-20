package com.unofficial.mobiglas.wear

import com.unofficial.mobiglas.protocol.PlayerTelemetrySnapshot
import com.unofficial.mobiglas.wear.ui.HudPodSlot
import com.unofficial.mobiglas.wear.ui.buildSixPodVertices
import com.unofficial.mobiglas.wear.ui.formatLocationHeaderAndTitle
import com.unofficial.mobiglas.wear.ui.rowSpecFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.hypot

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

        // Verify left/right mirror symmetry for all three rows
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

        val bgFile = File(drawableDir, "suitlink_widget_bg.png")
        assertTrue("Missing ${bgFile.path}", bgFile.exists())
        assertTrue("suitlink_widget_bg.png must stay compact (< 50 KB), was ${bgFile.length()} bytes", bgFile.length() < 50_000L)
        val bgImg = ImageIO.read(bgFile)
        assertNotNull("Unreadable PNG: ${bgFile.path}", bgImg)
        assertEquals(464, bgImg.width)
        assertEquals(288, bgImg.height)

        val smallFile = File(drawableDir, "mobiglas_widget_preview_small.png")
        val smallImg = ImageIO.read(smallFile)
        assertNotNull("Unreadable PNG: ${smallFile.path}", smallImg)
        assertEquals(448, smallImg.width)
        assertEquals(168, smallImg.height)
        assertUnmaskedRectangularCorners(smallFile.name, smallImg)

        val largeFile = File(drawableDir, "mobiglas_widget_preview_large.png")
        val largeImg = ImageIO.read(largeFile)
        assertNotNull("Unreadable PNG: ${largeFile.path}", largeImg)
        assertEquals(464, largeImg.width)
        assertEquals(288, largeImg.height)
        assertUnmaskedRectangularCorners(largeFile.name, largeImg)

        val tileFile = File(drawableDir, "mobiglas_tile_preview.png")
        val tileImg = ImageIO.read(tileFile)
        assertNotNull("Unreadable PNG: ${tileFile.path}", tileImg)
        assertEquals(400, tileImg.width)
        assertEquals(400, tileImg.height)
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

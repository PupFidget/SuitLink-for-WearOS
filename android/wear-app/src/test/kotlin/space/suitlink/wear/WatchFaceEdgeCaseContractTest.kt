package space.suitlink.wear

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element
import space.suitlink.protocol.ThemePreset
import java.awt.Font as AwtFont
import java.awt.font.FontRenderContext
import java.awt.geom.AffineTransform
import java.io.File
import javax.imageio.ImageIO
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.PI
import kotlin.math.abs

/**
 * Edge-case contract tests for `android/watch-face`:
 * - Slot 4 bottom curved footer character budget & arc span analysis (including the
 *   leading-'T' clip on `TESTPILOT // ACTIVE` observed in `watch-face-active.png`).
 * - 5-channel hex color validity and zero manufacturer trademark strings across all 21 presets.
 */
class WatchFaceEdgeCaseContractTest {

    @Test
    fun slot4BottomCurvedFooterMustNotTriggerLeadingCharClipForTestPilotActive() {
        val doc = parseWatchFaceXml()
        val slot4 = doc.elements("ComplicationSlot").single { it.getAttribute("slotId") == "4" }
        val longComp = slot4.elements("Complication").single { it.getAttribute("type") == "LONG_TEXT" }
        val noTitleMarqueeExpr = longComp.elements("Expression")
            .single { it.getAttribute("name") == "noTitleMarquee" }
            .textContent
            .trim()

        // Extract the character threshold from `textLength([COMPLICATION.TEXT]) > N`
        val thresholdMatch = Regex("""textLength\(\[COMPLICATION\.TEXT\]\)\s*>\s*(\d+)""").find(noTitleMarqueeExpr)
        assertNotNull("Expected textLength threshold in noTitleMarquee: $noTitleMarqueeExpr", thresholdMatch)
        val marqueeThreshold = thresholdMatch!!.groupValues[1].toInt()

        val testPilotActive = "TESTPILOT // ACTIVE" // 19 chars (PlayerStatusComplicationService default)
        val twentyFourCharHandle = "A".repeat(24) + " // ACTIVE"

        // Measure actual angular width with bundled chakra_petch_bold.ttf at Slot 4's font size & radius
        val noTitleCompare = longComp.elements("Compare").single { it.getAttribute("expression") == "noTitleMarquee" }
        val tc = noTitleCompare.elements("TextCircular").single()
        val fontEl = tc.elements("Font").single()
        val fontSize = fontEl.getAttribute("size").toFloat()
        val diameter = tc.getAttribute("width").toDouble()
        val radius = diameter / 2.0
        val startAngle = tc.getAttribute("startAngle").toDouble()
        val endAngle = tc.getAttribute("endAngle").toDouble()
        val arcSpanDeg = ((startAngle - endAngle) + 360.0) % 360.0

        val fontFile = File(watchFaceResDir(), "font/chakra_petch_bold.ttf")
        val metricsNote = if (fontFile.exists()) {
            val awtFont = AwtFont.createFont(AwtFont.TRUETYPE_FONT, fontFile).deriveFont(fontSize)
            val frc = FontRenderContext(AffineTransform(), true, true)
            val w19 = awtFont.getStringBounds(testPilotActive, frc).width
            val deg19 = (w19 / radius) * 180.0 / PI
            val w24 = awtFont.getStringBounds(twentyFourCharHandle, frc).width
            val deg24 = (w24 / radius) * 180.0 / PI
            "TESTPILOT // ACTIVE (19 chars) = %.1fpx (%.1f° vs %.1f° span); 24-char handle (34 chars) = %.1fpx (%.1f°)".format(
                w19, deg19, arcSpanDeg, w24, deg24,
            )
        } else {
            "span=%.1f° (radius=%.1fpx, font=%.1f)".format(arcSpanDeg, radius, fontSize)
        }

        // Verify DEF-P1-01 fix: common status strings must not trigger Slot 4 marquee slicing.
        val longPilotActive = "LONGPILOTNAME99 // ACTIVE" // 25 chars
        val disconnectedStatus = "SUITLINK // DISCONNECTED" // 24 chars
        listOf(testPilotActive, disconnectedStatus, longPilotActive).forEach { status ->
            assertTrue(
                "Slot 4 noTitleMarquee threshold ($marqueeThreshold) must fit '$status' (${status.length} chars) without leading/trailing clipping ($metricsNote)",
                status.length <= marqueeThreshold,
            )
        }
    }

    @Test
    fun slot4MarqueeExpressionHandlesTwentyFourPlusCharHandlesWithBoundedSlice() {
        val doc = parseWatchFaceXml()
        val slot4 = doc.elements("ComplicationSlot").single { it.getAttribute("slotId") == "4" }
        val longComp = slot4.elements("Complication").single { it.getAttribute("type") == "LONG_TEXT" }
        val tc = longComp.elements("Compare")
            .single { it.getAttribute("expression") == "noTitleMarquee" }
            .elements("TextCircular")
            .single()
        val expr = tc.elements("Parameter").single().getAttribute("expression")
        assertTrue("Expected subText slicing for 24+ char handles: $expr", expr.contains("subText([COMPLICATION.TEXT],"))
        assertEquals("TRUE", tc.getAttribute("ellipsis"))
        assertEquals("COUNTER_CLOCKWISE", tc.getAttribute("direction"))

        // Verify symmetric BoundingArc (150..210 => ±30° around 180°) encloses centered TextCircular (152..208 => ±28°)
        val boundingArc = slot4.elements("BoundingArc").single()
        val baStart = boundingArc.getAttribute("startAngle").toDouble()
        val baEnd = boundingArc.getAttribute("endAngle").toDouble()
        val tcStart = tc.getAttribute("startAngle").toDouble()
        val tcEnd = tc.getAttribute("endAngle").toDouble()
        assertTrue("BoundingArc must enclose TextCircular angles", baStart <= tcEnd && baEnd >= tcStart)
        assertEquals("BoundingArc must be symmetric around 180°", 180.0 - baStart, baEnd - 180.0, 0.01)
    }

    @Test
    fun all21ColorOptionsHaveWellFormedFiveChannelColorsAndZeroManufacturerTrademarks() {
        val doc = parseWatchFaceXml()
        val colorConfig = doc.elements("ColorConfiguration").single { it.getAttribute("id") == "theme_color" }
        val options = colorConfig.elements("ColorOption")
        assertEquals("Expected 21 <ColorOption> presets", 21, options.size)

        val rgbHexRegex = Regex("""^#[0-9A-Fa-f]{6}$""")
        val argbHexRegex = Regex("""^#[0-9A-Fa-f]{8}$""")

        options.forEach { opt ->
            val id = opt.getAttribute("id")
            val channels = opt.getAttribute("colors").trim().split(Regex("\\s+"))
            assertEquals("ColorOption '$id' must have exactly 5 color channels (.0..4)", 5, channels.size)
            channels.forEachIndexed { idx, hex ->
                val wellFormed = rgbHexRegex.matches(hex) || argbHexRegex.matches(hex)
                assertTrue("ColorOption '$id' channel .$idx has malformed color '$hex'", wellFormed)
                val parsed = hex.removePrefix("#").toLong(16)
                val argb = if (hex.length == 7) (0xFF000000L or parsed) else parsed
                assertTrue("ColorOption '$id' channel .$idx ARGB out of 32-bit range", argb in 0L..0xFFFFFFFFL)
                val alpha = (argb ushr 24) and 0xFFL
                assertTrue("ColorOption '$id' channel .$idx must not be fully transparent", alpha > 0L)
            }
        }

        // Check zero manufacturer / IP trademark strings across watch-face XML, strings.xml, and ThemePreset metadata
        val forbiddenTerms = listOf(
            "aegis", "anvil", "drake", "origin", "misc", "crusader", "kruger",
            "argo", "banu", "esperia", "gatac", "greycat", "tumbril", "mirai",
            "aopoa", "consolidated outland", "microtech", "hurston", "arccorp",
            "rsi", "cig", "roberts space", "cloud imperium", "star citizen",
            "squadron 42", "vanduul", "tevarin", "xi'an", "xian",
        )
        val stringsText = File(watchFaceResDir(), "values/strings.xml").readText()
        val optionIds = options.joinToString("\n") { "${it.getAttribute("id")} ${it.getAttribute("displayName")}" }
        val presetMetadata = ThemePreset.entries.joinToString("\n") {
            "${it.name} ${it.wffId} ${it.displayName} ${it.tagline}"
        }
        val targets = mapOf(
            "watchface.xml <ColorOption>" to optionIds,
            "watch-face strings.xml" to stringsText,
            "ThemePreset metadata" to presetMetadata,
        )

        targets.forEach { (sourceName, content) ->
            forbiddenTerms.forEach { term ->
                val pattern = Regex("""\b${Regex.escape(term)}\b""", RegexOption.IGNORE_CASE)
                assertFalse(
                    "Forbidden manufacturer/IP trademark term '$term' found in $sourceName",
                    pattern.containsMatchIn(content),
                )
            }
        }
    }

    @Test
    fun slots5To8MatchPodMaskInnerCavityCenterlinesAndSymmetricBaselines() {
        val doc = parseWatchFaceXml()
        val slotsById = doc.elements("ComplicationSlot").associateBy { it.getAttribute("slotId").toInt() }
        val drawableDir = File(watchFaceResDir(), "drawable-nodpi")

        val podPrefixes = mapOf(
            5 to "pod_upper_left",
            6 to "pod_upper_right",
            7 to "pod_lower_left",
            8 to "pod_lower_right",
        )

        fun cavityCenterX(img: java.awt.image.BufferedImage, yRange: IntRange): Double {
            var sumCx = 0.0
            var rows = 0
            for (y in yRange) {
                var minX = Int.MAX_VALUE
                var maxX = Int.MIN_VALUE
                for (x in 0 until img.width) {
                    val alpha = (img.getRGB(x, y) ushr 24) and 0xFF
                    if (alpha >= 128) {
                        if (x < minX) minX = x
                        if (x > maxX) maxX = x
                    }
                }
                if (maxX >= minX) {
                    sumCx += (minX + maxX + 1) / 2.0
                    rows++
                }
            }
            assertTrue("Expected opaque cavity rows in $yRange", rows > 0)
            return sumCx / rows
        }

        podPrefixes.forEach { (slotId, prefix) ->
            val fillImg = ImageIO.read(File(drawableDir, "${prefix}_fill.png"))
            assertNotNull("Missing ${prefix}_fill.png", fillImg)
            val iconBandCx = cavityCenterX(fillImg, 20..28)
            val valBandCx = cavityCenterX(fillImg, 45..53)
            val midBandCx = (iconBandCx + valBandCx) / 2.0

            val slot = slotsById.getValue(slotId)
            val shortComp = slot.elements("Complication").single { it.getAttribute("type") == "SHORT_TEXT" }
            val rangedComp = slot.elements("Complication").single { it.getAttribute("type") == "RANGED_VALUE" }
            val goalComp = slot.elements("Complication").single { it.getAttribute("type") == "GOAL_PROGRESS" }

            // Icon + EKG alignment across SHORT_TEXT and RANGED_VALUE
            listOf(shortComp, rangedComp).forEach { comp ->
                val icons = comp.elements("PartImage").filter { part ->
                    part.elements("Image").any { it.getAttribute("resource") == "[COMPLICATION.MONOCHROMATIC_IMAGE]" }
                }
                assertTrue("Slot $slotId ${comp.getAttribute("type")} must have mono icon", icons.isNotEmpty())
                icons.forEach { icon ->
                    assertEquals("Slot $slotId icon y must be 10", "10", icon.getAttribute("y"))
                    assertEquals("Slot $slotId icon width must be 28", "28", icon.getAttribute("width"))
                    assertEquals("Slot $slotId icon height must be 28", "28", icon.getAttribute("height"))
                    val iconCx = icon.getAttribute("x").toDouble() + icon.getAttribute("width").toDouble() / 2.0
                    assertTrue(
                        "Slot $slotId icon cx ($iconCx) must align with cavity centerline ($iconBandCx)",
                        abs(iconCx - iconBandCx) <= 1.5,
                    )
                }

                // Value PartText y=38, height=24 across ALL 4 slots (fixes Slot 7 height=22 vs Slot 8 height=24)
                val texts = comp.elements("PartText")
                assertTrue("Slot $slotId ${comp.getAttribute("type")} must have PartText", texts.isNotEmpty())
                texts.forEach { pt ->
                    assertEquals("Slot $slotId PartText y must be 38", "38", pt.getAttribute("y"))
                    assertEquals("Slot $slotId PartText height must be 24 for sibling alignment", "24", pt.getAttribute("height"))
                    val textCx = pt.getAttribute("x").toDouble() + pt.getAttribute("width").toDouble() / 2.0
                    assertTrue(
                        "Slot $slotId PartText cx ($textCx) must align with lower cavity centerline ($valBandCx)",
                        abs(textCx - valBandCx) <= 1.5,
                    )
                }
            }

            // EKG trace group aligned at y=15 across Slots 5..8
            val ekgGroup = rangedComp.elements("Group").single { it.getAttribute("name") == "ekg_slot_$slotId" }
            assertEquals("Slot $slotId ekg y must be 15", "15", ekgGroup.getAttribute("y"))
            assertEquals("Slot $slotId ekg width must be 32", "32", ekgGroup.getAttribute("width"))
            assertEquals("Slot $slotId ekg height must be 24", "24", ekgGroup.getAttribute("height"))
            val ekgCx = ekgGroup.getAttribute("x").toDouble() + ekgGroup.getAttribute("width").toDouble() / 2.0
            assertTrue(
                "Slot $slotId ekg cx ($ekgCx) must align with cavity centerline ($iconBandCx)",
                abs(ekgCx - iconBandCx) <= 1.5,
            )

            // GOAL_PROGRESS centered fallback
            val goalTexts = goalComp.elements("PartText")
            assertTrue("Slot $slotId GOAL_PROGRESS must have PartText", goalTexts.isNotEmpty())
            goalTexts.forEach { goalText ->
                assertEquals("Slot $slotId GOAL_PROGRESS y must be 23", "23", goalText.getAttribute("y"))
                assertEquals("Slot $slotId GOAL_PROGRESS height must be 24", "24", goalText.getAttribute("height"))
                val goalCx = goalText.getAttribute("x").toDouble() + goalText.getAttribute("width").toDouble() / 2.0
                assertTrue(
                    "Slot $slotId GOAL_PROGRESS cx ($goalCx) must align with pod centroid ($midBandCx)",
                    abs(goalCx - midBandCx) <= 2.0,
                )
            }
        }
    }

    // ==================== Helpers ====================

    private fun watchFaceResDir(): File {
        var dir: File? = File(".").canonicalFile
        while (dir != null) {
            val candidate = File(dir, "android/watch-face/src/main/res")
            if (candidate.exists()) return candidate
            dir = dir.parentFile
        }
        error("Could not locate android/watch-face/src/main/res from ${File(".").canonicalPath}")
    }

    private fun parseWatchFaceXml(): Document {
        val xmlFile = File(watchFaceResDir(), "raw/watchface.xml")
        return DocumentBuilderFactory.newInstance().apply { isNamespaceAware = false }
            .newDocumentBuilder().parse(xmlFile).apply { documentElement.normalize() }
    }

    private fun Document.elements(tagName: String): List<Element> {
        val nodes = getElementsByTagName(tagName)
        return (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }
    }

    private fun Element.elements(tagName: String): List<Element> {
        val nodes = getElementsByTagName(tagName)
        return (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }
    }
}

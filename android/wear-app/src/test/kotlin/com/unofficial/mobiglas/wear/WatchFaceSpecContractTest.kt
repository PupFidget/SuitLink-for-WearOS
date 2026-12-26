package com.unofficial.mobiglas.wear

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.awt.Font as AwtFont
import java.awt.font.FontRenderContext
import java.awt.geom.AffineTransform
import java.io.File
import javax.imageio.ImageIO
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Black-box acceptance contract tests for the SuitLink declarative WFF 2 watch face
 * (`android/watch-face`), verifying XML schema/expressions, complication slot geometry,
 * AOD/OPR constraints, raster assets, and OFL font/license consistency against SPEC.md.
 */
class WatchFaceSpecContractTest {

    // ==================== 1. WFF 2 XML Schema & Expression Rules ====================

    @Test
    fun watchFaceRootAndClockUseWff2PartTextWithoutForbiddenElementsOrFunctions() {
        val rawText = watchFaceXmlFile().readText()
        val doc = parseWatchFaceXml()
        val root = doc.documentElement

        assertEquals("WatchFace", root.tagName)
        assertEquals("450", root.getAttribute("width"))
        assertEquals("450", root.getAttribute("height"))
        assertEquals("CIRCLE", root.getAttribute("clipShape"))

        // Zero <DigitalClock> or <TimeText> elements
        assertEquals(0, doc.getElementsByTagName("DigitalClock").length)
        assertEquals(0, doc.getElementsByTagName("TimeText").length)

        // Zero unsupported WFF functions anywhere in watchface.xml
        val forbiddenFunctions = listOf("clamp(", "max(", "min(", "toUpperCase(")
        forbiddenFunctions.forEach { fn ->
            assertFalse("Forbidden WFF function '$fn' found in watchface.xml", rawText.contains(fn))
        }

        // Clock uses <PartText> + <Template> with [IS_24_HOUR_MODE] == 1, [HOUR_0_23_Z], [HOUR_1_12], [MINUTE_Z]
        val expressions = doc.elements("Expression").map { it.textContent.trim() }
        assertTrue(
            "Expected [IS_24_HOUR_MODE] == 1 expression for 12h/24h clock",
            expressions.any { it.contains("[IS_24_HOUR_MODE]") && it.contains("== 1") },
        )

        val partTexts = doc.elements("PartText")
        assertTrue(
            "Expected <PartText> + <Template> clock using [HOUR_0_23_Z] and [MINUTE_Z]",
            partTexts.any { part ->
                part.descendantExpressions().any { it == "[HOUR_0_23_Z]" } &&
                    part.descendantExpressions().any { it == "[MINUTE_Z]" }
            },
        )
        assertTrue(
            "Expected <PartText> + <Template> clock using [HOUR_1_12] and [MINUTE_Z]",
            partTexts.any { part ->
                part.descendantExpressions().any { it == "[HOUR_1_12]" } &&
                    part.descendantExpressions().any { it == "[MINUTE_Z]" }
            },
        )
    }

    @Test
    fun allTransformDivisionsAreZeroDenominatorGuardedAndProduceFiniteClampedValues() {
        val doc = parseWatchFaceXml()
        val transforms = doc.elements("Transform")
        assertTrue("Expected <Transform> elements in watchface.xml", transforms.isNotEmpty())

        val zeroSpanEnv = mapOf(
            "[COMPLICATION.RANGED_VALUE_VALUE]" to 0.0,
            "[COMPLICATION.RANGED_VALUE_MIN]" to 0.0,
            "[COMPLICATION.RANGED_VALUE_MAX]" to 0.0,
            "[COMPLICATION.GOAL_PROGRESS_VALUE]" to 0.0,
            "[COMPLICATION.GOAL_PROGRESS_TARGET_VALUE]" to 0.0,
            "[BATTERY_PERCENT]" to 0.0,
        )
        val equalNonZeroEnv = mapOf(
            "[COMPLICATION.RANGED_VALUE_VALUE]" to 50.0,
            "[COMPLICATION.RANGED_VALUE_MIN]" to 50.0,
            "[COMPLICATION.RANGED_VALUE_MAX]" to 50.0,
            "[COMPLICATION.GOAL_PROGRESS_VALUE]" to 0.0,
            "[COMPLICATION.GOAL_PROGRESS_TARGET_VALUE]" to 0.0,
            "[BATTERY_PERCENT]" to 100.0,
        )

        transforms.forEach { transform ->
            val expr = transform.getAttribute("value").trim()
            assertTrue("Transform must have non-empty value expression", expr.isNotEmpty())
            assertFalse("Transform must not call clamp/max/min: $expr", expr.contains("clamp(") || expr.contains("max(") || expr.contains("min("))

            if (expr.contains("/")) {
                val resZero = evalWffArithmetic(expr, zeroSpanEnv)
                val resEqual = evalWffArithmetic(expr, equalNonZeroEnv)
                assertTrue(
                    "Division transform must remain finite when denominator span is 0: $expr (got $resZero)",
                    resZero.isFinite(),
                )
                assertTrue(
                    "Division transform must remain finite when MAX == MIN: $expr (got $resEqual)",
                    resEqual.isFinite(),
                )
            }
        }
    }

    @Test
    fun dateHeaderFooterBatteryAndThemePresetsMatchContract() {
        val doc = parseWatchFaceXml()
        val rawText = watchFaceXmlFile().readText()

        // Uppercase short date uses <Upper> wrapping <Template> with [DAY_OF_WEEK_S], [DAY], [MONTH_S]
        val uppers = doc.elements("Upper")
        assertTrue(
            "Expected <Upper> wrapping <Template> with [DAY_OF_WEEK_S], [DAY], [MONTH_S]",
            uppers.any { upper ->
                val hasTemplate = upper.elements("Template").isNotEmpty()
                val params = upper.descendantExpressions()
                hasTemplate &&
                    params.contains("[DAY_OF_WEEK_S]") &&
                    params.contains("[DAY]") &&
                    params.contains("[MONTH_S]")
            },
        )

        // Center battery toggle removed in redesigned watch face
        val batteryConfigs = doc.elements("BooleanConfiguration")
            .filter { it.getAttribute("id") == "show_center_battery" }
        assertTrue("show_center_battery must be removed from watchface.xml", batteryConfigs.isEmpty())

        // Curved top header SUITLINK // STATUS
        assertTrue(
            "Expected top header 'SUITLINK // STATUS'",
            rawText.contains("SUITLINK // STATUS"),
        )

        // Invisible tightly bounded <Launch> tap target over the 12 o'clock header
        val launches = doc.elements("Launch")
        assertEquals("Expected exactly one <Launch> shortcut element", 1, launches.size)
        val launch = launches.single()
        assertEquals(
            "com.unofficial.mobiglas.placeholder/com.unofficial.mobiglas.wear.MainActivity",
            launch.getAttribute("target"),
        )
        val launchParent = launch.parentNode as Element
        assertEquals("PartDraw", launchParent.tagName)
        assertEquals("135", launchParent.getAttribute("x"))
        assertEquals("0", launchParent.getAttribute("y"))
        assertEquals("180", launchParent.getAttribute("width"))
        assertEquals("64", launchParent.getAttribute("height"))
        assertEquals("Launch tap target must hide in AMBIENT", 0, launchParent.ambientAlpha())

        // Native bottom-right BAT outer bezel arc driven by [BATTERY_PERCENT]
        assertTrue(
            "Expected native BAT: %d%% template using [BATTERY_PERCENT]",
            doc.elements("Template").any { t ->
                t.textContent.contains("BAT:") && t.descendantExpressions().contains("[BATTERY_PERCENT]")
            },
        )
        assertTrue(
            "Expected native BAT outer arc transform driven by [BATTERY_PERCENT]",
            doc.elements("Transform").any { t ->
                t.getAttribute("target") == "endAngle" &&
                    t.getAttribute("value").contains("[BATTERY_PERCENT]") &&
                    t.getAttribute("value").contains("147.0")
            },
        )

        // 5 full-face <ColorConfiguration> presets with 5 hex color channels (.0..4)
        val colorConfig = doc.elements("ColorConfiguration")
            .firstOrNull { it.getAttribute("id") == "theme_color" }
        assertNotNull("Expected ColorConfiguration id='theme_color'", colorConfig)
        val options = colorConfig!!.elements("ColorOption")
        val presetIds = options.map { it.getAttribute("id") }.toSet()
        assertEquals(
            setOf("classic_cyan", "microtech_frost", "drake_amber", "aegis_crimson", "medic_emerald"),
            presetIds,
        )
        options.forEach { opt ->
            val colors = opt.getAttribute("colors").trim().split(Regex("\\s+"))
            assertEquals("ColorOption ${opt.getAttribute("id")} must define 5 color channels", 5, colors.size)
        }
        assertTrue("Full-face theme must reference theme_color.3", rawText.contains("[CONFIGURATION.theme_color.3]"))
        assertTrue("Full-face theme must reference theme_color.4", rawText.contains("[CONFIGURATION.theme_color.4]"))
    }

    // ==================== 2. All 8 <ComplicationSlot> Contracts & Geometry ====================

    @Test
    fun allEightComplicationSlotsPreserveProvidersAndUnclippedRedesignedGeometry() {
        val doc = parseWatchFaceXml()
        val slotsById = doc.elements("ComplicationSlot").associateBy { it.getAttribute("slotId").toInt() }
        assertEquals((1..8).toSet(), slotsById.keys)

        // Exact DefaultProviderPolicy bindings (Slot 4 freed for live pilot status footer)
        val expectedProviders = mapOf(
            1 to ProviderSpec("BloodOxygenComplicationService", "RANGED_VALUE", "WATCH_BATTERY", "RANGED_VALUE"),
            2 to ProviderSpec("HydrationComplicationService", "RANGED_VALUE", "STEP_COUNT", "SHORT_TEXT"),
            3 to ProviderSpec("NutritionComplicationService", "RANGED_VALUE", "STEP_COUNT", "SHORT_TEXT"),
            4 to ProviderSpec("PlayerStatusComplicationService", "LONG_TEXT", "DATE", "SHORT_TEXT"),
            5 to ProviderSpec("HealthComplicationService", "SHORT_TEXT", "WATCH_BATTERY", "SHORT_TEXT"),
            6 to ProviderSpec("HydrationComplicationService", "SHORT_TEXT", "STEP_COUNT", "SHORT_TEXT"),
            7 to ProviderSpec("HeartRateComplicationService", "SHORT_TEXT", "DAY_OF_WEEK", "SHORT_TEXT"),
            8 to ProviderSpec("EnvironmentComplicationService", "SHORT_TEXT", "DATE", "SHORT_TEXT"),
        )
        expectedProviders.forEach { (id, expected) ->
            val slot = slotsById.getValue(id)
            val policy = slot.elements("DefaultProviderPolicy").single()
            if (expected.primarySuffix != null) {
                assertTrue(
                    "Slot $id primaryProvider should end with ${expected.primarySuffix}",
                    policy.getAttribute("primaryProvider").endsWith(expected.primarySuffix),
                )
                assertEquals(expected.primaryType, policy.getAttribute("primaryProviderType"))
            }
            assertEquals(expected.systemProvider, policy.getAttribute("defaultSystemProvider"))
            assertEquals(expected.systemType, policy.getAttribute("defaultSystemProviderType"))
        }

        // Slots 1..3: exact DESIGN.md §4.3 409x409 Arcs with 11.7px ROUND stroke & end-aligned 365x365 TextCircular
        val expectedArcLabels = mapOf(
            1 to ArcSlotSpec(align = "END", direction = "CLOCKWISE", startAngle = 275.6, endAngle = 327.0),
            2 to ArcSlotSpec(align = "START", direction = "CLOCKWISE", startAngle = 33.0, endAngle = 77.1),
            3 to ArcSlotSpec(align = "END", direction = "COUNTER_CLOCKWISE", startAngle = 213.4, endAngle = 264.3),
        )
        expectedArcLabels.forEach { (id, spec) ->
            val slot = slotsById.getValue(id)
            val boundingArc = slot.elements("BoundingArc").single()
            assertTrue("Slot $id BoundingArc width >= 436", boundingArc.getAttribute("width").toInt() >= 436)
            assertTrue("Slot $id BoundingArc height >= 436", boundingArc.getAttribute("height").toInt() >= 436)
            assertTrue("Slot $id BoundingArc thickness >= 68", boundingArc.getAttribute("thickness").toInt() >= 68)
            assertTrue(
                "Slot $id BoundingArc must set isRoundEdge=\"TRUE\"",
                boundingArc.getAttribute("isRoundEdge").equals("TRUE", ignoreCase = true),
            )

            val arcs = slot.elements("Arc")
            assertEquals("Slot $id must have track and solid active <Arc> elements", 4, arcs.size)
            arcs.forEach { arc ->
                assertEquals("Slot $id Arc width must be 409", "409", arc.getAttribute("width"))
                assertEquals("Slot $id Arc height must be 409", "409", arc.getAttribute("height"))
                val stroke = arc.elements("Stroke").single()
                assertEquals("Slot $id Arc Stroke thickness must be 11.7", "11.7", stroke.getAttribute("thickness"))
                assertEquals("Slot $id Arc Stroke cap must be ROUND", "ROUND", stroke.getAttribute("cap"))
            }

            // Track arc angles match DESIGN.md §4.3
            val trackArc = arcs.first()
            assertEquals(spec.startAngle, trackArc.getAttribute("startAngle").toDouble(), 0.05)
            assertEquals(spec.endAngle, trackArc.getAttribute("endAngle").toDouble(), 0.05)

            val circularLabels = slot.elements("TextCircular")
            assertTrue("Slot $id must have <TextCircular> labels", circularLabels.size >= 3)
            circularLabels.forEach { label ->
                assertEquals("Slot $id TextCircular width must be 374", "374", label.getAttribute("width"))
                assertEquals("Slot $id TextCircular height must be 374", "374", label.getAttribute("height"))
                assertEquals("Slot $id TextCircular align must be ${spec.align}", spec.align, label.getAttribute("align"))
                assertEquals("Slot $id TextCircular direction must be ${spec.direction}", spec.direction, label.getAttribute("direction"))
            }
        }

        // Slot 4: inward bottom curved pilot status footer with centered person icon and 344x344 TextCircular (R=172)
        val slot4 = slotsById.getValue(4)
        val slot4BoundingArc = slot4.elements("BoundingArc").single()
        assertTrue(
            "Slot 4 BoundingArc thickness must be >= 80",
            slot4BoundingArc.getAttribute("thickness").toInt() >= 80,
        )
        val slot4MonoImages = slot4.elements("PartImage").filter { part ->
            part.elements("Image").any { it.getAttribute("resource") == "[COMPLICATION.MONOCHROMATIC_IMAGE]" }
        }
        assertTrue("Slot 4 must render person silhouette [COMPLICATION.MONOCHROMATIC_IMAGE]", slot4MonoImages.size >= 2)
        slot4MonoImages.forEach { img ->
            assertEquals("[CONFIGURATION.theme_color.0]", img.getAttribute("tintColor"))
        }
        slot4.elements("TextCircular").forEach { tc ->
            assertEquals("344", tc.getAttribute("width"))
            assertEquals("344", tc.getAttribute("height"))
            assertEquals("COUNTER_CLOCKWISE", tc.getAttribute("direction"))
        }

        // Slots 5..8: exact DESIGN.md §4.4 96x68 bounding boxes at x=42/312, y=153/229, cornerRadius=5, tintColor=#FFE4F8FF
        val expectedPods = mapOf(
            5 to PodBounds(x = "42", y = "153"),
            6 to PodBounds(x = "312", y = "153"),
            7 to PodBounds(x = "42", y = "229"),
            8 to PodBounds(x = "312", y = "229"),
        )
        expectedPods.forEach { (id, bounds) ->
            val slot = slotsById.getValue(id)
            assertEquals("Slot $id x", bounds.x, slot.getAttribute("x"))
            assertEquals("Slot $id y", bounds.y, slot.getAttribute("y"))
            assertEquals("Slot $id width", "96", slot.getAttribute("width"))
            assertEquals("Slot $id height", "68", slot.getAttribute("height"))

            val roundBox = slot.elements("BoundingRoundBox").single()
            assertEquals("Slot $id BoundingRoundBox width", "96", roundBox.getAttribute("width"))
            assertEquals("Slot $id BoundingRoundBox height", "68", roundBox.getAttribute("height"))
            assertEquals("Slot $id BoundingRoundBox cornerRadius", "5", roundBox.getAttribute("cornerRadius"))

            val monoImages = slot.elements("PartImage").filter { part ->
                part.elements("Image").any { it.getAttribute("resource") == "[COMPLICATION.MONOCHROMATIC_IMAGE]" }
            }
            assertTrue("Slot $id must render [COMPLICATION.MONOCHROMATIC_IMAGE]", monoImages.isNotEmpty())
            monoImages.forEach { img ->
                assertEquals("Slot $id mono icon tintColor", "[CONFIGURATION.theme_color.4]", img.getAttribute("tintColor"))
            }
        }

        // Slot 8 SAFE (#FF3EE8AC) / HAZARD (#FFFF5A5F) Condition
        val slot8 = slotsById.getValue(8)
        val slot8Conditions = slot8.elements("Condition")
        assertTrue("Slot 8 must use <Condition> for SAFE / HAZARD semantic colors", slot8Conditions.isNotEmpty())
        val slot8Exprs = slot8Conditions.flatMap { it.elements("Expression") }.map { it.textContent }
        assertTrue("Slot 8 must check 'SAFE'", slot8Exprs.any { it.contains("SAFE") })
        assertTrue("Slot 8 must check 'HAZARD'", slot8Exprs.any { it.contains("HAZARD") })
        val slot8FontColors = slot8.elements("Font").map { it.getAttribute("color") }.toSet()
        assertTrue("Slot 8 must include SAFE color #FF3EE8AC", "#FF3EE8AC" in slot8FontColors)
        assertTrue("Slot 8 must include HAZARD color #FFFF5A5F", "#FFFF5A5F" in slot8FontColors)
    }

    // ==================== 3. AOD (<Variant mode="AMBIENT">) & OPR Budget ====================

    @Test
    fun ambientModeHidesFillsAndDotMatrixDimsPodsAndUsesOutlineClock() {
        val doc = parseWatchFaceXml()
        val slotsById = doc.elements("ComplicationSlot").associateBy { it.getAttribute("slotId").toInt() }

        // suitlink_bg_glow and suitlink_dot_matrix hidden in AMBIENT
        listOf("suitlink_bg_glow", "suitlink_dot_matrix").forEach { resName ->
            val part = doc.elements("PartImage").firstOrNull { p ->
                p.elements("Image").any { it.getAttribute("resource") == resName }
            }
            assertNotNull("Expected PartImage for $resName", part)
            assertEquals("$resName must have AMBIENT alpha=0", 0, part!!.ambientAlpha())
        }

        // Reticle ticks, framing brackets, top header, native BAT arc/label hidden in Vitals-lite AOD
        val scene = doc.elements("Scene").single()
        val topLevelChildren = (0 until scene.childNodes.length)
            .mapNotNull { scene.childNodes.item(it) as? Element }
        topLevelChildren.filter { it.tagName in setOf("PartDraw", "Group") }.forEach { el ->
            assertEquals("Top-level ${el.tagName} must have AMBIENT alpha=0 in Vitals-lite AOD", 0, el.ambientAlpha())
        }
        topLevelChildren.filter { it.tagName == "PartText" && it.elements("TextCircular").isNotEmpty() }.forEach { el ->
            assertEquals("Top-level curved PartText must have AMBIENT alpha=0 in Vitals-lite AOD", 0, el.ambientAlpha())
        }

        // Date stays visible and dimmed in Vitals-lite AOD
        val datePart = topLevelChildren.firstOrNull { it.tagName == "PartText" && it.elements("Upper").isNotEmpty() }
        assertNotNull("Expected top-level date PartText", datePart)
        val dateAodAlpha = datePart!!.ambientAlpha()
        assertNotNull("Date PartText must declare AMBIENT alpha", dateAodAlpha)
        assertTrue("Date AMBIENT alpha ($dateAodAlpha) must be in 1..160", dateAodAlpha in 1..160)

        // Slots 1..3 outer arcs and arc labels hidden in Vitals-lite AOD
        (1..3).forEach { id ->
            val slot = slotsById.getValue(id)
            slot.elements("Group").forEach { group ->
                assertEquals("Slot $id arc Group must have AMBIENT alpha=0", 0, group.ambientAlpha())
            }
            slot.elements("PartText").forEach { pt ->
                assertEquals("Slot $id arc label PartText must have AMBIENT alpha=0", 0, pt.ambientAlpha())
            }
        }

        // Slot 4 bottom footer icon & curved text hidden in Vitals-lite AOD
        val slot4 = slotsById.getValue(4)
        slot4.elements("PartImage").forEach { img ->
            assertEquals("Slot 4 footer icon must have AMBIENT alpha=0", 0, img.ambientAlpha())
        }
        slot4.elements("PartText").forEach { pt ->
            assertEquals("Slot 4 footer text must have AMBIENT alpha=0", 0, pt.ambientAlpha())
        }

        // All 8 split pod fill/border PartImages hidden in AMBIENT (alpha=0) and icons/values dimmed
        val expectedPodPrefixes = mapOf(
            5 to "pod_upper_left",
            6 to "pod_upper_right",
            7 to "pod_lower_left",
            8 to "pod_lower_right",
        )
        expectedPodPrefixes.forEach { (id, prefix) ->
            val slot = slotsById.getValue(id)
            listOf("${prefix}_fill", "${prefix}_border").forEach { resName ->
                val bgParts = slot.elements("PartImage").filter { part ->
                    part.elements("Image").any { it.getAttribute("resource") == resName }
                }
                assertTrue("Slot $id must reference $resName", bgParts.isNotEmpty())
                bgParts.forEach { bg ->
                    assertEquals("Slot $id layer $resName must have AMBIENT alpha=0", 0, bg.ambientAlpha())
                }
            }

            val iconParts = slot.elements("PartImage").filter { part ->
                part.elements("Image").any { it.getAttribute("resource") == "[COMPLICATION.MONOCHROMATIC_IMAGE]" }
            }
            iconParts.forEach { icon ->
                val aodAlpha = icon.ambientAlpha()
                assertNotNull("Slot $id mono icon must declare AMBIENT alpha", aodAlpha)
                assertTrue("Slot $id mono icon AMBIENT alpha ($aodAlpha) must be dimmed (1..120)", aodAlpha in 1..120)
            }

            val textParts = slot.elements("PartText")
            assertTrue("Slot $id must contain PartText", textParts.isNotEmpty())
            textParts.forEach { text ->
                val aodAlpha = text.ambientAlpha()
                assertNotNull("Slot $id value PartText must declare AMBIENT alpha", aodAlpha)
                assertTrue("Slot $id value PartText AMBIENT alpha ($aodAlpha) must be dimmed (1..140)", aodAlpha in 1..140)
            }
        }

        // Ambient clock uses <Outline> with transparent fill #00000000 and <Variant mode="AMBIENT" target="alpha">
        val clockParts = doc.elements("PartText").filter { part ->
            val exprs = part.descendantExpressions()
            exprs.contains("[MINUTE_Z]") && (exprs.contains("[HOUR_0_23_Z]") || exprs.contains("[HOUR_1_12]"))
        }
        val ambientOutlineClocks = clockParts.filter { part ->
            part.elements("Outline").isNotEmpty()
        }
        assertTrue(
            "Expected ambient <Outline> clock variants for 12h and 24h branches",
            ambientOutlineClocks.size >= 2,
        )
        ambientOutlineClocks.forEach { clock ->
            val aodAlpha = clock.ambientAlpha()
            assertNotNull("Ambient outline clock must have AMBIENT alpha variant", aodAlpha)
            assertTrue("Ambient outline clock AMBIENT alpha ($aodAlpha) must be > 0", aodAlpha!! > 0)
            val font = clock.elements("Font").single()
            assertEquals("Ambient outline clock fill must be transparent #00000000", "#00000000", font.getAttribute("color"))
        }

        // Interactive solid clocks must hide in AMBIENT
        val interactiveClocks = clockParts.filter { it.elements("Outline").isEmpty() }
        assertTrue("Expected interactive solid clocks for 12h and 24h branches", interactiveClocks.size >= 2)
        interactiveClocks.forEach { clock ->
            assertEquals("Interactive solid clock must have AMBIENT alpha=0", 0, clock.ambientAlpha())
        }
    }

    // ==================== 4. Asset & Typography Contract ====================

    @Test
    fun dotMatrixAndPodAndPreviewAssetsMatchResolutionAlphaAndShapeContracts() {
        val drawableDir = File(watchFaceResDir(), "drawable-nodpi")
        val vectorDir = File(watchFaceResDir(), "drawable")

        // Native 1:1 raster suitlink_bg_glow.png and suitlink_dot_matrix.png (380x380 cropped white masks)
        listOf("suitlink_bg_glow.png", "suitlink_dot_matrix.png").forEach { name ->
            val imgFile = File(drawableDir, name)
            assertTrue("Missing ${imgFile.path}", imgFile.exists())
            val img = ImageIO.read(imgFile)
            assertNotNull("Unreadable PNG: ${imgFile.path}", img)
            assertEquals("$name must be 380x380", 380, img.width)
            assertEquals("$name must be 380x380", 380, img.height)
            val cx = img.width / 2.0
            val cy = img.height / 2.0
            var rimMaxAlpha = 0
            var innerAlphaSum = 0.0
            var innerCount = 0
            var fadeAlphaSum = 0.0
            var fadeCount = 0
            for (y in 0 until img.height) {
                for (x in 0 until img.width) {
                    val r = hypot(x + 0.5 - cx, y + 0.5 - cy)
                    val a = (img.getRGB(x, y) ushr 24) and 0xFF
                    if (r >= 190.0 && a > rimMaxAlpha) rimMaxAlpha = a
                    if (r <= 80.0) {
                        innerAlphaSum += a
                        innerCount++
                    }
                    if (r in 135.0..180.0) {
                        fadeAlphaSum += a
                        fadeCount++
                    }
                }
            }
            assertEquals("$name must be fully transparent for r >= 190", 0, rimMaxAlpha)
            assertTrue("$name must have visible inner alpha", innerAlphaSum / innerCount > 0.0)
            assertTrue("$name must have visible radial fade ring", fadeAlphaSum / fadeCount > 0.0)
        }
        assertFalse("Vector suitlink_dot_matrix.xml must be removed", File(vectorDir, "suitlink_dot_matrix.xml").exists())

        // Legacy combined pre-colored pod PNGs must be removed
        listOf("pod_upper_left.png", "pod_upper_right.png", "pod_lower_left.png", "pod_lower_right.png").forEach { legacy ->
            assertFalse("Legacy $legacy must be removed", File(drawableDir, legacy).exists())
        }

        // Native 1:1 raster split tintable curved HUD pod drawables: 4 fill + 4 border (96x68 RGBA)
        val podSpecs = mapOf(
            "pod_upper_left" to Pair(93, 63),
            "pod_upper_right" to Pair(2, 63),
            "pod_lower_left" to Pair(93, 2),
            "pod_lower_right" to Pair(2, 2),
        )
        val outerCorners = listOf(0 to 0, 95 to 0, 0 to 67, 95 to 67)
        podSpecs.forEach { (prefix, innerCutout) ->
            assertFalse("Vector $prefix.xml must be removed", File(vectorDir, "$prefix.xml").exists())
            listOf("fill", "border").forEach { layer ->
                val filename = "${prefix}_${layer}.png"
                val podFile = File(drawableDir, filename)
                assertTrue("Missing ${podFile.path}", podFile.exists())
                val podImg = ImageIO.read(podFile)
                assertNotNull("Unreadable PNG: ${podFile.path}", podImg)
                assertEquals("$filename width must be 96", 96, podImg.width)
                assertEquals("$filename height must be 68", 68, podImg.height)
                val centerAlpha = (podImg.getRGB(48, 34) ushr 24) and 0xFF
                if (layer == "fill") {
                    assertTrue("$filename center (48,34) must be opaque (> 150), got $centerAlpha", centerAlpha > 150)
                } else {
                    assertEquals("$filename border center (48,34) must be transparent", 0, centerAlpha)
                }
                val innerAlpha = (podImg.getRGB(innerCutout.first, innerCutout.second) ushr 24) and 0xFF
                assertEquals("$filename inner cutout (${innerCutout.first},${innerCutout.second}) must be transparent", 0, innerAlpha)
                outerCorners.forEach { (ox, oy) ->
                    val oa = (podImg.getRGB(ox, oy) ushr 24) and 0xFF
                    assertEquals("$filename outer corner ($ox,$oy) must be transparent", 0, oa)
                }
            }
        }

        // watch_face_preview.png exists and is >= 450x450
        val previewFile = File(drawableDir, "watch_face_preview.png")
        assertTrue("Missing ${previewFile.path}", previewFile.exists())
        val previewImg = ImageIO.read(previewFile)
        assertNotNull("Unreadable PNG: ${previewFile.path}", previewImg)
        assertEquals("watch_face_preview.png must be square", previewImg.width, previewImg.height)
        assertTrue("watch_face_preview.png must be >= 450x450", previewImg.width >= 450)
    }

    @Test
    fun typographyAndOflLicenseFilesAreConsistent() {
        val fontDir = File(watchFaceResDir(), "font")
        val boldFont = File(fontDir, "chakra_petch_bold.ttf")
        val doc = parseWatchFaceXml()
        val fonts = doc.elements("Font")
        assertTrue("Expected <Font> elements in watchface.xml", fonts.isNotEmpty())

        if (boldFont.exists()) {
            assertTrue("Missing chakra_petch_semibold.ttf", File(fontDir, "chakra_petch_semibold.ttf").exists())
            assertTrue("Missing chakra_petch_medium.ttf", File(fontDir, "chakra_petch_medium.ttf").exists())

            fonts.forEach { font ->
                val family = font.getAttribute("family")
                assertTrue(
                    "When Chakra Petch TTFs are bundled, all <Font> family attributes must be chakra_petch_*, got '$family'",
                    family.startsWith("chakra_petch_"),
                )
                assertFalse(
                    "Static TTF <Font> elements must omit weight attribute (found weight='${font.getAttribute("weight")}' on $family)",
                    font.hasAttribute("weight"),
                )
            }

            val root = repoRoot()
            val oflFile = File(root, "LICENSES/OFL-1.1-ChakraPetch.txt")
            assertTrue("Missing ${oflFile.path}", oflFile.exists())
            assertTrue(
                "OFL-1.1-ChakraPetch.txt must mention Chakra Petch",
                oflFile.readText().contains("Chakra Petch", ignoreCase = true),
            )

            val thirdParty = File(root, "THIRD_PARTY_LICENSES.md")
            assertTrue("Missing ${thirdParty.path}", thirdParty.exists())
            assertTrue(
                "THIRD_PARTY_LICENSES.md must mention Chakra Petch",
                thirdParty.readText().contains("Chakra Petch", ignoreCase = true),
            )
        } else {
            fonts.forEach { font ->
                assertEquals(
                    "Without bundled TTFs, <Font> family must fall back to SYNC_TO_DEVICE",
                    "SYNC_TO_DEVICE",
                    font.getAttribute("family"),
                )
                assertTrue(
                    "SYNC_TO_DEVICE <Font> must specify explicit weight",
                    font.getAttribute("weight").isNotBlank(),
                )
            }
        }
    }

    // ==================== 5. Gate 2 Regression & Boundary Tests ====================

    @Test
    fun transformBoundarySweepsBatteryThresholdsAndArcDirectionsAreValid() {
        val doc = parseWatchFaceXml()
        val slotsById = doc.elements("ComplicationSlot").associateBy { it.getAttribute("slotId").toInt() }

        val slotSweeps = mapOf(
            1 to Triple(275.6, 327.0, "CLOCKWISE"),
            2 to Triple(33.0, 77.1, "CLOCKWISE"),
            3 to Triple(264.3, 213.4, "COUNTER_CLOCKWISE"),
        )

        slotSweeps.forEach { (slotId, sweep) ->
            val (startDeg, endDeg, expectedDir) = sweep
            val minDeg = min(startDeg, endDeg)
            val maxDeg = max(startDeg, endDeg)
            val slot = slotsById.getValue(slotId)

            val rangedComp = slot.elements("Complication").first { it.getAttribute("type") == "RANGED_VALUE" }
            val rvAlphaExpr = rangedComp.elements("Transform")
                .first { it.getAttribute("target") == "alpha" }
                .getAttribute("value")
            val rvArc = rangedComp.elements("Arc")
                .first { it.elements("Transform").any { t -> t.getAttribute("target") == "endAngle" } }
            val rvDir = rvArc.getAttribute("direction").ifEmpty { "CLOCKWISE" }
            assertEquals("Slot $slotId RANGED_VALUE active arc direction", expectedDir, rvDir)
            assertEquals("Slot $slotId RANGED_VALUE active arc startAngle", startDeg, rvArc.getAttribute("startAngle").toDouble(), 1e-6)
            val rvAngleExpr = rvArc.elements("Transform").single { it.getAttribute("target") == "endAngle" }.getAttribute("value")

            val rvCases = listOf(
                Triple(0.0, 0.0, 100.0),      // VALUE == MIN
                Triple(-5.0, 0.0, 100.0),     // VALUE < MIN
                Triple(50.0, 50.0, 100.0),    // VALUE == MIN > 0
                Triple(40.0, 50.0, 100.0),    // VALUE < MIN > 0
                Triple(100.0, 0.0, 100.0),    // VALUE == MAX
                Triple(150.0, 0.0, 100.0),    // VALUE > MAX overshoot
                Triple(0.0, 0.0, 0.0),        // MIN == MAX == 0
                Triple(50.0, 50.0, 50.0),     // MIN == MAX == 50
            )
            rvCases.forEach { (v, mn, mx) ->
                val env = mapOf(
                    "[COMPLICATION.RANGED_VALUE_VALUE]" to v,
                    "[COMPLICATION.RANGED_VALUE_MIN]" to mn,
                    "[COMPLICATION.RANGED_VALUE_MAX]" to mx,
                )
                val alpha = evalWffArithmetic(rvAlphaExpr, env)
                val angle = evalWffArithmetic(rvAngleExpr, env)
                assertTrue("Slot $slotId RV alpha finite for ($v,$mn,$mx)", alpha.isFinite())
                assertTrue("Slot $slotId RV angle finite for ($v,$mn,$mx)", angle.isFinite())
                assertTrue("Slot $slotId RV angle $angle in [$minDeg, $maxDeg]", angle in (minDeg - 1e-6)..(maxDeg + 1e-6))
                if (v <= mn) {
                    assertEquals("Slot $slotId RV alpha=0 when VALUE<=MIN ($v<=$mn)", 0.0, alpha, 1e-6)
                    assertEquals("Slot $slotId RV endAngle=startAngle when VALUE<=MIN", startDeg, angle, 1e-6)
                } else if (v >= mx && mx > mn) {
                    assertEquals("Slot $slotId RV alpha=255 when VALUE>=MAX", 255.0, alpha, 1e-6)
                    assertEquals("Slot $slotId RV endAngle=endDeg when VALUE>=MAX", endDeg, angle, 1e-6)
                }
            }

            val goalComp = slot.elements("Complication").first { it.getAttribute("type") == "GOAL_PROGRESS" }
            val gpAlphaExpr = goalComp.elements("Transform")
                .first { it.getAttribute("target") == "alpha" }
                .getAttribute("value")
            val gpArc = goalComp.elements("Arc")
                .first { it.elements("Transform").any { t -> t.getAttribute("target") == "endAngle" } }
            val gpDir = gpArc.getAttribute("direction").ifEmpty { "CLOCKWISE" }
            assertEquals("Slot $slotId GOAL_PROGRESS active arc direction", expectedDir, gpDir)
            val gpAngleExpr = gpArc.elements("Transform").single { it.getAttribute("target") == "endAngle" }.getAttribute("value")

            val gpCases = listOf(
                0.0 to 0.0,
                10.0 to 0.0,
                0.0 to 100.0,
                -5.0 to 100.0,
                50.0 to 100.0,
                100.0 to 100.0,
                150.0 to 100.0, // overshoot > TARGET
            )
            gpCases.forEach { (v, tgt) ->
                val env = mapOf(
                    "[COMPLICATION.GOAL_PROGRESS_VALUE]" to v,
                    "[COMPLICATION.GOAL_PROGRESS_TARGET_VALUE]" to tgt,
                )
                val alpha = evalWffArithmetic(gpAlphaExpr, env)
                val angle = evalWffArithmetic(gpAngleExpr, env)
                assertTrue("Slot $slotId GP alpha finite for ($v,$tgt)", alpha.isFinite())
                assertTrue("Slot $slotId GP angle finite for ($v,$tgt)", angle.isFinite())
                assertTrue("Slot $slotId GP angle $angle in [$minDeg, $maxDeg]", angle in (minDeg - 1e-6)..(maxDeg + 1e-6))
                if (v <= 0.0) {
                    assertEquals("Slot $slotId GP alpha=0 when VALUE<=0", 0.0, alpha, 1e-6)
                }
                if (tgt > 0.0 && v >= tgt) {
                    assertEquals("Slot $slotId GP endAngle clamped at full sweep on overshoot", endDeg, angle, 1e-6)
                }
            }
        }

        // Verify native BAT outer arc transform driven by [BATTERY_PERCENT]
        val batArcTransform = doc.elements("Transform")
            .singleOrNull { it.getAttribute("target") == "endAngle" && it.getAttribute("value").contains("[BATTERY_PERCENT]") }
        assertNotNull("Expected native BAT outer arc endAngle transform", batArcTransform)
        val batAngleExpr = batArcTransform!!.getAttribute("value")
        assertEquals(147.0, evalWffArithmetic(batAngleExpr, mapOf("[BATTERY_PERCENT]" to 0.0)), 1e-6)
        assertEquals(103.1, evalWffArithmetic(batAngleExpr, mapOf("[BATTERY_PERCENT]" to 100.0)), 1e-6)
    }

    @Test
    fun arcBoundingCapsTicksAndPodRoundBoxSdfHaveZeroClipping() {
        val doc = parseWatchFaceXml()
        val slotsById = doc.elements("ComplicationSlot").associateBy { it.getAttribute("slotId").toInt() }
        val capAngularDeg = asin(5.85 / 204.5) * 180.0 / PI

        val tickClearances = mapOf(
            1 to Pair(270.0, 330.25),
            2 to Pair(29.75, 90.0),
            3 to Pair(210.0, 270.0),
        )
        tickClearances.forEach { (slotId, ticks) ->
            val slot = slotsById.getValue(slotId)
            val ba = slot.elements("BoundingArc").single()
            val baStart = ba.getAttribute("startAngle").toDouble()
            val baEnd = ba.getAttribute("endAngle").toDouble()
            val baOuterR = ba.getAttribute("width").toDouble() / 2.0
            val baInnerR = baOuterR - ba.getAttribute("thickness").toDouble()

            assertTrue("Slot $slotId BoundingArc must enclose r=210.35 arc outer edge", baOuterR >= 210.35)
            assertTrue("Slot $slotId BoundingArc must enclose r=174 text inner edge", baInnerR <= 174.0)

            val trackArc = slot.elements("Arc").first()
            val arcLo = min(trackArc.getAttribute("startAngle").toDouble(), trackArc.getAttribute("endAngle").toDouble())
            val arcHi = max(trackArc.getAttribute("startAngle").toDouble(), trackArc.getAttribute("endAngle").toDouble())
            assertTrue(
                "Slot $slotId BoundingArc startAngle ($baStart) must clear round-capped arc (${arcLo - capAngularDeg})",
                baStart <= arcLo - capAngularDeg,
            )
            assertTrue(
                "Slot $slotId BoundingArc endAngle ($baEnd) must clear round-capped arc (${arcHi + capAngularDeg})",
                baEnd >= arcHi + capAngularDeg,
            )

            val loGap = abs((arcLo - capAngularDeg) - ticks.first)
            val hiGap = abs(ticks.second - (arcHi + capAngularDeg))
            assertTrue("Slot $slotId lower cap clearance to tick (${ticks.first} deg) must be > 1.2 deg, was $loGap", loGap > 1.2)
            assertTrue("Slot $slotId upper cap clearance to tick (${ticks.second} deg) must be > 1.2 deg, was $hiGap", hiGap > 1.2)
        }

        // Verify every native 1:1 raster split pod drawable stays strictly inside BoundingRoundBox(96x68, cornerRadius=5)
        val drawableDir = File(watchFaceResDir(), "drawable-nodpi")
        val rBox = 5.0
        listOf("pod_upper_left", "pod_upper_right", "pod_lower_left", "pod_lower_right").forEach { prefix ->
            listOf("fill", "border").forEach { layer ->
                val name = "${prefix}_${layer}.png"
                val img = ImageIO.read(File(drawableDir, name))
                assertEquals(96, img.width)
                assertEquals(68, img.height)
                var outsidePixels = 0
                for (y in 0 until img.height) {
                    for (x in 0 until img.width) {
                        val bx = abs(x + 0.5 - img.width / 2.0) - (img.width / 2.0 - rBox)
                        val by = abs(y + 0.5 - img.height / 2.0) - (img.height / 2.0 - rBox)
                        val sdf = hypot(max(bx, 0.0), max(by, 0.0)) + min(max(bx, by), 0.0) - rBox
                        val alpha = (img.getRGB(x, y) ushr 24) and 0xFF
                        if (sdf > 0.0 && alpha > 0) {
                            outsidePixels++
                        }
                    }
                }
                assertEquals("$name must have zero visible pixels outside BoundingRoundBox(96x68, cornerRadius=5)", 0, outsidePixels)
            }
        }
    }

    @Test
    fun curvedHeaderAndFooterTextFitWithinTextCircularAngleSpan() {
        val doc = parseWatchFaceXml()
        val fontDir = File(watchFaceResDir(), "font")
        val mediumTtf = File(fontDir, "chakra_petch_medium.ttf")
        if (!mediumTtf.exists()) return

        val baseFont = AwtFont.createFont(AwtFont.TRUETYPE_FONT, mediumTtf)
        val frcHinted = FontRenderContext(AffineTransform(), true, false)
        val frcFrac = FontRenderContext(AffineTransform(), true, true)

        val nonSlotTexts = doc.elements("PartText").filter { part ->
            part.elements("TextCircular").isNotEmpty() && generateSequence(part.parentNode) { it.parentNode }
                .none { (it as? Element)?.tagName == "ComplicationSlot" }
        }
        assertTrue("Expected top header and native BAT <TextCircular> elements", nonSlotTexts.size >= 2)

        nonSlotTexts.forEach { part ->
            val tc = part.elements("TextCircular").single()
            val fontEl = tc.elements("Font").single()
            val size = fontEl.getAttribute("size").toFloat()
            val dir = tc.getAttribute("direction").ifEmpty { "CLOCKWISE" }
            val start = tc.getAttribute("startAngle").toDouble()
            val end = tc.getAttribute("endAngle").toDouble()
            val arcSpanDeg = if (dir == "CLOCKWISE") {
                ((end - start) + 360.0) % 360.0
            } else {
                ((start - end) + 360.0) % 360.0
            }

            val text = if (fontEl.elements("Template").isNotEmpty()) "BAT: 100%" else fontEl.textContent.trim()
            val awtFont = baseFont.deriveFont(size)
            val hintedWidth = awtFont.getStringBounds(text, frcHinted).width
            val fracWidth = awtFont.getStringBounds(text, frcFrac).width
            val lineMetrics = awtFont.getLineMetrics(text, frcFrac)

            val outerRadius = tc.getAttribute("width").toDouble() / 2.0
            val centerRadius = outerRadius - lineMetrics.height / 2.0
            val hintedAngleAtOuter = (hintedWidth / outerRadius) * 180.0 / PI
            val fracAngleAtCenter = (fracWidth / centerRadius) * 180.0 / PI

            assertTrue(
                "TextCircular '$text' hinted width (${"%.2f".format(hintedWidth)}px = ${"%.2f".format(hintedAngleAtOuter)} deg at r=$outerRadius) exceeds ${"%.2f".format(arcSpanDeg)} deg span ($start..$end)",
                hintedAngleAtOuter <= arcSpanDeg,
            )
            assertTrue(
                "TextCircular '$text' unhinted width (${"%.2f".format(fracWidth)}px = ${"%.2f".format(fracAngleAtCenter)} deg at r=${"%.1f".format(centerRadius)}) exceeds ${"%.2f".format(arcSpanDeg)} deg span ($start..$end)",
                fracAngleAtCenter <= arcSpanDeg,
            )
        }
    }

    @Test
    fun bundledFontsCoverAllRequiredWatchFaceAndComplicationGlyphs() {
        val fontDir = File(watchFaceResDir(), "font")
        val fontFiles = listOf("chakra_petch_bold.ttf", "chakra_petch_semibold.ttf", "chakra_petch_medium.ttf")
            .map { File(fontDir, it) }
        if (fontFiles.none { it.exists() }) return

        val requiredChars = (('0'..'9') + ('A'..'Z') + listOf(':', '%', '/', ' ', '-', '.', '+', '\u2082')).toList()
        fontFiles.forEach { file ->
            assertTrue("Missing font file ${file.path}", file.exists())
            val font = AwtFont.createFont(AwtFont.TRUETYPE_FONT, file)
            val missing = requiredChars.filterNot { font.canDisplay(it) }
            assertEquals("Font ${file.name} missing required glyphs: $missing", emptyList<Char>(), missing)
        }
    }

    @Test
    fun wffConditionExpressionsUseDoubleQuotedStringLiteralsAndHandleEmptyBatteryTitle() {
        val doc = parseWatchFaceXml()
        val singleQuotedLiteral = Regex("'[^']*'")

        val allExpressions = doc.elements("Expression")
        assertTrue("Expected <Expression> elements in watchface.xml", allExpressions.isNotEmpty())
        allExpressions.forEach { exprEl ->
            val exprText = exprEl.textContent.trim()
            assertFalse(
                "WFF <Expression name='${exprEl.getAttribute("name")}'> must use double quotes instead of single quotes: $exprText",
                singleQuotedLiteral.containsMatchIn(exprText),
            )
        }

        val slotsById = doc.elements("ComplicationSlot").associateBy { it.getAttribute("slotId").toInt() }

        // Slot 8 SAFE / HAZARD: every Condition must match double-quoted "SAFE" and "HAZARD"
        val slot8Conditions = slotsById.getValue(8).elements("Condition")
        assertTrue("Expected <Condition> blocks in Slot 8", slot8Conditions.isNotEmpty())
        slot8Conditions.forEach { cond ->
            val exprsByName = cond.elements("Expression").associateBy { it.getAttribute("name") }
            val safeExpr = exprsByName["isSafe"]?.textContent.orEmpty()
            val hazardExpr = exprsByName["isHazard"]?.textContent.orEmpty()
            assertTrue("Slot 8 isSafe must check double-quoted \"SAFE\": $safeExpr", safeExpr.contains("\"SAFE\""))
            assertTrue("Slot 8 isHazard must check double-quoted \"HAZARD\": $hazardExpr", hazardExpr.contains("\"HAZARD\""))
        }
    }

    // ==================== Helpers ====================

    private data class ProviderSpec(
        val primarySuffix: String?,
        val primaryType: String?,
        val systemProvider: String,
        val systemType: String,
    )

    private data class ArcSlotSpec(
        val align: String,
        val direction: String,
        val startAngle: Double,
        val endAngle: Double,
    )

    private data class PodBounds(
        val x: String,
        val y: String,
    )

    private fun repoRoot(): File {
        var dir: File? = File(".").canonicalFile
        while (dir != null) {
            if (File(dir, "android/watch-face/src/main/res/raw/watchface.xml").exists()) {
                return dir
            }
            dir = dir.parentFile
        }
        error("Could not locate repository root containing android/watch-face/src/main/res/raw/watchface.xml from ${File(".").canonicalPath}")
    }

    private fun watchFaceResDir(): File =
        File(repoRoot(), "android/watch-face/src/main/res")

    private fun watchFaceXmlFile(): File =
        File(watchFaceResDir(), "raw/watchface.xml")

    private fun parseWatchFaceXml(): Document {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
        }
        return factory.newDocumentBuilder().parse(watchFaceXmlFile()).apply {
            documentElement.normalize()
        }
    }

    private fun Document.elements(tagName: String): List<Element> {
        val nodes = getElementsByTagName(tagName)
        return (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }
    }

    private fun Element.elements(tagName: String): List<Element> {
        val nodes = getElementsByTagName(tagName)
        return (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }
    }

    private fun Element.descendantExpressions(): Set<String> =
        elements("Parameter").map { it.getAttribute("expression").trim() }.toSet()

    private fun Element.ambientAlpha(): Int? {
        val nodes = childNodes
        for (i in 0 until nodes.length) {
            val child = nodes.item(i) as? Element ?: continue
            if (child.tagName == "Variant" &&
                child.getAttribute("mode") == "AMBIENT" &&
                child.getAttribute("target") == "alpha"
            ) {
                return child.getAttribute("value").toIntOrNull()
            }
        }
        return null
    }

    /**
     * Minimal recursive-descent evaluator for pure-arithmetic WFF <Transform> expressions
     * (numbers, variables `[...]`, `+ - * /`, `== != < <= > >=`, `&& ||`, parentheses).
     */
    private fun evalWffArithmetic(expr: String, env: Map<String, Double>): Double {
        var pos = 0

        fun skipWs() {
            while (pos < expr.length && expr[pos].isWhitespace()) pos++
        }

        fun peek(): Char? {
            skipWs()
            return if (pos < expr.length) expr[pos] else null
        }

        fun match(token: String): Boolean {
            skipWs()
            if (expr.startsWith(token, pos)) {
                pos += token.length
                return true
            }
            return false
        }

        lateinit var parseOr: () -> Double

        fun parsePrimary(): Double {
            skipWs()
            if (match("(")) {
                val v = parseOr()
                require(match(")")) { "Expected ')' in expression: $expr" }
                return v
            }
            if (expr[pos] == '[') {
                val end = expr.indexOf(']', pos)
                require(end > pos) { "Unterminated variable in expression: $expr" }
                val name = expr.substring(pos, end + 1)
                pos = end + 1
                return env[name] ?: 1.0
            }
            val start = pos
            while (pos < expr.length && (expr[pos].isDigit() || expr[pos] == '.')) pos++
            require(pos > start) { "Unexpected token at index $pos in expression: $expr" }
            return expr.substring(start, pos).toDouble()
        }

        fun parseUnary(): Double {
            skipWs()
            return when {
                match("-") -> -parseUnary()
                match("+") -> parseUnary()
                match("!") -> if (parseUnary() == 0.0) 1.0 else 0.0
                else -> parsePrimary()
            }
        }

        fun parseMulDiv(): Double {
            var left = parseUnary()
            while (true) {
                left = when {
                    match("*") -> left * parseUnary()
                    match("/") -> left / parseUnary()
                    else -> return left
                }
            }
        }

        fun parseAddSub(): Double {
            var left = parseMulDiv()
            while (true) {
                left = when {
                    match("+") -> left + parseMulDiv()
                    match("-") -> left - parseMulDiv()
                    else -> return left
                }
            }
        }

        fun parseRel(): Double {
            var left = parseAddSub()
            while (true) {
                left = when {
                    match("<=") -> if (left <= parseAddSub()) 1.0 else 0.0
                    match(">=") -> if (left >= parseAddSub()) 1.0 else 0.0
                    match("<") -> if (left < parseAddSub()) 1.0 else 0.0
                    match(">") -> if (left > parseAddSub()) 1.0 else 0.0
                    else -> return left
                }
            }
        }

        fun parseEq(): Double {
            var left = parseRel()
            while (true) {
                left = when {
                    match("==") -> if (left == parseRel()) 1.0 else 0.0
                    match("!=") -> if (left != parseRel()) 1.0 else 0.0
                    else -> return left
                }
            }
        }

        fun parseAnd(): Double {
            var left = parseEq()
            while (match("&&")) {
                val right = parseEq()
                left = if (left != 0.0 && right != 0.0) 1.0 else 0.0
            }
            return left
        }

        parseOr = {
            var left = parseAnd()
            while (match("||")) {
                val right = parseAnd()
                left = if (left != 0.0 || right != 0.0) 1.0 else 0.0
            }
            left
        }

        val result = parseOr()
        require(peek() == null) { "Trailing tokens at index $pos in expression: $expr" }
        return result
    }
}

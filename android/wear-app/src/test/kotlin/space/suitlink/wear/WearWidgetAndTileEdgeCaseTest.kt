package space.suitlink.wear

import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import space.suitlink.protocol.ConnectionState
import space.suitlink.protocol.PlayerTelemetrySnapshot
import space.suitlink.protocol.SuitLinkConfig
import space.suitlink.protocol.ThemePreset
import space.suitlink.wear.data.WatchBridgeState
import space.suitlink.wear.ui.resolveOfflineStatusText
import space.suitlink.wear.ui.suitLinkPaletteFor
import space.suitlink.wear.widget.WidgetRefreshCoordinator
import space.suitlink.wear.widget.formatWidgetLocationText
import space.suitlink.wear.widget.renderWidgetBackdropPixels
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Edge-case tests for `SuitLinkWearWidget`, `SuitLinkLegacyTileService`,
 * `WidgetRefreshCoordinator`, and procedural backdrop rendering across all 21 themes.
 */
class WearWidgetAndTileEdgeCaseTest {

    @Test
    fun allBridgeAndConnectionStatesResolveCleanOfflineCopyAndWidgetLabels() {
        val cases = listOf(
            Triple(WatchBridgeState(phoneReachable = false, bridgeRunning = false), ConnectionState.DISCONNECTED, "PHONE OFFLINE" to "Connect watch to phone"),
            Triple(WatchBridgeState(phoneReachable = true, bridgeRunning = false), ConnectionState.DISCONNECTED, "BRIDGE STOPPED" to "Start Bridge on phone"),
            Triple(WatchBridgeState(phoneReachable = true, bridgeRunning = true), ConnectionState.UNAUTHENTICATED, "AUTH REQUIRED" to "Check passphrase on phone"),
            Triple(WatchBridgeState(phoneReachable = true, bridgeRunning = true), ConnectionState.STANDBY_FRONT_END, "UPLINK STANDBY" to "Star Citizen in menu"),
            Triple(WatchBridgeState(phoneReachable = true, bridgeRunning = true), ConnectionState.STANDBY_LOADING, "LOADING UNIVERSE" to "Waiting for character..."),
            Triple(WatchBridgeState(phoneReachable = true, bridgeRunning = true, statusDetail = "Timed out"), ConnectionState.DISCONNECTED, "BRIDGE ACTIVE" to "Timed out"),
            Triple(WatchBridgeState(phoneReachable = true, bridgeRunning = true, statusDetail = "   "), ConnectionState.CONNECTING, "BRIDGE ACTIVE" to "Connecting to Star Citizen..."),
        )
        cases.forEach { (bridge, snapState, expected) ->
            assertEquals("Unexpected status copy for $bridge / $snapState", expected, resolveOfflineStatusText(bridge, snapState))
        }

        // All connection states produce non-blank footer status without "null"/"NaN"
        ConnectionState.entries.forEach { state ->
            val snap = PlayerTelemetrySnapshot(connectionState = state)
            val status = snap.formattedConnectionStatus()
            assertTrue("Status blank for $state", status.isNotBlank())
            assertFalse(status.contains("null", ignoreCase = true))
            assertFalse(status.contains("NaN", ignoreCase = true))
        }
    }

    @Test
    fun allNullLiveAndOfflineWidgetFieldsEmitNoDataWithoutNullOrNaN() {
        listOf(ConnectionState.ACTIVE, ConnectionState.INCAPACITATED, ConnectionState.DISCONNECTED, ConnectionState.STANDBY_FRONT_END, ConnectionState.UNAUTHENTICATED)
            .forEach { state ->
                val snap = PlayerTelemetrySnapshot(connectionState = state)
                val rendered = listOf(
                    snap.formattedPercent(snap.healthPct),
                    snap.formattedPercent(snap.bloodOxygenPct),
                    snap.formattedAtmosphere(),
                    snap.formattedTemp(snap.externalTempC),
                    formatWidgetLocationText(snap),
                )
                rendered.forEach { value ->
                    assertEquals("Expected NO_DATA placeholder for $state", PlayerTelemetrySnapshot.NO_DATA, value)
                    assertFalse("Zero 'null' allowed: $value", value.contains("null", ignoreCase = true))
                    assertFalse("Zero 'NaN' allowed: $value", value.contains("NaN", ignoreCase = true))
                }
            }
    }

    @Test
    fun widgetTempFormatterMustNotEmitNaNText() {
        // Real production defect check:
        // SuitLinkWearWidget & SuitLinkLegacyTileService pass snapshot.externalTempC straight
        // into PlayerTelemetrySnapshot.formattedTemp(), which produces "NaN°C" on Float.NaN.
        val nanSnap = PlayerTelemetrySnapshot(connectionState = ConnectionState.ACTIVE, externalTempC = Float.NaN)
        val tempText = nanSnap.formattedTemp(nanSnap.externalTempC)
        assertFalse(
            "PRODUCTION BUG: formattedTemp(Float.NaN) returned '$tempText' instead of NO_DATA",
            tempText.contains("NaN", ignoreCase = true),
        )
    }

    @Test
    fun widgetLocationTextHandlesUltraLongStringsSeparatorsAndSystemFallbacks() {
        val ultraLong = "Area18 — ArcCorp Central Business District Imperial Plaza Docking Bay 04"
        val snapLong = PlayerTelemetrySnapshot(
            connectionState = ConnectionState.ACTIVE,
            locationSystem = "Stanton System",
            locationLocal = ultraLong,
        )
        assertEquals(ultraLong.uppercase(), formatWidgetLocationText(snapLong))

        val blankLocal = snapLong.copy(locationLocal = "   \t  ", locationSystem = "Pyro System")
        assertEquals("PYRO", formatWidgetLocationText(blankLocal))

        val noLocation = snapLong.copy(locationLocal = "", locationSystem = "  ")
        assertEquals(PlayerTelemetrySnapshot.NO_DATA, formatWidgetLocationText(noLocation))

        val offlineLong = snapLong.copy(connectionState = ConnectionState.DISCONNECTED)
        assertEquals(PlayerTelemetrySnapshot.NO_DATA, formatWidgetLocationText(offlineLong))

        val incapacitated = snapLong.copy(connectionState = ConnectionState.INCAPACITATED)
        assertEquals(ultraLong.uppercase(), formatWidgetLocationText(incapacitated))
    }

    @Test
    fun widgetAndLegacyTileDeepLinkIntentContractsAndDeduplicationGroup() {
        // Default null intent falls back cleanly to PAGE_PHYSICAL
        assertEquals(MainActivity.PAGE_PHYSICAL, MainActivity.resolveTargetPage(null))

        val widgetSrc = wearMainFile("kotlin/space/suitlink/wear/widget/SuitLinkWearWidget.kt").readText()
        assertTrue(
            "Widget root tap action must target PAGE_PHYSICAL",
            widgetSrc.contains("putExtra(MainActivity.EXTRA_TARGET_PAGE, MainActivity.PAGE_PHYSICAL)"),
        )
        assertTrue(
            "Widget env/location pill tap action must target PAGE_LOCATION",
            widgetSrc.contains("putExtra(MainActivity.EXTRA_TARGET_PAGE, MainActivity.PAGE_LOCATION)"),
        )
        assertTrue("Widget must use distinct requestCodes 301 and 302", widgetSrc.contains("301") && widgetSrc.contains("302"))
        assertTrue("Widget must apply marquee overflow for ultra-long location strings", widgetSrc.contains("locationMarquee()"))

        // Verify deduplication group links widget provider XML to SuitLinkLegacyTileService
        val widgetInfoXml = wearMainFile("res/xml/suitlink_widget_info.xml")
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = false }
            .newDocumentBuilder().parse(widgetInfoXml).apply { documentElement.normalize() }
        assertEquals(
            "space.suitlink.wear.widget.SuitLinkLegacyTileService",
            doc.documentElement.getAttribute("group"),
        )
        assertEquals("LARGE", doc.documentElement.getAttribute("preferredType"))
    }

    @Test
    fun widgetAndLegacyTilePreserveShortLocationsProgressHeightAndHealthLabelParity() {
        val widgetSrc = wearMainFile("kotlin/space/suitlink/wear/widget/SuitLinkWearWidget.kt").readText()
        val tileSrc = wearMainFile("kotlin/space/suitlink/wear/widget/SuitLinkLegacyTileService.kt").readText()

        // Progress indicator must have explicit non-zero height in Glance RemoteCompose
        assertTrue(
            "RemoteLinearProgressIndicator must declare explicit .height(4.rdp) so bars do not render at 0 px",
            widgetSrc.contains(".height(4.rdp)"),
        )
        // Vital pod label parity ("HEALTH" + fixed 11.rdp box height)
        assertTrue("Widget left vital pod must use HEALTH label", widgetSrc.contains("\"HEALTH\".rs"))
        assertFalse("Widget left vital pod must not use legacy HP label", widgetSrc.contains("\"HP\".rs"))
        assertTrue("Widget pod labels must use fixed 11.rdp container height", widgetSrc.contains(".height(11.rdp)"))

        // Short location strings ("AREA18", "---") must bypass weight(1f)+marquee so they never collapse to 0 px
        assertTrue(
            "Widget must guard locationMarquee() behind length > 12 check",
            widgetSrc.contains("locationText.length > 12"),
        )
        // Legacy tile must guard weight(1f) behind length > 12 check and use ELLIPSIZE_END (never MARQUEE)
        assertTrue(
            "Legacy tile must guard weight(1f) behind length > 12 check",
            tileSrc.contains("localLabel.length > 12"),
        )
        assertTrue(
            "Legacy tile long location must use TEXT_OVERFLOW_ELLIPSIZE_END",
            tileSrc.contains("TEXT_OVERFLOW_ELLIPSIZE_END"),
        )
        assertFalse(
            "Legacy tile must not use TEXT_OVERFLOW_MARQUEE",
            tileSrc.contains("TEXT_OVERFLOW_MARQUEE"),
        )
        // Legacy tile hudPod must use fixed 11.dp label height, 0.75.dp O2 top offset, and top=7.5 / bottom=6.5 padding
        assertTrue("Legacy tile hudPod label must use 11.dp box height", tileSrc.contains("DimensionBuilders.dp(11f)"))
        assertTrue(
            "Legacy tile O2 subscript label must apply 0.75.dp top optical offset",
            tileSrc.contains("label.contains(\"₂\")") && tileSrc.contains("DimensionBuilders.dp(0.75f)"),
        )
        assertTrue(
            "Legacy tile hudPod must use top=7.5f, bottom=6.5f padding",
            tileSrc.contains(".setTop(DimensionBuilders.dp(7.5f))") &&
                tileSrc.contains(".setBottom(DimensionBuilders.dp(6.5f))"),
        )
    }

    @Test
    fun widgetRefreshCoordinatorMustDetectNaNToFiniteTransitions() {
        // Real production defect check:
        // WidgetRefreshCoordinator.pctDelta/floatDelta return NaN when one side is NaN,
        // causing `NaN >= threshold` to evaluate to false and suppress widget refreshes.
        val nanSnap = PlayerTelemetrySnapshot(
            connectionState = ConnectionState.ACTIVE,
            healthPct = Float.NaN,
            bloodOxygenPct = Float.NaN,
            externalTempC = Float.NaN,
        )
        val goodSnap = nanSnap.copy(healthPct = 80f, bloodOxygenPct = 95f, externalTempC = 20f)
        assertTrue(
            "PRODUCTION BUG: WidgetRefreshCoordinator.shouldRefreshWidget swallowed NaN -> finite transition",
            WidgetRefreshCoordinator.shouldRefreshWidget(nanSnap, goodSnap, lastPushMs = 1_000L, nowMs = 30_000L),
        )
    }

    @Test
    fun renderWidgetBackdropPixelsIsValidOpaqueAndUniqueAcrossAll21ThemePresets() {
        val width = 116
        val height = 72
        val seenBuffers = mutableMapOf<Int, String>()

        assertEquals("Expected 21 ThemePreset entries", 21, ThemePreset.entries.size)
        for (preset in ThemePreset.entries) {
            val palette = suitLinkPaletteFor(SuitLinkConfig(themePreset = preset))
            val pixels = renderWidgetBackdropPixels(
                width = width,
                height = height,
                radialCenterArgb = palette.radialCenter.toArgb(),
                radialMidArgb = palette.radialMid.toArgb(),
                dotColorArgb = palette.dotColor.toArgb(),
                density = 1f,
            )

            assertEquals("${preset.name} pixel buffer size mismatch", width * height, pixels.size)
            for (i in pixels.indices) {
                val px = pixels[i]
                val a = (px ushr 24) and 0xFF
                assertEquals("${preset.name} pixel[$i] must be fully opaque (alpha=255)", 255, a)
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF
                assertTrue("${preset.name} pixel[$i] RGB out of 0..255", r in 0..255 && g in 0..255 && b in 0..255)
            }

            // All 4 corners fade to pure OLED black
            val corners = listOf(0, width - 1, (height - 1) * width, width * height - 1)
            corners.forEach { cornerIdx ->
                assertEquals("${preset.name} corner $cornerIdx must be #FF000000", 0xFF000000.toInt(), pixels[cornerIdx])
            }

            val center = pixels[(height / 2) * width + (width / 2)]
            assertTrue(
                "${preset.name} center pixel must be brighter than black outer canvas",
                ((center ushr 16) and 0xFF) + ((center ushr 8) and 0xFF) + (center and 0xFF) > 0,
            )

            val hash = pixels.contentHashCode()
            val prevPreset = seenBuffers.put(hash, preset.name)
            assertTrue(
                "Distinct presets $prevPreset and ${preset.name} rendered identical widget backdrop buffers",
                prevPreset == null,
            )
        }
    }

    @Test
    fun renderWidgetBackdropPixelsHandlesBoundaryDimensionsAndDensities() {
        val cyan = suitLinkPaletteFor(SuitLinkConfig(themePreset = ThemePreset.CLASSIC_CYAN))
        val cArgb = cyan.radialCenter.toArgb()
        val mArgb = cyan.radialMid.toArgb()
        val dArgb = cyan.dotColor.toArgb()

        assertEquals(0, renderWidgetBackdropPixels(0, 100, cArgb, mArgb, dArgb).size)
        assertEquals(0, renderWidgetBackdropPixels(100, 0, cArgb, mArgb, dArgb).size)
        assertEquals(0, renderWidgetBackdropPixels(-10, -5, cArgb, mArgb, dArgb).size)

        val single = renderWidgetBackdropPixels(1, 1, cArgb, mArgb, dArgb, density = 0f)
        assertEquals(1, single.size)
        assertEquals(255, (single[0] ushr 24) and 0xFF)

        val smallContainer = renderWidgetBackdropPixels(448, 168, cArgb, mArgb, dArgb, density = -2f)
        assertEquals(448 * 168, smallContainer.size)
        assertEquals(0xFF000000.toInt(), smallContainer[0])
        assertEquals(255, (smallContainer[smallContainer.size / 2] ushr 24) and 0xFF)
    }

    // ==================== Helpers ====================

    private fun wearMainFile(relativePath: String): File {
        var dir: File? = File(".").canonicalFile
        while (dir != null) {
            val candidate = File(dir, "android/wear-app/src/main/$relativePath")
            if (candidate.exists()) return candidate
            dir = dir.parentFile
        }
        error("Could not locate android/wear-app/src/main/$relativePath from ${File(".").canonicalPath}")
    }
}

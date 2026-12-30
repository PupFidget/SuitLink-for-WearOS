package space.suitlink.wear

import space.suitlink.protocol.BridgeStatus
import space.suitlink.protocol.ConnectionState
import space.suitlink.protocol.DataLayerPaths
import space.suitlink.protocol.IntoxicationLevel
import space.suitlink.protocol.LocomotionState
import space.suitlink.protocol.PlayerTelemetrySnapshot
import space.suitlink.protocol.TrackedContractSnapshot
import space.suitlink.wear.complications.BloodOxygenComplicationService
import space.suitlink.wear.complications.BodyTempComplicationService
import space.suitlink.wear.complications.ComplicationRefreshCoordinator
import space.suitlink.wear.complications.CrimeStatComplicationService
import space.suitlink.wear.complications.EnvironmentComplicationService
import space.suitlink.wear.complications.ExternalTempComplicationService
import space.suitlink.wear.complications.GravityComplicationService
import space.suitlink.wear.complications.HealthComplicationService
import space.suitlink.wear.complications.HeartRateComplicationService
import space.suitlink.wear.complications.HydrationComplicationService
import space.suitlink.wear.complications.IntoxicationComplicationService
import space.suitlink.wear.complications.JurisdictionComplicationService
import space.suitlink.wear.complications.LocationContractComplicationService
import space.suitlink.wear.complications.LocomotionComplicationService
import space.suitlink.wear.complications.NutritionComplicationService
import space.suitlink.wear.complications.PlayerStatusComplicationService
import space.suitlink.wear.complications.PressureComplicationService
import space.suitlink.wear.complications.RadiationComplicationService
import space.suitlink.wear.complications.TrackedContractComplicationService
import space.suitlink.wear.complications.UecBalanceComplicationService
import space.suitlink.wear.complications.formatCompactUec
import space.suitlink.wear.complications.formatShortSystemName
import space.suitlink.wear.complications.targetPageForComplication
import space.suitlink.wear.data.WearTelemetryRepository
import space.suitlink.wear.widget.WidgetRefreshCoordinator
import space.suitlink.wear.widget.formatWidgetLocationText
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Regression tests for watch-side throttling so 2 Hz telemetry never wakes
 * unrelated complication providers or Glance widget rebuilds.
 */
class WearPerformanceContractTest {

    private fun baselineLive(): PlayerTelemetrySnapshot = PlayerTelemetrySnapshot(
        connectionState = ConnectionState.ACTIVE,
        healthPct = 95f,
        bloodOxygenPct = 100f,
        thirstPct = 70f,
        hungerPct = 80f,
        heartRateBpm = 68,
        bodyTempC = 37.0f,
        externalTempC = 20f,
        ambientRadiationRate = 0.02f,
        pressureHpa = 1013,
        gravityG = 1.0f,
        intoxicationLevel = IntoxicationLevel.SOBER,
        crimeStat = 0,
        jurisdiction = "ArcCorp",
        armisticeZone = true,
        uecBalance = 820_817L,
        locomotion = LocomotionState.ON_FOOT,
        breathableAtmosphere = true,
        locationSystem = "Stanton",
        locationLocal = "Area18",
        playerName = "TestPilot",
        trackedContract = TrackedContractSnapshot(
            title = "Priority Cargo",
            objectiveText = "Deliver to Baijini Point",
            objectivesCompleted = 1,
            objectivesTotal = 2,
        ),
    )

    @Test
    fun complicationDirtySetOnlyWakesChangedProvidersAndRespectsCooldowns() {
        val base = baselineLive()

        // First frame marks all 19 providers dirty
        val initial = ComplicationRefreshCoordinator.dirtyProvidersFor(null, base, nowMs = 1_000L, lastPushMs = 0L)
        assertEquals(19, initial.size)

        // Changing thirstPct by 5% after routine cooldown wakes ONLY HydrationComplicationService
        val thirstDrop = base.copy(thirstPct = 65f)
        assertTrue(
            ComplicationRefreshCoordinator.dirtyProvidersFor(base, thirstDrop, nowMs = 20_999L, lastPushMs = 1_000L).isEmpty(),
        )
        assertEquals(
            setOf(HydrationComplicationService::class.java),
            ComplicationRefreshCoordinator.dirtyProvidersFor(base, thirstDrop, nowMs = 21_000L, lastPushMs = 1_000L),
        )

        // Changing HR by 1 BPM stays quiet; changing HR by 4 BPM wakes ONLY HeartRateComplicationService
        assertTrue(
            ComplicationRefreshCoordinator.dirtyProvidersFor(base, base.copy(heartRateBpm = 69), nowMs = 30_000L, lastPushMs = 1_000L).isEmpty(),
        )
        assertEquals(
            setOf(HeartRateComplicationService::class.java),
            ComplicationRefreshCoordinator.dirtyProvidersFor(base, base.copy(heartRateBpm = 72), nowMs = 30_000L, lastPushMs = 1_000L),
        )

        // Small <2% health jitter stays quiet; critical atmosphere hazard wakes Environment at 2s cooldown
        assertTrue(
            ComplicationRefreshCoordinator.dirtyProvidersFor(base, base.copy(healthPct = 94f), nowMs = 30_000L, lastPushMs = 1_000L).isEmpty(),
        )
        val hazard = base.copy(breathableAtmosphere = false)
        assertTrue(
            ComplicationRefreshCoordinator.dirtyProvidersFor(base, hazard, nowMs = 2_999L, lastPushMs = 1_000L).isEmpty(),
        )
        assertEquals(
            setOf(EnvironmentComplicationService::class.java),
            ComplicationRefreshCoordinator.dirtyProvidersFor(base, hazard, nowMs = 3_000L, lastPushMs = 1_000L),
        )

        // Critical radiation flip wakes Environment + Radiation at 2s cooldown
        val radHazard = base.copy(ambientRadiationRate = 0.85f)
        assertEquals(
            setOf(EnvironmentComplicationService::class.java, RadiationComplicationService::class.java),
            ComplicationRefreshCoordinator.dirtyProvidersFor(base, radHazard, nowMs = 3_000L, lastPushMs = 1_000L),
        )

        // Connection state transition wakes all 19 providers after 2s critical cooldown
        val disconnected = base.copy(connectionState = ConnectionState.DISCONNECTED)
        assertEquals(
            initial,
            ComplicationRefreshCoordinator.dirtyProvidersFor(base, disconnected, nowMs = 3_000L, lastPushMs = 1_000L),
        )
    }

    @Test
    fun newPilotStatComplicationsTriggerDirtyChecksIndividuallyAndFormatCompactUec() {
        val base = baselineLive()
        val t = 30_000L

        assertTrue(ComplicationRefreshCoordinator.dirtyProvidersFor(base, base.copy(bodyTempC = 37.2f), t, 1_000L).isEmpty())
        assertEquals(
            setOf(BodyTempComplicationService::class.java),
            ComplicationRefreshCoordinator.dirtyProvidersFor(base, base.copy(bodyTempC = 37.5f), t, 1_000L),
        )
        assertEquals(
            setOf(ExternalTempComplicationService::class.java, EnvironmentComplicationService::class.java),
            ComplicationRefreshCoordinator.dirtyProvidersFor(base, base.copy(externalTempC = 22.0f), t, 1_000L),
        )
        assertTrue(ComplicationRefreshCoordinator.dirtyProvidersFor(base, base.copy(ambientRadiationRate = 0.04f), t, 1_000L).isEmpty())
        assertEquals(
            setOf(RadiationComplicationService::class.java),
            ComplicationRefreshCoordinator.dirtyProvidersFor(base, base.copy(ambientRadiationRate = 0.10f), t, 1_000L),
        )
        assertTrue(ComplicationRefreshCoordinator.dirtyProvidersFor(base, base.copy(pressureHpa = 1018), t, 1_000L).isEmpty())
        assertEquals(
            setOf(PressureComplicationService::class.java),
            ComplicationRefreshCoordinator.dirtyProvidersFor(base, base.copy(pressureHpa = 1025), t, 1_000L),
        )
        assertTrue(ComplicationRefreshCoordinator.dirtyProvidersFor(base, base.copy(gravityG = 1.02f), t, 1_000L).isEmpty())
        assertEquals(
            setOf(GravityComplicationService::class.java),
            ComplicationRefreshCoordinator.dirtyProvidersFor(base, base.copy(gravityG = 0.35f), t, 1_000L),
        )
        assertEquals(
            setOf(IntoxicationComplicationService::class.java),
            ComplicationRefreshCoordinator.dirtyProvidersFor(base, base.copy(intoxicationLevel = IntoxicationLevel.MILD), t, 1_000L),
        )
        assertEquals(
            setOf(CrimeStatComplicationService::class.java),
            ComplicationRefreshCoordinator.dirtyProvidersFor(base, base.copy(crimeStat = 2), t, 1_000L),
        )
        assertEquals(
            setOf(JurisdictionComplicationService::class.java),
            ComplicationRefreshCoordinator.dirtyProvidersFor(base, base.copy(armisticeZone = false), t, 1_000L),
        )
        assertEquals(
            setOf(UecBalanceComplicationService::class.java),
            ComplicationRefreshCoordinator.dirtyProvidersFor(base, base.copy(uecBalance = 900_000L), t, 1_000L),
        )
        assertEquals(
            setOf(LocomotionComplicationService::class.java),
            ComplicationRefreshCoordinator.dirtyProvidersFor(base, base.copy(locomotion = LocomotionState.EVA), t, 1_000L),
        )
        assertEquals(
            setOf(TrackedContractComplicationService::class.java),
            ComplicationRefreshCoordinator.dirtyProvidersFor(
                base,
                base.copy(trackedContract = base.trackedContract!!.copy(objectivesCompleted = 2)),
                t,
                1_000L,
            ),
        )

        assertEquals(PlayerTelemetrySnapshot.NO_DATA, formatCompactUec(null, true))
        assertEquals(PlayerTelemetrySnapshot.NO_DATA, formatCompactUec(0L, true))
        assertEquals(PlayerTelemetrySnapshot.NO_DATA, formatCompactUec(820_817L, false))
        assertEquals("950", formatCompactUec(950L, true))
        assertEquals("12.4K", formatCompactUec(12_400L, true))
        assertEquals("820.8K", formatCompactUec(820_817L, true))
        assertEquals("2M", formatCompactUec(2_000_000L, true))
        assertEquals("1.25B", formatCompactUec(1_250_000_000L, true))

        assertEquals("Nyx", formatShortSystemName("Nyx System"))
        assertEquals("Stanton", formatShortSystemName("Stanton system"))
        assertEquals("Stanton", formatShortSystemName("Stanton"))
        assertEquals(null, formatShortSystemName("  "))
        assertEquals(null, formatShortSystemName(null))
    }

    @Test
    fun complicationTapTargetsMapAllNineteenServicesToCorrespondingPages() {
        val physical = listOf(
            HealthComplicationService::class.java,
            BloodOxygenComplicationService::class.java,
            HeartRateComplicationService::class.java,
            HydrationComplicationService::class.java,
            NutritionComplicationService::class.java,
            BodyTempComplicationService::class.java,
            PlayerStatusComplicationService::class.java,
        )
        val env = listOf(
            EnvironmentComplicationService::class.java,
            ExternalTempComplicationService::class.java,
            RadiationComplicationService::class.java,
            PressureComplicationService::class.java,
            GravityComplicationService::class.java,
            IntoxicationComplicationService::class.java,
        )
        val location = listOf(
            LocationContractComplicationService::class.java,
            CrimeStatComplicationService::class.java,
            JurisdictionComplicationService::class.java,
            UecBalanceComplicationService::class.java,
            LocomotionComplicationService::class.java,
            TrackedContractComplicationService::class.java,
        )
        assertEquals(19, physical.size + env.size + location.size)
        physical.forEach { assertEquals(it.simpleName, MainActivity.PAGE_PHYSICAL, targetPageForComplication(it)) }
        env.forEach { assertEquals(it.simpleName, MainActivity.PAGE_ENVIRONMENT, targetPageForComplication(it)) }
        location.forEach { assertEquals(it.simpleName, MainActivity.PAGE_LOCATION, targetPageForComplication(it)) }
    }

    @Test
    fun widgetLocationTextPreservesLongNamesAndReturnsNoDataOffline() {
        val liveLong = baselineLive().copy(locationLocal = "People's Service Station Depot")
        assertEquals("PEOPLE'S SERVICE STATION DEPOT", formatWidgetLocationText(liveLong))

        val liveSystemFallback = baselineLive().copy(locationLocal = "  ", locationSystem = "Nyx System")
        assertEquals("NYX", formatWidgetLocationText(liveSystemFallback))

        val offline = liveLong.copy(connectionState = ConnectionState.DISCONNECTED)
        assertEquals(PlayerTelemetrySnapshot.NO_DATA, formatWidgetLocationText(offline))
    }

    @Test
    fun allNineteenComplicationServicesDeclareValidManifestMetadataAndMonochromeIcons() {
        var dir: File? = File(".").canonicalFile
        while (dir != null && !File(dir, "android/wear-app/src/main/AndroidManifest.xml").exists()) {
            dir = dir.parentFile
        }
        val resDir = File(requireNotNull(dir), "android/wear-app/src/main/res")
        val manifestFile = File(dir, "android/wear-app/src/main/AndroidManifest.xml")
        val stringsFile = File(resDir, "values/strings.xml")

        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = false }
        val manifestDoc = factory.newDocumentBuilder().parse(manifestFile).apply { documentElement.normalize() }
        val stringsDoc = factory.newDocumentBuilder().parse(stringsFile).apply { documentElement.normalize() }

        val strings = (0 until stringsDoc.getElementsByTagName("string").length)
            .map { stringsDoc.getElementsByTagName("string").item(it) as Element }
            .associate { it.getAttribute("name") to it.textContent.trim() }

        val services = (0 until manifestDoc.getElementsByTagName("service").length)
            .map { manifestDoc.getElementsByTagName("service").item(it) as Element }
            .filter { it.getAttribute("android:permission") == "com.google.android.wearable.permission.BIND_COMPLICATION_PROVIDER" }

        assertEquals("Expected 19 complication services in AndroidManifest.xml", 19, services.size)

        val validTypes = setOf("SHORT_TEXT", "LONG_TEXT", "RANGED_VALUE", "GOAL_PROGRESS")
        services.forEach { svc ->
            val name = svc.getAttribute("android:name")
            assertEquals("$name must be exported", "true", svc.getAttribute("android:exported"))

            val labelRef = svc.getAttribute("android:label").removePrefix("@string/")
            assertTrue("$name label '$labelRef' missing in strings.xml", !strings[labelRef].isNullOrBlank())

            val iconName = svc.getAttribute("android:icon").removePrefix("@drawable/")
            val iconFile = File(resDir, "drawable/$iconName.xml")
            assertTrue("$name icon missing: ${iconFile.path}", iconFile.exists())
            val iconXml = iconFile.readText()
            val widthMatch = Regex("""android:width="(\d+dp)"""").find(iconXml)?.groupValues?.get(1)
            val heightMatch = Regex("""android:height="(\d+dp)"""").find(iconXml)?.groupValues?.get(1)
            assertTrue("$iconName must be a square 8dp/14dp/24dp vector (got ${widthMatch}x${heightMatch})", widthMatch in setOf("8dp", "14dp", "24dp") && widthMatch == heightMatch)
            assertTrue("$iconName must use #FFFFFF monochrome tint", iconXml.contains("#FFFFFF"))

            val meta = (0 until svc.getElementsByTagName("meta-data").length)
                .map { svc.getElementsByTagName("meta-data").item(it) as Element }
                .associate { it.getAttribute("android:name") to it.getAttribute("android:value") }

            assertEquals("$name UPDATE_PERIOD_SECONDS must be 0", "0", meta["android.support.wearable.complications.UPDATE_PERIOD_SECONDS"])
            val types = meta["android.support.wearable.complications.SUPPORTED_TYPES"]
                ?.split(",")
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                .orEmpty()
            assertTrue("$name must declare at least one supported complication type", types.isNotEmpty())
            assertTrue("$name has invalid complication types: $types", types.all { it in validTypes })
        }
    }

    @Test
    fun widgetRefreshCoordinatorThrottlesRoutineUpdatesAndIgnoresHiddenFields() {
        val base = baselineLive()
        assertTrue(WidgetRefreshCoordinator.shouldRefreshWidget(null, base, lastPushMs = 0L, nowMs = 1_000L))

        // Hidden fields (heart rate, hunger) must never trigger a widget rebuild even after 60s
        val hiddenDelta = base.copy(heartRateBpm = 120, hungerPct = 20f)
        assertFalse(WidgetRefreshCoordinator.shouldRefreshWidget(base, hiddenDelta, lastPushMs = 1_000L, nowMs = 61_000L))

        // Visible field waits 15s for routine refresh
        val healthDelta = base.copy(healthPct = 90f)
        assertFalse(WidgetRefreshCoordinator.shouldRefreshWidget(base, healthDelta, lastPushMs = 1_000L, nowMs = 15_999L))
        assertTrue(WidgetRefreshCoordinator.shouldRefreshWidget(base, healthDelta, lastPushMs = 1_000L, nowMs = 16_000L))

        // Critical transition obeys 2s cooldown
        val criticalHazard = base.copy(breathableAtmosphere = false)
        assertFalse(WidgetRefreshCoordinator.shouldRefreshWidget(base, criticalHazard, lastPushMs = 1_000L, nowMs = 2_999L))
        assertTrue(WidgetRefreshCoordinator.shouldRefreshWidget(base, criticalHazard, lastPushMs = 1_000L, nowMs = 3_000L))
    }

    @Test
    fun liveSnapshotTicksDoNotBumpBridgeStateWhenSemanticallyUnchanged() = runBlocking {
        val fakeContext = WearBridgeStateContractTest.fakeContext
        fun clearDataStoreFile() {
            WearBridgeStateContractTest.clearWindowsDataStoreFile()
        }

        WearTelemetryRepository.resetForTesting()
        clearDataStoreFile()
        WearTelemetryRepository.onCapabilityChanged(
            context = fakeContext,
            capabilityName = DataLayerPaths.CAPABILITY_PHONE_BRIDGE_ACTIVE,
            hasReachableNodes = true,
            observedAtMs = 1_000L,
        )
        clearDataStoreFile()
        WearTelemetryRepository.onBridgeStatusReceived(
            context = fakeContext,
            status = BridgeStatus(
                bridgeRunning = true,
                pcConfigured = true,
                pcConnectionState = ConnectionState.ACTIVE,
                updatedAtUnixMs = 1_050L,
            ),
            phoneReachable = true,
            fromLiveMessage = true,
            receivedAtWatchMs = 1_050L,
        )

        val base = baselineLive().copy(sequence = 1L, updatedAtUnixMs = 1_100L)
        clearDataStoreFile()
        WearTelemetryRepository.onLiveSnapshotReceived(fakeContext, base, persistToDisk = false)
        val settled = WearTelemetryRepository.bridgeState.value
        assertEquals(ConnectionState.ACTIVE, settled.pcConnectionState)
        assertEquals(1_050L, settled.updatedAtUnixMs)

        // Consecutive live ticks differing only in sequence, timestamp, and heart rate must not emit new WatchBridgeState
        clearDataStoreFile()
        WearTelemetryRepository.onLiveSnapshotReceived(
            fakeContext,
            base.copy(sequence = 2L, updatedAtUnixMs = 1_600L, heartRateBpm = 74),
            persistToDisk = false,
        )
        val afterTick = WearTelemetryRepository.bridgeState.value
        assertSame("Semantically unchanged bridgeState must keep exact same instance", settled, afterTick)
        assertEquals(1_050L, afterTick.updatedAtUnixMs)

        // Real connection-state transition must still update bridgeState
        clearDataStoreFile()
        WearTelemetryRepository.onLiveSnapshotReceived(
            fakeContext,
            base.copy(sequence = 3L, updatedAtUnixMs = 2_100L, connectionState = ConnectionState.INCAPACITATED),
            persistToDisk = false,
        )
        val afterTransition = WearTelemetryRepository.bridgeState.value
        assertEquals(ConnectionState.INCAPACITATED, afterTransition.pcConnectionState)
        assertEquals(2_100L, afterTransition.updatedAtUnixMs)
        WearTelemetryRepository.resetForTesting()
    }
}

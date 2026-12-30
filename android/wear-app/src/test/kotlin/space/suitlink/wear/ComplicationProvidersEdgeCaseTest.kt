package space.suitlink.wear

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import space.suitlink.protocol.ConnectionState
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
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Edge-case and contract tests for all 19 SuitLink complication providers.
 *
 * Pure JVM note: `wear-app` has only JUnit 4 (no Robolectric/Mockito), so framework calls
 * (`PendingIntent.getActivity`, `Intent`, `Icon.createWithResource`) cannot execute on JVM.
 * These tests exhaustively verify all 19 provider implementations, pure-Kotlin formatters,
 * dirty-check refresh logic, manifest type declarations, `RANGED_VALUE` bounds, content
 * descriptions, and `EXTRA_TARGET_PAGE` tap routing across connection states and extremes.
 */
class ComplicationProvidersEdgeCaseTest {

    private val allNineteenServices: List<Class<*>> = listOf(
        HealthComplicationService::class.java,
        BloodOxygenComplicationService::class.java,
        HeartRateComplicationService::class.java,
        HydrationComplicationService::class.java,
        NutritionComplicationService::class.java,
        EnvironmentComplicationService::class.java,
        LocationContractComplicationService::class.java,
        PlayerStatusComplicationService::class.java,
        BodyTempComplicationService::class.java,
        ExternalTempComplicationService::class.java,
        RadiationComplicationService::class.java,
        PressureComplicationService::class.java,
        GravityComplicationService::class.java,
        IntoxicationComplicationService::class.java,
        CrimeStatComplicationService::class.java,
        JurisdictionComplicationService::class.java,
        UecBalanceComplicationService::class.java,
        LocomotionComplicationService::class.java,
        TrackedContractComplicationService::class.java,
    )

    private fun activeExtremeHazardSnapshot(): PlayerTelemetrySnapshot = PlayerTelemetrySnapshot(
        connectionState = ConnectionState.ACTIVE,
        healthPct = 5f,
        bloodOxygenPct = 12f,
        thirstPct = 4f,
        hungerPct = 3f,
        heartRateBpm = 168,
        bodyTempC = 41.2f,
        externalTempC = -140f,
        ambientRadiationRate = 1.85f,
        pressureHpa = 0,
        gravityG = 0.00f,
        intoxicationLevel = IntoxicationLevel.OVERDOSED,
        crimeStat = 5,
        jurisdiction = "ArcCorp Security",
        armisticeZone = false,
        uecBalance = Long.MAX_VALUE,
        locomotion = LocomotionState.EVA,
        breathableAtmosphere = false,
        locationSystem = "Stanton System",
        locationLocal = "Area18 — ArcCorp Central Business District",
        playerName = "VeryLongPilotHandleName24+",
        trackedContract = TrackedContractSnapshot(
            title = "Priority Interstellar Salvage Recovery Operation",
            objectiveText = "Deliver volatile quantum fuel canisters to Baijini Point Orbital Station",
            objectivesCompleted = 5,
            objectivesTotal = 2,
        ),
    )

    private fun allNullSnapshot(state: ConnectionState): PlayerTelemetrySnapshot = PlayerTelemetrySnapshot(
        connectionState = state,
        healthPct = null,
        bloodOxygenPct = null,
        thirstPct = null,
        hungerPct = null,
        heartRateBpm = null,
        bodyTempC = null,
        externalTempC = null,
        ambientRadiationRate = null,
        pressureHpa = null,
        gravityG = null,
        intoxicationLevel = null,
        crimeStat = null,
        jurisdiction = null,
        armisticeZone = null,
        uecBalance = null,
        locomotion = LocomotionState.UNKNOWN,
        breathableAtmosphere = null,
        locationSystem = null,
        locationLocal = null,
        playerName = null,
        trackedContract = null,
    )

    @Test
    fun allNineteenProvidersHandleEveryConnectionStateInDirtyChecksAndFormatters() {
        val states = listOf(
            ConnectionState.ACTIVE,
            ConnectionState.INCAPACITATED,
            ConnectionState.STANDBY_FRONT_END,
            ConnectionState.STANDBY_LOADING,
            ConnectionState.DISCONNECTED,
            ConnectionState.CONNECTING,
            ConnectionState.UNAUTHENTICATED,
        )

        var prev: PlayerTelemetrySnapshot? = null
        var now = 1_000L
        var lastPush = 0L

        for (state in states) {
            val snap = allNullSnapshot(state)
            val dirty = ComplicationRefreshCoordinator.dirtyProvidersFor(prev, snap, now, lastPush)
            assertEquals("Connection state transition to $state must wake all 19 providers", 19, dirty.size)

            val expectLive = state == ConnectionState.ACTIVE || state == ConnectionState.INCAPACITATED
            assertEquals(expectLive, snap.isLiveInGame)

            // Every all-null formatter must emit NO_DATA ("---") and never "null" or "NaN"
            val formattedOutputs = listOf(
                snap.formattedPercent(snap.healthPct),
                snap.formattedPercent(snap.bloodOxygenPct),
                snap.formattedPercent(snap.thirstPct),
                snap.formattedPercent(snap.hungerPct),
                snap.formattedHeartRate(),
                snap.formattedTemp(snap.bodyTempC),
                snap.formattedTemp(snap.externalTempC),
                snap.formattedRadiation(),
                snap.formattedPressure(),
                snap.formattedGravity(),
                snap.formattedAtmosphere(),
                snap.formattedCrimeStat(),
                snap.formattedUec(),
                formatCompactUec(snap.uecBalance, snap.isLiveInGame),
                snap.formattedLocationLine(),
            )
            formattedOutputs.forEach { text ->
                assertEquals("All-null output for $state must be NO_DATA", PlayerTelemetrySnapshot.NO_DATA, text)
                assertFalse("Output must not contain 'null': $text", text.contains("null", ignoreCase = true))
                assertFalse("Output must not contain 'NaN': $text", text.contains("NaN", ignoreCase = true))
            }
            assertTrue(
                "Connection status must be non-blank for $state",
                snap.formattedConnectionStatus().isNotBlank(),
            )

            lastPush = now
            now += ComplicationRefreshCoordinator.CRITICAL_COOLDOWN_MS + 100L
            prev = snap
        }
    }

    @Test
    fun extremeAndBoundaryTelemetryFormatsSafelyWithoutOverflowOrNullText() {
        val extreme = activeExtremeHazardSnapshot()
        assertTrue(extreme.isCriticalHealth)
        assertTrue(extreme.isHazardAtmosphere)
        assertTrue(extreme.isHighRadiation)

        assertEquals("5%", extreme.formattedPercent(extreme.healthPct))
        assertEquals("12%", extreme.formattedPercent(extreme.bloodOxygenPct))
        assertEquals("4%", extreme.formattedPercent(extreme.thirstPct))
        assertEquals("3%", extreme.formattedPercent(extreme.hungerPct))
        assertEquals("168 bpm", extreme.formattedHeartRate())
        assertEquals("41.2°C", extreme.formattedTemp(extreme.bodyTempC))
        assertEquals("-140.0°C", extreme.formattedTemp(extreme.externalTempC))
        assertEquals("1.85 R/s", extreme.formattedRadiation())
        assertEquals("0 hPa", extreme.formattedPressure())
        assertEquals("0.00 G", extreme.formattedGravity())
        assertEquals("HAZARD", extreme.formattedAtmosphere())
        assertEquals("CS 5", extreme.formattedCrimeStat())

        // Percent clamping bounds & non-finite rejection
        assertEquals("0%", extreme.formattedPercent(-50f))
        assertEquals("100%", extreme.formattedPercent(250f))
        assertEquals(PlayerTelemetrySnapshot.NO_DATA, extreme.formattedPercent(Float.POSITIVE_INFINITY))
        assertEquals(PlayerTelemetrySnapshot.NO_DATA, extreme.formattedPercent(Float.NEGATIVE_INFINITY))

        // Compact UEC boundaries & extremes
        assertEquals(PlayerTelemetrySnapshot.NO_DATA, formatCompactUec(null, true))
        assertEquals(PlayerTelemetrySnapshot.NO_DATA, formatCompactUec(0L, true))
        assertEquals(PlayerTelemetrySnapshot.NO_DATA, formatCompactUec(-1_000L, true))
        assertEquals(PlayerTelemetrySnapshot.NO_DATA, formatCompactUec(100_000L, false))
        assertEquals("1", formatCompactUec(1L, true))
        assertEquals("999", formatCompactUec(999L, true))
        assertEquals("1K", formatCompactUec(1_000L, true))
        assertEquals("999.9K", formatCompactUec(999_949L, true))
        assertEquals("1M", formatCompactUec(1_000_000L, true))
        assertEquals("1B", formatCompactUec(1_000_000_000L, true))
        val maxUec = formatCompactUec(Long.MAX_VALUE, true)
        assertTrue("Long.MAX_VALUE UEC must format with B suffix without crash: $maxUec", maxUec.endsWith("B"))
        assertFalse("Long.MAX_VALUE UEC must not contain NaN/Infinity: $maxUec", maxUec.contains("NaN") || maxUec.contains("Infinity"))

        // Short system name edge cases
        assertEquals("Stanton", formatShortSystemName("Stanton System"))
        assertEquals("Pyro", formatShortSystemName("  Pyro system  "))
        assertEquals("Nyx", formatShortSystemName("Nyx"))
        assertEquals("System", formatShortSystemName("System"))
        assertNull(formatShortSystemName(""))
        assertNull(formatShortSystemName("   "))
        assertNull(formatShortSystemName(null))
    }

    @Test
    fun allNineteenServicesRouteExactTargetPagesAndFallbackUnknownClassToPhysical() {
        val expectedRouting = mapOf(
            HealthComplicationService::class.java to MainActivity.PAGE_PHYSICAL,
            BloodOxygenComplicationService::class.java to MainActivity.PAGE_PHYSICAL,
            HeartRateComplicationService::class.java to MainActivity.PAGE_PHYSICAL,
            HydrationComplicationService::class.java to MainActivity.PAGE_PHYSICAL,
            NutritionComplicationService::class.java to MainActivity.PAGE_PHYSICAL,
            BodyTempComplicationService::class.java to MainActivity.PAGE_PHYSICAL,
            PlayerStatusComplicationService::class.java to MainActivity.PAGE_PHYSICAL,
            EnvironmentComplicationService::class.java to MainActivity.PAGE_ENVIRONMENT,
            ExternalTempComplicationService::class.java to MainActivity.PAGE_ENVIRONMENT,
            RadiationComplicationService::class.java to MainActivity.PAGE_ENVIRONMENT,
            PressureComplicationService::class.java to MainActivity.PAGE_ENVIRONMENT,
            GravityComplicationService::class.java to MainActivity.PAGE_ENVIRONMENT,
            IntoxicationComplicationService::class.java to MainActivity.PAGE_ENVIRONMENT,
            LocationContractComplicationService::class.java to MainActivity.PAGE_LOCATION,
            CrimeStatComplicationService::class.java to MainActivity.PAGE_LOCATION,
            JurisdictionComplicationService::class.java to MainActivity.PAGE_LOCATION,
            UecBalanceComplicationService::class.java to MainActivity.PAGE_LOCATION,
            LocomotionComplicationService::class.java to MainActivity.PAGE_LOCATION,
            TrackedContractComplicationService::class.java to MainActivity.PAGE_LOCATION,
        )

        assertEquals(allNineteenServices.toSet(), expectedRouting.keys)
        expectedRouting.forEach { (clazz, expectedPage) ->
            assertEquals("Wrong EXTRA_TARGET_PAGE for ${clazz.simpleName}", expectedPage, targetPageForComplication(clazz))
        }
        assertEquals(
            "Unknown service class must safely default to PAGE_PHYSICAL",
            MainActivity.PAGE_PHYSICAL,
            targetPageForComplication(Any::class.java),
        )
    }

    @Test
    fun allNineteenProvidersMatchManifestTypesUniqueRequestCodesIconsAndContentDescriptions() {
        val manifestServices = parseManifestComplicationServices()
        assertEquals("Expected 19 complication services in AndroidManifest.xml", 19, manifestServices.size)

        val source = complicationServicesFile().readText()
        val requestCodes = mutableSetOf<Int>()

        allNineteenServices.forEach { clazz ->
            val simpleName = clazz.simpleName
            val manifestEntry = manifestServices[simpleName]
            assertNotNull("Service $simpleName missing from AndroidManifest.xml", manifestEntry)

            val classBody = extractClassBlock(source, simpleName)
            assertTrue("Class body not found for $simpleName", classBody.isNotBlank())

            // Verify unique PendingIntent requestCode (101..119)
            val reqCodeMatch = Regex("""(?:buildPercentComplication|buildRangedOrShortComplication|launchHudPendingIntent)\(\s*this,\s*(\d+)""")
                .find(classBody)
            assertNotNull("Missing PendingIntent requestCode in $simpleName", reqCodeMatch)
            val reqCode = reqCodeMatch!!.groupValues[1].toInt()
            assertTrue("Duplicate PendingIntent requestCode $reqCode in $simpleName", requestCodes.add(reqCode))

            // Verify declared SUPPORTED_TYPES are all handled in the service or its shared builder
            val usesPercentBuilder = classBody.contains("buildPercentComplication(")
            val usesRangedBuilder = classBody.contains("buildRangedOrShortComplication(")
            val supportsGoalFlag = classBody.contains("supportGoalProgress = true")
            manifestEntry!!.supportedTypes.forEach { typeName ->
                val handled = when {
                    usesPercentBuilder -> typeName in setOf("RANGED_VALUE", "GOAL_PROGRESS", "SHORT_TEXT")
                    usesRangedBuilder -> when (typeName) {
                        "RANGED_VALUE", "SHORT_TEXT" -> true
                        "GOAL_PROGRESS" -> supportsGoalFlag
                        else -> false
                    }
                    else -> classBody.contains("ComplicationType.$typeName")
                }
                assertTrue("$simpleName declares $typeName in manifest but does not handle it", handled)
            }

            // Verify non-empty contentDescription and tapAction are wired
            if (!usesPercentBuilder && !usesRangedBuilder) {
                assertTrue("$simpleName must set non-empty contentDescription", classBody.contains("contentDescription = plain("))
                assertTrue("$simpleName must attach monochrome icon", classBody.contains("setMonochromaticImage("))
                assertTrue("$simpleName must attach tapAction", classBody.contains("setTapAction("))
                assertTrue(
                    "$simpleName must route tapAction via targetPageForComplication",
                    classBody.contains("targetPageForComplication(this::class.java)"),
                )
            }
        }
        assertEquals("Expected 19 unique request codes across complication providers", 19, requestCodes.size)

        // Verify shared builders always attach tapAction, icon, contentDescription, and coerce bounds
        val percentBuilder = extractFunctionBlock(source, "buildPercentComplication")
        assertTrue(percentBuilder.contains("contentDescription = plain("))
        assertTrue(percentBuilder.contains("setMonochromaticImage("))
        assertTrue(percentBuilder.contains("setTapAction(tap)"))
        assertTrue(percentBuilder.contains("min = 0f"))
        assertTrue(percentBuilder.contains("max = 100f"))
        assertTrue(percentBuilder.contains("coerceIn(0f, 100f)"))

        val rangedBuilder = extractFunctionBlock(source, "buildRangedOrShortComplication")
        assertTrue(rangedBuilder.contains("contentDescription = plain("))
        assertTrue(rangedBuilder.contains("setMonochromaticImage("))
        assertTrue(rangedBuilder.contains("setTapAction(tap)"))
        assertTrue(rangedBuilder.contains("value.coerceIn(min, max)"))
    }

    @Test
    fun rangedValueBuildersMustGuardAgainstNaNPropagation() {
        // Real production defect check:
        // In Kotlin, `Float.NaN.coerceIn(min, max)` returns `Float.NaN`, which violates
        // RangedValueComplicationData's `min <= value <= max` invariant!
        val source = complicationServicesFile().readText()
        val percentBuilder = extractFunctionBlock(source, "buildPercentComplication")
        val rangedBuilder = extractFunctionBlock(source, "buildRangedOrShortComplication")

        val percentGuardsNaN = percentBuilder.contains("isFinite(") || percentBuilder.contains("isNaN(")
        val rangedGuardsNaN = rangedBuilder.contains("isFinite(") || rangedBuilder.contains("isNaN(")
        assertTrue(
            "PRODUCTION BUG: buildPercentComplication uses pct.coerceIn(0f, 100f) without isFinite()/isNaN() guard — Float.NaN passes through to RangedValueComplicationData",
            percentGuardsNaN,
        )
        assertTrue(
            "PRODUCTION BUG: buildRangedOrShortComplication uses value.coerceIn(min, max) without isFinite()/isNaN() guard — Float.NaN passes through to RangedValueComplicationData",
            rangedGuardsNaN,
        )
    }

    @Test
    fun dirtyProvidersForMustDetectNaNToFiniteAndFiniteToNaNTransitions() {
        // Real production defect check:
        // `abs(Float.NaN - 50f) >= 2f` evaluates to false, so a recovery from NaN (or corruption to NaN)
        // never triggers a complication refresh for health/O2/hydration/nutrition/temps/radiation/gravity.
        val finite = PlayerTelemetrySnapshot(
            connectionState = ConnectionState.ACTIVE,
            healthPct = 50f,
            bloodOxygenPct = 80f,
            bodyTempC = 37f,
            externalTempC = 20f,
            ambientRadiationRate = 0.05f,
            gravityG = 1.0f,
        )
        val corrupted = finite.copy(
            healthPct = Float.NaN,
            bloodOxygenPct = Float.NaN,
            bodyTempC = Float.NaN,
            externalTempC = Float.NaN,
            ambientRadiationRate = Float.NaN,
            gravityG = Float.NaN,
        )

        val dirty = ComplicationRefreshCoordinator.dirtyProvidersFor(
            prev = corrupted,
            next = finite,
            nowMs = 30_000L,
            lastPushMs = 1_000L,
        )
        assertTrue(
            "PRODUCTION BUG: dirtyProvidersFor swallowed NaN -> finite transitions (dirty=$dirty); expected Health/O2/BodyTemp/ExtTemp/Rad/Gravity providers",
            HealthComplicationService::class.java in dirty &&
                BloodOxygenComplicationService::class.java in dirty &&
                BodyTempComplicationService::class.java in dirty &&
                ExternalTempComplicationService::class.java in dirty &&
                RadiationComplicationService::class.java in dirty &&
                GravityComplicationService::class.java in dirty,
        )
    }

    @Test
    fun dirtyProvidersRespectRoutineAndCriticalCooldownsOnNullToValueAndHazardFlips() {
        val allNull = allNullSnapshot(ConnectionState.ACTIVE)
        val populated = allNull.copy(
            healthPct = 80f,
            bloodOxygenPct = 95f,
            heartRateBpm = 72,
            thirstPct = 60f,
            hungerPct = 70f,
            bodyTempC = 37.0f,
            externalTempC = 22.0f,
            ambientRadiationRate = 0.01f,
            pressureHpa = 1013,
            gravityG = 1.0f,
            breathableAtmosphere = true,
            intoxicationLevel = IntoxicationLevel.SOBER,
            crimeStat = 0,
            jurisdiction = "Stanton",
            armisticeZone = true,
            uecBalance = 5_000L,
            locomotion = LocomotionState.ON_FOOT,
            locationLocal = "Lorville",
            locationSystem = "Stanton",
            playerName = "Alpha",
            trackedContract = TrackedContractSnapshot(title = "Cargo Run", objectivesCompleted = 0, objectivesTotal = 1),
        )

        // Too soon under routine cooldown (19.999s < 20s)
        assertTrue(
            ComplicationRefreshCoordinator.dirtyProvidersFor(allNull, populated, nowMs = 20_999L, lastPushMs = 1_000L).isEmpty(),
        )
        // At 20s boundary all 19 wake on null -> populated
        assertEquals(
            19,
            ComplicationRefreshCoordinator.dirtyProvidersFor(allNull, populated, nowMs = 21_000L, lastPushMs = 1_000L).size,
        )

        // Recovery from critical health also uses 2s critical cooldown
        val critical = populated.copy(healthPct = 10f)
        val recovered = populated.copy(healthPct = 90f)
        assertTrue(critical.isCriticalHealth)
        assertTrue(
            ComplicationRefreshCoordinator.dirtyProvidersFor(critical, recovered, nowMs = 2_999L, lastPushMs = 1_000L).isEmpty(),
        )
        assertEquals(
            setOf(HealthComplicationService::class.java),
            ComplicationRefreshCoordinator.dirtyProvidersFor(critical, recovered, nowMs = 3_000L, lastPushMs = 1_000L),
        )
    }

    // ==================== Helpers ====================

    private data class ManifestComplicationEntry(
        val name: String,
        val supportedTypes: Set<String>,
    )

    private fun wearAppDir(): File {
        var dir: File? = File(".").canonicalFile
        while (dir != null) {
            val candidate = File(dir, "android/wear-app/src/main/AndroidManifest.xml")
            if (candidate.exists()) return candidate.parentFile!!
            dir = dir.parentFile
        }
        error("Could not locate android/wear-app/src/main from ${File(".").canonicalPath}")
    }

    private fun complicationServicesFile(): File =
        File(wearAppDir(), "kotlin/space/suitlink/wear/complications/SuitLinkComplicationServices.kt")

    private fun parseManifestComplicationServices(): Map<String, ManifestComplicationEntry> {
        val manifestFile = File(wearAppDir(), "AndroidManifest.xml")
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = false }
            .newDocumentBuilder().parse(manifestFile).apply { documentElement.normalize() }
        val result = mutableMapOf<String, ManifestComplicationEntry>()
        val serviceNodes = doc.getElementsByTagName("service")
        for (i in 0 until serviceNodes.length) {
            val svc = serviceNodes.item(i) as Element
            if (svc.getAttribute("android:permission") != "com.google.android.wearable.permission.BIND_COMPLICATION_PROVIDER") {
                continue
            }
            val simpleName = svc.getAttribute("android:name").substringAfterLast('.')
            val metaNodes = svc.getElementsByTagName("meta-data")
            var types = emptySet<String>()
            for (j in 0 until metaNodes.length) {
                val meta = metaNodes.item(j) as Element
                if (meta.getAttribute("android:name") == "android.support.wearable.complications.SUPPORTED_TYPES") {
                    types = meta.getAttribute("android:value")
                        .split(",")
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .toSet()
                }
            }
            result[simpleName] = ManifestComplicationEntry(simpleName, types)
        }
        return result
    }

    private fun extractClassBlock(source: String, className: String): String {
        val start = source.indexOf("class $className")
        if (start < 0) return ""
        val braceOpen = source.indexOf('{', start)
        if (braceOpen < 0) return ""
        return extractBalancedBraces(source, braceOpen)
    }

    private fun extractFunctionBlock(source: String, funName: String): String {
        val start = source.indexOf("fun $funName(")
        if (start < 0) return ""
        val braceOpen = source.indexOf('{', start)
        if (braceOpen < 0) return ""
        return extractBalancedBraces(source, braceOpen)
    }

    private fun extractBalancedBraces(source: String, openIndex: Int): String {
        var depth = 0
        for (i in openIndex until source.length) {
            when (source[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return source.substring(openIndex, i + 1)
                }
            }
        }
        return source.substring(openIndex)
    }
}

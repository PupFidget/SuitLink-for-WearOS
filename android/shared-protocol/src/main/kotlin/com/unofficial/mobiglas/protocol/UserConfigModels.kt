package com.unofficial.mobiglas.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class ThemePreset(
    val displayName: String,
    val primaryHex: Long,
    val secondaryHex: Long,
    val surfaceHex: Long,
    val dangerHex: Long = 0xFFFF5A5FL,
    val safeHex: Long = 0xFF3EE8ACL,
) {
    @SerialName("CLASSIC_CYAN")
    CLASSIC_CYAN("Classic Cyan", 0xFF6CD4EBL, 0xFFB8D4E2L, 0xFF0B1E2BL),

    @SerialName("MICROTECH_FROST")
    MICROTECH_FROST("microTech Frost", 0xFFBAE6FDL, 0xFFD4EEFCL, 0xFF0C1829L),

    @SerialName("DRAKE_AMBER")
    DRAKE_AMBER("Drake Amber", 0xFFFF9500L, 0xFFFBBF24L, 0xFF1F1609L),

    @SerialName("AEGIS_CRIMSON")
    AEGIS_CRIMSON("Aegis Crimson", 0xFFF87171L, 0xFFFCA5A5L, 0xFF210B0DL),

    @SerialName("MEDIC_EMERALD")
    MEDIC_EMERALD("Medic Emerald", 0xFF10B981L, 0xFF6EE7B7L, 0xFF081F18L),
}

@Serializable
enum class PlayerStatId(val label: String) {
    @SerialName("HEALTH") HEALTH("Health"),
    @SerialName("HEART_RATE") HEART_RATE("Heart Rate"),
    @SerialName("BODY_TEMP") BODY_TEMP("Body Temp"),
    @SerialName("HYDRATION") HYDRATION("Hydration"),
    @SerialName("NUTRITION") NUTRITION("Nutrition"),
    @SerialName("INTOXICATION") INTOXICATION("Intoxication"),
    @SerialName("BLOOD_OXYGEN") BLOOD_OXYGEN("Blood O2"),
    @SerialName("ATMOSPHERE") ATMOSPHERE("Atmosphere"),
    @SerialName("RADIATION") RADIATION("Radiation"),
    @SerialName("EXTERNAL_TEMP") EXTERNAL_TEMP("External Temp"),
    @SerialName("PRESSURE") PRESSURE("Pressure"),
    @SerialName("GRAVITY") GRAVITY("Gravity"),
    @SerialName("LOCATION") LOCATION("Location"),
    @SerialName("JURISDICTION") JURISDICTION("Jurisdiction"),
    @SerialName("CRIME_STAT") CRIME_STAT("CrimeStat"),
    @SerialName("UEC_BALANCE") UEC_BALANCE("aUEC"),
    @SerialName("CONTRACT") CONTRACT("Contract");

    companion object {
        val defaultOrder: List<PlayerStatId> = entries.toList()
    }
}

@Serializable
data class AlertConfig(
    val hapticsEnabled: Boolean = true,
    val healthWarnPct: Int = 50,
    val healthDangerPct: Int = 25,
    val oxygenDangerPct: Int = 35,
    val radiationWarnRate: Float = 0.7f,
    val coldTempWarnC: Float = -20f,
    val heatTempWarnC: Float = 40f,
    val alertCooldownSeconds: Int = 30,
)

@Serializable
data class MobiGlasConfig(
    val themePreset: ThemePreset = ThemePreset.CLASSIC_CYAN,
    val customAccentArgb: Long? = null,
    val visibleStats: Set<PlayerStatId> = PlayerStatId.defaultOrder.toSet(),
    val statOrder: List<PlayerStatId> = PlayerStatId.defaultOrder,
    val useFahrenheit: Boolean = false,
    val keepScreenOnWhilePlaying: Boolean = false,
    val alertConfig: AlertConfig = AlertConfig(),
    val updatedAtUnixMs: Long = 0L,
) {
    val activeAccentArgb: Long
        get() = customAccentArgb ?: themePreset.primaryHex

    fun orderedVisibleStats(): List<PlayerStatId> =
        statOrder.filter { it in visibleStats }
}

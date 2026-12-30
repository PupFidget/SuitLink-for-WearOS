package space.suitlink.phone.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import space.suitlink.protocol.SuitLinkConfig
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

@Immutable
data class PhoneThemeTokens(
    val colorScheme: ColorScheme,
    val safe: Color,
    val warning: Color,
    val hazard: Color,
    val cold: Color,
    val radialCenter: Color,
    val radialMid: Color,
    val dotColor: Color,
    val podFill: Color,
    val podBorder: Color,
    val textHero: Color,
    val textSecondary: Color,
    val textMuted: Color,
)

private val HAZARD_CANDIDATES = longArrayOf(
    0xFFFF3884L,
    0xFFFF7E1AL,
    0xFFFF4824L,
    0xFFFF5A5FL,
    0xFFFF4769L,
    0xFFE11D48L,
)

private val WARNING_CANDIDATES = longArrayOf(
    0xFFE8FF2EL,
    0xFFFFE600L,
    0xFFFF6B1AL,
    0xFFFF9500L,
    0xFFFACC15L,
)

private val SAFE_CANDIDATES = longArrayOf(
    0xFF38E8FFL,
    0xFF3EE8ACL,
    0xFF66EB5EL,
    0xFF4CE0FFL,
)

private const val CUSTOM_ACCENT_SATURATION_GATE = 0.25f
private const val SEMANTIC_HUE_COLLISION_DEG = 25f
private const val MIN_AA_CONTRAST = 4.5f

fun resolvePhoneThemeTokens(config: SuitLinkConfig): PhoneThemeTokens {
    val preset = config.themePreset
    val primaryArgb = config.activeAccentArgb
    val customAccent = config.customAccentArgb

    val onPrimaryArgb = if (customAccent == null) {
        preset.onPrimaryHex
    } else {
        computeContrastInkArgb(primaryArgb, preferredDarkArgb = preset.onPrimaryHex)
    }

    var safeArgb = preset.safeHex
    var warningArgb = preset.warningHex
    var hazardArgb = preset.dangerHex

    if (customAccent != null) {
        val (accentHue, accentSat, _) = rgbToHsv(customAccent)
        if (accentSat >= CUSTOM_ACCENT_SATURATION_GATE) {
            if (hueDistance(accentHue, hueOf(hazardArgb)) < SEMANTIC_HUE_COLLISION_DEG) {
                hazardArgb = pickNonCollidingSemantic(
                    accentHue = accentHue,
                    candidates = HAZARD_CANDIDATES,
                    surfaceHex = preset.surfaceHex,
                    phoneSurfaceHex = preset.phoneSurfaceHex,
                    fallback = hazardArgb,
                )
            }
            if (hueDistance(accentHue, hueOf(warningArgb)) < SEMANTIC_HUE_COLLISION_DEG) {
                warningArgb = pickNonCollidingSemantic(
                    accentHue = accentHue,
                    candidates = WARNING_CANDIDATES,
                    surfaceHex = preset.surfaceHex,
                    phoneSurfaceHex = preset.phoneSurfaceHex,
                    fallback = warningArgb,
                )
            }
            if (hueDistance(accentHue, hueOf(safeArgb)) < SEMANTIC_HUE_COLLISION_DEG) {
                safeArgb = pickNonCollidingSemantic(
                    accentHue = accentHue,
                    candidates = SAFE_CANDIDATES,
                    surfaceHex = preset.surfaceHex,
                    phoneSurfaceHex = preset.phoneSurfaceHex,
                    fallback = safeArgb,
                )
            }
        }
    }

    val onErrorArgb = computeContrastInkArgb(hazardArgb)

    val colorScheme = darkColorScheme(
        primary = Color(primaryArgb),
        onPrimary = Color(onPrimaryArgb),
        primaryContainer = Color(preset.trackHex),
        onPrimaryContainer = Color(preset.heroHex),
        secondary = Color(preset.secondaryHex),
        onSecondary = Color(preset.onSecondaryHex),
        secondaryContainer = Color(preset.trackHex),
        onSecondaryContainer = Color(preset.heroHex),
        background = Color(preset.phoneBackgroundHex),
        onBackground = Color(preset.heroHex),
        surface = Color(preset.phoneSurfaceHex),
        onSurface = Color(preset.heroHex),
        surfaceVariant = Color(preset.surfaceHex),
        surfaceContainer = Color(preset.surfaceHex),
        surfaceContainerHigh = Color(preset.trackHex),
        onSurfaceVariant = Color(preset.textMutedHex),
        outline = Color(preset.podBorderHex).copy(alpha = 0.55f),
        error = Color(hazardArgb),
        onError = Color(onErrorArgb),
    )

    val podBorderColor = if (customAccent != null) {
        Color(customAccent).copy(alpha = 0.85f)
    } else {
        Color(preset.podBorderHex)
    }

    return PhoneThemeTokens(
        colorScheme = colorScheme,
        safe = Color(safeArgb),
        warning = Color(warningArgb),
        hazard = Color(hazardArgb),
        cold = Color(preset.coldHex),
        radialCenter = Color(preset.radialCenterHex),
        radialMid = Color(preset.radialMidHex),
        dotColor = Color(preset.dotColorHex),
        podFill = Color(preset.surfaceHex),
        podBorder = podBorderColor,
        textHero = Color(preset.heroHex),
        textSecondary = Color(preset.textSecondaryHex),
        textMuted = Color(preset.textMutedHex),
    )
}

private fun pickNonCollidingSemantic(
    accentHue: Float,
    candidates: LongArray,
    surfaceHex: Long,
    phoneSurfaceHex: Long,
    fallback: Long,
): Long {
    val best = candidates.firstOrNull { candidate ->
        hueDistance(accentHue, hueOf(candidate)) >= SEMANTIC_HUE_COLLISION_DEG &&
            contrastRatio(candidate, surfaceHex) >= MIN_AA_CONTRAST &&
            contrastRatio(candidate, phoneSurfaceHex) >= MIN_AA_CONTRAST
    }
    if (best != null) return best

    val hueMatchOnly = candidates.maxByOrNull { candidate ->
        hueDistance(accentHue, hueOf(candidate))
    }
    return hueMatchOnly ?: fallback
}

internal fun computeContrastInkArgb(
    backgroundArgb: Long,
    preferredDarkArgb: Long? = null,
): Long {
    val darkCandidate = preferredDarkArgb ?: 0xFF0A0E12L
    val black = 0xFF000000L
    val white = 0xFFFFFFFFL
    val darkRatio = contrastRatio(darkCandidate, backgroundArgb)
    val whiteRatio = contrastRatio(white, backgroundArgb)
    return when {
        darkRatio >= MIN_AA_CONTRAST && darkRatio >= whiteRatio -> darkCandidate
        contrastRatio(black, backgroundArgb) >= whiteRatio -> black
        else -> white
    }
}

internal fun contrastRatio(foregroundArgb: Long, backgroundArgb: Long): Float {
    val l1 = relativeLuminance(foregroundArgb)
    val l2 = relativeLuminance(backgroundArgb)
    val lighter = max(l1, l2)
    val darker = min(l1, l2)
    return (lighter + 0.05f) / (darker + 0.05f)
}

internal fun relativeLuminance(argb: Long): Float {
    val r = linearizeChannel(((argb shr 16) and 0xFF) / 255f)
    val g = linearizeChannel(((argb shr 8) and 0xFF) / 255f)
    val b = linearizeChannel((argb and 0xFF) / 255f)
    return 0.2126f * r + 0.7152f * g + 0.0722f * b
}

private fun linearizeChannel(c: Float): Float =
    if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)

internal fun hueOf(argb: Long): Float = rgbToHsv(argb).first

internal fun saturationOf(argb: Long): Float = rgbToHsv(argb).second

internal fun rgbToHsv(argb: Long): Triple<Float, Float, Float> {
    val r = ((argb shr 16) and 0xFF) / 255f
    val g = ((argb shr 8) and 0xFF) / 255f
    val b = (argb and 0xFF) / 255f
    val maxC = max(r, max(g, b))
    val minC = min(r, min(g, b))
    val delta = maxC - minC

    val hue = when {
        delta == 0f -> 0f
        maxC == r -> 60f * (((g - b) / delta) % 6f)
        maxC == g -> 60f * (((b - r) / delta) + 2f)
        else -> 60f * (((r - g) / delta) + 4f)
    }.let { if (it < 0f) it + 360f else it }

    val sat = if (maxC == 0f) 0f else delta / maxC
    return Triple(hue, sat, maxC)
}

internal fun hueDistance(h1: Float, h2: Float): Float {
    val d = abs(h1 - h2) % 360f
    return if (d > 180f) 360f - d else d
}

val LocalPhoneThemeTokens = staticCompositionLocalOf {
    resolvePhoneThemeTokens(SuitLinkConfig())
}

@Composable
fun PhoneSuitLinkTheme(
    config: SuitLinkConfig,
    content: @Composable () -> Unit,
) {
    val tokens = remember(config.themePreset, config.customAccentArgb) {
        resolvePhoneThemeTokens(config)
    }

    CompositionLocalProvider(LocalPhoneThemeTokens provides tokens) {
        MaterialTheme(
            colorScheme = tokens.colorScheme,
            content = content,
        )
    }
}

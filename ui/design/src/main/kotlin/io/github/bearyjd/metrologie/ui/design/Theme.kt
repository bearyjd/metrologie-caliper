package io.github.bearyjd.metrologie.ui.design

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

/**
 * Semantic colours. Okabe-Ito based starting values (VIEWFINDER_UX 3.2; distinguishability under colour-vision
 * deficiency is PLAUSIBLE, not verified here: test V3). Rule G1: [confirmed] is used only for confirmed instrument
 * readings and the VERIFIED model state, never for estimates, inferences or assumptions.
 *
 * Each tone has a fill colour (for graphics, >= 3:1 against its background) and a stronger text colour
 * ([text]) for use as text on [MetrologieColors.surface]. Neither is the only carrier of meaning (see [Glyph]).
 */
@Immutable
class MetrologieColors(
    val confirmed: Color,
    val next: Color,
    val pending: Color,
    val conflict: Color,
    val unverified: Color,
    val waived: Color,
    val estimated: Color,
    val measured: Color,
    val inferred: Color,
    val assumed: Color,
    /** Text-safe variants (darker in light theme, lighter in dark theme). */
    val confirmedText: Color,
    val nextText: Color,
    val conflictText: Color,
    /** Halo colour for annotations drawn over busy backgrounds. */
    val halo: Color,
    /** Stroke multiplier: 1 normally, larger in high-contrast mode. */
    val strokeScale: Float,
    val highContrast: Boolean,
) {
    fun of(t: Tone): Color = when (t) {
        Tone.CONFIRMED -> confirmed
        Tone.NEXT -> next
        Tone.PENDING -> pending
        Tone.CONFLICT -> conflict
        Tone.UNVERIFIED -> unverified
        Tone.WAIVED -> waived
        Tone.ESTIMATED -> estimated
        Tone.MEASURED -> measured
        Tone.INFERRED -> inferred
        Tone.ASSUMED -> assumed
    }

    /** Text-safe colour for [t]; neutral tones fall back to [fallback]. */
    fun textOf(t: Tone, fallback: Color): Color = when (t) {
        Tone.CONFIRMED, Tone.MEASURED -> confirmedText
        Tone.NEXT, Tone.UNVERIFIED -> nextText
        Tone.CONFLICT -> conflictText
        else -> fallback
    }
}

private val OkabeAmber = Color(0xFFE69F00)
private val OkabeGreen = Color(0xFF009E73)
private val OkabeVermillion = Color(0xFFD55E00)
private val OkabeBlue = Color(0xFF0072B2)
private val OkabePurple = Color(0xFFCC79A7)

fun lightMetrologieColors(highContrast: Boolean = false) = MetrologieColors(
    confirmed = if (highContrast) Color(0xFF00694D) else OkabeGreen,
    next = if (highContrast) Color(0xFFB07800) else OkabeAmber,
    pending = Color(0xFF6B6B6B),
    conflict = if (highContrast) Color(0xFFA64500) else OkabeVermillion,
    unverified = if (highContrast) Color(0xFFB07800) else OkabeAmber,
    waived = Color(0xFF6B6B6B),
    estimated = Color(0xFF6B6B6B),
    measured = if (highContrast) Color(0xFF00694D) else OkabeGreen,
    inferred = if (highContrast) Color(0xFF004C7A) else OkabeBlue,
    assumed = if (highContrast) Color(0xFF8F3F70) else Color(0xFFA84F87),
    confirmedText = Color(0xFF00694D),
    nextText = Color(0xFF7A5300),
    conflictText = Color(0xFFA64500),
    halo = Color.White,
    strokeScale = if (highContrast) 1.5f else 1f,
    highContrast = highContrast,
)

fun darkMetrologieColors(highContrast: Boolean = false) = MetrologieColors(
    confirmed = if (highContrast) Color(0xFF2BD9A6) else OkabeGreen,
    next = if (highContrast) Color(0xFFFFC233) else OkabeAmber,
    pending = Color(0xFF9E9E9E),
    conflict = if (highContrast) Color(0xFFFF8A3D) else OkabeVermillion,
    unverified = if (highContrast) Color(0xFFFFC233) else OkabeAmber,
    waived = Color(0xFF9E9E9E),
    estimated = Color(0xFF9E9E9E),
    measured = if (highContrast) Color(0xFF2BD9A6) else OkabeGreen,
    inferred = if (highContrast) Color(0xFF7CC4F2) else Color(0xFF56B4E9),
    assumed = OkabePurple,
    confirmedText = Color(0xFF3DDCA9),
    nextText = Color(0xFFFFC233),
    conflictText = Color(0xFFFF9A5C),
    halo = Color.Black,
    strokeScale = if (highContrast) 1.5f else 1f,
    highContrast = highContrast,
)

val LocalMetrologieColors = staticCompositionLocalOf { lightMetrologieColors() }

/** Access to the semantic colours: `MetrologieTheme.colors`. */
object MetrologieTheme {
    val colors: MetrologieColors
        @Composable @ReadOnlyComposable get() = LocalMetrologieColors.current
}

internal fun lightSchemeForTest(): ColorScheme = baseScheme(false, false)
internal fun darkSchemeForTest(): ColorScheme = baseScheme(true, false)

private fun baseScheme(dark: Boolean, highContrast: Boolean): ColorScheme =
    if (dark) {
        darkColorScheme(
            primary = Color(0xFFB9C3FF), onPrimary = Color(0xFF14226E), primaryContainer = Color(0xFF2E3A8C), onPrimaryContainer = Color(0xFFDDE1FF), surfaceVariant = Color(0xFF2A2B33), onSurfaceVariant = Color(0xFFC7C6D0), outline = Color(0xFF918F9A),
            surface = if (highContrast) Color.Black else Color(0xFF121316), onSurface = if (highContrast) Color.White else Color(0xFFE3E2E6),
            background = if (highContrast) Color.Black else Color(0xFF121316), onBackground = if (highContrast) Color.White else Color(0xFFE3E2E6),
            error = Color(0xFFFFB4AB),
        )
    } else {
        lightColorScheme(
            primary = Color(0xFF3A4BB0), onPrimary = Color.White, primaryContainer = Color(0xFFDDE1FF), onPrimaryContainer = Color(0xFF0B1666), surfaceVariant = Color(0xFFEDECF4), onSurfaceVariant = Color(0xFF46464F), outline = Color(0xFF777680),
            surface = if (highContrast) Color.White else Color(0xFFFAF9FD), onSurface = if (highContrast) Color.Black else Color(0xFF1A1B1F),
            background = if (highContrast) Color.White else Color(0xFFFAF9FD), onBackground = if (highContrast) Color.Black else Color(0xFF1A1B1F),
            error = Color(0xFFBA1A1A),
        )
    }

/**
 * App theme. [dynamicColor] (Material You) only recolours the neutral chrome; the semantic status and provenance
 * colours are fixed on purpose so that "green = confirmed" never changes with the wallpaper. [highContrast]
 * strengthens text/surface contrast and stroke widths.
 */
@Composable
fun MetrologieTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    highContrast: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val scheme = if (dynamicColor && !highContrast && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        baseScheme(darkTheme, highContrast)
    }
    val colors = if (darkTheme) darkMetrologieColors(highContrast) else lightMetrologieColors(highContrast)
    CompositionLocalProvider(LocalMetrologieColors provides colors) {
        MaterialTheme(colorScheme = scheme, typography = MetrologieTypography, shapes = MetrologieShapes, content = content)
    }
}

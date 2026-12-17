package io.github.bearyjd.metrologie.ui.design

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Shapes
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Spacing and size tokens (UI_PLAN section 3). */
object Space { val xs = 4.dp; val s = 8.dp; val m = 16.dp; val l = 24.dp; val xl = 32.dp }

/** Minimum touch targets: 48 dp for everything tappable, 56 dp for the one primary action on a screen. */
object Touch { val min = 48.dp; val primary = 56.dp }

val MetrologieShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp), extraLarge = RoundedCornerShape(28.dp),
)

/** Type scale: large title 34, title 22, body 16, label 14, readout 64 with tabular figures. System font only. */
val MetrologieTypography = Typography(
    headlineLarge = TextStyle(fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp),
    bodySmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    labelLarge = TextStyle(fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
)

/** The one number on a measuring screen: [tabular] digits so the width never jumps while the caliper moves. */
val ReadoutStyle = TextStyle(fontSize = 64.sp, lineHeight = 72.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Default, fontFeatureSettings = "tnum")

/** Screen with a large title. Content scrolls with the caller's own container; this only lays out the header and padding. */
@Composable
fun LargeTitle(title: String, modifier: Modifier = Modifier, subtitle: String? = null, trailing: @Composable (() -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(horizontal = Space.m, vertical = Space.s), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineLarge, modifier = Modifier.semantics { heading() })
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        trailing?.invoke()
    }
}

/** The one filled action of a screen: pill, 56 dp high. */
@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Button(onClick = onClick, enabled = enabled, modifier = modifier.fillMaxWidth().heightIn(min = Touch.primary), shape = CircleShape) {
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

/** A quiet second action: outlined pill, 48 dp high. */
@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    OutlinedButton(onClick = onClick, enabled = enabled, modifier = modifier.fillMaxWidth().heightIn(min = Touch.min), shape = CircleShape, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

/** Text-only action for the rare third choice (a link under the primary button). */
@Composable
fun LinkButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    TextButton(onClick = onClick, modifier = modifier.heightIn(min = Touch.min)) { Text(text, style = MaterialTheme.typography.labelLarge) }
}

/** Big card that starts the main job. The whole card is the target. */
@Composable
fun HeroCard(title: String, body: String, actionLabel: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Card(
        onClick = onClick, modifier = modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer),
    ) {
        Column(Modifier.padding(Space.l), verticalArrangement = Arrangement.spacedBy(Space.s)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Text(body, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(Space.xs))
            Text(actionLabel, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
    }
}

/** Plain card used for list items (projects). The whole card is the target; no per-row buttons. */
@Composable
fun ListCard(title: String, subtitle: String?, onClick: () -> Unit, modifier: Modifier = Modifier, trailing: @Composable (() -> Unit)? = null) {
    Card(onClick = onClick, modifier = modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Row(Modifier.padding(Space.m).heightIn(min = Touch.min), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            trailing?.invoke()
        }
    }
}

/** A row in Settings: title, optional detail, whole row tappable. */
@Composable
fun SettingsRow(title: String, onClick: () -> Unit, modifier: Modifier = Modifier, detail: String? = null) {
    Column(modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = Touch.min).padding(horizontal = Space.m, vertical = Space.s)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier.padding(horizontal = Space.m, vertical = Space.s).semantics { heading() })
}

/** Progress through a wizard: [count] dots with [current] (0-based) filled. Read out as "Step 2 of 5". */
@Composable
fun StepDots(count: Int, current: Int, modifier: Modifier = Modifier) {
    require(count > 0)
    val stepText = stringResource(R.string.step_of, current.coerceIn(0, count - 1) + 1, count)
    val active = MaterialTheme.colorScheme.primary; val idle = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
    Row(
        modifier.semantics { contentDescription = stepText },
        horizontalArrangement = Arrangement.spacedBy(Space.s), verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(count) { i -> Box(Modifier.size(if (i == current) 10.dp else 8.dp).background(if (i == current) active else idle, CircleShape)) }
    }
}

/** Which moment a readout shows. Only a capture and its confirmation are announced to TalkBack; a streaming live value never is (LF-15). */
enum class ReadoutPhase(val announces: Boolean) {
    LIVE(false), CAPTURED(true), CONFIRMED(true);

    /** The live-region mode [ReadoutDisplay] applies: null (no live region) for [LIVE], Polite otherwise. */
    val liveRegionMode: LiveRegionMode? get() = if (announces) LiveRegionMode.Polite else null

    companion object {
        /** Phase used when the caller does not name one: a confirmed readout is CONFIRMED, anything else CAPTURED. */
        fun defaultFor(confirmed: Boolean): ReadoutPhase = if (confirmed) CONFIRMED else CAPTURED
    }
}

/**
 * The big number. [confirmed] switches the colour to the confirmed tone (rule G1: green only for confirmed readings) and the
 * label says so in words, so colour is never the only carrier. Announced as a polite live region only when [phase] announces (capture, confirm); a [ReadoutPhase.LIVE] value is never spoken on every update.
 */
@Composable
fun ReadoutDisplay(value: String, unit: String, label: String, confirmed: Boolean, modifier: Modifier = Modifier, description: String = "$label $value $unit", phase: ReadoutPhase = ReadoutPhase.defaultFor(confirmed)) {
    val tone = if (confirmed) MetrologieTheme.colors.confirmedText else MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier.fillMaxWidth().semantics { phase.liveRegionMode?.let { liveRegion = it }; contentDescription = description }, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.Bottom) {
            if (confirmed) { GlyphIcon(Glyph.CHECK_CIRCLE, tone, size = 32.dp); Spacer(Modifier.size(Space.s)) } // glyph plus colour, never colour alone
            Text(value, style = ReadoutStyle, color = tone)
            Text(" $unit", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = Space.s))
        }
    }
}

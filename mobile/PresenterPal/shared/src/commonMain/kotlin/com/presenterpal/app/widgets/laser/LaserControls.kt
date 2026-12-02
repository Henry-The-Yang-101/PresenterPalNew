package com.presenterpal.app.widgets.laser

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.luminance
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Palette
import com.composables.icons.lucide.X
import com.presenterpal.app.ui.*
import com.presenterpal.app.widgets.core.LocalPresentationInteraction

@Composable
internal fun PointerModeSwitch(penSelected: Boolean, thumbPosition: Float, onSelect: (Boolean) -> Unit) {
    val segment = 66.dp
    val inset = 3.dp
    Box(
        Modifier.coachTarget("pointer-mode").width(segment * 2 + inset * 2).height(44.dp).clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
            .padding(inset),
    ) {
        Box(Modifier.offset(x = segment * thumbPosition).width(segment).fillMaxHeight().background(MaterialTheme.colorScheme.primary, CircleShape))
        Row(Modifier.fillMaxSize().selectableGroup()) {
            for (pen in listOf(false, true)) {
                val active = pen == penSelected
                Box(
                    Modifier.weight(1f).fillMaxHeight().clip(CircleShape)
                        .selectable(selected = active, role = Role.Tab, onClick = { onSelect(pen) }),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(if (pen) "Pen" else "Laser", color = if (pen == (thumbPosition >= 0.5f)) MaterialTheme.colorScheme.onPrimary else PresenterInk,
                        fontSize = 14.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

/** "On" / "Off" caption shown under the flashlight, or the dot size (as a percentage) while it is being dragged. */
@Composable
fun StatusLabel(isOn: Boolean, level: Float, dragging: Boolean, modifier: Modifier = Modifier) {
    Text(if (dragging) "Size ${sizePercent(level)}%" else if (isOn) "On" else "Off",
        color = PresenterInk.copy(alpha = 0.6f), fontSize = 16.sp, modifier = modifier)
}

fun sizePercent(level: Float): Int = (level.coerceIn(0f, 1f) * 100).roundToInt()

@Composable
fun ColorSwatch(
    option: FlashlightColor,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    diameter: Dp = 56.dp,
) {
    val feedback = LocalPresenterFeedback.current
    val active = LocalPresentationInteraction.current
    Box(
        modifier = modifier
            .size(diameter)
            .clip(CircleShape)
            .background(option.color)
            .semantics { contentDescription = option.label; this.selected = selected }
            .clickable(enabled = active, role = Role.RadioButton, onClick = { if (!selected) feedback.haptic(HapticCue.Selection); onClick() }),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Icon(Lucide.Check, contentDescription = null, Modifier.size(diameter * 0.5f), tint = if (option.color.luminance() > 0.179f) Color.Black else Color.White)
    }
}

@Composable
fun ColorSwatchRow(
    selected: FlashlightColor,
    onSelect: (FlashlightColor) -> Unit,
    modifier: Modifier = Modifier,
    diameter: Dp = 56.dp,
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        FlashlightColor.entries.forEach { option ->
            ColorSwatch(option, option == selected, { onSelect(option) }, diameter = diameter)
        }
    }
}

/** Compact tool button with a full touch target. */
@Composable
internal fun RoundIconButton(
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    cue: HapticCue = HapticCue.Light,
    icon: @Composable () -> Unit,
) {
    val feedback = LocalPresenterFeedback.current
    val active = enabled && LocalPresentationInteraction.current
    Box(
        modifier = modifier
            .size(44.dp)
            .alpha(if (active) 1f else 0.45f)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
            .semantics { contentDescription = description }
            .clickable(enabled = active, role = Role.Button, onClick = { feedback.haptic(cue); onClick() }),
        contentAlignment = Alignment.Center,
    ) { icon() }
}

@Composable
fun PaletteButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    RoundIconButton("Choose color", onClick, modifier) { Icon(Lucide.Palette, contentDescription = null, Modifier.size(22.dp), tint = PresenterInk) }
}

/** Covers the whole widget with the colour picker. Used by the half and quarter sizes. */
@Composable
fun ColorPickerOverlay(
    selected: FlashlightColor,
    onSelect: (FlashlightColor) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    swatchDiameter: Dp = 56.dp,
    contentTopInset: Dp = 0.dp,
) {
    Box(
        modifier
            .background(MaterialTheme.colorScheme.surface)
            // swallow taps so they don't reach the flashlight underneath
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, top = 12.dp, end = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Color", color = PresenterInk, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            RoundIconButton("Close color picker", onClose) { Icon(Lucide.X, contentDescription = null, Modifier.size(22.dp), tint = PresenterInk) }
        }
        Column(Modifier.align(Alignment.Center).padding(top = contentTopInset), horizontalAlignment = Alignment.CenterHorizontally) {
            ColorSwatchRow(selected, onSelect, diameter = swatchDiameter)
        }
    }
}

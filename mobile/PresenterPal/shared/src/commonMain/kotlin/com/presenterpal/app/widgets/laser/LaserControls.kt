package com.presenterpal.app.widgets.laser

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Palette
import com.composables.icons.lucide.X
import com.presenterpal.app.ui.GlassInk

/** "On" / "Off" caption shown under the flashlight. */
@Composable
fun StatusLabel(isOn: Boolean, modifier: Modifier = Modifier) {
    Text(if (isOn) "On" else "Off", color = GlassInk.copy(alpha = 0.6f), fontSize = 16.sp, modifier = modifier)
}

@Composable
fun ColorSwatch(
    option: FlashlightColor,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    diameter: Dp = 56.dp,
) {
    Box(
        modifier = modifier
            .size(diameter)
            .shadow(12.dp, CircleShape, ambientColor = option.color, spotColor = option.color)
            .clip(CircleShape)
            .background(option.color)
            .semantics { contentDescription = option.label; this.selected = selected }
            .clickable(role = Role.RadioButton, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Icon(Lucide.Check, contentDescription = null, Modifier.size(diameter * 0.5f), tint = Color.White)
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

/** Small round glass button used for the palette and close icons. */
@Composable
private fun RoundIconButton(description: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: @Composable () -> Unit) {
    Box(
        modifier = modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.12f))
            .border(1.dp, Color.White.copy(alpha = 0.12f), CircleShape)
            .semantics { contentDescription = description }
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { icon() }
}

@Composable
fun PaletteButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    RoundIconButton("Choose color", onClick, modifier) { Icon(Lucide.Palette, contentDescription = null, Modifier.size(22.dp), tint = Color.White) }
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
            .background(Color(0xFF111111).copy(alpha = 0.7f))
            // swallow taps so they don't reach the flashlight underneath
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, top = 12.dp, end = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Color", color = GlassInk, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            RoundIconButton("Close color picker", onClose) { Icon(Lucide.X, contentDescription = null, Modifier.size(22.dp), tint = Color.White) }
        }
        Column(Modifier.align(Alignment.Center).padding(top = contentTopInset), horizontalAlignment = Alignment.CenterHorizontally) {
            ColorSwatchRow(selected, onSelect, diameter = swatchDiameter)
            Spacer(Modifier.height(10.dp))
            Text("Tap a color to select", color = GlassInk.copy(alpha = 0.6f), fontSize = 14.sp)
        }
    }
}

package com.presenterpal.app.widgets.core

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.presenterpal.app.ui.PresenterInk

/** Placeholder content for a widget that hasn't been built yet: just its name, scaled to the slot. */
@Composable
fun StubWidgetContent(label: String, size: WidgetSize, modifier: Modifier = Modifier) {
    val fontSize = when (size) {
        WidgetSize.FULL -> 40.sp
        WidgetSize.HALF -> 32.sp
        WidgetSize.QUARTER -> 24.sp
    }
    Box(modifier.padding(16.dp), contentAlignment = Alignment.Center) {
        Text(label, color = PresenterInk, fontSize = fontSize, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    }
}

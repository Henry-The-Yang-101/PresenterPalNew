package com.presenterpal.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val PresenterInk: androidx.compose.ui.graphics.Color
    @Composable get() = MaterialTheme.colorScheme.onSurface

@Composable
fun PresenterPanel(
    modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.Center,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(modifier.clip(PanelShape).background(MaterialTheme.colorScheme.surface)
        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, PanelShape),
        contentAlignment = contentAlignment, content = content)
}

@Composable
fun PresenterButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    PresenterPanel(modifier.heightIn(min = 72.dp).clip(PanelShape)
        .clickable(role = Role.Button, onClick = onClick)) {
        Text(label, color = PresenterInk, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun Modifier.presenterBackdrop(): Modifier = background(MaterialTheme.colorScheme.background)

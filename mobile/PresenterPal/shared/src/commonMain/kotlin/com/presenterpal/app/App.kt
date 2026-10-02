package com.presenterpal.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.presenterpal.app.harness.WidgetHarness

@Composable
@Preview
fun App() {
    MaterialTheme {
        WidgetHarness()
    }
}

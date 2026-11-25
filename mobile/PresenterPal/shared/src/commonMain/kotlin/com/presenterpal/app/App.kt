package com.presenterpal.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.presenterpal.app.events.VolumeButtonSource
import com.presenterpal.app.pairing.CredentialStore
import com.presenterpal.app.pairing.BACKEND_URL
import com.presenterpal.app.pairing.PairingGate
import com.presenterpal.app.captions.CaptionSource
import com.presenterpal.app.pairing.PairingViewModel
import com.presenterpal.app.settings.LocalSettings
import com.presenterpal.app.settings.SettingsViewModel
import com.presenterpal.app.settings.rememberSettingsDatabasePath
import com.presenterpal.app.ui.*

@Composable
fun App(
    store: CredentialStore,
    volumeButtons: VolumeButtonSource,
    captionSource: CaptionSource? = null,
    backendUrl: String = BACKEND_URL,
    onAppearanceChanged: (Boolean) -> Unit = {},
) {
    val dbPath = rememberSettingsDatabasePath()
    val settings = viewModel(key = dbPath) { SettingsViewModel(dbPath) }
    val model = viewModel(key = backendUrl) { PairingViewModel(store, backendUrl) }
    val state by model.controller.state.collectAsState()
    val dark = state.usesDarkTheme
    val haptics = rememberPlatformHaptics()
    val feedback = remember(haptics) { PresenterFeedback(haptics) }
    val reducedMotion = rememberReducedMotion()
    LaunchedEffect(dark) { onAppearanceChanged(dark) }
    PresenterTheme(dark) {
        CompositionLocalProvider(LocalSettings provides settings.controller,
            LocalPresenterFeedback provides feedback, LocalReducedMotion provides reducedMotion) {
            Box(Modifier.fillMaxSize()) {
                PairingGate(model, volumeButtons, captionSource)
                PresenterToastHost(feedback, Modifier.align(Alignment.TopCenter))
            }
        }
    }
}

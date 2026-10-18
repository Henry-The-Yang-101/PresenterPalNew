package com.presenterpal.app

import androidx.compose.ui.window.ComposeUIViewController
import com.presenterpal.app.pairing.CredentialStore

fun MainViewController(store: CredentialStore, volumeButtons: com.presenterpal.app.events.VolumeButtonSource) =
    ComposeUIViewController { App(store, volumeButtons) }

package com.presenterpal.app

import com.presenterpal.app.events.VolumeButtonSource

import androidx.compose.ui.window.ComposeUIViewController
import com.presenterpal.app.pairing.CredentialStore

fun MainViewController(store: CredentialStore, volumeButtons: VolumeButtonSource) =
    ComposeUIViewController { App(store, volumeButtons) }

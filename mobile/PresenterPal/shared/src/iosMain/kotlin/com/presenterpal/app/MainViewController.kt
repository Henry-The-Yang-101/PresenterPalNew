package com.presenterpal.app

import androidx.compose.ui.window.ComposeUIViewController
import com.presenterpal.app.pairing.CredentialStore

fun MainViewController(store: CredentialStore) = ComposeUIViewController { App(store) }

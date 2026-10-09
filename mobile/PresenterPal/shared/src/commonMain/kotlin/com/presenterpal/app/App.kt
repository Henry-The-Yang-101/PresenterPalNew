package com.presenterpal.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import com.presenterpal.app.pairing.CredentialStore
import com.presenterpal.app.pairing.PairingGate

@Composable
fun App(store: CredentialStore) {
    MaterialTheme {
        PairingGate(store)
    }
}

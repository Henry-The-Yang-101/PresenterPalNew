package com.presenterpal.app.pairing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope

class PairingViewModel(store: CredentialStore, backendUrl: String = BACKEND_URL) : ViewModel() {
    val controller = PairingController(viewModelScope, KtorPhoneBackend(backendUrl), store)
    override fun onCleared() { controller.dispose() }
}

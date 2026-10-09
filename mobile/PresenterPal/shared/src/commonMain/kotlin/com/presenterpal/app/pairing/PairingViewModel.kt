package com.presenterpal.app.pairing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope

class PairingViewModel(store: CredentialStore) : ViewModel() {
    val controller = PairingController(viewModelScope, KtorPhoneBackend(), store)
    override fun onCleared() { controller.dispose() }
}

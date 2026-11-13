package com.presenterpal.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.presenterpal.app.events.VolumeButtonSource

import com.presenterpal.app.ui.PresenterTheme
import com.presenterpal.app.ui.usesDarkTheme
import com.presenterpal.app.ui.PanelShape
import com.presenterpal.app.ui.PresenterInk
import com.presenterpal.app.pairing.PairingViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.runtime.collectAsState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import com.presenterpal.app.pairing.CredentialStore
import com.presenterpal.app.pairing.PairingGate

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.presenterpal.app.events.VolumeEvent
import com.presenterpal.app.events.VolumeEventBus
import kotlinx.coroutines.delay


import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.key
import androidx.compose.foundation.layout.offset

data class VolumePopupMessage(val id: Long, val event: VolumeEvent, val slot: Int)

@Composable
fun App(store: CredentialStore, volumeButtons: VolumeButtonSource, onAppearanceChanged: (Boolean) -> Unit = {}) {
    val model = viewModel { PairingViewModel(store) }
    val state by model.controller.state.collectAsState()
    val dark = state.usesDarkTheme
    LaunchedEffect(dark) { onAppearanceChanged(dark) }
    PresenterTheme(dark) {
        Box(modifier = Modifier.fillMaxSize()) {
            PairingGate(model, volumeButtons)

            val messages = remember { mutableStateListOf<VolumePopupMessage>() }
            var currentSlot by remember { mutableStateOf(0) }

            LaunchedEffect(Unit) {
                var idCounter = 0L
                VolumeEventBus.events.collect { event ->
                    if (messages.isEmpty()) {
                        currentSlot = 0
                    }
                    messages.add(VolumePopupMessage(idCounter++, event, currentSlot++))
                }
            }

            for (msg in messages) {
                key(msg.id) {
                    var visible by remember { mutableStateOf(true) }
                    LaunchedEffect(msg) {
                        delay(1000) // Show for 1 second
                        visible = false // Trigger fade out
                        delay(500) // Wait for animation to finish
                        messages.remove(msg) // Clean up
                    }

                    AnimatedVisibility(
                        visible = visible,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .offset(y = (100 + msg.slot * 90).dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .background(MaterialTheme.colorScheme.surfaceVariant, PanelShape)
                                .padding(24.dp)
                        ) {
                            Text(
                                text = if (msg.event == VolumeEvent.UP) "Volume Up" else "Volume Down",
                                color = PresenterInk,
                                fontSize = 24.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}

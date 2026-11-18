package com.presenterpal.app

import com.presenterpal.app.events.VolumeButtonSource

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.presenterpal.app.pairing.CredentialStore
import com.presenterpal.app.pairing.PairingGate
import com.presenterpal.app.settings.LocalSettings
import com.presenterpal.app.settings.SettingsViewModel
import com.presenterpal.app.settings.rememberSettingsDatabasePath

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.presenterpal.app.events.VolumeEvent
import com.presenterpal.app.events.VolumeEventBus
import kotlinx.coroutines.delay


import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.offset

data class VolumePopupMessage(val id: Long, val event: VolumeEvent, val slot: Int)

@Composable
fun App(store: CredentialStore, volumeButtons: VolumeButtonSource) {
    val dbPath = rememberSettingsDatabasePath()
    val settings = viewModel(key = dbPath) { SettingsViewModel(dbPath) }
    CompositionLocalProvider(LocalSettings provides settings.controller) {
        MaterialTheme {
            Box(modifier = Modifier.fillMaxSize()) {
                PairingGate(store, volumeButtons)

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
                                    .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
                                    .padding(24.dp)
                            ) {
                                Text(
                                    text = if (msg.event == VolumeEvent.UP) "Volume Up" else "Volume Down",
                                    color = Color.White,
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
}

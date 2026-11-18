package com.presenterpal.app.ui

import androidx.compose.runtime.*
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSNotificationCenter
import platform.UIKit.*

@OptIn(ExperimentalForeignApi::class)
@Composable
actual fun rememberPlatformHaptics(): (HapticCue) -> Unit = remember {
    val light = UIImpactFeedbackGenerator(UIImpactFeedbackStyle.UIImpactFeedbackStyleLight)
    val selection = UISelectionFeedbackGenerator()
    val notification = UINotificationFeedbackGenerator()
    val perform: (HapticCue) -> Unit = { cue ->
        when (cue) {
            HapticCue.Light -> light.impactOccurred()
            HapticCue.Selection -> selection.selectionChanged()
            HapticCue.Success -> notification.notificationOccurred(UINotificationFeedbackType.UINotificationFeedbackTypeSuccess)
            HapticCue.Warning -> notification.notificationOccurred(UINotificationFeedbackType.UINotificationFeedbackTypeWarning)
        }
    }
    perform
}
@Composable
actual fun rememberReducedMotion(): Boolean {
    var reduced by remember { mutableStateOf(UIAccessibilityIsReduceMotionEnabled()) }
    DisposableEffect(Unit) {
        val observer = NSNotificationCenter.defaultCenter.addObserverForName(
            UIAccessibilityReduceMotionStatusDidChangeNotification, null, null,
        ) { reduced = UIAccessibilityIsReduceMotionEnabled() }
        onDispose { NSNotificationCenter.defaultCenter.removeObserver(observer) }
    }
    return reduced
}
// iOS has no system Back action; each in-app surface keeps its visible close control.
@Composable actual fun PresenterBackHandler(enabled: Boolean, onBack: () -> Unit) = Unit

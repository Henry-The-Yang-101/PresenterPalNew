package com.presenterpal.app.ui

import android.animation.ValueAnimator
import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView

@Composable
actual fun rememberPlatformHaptics(): (HapticCue) -> Unit {
    val view = LocalView.current
    return remember(view) {
        { cue ->
            // Respects system haptic settings, without a vibration permission or override flag.
            val effect = when (cue) {
                HapticCue.Selection -> HapticFeedbackConstants.CLOCK_TICK
                HapticCue.Light -> HapticFeedbackConstants.VIRTUAL_KEY
                HapticCue.Success -> if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY
                HapticCue.Warning -> if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS
            }
            view.performHapticFeedback(effect)
            Unit
        }
    }
}
@Composable actual fun rememberReducedMotion(): Boolean = Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled()
@Composable actual fun PresenterBackHandler(enabled: Boolean, onBack: () -> Unit) = BackHandler(enabled, onBack)

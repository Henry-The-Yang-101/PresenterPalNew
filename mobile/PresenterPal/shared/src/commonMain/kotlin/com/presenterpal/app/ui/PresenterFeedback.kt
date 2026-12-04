package com.presenterpal.app.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.composables.icons.lucide.*
import kotlinx.coroutines.delay

enum class HapticCue { Light, Selection, Success, Warning }
enum class ToastKind { Next, Previous, Success, Info, Warning }
data class PresenterToast(val id: Long, val text: String, val kind: ToastKind, val repeated: Boolean)

/** Repeated actions replace the message and refresh its lifetime, never queue behind it. */
@Stable
class PresenterFeedback(private val haptics: (HapticCue) -> Unit = {}) {
    var toast by mutableStateOf<PresenterToast?>(null)
        private set
    var toastVisible by mutableStateOf(false)
        private set
    private var sequence = 0L

    fun haptic(cue: HapticCue = HapticCue.Light) = haptics(cue)
    fun show(text: String, kind: ToastKind = ToastKind.Info, cue: HapticCue? = HapticCue.Light) {
        cue?.let(::haptic)
        val repeated = toastVisible && toast?.text == text && toast?.kind == kind
        toast = PresenterToast(++sequence, text, kind, repeated)
        toastVisible = true
    }
    fun dismiss(id: Long) { if (toast?.id == id) toastVisible = false }
    fun clear() { toastVisible = false }
}

val LocalPresenterFeedback = staticCompositionLocalOf { PresenterFeedback() }
val LocalReducedMotion = staticCompositionLocalOf { false }
@Composable expect fun rememberPlatformHaptics(): (HapticCue) -> Unit
@Composable expect fun rememberReducedMotion(): Boolean
@Composable expect fun PresenterBackHandler(enabled: Boolean, onBack: () -> Unit)

@Composable
fun PresenterToastHost(feedback: PresenterFeedback, modifier: Modifier = Modifier) {
    val toast = feedback.toast
    val reduceMotion = LocalReducedMotion.current
    val bounce = remember { Animatable(0f) }
    val opacity = remember { Animatable(1f) }
    LaunchedEffect(toast?.id, feedback.toastVisible, reduceMotion) {
        if (toast?.repeated == true && feedback.toastVisible && !reduceMotion) {
            opacity.snapTo(1f)
            // A fresh downward impulse from the current position also works mid-bounce.
            bounce.animateTo(0f, spring(dampingRatio = .72f, stiffness = 240f), initialVelocity = 180f)
        } else {
            bounce.snapTo(0f)
            if (toast?.repeated == true && feedback.toastVisible) {
                opacity.animateTo(.8f, tween(70))
                opacity.animateTo(1f, tween(110))
            } else opacity.snapTo(1f)
        }
    }
    LaunchedEffect(toast?.id, feedback.toastVisible) {
        if (toast != null && feedback.toastVisible) {
            delay(if (toast.kind == ToastKind.Warning) 4000L else 1500L)
            feedback.dismiss(toast.id)
        }
    }
    AnimatedVisibility(
        visible = feedback.toastVisible,
        modifier = modifier.zIndex(10f).graphicsLayer {
            translationY = bounce.value.dp.toPx()
            alpha = opacity.value
        }.statusBarsPadding().padding(top = 8.dp, start = 24.dp, end = 24.dp),
        enter = if (reduceMotion) fadeIn(tween(80)) else
            slideInVertically(spring(dampingRatio = .68f, stiffness = 850f)) { -it * 2 } + fadeIn(tween(90)),
        exit = fadeOut(tween(100)) + if (reduceMotion) ExitTransition.None else slideOutVertically(tween(140)) { -it * 2 },
    ) {
        Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = PresenterInk, shadowElevation = 5.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            AnimatedContent(targetState = toast?.let { it.text to it.kind },
                transitionSpec = { fadeIn(tween(100)) togetherWith fadeOut(tween(80)) }, label = "Toast message") { message ->
                if (message != null) Row(
                    Modifier.widthIn(max = 320.dp).padding(horizontal = 14.dp, vertical = 10.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(when (message.second) {
                        ToastKind.Next -> Lucide.ChevronRight
                        ToastKind.Previous -> Lucide.ChevronLeft
                        ToastKind.Success -> Lucide.Check
                        ToastKind.Warning -> Lucide.CircleAlert
                        ToastKind.Info -> Lucide.Info
                    }, null, Modifier.size(18.dp), tint = if (message.second == ToastKind.Warning)
                        MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary)
                    Text(message.first, style = MaterialTheme.typography.labelLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
fun PresenterIconButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    cue: HapticCue = HapticCue.Light, content: @Composable () -> Unit) {
    val feedback = LocalPresenterFeedback.current
    IconButton(onClick = { feedback.haptic(cue); onClick() }, modifier = modifier, enabled = enabled, content = content)
}

package com.presenterpal.app.widgets.pacingtimer

import androidx.compose.runtime.staticCompositionLocalOf
import kotlin.time.Duration
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** One stopwatch per pairing, independent of widget placement and UI refresh frequency. */
data class PresentationStopwatch(
    private val accumulated: Duration = Duration.ZERO,
    private val startedAt: TimeMark? = null,
    val hasStarted: Boolean = false,
) {
    val isRunning: Boolean get() = startedAt != null

    fun elapsed(): Duration = accumulated + (startedAt?.elapsedNow() ?: Duration.ZERO)

    fun followSlideshow(presenting: Boolean, markNow: () -> TimeMark = TimeSource.Monotonic::markNow): PresentationStopwatch {
        if (presenting == isRunning) return this
        return if (presenting) copy(startedAt = markNow(), hasStarted = true)
        else copy(accumulated = elapsed(), startedAt = null)
    }

    /** Reset during a slideshow keeps counting; reset while paused stays paused. */
    fun reset(markNow: () -> TimeMark = TimeSource.Monotonic::markNow): PresentationStopwatch =
        copy(accumulated = Duration.ZERO, startedAt = if (isRunning) markNow() else null)
}

data class StopwatchControls(
    val stopwatch: PresentationStopwatch = PresentationStopwatch(),
    val reset: () -> Unit = {},
)

val LocalStopwatchControls = staticCompositionLocalOf { StopwatchControls() }

internal fun formatElapsedTime(seconds: Long): String {
    val elapsed = seconds.coerceAtLeast(0)
    val minutes = (elapsed / 60 % 60).toString().padStart(2, '0')
    val remainder = (elapsed % 60).toString().padStart(2, '0')
    return if (elapsed >= 3600) "${elapsed / 3600}:$minutes:$remainder"
    else "$minutes:$remainder"
}

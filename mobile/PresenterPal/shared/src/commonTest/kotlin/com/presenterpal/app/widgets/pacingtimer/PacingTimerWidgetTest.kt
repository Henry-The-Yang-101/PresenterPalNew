package com.presenterpal.app.widgets.pacingtimer

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

class PacingTimerWidgetTest {
    @Test
    fun stopwatchStaysStoppedUntilSlideshowStarts() {
        val clock = TestTimeSource()
        val stopped = PresentationStopwatch()
        assertFalse(stopped.isRunning)
        assertFalse(stopped.hasStarted)
        assertEquals(Duration.ZERO, stopped.elapsed())

        val running = stopped.followSlideshow(true, clock::markNow)
        assertTrue(running.isRunning)
        assertTrue(running.hasStarted)
        clock += 10.seconds
        assertEquals(10.seconds, running.elapsed())
    }

    @Test
    fun elapsedTimePausesAndAccumulatesAcrossSlideshowRuns() {
        val clock = TestTimeSource()
        var stopwatch = PresentationStopwatch().followSlideshow(true, clock::markNow)
        clock += 5.seconds
        clock += 5.seconds
        stopwatch = stopwatch.followSlideshow(false)
        assertFalse(stopwatch.isRunning)
        assertTrue(stopwatch.hasStarted)
        clock += 30.seconds
        assertEquals(10.seconds, stopwatch.elapsed())

        stopwatch = stopwatch.followSlideshow(true, clock::markNow)
        clock += 15.seconds
        assertEquals(25.seconds, stopwatch.elapsed())
        stopwatch = stopwatch.followSlideshow(false)
        clock += 20.seconds
        assertEquals(25.seconds, stopwatch.elapsed())
        stopwatch = stopwatch.followSlideshow(true, clock::markNow)
        clock += 5.seconds
        assertEquals(30.seconds, stopwatch.elapsed())
    }

    @Test
    fun repeatedSlideshowStateDoesNotRestartOrDoubleCount() {
        val clock = TestTimeSource()
        val running = PresentationStopwatch().followSlideshow(true, clock::markNow)
        clock += 10.seconds
        val unchangedRunning = running.followSlideshow(true, clock::markNow)
        assertSame(running, unchangedRunning)
        assertEquals(10.seconds, unchangedRunning.elapsed())

        val paused = running.followSlideshow(false)
        val unchangedPaused = paused.followSlideshow(false)
        assertSame(paused, unchangedPaused)
        assertEquals(10.seconds, unchangedPaused.elapsed())
    }

    @Test
    fun resetWhileRunningClearsElapsedTimeAndContinuesCounting() {
        val clock = TestTimeSource()
        var stopwatch = PresentationStopwatch().followSlideshow(true, clock::markNow)
        clock += 30.seconds
        stopwatch = stopwatch.reset(clock::markNow)
        assertEquals(Duration.ZERO, stopwatch.elapsed())
        assertTrue(stopwatch.isRunning)
        clock += 5.seconds
        assertEquals(5.seconds, stopwatch.elapsed())
    }

    @Test
    fun resetWhilePausedClearsElapsedTimeAndStaysPaused() {
        val clock = TestTimeSource()
        var stopwatch = PresentationStopwatch().followSlideshow(true, clock::markNow)
        clock += 30.seconds
        stopwatch = stopwatch.followSlideshow(false).reset(clock::markNow)
        assertEquals(Duration.ZERO, stopwatch.elapsed())
        assertFalse(stopwatch.isRunning)
    }

    @Test
    fun resetBeforeStartingKeepsStopwatchStopped() {
        val stopwatch = PresentationStopwatch().reset()
        assertEquals(Duration.ZERO, stopwatch.elapsed())
        assertFalse(stopwatch.isRunning)
        assertFalse(stopwatch.hasStarted)
    }

    @Test
    fun elapsedTimeFormattingHandlesSecondsAndMinutes() {
        for ((seconds, formatted) in listOf(
            0L to "00:00", 1L to "00:01", 9L to "00:09", 59L to "00:59",
            60L to "01:00", 65L to "01:05", 600L to "10:00", 3599L to "59:59",
        )) assertEquals(formatted, formatElapsedTime(seconds))
    }

    @Test
    fun elapsedTimeFormattingHandlesHoursAndNegativeValues() {
        for ((seconds, formatted) in listOf(
            3600L to "1:00:00", 3661L to "1:01:01", 45296L to "12:34:56",
            360000L to "100:00:00", -1L to "00:00", -100L to "00:00",
        )) assertEquals(formatted, formatElapsedTime(seconds))
    }
}

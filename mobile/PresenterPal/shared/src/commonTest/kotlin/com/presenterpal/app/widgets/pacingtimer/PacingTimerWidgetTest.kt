
package com.presenterpal.app.widgets.pacingtimer

import com.presenterpal.app.widgets.core.WidgetSize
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
    fun widgetIdIsCorrect() {
        assertEquals("pacing-timer", PacingTimerWidget.id)
    }

    @Test
    fun widgetDisplayNameIsCorrect() {
        assertEquals("Stopwatch", PacingTimerWidget.displayName)
    }

    @Test
    fun widgetSupportsAllSizes() {
        assertEquals(
            WidgetSize.entries.toSet(),
            PacingTimerWidget.supportedSizes
        )
    }

    @Test
    fun defaultStopwatchIsNotRunning() {
        val stopwatch = PresentationStopwatch()

        assertFalse(stopwatch.isRunning)
    }

    @Test
    fun defaultStopwatchHasNotStarted() {
        val stopwatch = PresentationStopwatch()

        assertFalse(stopwatch.hasStarted)
    }

    @Test
    fun defaultElapsedTimeIsZero() {
        val stopwatch = PresentationStopwatch()

        assertEquals(Duration.ZERO, stopwatch.elapsed())
    }

    @Test
    fun startingSlideshowStartsStopwatch() {
        val clock = TestTimeSource()
        val stopwatch = PresentationStopwatch()
            .followSlideshow(true, clock::markNow)

        assertTrue(stopwatch.isRunning)
        assertTrue(stopwatch.hasStarted)
    }

    @Test
    fun elapsedTimeIncreasesWhileRunning() {
        val clock = TestTimeSource()
        val stopwatch = PresentationStopwatch()
            .followSlideshow(true, clock::markNow)

        clock += 10.seconds

        assertEquals(10.seconds, stopwatch.elapsed())
    }

    @Test
    fun elapsedTimeAccumulatesAcrossMultipleIntervals() {
        val clock = TestTimeSource()
        val stopwatch = PresentationStopwatch()
            .followSlideshow(true, clock::markNow)

        clock += 5.seconds
        clock += 7.seconds
        clock += 8.seconds

        assertEquals(20.seconds, stopwatch.elapsed())
    }

    @Test
    fun stoppingSlideshowPausesStopwatch() {
        val clock = TestTimeSource()
        var stopwatch = PresentationStopwatch()
            .followSlideshow(true, clock::markNow)

        clock += 10.seconds
        stopwatch = stopwatch.followSlideshow(false)

        assertFalse(stopwatch.isRunning)
        assertTrue(stopwatch.hasStarted)
    }

    @Test
    fun elapsedTimeDoesNotIncreaseWhilePaused() {
        val clock = TestTimeSource()
        var stopwatch = PresentationStopwatch()
            .followSlideshow(true, clock::markNow)

        clock += 10.seconds
        stopwatch = stopwatch.followSlideshow(false)

        clock += 20.seconds

        assertEquals(10.seconds, stopwatch.elapsed())
    }

    @Test
    fun resumingPreservesPreviousElapsedTime() {
        val clock = TestTimeSource()
        var stopwatch = PresentationStopwatch()
            .followSlideshow(true, clock::markNow)

        clock += 10.seconds
        stopwatch = stopwatch.followSlideshow(false)

        clock += 20.seconds
        stopwatch = stopwatch.followSlideshow(true, clock::markNow)

        clock += 5.seconds

        assertEquals(15.seconds, stopwatch.elapsed())
    }

    @Test
    fun multiplePauseResumeCyclesAccumulateCorrectly() {
        val clock = TestTimeSource()
        var stopwatch = PresentationStopwatch()

        stopwatch = stopwatch.followSlideshow(true, clock::markNow)
        clock += 10.seconds

        stopwatch = stopwatch.followSlideshow(false)
        clock += 30.seconds

        stopwatch = stopwatch.followSlideshow(true, clock::markNow)
        clock += 15.seconds

        stopwatch = stopwatch.followSlideshow(false)
        clock += 20.seconds

        stopwatch = stopwatch.followSlideshow(true, clock::markNow)
        clock += 5.seconds

        assertEquals(30.seconds, stopwatch.elapsed())
    }

    @Test
    fun resetWhileRunningClearsElapsedTime() {
        val clock = TestTimeSource()
        var stopwatch = PresentationStopwatch()
            .followSlideshow(true, clock::markNow)

        clock += 30.seconds
        stopwatch = stopwatch.reset(clock::markNow)

        assertEquals(Duration.ZERO, stopwatch.elapsed())
        assertTrue(stopwatch.isRunning)
    }

    @Test
    fun resetWhileRunningContinuesCounting() {
        val clock = TestTimeSource()
        var stopwatch = PresentationStopwatch()
            .followSlideshow(true, clock::markNow)

        clock += 30.seconds
        stopwatch = stopwatch.reset(clock::markNow)

        clock += 5.seconds

        assertEquals(5.seconds, stopwatch.elapsed())
    }

    @Test
    fun resetWhilePausedClearsElapsedTimeAndStaysPaused() {
        val clock = TestTimeSource()
        var stopwatch = PresentationStopwatch()
            .followSlideshow(true, clock::markNow)

        clock += 30.seconds
        stopwatch = stopwatch.followSlideshow(false)
        stopwatch = stopwatch.reset(clock::markNow)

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
    fun startingAnAlreadyRunningStopwatchDoesNotRestartIt() {
        val clock = TestTimeSource()
        val stopwatch = PresentationStopwatch()
            .followSlideshow(true, clock::markNow)

        clock += 10.seconds

        val unchanged = stopwatch.followSlideshow(true, clock::markNow)

        assertSame(stopwatch, unchanged)
        assertEquals(10.seconds, unchanged.elapsed())
    }

    @Test
    fun stoppingAnAlreadyPausedStopwatchDoesNotChangeIt() {
        val clock = TestTimeSource()
        val running = PresentationStopwatch()
            .followSlideshow(true, clock::markNow)

        clock += 10.seconds

        val paused = running.followSlideshow(false)
        val unchanged = paused.followSlideshow(false)

        assertSame(paused, unchanged)
        assertEquals(10.seconds, unchanged.elapsed())
    }

    @Test
    fun elapsedTimeFormattingHandlesSeconds() {
        assertEquals("00:00", formatElapsedTime(0))
        assertEquals("00:01", formatElapsedTime(1))
        assertEquals("00:09", formatElapsedTime(9))
        assertEquals("00:59", formatElapsedTime(59))
    }

    @Test
    fun elapsedTimeFormattingHandlesMinutes() {
        assertEquals("01:00", formatElapsedTime(60))
        assertEquals("01:05", formatElapsedTime(65))
        assertEquals("10:00", formatElapsedTime(600))
        assertEquals("59:59", formatElapsedTime(3599))
    }

    @Test
    fun elapsedTimeFormattingHandlesHoursAndNegativeValues() {
        assertEquals("1:00:00", formatElapsedTime(3600))
        assertEquals("1:01:01", formatElapsedTime(3661))
        assertEquals("12:34:56", formatElapsedTime(45296))
        assertEquals("100:00:00", formatElapsedTime(360000))
        assertEquals("00:00", formatElapsedTime(-1))
        assertEquals("00:00", formatElapsedTime(-100))
    }
}

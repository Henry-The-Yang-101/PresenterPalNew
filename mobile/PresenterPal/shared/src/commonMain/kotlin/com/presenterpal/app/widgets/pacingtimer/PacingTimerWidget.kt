
package com.presenterpal.app.widgets.pacingtimer

import androidx.compose.foundation.layout.offset
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.presenterpal.app.widgets.core.PresenterWidget
import com.presenterpal.app.widgets.core.WidgetSize
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private const val DEFAULT_DURATION_SECONDS = 15 * 60L
private const val HOLD_DURATION_MS = 700

private val Green = Color(0xFF30C56A)
private val Yellow = Color(0xFFFFC83D)
private val Red = Color(0xFFFF4545)
private val HoldGray = Color(0xFF666C76)
private val TrackColor = Color(0xFF303741)
private val SecondaryText = Color(0xFF9CA3AF)
private val ControlBackground = Color(0xFF242A34)
private val DialogBackground = Color(0xFF1C1C1E)
private val SelectionBackground = Color(0xFF303034)

private val HoldAccelerationEasing = Easing { fraction ->
    val accelerationFraction = 3f / 7f

    if (fraction <= accelerationFraction) {
        fraction * fraction /
                (accelerationFraction * (2f - accelerationFraction))
    } else {
        (2f * fraction - accelerationFraction) /
                (2f - accelerationFraction)
    }
}

object PacingTimerWidget : PresenterWidget {
    override val id = "pacing-timer"
    override val displayName = "Pacing Timer"

    @Composable
    override fun Content(size: WidgetSize, modifier: Modifier) {
        PacingTimerContent(size, modifier)
    }
}

private enum class TimerStatus {
    NOT_STARTED,
    RUNNING,
    PAUSED,
    FINISHED
}

@Composable
private fun PacingTimerContent(
    size: WidgetSize,
    modifier: Modifier
) {
    var totalSeconds by remember {
        mutableLongStateOf(DEFAULT_DURATION_SECONDS)
    }

    var remainingSeconds by remember {
        mutableLongStateOf(DEFAULT_DURATION_SECONDS)
    }

    var status by remember {
        mutableStateOf(TimerStatus.NOT_STARTED)
    }

    var showSettings by remember {
        mutableStateOf(false)
    }

    var holdActive by remember {
        mutableStateOf(false)
    }

    val holdProgress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val currentStatus by rememberUpdatedState(status)

    LaunchedEffect(status, totalSeconds) {
        if (status == TimerStatus.RUNNING) {
            while (remainingSeconds > 0L) {
                delay(1000L)
                remainingSeconds = (remainingSeconds - 1L).coerceAtLeast(0L)
            }

            if (remainingSeconds == 0L) {
                status = TimerStatus.FINISHED
            }
        }
    }

    LaunchedEffect(status) {
        if (status != TimerStatus.RUNNING) {
            holdActive = false
            holdProgress.stop()
            holdProgress.snapTo(0f)
        }
    }

    val progress = (
            remainingSeconds.toFloat() / totalSeconds.toFloat()
            ).coerceIn(0f, 1f)

    val ringColor = getTimerColor(remainingSeconds, totalSeconds)

    val onMainClick: () -> Unit = {
        holdActive = false

        scope.launch {
            holdProgress.stop()
            holdProgress.snapTo(0f)
        }

        when (status) {
            TimerStatus.NOT_STARTED,
            TimerStatus.PAUSED -> {
                status = TimerStatus.RUNNING
            }

            TimerStatus.FINISHED -> {
                remainingSeconds = totalSeconds
                status = TimerStatus.RUNNING
            }

            TimerStatus.RUNNING -> Unit
        }
    }

    val onReset: () -> Unit = {
        holdActive = false
        status = TimerStatus.NOT_STARTED
        remainingSeconds = totalSeconds

        scope.launch {
            holdProgress.stop()
            holdProgress.snapTo(0f)
        }
    }

    val visibleHoldProgress =
        if (status == TimerStatus.RUNNING && holdActive) {
            holdProgress.value
        } else {
            0f
        }

    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(
                        onPress = {
                            if (currentStatus == TimerStatus.RUNNING) {
                                coroutineScope {
                                    holdProgress.stop()
                                    holdProgress.snapTo(0f)
                                    holdActive = true

                                    val animation = launch {
                                        holdProgress.animateTo(
                                            targetValue = 1f,
                                            animationSpec = tween(
                                                durationMillis = HOLD_DURATION_MS,
                                                easing = HoldAccelerationEasing
                                            )
                                        )

                                        holdActive = false
                                        status = TimerStatus.PAUSED
                                    }

                                    try {
                                        tryAwaitRelease()
                                    } finally {
                                        animation.cancel()
                                        holdActive = false
                                        holdProgress.snapTo(0f)
                                    }
                                }
                            } else {
                                tryAwaitRelease()
                            }
                        }
                    )
                }
        ) {
            when (size) {
                WidgetSize.FULL -> FullTimerLayout(
                    remainingSeconds = remainingSeconds,
                    totalSeconds = totalSeconds,
                    progress = progress,
                    ringColor = ringColor,
                    status = status,
                    holdProgress = visibleHoldProgress,
                    onMainClick = onMainClick
                )

                WidgetSize.HALF -> HalfTimerLayout(
                    remainingSeconds = remainingSeconds,
                    totalSeconds = totalSeconds,
                    progress = progress,
                    ringColor = ringColor,
                    status = status,
                    holdProgress = visibleHoldProgress,
                    onMainClick = onMainClick
                )

                WidgetSize.QUARTER -> QuarterTimerLayout(
                    remainingSeconds = remainingSeconds,
                    progress = progress,
                    ringColor = ringColor,
                    status = status,
                    holdProgress = visibleHoldProgress,
                    onMainClick = onMainClick
                )
            }

            if (size != WidgetSize.QUARTER && status == TimerStatus.RUNNING) {
                Text(
                    text = "Hold to Pause",
                    color = HoldGray,
                    fontSize = 12.sp,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 10.dp)
                )
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(if (size == WidgetSize.QUARTER) 5.dp else 10.dp)
                .size(if (size == WidgetSize.QUARTER) 28.dp else 36.dp)
                .clip(CircleShape)
                .background(ControlBackground)
                .clickable(onClick = onReset),
            contentAlignment = Alignment.Center
        ) {
            RefreshIcon(
                modifier = Modifier.size(
                    if (size == WidgetSize.QUARTER) 18.dp else 23.dp
                )
            )
        }

        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(if (size == WidgetSize.QUARTER) 5.dp else 10.dp)
                .size(if (size == WidgetSize.QUARTER) 28.dp else 36.dp)
                .clip(CircleShape)
                .background(ControlBackground)
                .clickable { showSettings = true },
            contentAlignment = Alignment.Center
        ) {
            StopwatchIcon(
                modifier = Modifier.size(
                    if (size == WidgetSize.QUARTER) 17.dp else 21.dp
                )
            )
        }
    }

    if (showSettings) {
        TimerSettingsDialog(
            initialSeconds = totalSeconds,
            onDismiss = { showSettings = false },
            onConfirm = { duration ->
                totalSeconds = duration
                remainingSeconds = duration
                status = TimerStatus.NOT_STARTED
                holdActive = false
                showSettings = false

                scope.launch {
                    holdProgress.stop()
                    holdProgress.snapTo(0f)
                }
            }
        )
    }
}

@Composable
private fun FullTimerLayout(
    remainingSeconds: Long,
    totalSeconds: Long,
    progress: Float,
    ringColor: Color,
    status: TimerStatus,
    holdProgress: Float,
    onMainClick: () -> Unit
) {
    BoxWithConstraints(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        val diameter = min(
            (maxWidth - 48.dp).value,
            (maxHeight - 60.dp).value
        ).coerceAtLeast(0f).dp

        TimerRing(
            remainingSeconds = remainingSeconds,
            totalSeconds = totalSeconds,
            progress = progress,
            ringColor = ringColor,
            status = status,
            holdProgress = holdProgress,
            diameter = diameter,
            timeFontSize = 44,
            onMainClick = onMainClick
        )
    }
}

@Composable
private fun HalfTimerLayout(
    remainingSeconds: Long,
    totalSeconds: Long,
    progress: Float,
    ringColor: Color,
    status: TimerStatus,
    holdProgress: Float,
    onMainClick: () -> Unit
) {
    BoxWithConstraints(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        val diameter = min(
            (maxWidth - 100.dp).value,
            (maxHeight - 70.dp).value
        ).coerceAtLeast(0f).dp

        TimerRing(
            remainingSeconds = remainingSeconds,
            totalSeconds = totalSeconds,
            progress = progress,
            ringColor = ringColor,
            status = status,
            holdProgress = holdProgress,
            diameter = diameter,
            timeFontSize = 30,
            onMainClick = onMainClick
        )
    }
}

@Composable
private fun QuarterTimerLayout(
    remainingSeconds: Long,
    progress: Float,
    ringColor: Color,
    status: TimerStatus,
    holdProgress: Float,
    onMainClick: () -> Unit
) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 10.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        val ringDiameter = min(
            (maxHeight - 24.dp).value,
            maxWidth.value * 0.34f
        ).coerceAtLeast(0f).dp

        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(22.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TimerRingCanvas(
                progress = progress,
                ringColor = ringColor,
                status = status,
                holdProgress = holdProgress,
                modifier = Modifier.size(ringDiameter)
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = formatTime(remainingSeconds),
                    color = Color.White,
                    fontSize = 29.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(36.dp),
                    contentAlignment = Alignment.Center
                ) {
                    when (status) {
                        TimerStatus.RUNNING -> {
                            Text(
                                text = "Hold to Pause",
                                color = HoldGray,
                                fontSize = 11.sp
                            )
                        }

                        TimerStatus.NOT_STARTED,
                        TimerStatus.PAUSED,
                        TimerStatus.FINISHED -> {
                            TimerActionButton(
                                label = when (status) {
                                    TimerStatus.NOT_STARTED -> "▶ Start"
                                    TimerStatus.PAUSED -> "▶ Resume"
                                    TimerStatus.FINISHED -> "▶ Restart"
                                    TimerStatus.RUNNING -> ""
                                },
                                onClick = onMainClick
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TimerRing(
    remainingSeconds: Long,
    totalSeconds: Long,
    progress: Float,
    ringColor: Color,
    status: TimerStatus,
    holdProgress: Float,
    diameter: Dp,
    timeFontSize: Int,
    onMainClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(diameter)
            .clip(CircleShape)
            .then(
                if (status == TimerStatus.RUNNING) {
                    Modifier
                } else {
                    Modifier.clickable(onClick = onMainClick)
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        TimerRingCanvas(
            progress = progress,
            ringColor = ringColor,
            status = status,
            holdProgress = holdProgress,
            modifier = Modifier.fillMaxSize()
        )

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (status == TimerStatus.NOT_STARTED) {
                Text(
                    text = "▶",
                    color = Color.White,
                    fontSize = (timeFontSize + 8).sp
                )

                Text(
                    text = formatTime(totalSeconds),
                    color = SecondaryText,
                    fontSize = (timeFontSize * 0.5f).sp
                )
            } else {
                Text(
                    text = formatTime(remainingSeconds),
                    color = Color.White,
                    fontSize = timeFontSize.sp,
                    fontWeight = FontWeight.Bold
                )

                Box(
                    modifier = Modifier.height(34.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (status == TimerStatus.PAUSED || status == TimerStatus.FINISHED) {
                        Text(
                            text = if (status == TimerStatus.PAUSED) {
                                "▶ Resume"
                            } else {
                                "▶ Restart"
                            },
                            color = Color.White,
                            fontSize = (timeFontSize * 0.55f).sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TimerRingCanvas(
    progress: Float,
    ringColor: Color,
    status: TimerStatus,
    holdProgress: Float,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.padding(6.dp)) {
        val strokeWidth = size.minDimension * 0.065f
        val inset = strokeWidth / 2f

        val arcSize = Size(
            width = (size.width - strokeWidth).coerceAtLeast(0f),
            height = (size.height - strokeWidth).coerceAtLeast(0f)
        )

        drawArc(
            color = TrackColor,
            startAngle = -90f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = arcSize,
            style = Stroke(strokeWidth, cap = StrokeCap.Round)
        )

        if (status != TimerStatus.NOT_STARTED && progress > 0f) {
            drawArc(
                color = if (status == TimerStatus.PAUSED) {
                    HoldGray
                } else {
                    ringColor
                },
                startAngle = -90f + 360f * (1f - progress),
                sweepAngle = 360f * progress,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(strokeWidth, cap = StrokeCap.Round)
            )
        }

        if (status == TimerStatus.RUNNING && holdProgress > 0f) {
            drawArc(
                color = HoldGray,
                startAngle = -90f,
                sweepAngle = 360f * holdProgress,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(
                    width = strokeWidth,
                    cap = StrokeCap.Round
                )
            )
        }
    }
}

@Composable
private fun TimerActionButton(
    label: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(ControlBackground)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            modifier = Modifier.offset(y = (-2).dp)
        )
    }
}

@Composable
private fun RefreshIcon(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = 2.dp.toPx()
        val center = Offset(size.width / 2f, size.height / 2f)
        val radius = size.minDimension * 0.32f

        val startAngle = -65f
        val sweepAngle = 300f
        val endAngle = startAngle + sweepAngle

        drawArc(
            color = Color.White,
            startAngle = startAngle,
            sweepAngle = sweepAngle,
            useCenter = false,
            topLeft = Offset(
                center.x - radius,
                center.y - radius
            ),
            size = Size(radius * 2f, radius * 2f),
            style = Stroke(
                width = strokeWidth,
                cap = StrokeCap.Round
            )
        )

        val radians = endAngle * PI / 180.0

        val tip = Offset(
            center.x + cos(radians).toFloat() * radius,
            center.y + sin(radians).toFloat() * radius
        )

        val tangent = Offset(
            -sin(radians).toFloat(),
            cos(radians).toFloat()
        )

        val inward = Offset(
            -cos(radians).toFloat(),
            -sin(radians).toFloat()
        )

        val arrowLength = size.minDimension * 0.23f
        val arrowWidth = size.minDimension * 0.17f

        val arrow = Path().apply {
            moveTo(
                tip.x - tangent.x * arrowLength + inward.x * arrowWidth,
                tip.y - tangent.y * arrowLength + inward.y * arrowWidth
            )
            lineTo(tip.x, tip.y)
            lineTo(
                tip.x - tangent.x * arrowLength - inward.x * arrowWidth,
                tip.y - tangent.y * arrowLength - inward.y * arrowWidth
            )
        }

        drawPath(
            path = arrow,
            color = Color.White,
            style = Stroke(
                width = strokeWidth,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )
    }
}

@Composable
private fun StopwatchIcon(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val center = Offset(size.width * 0.5f, size.height * 0.57f)
        val radius = size.minDimension * 0.33f
        val strokeWidth = 1.8.dp.toPx()

        drawCircle(
            color = Color.White,
            radius = radius,
            center = center,
            style = Stroke(width = strokeWidth)
        )

        drawLine(
            color = Color.White,
            start = Offset(center.x, center.y - radius - size.height * 0.13f),
            end = Offset(center.x, center.y - radius + strokeWidth),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )

        drawLine(
            color = Color.White,
            start = Offset(
                center.x - size.width * 0.12f,
                center.y - radius - size.height * 0.13f
            ),
            end = Offset(
                center.x + size.width * 0.12f,
                center.y - radius - size.height * 0.13f
            ),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )

        drawLine(
            color = Color.White,
            start = center,
            end = Offset(center.x, center.y - radius * 0.57f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )

        drawLine(
            color = Color.White,
            start = center,
            end = Offset(
                center.x + radius * 0.43f,
                center.y + radius * 0.19f
            ),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun TimerSettingsDialog(
    initialSeconds: Long,
    onDismiss: () -> Unit,
    onConfirm: (Long) -> Unit
) {
    var minutes by remember(initialSeconds) {
        mutableStateOf((initialSeconds / 60).toInt().coerceIn(0, 99))
    }

    var seconds by remember(initialSeconds) {
        mutableStateOf((initialSeconds % 60).toInt())
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DialogBackground,
        shape = RoundedCornerShape(24.dp),
        title = {
            Text(
                text = "Set Timer",
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .background(
                            SelectionBackground,
                            RoundedCornerShape(12.dp)
                        )
                )

                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TimerWheel(
                        label = "min",
                        range = 0..99,
                        initialValue = minutes,
                        onValueChange = { minutes = it },
                        modifier = Modifier.weight(1f)
                    )

                    TimerWheel(
                        label = "sec",
                        range = 0..59,
                        initialValue = seconds,
                        onValueChange = { seconds = it },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = minutes > 0 || seconds > 0,
                onClick = {
                    val duration = minutes * 60L + seconds
                    if (duration > 0L) {
                        onConfirm(duration)
                    }
                }
            ) {
                Text(
                    text = "Done",
                    color = if (minutes > 0 || seconds > 0) {
                        Color.White
                    } else {
                        SecondaryText
                    },
                    fontWeight = FontWeight.SemiBold
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = SecondaryText)
            }
        }
    )
}

@Composable
private fun TimerWheel(
    label: String,
    range: IntRange,
    initialValue: Int,
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val values = remember(range) { range.toList() }
    val itemHeight = 44.dp
    val wheelHeight = itemHeight * 5

    val initialIndex = (initialValue - range.first)
        .coerceIn(0, values.lastIndex)

    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = initialIndex
    )

    val snapBehavior = rememberSnapFlingBehavior(
        lazyListState = listState
    )

    val selectedIndex by remember {
        derivedStateOf {
            (
                    listState.firstVisibleItemIndex +
                            if (listState.firstVisibleItemScrollOffset >= 22) {
                                1
                            } else {
                                0
                            }
                    ).coerceIn(0, values.lastIndex)
        }
    }

    LaunchedEffect(listState) {
        snapshotFlow { selectedIndex }
            .distinctUntilChanged()
            .collect { index ->
                onValueChange(values[index])
            }
    }

    Box(
        modifier = modifier.height(wheelHeight),
        contentAlignment = Alignment.Center
    ) {
        LazyColumn(
            state = listState,
            flingBehavior = snapBehavior,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(vertical = itemHeight * 2),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            itemsIndexed(values) { index, value ->
                val distance = kotlin.math.abs(index - selectedIndex)

                val textColor = when (distance) {
                    0 -> Color.White
                    1 -> Color(0xFF85858B)
                    else -> Color(0xFF48484E)
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(itemHeight),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = value.toString().padStart(2, '0'),
                        color = textColor,
                        fontSize = 30.sp
                    )
                }
            }
        }

        Text(
            text = label,
            color = Color(0xFFAAAAAF),
            fontSize = 11.sp,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 5.dp)
        )
    }
}

private fun getTimerColor(
    remainingSeconds: Long,
    totalSeconds: Long
): Color {
    if (remainingSeconds <= 60L) return Red
    if (remainingSeconds <= 180L) return Yellow

    val percentage = (
            remainingSeconds.toFloat() / totalSeconds.toFloat()
            ).coerceIn(0f, 1f)

    val transition = 1f - percentage

    return Color(
        red = Green.red + (Red.red - Green.red) * transition,
        green = Green.green + (Red.green - Green.green) * transition,
        blue = Green.blue + (Red.blue - Green.blue) * transition,
        alpha = 1f
    )
}

private fun formatTime(seconds: Long): String {
    val minutes = seconds / 60
    val remaining = seconds % 60

    return minutes.toString().padStart(2, '0') +
            ":" +
            remaining.toString().padStart(2, '0')
}

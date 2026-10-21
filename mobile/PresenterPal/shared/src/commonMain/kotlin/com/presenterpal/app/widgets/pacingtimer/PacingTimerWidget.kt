package com.presenterpal.app.widgets.pacingtimer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.presenterpal.app.widgets.core.PresenterWidget
import com.presenterpal.app.widgets.core.WidgetSize

object PacingTimerWidget : PresenterWidget {
    override val id = "pacing-timer"
    override val displayName = "Pacing Timer"

    @Composable
    override fun Content(
        size: WidgetSize,
        modifier: Modifier
    ) {
        when (size) {
            WidgetSize.FULL -> PacingTimerFullContent(modifier)
            WidgetSize.HALF -> PacingTimerHalfContent(modifier)
            WidgetSize.QUARTER -> PacingTimerQuarterContent(modifier)
        }
    }
}

@Composable
private fun PacingTimerFullContent(
    modifier: Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        TimerDisplay(fontSize = 64)

        Text(
            text = "Target: 10:00",
            fontSize = 20.sp,
            color = Color.Gray
        )

        Text(
            text = "Next Cue: Introduction",
            fontSize = 18.sp,
            modifier = Modifier.padding(top = 20.dp)
        )
    }
}

@Composable
private fun PacingTimerHalfContent(
    modifier: Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        TimerDisplay(fontSize = 44)

        Text(
            text = "Target: 10:00",
            fontSize = 16.sp,
            color = Color.Gray
        )

        Text(
            text = "Next Cue: Introduction",
            fontSize = 14.sp,
            modifier = Modifier.padding(top = 10.dp)
        )
    }
}

@Composable
private fun PacingTimerQuarterContent(
    modifier: Modifier
) {
    Row(
        modifier = modifier
            .fillMaxSize()
            .padding(8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        TimerDisplay(fontSize = 32)
    }
}

@Composable
private fun TimerDisplay(
    fontSize: Int
) {
    Text(
        text = "00:00",
        fontSize = fontSize.sp,
        fontWeight = FontWeight.Bold,
        color = Color.Black
    )
}
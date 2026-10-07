package com.presenterpal.app.widgets.nextslide

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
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

object NextSlideWidget : PresenterWidget {
    override val id = "next-slide"
    override val displayName = "Next Slide"

    @Composable
    override fun Content(size: WidgetSize, modifier: Modifier) {
        when (size) {
            WidgetSize.FULL -> NextSlideContent(
                modifier = modifier,
                labelSize = 20
            )

            WidgetSize.HALF -> NextSlideContent(
                modifier = modifier,
                labelSize = 16
            )

            WidgetSize.QUARTER -> NextSlideContent(
                modifier = modifier,
                labelSize = 13
            )
        }
    }
}

@Composable
private fun NextSlideContent(
    modifier: Modifier,
    labelSize: Int
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Next Slide",
            fontSize = labelSize.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp)
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(
                    color = Color.White,
                    shape = RoundedCornerShape(8.dp)
                )
                .border(
                    width = 1.dp,
                    color = Color.LightGray,
                    shape = RoundedCornerShape(8.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Slide Preview",
                color = Color.Gray
            )
        }
    }
}

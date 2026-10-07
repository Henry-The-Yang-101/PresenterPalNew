package com.presenterpal.app.widgets.nextslide

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
    override fun Content(
        size: WidgetSize,
        modifier: Modifier
    ) {
        when (size) {
            WidgetSize.FULL -> NextSlideContent(
                modifier = modifier,
                labelSize = 20,
                padding = 12
            )

            WidgetSize.HALF -> NextSlideContent(
                modifier = modifier,
                labelSize = 16,
                padding = 8
            )

            WidgetSize.QUARTER -> NextSlideContent(
                modifier = modifier,
                labelSize = 13,
                padding = 4
            )
        }
    }
}

@Composable
private fun NextSlideContent(
    modifier: Modifier,
    labelSize: Int,
    padding: Int
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(padding.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Next Slide",
            fontSize = labelSize.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp)
        )

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            val availableWidth = maxWidth
            val availableHeight = maxHeight

            val previewWidth =
                if (availableWidth / availableHeight > 16f / 9f) {
                    availableHeight * (16f / 9f)
                } else {
                    availableWidth
                }

            val previewHeight =
                if (availableWidth / availableHeight > 16f / 9f) {
                    availableHeight
                } else {
                    availableWidth * (9f / 16f)
                }

            Box(
                modifier = Modifier
                    .width(previewWidth)
                    .height(previewHeight)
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
                    color = Color.Gray,
                    fontSize = labelSize.sp
                )
            }
        }
    }
}
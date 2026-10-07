package com.presenterpal.app.widgets.nextslide

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.presenterpal.app.widgets.core.PresenterWidget
import com.presenterpal.app.widgets.core.WidgetSize

// Set to true to rotate the FULL slide view 90° into a landscape-style layout.
private const val ROTATE_FULL_SCREEN = true

object NextSlideWidget : PresenterWidget {
    override val id = "next-slide"
    override val displayName = "Next Slide"

    @Composable
    override fun Content(
        size: WidgetSize,
        modifier: Modifier
    ) {
        when (size) {
            WidgetSize.FULL -> {
                if (ROTATE_FULL_SCREEN) {
                    RotatedFullScreenSlide(
                        modifier = modifier
                    )
                } else {
                    NextSlideContent(
                        modifier = modifier,
                        labelSize = 20,
                        padding = 12
                    )
                }
            }

            WidgetSize.HALF -> {
                NextSlideHalfContent(
                    modifier = modifier
                )
            }

            WidgetSize.QUARTER -> {
                NextSlideContent(
                    modifier = modifier,
                    labelSize = 13,
                    padding = 4
                )
            }
        }
    }
}

@Composable
private fun NextSlideContent(
    modifier: Modifier,
    labelSize: Int,
    padding: Int
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .padding(padding.dp),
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

        SlideCard(
            modifier = Modifier
                .width(previewWidth)
                .height(previewHeight),
            label = "Slide Preview",
            fontSize = labelSize
        )
    }
}

@Composable
private fun RotatedFullScreenSlide(
    modifier: Modifier
) {
    BoxWithConstraints(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        /*
         * Current container is portrait:
         *
         * portraitWidth  = visible width
         * portraitHeight = visible height
         *
         * Before rotating, create a landscape rectangle whose width and
         * height are swapped.
         */
        val portraitWidth = maxWidth
        val portraitHeight = maxHeight

        val landscapeWidth = portraitHeight
        val landscapeHeight = portraitWidth

        /*
         * Find the largest 16:9 rectangle that fits inside the
         * landscape-sized space.
         */
        val slideWidth =
            if (landscapeWidth / landscapeHeight > 16f / 9f) {
                landscapeHeight * (16f / 9f)
            } else {
                landscapeWidth
            }

        val slideHeight =
            if (landscapeWidth / landscapeHeight > 16f / 9f) {
                landscapeHeight
            } else {
                landscapeWidth * (9f / 16f)
            }

        /*
         * requiredWidth / requiredHeight are important here.
         *
         * The slide is wider than the portrait parent BEFORE rotation,
         * so normal width()/height() would constrain it back to the
         * portrait parent's width.
         */
        SlideCard(
            modifier = Modifier
                .requiredWidth(slideWidth)
                .requiredHeight(slideHeight)
                .rotate(90f),
            label = "Slide Preview",
            fontSize = 20
        )
    }
}

@Composable
private fun NextSlideHalfContent(
    modifier: Modifier
) {
    val slides = listOf(
        "Slide 1",
        "Slide 2",
        "Slide 3",
        "Slide 4",
        "Slide 5"
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            val previewWidth = maxWidth
            val previewHeight = previewWidth * (9f / 16f)

            SlideCard(
                modifier = Modifier
                    .width(previewWidth)
                    .height(previewHeight),
                label = "Slide Preview",
                fontSize = 14
            )
        }

        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .height(78.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items(slides) { slide ->
                GalleryThumbnail(
                    label = slide
                )
            }
        }
    }
}

@Composable
private fun SlideCard(
    modifier: Modifier,
    label: String,
    fontSize: Int
) {
    Box(
        modifier = modifier
            .background(
                color = Color.White,
                shape = RoundedCornerShape(10.dp)
            )
            .border(
                width = 1.dp,
                color = Color.LightGray,
                shape = RoundedCornerShape(10.dp)
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = Color.Gray,
            fontSize = fontSize.sp
        )
    }
}

@Composable
private fun GalleryThumbnail(
    label: String
) {
    Box(
        modifier = Modifier
            .width(112.dp)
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
            text = label,
            color = Color.Gray,
            fontSize = 11.sp
        )
    }
}
package com.presenterpal.app.previews

import androidx.compose.runtime.getValue
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import com.presenterpal.app.ui.PanelShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.decodeToImageBitmap

/** No global decoded-image cache: leaving the lazy viewport releases its pixel buffer. */
@OptIn(ExperimentalResourceApi::class)
@Composable
fun SlidePreviewCard(
    slide: SlidePreview?,
    modifier: Modifier = Modifier,
    description: String = "Slide preview",
    emptyLabel: String = "Waiting for preview",
    selected: Boolean = false,
) {
    val image = slide?.image
    val bitmap by key(image) {
        produceState<ImageBitmap?>(null) {
            value = image?.let { withContext(Dispatchers.Default) { it.bytes.decodeToImageBitmap() } }
        }
    }
    val shape = PanelShape
    Box(
        modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceVariant)
            .border(if (selected) 2.dp else 1.dp,
                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, shape),
        contentAlignment = Alignment.Center,
    ) {
        val decoded = bitmap
        if (decoded != null) {
            Image(decoded, contentDescription = description, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        } else {
            Text(if (image != null) "Loading preview…" else emptyLabel,
                color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(6.dp))
        }
        if (slide?.isSkipped == true) {
            Text("Skipped", color = Color.White, fontSize = 10.sp,
                modifier = Modifier.align(Alignment.TopEnd).padding(4.dp)
                    .background(Color(0xCC333333), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp, vertical = 2.dp))
        }
    }
}

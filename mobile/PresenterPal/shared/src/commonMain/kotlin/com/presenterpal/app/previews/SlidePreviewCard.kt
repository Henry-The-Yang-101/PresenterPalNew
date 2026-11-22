package com.presenterpal.app.previews

import androidx.compose.runtime.getValue
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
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
    pending: Boolean = false,
) {
    val image = slide?.image
    var failed by remember(image) { mutableStateOf(false) }
    val bitmap by key(image) {
        produceState<ImageBitmap?>(null) {
            value = image?.let { withContext(Dispatchers.Default) {
                runCatching { it.bytes.decodeToImageBitmap() }.onFailure { failed = true }.getOrNull()
            } }
        }
    }
    val shape = PanelShape
    val outline by animateColorAsState(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        tween(120), label = "Current slide outline")
    Box(
        modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceVariant)
            .border(if (selected) 2.dp else 1.dp,
                outline, shape).semantics { if (pending) stateDescription = "Waiting for desktop" },
        contentAlignment = Alignment.Center,
    ) {
        Crossfade(bitmap, animationSpec = tween(130), label = "Slide preview") { decoded ->
            if (decoded != null) {
                Image(decoded, contentDescription = description, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            } else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val unavailable = failed || image == null
                Text(if (unavailable) "?" else "Loading…",
                    color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = if (unavailable) 32.sp else 12.sp,
                    textAlign = TextAlign.Center, modifier = Modifier.padding(6.dp).semantics {
                        contentDescription = if (failed) "Preview unavailable" else emptyLabel
                    })
            }
        }
        if (pending) Box(Modifier.align(Alignment.TopStart).padding(4.dp)
            .background(MaterialTheme.colorScheme.surface, shape).padding(5.dp)) {
            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.secondary)
        }
        if (slide?.isSkipped == true) {
            Text("Skipped", color = Color.White, fontSize = 10.sp,
                modifier = Modifier.align(Alignment.TopEnd).padding(4.dp)
                    .background(Color(0xCC333333), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp, vertical = 2.dp))
        }
    }
}

package com.presenterpal.app.harness

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.presenterpal.app.ui.PanelGap
import com.presenterpal.app.ui.PresenterButton
import com.presenterpal.app.ui.PresenterInk
import com.presenterpal.app.ui.PresenterPanel
import com.presenterpal.app.ui.presenterBackdrop
import com.presenterpal.app.widgets.core.PresenterWidget
import com.presenterpal.app.widgets.core.WidgetSize
import com.presenterpal.app.widgets.core.allWidgets

/**
 * Dev screen for building widgets in isolation: one widget at a time, with buttons to cycle
 * through the registered widgets and through the slot sizes.
 */
@Composable
fun WidgetHarness(widgets: List<PresenterWidget> = allWidgets) {
    var widgetIndex by rememberSaveable { mutableIntStateOf(0) }
    var sizeIndex by rememberSaveable { mutableIntStateOf(WidgetSize.FULL.ordinal) }
    val size = WidgetSize.entries[sizeIndex]
    val widget = widgets[widgetIndex]
    val heightFraction by animateFloatAsState(
        targetValue = size.heightFraction,
        animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow),
    )

    Column(
        modifier = Modifier.fillMaxSize().presenterBackdrop().safeDrawingPadding().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(PanelGap),
    ) {
        // The slot: a panel sized like a real layout slot
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            PresenterPanel(Modifier.fillMaxWidth().fillMaxHeight(heightFraction)) {
                AnimatedContent(
                    targetState = widget,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    contentKey = { it.id },
                ) { shown ->
                    if (size in shown.supportedSizes) {
                        shown.Content(size, Modifier.fillMaxSize())
                    } else {
                        Text(
                            "${shown.displayName} doesn't support $size",
                            color = PresenterInk.copy(alpha = 0.6f),
                            fontSize = 18.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(PanelGap)) {
            PresenterButton(
                label = widget.displayName,
                onClick = { widgetIndex = (widgetIndex + 1) % widgets.size },
                modifier = Modifier.weight(1f),
            )
            PresenterButton(
                label = size.name.lowercase().replaceFirstChar { it.uppercase() },
                onClick = { sizeIndex = size.next().ordinal },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

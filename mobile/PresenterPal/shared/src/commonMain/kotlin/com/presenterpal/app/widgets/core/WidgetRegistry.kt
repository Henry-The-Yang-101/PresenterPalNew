package com.presenterpal.app.widgets.core

import com.presenterpal.app.widgets.currentslide.CurrentSlideWidget
import com.presenterpal.app.widgets.laser.LaserPointerWidget
import com.presenterpal.app.widgets.nextslide.NextSlideWidget
import com.presenterpal.app.widgets.slidegallery.SlideGalleryWidget
import com.presenterpal.app.widgets.speakernotes.SpeakerNotesWidget
import com.presenterpal.app.widgets.pacingtimer.PacingTimerWidget

/** Every widget the app offers. Add a new feature by appending it here. */
val allWidgets: List<PresenterWidget> = listOf(
    LaserPointerWidget,
    SpeakerNotesWidget,
    NextSlideWidget,
    CurrentSlideWidget,
    PacingTimerWidget,
    SlideGalleryWidget,
)

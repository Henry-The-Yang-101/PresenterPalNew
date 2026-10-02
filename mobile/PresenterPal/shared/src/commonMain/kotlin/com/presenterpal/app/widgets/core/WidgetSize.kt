package com.presenterpal.app.widgets.core

/** The slot sizes a widget can be placed in. [heightFraction] is the share of the screen height the slot takes. */
enum class WidgetSize(val heightFraction: Float) {
    FULL(1f),
    HALF(0.5f),
    QUARTER(0.25f);

    fun next(): WidgetSize = entries[(ordinal + 1) % entries.size]
}

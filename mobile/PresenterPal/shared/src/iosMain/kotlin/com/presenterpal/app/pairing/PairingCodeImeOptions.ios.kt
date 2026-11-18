package com.presenterpal.app.pairing

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.text.input.PlatformImeOptions
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCAction
import kotlinx.cinterop.readValue
import platform.CoreGraphics.CGRectZero
import platform.Foundation.NSSelectorFromString
import platform.UIKit.UIBarButtonItem
import platform.UIKit.UIBarButtonSystemItem.UIBarButtonSystemItemDone
import platform.UIKit.UIBarButtonSystemItem.UIBarButtonSystemItemFlexibleSpace
import platform.UIKit.UIToolbar

@OptIn(ExperimentalComposeUiApi::class, ExperimentalForeignApi::class)
@Composable
internal actual fun rememberPairingCodeImeOptions(onDismiss: () -> Unit): PlatformImeOptions? {
    val dismiss = rememberUpdatedState(onDismiss)
    return remember {
        PlatformImeOptions { inputAccessoryView(PairingCodeToolbar { dismiss.value() }) }
    }
}

@OptIn(ExperimentalForeignApi::class)
private class PairingCodeToolbar(private val onDismiss: () -> Unit) : UIToolbar(frame = CGRectZero.readValue()) {
    init {
        val spacer = UIBarButtonItem(barButtonSystemItem = UIBarButtonSystemItemFlexibleSpace, target = null, action = null)
        val done = UIBarButtonItem(
            barButtonSystemItem = UIBarButtonSystemItemDone,
            target = this,
            action = NSSelectorFromString("dismissKeyboard"),
        )
        setItems(listOf(spacer, done), animated = false)
        sizeToFit()
    }

    @OptIn(BetaInteropApi::class)
    @ObjCAction
    fun dismissKeyboard() = onDismiss()
}

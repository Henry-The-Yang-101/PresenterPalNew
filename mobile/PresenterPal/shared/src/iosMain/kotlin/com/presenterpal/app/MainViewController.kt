package com.presenterpal.app

import com.presenterpal.app.events.VolumeButtonSource

import androidx.compose.ui.window.ComposeUIViewController
import com.presenterpal.app.pairing.CredentialStore
import platform.UIKit.UIUserInterfaceStyle
import platform.UIKit.UIViewController

fun MainViewController(store: CredentialStore, volumeButtons: VolumeButtonSource): UIViewController {
    lateinit var controller: UIViewController
    controller = ComposeUIViewController {
        App(store, volumeButtons, onAppearanceChanged = { dark ->
            val style = if (dark) UIUserInterfaceStyle.UIUserInterfaceStyleDark else UIUserInterfaceStyle.UIUserInterfaceStyleLight
            controller.overrideUserInterfaceStyle = style
            controller.view.window?.overrideUserInterfaceStyle = style
            controller.setNeedsStatusBarAppearanceUpdate()
        })
    }
    controller.overrideUserInterfaceStyle = UIUserInterfaceStyle.UIUserInterfaceStyleLight
    return controller
}

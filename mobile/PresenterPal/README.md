Presenter Pal's Kotlin Multiplatform app targets Android and iOS. It opens with
four-digit code entry, authenticates its phone WebSocket with the deployed backend,
shows the matching phrase for Chrome approval, and opens the existing widget UI
only after approval. Saved pairing is revalidated when the app restarts.

See [PAIRING_LIFECYCLE.md](PAIRING_LIFECYCLE.md) for the agreed lock/background,
reconnect, expiry, storage, and termination behaviors and their edge cases.
The shared implementation is in `shared/src/commonMain/kotlin/com/presenterpal/app/pairing/`.

* [/iosApp](./iosApp/iosApp) contains an iOS application. Even if you’re sharing your UI with Compose Multiplatform,
  you need this entry point for your iOS app. This is also where you should add SwiftUI code for your project.

* [/shared](./shared/src) is for code that will be shared across your Compose Multiplatform applications.
  It contains several subfolders:
  - [commonMain](./shared/src/commonMain/kotlin) is for code that’s common for all targets.
  - Other folders are for Kotlin code that will be compiled for only the platform indicated in the folder name.
    For example, if you want to use Apple’s CoreCrypto for the iOS part of your Kotlin app,
    the [iosMain](./shared/src/iosMain/kotlin) folder would be the right place for such calls.
    Similarly, if you want to edit the Desktop (JVM) specific part, the [jvmMain](./shared/src/jvmMain/kotlin)
    folder is the appropriate location.

### Running the apps

Use the run configurations provided by the run widget in your IDE's toolbar. You can also use these commands and options:

- Android app (Java 21 and Android SDK required): `bash ./gradlew :androidApp:assembleDebug`
- iOS app: open the [/iosApp](./iosApp) directory in Xcode and run it from there.

### Running tests

Use the run button in your IDE's editor gutter, or run tests using Gradle tasks:

- Android tests: `bash ./gradlew :shared:testAndroidHostTest`
- iOS tests: `bash ./gradlew :shared:iosSimulatorArm64Test`

The common pairing tests use a fake backend/socket/store to cover approval gating,
leading-zero codes, saved-token recovery, background/foreground transitions,
approval while away, rejection/expiry, reconnects, heartbeat suspension, and
storage failures. Platform file-storage and lifecycle integration should also
be exercised on devices.

---

Learn more about [Kotlin Multiplatform](https://www.jetbrains.com/help/kotlin-multiplatform-dev/get-started.html)…

### Volume-button slide controls

While an approved presentation is connected and the app is active, volume up
advances a slide and volume down goes back. Both use the same `SlideControls`
callbacks as the software buttons, including the existing WebSocket authorization
and connection checks. Inputs are not queued for reconnection.

`VolumeButtonSource` is the shared host interface. Android retains its Activity
hardware `KeyEvent` listener, including held-key repeats, and leaves volume keys
to Android when presentation controls are inactive. iOS supplies
`VolumeButtonInput.swift`: an `AVAudioSession.outputVolume` observer backed by an
offscreen `MPVolumeView`. It sets media volume to 50%, ignores its own reset
notifications, and returns to 50% after each detected change. It restores the
previous volume and releases its audio session on suspension/end; a route change
captures the new route's volume instead of applying the old route's value.

Research found [RedMadRobot/VolumeButtons](https://github.com/RedMadRobot/VolumeButtons),
which implements the same technique using a starting-volume baseline. This app
uses its own small adapter rather than introducing CocoaPods, to support the
fixed 50% baseline and presentation-specific lifecycle. No library source was
vendored. The implementation uses public APIs, but relies on MPVolumeView's
UISlider subview and needs real-device verification on supported iOS versions.
Volume changes are not uniquely hardware events: external volume adjustments can
also look like presses. Simulator builds cannot validate physical volume keys.

Device checks before shipping:

- Pair/approve, then compare up/down presses with software next/previous buttons.
- Start at muted and maximum volume; press repeatedly and hold each button.
  Confirm each detected change sends one command and resets do not send commands.
- Disconnect/reconnect the desktop; ensure inactive presses are never replayed.
- End the session, lock/background, reopen, and interrupt audio; confirm volume
  restoration, normal volume behavior while inactive, and working controls on return.
- Switch speaker/headphone/Bluetooth routes; confirm the route change itself does
  not navigate and that controls resume with the new route.

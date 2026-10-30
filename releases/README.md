# Presenter Pal builds

These artifacts were built from commit `9caf028` on October 30, 2026.

- `presenter-pal-extension-0.4.0.zip`: Chrome extension, with `manifest.json` at the ZIP root. Extract it, open `chrome://extensions`, enable Developer mode, and choose **Load unpacked** to select the extracted directory. Chrome does not load this ZIP directly as an unpacked extension.
- `presenter-pal-ios-simulator-debug.zip`: Debug app for an Apple Silicon iOS Simulator. Extract it, boot a simulator in Xcode, then run `xcrun simctl install booted /path/to/PresenterPal.app` and `xcrun simctl launch booted com.presenterpal.app.PresenterPal`. This is not an IPA and cannot be installed on an iPhone; a device build needs Apple signing and provisioning in Xcode.

An Android APK is not included: the Android SDK was not configured on the build machine. With Java 21 and the Android SDK installed, run `bash ./gradlew :androidApp:assembleDebug` from `mobile/PresenterPal/`. The APK will be at `mobile/PresenterPal/androidApp/build/outputs/apk/debug/androidApp-debug.apk`. It is a debug build, not a signed production release.

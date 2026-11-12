# Presenter Pal releases

Run the release script from a checkout of this repository. It needs Python 3.12
or later, Node.js 22 or later with npm, and a Java 21 JDK. The iOS Simulator build also
needs a Mac with Xcode and the Android SDK (set `ANDROID_HOME` or have
`mobile/PresenterPal/local.properties` with `sdk.dir`). Pass `--skip-ios` to release
without it.

1. Create a [project access token](https://git.uwaterloo.ca/h74yang/cs346project/-/settings/access_tokens)
   with the `api` scope and Developer role. The Package Registry must be enabled.
   If the release tag or package is protected, the token's role must be allowed to create it.
2. Put the token in the ignored `.env` file at the repository root.

   ```dotenv
   GITLAB_PROJECT_ACCESS_TOKEN=glpat-replace-this
   ```

3. Check out and push the commit you want to release, then choose an unused version.

   ```sh
   python3 releases/publish.py 0.4.1
   ```

The script builds from the current Git commit, runs the extension and backend
tests, and uploads the versioned extension ZIP, backend fat JAR, iOS Simulator ZIP
(`presenter-pal-ios-simulator-0.4.1.zip`), and `SHA256SUMS`
to the project's Generic Package Registry. It then publishes `v0.4.1` on the
[GitLab Releases page](https://git.uwaterloo.ca/h74yang/cs346project/-/releases).
Local copies go under `build/releases/`. The backend JAR can be run with
`java -jar presenter-pal-backend-0.4.1.jar`.

If the token is in a different checkout, pass its file path with
`--env-file /path/to/checkout/.env`.

Run `python3 releases/publish.py 0.4.1 --build-only` for a local build that skips
GitLab and the token. Verify the downloads from their directory with
`shasum -a 256 -c SHA256SUMS` on macOS or `sha256sum -c SHA256SUMS` on Linux.

Rerunning an already published version for the same commit prints its release
URL. A version used for another commit is rejected. After an interrupted upload,
rerun from the same commit with the same version. Each attempt uses a separate
package version so a partial upload cannot affect a published release.

The iOS ZIP is a Debug build of `PresenterPal.app` for an Apple Silicon iOS Simulator.
Extract it, boot a simulator in Xcode, then run
`xcrun simctl install booted PresenterPal.app` and
`xcrun simctl launch booted com.presenterpal.app.PresenterPal`. It is not an IPA and
cannot be installed on an iPhone; a device build needs Apple signing in Xcode. The
Android APK is still built by hand (see below).

## Historical local builds

These artifacts were built from commit `9caf028` on October 30, 2026.

- `presenter-pal-extension-0.4.0.zip`: Chrome extension, with `manifest.json` at the ZIP root. Extract it, open `chrome://extensions`, enable Developer mode, and choose **Load unpacked** to select the extracted directory. Chrome does not load this ZIP directly as an unpacked extension.
- `presenter-pal-ios-simulator-debug.zip`: Debug app for an Apple Silicon iOS Simulator. Extract it, boot a simulator in Xcode, then run `xcrun simctl install booted /path/to/PresenterPal.app` and `xcrun simctl launch booted com.presenterpal.app.PresenterPal`. This is not an IPA and cannot be installed on an iPhone; a device build needs Apple signing and provisioning in Xcode.

An Android APK is not included: the Android SDK was not configured on the build machine. With Java 21 and the Android SDK installed, run `bash ./gradlew :androidApp:assembleDebug` from `mobile/PresenterPal/`. The APK will be at `mobile/PresenterPal/androidApp/build/outputs/apk/debug/androidApp-debug.apk`. It is a debug build, not a signed production release.

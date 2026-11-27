# iPhone captions experiment

## Team setup

The laptop host starts the team test relay from the `phone-captions` checkout:

```powershell
.\backend\deploy\start-team-caption-test.ps1
```

This builds the backend, starts a separate loopback service and a temporary
HTTPS tunnel, then publishes the tunnel address on `phone-captions`. Keep the
host laptop awake while teammates test. The URL is public while the tunnel
runs, so use it for test presentations. Stop both processes with the same
command plus `-Stop`. A restart gives the branch a new address, so testers need
to pull before their next run.

On a Mac, switch to the latest `phone-captions`, reload the unpacked extension from this
checkout, and refresh the Slides tab. Open the existing `iosApp.xcodeproj` in
Xcode and run the app once on a physical iPhone that supports Apple's
SpeechTranscriber. Use an iOS 26 or newer SDK. The branch already supplies the
test URL. Pair again with the code from that extension. To return to regular
use, switch back to `main`, reload the extension, and run the main app in Xcode.

For a private test, point both clients to the same development HTTPS endpoint.
Update the extension's host permission in `manifest.json` for the development
host. See [backend setup](../backend/README.md).

Pair the phone, start Slides' slideshow, turn off Slides' built-in captions,
then choose **Start live captions** in Presenter Pal's three-dot workspace menu.
Allow microphone access.
Initial setup may need an internet connection to download Apple's model for
the phone's current locale. Only the current caption text goes through the
relay. The iOS microphone and volume controls share one playback-and-recording
audio session. Verify both hardware volume buttons on a physical iPhone during
capture and after stopping.

For a ten-minute comparison, repeat the same talk with Apple's captions and
with Slides' built-in captions. Walk away from the laptop, pause between slides,
and include technical terms. Compare missed phrases, delay, and readability
from the back of the room.

Check that Stop removes the caption, ending the slideshow or backgrounding
the phone stops recording, and a lost connection clears old text within about
five seconds. Start captions again after reconnection. Verify that volume
buttons resume normal slide navigation after stopping.

This experiment needs the backend, Chrome extension, and iOS app from this
branch. Recognition and microphone behavior require a physical-device check.

## Android UI preview

Install the Android debug build and open **Captions Preview** from the app
drawer. The preview runs the shared presentation workspace and caption control
with sample text. You can select a layout and try **Start live captions** and
**Stop live captions** without pairing or microphone permission.

## Live Android emulator test

Open **Live Captions Test** from the Android debug build. This entry point uses
Android's speech recognizer and a separate pairing against the loopback relay.
The system recognizer may use the network. The prototype requires Android 13
or later and a speech service that supports segmented recognition from a supplied
audio stream. It opens the microphone once and sends audio to the recognizer
until you stop. If the service ends the stream early, the app reports the
failure instead of repeatedly restarting the microphone.

1. Run the backend from `backend` with
   `gradlew.bat run --args="-host=127.0.0.1 -port=8080"`.
2. Run `adb reverse tcp:8080 tcp:8080` with the emulator connected. Enable
   **Host Microphone Access** in the emulator's extended controls.
3. Load a separate unpacked copy of `chrome-extension` in Chrome. In that
   copy set `BACKEND_URL` in `scripts/connection.js` to
   `http://127.0.0.1:8080` and replace the backend host permission in
   `manifest.json` with `http://127.0.0.1/*`. Enable only this copy on the test deck.
4. Open a Slides deck, pair through the local extension, start the slideshow,
   then choose **Start live captions** in the three-dot menu in **Live Captions Test**. Grant microphone
   access and speak into the host microphone.

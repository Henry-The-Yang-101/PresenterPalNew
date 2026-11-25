# iPhone captions experiment

Run the backend and load the unpacked Chrome extension from this branch. Build the
iOS app with Xcode and an iOS 26 or newer SDK, then install it on a physical
iPhone that supports Apple's SpeechTranscriber. For a private test, point
both clients to the same development HTTPS endpoint. The defaults in
`PhoneBackend.kt` and `chrome-extension/scripts/connection.js` point to the
existing shared server. Update the extension's host permission in
`manifest.json` for the development host. See [backend setup](../backend/README.md).

Pair the phone, start Slides' slideshow, turn off Slides' built-in captions,
then tap **Start live captions** in Presenter Pal. Allow microphone access.
Initial setup may need an internet connection to download Apple's model for
the phone's current locale. Only the current caption text goes through the
relay. Volume-button slide control is paused during capture. On-screen
presentation controls are available during capture.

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

# Google Slides navigation

Use the slideshow's native Next and Previous controls for each received command.
The current extension already implements this path; the October 21 investigation
confirmed it works through the deployed relay and the running iOS app. A toast in
the pairing dialog reports command receipt and is independent of navigation.

## Command path

1. The phone's Speaker Notes arrows send `slide.next` / `slide.previous` through
   `PairingController` and `PhoneBackend` on the authenticated WebSocket. Volume
   Up and Down use the same `SlideControls` callbacks.
2. The backend relays commands only from the approved phone to its desktop.
3. `PresenterConnection.onSlide` calls `PresentationCoordinator.navigate` in the
   extension worker. Only the active player port receives the command. The
   pairing dialog does not need to be open or focused.
4. `slides-observer.js` resolves the paired editor's visible, same-origin
   `iframe.punch-present-iframe`. `slides-adapter.js` dispatches a left-button
   `mousedown`, `mouseup`, `click` sequence to `.punch-viewer-navbar-next` or
   `.punch-viewer-navbar-prev` in that document. Google's Closure controls need
   the down/up gesture; `HTMLElement.click()` alone does not activate them.
5. Google advances or reverses its own build/slide state. The observer publishes
   the actual slide ID and navbar position through `presentation.state` to the
   phone. Commands do not increment a slide counter.

This uses the player's own behavior without keyboard focus, a new browser
permission, or access to Google's private JavaScript objects. Google DOM classes
are unofficial and can change; keep their handling in the adapter.

## Animation and boundary behavior

One received command produces one native gesture. Next can reveal an object or
complete an animation while remaining on the same slide. Previous can undo a
build. Do not retry because the slide ID stayed unchanged: that would consume
another build or skip a slide. Consecutive commands are handed to Google's
player in arrival order; its behavior during an in-progress animation applies.

Use the native control's `aria-disabled` state for boundaries. Previous may be
enabled on slide 1 when a build can be undone; Next may be enabled on the last
slide while builds remain. Checking only slide numbers would suppress those
steps. Missing controls return `unavailable`, and disabled controls return
`boundary`, without synthesizing keyboard input or jumping via a slide URL.

Static phone previews show the exported slide composition, not the current
animation frame. `presentation.state` describes the current slide, not a build
index or an acknowledgement that a particular command changed slides.

## Presenter view

The verified setup starts Slideshow in the paired editor tab, then opens **Open
speaker notes** from the slideshow's options menu. Google's **Presenter view**
window and audience slideshow both follow phone navigation, including animation
builds. Keep the paired editor/audience tab open; it continues to own the player
and its session. The speaker-notes popup does not need its own pairing.

An independently opened presentation in another tab/window does not inherit a
pairing. This verification does not establish arbitrary window discovery or
control of an unrelated presentation.

## Live verification on October 21, 2026

Test surface: the existing signed-in Chrome tab **CS 346 Demo 1: Proposal**, its
five-slide deck, the deployed HTTPS/WSS backend, and the running Presenter Pal iOS
app in the iPhone 18 Pro / iOS 27 simulator. The actual Speaker Notes arrows were
clicked in the app; no test socket replaced the phone for these checks.

Verified before and after adding navigation regression coverage:

- With the pairing dialog closed, phone Next advanced slide 3 to 4, and phone
  Previous returned to 3 and continued back through 2 to 1.
- On slide 1, another phone Previous kept slide 1 selected and changed the title
  SVG group's opacity from 1 to 0. Phone Next animated it back to 1 on slide 1.
  The following phone Next advanced to slide 2.
- With Google's separate **Presenter view** speaker-notes window open, the same
  phone build/slide sequence worked. Its slide selector and heading changed to
  **Slide 2 of 5** together with the audience player.
- Extra Previous at slide 1's initial build left the title hidden and slide 1
  selected, with the native Previous control disabled. Consecutive phone Next
  presses advanced 2 → 3 → 4 → 5; extra Next at slide 5 kept it selected with
  the native Next control disabled.

The navigation implementation required no rewrite. Regression tests in
`chrome-extension/tests/slides-adapter.test.js` now exercise the full native
gesture, bidirectional builds, boundary controls, and unavailable controls.
These use a model of the observed Closure behavior; the live test above is the
evidence for actual Google Slides compatibility.

Physical iPhone volume buttons were not tested: only simulated devices were
connected, and Device Hub's Controls menu exposes no volume input. Existing
volume-source tests cover mapping Up/Down to the shared callbacks, but cannot
establish the physical iOS audio-volume observation behavior.

Repeat the checks with the real mobile app after changes. For a separate
protocol-only test, `verify-presentation.mjs` remains available as documented in
the [extension README](../chrome-extension/README.md#verification).

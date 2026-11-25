Presenter Pal's Kotlin Multiplatform app targets Android and iOS. It opens with
four-digit code entry, authenticates its phone WebSocket with the deployed backend,
shows the matching phrase for Chrome approval, and opens the layout picker
only after approval. Saved pairing is revalidated when the app restarts.

Below **Connected to desktop**, the shared UI shows **presentation started** or
**presentation not started** from the desktop's observed slideshow lifecycle.
Pairing alone leaves it not started. `presentation.start`/`presentation.stop`
update it immediately; `presentation.state` restores it after reconnect without
requiring a replayed start. A lifecycle event and its matching state may share
the same sequence. Older events and retired presentation instances are ignored.
Connection loss clears the started flag until a fresh observation arrives.

The phone also implements the `previews.ws.v1` cache handshake needed by the
extension's Slideshow gate: it validates ordered manifest hashes, requests missing
images, verifies SHA-256, static WebP structure, dimensions and native decoding,
then acknowledges each image and the complete cache. The cache stays in memory,
is bounded to 32 MiB/500 slides, and survives reconnects within a pairing.
The socket accepts 512 KiB messages. The Next Slide widget displays the cached
image following the observed current slide ID in saved deck order, ignoring
slides marked skipped. If all remaining slides are skipped it shows End of
presentation. Before the
slideshow starts it explicitly shows the first slide for preview/cache testing.
Full size preserves the rotated preview; half size includes real thumbnails that follow the current slide.
The Slide Gallery widget is a vertically scrollable, three-column grid of the
entire manifest, with slide numbers, a current-slide outline and loading progress while previews are arriving. Both widgets are available from each layout slot’s widget chooser,
in full, half and quarter sizes, immediately after pairing approval. Pending
images show placeholders. Speaker notes remain sample content.

Skip status is synchronized as `isSkipped` in the preview manifest and included
in its hash. The gallery and thumbnail filmstrips retain skipped slides, show a
Skipped badge, and preserve original slide numbers and intentional direct jumps.
Current-slide previews and notes continue to follow the desktop's observed slide,
including a skipped slide selected directly. Skip/unskip updates reuse cached
image bytes. Use updated extension, backend and phone builds together.
It never uses phone navigation commands as confirmation of the current slide.
Only visible widget images are decoded; encoded bytes are shared by content hash.
Gallery scrolling, observed next-slide updates, and cache reuse for fresh
challenges/reorders were checked in an iOS simulator through the deployed relay
using 18 synthetic WebP slides. Android/device testing remains outstanding.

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

### Choosing a presenting layout

After pairing approval, swipe the horizontal filmstrip or use its arrows to cycle
through eight layouts: full screen, equal halves, half/quarter/quarter,
quarter/three-quarters, three-quarters/quarter, quarter/half/quarter,
quarter/quarter/half, and four equal quarters. Tap the highlighted preview to open it.
New layouts have empty slots; tap **Add widget** to choose a supported widget.
Open the three-dot menu and choose **Edit layout** to reveal each widget’s red
remove button at the top left and replace button at the top right. Tap **Done**
to return to presenting. These controls stay hidden outside edit mode.

**Change layout** in the three-dot menu returns to the picker. Each layout keeps its own widget assignments
while the paired workspace is open, including across temporary connection loss.
Browsing the picker and canceling keeps the current widget instances alive.
Changing layouts retains assignments but recreates widget contents. The stopwatch
belongs to the pairing and keeps its elapsed time across layout changes, widget
replacement/removal, and periods when no stopwatch widget is visible.
Configurations participate in Compose saved-state restoration; they are not a
persistent preset library across sessions or cold iOS launches.

**Clear layout** in the three-dot menu asks for confirmation before clearing
the current layout only. Connection and slideshow status stay at the top;
**End session** is in the same menu. Slots have 6 dp outer spacing and gaps. A
three-quarter-height slot uses the existing half-size widget rendering in the
larger area, preserving the shared widget-size contract.

### Laser Pointer and Pen

During a paired slideshow, select **Pen** on the Laser Pointer widget's
**Laser / Pen** switch. Aim the top of your phone at the screen to move the
cursor. Hold the upright pen to write and release it to lift the pen. The
palette changes the cursor and the color of the next stroke. **Recalibrate** lifts
the pen and uses the phone's current aim as the center of the slide. **Erase all**
clears the ink on the current slide. Tap **Laser** to return to the laser controls.
Pen mode requires a pen-capable slideshow in the paired Chrome tab. The palette
appears when the extension and backend support pen colors.

### Slideshow stopwatch

The **Stopwatch** widget counts up from `00:00`. Starting the desktop slideshow
automatically starts it; exiting pauses it, and entering the slideshow again
resumes the same elapsed time. There are no manual start/pause controls or
countdown settings. **Reset** clears elapsed time in every widget size, continuing
to count if the slideshow is active and staying paused otherwise. All stopwatch
widgets show the same elapsed time. Ending/forgetting the pairing clears it.

Elapsed time uses a monotonic clock rather than counting UI ticks. Backgrounding
the phone or losing the connection pauses it until a fresh desktop observation
confirms an active slideshow; time during that interruption is excluded. It is
held in memory for the current pairing and is not restored after a cold launch.

Verified October 28, 2026 with 74 passing shared/iOS tests and a Debug iOS build.
An iPhone 18 Pro / iOS 27 simulator paired with the Chrome extension on the live
Google Slides deck confirmed automatic start/exit pause/reentry resume, running
and paused resets, shared time across widgets and layout changes, and full/half/
quarter rendering. Android and physical-device checks remain outstanding.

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
Tests additionally cover presentation lifecycle ordering/reconnect/stale events,
preview cache reuse, incomplete or corrupt transfers, and native iOS WebP decoding.

### Verification on October 21, 2026

Shared/iOS tests passed through `:shared:iosSimulatorArm64Test`, including
native lossy/lossless WebP decoding. The Debug iOS app built and ran on the iPhone
18 Pro / iOS 27 simulator. Paired with the reloaded Chrome extension and deployed
backend, it showed `presentation not started` after approval, `presentation
started` after the normal Slideshow action on the saved five-slide CS 346 deck,
and `presentation not started` after Escape, with the desktop still connected.
Backgrounding and reopening the app during a slideshow restored `presentation
started` from the replayed state. The native Exit slideshow menu also restored
`presentation not started`. No slide contents were edited. Android compilation/device checks were unavailable
on this Mac because no Android SDK was configured.

---

Learn more about [Kotlin Multiplatform](https://www.jetbrains.com/help/kotlin-multiplatform-dev/get-started.html)…

### Speaker notes

The Speaker Notes widget shows the notes for the observed slide. `notes.update`
replaces the deck's notes (`DeckNotes`), and `SpeakerNotes` matches them to
`observedSlide` the same way `SlidePreviews` does. Before a slideshow starts, the
widget's < and > buttons browse the notes on the phone, starting at the first
slide; during a slideshow they control the slides. Before notes arrive, or for
a slide without notes, the widget shows a dimmed status line. Notes are cleared
when the pairing ends.

### Volume-button slide controls

Before a slideshow starts and after it ends, the buttons adjust system volume,
even while the phone stays paired. During a live slideshow, volume up advances
a slide and volume down goes back when the app's presentation controls are active.
Both use the on-screen arrows' `SlideControls` callbacks and the same WebSocket
authorization and connection checks. Inputs are not queued for reconnection.

`VolumeButtonSource` is the shared host interface. Android retains its Activity
hardware `KeyEvent` listener, including held-key repeats, and leaves volume keys
to Android when presentation controls are inactive. iOS supplies
`VolumeButtonInput.swift`: an `AVAudioSession.outputVolume` observer backed by an
offscreen `MPVolumeView`. It sets media volume to 50%, ignores its own reset
notifications, and returns to 50% after each detected change. Commands are sent
immediately, without a debounce or polling interval. The volume write runs 10 ms
later so `MPVolumeView` can finish processing the hardware change first. Only an
issued reset consumes a return-to-50% notification; a reverse-direction press
that reaches 50% before that write still sends its command. Pending writes are
kept at their original deadline during a burst so continuous presses cannot
postpone recentering, and canceled on suspension. It restores the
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

- Pair and check that the buttons adjust system volume. Start the slideshow and
  compare up/down presses with the on-screen arrows. Stop and restart the slideshow
  on the same pairing and check both behaviors again.
- Alternate up/down, down/up, and quick double presses; every press should send
  one command, including a reversal before the volume reset finishes.
- Start at muted and maximum volume; press repeatedly and hold each button.
  Confirm each detected change sends one command and resets do not send commands.
- Disconnect/reconnect the desktop; ensure inactive presses are never replayed.
- End the session, lock/background, reopen, and interrupt audio; confirm volume
  restoration, normal volume behavior while inactive, and working controls on return.
- Switch speaker/headphone/Bluetooth routes; confirm the route change itself does
  not navigate and that controls resume with the new route.

Run the native iOS volume-state regressions on macOS with
`bash iosApp/test-volume-buttons.sh` from this directory. They cover alternating
presses before a reset, reset acknowledgements, 20 presses in each direction
with presses arriving during resets, and initial centering from minimum/maximum
volume. Physical keys still require the device checks above.

### Tap a thumbnail to present it

During a connected slideshow, tapping a thumbnail in Next Slide's filmstrip or
Slide Gallery sends a `slide.goto` command for that deck and slide ID. The current
slide highlight and notes still follow desktop observations, not the tap itself.
Before a slideshow starts or while disconnected, thumbnails remain view-only.
The extension resolves the current saved slide order and activates the native
Google Slides picker, including explicitly selected skipped slides. This requires
the updated backend's `slide.goto` support and a reloaded extension.

### Appearance

The phone uses the Stage design language: flat neutral surfaces, system sans-serif
text, 7 dp panel corners, and a beige accent (`#EEB267`) shared by both palettes.
Light surfaces use a darker related tone for text-only actions so labels remain
readable. Pointer and pen colors still represent the selected drawing ink.

Appearance follows the authenticated session, never the system theme. Pairing,
approval, and the connected workspace before the slideshow starts use light mode.
Dark mode requires an open workspace, an authenticated phone in the presenting
phase, a connected desktop, and an observed active slideshow. An explicit slideshow stop or session termination returns to light. Temporary
disconnection/backgrounding preserves the last presentation appearance and preview
until fresh desktop state arrives; it does not authorize controls or keep the stopwatch running. A short palette transition preserves the workspace
and its widget instances. Native system bars follow the same state.

The source audit and verification limits are recorded in [DESIGN_AUDIT.md](DESIGN_AUDIT.md).

### Interaction polish — November 18, 2026

Light native haptics are enabled by default for taps and slide navigation. Layout
and color selections use selection feedback; pairing/reconnection and recalibration
use success feedback, and interruptions/destructive actions use warning feedback.
Android uses view feedback without overriding the system haptic setting. iOS uses
UIKit feedback generators. Actual strength and hardware volume-button behavior
still need verification on physical phones.

Transient messages share one compact toast. Its first appearance flies in from
the top with a short spring; subsequent messages update in place and refresh the
timeout. Reduced-motion mode uses a fade. Volume controls say “Next slide” or
“Previous slide”; those labels acknowledge the input, while slide selection still
follows only the desktop's observation. Live yaw/pitch diagnostics and completed
preview-cache counts are no longer shown.

The connection header keeps fixed bounds. Details, storage warnings, and recovery
actions live in its information dialog. Temporary interruptions retain validated
preview images, the last shown slide, the layout, and presentation appearance.
Controls pause and the stopwatch stops until fresh state re-establishes the live
presentation. Retained display state never grants command authorization. Expiry,
forgetting, and session end still clear the pairing and preview cache.

Layout selection, pairing headings, widget entrances, edit overlays, and pointer
color pickers have short transitions. Editing preserves widget bounds and pauses
slide, laser, pen, and hardware-volume input; layout browsing and workspace modals
also pause these controls. Only one pointer widget owns transmission. Pen-down
feedback is immediate, and stopped/disconnected tools explain their unavailable
state. Android Back closes custom palettes or returns from layout editing/browsing.

The gallery and both thumbnail filmstrips follow the confirmed current slide.
Dragging pauses following; “Current slide” resumes it. Both filmstrips support
slide jumps during a live slideshow. A pending indicator lasts until desktop
confirmation, failure, or a three-second timeout, without moving the current-slide
highlight optimistically. Preview images fade in within stable bounds.

The stopwatch ring reads monotonic elapsed time in the draw phase, moving smoothly
between seconds and restarting at twelve at each minute without a reverse tween.
The numeric time keeps tabular digits; reduced-motion mode updates the ring once
per second.

Verification: 129 shared/iOS tests passed, including retained preview-cache state,
command gating after an interruption, pending-jump confirmation/timeouts, toast
replacement, and single-pointer ownership. An iOS 27 portrait simulator checked
pairing, layout selection/editing/replacement, rapid navigation toasts, filmstrip
following/manual browsing/return, thumbnail navigation, gallery following, tool
availability, pen palette dismissal, and disconnect/reconnect with stable widget
bounds and a paused stopwatch. The isolated synthetic desktop session was ended
after verification. Android build/host tests could not start because no Android
SDK is configured; physical haptics remain unverified.

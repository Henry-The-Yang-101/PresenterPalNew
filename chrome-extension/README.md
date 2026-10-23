# Presenter Pal Chrome extension

Load this directory as an unpacked extension at `chrome://extensions` (enable
Developer mode, then choose **Load unpacked**). Refresh an open Google Slides
presentation after loading or reloading the extension.

The toolbar/dialog runs in the top-level editor. Its player script observes and
controls the same-origin `iframe.punch-present-iframe`, even with the pairing
dialog closed. Standalone presentation documents observe themselves. The embedded
viewer skips its own player script so it cannot race the editor for ownership.
Google-specific navigation and export URLs are isolated in `scripts/slides-adapter.js`,
with background capture selectors in `scripts/capture-page.js`;
iframe/document lifecycle listeners live in `scripts/slides-observer.js`.

## Pairing

Requires Chrome 116+. Open the Presenter Pal toolbar button to create a temporary
session at `https://presenter-pal.duckdns.org`. The four-digit code appears after
the desktop WebSocket authenticates. Enter it on the phone, compare the matching
phrase on both devices, and approve the request here. A request alone does not
authorize a phone. The dialog distinguishes an approved phone from a connected
phone. After pairing, start a slideshow **in this tab**. Phone `slide.next` and
`slide.previous` commands invoke Google's native Next/Previous buttons, preserving
animation builds. Desktop keyboard, mouse, and slide-picker changes use the same
observer and publish the actual slide ID/number/count. Commands never increment
an assumed slide counter, and opening the dialog never replays old commands.
The earlier `slides.next` and `slides.prev` names remain understood.

See [slide navigation](../docs/SLIDE_NAVIGATION.md) for the native control mechanism,
animation semantics, and live phone-to-Presenter-view verification.

The background service worker owns one session per Slides tab and sends an
application heartbeat every 20 seconds. Closing the dialog keeps the connection
alive; reopening it or refreshing Slides reuses the session. Transient socket
failures retry with the same credential, backing off to 10 seconds, for up to five
minutes. Reconnect reconciles approval and pending requests from server events.
Expired/revoked sessions offer **Create new code**. **End session** revokes the
pair and code. Closing the Slides tab attempts to end its session; a network
failure leaves server expiry to clean it up.

The extension requests `storage`, `debugger`, the backend HTTPS host,
`docs.google.com`, and Google's `*.googleusercontent.com` export-download hosts.
The background-capture prototype uses `debugger` only on temporary viewer tabs it
creates, to capture rendered slide pixels without activating the tab. Chrome can
show a debugging banner; managed-browser policies or another debugger can prevent
capture. Reloading this prototype adds that permission to the unpacked extension.
Google host access still supplies the signed-in HTML catalog and speaker notes.
Google cookies are used only by the browser and are never sent to Presenter Pal.
There is no Google OAuth flow.
Tokens stay in trusted `chrome.storage.session`, unavailable to content scripts,
and never appear in the page DOM. Only the dialog module is web-accessible.
Restarting Chrome, reloading the extension, or restarting the backend requires
pairing again.

## Static previews and state

The extension sends `presentation.state` immediately, independently of preview
work. Each slideshow run has an `instanceId` and increasing `seq`; presentation
exit sends `mode: "idle"`. Reconnect requests a fresh observation. An animation
step or navigation boundary can produce another state with the same slide ID.
This is an observation, not a per-command execution acknowledgement.

The editor observes iframe creation, load, visibility, and removal. Start waits
for a visible iframe with a consistent active slide ID/number/count. Removing the
iframe sends idle directly, even if no unload event arrives. Replacing the iframe
ends the old run before observing the new one. Fullscreen changes only request a
fresh sample: leaving fullscreen can leave the slideshow running. DOM changes
use a bounded 100 ms throttle, with a one-second fallback poll.

The updated backend derives `presentation.start` immediately before the first
presenting state and `presentation.stop` immediately before idle. Both messages
in each pair share `instanceId` and `seq`. Later slide observations and reconnects
do not repeat start. Lifecycle messages are server-to-phone events; the extension
still sends observed state, retaining compatibility with older backends. See the
[WebSocket lifecycle contract](../backend/README.md#presentation-state-and-static-previews).
The deployed backend supports these events. The mobile header displays whether
the observed presentation has started and restores that status from state after
reconnect.

The editor watches slide content and waits three seconds after changes plus Google's
Saved to Drive status. The signed-in HTML presentation view supplies the full saved
slide order and revision. A temporary inactive, muted viewer supplies rendered
pixels through Chrome's debugger screenshot API without moving the editor or
audience. There are no per-slide SVG export requests or automatic SVG fallbacks.
Images are WebP, normally 800 pixels wide, starting at
quality 100 and reducing by five until they fit the 511 KiB image budget. A final
resize fallback handles pathological inputs. The complete binary WebSocket message
fits 512 KiB, including its metadata header. Quality 100 is still a lossy setting.
The screenshot's fonts and images are composited by Google Slides and Chrome;
the extension does not rebuild SVG resources. A PNG screenshot is decoded in the
existing editor canvas before WebP encoding. The 511 KiB image limit is enforced
after compression. The HTML slide catalog retains its separate 8 MiB download limit.

The extension publishes a manifest of stable slide IDs, ordered membership, sizes,
and image hashes. The phone requests only missing content hashes, so rearranging,
duplicating, or deleting slides does not resend unchanged images. Capture/render
jobs are serial. One asynchronous transfer pump per paired tab publishes prepared
batches and sends images while capture jobs are awaiting Google or rendering.
It uses the existing timer and WebSocket, with one image awaiting a phone
receipt at a time; it creates no worker per preview. A batch drains before its
manifest is replaced. The worker holds at most 32 MiB
of preview bytes per tab; decks beyond 500 slides or that budget fail explicitly.
The backend relays bytes without an image cache or preview HTTP routes.

While a pairing session exists, the Slideshow button and recognized presentation
shortcuts/menu actions wait behind a synchronization overlay. The extension checks
the saved catalog/revision and editor fingerprints, refreshes invalidated captures,
then verifies the saved revision stayed stable and sends a fresh
cache challenge after draining any earlier batch. Partial batches cannot release
Present, even if the phone acknowledges every available image. Only the phone's
acknowledgement of the exact complete final manifest
releases Present. Cancel returns to editing; ending pairing restores ordinary
Slides behavior. Old phone apps cannot acknowledge this contract and will be
blocked until updated. See [the phone contract](../docs/PREVIEW_PROTOCOL.md).

The capture viewer does not connect to pairing or publish presentation state.
It checks the actual selected number and SVG slide ID, waits for stable geometry,
fonts and image decoding, and excludes viewer controls. For most slides it opens
the following slide and navigates back, which enters the requested slide with its
builds completed. The last slide advances builds until Next is disabled, bounded
by 100 steps and a 30-second per-capture deadline. Cancel, edits/reconnects, source
tab closure, and failures dispose of the viewer; otherwise it closes after 15 idle
seconds. Capture is a prototype: skipped slides, unusual animations, media and
large decks still need broader live testing. A mismatched slide fails rather than
sending another slide's pixels. See [capture details](../docs/BACKGROUND_CAPTURE.md).
A preparation error stops
the spinner and shows its reason with **Retry** and **Cancel**. Retry performs
a fresh cache challenge rather than bypassing synchronization.

HTML catalog downloads share one queue across paired tabs, with
at least one second between request starts. Concurrent requests for the same
catalog share their download. HTTP 429 pauses the catalog queue for Google's
`Retry-After` value (seconds or HTTP date), plus up to one second of jitter.
Without a valid server-requested wait, retries use 1, 2, 4, 8, 16, 32, then
64 seconds, plus jitter. A server-requested wait replaces the local fallback,
even when shorter; the normal one-second request spacing still applies. This pacing
reduces bursts; it does not assume a published quota for Google's browser exports.
During a cooldown the overlay shows a retry countdown. Preparation stops with
Retry/Cancel after eight throttled attempts or when a cooldown would exceed its
three-minute wait budget. Manual Retry and phone reconnects cannot bypass the
shared catalog cooldown. Prepared image bytes remain available for reuse. Pixel
capture does not call this queue, although saved-deck verification still requires
a successful catalog read.

The phone implements native WebP validation/decoding and the manifest/receipt
handshake. This editor gate does not intercept direct
navigation to presentation URLs, another tab/browser, or external launch mechanisms.
Presenter-view windows do not automatically inherit this tab's pairing. English
save/menu labels and Google's unofficial DOM/export endpoints may change; large
virtualized decks and restricted exports need broader live validation. Static
previews do not reproduce animation steps, video, or GIF playback.

## Speaker notes

The HTML presentation view used for the slide catalog also contains each slide's
speaker notes (`aside.slide-notes`). Each catalog refresh extracts them as plain
text, keeping line breaks and marking list items with `•`, and sends one
`notes.update` snapshot in saved slide order. Unchanged notes are not resent;
reconnecting resends them. Notes are sent only when the backend advertises
`notes.v1`. Each slide is capped at 5,000 characters, and a deck whose notes
exceed the 480 KiB message budget shortens every slide evenly rather than
dropping slides. Notes do not gate Present.

Notes edits leave the filmstrip thumbnails unchanged, so the save indicator is
their only signal. A `MutationObserver` on the badge's `aria-label` counts every
completed save, even when "Saving…" clears between two 500 ms polls. Each new
count re-reads the catalog for notes only, so it neither resets preview
synchronization nor re-exports slides, and it continues while previews report an
error.

## Verification

The extension itself has no runtime dependencies. Install the XML parser used
by the Node regression tests, then run them from this directory:

```sh
npm ci
npm test
```

To simulate a phone without the mobile app, open the extension dialog and use
its displayed code (preserve leading zeros):

```sh
node chrome-extension/scripts/verify-phone.mjs 0042
```

The helper requires curl and Node 22+. It runs this HTTP request through curl:

```sh
curl --fail-with-body --silent --show-error --max-time 15 \
  --request POST https://presenter-pal.duckdns.org/v1/pairing-requests \
  --header 'Content-Type: application/json' \
  --data '{"code":"0042","deviceLabel":"Curl test phone"}'
```

That raw curl response contains a phone credential; do not publish it. The helper
keeps it in memory, authenticates a phone WebSocket, and prints the matching
phrase and lifecycle events without printing the token. Compare the phrase and
click **Approve** within three minutes. It passes after approval, desktop peer
presence, and a heartbeat acknowledgement, then closes its phone socket. End
the session in the extension afterward to clean up the temporary pair.

### Live verification on October 9, 2026

Reloaded this unpacked extension in Chrome and refreshed the existing Google
Slides presentation. The dialog displayed a backend-generated code after desktop
socket authentication. `verify-phone.mjs` submitted that exact code through curl
and authenticated the simulated phone socket in the pending state. The request
and matching phrase appeared in Slides; closing/reopening the dialog preserved
both. Clicking **Approve** showed **Phone connected**. The phone received
`pairing.approved`, `peer.status` with `peerConnected: true`, and `heartbeat.ack`.

After the helper closed its phone socket, the dialog showed that the phone was
approved but disconnected. Refreshing Slides preserved that session state.
**End session** cleared the temporary pair and returned to **Create new code**.
Browser testing also caught a native fetch receiver issue, corrected by binding
the default fetch to the worker global and covered by a regression test. Socket
retry/expiry/error behavior has automated coverage; network-outage and browser
restart recovery have not been exercised manually.

### WebSocket verification on October 20, 2026

Tested the unpacked extension in the existing signed-in Google Slides tab against
the deployed backend and a simulated phone implementing the documented cache contract:

- The five original 800×450 previews totaled 183,568 WebP bytes at Chrome quality
  100; the rich cat/font slide was 91,216 bytes. All hashes/dimensions matched.
- Adding a temporary blank slide sent one 520-byte image. Duplicating it added a
  distinct slide ID but sent no additional image bytes. Reordering updated the
  ordered manifest without increasing the image-byte counter.
- Editing the duplicate's title sent only its replacement 23,174-byte preview.
  Removing both temporary slides restored the original five-slide manifest with
  no new image bytes. The original deck content/order was restored.
- The Slideshow button and Command+Enter waited for a fresh manifest acknowledgement.
  An unchanged cache started with zero image retransfers. Pausing the test phone
  held the gate; resuming it released the slideshow after acknowledgement.
- Phone Previous and desktop Right produced observed slide-state messages. Phone
  reconnect reused all cached images and received a fresh challenge and state.
- Live testing found Google's export 429 response, thumbnail DOM order differing
  from visible order, and keyboard input inside an about:blank iframe. The extension
  handles retry delays, sorts thumbnail page numbers, and intercepts that input frame.

The backend passed 43 tests and a public HTTPS/WSS check including binary WebP
relay, cache acknowledgements, pair isolation, reconnect, and a message exactly
512 KiB long. Extension tests also cover encoding quality steps/resizing, per-slide
three-second debounce, stale work/receipts, ordering, and bounded transfers. Real
Android/iOS decoding, large decks, presenter-view windows, and non-English editor
labels are not covered by these live checks. The real phone app remains unchanged.

For repeatable testing with Node 22+:

```sh
node chrome-extension/scripts/verify-presentation.mjs 0042
# Optional: backend URL and a directory for verified WebP images
node chrome-extension/scripts/verify-presentation.mjs 0042 http://127.0.0.1:8080 /tmp/presenter-previews
```

The interactive helper prints the matching phrase; approve it in Slides, then
use `next`, `previous`, `reconnect`, or `end`. It checks binary WebP dimensions, size, and SHA-256 against the manifest,
requests missing images, and acknowledges the complete ordered cache. Use desktop keys too and compare state
events. A local browser test also needs a temporary localhost backend URL and
host permission in the unpacked extension; restore both before committing.

# Presenter Pal Chrome extension

Load this directory as an unpacked extension at `chrome://extensions` (enable
Developer mode, then choose **Load unpacked**). Refresh an open Google Slides
presentation after loading or reloading the extension.

The toolbar/dialog runs in the top-level editor. Its player script observes and
controls the same-origin `iframe.punch-present-iframe`, even with the pairing
dialog closed. Standalone presentation documents observe themselves. The embedded
viewer skips its own player script so it cannot race the editor for ownership.
Google-specific selectors and export URLs are isolated in `scripts/slides-adapter.js`;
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

Tapping a slide in Current Slide or Slide Gallery sends one `slide.goto` command.
A scoped MAIN-world hook invokes Google's native jump action without opening the
slide picker. It resolves the stable slide ID against the live viewer model,
including skipped slides, rather than trusting a cached slide number. Unsupported
or ambiguous Google internals return an error without opening a menu.

See [slide navigation](../docs/SLIDE_NAVIGATION.md) for the native control mechanism,
animation semantics, and live phone-to-Presenter-view verification.

The Laser Pointer widget's Pen mode draws into a Presenter Pal overlay attached
to the current slide. The overlay scales with the slide and lets desktop input
pass through. Ink stays on its slide for the current slideshow. Erase all
clears Presenter Pal ink on the current slide. A slide change or loss of phone
updates lifts the pen and hides the cursor. The desktop advertises Pen while
observing a slide and connected to a backend that supports
[`pen.v1`](../backend/README.md#pen-commands). Color choices are available
when the backend also advertises `pen.color.v1`.

The background service worker owns one session per Slides tab and sends an
application heartbeat every 20 seconds. Closing the dialog keeps the connection
alive; reopening it or refreshing Slides reuses the session. Transient socket
failures retry with the same credential, backing off to 10 seconds, for up to five
minutes. Reconnect reconciles approval and pending requests from server events.
Expired/revoked sessions offer **Create new code**. **End session** revokes the
pair and code. Closing the Slides tab attempts to end its session; a network
failure leaves server expiry to clean it up.

The extension requests `storage`, the backend HTTPS host, Google Docs and
Googleusercontent image hosts, and public Google Fonts/YouTube thumbnail hosts.
Only known slide-image paths and asset hosts can be fetched for the renderer.
Google cookies remain in the browser and are never sent to Presenter Pal. There
is no Google OAuth flow, debugger permission, or browser capture API. Tokens stay
in trusted `chrome.storage.session`, unavailable to content scripts, and never
appear in the page DOM. Only the dialog module is web-accessible.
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
slide order and revision. The extension reads filmstrip SVGs directly, captures
computed styles, embeds image/font dependencies, and rasterizes them at phone
resolution. A scoped MAIN-world JavaScript hook asks Google's existing renderer
to materialize missing thumbnails without scrolling or selecting slides; its
temporary range override is restored before yielding to user input. Missing
thumbnails or unreadable resources produce a preparation error. No preview
iframe, tab/window, per-slide SVG export, or debugger is used.

If Google changes its internals so that the SVG renderer reports an incompatible
controller or thumbnail adapter, **SVG renderer unavailable** allows the slideshow
to start without previews. The saved slide list and speaker notes are still sent.
Any active image batch must finish its receipts before the extension sends a
manifest without images and releases the slideshow. Ordinary preparation, missing
assets, timeouts, and other failures retain the normal preview gate. Reloading the
Slides editor retries renderer discovery. The phone displays `?` for missing or
undecodable previews while slide controls and speaker notes remain available.

Preview clones include only the authored `filmstrip-slide-*` group, its ancestor
transforms/clips and SVG definitions. Editor decorations such as the skipped-slide
grey overlay and crossed-out-eye icon are excluded before caching and packaging.
Skipped slides keep their existing place in the synchronized deck.
Controller discovery checks scroll-listener ownership and viewport/thumbnail
relationships rather than relying on Closure's generated property name.
DOM ownership comes from own data references to native elements: the controller
must own the exact scroll pane, and each thumbnail must own one slide element
with a valid ID inside that pane. Discovery does not call a minified DOM getter
such as the former `Ba()`; that name can be reused as unrelated data or an SVG
buffer. Missing or ambiguous node ownership fails before rendering. An attached
but incompatible handler reports its failed capability checks instead of being
misreported as a controller that has not attached yet.

The preferred `filmstrip-native-scroll` adapter sends a DOM scroll event with a
synchronously expanded viewport reader; it does not move the scrollbar or select
a slide. Google's registered handler materializes the thumbnail objects, and
the existing `drawImage()` entry point starts any unfinished drawing. Its function
body and minified helper calls are not matched. On self-committing builds,
Google attaches the SVG itself. Older builds retain a structurally verified
buffered commit operation, invoked only after their real completion notification.
The original viewport descriptor is restored before yielding, and a final event
restores ordinary range bookkeeping on completion, cancellation or failure.
This path does not identify or invoke minified range-update methods. A commit
method is optional: it also supports builds where that operation has moved out
of the thumbnail prototype into a private helper.

Completion is discovered through two ownership chains: the thumbnail's listener
manager contains a registration whose source is also owned by that thumbnail's
renderer. Its short completion callback must set a boolean on the thumbnail and
dispatch through an owned emitter. Every completed thumbnail must retain that
registration, have a drained pending SVG field, and expose complete attached geometry.
The pending field is identified by a unique read-only null predicate or the
legacy buffered insertion body. Neither method is invoked during discovery;
any non-null pending value must be a detached SVG element or fragment from the
same document. Legacy commit methods also require the exact insertion body,
writable fragment and owned destination checks before invocation.
A quiet DOM or a background path alone does not establish completion. Missing or
ambiguous ownership fails closed. This still depends on private viewport and
completion-notification conventions; it is not a guarantee against all future
Slides changes. Failure logs include the rejected capability.
On November 20, a fresh live Slides load materialized all 66 thumbnails through
this path in 287 ms, with completion and drained buffers, unchanged scroll and
selection, and the original viewport restored. This was a temporary-hook test;
phone synchronization with an installed release was not tested in that run.
The [compatibility audit](../docs/FILMSTRIP_COMPATIBILITY.md) maps each historical
fix to current behavior and regression coverage, including the older buffered
commit behavior that the first native adapter did not preserve.

Older compatibility adapters support
the `w8/lb/oQa`, `L8/kb/IQa` and `a9/jb/PQa` operations
(controller update / render completion / SVG commit). A deck
that is already rendered needs no range override or redraw. Initialization gets
one second of bounded retries; a replaced pane is rediscovered, and unknown or
ambiguous controllers fail before mutation. Completion checks require Google's
render-complete signal, unique slide IDs matching the saved catalog, and full
slide geometry. Console diagnostics identify the adapter or specific failed check.
If Google renames only the thumbnail commit method, a fallback recognizes the
entire verified buffered-SVG insertion body and checks fragment/container
ownership. It retains the adapter's known drawing and completion flags. Multiple
matches or a different implementation stop preparation. Verbose failure logs
include thumbnail method names, boolean-field names and short possible commit
bodies to diagnose an unsupported build without collecting slide content or URLs.
If the updater and completion names change too, a structural fallback links the
actual pane-owned scroll listener's render helper to an inherited range updater
with the verified two-call body. A subclass override must match the verified
wrapper and directly inherit that updater. It derives the drawing flag and
listener-manager/emitter properties from the complete `drawImage` body, then
finds the matching flag-setting completion callback in that owned manager.
Buffered-SVG commit discovery and document/node ownership checks still apply.
New off-screen thumbnails are checked again after drawing installs their
completion callbacks. Traversal is bounded and uses data descriptors without
invoking accessors; ambiguous matches or changed implementations stop rendering.
This tolerates simultaneous renaming of these operations and fields, but still
depends on Google's private implementation shapes and viewport conventions.
Live structural-only verification on October 30, 2026 expanded a fresh tab from
14 rendered thumbnails to all 66 in about 133 ms, with complete geometry and
unchanged scroll position, selection and restored viewport method. This measures
thumbnail materialization, not asset packaging or phone transfer time.
The first pairing configuration starts thumbnail loading while the phone is
being connected, overlapping the initial save debounce and catalog lookup.
Preview creation joins this bounded startup task if it is still running, so it
does not reach partially drawn off-screen slides midway through the batch.
Startup loading runs once per pairing session; later edits retain on-demand
rendering. Ending pairing or disconnecting cancels startup work.
An early FontFace hook records the exact programmatic font URLs/bytes Google
loads, supplementing CSS font rules. Captured font descriptors and source bytes
are embedded into the SVG; browser-local fonts and images use separate scoped
readers. This avoids guessing a font version by its family name. Fonts/resources
that cannot be captured or read produce a preparation error.
Font `src` URLs are tried as alternatives: a missing local filesystem copy can
fall back to the exact HTTPS URL in Google's captured source. One readable
source is embedded, rather than requiring every fallback URL to load. Equivalent
CSS/captured records are grouped by their full face descriptors, preferring
captured binary data; different weights, styles, Unicode subsets and metric
overrides remain separate requirements. A missing variant is never silently
replaced by another face. Capturing a CSS source records its URLs, not the bytes
of an already-loaded native font. After reloading the extension, refresh Slides
too so the `document_start` hook observes font construction again.
Font discovery collects faces only for families used by the preview. Inaccessible
editor/account/extension stylesheets are skipped; only explicit Google Fonts CSS
endpoints naming a used family can be downloaded. A required custom font without
readable bytes still fails preparation. Image/font/stylesheet failures identify
the dependency type and rejected endpoint without exposing signed URL details.
See [the renderer fidelity checklist and limitations](../docs/CUSTOM_SVG_RENDERER.md).

Images are WebP, fitted within 1600×1600 without changing aspect ratio: 1600×900
for 16:9, 1600×1200 for 4:3, and 900×1600 for 9:16. No backend/mobile update is
required; these dimensions fit their existing limits. Encoding starts at quality 100 and reduces by
five until they fit the 511 KiB image budget. A final resize fallback handles
pathological inputs. The full binary message fits 512 KiB including its header.
Quality 100 is still lossy. Source SVG/image bytes have no 8 MiB cutoff; the limit
is enforced after rendering/compression. The HTML catalog retains its separate
8 MiB download limit and Google export retry/backoff behavior.

The extension publishes a manifest of stable slide IDs, ordered membership, sizes,
and image hashes. The phone requests only missing content hashes, so rearranging,
duplicating, or deleting slides does not resend unchanged images. Export/render
jobs are serial. One asynchronous transfer pump per paired tab publishes prepared
batches and sends images while exports are awaiting Google, rendering, or cooling
down. Render completion, phone image requests and receipts schedule one coalesced
continuation immediately, rather than waiting for the 250 ms poll. The poll remains
for debounce deadlines, retries and stalled-connection detection. One image awaits
a phone receipt at a time; there is no worker per preview. A batch drains before its
manifest is replaced. Catalog refreshes supply notes and slide order together,
avoiding a redundant notes-only download. The worker holds at most 32 MiB
of preview bytes per tab; decks beyond 500 slides or that budget fail explicitly.
The backend relays bytes without an image cache or preview HTTP routes.

While a pairing session exists, the Slideshow button and recognized presentation
shortcuts/menu actions wait behind a synchronization overlay. The extension checks
the saved catalog/revision and editor fingerprints, refreshes invalidated previews,
then verifies the saved revision stayed stable and sends a fresh
cache challenge after draining any earlier batch. Partial batches cannot release
Present, even if the phone acknowledges every available image. Only the phone's
acknowledgement of the exact complete final manifest
releases Present. Cancel returns to editing; ending pairing restores ordinary
Slides behavior. Old phone apps cannot acknowledge this contract and will be
blocked until updated. See [the phone contract](../docs/PREVIEW_PROTOCOL.md).

Static previews preserve linked text and shapes while removing hyperlink
destinations. Image dependencies are embedded before rasterization; unavailable
resources and unsupported HTML/font/video layouts fail explicitly. A preparation error stops
the spinner and shows its reason with **Retry** and **Cancel**. Retry performs
a fresh cache challenge rather than bypassing synchronization.

HTML catalog exports share one queue across paired tabs, with at least one
second between request starts. Concurrent requests for the same catalog share
their download. Viewer image/font assets use a separate bounded cache and are
not delayed by this export queue. HTTP 429 pauses the entire queue for Google's
`Retry-After` value (seconds or HTTP date), plus up to one second of jitter.
Without a valid server-requested wait, retries use 1, 2, 4, 8, 16, 32, then
64 seconds, plus jitter. A server-requested wait replaces the local fallback,
even when shorter; the normal one-second request spacing still applies. This pacing
reduces bursts; it does not assume a published quota for Google's browser exports.
During a cooldown the overlay shows a retry countdown. Preparation stops with
Retry/Cancel after eight throttled attempts or when a cooldown would exceed its
three-minute wait budget. Manual Retry and phone reconnects cannot bypass the
shared cooldown. Prepared image bytes remain available for reuse.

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
error. Save-status transitions preserve the preview manifest, prepared images,
and pending image receipts. Google's deck revision can also advance for notes;
it does not invalidate an observed slide whose visual signature is unchanged.
Slides absent from the editor snapshot retain a conservative revision fallback.
A pending Present still waits for saving to finish and a fresh cache challenge.
Notes updates remain whole-deck text snapshots, separate from image transfers.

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

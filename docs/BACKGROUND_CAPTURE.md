# Background slide capture prototype

Only the extension changes. The backend/mobile still receive the same ordered
`previews.ws.v1` manifests, content hashes, binary WebP frames, receipts, and final
ready challenge. `preview-codec.js` is unchanged: quality 100, 95, 90, ... 0,
then halving dimensions if necessary. Image bytes stay at or below 511 KiB; the
complete WebSocket frame stays at or below 512 KiB.

## Acquisition

`SlideCapture` serializes screenshot jobs independently of the existing transfer
pump. Each source tab has an owned, inactive, muted temporary viewer. The worker
attaches `chrome.debugger` only to that temporary tab, fixes its viewport, and
uses `Page.captureScreenshot` to obtain PNG pixels. The editor's existing canvas
decodes those pixels and invokes the existing WebP encoder. Capture never falls
back to `/export/svg`.

The viewer loads once and uses Google's native number + Enter shortcut for subsequent
requests. Slide IDs/order come from the existing saved HTML catalog. Navigation
must agree with both the navbar number and the visible SVG slide ID. DOM selectors
and the native mouse gesture are contained in `capture-page.js`; private Google
JavaScript objects are not accessed.

The desired preview is a static snapshot after animation builds. Opening the
following slide and going Previous was live-verified to reveal the title slide's
animated title. The last slide instead advances Next until disabled. A maximum
of 100 steps and a shared 30-second deadline stop pathological cases. Geometry
and SVG attributes must remain stable for at least 350 ms, fonts must be ready,
and referenced images must decode. Navbar controls are hidden in the disposable
viewer. The selected slide and geometry are rechecked after capture.

The `presenterPalCapture` URL marker prevents content scripts from publishing
observations or opening pairing connections. The worker separately rejects ports
from owned capture tabs. Temporary-tab removal does not end the source pairing.
Edits, cancellation/reconnects, source-tab closure and errors invalidate work and
close the viewer. An idle viewer closes after 15 seconds.

## Permissions and limits

This prototype adds `debugger` to the extension manifest. Chrome displays its
debugging UI and users/enterprise policy can deny or interrupt attachment.
Capturing through the ChatGPT browser tool proves browser feasibility; it does
not by itself prove this extension's debugger integration or mobile rendering.

Google still renders the deck and serves its assets. The HTML catalog/notes and
saved-revision checks still use the existing authenticated export with its 8 MiB
catalog bound, global request spacing and HTTP 429 backoff. Removing per-slide SVG
downloads does not guarantee Google will never throttle other requests.

Completed animation builds can differ from a flat export, especially exit
animations. GIF/video previews are a single frame; autoplay and snapshot timing
need broader validation. Skipped slides can break native Previous correspondence
and currently produce an explicit failure. Long
animations, restricted decks and 100+ slide decks need live testing. Capture
timeouts and ID checks must remain fail-closed rather than releasing Present with
missing or incorrect images.

## Verification

Run `npm test` in `chrome-extension/`. Regression tests cover inactive-tab
ownership, a single serial queue, native numeric jumps, completed-build navigation,
wrong-slide timeouts, denied attachment, cancellation during tab creation, capture
isolation, unchanged WebP quality steps, binary frame limits and the existing
manifest/receipt gate.

For live testing, reload the unpacked extension (approve its new debugger access),
refresh the source deck, pair an existing phone or `verify-presentation.mjs`, then
start Slideshow. Check rich fonts/images, the animated title, the complete ready
acknowledgement, source selection, and absence of state events from the temporary
viewer. Cancel should close it and stop preparation until Retry/Present. Reusing
an unchanged cache must send zero new images. Do not claim real-device or large
deck coverage from unit mocks or the five-slide browser probe.

## Live verification on October 23, 2026

Loaded the unpacked prototype in signed-in Chrome and paired
`verify-presentation.mjs` with the existing deployed backend. All five slides in
the open proposal deck arrived as 800×450 WebP images, totaling 185,540 bytes.
The receiver checked each binary frame, SHA-256, byte length and dimensions, then
acknowledged the complete ordered cache. Native image inspection confirmed that
the animated title was revealed and the Pacifico lettering and image were present.

The extension reused one inactive viewer, with native number + Enter jumps
between captures. Preparation published idle presentation state; the capture
viewer emitted no presentation start. Clicking Slideshow subsequently sent fresh
complete-cache challenges without retransmitting image bytes, released the gate,
and produced `presentation.start` followed by the matching observed slide-2 state.
Escape removed the real presentation iframe. The test pairing was ended afterward.

The extension suite passed 88 tests. This verifies the existing backend protocol
with a simulated phone; physical Android/iOS decoding, skipped slides, complex
last-slide animations and large-deck performance remain unverified.

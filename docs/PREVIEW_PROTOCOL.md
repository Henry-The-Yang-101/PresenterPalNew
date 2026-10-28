# Phone preview synchronization contract (previews.ws.v1)

This replaces the previous HTTP PNG preview contract. The extension, backend, and
mobile in-memory cache implement it. Pairing/approval still use
the existing HTTP endpoints. All preview metadata, requests, receipts, image bytes,
and cache acknowledgements use the authenticated `/v1/ws` connection. There are no
preview HTTP endpoints. Never include credentials or routing fields in preview messages.

## Identity and limits

A deck is identified by `deckId`, each slide by Google's stable `slideId`. Array
order in the manifest is the complete saved deck order (including skipped slides).
Each entry may carry `isSkipped: true` (omitted/false means included in normal
slideshow navigation). The editor reads this from Google's thumbnail viewport
tooltip, including thumbnails materialized by the existing filmstrip hook. Missing
offscreen markers retain their last known status until materialization; the
extension withholds manifests until every slide's status is known. Skip/unskip
updates invalidate the manifest challenge; they never remove a slide from the deck.
The phone's Next Slide preview finds the next non-skipped slide after the observed
current ID, or shows End of presentation when none remains. Galleries retain
original slide numbers, show a Skipped badge, and allow intentional direct jumps.
The current preview and speaker notes still follow the observed ID even when a
skipped slide was explicitly selected. Native next/previous controls continue to
own animation steps and skip behavior.
Do not infer the active slide from the array: use observed `presentation.state`.
A duplicate slide has a new ID but may reuse the same image hash. Deletions remove
IDs from the manifest; reorder changes the array only. The manifest replaces all
previous membership/order for that deck atomically. Speaker notes and animation
steps are not represented. A static preview is the exported slide composition.

`contentHash` is lowercase SHA-256 of the exact WebP bytes. Keep a content-addressed
cache on the phone, scoped to the pairing session and deck. Identical images can
share one cache object. Keep cached objects referenced by the current manifest;
prune unreferenced objects after applying a complete replacement manifest. While
a manifest contains pending entries, retain previous images within the cache budget
so that validation of an unchanged slide does not force an image resend. Do not claim
ready if an image was evicted, corrupt, undecodable, or its dimensions disagree.
Clear caches on session end/expiry; reconnect within the same session may reuse them.

The full WebSocket message limit is 524,288 bytes (512 KiB). Each WebP is at most
523,264 bytes (511 KiB), reserving 1 KiB for its binary header. Dimensions are
1–1600 pixels, normally 800×450 for a 16:9 deck. Decks are limited to 500 slides
and 32 MiB of preview bytes (sum of entries, even for shared hashes). Large decks
fail preparation explicitly; the extension never silently omits slides.

Encoding starts at WebP quality 100, then 95, 90, …, 0 until the image fits.
Quality 100 is not a promise of lossless pixels. If every quality exceeds the
budget, halve dimensions and repeat from 100. Encoding uses the original canvas
at every attempt, not a previously compressed image.

## Manifest and cache handshake

The backend advertises `previews.ws.v1`, `presentation.state`, `presentation.start`,
and `presentation.stop` to the desktop in `connection.ready.capabilities`. Start
and stop are server-to-phone lifecycle events derived from observed state. They
do not gate previews; see the [lifecycle contract](../backend/README.md#presentation-state-and-static-previews).
The desktop publishes:

```json
{"v":1,"type":"previews.manifest","payload":{"deckId":"deck","syncId":"fresh-uuid","manifestHash":"sha256","slides":[{"slideId":"slide-1","contentHash":"sha256-of-webp","width":800,"height":450,"byteLength":12345}]}}
```

The backend adds the pairing `sessionId` when relaying JSON to the recipient.
`syncId` is a fresh unpredictable challenge, changed on edits, reconnect, and the
final Present check. Ignore packets/receipts for older sync IDs. The hash excludes
`syncId`, allowing unchanged caches to survive a fresh challenge.

Compute `manifestHash` as SHA-256 of these exact UTF-8 bytes, with literal LF and
TAB separators, no BOM, and a final LF after every entry:

```text
presenter-previews-v1\n
<deckId>\n
<slideId>\t<contentHash or ->\t<width>\t<height>\t<byteLength>\n
...in manifest order...
```

For an entry with `isSkipped: true`, append the literal TAB plus `skipped`
immediately before that entry's LF (`...<byteLength>\tskipped\n`). Omitted/false
adds no suffix, preserving the original hash for decks without skipped slides.
Skip metadata is included in the manifest hash, independently of the WebP content
hash; cached image bytes can be reused when only skip status changes. Updated
extension, backend and phone builds are required for skipped-slide metadata;
older consumers cannot validate the hash of a manifest containing skipped slides.

IDs contain only ASCII letters, digits, `.`, `_`, `-` (1–160 characters). Numeric
fields use ordinary base-10 integers with no padding. A pending/dirty slide is
`{"slideId":"...","contentHash":null,"width":0,"height":0,"byteLength":0}`;
The server may omit null `contentHash`; treat omission identically to null and
include `-` in its canonical line. Such a manifest can preload its ready entries
but can never be acknowledged as complete. Verify the manifest hash before use.

On every manifest, the phone checks its local cache:

1. If the complete ordered manifest hash matches, and all referenced images are
   still available, validated, and decodable, immediately send `previews.ready`.
   No image bytes need transferring.
2. Otherwise apply the new order/membership and request only the distinct missing
   image hashes. Retain matching images even when slide order/IDs have changed.
3. If only order/membership changed and all images exist, send `previews.ready`
   immediately. If any entry is pending, wait for a newer manifest instead.

```json
{"v":1,"type":"previews.request","payload":{"syncId":"fresh-uuid","manifestHash":"sha256","hashes":["missing-sha256"]}}
```

Send at most one request list per manifest. All hashes must belong to that
manifest, be distinct, and the list must contain at most 500 entries. The desktop
sends one requested image at a time, waiting for a receipt before sending another.

## Binary preview frame

One binary WebSocket message contains:

| Offset | Meaning |
|---|---|
| 0–3 | ASCII `PPW1` |
| 4–7 | Unsigned 32-bit **big-endian** JSON header length |
| 8… | UTF-8 JSON header (1–1016 bytes) |
| after header | Complete raw `image/webp` bytes |

Header (no envelope, routing, or tokens):

```json
{"deckId":"deck","syncId":"fresh-uuid","contentHash":"sha256-of-webp"}
```

Look up dimensions and length in the active manifest. Check bounds, WebP type,
byte length, SHA-256, and decoded dimensions before caching. Do not execute or
fetch anything referenced by image content. A stale packet may be discarded.
The backend validates RIFF chunk boundaries, static VP8/VP8L/VP8X dimensions, and
hashes; it does not fully decode the image. Animated WebP is rejected.

After caching and validating each image, send:

```json
{"v":1,"type":"previews.received","payload":{"syncId":"fresh-uuid","contentHash":"sha256-of-webp"}}
```

Once **every** current manifest entry is ready and the phone has applied its
exact order/membership, send:

```json
{"v":1,"type":"previews.ready","payload":{"syncId":"fresh-uuid","manifestHash":"sha256"}}
```

A receipt acknowledges one image; `previews.ready` acknowledges the entire deck.
Never send ready just because the declared manifest hash equals a saved string:
verify the backing cache still exists. If validation fails, don't acknowledge;
reconnect to start a new check. An incomplete transfer times out after 30 seconds
without progress and blocks presentation with a retry message.

## Editor behavior and Present gate

The extension observes per-slide thumbnail content changes and editor ordering.
It waits at least three seconds after changes and waits for Google to report
Saved to Drive before exporting. The signed-in HTML presentation view supplies
the complete order and saved revision; SVG exports supply image content. Changed
saved revisions revalidate affected slides (conservatively including unobserved
slides), while image hashes suppress
unchanged network transfers. Export/render jobs are serialized and newer edits
invalidate in-progress results. One asynchronous transfer pump per paired tab
publishes partial manifests and drains prepared images independently of those
jobs, including during Google cooldowns. It uses the existing timer and socket,
with one image awaiting acknowledgement; a batch's manifest stays active until
its requested images are acknowledged. Exports may take longer than the
three-second debounce.

SVG hyperlink destinations (`href` and `xlink:href` on SVG `a` elements) are
removed before rasterizing; their visible contents and transforms are preserved.
These links do not supply image pixels. Image/resource references must still be
embedded image data or local fragments; external dependencies, malformed exports,
scripts, and foreign objects fail with a specific reason. The console includes
the failing stage and reason without logging the exported SVG or resource URLs.
SVG downloads have no source-byte cutoff: embedded source images and vector data
can be much larger than the final preview. The existing download/decode timeouts
and SVG validation still apply. The 511 KiB image budget is enforced on encoded
WebP bytes after rendering, with quality reduction and resizing as described
above. The HTML slide catalog has a separate 8 MiB download limit.

While a Presenter Pal pairing session is active, the Slideshow button,
Ctrl/Command+Enter, and recognized presentation menu actions are held in an overlay.
A final check re-reads the saved catalog/revision and editor fingerprints, exports
any invalidated slides, verifies the revision stayed stable, and sends a fresh
manifest challenge after earlier transfers drain. Partial batches and cache
acknowledgements received before final verification cannot release Present.
An unchanged deck reuses its verified exports. Google export
429 responses trigger shared, increasing backoff instead of allowing a stale start.
SVG and catalog downloads share a queue across tabs with at least one second
between request starts; identical concurrent downloads are coalesced. The queue
honors numeric and HTTP-date `Retry-After` values, including waits longer than
two minutes and shorter than the local fallback. Without a valid server wait,
the fallback is 1, 2, 4, 8, 16, 32, then 64 seconds. Both server waits and local
backoff add up to one second of jitter; minimum request spacing still applies.
The overlay shows the remaining cooldown. Eight throttled attempts
or a cooldown exceeding the three-minute preparation wait budget produce an
explicit error with Retry/Cancel. Retry cannot bypass the server's cooldown;
verified exports are retained. These are client safeguards, not a claim about
the unpublished rate limit of Google's browser export endpoints.
After the phone acknowledges that exact
manifest, the editor is sampled once more before releasing the original action.
Errors/offline phones/old phone clients never silently bypass the gate. Cancel
returns to editing. Ending the pairing session restores normal Slides behavior.
Terminal preparation failures replace the spinner with the error and a Retry
button. Retry starts a fresh request/challenge and still requires the phone's
matching complete-cache acknowledgement. Normal preparation keeps the compact
title/spinner appearance. A requested image that cannot be sent also fails after
30 seconds without transfer progress.
Google DOM controls are unofficial and English labels currently identify the save
indicator and menu variants. Direct navigation to a presentation URL, another
browser/tab, or external launch mechanisms are outside this editor gate.

On reconnect the server replays the latest state and manifest, and the desktop
starts a fresh synchronization challenge. The server stores **no image cache**;
the open extension editor supplies missing bytes. A restarted worker regenerates
its cache, then compares hashes with the phone. Binary transfers are never replayed
as navigation commands. `presentation.state` remains independent of this protocol;
exiting/re-entering a slideshow does not discard the editor/phone preview cache.

The phone handles text and binary frames on the same authenticated
socket configured to accept 512 KiB messages, WebP decoding on both Android and iOS, bounded cache storage, manifest
reconciliation, and the three outbound messages above. Shared protocol/controller
tests and native iOS decoding tests cover this implementation. Next Slide and the
three-column Slide Gallery display the validated cache without requiring a
slideshow start. The iOS simulator has also exercised image display and cache
reuse through the deployed relay with synthetic previews; Android device decoding
and display still need validation.

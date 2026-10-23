# Full-slide SVG preview prototype

Branch `custom-svg-renderer` starts at origin/main, independently of the
`screenshot-preview-implementation` prototype. No backend/mobile changes, Google
OAuth, debugger attachment, screenshot API, or SVG export endpoint are used.
The signed-in HTML catalog export is still used for slide order, saved revision,
and notes, and can still be throttled by Google.

## Fidelity checklist

A literal pixel match is impossible after downscaling and lossy WebP encoding.
The target is the same static composition and layout at the existing phone size.
Before implementation the following requirements were identified:

- Identity and freshness: exact slide IDs, full order, skipped/duplicate slides,
  saved revision, late edits and resources, and stale/cancelled jobs.
- Geometry: slide size/aspect ratio/viewBox, user units, nested transforms,
  rotations/reflections, crops, clipping, stacking order and off-page content.
- Background/theme/layout: solid and gradient fills, images, transparency,
  inherited masters/layouts, theme colors and inherited styles.
- Typography: font faces/weights/styles/stretch, variable font settings and glyph
  coverage, shaping, kerning, line breaks, wrapping, alignment, RTL, vertical text,
  spacing, lists, equations, superscripts/subscripts and decorations.
- Vectors: paths, strokes/dashes/joins/markers, groups/use/symbols, gradients,
  patterns, masks, filters/shadows, opacity, blending and paint order.
- Images: signed/authenticated URLs, relative/data/blob URLs, raster and nested SVG
  assets, EXIF orientation, image fit/crop, transparency and load completion.
- Definitions/styles: local and absolute fragment references, inherited/computed
  presentation properties, CSS variables, document-scoped definitions, external
  symbols, font faces and ID collisions.
- Tables/charts/diagrams: reuse Google's rendered paths, labels, grids, groups,
  connectors and linked snapshots rather than reconstructing their layout.
- Video: use the SVG's thumbnail; convert HTML video posters when their SVG
  foreignObject establishes geometry. Never fetch/play a video for a preview.
- Static composition: animation playback and GIF motion are excluded. Reveal the
  known viewer build-animation wrappers without changing authored shape alpha.
- Safety: no scripts/events/navigation in the packaged SVG, no external network
  loads during rasterization, no arbitrary authenticated resource proxy.
- Delivery: unchanged 100,95,90,...,0 WebP ladder, final size fallback, binary frame
  size/hash/manifest/ACK protocol, and final saved-deck verification.
- Lifecycle: one serial renderer, bounded waits/cache, cancellation on edit/end/
  disconnect, no active-tab switching, off-screen iframe cleanup after the batch.

## Implementation

The editor's `svg-previews.js` controller first reads the exact slide's filmstrip
SVG. These are vectors, so the 146-pixel thumbnail viewport does not limit the
output resolution. The authored background path supplies the true slide bounds;
using the rounded thumbnail viewBox would slightly crop/distort the page.
Computed styles are captured before cloning and normal WebP encoding produces
an 800-pixel-wide preview.

When a requested slide has not been materialized, `filmstrip-hook.js` runs in
Slides' MAIN JavaScript world. It locates the filmstrip controller through the
Closure scroll-listener map, then validates the controller, viewport, count and
thumbnail capabilities. It temporarily overrides that controller's `getOffset`
method to supply an expanded **internal render range**. It restores the exact
original descriptor synchronously in `finally`, reconciles the real viewport,
then invokes Google's thumbnail `drawImage()` methods in batches of four.
It waits for Google's completion flag before committing buffered thumbnail SVGs.
No DOM scroll offsets, dimensions, selection, focus or global browser APIs are
patched. The scroll method has been removed.

The MAIN-world bridge supports only render/cancel operations with request IDs;
it exposes no extension APIs, general evaluator or authenticated resource proxy.
Both ends reject messages from other frames/origins. Work is bounded by 8 seconds
and 500 slides, and cancellation stops further batches. Unrecognized internals
fail closed to the existing invisible viewer fallback. A failed hook is attempted
only once per saved revision, so each missing slide does not repeat its timeout.
Fingerprint scans pause during materialization and resume afterward. Cached SVG
clones are bounded by 16 Mi characters of serialized markup and tied to the saved
catalog revision. An uncached/unsupported slide can still use the fallback.

The fallback is one off-screen inert iframe inside the editor with its own ID,
not Google's `punch-present-iframe` audience class. It has a real 1280x720 viewport
for layout, disables autoplay/fullscreen, and is excluded from pairing and
presentation observers. It tries the native slide picker to reuse the loaded
viewer; if that fails it navigates the iframe to the exact slide ID. It closes
on cancellation/disconnect and after 1.5 seconds of inactivity. **The extension
creates no preview tab or browser window.**

`font-capture.js` runs in the MAIN world at `document_start`, before Slides loads
fonts. A constructor proxy forwards the original FontFace call unchanged and
retains the exact source string or a copy of the binary source slice. The native
font instance, loading, registration, subclassing and errors are preserved. It
does not look up a replacement by family name. Only currently registered, loaded
faces are returned, with their current family, weight/style/stretch, Unicode
range, feature/variation settings and metric overrides.

`font-sources.js` reads these sources through a request-ID and origin/frame checked
bridge, using chunks of at most 192 KiB. It validates metadata, chunk length and
completion and cleans up listeners on cancellation/timeout. Native captures are
bounded by 256 records / 32 MiB; the isolated source cache is also bounded by
32 MiB. Oversized or evicted captures can still use the outlined viewer fallback.
The bridge can only return recorded sources and cannot fetch arbitrary URLs.
Binary font sources become data URLs; CSS URL sources are resolved through the
existing asset loader. The exact resources Google supplied are embedded.

The full viewer remains necessary when exact font/image bytes are unavailable.
Fonts loaded before the hook, in an uncovered worker/frame, from local()-only
sources, or no longer retained/readable can still require it. Browser-local
filesystem images are read in the editor's origin with a current-document image
directory check. Captured fonts use a separate reader scope restricted to
`/persistent/docs/fonts/`. Cross-scope and encoded-path traversal is rejected.
Failures use the same invisible fallback.

Both sources clone SVG, resolve presentation styles, flatten known viewer build
wrappers, and embed dependencies. Actual SVG text embeds accessible matching
@font-face rules plus captured sources with font descriptors; outlined text needs
no font file. Nothing is sent until all dependencies have been packaged.

Nested SVG images are recursively packaged. External SVG use references import
and prefix definitions to avoid ID collisions. Local clipping/mask/gradient/glyph
references must resolve. Script/event/navigation and SMIL behavior is stripped;
unsupported HTML or unavailable resources fail visibly rather than yielding a
silently incomplete preview. Video posters in foreignObject are converted to SVG
images. HTML players outside the SVG are accepted only when an SVG image already
represents their rectangle; other video layouts currently fail explicitly.

Only an outstanding preview request on its exact editor port can ask the worker
for resources. Stale requests and other ports cannot use the broker.
The worker fetches only known Google slide-image paths, googleusercontent images,
and public Google Fonts/YouTube thumbnail hosts. Redirects must stay in that set.
Cookies are included only for Google image hosts, never public font/thumbnail hosts
or Presenter Pal. Content scripts do not receive credentials. Large resource bytes
are chunked across extension messages. The 32 MiB LRU bounds retained asset cache,
not source image size: there is no 8 MiB SVG/image cutoff.

Readable image bytes are embedded as data URLs, including nested SVG dependencies
that the packager can resolve. Legacy local files can lose their original MIME
metadata, so common raster signatures (PNG/JPEG/GIF/WebP/BMP/AVIF) are recognized
before accepting an otherwise opaque payload. This is not a guarantee for every
image in every deck: expired/revoked URLs, denied reads, unsupported hosts/formats,
unresolved nested dependencies and missing video posters can still fail. Encoding
bytes as base64 does not grant access to bytes that the browser cannot read.

The packaged SVG is decoded locally as an image and drawn onto a canvas, then
encoded by the existing preview-codec.js. Normal output is 800 pixels wide; tall
slides remain within 1600 pixels high. The 511 KiB image / 512 KiB full frame,
32 MiB phone deck and 500-slide limits remain unchanged.

## Practical limits

This is a prototype against Google's undocumented viewer DOM, not an independent
Google Slides file-format/layout engine. It avoids per-slide export throttling
but still downloads viewer documents and their image dependencies. It does not
promise a universal 1:1 match for every presentation.

- A Google viewer markup change can break extraction or animation flattening.
  Unknown animation structures, motion paths and exit-build final states have
  not all been established; authored transparency on recognized wrappers needs
  representative-deck validation.
- Foreign HTML other than supported posters is rejected. Arbitrary video iframe
  overlays, their exact z-order and missing/private posters need more fixtures.
- External SVG symbols with their own stylesheet scope, nested SVG @import,
  recursive resources, XML entity/doctype declarations, missing definitions,
  inaccessible fonts, and images on
  unapproved hosts fail explicitly. The broker is intentionally not an all-URL
  authenticated download proxy.
- Complex filter/backdrop blending, imported charts, unusual fonts/emoji/RTL,
  rotated/cropped media, skipped slides and custom aspect ratios need further
  live fidelity checks. Preserving their SVG representation is not proof that
  every Google rendering behavior survives SVG-as-image isolation.
- The hook uses undocumented Google internals, including minified field/method
  names checked against the live editor build. A Google update may disable this
  fast path; the capability checks are not a stable API contract. This requires
  maintenance and further representative-deck validation.
- Google/network latency, complex source SVGs, and embedded-viewer fallback loads
  can still dominate runtime. No speed claim should be inferred from unit tests.

## Validation

Automated tests cover dependency embedding and caching, nested resources and
cycles, symbol ID isolation, font embedding/unavailable-font errors, clipping and
references, resource host/path/redirect restrictions, cancellation, spoofed/stale
ports, chunked messages, large sources, aspect ratios and existing phone frames.
Actual browser image decoding and fidelity require live Chrome testing; record
results below separately from these unit checks.

Live Chrome validation on 2026-10-23 used the existing deployed backend and the
`verify-presentation.mjs` simulated phone. The no-tab run materialized all 66
filmstrip SVGs (initially 16 were present). It rendered 65 previews from the
filmstrip and one from the embedded viewer because `docs-Pacifico` had no
accessible font bytes. The first-to-last preview completion interval was 21.846
seconds on this mostly blank/duplicate deck; this is not a benchmark for 66
unique rich slides. All 66 synchronized. The six distinct received WebP images
passed structure/dimension/SHA-256 checks. Enlarged filmstrip text layout was
visually compared with the full-viewer reference, and the custom font/image
fallback produced the same WebP hash as the previous viewer implementation.

During preview preparation the phone saw only audience `idle` states. After sync,
no standalone preview tabs, embedded preview iframe or audience iframe remained.
The editor's selected slide URL stayed the same and the filmstrip scroll position
was restored. Clicking Slideshow then passed the fresh saved-deck/cache check and
started the actual presentation; Escape produced stop/idle. The simulated pairing
was ended after testing. These tests exercise Chrome and a simulated phone, not real
Android/iOS decoding or arbitrary Google Slides documents.

A subsequent JavaScript-hook run started with 15 materialized thumbnails and
rendered all 66 without scrolling. The hook recorded vertical position 109 before
and after, horizontal position 0 before and after; scroll height and selected
slide URL also stayed unchanged. It used 65 filmstrip previews plus the same
custom-font fallback. All six unique WebPs were byte-identical to the previous
no-tab reference, and all 66 were acknowledged. First-to-last preview completion
was 20.161 seconds on this mostly blank/duplicate deck. Native Slideshow and
Escape still produced the expected start/presenting and stop/idle events. No
preview/audience iframe remained after preparation; the simulated pairing was
ended afterward. The final local batching adjustment yields between cached SVG
clones as well as between Google draw calls, avoiding one long cloning task.

The initial exact-font run captured `docs-Pacifico` as a 222-character CSS source
from Google's actual FontFace construction. This advanced the direct filmstrip
path beyond its former missing-font error; the remaining fallback was a local
resource rejected by the then image-only filesystem scope. All 66 previews still
synchronized using the existing fallback. A separate scoped font-cache reader
and missing-MIME raster handling were then added with unit coverage. Final live
verification of that combined path is pending an extension reload: native Chrome
controls repeatedly timed out and browser control was interrupted. Do not treat
the initial capture as proof that Pacifico's final WebP used the filmstrip. A fresh
Chrome editor tab still used that cached earlier reader and the same fallback.

A separate native Chrome fixture verified the final font-capture, source bridge,
SVG packaging and WebP decode path using Pacifico. It exercised a real HTTPS URL
FontFace and a real binary FontFace, verified the captured binary source's SHA-256
against the original 251,232-byte font, embedded both fonts, and displayed the
resulting 800x300 WebP with the expected Pacifico lettering. This proves the
browser font-embedding path, but does not substitute for the pending full Google
Slides filesystem-font reader check. The temporary test pairing/tabs were ended.

Video poster placement and downloadable font embedding have unit coverage but
were not verified against a real video/custom-text-font viewer slide. The raw
SVG stays in the editor/its embedded frame; no new HTTP upload route, WebSocket
message type, server deploy or mobile change is needed. Source resources and
decoded images can temporarily use more memory than retained cache limits.

References: [SVG image resource restrictions](https://developer.mozilla.org/en-US/docs/Web/SVG/Guides/SVG_as_an_image)
and [Chrome extension cross-origin fetch boundaries](https://developer.chrome.com/docs/extensions/develop/concepts/network-requests).

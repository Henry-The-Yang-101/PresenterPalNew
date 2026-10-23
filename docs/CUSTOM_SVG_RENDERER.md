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

When a requested slide has not been materialized, the controller scrolls the
filmstrip through its existing viewport, captures each rendered SVG, then restores
the original scroll position. It never clicks/selects a slide. Fingerprint scans
pause during this pass and resume afterward, so transient recycled nodes do not
look like content edits. A wheel/pointer/key interaction stops the pass and keeps
the user's new scroll position. The pass has a 15-second time budget; cached SVG
clones are bounded by 16 Mi characters of serialized markup and tied to the saved
catalog revision. An uncached/unsupported slide can still use the fallback.

The fallback is one off-screen inert iframe inside the editor with its own ID,
not Google's `punch-present-iframe` audience class. It has a real 1280x720 viewport
for layout, disables autoplay/fullscreen, and is excluded from pairing and
presentation observers. It tries the native slide picker to reuse the loaded
viewer; if that fails it navigates the iframe to the exact slide ID. It closes
on cancellation/disconnect and after 1.5 seconds of inactivity. **The extension
creates no preview tab or browser window.**

The full viewer remains necessary when the filmstrip's font/image bytes are
unavailable. For example, Google can load `docs-Pacifico` programmatically without
exposing a downloadable @font-face rule. Substituting a guessed public font
version would weaken fidelity. The embedded viewer instead supplies Google's
exact glyph outlines. Browser-local filesystem images are read in the editor's
origin with a document-image-directory check; failures use that same fallback.

Both sources clone SVG, resolve presentation styles, flatten known viewer build
wrappers, and embed dependencies. Actual SVG text embeds accessible matching
@font-face rules with weight/style/stretch/unicode ranges; outlined text needs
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
- Filmstrip materialization can briefly move the thumbnail scroll position.
  Google/network latency, complex source SVGs, and embedded-viewer fallback loads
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

Video poster placement and downloadable font embedding have unit coverage but
were not verified against a real video/custom-text-font viewer slide. The raw
SVG stays in the editor/its embedded frame; no new HTTP upload route, WebSocket
message type, server deploy or mobile change is needed. Source resources and
decoded images can temporarily use more memory than retained cache limits.

References: [SVG image resource restrictions](https://developer.mozilla.org/en-US/docs/Web/SVG/Guides/SVG_as_an_image)
and [Chrome extension cross-origin fetch boundaries](https://developer.chrome.com/docs/extensions/develop/concepts/network-requests).

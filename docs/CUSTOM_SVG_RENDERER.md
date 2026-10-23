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
  disconnect, no active-tab switching, muted temporary tabs, cleanup after batch.

## Implementation

`SvgViewer` owns a single inactive ordinary Slides `/present` tab. Each request
navigates that tab to the exact slide ID with an unguessable navigation nonce.
Only its top-frame `presenter-pal-svg-renderer` port can obtain resources or
complete the request. Normal pairing/navigation scripts skip marked viewer tabs;
the worker also rejects pairing ports from those tabs. A stale tab/nonce/frame
cannot request resources. Tabs are muted and close after 1.5 seconds of inactivity.
One global queue serializes viewer jobs; the existing independent transfer pump
continues sending prepared images while rendering runs.

The content script waits for the requested SVG, hidden loading indicator, stable
markup and loaded page fonts. It clones the full viewer SVG, resolves computed
presentation styles, flattens recognized `iN`/`a11y-iN` build wrappers, and embeds
image dependencies. Fonts already outlined by Google need no font file; actual
SVG text embeds matching downloadable @font-face rules and retains their weight,
style, stretch and unicode ranges. Unsupported custom fonts fail explicitly.

Nested SVG images are recursively packaged. External SVG use references import
and prefix definitions to avoid ID collisions. Local clipping/mask/gradient/glyph
references must resolve. Script/event/navigation and SMIL behavior is stripped;
unsupported HTML or unavailable resources fail visibly rather than yielding a
silently incomplete preview. Video posters in foreignObject are converted to SVG
images. HTML players outside the SVG are accepted only when an SVG image already
represents their rectangle; other video layouts currently fail explicitly.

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
- The viewer is navigated once per slide. Loading, background timer throttling,
  Google/network latency and resource size can dominate runtime. No speed claim
  should be inferred from unit tests.

## Validation

Automated tests cover dependency embedding and caching, nested resources and
cycles, symbol ID isolation, font embedding/unavailable-font errors, clipping and
references, resource host/path/redirect restrictions, cancellation, spoofed/stale
ports, chunked messages, large sources, aspect ratios and existing phone frames.
Actual browser image decoding and fidelity require live Chrome testing; record
results below separately from these unit checks.

Live Chrome validation on 2026-10-23 used the existing deployed backend and the
`verify-presentation.mjs` simulated phone. The 66-slide deck synchronized fully;
it contained six distinct WebP images (many duplicate/blank slides). Every
received binary image passed WebP structure, dimension and SHA-256 validation.
The custom-font title and cat image were visually inspected. The title slide's
WebP hash matched the earlier screenshot prototype exactly. This is evidence for
those slides, not 66 distinct rich compositions or real Android/iOS testing.
After the final rerun, clicking Slideshow waited for saved-deck verification
and a fresh phone acknowledgement, then started slide 7 of 66. The simulated
phone observed presentation.start/presenting and presentation.stop/idle after
Escape. The test pairing was ended and no marked viewer tabs remained.

Video poster placement and downloadable font embedding have unit coverage but
were not verified against a real video/custom-text-font viewer slide.

The raw SVG never leaves its temporary viewer. No new HTTP upload route,
WebSocket message type, server deploy or mobile change is needed. The current
prototype reloads the viewer for each slide; it is not a speed optimization over
the screenshot branch. Forced worker/browser termination can leave an orphaned
marked viewer tab; ordinary completion, cancellation, source closure and errors
clean it up. Source resources and decoded images can temporarily use more memory
than the retained LRU cache limit.

References: [SVG image resource restrictions](https://developer.mozilla.org/en-US/docs/Web/SVG/Guides/SVG_as_an_image)
and [Chrome extension cross-origin fetch boundaries](https://developer.chrome.com/docs/extensions/develop/concepts/network-requests).

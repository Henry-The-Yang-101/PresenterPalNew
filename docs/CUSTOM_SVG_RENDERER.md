# Full-slide SVG preview prototype

The custom SVG renderer is integrated on `main`; the earlier screenshot prototype
is preserved on `screenshot-preview-implementation`. No backend/mobile changes, Google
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
  disconnect, and no preview iframe, tab or window.

## Implementation

The editor's `svg-previews.js` controller reads the exact slide's filmstrip
SVG. These are vectors, so the 146-pixel thumbnail viewport does not limit the
output resolution. The authored background path supplies the true slide bounds;
using the rounded thumbnail viewBox would slightly crop/distort the page.
Computed styles are captured before cloning and normal WebP encoding produces
a preview fitted within 1600x1600 pixels without changing its aspect ratio.
Clones are scoped to the exact authored slide group and its ancestor chain,
preserving sibling SVG definitions. This excludes editor-only sibling overlays,
including the grey skipped-slide scrim and Google's `hide_slide.png` marker.
The live editor and deck membership remain unchanged. Authored images still go
through normal resource validation; rejected endpoints are reported without
signed paths, query strings, fragments or credentials.

Before the first preview of each saved revision or replacement pane,
`filmstrip-hook.js` validates completion in Slides' MAIN JavaScript world. An
existing SVG background alone is never sufficient evidence of completion.
It locates the filmstrip controller through the
scroll-listener map's ownership (without depending on its generated property
name), then validates the controller, viewport, count and thumbnail capabilities.
Controller/thumbnail DOM nodes are found through own data references to native
elements, without invoking minified DOM-accessor methods. The controller must
own the exact pane; each thumbnail must own one pane-contained element with a
valid slide ID. This handles the observed `Ba()` accessor being renamed while
`Ba` is reused as the pending SVG fragment. Ambiguous slide-node ownership is
rejected. Attached handlers that fail validation report capability diagnostics;
`CONTROLLER_MISSING` is reserved for a missing pane-owned scroll handler.
The preferred native-event adapter materializes objects through the pane's
registered scroll handler. It verifies the completion registration's source
through both the thumbnail's listener manager and its owned renderer, and calls
the existing `drawImage()` entry point without requiring its exact function body.
For self-committing builds, readiness requires the completion flag, a null owned
pending-SVG field, and attached geometry. Older buffered builds retain their
verified insertion operation: recognizing a buffer does not imply Google will
clear it automatically. The method body, writable fragment and destination
ownership are checked before a completed fragment is committed. Completion and
membership are rechecked after restoring the ordinary viewport bookkeeping.
See the [historical compatibility audit](FILMSTRIP_COMPATIBILITY.md) for the
observed variations and test boundaries.

Fallback build-specific operations live in verified adapters: `w8/lb/oQa` for the legacy
build, `L8/kb/IQa` and `a9/jb/PQa`, plus the structurally verified fallback. Unknown or ambiguous adapters are
rejected before mutation; discovery never probes arbitrary methods. A fully
rendered deck skips range expansion and redraw. Otherwise it temporarily overrides that controller's `getOffset`
method to supply an expanded **internal render range**. It restores the exact
original descriptor synchronously in `finally`, reconciles the real viewport,
then invokes Google's thumbnail `drawImage()` methods in batches of four.
It waits for the adapter's Google completion flag before committing buffered
thumbnail SVGs, then checks unique slide IDs and positive full-slide geometry.
On-demand materialization also checks membership against the saved catalog.
No DOM scroll offsets, dimensions, selection, focus or global browser APIs are
patched. The scroll method has been removed.

For builds that rename only `oQa`/`IQa`, discovery also recognizes the entire
verified commit operation: conditionally insert this thumbnail's buffered
DocumentFragment before its SVG container's first child, then clear the fragment
field. Function source must match that operation exactly, with member names
captured from the body; a substring or a method-name guess is insufficient. Both
fields must be own data properties, the fragment field writable, the container a
`g` inside the thumbnail, and all nodes owned by the same document. Every
materialized thumbnail is revalidated. The known drawing/completion flags remain
mandatory; changed or ambiguous implementations fail before drawing/committing.
Failure logs include bounded method/boolean-field names and short possible commit
bodies for diagnosing an unsupported build; slide contents and asset URLs are
excluded. This fallback handles member renaming, not arbitrary renderer changes.

The MAIN-world bridge supports only render/cancel operations with request IDs;
it exposes no extension APIs, general evaluator or authenticated resource proxy.
Both ends reject messages from other frames/origins. Work is bounded by 8 seconds
and 500 slides, and cancellation stops further batches. Initialization and
viewport reflow retry for up to one second; pane replacement triggers fresh discovery (at most twice
within the same overall deadline). Errors distinguish missing/initializing,
unsupported/ambiguous controllers, changed membership, incomplete geometry and
completion timeouts. Unrecognized internals produce a preparation error during
completion verification. Unsupported hooks are attempted only once per
saved revision and pane, preserving their original error on subsequent requests.
Transient initialization/replacement/timeout errors can be retried; replacing a
pane invalidates cached hook failures. No controller reference survives a job.
Fingerprint scans pause during materialization and resume afterward. Cached SVG
clones are bounded by 16 Mi characters of serialized markup and tied to the saved
catalog revision. An uncached slide can still be read from its live thumbnail; missing or unsupported
slides produce a preparation error.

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
32 MiB. Oversized or evicted captures can make a required custom font unavailable.
The bridge can only return recorded sources and cannot fetch arbitrary URLs.
Binary font sources become data URLs; CSS URL sources are resolved through the
existing asset loader. The exact resources Google supplied are embedded.
Within a CSS `src` list, URLs are ordered alternatives. The packager skips a
failed source and embeds the first readable source, so a missing local
filesystem font does not prevent using Google's exact captured HTTPS fallback.
The source parser keeps commas/parentheses inside quoted URLs intact and removes
machine-dependent `local()` alternatives. Equivalent CSS and captured records
are grouped by family, weight/style/stretch, Unicode range, feature/variation
settings and metric overrides; captured binary data is preferred. Distinct
variants/subsets remain required. Cancellation stops further alternatives, and
an exhausted group reports its font identity and the underlying loading error.
A CSS capture retains a source string, not native font bytes. Refresh Slides
after reloading the extension to install the constructor hook before fonts load.

Capture runs before CSS discovery. Readable CSS is filtered to families used by
the scoped slide SVG. An inaccessible editor/account/extension stylesheet is
skipped instead of being downloaded as a slide dependency. The sole remote CSS
fallback is `https://fonts.googleapis.com/css` or `/css2` with a family query
matching a used family. The SecurityError handler covers CSSOM access only, so
an imported sheet cannot cause its parent to be fetched. Missing required custom
fonts still fail embedding; genuine image/font download errors retain their
dependency type and redacted endpoint. The asset host allowlist is unchanged.

Exact font/image bytes must be readable. Fonts loaded before the hook, in an
uncovered worker/frame, from local()-only sources, or no longer retained/readable
can fail preparation. Browser-local
filesystem images are read in the editor's origin with a current-document image
directory check. Captured fonts use a separate reader scope restricted to
`/persistent/docs/fonts/`. Cross-scope and encoded-path traversal is rejected.
Failures are reported to the preparation UI; there is no viewer fallback.

Live and cached filmstrip sources clone SVG, resolve presentation styles, flatten
known viewer build wrappers, and embed dependencies. Actual SVG text embeds accessible matching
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
encoded by the existing preview-codec.js. Output fits within 1600x1600 pixels:
1600x900 for 16:9, 1600x1200 for 4:3, and 900x1600 for 9:16. These dimensions fit
the existing backend/mobile validators. The 511 KiB image / 512 KiB full frame,
32 MiB phone deck and 500-slide limits remain unchanged.

The serial renderer and single transfer pump continue on completed work and phone
receipts, using one coalesced zero-delay timer per paired tab. The 250 ms periodic
poll is retained for save/debounce deadlines, cooldowns and connection timeouts;
it no longer imposes a four-slides-per-second render ceiling. Requests still wait
for the preceding image's receipt, batches retain their manifest until drained,
and final readiness still requires saved-deck verification and the matching phone
acknowledgement. A pending catalog fetch also supplies notes without a separate
notes-only request. Saves occurring during that fetch retain their later refresh.

The first enabled pairing configuration starts a bounded thumbnail preload,
before the phone is approved and before the first preview request. This overlaps
Google's thumbnail work with pairing, the initial edit debounce and catalog
lookup, instead of waiting until the first missing thumbnail (often around 15).
A quick pairing joins the same startup task before reading a preview; it never
accepts a partially drawn slide to improve throughput. Startup does not retain
unverified revision snapshots. Its completion requests a fresh editor scan.
Only the current editor with an existing session may request that scan.

Startup runs once per pairing session and is cancelled on session end/disconnect.
Later edits retain on-demand materialization and revision-bound caches. If startup
fails or thumbnails are later virtualized again, a missing slide still uses the
existing bounded hook and cache path. Hook logs include their own duration, and
each preview logs source acquisition and render durations, which remain meaningful
when console collection timestamps are batched. Google's thumbnail work is not
eliminated: a slow preload can still delay the first preview. Live startup timing
after extension reload remains to be measured.

## Practical limits

This is a prototype against Google's undocumented viewer DOM, not an independent
Google Slides file-format/layout engine. It avoids per-slide export throttling
but still downloads image and font dependencies. It does not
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
  renderer; the capability checks are not a stable API contract. This requires
  maintenance and further representative-deck validation.
- Google/network latency and complex source SVGs can still dominate runtime. No speed claim should be inferred from unit tests.

## Validation

Automated tests cover dependency embedding and caching, nested resources and
cycles, symbol ID isolation, font embedding/unavailable-font errors, clipping and
references, resource host/path/redirect restrictions, cancellation, spoofed/stale
ports, chunked messages, large sources, aspect ratios and existing phone frames.
Actual browser image decoding and fidelity require live Chrome testing; record
results below separately from these unit checks.

A controlled scheduler simulation compared the previous and updated DeckSync
using 66 slides, six unique image payloads, 40 ms simulated renders, 50 ms network
round trips and 80 ms catalog loads. The complete gated flow took 16,692 ms before
and 3,301 ms after, with one active renderer and six images transferred in each
run. It excludes the initial edit debounce, real SVG/WebP work, Google thumbnail
materialization, physical phone decoding and production networking. This isolates
the removed scheduling delay; it is not a live end-to-end speed estimate.

Live Chrome validation on 2026-10-23 after extension reload used the existing
backend and `verify-presentation.mjs` simulated phone. All 66 slides rendered
through the direct filmstrip path, with no embedded-viewer fallback. The hook
captured Google's exact `docs-Pacifico` CSS source and the scoped filesystem
readers resolved the cat image and font bytes. The received 800x450 cat WebP
visually retained the image and Pacifico lettering. All 66 synchronized; the six
unique WebPs passed format, dimension and SHA-256 checks, totaling 262,978 bytes.
Most slides in this deck are blank/duplicates, so this is not a rich-deck benchmark.

Earlier prototype runs used an invisible full-viewer fallback for this cat/font
slide. That fallback has now been removed. These live results verify the direct
path before fallback removal; automated tests separately check that unavailable
resources now produce an error and never create a preview iframe.

A separate native Chrome fixture exercised HTTPS and binary FontFace sources,
verified captured binary bytes against the original font SHA-256, and rendered
both through packaged SVG into an 800x300 WebP with Pacifico lettering. Native
Slideshow/Escape lifecycle observation also passed in earlier live testing.

Video poster placement has unit coverage but still needs a real Slides video
fixture. These checks use Chrome and a simulated phone, not physical Android/iOS
or arbitrary decks. Raw SVG stays in the editor. No new upload route, WebSocket
message type, server deploy or mobile change is needed. Source resources and
decoded images can temporarily use more memory than retained cache limits.

References: [SVG image resource restrictions](https://developer.mozilla.org/en-US/docs/Web/SVG/Guides/SVG_as_an_image)
and [Chrome extension cross-origin fetch boundaries](https://developer.chrome.com/docs/extensions/develop/concepts/network-requests).

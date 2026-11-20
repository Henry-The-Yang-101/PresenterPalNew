# Filmstrip compatibility audit

Audited on November 20, 2026 against the reachable Git history of the filmstrip
hook, preview packager and their tests, including merged and reverted attempts.
This records changes actually represented in our history. It does not claim to
enumerate every Google Slides build or experiment.

## Adapter history

| Commit(s) | Observed interface or implementation change | Current handling and regression evidence |
| --- | --- | --- |
| `9b91d19` | Original `w8/lb/oQa` controller; `J` means draw-started, while `lb` means completion. Offscreen SVGs require a buffered commit. | Original adapter remains. Native discovery now also supports its buffered commit contract. Legacy and historical-interface tests require completion before insertion. |
| `8189410` | Prewarming during pairing and timing logs; no new Slides interface. | Startup work remains shared and bounded; `svg-previews.test.js` covers joining and cancellation. |
| `1a0f631` | `L8/kb/IQa`; generated listener-map name cannot identify the controller reliably. Added initialization/reflow/replacement handling and saved slide membership checks. | Listener ownership, viewport identity, true completion, saved IDs, geometry, cancellation and exact descriptor restoration remain checked. Both legacy and native suites cover these boundaries. |
| `4f656be` | `IQa` renamed to `KQa`. | Commit discovery uses the verified insertion body rather than a growing list of names. Explicit `KQa` historical-interface fixture passes through the native buffered path. |
| `6c11622`, merge `f3b1494`, `03b3381` | Structural commit discovery overlapped with the temporary `L8/kb/KQa` profile; the redundant named profile was removed. This was our adapter reconciliation, not another Google interface change. | Known adapters remain fallback paths; native discovery selects one commit implementation per owner. Distinct ambiguous commits/controllers are rejected before mutation. |
| `db46c02` | `a9/jb/PQa`; `PQa` commits `Ca` into `V`. | Named fallback retained; native historical fixture verifies `jb`, `Ca/V`, and `PQa` independently of the updater name. |
| `d1051c3` | Updater, completion, drawing fields and commit names changed together. | Structural fallback retained. Native path no longer needs the inherited range-updater wrapper or the exact drawing body; completion is tied to the owned renderer's event source. |
| `d5fb238` | `Ba()` DOM accessor changed; `Ba` could become an SVG buffer instead. Earlier discovery rejected the owner before its structural fallback ran. | All paths use own native element references. Regression fixtures put the node in `yc`, the buffer in `Ba`, and destination in `V`; no DOM accessor is invoked. |
| `fd63248` / main `d4ea3e7` | An additional helper appeared before the draw-start flag in `drawImage()`. | Structural fallback still accepts that verified variation. Native path accepts the drawing entry point without matching its body. Existing finalizer regression and the native historical completion/commit fixture both pass. |
| `898ff7c` / main `dd1c851` | Commit moved out of the thumbnail prototype. The observed build used completion `Ua`, pending fragment `za`, and a read-only null predicate. Native scroll handling materializes offscreen objects but can defer their drawing. | Native path starts unfinished drawings, waits for `Ua` and drained `za`, and verifies geometry and cleanup. Existing complete decks are reused. Predicate and field names are discovered rather than hardcoded. |
| This audit | The first native adapter recognized legacy buffered insertion bodies but only waited for their buffers to clear. That could intercept an older compatible renderer and time out. | Native buffered mode now uses the already verified commit body, revalidates ownership after asynchronous work, and commits only completed drawings. Seven reconstructed buffered interfaces failed before this correction; all pass afterward. Self-committing behavior remains separate. |

`0afbfbe` only removed a redundant timeout test; it introduced no interface
requirement. The current suites retain timeout coverage for the named,
structural, native self-committing, and native buffered paths.

## Related preview errors

These failures shared the “Static SVG preview unavailable” prefix but were not
controller-discovery failures. The adapter changes leave their fixes intact.

| Commit(s) | Failure | Current coverage |
| --- | --- | --- |
| `9fa1f4c`, `8309554` | Rich slides depend on exact FontFace sources and browser-local font/image URLs. | Font capture/source bridge, scoped filesystem readers, cancellation and revision/pane snapshot tests. |
| `e25641a` | Skipped-slide decorations included an editor-only `ssl.gstatic.com` image. | Snapshot only the authored slide group, its ancestors and definitions. Tests preserve authored images and exclude the skipped marker. |
| `c9fd28c` | Unreadable editor/account CSS from `www.gstatic.com` was incorrectly treated as a required font dependency. | Only relevant Google Fonts stylesheets may be downloaded. Tests exclude unrelated CSS while preserving errors for genuinely required blocked resources. |
| `7206522` | A stale filesystem font URL failed even when exact captured bytes or an equivalent HTTPS source existed. | Try exact source alternatives per full face identity; preserve weight/style/subset/metrics and cancellation. Tests cover captured bytes, broken local sources and exact HTTPS fallback. |
| `13bb87b` | SVG hyperlink destinations were mistaken for image resources. | Link navigation attributes are removed while visible content and transforms remain. Resource validation still applies to real images. |

The direct-filmstrip transition (`2510825`, `9b91d19`, `9a478ad`) ultimately
removed the invisible viewer fallback in `9a478ad`. No Google `getThumbnail`
API or viewer fallback is introduced by this audit.

## Verification boundaries

- `chrome-extension/tests/filmstrip-hook.test.js` retains the named and structural
  adapters' lifecycle, ownership, ambiguity, geometry and completion regressions.
- `chrome-extension/tests/filmstrip-native.test.js` reconstructs eight recorded
  interface variations on the native path, plus negative tests for pending SVGs,
  unrelated event sources, changed commit implementations, foreign destinations,
  cancellation and post-restoration readiness. The fixtures use recorded names
  and contracts; they are not archived, executable Google application bundles.
- The other extension suites cover font/resource packaging and the revision-aware
  materialization bridge. A passing adapter cannot make an unavailable genuine
  slide resource readable.
- The preceding live test exercised a fresh November 20 Slides tab: 66 thumbnails
  in 287 ms with completion, drained buffers, unchanged scroll/selection and the
  viewport restored. Historical Google builds cannot be rerun from this repository.
  This audit's legacy compatibility evidence is from reconstructed regression tests.
- Remaining private dependencies include the scroll listener map structure,
  `getOffset`, `getHeight`, `thumbnails`, viewport `J/R/F` conventions,
  `drawImage`, the completion callback contract and the pending-buffer predicate
  or insertion body. Future changes to these can still require an adapter update.

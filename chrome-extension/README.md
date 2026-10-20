# Presenter Pal Chrome extension

Load this directory as an unpacked extension at `chrome://extensions` (enable
Developer mode, then choose **Load unpacked**). Refresh an open Google Slides
presentation after loading or reloading the extension.

The toolbar/dialog runs in the top-level editor. A separate content script runs
in matching Slides frames to observe and control the active slideshow, even with
the pairing dialog closed. Google-specific selectors and export URLs are isolated
in `scripts/slides-adapter.js`.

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

The background service worker owns one session per Slides tab and sends an
application heartbeat every 20 seconds. Closing the dialog keeps the connection
alive; reopening it or refreshing Slides reuses the session. Transient socket
failures retry with the same credential, backing off to 10 seconds, for up to five
minutes. Reconnect reconciles approval and pending requests from server events.
Expired/revoked sessions offer **Create new code**. **End session** revokes the
pair and code. Closing the Slides tab attempts to end its session; a network
failure leaves server expiry to clean it up.

The extension requests `storage`, the backend HTTPS host, `docs.google.com`, and
Google's `*.googleusercontent.com` export-download hosts. Google host access lets
the worker follow the signed-in export redirect; Google cookies are used only by
the browser and are never sent to Presenter Pal. There is no Google OAuth flow.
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

The editor watches slide content and waits three seconds after changes plus Google's
Saved to Drive status. The signed-in HTML presentation view supplies the full saved
slide order and revision; SVG export supplies self-contained images without moving
the editor or audience. Images are WebP, normally 800 pixels wide, starting at
quality 100 and reducing by five until they fit the 511 KiB image budget. A final
resize fallback handles pathological inputs. The complete binary WebSocket message
fits 512 KiB, including its metadata header. Quality 100 is still a lossy setting.

The extension publishes a manifest of stable slide IDs, ordered membership, sizes,
and image hashes. The phone requests only missing content hashes, so rearranging,
duplicating, or deleting slides does not resend unchanged images. Jobs are serial,
with one image awaiting a phone receipt at a time. The worker holds at most 32 MiB
of preview bytes per tab; decks beyond 500 slides or that budget fail explicitly.
The backend relays bytes without an image cache or preview HTTP routes.

While a pairing session exists, the Slideshow button and recognized presentation
shortcuts/menu actions wait behind a synchronization overlay. The extension checks
the saved catalog/revision and editor fingerprints, refreshes invalidated exports,
then verifies the saved revision stayed stable and sends a fresh
cache challenge. Only the phone's acknowledgement of the exact complete manifest
releases Present. Cancel returns to editing; ending pairing restores ordinary
Slides behavior. Old phone apps cannot acknowledge this contract and will be
blocked until updated. See [the phone contract](../docs/PREVIEW_PROTOCOL.md).

The phone app is deliberately unchanged. Native WebP decoding and the manifest/
receipt handshake must be added there. This editor gate does not intercept direct
navigation to presentation URLs, another tab/browser, or external launch mechanisms.
Presenter-view windows do not automatically inherit this tab's pairing. English
save/menu labels and Google's unofficial DOM/export endpoints may change; large
virtualized decks and restricted exports need broader live validation. Static
previews do not reproduce animation steps, video, or GIF playback.

## Verification

No dependencies need to be installed. Run protocol/lifecycle tests with Node:

```sh
node --test chrome-extension/tests/*.test.js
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

### Earlier PNG/HTTP verification on October 20, 2026

This section records the previous transport implementation, now replaced by the
WebSocket protocol above.

Tested the unpacked extension in the existing signed-in five-slide Google Slides
tab against a local Ktor backend and simulated phone, with the dialog closed:

- Phone Previous moved slide 5 → 4; desktop Right moved 4 → 5. Both delivered
  `presentation.state` with observed IDs and increasing sequences.
- Numeric keyboard navigation jumped to slide 1. Phone Next revealed its
  animation while reporting slide 1; desktop Left undid the build and also
  reported slide 1. A subsequent Right advanced to slide 2.
- Current and neighboring previews downloaded with HTTP 200. Slide 2 was
  prefetched while the audience remained on slide 1. The rich fifth slide
  retained the imported image and Pacifico lettering at 800 × 450 (139,126 PNG
  bytes for this sample).
- Phone reconnect replayed the current state and cached preview metadata, then
  received a fresh observation. Escape sent `mode: "idle"` and cleared server
  previews. No navigation command was replayed.

Production deployment and rendering in the real phone app were not tested.
The temporary localhost endpoint/host permission used for this test were removed.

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

# Presenter Pal Chrome extension

Load this directory as an unpacked extension at `chrome://extensions` (enable
Developer mode, then choose **Load unpacked**). Refresh an open Google Slides
presentation after loading or reloading the extension.

The manifest runs `scripts/inject-button.js` only on
`https://docs.google.com/presentation/*`. That script places the toolbar button
immediately before Slides' History button and imports `scripts/dialog.js` for
the modal dialog. Their styles are kept in `styles/`.

## Pairing

Requires Chrome 116+. Open the Presenter Pal toolbar button to create a temporary
session at `https://presenter-pal.duckdns.org`. The four-digit code appears after
the desktop WebSocket authenticates. Enter it on the phone, compare the matching
phrase on both devices, and approve the request here. A request alone does not
authorize a phone. The dialog distinguishes an approved phone from a connected
phone. While the dialog is open, approved-phone `slide.next` and `slide.previous`
events show a three-second “Next slide” or “Previous slide” toast. This verifies
relay delivery; it does not navigate Google Slides or implement pointer commands.
The earlier `slides.next` and `slides.prev` event names are also understood.
Toasts are transient: opening a dialog does not replay earlier commands.

The background service worker owns one session per Slides tab and sends an
application heartbeat every 20 seconds. Closing the dialog keeps the connection
alive; reopening it or refreshing Slides reuses the session. Transient socket
failures retry with the same credential, backing off to 10 seconds, for up to five
minutes. Reconnect reconciles approval and pending requests from server events.
Expired/revoked sessions offer **Create new code**. **End session** revokes the
pair and code. Closing the Slides tab attempts to end its session; a network
failure leaves server expiry to clean it up.

The only additional permissions are `storage` and access to the backend's exact
HTTPS host. Tokens are kept in trusted `chrome.storage.session`, unavailable to
content scripts, and never appear in the page DOM or content-script messages.
Restarting Chrome, reloading the extension, or restarting the backend requires
pairing again. Only the dialog module is web-accessible; connection modules stay
private to the worker. Backend location/timing constants are in
`scripts/connection.js` and follow the backend's current protocol/defaults.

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

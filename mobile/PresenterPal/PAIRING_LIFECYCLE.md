# Mobile pairing and lifecycle

The mobile app pairs with `https://presenter-pal.duckdns.org`. Fresh installations
start with a four-digit code prompt. A pairing request returns a pending phone
credential and a matching phrase; authentication alone does not open the widget
UI. The presenter compares the phrase and approves the phone in the Chrome
extension. Only server-confirmed approval opens the existing UI.

## Agreed behavior

- Preserve pairing through screen locking and switching apps; reconnect on return.
- Keep the existing UI visible during connection loss, with a connection notice.
- Save the phone credential and try to resume after a full app restart.
- Prevent automatic screen locking while the paired app is visible. Manual
  locking, switching apps, and normal system interruptions still work.

The app closes its socket and stops heartbeat/retry work when its lifecycle moves
below `STARTED`. Returning to the foreground authenticates a new socket with the
same token. It does not start another HTTP pairing request or need desktop approval
again if the backend still considers that token approved. This follows the shared
[Compose lifecycle mapping](https://kotlinlang.org/docs/multiplatform/compose-lifecycle.html).

Approval opens the widget UI but does not mean a slideshow has started. The line
below **Connected to desktop** shows **presentation started** or **presentation
not started**, based on approved `presentation.start`, `presentation.stop`, and
`presentation.state` events. The matching lifecycle/state pair shares a sequence;
the state must still be accepted after its lifecycle event. A reconnect clears
the old status, then restores it from the server's latest state snapshot. Stale
events cannot revive a stopped run or stop a newer run. Fullscreen changes alone
do not change this status.

The current backend allows five minutes to reconnect after either device
disconnects and a maximum approved session lifetime of four hours. Those are
server limits, not guarantees that a phone can remain paired indefinitely in the
background. The phone has a five-minute automatic retry window per outage; after
that it keeps the credential and offers manual retry or local forgetting. The
server decides whether the session is still valid.

## Scenario map

| Scenario | Mobile behavior | Backend / desktop consequence |
| --- | --- | --- |
| First open, no saved token | Show code entry; preserve leading zeros; require exactly four ASCII digits. | No request until Connect is pressed. |
| Repeated Connect presses | Disable submission while pairing is underway. | One in-flight request per phone UI. |
| Invalid or expired code | Remain on code entry with a useful error. | Extension may need to create a new code. |
| No network / server unavailable during submission | Show an error and allow retry. | If the server accepted a request but its response was lost, that pending request expires on the server. |
| Pairing rate limit | Explain that the user should wait a minute and retry. | Server's rate limit still applies. |
| Socket authenticated, approval pending | Show the matching phrase and desktop-approval instructions. | Pending phone cannot control the presentation. |
| Desktop rejects the phone | Clear its saved credential and return to code entry. | That phone token is revoked. |
| Pending request expires | Clear its saved credential and explain approval timed out. | Requests last at most five minutes, capped by code expiry. |
| Cancel while approval is pending | Close the socket, forget the phone token locally, and return to code entry. | Backend has no pending-phone cancellation endpoint; the desktop can reject the request, or it expires. |
| Lock phone / switch apps while paired | Pause socket work, keep pairing and the existing UI state; reconnect on return. | Desktop sees the approved phone go offline; reconnect grace starts. |
| Background while approval is pending | Keep the pending token and phrase; authenticate again on return. | Desktop can approve while the phone is away. |
| Desktop approves while the phone is away | Trust `connection.ready` on return to reconcile approval; open the UI if approved. | Existing token becomes approved. Old pending expiry alone must not discard an approved token. |
| Background before the pairing HTTP response arrives | Cancel that in-flight operation; remain at code entry on return if no credential was received. | A response lost during suspension may leave a temporary pending request until expiry. |
| Brief notification shade, Control Center, permission dialog, or call interruption | A pause alone keeps the connection if the app remains started; a full stop pauses it. | A short system overlay need not force re-pairing. |
| Return after reconnect grace expires | Authenticate the saved token; on server rejection, clear it and show code entry. | Reconnecting one peer does not extend the other peer's deadline. |
| Wi-Fi/cellular transition or connection loss while presenting | Keep widget UI visible, clear connected status, and reconnect with exponential backoff (1–10 seconds). | No new pairing request is sent. |
| Server stops acknowledging heartbeats | Treat the socket as unhealthy and reconnect. | Application heartbeats run every 20 seconds in the foreground. |
| Desktop socket drops while phone is connected | Keep UI visible and show a desktop-disconnected notice. | Phone socket stays authenticated; desktop must reconnect before the server's grace expires. |
| Extension ends the session | Clear credential and return to code entry. | Backend revokes both tokens. |
| Backend restarts / session expires | Clear credential after `session.ended` or rejected authentication; require a new code. | Backend session state is in memory. |
| Force quit, app crash, or OS kills the process | Keep the locally saved token. On next launch, show reconnecting until a fresh server response confirms approval. | No reliable termination callback is assumed; server grace still applies. |
| Device reboot | Try to resume after unlock when the local file is available. | Token usually expires if the device stays absent beyond server grace. |
| App rotation / view recreation | ViewModel retains pairing; saveable harness selection preserves widget and size where platform restoration applies. | No duplicate socket should remain; recovery closes the old socket before authenticating a new one. |
| Cold launch with a saved approved flag | Do not open the widget UI until the backend authenticates the new socket as approved. | Local saved data never grants authorization. |
| Temporary `already_connected` during reconnection | Retry after the previous connection finishes closing. | Do not discard an otherwise-valid token solely for this race. |
| Local file write fails | Keep the current in-memory connection, but warn that app restart may require re-pairing. | Restart recovery requires a successful file write. |
| Saved storage is corrupt or unreadable | Discard unreadable local data and start at code entry. | Old remote pair, if any, expires normally. |
| End session from approved UI | Use the phone token in HTTP DELETE, then clear storage and return to code entry. | Session and both credentials are revoked. |
| End session cannot reach backend | Keep credential/UI and show recovery actions; do not pretend remote termination succeeded. | User can reconnect and retry, end from Chrome, or forget locally. |
| Forget pairing during an outage | Remove local credential and return to code entry; explain that desktop session may remain. | This is local forgetting, not remote termination. |
| App uninstall / reinstall | Removing the app's data deletes the local credential file; a fresh install shows code entry. | Old remote pair expires normally. |

## Credentials and scope

The phone token is sent in the first WebSocket authentication message, not in
every heartbeat. Protected HTTP termination sends it as a bearer credential.
Tokens never enter visible UI, URLs, or logs. Both platforms store the credential
as plain JSON in an app-private file, using atomic writes. iOS uses Application
Support and excludes the file from backups; Android uses its no-backup directory.
No Keychain or Keystore is used. Pairing is temporary; credentials are cleared on
known rejection, expiry, or successful termination.

The buttons below speaker notes send `{"v":1,"type":"slide.next"}` or
`{"v":1,"type":"slide.previous"}` on the approved phone's current WebSocket.
They are disabled unless the foreground phone is approved, authenticated, and
the desktop is connected. Taps are never queued or replayed after suspension or
network loss. Delivery failures appear in the connection notice.

The extension invokes Google's native Next/Previous controls and observes the
resulting slide state, including animation steps that retain the same slide.
Speaker notes remain sample text. No background service or lock-screen controls
are added. Preview cache synchronization runs over this same socket and must
complete before the normal editor Slideshow action is released.

# Presenter Pal backend

Kotlin/Ktor 3.6.0 backend for temporary desktop/phone pairing and authenticated
WebSocket connections. The phone can relay `slide.next` / `slide.previous` to the
extension; the extension controls the native Google Slides player and publishes
observed slide state and static previews. Phone preview rendering is separate
work. Previews remain in bounded memory and expire with their paired session.

## Run and test

Use a Java 21 JDK. From this directory:

```sh
bash ./gradlew run
bash ./gradlew test
bash ./gradlew build
```

The local server listens on port 8080. `GET /` is a health check. Use
`http://localhost:8080` and `ws://localhost:8080/v1/ws` for desktop development.
A physical phone must use the reachable development machine address instead of
`localhost`; local networking/TLS settings will need to be configured in that
client. Public deployment requires **HTTPS/WSS**, a proxy that supports WebSocket
upgrades, and an idle timeout above the heartbeat interval. See
[`deploy/README.md`](deploy/README.md) for the Caddy/systemd deployment and remote
update command. Do not expose unencrypted credentials over the internet.

## Connection configuration

Edit [`src/main/resources/application.yaml`](src/main/resources/application.yaml)
under `presenterpal.connection` and restart the backend. Settings are validated at
startup; missing required settings, non-positive, invalid, or overflowing values fail startup.
Session capacity cannot exceed the 10,000 possible four-digit codes.

| Setting | Default |
| --- | --- |
| `session.codeLifetimeSeconds` | 600 (10 minutes) |
| `session.requestLifetimeSeconds` | 300 (5 minutes, capped by code expiry) |
| `session.reconnectGraceSeconds` | 300 (5 minutes) |
| `session.sessionLifetimeSeconds` | 14400 (4 hours) |
| `rateLimits.windowSeconds` | 60 |
| `rateLimits.sessionCreationsPerIp` | 40 per window |
| `rateLimits.pairingAttemptsPerIp` | 80 per window |
| `rateLimits.pairingAttemptsPerCode` | 20 per window |
| `rateLimits.websocketConnectionsPerIp` | 120 per window |

The same section configures maximum sessions, pending requests, device-label
length, outbound queue capacity, tracked rate-limit keys, authentication/ping/pong
timeouts, maximum HTTP body and WebSocket frame sizes, and cleanup frequency.
Values below describe the bundled defaults. Changing the rate-limit window also
updates HTTP `Retry-After` headers. The maximum five pending requests is a capacity
limit, separate from the rate of pairing attempts.

## Pairing flow

1. Extension creates a session via `POST /v1/sessions` and displays the code.
2. Extension opens `/v1/ws` and authenticates with its desktop token.
3. Phone submits the code and device label via `POST /v1/pairing-requests`.
4. Phone opens `/v1/ws` with its pending phone token. It cannot control the
   presentation. Desktop receives the pairing request over its existing socket.
5. Both devices display the matching phrase. The presenter compares the phrase,
   then approves or rejects the request on desktop. Labels are user-supplied;
   labels alone do not verify identity.
6. Approval activates the existing phone token, consumes the code, and rejects
   all competing requests. **No second socket or new phone token is needed.**
7. Either approved participant can end the session. Disconnects permit a short
   reconnect using the same token; clients handle reconnect attempts themselves.

Four digits identify a pending session, not permission to control it. Only
desktop approval activates the phone. Each presentation requires fresh pairing.

## HTTP API

All request bodies use `Content-Type: application/json`. Timestamps are Unix
epoch **milliseconds**. Credential-bearing responses use `Cache-Control: no-store`.
Keep tokens in trusted client state and out of URLs, logs, and page DOM.

### Create a session

`POST /v1/sessions` — no body or account required. Returns **201**:

```json
{
  "sessionId": "<session-id>",
  "desktopToken": "<random-desktop-credential>",
  "code": "0042",
  "codeExpiresAt": 1790950000000,
  "sessionExpiresAt": 1790963800000
}
```

The code is a string; preserve leading zeros. The session ID is not a credential.

### Request pairing

`POST /v1/pairing-requests`:

```json
{"code":"0042","deviceLabel":"Henry's phone"}
```

Returns **202**:

```json
{
  "sessionId": "<session-id>",
  "requestId": "<request-id>",
  "phoneToken": "<random-pending-phone-credential>",
  "matchingPhrase": "maple-river-cloud",
  "expiresAt": 1790950000000
}
```

Labels must contain 1–80 printable characters after trimming. A successful
response means approval is pending, not that pairing has completed.

### Approve or reject

`POST /v1/sessions/{sessionId}/pairing-requests/{requestId}/decision`

```http
Authorization: Bearer <desktopToken>
Content-Type: application/json
```

```json
{"approved":true}
```

Use `false` to reject. Returns **204**. The desktop must have an active authenticated
socket. Decisions are atomic: only one competing phone can be approved. Rejection
revokes that phone's token but leaves the code available until its original expiry.
The presenter can create a new session when a code expires; regeneration is not
implemented.

### End the session

`DELETE /v1/sessions/{sessionId}` with `Authorization: Bearer <desktopToken>` or
the approved phone token. Returns **204**, revokes every credential in that
session, and closes its sockets. Pending phones cannot end sessions.

### Errors and limits

Errors have a JSON body such as:

```json
{"error":"invalid_code","message":"Code is invalid or expired"}
```

| Status | Meaning |
| --- | --- |
| 400 | Malformed JSON or invalid device label |
| 401 | Missing, invalid, revoked, or expired credential |
| 403 | Wrong session/role or unapproved phone |
| 404 | Invalid/expired code or unavailable pairing request |
| 409 | Desktop offline when deciding |
| 413 | HTTP request body exceeds 8 KiB |
| 429 | Rate limit or pending request capacity reached |
| 503 | Backend session capacity reached |

Default limits: 40 session creations/minute/IP, 80 pairing attempts/minute/IP,
20 pairing attempts/minute/code, and 120 WebSocket upgrades/minute/IP. Rate-limit
responses include `Retry-After: 60` (pending-request-capacity errors are separate).
Counters use fixed one-minute windows. Maximum 1,000 sessions and 5 pending
requests/session. Rate limiter memory is also bounded.

IP limits use the immediate network peer by default. Set
`rateLimits.trustLoopbackProxy: true` only when binding the backend to loopback
behind a local proxy that overwrites `X-Real-IP`. In that mode a numeric client IP
from that header is accepted only from a loopback peer; remote peers cannot select
their own rate-limit identity. The deployment config enables this for Caddy.
The optional proxy-trust setting defaults to false when absent. Tune limits for
shared classroom networks.

## WebSocket protocol

Connect to `/v1/ws`. Within **five seconds**, send this first text frame:

```json
{"v":1,"type":"authenticate","payload":{"token":"<desktopToken-or-phoneToken>"}}
```

The token determines session, role, and pending/approved status. Clients cannot
choose a role or room. Only one live socket per credential is allowed. Connecting
twice yields `already_connected`; wait for the old socket to disconnect before
retrying. Do not pass credentials in query parameters. The old unrestricted
`/ws/{roomCode}` endpoint has been removed.

Server frames have this envelope:

```json
{
  "type": "connection.ready",
  "payload": {
    "sessionId": "<session-id>",
    "role": "phone",
    "state": "pending"
  },
  "v": 1
}
```

`connection.ready` means authenticated, not necessarily approved. State is
`waiting` for an unpaired desktop, `pending` for an unapproved phone, or `approved`
for either participant after pairing. Consumers should dispatch by `type`; JSON
property ordering is irrelevant. Optional payload fields are omitted when absent.

| Server type | Payload / behavior |
| --- | --- |
| `connection.ready` | `sessionId`, `role`, `state`. Desktop capabilities include `presentation.state`, `presentation.start`, `presentation.stop`, `previews.ws.v1`, `notes.v1`, `pointer.v1`, `pen.v1`, `pen.color.v1`. |
| `pairing.requested` | Desktop only: `sessionId`, `requestId`, `deviceLabel`, `matchingPhrase` |
| `pairing.approved` | Both participants: `sessionId`, `requestId`, `state: "approved"` |
| `pairing.rejected` | Desktop and affected pending phone: `sessionId`, `requestId`; pending socket closes |
| `pairing.expired` | Same recipients as rejection; pending socket closes |
| `peer.status` | Approved participant availability: `sessionId`, `peerConnected`; desktop initially receives `false` |
| `heartbeat.ack` | `sessionId` |
| `slide.next`, `slide.previous` | Approved phone → paired desktop only: `sessionId` |
| `pointer.update` | Approved phone → paired desktop only: `sessionId`, `x`, `y`, `color`, `size`. Perishable; see [Pointer updates](#pointer-updates) |
| `pen.update`, `pen.stop`, `pen.erase` | Approved phone → paired desktop on the current slide. See [Pen commands](#pen-commands). |
| `presentation.start`, `presentation.stop` | Approved phone only: server-derived lifecycle event with `sessionId`, `instanceId`, `seq`, `deckId`; followed by `presentation.state` |
| `notes.update` | Desktop → approved phone: `sessionId`, `deckId`, `notes` (`slideId`, `text` per slide, saved order). Latest is replayed when the phone connects |
| `command.error` | Sending phone only: `sessionId`, `error`, `reason`; socket stays open |
| `session.ended` | `sessionId`, `reason`; socket closes |
| `connection.error` | `error`, `reason`; socket closes with policy violation (1008) |

On desktop reconnect, still-pending requests are replayed after `connection.ready`.
Approved peers receive current availability, not a replay of old pairing events.
A phone approved while disconnected sees `state: "approved"` when it connects.

After authentication, send an application heartbeat every **20 seconds**:

```json
{"v":1,"type":"heartbeat"}
```

Both pending and approved clients can exchange heartbeats. The server also uses
WebSocket protocol pings every 15 seconds with a 15-second timeout. Application
heartbeats produce visible messages for the Chrome service worker; protocol
ping/pong frames alone should not be relied on for extension lifetime management.

### Slide commands and validation

After desktop approval, send either of these on the phone's existing socket:

```json
{"v":1,"type":"slide.next"}
{"v":1,"type":"slide.previous"}
```

These commands have no payload. `ClientProtocol.kt` is the explicit application
allowlist: it accepts `authenticate`, `heartbeat`, `slide.next`, `slide.previous`,
phone `pointer.update` and `pen.*`, and desktop `presentation.state`
and validates each message's shape/version before dispatch. Ktor handles WebSocket
transport; it does not define Presenter Pal's message types or permissions.
The earlier `slides.next` and `slides.prev` names remain accepted as aliases;
relayed desktop events always use `slide.next` and `slide.previous`.
Malformed JSON, binary data, unknown fields/types, unsupported versions, repeated
authentication, and extra payloads on slide commands are rejected with
`connection.error`, then the socket closes with code 1008.

### Pointer updates

While the phone's laser is on, it repeats this on its existing socket (every 200 ms):

```json
{"v":1,"type":"pointer.update","payload":{"x":0.5,"y":0.5,"color":"#EA4D47","size":22}}
```

`x` and `y` are fractions of the slide in `[0, 1]` (`0,0` is the top-left corner) and
`color` is `#RRGGBB`. `size` is the dot's diameter in CSS pixels, an integer from 8 to 64;
it is optional and defaults to 22 for phones that predate the size control. Anything else, or extra fields, is rejected like any other
malformed message. The desktop receives the same payload with `sessionId` added.

There is no "off" message. The desktop hides the dot after 500 ms without an update,
so turning the laser off, leaving the widget, losing the connection and closing the
app all behave the same way. Updates are never stored or replayed.

Unlike slide commands, pointer updates are best-effort: if the desktop is offline,
`SessionStore.relayPointer` drops the update silently instead of returning
`desktop_offline`. They also travel on their own queue per connection that keeps only
the newest update, so a stream of them (the phone sends up to about 30 a second) can
never fill the queue that slide commands use, and a full queue closes a connection.
Queued messages are always sent before a pointer update. Authorization is the same as
for slide commands.

### Pen commands

On a backend advertising `pen.v1`, the desktop can include `penSupported: true`
in a presenting state with a slide ID. The phone uses that observation to send:

```json
{"v":1,"type":"pen.update","payload":{"instanceId":"run","slideId":"slide","x":0.5,"y":0.5,"strokeId":"stroke-1"}}
{"v":1,"type":"pen.stop","payload":{"instanceId":"run","slideId":"slide"}}
{"v":1,"type":"pen.erase","payload":{"instanceId":"run","slideId":"slide"}}
```

An update without a stroke ID moves the cursor with the pen lifted. Use a fresh
stroke ID for each press. Coordinates are fractions of the visible slide and
the desktop receives the same fields with `sessionId` added. Commands are
transient and only forwarded for the current pen-capable slideshow and slide.
Dropped movement is superseded by the next sample. A lost stop falls back to the
desktop timeout. Erase failures at the relay return `command.error` with
`stale_pen_target` or `pen_unavailable`.

When the backend advertises `pen.color.v1`, a color-capable desktop also sets
`penColorSupported: true` in the presenting state. The phone can then add a
`color` in `#RRGGBB` format to each `pen.update`. An omitted color uses the
desktop's default ink color.

### Slide navigation commands

`SessionStore.relaySlide` rechecks the active socket, credential, approval, and
session lifetime for every command. Only the approved phone can send slide
commands; pending phones receive `pairing_pending` and desktop senders receive
`forbidden`. The backend selects the recipient from its own session state and
builds a canonical event; clients cannot specify a role, session, or recipient.
The paired desktop receives:

```json
{"v":1,"type":"slide.next","payload":{"sessionId":"<session-id>"}}
```

`slide.previous` has the same envelope with its own type. Other sessions and the
sending phone do not receive these events. No token is included in relayed data.
If the desktop is disconnected, the phone receives `command.error` with
`desktop_offline`. If its bounded outbound queue cannot accept the command,
the phone receives `desktop_busy` and the slow desktop is disconnected. These
temporary delivery failures leave the phone's authenticated socket open.

Commands are best effort, ordered on each active socket, and never saved or
replayed after reconnect. Enqueueing does not prove that Slides executed the
command; there is no execution acknowledgement or automatic command retry.

### Presentation state and static previews

Only the currently authenticated desktop of an approved pair can send:

```json
{"v":1,"type":"presentation.state","payload":{"instanceId":"run-uuid","seq":42,"mode":"presenting","deckId":"google-deck-id","slideId":"google-slide-id","slideNumber":5,"slideCount":12}}
```

The backend derives the recipient from that socket's session and relays the same
fields with server-owned `sessionId` added. It stores the latest state for phone
reconnect. `seq` must be a positive JavaScript-safe integer; older/equal sequences
within one instance are ignored. IDs allow 1–160 ASCII letters, digits, `_`, `-`,
and `.`. Optional slide fields are omitted when unknown. `mode: "idle"` has no
slide fields. Preview caches belong to the editor deck and survive slideshow runs. Use
`peer.status` alongside the last observation to distinguish a disconnected desktop.

The backend derives lifecycle messages from accepted observations. Entering
`presenting` (or observing a new `instanceId` already presenting) sends these two
text frames in order, without waiting for preview work:

```json
{"v":1,"type":"presentation.start","payload":{"sessionId":"pair-id","instanceId":"run-uuid","seq":42,"deckId":"google-deck-id"}}
{"v":1,"type":"presentation.state","payload":{"sessionId":"pair-id","instanceId":"run-uuid","seq":42,"mode":"presenting","deckId":"google-deck-id","slideId":"google-slide-id","slideNumber":5,"slideCount":12}}
```

Transitioning from `presenting` to `idle` sends `presentation.stop` with the same
lifecycle fields, immediately followed by the idle `presentation.state`. A
lifecycle event and its state share `instanceId` and `seq`: they describe one
observation. Deduplicate state snapshots separately from lifecycle events so the
first slide state is not discarded after handling start. Repeated presenting or
idle observations do not repeat lifecycle events, and an initial idle observation
does not emit stop. Reconnect replays only the latest state and preview manifest;
it never replays historical start/stop events. A client reconnecting mid-talk must
restore its presentation UI from `presentation.state.mode`.

`presentation.start` and `presentation.stop` are server-to-phone events, not
client commands. The extension continues publishing `presentation.state` from
the visible, ready slideshow iframe; the server derives both boundaries under
the existing desktop authentication, approval, session routing, and sequence
checks. Fullscreen changes alone do not start or stop a presentation.

An approved phone cannot publish state. No client routing fields, tokens, or
arbitrary payload keys are accepted. A state message confirms an observation;
it does not correlate/acknowledge a particular command. Next/Previous may return
the same slide because of animations or boundaries. Navigation is never replayed.

Preview delivery uses binary WebSocket messages, with JSON manifests and cache
acknowledgements. There are no preview HTTP endpoints. The desktop advertises the
complete ordered deck and WebP hashes; the phone requests only missing hashes and
confirms the complete cache before the extension releases the Present action.
See [the phone integration contract](../docs/PREVIEW_PROTOCOL.md) for exact framing,
canonical hashes, limits, editing/reordering/deletion semantics, and reconnect rules.
The backend stores the latest manifest but no image cache. The mobile cache and
receipt handshake is implemented.

Desktop `connection.ready` advertises `presentation.state`, `presentation.start`,
`presentation.stop`, and `previews.ws.v1`.
Extensions wait for those capabilities and approval before publishing.

### Credentials

Each token is a random 256-bit bearer credential; the backend keeps its SHA-256
hash associated with a session and role. The phone token initially represents a
pending request; approval activates that same token and socket. The four-digit
code locates a session and never authorizes commands by itself.

Send the token only in the initial WebSocket `authenticate` message. Later
heartbeats and slide commands use the socket's bound identity and do not include
the token. Every newly opened/reconnected socket must authenticate again. Protected
HTTP operations (approval and session termination) still require
`Authorization: Bearer <token>` on each request. Expiry, rejection, or session
termination revoke the relevant credentials. Keep tokens private and use HTTPS/WSS.

WebSocket frames/messages are limited to 512 KiB and each outbound event queue to
32 messages. Slow consumers are disconnected rather than retaining unbounded
data. Clients must reconcile state after reconnecting.

## Expiry, storage, and future integration

- Codes last ten minutes; requests last five minutes or until the code expires,
  whichever comes first. An unpaired session ends when its code expires.
- An approved session lasts at most four hours. If either approved peer
  disconnects, both must reconnect within five minutes. Reconnecting only one
  peer does not extend the deadline. Rejection, expiry, and explicit ending
  revoke the affected credentials immediately.
- Cleanup runs every second and before store operations. Terminal event delivery
  is best effort: already-disconnected or slow clients may miss it and should
  handle invalid credentials on reconnect.
- `SessionStore` owns atomic pairing and authorization transitions.
  `InMemorySessionStore` stores only credential hashes and temporary metadata.
  Application shutdown closes all sessions; process restart requires re-pairing.
  No Redis or Supabase is needed for this single-instance implementation.
- All deployment settings come from `presenterpal.connection` in
  `src/main/resources/application.yaml`, loaded through `ConnectionConfig`.
  `SessionPolicy` and `RateLimitPolicy` carry those values to the store and routes;
  defaults are not duplicated in Kotlin.
- `Protocol.kt` defines wire DTOs; `ClientProtocol.kt` validates accepted command
  types and shapes; `ConnectionSocket.kt` dispatches them. `SessionStore.relaySlide`
  atomically authorizes and routes slide commands. Add future types to the
  explicit allowlist with their own payload validation and authorization rules.
- `SessionStore` provides the future storage boundary. Scaling to multiple
  backend instances also requires cross-instance socket routing; replacing the
  metadata store with Redis alone does not provide that routing.

Tests cover state transitions, concurrent approval, expiry, reconnect deadlines,
role/session authorization, HTTP validation/rate limits, the WebSocket pairing
lifecycle, strict command validation, approved-phone routing, isolation between
pairs, stale sockets, expiry, and offline/slow desktops. The initial implementation was also checked against a running
Netty server with a JavaScript WebSocket client for pairing, approval, heartbeat,
reconnect, and termination. Public hosting, TLS termination, and mobile/extension behavior
must be tested separately when those components are integrated.

### Relay verification on October 9, 2026

All 37 backend tests passed. The updated deployment smoke test also passed against
a locally running Netty server (`http://127.0.0.1:8080`), covering two isolated
pairs, pending-phone rejection, approval, both slide commands, authenticated
reconnect, offline-desktop errors without command replay, unknown-type rejection,
heartbeats, and termination. Temporary pairs were deleted and the local server
was stopped afterward. This relay change has not yet been deployed to DuckDNS
or wired into frontend slide controls.

### Presentation verification on October 20, 2026

The updated extension was tested against a local Netty server using the existing
signed-in Google Slides tab and a simulated phone. Native phone and keyboard
navigation, animation steps with unchanged slide numbers, numeric jumps, static
rich-slide export, neighbor prefetch without navigating, reconnect snapshots, and
presentation exit worked. This backend update has not been deployed; mobile
preview/state rendering remains separate work. See the extension README for the
repeatable verification helper and browser-test limits.

### Direct slide selection

An approved phone can send `{"v":1,"type":"slide.goto","payload":{"deckId":"deck","slideId":"slide"}}`.
The relay validates both IDs, checks membership in the current preview manifest,
and forwards the target only to that session's connected desktop, with a derived
one-based `slideNumber`. Missing/deleted targets produce `command.error` with
`stale_slide`; disconnected/busy receivers use the existing transient errors.
Commands are never queued or replayed. Numeric positions and routing fields from
clients are rejected. Deploy this backend version before enabling thumbnail
navigation in the updated phone app and extension.

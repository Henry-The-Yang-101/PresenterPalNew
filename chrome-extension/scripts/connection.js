export const BACKEND_URL = "https://refused-stickers-sustained-invest.trycloudflare.com";
const HEARTBEAT_MS = 20_000;
const RECONNECT_GRACE_MS = 300_000;

// One instance per Slides tab. Credentials stay in the worker, never in the DOM
// or messages sent to content scripts. Dependencies also allow protocol tests.
export class PresenterConnection {
  constructor({ fetch = globalThis.fetch.bind(globalThis), WebSocket = globalThis.WebSocket,
    save = async () => {}, publish = () => {}, onSlide = () => {}, onPointer = () => {}, onCaption = () => {}, now = Date.now,
    timers = globalThis, onPreview = () => {}, onPen = () => {}, onSync = () => {}, backendUrl = BACKEND_URL } = {}) {
    Object.assign(this, { fetch, WebSocket, save, publish, onSlide, onPointer, onCaption, now, timers, onPreview, onPen, onSync, backendUrl });
    this.capabilities = [];
    this.state = { status: "idle", approved: false, peerConnected: false, requests: [], error: "" };
    this.session = null;
    this.socket = null;
    this.retry = 0;
    this.reconnectUntil = 0;
    this.writes = Promise.resolve();
  }

  snapshot() {
    return { ...this.state, requests: this.state.requests.map(request => ({ ...request })),
      code: this.state.approved ? null : this.session?.code ?? null,
      codeExpiresAt: this.session?.codeExpiresAt ?? null };
  }

  update(patch = {}) {
    Object.assign(this.state, patch);
    this.publish(this.snapshot());
    const stored = this.session ? { session: { ...this.session }, approved: this.state.approved } : null;
    this.writes = this.writes.catch(() => {}).then(() => this.save(stored));
    // A storage error must not become an unhandled rejection or expose tokens.
    this.writes.catch(() => {
      this.state.error = "Connection recovery could not be saved. Keep this tab open.";
      this.publish(this.snapshot());
    });
  }

  async request(path, { method = "POST", body, authenticated = false } = {}) {
    const response = await this.fetch(`${this.backendUrl}${path}`, {
      method, cache: "no-store", signal: AbortSignal.timeout(15_000),
      headers: { ...(body ? { "Content-Type": "application/json" } : {}),
        ...(authenticated ? { Authorization: `Bearer ${this.session.desktopToken}` } : {}) },
      ...(body ? { body: JSON.stringify(body) } : {}),
    });
    if (!response.ok) {
      const error = new Error(response.status === 429 ? "Too many attempts. Please wait a minute and retry."
        : response.status === 409 ? "The desktop connection is unavailable. Wait for it to reconnect."
        : response.status === 404 ? "This pairing request has expired. Ask the phone to try again."
        : "The backend could not complete the request. Please try again.");
      error.status = response.status;
      throw error;
    }
    return response.status === 204 ? null : response.json();
  }

  restore(stored) {
    if (!stored?.session) return;
    this.session = stored.session;
    this.state.approved = stored.approved === true;
    if (this.expired()) this.finish("Session expired. Create a new code.");
    else this.connect();
  }

  expired() {
    return this.session && (this.now() >= this.session.sessionExpiresAt ||
      (!this.state.approved && this.now() >= this.session.codeExpiresAt));
  }

  async start() {
    if (this.session && !this.expired()) {
      if (!this.socket && !this.retryTimer) this.connect();
      this.update();
      return;
    }
    if (this.state.status === "creating") return;
    this.finish();
    this.update({ status: "creating", error: "" });
    try {
      const session = await this.request("/v1/sessions");
      if (!/^\d{4}$/.test(session.code) || !session.sessionId || !session.desktopToken ||
        !Number.isFinite(session.codeExpiresAt) || !Number.isFinite(session.sessionExpiresAt)) {
        throw new Error("The backend returned an invalid session. Please try again.");
      }
      this.session = session;
      this.update();
      await this.writes;
      this.connect();
    } catch (error) {
      this.finish(error.message === "The backend returned an invalid session. Please try again."
        ? error.message : "Could not create a code. Check your connection and retry.");
    }
  }

  connect() {
    if (!this.session || this.socket) return;
    if (this.expired()) return this.finish("Session expired. Create a new code.");
    this.update({ status: "connecting", peerConnected: false });
    const socket = new this.WebSocket(`${this.backendUrl.replace(/^http/, "ws")}/v1/ws`);
    this.socket = socket;
    const current = () => this.socket === socket;
    this.authTimer = this.timers.setTimeout(() => { if (current()) socket.close(); }, 10_000);
    socket.onopen = () => {
      if (current()) socket.send(JSON.stringify({ v: 1, type: "authenticate",
        payload: { token: this.session.desktopToken } }));
    };
    socket.onmessage = ({ data }) => {
      if (!current()) return;
      let event;
      try { event = JSON.parse(data); } catch { socket.close(); return; }
      if (event.v !== 1 || !event.payload) { socket.close(); return; }
      const payload = event.payload;
      if (payload.sessionId && payload.sessionId !== this.session.sessionId) { socket.close(); return; }
      switch (event.type) {
        case "connection.ready":
          if (payload.role !== "desktop") return this.finish("Unexpected connection role. Create a new code.");
          this.capabilities = Array.isArray(payload.capabilities) ? payload.capabilities : [];
          this.clearTimer("authTimer");
          this.retry = 0;
          this.reconnectUntil = 0;
          this.lastAck = this.now();
          this.update({ presentationSupported: this.capabilities.includes("presentation.state"), status: "ready", approved: payload.state === "approved", requests: [], error: "" });
          this.heartbeatTimer = this.timers.setInterval(() => {
            if (!current()) return;
            if (this.now() - this.lastAck > HEARTBEAT_MS * 2) socket.close();
            else socket.send(JSON.stringify({ v: 1, type: "heartbeat" }));
          }, HEARTBEAT_MS);
          this.expiryTimer = this.timers.setTimeout(() => {
            if (current()) this.finish("Session expired. Create a new code.");
          }, (this.state.approved ? this.session.sessionExpiresAt : this.session.codeExpiresAt) - this.now());
          this.onSync();
          break;
        case "previews.request":
        case "previews.received":
        case "previews.ready":
        case "previews.error": this.onPreview(event); break;
        case "heartbeat.ack": this.lastAck = this.now(); break;
        case "pairing.requested":
          if (!this.state.requests.some(request => request.requestId === payload.requestId)) {
            this.update({ requests: [...this.state.requests, {
              requestId: payload.requestId, deviceLabel: payload.deviceLabel, matchingPhrase: payload.matchingPhrase,
            }] });
          }
          break;
        case "pairing.approved":
          this.clearTimer("expiryTimer");
          this.expiryTimer = this.timers.setTimeout(() => this.finish("Session expired. Create a new code."),
            this.session.sessionExpiresAt - this.now());
          this.update({ approved: true, requests: [], error: "" });
          this.onSync();
          break;
        case "pairing.rejected":
        case "pairing.expired":
          this.update({ requests: this.state.requests.filter(request => request.requestId !== payload.requestId) });
          break;
        case "peer.status":
          this.update({ peerConnected: payload.peerConnected === true });
          if (payload.peerConnected === true) this.onSync();
          break;
        case "slide.goto":
          if (payload.sessionId === this.session.sessionId && this.state.status === "ready" && this.state.approved &&
              typeof payload.deckId === "string" && typeof payload.slideId === "string") {
            this.onSlide("slide.goto", { deckId: payload.deckId, slideId: payload.slideId });
          }
          break;
        case "slide.next":
        case "slides.next":
        case "slide.previous":
        case "slides.prev":
          if (payload.sessionId === this.session.sessionId && this.state.status === "ready" && this.state.approved) {
            // Transient notification, never persisted or replayed when a dialog opens.
            this.onSlide(event.type === "slide.next" || event.type === "slides.next" ? "slide.next" : "slide.previous");
          }
          break;
        case "caption.update":
          if (payload.sessionId === this.session.sessionId && this.canPresent() &&
              this.capabilities.includes("captions.v1") && typeof payload.captionText === "string" &&
              payload.captionText.length <= 240) {
            this.onCaption({ instanceId: payload.instanceId, text: payload.captionText });
          }
          break;
        case "pointer.update":
          // Perishable and repeated by the phone: never stored, replayed or shown in the dialog.
          if (payload.sessionId === this.session.sessionId && this.state.status === "ready" && this.state.approved) {
            this.onPointer({ x: payload.x, y: payload.y, color: payload.color, size: payload.size });
          }
          break;
        case "pen.update":
        case "pen.stop":
        case "pen.erase":
        case "pen.undo":
          if (payload.sessionId === this.session.sessionId && this.canPresent() && this.capabilities.includes("pen.v1")) {
            this.onPen(event.type, payload);
          }
          break;
        case "session.ended": this.finish("Session ended. Create a new code to pair again."); break;
        case "connection.error": this.finish("Connection was rejected. Create a new code to pair again."); break;
      }
    };
    socket.onerror = () => {}; // onclose owns reconnect; no credentials in logs.
    socket.onclose = () => {
      if (!current()) return;
      this.socket = null;
      for (const name of ["authTimer", "heartbeatTimer", "expiryTimer"]) this.clearTimer(name);
      if (this.expired()) return this.finish("Session expired. Create a new code.");
      if (!this.reconnectUntil) this.reconnectUntil = this.now() + RECONNECT_GRACE_MS;
      if (this.now() >= this.reconnectUntil) return this.finish("Could not reconnect. Create a new code.");
      this.update({ status: "reconnecting", peerConnected: false, requests: [], error: "" });
      this.retryTimer = this.timers.setTimeout(() => {
        this.retryTimer = null;
        this.connect();
      }, Math.min(1_000 * 2 ** this.retry++, 10_000));
    };
  }

  canPresent() {
    return this.state.status === "ready" && this.state.approved && this.capabilities.includes("presentation.state");
  }

  sendPresentation(state) {
    if (!this.canPresent() || !this.socket || this.socket.bufferedAmount > 65_536) return false;
    const supportsPen = this.capabilities.includes("pen.v1");
    const payload = { ...state,
      penSupported: supportsPen ? state.penSupported : undefined,
      penColorSupported: supportsPen && this.capabilities.includes("pen.color.v1") ? state.penColorSupported : undefined,
    };
    try { this.socket.send(JSON.stringify({ v: 1, type: "presentation.state", payload })); return true; }
    catch { return false; }
  }

  sendPreviewMessage(type, payload) {
    if (!this.canPresent() || !this.capabilities.includes("previews.ws.v1") || !this.socket || this.socket.bufferedAmount > 65_536) return false;
    const data = JSON.stringify({ v: 1, type, payload });
    if (new TextEncoder().encode(data).length > 524_288) return false;
    try { this.socket.send(data); return true; } catch { return false; }
  }

  sendNotes(payload) {
    if (!this.canPresent() || !this.capabilities.includes("notes.v1") || !this.socket || this.socket.bufferedAmount > 65_536) return false;
    const data = JSON.stringify({ v: 1, type: "notes.update", payload });
    if (new TextEncoder().encode(data).length > 524_288) return false;
    try { this.socket.send(data); return true; } catch { return false; }
  }

  sendPreviewBytes(bytes) {
    if (!this.canPresent() || !this.state.peerConnected || !this.capabilities.includes("previews.ws.v1") ||
        !this.socket || this.socket.bufferedAmount > 65_536 || bytes.byteLength > 524_288) return false;
    try { this.socket.send(bytes); return true; } catch { return false; }
  }

  async decide(requestId, approved) {
    if (this.state.status !== "ready" || !this.state.requests.some(request => request.requestId === requestId)) {
      throw new Error("Wait for an active pairing request before deciding.");
    }
    await this.request(`/v1/sessions/${encodeURIComponent(this.session.sessionId)}/pairing-requests/${encodeURIComponent(requestId)}/decision`,
      { authenticated: true, body: { approved } });
  }

  async end() {
    if (this.session) {
      try {
        await this.request(`/v1/sessions/${encodeURIComponent(this.session.sessionId)}`,
          { method: "DELETE", authenticated: true });
      } catch (error) { if (![401, 404].includes(error.status)) throw error; }
    }
    this.finish();
    await this.writes;
  }

  clearTimer(name) {
    this.timers.clearTimeout(this[name]);
    this.timers.clearInterval(this[name]);
    this[name] = null;
  }

  finish(error = "") {
    for (const name of ["authTimer", "heartbeatTimer", "expiryTimer", "retryTimer"]) this.clearTimer(name);
    const socket = this.socket;
    this.socket = null;
    socket?.close();
    this.session = null;
    this.capabilities = [];
    this.retry = 0;
    this.reconnectUntil = 0;
    this.update({ preview: null, previewStatus: "", previewProgress: null, presentationSupported: false, status: error ? "ended" : "idle", approved: false, peerConnected: false, requests: [], error });
  }
}

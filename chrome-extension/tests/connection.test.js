import test from "node:test";
import assert from "node:assert/strict";
import { BACKEND_URL, PresenterConnection } from "../scripts/connection.js";

function harness(stored) {
  const requests = [];
  const sockets = [];
  const scheduled = new Map();
  const snapshots = [];
  const saves = [];
  const slides = [];
  const targets = [];
  const pointers = [];
  const pens = [];
  let time = 1_000;
  let sequence = 0;
  const session = { sessionId: "session", desktopToken: "secret", code: "0042", codeExpiresAt: 601_000, sessionExpiresAt: 14_401_000 };
  class Socket {
    constructor(url) { this.url = url; this.sent = []; sockets.push(this); }
    send(data) { this.sent.push(JSON.parse(data)); }
    close() { this.closed = true; this.onclose?.(); }
    open() { this.onopen(); }
    event(type, payload = {}) { this.onmessage({ data: JSON.stringify({ v: 1, type, payload: { sessionId: "session", ...payload } }) }); }
  }
  const schedule = (fn, delay) => {
    const id = ++sequence;
    scheduled.set(id, { fn: () => { scheduled.delete(id); fn(); }, delay });
    return id;
  };
  const interval = (fn, delay) => { scheduled.set(++sequence, { fn, delay }); return sequence; };
  const connection = new PresenterConnection({
    now: () => time,
    timers: { setTimeout: schedule, setInterval: interval, clearTimeout: id => scheduled.delete(id), clearInterval: id => scheduled.delete(id) },
    WebSocket: Socket,
    fetch: async (url, options) => {
      requests.push({ url, options });
      return { ok: true, status: url.endsWith("/v1/sessions") && options.method === "POST" ? 201 : 204, json: async () => session };
    },
    publish: value => snapshots.push(value), save: async value => saves.push(value),
    onSlide: (command, target) => { slides.push(command); if (target) targets.push(target); }, onPointer: update => pointers.push(update),
    onPen: (type, payload) => pens.push({ type, payload }),
  });
  if (stored) connection.restore({ session, approved: true });
  return { connection, requests, sockets, scheduled, snapshots, saves, slides, targets, pointers, pens, session, tick: amount => { time += amount; } };
}

test("slide notifications require an approved active pair and never enter saved state", async () => {
  const h = harness(); await h.connection.start(); const socket = h.sockets[0];
  socket.event("slide.next");
  socket.event("connection.ready", { role: "desktop", state: "waiting" });
  socket.event("slide.next");
  assert.deepEqual(h.slides, []);
  socket.event("pairing.approved");
  socket.event("slide.next"); socket.event("slide.next"); socket.event("slide.previous");
  socket.event("slides.prev");
  assert.deepEqual(h.slides, ["slide.next", "slide.next", "slide.previous", "slide.previous"]);
  assert.ok(!JSON.stringify(h.snapshots).includes("slide.next"));
  await h.connection.writes;
  assert.ok(!JSON.stringify(h.saves).includes("slide.next"));
  socket.close();
  socket.event("slide.next"); // A closed connection cannot generate a toast.
  assert.equal(h.slides.length, 4);
  h.connection.finish();
});

test("pen undo notifications require an approved pen-capable connection", async () => {
  const h = harness();
  await h.connection.start();
  const socket = h.sockets[0];
  socket.event("connection.ready", { role: "desktop", state: "approved", capabilities: ["presentation.state", "pen.v1"] });
  socket.event("pen.undo", { instanceId: "run", slideId: "slide" });
  assert.deepEqual(h.pens, [{ type: "pen.undo", payload: { sessionId: "session", instanceId: "run", slideId: "slide" } }]);
  h.connection.finish();
});

test("default fetch retains its browser global receiver", async () => {
  const original = globalThis.fetch;
  const h = harness();
  try {
    globalThis.fetch = function () {
      assert.equal(this, globalThis, "browser fetch must not receive the connection object as this");
      return Promise.resolve({ ok: true, status: 201, json: async () => h.session });
    };
    const connection = new PresenterConnection({ WebSocket: h.connection.WebSocket,
      timers: h.connection.timers, now: h.connection.now });
    await connection.start();
    assert.equal(connection.state.status, "connecting");
    assert.equal(connection.session.code, "0042");
    connection.finish();
  } finally { globalThis.fetch = original; }
});

test("creates leading-zero code and authenticates before ready without exposing credentials", async () => {
  const h = harness();
  await h.connection.start();
  await h.connection.start();
  assert.equal(h.requests.length, 1);
  assert.equal(h.connection.snapshot().code, "0042");
  const socket = h.sockets[0];
  assert.equal(socket.url, "wss://presenter-pal.duckdns.org/v1/ws");
  socket.open();
  assert.deepEqual(socket.sent[0], { v: 1, type: "authenticate", payload: { token: "secret" } });
  assert.equal(h.connection.state.status, "connecting");
  socket.event("connection.ready", { role: "desktop", state: "waiting" });
  assert.equal(h.connection.state.status, "ready");
  assert.ok(!JSON.stringify(h.snapshots).includes("secret"));
  assert.ok(!JSON.stringify(h.snapshots).includes("desktopToken"));
});

test("pending requests require a decision; approval is driven by backend events", async () => {
  const h = harness(); await h.connection.start();
  const socket = h.sockets[0]; socket.open();
  socket.event("connection.ready", { role: "desktop", state: "waiting" });
  socket.event("pairing.requested", { requestId: "request", deviceLabel: "Phone", matchingPhrase: "maple-river-cloud" });
  socket.event("pairing.requested", { requestId: "other", deviceLabel: "Other phone" });
  await h.connection.decide("request", true);
  assert.equal(h.connection.state.approved, false);
  const request = h.requests[1];
  assert.equal(request.url, `${BACKEND_URL}/v1/sessions/session/pairing-requests/request/decision`);
  assert.equal(request.options.headers.Authorization, "Bearer secret");
  assert.deepEqual(JSON.parse(request.options.body), { approved: true });
  socket.event("pairing.approved", { requestId: "request" });
  socket.event("peer.status", { peerConnected: true });
  assert.equal(h.connection.snapshot().phoneLabel, "Phone");
  await h.connection.writes;
  const restarted = harness();
  restarted.connection.restore(h.saves.at(-1));
  assert.equal(restarted.connection.snapshot().phoneLabel, "Phone");
  restarted.connection.finish();
  assert.equal(restarted.connection.snapshot().phoneLabel, null);
  assert.equal(h.connection.snapshot().code, null);
  assert.equal(h.connection.state.peerConnected, true);
  assert.deepEqual(h.connection.state.requests, []);
});

test("reject/expiry remove only the affected request; cannot approve unknown request", async () => {
  const h = harness(); await h.connection.start(); const socket = h.sockets[0];
  socket.event("connection.ready", { role: "desktop", state: "waiting" });
  for (const requestId of ["a", "b"]) socket.event("pairing.requested", { requestId, deviceLabel: "Phone", matchingPhrase: "phrase" });
  socket.event("pairing.expired", { requestId: "a" });
  assert.deepEqual(h.connection.state.requests.map(r => r.requestId), ["b"]);
  await assert.rejects(h.connection.decide("a", true));
  socket.event("pairing.rejected", { requestId: "b" });
  assert.deepEqual(h.connection.state.requests, []);
});

test("reconnect reuses token, reconciles approval and ignores old socket events", async () => {
  const h = harness(); await h.connection.start(); const socket = h.sockets[0]; socket.open();
  socket.event("connection.ready", { role: "desktop", state: "waiting" });
  socket.close();
  assert.equal(h.connection.state.status, "reconnecting");
  h.scheduled.get(h.connection.retryTimer).fn();
  const replacement = h.sockets[1]; replacement.open();
  assert.equal(replacement.sent[0].payload.token, "secret");
  replacement.event("connection.ready", { role: "desktop", state: "approved" });
  socket.event("session.ended");
  assert.equal(h.connection.state.approved, true);
  assert.equal(h.connection.state.status, "ready");
  assert.equal(h.requests.length, 1);
});

test("restores trusted worker state, heartbeats and cleans up all timers on end", async () => {
  const h = harness(true); const socket = h.sockets[0]; socket.open();
  socket.event("connection.ready", { role: "desktop", state: "approved" });
  h.tick(20_000); h.scheduled.get(h.connection.heartbeatTimer).fn();
  assert.deepEqual(socket.sent[1], { v: 1, type: "heartbeat" });
  socket.event("heartbeat.ack");
  await h.connection.end();
  assert.equal(h.requests[0].options.method, "DELETE");
  assert.equal(h.scheduled.size, 0);
  assert.equal(h.connection.session, null);
  assert.equal(h.saves.at(-1), null);
});

test("missing heartbeat acknowledgements closes socket and rejected auth clears token", async () => {
  const h = harness(); await h.connection.start(); const socket = h.sockets[0];
  socket.event("connection.ready", { role: "desktop", state: "waiting" });
  h.tick(60_000); h.scheduled.get(h.connection.heartbeatTimer).fn();
  assert.equal(socket.closed, true);
  h.scheduled.get(h.connection.retryTimer).fn();
  h.sockets[1].event("connection.error", { error: "invalid_token" });
  assert.equal(h.connection.session, null);
  assert.equal(h.scheduled.size, 0);
});

test("HTTP failure is recoverable and expired sessions create a fresh code", async () => {
  const h = harness(); const fetch = h.connection.fetch;
  h.connection.fetch = async () => { throw new Error("network failure"); };
  await h.connection.start();
  assert.equal(h.connection.state.status, "ended");
  h.connection.fetch = fetch;
  await h.connection.start(); h.tick(700_000);
  h.sockets[0].close();
  assert.equal(h.connection.session, null);
  await h.connection.start();
  assert.equal(h.requests.length, 2);
});

test("state publication requires a capable authenticated backend and never persists preview bytes", async () => {
  const h = harness(); await h.connection.start(); const socket = h.sockets[0]; socket.open();
  const state = { instanceId: 'run', seq: 1, mode: 'presenting', deckId: 'deck', slideId: 'slide' };
  const penState = { ...state, penSupported: true };
  const colorState = { ...penState, penColorSupported: true };
  assert.equal(h.connection.sendPresentation(state), false);
  socket.event('connection.ready', {role:'desktop',state:'approved'});
  assert.equal(h.connection.sendPresentation(state), false); // Old backend stays connected.
  h.connection.capabilities = ['presentation.state','previews.ws.v1'];
  assert.equal(h.connection.sendPresentation(colorState), true);
  assert.deepEqual(socket.sent.at(-1), {v:1,type:'presentation.state',payload:state});
  h.connection.capabilities.push('pen.v1');
  assert.equal(h.connection.sendPresentation(colorState), true);
  assert.deepEqual(socket.sent.at(-1), {v:1,type:'presentation.state',payload:penState});
  h.connection.capabilities.push('pen.color.v1');
  assert.equal(h.connection.sendPresentation(colorState), true);
  assert.deepEqual(socket.sent.at(-1), {v:1,type:'presentation.state',payload:colorState});
  h.connection.update({preview:'data:image/png;base64,test'});
  await h.connection.writes;
  assert.ok(!JSON.stringify(h.saves).includes('data:image'));
  socket.close();
  assert.equal(h.connection.sendPresentation(state), false);
});

test("preview metadata and bytes use the authenticated WebSocket without HTTP uploads", async () => {
  const h = harness(); await h.connection.start(); const socket = h.sockets[0]; socket.open();
  socket.event('connection.ready', {role:'desktop',state:'approved',capabilities:['presentation.state','previews.ws.v1']});
  socket.event('peer.status',{peerConnected:true});
  const payload = {deckId:'deck',syncId:'sync',manifestHash:'hash',slides:[]};
  assert.equal(h.connection.sendPreviewMessage('previews.manifest',payload),true);
  assert.deepEqual(socket.sent.at(-1),{v:1,type:'previews.manifest',payload});
  const frames=[];socket.send = bytes => frames.push(bytes);
  assert.equal(h.connection.sendPreviewBytes(new Uint8Array(100)),true);
  assert.equal(h.connection.sendPreviewBytes(new Uint8Array(524289)),false);
  assert.equal(frames.length,1);assert.equal(h.requests.length,1);
  socket.close();assert.equal(h.connection.sendPreviewBytes(new Uint8Array(100)),false);
});

test("pointer updates need an approved active pair and are never stored", async () => {
  const h = harness(); await h.connection.start(); const socket = h.sockets[0];
  const dot = { x: 0.5, y: 0.25, color: "#EA4D47", size: 30 };
  socket.event("pointer.update", dot);
  socket.event("connection.ready", { role: "desktop", state: "waiting" });
  socket.event("pointer.update", dot);
  assert.deepEqual(h.pointers, []);
  socket.event("pairing.approved");
  socket.event("pointer.update", dot);
  socket.event("pointer.update", { ...dot, sessionId: "another-session" });
  assert.deepEqual(h.pointers, [dot]);
  await h.connection.writes;
  assert.ok(!JSON.stringify(h.snapshots).includes("pointer"));
  assert.ok(!JSON.stringify(h.saves).includes("0.25"));
  h.connection.finish();
});


test("direct slide targets require approval and stay transient", async () => {
  const h = harness(); await h.connection.start(); const socket = h.sockets[0];
  const target = {deckId: "deck", slideId: "target"};
  socket.event("slide.goto", target);
  assert.deepEqual(h.targets, []);
  socket.event("connection.ready", {role: "desktop", state: "waiting"});
  socket.event("pairing.approved");
  socket.event("slide.goto", target);
  assert.deepEqual(h.targets, [target]);
  socket.event("slide.goto", {...target, sessionId: "other"});
  assert.deepEqual(h.targets, [target]);
  assert.deepEqual(h.slides, ["slide.goto"]);
  assert.ok(!JSON.stringify(h.saves).includes('"slideId":"target"'));
});

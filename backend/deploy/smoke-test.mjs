// Node 22+ live deployment check. Creates two temporary pairs, then deletes them.
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { makeManifest, hash, previewPacket, readPreviewPacket } from '../../chrome-extension/scripts/preview-wire.js';

const base = new URL(process.argv[2] ?? 'https://presenter-pal.duckdns.org');
const wsUrl = new URL('/v1/ws', base);
wsUrl.protocol = base.protocol === 'https:' ? 'wss:' : 'ws:';
const sessions = [];
const sockets = [];

async function api(path, method, status, body, token) {
  const response = await fetch(new URL(path, base), {
    method,
    headers: {
      ...(body ? { 'Content-Type': 'application/json' } : {}),
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
    },
    ...(body ? { body: JSON.stringify(body) } : {}),
    signal: AbortSignal.timeout(10_000),
  });
  assert.equal(response.status, status, `${method} ${path}: expected ${status}, got ${response.status}`);
  return status === 204 ? undefined : response.json();
}

async function connect(token) {
  const ws = new WebSocket(wsUrl);
  sockets.push(ws);
  ws.binaryType = "arraybuffer";
  const inbox = [];
  const receivedTypes = [];
  const waiters = [];
  const closed = new Promise(resolve => ws.addEventListener('close', resolve, { once: true }));
  ws.addEventListener('message', ({ data }) => {
    const message = typeof data === "string" ? JSON.parse(data) : {v:1,type:"previews.binary",payload:data};
    assert.equal(message.v, 1);
    receivedTypes.push(message.type);
    const index = waiters.findIndex(item => item.type === message.type);
    if (index < 0) inbox.push(message);
    else {
      const waiter = waiters.splice(index, 1)[0];
      clearTimeout(waiter.timer);
      waiter.resolve(message.payload);
    }
  });
  const event = type => {
    const index = inbox.findIndex(item => item.type === type);
    if (index >= 0) return Promise.resolve(inbox.splice(index, 1)[0].payload);
    return new Promise((resolve, reject) => {
      const waiter = { type, resolve, timer: setTimeout(() => {
        waiters.splice(waiters.indexOf(waiter), 1);
        reject(new Error(`Timed out waiting for ${type}`));
      }, 10_000) };
      waiters.push(waiter);
    });
  };
  await new Promise((resolve, reject) => {
    const timer = setTimeout(() => reject(new Error('WebSocket open timed out')), 10_000);
    ws.addEventListener('open', () => { clearTimeout(timer); resolve(); }, { once: true });
    ws.addEventListener('error', () => { clearTimeout(timer); reject(new Error('WebSocket failed')); }, { once: true });
  });
  ws.send(JSON.stringify({ v: 1, type: 'authenticate', payload: { token } }));
  return { ws, event, closed, inbox, receivedTypes, ready: await event('connection.ready') };
}

async function heartbeat(socket, sessionId) {
  socket.ws.send(JSON.stringify({ v: 1, type: 'heartbeat' }));
  assert.equal((await socket.event('heartbeat.ack')).sessionId, sessionId);
}

async function navigate(pair, type) {
  pair.phone.ws.send(JSON.stringify({ v: 1, type }));
  assert.deepEqual(await pair.desktop.event(type), { sessionId: pair.session.sessionId });
}

try {
  const response = await fetch(base, { signal: AbortSignal.timeout(10_000) });
  assert.equal(response.status, 200);
  assert.equal(await response.text(), 'Presenter Pal Backend is Running!');
  const pairs = [];
  for (let i = 0; i < 2; i++) {
    const session = await api('/v1/sessions', 'POST', 201);
    sessions.push(session);
    assert.match(session.code, /^\d{4}$/);
    const desktop = await connect(session.desktopToken);
    assert.equal(desktop.ready.sessionId, session.sessionId);
    assert.equal(desktop.ready.role, 'desktop');
    assert.equal(desktop.ready.state, 'waiting');
    assert.equal((await desktop.event('peer.status')).peerConnected, false);
    const request = await api('/v1/pairing-requests', 'POST', 202, { code: session.code, deviceLabel: 'Deployment smoke test' });
    const requested = await desktop.event('pairing.requested');
    assert.equal(requested.requestId, request.requestId);
    assert.equal(requested.matchingPhrase, request.matchingPhrase);
    const phone = await connect(request.phoneToken);
    assert.equal(phone.ready.sessionId, session.sessionId);
    assert.equal(phone.ready.role, 'phone');
    assert.equal(phone.ready.state, 'pending');
    pairs.push({ session, request, desktop, phone });
  }
  // A desktop credential cannot approve a phone belonging to the other pair.
  await api(`/v1/sessions/${pairs[1].session.sessionId}/pairing-requests/${pairs[1].request.requestId}/decision`,
    'POST', 403, { approved: true }, pairs[0].session.desktopToken);
  // Recognized commands still require approval. Reconnect with the same pending
  // credential after policy rejection, then approve the existing request.
  const pending = pairs[0].phone;
  pending.ws.send(JSON.stringify({ v: 1, type: 'slide.next' }));
  assert.equal((await pending.event('connection.error')).error, 'pairing_pending');
  await pending.closed;
  pairs[0].phone = await connect(pairs[0].request.phoneToken);
  assert.equal(pairs[0].phone.ready.state, 'pending');
  for (const pair of pairs) {
    await api(`/v1/sessions/${pair.session.sessionId}/pairing-requests/${pair.request.requestId}/decision`,
      'POST', 204, { approved: true }, pair.session.desktopToken);
    assert.equal((await pair.desktop.event('pairing.approved')).state, 'approved');
    assert.equal((await pair.phone.event('pairing.approved')).state, 'approved');
    assert.equal((await pair.desktop.event('peer.status')).peerConnected, true);
    assert.equal((await pair.phone.event('peer.status')).peerConnected, true);
    await heartbeat(pair.phone, pair.session.sessionId);
    await navigate(pair, 'slide.next');
    await navigate(pair, 'slide.previous');
  }
  const previewPair = pairs[0];
  assert.ok(previewPair.desktop.ready.capabilities.includes('previews.ws.v1'));
  const bytes = new Uint8Array(await readFile(new URL('../src/test/resources/preview-lossy.webp',import.meta.url)));
  const contentHash = await hash(bytes);
  const manifest = await makeManifest('smoke-deck',[{slideId:'one',contentHash,width:8,height:5,byteLength:bytes.length}]);
  const send = (socket,type,payload) => socket.ws.send(JSON.stringify({v:1,type,payload}));
  assert.ok(previewPair.desktop.ready.capabilities.includes('presentation.start'));
  assert.ok(previewPair.desktop.ready.capabilities.includes('presentation.stop'));
  const presentation = {instanceId:'smoke-run',seq:1,deckId:'smoke-deck',mode:'presenting',slideId:'one',slideNumber:1,slideCount:1};
  send(previewPair.desktop,'presentation.state',presentation);
  const started = await previewPair.phone.event('presentation.start');
  assert.equal(started.instanceId,presentation.instanceId);
  assert.equal(started.seq,presentation.seq);
  assert.deepEqual(await previewPair.phone.event('presentation.state'),{sessionId:previewPair.session.sessionId,...presentation});
  assert.deepEqual(previewPair.phone.receivedTypes.slice(-2),['presentation.start','presentation.state']);
  send(previewPair.desktop,'presentation.state',{...presentation,seq:2});
  await previewPair.phone.event('presentation.state');
  assert.equal(previewPair.phone.receivedTypes.filter(t=>t==='presentation.start').length,1);
  const idle = {instanceId:presentation.instanceId,seq:3,deckId:presentation.deckId,mode:'idle'};
  send(previewPair.desktop,'presentation.state',idle);
  assert.equal((await previewPair.phone.event('presentation.stop')).seq,idle.seq);
  assert.deepEqual(await previewPair.phone.event('presentation.state'),{sessionId:previewPair.session.sessionId,...idle});
  assert.deepEqual(previewPair.phone.receivedTypes.slice(-2),['presentation.stop','presentation.state']);
  send(previewPair.desktop,'previews.manifest',manifest);
  assert.equal((await previewPair.phone.event('previews.manifest')).manifestHash,manifest.manifestHash);
  send(previewPair.phone,'previews.request',{syncId:manifest.syncId,manifestHash:manifest.manifestHash,hashes:[contentHash]});
  await previewPair.desktop.event('previews.request');
  previewPair.desktop.ws.send(previewPacket(manifest,contentHash,bytes));
  const image = await readPreviewPacket(await previewPair.phone.event('previews.binary'),manifest);
  assert.deepEqual(image.bytes,bytes);
  send(previewPair.phone,'previews.received',{syncId:manifest.syncId,contentHash});
  await previewPair.desktop.event('previews.received');
  send(previewPair.phone,'previews.ready',{syncId:manifest.syncId,manifestHash:manifest.manifestHash});
  await previewPair.desktop.event('previews.ready');
  const reordered = await makeManifest('smoke-deck',[...manifest.slides.map(s=>({...s,slideId:'duplicate'})),...manifest.slides]);
  send(previewPair.desktop,'previews.manifest',reordered);
  await previewPair.phone.event('previews.manifest');
  send(previewPair.phone,'previews.ready',{syncId:reordered.syncId,manifestHash:reordered.manifestHash});
  await previewPair.desktop.event('previews.ready'); // cached image reused for two slide IDs, no binary resend
  const heartbeatText = JSON.stringify({v:1,type:'heartbeat'});
  previewPair.desktop.ws.send(heartbeatText.padEnd(524288,' '));
  await previewPair.desktop.event('heartbeat.ack');
  assert.equal(pairs[1].phone.inbox.some(e=>e.type.startsWith('previews.')),false);
  assert.equal(pairs[1].phone.receivedTypes.some(t=>t.startsWith('presentation.')),false);
  for (const pair of pairs) {
    await heartbeat(pair.desktop, pair.session.sessionId);
    await heartbeat(pair.phone, pair.session.sessionId);
    assert.equal(pair.desktop.inbox.filter(event => event.type.startsWith('slide.') || event.type.startsWith('slides.')).length, 0,
      'Commands must not reach another session');
    assert.equal(pair.phone.inbox.filter(event => event.type.startsWith('slide.') || event.type.startsWith('slides.')).length, 0,
      'Commands must not echo to the phone');
  }
  const first = pairs[0];
  first.phone.ws.close();
  await first.phone.closed;
  assert.equal((await first.desktop.event('peer.status')).peerConnected, false);
  first.phone = await connect(first.request.phoneToken);
  assert.equal(first.phone.ready.state, 'approved');
  assert.equal((await first.phone.event('peer.status')).peerConnected, true);
  assert.equal((await first.desktop.event('peer.status')).peerConnected, true);
  assert.equal((await first.phone.event('presentation.state')).mode,'idle');
  assert.equal(first.phone.receivedTypes.some(t=>t==='presentation.start'||t==='presentation.stop'),false);
  await navigate(first, 'slide.next');
  // Commands fail visibly while the desktop is absent, with no offline replay.
  first.desktop.ws.close();
  await first.desktop.closed;
  assert.equal((await first.phone.event('peer.status')).peerConnected, false);
  first.phone.ws.send(JSON.stringify({ v: 1, type: 'slide.next' }));
  assert.equal((await first.phone.event('command.error')).error, 'desktop_offline');
  await heartbeat(first.phone, first.session.sessionId);
  first.desktop = await connect(first.session.desktopToken);
  assert.equal(first.desktop.ready.state, 'approved');
  assert.equal((await first.desktop.event('peer.status')).peerConnected, true);
  assert.equal((await first.phone.event('peer.status')).peerConnected, true);
  await heartbeat(first.desktop, first.session.sessionId);
  assert.equal(first.desktop.inbox.filter(event => event.type.startsWith('slide.') || event.type.startsWith('slides.')).length, 0);
  await navigate(first, 'slide.previous');
  // An unknown command is rejected even on an approved socket.
  first.phone.ws.send(JSON.stringify({ v: 1, type: 'slides.jump' }));
  assert.equal((await first.phone.event('connection.error')).error, 'unsupported_message');
  await first.phone.closed;
  assert.equal((await first.desktop.event('peer.status')).peerConnected, false);
  await api(`/v1/sessions/${first.session.sessionId}`, 'DELETE', 204, undefined, first.session.desktopToken);
  await first.desktop.event('session.ended');
  await heartbeat(pairs[1].phone, pairs[1].session.sessionId);
  await api(`/v1/sessions/${pairs[1].session.sessionId}`, 'DELETE', 204, undefined, pairs[1].session.desktopToken);
  await pairs[1].desktop.event('session.ended');
  await pairs[1].phone.event('session.ended');
  console.log(`PASS: ${base.protocol === 'https:' ? 'HTTPS/WSS' : 'HTTP/WS'}, presentation start/state and stop/state ordering, two isolated pairs, approval gates, next/prev relay, binary WebP cache handshake, exact 512 KiB message, heartbeat, reconnect, offline errors, allowlist, and termination`);
} finally {
  for (const session of sessions) {
    await fetch(new URL(`/v1/sessions/${session.sessionId}`, base), {
      method: 'DELETE', headers: { Authorization: `Bearer ${session.desktopToken}` },
      signal: AbortSignal.timeout(5_000),
    }).catch(() => {});
  }
  for (const socket of sockets) socket.close();
}

// Interactive phone for live extension/backend verification. Node 22+, no deps.
// Credentials remain in memory. Optional output directory saves received WebP images.
import { hash, canonicalManifest, readPreviewPacket } from "./preview-wire.js";
import { mkdir, writeFile } from "node:fs/promises";
import { join } from "node:path";
import { createInterface } from "node:readline";
import { BACKEND_URL } from "./connection.js";
const [code, base = BACKEND_URL, outputDirectory] = process.argv.slice(2);
if (!/^\d{4}$/.test(code ?? "") || ![BACKEND_URL, "http://127.0.0.1:8080"].includes(base)) {
  console.error("Usage: node chrome-extension/scripts/verify-presentation.mjs CODE [BACKEND_URL] [OUTPUT_DIRECTORY]");
  process.exit(1);
}
const response = await fetch(`${base}/v1/pairing-requests`, { method: "POST",
  headers: { "Content-Type": "application/json" }, body: JSON.stringify({ code, deviceLabel: "Preview verification phone" }) });
if (!response.ok) throw new Error("Pairing failed; check the code.");
const pairing = await response.json();
console.log(`Compare this phrase and approve in Slides: ${pairing.matchingPhrase}`);
console.log("Commands: next, previous, reconnect, end. Desktop keys should produce the same state messages.");
const cache = new Map(); let manifest, receivedBytes = 0;
let socket, approved = false, lastState, boundary, reconnecting = false, ending = false;
function connect() {
  socket = new WebSocket(`${base.replace(/^http/, "ws")}/v1/ws`);
  socket.binaryType = "arraybuffer";
  socket.onopen = () => socket.send(JSON.stringify({ v: 1, type: "authenticate", payload: { token: pairing.phoneToken } }));
  let receiving = Promise.resolve();
  socket.onmessage = ({ data }) => { receiving = receiving.then(() => typeof data === 'string' ? receive(JSON.parse(data)) : receiveImage(data)).catch(error => console.error('FAIL:', error.message)); };
  socket.onerror = () => console.error("Phone socket failed.");
  socket.onclose = () => {
    approved = false;
    if (reconnecting && !ending) { reconnecting = false; setTimeout(connect, 500); }
    else if (!ending) console.log("Phone socket closed. Type reconnect or end.");
  };
}
async function receive(event) {
  const p = event.payload;
  if (event.type === "connection.ready") { approved = p.state === "approved"; lastState = null; boundary = null; }
  if (event.type === "pairing.approved") approved = true;
  if (event.type !== "heartbeat.ack") console.log(JSON.stringify(event));
  if (event.type === 'presentation.start' || event.type === 'presentation.stop') {
    boundary = { ...p, mode: event.type === 'presentation.start' ? 'presenting' : 'idle' };
  }
  if (event.type === "presentation.state") {
    if (lastState?.instanceId === p.instanceId && p.seq <= lastState.seq) throw new Error("Out-of-order state");
    if (boundary) {
      if (['instanceId','seq','deckId','mode'].some(key => boundary[key] !== p[key])) throw new Error('Lifecycle event does not match its following state');
      console.log(`PASS: presentation.${boundary.mode === 'presenting' ? 'start' : 'stop'} followed by matching state.`);
      boundary = null;
    }
    lastState = p;
  }
  if (event.type === 'previews.manifest') {
    if (await hash(new TextEncoder().encode(canonicalManifest(p.deckId,p.slides))) !== p.manifestHash) throw new Error('Manifest hash mismatch');
    manifest = p;
    const referenced = new Set(p.slides.map(s=>s.contentHash));
    if(p.slides.every(s=>s.contentHash)) for(const key of cache.keys()) if(!referenced.has(key))cache.delete(key);
    const missing = [...new Set(p.slides.filter(s=>s.contentHash && !cache.has(s.contentHash)).map(s=>s.contentHash))];
    if(missing.length) send('previews.request',{syncId:p.syncId,manifestHash:p.manifestHash,hashes:missing});
    else confirm();
  }
}
function send(type,payload) { socket.send(JSON.stringify({v:1,type,payload})); }
function confirm() {
  if(manifest?.slides.every(s=>s.contentHash && cache.has(s.contentHash))) {
    send('previews.ready',{syncId:manifest.syncId,manifestHash:manifest.manifestHash});
    console.log(`PASS: complete ordered cache (${manifest.slides.length} slides), ${receivedBytes} image bytes received this run.`);
  }
}
async function receiveImage(data) {
  const result = await readPreviewPacket(data,manifest);
  if(!result)return;
  cache.set(result.header.contentHash,result.bytes); receivedBytes+=result.bytes.length;
  send('previews.received',{syncId:manifest.syncId,contentHash:result.header.contentHash});
  if(outputDirectory){ await mkdir(outputDirectory,{recursive:true}); await writeFile(join(outputDirectory,`${result.header.contentHash}.webp`),result.bytes); }
  console.log(`PASS: binary WebP ${result.bytes.length} bytes, SHA-256 and dimensions verified.`);
  confirm();
}

async function end() {
  if (ending) return;
  ending = true;
  clearInterval(heartbeat);
  try { await fetch(`${base}/v1/sessions/${pairing.sessionId}`, { method: "DELETE", headers: { Authorization: `Bearer ${pairing.phoneToken}` } }); }
  finally { socket?.close(); input.close(); }
}
connect();
const heartbeat = setInterval(() => {
  if (socket?.readyState === WebSocket.OPEN) socket.send(JSON.stringify({ v: 1, type: "heartbeat" }));
}, 20_000);
const input = createInterface({ input: process.stdin });
input.on("line", line => {
  if (line === "end") end().catch(() => {});
  else if (line === "reconnect") {
    if (socket.readyState === WebSocket.CLOSED) connect();
    else { reconnecting = true; socket.close(); }
  } else if (["next", "previous"].includes(line) && approved && socket.readyState === WebSocket.OPEN) {
    socket.send(JSON.stringify({ v: 1, type: `slide.${line}` }));
  }
});
process.on("SIGINT", () => end().catch(() => {}));

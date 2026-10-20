// Interactive phone for live extension/backend verification. Node 22+, no deps.
// Credentials remain in memory. Optional output directory saves fetched PNGs.
import { createHash } from "node:crypto";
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
let socket, approved = false, lastState, reconnecting = false, ending = false;
function connect() {
  socket = new WebSocket(`${base.replace(/^http/, "ws")}/v1/ws`);
  socket.onopen = () => socket.send(JSON.stringify({ v: 1, type: "authenticate", payload: { token: pairing.phoneToken } }));
  socket.onmessage = ({ data }) => receive(JSON.parse(data)).catch(() => console.error("FAIL: preview verification or download failed."));
  socket.onerror = () => console.error("Phone socket failed.");
  socket.onclose = () => {
    approved = false;
    if (reconnecting && !ending) { reconnecting = false; setTimeout(connect, 500); }
    else if (!ending) console.log("Phone socket closed. Type reconnect or end.");
  };
}
async function receive(event) {
  const p = event.payload;
  if (event.type === "connection.ready") { approved = p.state === "approved"; lastState = null; }
  if (event.type === "pairing.approved") approved = true;
  if (event.type !== "heartbeat.ack") console.log(JSON.stringify(event));
  if (event.type === "presentation.state") {
    if (lastState?.instanceId === p.instanceId && p.seq <= lastState.seq) throw new Error("Out-of-order state");
    lastState = p;
  }
  if (event.type === "preview.available") {
    const expected = `/v1/previews/${pairing.sessionId}/${p.previewId}`;
    if (p.downloadPath !== expected || !/^[a-f0-9]{64}$/.test(p.previewId) || !/^[A-Za-z0-9_.-]{1,160}$/.test(p.slideId)) throw new Error("Invalid metadata");
    const image = await fetch(`${base}${expected}`, { headers: { Authorization: `Bearer ${pairing.phoneToken}` } });
    if (!image.ok || !image.headers.get("content-type")?.startsWith("image/png")) throw new Error("Image unavailable");
    const bytes = Buffer.from(await image.arrayBuffer());
    if (bytes.length > 524_288 || createHash("sha256").update(bytes).digest("hex") !== p.contentHash ||
      bytes.readUInt32BE(16) !== p.width || bytes.readUInt32BE(20) !== p.height) throw new Error("Image does not match metadata");
    if (outputDirectory) { await mkdir(outputDirectory, { recursive: true }); await writeFile(join(outputDirectory, `${p.slideId}.png`), bytes); }
    console.log(`PASS: ${p.slideId}, ${p.width} × ${p.height}, ${bytes.length} bytes, SHA-256 verified.`);
  }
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

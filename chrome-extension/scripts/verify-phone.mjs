// Simulated phone: curl requests pairing; Node 22+ verifies authenticated WSS.
// The temporary phone credential stays in memory and is never printed.
import { execFileSync } from "node:child_process";
import { BACKEND_URL } from "./connection.js";

const code = process.argv[2];
if (!/^\d{4}$/.test(code ?? "")) {
  console.error("Usage: node chrome-extension/scripts/verify-phone.mjs FOUR_DIGIT_CODE");
  process.exit(1);
}
let raw;
try {
  raw = execFileSync("curl", ["--fail-with-body", "--silent", "--show-error", "--max-time", "15",
    "--request", "POST", `${BACKEND_URL}/v1/pairing-requests`,
    "--header", "Content-Type: application/json",
    "--data", JSON.stringify({ code, deviceLabel: "Curl test phone" })], { encoding: "utf8", timeout: 20_000 });
} catch {
  // Do not print child-process error objects, which can contain raw responses.
  console.error("Curl pairing failed. Check the current code and your connection.");
  process.exit(1);
}
const pairing = JSON.parse(raw);
console.log(JSON.stringify({ test: "curl pairing accepted", sessionId: pairing.sessionId,
  requestId: pairing.requestId, matchingPhrase: pairing.matchingPhrase }));

let ready = false;
let approved = false;
let desktopConnected = false;
let acknowledged = false;
const socket = new WebSocket(`${BACKEND_URL.replace("https:", "wss:")}/v1/ws`);
const deadline = setTimeout(() => {
  console.error("Timed out waiting for desktop approval and authenticated heartbeat.");
  socket.close();
  process.exitCode = 1;
}, 180_000);
const heartbeat = setInterval(() => {
  if (ready && socket.readyState === WebSocket.OPEN) socket.send(JSON.stringify({ v: 1, type: "heartbeat" }));
}, 20_000);
socket.onopen = () => socket.send(JSON.stringify({ v: 1, type: "authenticate", payload: { token: pairing.phoneToken } }));
socket.onmessage = ({ data }) => {
  const event = JSON.parse(data);
  console.log(JSON.stringify(event));
  if (event.type === "connection.ready") ready = true;
  if (event.type === "pairing.approved" || event.payload.state === "approved") approved = true;
  if (event.type === "peer.status") desktopConnected = event.payload.peerConnected;
  if (event.type === "heartbeat.ack") acknowledged = true;
  if (ready && approved && desktopConnected && acknowledged) {
    console.log("PASS: curl pairing, phone authentication, desktop approval, peer presence, heartbeat.");
    socket.close();
  }
};
socket.onerror = () => { console.error("Phone WebSocket failed."); process.exitCode = 1; };
socket.onclose = () => {
  clearTimeout(deadline);
  clearInterval(heartbeat);
  if (!(ready && approved && desktopConnected && acknowledged)) process.exitCode = 1;
};

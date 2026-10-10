import { PresenterConnection } from "./connection.js";

const connections = new Map();
const subscribers = new Map();
let operations = Promise.resolve();
// storage.session defaults to trusted extension contexts; explicitly keep it
// unavailable to content scripts. It clears when the extension/browser restarts.
const storageReady = chrome.storage.session.setAccessLevel({ accessLevel: "TRUSTED_CONTEXTS" });
const key = tabId => `presenter-pal:${tabId}`;
const enqueue = task => {
  const result = operations.then(task);
  operations = result.catch(() => {});
  return result;
};

async function getConnection(tabId) {
  await storageReady;
  if (connections.has(tabId)) return connections.get(tabId);
  const connection = new PresenterConnection({
    onSlide: command => {
      for (const port of subscribers.get(tabId) ?? []) {
        try { port.postMessage({ type: "slide", command }); } catch { /* Disconnected UI. */ }
      }
    },
    save: stored => stored ? chrome.storage.session.set({ [key(tabId)]: stored })
      : chrome.storage.session.remove(key(tabId)),
    publish: state => {
      for (const port of subscribers.get(tabId) ?? []) {
        try { port.postMessage({ type: "state", state }); } catch { /* Disconnected UI. */ }
      }
    },
  });
  connections.set(tabId, connection);
  const stored = await chrome.storage.session.get(key(tabId));
  connection.restore(stored[key(tabId)]);
  return connection;
}

chrome.runtime.onConnect.addListener(port => {
  const tabId = port.sender?.tab?.id;
  if (port.name !== "presenter-pal" || !Number.isInteger(tabId) ||
    !/^https:\/\/docs\.google\.com\/presentation\//.test(port.sender?.url ?? "")) {
    port.disconnect();
    return;
  }
  if (!subscribers.has(tabId)) subscribers.set(tabId, new Set());
  subscribers.get(tabId).add(port);
  port.onDisconnect.addListener(() => {
    subscribers.get(tabId)?.delete(port);
    if (!subscribers.get(tabId)?.size) subscribers.delete(tabId);
  });
  port.onMessage.addListener(message => {
    enqueue(async () => {
      const connection = await getConnection(tabId);
      try {
        switch (message?.type) {
          case "start": await connection.start(); break;
          case "decision":
            if (typeof message.approved !== "boolean" || typeof message.requestId !== "string") return;
            await connection.decide(message.requestId, message.approved);
            break;
          case "end": await connection.end(); break;
          default: return;
        }
        connection.update();
      } catch {
        connection.update({ error: "Could not complete the request. Check your connection and retry." });
      } finally {
        try { port.postMessage({ type: "complete" }); } catch { /* Closed dialog. */ }
      }
    }).catch(() => {
      try { port.postMessage({ type: "error", error: "Presenter Pal could not start. Reload this tab and retry." }); } catch {}
    });
  });
});

chrome.tabs.onRemoved.addListener(tabId => {
  enqueue(async () => {
    const connection = await getConnection(tabId);
    try { await connection.end(); } catch { connection.finish(); await connection.writes; }
    connections.delete(tabId);
    subscribers.delete(tabId);
  }).catch(() => {});
});

import { PresenterConnection } from "./connection.js";
import { PresentationCoordinator } from "./presentation.js";

const presentations = new Map();
const previewJobs = new Map();
const previewSent = new Map();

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
    onSync: () => { previewSent.delete(tabId); presentations.get(tabId)?.sync(); },
    onSlide: command => {
      if (!presentations.get(tabId)?.navigate(command)) connection.update({ presentationError: "Start a slideshow in this tab to use phone controls." });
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

function getPresentation(tabId) {
  if (!presentations.has(tabId)) presentations.set(tabId, new PresentationCoordinator({
    publish: state => connections.get(tabId)?.sendPresentation(state),
    status: state => {
      const connection = connections.get(tabId);
      connection?.update({ presentation: state, presentationError: "",
        ...(state.mode === "idle" ? { preview: null, previewStatus: "" } : {}) });
    },
    requestPreview: (port, state) => {
      const connection = connections.get(tabId);
      if (!connection?.canPresent() || !port || previewJobs.has(tabId)) return;
      const cacheKey = `${state.instanceId}:${state.slideId}`;
      const sent = previewSent.get(tabId);
      if (sent?.key === cacheKey && Date.now() - sent.time < 30_000) return;
      const requestId = crypto.randomUUID();
      const timer = setTimeout(() => { if (previewJobs.get(tabId)?.requestId === requestId) previewJobs.delete(tabId); }, 20_000);
      previewJobs.set(tabId, { port, state, requestId, timer });
      try { port.postMessage({ type: "preview.request", slideId: state.slideId, requestId }); }
      catch { clearTimeout(timer); previewJobs.delete(tabId); }
    },
  }));
  return presentations.get(tabId);
}

chrome.runtime.onConnect.addListener(port => {
  if (port.name !== "presenter-pal-player") return;
  const tabId = port.sender?.tab?.id;
  if (!Number.isInteger(tabId) || !/^https:\/\/docs\.google\.com\/presentation\//.test(port.sender?.url ?? "")) { port.disconnect(); return; }
  const presentation = getPresentation(tabId);
  port.onDisconnect.addListener(() => presentation.disconnect(port));
  // Restore an existing credential, but observing a deck never creates a session.
  enqueue(() => getConnection(tabId)).catch(() => {});
  port.onMessage.addListener(message => {
    if (message?.type === "observed") presentation.observe(port, message.state);
    if (message?.type === "navigation" && presentation.active === port && message.result === "unavailable") {
      connections.get(tabId)?.update({ presentationError: "Google Slides navigation controls are unavailable." });
    }
    if (message?.type === "preview") {
      const job = previewJobs.get(tabId);
      if (!job || job.port !== port || job.requestId !== message.requestId || job.state.slideId !== message.slideId) return;
      clearTimeout(job.timer); previewJobs.delete(tabId);
      if (presentation.instanceId !== job.state.instanceId || presentation.latest?.mode !== "presenting") return;
      const connection = connections.get(tabId);
      if (message.error) { connection?.update({ previewStatus: message.error }); return; }
      connection?.uploadPreview(job.state, message.dataUrl).then(uploaded => {
        if (!uploaded || presentation.instanceId !== job.state.instanceId) return;
        previewSent.set(tabId, { key: `${job.state.instanceId}:${job.state.slideId}`, time: Date.now() });
        if (presentation.latest.slideId === job.state.slideId) connection.update({ preview: message.dataUrl, previewStatus: "Static preview sent" });
        else presentation.sync();
      }).catch(() => connection.update({ previewStatus: "Preview upload failed; slide state is still synchronized." }));
    }
  });
});

chrome.runtime.onConnect.addListener(port => {
  if (port.name === "presenter-pal-player") return;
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
    presentations.delete(tabId); previewSent.delete(tabId);
    clearTimeout(previewJobs.get(tabId)?.timer); previewJobs.delete(tabId);
  }).catch(() => {});
});

import { PresenterConnection } from "./connection.js";
import { PresentationCoordinator } from "./presentation.js";
import "./slides-adapter.js";

const presentations = new Map();
const previewJobs = new Map();
const previewSent = new Map();
const catalogs = new Map();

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

async function exportSvg(senderUrl, slideId) {
  const response = await fetch(globalThis.PresenterSlides.exportUrl(new URL(senderUrl), slideId), {
    credentials: "include", cache: "no-store", signal: AbortSignal.timeout(15_000),
  });
  if (!response.ok || !response.headers.get("content-type")?.includes("image/svg+xml")) throw new Error(`Export status ${response.status}, ${response.headers.get("content-type")}`);
  const reader = response.body.getReader();
  const chunks = []; let size = 0;
  try {
    while (true) {
      const {done, value} = await reader.read(); if (done) break;
      size += value.byteLength;
      if (size > 8 * 1024 * 1024) throw new Error("Export exceeds preview budget");
      chunks.push(value);
    }
  } finally { await reader.cancel(); }
  return new Blob(chunks).text();
}

function requestPreviews(tabId, port, observed) {
  const connection = connections.get(tabId);
  if (!connection?.canPresent() || !connection.capabilities.includes("preview.http") || !port || previewJobs.has(tabId)) return;
  const ids = catalogs.get(tabId) ?? [];
  const index = ids.indexOf(observed.slideId);
  // Filmstrip neighbors are prefetch hints, never claimed as the next
  // navigable slide (skipped slides and virtualization can change that).
  const candidates = [observed.slideId, ...(index >= 0 ? [ids[index + 1], ids[index - 1]].filter(Boolean) : [])];
  if (!previewSent.has(tabId)) previewSent.set(tabId, new Map());
  const sent = previewSent.get(tabId);
  if (!connection.state.preview && Date.now() - (sent.get(`${observed.instanceId}:${observed.slideId}`) ?? 0) < 30_000) {
    connection.update({ previewStatus: "Static preview cached" });
  }
  const slideId = candidates.find(id => Date.now() - (sent.get(`${observed.instanceId}:${id}`) ?? 0) >= 30_000);
  if (!slideId) return;
  const state = { ...observed, slideId };
  const cacheKey = `${state.instanceId}:${slideId}`;
  const requestId = crypto.randomUUID();
  const timer = setTimeout(() => { if (previewJobs.get(tabId)?.requestId === requestId) previewJobs.delete(tabId); }, 45_000);
  previewJobs.set(tabId, { port, state, requestId, timer });
  // Downloads redirect away from the content-script origin. The worker uses
  // explicit Google host access; credentials never leave the browser.
  exportSvg(port.sender.url, state.slideId).then(svg => {
    if (previewJobs.get(tabId)?.requestId === requestId) port.postMessage({ type: "preview.request", slideId: state.slideId, requestId, svg });
  }).catch(error => {
    clearTimeout(timer);
    if (previewJobs.get(tabId)?.requestId !== requestId) return;
    previewJobs.delete(tabId);
    sent.set(cacheKey, Date.now());
    console.warn("Presenter Pal export failed", error.message);
    const presentation = presentations.get(tabId);
    if (presentation?.latest?.slideId === state.slideId) {
      connection.update({ previewStatus: "Google could not export this slide. Retry after checking access to this deck." });
    }
    if (presentation?.latest?.mode === "presenting") requestPreviews(tabId, presentation.active, presentation.latest);
  });
}

function getPresentation(tabId) {
  if (!presentations.has(tabId)) presentations.set(tabId, new PresentationCoordinator({
    publish: state => connections.get(tabId)?.sendPresentation(state),
    status: state => {
      const connection = connections.get(tabId);
      const changedSlide = connection?.state.presentation?.slideId !== state.slideId || connection?.state.presentation?.instanceId !== state.instanceId;
      connection?.update({ presentation: state, presentationError: "",
        ...(state.mode === "idle" || changedSlide ? { preview: null, previewStatus: "" } : {}) });
    },
    requestPreview: (port, state) => requestPreviews(tabId, port, state),
  }));
  return presentations.get(tabId);
}

chrome.runtime.onConnect.addListener(port => {
  if (port.name !== "presenter-pal-player") return;
  const tabId = port.sender?.tab?.id;
  if (!Number.isInteger(tabId) || !/^https:\/\/docs\.google\.com\/presentation\//.test(port.sender?.url ?? "")) { port.disconnect(); return; }
  const presentation = getPresentation(tabId);
  port.onDisconnect.addListener(() => {
    const job = previewJobs.get(tabId);
    if (job?.port === port) { clearTimeout(job.timer); previewJobs.delete(tabId); }
    if (port.sender.frameId === 0) catalogs.delete(tabId);
    presentation.disconnect(port);
  });
  // Restore an existing credential, but observing a deck never creates a session.
  enqueue(() => getConnection(tabId)).catch(() => {});
  port.onMessage.addListener(message => {
    if (message?.type === "catalog" && port.sender.frameId === 0 && Array.isArray(message.slideIds) &&
      message.slideIds.length <= 10_000 && message.slideIds.every(id => typeof id === "string" && globalThis.PresenterSlides.idPattern.test(id))) {
      catalogs.set(tabId, [...new Set(message.slideIds)]);
    }
    if (message?.type === "observed" && new URL(port.sender.url).pathname.includes(`/d/${message.state?.deckId}/`)) presentation.observe(port, message.state);
    if (message?.type === "navigation" && presentation.active === port && message.result === "unavailable") {
      connections.get(tabId)?.update({ presentationError: "Google Slides navigation controls are unavailable." });
    }
    if (message?.type === "preview") {
      const job = previewJobs.get(tabId);
      if (!job || job.port !== port || job.requestId !== message.requestId || job.state.slideId !== message.slideId) return;
      const done = () => {
        clearTimeout(job.timer);
        if (previewJobs.get(tabId) === job) previewJobs.delete(tabId);
        if (presentation.latest?.mode === "presenting") requestPreviews(tabId, presentation.active, presentation.latest);
      };
      if (presentation.instanceId !== job.state.instanceId || presentation.latest?.mode !== "presenting") { done(); return; }
      const connection = connections.get(tabId);
      if (message.error) {
        previewSent.get(tabId)?.set(`${job.state.instanceId}:${job.state.slideId}`, Date.now());
        if (presentation.latest.slideId === job.state.slideId) connection?.update({ previewStatus: message.error });
        done(); return;
      }
      connection?.uploadPreview(job.state, message.dataUrl).then(uploaded => {
        if (!uploaded || presentation.instanceId !== job.state.instanceId) {
          previewSent.get(tabId)?.set(`${job.state.instanceId}:${job.state.slideId}`, Date.now());
          return;
        }
        const sent = previewSent.get(tabId);
        sent?.set(`${job.state.instanceId}:${job.state.slideId}`, Date.now());
        while (sent?.size > 12) sent.delete(sent.keys().next().value);
        if (presentation.latest.slideId === job.state.slideId) connection.update({ preview: message.dataUrl, previewStatus: "Static preview sent" });

      }).catch(() => {
        previewSent.get(tabId)?.set(`${job.state.instanceId}:${job.state.slideId}`, Date.now());
        connection.update({ previewStatus: "Preview upload failed; slide state is still synchronized." });
      }).finally(done);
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
    presentations.delete(tabId); previewSent.delete(tabId); catalogs.delete(tabId);
    clearTimeout(previewJobs.get(tabId)?.timer); previewJobs.delete(tabId);
  }).catch(() => {});
});

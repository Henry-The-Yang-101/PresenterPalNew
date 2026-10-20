import { PresenterConnection } from "./connection.js";
import { PresentationCoordinator } from "./presentation.js";
import "./slides-adapter.js";
import { DeckSync } from "./deck-sync.js";

const presentations = new Map();
const decks = new Map();
const editors = new Map();
const jobs = new Map();
const presence = new Map();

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
    onSync: () => { decks.get(tabId)?.reconnect(); presentations.get(tabId)?.sync(); },
    onPreview: event => decks.get(tabId)?.receive(event),
    onSlide: command => {
      if (!presentations.get(tabId)?.navigate(command)) connection.update({ presentationError: "Start a slideshow in this tab to use phone controls." });
      for (const port of subscribers.get(tabId) ?? []) {
        try { port.postMessage({ type: "slide", command }); } catch { /* Disconnected UI. */ }
      }
    },
    save: stored => stored ? chrome.storage.session.set({ [key(tabId)]: stored })
      : chrome.storage.session.remove(key(tabId)),
    publish: state => {
      const signature = `${state.status}:${state.approved}:${state.peerConnected}`;
      if (presence.get(tabId) !== signature) { presence.set(tabId, signature); decks.get(tabId)?.reconnect(); }
      try { editors.get(tabId)?.postMessage({ type: 'editor.config', enabled: !!connection.session }); } catch {}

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
  if (response.status === 429) {
    const error = new Error('Google export rate limit');
    error.retryAfter = Math.min(120_000, Math.max(30_000, (Number(response.headers.get('retry-after')) || 30) * 1000));
    throw error;
  }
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

function askEditor(tabId, message) {
  const port = editors.get(tabId);
  if (!port) return Promise.reject(new Error('Open the Slides editor to prepare previews.'));
  const requestId = crypto.randomUUID();
  return new Promise((resolve, reject) => {
    const timer = setTimeout(() => { jobs.delete(requestId); reject(new Error('Google Slides preview preparation timed out. Cancel and retry.')); }, 45_000);
    jobs.set(requestId, { port, resolve, reject, timer });
    try { port.postMessage({ ...message, requestId }); }
    catch { clearTimeout(timer); jobs.delete(requestId); reject(new Error('Slides editor disconnected.')); }
  });
}
function getDeck(tabId, deckId) {
  if (decks.has(tabId)) return decks.get(tabId);
  const deck = new DeckSync({
    connection: connections.get(tabId),
    catalog: async catalogUrl => {
      const url = new URL(catalogUrl);
      if (url.origin !== 'https://docs.google.com' || !url.pathname.includes(`/d/${deckId}/htmlpresent`)) throw new Error('Invalid Slides catalog');
      const response = await fetch(url, { credentials:'include', cache:'no-store', signal:AbortSignal.timeout(15_000) });
      if (!response.ok) throw new Error('Google could not export the slide list.');
      const reader = response.body.getReader(); const chunks = []; let length = 0;
      try { for (;;) { const {done,value} = await reader.read(); if (done) break; length += value.length;
        if (length > 8 * 1024 * 1024) throw new Error('Slide catalog too large.'); chunks.push(value); } }
      finally { await reader.cancel(); }
      return askEditor(tabId, { type:'editor.catalog', html:await new Blob(chunks).text() });
    },
    render: async slideId => {
      const port = editors.get(tabId);
      const svg = await exportSvg(port.sender.url, slideId);
      return askEditor(tabId, { type:'preview.request', slideId, svg });
    },
    notify: (text, requestId) => {
      if (connections.get(tabId)?.state.previewStatus !== text) connections.get(tabId)?.update({ previewStatus:text });
      try { editors.get(tabId)?.postMessage({ type:'editor.progress', requestId, text }); } catch {}
    },
    release: (requestId, generation) => {
      try { editors.get(tabId)?.postMessage({ type:'editor.confirm', requestId, generation }); } catch {}
    },
  });
  deck.deckId = deckId; decks.set(tabId, deck); return deck;
}
setInterval(() => { for (const deck of decks.values()) deck.tick(); }, 250);

function getPresentation(tabId) {
  if (!presentations.has(tabId)) presentations.set(tabId, new PresentationCoordinator({
    publish: state => connections.get(tabId)?.sendPresentation(state),
    status: state => {
      const connection = connections.get(tabId);
      const changedSlide = connection?.state.presentation?.slideId !== state.slideId || connection?.state.presentation?.instanceId !== state.instanceId;
      connection?.update({ presentation: state, presentationError: "",
        ...(state.mode === "idle" || changedSlide ? { preview: null, previewStatus: "" } : {}) });
    },
    requestPreview: () => {},
  }));
  return presentations.get(tabId);
}

chrome.runtime.onConnect.addListener(port => {
  if (port.name !== "presenter-pal-player") return;
  const tabId = port.sender?.tab?.id;
  if (!Number.isInteger(tabId) || !/^https:\/\/docs\.google\.com\/presentation\//.test(port.sender?.url ?? "")) { port.disconnect(); return; }
  const presentation = getPresentation(tabId);
  port.onDisconnect.addListener(() => {
    for (const [id, job] of jobs) if (job.port === port) { clearTimeout(job.timer); jobs.delete(id); job.reject(new Error('Slides editor disconnected.')); }
    if (editors.get(tabId) === port) { editors.delete(tabId); decks.delete(tabId); }
    presentation.disconnect(port);
  });
  enqueue(() => getConnection(tabId)).catch(() => {});
  port.onMessage.addListener(message => {
    if (message?.type === 'preview' || message?.type === 'editor.catalog.result') {
      const job = jobs.get(message.requestId);
      if (!job || job.port !== port) return;
      jobs.delete(message.requestId); clearTimeout(job.timer);
      if (message.error) job.reject(new Error(message.error)); else job.resolve(message);
      return;
    }
    if (message?.type === 'editor.snapshot' && Array.isArray(message.slides) && message.slides.length <= 10_000 &&
        message.slides.every(s => globalThis.PresenterSlides.idPattern.test(s.slideId) && /^[a-f0-9]{64}$/.test(s.signature))) {
      enqueue(async () => {
        const connection = await getConnection(tabId);
        if (editors.has(tabId) && editors.get(tabId) !== port) return;
        editors.set(tabId, port);
        port.postMessage({ type:'editor.config', enabled:!!connection.session });
        const deckId = new URL(port.sender.url).pathname.match(/\/d\/([^/]+)/)?.[1];
        getDeck(tabId, deckId).snapshot(message);
      }).catch(() => {});
      return;
    }
    if (message?.type?.startsWith('editor.') && editors.get(tabId) === port) {
      enqueue(async () => {
        const deck = decks.get(tabId);
        if (message.type === 'editor.present' && typeof message.requestId === 'string') deck?.begin(message.requestId);
        if (message.type === 'editor.cancel') deck?.cancel();
        if (message.type === 'editor.confirm.result' && deck?.confirm(message.requestId, message.generation)) {
          port.postMessage({ type:'editor.release', requestId:message.requestId });
        }
      }).catch(() => {});
    }
    if (message?.type === "observed" && new URL(port.sender.url).pathname.includes(`/d/${message.state?.deckId}/`)) presentation.observe(port, message.state);
    if (message?.type === "navigation" && presentation.active === port && message.result === "unavailable") {
      connections.get(tabId)?.update({ presentationError: "Google Slides navigation controls are unavailable." });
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
    presentations.delete(tabId); decks.delete(tabId); editors.delete(tabId); presence.delete(tabId);
  }).catch(() => {});
});

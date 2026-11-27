import { PresenterConnection } from "./connection.js";
import { PresentationCoordinator } from "./presentation.js";
import "./slides-adapter.js";
import { DeckSync } from "./deck-sync.js";
import { GoogleExports } from "./google-exports.js";
import { SvgAssets, sendPreviewAsset } from "./svg-assets.js";

const googleExports = new GoogleExports();
const svgAssets = new SvgAssets();

const presentations = new Map();
const decks = new Map();
const editors = new Map();
const jobs = new Map();
const presence = new Map();

const connections = new Map();
const subscribers = new Map();
const toolbars = new Map();
function sendPhonePresence(tabId, state) {
  const connected = state?.status === "ready" && state.approved && state.peerConnected;
  try { toolbars.get(tabId)?.postMessage({ type: "phone.presence", connected }); } catch { /* Tab closed. */ }
}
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
    onSlide: (command, target) => {
      if (command === "slide.goto") {
        const manifest = decks.get(tabId)?.manifest;
        const index = manifest?.slides.findIndex(slide => slide.slideId === target?.slideId) ?? -1;
        if (!target || manifest?.deckId !== target.deckId || index < 0) return;
        target = { ...target, slideNumber: index + 1 };
      }
      if (!presentations.get(tabId)?.navigate(command, target)) connection.update({ presentationError: "Start a slideshow in this tab to use phone controls." });
      for (const port of subscribers.get(tabId) ?? []) {
        try { port.postMessage({ type: "slide", command }); } catch { /* Disconnected UI. */ }
      }
    },
    onPointer: update => { presentations.get(tabId)?.pointer(update); },
    onPen: (type, input) => { presentations.get(tabId)?.pen(type, input); },
    save: stored => stored ? chrome.storage.session.set({ [key(tabId)]: stored })
      : chrome.storage.session.remove(key(tabId)),
    publish: state => {
      const signature = `${state.status}:${state.approved}:${state.peerConnected}`;
      if (presence.get(tabId) !== signature) {
        presence.set(tabId, signature);
        sendPhonePresence(tabId, state);
        decks.get(tabId)?.reconnect();
      }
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

function finishJob(requestId, error, result) {
  const job = jobs.get(requestId); if (!job) return;
  jobs.delete(requestId); clearTimeout(job.timer); job.controller.abort();
  if (error && job.kind === 'preview.request') { try { job.port.postMessage({ type: 'preview.cancel', requestId }); } catch {} }
  error ? job.reject(error) : job.resolve(result);
}
function invalidatePreviews(tabId) {
  for (const [id, job] of jobs) if (job.port.sender?.tab?.id === tabId && job.kind === 'preview.request') finishJob(id, new Error('Slide rendering was cancelled.'));
  try { editors.get(tabId)?.postMessage({ type: 'preview.cancel' }); } catch {}
}
function askEditor(tabId, message) {
  const port = editors.get(tabId);
  if (!port) return Promise.reject(new Error('Open the Slides editor to prepare previews.'));
  const requestId = crypto.randomUUID();
  return new Promise((resolve, reject) => {
    const timer = setTimeout(() => finishJob(requestId, new Error('Google Slides preview preparation timed out. Cancel and retry.')), 45_000);
    jobs.set(requestId, { port, resolve, reject, timer, kind: message.type, controller: new AbortController() });
    try { port.postMessage({ ...message, requestId }); }
    catch { finishJob(requestId, new Error('Slides editor disconnected.')); }
  });
}
function getDeck(tabId, deckId) {
  if (decks.has(tabId)) return decks.get(tabId);
  let scheduled = false;
  const deck = new DeckSync({
    connection: connections.get(tabId),
    wake: () => {
      if (scheduled) return;
      scheduled = true;
      setTimeout(() => {
        scheduled = false;
        if (decks.get(tabId) === deck) deck.tick();
      }, 0);
    },
    catalog: async catalogUrl => {
      const url = new URL(catalogUrl);
      if (url.origin !== 'https://docs.google.com' || !url.pathname.includes(`/d/${deckId}/htmlpresent`)) throw new Error('Invalid Slides catalog');
      const html = await googleExports.text(url.href, {
        contentType:'text/html', label:'Google slide list export', maxBytes:8 * 1024 * 1024,
      });
      return askEditor(tabId, { type:'editor.catalog', html });
    },
    render: slideId => askEditor(tabId, { type: 'preview.request', deckId, slideId, slideIds: [...deck.order], revision: deck.serverRevision }),
    invalidate: () => invalidatePreviews(tabId),
    notify: (text, requestId, status = 'progress', progress = null) => {
      const state = connections.get(tabId)?.state;
      if (state && (state.previewStatus !== text || state.previewProgress?.done !== progress?.done || state.previewProgress?.total !== progress?.total)) {
        connections.get(tabId).update({ previewStatus:text, previewProgress:progress });
      }
      try { editors.get(tabId)?.postMessage({ type:'editor.progress', requestId, text, progress, failed:status === 'error', waiting:status === 'waiting' }); } catch {}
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
        ...(state.mode === "idle" || changedSlide ? { preview: null } : {}) });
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
    for (const [id, job] of jobs) if (job.port === port) finishJob(id, new Error('Slides editor disconnected.'));
    if (editors.get(tabId) === port) { invalidatePreviews(tabId); editors.delete(tabId); decks.delete(tabId); }
    presentation.disconnect(port);
  });
  enqueue(() => getConnection(tabId)).catch(() => {});
  port.onMessage.addListener(message => {
    if (message?.type === 'preview.warmed') {
      if (editors.get(tabId) === port && connections.get(tabId)?.session) port.postMessage({ type: 'editor.scan' });
      return;
    }
    if (message?.type === 'preview.materialized') { const job = jobs.get(message.requestId); if (job?.port === port && job.kind === 'preview.request') port.postMessage({ type: 'editor.scan' }); return; }
    if (message?.type === 'preview.asset') { sendPreviewAsset({ jobs, assets: svgAssets, port, message }).catch(() => {}); return; }
    if (message?.type === 'preview' || message?.type === 'editor.catalog.result') {
      const job = jobs.get(message.requestId);
      if (!job || job.port !== port) return;
      if ((message.type === 'preview') !== (job.kind === 'preview.request')) return;
      if (message.type === 'preview' && !message.error && (typeof message.dataUrl !== 'string' || message.dataUrl.length > 700000 || !message.dataUrl.startsWith('data:image/webp;base64,') || !Number.isInteger(message.width) || !Number.isInteger(message.height) || message.width < 1 || message.width > 1600 || message.height < 1 || message.height > 1600)) { finishJob(message.requestId, new Error('The SVG renderer returned an invalid phone preview.')); return; }
      finishJob(message.requestId, message.error ? new Error(message.error) : null, message);
      return;
    }
    if (message?.type === 'editor.snapshot' && Array.isArray(message.slides) && message.slides.length <= 10_000 &&
        message.slides.every(s => globalThis.PresenterSlides.idPattern.test(s.slideId) && /^[a-f0-9]{64}$/.test(s.signature) &&
          (s.isSkipped === undefined || typeof s.isSkipped === 'boolean'))) {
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
  if (!Number.isInteger(tabId) ||
    !/^https:\/\/docs\.google\.com\/presentation\//.test(port.sender?.url ?? "")) {
    port.disconnect();
    return;
  }
  if (port.name === "presenter-pal-toolbar" && port.sender.frameId === 0) {
    toolbars.set(tabId, port);
    sendPhonePresence(tabId, connections.get(tabId)?.state);
    port.onDisconnect.addListener(() => {
      if (toolbars.get(tabId) === port) toolbars.delete(tabId);
    });
    return;
  }
  if (port.name !== "presenter-pal") { port.disconnect(); return; }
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
          case "end": invalidatePreviews(tabId); svgAssets.clear(); await connection.end(); break;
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
  invalidatePreviews(tabId);
  enqueue(async () => {
    const connection = await getConnection(tabId);
    try { await connection.end(); } catch { connection.finish(); await connection.writes; }
    connections.delete(tabId);
    subscribers.delete(tabId);
    presentations.delete(tabId); decks.delete(tabId); editors.delete(tabId); presence.delete(tabId);
  }).catch(() => {});
});

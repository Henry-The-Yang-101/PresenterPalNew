// Installed before Slides runs. Observe successful FontFace construction without
// changing its arguments, native instance, load() method or document.fonts.
(() => {
  if (!/\/edit(?:$|\/)/.test(location.pathname) || typeof FontFace !== 'function') return;
  const Native = FontFace, records = new Map(), limit = 32 * 1024 * 1024;
  const properties = ['family', 'weight', 'style', 'stretch', 'unicodeRange', 'variant', 'featureSettings', 'variationSettings', 'ascentOverride', 'descentOverride', 'lineGapOverride', 'sizeAdjust'];
  let retained = 0, serial = 0;
  const family = value => value.trim().replace(/^['"]|['"]$/g, '').toLowerCase();
  const Wrapped = new Proxy(Native, { construct(target, args, newTarget) {
    const font = Reflect.construct(target, args, newTarget);
    try {
      const source = args[1]; let data, kind, cost;
      if (typeof source === 'string') { kind = 'css'; cost = source.length * 2; data = source; }
      else if (source instanceof ArrayBuffer || ArrayBuffer.isView(source)) {
        kind = 'bytes'; cost = source.byteLength;
        if (cost <= limit) data = new Uint8Array(source instanceof ArrayBuffer ? source : source.buffer, source.byteOffset || 0, source.byteLength).slice();
      }
      if (!cost || cost > limit || !data) return font;
      while (records.size && (retained + cost > limit || records.size >= 256)) {
        const first = records.keys().next().value; retained -= records.get(first).cost; records.delete(first);
      }
      records.set(String(++serial), { font, data, kind, cost, base: document.baseURI }); retained += cost;
    } catch { /* Capturing must never break Google's successful constructor. */ }
    return font;
  } });
  window.FontFace = Wrapped;
  window.addEventListener('message', event => {
    const message = event.data;
    if (event.source !== window || event.origin !== location.origin || message?.type !== 'presenter-pal:font-source' ||
        !/^[a-f0-9-]{36}$/.test(message.id)) return;
    const respond = (value, transfer = []) => window.postMessage({ type: 'presenter-pal:font-source:result', id: message.id, ...value }, location.origin, transfer);
    try {
      if (message.operation === 'list' && Array.isArray(message.families) && message.families.length <= 256 &&
          message.families.every(value => typeof value === 'string' && value.length <= 300)) {
        const wanted = new Set(message.families.map(family)), faces = [];
        for (const [key, record] of records) {
          const font = record.font;
          if (!document.fonts.has(font) || font.status !== 'loaded' || !wanted.has(family(font.family))) continue;
          const face = { key, kind: record.kind, length: record.data.length ?? record.data.byteLength, base: record.base };
          for (const property of properties) if (typeof font[property] === 'string') face[property] = font[property];
          faces.push(face);
        }
        respond({ faces });
      } else if (message.operation === 'read' && typeof message.key === 'string' && Number.isSafeInteger(message.offset) && message.offset >= 0) {
        const record = records.get(message.key);
        if (!record || !document.fonts.has(record.font) || record.font.status !== 'loaded') throw new Error('The captured font source is no longer available.');
        const length = record.data.length ?? record.data.byteLength;
        if (message.offset >= length) throw new Error('Invalid font source offset.');
        // Chunk only recorded sources. This bridge cannot fetch arbitrary URLs.
        const chunk = record.data.slice(message.offset, message.offset + 192 * 1024);
        respond({ chunk, done: message.offset + chunk.length === length }, record.kind === 'bytes' ? [chunk.buffer] : []);
      }
    } catch { respond({ error: 'The captured font source could not be read.' }); }
  });
})();

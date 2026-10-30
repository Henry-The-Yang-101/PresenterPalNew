(() => {
  const NS = 'http://www.w3.org/2000/svg', XLINK = 'http://www.w3.org/1999/xlink';
  const presentation = ('color fill fill-opacity fill-rule stroke stroke-width stroke-opacity stroke-linecap stroke-linejoin stroke-miterlimit stroke-dasharray stroke-dashoffset ' +
    'opacity visibility display clip-path clip-rule mask filter marker-start marker-mid marker-end paint-order vector-effect ' +
    'font-family font-size font-style font-weight font-stretch font-variant font-feature-settings font-kerning font-variation-settings ' +
    'letter-spacing word-spacing text-anchor text-decoration dominant-baseline alignment-baseline baseline-shift white-space direction unicode-bidi writing-mode ' +
    'stop-color stop-opacity flood-color flood-opacity lighting-color text-decoration-color text-decoration-style text-decoration-thickness color-interpolation color-interpolation-filters shape-rendering text-rendering image-rendering mix-blend-mode isolation').split(' ');
  const inherited = new Set(('color fill fill-opacity fill-rule stroke stroke-width stroke-opacity stroke-linecap stroke-linejoin stroke-miterlimit stroke-dasharray stroke-dashoffset font-family font-size font-style font-weight font-stretch font-variant font-feature-settings font-kerning font-variation-settings letter-spacing word-spacing text-anchor text-decoration visibility clip-rule marker-start marker-mid marker-end paint-order text-rendering image-rendering shape-rendering color-interpolation color-interpolation-filters direction writing-mode').split(' '));
  const genericFonts = new Set(['serif', 'sans-serif', 'monospace', 'cursive', 'fantasy', 'system-ui', 'arial', 'helvetica', 'times new roman', 'times', 'courier new', 'courier', 'verdana', 'georgia', 'tahoma', 'trebuchet ms']);
  const elements = root => [root, ...Array.from(root.getElementsByTagName('*'))];
  const getHref = node => node.getAttribute('href') || node.getAttributeNS(XLINK, 'href');
  const href = (node, value) => { node.removeAttributeNS(XLINK, 'href'); node.setAttribute('href', value); };
  const fontFamilies = root => [...new Set(elements(root).filter(node => ['text', 'tspan', 'textPath'].includes(node.localName)).flatMap(node =>
    (node.style?.getPropertyValue('font-family') || node.getAttribute('font-family') || '').split(',').map(value => value.trim().replace(/^['"]|['"]$/g, '').toLowerCase())).filter(Boolean))];
  function parse(source) {
    if (/<!DOCTYPE|<!ENTITY/i.test(source)) throw new Error('SVG document type/entity declarations are not supported.');
    const doc = new DOMParser().parseFromString(source, 'image/svg+xml');
    if (doc.getElementsByTagName('parsererror').length || doc.documentElement?.localName !== 'svg' || doc.documentElement.namespaceURI !== NS) throw new Error('Invalid SVG dependency.');
    return doc.documentElement;
  }
  function dataUrl(bytes, type) {
    let binary = ''; for (let i = 0; i < bytes.length; i += 8192) binary += String.fromCharCode(...bytes.subarray(i, i + 8192));
    return `data:${type};base64,${btoa(binary)}`;
  }
  function imageType(bytes) {
    const head = String.fromCharCode(...bytes.subarray(0, 16));
    if (bytes[0] === 0x89 && head.slice(1, 8) === 'PNG\r\n\x1a\n') return 'image/png';
    if (bytes[0] === 0xff && bytes[1] === 0xd8 && bytes[2] === 0xff) return 'image/jpeg';
    if (/^GIF8[79]a/.test(head)) return 'image/gif';
    if (head.startsWith('RIFF') && head.slice(8, 12) === 'WEBP') return 'image/webp';
    if (head.startsWith('BM')) return 'image/bmp';
    if (head.slice(4, 8) === 'ftyp' && ['avif', 'avis'].includes(head.slice(8, 12))) return 'image/avif';
    return '';
  }
  function unescapeCss(value) {
    return value.replace(/\\([\da-f]{1,6})\s?|\\([^\n\r\f])/gi, (_, hex, character) => hex ? String.fromCodePoint(parseInt(hex, 16) || 0xfffd) : character);
  }
  async function cssUrls(value, resolve) {
    const pattern = /url\(\s*(?:"((?:\\.|[^"\\])*)"|'((?:\\.|[^'\\])*)'|([^)]*?))\s*\)/gi;
    let result = '', last = 0;
    for (const match of value.matchAll(pattern)) {
      result += value.slice(last, match.index) + `url("${(await resolve(unescapeCss((match[1] ?? match[2] ?? match[3]).trim()))).replace(/"/g, '%22')}")`;
      last = match.index + match[0].length;
    }
    result += value.slice(last);
    if (/url\s*\(/i.test(result.replace(pattern, ''))) throw new Error('Unsupported SVG resource URL syntax.');
    return result;
  }
  function fontSourceParts(value) {
    const parts = []; let start = 0, depth = 0, quote = '', escaped = false;
    for (let index = 0; index < value.length; index++) {
      const char = value[index];
      if (escaped) { escaped = false; continue; }
      if (char === '\\') { escaped = true; continue; }
      if (quote) { if (char === quote) quote = ''; continue; }
      if (char === '"' || char === "'") quote = char;
      else if (char === '(') depth++;
      else if (char === ')') { if (--depth < 0) throw new Error('Invalid slide font source.'); }
      else if (char === ',' && depth === 0) { parts.push(value.slice(start, index).trim()); start = index + 1; }
    }
    if (quote || depth || escaped) throw new Error('Invalid slide font source.');
    parts.push(value.slice(start).trim());
    // local() depends on the computer running the SVG. Only exact URL sources
    // can supply portable bytes; CSS lists these as alternatives, not requirements.
    return parts.filter(part => /^url\(/i.test(part));
  }
  function fontIdentity(face) {
    const value = (key, fallback) => (face[key] || fallback).trim();
    const weight = value('weight', '400').replace(/^normal$/i, '400').replace(/^bold$/i, '700');
    const stretch = value('stretch', '100%').replace(/^normal$/i, '100%');
    // Keep distinct subsets and metrics. A captured regular Latin face must
    // never hide an unavailable bold/italic/Cyrillic face with the same name.
    const range = value('range', 'U+0-10FFFF').toUpperCase().replace(/\s/g, '').split(',').sort().join(',');
    return JSON.stringify([face.family.toLowerCase(), weight, value('style', 'normal'), stretch, range,
      ...['variant', 'featureSettings', 'variationSettings', 'ascentOverride', 'descentOverride', 'lineGapOverride'].map(key => value(key, 'normal')),
      value('sizeAdjust', '100%')]);
  }
  function fragment(value, base) {
    if (value.startsWith('#')) return value;
    const url = new URL(value, base), page = new URL(base);
    if (url.hash && url.origin === page.origin && url.pathname === page.pathname && url.search === page.search) return url.hash;
    return null;
  }
  // Copy the browser-resolved presentation properties before detaching. Geometry
  // stays in SVG user units; viewport CSS (width/height/position) is not copied.
  function snapshot(root, style = node => getComputedStyle(node), contentId) {
    const copy = root.cloneNode(true), original = elements(root), clones = elements(copy);
    const usedIds = new Set(original.filter(node => node.localName === 'use').map(node => getHref(node)).filter(value => value?.startsWith('#')).map(value => value.slice(1)));
    const contextual = node => {
      for (let current = node; current && current !== root; current = current.parentElement) {
        if (['defs', 'symbol', 'pattern', 'marker'].includes(current.localName) || usedIds.has(current.id)) return true;
      }
      return false;
    };
    for (let index = 0; index < original.length; index++) {
      const node = original[index], clone = clones[index], computed = style(node);
      if (!computed || !clone.style) continue;
      for (const property of presentation) {
        // Resolving inherited paint on definition paths here would override the
        // referencing <use>'s fill/font/color in its SVG shadow tree. Keep the
        // authored attributes/inline styles in these context-sensitive subtrees.
        if (contextual(node) && inherited.has(property)) continue;
        const value = computed.getPropertyValue(property);
        if (value) clone.style.setProperty(property, value);
      }
      if (index && computed.getPropertyValue('transform') !== 'none') {
        clone.style.setProperty('transform', computed.getPropertyValue('transform'));
        clone.style.setProperty('transform-origin', computed.getPropertyValue('transform-origin'));
        clone.style.setProperty('transform-box', computed.getPropertyValue('transform-box'));
      }
      // Slides creates these object wrappers for build animations. The authored
      // opacity/transform lives on their SVG contents/attributes. Flatten only
      // this recognized wrapper, never every transparent or hidden SVG element.
      if (/^i\d+$/.test(node.id) && Array.from(node.children).some(child => child.id === `a11y-${node.id}`)) {
        clone.style.setProperty('opacity', node.getAttribute('opacity') || '1');
        clone.style.setProperty('visibility', 'visible'); clone.style.setProperty('display', 'inline');
        clone.style.removeProperty('transform'); clone.style.removeProperty('transform-origin');
        clone.style.removeProperty('clip-path');
      }
    }
    if (contentId) scopeSlide(copy, contentId);
    return copy;
  }
  function scopeSlide(root, contentId) {
    const matches = elements(root).filter(node => node.localName === 'g' && node.getAttribute('id') === contentId);
    if (matches.length !== 1) throw new Error('The authored slide group is missing or ambiguous.');
    // Filmstrip SVGs also contain editor decorations outside this group, e.g.
    // the skipped-slide scrim and hide_slide.png eye icon. Keep the authored
    // scene, its ancestor transforms/clips, and sibling SVG definitions only.
    const definitions = new Set(['defs', 'style', 'clippath', 'mask', 'lineargradient', 'radialgradient', 'pattern', 'filter', 'marker', 'symbol']);
    for (let current = matches[0]; current !== root; current = current.parentNode) {
      const parent = current.parentNode;
      if (!parent) throw new Error('The authored slide group is detached.');
      for (const sibling of Array.from(parent.childNodes)) {
        if (sibling !== current && !definitions.has(sibling.localName?.toLowerCase())) parent.removeChild(sibling);
      }
    }
    return root;
  }
  class Packager {
    constructor({ read, base, fontFaces = [], readLocal }) {
      Object.assign(this, { read, base, fontFaces, readLocal }); this.resources = new Map(); this.serial = 0;
    }
    async load(url, kind = 'image') {
      if (url.protocol === 'data:' || url.protocol === 'blob:') {
        const response = await fetch(url.href), blob = await response.blob();
        return { type: blob.type.split(';')[0].trim().toLowerCase(), bytes: new Uint8Array(await blob.arrayBuffer()) };
      }
      if (url.protocol === 'filesystem:' && this.readLocal) return this.readLocal(url.href, kind);
      if (url.protocol !== 'https:') throw new Error('Unsupported slide dependency URL scheme.');
      try { return await this.read(url.href); }
      catch (error) {
        if (error.name === 'AbortError') throw error;
        throw new Error(`Slide ${kind} dependency failed: ${error.message}`);
      }
    }
    async resource(value, base, kind = 'image', chain = []) {
      const local = fragment(value, base); if (local) return local;
      const url = new URL(value, base);
      if (chain.includes(url.href) || chain.length >= 8) throw new Error('A slide dependency contains a recursive resource cycle.');
      const key = `${kind}:${url.href}`;
      if (!this.resources.has(key)) this.resources.set(key, (async () => {
        const item = { ...await this.load(url, kind) };
        // Chrome's legacy filesystem can lose the original Blob MIME type.
        // Recognize standard raster signatures; do not treat login HTML or an
        // arbitrary opaque payload as an image just because its URL says so.
        if (!item.type || item.type === 'application/octet-stream') item.type = kind === 'font' ? 'application/octet-stream' : imageType(item.bytes);
        if (kind === 'font') {
          if (!(item.type.startsWith('font/') || /^(application\/(?:font-woff|font-sfnt|x-font-ttf|x-font-opentype|x-font-woff|vnd.ms-fontobject|octet-stream))$/.test(item.type))) throw new Error('Invalid font dependency.');
        } else if (!item.type.startsWith('image/')) throw new Error('Invalid image dependency.');
        if (item.type === 'image/svg+xml') {
          const nested = parse(new TextDecoder().decode(item.bytes));
          await this.inline(nested, url.href, [...chain, url.href]);
          return dataUrl(new TextEncoder().encode(new XMLSerializer().serializeToString(nested)), 'image/svg+xml') + url.hash;
        }
        return dataUrl(item.bytes, item.type) + url.hash;
      })());
      return this.resources.get(key);
    }
    async importReference(node, value, base, chain) {
      const url = new URL(value, base), id = decodeURIComponent(url.hash.slice(1)); url.hash = '';
      if (chain.includes(url.href) || chain.length >= 8) throw new Error('Recursive external SVG reference.');
      const item = await this.load(url);
      if (item.type !== 'image/svg+xml') throw new Error('External SVG use returned a non-SVG resource.');
      const external = parse(new TextDecoder().decode(item.bytes));
      await this.inline(external, url.href, [...chain, url.href]);
      // Rules in an external <use> shadow tree have their own scope; copying them
      // into the parent would change unrelated shapes. Reject that rare case.
      if (external.getElementsByTagName('style').length) throw new Error('External SVG symbols with stylesheets are not supported.');
      const rootId = external.getAttribute('id');
      const prefix = `pp-dependency-${++this.serial}-`, ids = new Map();
      for (const element of elements(external)) if (element.getAttribute('id')) { const id = element.getAttribute('id'); ids.set(id, prefix + id); element.setAttribute('id', prefix + id); }
      if (rootId) ids.set(rootId, prefix + 'root');
      for (const element of elements(external)) for (const attribute of Array.from(element.attributes)) {
        let value = attribute.value.replace(/url\(["']?#([^)'"\s]+)["']?\)/g, (all, key) => ids.has(key) ? `url(#${ids.get(key)})` : all);
        if (value.startsWith('#') && ids.has(value.slice(1))) value = '#' + ids.get(value.slice(1));
        element.setAttributeNS(attribute.namespaceURI, attribute.name, value);
      }
      const symbol = node.ownerDocument.createElementNS(NS, 'symbol'); symbol.setAttribute('id', prefix + 'root');
      for (const attribute of Array.from(external.attributes)) if (!['id', 'xmlns', 'xmlns:xlink', 'width', 'height', 'x', 'y'].includes(attribute.name)) symbol.setAttributeNS(attribute.namespaceURI, attribute.name, attribute.value);
      while (external.firstChild) symbol.appendChild(external.firstChild);
      let owner = node; while (owner.parentNode?.nodeType === 1) owner = owner.parentNode;
      owner.insertBefore(symbol, owner.firstChild);
      if (id && !ids.has(id)) throw new Error('External SVG symbol is missing.');
      return '#' + (id ? ids.get(id) : symbol.getAttribute('id'));
    }
    async inline(root, base = this.base, chain = []) {
      for (const node of elements(root)) {
        if (!node.parentNode && node !== root) continue;
        const tag = node.localName.toLowerCase();
        if (['script', 'animate', 'animatetransform', 'animatemotion', 'set', 'discard'].includes(tag)) { node.parentNode?.removeChild(node); continue; }
        if (tag === 'foreignobject') throw new Error('An embedded HTML object has no supported static SVG representation.');
        for (const attribute of Array.from(node.attributes)) {
          if (/^on/i.test(attribute.localName) || ['base', 'src', 'srcset'].includes(attribute.localName)) node.removeAttributeNS(attribute.namespaceURI, attribute.localName);
        }
        const link = getHref(node);
        if (link) {
          if (tag === 'a') { node.removeAttribute('href'); node.removeAttributeNS(XLINK, 'href'); }
          else if (['image', 'feimage'].includes(tag)) href(node, await this.resource(link, base, 'image', chain));
          else {
            const local = fragment(link, base);
            if (local) href(node, local);
            else if (tag === 'use') href(node, await this.importReference(node, link, base, chain));
            else throw new Error(`Unsupported external SVG ${tag} reference.`);
          }
        }
        if (tag === 'style') {
          if (/@import/i.test(node.textContent)) throw new Error('Nested SVG stylesheet imports are not supported.');
          node.textContent = await cssUrls(node.textContent, value => this.resource(value, base, /@font-face/i.test(node.textContent) ? 'font' : 'image', chain));
        }
        for (const attr of Array.from(node.attributes)) if (/url\s*\(/i.test(attr.value)) {
          node.setAttributeNS(attr.namespaceURI, attr.name, await cssUrls(attr.value, value => {
            const local = fragment(value, base); if (local) return local;
            if (new URL(value, base).hash) return this.importReference(node, value, base, chain);
            throw new Error('An external SVG paint/filter reference has no definition ID.');
          }));
        }
      }
      // Detect dangling references rather than silently losing masks or glyphs.
      const ids = new Set(elements(root).map(e => e.getAttribute('id')).filter(Boolean));
      for (const node of elements(root)) for (const attr of Array.from(node.attributes)) {
        const refs = [...attr.value.matchAll(/url\(["']?#([^)'"\s]+)["']?\)/g)].map(m => m[1]);
        if (['href', 'xlink:href'].includes(attr.name) && attr.value.startsWith('#')) refs.push(attr.value.slice(1));
        if (refs.some(id => !ids.has(decodeURIComponent(id)))) throw new Error('An SVG clip, mask, gradient or symbol definition is missing.');
      }
      return root;
    }
    async font(candidates) {
      // Google can expose both an expired filesystem CSS rule and a captured
      // source for the same face. Prefer already captured bytes, and require
      // one readable exact source per complete descriptor identity.
      const priority = face => face.kind === 'bytes' ? 0 : /^\s*url\(\s*["']?data:/i.test(face.src) ? 1 : face.kind === 'css' ? 2 : 3;
      let failure = new Error('A required slide font has no downloadable source.');
      for (const face of [...candidates].sort((a, b) => priority(a) - priority(b))) {
        let sources;
        try { sources = fontSourceParts(face.src); }
        catch (error) { failure = error; continue; }
        for (const source of sources) {
          try {
            const embedded = await cssUrls(source, url => this.resource(url, face.base, 'font'));
            return { face, embedded };
          } catch (error) {
            if (error.name === 'AbortError') throw error;
            failure = error;
          }
        }
      }
      const face = candidates[0];
      throw new Error(`The font “${face.family}” (weight ${face.weight || 'normal'}, style ${face.style || 'normal'}, range ${face.range || 'all'}) could not be embedded. ${failure.message}`);
    }
    async fonts(root) {
      const text = elements(root).filter(node => ['text', 'tspan', 'textPath'].includes(node.localName));
      if (!text.length) return;
      const used = new Set(fontFamilies(root));
      const selected = this.fontFaces.filter(face => used.has(face.family.toLowerCase()));
      for (const family of used) if (!genericFonts.has(family) && !selected.some(face => face.family.toLowerCase() === family)) {
        throw new Error(`The font “${family}” cannot be embedded. Google must provide outlined text or an accessible font file.`);
      }
      const style = root.ownerDocument.createElementNS(NS, 'style');
      const rules = [], groups = new Map();
      for (const face of selected) {
        const key = fontIdentity(face);
        if (!groups.has(key)) groups.set(key, []);
        groups.get(key).push(face);
      }
      for (const candidates of groups.values()) {
        const { face, embedded } = await this.font(candidates);
        const family = face.family.replace(/["\\]/g, '\\$&');
        const extras = { 'font-variant': face.variant, 'font-feature-settings': face.featureSettings, 'font-variation-settings': face.variationSettings,
          'ascent-override': face.ascentOverride, 'descent-override': face.descentOverride, 'line-gap-override': face.lineGapOverride, 'size-adjust': face.sizeAdjust };
        const descriptors = Object.entries(extras).filter(([, value]) => value).map(([key, value]) => `${key}:${value};`).join('');
        rules.push(`@font-face{font-family:"${family}";src:${embedded};font-weight:${face.weight || 'normal'};font-style:${face.style || 'normal'};font-stretch:${face.stretch || 'normal'};${face.range ? `unicode-range:${face.range};` : ''}${descriptors}}`);
      }
      style.textContent = rules.join('\n'); root.insertBefore(style, root.firstChild);
    }
  }
  async function fontFaces(document, read, families) {
    const normalize = family => family.trim().replace(/^['"]|['"]$/g, '').toLowerCase();
    const wanted = families ? new Set(families.map(normalize)) : null;
    const faces = [], seen = new Set();
    if (wanted && !wanted.size) return faces;
    async function rules(list, base) {
      for (const rule of Array.from(list)) {
        if (rule.type === 5) {
          const family = rule.style.getPropertyValue('font-family').trim().replace(/^['"]|['"]$/g, '');
          if (!wanted || wanted.has(normalize(family))) faces.push({ family, src: rule.style.getPropertyValue('src'),
            weight: rule.style.getPropertyValue('font-weight'), style: rule.style.getPropertyValue('font-style'), stretch: rule.style.getPropertyValue('font-stretch'), range: rule.style.getPropertyValue('unicode-range'), base });
        }
        else if (rule.type === 3 && rule.href) await sheet(rule.styleSheet, new URL(rule.href, base).href);
        else if (rule.cssRules) await rules(rule.cssRules, base);
      }
    }
    async function sheet(sheet, base) {
      if (seen.has(base)) return; seen.add(base);
      let list;
      try { list = sheet.cssRules; }
      catch (error) {
        if (error.name !== 'SecurityError') throw error;
        // A cross-origin editor/account/extension stylesheet is not a slide
        // dependency. Never send arbitrary inaccessible CSS to the asset broker.
        // Only the explicit Google Fonts CSS endpoint can be downloaded, and
        // its family query must name a font used by this slide.
        let url; try { url = new URL(base); } catch { return; }
        if (url.origin !== 'https://fonts.googleapis.com' || url.username || url.password || url.port || !/^\/css2?$/.test(url.pathname)) return;
        const requested = url.searchParams.getAll('family').flatMap(value => value.split('|').map(part => normalize(part.split(':')[0])));
        if (wanted && !requested.some(family => wanted.has(family))) return;
        let item;
        try { item = await read(url.href); }
        catch (cause) { throw new Error(`Slide font stylesheet dependency failed: ${cause.message}`); }
        if (item.type !== 'text/css') throw new Error('A font stylesheet could not be loaded.');
        const source = new TextDecoder().decode(item.bytes);
        if (/@import/i.test(source)) throw new Error('An inaccessible font stylesheet contains unsupported imports.');
        const parsed = new CSSStyleSheet(); parsed.replaceSync(source);
        list = parsed.cssRules;
      }
      await rules(list, base);
    }
    for (const sheetValue of Array.from(document.styleSheets)) await sheet(sheetValue, sheetValue.href || document.baseURI + `#sheet-${seen.size}`);
    return faces;
  }
  function posterImage(object, poster, fit = 'contain', position = '50% 50%') {
    if (!['contain', 'cover', 'fill'].includes(fit)) throw new Error('Unsupported video poster fit.');
    const parts = position.trim().split(/\s+/), align = { '0%': 'Min', '50%': 'Mid', '100%': 'Max' };
    if (parts.length !== 2 || !align[parts[0]] || !align[parts[1]]) throw new Error('Unsupported video poster alignment.');
    const image = object.ownerDocument.createElementNS(NS, 'image');
    for (const attribute of Array.from(object.attributes)) image.setAttributeNS(attribute.namespaceURI, attribute.name, attribute.value);
    image.setAttribute('href', poster);
    image.setAttribute('preserveAspectRatio', fit === 'fill' ? 'none' : `x${align[parts[0]]}Y${align[parts[1]]} ${fit === 'cover' ? 'slice' : 'meet'}`);
    return image;
  }
  function posters(original, copy, wrapper) {
    const originals = Array.from(original.querySelectorAll('foreignObject')), clones = Array.from(copy.querySelectorAll('foreignObject'));
    for (let index = 0; index < originals.length; index++) {
      const object = originals[index], clone = clones[index], video = object.querySelector('video'), poster = video?.poster || object.querySelector('img')?.currentSrc;
      if (!poster) continue; // Packager fails explicitly on unsupported HTML.
      const media = video || object.querySelector('img'), style = original.ownerDocument.defaultView.getComputedStyle(media);
      const objectBox = object.getBoundingClientRect(), mediaBox = media.getBoundingClientRect();
      if (Math.abs(objectBox.width - mediaBox.width) > 2 || Math.abs(objectBox.height - mediaBox.height) > 2 ||
          Math.abs(objectBox.x - mediaBox.x) > 2 || Math.abs(objectBox.y - mediaBox.y) > 2 || style.transform !== 'none') {
        throw new Error('This HTML video poster has an unsupported inner layout or transform.');
      }
      const image = posterImage(clone, poster, style.objectFit, style.objectPosition);
      clone.replaceWith(image);
    }
    // Google often paints the video thumbnail in the SVG already. HTML players
    // must never silently replace that with a blank rectangle in our preview.
    for (const media of wrapper.querySelectorAll('video,iframe')) {
      if (original.contains(media)) continue;
      const box = media.getBoundingClientRect(); if (box.width < 1 || box.height < 1) continue;
      const represented = Array.from(original.querySelectorAll('image')).some(image => {
        const rect = image.getBoundingClientRect();
        return Math.abs(rect.x - box.x) < 3 && Math.abs(rect.y - box.y) < 3 && Math.abs(rect.width - box.width) < 3 && Math.abs(rect.height - box.height) < 3;
      });
      if (!represented) throw new Error('This video has no SVG thumbnail. Its HTML player cannot yet be placed faithfully in a static preview.');
    }
  }
  async function rasterize(root, makeCanvas = () => document.createElement('canvas')) {
    const box = root.getAttribute('viewBox')?.trim().split(/[ ,]+/).map(Number);
    if (box?.length !== 4 || !box.every(Number.isFinite) || box[2] <= 0 || box[3] <= 0) throw new Error('Invalid slide dimensions.');
    const ratio = box[3] / box[2];
    // Both peers accept up to 1600 pixels per axis. Fit without stretching;
    // the encoder can still shrink an image after exhausting WebP quality.
    const maxDimension = 1600;
    const width = Math.max(1, Math.min(maxDimension, Math.floor(maxDimension / ratio)));
    const height = Math.max(1, Math.min(maxDimension, Math.round(width * ratio)));
    root.setAttribute('width', String(width)); root.setAttribute('height', String(height));
    const url = URL.createObjectURL(new Blob([new XMLSerializer().serializeToString(root)], { type: 'image/svg+xml' }));
    try {
      const image = new Image();
      await new Promise((resolve, reject) => {
        const timer = setTimeout(() => reject(new Error('The self-contained SVG could not be decoded in time.')), 15_000);
        image.onload = () => { clearTimeout(timer); resolve(); }; image.onerror = () => { clearTimeout(timer); reject(new Error('The self-contained SVG could not be decoded.')); }; image.src = url;
      });
      const canvas = makeCanvas(); canvas.width = width; canvas.height = height;
      canvas.getContext('2d').drawImage(image, 0, 0, canvas.width, canvas.height);
      return await globalThis.PresenterPreviewCodec.encode(canvas, makeCanvas);
    } finally { URL.revokeObjectURL(url); }
  }
  globalThis.PresenterSvgRenderer = { snapshot, scopeSlide, Packager, rasterize, fontFaces, fontFamilies, cssUrls, parse, dataUrl, posterImage, posters };
})();

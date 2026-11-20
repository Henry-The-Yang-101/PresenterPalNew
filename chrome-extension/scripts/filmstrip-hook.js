// Runs in Slides' MAIN world. Only renders existing thumbnails; no extension
// APIs, arbitrary evaluation, asset proxy, scrolling or selection changes.
(() => {
  if (window !== window.top || !/\/edit(?:$|\/)/.test(location.pathname)) return;
  const requestType = 'presenter-pal:filmstrip-render', resultType = requestType + ':result';
  const idPattern = /^[A-Za-z0-9_.-]{1,160}$/;
  // Older compatibility profiles follow the preferred native event path.
  // Discovery never trial-calls unknown methods. Completion must come from
  // Google's render-complete callback (draw-started is not enough).
  const adapters = [
    { id: 'filmstrip-w8', update: 'w8', complete: 'lb', commit: 'oQa' },
    { id: 'filmstrip-L8', update: 'L8', complete: 'kb', commit: 'IQa' },
    // Verified in Slides: a9 delegates to the range updater; the render event
    // sets jb before dispatch, while drawImage sets only J. PQa commits Ca to V.
    { id: 'filmstrip-a9', update: 'a9', complete: 'jb', commit: 'PQa' },
  ];
  // Verified buffered-SVG commit operation, with minified member names captured
  // rather than assumed. Match the entire body: never trial-call candidate
  // methods or accept one merely because it mentions insertBefore.
  const member = '([A-Za-z_$][\\w$]*)';
  const commitBody = new RegExp('^(?:function(?:[A-Za-z_$][\\w$]*)?|[A-Za-z_$][\\w$]*)\\(\\)\\{this\\.' + member +
    '&&\\(this\\.' + member + '\\.insertBefore\\(this\\.\\1,this\\.\\2\\.firstChild\\),this\\.\\1=null\\);?\\}$');
  function methods(value) {
    const result = new Map();
    for (let proto = value, depth = 0; proto && depth < 8; proto = Object.getPrototypeOf(proto), depth++) {
      for (const [key, descriptor] of Object.entries(Object.getOwnPropertyDescriptors(proto))) {
        if (!result.has(key)) result.set(key, descriptor.value); // Accessors shadow base methods, without running them.
      }
    }
    return result;
  }
  function commitShape(fn) {
    if (typeof fn !== 'function') return;
    const source = Function.prototype.toString.call(fn);
    if (source.length > 400) return;
    const match = commitBody.exec(source.replace(/\s/g, ''));
    if (match && match[1] !== match[2]) return { fragment: match[1], container: match[2] };
  }
  const ident = '[A-Za-z_$][\\w$]*', capture = name => `(?<${name}>${ident})`;
  const noArgs = `(?:function(?:${ident})?|${ident})\\(\\)\\{`;
  const rangeBody = new RegExp(`^${noArgs}${capture('layout')}\\(this\\);${capture('render')}\\(this\\);?\\}$`);
  const rangeWrapper = new RegExp(`^${noArgs}this\\.${capture('attached')}\\(\\)&&\\(${ident}\\(this,!1\\),${ident}\\.prototype\\.${capture('update')}\\.call\\(this\\)\\);?\\}$`);
  // Some builds run one more helper before setting the draw-started flag.
  // Completion still requires the thumbnail's owned event registration.
  const drawBody = new RegExp(`^${noArgs}var${capture('self')}=this;${ident}\\(this\\);` +
    `this\\.${capture('notify')}&&${ident}\\(this\\.${capture('manager')},this\\.${capture('emitter')},` +
    `function\\(\\)\\{return\\k<self>\\.\\k<notify>\\(\\k<self>\\)\\}\\);` +
    `this\\.${ident}\\.${ident}\\(this\\.${ident}\\);(?:${ident}\\(this\\);)?this\\.${capture('started')}=!0;?\\}$`);
  const completeBody = new RegExp(`^function\\(${capture('event')}\\)\\{${capture('self')}\\.${capture('complete')}=!0;\\k<self>\\.${capture('emitter')}\\.dispatchEvent\\(\\k<event>\\);?\\}$`);
  const drainedBody = new RegExp(`^${noArgs}returnthis\\.${capture('buffer')}===null;?\\}$`);
  const data = (object, key) => object && typeof object === 'object' ? Object.getOwnPropertyDescriptor(object, key)?.value : undefined;
  const values = object => object && typeof object === 'object' ? Object.values(Object.getOwnPropertyDescriptors(object)).slice(0, 128).map(d => d.value) : [];
  function body(fn, limit = 2000) {
    if (typeof fn !== 'function') return '';
    const source = Function.prototype.toString.call(fn);
    return source.length <= limit ? source.replace(/\s/g, '') : '';
  }
  function ownedElements(value) {
    // The old Ba() DOM accessor is itself minified (and can become an unrelated
    // data field). Read only own data descriptors and native element identities.
    // Do not discover a replacement by trial-calling getters or other methods.
    return [...new Set(Object.values(Object.getOwnPropertyDescriptors(value)).slice(0, 512)
      .map(descriptor => descriptor.value).filter(node => node instanceof Element))];
  }
  function thumbnailNode(thumb, pane) {
    const nodes = ownedElements(thumb).filter(node => pane.contains(node) && idPattern.test(node.getAttribute('data-slide-page-id') || ''));
    return nodes.length === 1 ? nodes[0] : undefined;
  }
  function structuralUpdates(owner, pane) {
    // Link a two-call inherited range updater to the *registered* scroll
    // handler's render(this, void 0, true) call. Never invoke a candidate to
    // discover what it does. A subclass override must be the verified wrapper.
    const handlers = scrollEntries(pane).filter(entry => data(entry, 'handler') === owner)
      .map(entry => body(data(entry, 'listener'))).filter(source => source && !/["'`/]/.test(source));
    const effective = methods(owner), matches = new Set();
    for (let proto = owner, depth = 0; proto && depth < 8; proto = Object.getPrototypeOf(proto), depth++) {
      for (const [update, descriptor] of Object.entries(Object.getOwnPropertyDescriptors(proto))) {
        const base = descriptor.value, shape = rangeBody.exec(body(base))?.groups;
        if (!shape || shape.layout === shape.render || !handlers.some(source => new RegExp(`(?:^|[^\\w$])${shape.render.replace(/\$/g, '\\$')}\\(this,void0,!0\\)`).test(source))) continue;
        const selected = effective.get(update), wrapper = rangeWrapper.exec(body(selected))?.groups;
        const chain = [];
        for (let p = owner, d = 0; p && d < 8; p = Object.getPrototypeOf(p), d++) {
          const own = Object.getOwnPropertyDescriptor(p, update);
          if (own) chain.push(own.value);
        }
        if (selected === base || (wrapper?.update === update && chain[1] === base &&
            typeof effective.get(wrapper.attached) === 'function')) matches.add(update);
      }
    }
    return [...matches];
  }
  function drawingShape(thumb) {
    const source = body(methods(thumb).get('drawImage')), shape = drawBody.exec(source)?.groups;
    if (!shape) return;
    const manager = data(thumb, shape.manager), emitter = data(thumb, shape.emitter);
    if (!manager || manager === emitter || typeof methods(emitter).get('dispatchEvent') !== 'function' ||
        typeof data(thumb, shape.started) !== 'boolean') return;
    return { source, manager: shape.manager, emitter: shape.emitter, started: shape.started };
  }
  function completionFlags(thumb, drawing) {
    const flags = new Set(), manager = data(thumb, drawing.manager);
    // An owned listener manager contains maps of registration records. Each
    // record owns the callback. This is bounded descriptor traversal, not a
    // search through the document or the callback's inaccessible closure.
    for (const map of values(manager)) for (const record of values(map)) for (const fn of values(record)) {
      const shape = completeBody.exec(body(fn))?.groups;
      if (shape && shape.emitter === drawing.emitter && shape.complete !== drawing.started &&
          typeof data(thumb, shape.complete) === 'boolean') flags.add(shape.complete);
    }
    return [...flags];
  }
  function nativeCompletions(thumb, managerKey) {
    // Follow thumb -> owned manager -> registration -> source, and independently
    // thumb -> owned renderer -> the SAME source. Only the small completion
    // notification is inspected. drawImage's body may change freely, while
    // range updaters and commit functions may be renamed or removed entirely.
    const fields = Object.entries(Object.getOwnPropertyDescriptors(thumb)).slice(0, 128)
      .map(([key, descriptor]) => [key, descriptor.value]);
    const matches = new Map(); let budget = 4096;
    for (const [manager, value] of fields) {
      if ((managerKey && manager !== managerKey) || !value || typeof value !== 'object' || value instanceof Element) continue;
      for (const map of values(value)) for (const record of values(map)) {
        if (--budget < 0) return []; // Do not accept partial discovery as unique.
        const members = values(record);
        for (const fn of members) {
          const shape = completeBody.exec(body(fn))?.groups;
          if (!shape || typeof data(thumb, shape.complete) !== 'boolean') continue;
          const emitter = data(thumb, shape.emitter);
          if (!emitter || typeof methods(emitter).get('dispatchEvent') !== 'function') continue;
          const sources = members.filter(source => source && typeof source === 'object' && source !== emitter &&
            !(source instanceof Element) && typeof methods(source).get('dispatchEvent') === 'function');
          for (const source of new Set(sources)) for (const [renderer, object] of fields) {
            if (!object || typeof object !== 'object' || object instanceof Element || object === value || object === emitter) continue;
            if (!values(object).includes(source)) continue;
            const match = { manager, renderer, emitter: shape.emitter, complete: shape.complete };
            matches.set(JSON.stringify(match), match);
          }
        }
      }
    }
    return [...matches.values()];
  }
  function nativeProblem(thumb, pane, adapter) {
    if (!thumbnailNode(thumb, pane)) return 'thumbnail has no unique owned slide element in this pane';
    if (typeof methods(thumb).get('drawImage') !== 'function') return 'thumbnail drawing entry point missing';
    if (typeof data(thumb, adapter.complete) !== 'boolean') return 'thumbnail completion flag missing';
    const buffers = pendingSlots(thumb, pane);
    if (buffers.length !== 1 || buffers[0] !== adapter.buffer) return 'thumbnail pending SVG ownership mismatch';
    const commit = commitProblem(thumb, pane, adapter);
    if (commit) return commit;
    const evidence = nativeCompletions(thumb, adapter.manager);
    // Off-screen thumbnails may not have registered yet. A true flag is never
    // accepted without the matching renderer-owned completion registration.
    if (!evidence.length && !data(thumb, adapter.complete)) return;
    if (evidence.length !== 1 || ['manager', 'renderer', 'emitter', 'complete'].some(key => evidence[0][key] !== adapter[key])) {
      return 'thumbnail completion source ownership mismatch';
    }
  }
  function nativeAdapter(owner, pane, thumbs, checks) {
    if (typeof pane.dispatchEvent !== 'function' || !scrollEntries(pane).some(entry =>
      data(entry, 'handler') === owner && typeof data(entry, 'listener') === 'function')) return;
    const evidence = thumbs.slice(0, 8).flatMap(thumb => nativeCompletions(thumb));
    const unique = new Map(evidence.map(item => [JSON.stringify(item), item]));
    if (unique.size !== 1) {
      checks.add(`native: ${unique.size ? 'ambiguous' : 'no'} renderer-owned completion registration`); return;
    }
    const buffers = pendingSlots(thumbs[0], pane);
    if (buffers.length !== 1) { checks.add('native: no unique owned pending SVG field'); return; }
    const adapter = { id: 'filmstrip-native-scroll', native: true, buffer: buffers[0], ...unique.values().next().value };
    // Older builds leave a completed fragment for their thumbnail commit
    // method. Discover that verified operation separately from self-committing
    // builds; recognizing a buffer alone does not mean Google will drain it.
    if ([...methods(thumbs[0]).values()].some(fn => commitShape(fn))) {
      const buffered = renamedCommit(thumbs, pane, adapter);
      if (buffered.length !== 1) { checks.add('native: no unique owned buffered SVG commit'); return; }
      return buffered[0];
    }
    const problem = thumbs.map(thumb => nativeProblem(thumb, pane, adapter)).find(Boolean);
    if (problem) { checks.add(`native: ${problem}`); return; }
    return adapter;
  }
  function pendingSlots(thumb, pane) {
    const node = thumbnailNode(thumb, pane), slots = new Set();
    if (!node) return [];
    for (const fn of methods(thumb).values()) {
      // Identify the buffer through a read-only predicate or the legacy
      // insertion body. Neither is invoked during discovery.
      const key = drainedBody.exec(body(fn, 400))?.groups.buffer ?? commitShape(fn)?.fragment;
      if (!key) continue;
      const descriptor = Object.getOwnPropertyDescriptor(thumb, key);
      if (!descriptor || !('value' in descriptor)) continue;
      const value = descriptor.value;
      if (value === null || ((value instanceof DocumentFragment || value instanceof SVGElement) &&
          value.ownerDocument === node.ownerDocument && !value.isConnected)) slots.add(key);
    }
    return [...slots];
  }
  function drawingProblem(thumb, adapter) {
    if (!adapter.drawing) return;
    const shape = drawingShape(thumb);
    if (!shape || shape.source !== adapter.drawing.source) return 'thumbnail drawing implementation changed';
    // Undrawn thumbnails have no completion registration yet. Recheck after
    // drawImage installs it, before trusting the completion flag or committing.
    const flags = completionFlags(thumb, shape);
    if (thumb[adapter.started] && (flags.length !== 1 || flags[0] !== adapter.complete)) {
      return 'thumbnail completion registration mismatch';
    }
  }
  function structuralAdapters(owner, pane, thumbs, checks) {
    const updates = structuralUpdates(owner, pane);
    if (!updates.length) { checks.add('structural: no range updater linked to the scroll handler'); return []; }
    // At least one visible thumbnail must have Google's real registration.
    // An unregistered off-screen thumbnail cannot establish flag semantics.
    let hasDrawingShape = false;
    const evidence = thumbs.map(thumb => {
      const drawing = drawingShape(thumb);
      if (!drawing) return;
      hasDrawingShape = true;
      const flags = completionFlags(thumb, drawing);
      if (flags.length === 1) return { drawing, complete: flags[0] };
    }).find(Boolean);
    if (!evidence) {
      checks.add(hasDrawingShape ? 'structural: no owned completion registration' : 'structural: unrecognized thumbnail drawing method or ownership');
      return [];
    }
    return updates.flatMap(update => renamedCommit(thumbs, pane, { id: 'filmstrip-structural', update,
      started: evidence.drawing.started, complete: evidence.complete, drawing: evidence.drawing }));
  }
  function commitProblem(thumb, pane, adapter) {
    if (!adapter.shape) return;
    const { fragment, container } = adapter.shape;
    const shape = commitShape(methods(thumb).get(adapter.commit));
    if (shape?.fragment !== fragment || shape?.container !== container) return 'buffered SVG commit implementation changed';
    const pending = Object.getOwnPropertyDescriptor(thumb, fragment), target = Object.getOwnPropertyDescriptor(thumb, container);
    const node = thumbnailNode(thumb, pane), destination = target?.value, buffer = pending?.value;
    if (!pending || !target || !('value' in pending) || !('value' in target) || !pending.writable ||
        !node || destination?.nodeType !== 1 || destination.localName !== 'g' || !node.contains(destination) ||
        destination.ownerDocument !== node.ownerDocument || !pane.contains(node) ||
        (buffer !== null && (buffer?.nodeType !== 11 || buffer.ownerDocument !== node.ownerDocument))) return 'buffered SVG ownership mismatch';
  }
  function renamedCommit(thumbs, pane, adapter) {
    const matches = [];
    for (const [commit, fn] of methods(thumbs[0])) {
      const shape = commitShape(fn);
      if (!shape) continue;
      const candidate = { ...adapter, id: adapter.id + '-buffered-svg', commit, shape };
      if (thumbs.every(thumb => !thumbnailProblem(thumb, pane, candidate))) matches.push(candidate);
    }
    return matches;
  }
  function thumbnailReport(thumb) {
    // Only implementation metadata: no slide content, asset URLs or tokens.
    const entries = [...methods(thumb)], possibleCommits = [];
    for (const [name, fn] of entries) {
      if (typeof fn !== 'function') continue;
      const source = Function.prototype.toString.call(fn);
      if (source.includes('.insertBefore(') && source.length <= 600) possibleCommits.push({ name, source });
      if (possibleCommits.length === 5) break;
    }
    return { flags: Object.entries(Object.getOwnPropertyDescriptors(thumb)).filter(([, d]) => typeof d.value === 'boolean').map(([key]) => key),
      methods: entries.filter(([, fn]) => typeof fn === 'function').map(([key]) => key).slice(0, 150), possibleCommits };
  }
  class HookError extends Error {
    constructor(code, message, retryable = false) { super(message); Object.assign(this, { code, retryable }); }
  }
  const fail = (code, message, retryable) => { throw new HookError(code, message, retryable); };
  function pause(ms, signal) {
    signal.throwIfAborted();
    return new Promise((resolve, reject) => {
      const abort = () => { clearTimeout(timer); reject(signal.reason); };
      const timer = setTimeout(() => { signal.removeEventListener('abort', abort); resolve(); }, ms);
      signal.addEventListener('abort', abort, { once: true });
    });
  }
  function scrollEntries(pane) {
    const entries = [];
    // Closure's generated property suffix/name is only a hint. Use data
    // descriptors and the event map's pane ownership instead; never run getters.
    for (const key of Object.getOwnPropertyNames(pane)) {
      const map = Object.getOwnPropertyDescriptor(pane, key)?.value;
      const scroll = data(data(map, 'listeners'), 'scroll');
      if (data(map, 'src') !== pane || !Array.isArray(scroll)) continue;
      for (const entry of scroll) {
        if (data(entry, 'src') === pane && data(entry, 'handler') && typeof data(entry, 'handler') === 'object') entries.push(entry);
      }
    }
    return entries;
  }
  const candidates = pane => new Set(scrollEntries(pane).map(entry => data(entry, 'handler')));
  function thumbnailProblem(thumb, pane, adapter) {
    if (!thumb) return 'thumbnail missing';
    if (adapter.native) return nativeProblem(thumb, pane, adapter);
    for (const method of ['drawImage', adapter.commit]) if (typeof thumb[method] !== 'function') return `thumbnail.${method} missing`;
    for (const flag of [adapter.started ?? 'J', adapter.complete]) if (typeof thumb[flag] !== 'boolean') return `thumbnail.${flag} is not a completion/drawing flag`;
    if (!thumbnailNode(thumb, pane)) return 'thumbnail has no unique owned slide element in this pane';
    return drawingProblem(thumb, adapter) || commitProblem(thumb, pane, adapter);
  }
  const thumbnailMatches = (thumb, pane, adapter) => !thumbnailProblem(thumb, pane, adapter);
  function discover() {
    const pane = document.querySelector('.punch-filmstrip-scroll');
    if (!pane?.isConnected || pane.clientHeight <= 0) fail('FILMSTRIP_UNAVAILABLE', 'The filmstrip is unavailable or still initializing.', true);
    const matches = [], reports = [], checks = new Set(); let found = false, initializing = false;
    for (const owner of candidates(pane)) {
      found = true;
      const capabilities = methods(owner);
      const missing = ['getOffset', 'getHeight'].filter(key => typeof capabilities.get(key) !== 'function');
      if (missing.length) { checks.add(`controller methods missing: ${missing.join(', ')}`); continue; }
      if (!ownedElements(owner).includes(pane)) { checks.add('controller has no owned scroll-pane element'); continue; }
      if (!owner.thumbnails || typeof owner.thumbnails !== 'object') { checks.add('controller thumbnail collection missing'); continue; }
      const view = owner.getOffset();
      if (!view || !Object.keys(owner.thumbnails).length) { initializing = true; continue; }
      if (view.element !== pane || view.size !== owner.size || view.D) { checks.add('viewport ownership/layout mismatch'); continue; }
      if (typeof view.J !== 'function' || typeof view.R !== 'function') { checks.add('viewport count/offset readers missing'); continue; }
      if (view.R() !== pane.scrollTop || view.size?.F !== owner.getHeight() || !Number.isFinite(view.size.F) || view.size.F <= 0) {
        checks.add('viewport scroll offset/height mismatch'); continue;
      }
      const thumbs = Object.values(owner.thumbnails);
      if (reports.length < 2) reports.push(thumbs[0]);
      const native = nativeAdapter(owner, pane, thumbs, checks);
      if (native) { matches.push({ pane, owner, view, adapter: native, count: view.J() }); continue; }
      const failed = [];
      for (const adapter of adapters) {
        if (typeof owner[adapter.update] !== 'function') { checks.add(`${adapter.id}: controller.${adapter.update} missing`); continue; }
        const problem = thumbs.map(thumb => thumbnailProblem(thumb, pane, adapter)).find(Boolean);
        if (problem) { checks.add(`${adapter.id}: ${problem}`); failed.push(adapter); continue; }
        matches.push({ pane, owner, view, adapter, count: view.J() });
      }
      // The renamed-commit search changes only the commit method; drawing and true completion
      // must still match the verified adapter's J/kb or J/lb. It is a last resort: a verified
      // adapter that matches this controller outright makes it unnecessary.
      if (!matches.some(match => match.owner === owner)) {
        for (const adapter of failed) {
          if (typeof methods(thumbs[0]).get(adapter.commit) === 'function') continue;
          for (const variant of renamedCommit(thumbs, pane, adapter)) matches.push({ pane, owner, view, adapter: variant, count: view.J() });
        }
      }
      if (!matches.some(match => match.owner === owner)) {
        const variants = structuralAdapters(owner, pane, thumbs, checks);
        for (const variant of variants) matches.push({ pane, owner, view, adapter: variant, count: view.J() });
        if (!variants.length) checks.add('structural: no complete updater/drawing/buffered-commit adapter');
      }
    }
    if (matches.length > 1) fail('AMBIGUOUS_CONTROLLER', 'More than one supported filmstrip renderer matched; rendering was stopped.');
    if (matches.length === 1) return matches[0];
    if (initializing) fail('CONTROLLER_INITIALIZING', 'The filmstrip controller is still initializing.', true);
    if (found) throw Object.assign(new HookError('UNSUPPORTED_CONTROLLER',
      'Unsupported Slides filmstrip controller: viewport or thumbnail capabilities do not match a verified adapter.'), { checks: [...checks], thumbnails: reports.map(thumbnailReport) });
    fail('CONTROLLER_MISSING', 'No filmstrip controller is attached to the scroll pane yet.', true);
  }
  function checkCurrent(state) {
    const { pane, owner, view, count } = state;
    if (!pane.isConnected || document.querySelector('.punch-filmstrip-scroll') !== pane) {
      fail('FILMSTRIP_REPLACED', 'The filmstrip was replaced while rendering.', true);
    }
    if (owner.getOffset() !== view || view.J() !== count) fail('FILMSTRIP_CHANGED', 'The filmstrip changed while rendering. Retry after Slides finishes updating.');
  }
  function thumbnails(state, expectedIds) {
    const { owner, pane, adapter, count } = state, thumbs = Object.values(owner.thumbnails), ids = new Set();
    if (thumbs.length !== count) fail('THUMBNAILS_MISSING', 'The filmstrip renderer did not materialize every slide.');
    for (const thumb of thumbs) {
      if (!thumbnailMatches(thumb, pane, adapter)) fail('UNSUPPORTED_THUMBNAIL', 'Slides changed its thumbnail capabilities while rendering.');
      const id = thumbnailNode(thumb, pane).getAttribute('data-slide-page-id');
      if (!idPattern.test(id) || ids.has(id)) fail('INVALID_SLIDE_IDS', 'The filmstrip contains missing or duplicate slide IDs.');
      ids.add(id);
    }
    if (expectedIds && (ids.size !== expectedIds.length || expectedIds.some(id => !ids.has(id)))) {
      fail('SLIDE_IDS_CHANGED', 'The filmstrip slide IDs do not match the saved deck. Retry after Slides finishes saving.');
    }
    return thumbs;
  }
  function verifyGeometry(thumb, pane) {
    const node = thumbnailNode(thumb, pane), id = node.getAttribute('data-slide-page-id');
    const groups = Array.from(node.querySelectorAll('g[id]')).filter(g => /^filmstrip-slide-\d+-/.test(g.id) && g.id.endsWith('-' + id));
    const background = groups.length === 1 && groups[0].firstElementChild;
    const box = background?.localName === 'path' && background.getBBox();
    if (!box || ![box.x, box.y, box.width, box.height].every(Number.isFinite) || box.width <= 0 || box.height <= 0) {
      fail('INCOMPLETE_GEOMETRY', `Slide ${id} has no complete filmstrip geometry.`);
    }
  }
  async function materialize(state, signal, expectedIds) {
    const { pane, owner, view, adapter, count } = state;
    if (adapter.native) return materializeNative(state, signal, expectedIds);
    const startedFlag = adapter.started ?? 'J';
    if (!Number.isInteger(count) || count < 1 || count > 500 || pane.scrollHeight > 200000) fail('UNSUPPORTED_SIZE', 'Unsupported filmstrip size.');
    const top = pane.scrollTop, left = pane.scrollLeft, hash = location.hash;
    const existing = Object.values(owner.thumbnails);
    // A fully rendered deck needs no viewport override or redraw.
    if (existing.length !== count || existing.some(thumb => !thumb[startedFlag] || !thumb[adapter.complete])) {
      const saved = Object.getOwnPropertyDescriptor(owner, 'getOffset');
      if ((saved && !saved.configurable) || (!saved && !Object.isExtensible(owner))) fail('UNPATCHABLE_VIEWPORT', 'The filmstrip viewport cannot be temporarily expanded.');
      const expanded = Object.create(view), size = Object.create(view.size);
      size.F = pane.scrollHeight + pane.clientHeight; expanded.size = size; expanded.R = () => 0;
      // Restore synchronously before yielding, even when Google's update throws.
      try {
        Object.defineProperty(owner, 'getOffset', { configurable: true, value: () => expanded });
        owner[adapter.update]();
      } finally {
        if (saved) Object.defineProperty(owner, 'getOffset', saved); else delete owner.getOffset;
        owner[adapter.update]();
      }
      if (pane.scrollTop !== top || pane.scrollLeft !== left || location.hash !== hash) fail('VIEWPORT_CHANGED', 'The renderer unexpectedly changed the editor viewport or selection.');
    }
    checkCurrent(state);
    const thumbs = thumbnails(state, expectedIds);
    for (let index = 0; index < thumbs.length; index++) {
      signal.throwIfAborted(); checkCurrent(state);
      if (!thumbs[index][startedFlag]) thumbs[index].drawImage();
      if (index % 4 === 3) await pause(0, signal);
    }
    thumbnails(state, expectedIds); // Drawing must install the verified completion registration.
    // Wait for the verified Google completion callback, not just drawImage().
    while (thumbs.some(thumb => !thumb[adapter.complete])) {
      signal.throwIfAborted(); checkCurrent(state);
      await pause(25, signal);
    }
    signal.throwIfAborted(); checkCurrent(state);
    // Revalidate membership after asynchronous work; never commit stale objects.
    const current = thumbnails(state, expectedIds);
    if (current.some((thumb, index) => thumb !== thumbs[index])) fail('THUMBNAILS_CHANGED', 'The filmstrip thumbnails were replaced while rendering.');
    const commitTop = pane.scrollTop, commitLeft = pane.scrollLeft, commitHash = location.hash;
    for (const thumb of thumbs) thumb[adapter.commit]();
    if (pane.scrollTop !== commitTop || pane.scrollLeft !== commitLeft || location.hash !== commitHash) fail('VIEWPORT_CHANGED', 'Committing thumbnails unexpectedly changed the editor viewport or selection.');
    for (const thumb of thumbs) verifyGeometry(thumb, pane);
    return { count, adapter: adapter.id, commit: adapter.commit, complete: adapter.complete,
      topBefore: top, topAfter: pane.scrollTop, leftBefore: left, leftAfter: pane.scrollLeft };
  }
  function nativeReady(thumb, pane, adapter) {
    if (!data(thumb, adapter.complete)) return false;
    // A completion notification can precede Google's batched DOM insertion.
    // Require both notification and drained buffers, then full attached geometry.
    if (data(thumb, adapter.buffer) !== null) return false;
    try { verifyGeometry(thumb, pane); return true; } catch (error) {
      if (error.code === 'INCOMPLETE_GEOMETRY') return false;
      throw error;
    }
  }
  async function materializeNative(state, signal, expectedIds) {
    const { pane, owner, view, adapter, count } = state;
    if (!Number.isInteger(count) || count < 1 || count > 500 || pane.scrollHeight > 200000) fail('UNSUPPORTED_SIZE', 'Unsupported filmstrip size.');
    const top = pane.scrollTop, left = pane.scrollLeft, hash = location.hash;
    const existing = Object.values(owner.thumbnails);
    let expandedRange = false, verifiedThumbs;
    try {
      if (existing.length !== count || existing.some(thumb => !nativeReady(thumb, pane, adapter))) {
        const saved = Object.getOwnPropertyDescriptor(owner, 'getOffset');
        if ((saved && !saved.configurable) || (!saved && !Object.isExtensible(owner))) fail('UNPATCHABLE_VIEWPORT', 'The filmstrip viewport cannot be temporarily expanded.');
        const expanded = Object.create(view), size = Object.create(view.size);
        size.F = pane.scrollHeight + pane.clientHeight; expanded.size = size; expanded.R = () => 0;
        // Use the browser event entry point to materialize the thumbnail objects.
        // No minified updater invocation. Google can defer drawing
        // until after the viewport is restored; start remaining drawings below.
        // Restore the descriptor synchronously, before any await or user input.
        try {
          Object.defineProperty(owner, 'getOffset', { configurable: true, value: () => expanded });
          expandedRange = true;
          pane.dispatchEvent(new Event('scroll'));
        } finally {
          if (saved) Object.defineProperty(owner, 'getOffset', saved); else delete owner.getOffset;
        }
        if (pane.scrollTop !== top || pane.scrollLeft !== left || location.hash !== hash) fail('VIEWPORT_CHANGED', 'The renderer unexpectedly changed the editor viewport or selection.');
      }
      checkCurrent(state);
      const thumbs = thumbnails(state, expectedIds);
      for (let index = 0; index < thumbs.length; index++) {
        signal.throwIfAborted(); checkCurrent(state);
        const thumb = thumbs[index];
        // This existing entry point is used for its drawing contract, not as a
        // probe. Its source layout, helper calls and started-flag name do not
        // participate in adapter discovery. Already completed slides are reused.
        if (!data(thumb, adapter.complete)) methods(thumb).get('drawImage').call(thumb);
        if (index % 4 === 3) await pause(0, signal);
      }
      for (;;) {
        signal.throwIfAborted(); checkCurrent(state);
        const current = thumbnails(state, expectedIds);
        if (current.some((thumb, index) => thumb !== thumbs[index])) fail('THUMBNAILS_CHANGED', 'The filmstrip thumbnails were replaced while rendering.');
        if (adapter.commit) {
          const commitTop = pane.scrollTop, commitLeft = pane.scrollLeft, commitHash = location.hash;
          for (const thumb of thumbs) {
            if (data(thumb, adapter.complete) && data(thumb, adapter.buffer) !== null) methods(thumb).get(adapter.commit).call(thumb);
          }
          if (pane.scrollTop !== commitTop || pane.scrollLeft !== commitLeft || location.hash !== commitHash) {
            fail('VIEWPORT_CHANGED', 'Committing thumbnails unexpectedly changed the editor viewport or selection.');
          }
        }
        if (thumbs.every(thumb => nativeReady(thumb, pane, adapter))) break;
        await pause(25, signal);
      }
      verifiedThumbs = thumbs;
    } finally {
      // Restore Google's ordinary range bookkeeping on success, failure and
      // cancellation. Never send events to a replaced/detached editor pane.
      if (expandedRange && pane.isConnected && document.querySelector('.punch-filmstrip-scroll') === pane) {
        const restoreTop = pane.scrollTop, restoreLeft = pane.scrollLeft, restoreHash = location.hash;
        pane.dispatchEvent(new Event('scroll'));
        if (pane.scrollTop !== restoreTop || pane.scrollLeft !== restoreLeft || location.hash !== restoreHash) fail('VIEWPORT_CHANGED', 'Restoring the filmstrip range unexpectedly changed the viewport or selection.');
      }
    }
    // The restoring event is synchronous Google code too. Validate its result
    // before telling the isolated-world packager that every live SVG is ready.
    signal.throwIfAborted(); checkCurrent(state);
    const restored = thumbnails(state, expectedIds);
    if (restored.some((thumb, index) => thumb !== verifiedThumbs[index] || !nativeReady(thumb, pane, adapter))) {
      fail('THUMBNAILS_CHANGED', 'The filmstrip thumbnails changed while restoring the viewport.');
    }
    return { count, adapter: adapter.id, complete: adapter.complete, commit: adapter.commit ?? 'self:' + adapter.buffer,
      topBefore: top, topAfter: pane.scrollTop, leftBefore: left, leftAfter: pane.scrollLeft };
  }
  async function render(signal, expectedIds) {
    const started = Date.now(); let replacements = 0;
    for (;;) {
      signal.throwIfAborted();
      try {
        const result = await materialize(discover(), signal, expectedIds);
        console.info('Presenter Pal filmstrip hook:', JSON.stringify({ ...result, durationMs: Date.now() - started }));
        return { count: result.count, adapter: result.adapter };
      } catch (error) {
        signal.throwIfAborted();
        if (error.code === 'FILMSTRIP_REPLACED' && replacements++ < 2) continue; // Always discover anew.
        if ((error.retryable || error.code === 'FILMSTRIP_CHANGED') && error.code !== 'FILMSTRIP_REPLACED' && Date.now() - started < 1000) {
          await pause(100, signal); continue;
        }
        throw error;
      }
    }
  }
  let running;
  window.addEventListener('message', event => {
    const message = event.data;
    if (event.source !== window || event.origin !== location.origin || ![requestType, requestType + ':cancel'].includes(message?.type) ||
        !/^[a-f0-9-]{36}$/.test(message.id)) return;
    if (message.type.endsWith(':cancel')) { if (running?.id === message.id) running.controller.abort(); return; }
    if (message.slideIds !== undefined && (!Array.isArray(message.slideIds) || message.slideIds.length < 1 || message.slideIds.length > 500 ||
        message.slideIds.some(id => typeof id !== 'string' || !idPattern.test(id)) || new Set(message.slideIds).size !== message.slideIds.length)) return;
    if (running && !running.controller.signal.aborted) return;
    const job = { id: message.id, controller: new AbortController() }; running = job;
    const timer = setTimeout(() => job.controller.abort(new HookError('RENDER_TIMEOUT', 'The Slides thumbnail renderer timed out waiting for completion.')), 8000);
    render(job.controller.signal, message.slideIds).then(result => window.postMessage({ type: resultType, id: job.id, ...result }, location.origin),
      error => {
        const code = error.code && typeof error.code === 'string' ? error.code : error.name === 'AbortError' ? 'CANCELLED' : 'RENDER_FAILED';
        console.debug('Presenter Pal filmstrip failure:', JSON.stringify({ code, message: error.message, checks: error.checks, thumbnails: error.thumbnails }));
        window.postMessage({ type: resultType, id: job.id, error: error.message, code }, location.origin);
      }).finally(() => { clearTimeout(timer); if (running === job) running = null; });
  });
})();

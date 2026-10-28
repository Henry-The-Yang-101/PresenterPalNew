// Runs in Slides' MAIN world. Only renders existing thumbnails; no extension
// APIs, arbitrary evaluation, asset proxy, scrolling or selection changes.
(() => {
  if (window !== window.top || !/\/edit(?:$|\/)/.test(location.pathname)) return;
  const requestType = 'presenter-pal:filmstrip-render', resultType = requestType + ':result';
  const idPattern = /^[A-Za-z0-9_.-]{1,160}$/;
  // These operations are intentionally build-specific. Discovery must never
  // guess a method by invoking unknown functions. Verify each new adapter in
  // Slides, including its render-complete callback (draw-started is not enough).
  const adapters = [
    { id: 'filmstrip-w8', update: 'w8', complete: 'lb', commit: 'oQa' },
    { id: 'filmstrip-L8', update: 'L8', complete: 'kb', commit: 'IQa' },
    { id: 'filmstrip-L8-KQa', update: 'L8', complete: 'kb', commit: 'KQa' },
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
  function commitProblem(thumb, pane, adapter) {
    if (!adapter.shape) return;
    const { fragment, container } = adapter.shape;
    const shape = commitShape(methods(thumb).get(adapter.commit));
    if (shape?.fragment !== fragment || shape?.container !== container) return 'buffered SVG commit implementation changed';
    const pending = Object.getOwnPropertyDescriptor(thumb, fragment), target = Object.getOwnPropertyDescriptor(thumb, container);
    const node = thumb.Ba(), destination = target?.value, buffer = pending?.value;
    if (!pending || !target || !('value' in pending) || !('value' in target) || !pending.writable ||
        destination?.nodeType !== 1 || destination.localName !== 'g' || !node.contains(destination) ||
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
  function candidates(pane) {
    const owners = new Set();
    // Closure's generated property suffix/name is only a hint. Use data
    // descriptors and the event map's pane ownership instead; never run getters.
    for (const key of Object.getOwnPropertyNames(pane)) {
      const map = Object.getOwnPropertyDescriptor(pane, key)?.value;
      if (map?.src !== pane || !Array.isArray(map.listeners?.scroll)) continue;
      for (const entry of map.listeners.scroll) {
        if (entry.src === pane && entry.handler && typeof entry.handler === 'object') owners.add(entry.handler);
      }
    }
    return owners;
  }
  function thumbnailProblem(thumb, pane, adapter) {
    if (!thumb) return 'thumbnail missing';
    for (const method of ['drawImage', adapter.commit, 'Ba']) if (typeof thumb[method] !== 'function') return `thumbnail.${method} missing`;
    for (const flag of ['J', adapter.complete]) if (typeof thumb[flag] !== 'boolean') return `thumbnail.${flag} is not a completion/drawing flag`;
    if (!pane.contains(thumb.Ba())) return 'thumbnail belongs to another pane';
    return commitProblem(thumb, pane, adapter);
  }
  const thumbnailMatches = (thumb, pane, adapter) => !thumbnailProblem(thumb, pane, adapter);
  function discover() {
    const pane = document.querySelector('.punch-filmstrip-scroll');
    if (!pane?.isConnected || pane.clientHeight <= 0) fail('FILMSTRIP_UNAVAILABLE', 'The filmstrip is unavailable or still initializing.', true);
    const matches = [], reports = [], checks = new Set(); let found = false, initializing = false;
    for (const owner of candidates(pane)) {
      if (typeof owner.getOffset !== 'function' || typeof owner.Ba !== 'function' ||
          typeof owner.getHeight !== 'function' || owner.Ba() !== pane || !owner.thumbnails || typeof owner.thumbnails !== 'object') continue;
      found = true;
      const view = owner.getOffset();
      if (!view || !Object.keys(owner.thumbnails).length) { initializing = true; continue; }
      if (view.element !== pane || view.size !== owner.size || view.D) { checks.add('viewport ownership/layout mismatch'); continue; }
      if (typeof view.J !== 'function' || typeof view.R !== 'function') { checks.add('viewport count/offset readers missing'); continue; }
      if (view.R() !== pane.scrollTop || view.size?.F !== owner.getHeight() || !Number.isFinite(view.size.F) || view.size.F <= 0) {
        checks.add('viewport scroll offset/height mismatch'); continue;
      }
      const thumbs = Object.values(owner.thumbnails);
      if (reports.length < 2) reports.push(thumbs[0]);
      for (const adapter of adapters) {
        if (typeof owner[adapter.update] !== 'function') { checks.add(`${adapter.id}: controller.${adapter.update} missing`); continue; }
        const problem = thumbs.map(thumb => thumbnailProblem(thumb, pane, adapter)).find(Boolean);
        if (problem) {
          checks.add(`${adapter.id}: ${problem}`);
          // This fallback changes only the commit method. Drawing and true
          // completion must still match the verified adapter's J/kb or J/lb.
          if (typeof methods(thumbs[0]).get(adapter.commit) !== 'function') {
            for (const variant of renamedCommit(thumbs, pane, adapter)) {
              // Known commit-name variants can discover the same renamed method.
              // Count that implementation once, while retaining genuinely distinct matches.
              if (!matches.some(match => match.owner === owner && match.adapter.update === variant.update &&
                  match.adapter.complete === variant.complete && match.adapter.commit === variant.commit)) {
                matches.push({ pane, owner, view, adapter: variant, count: view.J() });
              }
            }
          }
          continue;
        }
        matches.push({ pane, owner, view, adapter, count: view.J() });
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
      const id = thumb.Ba().getAttribute('data-slide-page-id');
      if (!idPattern.test(id) || ids.has(id)) fail('INVALID_SLIDE_IDS', 'The filmstrip contains missing or duplicate slide IDs.');
      ids.add(id);
    }
    if (expectedIds && (ids.size !== expectedIds.length || expectedIds.some(id => !ids.has(id)))) {
      fail('SLIDE_IDS_CHANGED', 'The filmstrip slide IDs do not match the saved deck. Retry after Slides finishes saving.');
    }
    return thumbs;
  }
  function verifyGeometry(thumb) {
    const node = thumb.Ba(), id = node.getAttribute('data-slide-page-id');
    const groups = Array.from(node.querySelectorAll('g[id]')).filter(g => /^filmstrip-slide-\d+-/.test(g.id) && g.id.endsWith('-' + id));
    const background = groups.length === 1 && groups[0].firstElementChild;
    const box = background?.localName === 'path' && background.getBBox();
    if (!box || ![box.x, box.y, box.width, box.height].every(Number.isFinite) || box.width <= 0 || box.height <= 0) {
      fail('INCOMPLETE_GEOMETRY', `Slide ${id} has no complete filmstrip geometry.`);
    }
  }
  async function materialize(state, signal, expectedIds) {
    const { pane, owner, view, adapter, count } = state;
    if (!Number.isInteger(count) || count < 1 || count > 500 || pane.scrollHeight > 200000) fail('UNSUPPORTED_SIZE', 'Unsupported filmstrip size.');
    const top = pane.scrollTop, left = pane.scrollLeft, hash = location.hash;
    const existing = Object.values(owner.thumbnails);
    // A fully rendered deck needs no viewport override or redraw.
    if (existing.length !== count || existing.some(thumb => !thumb.J || !thumb[adapter.complete])) {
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
      if (!thumbs[index].J) thumbs[index].drawImage();
      if (index % 4 === 3) await pause(0, signal);
    }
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
    for (const thumb of thumbs) verifyGeometry(thumb);
    return { count, adapter: adapter.id, commit: adapter.commit, complete: adapter.complete,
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

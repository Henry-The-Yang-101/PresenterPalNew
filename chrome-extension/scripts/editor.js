(() => {
  function create(send) {
    if (!/\/edit(?:$|\/)/.test(location.pathname)) return null;
    let enabled = false, stopped = false, scanning = false, previous = '', revision = 0, pending = null, bypass = false, overlay;
    let overlayCount, overlayError, overlayRetry;
    const keyboardWindows = new Set();
    function notesText(aside) {
      if (!aside) return '';
      const text = el => [...el.childNodes].map(n => n.nodeName === 'BR' ? '\n' : n.nodeType === 1 ? text(n) : n.textContent).join('');
      const blocks = [...aside.querySelectorAll('p, li')].filter(el => !el.querySelector('p, li'));
      return (blocks.length ? blocks : [aside]).map(el => (el.closest('li') ? '• ' : '') + text(el)).join('\n').replace(/\u00a0/g, ' ').trim();
    }
    // "Saving…" can appear and clear between two 500 ms polls; notes edits leave the
    // thumbnails unchanged, so count every completed save the badge reports.
    let saves = 0, sawUnsaved = false, badge = null;
    const isSaved = label => /saved to drive/i.test(label ?? '');
    const saveObserver = typeof MutationObserver === 'function' ? new MutationObserver(records => {
      const label = badge?.getAttribute('aria-label');
      if (!isSaved(label) || records.some(r => !isSaved(r.oldValue))) sawUnsaved = true;
      if (sawUnsaved && isSaved(label)) { sawUnsaved = false; saves++; scan(true); }
    }) : null;
    const fingerprint = async text => [...new Uint8Array(await crypto.subtle.digest('SHA-256', new TextEncoder().encode(text)))].map(b => b.toString(16).padStart(2,'0')).join('');
    function skipStatus(thumbnail) {
      // Google's preview viewport has an empty title for normal slides and a
      // localized skip tooltip for skipped ones. Other titles (e.g. Animation)
      // and authored SVG content are outside this exact editor-owned marker.
      const marker = thumbnail.querySelector(':scope > g[clip-path] > title');
      return marker ? marker.textContent.trim().length > 0 : undefined;
    }
    async function scan(force = false) {
      if (globalThis.PresenterSvgPreviews?.materializing) return;
      if (stopped || !document.querySelector('#punch-start-presentation-left')) return;
      if (scanning) { if (force) { await new Promise(resolve => setTimeout(resolve, 50)); return scan(true); } return; }
      // Slides directs editor keystrokes through a same-origin about:blank
      // iframe; those events do not bubble into the parent document.
      for (const frame of document.querySelectorAll('iframe.docs-texteventtarget-iframe')) {
        try { frame.contentWindow.addEventListener('keydown', intercept, true); keyboardWindows.add(frame.contentWindow); } catch {}
      }
      scanning = true;
      try {
        const elements = [...document.querySelectorAll('.punch-filmstrip-thumbnail[data-slide-page-id]')]
          .sort((a,b) => Number(a.querySelector('.punch-filmstrip-thumbnail-pagenumber')?.textContent) - Number(b.querySelector('.punch-filmstrip-thumbnail-pagenumber')?.textContent));
        const slides = await Promise.all(elements.map(async el => ({ slideId: el.getAttribute('data-slide-page-id'), isSkipped: skipStatus(el),
          signature: await fingerprint(el.querySelector('svg')?.outerHTML ?? el.textContent) })));
        const catalogUrl = document.querySelector('#punch-html-viewer-link')?.href;
        const indicator = document.querySelector('#docs-save-indicator-badge');
        if (saveObserver && indicator && indicator !== badge) {
          saveObserver.disconnect(); badge = indicator;
          saveObserver.observe(badge, { attributes: true, attributeFilter: ['aria-label'], attributeOldValue: true });
        }
        const saved = isSaved(indicator?.getAttribute('aria-label'));
        const value = JSON.stringify({ slides, saved, saves, catalogUrl });
        if (value !== previous || force) {
          previous = value; send({ type: 'editor.snapshot', slides, saved, saves, catalogUrl, skipMetadata: true, revision: ++revision });
        }
      } finally { scanning = false; }
    }
    function hide() { overlay?.remove(); overlay = overlayCount = overlayError = overlayRetry = null; }
    function preparePresent() {
      const requestId = pending.requestId;
      notice();
      scan(true).then(() => {
        if (pending?.requestId === requestId) send({ type:'editor.present', requestId });
      }).catch(() => {
        if (pending?.requestId === requestId) notice('Could not read the Slides editor. Reload this tab and retry.', true);
      });
    }
    function notice(text = '', failed = false, waiting = false, counts = null) {
      if (!overlay) {
        overlay = document.createElement('div'); overlay.id = 'presenter-pal-sync-gate';
        const box = document.createElement('div'); box.className = 'presenter-pal-sync-card';
        box.setAttribute('role', 'dialog'); box.setAttribute('aria-modal', 'true');
        box.setAttribute('aria-labelledby', 'presenter-pal-sync-title');
        const title = document.createElement('h2'); title.id = 'presenter-pal-sync-title'; title.textContent = 'Preparing PresenterPal';
        // One bar for the whole wait: it fills while slides render and moves
        // without a value for steps that have no slide count.
        const count = document.createElement('div'); count.className = 'presenter-pal-sync-count';
        const countLabel = document.createElement('p'); countLabel.setAttribute('role', 'status');
        const bar = document.createElement('div');
        bar.setAttribute('role', 'progressbar'); bar.setAttribute('aria-label', 'Preparing PresenterPal'); bar.setAttribute('aria-valuemin', '0');
        const fill = document.createElement('div'); fill.className = 'presenter-pal-sync-bar-fill';
        bar.append(fill); count.append(countLabel, bar);
        const error = document.createElement('p'); error.className = 'presenter-pal-sync-error';
        error.setAttribute('role', 'alert');
        const actions = document.createElement('div'); actions.className = 'presenter-pal-sync-actions';
        const retry = document.createElement('button'); retry.className = 'presenter-pal-sync-cancel'; retry.textContent = 'Retry';
        retry.onclick = () => { if (pending) { pending.requestId = crypto.randomUUID(); preparePresent(); } };
        const cancel = document.createElement('button'); cancel.className = 'presenter-pal-sync-cancel'; cancel.textContent = 'Cancel';
        cancel.onclick = () => { send({type:'editor.cancel', requestId: pending?.requestId}); pending = null; hide(); };
        actions.append(retry, cancel); box.append(title, count, error, actions);
        overlayCount = { count, label: countLabel, bar, fill }; overlayError = error; overlayRetry = retry;
        overlay.append(box); document.documentElement.append(overlay); cancel.focus();
      }
      const counted = !failed && !waiting && counts?.total > 0;
      overlayCount.count.hidden = failed;
      const label = failed ? '' : text || 'Preparing slides…';
      if (overlayCount.label.textContent !== label) overlayCount.label.textContent = label;
      overlayCount.bar.className = counted ? 'presenter-pal-sync-bar' : 'presenter-pal-sync-bar presenter-pal-sync-bar-indeterminate';
      if (counted) {
        overlayCount.bar.setAttribute('aria-valuemax', String(counts.total));
        overlayCount.bar.setAttribute('aria-valuenow', String(counts.done));
        overlayCount.fill.style.width = `${Math.min(100, (counts.done / counts.total) * 100)}%`;
      } else {
        overlayCount.bar.removeAttribute('aria-valuemax');
        overlayCount.bar.removeAttribute('aria-valuenow');
        overlayCount.fill.style.width = '';
      }
      overlayError.hidden = !failed;
      if (overlayError.textContent !== (failed ? text : '')) overlayError.textContent = failed ? text : '';
      overlayRetry.hidden = !failed || !pending;
    }

    function startTarget(event) {
      const target = event.target instanceof Element ? event.target : null;
      if (target?.closest('#punch-start-presentation-left')) return document.querySelector('#punch-start-presentation-left');
      const item = target?.closest('[role="menuitem"]');
      if (item && /^(Slideshow|Start slideshow|Present from beginning|Start from beginning|Presenter view)/i.test(item.textContent.trim())) return item;
      if (event.type === 'keydown' && event.key === 'Enter' && (event.metaKey || event.ctrlKey)) return document.querySelector('#punch-start-presentation-left');
      return null;
    }
    function intercept(event) {
      if (!enabled || bypass || !document.querySelector('#punch-start-presentation-left')) return;
      const target = startTarget(event);
      if (!target) return;
      if (event.type === 'keydown' && !['Enter',' '].includes(event.key)) return;
      event.preventDefault(); event.stopImmediatePropagation();
      if (pending) return;
      pending = { requestId: crypto.randomUUID(), target, fromBeginning:event.type === 'keydown' && event.shiftKey };
      preparePresent();
    }
    for (const type of ['pointerdown','mousedown','mouseup','click','keydown']) window.addEventListener(type, intercept, true);
    const poll = setInterval(() => scan(), 500);
    function handle(message) {
      if (message.type === 'editor.config') { enabled = message.enabled; if (!enabled && pending) { pending = null; hide(); } }
      if (message.type === 'editor.scan') scan(true);
      if (message.type === 'editor.confirm') scan(true).then(() => send({ type:'editor.confirm.result', requestId:message.requestId, generation:message.generation }));
      if (message.type === 'editor.catalog') {
        try {
          const xml = new DOMParser().parseFromString(message.html, 'text/html');
          const sections = [...xml.querySelectorAll('.slide > .slide-content')];
          const slides = sections.map(el => {
            const match = el.getAttribute('style')?.match(/background-image:\s*url\(([^)]+)\)/);
            const url = new URL(match?.[1].replace(/^['"]|['"]$/g, '') ?? '');
            return { slideId: url.searchParams.get('pageid'), revision: url.searchParams.get('rev') };
          });
          if (!slides.length || slides.some(s => !globalThis.PresenterSlides.idPattern.test(s.slideId) || !s.revision) ||
              new Set(slides.map(s=>s.slideId)).size !== slides.length || new Set(slides.map(s=>s.revision)).size !== 1) throw new Error('Incomplete catalog');
          const notes = sections.map(el => notesText(el.parentElement?.querySelector(':scope > aside.slide-notes')));
          send({ type:'editor.catalog.result', requestId:message.requestId, slides:slides.map(s=>s.slideId), revision:slides[0].revision, notes });
        } catch { send({type:'editor.catalog.result',requestId:message.requestId,error:'Google could not provide a complete slide list.'}); }
      }
      if (message.type === 'editor.progress' && pending && pending.requestId === message.requestId) notice(message.text, message.failed === true, message.waiting === true, message.progress);
      if (message.type === 'editor.release' && pending && pending.requestId === message.requestId) {
        let target = pending.target; const fromBeginning = pending.fromBeginning; pending = null; hide();
        if (!target.isConnected) { notice('The presentation control changed. Cancel and click Slideshow again.', true); return; }
        bypass = true;
        try {
          if (fromBeginning) {
            const dropdown = document.querySelector('#punch-start-presentation-right');
            for (const type of ['mousedown','mouseup','click']) dropdown?.dispatchEvent(new MouseEvent(type,{bubbles:true,cancelable:true,view:window}));
            target = [...document.querySelectorAll('[role="menuitem"]')].find(el=>/^Start from beginning/.test(el.textContent.trim()));
            if (!target) { notice('The presentation menu changed. Cancel and choose Slideshow again.', true); return; }
          }
          for (const type of ['mousedown','mouseup','click']) target.dispatchEvent(new MouseEvent(type, { bubbles:true, cancelable:true, view:window, button:0 }));
        } finally { bypass = false; }
      }
    }
    return { scan, handle, stop() { stopped = true; clearInterval(poll); saveObserver?.disconnect(); hide(); for (const w of keyboardWindows) w.removeEventListener('keydown',intercept,true); for (const type of ['pointerdown','mousedown','mouseup','click','keydown']) window.removeEventListener(type,intercept,true); } };
  }
  globalThis.PresenterEditor = { create };
})();

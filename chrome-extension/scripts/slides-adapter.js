// Undocumented Google Slides DOM is isolated here. Never infer position by
// counting commands: native Next/Previous also advance/undo animation builds.
(() => {
  const idPattern = /^[A-Za-z0-9_.-]{1,160}$/;
  const deckPath = pathname => pathname.match(/^(\/presentation\/(?:u\/\d+\/)?d\/([A-Za-z0-9_-]+))\//);
  function readPresentation(document, location) {
    const deck = deckPath(location.pathname);
    if (!deck) return null;
    const option = document.querySelector('.punch-viewer-navbar-page [role="option"][aria-selected="true"]');
    if (!option) return { state: { mode: "idle", deckId: deck[2] } };
    const slideNumber = Number(option.getAttribute("aria-posinset"));
    const slideCount = Number(option.getAttribute("aria-setsize"));
    if (!Number.isInteger(slideNumber) || slideNumber < 1 || !Number.isInteger(slideCount) || slideCount < slideNumber) return null;
    // A transition can temporarily contain two wrappers. Use the accessibility
    // label that agrees with the selected navbar option, and require one ID.
    const candidates = [...document.querySelectorAll('.punch-viewer-page-wrapper')].filter(wrapper => {
      if (wrapper.getAttribute("aria-hidden") === "true" || wrapper.style.display === "none" || wrapper.style.visibility === "hidden") return false;
      const label = wrapper.querySelector('.punch-viewer-svgpage-a11yelement')?.getAttribute("aria-label") ?? "";
      const position = label.match(/^Slide (\d+) of (\d+)(?::|$)/);
      return !position || (Number(position[1]) === slideNumber && Number(position[2]) === slideCount);
    });
    const slides = candidates.flatMap(surface => [...surface.querySelectorAll('svg > g[id]')]
      .map(group => ({ surface, slideId: group.id })).filter(slide => idPattern.test(slide.slideId)));
    // Defer ambiguous snapshots instead of pairing a new slide number with an old ID.
    if (!slides.length || slides.some(slide => slide.slideId !== slides[0].slideId)) return null;
    const { surface, slideId } = slides[0];
    return { state: { mode: "presenting", deckId: deck[2], slideId, slideNumber, slideCount }, surface };
  }
  function read(document, location) { return readPresentation(document, location)?.state ?? null; }
  let jumpRequest = 0;
  function navigate(document, command, target) {
    if (command === "slide.goto") {
      const current = read(document, document.location);
      if (!current || current.mode !== "presenting" || current.deckId !== target?.deckId ||
          typeof target?.slideId !== 'string' || !idPattern.test(target.slideId)) return "unavailable";
      // DOM events cross the isolated/MAIN worlds synchronously, including when
      // the editor owns the viewer iframe. Resolve stable IDs against the live
      // native model; a saved manifest's position may be stale after reordering.
      const type = 'presenter-pal:slide-goto', id = String(++jumpRequest);
      let result = 'unavailable';
      const receive = event => {
        if (event.target !== document || typeof event.detail !== 'string') return;
        try {
          const reply = JSON.parse(event.detail);
          if (reply.id === id && reply.result === 'dispatched') result = 'dispatched';
        } catch { /* Ignore unrelated page events. */ }
      };
      document.addEventListener(type + ':result', receive);
      try {
        const Event = document.defaultView.CustomEvent;
        document.dispatchEvent(new Event(type, { detail: JSON.stringify({ id, target: { deckId: target.deckId, slideId: target.slideId } }) }));
      } finally { document.removeEventListener(type + ':result', receive); }
      return result;
    }
    const selector = command === "slide.next" ? '.punch-viewer-navbar-next' :
      command === "slide.previous" ? '.punch-viewer-navbar-prev' : null;
    const button = selector && document.querySelector(selector);
    if (!button) return "unavailable";
    if (button.getAttribute("aria-disabled") === "true") return "boundary";
    // Closure's button handler listens for mouse down/up, not HTMLElement.click.
    activate(document, button);
    return "dispatched";
  }
  function activate(document, button) {
    const Event = document.defaultView?.MouseEvent ?? MouseEvent;
    for (const type of ["mousedown", "mouseup", "click"]) button.dispatchEvent(new Event(type, { bubbles: true, cancelable: true, view: document.defaultView, button: 0 }));
  }
  function exportUrl(location, slideId) {
    const deck = deckPath(location.pathname);
    if (!deck || !idPattern.test(slideId)) throw new Error("Invalid slide");
    const url = new URL(`${deck[1]}/export/svg`, location.origin);
    url.searchParams.set("id", deck[2]);
    url.searchParams.set("pageid", slideId);
    const account = new URLSearchParams(location.search).get("authuser");
    if (account) url.searchParams.set("authuser", account);
    return url.href;
  }
  globalThis.PresenterSlides = { read, readPresentation, navigate, exportUrl, idPattern };
})();

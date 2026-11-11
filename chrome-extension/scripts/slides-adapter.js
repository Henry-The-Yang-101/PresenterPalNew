// Undocumented Google Slides DOM is isolated here. Never infer position by
// counting commands: native Next/Previous also advance/undo animation builds.
(() => {
  const idPattern = /^[A-Za-z0-9_.-]{1,160}$/;
  const deckPath = pathname => pathname.match(/^(\/presentation\/(?:u\/\d+\/)?d\/([A-Za-z0-9_-]+))\//);
  function read(document, location) {
    const deck = deckPath(location.pathname);
    if (!deck) return null;
    const option = document.querySelector('.punch-viewer-navbar-page [role="option"][aria-selected="true"]');
    if (!option) return { mode: "idle", deckId: deck[2] };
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
    const ids = [...new Set(candidates.flatMap(wrapper => [...wrapper.querySelectorAll('svg > g[id]')]
      .map(group => group.id).filter(id => idPattern.test(id))))];
    // Defer ambiguous snapshots instead of pairing a new slide number with an old ID.
    if (ids.length !== 1) return null;
    return { mode: "presenting", deckId: deck[2], slideId: ids[0], slideNumber, slideCount };
  }
  function navigate(document, command, target) {
    if (command === "slide.goto") {
      const current = read(document, document.location);
      if (!current || current.mode !== "presenting" || current.deckId !== target?.deckId ||
          !idPattern.test(target?.slideId ?? "") || !Number.isInteger(target?.slideNumber) ||
          target.slideNumber < 1 || target.slideNumber > current.slideCount) return "unavailable";
      const picker = document.querySelector('.punch-viewer-navbar-page');
      if (!picker) return "unavailable";
      if (picker.getAttribute('aria-expanded') !== 'true') activate(document, picker);
      // The native menu includes skipped slides in saved order. Use its native action
      // rather than repeated next/previous commands, which would traverse builds.
      const options = [...document.querySelectorAll('.punch-viewer-navbar-menu-content [role="menuitemradio"]')];
      if (options.length !== current.slideCount) return "unavailable";
      activate(document, options[target.slideNumber - 1]);
      return "dispatched";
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
  function unique(root, selector) {
    const matches = root.querySelectorAll(selector);
    return matches.length === 1 ? matches[0] : null;
  }
  function readPen(document) {
    const viewer = unique(document, '.sketchyViewerContainer');
    const slide = viewer && unique(viewer, ':scope > .sketchyViewerContent');
    const toolbar = unique(document, '.punch-viewer-navbar-pen-menu-button[role="button"]');
    // The two options use the same icon. Google disables and hides the
    // inapplicable action. Match the live action without generated IDs or labels.
    const toggle = unique(document, '.punch-viewer-navbar-menu [role="menuitem"]:has(.docs-icon-ink-pen-filled-22):not([aria-hidden="true"], [aria-disabled="true"])');
    const erase = unique(document, '.punch-viewer-navbar-eraser-menu [role="menuitem"]:has(.docs-icon-delete-sweep-22)');
    const hidden = toolbar?.getAttribute("aria-hidden");
    if (!slide || !toggle || !erase || !["true", "false"].includes(hidden) ||
        !viewer.querySelector('.punch-slide-markup-surface') || !document.defaultView?.PointerEvent) return null;
    return { document, viewer, slide, toggle, erase, toolbar, active: hidden === "false" };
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
  globalThis.PresenterSlides = { read, navigate, exportUrl, idPattern, readPen, activate };
})();

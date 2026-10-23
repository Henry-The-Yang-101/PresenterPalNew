// Runs only inside our disposable Slides viewer through chrome.debugger.
// Keep Google's undocumented DOM in one place; never inspect editor internals.
export async function capturePage({ slideId, slideNumber, action }) {
  const click = element => {
    for (const type of ['mousedown', 'mouseup', 'click']) {
      element.dispatchEvent(new MouseEvent(type, { bubbles: true, cancelable: true, view: window, button: 0 }));
    }
  };
  if (action === 'focus') {
    const wrapper = [...document.querySelectorAll('.punch-viewer-page-wrapper')]
      .find(el => getComputedStyle(el).display !== 'none' && getComputedStyle(el).visibility !== 'hidden');
    const target = wrapper?.querySelector('.punch-viewer-svgpage-a11yelement');
    target?.focus();
    return { focused: !!target && document.activeElement === target };
  }
  const option = document.querySelector('.punch-viewer-navbar-page [role="option"][aria-selected="true"]');
  if (Number(option?.getAttribute('aria-posinset')) !== slideNumber) return null;
  const wrappers = [...document.querySelectorAll('.punch-viewer-page-wrapper')].filter(el => {
    const style = getComputedStyle(el);
    return style.display !== 'none' && style.visibility !== 'hidden' && el.getAttribute('aria-hidden') !== 'true';
  });
  const matches = wrappers.flatMap(wrapper => [...wrapper.querySelectorAll('svg > g[id]')]
    .filter(group => group.id === slideId).map(group => ({ wrapper, svg: group.ownerSVGElement })));
  if (matches.length !== 1) return null;
  const { wrapper, svg } = matches[0];
  if (action === 'previous' || action === 'next') {
    const button = document.querySelector(action === 'previous' ? '.punch-viewer-navbar-prev' : '.punch-viewer-navbar-next');
    if (!button) throw new Error('Google Slides navigation controls are unavailable.');
    if (button.getAttribute('aria-disabled') === 'true') return { boundary: true };
    click(button);
    return { dispatched: true };
  }
  const loading = wrapper.querySelector('.sketchyViewerCommonLoadstatus');
  if (loading && getComputedStyle(loading).display !== 'none') return null;
  const box = svg.getBoundingClientRect();
  if (box.width < 1 || box.height < 1) return null;
  if (action === 'assets') {
    // This is our disposable viewer only. Keep its chrome out of the pixels;
    // navigation below dispatches directly to the controls, even while hidden.
    const navbar = document.querySelector('.punch-viewer-navbar');
    if (navbar) navbar.style.visibility = 'hidden';
    await document.fonts.ready;
    await Promise.all([...svg.querySelectorAll('image')].map(async element => {
      const href = element.href?.baseVal;
      if (!href) throw new Error('A slide image has no source.');
      const image = new Image(); image.src = href;
      await image.decode();
    }));
  }
  // Animated SVG attributes must stop changing before a frame is captured.
  let signature = 2166136261;
  const source = svg.outerHTML;
  for (let i = 0; i < source.length; i++) signature = Math.imul(signature ^ source.charCodeAt(i), 16777619);
  const next = document.querySelector('.punch-viewer-navbar-next');
  return {
    slideId, slideNumber, signature: signature >>> 0, fontsReady: document.fonts.status === 'loaded',
    nextDisabled: next?.getAttribute('aria-disabled') === 'true',
    clip: { x: box.x, y: box.y, width: box.width, height: box.height },
  };
}

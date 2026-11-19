// MAIN-world bridge to the viewer's native jump action. No picker activation,
// keyboard synthesis, URL changes, extension APIs or arbitrary method requests.
(() => {
  const requestType = 'presenter-pal:slide-goto', resultType = requestType + ':result';
  const idPattern = /^[A-Za-z0-9_.-]{1,160}$/;
  const data = (object, key) => object && typeof object === 'object'
    ? Object.getOwnPropertyDescriptor(object, key)?.value : undefined;
  const entries = object => object && typeof object === 'object'
    ? Object.entries(Object.getOwnPropertyDescriptors(object)).slice(0, 1024).map(([key, d]) => [key, d.value]) : [];
  const values = object => entries(object).map(([, value]) => value);
  function method(object, key) {
    for (let depth = 0; object && depth < 8; object = Object.getPrototypeOf(object), depth++) {
      const descriptor = Object.getOwnPropertyDescriptor(object, key);
      if (descriptor) return typeof descriptor.value === 'function' ? descriptor.value : undefined;
    }
  }
  function listeners(source, type) {
    // Closure's expando and listener-map field names change between builds.
    return values(source).filter(map => data(map, 'src') === source)
      .flatMap(map => values(map).flatMap(types => {
        const records = data(types, type);
        return Array.isArray(records) ? records.filter(record => data(record, 'src') === source &&
          data(record, 'type') === type) : [];
      }));
  }
  function jumpActions(registry) {
    // In the verified viewer source, gotoSlide(index), the picker and numeric
    // shortcuts all fire the action with docs-impression-code 552. Its generated
    // viewer-N ID and containing fields are deliberately not hard-coded.
    return [...new Set(values(registry).flatMap(map => values(map)).filter(action =>
      method(action, 'fireAction') && method(action, 'isEnabled') &&
      values(action).some(metadata => data(metadata, 'docs-impression-code') === 552)))];
  }
  function slideOrders(controller, count, currentId, currentNumber) {
    const orders = new Map();
    for (const model of values(controller)) {
      const fields = values(model);
      for (const slides of fields.filter(value => Array.isArray(value) && value.length === count)) {
        if (new Set(slides).size !== count || slides.some(slide => !slide || typeof slide !== 'object')) continue;
        for (const map of fields) {
          if (Array.isArray(map)) continue;
          const pairs = entries(map);
          if (pairs.length !== count || pairs.some(([id]) => !idPattern.test(id))) continue;
          const ids = new Map(pairs.map(([id, slide]) => [slide, id]));
          const order = slides.map(slide => ids.get(slide));
          if (ids.size === count && order.every(Boolean) && order[currentNumber - 1] === currentId) {
            orders.set(JSON.stringify(order), order);
          }
        }
      }
    }
    return [...orders.values()];
  }
  function navigate(target) {
    const deckId = location.pathname.match(/^\/presentation\/(?:u\/\d+\/)?d\/([A-Za-z0-9_-]+)\//)?.[1];
    if (!deckId || target?.deckId !== deckId || typeof target.slideId !== 'string' || !idPattern.test(target.slideId)) return 'unavailable';
    const picker = document.querySelector('.punch-viewer-navbar-page');
    const option = picker?.querySelector('[role="option"][aria-selected="true"]');
    const number = Number(option?.getAttribute('aria-posinset')), count = Number(option?.getAttribute('aria-setsize'));
    if (!Number.isInteger(number) || number < 1 || !Number.isInteger(count) || count < number || count > 500) return 'unavailable';
    const currentIds = [...document.querySelectorAll('.punch-viewer-page-wrapper')].flatMap(wrapper => {
      if (wrapper.getAttribute('aria-hidden') === 'true' || wrapper.style.display === 'none' || wrapper.style.visibility === 'hidden') return [];
      const label = wrapper.querySelector('.punch-viewer-svgpage-a11yelement')?.getAttribute('aria-label') ?? '';
      const position = label.match(/^Slide (\d+) of (\d+)(?::|$)/);
      if (position && (Number(position[1]) !== number || Number(position[2]) !== count)) return [];
      return [...wrapper.querySelectorAll('svg > g[id]')].map(group => group.id).filter(id => idPattern.test(id));
    });
    if (!currentIds.length || new Set(currentIds).size !== 1) return 'unavailable';
    const candidates = new Map();
    for (const press of listeners(picker, 'mousedown')) {
      const select = data(press, 'handler');
      if (!values(select).includes(picker)) continue;
      for (const actionListener of listeners(select, 'action')) {
        const navbar = data(actionListener, 'handler'), controller = data(navbar, 'controller');
        if (!controller || !values(navbar).includes(select)) continue;
        const orders = slideOrders(controller, count, currentIds[0], number);
        if (orders.length !== 1) continue;
        const index = orders[0].indexOf(target.slideId);
        if (index < 0) continue;
        for (const registry of values(navbar).filter(value => value && values(controller).includes(value))) {
          const actions = jumpActions(registry);
          if (actions.length === 1) {
            if (candidates.has(actions[0]) && candidates.get(actions[0]) !== index) return 'unavailable';
            candidates.set(actions[0], index);
          }
        }
      }
    }
    if (candidates.size !== 1) return 'unavailable';
    const [[action, index]] = candidates;
    if (!method(action, 'isEnabled').call(action)) return 'unavailable';
    method(action, 'fireAction').call(action, index);
    return 'dispatched';
  }
  document.addEventListener(requestType, event => {
    if (event.target !== document || typeof event.detail !== 'string' || event.detail.length > 1024) return;
    let request;
    try { request = JSON.parse(event.detail); } catch { return; }
    if (typeof request?.id !== 'string' || !/^[0-9]{1,16}$/.test(request.id)) return;
    let result = 'unavailable';
    try { result = navigate(request.target); }
    catch { /* Unknown viewer implementations fail without opening any UI. */ }
    document.dispatchEvent(new CustomEvent(resultType, { detail: JSON.stringify({ id: request.id, result }) }));
  });
})();

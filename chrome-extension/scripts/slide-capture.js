import { capturePage } from './capture-page.js';

export const CAPTURE_MARKER = 'presenterPalCapture';
const idPattern = /^[A-Za-z0-9_.-]{1,160}$/;

export function captureTarget(senderUrl, slideId, order) {
  const source = new URL(senderUrl);
  const deck = source.pathname.match(/^(\/presentation\/(?:u\/\d+\/)?d\/([A-Za-z0-9_-]+))\/edit(?:$|\/)/);
  if (source.origin !== 'https://docs.google.com' || !deck || !idPattern.test(slideId) ||
      !Array.isArray(order) || !order.length || order.length > 500 ||
      order.some(id => !idPattern.test(id)) || new Set(order).size !== order.length || !order.includes(slideId)) {
    throw new Error('Invalid background slide capture request.');
  }
  const index = order.indexOf(slideId);
  const following = order[index + 1];
  const url = new URL(`${deck[1]}/present`, source.origin);
  const account = source.searchParams.get('authuser');
  if (account) url.searchParams.set('authuser', account);
  url.searchParams.set(CAPTURE_MARKER, '1');
  url.searchParams.set('slide', `id.${following ?? slideId}`);
  return { url: url.href, expected: { slideId, slideNumber: index + 1 },
    initial: { slideId: following ?? slideId, slideNumber: index + (following ? 2 : 1) }, last: !following };
}

// One serial capture queue, independent of DeckSync's existing phone transfer
// pump. A tab is never activated and can only be debugged while we own it.
export class SlideCapture {
  constructor({ browser = chrome, now = Date.now, pause = ms => new Promise(resolve => setTimeout(resolve, ms)),
    timeout = 30_000, idle = 15_000 } = {}) {
    Object.assign(this, { browser, now, pause, timeout, idle });
    this.sessions = new Map(); this.epochs = new Map(); this.owned = new Set(); this.queue = Promise.resolve();
  }
  capture(owner, senderUrl, slideId, order) {
    if (!Number.isInteger(owner) || owner < 0) throw new Error('Invalid capture owner.');
    const target = captureTarget(senderUrl, slideId, order);
    const epoch = this.epochs.get(owner) ?? 0;
    const result = this.queue.then(async () => {
      if (epoch !== (this.epochs.get(owner) ?? 0)) throw new Error('Slide capture cancelled.');
      let session = this.sessions.get(owner);
      if (!session) {
        session = { owner, epoch, closed: false };
        this.sessions.set(owner, session);
      }
      clearTimeout(session.timer);
      session.deadline = this.now() + this.timeout;
      try {
        await this.open(session);
        const deckKey = target.url.replace(/&slide=[^&]+/, '');
        if (session.deckKey === deckKey) {
          const focus = await this.page(session, target.initial, 'focus');
          if (!focus?.focused) throw new Error('Google Slides could not focus the capture viewer.');
          // Google's native number + Enter shortcut avoids reloading the deck
          // and does not depend on translated slide-picker menu labels.
          for (const digit of String(target.initial.slideNumber)) await this.key(session, digit);
          await this.key(session, 'Enter');
        } else {
          await this.command(session, 'Page.navigate', { url: target.url });
          session.deckKey = deckKey;
        }
        await this.waitForSlide(session, target.initial);
        if (!target.last) {
          // Going back enters the preceding slide with its builds completed.
          const result = await this.page(session, target.initial, 'previous');
          if (!result?.dispatched) throw new Error('Google could not reveal the slide for capture.');
        }
        let state = await this.waitForSlide(session, target.expected);
        if (target.last) {
          // There is no following slide to return from. Complete the last
          // slide's builds, with a bound so looping media cannot hang Present.
          for (let steps = 0; !state.nextDisabled; steps++) {
            if (steps >= 100) throw new Error('The last slide has too many animation steps to capture.');
            const result = await this.page(session, target.expected, 'next');
            if (!result?.dispatched) throw new Error('Google could not complete the last slide.');
            state = await this.waitForSlide(session, target.expected);
          }
        }
        // Capture actual composited pixels, including fonts and external images.
        const clip = { ...state.clip, scale: Math.min(800 / state.clip.width, 1600 / state.clip.height, 1) };
        const image = await this.command(session, 'Page.captureScreenshot', { format: 'png', fromSurface: true, clip });
        const after = await this.page(session, target.expected);
        if (!after || after.signature !== state.signature || JSON.stringify(after.clip) !== JSON.stringify(state.clip)) {
          throw new Error('The slide changed during capture. Choose Retry.');
        }
        if (!image?.data) throw new Error('Chrome returned an empty slide screenshot.');
        return `data:image/png;base64,${image.data}`;
      } catch (error) {
        await this.close(session);
        throw new Error(`Background slide capture failed: ${error.message || 'Unknown capture error.'}`);
      } finally {
        if (!session.closed) session.timer = setTimeout(() => { void this.close(session); }, this.idle);
      }
    });
    this.queue = result.catch(() => {});
    return result;
  }
  check(session) {
    if (session.closed || session.epoch !== (this.epochs.get(session.owner) ?? 0)) throw new Error('Slide capture cancelled.');
    if (this.now() >= session.deadline) throw new Error('Google Slides did not finish rendering within 30 seconds.');
  }
  async bounded(session, operation) {
    this.check(session);
    let timer;
    try {
      const value = await Promise.race([operation(), new Promise((_, reject) => {
        timer = setTimeout(() => reject(new Error('Google Slides capture timed out.')), Math.max(1, session.deadline - this.now()));
      })]);
      this.check(session); return value;
    } finally { clearTimeout(timer); }
  }
  async open(session) {
    this.check(session);
    if (session.tabId !== undefined) return;
    const opening = this.browser.tabs.create({ url: 'about:blank', active: false }).then(async tab => {
      session.tabId = tab.id; this.owned.add(tab.id);
      if (session.closed) await this.browser.tabs.remove(tab.id).catch(() => {});
      return tab;
    });
    const tab = await this.bounded(session, () => opening);
    // Cancellation can happen while Chrome is creating the tab.
    if (session.closed) { await this.browser.tabs.remove(tab.id).catch(() => {}); throw new Error('Slide capture cancelled.'); }
    await this.bounded(session, () => this.browser.tabs.update(tab.id, { muted: true, autoDiscardable: false }));
    await this.bounded(session, () => this.browser.debugger.attach({ tabId: tab.id }, '1.3'));
    session.attached = true;
    await this.command(session, 'Emulation.setDeviceMetricsOverride', { width: 1600, height: 1000, deviceScaleFactor: 1, mobile: false });
  }
  command(session, method, params = {}) {
    if (!this.owned.has(session.tabId)) return Promise.reject(new Error('Capture tab is unavailable.'));
    return this.bounded(session, () => this.browser.debugger.sendCommand({ tabId: session.tabId }, method, params));
  }
  async page(session, expected, action) {
    const result = await this.command(session, 'Runtime.evaluate', {
      expression: `(${capturePage.toString()})(${JSON.stringify({ ...expected, action })})`,
      awaitPromise: true, returnByValue: true,
    });
    if (result.exceptionDetails) throw new Error(result.exceptionDetails.exception?.description || 'Google Slides could not prepare the capture.');
    return result.result?.value;
  }
  async key(session, key) {
    const enter = key === 'Enter';
    const params = { key, code: enter ? 'Enter' : `Digit${key}`, windowsVirtualKeyCode: enter ? 13 : key.charCodeAt(0) };
    await this.command(session, 'Input.dispatchKeyEvent', { ...params, type: 'keyDown', text: enter ? '\r' : key });
    await this.command(session, 'Input.dispatchKeyEvent', { ...params, type: 'keyUp' });
  }
  async waitForSlide(session, expected) {
    let previous, stableSince;
    while (true) {
      this.check(session);
      const state = await this.page(session, expected);
      const signature = state?.fontsReady ? JSON.stringify(state) : null;
      if (signature && signature === previous) {
        if (this.now() - stableSince >= 350) {
          const ready = await this.page(session, expected, 'assets');
          if (JSON.stringify(ready) === signature) return ready;
        }
      } else { previous = signature; stableSince = this.now(); }
      await this.pause(150);
    }
  }
  cancel(owner) {
    this.epochs.set(owner, (this.epochs.get(owner) ?? 0) + 1);
    const session = this.sessions.get(owner);
    if (session) void this.close(session);
  }
  async close(session) {
    if (session.closed) return;
    session.closed = true; clearTimeout(session.timer);
    if (this.sessions.get(session.owner) === session) this.sessions.delete(session.owner);
    if (session.attached) await this.browser.debugger.detach({ tabId: session.tabId }).catch(() => {});
    if (session.tabId !== undefined) await this.browser.tabs.remove(session.tabId).catch(() => {});
  }
  removed(tabId) {
    if (!this.owned.delete(tabId)) return false;
    for (const session of this.sessions.values()) if (session.tabId === tabId) {
      session.closed = true; clearTimeout(session.timer); this.sessions.delete(session.owner);
    }
    return true;
  }
}

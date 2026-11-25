// Per-tab player ownership. Only one frame receives commands; dialog lifetime
// is unrelated. Sequence numbers are allocated here, never from command counts.
export class PresentationCoordinator {
  constructor({ publish, requestPreview, status = () => {}, uuid = () => crypto.randomUUID() }) {
    Object.assign(this, { publish, requestPreview, status, uuid });
    this.frames = new Map(); this.active = null; this.instanceId = this.uuid(); this.seq = 0;
  }
  observe(port, state) {
    if (!validState(state)) return;
    this.frames.set(port, state);
    if (state.mode === "presenting") {
      // A hidden/preloaded second frame must not steal command ownership.
      if (this.active && this.active !== port) return;
      if (this.active !== port) { this.active = port; this.instanceId = this.uuid(); this.seq = 0; }
      this.emit(state);
    } else if (!this.active) this.emit(state);
    else if (this.active === port) { this.active = null; this.emit({ mode: "idle", deckId: state.deckId }); }
  }
  emit(state) {
    this.latest = { ...state, instanceId: this.instanceId, seq: ++this.seq };
    this.publish(this.latest);
    this.status(this.latest);
    if (state.mode === "presenting") this.requestPreview(this.active, this.latest);
  }
  disconnect(port) {
    this.frames.delete(port);
    if (this.active !== port) return;
    this.active = null;
    if (this.latest) this.emit({ mode: "idle", deckId: this.latest.deckId });
  }
  sync() {
    if (this.active) {
      try { this.active.postMessage({ type: "sync" }); } catch { this.disconnect(this.active); }
    }
    else if (this.latest) this.emit({ mode: "idle", deckId: this.latest.deckId });
  }
  navigate(command, target) {
    if (!this.active) return false;
    try { this.active.postMessage({ type: "navigate", command, ...(target ? { target } : {}) }); return true; }
    catch { this.disconnect(this.active); return false; }
  }
  pointer(update) {
    if (!this.active) return false;
    try { this.active.postMessage({ type: "pointer", ...update }); return true; }
    catch { this.disconnect(this.active); return false; }
  }
  caption({ instanceId, text }) {
    if (!this.active || instanceId !== this.latest.instanceId) return;
    try { this.active.postMessage({ type: "caption", text }); }
    catch { this.disconnect(this.active); }
  }
  pen(type, { instanceId, slideId, x, y, strokeId, color }) {
    if (!this.active || !this.latest.penSupported || instanceId !== this.latest.instanceId || slideId !== this.latest.slideId) return;
    try { this.active.postMessage({ type, slideId, x, y, strokeId, color }); }
    catch { this.disconnect(this.active); }
  }
}
export function validState(state) {
  const id = value => typeof value === "string" && /^[A-Za-z0-9_.-]{1,160}$/.test(value);
  return state && id(state.deckId) && ["idle", "presenting"].includes(state.mode) &&
    (state.mode === "idle" ? state.slideId === undefined && state.slideNumber === undefined && state.slideCount === undefined &&
      state.penSupported === undefined && state.penColorSupported === undefined :
      id(state.slideId) && Number.isInteger(state.slideNumber) && state.slideNumber > 0 &&
      Number.isInteger(state.slideCount) && state.slideCount >= state.slideNumber && state.slideCount <= 100_000 &&
      (state.penSupported === undefined || typeof state.penSupported === "boolean") &&
      (state.penColorSupported === undefined || (state.penSupported === true && typeof state.penColorSupported === "boolean"))) &&
    Object.keys(state).every(key => ["deckId", "mode", "slideId", "slideNumber", "slideCount", "penSupported", "penColorSupported"].includes(key));
}

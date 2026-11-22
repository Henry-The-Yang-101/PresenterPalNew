import { hash, imageBytes, makeManifest, previewPacket, MAX_DECK_BYTES, MAX_SLIDES } from './preview-wire.js';
import { notesPayload } from './notes-wire.js';

const MAX_RATE_LIMIT_ATTEMPTS = 8;
const MAX_RATE_LIMIT_WAIT = 180_000;

// One editor/paired phone per tab. Images are content-addressed; the ordered
// manifest is authoritative for membership. Previews are synchronized only after
// the phone acknowledges this exact challenge and complete manifest. An explicitly
// unavailable renderer can instead publish slide IDs without images and start.
export class DeckSync {
  constructor({ connection, catalog, render, notify = () => {}, release = () => {}, invalidate = () => {}, wake = () => {}, now = Date.now }) {
    Object.assign(this, { connection, catalog, render, notify, release, invalidate, wake, now });
    this.entries = new Map(); this.order = []; this.fingerprints = new Map(); this.skipped = new Map(); this.generation = 0;
    this.saved = false; this.catalogDue = Infinity; this.manifest = null; this.pending = []; this.gate = null;
    this.notesDue = Infinity;
    this.rendererUnavailable = false;
  }
  changed(preserveTransfer = false) {
    this.invalidate();
    this.generation++; this.ready = false;
    if (!preserveTransfer) { this.manifest = null; this.inFlight = null; this.pending = []; }
    this.manifestDue = true;
    if (this.gate) this.gate.verified = this.gate.revisionVerified = false;
    this.error = '';
  }
  snapshot(value) {
    this.skipAware = value.skipMetadata === true;
    const previousLimit = this.snapshotLimitError;
    this.snapshotLimitError = value.slides.length > MAX_SLIDES ? 'This deck exceeds the 500-slide preview limit.' : '';
    if (this.snapshotLimitError) { this.fail(this.snapshotLimitError); return; }
    if (previousLimit && this.error === previousLimit) this.error = '';
    const saveChanged = this.saved !== value.saved;
    // A completed save may be a notes-only edit: re-read notes without invalidating previews.
    if (this.saves !== value.saves || (saveChanged && value.saved)) this.notesDue = Math.min(this.notesDue, this.now() + 1000);
    this.saved = value.saved; this.saves = value.saves; this.catalogUrl = value.catalogUrl;
    // Saving is not a visual edit. Keep prepared images and ongoing transfers,
    // but reverify a pending Present after Google finishes saving.
    if (saveChanged && !this.saved && this.gate) this.gate.verified = this.gate.revisionVerified = false;
    const signatures = new Map(value.slides.map(s => [s.slideId, s.signature]));
    // Keep offscreen metadata when Slides virtualizes thumbnails. Missing
    // markers are unknown, never an instruction to unskip an existing slide.
    let skipChanged = false;
    for (const slide of value.slides) {
      if (typeof slide.isSkipped !== 'boolean') continue;
      if ((this.skipped.get(slide.slideId) ?? false) !== slide.isSkipped) skipChanged = true;
      this.skipped.set(slide.slideId, slide.isSkipped);
    }
    const changed = [...signatures].filter(([id, sig]) => this.fingerprints.get(id) !== sig).map(([id]) => id);
    const membership = JSON.stringify([...signatures.keys()]) !== JSON.stringify([...this.fingerprints.keys()]);
    if (changed.length || membership || skipChanged) {
      this.changed();
      for (const id of changed) {
        const entry = this.entries.get(id);
        if (entry) { entry.dirty = true; entry.due = this.now() + 3000; entry.version = (entry.version ?? 0) + 1; }
      }
      this.catalogDue = Math.min(this.catalogDue, this.now() + 3000);
    }
    this.fingerprints = signatures;
  }
  reconnect() {
    this.changed(); this.catalogDue = this.now() + 3000; this.notesSent = null;
  }
  sendNotes() {
    if (!this.notes || this.notes.signature === this.notesSent) return;
    if (this.connection.sendNotes?.(this.notes.payload)) this.notesSent = this.notes.signature;
  }
  setNotes(value) {
    if (!Array.isArray(value.notes) || value.notes.length !== value.slides.length || !value.notes.every(n => typeof n === 'string')) return false;
    const payload = notesPayload(this.deckId, value.slides, value.notes);
    this.notes = { payload, signature: JSON.stringify(payload) };
    this.sendNotes();
    return true;
  }
  async refreshNotes() {
    if (this.notesBusy || this.rateLimitAttempts >= MAX_RATE_LIMIT_ATTEMPTS || (this.error && this.rateLimitDeadline) ||
        this.now() < this.notesDue || !this.saved || !this.catalogUrl) return;
    this.notesBusy = true; this.notesDue = Infinity;
    try { this.setNotes(await this.catalog(this.catalogUrl)); }
    catch (error) { this.notesDue = this.now() + (error.retryAfter || 3000); }
    finally { this.notesBusy = false; }
  }
  begin(requestId) {
    // If incompatibility was detected during background preparation, clicking
    // Present must still wait for the image batch already being sent.
    this.suspended = false; this.changed(this.rendererUnavailable && !this.error); this.gate = { requestId, verified: false };
    this.rateLimitAttempts = 0;
    this.rateLimitDeadline = this.retryAt > this.now() ? this.now() + MAX_RATE_LIMIT_WAIT : null;
    // Existing previews remain valid when the saved revision and editor
    // fingerprints still agree. Do not re-export an unchanged deck on Present.
    this.catalogDue = Math.max(this.now(), this.catalogDue === Infinity ? 0 : this.catalogDue);
    if (this.snapshotLimitError) this.fail(this.snapshotLimitError);
  }
  cancel() { this.gate = null; this.suspended = true; this.generation++; this.invalidate(); }
  fail(message) { this.invalidate(); this.error = message; this.notify(message, this.gate?.requestId, 'error'); }
  exportsSucceeded() {
    this.rateLimitAttempts = 0; this.rateLimitDeadline = null; this.retryAt = 0;
  }
  exportWait() {
    const seconds = Math.max(1, Math.ceil((this.retryAt - this.now()) / 1000));
    if (this.rateLimitAttempts >= MAX_RATE_LIMIT_ATTEMPTS || this.now() >= this.rateLimitDeadline || this.retryAt > this.rateLimitDeadline) {
      this.fail(`Google repeatedly limited slide exports. Wait at least ${seconds} seconds, then choose Retry.`);
    } else {
      this.notify(`Google is limiting slide exports. Retrying in ${seconds} seconds…`, this.gate?.requestId, 'waiting');
    }
  }
  async refreshCatalog() {
    const generation = this.generation, saves = this.saves;
    const value = await this.catalog(this.catalogUrl);
    if (generation !== this.generation || this.error) return false;
    if (!value.slides.length || value.slides.length > MAX_SLIDES || new Set(value.slides).size !== value.slides.length) throw new Error('This deck exceeds the 500-slide preview limit or its slide list is incomplete.');
    // Visible editor IDs must agree with the saved full catalog. A mismatch
    // means Google has not saved the latest add/delete/reorder operation yet.
    const visible = [...this.fingerprints.keys()];
    if (visible.some(id => !value.slides.includes(id)) ||
        JSON.stringify(value.slides.filter(id => visible.includes(id))) !== JSON.stringify(visible)) {
      this.catalogDue = Math.min(this.catalogDue, this.now() + 3000); return false;
    }
    const newRevision = value.revision !== this.serverRevision;
    for (const id of this.entries.keys()) if (!value.slides.includes(id)) this.entries.delete(id);
    for (const id of this.skipped.keys()) if (!value.slides.includes(id)) this.skipped.delete(id);
    for (const id of value.slides) {
      if (!this.entries.has(id)) this.entries.set(id, { dirty: true, due: this.now() });
      // Google's revision also advances for notes. Observed thumbnails already
      // invalidate themselves by visual signature; only unobserved slides need
      // the conservative revision fallback.
      if (newRevision && !this.fingerprints.has(id)) { this.entries.get(id).dirty = true; this.entries.get(id).due = this.now(); }
    }
    this.order = value.slides; this.serverRevision = value.revision; this.catalogDue = Infinity;
    this.manifestDue = true;
    if (this.setNotes(value) && this.saves === saves) this.notesDue = Infinity;
    this.exportsSucceeded();
    return true;
  }
  async publish(force = false) {
    if (!this.order.length) return false;
    const generation = this.generation, gate = this.gate, unavailable = this.rendererUnavailable;
    const slides = this.order.map(slideId => {
      const entry = this.entries.get(slideId);
      const skip = this.skipped.get(slideId) === true ? { isSkipped: true } : {};
      return unavailable || entry.dirty || !entry.bytes ? { slideId, contentHash:null, width:0, height:0, byteLength:0, ...skip }
        : { slideId, contentHash:entry.contentHash, width:entry.width, height:entry.height, byteLength:entry.bytes.length, ...skip };
    });
    const manifest = await makeManifest(this.deckId, slides);
    if (generation !== this.generation || unavailable !== this.rendererUnavailable || this.error) return false;
    if (!force && this.manifest?.manifestHash === manifest.manifestHash) return true;
    // A phone request may have arrived while the manifest hash was computing.
    if (this.inFlight || this.pending.length) return false;
    if (!this.connection.sendPreviewMessage('previews.manifest', manifest)) return false;
    this.manifest = manifest; this.ready = false; this.inFlight = null; this.pending = []; this.lastProgress = this.now();
    if (force && gate?.revisionVerified && this.gate === gate) gate.verified = true;
    return true;
  }
  async tick() {
    // One asynchronous transfer pump runs alongside the serial export job.
    // Later ticks can drain phone transfers even while prepare() awaits Google.
    const sending = this.transfer();
    await this.prepare();
    await sending;
    await this.transfer();
  }
  async transfer() {
    if (this.transferBusy || this.error || !this.connection.canPresent() ||
        !this.connection.state.peerConnected || !this.connection.capabilities.includes('previews.ws.v1')) return;
    this.transferBusy = true;
    const generation = this.generation;
    try {
      // Never replace a batch's manifest before its last image is acknowledged.
      if (this.manifest && this.inFlight) {
        if (this.now() - this.lastProgress > 30_000) this.fail('The phone stopped acknowledging preview images. Reconnect and retry.');
        return;
      }
      if (this.manifest && this.pending.length) {
        if (this.now() - this.lastProgress > 30_000) {
          this.fail('Preview images could not be sent to the phone. Check the connection and retry.');
          return;
        }
        const contentHash = this.pending[0];
        const entry = [...this.entries.values()].find(e => !e.dirty && e.contentHash === contentHash);
        if (entry && this.connection.sendPreviewBytes(previewPacket(this.manifest, contentHash, entry.bytes))) {
          this.pending.shift(); this.inFlight = contentHash; this.lastProgress = this.now();
        }
        return;
      }
      if (!this.saved || this.catalogDue !== Infinity || !this.order.length ||
          (!this.rendererUnavailable && this.skipAware && this.order.some(id => !this.skipped.has(id)))) return;
      const force = this.gate?.revisionVerified && !this.gate.verified;
      if (force || this.manifestDue) {
        // A render finishing during the hash await sets this back to true.
        this.manifestDue = false;
        if (!await this.publish(force)) this.manifestDue = true;
      }
      if (this.gate?.verified && this.withoutPreviewsReady()) {
        this.notify('SVG renderer unavailable. Continuing without previews.', this.gate.requestId);
        this.release(this.gate.requestId, this.generation);
      }
      if (this.manifest && !this.ready && this.manifest.slides.every(s => s.contentHash) &&
          this.now() - this.lastProgress > 30_000) {
        this.fail('The phone has not confirmed its preview cache. Update the phone app to support preview synchronization, then reconnect and retry.');
      }
    } catch (error) {
      if (generation === this.generation) this.fail(error.message || 'Preview transfer failed. Reconnect and retry.');
    } finally { this.transferBusy = false; }
  }
  async prepare() {
    if (this.suspended) return;
    if (!this.connection.canPresent() || !this.connection.capabilities.includes('previews.ws.v1')) {
      if (this.gate && !this.error) this.notify(this.connection.state.approved
        ? 'Reconnect to a backend that supports preview synchronization.'
        : 'Pair and approve your phone before starting, or cancel and end the pairing session.', this.gate.requestId);
      return;
    }
    this.sendNotes();
    // A pending catalog refresh includes notes. Do not download it once for
    // notes and immediately again for slide order/revision.
    if (this.catalogDue === Infinity) await this.refreshNotes();
    if (this.busy || this.error) return;
    if (this.rateLimitAttempts >= MAX_RATE_LIMIT_ATTEMPTS || this.now() < (this.retryAt ?? 0) ||
        (this.rateLimitDeadline && this.now() >= this.rateLimitDeadline)) {
      this.exportWait(); return;
    }
    this.busy = true;
    const gate = this.gate, generation = this.generation;
    let progressed = false;
    try {
      if (!this.saved || !this.catalogUrl) { this.notify('Waiting for Google Slides to finish saving…', this.gate?.requestId); return; }
      if (this.catalogDue !== Infinity) {
        if (this.now() < this.catalogDue || !await this.refreshCatalog()) return;
      }
      const todo = !this.rendererUnavailable && this.order.find(id => this.entries.get(id).dirty && this.entries.get(id).due <= this.now());
      if (todo) {
        const entry = this.entries.get(todo), version = entry.version;
        this.notify(`Preparing slide ${this.order.indexOf(todo) + 1} of ${this.order.length}…`, this.gate?.requestId);
        let result;
        try { result = await this.render(todo); }
        catch (error) {
          if (error.code !== 'SVG_RENDERER_UNAVAILABLE') throw error;
          if (this.gate !== gate || this.generation !== generation) return;
          // Keep the active manifest/receipts intact. The transfer pump drains
          // any in-progress batch before replacing it with image-free metadata.
          // Retry renderer discovery when the editor reconnects/reloads.
          this.rendererUnavailable = true; this.manifestDue = true;
          this.notify('SVG renderer unavailable. Continuing without previews.', this.gate?.requestId);
          progressed = true;
          return;
        }
        const bytes = imageBytes(result.dataUrl), contentHash = await hash(bytes);
        if (entry.version !== version || this.entries.get(todo) !== entry) return;
        if ([...this.entries.values()].reduce((n,e) => n + (e === entry ? 0 : e.bytes?.length ?? 0), bytes.length) > MAX_DECK_BYTES) throw new Error('This deck exceeds the 32 MiB phone-preview budget.');
        Object.assign(entry, { bytes, contentHash, width:result.width, height:result.height, dirty:false });
        this.exportsSucceeded();
        this.manifestDue = true;
        progressed = true;
        return;
      }
      if (!this.rendererUnavailable && this.order.some(id => this.entries.get(id).dirty)) return;
      if (!this.rendererUnavailable && this.skipAware && this.order.some(id => !this.skipped.has(id))) {
        throw new Error('Google Slides did not provide skip status for every slide. Reload the editor and retry.');
      }
      if (this.gate && !this.gate.revisionVerified) {
        const generation = this.generation, revision = this.serverRevision;
        this.notify('Verifying the saved deck before starting…', this.gate.requestId);
        if (!await this.refreshCatalog() || this.gate !== gate || generation !== this.generation || revision !== this.serverRevision) return;
        this.gate.revisionVerified = true;
        // The transfer pump sends a fresh final challenge after draining the
        // current batch. Only that challenge can mark the gate verified.
        this.manifestDue = true;
        progressed = true;
      }
      if (!this.connection.state.peerConnected) {
        this.notify('Connect the paired phone to finish synchronizing previews.', this.gate?.requestId); return;
      }
    } catch (error) {
      if (this.gate !== gate || this.generation !== generation) return; // Superseded work cannot fail its replacement.
      if (error.retryAfter) {
        this.retryAt = this.now() + error.retryAfter;
        this.rateLimitDeadline ??= this.now() + MAX_RATE_LIMIT_WAIT;
        if (error.attempted !== false) this.rateLimitAttempts = (this.rateLimitAttempts ?? 0) + 1;
        this.exportWait();
      } else this.fail(error.message || 'Preview synchronization failed. Cancel and retry.');
    }
    finally {
      this.busy = false;
      // Keep one serial renderer, but start its next job as soon as this one
      // finishes instead of waiting for the periodic timeout/debounce poll.
      if (progressed) this.wake();
    }
  }
  receive(event) {
    const p = event.payload, m = this.manifest;
    if (event.type === 'previews.error') { this.reconnect(); return; }
    if (!m || p.syncId !== m.syncId) return;
    if (event.type === 'previews.request' && p.manifestHash === m.manifestHash && Array.isArray(p.hashes) &&
        p.hashes.length <= MAX_SLIDES && p.hashes.every(h => m.slides.some(s => s.contentHash === h))) {
      this.pending = [...new Set(p.hashes)]; this.inFlight = null; this.ready = false; this.lastProgress = this.now();
      this.wake();
    }
    if (event.type === 'previews.received' && p.contentHash === this.inFlight) {
      this.inFlight = null; this.lastProgress = this.now(); this.wake();
    }
    if (event.type === 'previews.ready' && p.manifestHash === m.manifestHash && !this.inFlight && !this.pending.length &&
        m.slides.every(s => s.contentHash) && !this.order.some(id => this.entries.get(id).dirty) && this.catalogDue === Infinity) {
      this.ready = true;
      if (!this.gate || this.gate.verified) this.notify(`Phone previews synchronized (${m.slides.length} slides).`, this.gate?.requestId);
      if (this.gate?.verified && this.saved) this.release(this.gate.requestId, this.generation);
    }
  }
  withoutPreviewsReady() {
    return this.rendererUnavailable && !this.error && !this.inFlight && !this.pending.length && !this.manifestDue &&
      this.catalogDue === Infinity && this.manifest?.slides.every(s => s.contentHash === null) &&
      this.notes && this.notesSent === this.notes.signature && !this.notesBusy && this.notesDue === Infinity;
  }
  confirm(requestId, generation) {
    if (this.gate?.requestId !== requestId || !this.gate.verified || this.error || (!this.ready && !this.withoutPreviewsReady()) || !this.saved || this.generation !== generation ||
        !this.connection.state.peerConnected || !this.connection.canPresent()) return false;
    this.gate = null; return true;
  }
}

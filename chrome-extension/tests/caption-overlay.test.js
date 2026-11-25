import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import test from "node:test";
import vm from "node:vm";

test("captions mount in fullscreen, render literally, and expire or clear", () => {
  const sandbox = {};
  vm.runInNewContext(readFileSync(new URL("../scripts/caption-overlay.js", import.meta.url), "utf8"), sandbox);
  const host = { appendChild: node => { node.parentNode = host; } };
  const line = { style: {} };
  const banner = { style: {}, appendChild(node) { this.child = node; }, remove() { this.parentNode = null; } };
  let expiry;
  const timers = {
    setTimeout(callback) { expiry = callback; return 1; },
    clearTimeout() { expiry = undefined; },
  };
  const overlay = sandbox.PresenterCaptionOverlay.create(
    { fullscreenElement: host, createElement: tag => tag === "span" ? line : banner }, timers,
  );
  overlay.show("<b>literal text</b>");
  assert.equal(banner.parentNode, host);
  assert.equal(banner.child, line);
  assert.equal(line.textContent, "<b>literal text</b>");
  overlay.show("x".repeat(241));
  assert.equal(line.textContent, "<b>literal text</b>");
  expiry();
  assert.equal(banner.parentNode, null);
  overlay.show("Next phrase");
  overlay.show("");
  assert.equal(banner.parentNode, null);
  assert.equal(expiry, undefined);
});

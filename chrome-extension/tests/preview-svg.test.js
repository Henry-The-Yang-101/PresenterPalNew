import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import { readFileSync } from 'node:fs';
import { DOMParser, XMLSerializer } from '@xmldom/xmldom';

const context = vm.createContext({ DOMParser: class extends DOMParser {
  constructor() { super({ onError: () => { throw new Error('Invalid XML'); } }); }
}, XMLSerializer });
vm.runInContext(readFileSync(new URL('../scripts/preview-svg.js', import.meta.url), 'utf8'), context);
const prepare = context.PresenterPreviewSvg.prepare;
const svg = content => `<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" viewBox="0 0 800 450">${content}</svg>`;

test('hyperlinks lose both href forms while retaining their visible content and transforms', () => {
  const result = prepare(svg('<a href="https://example.com" xlink:href="https://example.org" transform="translate(10 20)"><text>Linked title</text><rect width="20" height="30"/></a>'));
  const document = new DOMParser().parseFromString(result.svg, 'image/svg+xml');
  const link = document.getElementsByTagName('a')[0];
  assert.equal(link.hasAttribute('href'), false);
  assert.equal(link.hasAttributeNS('http://www.w3.org/1999/xlink', 'href'), false);
  assert.equal(link.textContent, 'Linked title');
  assert.equal(link.getAttribute('transform'), 'translate(10 20)');
  assert.equal(link.getElementsByTagName('rect').length, 1);
  assert.equal(result.viewBox, '0 0 800 450');
});

test('navigation schemes are removed rather than followed or treated as image dependencies', () => {
  for (const destination of ['mailto:person@example.com', 'javascript:alert(1)', '#another-slide']) {
    const result = prepare(svg(`<a href="${destination}"><text>Title</text></a>`));
    assert.doesNotMatch(result.svg, /href=/);
    assert.match(result.svg, /Title/);
  }
});

test('embedded images and local resource references remain intact', () => {
  const content = '<defs><path id="shape" d="M0 0L20 20"/></defs><use href="#shape"/><image xlink:href="data:image/png;base64,aGVsbG8="/>';
  const result = prepare(svg(content));
  assert.match(result.svg, /href="#shape"/);
  assert.match(result.svg, /xlink:href="data:image\/png;base64,aGVsbG8="/);
});

test('an anchor cannot hide an external image or another external resource', () => {
  for (const content of [
    '<a href="https://example.com"><image href="https://example.com/private-image"/></a>',
    '<use xlink:href="https://example.com/shapes.svg#shape"/>',
    '<image href="relative-image.png"/>',
  ]) {
    assert.throws(() => prepare(svg(content)), error => {
      assert.match(error.message, /external resource/);
      assert.doesNotMatch(error.message, /example\.com|private-image/);
      return true;
    });
  }
});

test('malformed, non-SVG, executable and foreign-object exports still fail explicitly', () => {
  for (const source of ['<svg><g></svg>', '<html xmlns="http://www.w3.org/1999/xhtml"/>',
    '<parsererror xmlns="http://www.mozilla.org/newlayout/xml/parsererror.xml">Bad XML</parsererror>']) {
    assert.throws(() => prepare(source), /invalid SVG export/);
  }
  assert.throws(() => prepare(svg('<script>alert(1)</script>')), /unsupported script element/);
  assert.throws(() => prepare(svg('<foreignObject/>')), /unsupported foreignObject element/);
});

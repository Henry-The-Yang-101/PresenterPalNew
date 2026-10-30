import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import { readFileSync } from 'node:fs';
import { DOMParser, XMLSerializer } from '@xmldom/xmldom';
const context = vm.createContext({ DOMParser: class extends DOMParser {
  constructor() { super({ onError: () => { throw new Error('Invalid XML'); } }); }
}, XMLSerializer, URL, TextEncoder, TextDecoder, btoa, fetch });
vm.runInContext(readFileSync(new URL('../scripts/svg-renderer.js', import.meta.url), 'utf8'), context);
const { Packager, parse, cssUrls } = context.PresenterSvgRenderer;
const base = 'https://docs.google.com/presentation/d/deck/present?slide=id.a';
const svg = content => parse(`<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" viewBox="0 0 960 540">${content}</svg>`);
const serialize = node => new XMLSerializer().serializeToString(node);
const item = (text, type = 'image/svg+xml') => ({ bytes: new TextEncoder().encode(text), type });
test('embedded images, clipping, masks, gradients, transform, alpha and stacking remain self-contained', async () => {
  let reads = 0;
  const packager = new Packager({ base, read: async url => { reads++; assert.match(url, /^https:/); return item('image', 'image/png'); } });
  const root = svg('<defs><clipPath id="crop"><rect width="12" height="14"/></clipPath><linearGradient id="gradient"><stop stop-color="red"/></linearGradient><mask id="mask"><path d="M0 0L10 10"/></mask></defs><g transform="matrix(1 0 0 1 4 5)" opacity=".35" clip-path="url(#crop)" mask="url(#mask)"><rect fill="url(#gradient)" width="20" height="30"/><image xlink:href="https://docs.google.com/slides-images/a" preserveAspectRatio="xMidYMid slice"/><image href="https://docs.google.com/slides-images/a"/></g>');
  await packager.inline(root); const result = serialize(root);
  assert.equal(reads, 1); assert.doesNotMatch(result, /href="https/); assert.match(result, /data:image\/png;base64/);
  assert.match(result, /matrix\(1 0 0 1 4 5\)/); assert.match(result, /opacity=".35"/); assert.match(result, /xMidYMid slice/);
  assert.ok(result.indexOf('<rect fill=') < result.indexOf('<image'));
});
test('absolute local references normalize and missing SVG definitions fail instead of disappearing', async () => {
  const packager = new Packager({ base, read: () => { throw new Error('must not fetch'); } });
  const root = svg(`<defs><path id="glyph" d="M0 0"/></defs><use href="${base.replace(/&/g,'&amp;')}#glyph" style="clip-path:url('#glyph')"/>`);
  await packager.inline(root); assert.match(serialize(root), /href="#glyph"/);
  await assert.rejects(packager.inline(svg('<rect fill="url(#missing)"/>')), /definition is missing/);
});
test('links and executable behaviors are removed while their visible content survives', async () => {
  const root = svg('<script>bad()</script><a href="javascript:bad()"><path onclick="bad()" fill="red" d="M0 0"/></a><animate attributeName="opacity"/></svg>'.replace('</svg>',''));
  await new Packager({ base, read: () => assert.fail() }).inline(root);
  const result = serialize(root); assert.doesNotMatch(result, /javascript|onclick|<script|<animate/); assert.match(result, /fill="red"/);
  await assert.rejects(new Packager({ base }).inline(svg('<foreignObject/>')), /embedded HTML object/);
});
test('nested SVG image dependencies inline recursively and cyclic resources fail visibly', async () => {
  const packager = new Packager({ base, read: async url => url.endsWith('outer.svg') ? item('<svg xmlns="http://www.w3.org/2000/svg"><image href="inner.png"/></svg>') : item('pixels', 'image/png') });
  const root = svg('<image href="https://docs.google.com/slides-images/outer.svg"/>'); await packager.inline(root);
  const encoded = root.getElementsByTagName('image')[0].getAttribute('href').split(',')[1];
  assert.match(atob(encoded), /data:image\/png;base64/); assert.doesNotMatch(atob(encoded), /href="inner/);
  const cyclic = new Packager({ base, read: async () => item('<svg xmlns="http://www.w3.org/2000/svg"><image href="cycle.svg"/></svg>') });
  await assert.rejects(cyclic.inline(svg('<image href="https://docs.google.com/slides-images/cycle.svg"/>')), /cycle/);
});
test('external SVG symbols are imported with isolated IDs and preserved references', async () => {
  const packager = new Packager({ base, read: async () => item('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 10 10"><defs><path id="glyph" d="M0 0L10 10"/></defs><use href="#glyph"/></svg>') });
  const root = svg('<path id="glyph"/><use href="https://docs.google.com/slides-images/symbol.svg#glyph"/>'); await packager.inline(root);
  const result = serialize(root); assert.match(result, /id="pp-dependency-1-glyph"/); assert.match(result, /href="#pp-dependency-1-glyph"/);
});
test('font bytes and unicode/weight/style descriptors are embedded; unavailable custom fonts fail', async () => {
  const packager = new Packager({ base, read: async () => item('fontbytes', 'font/woff2'), fontFaces: [{ family: 'Special Font', src: 'local("Special Font"), url("https://fonts.gstatic.com/a.woff2") format("woff2")', base, weight: '700', style: 'italic', range: 'U+0000-00FF' }] });
  const root = svg('<text font-family="Special Font" font-weight="700">Hello</text>'); await packager.fonts(root);
  const result = serialize(root); assert.match(result, /data:font\/woff2;base64/); assert.match(result, /font-weight:700/); assert.match(result, /font-style:italic/); assert.match(result, /unicode-range:U\+0000-00FF/); assert.doesNotMatch(result, /local\(/);
  await assert.rejects(new Packager({ base }).fonts(svg('<text font-family="Missing Custom Font">A</text>')), /cannot be embedded/);
});
test('exact browser-local font sources are read with font scope and embed shaping/metric descriptors', async () => {
  const fontFaces = [{family: 'docs-Pacifico', src: 'url("filesystem:https://docs.google.com/persistent/docs/fonts/exact.woff2")', base,
    variationSettings: '"wght" 700', featureSettings: '"liga" 1', ascentOverride: '90%', descentOverride: '20%', lineGapOverride: '0%', sizeAdjust: '101%'}];
  const packager = new Packager({base, fontFaces, readLocal: async (url, kind) => { assert.equal(kind, 'font'); assert.match(url, /fonts\/exact/); return item('exact-bytes', 'font/woff2'); }});
  const root = svg('<text font-family="docs-Pacifico">testing</text>'); await packager.fonts(root); await packager.inline(root);
  const result = serialize(root);
  assert.match(result, /data:font\/woff2;base64/); assert.doesNotMatch(result, /filesystem:/);
  for (const descriptor of ['font-variation-settings:', 'font-feature-settings:', 'ascent-override:90%', 'descent-override:20%', 'line-gap-override:0%', 'size-adjust:101%']) assert.ok(result.includes(descriptor));
});
test('captured bytes supersede a broken local CSS reference for the same complete face', async () => {
  const fontFaces = [
    { family: 'docs-Pacifico', src: 'url("filesystem:https://docs.google.com/persistent/docs/fonts/missing.woff2")', base },
    { family: 'docs-Pacifico', src: 'url("data:font/woff2;base64,ZXhhY3Q=")', base, kind: 'bytes', weight: '400',
      style: 'normal', stretch: 'normal', range: 'U+0-10FFFF', variant: 'normal', featureSettings: 'normal', variationSettings: 'normal',
      ascentOverride: 'normal', descentOverride: 'normal', lineGapOverride: 'normal', sizeAdjust: '100%' },
  ];
  const root = svg('<text font-family="docs-Pacifico">testing</text>');
  await new Packager({ base, fontFaces, readLocal: () => assert.fail('Captured bytes must avoid the stale local reference') }).fonts(root);
  const result = serialize(root);
  assert.match(result, /data:font\/woff2;base64,ZXhhY3Q=/); assert.doesNotMatch(result, /filesystem:/);
  assert.equal((result.match(/@font-face/g) || []).length, 1);
});
test('a failed captured URL can fall back to a readable exact face without changing its descriptors', async () => {
  const requests = [], descriptors = { family: 'docs-Pacifico', weight: '700', style: 'italic', range: 'U+0000-00FF', base };
  const root = svg('<text font-family="docs-Pacifico" font-weight="700" font-style="italic">testing</text>');
  await new Packager({ base, fontFaces: [
    { ...descriptors, kind: 'css', src: 'url("filesystem:https://docs.google.com/persistent/docs/fonts/missing.woff2")' },
    { ...descriptors, src: 'url("https://fonts.gstatic.com/exact.woff2")' },
  ], readLocal: async () => { requests.push('local'); throw new Error('Local slide font could not be read.'); },
  read: async url => { requests.push(url); return item('exact-font', 'font/woff2'); } }).fonts(root);
  assert.deepEqual(requests, ['local', 'https://fonts.gstatic.com/exact.woff2']);
  const result = serialize(root);
  assert.match(result, /font-weight:700/); assert.match(result, /font-style:italic/); assert.match(result, /unicode-range:U\+0000-00FF/);
});
test('captured bytes cannot substitute for a different weight, style, character subset or metric override', async () => {
  for (const mismatch of [{ weight: '700' }, { style: 'italic' }, { range: 'U+0400-04FF' }, { ascentOverride: '90%' }]) {
    const fontFaces = [
      { family: 'Needed', src: 'url("filesystem:https://docs.google.com/persistent/docs/fonts/missing.woff2")', base },
      { family: 'Needed', src: 'url("data:font/woff2;base64,YQ==")', kind: 'bytes', base, ...mismatch },
    ];
    await assert.rejects(new Packager({ base, fontFaces, readLocal: async () => { throw new Error('Local slide font could not be read.'); } })
      .fonts(svg('<text font-family="Needed">Hello</text>')), /Local slide font could not be read/);
  }
});
test('font source URL alternatives stop after the first readable source', async () => {
  const root = svg('<text font-family="Needed">A</text>'), requests = [];
  await new Packager({ base, fontFaces: [{ family: 'Needed', base,
    src: 'local("Needed"), url("filesystem:https://docs.google.com/persistent/docs/fonts/missing.woff2") format("woff2"), url("//fonts.gstatic.com/exact.woff2") format("woff2"), url("https://fonts.gstatic.com/unused.woff2")' }],
  readLocal: async () => { requests.push('local'); throw new Error('Local font unavailable'); },
  read: async url => { requests.push(url); return item('exact', 'font/woff2'); } }).fonts(root);
  assert.deepEqual(requests, ['local', 'https://fonts.gstatic.com/exact.woff2']);
  assert.doesNotMatch(serialize(root), /filesystem:|unused\.woff2|local\(/);
});
test('font alternatives preserve commas and parentheses inside quoted URLs', async () => {
  const root = svg('<text font-family="Needed">A</text>'), requests = [];
  await new Packager({ base, fontFaces: [{ family: 'Needed', base,
    src: 'url("https://fonts.gstatic.com/exact(a,b).woff2") format("woff2"), url("https://fonts.gstatic.com/unused.woff2")' }],
  read: async url => { requests.push(url); return item('exact', 'font/woff2'); } }).fonts(root);
  assert.deepEqual(requests, ['https://fonts.gstatic.com/exact(a,b).woff2']);
});
test('cancelling font embedding cannot be swallowed by an alternative source', async () => {
  const abort = new DOMException('Cancelled', 'AbortError'); let reads = 0;
  await assert.rejects(new Packager({ base, fontFaces: [
    { family: 'Needed', base, src: 'url("https://fonts.gstatic.com/first.woff2"), url("https://fonts.gstatic.com/second.woff2")' },
  ], read: async () => { reads++; throw abort; } }).fonts(svg('<text font-family="Needed">A</text>')), error => error === abort);
  assert.equal(reads, 1);
});
test('readable local image bytes with missing MIME metadata embed by signature; opaque HTML is rejected', async () => {
  const packager = new Packager({base, readLocal: async (_, kind) => {
    assert.equal(kind, 'image'); return {type: '', bytes: Uint8Array.from([0x47,0x49,0x46,0x38,0x39,0x61,1,0,1,0])};
  }});
  const root = svg('<image href="filesystem:https://docs.google.com/persistent/docs/documents/deck/image/a"/>');
  await packager.inline(root); assert.match(serialize(root), /data:image\/gif;base64/);
  const invalid = new Packager({base, readLocal: async () => item('<html>Sign in</html>', 'application/octet-stream')});
  await assert.rejects(invalid.inline(svg('<image href="filesystem:https://docs.google.com/persistent/docs/documents/deck/image/a"/>')), /Invalid image/);
});
test('CSS URL parsing handles quoted parentheses and escaped local identifiers', async () => {
  const result = await cssUrls('fill:url("#a(b)");stroke:url(\'#a\\62\')', async url => url);
  assert.match(result, /#a\(b\)/); assert.match(result, /#ab/);
});
test('video posters retain SVG placement, rotation, crop, masks and alpha', () => {
  const root = svg('<foreignObject x="40" y="20" width="300" height="180" transform="rotate(15)" clip-path="url(#crop)" opacity=".4"/>');
  const image = context.PresenterSvgRenderer.posterImage(root.firstChild, 'https://i.ytimg.com/vi/video/poster.jpg', 'cover', '0% 100%');
  assert.equal(image.localName, 'image'); assert.equal(image.getAttribute('transform'), 'rotate(15)');
  assert.equal(image.getAttribute('clip-path'), 'url(#crop)'); assert.equal(image.getAttribute('opacity'), '.4');
  assert.equal(image.getAttribute('width'), '300'); assert.equal(image.getAttribute('preserveAspectRatio'), 'xMinYMax slice');
  assert.throws(() => context.PresenterSvgRenderer.posterImage(root.firstChild, 'poster', 'none'), /fit/);
});
test('static build flattening reveals the title while preserving authored alpha and transforms inside it', () => {
  class Style {
    constructor(value = {}) { this.values = { ...value }; }
    getPropertyValue(key) { return this.values[key] || ''; }
    setProperty(key, value) { this.values[key] = value; }
    removeProperty(key) { delete this.values[key]; }
  }
  function node(id, attributes = {}, values = {}, children = []) {
    const value = { id, children, style: new Style(values), getAttribute: key => attributes[key] || '',
      getElementsByTagName: () => children.flatMap(child => [child, ...child.getElementsByTagName('*')]),
      cloneNode: () => node(id, attributes, value.style.values, children.map(child => child.cloneNode(true))) };
    return value;
  }
  const path = node('', { opacity: '.35', transform: 'rotate(12)' }, { opacity: '.35', transform: 'matrix(1 0 0 1 5 6)' });
  const group = node('i0', {}, { opacity: '0', transform: 'matrix(1 0 0 1 -100 0)' }, [node('a11y-i0'), path]);
  const copy = context.PresenterSvgRenderer.snapshot(node('slide', {}, {}, [group]), node => node.style);
  assert.equal(copy.children[0].style.getPropertyValue('opacity'), '1');
  assert.equal(copy.children[0].style.getPropertyValue('transform'), '');
  assert.equal(copy.children[0].children[1].style.getPropertyValue('opacity'), '.35');
  assert.equal(copy.children[0].children[1].style.getPropertyValue('transform'), 'matrix(1 0 0 1 5 6)');
});
test('external paint servers become local definitions rather than unresolved data-image fills', async () => {
  const packager = new Packager({ base, read: async () => item('<svg xmlns="http://www.w3.org/2000/svg"><defs><linearGradient id="paint"><stop stop-color="red"/></linearGradient></defs></svg>') });
  const root = svg('<rect fill="url(https://docs.google.com/slides-images/paint.svg#paint)"/>');
  await packager.inline(root); assert.match(serialize(root), /url\(&quot;#pp-dependency-1-paint&quot;\)/);
  assert.match(serialize(root), /linearGradient id="pp-dependency-1-paint"/);
  await assert.rejects(packager.inline(svg('<rect fill="url(https://docs.google.com/slides-images/paint.svg)"/>')), /no definition ID/);
});
test('embedded nested SVGs cannot carry scripts, HTML, doctypes or dangling dependencies', async () => {
  assert.throws(() => parse('<!DOCTYPE svg [<!ENTITY x "bad">]><svg xmlns="http://www.w3.org/2000/svg"/>'), /entity/);
  const nested = 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent('<svg xmlns="http://www.w3.org/2000/svg"><script>bad()</script><path d="M0 0"/></svg>');
  const root = svg(`<image href="${nested}"/>`); await new Packager({ base }).inline(root);
  const result = atob(root.firstChild.getAttribute('href').split(',')[1]); assert.doesNotMatch(result, /<script/); assert.match(result, /<path/);
});

test('filmstrip snapshots omit skipped-slide editor decorations while retaining the authored scene and definitions', async () => {
  const root = svg('<defs><clipPath id="viewport"><rect width="960" height="540"/></clipPath></defs><g transform="scale(.5)" clip-path="url(#viewport)"><defs><linearGradient id="paint"><stop stop-color="red"/></linearGradient></defs><g id="filmstrip-slide-4-slide-a"><path fill="url(#paint)" d="M0 0H960V540H0Z"/><image href="https://lh3.googleusercontent.com/authored-image"/></g><g id="skipped-overlay"><path fill="gray" opacity=".5" d="M0 0H960V540H0Z"/><g><image href="//ssl.gstatic.com/docs/presentations/images/hide_slide.png"/></g></g></g>');
  const before = serialize(root), copy = context.PresenterSvgRenderer.snapshot(root, () => null, 'filmstrip-slide-4-slide-a');
  const requests = [];
  await new Packager({ base, read: async value => { requests.push(value); return item('pixels', 'image/png'); } }).inline(copy);
  assert.deepEqual(requests, ['https://lh3.googleusercontent.com/authored-image']);
  const output = serialize(copy);
  assert.doesNotMatch(output, /hide_slide|skipped-overlay|fill="gray"/);
  assert.match(output, /filmstrip-slide-4-slide-a/); assert.match(output, /scale\(.5\)/);
  assert.match(output, /clipPath id="viewport"/); assert.match(output, /linearGradient id="paint"/);
  assert.match(output, /data:image\/png;base64/);
  assert.equal(serialize(root), before); // The editor's skipped marker remains untouched.
});
test('a URL authored inside the slide is retained even if it resembles an editor decoration', async () => {
  const root = svg('<g id="filmstrip-slide-0-slide-a"><path d="M0 0H10V10Z"/><image href="https://ssl.gstatic.com/docs/presentations/images/hide_slide.png"/></g>');
  const copy = context.PresenterSvgRenderer.snapshot(root, () => null, 'filmstrip-slide-0-slide-a');
  await assert.rejects(new Packager({ base, read: () => { throw new Error('Authored asset must still pass host validation'); } }).inline(copy), /Authored asset/);
});
test('scoping a snapshot refuses missing or duplicate authored groups', () => {
  for (const content of ['<g id="other"/>', '<g id="slide"/><g id="slide"/>']) {
    assert.throws(() => context.PresenterSvgRenderer.snapshot(svg(content), () => null, 'slide'), /missing or ambiguous/);
  }
});
test('nested authored groups with the filmstrip prefix stay inside the exact slide scope', () => {
  const root = svg('<g><g id="filmstrip-slide-4-slide-a"><path d="M0 0H10V10Z"/><g id="filmstrip-slide-4-slide-a-bg"/><g id="filmstrip-slide-4-shape"><text>Authored text</text></g></g><g id="overlay"><image href="//ssl.gstatic.com/docs/presentations/images/hide_slide.png"/></g></g>');
  const copy = context.PresenterSvgRenderer.snapshot(root, () => null, 'filmstrip-slide-4-slide-a'), output = serialize(copy);
  assert.match(output, /filmstrip-slide-4-slide-a-bg/); assert.match(output, /Authored text/); assert.doesNotMatch(output, /hide_slide|overlay/);
});

function opaqueSheet(href) {
  return { href, get cssRules() { throw Object.assign(new Error('Cross-origin stylesheet'), { name: 'SecurityError' }); } };
}
function fontRule(family, src = 'url("https://fonts.gstatic.com/needed.woff2")') {
  const properties = { 'font-family': family, src, 'font-weight': '400' };
  return { type: 5, style: { getPropertyValue: name => properties[name] || '' } };
}
test('unreadable editor/account/extension stylesheets never become asset requests', async () => {
  const document = { baseURI: base, styleSheets: [
    opaqueSheet('https://www.gstatic.com/og/_/ss/editor.css'),
    opaqueSheet('https://ssl.gstatic.com/docs/editor.css'),
    opaqueSheet('chrome-extension://other-extension/editor.css'),
    { cssRules: [fontRule('Needed'), fontRule('Unrelated UI Font')] },
  ] };
  const faces = await context.PresenterSvgRenderer.fontFaces(document, () => assert.fail('Unrelated CSS must not be fetched'), ['needed']);
  assert.deepEqual(Array.from(faces, f => f.family), ['Needed']);
});
test('an inaccessible imported UI stylesheet cannot cause its readable parent to be fetched', async () => {
  const parent = { href: 'https://docs.google.com/editor.css', cssRules: [
    { type: 3, href: 'https://www.gstatic.com/og/account.css', styleSheet: opaqueSheet('https://www.gstatic.com/og/account.css') },
    { type: 4, cssRules: [fontRule('Needed')] },
  ] };
  const faces = await context.PresenterSvgRenderer.fontFaces({ baseURI: base, styleSheets: [parent] }, () => assert.fail('No stylesheet downloads'), ['Needed']);
  assert.equal(faces.length, 1);
});
test('skipping inaccessible CSS still requires readable bytes for a necessary custom font', async () => {
  const faces = await context.PresenterSvgRenderer.fontFaces({ baseURI: base, styleSheets: [opaqueSheet('https://www.gstatic.com/og/account.css')] }, () => assert.fail(), ['Needed']);
  await assert.rejects(new Packager({ base, fontFaces: faces }).fonts(svg('<text font-family="Needed">A</text>')), /needed.*cannot be embedded/i);
  const captured = { family: 'Needed', src: 'url("data:font/woff2;base64,ZXhhY3Q=")', base };
  const root = svg('<text font-family="Needed">A</text>');
  await new Packager({ base, fontFaces: [...faces, captured] }).fonts(root);
  assert.match(serialize(root), /data:font\/woff2;base64/);
});
test('remote font CSS is limited to Google Fonts endpoints naming a needed family', async () => {
  const requests = [], cssText = '@font-face{font-family:Needed;src:url(needed.woff2)}';
  const doc = { baseURI: base, styleSheets: [
    opaqueSheet('https://fonts.googleapis.com/css2?family=Unrelated'),
    opaqueSheet('https://fonts.googleapis.com/not-css?family=Needed'),
    opaqueSheet('https://fonts.googleapis.com.evil.example/css2?family=Needed'),
    opaqueSheet('https://fonts.googleapis.com/css2?family=Needed:wght@400'),
  ] };
  context.CSSStyleSheet = class { replaceSync(source) { assert.equal(source, cssText); this.cssRules = [fontRule('Needed', 'url(needed.woff2)')]; } };
  try {
    const faces = await context.PresenterSvgRenderer.fontFaces(doc, async value => { requests.push(value); return item(cssText, 'text/css'); }, ['Needed']);
    assert.deepEqual(requests, ['https://fonts.googleapis.com/css2?family=Needed:wght@400']); assert.equal(faces.length, 1);
    assert.equal(faces[0].base, requests[0]);
  } finally { delete context.CSSStyleSheet; }
});
test('required font CSS download failures retain their dependency classification', async () => {
  await assert.rejects(context.PresenterSvgRenderer.fontFaces({ baseURI: base, styleSheets: [opaqueSheet('https://fonts.googleapis.com/css?family=Needed')] },
    async () => { throw new Error('Download failed'); }, ['Needed']), /font stylesheet dependency failed: Download failed/);
});
test('a genuinely required asset on a blocked host still fails with its resource kind', async () => {
  const read = async () => { throw new Error('A slide dependency is on an unsupported resource host (https://www.gstatic.com).'); };
  const packager = new Packager({ base, read, fontFaces: [ { family: 'Needed', src: 'url("https://www.gstatic.com/fonts/needed.woff2")', base } ] });
  await assert.rejects(packager.fonts(svg('<text font-family="Needed">A</text>')), /Slide font dependency failed:.*www.gstatic.com/);
  await assert.rejects(packager.inline(svg('<image href="https://www.gstatic.com/authored-image.png"/>')), /Slide image dependency failed:.*www.gstatic.com/);
});

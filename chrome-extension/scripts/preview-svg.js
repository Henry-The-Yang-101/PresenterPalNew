(() => {
  const SVG_NAMESPACE = 'http://www.w3.org/2000/svg';

  function prepare(source) {
    let xml;
    try { xml = new DOMParser().parseFromString(source, 'image/svg+xml'); }
    catch { throw new Error('Google returned an invalid SVG export.'); }
    const elements = Array.from(xml.getElementsByTagName('*'));
    if (xml.documentElement?.localName !== 'svg' || xml.documentElement.namespaceURI !== SVG_NAMESPACE ||
        elements.some(el => el.localName === 'parsererror')) {
      throw new Error('Google returned an invalid SVG export.');
    }
    for (const element of elements) {
      if (['script', 'foreignObject'].includes(element.localName)) {
        throw new Error(`The slide export contains an unsupported ${element.localName} element.`);
      }
      for (const attribute of Array.from(element.attributes)) {
        if (attribute.localName !== 'href') continue;
        if (element.namespaceURI === SVG_NAMESPACE && element.localName === 'a') {
          // A hyperlink is navigation, not an image dependency. Keep its visible
          // content and transforms, but make every link inert in the preview.
          element.removeAttributeNode(attribute);
        } else if (!/^(data:image\/|#)/.test(attribute.value)) {
          throw new Error(`The slide export contains an external resource in its ${element.localName} element. Reinsert the resource as an embedded image in Google Slides and retry.`);
        }
      }
    }
    return { svg: new XMLSerializer().serializeToString(xml), viewBox: xml.documentElement.getAttribute('viewBox') };
  }

  globalThis.PresenterPreviewSvg = { prepare };
})();

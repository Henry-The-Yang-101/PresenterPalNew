// Loaded as a content script, and imported by tests. Use async encoding so the
// editor can keep rendering while an unusually complex image tries lower quality.
(() => {
  const MAX_IMAGE_BYTES = 524_288 - 1024;
  async function encode(canvas, makeCanvas = () => document.createElement('canvas')) {
    let current = canvas;
    for (;;) {
      for (let quality = 100; quality >= 0; quality -= 5) {
        const blob = await new Promise(resolve => current.toBlob(resolve, 'image/webp', quality / 100));
        if (!blob || blob.type !== 'image/webp') throw new Error('WebP encoding unavailable');
        if (blob.size <= MAX_IMAGE_BYTES) {
          const bytes = new Uint8Array(await blob.arrayBuffer());
          let binary = ''; for (const byte of bytes) binary += String.fromCharCode(byte);
          return { dataUrl: `data:image/webp;base64,${btoa(binary)}`, width: current.width, height: current.height, quality };
        }
      }
      if (current.width === 1 && current.height === 1) throw new Error('Preview exceeds size limit');
      const smaller = makeCanvas();
      smaller.width = Math.max(1, Math.floor(current.width / 2));
      smaller.height = Math.max(1, Math.floor(current.height / 2));
      smaller.getContext('2d').drawImage(canvas, 0, 0, smaller.width, smaller.height);
      current = smaller;
    }
  }
  globalThis.PresenterPreviewCodec = { encode, MAX_IMAGE_BYTES };
})();

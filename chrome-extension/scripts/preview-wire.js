export const MAX_MESSAGE_BYTES = 524_288;
export const MAX_IMAGE_BYTES = MAX_MESSAGE_BYTES - 1024;
export const MAX_DECK_BYTES = 32 * 1024 * 1024;
export const MAX_SLIDES = 500;
export const hash = async bytes => [...new Uint8Array(await crypto.subtle.digest('SHA-256', bytes))].map(b => b.toString(16).padStart(2, '0')).join('');
export function canonicalManifest(deckId, slides) {
  // Omitted/false preserves the original contract. A true flag participates
  // in the manifest hash so stale skip metadata cannot acknowledge readiness.
  return `presenter-previews-v1\n${deckId}\n` + slides.map(s => `${s.slideId}\t${s.contentHash ?? '-'}\t${s.width ?? 0}\t${s.height ?? 0}\t${s.byteLength ?? 0}${s.isSkipped === true ? '\tskipped' : ''}\n`).join('');
}
export async function makeManifest(deckId, slides) {
  return { deckId, syncId: crypto.randomUUID(), manifestHash: await hash(new TextEncoder().encode(canonicalManifest(deckId, slides))), slides };
}
export function imageBytes(dataUrl) {
  if (typeof dataUrl !== 'string' || dataUrl.length > 700_000 || !/^data:image\/webp;base64,[A-Za-z0-9+/]+={0,2}$/.test(dataUrl)) throw new Error('Invalid WebP data');
  const bytes = Uint8Array.from(atob(dataUrl.split(',')[1]), c => c.charCodeAt(0));
  if (bytes.length > MAX_IMAGE_BYTES) throw new Error('Image exceeds budget');
  return bytes;
}
export function previewPacket(manifest, contentHash, bytes) {
  const header = new TextEncoder().encode(JSON.stringify({ deckId: manifest.deckId, syncId: manifest.syncId, contentHash }));
  if (header.length > 1016 || bytes.length > MAX_IMAGE_BYTES) throw new Error('Preview exceeds message limit');
  const wire = new Uint8Array(8 + header.length + bytes.length);
  wire.set([80,80,87,49]); new DataView(wire.buffer).setUint32(4, header.length);
  wire.set(header, 8); wire.set(bytes, 8 + header.length); return wire;
}

// Used by protocol verification clients; the shipping mobile decoder must also
// decode WebP and compare its dimensions before acknowledging it.
export async function readPreviewPacket(data, manifest) {
  const bytes = new Uint8Array(data);
  if (bytes.length < 9 || bytes.length > MAX_MESSAGE_BYTES || new TextDecoder().decode(bytes.slice(0,4)) !== 'PPW1') throw new Error('Invalid preview frame');
  const size = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength).getUint32(4);
  if (size < 1 || size > 1016 || 8 + size >= bytes.length) throw new Error('Invalid header');
  const header = JSON.parse(new TextDecoder().decode(bytes.slice(8,8+size)));
  if (header.syncId !== manifest?.syncId || header.deckId !== manifest.deckId) return null;
  const image = bytes.slice(8+size), entry = manifest.slides.find(s => s.contentHash === header.contentHash);
  if (!entry || entry.byteLength !== image.length || await hash(image) !== header.contentHash) throw new Error('Image hash/length mismatch');
  const view = new DataView(image.buffer, image.byteOffset, image.byteLength);
  const ascii = offset => new TextDecoder().decode(image.slice(offset,offset+4));
  if (image.length < 26 || ascii(0) !== 'RIFF' || ascii(8) !== 'WEBP' || view.getUint32(4,true)+8 !== image.length) throw new Error('Invalid WebP');
  let dimensions;
  for(let offset=12;offset+8<=image.length;) {
    const type=ascii(offset), length=view.getUint32(offset+4,true), start=offset+8;
    if(start+length>image.length) throw new Error('Truncated WebP');
    if(type==='VP8 ' && length>=10) dimensions=[view.getUint16(start+6,true)&0x3fff,view.getUint16(start+8,true)&0x3fff];
    if(type==='VP8L' && length>=5) {const bits=view.getUint32(start+1,true);dimensions=[(bits&0x3fff)+1,((bits>>>14)&0x3fff)+1];}
    if(type==='ANIM'||type==='ANMF') throw new Error('Animated preview');
    offset=start+length+(length&1);
  }
  if (!dimensions || dimensions[0] !== entry.width || dimensions[1] !== entry.height) throw new Error('Image dimensions mismatch');
  return {header,bytes:image};
}

export const MAX_NOTES_CHARACTERS = 5_000;
// Leaves room for the envelope under the backend's 512 KiB WebSocket frame limit.
export const MAX_NOTES_MESSAGE_BYTES = 480 * 1024;

const clip = (text, limit) => {
  if (text.length <= limit) return text;
  let end = Math.max(0, limit - 1);
  if (end > 0 && /[\ud800-\udbff]/.test(text[end - 1])) end--;
  return text.slice(0, end) + '…';
};

// Speaker notes travel as one replaceable snapshot per deck, in saved slide order.
// Oversized decks shrink every slide's limit until the message fits, never dropping slides.
export function notesPayload(deckId, slideIds, notes) {
  for (let limit = MAX_NOTES_CHARACTERS; ; limit = Math.floor(limit * 0.8)) {
    const payload = { deckId, notes: slideIds.map((slideId, i) => ({ slideId, text: clip(notes[i] ?? '', limit) })) };
    if (limit === 0 || new TextEncoder().encode(JSON.stringify({ v: 1, type: 'notes.update', payload })).length <= MAX_NOTES_MESSAGE_BYTES) return payload;
  }
}

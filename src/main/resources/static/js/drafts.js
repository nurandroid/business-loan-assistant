// Drafts are convenience only. A command's durable immutable snapshot lives elsewhere.
const storage = key => key.startsWith('manager.') ? sessionStorage : localStorage;
const draftKey = key => (key.startsWith('manager.')?'bla.draft.':'bla.draft.v2.')+key;
export function readDraft(key) { try { return JSON.parse(storage(key).getItem(draftKey(key)) || 'null'); } catch { return null; } }
export function writeDraft(key, data) {
  try { storage(key).setItem(draftKey(key),JSON.stringify(data)); return true; }
  catch { return false; } // Never claim persistence; the visible form retains input.
}
export function clearDraft(key, snapshot) {
  try { if(snapshot === undefined || JSON.stringify(readDraft(key)) === snapshot){storage(key).removeItem(draftKey(key));return true;} } catch { /* Keep input on storage failure. */ }
  return false;
}
export function readSelection(id) { return readDraft('selection.'+id); }
export function saveSelection(id, selection) { writeDraft('selection.'+id,selection); }
export function remember(id) {
  const ids=knownIds();
  localStorage.setItem('bla.history.v1',JSON.stringify([id,...ids.filter(v=>v!==id)].slice(0,50)));
}
export function knownIds() {
  try { return JSON.parse(localStorage.getItem('bla.history.v1') || '[]').filter(v=>typeof v==='string' && /^[\da-f-]{36}$/i.test(v)); } catch { return []; }
}
export const values = form => Object.fromEntries(new FormData(form));

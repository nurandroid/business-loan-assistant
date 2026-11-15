// Drafts are convenience only. A command's durable immutable snapshot lives elsewhere.
export function readDraft(key) { try { return JSON.parse(sessionStorage.getItem('bla.draft.'+key) || 'null'); } catch { return null; } }
export function writeDraft(key, data) { try { sessionStorage.setItem('bla.draft.'+key,JSON.stringify(data)); } catch { /* Existing DOM still preserves input after validation/network errors. */ } }
export function clearDraft(key) { try { sessionStorage.removeItem('bla.draft.'+key); } catch { /* optional convenience */ } }
export function remember(id) {
  const ids=knownIds();
  localStorage.setItem('bla.history.v1',JSON.stringify([id,...ids.filter(v=>v!==id)].slice(0,50)));
}
export function knownIds() {
  try { return JSON.parse(localStorage.getItem('bla.history.v1') || '[]').filter(v=>typeof v==='string' && /^[\da-f-]{36}$/i.test(v)); } catch { return []; }
}
export const values = form => Object.fromEntries(new FormData(form));

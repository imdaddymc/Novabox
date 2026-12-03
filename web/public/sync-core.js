// Merging sync documents. Shared by the server (lib/sync.js) and the browser (restoring a backup file).
(function (root) {
'use strict';
const ALPHABET = 'ABCDEFGHJKMNPQRSTUVWXYZ23456789';
const MAX_PROGRESS = 400;
const MAX_LIST = 2000;


/** "k7qm 2xra" -> "K7QM2XRA", or null if it isn't a code. */
function normalizeCode(s) {
  const c = String(s || '').toUpperCase().replace(/[^A-Z0-9]/g, '');
  return c.length === 8 && [...c].every((ch) => ALPHABET.includes(ch)) ? c : null;
}

const obj = (x) => (x && typeof x === 'object' && !Array.isArray(x) ? x : {});
const num = (x) => (Number.isFinite(Number(x)) ? Number(x) : 0);
const itemId = (it) => `${it && it.kind ? String(it.kind).toLowerCase() : ''}:${it && it.id}`;

/** Merges [incoming] into [stored]. With [join] (a device's first sync), its lists are added to the stored ones instead of replacing them. */
function merge(stored, incoming, { join = false } = {}) {
  const a = obj(stored), b = obj(incoming);
  const out = { v: 1, profiles: {}, lists: {}, progress: {}, settings: {} };

  const newest = (x, y) => (!x ? y : !y ? x : num(y.at) > num(x.at) ? y : x);

  for (const k of new Set([...Object.keys(obj(a.profiles)), ...Object.keys(obj(b.profiles))])) {
    const w = newest(obj(a.profiles)[k], obj(b.profiles)[k]);
    if (w) out.profiles[k] = w;
  }

  for (const pk of new Set([...Object.keys(obj(a.lists)), ...Object.keys(obj(b.lists))])) {
    const la = obj(obj(a.lists)[pk]), lb = obj(obj(b.lists)[pk]);
    const m = {};
    for (const name of new Set([...Object.keys(la), ...Object.keys(lb)])) {
      const x = la[name], y = lb[name];
      if ((join || (y && y.join)) && x && y && Array.isArray(x.items) && Array.isArray(y.items)) {
        const seen = new Set();
        const items = [...y.items, ...x.items].filter((it) => it && !seen.has(itemId(it)) && seen.add(itemId(it)));
        m[name] = { at: Math.max(num(x.at), num(y.at)), items: items.slice(0, MAX_LIST) };
      } else {
        const w = newest(x, y);
        if (w) m[name] = { at: num(w.at), items: Array.isArray(w.items) ? w.items.slice(0, MAX_LIST) : [] };
      }
    }
    out.lists[pk] = m;
  }

  for (const pk of new Set([...Object.keys(obj(a.progress)), ...Object.keys(obj(b.progress))])) {
    const pa = obj(obj(a.progress)[pk]), pb = obj(obj(b.progress)[pk]);
    const m = {};
    for (const k of new Set([...Object.keys(pa), ...Object.keys(pb)])) {
      const x = pa[k], y = pb[k];
      const w = newest(x, y);
      if (!w) continue;
      // Keep what only the older copy knows (the TV saves the play command, the web its season name).
      m[k] = { ...(w === x ? y : x), ...w };
    }
    const keys = Object.keys(m);
    if (keys.length > MAX_PROGRESS) keys.sort((p, q) => num(m[q].at) - num(m[p].at)).slice(MAX_PROGRESS).forEach((k) => delete m[k]);
    out.progress[pk] = m;
  }

  for (const k of new Set([...Object.keys(obj(a.settings)), ...Object.keys(obj(b.settings))])) {
    const w = newest(obj(a.settings)[k], obj(b.settings)[k]);
    if (w) out.settings[k] = w;
  }
  return out;
}

function formatCode(c) { return c ? `${c.slice(0, 4)}-${c.slice(4)}` : ''; }
function newCode() {
  const r = new Uint32Array(8);
  (root.crypto || require('crypto').webcrypto).getRandomValues(r);
  return Array.from(r, (n) => ALPHABET[n % ALPHABET.length]).join('');
}
const api = { ALPHABET, normalizeCode, merge, formatCode, newCode };
if (typeof module === 'object' && module.exports) module.exports = api; else root.LodestarSync = api;
})(typeof window !== 'undefined' ? window : globalThis);

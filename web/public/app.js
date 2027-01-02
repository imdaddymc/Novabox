/* Lodestar Web: the browser side. Plain JavaScript, no build step. */
(() => {
'use strict';

// ================================================================ small helpers
const $ = (s, r = document) => r.querySelector(s);
const $$ = (s, r = document) => [...r.querySelectorAll(s)];
const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const uid = () => Array.from(crypto.getRandomValues(new Uint8Array(12)), (b) => b.toString(16).padStart(2, '0')).join('');
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const fmtTime = (ms) => new Date(ms).toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' });
const fmtDur = (s) => {
  s = Math.max(0, Math.floor(s || 0));
  const h = Math.floor(s / 3600), m = Math.floor((s % 3600) / 60), x = s % 60;
  return h ? `${h}:${String(m).padStart(2, '0')}:${String(x).padStart(2, '0')}` : `${m}:${String(x).padStart(2, '0')}`;
};
const initials = (name) => (String(name || '?').replace(/[^\p{L}\p{N} ]/gu, '').trim().slice(0, 2) || '?').toUpperCase();
const b64url = (s) => btoa(unescape(encodeURIComponent(s))).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');

const P = {
  live: 'M21 6h-7.59l3.29-3.29L16 2l-4 4-4-4-.71.71L10.59 6H3c-1.1 0-2 .89-2 2v12c0 1.1.9 2 2 2h18c1.1 0 2-.9 2-2V8c0-1.11-.9-2-2-2zm0 14H3V8h18v12zM9 10v8l7-4z',
  movie: 'M18 4l2 4h-3l-2-4h-2l2 4h-3l-2-4H8l2 4H7L5 4H4c-1.1 0-1.99.9-1.99 2L2 18c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V4h-4z',
  series: 'M4 6H2v14c0 1.1.9 2 2 2h14v-2H4V6zm16-4H8c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V4c0-1.1-.9-2-2-2zm-8 12.5v-9l6 4.5-6 4.5z',
  heart: 'M12 21.35l-1.45-1.32C5.4 15.36 2 12.28 2 8.5 2 5.42 4.42 3 7.5 3c1.74 0 3.41.81 4.5 2.09C13.09 3.81 14.76 3 16.5 3 19.58 3 22 5.42 22 8.5c0 3.78-3.4 6.86-8.55 11.54L12 21.35z',
  heartOutline: 'M16.5 3c-1.74 0-3.41.81-4.5 2.09C10.91 3.81 9.24 3 7.5 3 4.42 3 2 5.42 2 8.5c0 3.78 3.4 6.86 8.55 11.54L12 21.35l1.45-1.32C18.6 15.36 22 12.28 22 8.5 22 5.42 19.58 3 16.5 3zm-4.4 15.55l-.1.1-.1-.1C7.14 14.24 4 11.39 4 8.5 4 6.5 5.5 5 7.5 5c1.54 0 3.04.99 3.57 2.36h1.87C13.46 5.99 14.96 5 16.5 5c2 0 3.5 1.5 3.5 3.5 0 2.89-3.14 5.74-7.9 10.05z',
  search: 'M15.5 14h-.79l-.28-.27C15.41 12.59 16 11.11 16 9.5 16 5.91 13.09 3 9.5 3S3 5.91 3 9.5 5.91 16 9.5 16c1.61 0 3.09-.59 4.23-1.57l.27.28v.79l5 4.99L20.49 19l-4.99-5zm-6 0C7.01 14 5 11.99 5 9.5S7.01 5 9.5 5 14 7.01 14 9.5 11.99 14 9.5 14z',
  settings: 'M19.14 12.94c.04-.3.06-.61.06-.94 0-.32-.02-.64-.07-.94l2.03-1.58a.49.49 0 0 0 .12-.61l-1.92-3.32a.488.488 0 0 0-.59-.22l-2.39.96c-.5-.38-1.03-.7-1.62-.94l-.36-2.54a.484.484 0 0 0-.48-.41h-3.84c-.24 0-.43.17-.47.41l-.36 2.54c-.59.24-1.13.57-1.62.94l-2.39-.96c-.22-.08-.47 0-.59.22L2.74 8.87c-.12.21-.08.47.12.61l2.03 1.58c-.05.3-.09.63-.09.94s.02.64.07.94l-2.03 1.58a.49.49 0 0 0-.12.61l1.92 3.32c.12.22.37.29.59.22l2.39-.96c.5.38 1.03.7 1.62.94l.36 2.54c.05.24.24.41.48.41h3.84c.24 0 .44-.17.47-.41l.36-2.54c.59-.24 1.13-.56 1.62-.94l2.39.96c.22.08.47 0 .59-.22l1.92-3.32c.12-.22.07-.47-.12-.61l-2.01-1.58zM12 15.6c-1.98 0-3.6-1.62-3.6-3.6s1.62-3.6 3.6-3.6 3.6 1.62 3.6 3.6-1.62 3.6-3.6 3.6z',
  play: 'M8 5v14l11-7z',
  pause: 'M6 19h4V5H6v14zm8-14v14h4V5h-4z',
  close: 'M19 6.41L17.59 5 12 10.59 6.41 5 5 6.41 10.59 12 5 17.59 6.41 19 12 13.41 17.59 19 19 17.59 13.41 12z',
  back10: 'M12 5V1L7 6l5 5V7c3.31 0 6 2.69 6 6s-2.69 6-6 6-6-2.69-6-6H4c0 4.42 3.58 8 8 8s8-3.58 8-8-3.58-8-8-8z',
  fwd30: 'M12 5V1l5 5-5 5V7c-3.31 0-6 2.69-6 6s2.69 6 6 6 6-2.69 6-6h2c0 4.42-3.58 8-8 8s-8-3.58-8-8 3.58-8 8-8z',
  restart: 'M6 6h2v12H6zm3.5 6l8.5 6V6z',
  audio: 'M12 3v9.28c-.47-.17-.97-.28-1.5-.28C8.01 12 6 14.01 6 16.5S8.01 21 10.5 21c2.31 0 4.2-1.75 4.45-4H15V6h4V3h-7z',
  subs: 'M20 4H4c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V6c0-1.1-.9-2-2-2zM4 12h4v2H4v-2zm10 6H4v-2h10v2zm6 0h-4v-2h4v2zm0-4H10v-2h10v2z',
  fullscreen: 'M7 14H5v5h5v-2H7v-3zm-2-4h2V7h3V5H5v5zm12 7h-3v2h5v-5h-2v3zM14 5v2h3v3h2V5h-5z',
  list: 'M3 13h2v-2H3v2zm0 4h2v-2H3v2zm0-8h2V7H3v2zm4 4h14v-2H7v2zm0 4h14v-2H7v2zM7 7v2h14V7H7z',
  guide: 'M4 11h5V5H4v6zm0 7h5v-6H4v6zm6 0h5v-6h-5v6zm6 0h5v-6h-5v6zm-6-7h5V5h-5v6zm6-6v6h5V5h-5z',
  up: 'M7.41 15.41L12 10.83l4.59 4.58L18 14l-6-6-6 6z',
  down: 'M7.41 8.59L12 13.17l4.59-4.58L18 10l-6 6-6-6z',
  check: 'M9 16.17L4.83 12l-1.42 1.41L9 19 21 7l-1.41-1.41z',
  add: 'M19 13h-6v6h-2v-6H5v-2h6V5h2v6h6v2z',
  edit: 'M3 17.25V21h3.75L17.81 9.94l-3.75-3.75L3 17.25zM20.71 7.04a1 1 0 0 0 0-1.41l-2.34-2.34a1 1 0 0 0-1.41 0l-1.83 1.83 3.75 3.75 1.83-1.83z',
  trash: 'M6 19c0 1.1.9 2 2 2h8c1.1 0 2-.9 2-2V7H6v12zM19 4h-3.5l-1-1h-5l-1 1H5v2h14V4z',
  cast: 'M21 3H3c-1.1 0-2 .9-2 2v3h2V5h18v14h-7v2h7c1.1 0 2-.9 2-2V5c0-1.1-.9-2-2-2zM1 18v3h3c0-1.66-1.34-3-3-3zm0-4v2c2.76 0 5 2.24 5 5h2c0-3.87-3.13-7-7-7zm0-4v2c4.97 0 9 4.03 9 9h2c0-6.08-4.93-11-11-11z',
  arrowBack: 'M20 11H7.83l5.59-5.59L12 4l-8 8 8 8 1.41-1.41L7.83 13H20v-2z',
  refresh: 'M17.65 6.35A7.958 7.958 0 0 0 12 4c-4.42 0-7.99 3.58-7.99 8s3.57 8 7.99 8c3.73 0 6.84-2.55 7.73-6h-2.08A5.99 5.99 0 0 1 12 18c-3.31 0-6-2.69-6-6s2.69-6 6-6c1.66 0 3.14.69 4.22 1.78L13 11h7V4l-2.35 2.35z',
  star: 'M12 17.27L18.18 21l-1.64-7.03L22 9.24l-7.19-.61L12 2 9.19 8.63 2 9.24l5.46 4.73L5.82 21z',
};
// The eight-point star in the scheme's colour; the shape is in index.html.
const star = () => '<svg class="mark" viewBox="-50 -50 100 100" aria-hidden="true"><use href="#star"/></svg>';
const icon = (n, cls = 'i') => `<svg class="${cls}" viewBox="0 0 24 24" aria-hidden="true"><path d="${P[n]}"/></svg>`;

function toast(msg, ms = 2600) {
  const t = $('#toast');
  t.textContent = msg;
  t.hidden = false;
  clearTimeout(toast._t);
  toast._t = setTimeout(() => { t.hidden = true; }, ms);
}

// ================================================================ storage
const store = {
  get(k, d) { try { const v = localStorage.getItem('lodestar.' + k); return v == null ? d : JSON.parse(v); } catch { return d; } },
  set(k, v) { try { localStorage.setItem('lodestar.' + k, JSON.stringify(v)); } catch {} if (/^(favs|watchlist|progress|profiles|settings)\b/.test(k)) Sync.soon(); },
};
const settings = Object.assign({ castMode: 'server', castBase: '', livePreview: true }, store.get('settings', {}));
const saveSettings = () => store.set('settings', settings);

// The TV app's colour schemes; the colours are in app.css. The ids are saved and synced: never rename one.
const SCHEMES = [
  ['navy', 'Navy and gold', 'Dark blue with gold'], ['charcoal', 'Charcoal and coral', 'Neutral grey, square corners'],
  ['pine', 'Pine and cream', 'Dark green with cream'], ['daylight', 'Daylight blue', 'Light, for bright rooms'],
];
const schemeId = () => (SCHEMES.some(([id]) => id === settings.scheme) ? settings.scheme : 'navy');
function applyScheme() {
  document.documentElement.dataset.scheme = schemeId();
  $('meta[name=theme-color]').content = getComputedStyle(document.documentElement).getPropertyValue('--bg').trim();
  // The picker in Settings, when it's open.
  $$('[data-set]').forEach((x) => {
    const on = x.dataset.set === schemeId();
    x.classList.toggle('on', on); x.setAttribute('aria-pressed', on);
    $('b', x).innerHTML = SCHEMES.find(([id]) => id === x.dataset.set)[1] + (on ? icon('check') : '');
  });
}
applyScheme();

let profiles = store.get('profiles', []);
let activeId = store.get('active', profiles[0] && profiles[0].id);
const active = () => profiles.find((p) => p.id === activeId) || null;
// Portals and MACs typed before, offered again in the profile form.
let typed = Object.assign({ urls: [], macs: [] }, store.get('history', {}));
function remember(p) {
  const add = (list, v) => [v, ...list.filter((x) => x !== v)].slice(0, 12);
  if (p.portalUrl) typed.urls = add(typed.urls, p.portalUrl);
  if (p.mac) typed.macs = add(typed.macs, p.mac);
  store.set('history', typed);
}
// Profiles live in this browser's storage and, as a backup, in an encrypted cookie the server sets.
const syncCookie = () => fetch('/api/profiles', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ profiles, history: typed, active: activeId }) }).catch(() => {});
const saveProfiles = () => { store.set('profiles', profiles); store.set('active', activeId); syncCookie(); };
async function restoreProfiles() {
  try {
    const d = await (await fetch('/api/profiles')).json();
    if (d.history) {
      typed.urls = [...new Set([...typed.urls, ...(d.history.urls || [])])].slice(0, 12);
      typed.macs = [...new Set([...typed.macs, ...(d.history.macs || [])])].slice(0, 12);
      store.set('history', typed);
    }
    const known = new Set(profiles.map((p) => p.id));
    const extra = (d.profiles || []).filter((p) => p && p.id && !known.has(p.id));
    if (extra.length) {
      profiles = [...profiles, ...extra];
      if (!active()) activeId = d.active && profiles.some((p) => p.id === d.active) ? d.active : profiles[0].id;
      store.set('profiles', profiles); store.set('active', activeId);
    } else if (profiles.length) syncCookie();
  } catch {}
}
const pkey = (k) => `${k}.${activeId}`;

const favs = {
  all() { return store.get(pkey('favs'), { ch: {}, vod: {} }); },
  has(kind, id) { const f = this.all(); return !!(f[kind] && f[kind][id]); },
  toggle(kind, obj) {
    const f = this.all();
    f[kind] = f[kind] || {};
    const on = !f[kind][obj.id];
    if (on) f[kind][obj.id] = { ...obj, favAt: Date.now() }; else delete f[kind][obj.id];
    store.set(pkey('favs'), f);
    toast(on ? `Added ${obj.name} to Favourites` : `Removed ${obj.name} from Favourites`);
    return on;
  },
};
const recent = {
  ids() { return store.get(pkey('recent'), []); },
  add(id) { store.set(pkey('recent'), [id, ...this.ids().filter((x) => x !== id)].slice(0, 30)); },
  remove(id) { store.set(pkey('recent'), this.ids().filter((x) => x !== id)); },
};
// Continue watching: films by "m:<id>", episodes by "e:<show>:<season>:<n>".
const progress = {
  all() { return store.get(pkey('progress'), {}); },
  get(key) { return this.all()[key]; },
  set(key, entry) {
    const all = this.all();
    all[key] = { ...(all[key] || {}), ...entry, at: Date.now() };
    const keys = Object.keys(all);
    if (keys.length > 400) keys.sort((a, b) => all[a].at - all[b].at).slice(0, keys.length - 400).forEach((k) => delete all[k]);
    store.set(pkey('progress'), all);
  },
  remove(key) { const all = this.all(); delete all[key]; store.set(pkey('progress'), all); },
  // Taken out of Continue watching, keeping whether it was watched (a delete would come back with the next sync).
  dismiss(key) {
    const all = this.all(), e = all[key];
    if (!e) return;
    // A show leaves the list with all its part-watched episodes, as on the TV.
    for (const [k, x] of Object.entries(all)) if (k === key || (key.startsWith('e:') && x.item && e.item && x.item.id === e.item.id && x.pos >= 30)) all[k] = { ...x, pos: 0, at: Date.now() };
    store.set(pkey('progress'), all);
  },
  watched(e) { return !!e && !!(e.watched || (e.dur > 0 && e.pos / e.dur > 0.92)); },
  /** Worth offering in Continue watching: started, not finished. */
  started(e) { return !!e && !this.watched(e) && (e.pos || 0) >= 30; },
};

// Continue watching, with a finished show kept in it on a card for its next episode (the TV app's NextUp.kt).
// What follows a finished episode is remembered under that episode's key: { at, next }, next null after the last one.
/** The episode after seasons[si].episodes[ei], on into the next season; null after the last. */
function episodeAfter(seasons, si, ei) {
  if (ei + 1 < seasons[si].episodes.length) return { si, ei: ei + 1 };
  return seasons[si + 1] && seasons[si + 1].episodes.length ? { si: si + 1, ei: 0 } : null;
}
/** "Season 2", 4 -> "S2 · E4". */
const shortEp = (season, n) => { const m = /^Season (\d+)$/.exec(season); return m ? `S${m[1]} · E${n}` : `${season} · Episode ${n}`; };
const NextUp = {
  MAX_ASKS: 15, // shows asked about per visit: the provider turns requests away after too many
  asks: 0, tries: {}, busy: false, again: false, onChange: null,
  known() { return store.get(pkey('nextup'), {}); },
  /** Each show's latest episode when that one is finished, newest first. */
  finished(all = progress.all()) {
    const latest = new Map();
    for (const [key, e] of Object.entries(all)) {
      // Opened for a few seconds only: says nothing about where the show is at. Position 0: taken off the list.
      if (!key.startsWith('e:') || !e.item || !e.ep || !(progress.watched(e) || progress.started(e) || !e.pos)) continue;
      const had = latest.get(e.item.id);
      if (!had || e.at > had.e.at) latest.set(e.item.id, { key, e });
    }
    return [...latest.values()].filter(({ e }) => progress.watched(e) && e.pos > 0).sort((a, b) => b.e.at - a.e.at);
  },
  /** What the list holds, newest first and once per film or show. dismiss: the key that takes the card off. */
  cards(kind) {
    const all = progress.all(), known = this.known(), out = [], doneShows = new Set();
    if (kind === 'series') for (const { key, e } of this.finished(all)) {
      if (!(key in known)) continue;
      doneShows.add(e.item.id);
      const n = known[key].next;
      if (!n) continue;
      const k = `e:${e.item.id}:${n.season.id}:${n.ep.n}`, was = all[k];
      // Started before: goes on from there.
      out.push({ key: k, dismiss: key, at: e.at, ...(progress.started(was) ? { e: was } : { e: { item: e.item, season: n.season, ep: n.ep, pos: 0, dur: 0 }, next: true }) });
    }
    for (const [key, e] of Object.entries(all)) {
      if (!e.item || !progress.started(e) || !key.startsWith(kind === 'movie' ? 'm:' : 'e:') || doneShows.has(e.item.id)) continue;
      out.push({ key, dismiss: key, at: e.at, e });
    }
    const seen = new Set();
    return out.sort((a, b) => b.at - a.at).filter(({ e }) => !seen.has(e.item.id) && seen.add(e.item.id)).slice(0, 40);
  },
  /** Works out what follows a show's finished episode. [whole]: no season or episode is missing from the list. */
  learn(item, seasons, whole) {
    const fin = this.finished(), f = fin.find((x) => x.e.item.id === item.id);
    if (!f || !seasons) return false;
    const si = seasons.findIndex((s) => f.key === `e:${item.id}:${s.id}:${f.e.ep.n}`);
    const ei = si < 0 ? -1 : seasons[si].episodes.findIndex((ep) => ep.n === f.e.ep.n);
    if (ei < 0) return false;
    const n = episodeAfter(seasons, si, ei);
    // With parts missing, only the next episode of the same season is sure.
    if (!whole && !(n && n.si === si)) return false;
    const next = n && { season: { id: seasons[n.si].id, name: seasons[n.si].name }, ep: { n: seasons[n.si].episodes[n.ei].n } };
    const known = this.known(), keep = new Set(fin.map((x) => x.key));
    const same = f.key in known && JSON.stringify(known[f.key].next) === JSON.stringify(next);
    known[f.key] = { at: Date.now(), next };
    for (const k of Object.keys(known)) if (!keep.has(k)) delete known[k];
    store.set(pkey('nextup'), known);
    if (!same && this.onChange) this.onChange();
    return true;
  },
  /** Asks the portal about finished shows not known yet, one at a time. A show that was over is asked about again after half a day. */
  async follow() {
    if (this.busy) { this.again = true; return; }
    this.busy = true;
    let failed = false;
    try {
      do {
        this.again = false;
        const pid = activeId;
        for (const { key, e } of this.finished()) {
          const had = this.known()[key], t = `${pid} ${key}`;
          if (had && (had.next || Date.now() - had.at < 12 * 3600e3)) continue;
          if (this.asks >= this.MAX_ASKS || (this.tries[t] || 0) >= 3) continue;
          this.asks++;
          this.tries[t] = (this.tries[t] || 0) + 1;
          const r = await api('vod/seasons', { method: 'POST', body: e.item }).catch(() => null);
          if (pid !== activeId) { this.again = true; break; }
          if (!r || !this.learn(e.item, r.seasons, r.whole)) failed = true;
          await sleep(300);
        }
      } while (this.again);
    } finally { this.busy = false; }
    if (failed) { clearTimeout(this.timer); this.timer = setTimeout(() => this.follow(), 20e3); }
  },
};
// Films and series to watch later, newest first. Separate from favourites, like on the TV.
const watchlist = {
  all() { return store.get(pkey('watchlist'), []); },
  has(it) { return this.all().some((x) => x.id === it.id && x.kind === it.kind); },
  toggle(it) {
    const on = !this.has(it);
    store.set(pkey('watchlist'), on ? [it, ...this.all()] : this.all().filter((x) => !(x.id === it.id && x.kind === it.kind)));
    toast(on ? `Added ${it.name} to your watchlist` : `Took ${it.name} off your watchlist`);
    return on;
  },
};

// ================================================================ sync and backup
// The same favourites, watchlist, Continue watching, profiles and settings as Lodestar on the TV,
// kept under a short code on this server (see lib/sync.js). Each device sends what it has and gets
// back the merged copy; what changed since the last sync is spotted by comparing with a snapshot.
const PROFILE_FIELDS = ['name', 'portalUrl', 'mac', 'stbModel', 'serial', 'deviceId', 'deviceId2', 'signature', 'login', 'password', 'timezone', 'language', 'userAgent', 'firmware', 'imageVersion', 'hwVersion', 'resolution'];
const WEB_SETTINGS = ['castMode', 'castBase', 'livePreview', 'scheme'];
function profileKey(p) {
  let host;
  try { host = new URL(/^https?:\/\//i.test(p.portalUrl) ? p.portalUrl.trim() : 'http://' + String(p.portalUrl).trim()).host.toLowerCase(); }
  catch { host = String(p.portalUrl || '').trim().toLowerCase(); }
  return `${host}|${normalizeMac(p.mac || '')}`;
}
const hashOf = (s) => { let h = 5381; for (let i = 0; i < s.length; i++) h = (h * 33 + s.charCodeAt(i)) | 0; return (h >>> 0).toString(36); };
const profileData = (p) => Object.fromEntries(PROFILE_FIELDS.map((f) => [f, String(p[f] ?? '')]));
const idsHash = (items) => hashOf(items.map((x) => `${String(x.kind || '').toLowerCase()}:${x.id}`).join(','));
const kindLower = (it) => it && ({ ...it, kind: String(it.kind || 'movie').toLowerCase(), ...(it.source ? { source: String(it.source).toLowerCase() } : {}) });

const Sync = {
  state: Object.assign({ code: '', last: 0, error: '', storage: '', snap: { profiles: {}, lists: {}, settings: null } }, store.get('sync', {})),
  timer: null, running: null, applying: false, lastRun: 0,
  save() { try { localStorage.setItem('lodestar.sync', JSON.stringify(this.state)); } catch {} },
  get on() { return !!this.state.code; },

  /** Everything this browser has, in the shared format. */
  buildDoc() {
    const snap = this.state.snap, now = Date.now();
    const doc = { v: 1, profiles: {}, lists: {}, progress: {}, settings: {} };
    const seen = new Set();
    for (const p of profiles) {
      const k = profileKey(p);
      if (seen.has(k)) continue;
      seen.add(k);
      const data = profileData(p), h = hashOf(JSON.stringify(data)), was = snap.profiles[k];
      doc.profiles[k] = { at: was && was.h === h ? was.at : now, data };
      const get = (name) => store.get(`${name}.${p.id}`, null);
      const f = get('favs') || { ch: {}, vod: {} };
      const lists = {
        favCh: Object.values(f.ch || {}).sort((a, b) => (a.favAt || 0) - (b.favAt || 0)),
        favVod: Object.values(f.vod || {}).sort((a, b) => (a.favAt || 0) - (b.favAt || 0)).map(kindLower),
        watchlist: (get('watchlist') || []).map(kindLower),
      };
      doc.lists[k] = {};
      for (const [name, items] of Object.entries(lists)) {
        const s = (snap.lists[k] || {})[name], h2 = idsHash(items);
        // Never synced: add to what the code has rather than replace it.
        doc.lists[k][name] = s ? { at: s.h === h2 ? s.at : now, items } : { at: items.length ? now : 0, items, join: true };
      }
      const prog = get('progress') || {};
      doc.progress[k] = {};
      for (const [key, e] of Object.entries(prog)) {
        if (!e || !e.item) continue;
        doc.progress[k][key] = {
          at: e.at || 0, pos: e.pos || 0, dur: e.dur || 0, watched: progress.watched(e),
          title: e.item.name, poster: e.item.poster || '', item: kindLower(e.item),
          subtitle: e.season ? `${e.season.name} · Episode ${e.ep.n}` : '',
          ...(e.cmd ? { cmd: e.cmd } : {}), ...(e.episode != null ? { episode: e.episode } : {}),
          ...(e.season ? { season: e.season, ep: e.ep } : {}),
        };
      }
    }
    for (const [k, was] of Object.entries(snap.profiles)) if (!seen.has(k) && !was.del) doc.profiles[k] = { at: now, del: true };
    const values = Object.fromEntries(WEB_SETTINGS.map((x) => [x, settings[x]]));
    const sh = hashOf(JSON.stringify(values));
    // First sync: what the code has wins over this browser's defaults, but colours picked here are passed on if it has nothing.
    doc.settings.web = { at: snap.settings ? (snap.settings.h === sh ? snap.settings.at : now) : settings.scheme ? 1 : 0, values };
    return doc;
  },

  /** Makes this browser match the merged copy, then remembers it as the snapshot. */
  applyDoc(doc) {
    this.applying = true;
    try {
      const snap = { profiles: {}, lists: {}, settings: null };
      let changedProfiles = false;
      for (const [k, e] of Object.entries(doc.profiles || {})) {
        const local = profiles.find((p) => profileKey(p) === k);
        if (e.del) {
          if (local && local.id !== activeId) { profiles = profiles.filter((p) => p !== local); changedProfiles = true; }
          if (!local || local.id !== activeId) { snap.profiles[k] = { at: e.at, del: true }; continue; }
          snap.profiles[k] = { at: 0, h: '' };
          continue;
        }
        const data = profileData(e.data || {});
        if (!local) { profiles.push({ ...data, id: uid() }); changedProfiles = true; }
        else if (JSON.stringify(profileData(local)) !== JSON.stringify(data)) { Object.assign(local, data); changedProfiles = true; }
        snap.profiles[k] = { at: e.at, h: hashOf(JSON.stringify(data)) };
      }
      if (changedProfiles) {
        if (!active() && profiles.length) activeId = profiles[0].id;
        store.set('profiles', profiles); store.set('active', activeId); syncCookie();
      }
      for (const p of profiles) {
        const k = profileKey(p), L = (doc.lists || {})[k] || {};
        snap.lists[k] = {};
        const f = store.get(`favs.${p.id}`, { ch: {}, vod: {} });
        if (L.favCh) f.ch = Object.fromEntries(L.favCh.items.map((c, i) => [c.id, { ...c, favAt: c.favAt || i + 1 }]));
        if (L.favVod) f.vod = Object.fromEntries(L.favVod.items.map((v, i) => [v.id, { ...kindLower(v), favAt: v.favAt || i + 1 }]));
        if (L.favCh || L.favVod) store.set(`favs.${p.id}`, f);
        if (L.watchlist) store.set(`watchlist.${p.id}`, L.watchlist.items.map(kindLower));
        for (const name of ['favCh', 'favVod', 'watchlist']) if (L[name]) snap.lists[k][name] = { at: L[name].at, h: idsHash(L[name].items) };
        const remote = (doc.progress || {})[k];
        if (remote) {
          const mine = store.get(`progress.${p.id}`, {});
          for (const [key, e] of Object.entries(remote)) {
            if (mine[key] && (mine[key].at || 0) > (e.at || 0)) continue;
            if (!e.item) continue;
            // "e:<show>:<season>:<episode>", where the ids may hold a ':' themselves.
            const rest = key.slice(`e:${e.item.id}:`.length), cut = rest.lastIndexOf(':'), sid = rest.slice(0, cut), n = rest.slice(cut + 1);
            mine[key] = {
              item: kindLower(e.item), pos: e.pos || 0, dur: e.dur || 0, at: e.at || 0, watched: !!e.watched,
              ...(e.cmd ? { cmd: e.cmd } : {}), ...(e.episode != null ? { episode: e.episode } : {}),
              ...(key.startsWith('e:') ? { season: e.season || { id: sid, name: (e.subtitle || '').split(' · ')[0] || 'Season' }, ep: e.ep || { n: Number(n) } } : {}),
            };
          }
          store.set(`progress.${p.id}`, mine);
        }
      }
      const ws = (doc.settings || {}).web;
      if (ws && ws.values && ws.at) { for (const x of WEB_SETTINGS) if (x in ws.values) settings[x] = ws.values[x]; saveSettings(); applyScheme(); }
      const values = Object.fromEntries(WEB_SETTINGS.map((x) => [x, settings[x]]));
      snap.settings = { at: ws ? ws.at : 0, h: hashOf(JSON.stringify(values)) };
      this.state.snap = snap;
      this.save();
    } finally { this.applying = false; }
  },

  /** Sends this browser's copy and takes the merged one back. */
  async run({ mustExist = false } = {}) {
    if (!this.on) return;
    if (this.running) return this.running;
    clearTimeout(this.timer); this.timer = null;
    this.running = (async () => {
      const code = this.state.code;
      try {
        const r = await fetch(`/api/sync/${code}`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ doc: this.buildDoc(), mustExist }) });
        const d = await r.json().catch(() => ({}));
        if (!r.ok) throw new Error(d.error || `Sync failed (${r.status})`);
        if (this.state.code !== code) return;
        const before = JSON.stringify([profiles.length, activeId]);
        const mineNow = () => ['favs', 'watchlist', 'progress'].map((k) => localStorage.getItem('lodestar.' + pkey(k))).join('|');
        const had = mineNow();
        this.applyDoc(d.doc);
        const changed = had !== mineNow();
        Object.assign(this.state, { last: Date.now(), error: '', storage: d.storage || '' });
        this.save();
        this.lastRun = Date.now();
        if (JSON.stringify([profiles.length, activeId]) !== before) this.onProfiles();
        else if (changed) { this.redraw(); NextUp.follow(); }
        drawSyncBox();
      } catch (e) {
        this.state.error = e.message === 'Failed to fetch' ? 'The server can\'t be reached.' : e.message;
        this.save();
        drawSyncBox();
        throw e;
      } finally { this.running = null; }
    })();
    return this.running;
  },

  /** A change was saved: sync a little later, at most every 30 seconds. */
  soon() {
    if (!this.on || this.applying || this.timer) return;
    const wait = Math.max(4000, this.lastRun + 30e3 - Date.now());
    this.timer = setTimeout(() => { this.timer = null; this.run().catch(() => {}); }, wait);
  },

  /** Starts syncing under [code] (a new one when empty). */
  async start(code, { mustExist = false } = {}) {
    const c = code ? LodestarSync.normalizeCode(code) : LodestarSync.newCode();
    if (!c) throw new Error('A sync code has 8 letters and numbers, like K7QM-2XRA.');
    this.state = { code: c, last: 0, error: '', storage: '', snap: { profiles: {}, lists: {}, settings: null } };
    try { await this.run({ mustExist }); }
    catch (e) { if (mustExist) { this.state.code = ''; this.save(); } throw e; }
  },
  stop() { this.state = { code: '', last: 0, error: '', storage: '', snap: { profiles: {}, lists: {}, settings: null } }; this.save(); },

  // A backup file is the same document, read in as if from another device.
  exportFile() {
    const blob = new Blob([JSON.stringify({ lodestarBackup: 1, at: Date.now(), doc: this.buildDoc() }, null, 1)], { type: 'application/json' });
    const a = document.createElement('a');
    a.href = URL.createObjectURL(blob);
    a.download = `lodestar-backup-${new Date().toISOString().slice(0, 10)}.json`;
    document.body.append(a); a.click(); a.remove();
    setTimeout(() => URL.revokeObjectURL(a.href), 5000);
  },
  importFile(text) {
    const f = JSON.parse(text);
    const incoming = f && f.doc;
    if (!incoming || !incoming.profiles) throw new Error('That isn\'t a Lodestar backup file.');
    for (const L of Object.values(incoming.lists || {})) for (const x of Object.values(L)) x.join = true;
    const mine = this.buildDoc();
    const merged = LodestarSync.merge(mine, incoming);
    const before = profiles.length;
    this.applyDoc(merged);
    // Restored items count as new here, so the next sync passes them on.
    this.state.snap = { profiles: {}, lists: {}, settings: this.state.snap.settings };
    this.save();
    this.run().catch(() => {});
    return profiles.length - before;
  },

  onProfiles() {
    if (!active()) return;
    resetProfileState();
    connect().then((ok) => { if (!ok) return; if (/^#\/(profile|$)/.test(location.hash || '#/')) location.hash = '#/live'; else route(); });
  },
  // Show what came in, unless the user is busy (playing, or typing in Settings).
  redraw() { if (/^#\/(movies|series|favourites|details)/.test(location.hash) && $('#player').hidden) route(); },
};

// ================================================================ server calls
let serverStatus = { needsPassword: false, authed: true, ffmpeg: false, lanUrls: [] };

async function api(path, { method = 'GET', body, profile } = {}) {
  const p = profile || active();
  const headers = {};
  if (p) headers['X-Lodestar-Profile'] = b64url(JSON.stringify(p));
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  let r;
  try { r = await fetch('/api/' + path, { method, headers, body: body !== undefined ? JSON.stringify(body) : undefined }); }
  catch { throw new Error('Lodestar\'s server can\'t be reached. Is it running?'); }
  const data = await r.json().catch(() => ({}));
  if (r.status === 401 && path !== 'auth') { showPassword(); throw new Error('Password needed'); }
  if (!r.ok) throw Object.assign(new Error(data.error || `Error ${r.status}`), { refused: data.refused });
  return data;
}

// ================================================================ app state
const S = {
  live: null,          // { genres, channels }
  liveGroup: 'all',
  liveSel: null,
  liveFilter: '',
  epg: new Map(),      // channel id -> { at, list }
  vod: { movie: { cat: null, cats: null, items: [], total: 0, done: false, page: 0 }, series: { cat: null, cats: null, items: [], total: 0, done: false, page: 0 } },
  details: null,       // { item, seasons, season }
  account: null,
};

function resetProfileState() {
  S.live = null; S.liveSel = null; S.liveGroup = 'all'; S.epg.clear(); S.account = null;
  for (const k of ['movie', 'series']) S.vod[k] = { cat: null, cats: null, items: [], total: 0, done: false, page: 0 };
}

async function loadLive(refresh) {
  if (S.live && !refresh) return S.live;
  S.live = await api('live' + (refresh ? '?refresh=1' : ''));
  return S.live;
}

async function epgFor(ids, size = 4) {
  const now = Date.now();
  const need = ids.filter((id) => { const e = S.epg.get(id); return !e || now - e.at > 10 * 60e3 || (e.size || 0) < size; });
  for (let i = 0; i < need.length; i += 40) {
    const part = need.slice(i, i + 40);
    try {
      const got = await api(`epg?size=${size}&ids=${part.map(encodeURIComponent).join(',')}`);
      for (const id of part) S.epg.set(id, { at: now, size, list: got[id] || [] });
    } catch {}
  }
}
const nowNext = (id) => {
  const e = S.epg.get(id);
  if (!e) return {};
  const t = Date.now();
  const i = e.list.findIndex((x) => x.start <= t && x.end > t);
  return { now: i >= 0 ? e.list[i] : null, next: i >= 0 ? e.list[i + 1] : e.list.find((x) => x.start > t), list: e.list };
};

// ================================================================ phone / tablet detection
// Phones get a compact touch layout: tabs move to a bottom bar, smaller rows and three posters a row.
const Device = {
  detect() {
    const ua = navigator.userAgent || '';
    const uaTablet = /iPad|Android(?!.*Mobile)|Tablet/i.test(ua) || (/Macintosh/.test(ua) && navigator.maxTouchPoints > 1);
    const uaMobile = !uaTablet && (/Mobi|iPhone|iPod|Windows Phone/i.test(ua) || (navigator.userAgentData && navigator.userAgentData.mobile));
    const coarse = matchMedia('(pointer: coarse)').matches;
    const short = Math.min(screen.width, screen.height);
    const phone = !!uaMobile || (coarse && short < 600) || (coarse && window.innerWidth < 600);
    const tablet = !phone && (uaTablet || (coarse && short < 1100));
    const root = document.documentElement;
    root.classList.toggle('mobile', phone);
    root.classList.toggle('tablet', tablet);
    root.classList.toggle('touch', coarse || phone || tablet);
    this.phone = phone; this.tablet = tablet;
  },
};
Device.detect();
window.addEventListener('resize', () => Device.detect());
window.addEventListener('orientationchange', () => setTimeout(() => Device.detect(), 200));

// ================================================================ routing
const TABS = [
  ['live', 'Live TV', 'live'], ['movies', 'Movies', 'movie'], ['series', 'Series', 'series'],
  ['favourites', 'Favourites', 'heart'], ['search', 'Search', 'search'], ['settings', 'Settings', 'settings'],
];
function renderTabs(cur) {
  const t = TABS.find((x) => x.id === cur || x[0] === cur);
  const sec = $('#section-title');
  if (sec) sec.textContent = t ? (cur === 'live' && /guide/.test(location.hash) ? 'TV guide' : t[1]) : '';
  $('#tabs').innerHTML = TABS.map(([id, label, ic]) =>
    `<a class="tab${cur === id ? ' on' : ''}" href="#/${id}" data-tab="${id}" aria-label="${label}">${icon(ic)}<span>${label}</span></a>`).join('');
}

const view = () => $('#view');
let routeToken = 0;
async function route() {
  const token = ++routeToken;
  const hash = location.hash.replace(/^#\/?/, '') || 'live';
  const [name, ...rest] = hash.split('/');
  Preview.stop();
  if (!active() && name !== 'profile') { location.hash = '#/profile/new'; return; }
  $('#topbar').hidden = name === 'profile' && !profiles.length;
  renderTabs(name === 'guide' ? 'live' : name === 'details' ? (S.details && S.details.item.kind === 'series' ? 'series' : 'movies') : name);
  window.scrollTo(0, 0);
  try {
    switch (name) {
      case 'live': await viewLive(token); break;
      case 'guide': await viewGuide(token); break;
      case 'movies': await viewVod('movie', token); break;
      case 'series': await viewVod('series', token); break;
      case 'details': await viewDetails(token); break;
      case 'favourites': viewFavourites(); break;
      case 'search': viewSearch(decodeURIComponent(rest.join('/') || '')); break;
      case 'settings': await viewSettings(token); break;
      case 'profile': viewProfile(rest[0] || 'new'); break;
      default: location.hash = '#/live';
    }
  } catch (e) {
    if (token !== routeToken) return;
    view().innerHTML = `<div class="empty"><p class="err">${esc(e.message)}</p><button class="btn" data-retry>${icon('refresh')}Try again</button></div>`;
    $('[data-retry]').onclick = () => route();
  }
  focusFirst();
}
function focusFirst() {
  if (document.activeElement && document.activeElement !== document.body && view().contains(document.activeElement)) return;
  const el = $('#view .row.on, #view .group.on, #view .card, #view .btn.primary, #view input');
  if (el && matchMedia('(hover: none), (pointer: coarse)').matches === false && Nav.usingKeys) el.focus({ preventScroll: true });
}
window.addEventListener('hashchange', route);

// ================================================================ live TV
function liveGroups() {
  const L = S.live || { genres: [], channels: [] };
  const f = favs.all().ch;
  const count = (id) => L.channels.filter((c) => c.genreId === id).length;
  return [
    { id: 'all', title: 'All channels', n: L.channels.length },
    { id: 'guide', title: 'TV guide' },
    { id: 'recent', title: 'Recent', n: recent.ids().length },
    { id: 'favs', title: 'Favourites', n: Object.keys(f).length },
    ...L.genres.map((g) => ({ id: 'g:' + g.id, title: g.title, n: count(g.id) })).filter((g) => g.n),
  ];
}
function channelsOf(group) {
  const L = S.live || { channels: [] };
  let list;
  if (group === 'recent') { const byId = new Map(L.channels.map((c) => [c.id, c])); list = recent.ids().map((id) => byId.get(id)).filter(Boolean); }
  else if (group === 'favs') { const f = favs.all().ch; list = L.channels.filter((c) => f[c.id]); }
  else if (group.startsWith('g:')) list = L.channels.filter((c) => c.genreId === group.slice(2));
  else list = L.channels;
  if (S.liveFilter) { const q = S.liveFilter.toLowerCase(); list = list.filter((c) => c.name.toLowerCase().includes(q) || String(c.number) === q); }
  return list;
}
const logoHtml = (c, size) => c.logo
  ? `<span class="badge"${size ? ` style="width:${size}px;height:${size}px"` : ''}><img src="${esc(c.logo)}" alt="" loading="lazy" onerror="this.parentNode.textContent='${esc(initials(c.name))}'"></span>`
  : `<span class="badge"${size ? ` style="width:${size}px;height:${size}px"` : ''}>${esc(initials(c.name))}</span>`;

async function viewLive(token) {
  if (!S.live) view().innerHTML = '<div class="spinner"></div>';
  await loadLive();
  if (token !== routeToken) return;
  view().innerHTML = `
    <div class="live">
      <div class="col groups"><div class="label">Groups</div><div class="scroll" id="groups"></div></div>
      <div class="col"><div class="label" id="ch-label"></div>
        <input type="search" class="filter" id="ch-filter" placeholder="Filter channels by name or number" value="${esc(S.liveFilter)}">
        <div class="scroll" id="chlist"></div></div>
      <div class="panel" id="chpanel"></div>
    </div>`;
  renderGroups();
  renderChannels();
  $('#ch-filter').oninput = (e) => { S.liveFilter = e.target.value; renderChannels(); };
}
function renderGroups() {
  $('#groups').innerHTML = liveGroups().map((g) =>
    `<button class="group${S.liveGroup === g.id ? ' on' : ''}" data-g="${esc(g.id)}">${g.n != null ? `<span class="count">${g.n}</span>` : ''}${esc(g.title)}</button>`).join('');
  $$('#groups .group').forEach((b) => b.onclick = () => {
    if (b.dataset.g === 'guide') { location.hash = '#/guide'; return; }
    S.liveGroup = b.dataset.g;
    renderGroups(); renderChannels();
  });
}
function renderChannels() {
  const list = channelsOf(S.liveGroup);
  const g = liveGroups().find((x) => x.id === S.liveGroup);
  $('#ch-label').textContent = `${g ? g.title : 'Channels'} · ${list.length}`;
  const box = $('#chlist');
  const f = favs.all().ch;
  const LIMIT = 300;
  box.innerHTML = list.length ? list.slice(0, LIMIT).map((c) => {
    const nn = nowNext(c.id);
    return `<button class="row${S.liveSel && S.liveSel.id === c.id ? ' on' : ''}" data-id="${esc(c.id)}">
      <span class="num">${c.number}</span>${logoHtml(c)}
      <span class="meta"><div class="name">${esc(c.name)} ${f[c.id] ? `<span class="heart">♥</span>` : ''}</div><div class="now muted">${nn.now ? esc(nn.now.title) : ''}</div></span>
    </button>`;
  }).join('') + (list.length > LIMIT ? `<div class="muted small" style="padding:8px">Showing the first ${LIMIT}. Type in the filter to find others.</div>` : '')
    : `<div class="empty">${S.liveGroup === 'recent' ? 'Channels you watch show up here.' : S.liveGroup === 'favs' ? 'Press Favourite on a channel to add it here.' : 'No channels.'}</div>`;
  if (S.liveGroup === 'recent' && list.length) box.insertAdjacentHTML('beforeend', '<div class="muted small" style="padding:8px">Use Remove from Recent in a channel\'s panel to take it off.</div>');
  const wide = () => matchMedia('(min-width: 1101px)').matches;
  $$('.row', box).forEach((r) => {
    const ch = list.find((c) => c.id === r.dataset.id);
    r.onclick = () => {
      if (!wide() || (S.liveSel && S.liveSel.id === ch.id)) return Player.openLive(ch, list);
      selectChannel(ch, list);
    };
    r.ondblclick = () => Player.openLive(ch, list);
    r.onfocus = () => { if (wide() && Nav.usingKeys) selectChannel(ch, list, true); };
  });
  // Fill in what's on now for the first rows.
  const ids = list.slice(0, 60).map((c) => c.id).filter((id) => !S.epg.has(id));
  if (ids.length) epgFor(ids, 4).then(() => {
    if (!document.contains(box)) return;
    $$('.row', box).forEach((r) => { const nn = nowNext(r.dataset.id); const el = $('.now', r); if (el && nn.now) el.textContent = nn.now.title; });
  });
  if (!S.liveSel && list.length && wide()) selectChannel(list[0], list, true);
  else renderPanel(list);
}
function selectChannel(ch, list, quiet) {
  S.liveSel = ch;
  $$('#chlist .row').forEach((r) => r.classList.toggle('on', r.dataset.id === ch.id));
  renderPanel(list);
  if (!quiet) $(`#chlist .row[data-id="${CSS.escape(ch.id)}"]`)?.focus({ preventScroll: true });
}
function renderPanel(list) {
  const p = $('#chpanel');
  if (!p) return;
  const c = S.liveSel;
  S.liveList = list;
  if (!c) { p.innerHTML = '<div class="empty">Choose a channel.</div>'; Preview.stop(); return; }
  const fav = favs.has('ch', c.id);
  const inRecent = recent.ids().includes(c.id);
  p.innerHTML = `
    <div class="preview"><video id="pv" muted playsinline></video><div class="pv-note" id="pv-note">${settings.livePreview ? '' : 'Live preview is off (Settings)'}</div></div>
    <div class="ch-head">${logoHtml(c, 60)}<div><h2>${esc(c.name)}</h2><div class="muted">Channel ${c.number}</div></div></div>
    <div id="epgbox"><div class="muted small">Loading guide…</div></div>
    <div class="actions">
      <button class="btn primary" data-a="watch">${icon('play')}Watch</button>
      <button class="btn" data-a="cast"${Cast.ready || Tv.usable ? '' : ' hidden'}>${icon('cast')}Cast</button>
      <button class="btn" data-a="fav">${icon(fav ? 'heart' : 'heartOutline').replace('class="i"', `class="i${fav ? ' fav-on' : ''}"`)}Favourite</button>
      ${inRecent ? `<button class="btn" data-a="unrecent">${icon('close')}Remove from Recent</button>` : ''}
    </div>`;
  $('[data-a=watch]', p).onclick = () => Player.openLive(c, list);
  // Connected already: put this channel on the TV. Otherwise choose a TV first, and connecting sends it.
  $('[data-a=cast]', p).onclick = () => (Cast.connected ? Player.openLive(c, list) : Cast.choose());
  $('[data-a=fav]', p).onclick = () => { favs.toggle('ch', c); renderPanel(list); renderGroups(); $(`#chlist .row[data-id="${CSS.escape(c.id)}"] .name`).innerHTML = `${esc(c.name)} ${favs.has('ch', c.id) ? '<span class="heart">♥</span>' : ''}`; };
  const ur = $('[data-a=unrecent]', p);
  if (ur) ur.onclick = () => { recent.remove(c.id); S.liveSel = null; renderGroups(); renderChannels(); };
  epgFor([c.id], 10).then(() => {
    if (S.liveSel !== c || !$('#epgbox')) return;
    const nn = nowNext(c.id);
    const t = Date.now();
    const pct = nn.now ? Math.min(100, (t - nn.now.start) / (nn.now.end - nn.now.start) * 100) : 0;
    $('#epgbox').innerHTML = nn.now
      ? `<div class="epg-now"><div class="muted small">${fmtTime(nn.now.start)} – ${fmtTime(nn.now.end)}</div><div class="t">${esc(nn.now.title)}</div>
          <div class="progress" style="margin:8px 0"><i style="width:${pct}%"></i></div>${nn.now.description ? `<div class="muted small">${esc(nn.now.description)}</div>` : ''}</div>
         <div class="epg-list" style="margin-top:10px">${nn.list.filter((e) => e.start > t).slice(0, 4).map((e) => `<div><time>${fmtTime(e.start)}</time><span>${esc(e.title)}</span></div>`).join('')}</div>`
      : '<div class="muted small">No guide for this channel.</div>';
  });
  if (settings.livePreview) Preview.start(c);
}

// Small silent preview of the channel you're on.
const Preview = {
  engine: null, timer: 0, ch: null,
  start(ch) {
    this.stop();
    this.ch = ch;
    this.timer = setTimeout(async () => {
      const v = $('#pv');
      if (!v || this.ch !== ch || Cast.connected) { if (Cast.connected && $('#pv-note')) $('#pv-note').textContent = 'Preview is paused while casting'; return; }
      try {
        const info = await api('play', { method: 'POST', body: { kind: 'live', cmd: ch.cmd } });
        if (this.ch !== ch || !document.contains(v)) return;
        this.engine = Engine.create(v, info, { muted: true, onFatal: () => { const n = $('#pv-note'); if (n) n.textContent = 'No preview for this channel'; } });
      } catch (e) { const n = $('#pv-note'); if (n) n.textContent = e.message; }
    }, 700);
  },
  stop() { clearTimeout(this.timer); this.ch = null; if (this.engine) { this.engine.destroy(); this.engine = null; } },
};

// ================================================================ TV guide
const PX_MIN = 5;
async function viewGuide(token) {
  if (!S.live) view().innerHTML = '<div class="spinner"></div>';
  await loadLive();
  if (token !== routeToken) return;
  const groups = liveGroups().filter((g) => g.id !== 'guide');
  let group = S.liveGroup === 'guide' ? 'all' : S.liveGroup;
  let shown = 30;
  view().innerHTML = `
    <div class="guide">
      <div class="guide-head">
        <button class="btn small" data-back>${icon('arrowBack')}Live TV</button>
        <h2>TV guide</h2>
        <select id="g-group" style="width:auto;min-width:200px">${groups.map((g) => `<option value="${esc(g.id)}"${g.id === group ? ' selected' : ''}>${esc(g.title)}</option>`).join('')}</select>
        <button class="btn small" data-now>Now</button>
      </div>
      <div class="gwrap" id="gwrap"><div class="spinner"></div></div>
    </div>`;
  $('[data-back]').onclick = () => { location.hash = '#/live'; };
  $('#g-group').onchange = (e) => { group = e.target.value; shown = 30; draw(); };
  $('[data-now]').onclick = () => scrollNow();
  const t0 = Math.floor(Date.now() / 1800e3) * 1800e3 - 1800e3;
  const hours = 12;
  const width = hours * 60 * PX_MIN;
  const x = (ms) => (ms - t0) / 60e3 * PX_MIN;
  // The line and the time on it follow the clock; the half-hour the time sits on makes room for it.
  function placeNow() {
    const line = $('.gnow'), pill = $('.nowpill'), now = Date.now();
    if (!line) return;
    line.style.left = `calc(var(--gch) + ${x(now)}px)`;
    pill.style.left = `${x(now)}px`; pill.textContent = fmtTime(now);
    $$('.gtimes [data-t]').forEach((e) => { const min = (now - e.dataset.t) / 60e3; e.style.visibility = min > -9 && min < 20 ? 'hidden' : ''; });
  }
  const timer = setInterval(() => (token === routeToken ? placeNow() : clearInterval(timer)), 20e3);
  function scrollNow() { const w = $('#gwrap'); if (w) w.scrollLeft = Math.max(0, x(Date.now()) - 60 * PX_MIN); }
  async function draw() {
    const list = channelsOf(group).slice(0, shown);
    const wrap = $('#gwrap');
    if (!list.length) { wrap.innerHTML = '<div class="empty">No channels in this group.</div>'; return; }
    await epgFor(list.map((c) => c.id), 20);
    if (!document.contains(wrap)) return;
    const ticks = [];
    for (let t = t0; t < t0 + hours * 3600e3; t += 1800e3) ticks.push(`<span data-t="${t}" style="left:${x(t)}px">${fmtTime(t)}</span>`);
    const now = Date.now();
    wrap.innerHTML = `<div class="ggrid" style="width:calc(var(--gch) + ${width}px)">
      <div class="gtimes"><div class="corner"></div><div class="tl" style="width:${width}px">${ticks.join('')}<span class="nowpill" style="left:${x(now)}px">${fmtTime(now)}</span></div></div>
      ${list.map((c) => {
        const e = S.epg.get(c.id);
        const cells = (e ? e.list : []).filter((p) => p.end > t0 && p.start < t0 + hours * 3600e3).map((p) => {
          const l = Math.max(0, x(p.start)), r = Math.min(width, x(p.end));
          const live = p.start <= now && p.end > now;
          return `<button class="gcell${live ? ' onair' : ''}" style="left:${l + 2}px;width:${Math.max(8, r - l - 4)}px" data-ch="${esc(c.id)}" title="${esc(p.title)}"><div class="t">${esc(p.title)}</div><div class="s">${live ? `${Math.max(1, Math.round((p.end - now) / 60e3))} min left` : `${fmtTime(p.start)} – ${fmtTime(p.end)}`}</div></button>`;
        }).join('');
        return `<div class="grow"><button class="gch" data-ch="${esc(c.id)}">${logoHtml(c)}<span class="gname">${esc(c.name)}</span></button><div class="gline" style="width:${width}px">${cells || `<button class="gcell" style="left:2px;width:${width - 4}px" data-ch="${esc(c.id)}"><div class="t muted">No guide</div></button>`}</div></div>`;
      }).join('')}
      <div class="gnow" style="left:calc(var(--gch) + ${x(now)}px)"></div>
    </div>
    ${channelsOf(group).length > shown ? '<div style="padding:16px"><button class="btn" data-more>Show more channels</button></div>' : ''}`;
    placeNow();
    $$('[data-ch]', wrap).forEach((b) => b.onclick = () => {
      const all = channelsOf(group);
      Player.openLive(all.find((c) => c.id === b.dataset.ch), all);
    });
    const more = $('[data-more]', wrap);
    if (more) more.onclick = () => { const left = wrap.scrollLeft; shown += 30; draw().then(() => { wrap.scrollLeft = left; }); };
    if (!draw.did) { draw.did = true; scrollNow(); }
  }
  await draw();
}

// ================================================================ films and series
function posterHtml(item, extra = '') {
  return `<div class="poster">${item.poster ? `<img src="${esc(item.poster)}" alt="" loading="lazy" onerror="this.remove()">` : ''}<div class="ph">${esc(item.name)}</div>${extra}</div>`;
}
function cardHtml(item, i, { bar, sub } = {}) {
  const fav = favs.has('vod', item.id);
  const meta = sub ?? [item.year, item.rating ? `★ ${item.rating}` : ''].filter(Boolean).join(' · ');
  return `<button class="card" data-i="${i}">${posterHtml(item, (fav ? `<span class="fav">${icon('heart')}</span>` : '') + (bar ? `<span class="bar"><i style="width:${bar}%"></i></span>` : ''))}
    <div class="cbody"><div class="t">${esc(item.name)}</div><div class="muted">${esc(meta) || '&nbsp;'}</div></div></button>`;
}
const continueItems = (kind) => NextUp.cards(kind);
const infoLine = (it) => [it.year, it.genres, it.duration, it.rating ? `★ ${it.rating}` : ''].filter(Boolean).join(' · ');

async function viewVod(kind, token) {
  const V = S.vod[kind];
  view().innerHTML = `<div class="vod"><div class="col cats"><div class="label">Categories</div><div class="scroll" id="cats"><div class="spinner"></div></div></div>
    <div><div class="vhead"><div class="label" id="vod-label"></div><div class="pinfo" id="pinfo"></div></div><div class="grid" id="grid"></div><div class="sentinel" id="sentinel"></div></div></div>`;
  if (!V.cats) V.cats = await api(`vod/categories?kind=${kind}`).then((r) => r.categories);
  if (token !== routeToken) return;
  const cats = [{ id: '__continue', title: 'Continue watching' }, { id: '__watch', title: 'Watchlist' }, { id: '', title: 'All' }, ...V.cats];
  const watchItems = () => watchlist.all().filter((x) => x.kind === kind);
  // Portals without a series module keep their shows in VOD categories: open the first one instead of an empty "All".
  const onlyVodShows = kind === 'series' && V.cats.length && V.cats.every((c) => c.id.startsWith('vod:'));
  if (onlyVodShows) cats.splice(1, 1);
  if (V.cat == null) V.cat = continueItems(kind).length ? '__continue' : onlyVodShows ? V.cats[0].id : '';
  let shown = []; // what each card is, for the lines above the posters
  const info = (i) => {
    const c = shown[i], box = $('#pinfo');
    if (box) box.innerHTML = c ? `<h2>${esc(c.it.name)}</h2><div class="muted">${esc([c.sub, infoLine(c.it)].filter(Boolean).join(' · '))}</div><p>${esc(c.it.description || '')}</p>` : '';
  };
  const onCard = (ev) => { const b = ev.target.closest('.card') || (ev.target.closest('.cwrap') && $('.card', ev.target.closest('.cwrap'))); if (b) info(Number(b.dataset.i)); };
  $('#grid').addEventListener('mouseover', onCard);
  $('#grid').addEventListener('focusin', onCard);
  const drawCats = () => {
    $('#cats').innerHTML = cats.filter((c) => (c.id !== '__continue' || continueItems(kind).length) && (c.id !== '__watch' || watchItems().length || V.cat === '__watch')).map((c) =>
      `<button class="group${V.cat === c.id ? ' on' : ''}" data-c="${esc(c.id)}">${esc(c.title)}</button>`).join('');
    $$('#cats .group').forEach((b) => b.onclick = () => {
      if (V.cat !== b.dataset.c) pickCat(b.dataset.c);
    });
  };
  function pickCat(c) {
    Object.assign(V, { cat: c, items: [], page: 0, done: false, total: 0, loading: null, gen: (V.gen || 0) + 1 });
    drawCats(); drawGrid(true);
  }
  // The list lives in S.vod so it survives leaving the page; a fetch in flight is shared too.
  const isMine = () => token === routeToken;
  async function more() {
    if (V.loading) return V.loading;
    if (V.done || V.cat === '__continue' || V.cat === '__watch') return;
    const myCat = V.cat, gen = V.gen; // gen: an answer for a category left meanwhile is dropped, also after coming back to it
    const job = (async () => {
      try {
        const r = await api(`vod/list?kind=${kind}&cat=${encodeURIComponent(myCat)}&page=${V.page + 1}`);
        if (gen !== V.gen) return;
        V.page++;
        V.items.push(...r.items);
        V.total = r.total;
        if (!r.fetched || V.page * (r.pageSize || 14) >= r.total) V.done = true;
        if (isMine()) appendCards(r.items, V.items.length - r.items.length);
      } catch (e) { if (gen !== V.gen) return; if (isMine()) $('#grid').insertAdjacentHTML('afterend', `<p class="err">${esc(e.message)}</p>`); V.done = true; }
    })().finally(() => { if (V.loading === job) V.loading = null; });
    V.loading = job;
    await job;
    if (!isMine()) return;
    updateLabel();
    const g = $('#grid');
    if (g && V.done && !V.items.length && V.cat !== '__continue' && V.cat !== '__watch') g.innerHTML = '<div class="empty">Nothing in this category.</div>';
    // Short pages (shows filtered out of Movies): keep going until the screen is full.
    if (!V.done && g && g.children.length < 12) return more();
  }
  function updateLabel() {
    const c = cats.find((x) => x.id === V.cat);
    $('#vod-label').textContent = (c ? c.title : '') + (V.cat === '__continue' ? '' : V.cat === '__watch' ? ` · ${watchItems().length}` : V.total ? ` · ${V.total}` : '');
  }
  function appendCards(items, offset) {
    const g = $('#grid');
    if (!g) return;
    g.insertAdjacentHTML('beforeend', items.map((it, k) => cardHtml(it, offset + k)).join(''));
    items.forEach((it, k) => { shown[offset + k] = { it }; });
    if (!offset) info(0);
    $$('.card:not([data-bound])', g).forEach((b) => { b.dataset.bound = 1; b.onclick = () => openDetails(V.items[Number(b.dataset.i)]); });
  }
  function drawGrid(reset) {
    const g = $('#grid');
    g.innerHTML = '';
    $$('#grid ~ .err').forEach((x) => x.remove());
    shown = []; info(0);
    updateLabel();
    if (V.cat === '__continue') {
      const list = continueItems(kind);
      const sub = ({ e, next }) => (next ? `Next: ${shortEp(e.season.name, e.ep.n)}` : `${e.season ? `${shortEp(e.season.name, e.ep.n)} · ` : ''}${e.dur ? `${Math.max(1, Math.round((e.dur - e.pos) / 60))} min left` : 'Started'}`);
      shown = list.map((c) => ({ it: c.e.item, sub: sub(c) }));
      g.innerHTML = list.map((c, i) => `<div class="cwrap">${cardHtml(c.e.item, i, { bar: c.e.dur ? Math.round(c.e.pos / c.e.dur * 100) : 0, sub: shown[i].sub })}<button class="cx" data-x="${i}" title="Remove from Continue watching" aria-label="Remove ${esc(c.e.item.name)} from Continue watching">${icon('close')}</button></div>`).join('') || '<div class="empty">Nothing here yet.</div>';
      info(0);
      const off = (i) => {
        progress.dismiss(list[i].dismiss); toast('Removed from Continue watching');
        if (list.length < 2) return pickCat(onlyVodShows ? V.cats[0].id : '');
        drawCats(); drawGrid();
      };
      $$('.card', g).forEach((b) => {
        const i = Number(b.dataset.i);
        b.onclick = () => openDetails(list[i].e.item);
        b.oncontextmenu = (ev) => { ev.preventDefault(); off(i); };
      });
      $$('.cx', g).forEach((b) => b.onclick = () => off(Number(b.dataset.x)));
      return;
    }
    if (V.cat === '__watch') {
      const list = watchItems();
      shown = list.map((it) => ({ it })); info(0);
      g.innerHTML = list.map((it, i) => cardHtml(it, i)).join('') || '<div class="empty">Your watchlist is empty. Open any title and press Watchlist.</div>';
      $$('.card', g).forEach((b) => {
        const it = list[Number(b.dataset.i)];
        b.onclick = () => openDetails(it);
        b.oncontextmenu = (ev) => { ev.preventDefault(); watchlist.toggle(it); drawGrid(); };
      });
      return;
    }
    if (V.items.length) appendCards(V.items, 0);
    if (V.loading) V.loading.then(() => { if (isMine() && !$('#grid').children.length) drawGrid(); });
    else if (!V.items.length) more();
  }
  drawCats();
  drawGrid(!V.items.length);
  // A next episode was found: show its card, keeping the highlight where it is.
  NextUp.onChange = () => {
    if (!isMine() || kind !== 'series') return;
    const on = document.activeElement, i = on && on.closest('#grid') ? on.dataset.i : null, cat = on && on.closest('#cats') ? on.dataset.c : null;
    drawCats();
    if (V.cat === '__continue') drawGrid();
    const el = i != null ? $(`#grid .card[data-i="${i}"]`) : cat != null ? $(`#cats [data-c="${CSS.escape(cat)}"]`) : null;
    if (el) el.focus({ preventScroll: true });
  };
  const io = new IntersectionObserver((en) => { if (en.some((x) => x.isIntersecting)) more(); }, { rootMargin: '600px' });
  io.observe($('#sentinel'));
}

function openDetails(item) {
  S.details = { item, seasons: null, season: 0 };
  if (location.hash === '#/details') route(); else location.hash = '#/details';
}

async function viewDetails(token) {
  const D = S.details;
  if (!D) { history.back(); return; }
  const it = D.item;
  const draw = () => {
    const fav = favs.has('vod', it.id);
    const key = `m:${it.id}`;
    const pr = it.kind === 'movie' ? progress.get(key) : null;
    const resume = pr && !progress.watched(pr) && pr.pos > 30;
    const next = it.kind === 'series' ? nextEpisode() : null;
    const onList = continueItems(it.kind).find((c) => c.e.item.id === it.id);
    view().innerHTML = `
      <div class="details">
        <button class="btn small back-link" data-back>${icon('arrowBack')}Back</button>
        <div class="dgrid">
          <div class="dposter">${posterHtml(it)}</div>
          <div>
            <h1>${esc(it.name)}</h1>
            <div class="dmeta">${[it.year, it.rating ? `<span class="star">★</span> ${esc(it.rating)}` : '', esc(it.duration), esc(it.genres)].filter(Boolean).map((x) => `<span>${x}</span>`).join('<span>·</span>')}</div>
            <div class="actions">
              ${it.kind === 'movie' ? `<button class="btn primary" data-a="play">${icon('play')}${resume ? `Resume from ${fmtDur(pr.pos)}` : 'Play'}</button>
                ${resume ? `<button class="btn" data-a="start">${icon('restart')}Start over</button>` : ''}`
                : next ? `<button class="btn primary" data-a="next">${icon('play')}${esc(next.label)}</button>` : ''}
              <button class="btn" data-a="fav">${icon(fav ? 'heart' : 'heartOutline').replace('class="i"', `class="i${fav ? ' fav-on' : ''}"`)}Favourite</button>
              <button class="btn" data-a="wl">${icon(watchlist.has(it) ? 'check' : 'add')}${watchlist.has(it) ? 'On watchlist' : 'Watchlist'}</button>
              ${onList ? `<button class="btn" data-a="off">${icon('close')}Remove from Continue watching</button>` : ''}
            </div>
            <p class="desc">${esc(it.description || '')}</p>
            <div class="credits">${it.director ? `<div><b>Director</b> ${esc(it.director)}</div>` : ''}${it.actors ? `<div><b>Cast</b> ${esc(it.actors)}</div>` : ''}</div>
          </div>
        </div>
        ${it.kind === 'series' ? '<div id="seasons"><div class="spinner"></div></div>' : ''}
      </div>`;
    $('[data-back]').onclick = () => history.back();
    $('[data-a=fav]').onclick = () => { favs.toggle('vod', it); draw(); $('[data-a=fav]').focus(); };
    $('[data-a=wl]').onclick = () => { watchlist.toggle(it); draw(); $('[data-a=wl]').focus(); };
    if (onList) $('[data-a=off]').onclick = () => { progress.dismiss(onList.dismiss); toast('Removed from Continue watching'); draw(); };
    const pb = $('[data-a=play]');
    if (pb) pb.onclick = () => Player.openVod({ item: it, resumeAt: resume ? pr.pos : 0 });
    const sb = $('[data-a=start]');
    if (sb) sb.onclick = () => Player.openVod({ item: it, resumeAt: 0 });
    const nb = $('[data-a=next]');
    if (nb) nb.onclick = () => Player.openVod({ item: it, seasons: D.seasons, si: next.si, ei: next.ei, resumeAt: next.resume });
    if (it.kind === 'series') drawSeasons();
  };
  function nextEpisode() {
    if (!D.seasons || !D.seasons.length) return null;
    const all = progress.all();
    let last = null;
    D.seasons.forEach((s, si) => s.episodes.forEach((ep, ei) => {
      const e = all[`e:${it.id}:${s.id}:${ep.n}`];
      if (e && (!last || e.at > last.e.at)) last = { e, si, ei };
    }));
    const label = (w, si, ei) => `${w} ${shortEp(D.seasons[si].name, D.seasons[si].episodes[ei].n)}`;
    if (!last) return { si: 0, ei: 0, resume: 0, label: label('Play', 0, 0) };
    if (!progress.watched(last.e)) return { si: last.si, ei: last.ei, resume: last.e.pos, label: label(last.e.pos >= 30 ? 'Continue' : 'Play', last.si, last.ei) };
    const n = episodeAfter(D.seasons, last.si, last.ei);
    return n && { ...n, resume: 0, label: label('Next:', n.si, n.ei) };
  }
  function drawSeasons() {
    const box = $('#seasons');
    if (!box) return;
    if (!D.seasons) return;
    if (!D.seasons.length) { box.innerHTML = `<div class="muted">${D.error ? `The episodes didn't load: ${esc(D.error)}` : 'The portal lists no episodes for this show.'}</div>`; return; }
    const s = D.seasons[D.season] || D.seasons[0];
    const all = progress.all();
    box.innerHTML = `<div class="seasons">${D.seasons.map((x, i) => `<button class="chipbtn${i === D.season ? ' on' : ''}" data-s="${i}">${esc(x.name)}</button>`).join('')}<span class="count">${s.episodes.filter((ep) => progress.watched(all[`e:${it.id}:${s.id}:${ep.n}`])).length} of ${s.episodes.length} watched</span></div>
      <div class="eps">${s.episodes.map((ep, ei) => {
        const e = all[`e:${it.id}:${s.id}:${ep.n}`];
        const done = progress.watched(e);
        const pct = e && e.dur && !done ? Math.round(e.pos / e.dur * 100) : 0;
        const len = ep.minutes ? `${ep.minutes} min` : e && e.dur ? `${Math.round(e.dur / 60)} min` : '';
        return `<button class="ep" data-e="${ei}"><div class="t">Episode ${ep.n}</div><div class="s">${esc(len)}</div>${done ? `<span class="done">${icon('check')}</span>` : ''}${pct ? `<span class="bar" style="width:${pct}%"></span>` : ''}</button>`;
      }).join('')}</div>`;
    $$('[data-s]', box).forEach((b) => b.onclick = () => { D.season = Number(b.dataset.s); drawSeasons(); });
    $$('[data-e]', box).forEach((b) => b.onclick = () => {
      const ei = Number(b.dataset.e);
      const e = all[`e:${it.id}:${s.id}:${s.episodes[ei].n}`];
      Player.openVod({ item: it, seasons: D.seasons, si: D.season, ei, resumeAt: e && !progress.watched(e) ? e.pos : 0 });
    });
  }
  draw();
  if (it.kind === 'series' && !D.seasons) {
    try { const r = await api('vod/seasons', { method: 'POST', body: it }); D.seasons = r.seasons; NextUp.learn(it, r.seasons, r.whole); }
    catch (e) { D.seasons = []; D.error = e.message; }
    if (token !== routeToken) return;
    const n = nextEpisode();
    if (n) D.season = n.si;
    draw();
  }
}

// ================================================================ favourites & search
function viewFavourites() {
  const f = favs.all();
  const chs = Object.values(f.ch || {}).sort((a, b) => a.number - b.number);
  const vods = Object.values(f.vod || {}).sort((a, b) => b.favAt - a.favAt);
  const films = vods.filter((x) => x.kind === 'movie'), shows = vods.filter((x) => x.kind === 'series');
  view().innerHTML = (!chs.length && !vods.length) ? `<div class="empty"><p>No favourites yet.</p><p>Press <b>Favourite</b> on a channel, film or show to keep it here.</p></div>` : `
    ${chs.length ? `<div class="section"><div class="label">Channels · ${chs.length}</div><div class="hgrid" id="fch">${chs.map((c, i) => `<button class="row" data-i="${i}"><span class="num">${c.number}</span>${logoHtml(c)}<span class="meta"><div class="name">${esc(c.name)}</div></span></button>`).join('')}</div></div>` : ''}
    ${films.length ? `<div class="section"><div class="label">Movies · ${films.length}</div><div class="grid" id="ffilm">${films.map((x, i) => cardHtml(x, i)).join('')}</div></div>` : ''}
    ${shows.length ? `<div class="section"><div class="label">Series · ${shows.length}</div><div class="grid" id="fshow">${shows.map((x, i) => cardHtml(x, i)).join('')}</div></div>` : ''}`;
  $$('#fch .row').forEach((b) => b.onclick = async () => {
    const c = chs[Number(b.dataset.i)];
    try { await loadLive(); } catch {}
    const fresh = (S.live && S.live.channels.find((x) => x.id === c.id)) || c;
    Player.openLive(fresh, chs.map((x) => (S.live && S.live.channels.find((y) => y.id === x.id)) || x));
  });
  $$('#ffilm .card').forEach((b) => b.onclick = () => openDetails(films[Number(b.dataset.i)]));
  $$('#fshow .card').forEach((b) => b.onclick = () => openDetails(shows[Number(b.dataset.i)]));
}

let searchSeq = 0;
function viewSearch(q) {
  view().innerHTML = `<form class="search-box" id="sform"><input type="search" id="sq" placeholder="Search channels, films and series" value="${esc(q)}" autocomplete="off"><button class="btn primary">${icon('search')}Search</button></form><div id="sres"></div>`;
  $('#sform').onsubmit = (e) => { e.preventDefault(); const v = $('#sq').value.trim(); history.replaceState(null, '', `#/search/${encodeURIComponent(v)}`); run(v); };
  if (!q) setTimeout(() => $('#sq').focus(), 50);
  async function run(text) {
    const seq = ++searchSeq;
    const box = $('#sres');
    if (!text) { box.innerHTML = ''; return; }
    box.innerHTML = '<div class="spinner"></div>';
    const ql = text.toLowerCase();
    const [live, movies, series] = await Promise.all([
      loadLive().then((L) => L.channels.filter((c) => c.name.toLowerCase().includes(ql)).slice(0, 60)).catch(() => []),
      api(`vod/list?kind=movie&cat=&page=1&search=${encodeURIComponent(text)}&keepShows=1`).then((r) => r.items).catch(() => []),
      api(`vod/list?kind=series&cat=&page=1&search=${encodeURIComponent(text)}`).then((r) => r.items).catch(() => []),
    ]);
    if (seq !== searchSeq) return;
    const seen = new Set();
    const vod = [...movies, ...series].filter((x) => !seen.has(x.kind + x.id) && seen.add(x.kind + x.id));
    const films = vod.filter((x) => x.kind === 'movie'), shows = vod.filter((x) => x.kind === 'series');
    box.innerHTML = (!live.length && !vod.length) ? `<div class="empty">Nothing found for “${esc(text)}”.</div>` : `
      ${live.length ? `<div class="section"><div class="label">Channels · ${live.length}</div><div class="hgrid" id="rch">${live.map((c, i) => `<button class="row" data-i="${i}"><span class="num">${c.number}</span>${logoHtml(c)}<span class="meta"><div class="name">${esc(c.name)}</div></span></button>`).join('')}</div></div>` : ''}
      ${films.length ? `<div class="section"><div class="label">Movies · ${films.length}</div><div class="grid" id="rfilm">${films.map((x, i) => cardHtml(x, i)).join('')}</div></div>` : ''}
      ${shows.length ? `<div class="section"><div class="label">Series · ${shows.length}</div><div class="grid" id="rshow">${shows.map((x, i) => cardHtml(x, i)).join('')}</div></div>` : ''}`;
    $$('#rch .row').forEach((b) => b.onclick = () => Player.openLive(live[Number(b.dataset.i)], live));
    $$('#rfilm .card').forEach((b) => b.onclick = () => openDetails(films[Number(b.dataset.i)]));
    $$('#rshow .card').forEach((b) => b.onclick = () => openDetails(shows[Number(b.dataset.i)]));
  }
  run(q);
}

// ================================================================ settings and profiles
async function viewSettings(token) {
  const p = active();
  const castBase = Cast.base();
  view().innerHTML = `<div class="settings">
    <div class="box"><h2>Profiles</h2>
      ${profiles.map((x) => `<div class="prow"><div class="grow1"><div class="pn">${esc(x.name || 'Portal')}${x.id === activeId ? '<span class="active-tag">In use</span>' : ''}</div><div class="muted small">${esc(x.portalUrl)} · ${esc(x.mac)}</div></div>
        ${x.id !== activeId ? `<button class="btn small" data-use="${x.id}">Use</button>` : ''}
        <a class="btn small" href="#/profile/${x.id}">${icon('edit')}Edit</a></div>`).join('')}
      <div style="margin-top:14px"><a class="btn small" href="#/profile/new">${icon('add')}Add profile</a></div>
    </div>
    <div class="box"><h2>Colours</h2><div class="swatches">${SCHEMES.map(([id, name, about]) => `<button class="swatch${id === schemeId() ? ' on' : ''}" data-set="${id}" aria-pressed="${id === schemeId()}"><span class="sw" data-scheme="${id}"><i></i><i></i><i></i></span><b>${name}${id === schemeId() ? icon('check') : ''}</b><span class="muted small">${about}</span></button>`).join('')}</div></div>
    <div class="box" id="syncbox"></div>
    <div class="box"><h2>Account</h2><dl class="kv" id="acct"><dt>Loading…</dt><dd></dd></dl></div>
    <div class="box"><h2>Playback and casting</h2>
      <div class="form">
        <div class="field"><label>Live preview on the Live TV page</label>
          <select id="s-preview"><option value="1"${settings.livePreview ? ' selected' : ''}>On</option><option value="0"${!settings.livePreview ? ' selected' : ''}>Off</option></select></div>
        <div class="field"><label>How the Chromecast gets the stream</label>
          <select id="s-castmode"><option value="server"${settings.castMode === 'server' ? ' selected' : ''}>Through the Lodestar server (works with most portals)</option>
          <option value="direct"${settings.castMode === 'direct' ? ' selected' : ''}>Straight from the provider (saves server bandwidth; some portals refuse it)</option></select></div>
        <div class="field"><label>Address the Chromecast uses to reach this server</label>
          <input type="url" id="s-castbase" placeholder="${esc(castBase)}" value="${esc(settings.castBase)}">
          <div class="hint">Leave empty to use ${esc(castBase)}. It must be reachable from the TV, so not "localhost".</div></div>
      </div>
      <dl class="kv" style="margin-top:18px">
        <dt>Casting</dt><dd>${Cast.ready ? '<span class="status-dot ok"></span>Ready' : Tv.usable ? `<span class="status-dot ok"></span>Ready, through Lodestar's server: ${esc(Tv.devices.map((d) => d.name).join(', '))}` : `<span class="status-dot"></span>${esc(Cast.why())}`}</dd>
        <dt>Live .ts channels on Chromecast</dt><dd>${serverStatus.ffmpeg ? '<span class="status-dot ok"></span>ffmpeg found on the server' : '<span class="status-dot"></span>Needs ffmpeg on the server'}</dd>
        <dt>Server addresses</dt><dd>${[location.origin, ...(serverStatus.lanUrls || [])].map(esc).join('<br>')}</dd>
        <dt>Version</dt><dd>Lodestar Web ${esc(serverStatus.version || '')}</dd>
      </dl>
    </div>
  </div>`;
  $$('[data-use]').forEach((b) => b.onclick = () => switchProfile(b.dataset.use));
  $$('[data-set]').forEach((b) => b.onclick = () => {
    settings.scheme = b.dataset.set; saveSettings(); applyScheme();
  });
  drawSyncBox();
  $('#s-preview').onchange = (e) => { settings.livePreview = e.target.value === '1'; saveSettings(); };
  $('#s-castmode').onchange = (e) => { settings.castMode = e.target.value; saveSettings(); };
  $('#s-castbase').onchange = (e) => { settings.castBase = e.target.value.trim().replace(/\/$/, ''); saveSettings(); };
  if (!p) return;
  try {
    const a = S.account || (S.account = (await api('account')).account);
    if (token !== routeToken) return;
    $('#acct').innerHTML = a.map(([k, v]) => `<dt>${esc(k)}</dt><dd>${esc(v)}</dd>`).join('');
  } catch (e) { $('#acct').innerHTML = `<dt>Error</dt><dd class="err">${esc(e.message)}</dd>`; }
}

function drawSyncBox() {
  const box = $('#syncbox');
  if (!box) return;
  const st = Sync.state;
  const ago = st.last ? `Last synced ${fmtTime(st.last)}${new Date(st.last).toDateString() !== new Date().toDateString() ? ` on ${new Date(st.last).toLocaleDateString()}` : ''}.` : '';
  const kept = { gist: 'A copy is kept safely on this server, so the code brings everything back even on a new TV.',
    disk: 'This server keeps a copy on its disk.',
    memory: 'Your devices each keep a copy too.' }[st.storage] || '';
  const freeHostNote = st.storage === 'disk' && /onrender\.com$/.test(location.hostname) ? ' Render\'s free plan wipes that disk when it restarts, but your devices put it back the next time they sync. For a copy that always survives, see "Lasting backups" in the README.' : '';
  box.innerHTML = `<h2>Sync and backup</h2>
    <p class="muted">Favourites, watchlist, Continue watching, profiles and settings, the same on Lodestar for TV and in every browser you use.</p>
    ${st.code ? `
      <div class="sync-code" aria-label="Sync code">${esc(LodestarSync.formatCode(st.code))}</div>
      <p class="muted small">On the TV: Settings, Sync and backup, Enter a code. ${esc(ago)} ${esc(kept + freeHostNote)}</p>
      ${st.error ? `<p class="err">${esc(st.error)}</p>` : ''}
      <div class="actions"><button class="btn primary" data-sync="now">${icon('refresh')}Sync now</button><button class="btn" data-sync="stop">Stop syncing here</button></div>`
    : `<div class="actions"><button class="btn primary" data-sync="new">${icon('add')}Turn on sync</button></div>
      <form class="form sync-join" id="syncjoin"><div class="field"><label for="sj">Already have a code from the TV or another browser?</label>
        <div class="two"><input type="text" id="sj" placeholder="K7QM-2XRA" autocomplete="off" spellcheck="false" maxlength="12"><button class="btn">Use code</button></div></div><p class="err" id="sjerr" hidden></p></form>`}
    <h3 style="margin:22px 0 6px">Backup file</h3>
    <p class="muted small">Keep everything in a file, and read it back in on any browser.</p>
    <div class="actions"><button class="btn" data-sync="export">Download backup file</button><label class="btn">Restore from file<input type="file" accept=".json,application/json" id="syncfile" hidden></label></div>
    <p class="muted small" id="syncmsg"></p>`;
  const msg = (t, bad) => { const m = $('#syncmsg'); m.textContent = t; m.className = bad ? 'err' : 'muted small'; };
  const btn = (k) => $(`[data-sync=${k}]`, box);
  if (btn('now')) btn('now').onclick = async () => { btn('now').disabled = true; try { await Sync.run(); toast('Synced'); } catch (e) { toast(e.message); } drawSyncBox(); };
  if (btn('stop')) btn('stop').onclick = () => { Sync.stop(); drawSyncBox(); toast('Sync is off in this browser. Everything stays here.'); };
  if (btn('new')) btn('new').onclick = async () => { btn('new').disabled = true; try { await Sync.start(''); toast('Sync is on'); } catch (e) { toast(e.message); } drawSyncBox(); };
  const join = $('#syncjoin');
  if (join) join.onsubmit = async (e) => {
    e.preventDefault();
    const b = $('button', join); b.disabled = true; b.textContent = 'Checking…';
    try { await Sync.start($('#sj').value, { mustExist: true }); toast('Synced. Everything from that code is here now.'); drawSyncBox(); }
    catch (err) { const el = $('#sjerr'); el.textContent = err.message; el.hidden = false; b.disabled = false; b.textContent = 'Use code'; }
  };
  btn('export').onclick = () => Sync.exportFile();
  $('#syncfile').onchange = async (e) => {
    const file = e.target.files[0];
    if (!file) return;
    try { const n = Sync.importFile(await file.text()); msg(`Restored.${n > 0 ? ` ${n} profile${n > 1 ? 's' : ''} added.` : ''}`); if (n > 0 && profiles.length === n) Sync.onProfiles(); }
    catch (err) { msg(err instanceof SyntaxError ? 'That file isn\'t a Lodestar backup.' : err.message, true); }
    e.target.value = '';
  };
}

const MODELS = ['MAG250', 'MAG254', 'MAG256', 'MAG322', 'MAG324', 'MAG349', 'MAG351', 'MAG424', 'MAG520', 'AuraHD'];
function viewProfile(id) {
  const isNew = id === 'new';
  const p = isNew ? { id: uid(), name: '', portalUrl: '', mac: '00:1A:79:', stbModel: 'MAG250', timezone: Intl.DateTimeFormat().resolvedOptions().timeZone, language: 'en' } : profiles.find((x) => x.id === id);
  if (!p) { location.hash = '#/settings'; return; }
  const first = !profiles.length;
  const f = (k, label, extra = {}) => `<div class="field"><label for="f-${k}">${label}</label><input type="${extra.type || 'text'}" id="f-${k}" name="${k}" value="${esc(p[k] || '')}" placeholder="${esc(extra.ph || '')}" autocomplete="${extra.ac || 'off'}"${extra.list ? ` list="${extra.list}"` : ''} spellcheck="false">${extra.hint ? `<div class="hint">${extra.hint}</div>` : ''}</div>`;
  const dl = (id, vals) => `<datalist id="${id}">${vals.map((v) => `<option value="${esc(v)}">`).join('')}</datalist>`;
  const form = `<form class="form" id="pform">
      ${f('name', 'Profile name', { ph: 'My provider' })}
      ${f('portalUrl', 'Portal URL', { ph: 'http://example.com:8080/c/', type: 'url', list: 'dl-urls', hint: typed.urls.length ? 'Portals you used before are suggested as you type.' : '' })}
      ${f('mac', 'MAC address', { ph: '00:1A:79:12:34:56', list: 'dl-macs', hint: 'The MAC your provider registered. Colons are optional.' })}
      ${dl('dl-urls', typed.urls)}${dl('dl-macs', typed.macs)}
      <details class="adv"><summary>STB settings (only if your provider needs them)</summary><div class="form">
        <div class="two"><div class="field"><label for="f-stbModel">STB model</label><select id="f-stbModel" name="stbModel">${MODELS.map((m) => `<option${(p.stbModel || 'MAG250') === m ? ' selected' : ''}>${m}</option>`).join('')}</select></div>
        ${f('timezone', 'Time zone', { ph: 'Europe/London' })}</div>
        <div class="two">${f('login', 'Portal login', { ac: 'username' })}${f('password', 'Portal password', { type: 'password', ac: 'current-password' })}</div>
        <div class="two">${f('serial', 'Serial number', { ph: 'auto' })}${f('signature', 'Signature', { ph: 'auto' })}</div>
        <div class="two">${f('deviceId', 'Device ID', { ph: 'auto' })}${f('deviceId2', 'Device ID 2', { ph: 'same as device ID' })}</div>
        ${f('userAgent', 'User agent', { ph: 'auto' })}
        <div class="two">${f('language', 'Language', { ph: 'en' })}${f('hwVersion', 'Hardware version', { ph: '1.7-BD-00' })}</div>
        <div class="two">${f('imageVersion', 'Image version', { ph: '218' })}${f('firmware', 'Firmware string', { ph: 'MAG default' })}</div>
      </div></details>
      <p class="err" id="perr" hidden></p>
      <div class="actions">
        <button class="btn primary" type="submit">${isNew ? 'Connect' : 'Save and connect'}</button>
        ${!first ? `<a class="btn" href="#/settings">Cancel</a>` : ''}
        ${!isNew ? `<button class="btn danger" type="button" data-del>${icon('trash')}Delete</button>` : ''}
      </div>
    </form>`;
  view().innerHTML = first ? `<div class="welcome"><div class="welcome-card">
      <div class="welcome-logo">${star()}<span class="wordmark">Lode<b>star</b></span></div>
      <p>Enter your provider's portal address and the MAC address they registered. You can add more profiles later in Settings.</p>${form}
      <form class="form sync-join" id="welcomejoin" style="margin-top:22px"><div class="field"><label for="wj">Or bring everything over from Lodestar on your TV or another browser with its sync code</label>
        <div class="two"><input type="text" id="wj" placeholder="K7QM-2XRA" autocomplete="off" spellcheck="false" maxlength="12"><button class="btn">Restore</button></div></div><p class="err" id="wjerr" hidden></p></form></div></div>`
    : `<div class="settings"><div class="box"><h2>${isNew ? 'Add a profile' : 'Edit profile'}</h2>${form}</div></div>`;
  const wj = $('#welcomejoin');
  if (wj) wj.onsubmit = async (e) => {
    e.preventDefault();
    const b = $('button', wj); b.disabled = true; b.textContent = 'Restoring…';
    try { await Sync.start($('#wj').value, { mustExist: true }); if (!profiles.length) throw new Error('That code has no portal profiles yet. Enter yours above.'); }
    catch (err) { const el = $('#wjerr'); el.textContent = err.message; el.hidden = false; b.disabled = false; b.textContent = 'Restore'; }
  };
  const updateDefaults = async () => {
    const mac = $('#f-mac').value, model = $('#f-stbModel').value;
    if (mac.replace(/[^0-9a-f]/gi, '').length !== 12) return;
    try {
      const d = await api(`defaults?mac=${encodeURIComponent(mac)}&model=${encodeURIComponent(model)}`, { profile: null });
      $('#f-serial').placeholder = d.serial; $('#f-deviceId').placeholder = d.deviceId; $('#f-userAgent').placeholder = d.userAgent;
    } catch {}
  };
  $('#f-mac').onchange = updateDefaults; $('#f-stbModel').onchange = updateDefaults; updateDefaults();
  const del = $('[data-del]');
  if (del) del.onclick = () => {
    if (del.dataset.sure) {
      profiles = profiles.filter((x) => x.id !== p.id);
      if (activeId === p.id) { activeId = profiles[0] && profiles[0].id; resetProfileState(); }
      saveProfiles();
      location.hash = profiles.length ? '#/settings' : '#/profile/new';
      if (profiles.length) connect();
    } else { del.dataset.sure = 1; del.innerHTML = `${icon('trash')}Press again to delete`; }
  };
  $('#pform').onsubmit = async (e) => {
    e.preventDefault();
    const data = Object.fromEntries(new FormData(e.target).entries());
    const np = { ...p, ...Object.fromEntries(Object.entries(data).map(([k, v]) => [k, String(v).trim()])) };
    np.mac = normalizeMac(np.mac);
    if (!np.portalUrl) return showErr('Enter the portal URL.');
    if (!/^([0-9A-F]{2}:){5}[0-9A-F]{2}$/.test(np.mac)) return showErr('The MAC address should look like 00:1A:79:12:34:56.');
    if (!np.name) { try { np.name = new URL(/^https?:/.test(np.portalUrl) ? np.portalUrl : 'http://' + np.portalUrl).hostname; } catch { np.name = 'Portal'; } }
    const btn = $('button[type=submit]', e.target);
    btn.disabled = true; btn.textContent = 'Connecting…';
    try {
      const r = await api('connect', { method: 'POST', profile: np });
      const i = profiles.findIndex((x) => x.id === np.id);
      if (i >= 0) profiles[i] = np; else profiles.push(np);
      activeId = np.id;
      remember(np);
      saveProfiles();
      resetProfileState();
      S.account = r.account;
      $('#topbar').hidden = false;
      location.hash = '#/live';
    } catch (err) { showErr(err.message); btn.disabled = false; btn.textContent = isNew ? 'Connect' : 'Save and connect'; }
  };
  function showErr(m) { const el = $('#perr'); el.textContent = m; el.hidden = false; }
}
function normalizeMac(s) {
  const hex = String(s || '').replace(/[^0-9a-z]/gi, '').toUpperCase();
  return /^[0-9A-F]{12}$/.test(hex) ? hex.match(/../g).join(':') : String(s || '').trim().toUpperCase();
}
function switchProfile(id) {
  activeId = id; saveProfiles(); resetProfileState();
  connect().then(() => { location.hash = '#/live'; });
}

// ================================================================ connecting / password
async function connect() {
  const p = active();
  if (!p) { location.hash = '#/profile/new'; return route(); }
  $('#topbar').hidden = true;
  view().innerHTML = `<div class="connecting"><div><div class="dial">${star()}</div><h2 style="margin:0 0 6px">Connecting to ${esc(p.name || 'your portal')}</h2><div class="muted">${esc(p.portalUrl)}</div></div></div>`;
  try {
    const r = await api('connect', { method: 'POST' });
    S.account = r.account;
    $('#topbar').hidden = false;
    loadLive().catch(() => {});
    NextUp.follow();
    return true;
  } catch (e) {
    view().innerHTML = `<div class="connecting"><div style="max-width:620px">
      <div class="dial" style="opacity:.5">${star()}</div>
      <h2 style="margin:0 0 10px">Couldn't connect</h2><p class="err" style="text-align:left">${esc(e.message)}</p>
      <div class="actions" style="justify-content:center;margin-top:20px">
        <button class="btn primary" data-retry>${icon('refresh')}Try again</button>
        <a class="btn" href="#/profile/${p.id}">${icon('edit')}Edit profile</a>
        ${profiles.length > 1 ? '<a class="btn" href="#/settings">Other profiles</a>' : ''}
      </div></div></div>`;
    $('[data-retry]').onclick = () => connect().then((ok) => ok && route());
    return false;
  }
}

function showPassword() {
  $('#topbar').hidden = true;
  Player.close();
  view().innerHTML = `<div class="welcome"><div class="welcome-card">
    <div class="welcome-logo">${star()}<span class="wordmark">Lode<b>star</b></span></div>
    <p>This Lodestar server is protected. Enter its password.</p>
    <form class="form" id="pwform" method="post" action="#"><input type="text" name="username" value="Lodestar" autocomplete="username" hidden><input type="password" id="pw" name="password" placeholder="Password" autocomplete="current-password"><p class="err" id="pwerr" hidden></p><button class="btn primary">Unlock</button></form></div></div>`;
  setTimeout(() => $('#pw').focus(), 50);
  $('#pwform').onsubmit = async (e) => {
    e.preventDefault();
    try { await api('auth', { method: 'POST', body: { password: $('#pw').value }, profile: null }); boot(); }
    catch (err) { const el = $('#pwerr'); el.textContent = err.message; el.hidden = false; }
  };
}

// ================================================================ playback engines
// hls.js for HLS, mpegts.js for live MPEG-TS, the browser itself for MP4 and the rest.
const Engine = {
  create(video, info, { muted = false, startAt = 0, onFatal = () => {}, onTracks = () => {} } = {}) {
    let hls = null, ts = null, dead = false;
    video.muted = muted;
    const fail = (why) => { if (!dead) { dead = true; onFatal(why); } };
    const useHls = (src) => {
      if (window.Hls && Hls.isSupported()) {
        hls = new Hls({ enableWorker: true, lowLatencyMode: false, startPosition: startAt || -1, maxBufferLength: 30 });
        hls.on(Hls.Events.ERROR, (_, d) => {
          if (!d.fatal) return;
          if (d.type === Hls.ErrorTypes.MEDIA_ERROR && !hls._recovered) { hls._recovered = true; hls.recoverMediaError(); return; }
          fail(d.details || 'stream error');
        });
        hls.on(Hls.Events.MANIFEST_PARSED, onTracks);
        hls.on(Hls.Events.AUDIO_TRACKS_UPDATED, onTracks);
        hls.on(Hls.Events.SUBTITLE_TRACKS_UPDATED, onTracks);
        hls.loadSource(src);
        hls.attachMedia(video);
      } else if (video.canPlayType('application/vnd.apple.mpegurl')) {
        video.src = src;
        if (startAt) video.addEventListener('loadedmetadata', () => { video.currentTime = startAt; }, { once: true });
      } else fail('This browser can\'t play HLS');
    };
    if (info.type === 'hls') useHls(info.src);
    else if (info.type === 'ts') {
      if (window.mpegts && mpegts.isSupported()) {
        ts = mpegts.createPlayer({ type: 'mpegts', isLive: !!info.live, url: new URL(info.src, location.href).href },
          { enableWorker: true, lazyLoad: false, liveBufferLatencyChasing: true, liveBufferLatencyMaxLatency: 6, liveBufferLatencyMinRemain: 1.5, autoCleanupSourceBuffer: true });
        // MSE can't decode some broadcast audio (MPEG-1 Layer II, AC-3): switch to the server's repackaged HLS (AAC).
        const toHls = (why) => {
          if (!info.hlsSrc || hls) return fail(why);
          try { ts.pause(); ts.unload(); ts.detachMediaElement(); ts.destroy(); } catch {}
          ts = null;
          video.removeAttribute('src');
          useHls(info.hlsSrc);
        };
        ts.on(mpegts.Events.ERROR, (type, detail) => toHls(`${type}: ${detail}`));
        video.addEventListener('error', () => { if (ts) toHls('media error'); }, { once: true });
        ts.attachMediaElement(video);
        ts.load();
      } else if (info.hlsSrc) useHls(info.hlsSrc);
      else fail('This browser can\'t play this stream');
    } else {
      video.src = info.src;
      if (startAt) video.addEventListener('loadedmetadata', () => { video.currentTime = startAt; }, { once: true });
      video.addEventListener('loadedmetadata', onTracks, { once: true });
    }
    const onErr = () => {
      if (hls || ts) return;
      // MKV with AC3 audio and the like: fall back to the server's repackaged HLS.
      if (info.hlsSrc && !this._triedHls) { this._triedHls = true; const t = video.currentTime || startAt; video.removeAttribute('src'); useHls(info.hlsSrc); if (t) startAt = t; return; }
      fail(video.error ? `media error ${video.error.code}` : 'error');
    };
    video.addEventListener('error', onErr);
    const p = video.play();
    if (p && p.catch) p.catch((e) => { if (e && e.name === 'NotAllowedError' && !muted) { video.muted = true; video.play().catch(() => {}); toast('Press the speaker button for sound'); } });
    return {
      get hls() { return hls; },
      audioTracks() {
        if (hls) return hls.audioTracks.map((t, i) => ({ id: i, label: t.name || t.lang || `Track ${i + 1}`, on: hls.audioTrack === i }));
        if (video.audioTracks && video.audioTracks.length > 1) return [...video.audioTracks].map((t, i) => ({ id: i, label: t.label || t.language || `Track ${i + 1}`, on: t.enabled }));
        return [];
      },
      setAudio(i) { if (hls) hls.audioTrack = i; else if (video.audioTracks) [...video.audioTracks].forEach((t, k) => { t.enabled = k === i; }); },
      subTracks() {
        if (hls) return hls.subtitleTracks.map((t, i) => ({ id: i, label: t.name || t.lang || `Subtitles ${i + 1}`, on: hls.subtitleTrack === i }));
        return [...video.textTracks].filter((t) => t.kind === 'subtitles' || t.kind === 'captions').map((t, i) => ({ id: i, label: t.label || t.language || `Subtitles ${i + 1}`, on: t.mode === 'showing' }));
      },
      setSub(i) {
        if (hls) { hls.subtitleTrack = i; hls.subtitleDisplay = i >= 0; return; }
        [...video.textTracks].filter((t) => t.kind === 'subtitles' || t.kind === 'captions').forEach((t, k) => { t.mode = k === i ? 'showing' : 'disabled'; });
      },
      destroy() {
        dead = true;
        video.removeEventListener('error', onErr);
        if (hls) { try { hls.destroy(); } catch {} }
        if (ts) { try { ts.pause(); ts.unload(); ts.detachMediaElement(); ts.destroy(); } catch {} }
        video.removeAttribute('src');
        try { video.load(); } catch {}
      },
    };
  },
};

// ================================================================ player
const Player = {
  ctx: null, engine: null, info: null, retries: 0, hideTimer: 0, saveTimer: 0, keepTimer: 0, casting: false, upNextTimer: 0,

  get open() { return !$('#player').hidden; },
  video() { return $('#video'); },

  openLive(ch, list) {
    if (!ch) return;
    this.start({ kind: 'live', ch, list: list && list.length ? list : [ch], title: ch.name, sub: `Channel ${ch.number}`, poster: ch.logo });
  },
  openVod({ item, seasons, si, ei, resumeAt }) {
    const ctx = { kind: 'vod', item, seasons, si, ei, resumeAt: resumeAt || 0, title: item.name, poster: item.poster };
    if (seasons) {
      const s = seasons[si], ep = s.episodes[ei];
      ctx.season = s; ctx.ep = ep; ctx.sub = `${s.name} · Episode ${ep.n}`;
      ctx.key = `e:${item.id}:${s.id}:${ep.n}`;
    } else { ctx.key = `m:${item.id}`; ctx.sub = [item.year, item.duration].filter(Boolean).join(' · '); }
    this.start(ctx);
  },

  async start(ctx, { retry } = {}) {
    Preview.stop();
    this.stopLocal();
    this.hideUpNext();
    $('#p-dialog').hidden = true;
    $('#p-menu').hidden = true;
    if (!retry) this.retries = 0;
    this.ctx = ctx;
    const el = $('#player');
    if (el.hidden) { el.hidden = false; document.body.style.overflow = 'hidden'; history.pushState({ player: 1 }, ''); }
    $('#p-title').textContent = ctx.title;
    $('#p-sub').textContent = ctx.sub || '';
    $('#p-res').hidden = true;
    this.drawButtons();
    this.spin(true);
    this.wake();
    if (ctx.kind === 'live') recent.add(ctx.ch.id);
    let info;
    try {
      info = await api('play', { method: 'POST', body: ctx.kind === 'live' ? { kind: 'live', cmd: ctx.ch.cmd } : { kind: 'vod', cmd: ctx.ep ? ctx.ep.cmd : ctx.item.cmd, episode: ctx.ep && ctx.ep.series ? ctx.ep.series : undefined } });
    } catch (e) { if (this.ctx === ctx) this.failed(e.message); return; }
    if (this.ctx !== ctx) return;
    this.info = info;
    if (Cast.connected) return this.castCurrent(ctx.resumeAt);
    this.playLocal(info, ctx.resumeAt);
  },

  playLocal(info, startAt) {
    const v = this.video();
    this.casting = false;
    $('#cast-art').hidden = true;
    v.hidden = false;
    this.engine = Engine.create(v, info, {
      startAt: info.live ? 0 : startAt,
      onFatal: (why) => this.onError(why),
      onTracks: () => this.drawButtons(),
    });
    clearInterval(this.keepTimer);
    this.keepTimer = setInterval(() => api('keepalive').catch(() => {}), 120e3);
  },

  stopLocal() {
    if (this.engine) { this.engine.destroy(); this.engine = null; }
    clearInterval(this.keepTimer);
  },

  onError(why) {
    const ctx = this.ctx;
    if (!ctx) return;
    this.saveProgress();
    if (this.retries < 3) {
      this.retries++;
      const at = this.video().currentTime || ctx.resumeAt;
      setTimeout(() => { if (this.ctx === ctx) { ctx.resumeAt = at; this.start(ctx, { retry: true }); } }, 1200 * this.retries);
      return;
    }
    this.failed(`The stream didn't load (${why}).`);
  },

  failed(msg) {
    this.spin(false);
    const d = $('#p-dialog');
    d.innerHTML = `<h3>Couldn't play this</h3><p>${esc(msg)}</p><div class="actions"><button class="btn primary" data-a="again">${icon('refresh')}Try again</button><button class="btn" data-a="close">Close player</button></div>`;
    d.hidden = false;
    $('[data-a=again]', d).onclick = () => this.start(this.ctx);
    $('[data-a=close]', d).onclick = () => this.close();
    $('[data-a=again]', d).focus();
  },

  close(fromPop) {
    if ($('#player').hidden) return;
    this.saveProgress();
    if (this.casting) Cast.stop();
    this.stopLocal();
    this.hideUpNext();
    this.ctx = null;
    this.casting = false;
    $('#player').hidden = true;
    $('#p-channels').hidden = true;
    document.body.style.overflow = '';
    if (document.fullscreenElement) document.exitFullscreen().catch(() => {});
    if (!fromPop && history.state && history.state.player) history.back();
    NextUp.follow();
    // Refresh the page underneath (progress, recents).
    if (/#\/(details|live|movies|series)/.test(location.hash)) route();
  },

  // ---- casting
  async castCurrent(startAt) {
    const ctx = this.ctx, info = this.info;
    this.stopLocal();
    this.casting = true;
    this.keepTimer = setInterval(() => api('keepalive').catch(() => {}), 120e3);
    this.wake();
    this.video().hidden = true;
    $('#cast-art').hidden = false;
    $('#cast-device').textContent = Cast.deviceName();
    const img = $('#cast-art-img');
    img.src = ctx.poster || 'icon.svg';
    img.onerror = () => { img.onerror = null; img.src = 'icon.svg'; };
    this.drawButtons();
    try {
      await Cast.load(info, { title: ctx.title, sub: ctx.sub, poster: ctx.poster, live: ctx.kind === 'live' }, startAt || 0, () => this.casting && this.info === info);
      if (this.info === info) this.spin(false);
    } catch (e) {
      if (!this.casting || this.info !== info) return;
      this.spin(false);
      this.failed(`The Chromecast couldn't load it: ${e.message || e}`);
    }
  },
  onCastConnected() {
    if (this.open && this.ctx && !this.casting && this.info) {
      const t = this.video().currentTime || 0;
      this.spin(true);
      this.castCurrent(this.ctx.kind === 'live' ? 0 : t);
      return;
    }
    // Rejoined after a page reload: leave what the TV is showing alone.
    if (this.open || Cast.resumed) return;
    // Connected from the Live TV page: the channel in the preview is what should be on the TV.
    if ($('#chpanel') && S.liveSel) this.openLive(S.liveSel, S.liveList);
    else toast(`Connected to ${Cast.deviceName()}. Choose something to play.`, 5000);
  },
  onCastDisconnected(lastTime) {
    if (this.open && this.casting && this.info) {
      this.casting = false;
      Cast.release();
      toast('Casting stopped. Playing here.');
      this.playLocal(this.info, this.ctx.kind === 'live' ? 0 : lastTime);
      this.drawButtons();
    }
  },
  onCastEnded() { if (this.casting && this.ctx && this.ctx.kind === 'vod') this.onEnded(); },

  // ---- time / state abstraction over local and cast
  get time() { return this.casting ? Cast.time() : this.video().currentTime; },
  get duration() { return this.casting ? Cast.duration() : this.video().duration; },
  get paused() { return this.casting ? Cast.paused() : this.video().paused; },
  togglePlay() {
    if (this.casting) return Cast.playPause();
    const v = this.video();
    if (v.paused) v.play().catch(() => {}); else v.pause();
  },
  seekTo(t) {
    const d = this.duration;
    if (!isFinite(d) || !d) return;
    t = Math.max(0, Math.min(d - 1, t));
    if (this.casting) Cast.seek(t); else this.video().currentTime = t;
    this.updateTime();
  },
  seekBy(s) { this.seekTo(this.time + s); this.wake(); },

  zap(dir) {
    const c = this.ctx;
    if (!c || c.kind !== 'live') return;
    const i = c.list.findIndex((x) => x.id === c.ch.id);
    const n = c.list[(i + dir + c.list.length) % c.list.length];
    this.openLive(n, c.list);
  },

  drawButtons() {
    const c = this.ctx;
    if (!c) return;
    const live = c.kind === 'live';
    const b = (act, ic, tip, extra = '') => `<button class="pbtn${extra}" data-act="${act}" data-tip="${tip}" aria-label="${tip}">${icon(ic)}${act === 'back10' ? '<span class="n">10</span>' : act === 'fwd30' ? '<span class="n">30</span>' : ''}</button>`;
    const audio = this.engine ? this.engine.audioTracks() : [];
    const subs = this.engine ? this.engine.subTracks() : [];
    const fav = live && favs.has('ch', c.ch.id);
    $('#p-scrub').hidden = live;
    $('#p-buttons').innerHTML = live
      ? [b('list', 'list', 'Channels'), b('prev', 'up', 'Previous channel'), b('play', this.paused ? 'play' : 'pause', 'Play / pause', ' big'), b('next', 'down', 'Next channel'),
        b('fav', fav ? 'heart' : 'heartOutline', fav ? 'Remove favourite' : 'Favourite', fav ? ' on' : ''),
        audio.length > 1 ? b('audio', 'audio', `Audio (${audio.length})`) : '', subs.length ? b('subs', 'subs', 'Subtitles') : '',
        this.casting ? '' : b('full', 'fullscreen', 'Full screen')].join('')
      : [b('restart', 'restart', 'Start over'), b('back10', 'back10', 'Back 10 seconds'), b('play', this.paused ? 'play' : 'pause', 'Play / pause', ' big'), b('fwd30', 'fwd30', 'Forward 30 seconds'),
        audio.length > 1 ? b('audio', 'audio', `Audio (${audio.length})`) : '', subs.length ? b('subs', 'subs', 'Subtitles') : '',
        c.seasons ? b('nextep', 'down', 'Next episode') : '', this.casting ? '' : b('full', 'fullscreen', 'Full screen')].join('');
    $('.p-top [data-act=close]').innerHTML = icon('close');
  },

  updateTime() {
    if (!this.ctx || this.ctx.kind === 'live') return;
    const d = this.duration, t = this.time;
    if (!this.scrubbing) $('#p-seek').value = d ? Math.round(t / d * 1000) : 0;
    $('#p-cur').textContent = fmtDur(t);
    $('#p-dur').textContent = isFinite(d) ? fmtDur(d) : '--:--';
    const pb = $('#p-buttons [data-act=play]');
    if (pb) pb.innerHTML = icon(this.paused ? 'play' : 'pause');
  },

  saveProgress() {
    const c = this.ctx;
    if (!c || c.kind !== 'vod') return;
    const t = this.time, d = this.duration;
    if (!isFinite(d) || !d || t < 5) return;
    const entry = { item: c.item, pos: t, dur: d, watched: t / d > 0.92, cmd: c.ep ? c.ep.cmd : c.item.cmd };
    if (c.season) { entry.season = { id: c.season.id, name: c.season.name }; entry.ep = { n: c.ep.n }; if (c.ep.series) entry.episode = c.ep.series; }
    progress.set(c.key, entry);
    if (entry.watched && c.seasons) NextUp.learn(c.item, c.seasons, false);
    if (entry.watched && !c.season && watchlist.has(c.item)) { watchlist.toggle(c.item); }
  },

  onEnded() {
    const c = this.ctx;
    if (!c || c.kind !== 'vod') return;
    this.saveProgress();
    if (!c.seasons) { this.close(); return; }
    const nx = this.nextIndex();
    if (!nx) { toast('That was the last episode.'); this.close(); return; }
    this.showUpNext(nx);
  },
  nextIndex() {
    const c = this.ctx;
    return episodeAfter(c.seasons, c.si, c.ei);
  },
  showUpNext(nx) {
    const c = this.ctx;
    const s = c.seasons[nx.si], ep = s.episodes[nx.ei];
    const box = document.createElement('div');
    box.className = 'upnext';
    box.innerHTML = `<div class="muted small">Up next</div><div style="font-weight:700;font-size:18px">${esc(s.name)} · Episode ${ep.n}</div><div class="bar"><i></i></div>
      <div class="actions"><button class="btn primary small" data-a="now">${icon('play')}Play now</button><button class="btn small" data-a="cancel">Cancel</button></div>`;
    $('#player').appendChild(box);
    const go = () => { this.hideUpNext(); this.openVod({ item: c.item, seasons: c.seasons, si: nx.si, ei: nx.ei, resumeAt: 0 }); };
    $('[data-a=now]', box).onclick = go;
    $('[data-a=cancel]', box).onclick = () => this.hideUpNext();
    $('[data-a=now]', box).focus();
    requestAnimationFrame(() => { const i = $('.bar i', box); i.style.transition = 'width 10s linear'; i.style.width = '100%'; });
    this.upNextTimer = setTimeout(go, 10000);
  },
  hideUpNext() { clearTimeout(this.upNextTimer); $$('#player .upnext').forEach((x) => x.remove()); },

  menu(kind) {
    const m = $('#p-menu');
    if (!m.hidden && m.dataset.kind === kind) { m.hidden = true; return; }
    const tracks = kind === 'audio' ? this.engine.audioTracks() : this.engine.subTracks();
    m.dataset.kind = kind;
    m.innerHTML = `<h3>${kind === 'audio' ? 'Audio' : 'Subtitles'}</h3>${kind === 'subs' ? `<button data-t="-1" class="${tracks.some((t) => t.on) ? '' : 'on'}">Off</button>` : ''}${tracks.map((t) => `<button data-t="${t.id}" class="${t.on ? 'on' : ''}">${esc(t.label)}</button>`).join('')}`;
    m.hidden = false;
    $$('button', m).forEach((b) => b.onclick = () => { const i = Number(b.dataset.t); if (kind === 'audio') this.engine.setAudio(i); else this.engine.setSub(i); m.hidden = true; });
    $('button', m).focus();
  },

  channelList() {
    const box = $('#p-channels');
    if (!box.hidden) { box.hidden = true; return; }
    const c = this.ctx;
    box.innerHTML = `<div class="label">Channels</div>` + c.list.slice(0, 400).map((x, i) => `<button class="row${x.id === c.ch.id ? ' on' : ''}" data-i="${i}"><span class="num">${x.number}</span>${logoHtml(x)}<span class="meta"><div class="name">${esc(x.name)}</div></span></button>`).join('');
    box.hidden = false;
    $$('.row', box).forEach((r) => r.onclick = () => { box.hidden = true; this.openLive(c.list[Number(r.dataset.i)], c.list); });
    const on = $('.row.on', box);
    if (on) { on.scrollIntoView({ block: 'center' }); on.focus(); }
  },

  spin(on) { $('#p-spinner').classList.toggle('on', on); },
  wake() {
    const el = $('#player');
    el.classList.remove('idle');
    clearTimeout(this.hideTimer);
    this.hideTimer = setTimeout(() => {
      if (!this.casting && !this.paused && $('#p-menu').hidden && $('#p-channels').hidden && $('#p-dialog').hidden && !this.scrubbing) el.classList.add('idle');
    }, 3500);
  },

  act(a) {
    const c = this.ctx;
    switch (a) {
      case 'close': return this.close();
      case 'play': return this.togglePlay();
      case 'back10': return this.seekBy(-10);
      case 'fwd30': return this.seekBy(30);
      case 'restart': return this.seekTo(0);
      case 'prev': return this.zap(-1);
      case 'next': return this.zap(1);
      case 'list': return this.channelList();
      case 'audio': return this.menu('audio');
      case 'subs': return this.menu('subs');
      case 'nextep': { const nx = this.nextIndex(); if (nx) { this.saveProgress(); this.openVod({ item: c.item, seasons: c.seasons, si: nx.si, ei: nx.ei }); } else toast('This is the last episode.'); return; }
      case 'fav': favs.toggle('ch', c.ch); return this.drawButtons();
      case 'full': {
        const el = $('#player');
        if (document.fullscreenElement) { document.exitFullscreen().catch(() => {}); return; }
        if (el.requestFullscreen) {
          // On phones, turn to landscape once full screen.
          el.requestFullscreen().then(() => { if (Device.phone && screen.orientation && screen.orientation.lock) screen.orientation.lock('landscape').catch(() => {}); }).catch(() => {});
        } else if (this.video().webkitEnterFullscreen) this.video().webkitEnterFullscreen(); // iPhone Safari
      }
    }
  },

  init() {
    const v = this.video();
    $('#player').addEventListener('click', (e) => {
      const b = e.target.closest('[data-act]');
      if (b) { this.act(b.dataset.act); this.wake(); return; }
      if (e.target === v || e.target.closest('.cast-art')) { if (!$('#player').classList.contains('idle')) this.togglePlay(); this.wake(); }
    });
    $('#player').addEventListener('mousemove', () => this.wake());
    $('#player').addEventListener('touchstart', () => this.wake(), { passive: true });
    v.addEventListener('waiting', () => this.spin(true));
    v.addEventListener('playing', () => { this.spin(false); this.retries = 0; this.updateTime(); this.drawButtons(); this.showRes(); });
    v.addEventListener('pause', () => { this.updateTime(); this.wake(); });
    v.addEventListener('timeupdate', () => this.updateTime());
    v.addEventListener('ended', () => { if (!this.casting) this.onEnded(); });
    const seek = $('#p-seek');
    seek.addEventListener('input', () => { this.scrubbing = true; const d = this.duration; $('#p-cur').textContent = fmtDur(seek.value / 1000 * d); });
    seek.addEventListener('change', () => { this.scrubbing = false; this.seekTo(seek.value / 1000 * this.duration); });
    this.saveTimer = setInterval(() => { if (this.open && !this.paused) this.saveProgress(); if (this.casting) this.updateTime(); }, 1000 * 5);
    setInterval(() => { if (this.open && this.casting) this.updateTime(); }, 1000);
    window.addEventListener('popstate', () => { if (this.open) this.close(true); });
    window.addEventListener('beforeunload', () => this.saveProgress());
  },
  showRes() {
    const v = this.video();
    if (!v.videoHeight) return;
    const h = v.videoHeight;
    const label = h >= 2000 ? '4K' : h >= 1400 ? '1440p' : h >= 1000 ? '1080p' : h >= 700 ? '720p' : `${h}p`;
    const r = $('#p-res');
    r.textContent = label; r.hidden = false;
    clearTimeout(this._resT);
    this._resT = setTimeout(() => { r.hidden = true; }, 4000);
  },

  key(e) {
    const k = e.key;
    const c = this.ctx;
    if (!c) return false;
    const inPanel = !$('#p-menu').hidden || !$('#p-channels').hidden || !$('#p-dialog').hidden || $('#player .upnext');
    if (k === 'Escape' || k === 'Backspace' || k === 'BrowserBack' || k === 'GoBack') {
      if (!$('#p-menu').hidden) { $('#p-menu').hidden = true; return true; }
      if (!$('#p-channels').hidden) { $('#p-channels').hidden = true; return true; }
      if ($('#player .upnext')) { this.hideUpNext(); return true; }
      if (!$('#player').classList.contains('idle') && !this.paused && document.activeElement && document.activeElement.closest('#p-buttons')) { $('#player').classList.add('idle'); document.activeElement.blur(); return true; }
      this.close(); return true;
    }
    this.wake();
    if (inPanel) return false;
    const onControl = document.activeElement && document.activeElement.closest('#player button, #player input');
    if (k === ' ' || k === 'MediaPlayPause') { this.togglePlay(); return true; }
    if (k === 'f') { this.act('full'); return true; }
    if (c.kind === 'live') {
      if (onControl && !$('#player').classList.contains('idle')) return false;
      if (k === 'ArrowUp' || k === 'ChannelUp' || k === 'PageUp') { this.zap(-1); return true; }
      if (k === 'ArrowDown' || k === 'ChannelDown' || k === 'PageDown') { this.zap(1); return true; }
      if (k === 'ArrowLeft') { this.channelList(); return true; }
      if (k === 'Enter') { $('#p-buttons [data-act=play]').focus(); return true; }
      return false;
    }
    if (onControl && !$('#player').classList.contains('idle')) return false;
    if (k === 'ArrowLeft') { this.seekBy(-10); return true; }
    if (k === 'ArrowRight') { this.seekBy(30); return true; }
    if (k === 'Enter' || k === 'ArrowUp' || k === 'ArrowDown') { $('#p-buttons [data-act=play]').focus(); return true; }
    return false;
  },
};

// ================================================================ Chromecast (Google Cast Web Sender)
const Cast = {
  ready: false, rp: null, rc: null, lastTime: 0,
  why() {
    if (!window.isSecureContext) return 'Open Lodestar over https (or on localhost) to cast';
    if (!/Chrome|CriOS|Edg/.test(navigator.userAgent)) return 'Casting works in Chrome or Edge';
    return 'Looking for the Cast service…';
  },
  base() {
    if (settings.castBase) return settings.castBase;
    if (/^(localhost|127\.|\[::1\])/.test(location.hostname) && serverStatus.lanUrls && serverStatus.lanUrls.length) return serverStatus.lanUrls[0];
    return location.origin;
  },
  init() {
    if (this.ready || !window.cast || !cast.framework) return;
    const ctx = cast.framework.CastContext.getInstance();
    ctx.setOptions({ receiverApplicationId: chrome.cast.media.DEFAULT_MEDIA_RECEIVER_APP_ID, autoJoinPolicy: chrome.cast.AutoJoinPolicy.ORIGIN_SCOPED });
    this.rp = new cast.framework.RemotePlayer();
    this.rc = new cast.framework.RemotePlayerController(this.rp);
    const E = cast.framework.RemotePlayerEventType;
    this.rc.addEventListener(E.IS_CONNECTED_CHANGED, () => {
      this.showButtons();
      if (this.rp.isConnected) Player.onCastConnected(); else Player.onCastDisconnected(this.lastTime);
    });
    this.rc.addEventListener(E.CURRENT_TIME_CHANGED, () => { if (this.rp.isConnected && this.rp.currentTime) this.lastTime = this.rp.currentTime; });
    this.rc.addEventListener(E.IS_PAUSED_CHANGED, () => Player.updateTime());
    this.rc.addEventListener(E.PLAYER_STATE_CHANGED, () => {
      const st = this.rp.playerState;
      Player.spin(st === 'BUFFERING' || st === 'LOADING');
      if (st === 'IDLE' && this.rp.isMediaLoaded === false && Player.casting && this.lastTime > 0 && Player.duration && this.lastTime > Player.duration - 15) Player.onCastEnded();
    });
    this.ready = true;
    Tv.on = null;
    this.showButtons();
    const slot = $('#cast-slot');
    slot.innerHTML = '';
    slot.appendChild(document.createElement('google-cast-launcher'));
  },
  /** Opens the list of TVs: the browser's own where it has one, Lodestar's otherwise. */
  choose() {
    if (!this.ready) return Tv.show();
    cast.framework.CastContext.getInstance().requestSession().catch(() => {}); // closed without choosing
  },
  /** Shows the Cast buttons in the player and the channel panel once casting is possible. */
  showButtons() {
    const can = this.ready || Tv.usable;
    $('#p-tv').hidden = !can;
    $('#p-tv').classList.toggle('tv-on', this.connected);
    const b = $('#chpanel [data-a=cast]');
    if (b) b.hidden = !can;
  },
  // Only Google's own Cast rejoins by itself; without it (iPhone) there is no such session to ask.
  get resumed() { return !Tv.on && this.ready && cast.framework.CastContext.getInstance().getSessionState() === cast.framework.SessionState.SESSION_RESUMED; },
  get connected() { return !!Tv.on || this.ready && !!cast.framework.CastContext.getInstance().getCurrentSession(); },
  deviceName() { if (Tv.on) return Tv.on.name; try { return cast.framework.CastContext.getInstance().getCurrentSession().getCastDevice().friendlyName; } catch { return 'your TV'; } },
  /** Ways to send this stream, best first. The next one is tried when the Chromecast turns one down. */
  ways(info, live) {
    if (settings.castMode === 'direct') return ['direct'];
    if (!serverStatus.ffmpeg) return ['asis'];
    if (live) return ['copy', 'h264'];
    return info.type === 'mp4' || info.type === 'webm' ? ['asis', 'copy'] : ['copy'];
  },
  async load(info, meta, startAt, current = () => true) {
    if (Tv.on) return Tv.load(info, meta, startAt, current);
    let last;
    this.release(info.src);
    for (const way of this.ways(info, meta.live)) {
      try { return await this.loadWay(way, info, meta, startAt, current); }
      catch (e) { last = e; console.warn(`cast (${way}): ${e.message}`); }
      if (!current() || !this.connected) return;
    }
    throw last;
  },
  async loadWay(way, info, meta, startAt, current) {
    const session = cast.framework.CastContext.getInstance().getCurrentSession();
    if (!session) throw new Error('No Cast session');
    let url, type, seg = 'ts';
    if (way === 'direct') {
      url = info.direct;
      type = info.type === 'hls' ? 'application/x-mpegURL' : info.type === 'mp4' ? 'video/mp4' : info.type === 'ts' ? 'video/mp2t' : 'video/mp4';
    } else if (way === 'asis') {
      url = new URL(info.castSrc, this.base() + '/').href;
      type = info.castType;
    } else {
      this.serving = info.src;
      const r = await api('cast', { method: 'POST', body: { src: info.src, mode: way } });
      if (!current()) return;
      url = new URL(r.src, this.base() + '/').href;
      type = 'application/x-mpegURL';
      seg = r.seg;
    }
    if (way !== 'direct' && /^(localhost|127\.)/.test(new URL(url).hostname)) throw new Error('The Chromecast can\'t reach "localhost". Set the cast address in Settings.');
    const mi = new chrome.cast.media.MediaInfo(url, type);
    mi.streamType = meta.live ? chrome.cast.media.StreamType.LIVE : chrome.cast.media.StreamType.BUFFERED;
    if (type === 'application/x-mpegURL') {
      mi.hlsSegmentFormat = seg === 'fmp4' ? chrome.cast.media.HlsSegmentFormat.FMP4 : chrome.cast.media.HlsSegmentFormat.TS;
      mi.hlsVideoSegmentFormat = seg === 'fmp4' ? chrome.cast.media.HlsVideoSegmentFormat.FMP4 : chrome.cast.media.HlsVideoSegmentFormat.MPEG2_TS;
    }
    const md = new chrome.cast.media.GenericMediaMetadata();
    md.title = meta.title;
    md.subtitle = meta.sub || '';
    if (meta.poster) md.images = [new chrome.cast.Image(meta.poster)];
    mi.metadata = md;
    const req = new chrome.cast.media.LoadRequest(mi);
    req.autoplay = true;
    if (!meta.live && startAt) req.currentTime = startAt;
    this.lastTime = startAt || 0;
    const err = await session.loadMedia(req);
    if (err) throw new Error(typeof err === 'string' ? err : (err.description || err.code || 'load failed'));
    await this.waitPlaying(session, current, /^\/cast\/([^/]+)/.exec(new URL(url).pathname));
  },
  /** "Loaded" only means the TV took the address. This waits until it plays, or says why it doesn't. */
  async waitPlaying(session, current, tok) {
    for (let i = 0; i < 50; i++) {
      await new Promise((r) => setTimeout(r, 500));
      if (!current() || !this.connected) return;
      const m = session.getMediaSession();
      if (m && (m.playerState === 'PLAYING' || m.playerState === 'PAUSED')) return;
      if (!m || (m.playerState === 'IDLE' && m.idleReason)) { if (i > 2) break; }
    }
    if (tok) {
      const r = await api(`castseen?tok=${tok[1]}`).catch(() => null);
      if (r && !r.seen) throw new Error(`it never asked ${this.base()} for the video`);
    }
    throw new Error('it fetched the video but couldn\'t play it');
  },
  /** Ends the server's side of the last cast, so it stops using the provider's connection. */
  release(except) {
    if (this.serving && this.serving !== except) { api('cast', { method: 'POST', body: { src: this.serving, stop: true } }).catch(() => {}); this.serving = ''; }
  },
  stop() { if (Tv.on) return; this.release(); try { this.rc && this.rp.isMediaLoaded && this.rc.stop(); } catch {} },
  playPause() { if (Tv.on) return Tv.playPause(); this.rc && this.rc.playOrPause(); },
  seek(t) { if (Tv.on) return Tv.control('seek', t); if (!this.rc) return; this.rp.currentTime = t; this.rc.seek(); },
  time() { if (Tv.on) return Tv.time(); return this.rp ? this.rp.currentTime : 0; },
  duration() { if (Tv.on) return (Tv.now && Tv.now.duration) || 0; return this.rp ? this.rp.duration : 0; },
  paused() { if (Tv.on) return !!Tv.now && Tv.now.state === 'paused'; return this.rp ? this.rp.isPaused : true; },
};
window.Cast = Cast;

// Google's Cast button doesn't exist on iPhones (or in Firefox and Safari). There, Lodestar's server starts the
// cast on a TV in its own network, and this page is the remote. Closing the player leaves the TV playing.
const Tv = {
  devices: [], now: null, on: null, heardAt: 0, loading: false, sheet: null,
  get usable() { return !Cast.ready && (this.devices.length > 0 || !!this.on); },
  async refresh(scan = false) {
    try { const r = await api(`tv${scan ? '?scan=1' : ''}`); this.devices = r.devices; this.heard(r.now); } catch {}
    this.draw();
  },
  heard(now) {
    this.now = now; this.heardAt = Date.now();
    if (Cast.ready || this.loading) return;
    // Already playing, started here before a reload or from another phone.
    if (now && now.state !== 'error' && now.state !== 'ended') { if (!this.on || this.on.id !== now.device) { this.on = { id: now.device, name: now.deviceName }; this.draw(); } }
    const mine = Player.open && Player.casting && Player.info;
    if (!mine) { if (!now && this.on) { this.on = null; this.draw(); } return; }
    if (!now) { const t = this.last || 0; this.on = null; this.draw(); return Player.onCastDisconnected(t); }
    if (now.src !== Player.info.src) { Player.close(); return toast(`${now.deviceName} is now showing ${now.title}`); }
    if (now.time) this.last = now.time;
    Player.spin(now.state === 'buffering' || now.state === 'starting');
    const pb = $('#p-buttons [data-act=play]');
    if (pb) pb.innerHTML = icon(now.state === 'paused' ? 'play' : 'pause');
    if (now.state === 'error' && $('#p-dialog').hidden) Player.failed(now.error);
    if (now.state === 'ended' && !this.ended) { this.ended = true; Player.onCastEnded(); }
  },
  time() { const n = this.now; return n ? n.time + (n.state === 'playing' ? (Date.now() - this.heardAt) / 1000 : 0) : 0; },
  async load(info, meta, startAt, current) {
    this.loading = true; this.ended = false; this.last = startAt || 0;
    try {
      let { now } = await api('tv/play', { method: 'POST', body: { device: this.on.id, src: info.src, title: meta.title, sub: meta.sub, poster: meta.poster, startAt } });
      for (let i = 0; i < 180; i++) {
        if (!current()) return;
        this.now = now; this.heardAt = Date.now();
        if (!now || now.src !== info.src) throw new Error('Something else was started on the TV');
        if (now.state === 'error') throw new Error(now.error);
        if (now.state !== 'starting') return;
        await sleep(700);
        now = (await api('tv/now')).now;
      }
      throw new Error('The TV didn\'t start playing in time');
    } finally { this.loading = false; }
  },
  async control(action, value) {
    try { this.heard((await api('tv/control', { method: 'POST', body: { action, value } })).now); } catch (e) { toast(e.message); }
    Player.updateTime();
  },
  playPause() { return this.control(this.now && this.now.state === 'paused' ? 'play' : 'pause'); },
  async stop() {
    this.hide();
    this.on = null; // first, so the player doesn't take the stop for a lost TV
    await this.control('stop');
    this.draw();
    if (Player.open && Player.casting) Player.onCastDisconnected(this.last || 0);
  },
  pick(d) {
    this.hide();
    const again = Player.open && Player.casting, t = this.time();
    this.on = d;
    this.draw();
    if (again) { Player.spin(true); Player.castCurrent(Player.ctx.kind === 'live' ? 0 : t); } else Player.onCastConnected();
  },
  draw() {
    Cast.showButtons();
    if (Cast.ready) return;
    if (!this.usable) return castPlaceholder();
    $('#cast-slot').innerHTML = `<button class="icon-btn${this.on ? ' tv-on' : ''}" aria-label="Play on TV">${icon('cast')}</button>`;
    $('#cast-slot').firstChild.onclick = () => this.show();
  },
  show() {
    this.hide();
    const el = this.sheet = document.createElement('div');
    el.className = 'tv-sheet';
    const list = () => {
      const all = this.on && !this.devices.some((d) => d.id === this.on.id) ? [this.on, ...this.devices] : this.devices;
      const n = this.on && this.now && this.now.state !== 'error' && this.now.state !== 'ended' ? this.now : null;
      el.innerHTML = `<div class="tv-box" role="dialog" aria-label="Play on TV"><h3>Play on TV</h3>
        ${n ? `<p class="muted small">${esc(n.deviceName)} is playing ${esc(n.title)}</p>` : ''}
        ${all.map((d, i) => `<button class="tv-dev${this.on && this.on.id === d.id ? ' on' : ''}" data-i="${i}">${icon('cast')}<span>${esc(d.name)}<small>${esc(this.on && this.on.id === d.id ? 'Connected' : d.model || '')}</small></span></button>`).join('')}
        <div class="actions">${this.on ? '<button class="btn primary" data-stop>Stop on TV</button>' : ''}<button class="btn" data-close>Close</button></div></div>`;
      $$('[data-i]', el).forEach((b) => b.onclick = () => { const d = all[Number(b.dataset.i)]; if (this.on && this.on.id === d.id) this.hide(); else this.pick(d); });
      $('[data-close]', el).onclick = () => this.hide();
      if (this.on) $('[data-stop]', el).onclick = () => this.stop();
    };
    list();
    el.onclick = (e) => { if (e.target === el) this.hide(); };
    document.body.appendChild(el);
    this.refresh(true).then(() => { if (this.sheet === el) list(); });
  },
  hide() { if (this.sheet) { this.sheet.remove(); this.sheet = null; } },
  init() {
    $('#p-tv').innerHTML = icon('cast');
    $('#p-tv').onclick = (e) => { e.stopPropagation(); Cast.choose(); };
    const ask = () => api('tv/now').then((r) => this.heard(r.now)).catch(() => {});
    let n = 0;
    setInterval(() => { if (!this.on || this.loading || document.hidden) return; if ((Player.open && Player.casting) || ++n % 5 === 0) ask(); }, 2000);
    document.addEventListener('visibilitychange', () => { if (!document.hidden && !Cast.ready && active()) this.refresh(); });
  },
};

function castPlaceholder() {
  const slot = $('#cast-slot');
  if (Cast.ready) return;
  slot.innerHTML = `<button class="icon-btn cast-off" aria-label="Casting unavailable">${icon('cast')}</button>`;
  slot.firstChild.onclick = () => toast(Cast.why(), 4000);
}

// ================================================================ keyboard, remote and game controller
// Arrow keys move between buttons on screen (like a TV remote's D-pad), OK/Enter presses, Back/Escape goes back.
const Nav = {
  usingKeys: false,
  focusables() {
    const root = Player.open ? $('#player') : document;
    return $$('button, a[href], input, select, [tabindex="0"]', root).filter((el) => {
      if (el.disabled || el.closest('[hidden]')) return false;
      const r = el.getBoundingClientRect();
      return r.width > 0 && r.height > 0 && (Player.open || !el.closest('#player'));
    });
  },
  move(dir) {
    const cur = document.activeElement;
    const all = this.focusables();
    if (!cur || cur === document.body || !all.includes(cur)) { const f = all.find((el) => el.closest('#view')) || all[0]; f && f.focus(); return true; }
    const a = cur.getBoundingClientRect();
    const ax = a.left + a.width / 2, ay = a.top + a.height / 2;
    let best = null, bestScore = Infinity;
    for (const el of all) {
      if (el === cur) continue;
      const b = el.getBoundingClientRect();
      const bx = b.left + b.width / 2, by = b.top + b.height / 2;
      const dx = bx - ax, dy = by - ay;
      let main, cross;
      if (dir === 'left') { if (b.right > a.left + 4) continue; main = -dx; cross = Math.abs(dy); }
      else if (dir === 'right') { if (b.left < a.right - 4) continue; main = dx; cross = Math.abs(dy); }
      else if (dir === 'up') { if (b.bottom > a.top + 4) continue; main = -dy; cross = Math.abs(dx); }
      else { if (b.top < a.bottom - 4) continue; main = dy; cross = Math.abs(dx); }
      const score = main + cross * 2.5;
      if (score < bestScore) { bestScore = score; best = el; }
    }
    if (best) { best.focus({ preventScroll: true }); best.scrollIntoView({ block: 'nearest', inline: 'nearest' }); return true; }
    return false;
  },
  back() {
    if (location.hash.startsWith('#/details') || location.hash.startsWith('#/guide') || location.hash.startsWith('#/profile/')) { history.back(); return; }
    const tab = $('#tabs .tab.on');
    if (tab && document.activeElement !== tab) tab.focus();
  },
};
document.addEventListener('keydown', (e) => {
  if (['ArrowUp', 'ArrowDown', 'ArrowLeft', 'ArrowRight', 'Enter', 'Escape', 'Backspace'].includes(e.key)) Nav.usingKeys = true;
  const t = e.target;
  const typing = t && (t.tagName === 'INPUT' && !['range', 'checkbox', 'radio'].includes(t.type) || t.tagName === 'SELECT' || t.tagName === 'TEXTAREA');
  if (Player.open && !typing) { if (Player.key(e)) { e.preventDefault(); return; } }
  if (typing) {
    if (e.key === 'Escape') t.blur();
    if ((e.key === 'ArrowDown' || e.key === 'ArrowUp') && t.tagName === 'INPUT') { if (Nav.move(e.key === 'ArrowDown' ? 'down' : 'up')) e.preventDefault(); }
    return;
  }
  const dir = { ArrowUp: 'up', ArrowDown: 'down', ArrowLeft: 'left', ArrowRight: 'right' }[e.key];
  if (dir) { if (Nav.move(dir)) e.preventDefault(); return; }
  if ((e.key === 'Escape' || e.key === 'Backspace' || e.key === 'BrowserBack') && !Player.open) { e.preventDefault(); Nav.back(); }
});
document.addEventListener('mousedown', () => { Nav.usingKeys = false; });

// Game controllers: D-pad / left stick move, A presses, B goes back, Start plays/pauses.
(function gamepads() {
  const held = {};
  const key = (k) => document.activeElement && document.activeElement.dispatchEvent(new KeyboardEvent('keydown', { key: k, bubbles: true, cancelable: true }));
  const press = (name, down, fn) => {
    const now = performance.now();
    if (!down) { delete held[name]; return; }
    const h = held[name];
    if (!h) { held[name] = { at: now, next: now + 420 }; fn(); }
    else if (now >= h.next) { h.next = now + 110; fn(); }
  };
  function poll() {
    const pads = navigator.getGamepads ? [...navigator.getGamepads()].filter(Boolean) : [];
    for (const g of pads) {
      const btn = (i) => g.buttons[i] && g.buttons[i].pressed;
      const ax = g.axes[0] || 0, ay = g.axes[1] || 0;
      press('up', btn(12) || ay < -0.6, () => { Nav.usingKeys = true; key('ArrowUp'); });
      press('down', btn(13) || ay > 0.6, () => { Nav.usingKeys = true; key('ArrowDown'); });
      press('left', btn(14) || ax < -0.6, () => { Nav.usingKeys = true; key('ArrowLeft'); });
      press('right', btn(15) || ax > 0.6, () => { Nav.usingKeys = true; key('ArrowRight'); });
      press('a', btn(0), () => { const el = document.activeElement; if (el && el !== document.body) el.click(); else key('Enter'); });
      press('b', btn(1), () => key('Escape'));
      press('start', btn(9), () => key(' '));
    }
    requestAnimationFrame(poll);
  }
  window.addEventListener('gamepadconnected', () => { toast('Controller connected: use the D-pad, A to select, B to go back'); }, { once: true });
  requestAnimationFrame(poll);
})();
// Make sure a key press on the body still reaches the handler above.
document.body.tabIndex = -1;

// ================================================================ clock and start-up
function tick() { $('#clock').textContent = new Date().toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' }); }
setInterval(tick, 10e3); tick();

async function boot() {
  try { serverStatus = await (await fetch('/api/status')).json(); } catch { view().innerHTML = '<div class="empty err">Lodestar\'s server can\'t be reached.</div>'; return; }
  if (serverStatus.needsPassword && !serverStatus.authed) return showPassword();
  await restoreProfiles();
  if (Sync.on) await Promise.race([Sync.run().catch(() => {}), sleep(8000)]);
  if (!profiles.length) { location.hash = '#/profile/new'; return route(); }
  Tv.refresh();
  if (await connect()) route();
}
// Pick up what the TV changed: when the page comes back into view, and every few minutes.
document.addEventListener('visibilitychange', () => { if (document.visibilityState === 'visible' && Sync.on && Date.now() - Sync.lastRun > 60e3) Sync.run().catch(() => {}); });
setInterval(() => { if (Sync.on && document.visibilityState === 'visible') Sync.run().catch(() => {}); }, 5 * 60e3);

Player.init();
Tv.init();
document.addEventListener('fullscreenchange', () => { if (!document.fullscreenElement && screen.orientation && screen.orientation.unlock) try { screen.orientation.unlock(); } catch {} });
castPlaceholder();
if (window.cast && cast.framework) Cast.init();
boot();
})();

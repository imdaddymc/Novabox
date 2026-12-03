// Sync and backup: favourites, watchlist, Continue watching, profiles and settings shared between the
// Lodestar TV app and Lodestar Web under a short code like "K7QM-2XRA".
//
// The server keeps one document per code and merges what each device sends into it:
//   profiles  { "<portal host>|<MAC>": { at, del?, data } }          newest wins
//   lists     { "<portal host>|<MAC>": { favCh, favVod, watchlist: { at, items } } }   newest list wins
//   progress  { "<portal host>|<MAC>" | "debrid": { "<m:… | e:… | d:…>": { at, pos, dur, … } } }   newest entry wins
//   settings  { tv: { at, values }, web: { at, values } }
// Every device keeps a full copy too, so a server that lost its disk (free hosts wipe it) is filled
// again by the next device that syncs. For a copy that survives that, set SYNC_GIST_TOKEN: the
// documents are then also kept in a secret GitHub gist.
'use strict';
const fs = require('fs');
const path = require('path');

const { ALPHABET, normalizeCode, merge } = require('../public/sync-core.js');

// ---------------------------------------------------------------- storage

/** "K7QM2XRA.json" -> "K7QM2XRA"; anything else (like the gist's README.md) -> null. */
const codeOfFile = (name) => (/^[A-Z0-9]{8}\.json$/.test(name) ? normalizeCode(name.slice(0, 8)) : null);

class SyncStore {
  constructor({ dir, gistToken = '', gistId = '', gistApi = 'https://api.github.com', log = () => {} } = {}) {
    this.dir = dir;
    this.docs = new Map(); // code -> { doc, at }
    this.dirty = new Set();
    this.log = log;
    this.gist = gistToken ? { token: gistToken, id: gistId, api: gistApi.replace(/\/$/, ''), files: null, ready: null } : null;
    if (dir) {
      try {
        fs.mkdirSync(dir, { recursive: true });
        for (const f of fs.readdirSync(dir)) {
          const code = codeOfFile(f);
          if (!code) continue;
          try { this.docs.set(code, { doc: JSON.parse(fs.readFileSync(path.join(dir, f), 'utf8')), at: Date.now() }); } catch {}
        }
      } catch (e) { this.log('sync', `can't use ${dir}: ${e.message}`); this.dir = null; }
    }
    if (this.gist) this.gist.ready = this.openGist().catch((e) => { this.log('sync', `gist: ${e.message}`); this.gist.files = null; });
    this.timer = null;
  }

  get size() { return this.docs.size; }

  async gh(method, p, body) {
    const r = await fetch(this.gist.api + p, {
      method,
      headers: { Authorization: `Bearer ${this.gist.token}`, Accept: 'application/vnd.github+json', 'User-Agent': 'lodestar-web', ...(body ? { 'Content-Type': 'application/json' } : {}) },
      body: body ? JSON.stringify(body) : undefined,
    });
    if (!r.ok) throw new Error(`GitHub ${method} ${p.split('?')[0]}: ${r.status}`);
    return r.json();
  }

  async openGist() {
    const g = this.gist;
    if (!g.id) {
      for (let page = 1; page <= 5 && !g.id; page++) {
        const list = await this.gh('GET', `/gists?per_page=100&page=${page}`);
        const hit = list.find((x) => x.description === 'Lodestar sync');
        if (hit) g.id = hit.id;
        if (list.length < 100) break;
      }
      if (!g.id) {
        const made = await this.gh('POST', '/gists', { description: 'Lodestar sync', public: false, files: { 'README.md': { content: 'Lodestar keeps its sync and backup codes here. Each file is one code. Keep this gist secret.\n' } } });
        g.id = made.id;
        this.log('sync', 'made a secret gist for backups');
      }
    }
    const full = await this.gh('GET', `/gists/${g.id}`);
    g.files = new Map();
    for (const [name, f] of Object.entries(full.files || {})) {
      const code = codeOfFile(name);
      if (code) g.files.set(code, f);
    }
    this.log('sync', `gist has ${g.files.size} code(s)`);
  }

  /** The document for [code], or null. Looks in the gist when the server has forgotten it. */
  async get(code) {
    const hit = this.docs.get(code);
    if (hit) return hit.doc;
    if (!this.gist) return null;
    await this.gist.ready;
    const f = this.gist.files && this.gist.files.get(code);
    if (!f) return null;
    try {
      const text = f.truncated || f.content == null ? await (await fetch(f.raw_url)).text() : f.content;
      const doc = JSON.parse(text);
      this.docs.set(code, { doc, at: Date.now() });
      return doc;
    } catch (e) { this.log('sync', `gist read: ${e.message}`); return null; }
  }

  put(code, doc) {
    this.docs.set(code, { doc, at: Date.now() });
    this.dirty.add(code);
    clearTimeout(this.timer);
    this.timer = setTimeout(() => this.flush().catch((e) => this.log('sync', `save: ${e.message}`)), this.gist ? 8000 : 1000);
  }

  async flush() {
    const codes = [...this.dirty];
    this.dirty.clear();
    if (!codes.length) return;
    if (this.dir) for (const c of codes) {
      try { fs.writeFileSync(path.join(this.dir, `${c}.json`), JSON.stringify(this.docs.get(c).doc)); } catch (e) { this.log('sync', `disk: ${e.message}`); }
    }
    if (this.gist) {
      await this.gist.ready;
      if (!this.gist.id) return;
      const files = {};
      for (const c of codes) files[`${c}.json`] = { content: JSON.stringify(this.docs.get(c).doc) };
      try {
        await this.gh('PATCH', `/gists/${this.gist.id}`, { files });
        for (const c of codes) if (this.gist.files) this.gist.files.set(c, { content: files[`${c}.json`].content });
      } catch (e) { codes.forEach((c) => this.dirty.add(c)); throw e; }
    }
  }

  /** Where the copies are kept, for the settings page. */
  where() { return this.gist ? (this.gist.id ? 'gist' : 'gist-failed') : this.dir ? 'disk' : 'memory'; }
}

// ---------------------------------------------------------------- guessing protection

class Limiter {
  constructor(max, windowMs) { this.max = max; this.windowMs = windowMs; this.hits = new Map(); }
  /** Counts one for [key]; false once it is over the limit. */
  take(key) {
    const now = Date.now();
    const list = (this.hits.get(key) || []).filter((t) => now - t < this.windowMs);
    if (list.length >= this.max) { this.hits.set(key, list); return false; }
    list.push(now);
    this.hits.set(key, list);
    if (this.hits.size > 5000) for (const [k, v] of this.hits) if (!v.some((t) => now - t < this.windowMs)) this.hits.delete(k);
    return true;
  }
  blocked(key) { const now = Date.now(); return (this.hits.get(key) || []).filter((t) => now - t < this.windowMs).length >= this.max; }
}

module.exports = { ALPHABET, normalizeCode, merge, SyncStore, Limiter };

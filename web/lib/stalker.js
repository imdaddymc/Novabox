// Client for Stalker / Ministra middleware portals (the protocol MAG set-top boxes use).
// A port of the Android app's StalkerClient.kt: logs in with the MAC address, then exposes
// live TV, VOD, series, EPG and stream links.
'use strict';
const crypto = require('crypto');

const DEFAULT_FIRMWARE = 'ImageDescription: 0.2.18-r23-250; ImageDate: Thu Sep 13 11:31:16 EEST 2018; PORTAL version: 5.6.2; API Version: JS API version: 343; STB API version: 146; Player Engine version: 0x58c';
const DEFAULT_IMAGE_VERSION = '218';
const DEFAULT_HW_VERSION = '1.7-BD-00';
const VOD_PREFIX = 'vod:';
const EPISODE_PREFIX = 'episode:';
const MAX_EPISODE_PAGES = 120;
const SHOW_WORDS = /\b(tv ?shows?|web ?series|series|serials?|dramas|seasons?|shows|novelas?|dizi)\b/i;

const hash = (alg, s) => crypto.createHash(alg).update(s).digest('hex');
const defaultUserAgent = (model) => `Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) ${model} stbapp ver: 2 rev: 250 Safari/533.3`;
const defaultSerial = (mac) => hash('md5', mac.trim().toUpperCase()).toUpperCase().slice(0, 13);
const defaultDeviceId = (mac) => hash('sha256', mac.trim().toUpperCase()).toUpperCase();
const isShowCategory = (t) => SHOW_WORDS.test(t || '');
const clean = (s) => (s == null || s === 'null' || s === 'N/A') ? '' : String(s).trim();

function normalizeMac(input) {
  const hex = String(input || '').replace(/[^0-9a-z]/gi, '').toUpperCase();
  return /^[0-9A-F]{12}$/.test(hex) ? hex.match(/../g).join(':') : String(input || '').trim().toUpperCase();
}

function cleanCmd(cmd) {
  let c = String(cmd || '').trim();
  for (const p of ['ffmpeg ', 'ffrt ', 'ffrt2 ', 'ffrt3 ', 'auto ']) if (c.startsWith(p)) c = c.slice(p.length);
  return c.trim();
}

class PortalError extends Error {}
class PortalRefused extends PortalError {}
class AuthExpired extends Error {}
class PortalSays extends Error {}

class StalkerClient {
  constructor(profile) {
    this.profile = profile;
    this.mac = normalizeMac(profile.mac);
    this.model = profile.stbModel || 'MAG250';
    this.serial = profile.serial || defaultSerial(this.mac);
    this.deviceId = profile.deviceId || defaultDeviceId(this.mac);
    this.deviceId2 = profile.deviceId2 || this.deviceId;
    this.signature = profile.signature || hash('sha256', this.serial + this.mac).toUpperCase();
    this.userAgent = profile.userAgent || defaultUserAgent(this.model);
    this.endpoint = '';
    this.referer = '';
    this.token = '';
    this.loggedIn = false;
    this._loginPromise = null;
  }

  cookie() {
    const tz = encodeURIComponent(this.profile.timezone || Intl.DateTimeFormat().resolvedOptions().timeZone || 'UTC');
    return `mac=${this.mac}; stb_lang=${this.profile.language || 'en'}; timezone=${tz}`;
  }

  /** Headers the stream servers usually expect too. */
  playbackHeaders() {
    const h = { 'User-Agent': this.userAgent, 'X-User-Agent': `Model: ${this.model}; Link: Ethernet`, Cookie: this.cookie() };
    if (this.referer) h.Referer = this.referer;
    return h;
  }

  // ------------------------------------------------------------ login

  static normalize(url) {
    let u = String(url || '').trim();
    if (!/^https?:\/\//i.test(u)) u = 'http://' + u;
    if (u.endsWith('index.html')) u = u.slice(0, -'index.html'.length);
    if (!u.endsWith('/')) u += '/';
    return u;
  }

  static candidateEndpoints(url) {
    const u = StalkerClient.normalize(url);
    let host = u;
    try { const p = new URL(u); host = `${p.protocol}//${p.host}/`; } catch {}
    const out = new Set();
    if (u.endsWith('.php/')) out.add(u.slice(0, -1));
    if (u.includes('/stalker_portal/')) out.add(u.split('/stalker_portal/')[0] + '/stalker_portal/server/load.php');
    if (u.includes('/c/')) {
      const base = u.split('/c/')[0] + '/';
      out.add(base + 'portal.php');
      out.add(base + 'server/load.php');
    }
    out.add(u + 'portal.php');
    out.add(u + 'server/load.php');
    out.add(host + 'portal.php');
    out.add(host + 'stalker_portal/server/load.php');
    out.add(host + 'server/load.php');
    return [...out];
  }

  login() {
    if (!this._loginPromise) this._loginPromise = this._login().finally(() => { this._loginPromise = null; });
    return this._loginPromise;
  }

  async _login() {
    const errors = [];
    for (const ep of StalkerClient.candidateEndpoints(this.profile.portalUrl)) {
      try {
        this.endpoint = ep;
        if (ep.includes('/stalker_portal/')) this.referer = ep.split('server/load.php')[0] + 'c/';
        else {
          const n = StalkerClient.normalize(this.profile.portalUrl);
          this.referer = n.includes('/c/') ? n : ep.slice(0, ep.lastIndexOf('/')) + '/c/';
        }
        this.token = '';
        const hs = await this.rawCall({ type: 'stb', action: 'handshake', token: '', prehash: '0' });
        if (!hs.js || typeof hs.js !== 'object') throw new PortalError('no handshake');
        this.token = hs.js.token || '';
        if (!this.token) throw new PortalError('empty token');
        await this.getProfile();
        this.loggedIn = true;
        return;
      } catch (e) {
        if (e instanceof PortalSays) { this.loggedIn = false; throw new PortalRefused(e.message); }
        errors.push(`${ep}: ${e.message || e}`);
      }
    }
    this.loggedIn = false;
    throw new PortalError(`Could not log in to the portal. Check the URL, and that your provider has registered this MAC address: ${this.mac}\n` + errors.slice(0, 3).join('\n'));
  }

  async getProfile() {
    const p = this.profile;
    const metrics = JSON.stringify({ mac: this.mac, sn: this.serial, model: this.model, type: 'STB', uid: this.deviceId, random: '' });
    const r = await this.rawCall({
      type: 'stb', action: 'get_profile', hd: '1', ver: p.firmware || DEFAULT_FIRMWARE,
      num_banks: '2', sn: this.serial, stb_type: this.model, client_type: 'STB',
      image_version: p.imageVersion || DEFAULT_IMAGE_VERSION, video_out: 'hdmi', device_id: this.deviceId, device_id2: this.deviceId2,
      signature: this.signature, auth_second_step: '1', hw_version: p.hwVersion || DEFAULT_HW_VERSION,
      not_valid_token: '0', metrics, hw_version_2: hash('sha1', this.mac),
      timestamp: String(Math.floor(Date.now() / 1000)), api_signature: '262', prehash: '',
    });
    const js = r.js && typeof r.js === 'object' ? r.js : null;
    const noId = (o) => !o || o.id == null || String(o.id) === '' || String(o.id) === 'null';
    if (p.login && (!js || Number(js.status) === 2 || noId(js))) {
      const a = await this.rawCall({ type: 'stb', action: 'do_auth', login: p.login, password: p.password || '', device_id: this.deviceId, device_id2: this.deviceId2 });
      if (a.js === false) throw new PortalSays('Login or password rejected');
    }
    if (js && String(js.blocked) === '1') throw new PortalSays(`This MAC address (${this.mac}) is blocked by the portal`);
    const msg = js && (clean(js.msg) || clean(js.block_msg));
    if (js && msg && noId(js) && !p.login) throw new PortalSays(`The portal says: ${msg}\nMAC sent: ${this.mac}`);
  }

  // ------------------------------------------------------------ transport

  async rawCall(params) {
    let url;
    try { url = new URL(this.endpoint); } catch { throw new PortalError('Invalid portal URL'); }
    for (const [k, v] of Object.entries(params)) url.searchParams.append(k, v == null ? '' : String(v));
    url.searchParams.append('JsHttpRequest', '1-xml');
    const headers = {
      'User-Agent': this.userAgent, 'X-User-Agent': `Model: ${this.model}; Link: Ethernet`,
      Cookie: this.cookie(), Referer: this.referer, Accept: '*/*',
    };
    if (this.token) headers.Authorization = `Bearer ${this.token}`;
    const ctrl = new AbortController();
    const t = setTimeout(() => ctrl.abort(), 40000);
    let resp, body;
    try {
      resp = await fetch(url, { headers, redirect: 'follow', signal: ctrl.signal });
      body = await resp.text();
    } catch (e) {
      throw new PortalError(e.name === 'AbortError' ? 'timed out' : (e.cause && e.cause.code) || e.message);
    } finally { clearTimeout(t); }
    if (resp.status === 401 || /Authorization failed/i.test(body)) throw new AuthExpired('Authorization failed');
    if (!resp.ok) throw new PortalError(`HTTP ${resp.status}`);
    const start = body.indexOf('{');
    if (start < 0) throw new PortalError('Unexpected response from portal');
    try { return JSON.parse(body.slice(start)); } catch { throw new PortalError('Unreadable response from portal'); }
  }

  async call(params) {
    if (!this.loggedIn) await this.login();
    try { return await this.rawCall(params); } catch (e) {
      if (!(e instanceof AuthExpired)) throw e;
      this.loggedIn = false;
      await this.login();
      return this.rawCall(params);
    }
  }

  // ------------------------------------------------------------ account

  async accountInfo() {
    const r = await this.call({ type: 'account_info', action: 'get_main_info' });
    const fields = [['MAC', this.mac]];
    const js = r.js && typeof r.js === 'object' ? r.js : {};
    for (const [k, v] of Object.entries(js)) {
      const s = clean(typeof v === 'object' ? '' : v);
      if (s && k.toLowerCase() !== 'mac') fields.push([k.replace(/_/g, ' ').replace(/^./, (c) => c.toUpperCase()), s]);
    }
    return fields;
  }

  async keepAlive() {
    try { await this.call({ type: 'watchdog', action: 'get_events', event_active_id: '0', init: '0', cur_play_type: '1' }); } catch {}
  }

  // ------------------------------------------------------------ live TV

  async liveGenres() {
    const r = await this.call({ type: 'itv', action: 'get_genres' });
    const seen = new Set();
    return (Array.isArray(r.js) ? r.js : [])
      .map((o) => ({ id: String(o.id ?? ''), title: o.title || 'Unnamed' }))
      .filter((g) => g.id && g.id !== '*' && !seen.has(g.id) && seen.add(g.id));
  }

  async allChannels() {
    let list = [];
    try {
      const r = await this.call({ type: 'itv', action: 'get_all_channels' });
      list = this.parseChannels(r.js && r.js.data);
    } catch {}
    if (list.length) return list;
    const out = [];
    for (let p = 1; p < 200; p++) {
      let r;
      try { r = await this.call({ type: 'itv', action: 'get_ordered_list', genre: '*', force_ch_link_check: '', fav: '0', sortby: 'number', hd: '0', p: String(p) }); }
      catch (e) { if (!out.length) throw e; break; }
      const js = r.js;
      if (!js || typeof js !== 'object') break;
      const items = this.parseChannels(js.data).map((c) => /^n\d+$/.test(c.id) ? { ...c, id: `p${p}-${c.id}` } : c);
      out.push(...items);
      if (!items.length || out.length >= Number(js.total_items || 0)) break;
    }
    const seen = new Set();
    return out.filter((c) => !seen.has(c.id) && seen.add(c.id));
  }

  parseChannels(a) {
    if (!Array.isArray(a)) return [];
    const seen = new Set();
    return a.map((o, i) => ({
      id: String(o.id ?? '') || `n${i}`,
      name: String(o.name || '').trim(),
      number: parseInt(o.number, 10) || i + 1,
      cmd: o.cmd || '',
      logo: this.absolute(o.logo),
      genreId: String(o.tv_genre_id ?? ''),
    })).filter((c) => !seen.has(c.id) && seen.add(c.id)).sort((a, b) => a.number - b.number);
  }

  async shortEpg(channelId, size = 10) {
    const r = await this.call({ type: 'itv', action: 'get_short_epg', ch_id: channelId, size: String(size) });
    const a = Array.isArray(r.js) ? r.js : (r.js && Array.isArray(r.js.data) ? r.js.data : []);
    return a.map((o) => ({
      title: o.name || '', description: clean(o.descr),
      start: Number(o.start_timestamp || 0) * 1000, end: Number(o.stop_timestamp || 0) * 1000,
    })).filter((e) => e.start && e.end);
  }

  async liveLink(cmd) {
    let link = '';
    try {
      const r = await this.call({ type: 'itv', action: 'create_link', cmd, series: '', forced_storage: 'undefined', disable_ad: '0', download: '0', force_ch_link_check: '0' });
      link = (r.js && r.js.cmd) || '';
    } catch (e) { console.log(`[link] create_link failed: ${e.message}`); }
    return cleanCmd(link || cmd);
  }

  // ------------------------------------------------------------ VOD + series

  async categoriesOf(type) {
    const r = await this.call({ type, action: 'get_categories' });
    const seen = new Set();
    return (Array.isArray(r.js) ? r.js : [])
      .map((o) => ({ id: String(o.id ?? ''), title: o.title || 'Unnamed' }))
      .filter((g) => g.id && !seen.has(g.id) && seen.add(g.id));
  }

  async vodCategories(kind) {
    const own = await this.categoriesOf(kind === 'movie' ? 'vod' : 'series').catch((e) => { if (kind === 'movie') throw e; return []; });
    if (kind === 'movie') return own.filter((g) => !isShowCategory(g.title));
    const vod = await this.categoriesOf('vod').catch(() => []);
    const seen = new Set();
    return [...own, ...vod.filter((g) => isShowCategory(g.title)).map((g) => ({ ...g, id: VOD_PREFIX + g.id }))]
      .filter((g) => !seen.has(g.id) && seen.add(g.id));
  }

  async vodPage(kind, categoryId, page, search = '', keepShows = false) {
    const fromVod = String(categoryId || '').startsWith(VOD_PREFIX);
    const cat = String(categoryId || '').replace(VOD_PREFIX, '');
    const params = {
      type: fromVod ? 'vod' : (kind === 'movie' ? 'vod' : 'series'), action: 'get_ordered_list', category: cat || '*',
      genre: '*', sortby: 'added', hd: '0', fav: '0', p: String(page),
    };
    if (search) params.search = search;
    const r = await this.call(params);
    const js = r.js && typeof r.js === 'object' ? r.js : null;
    if (!js) return { items: [], total: 0, page, pageSize: 0 };
    const a = Array.isArray(js.data) ? js.data : [];
    let items = a.map((o) => this.parseVod(o, fromVod ? 'movie' : kind, categoryId));
    if (fromVod) items = items.map((it) => ({ ...it, kind: 'series', source: 'movie' }));
    const fetched = items.length;
    if (kind === 'movie' && !keepShows) items = items.filter((it) => it.kind === 'movie');
    return { items, total: Number(js.total_items || 0), page, pageSize: Number(js.max_page_items || fetched), fetched };
  }

  parseVod(o, kind, cat) {
    const eps = Array.isArray(o.series) ? o.series.map(Number).filter((n) => n > 0) : [];
    const realKind = (kind === 'series' || eps.length || String(o.is_series) === '1') ? 'series' : 'movie';
    const time = clean(o.time);
    return {
      id: String(o.id ?? ''), kind: realKind, name: String(o.name || '').trim(), cmd: o.cmd || '',
      poster: this.absolute(o.screenshot_uri || o.cover_big || o.pic),
      description: clean(o.description), year: clean(o.year),
      rating: clean(o.rating_imdb) || clean(o.rating_kinopoisk), genres: clean(o.genres_str),
      director: clean(o.director), actors: clean(o.actors),
      duration: time && time !== '0' ? `${time} min` : '',
      episodes: eps, categoryId: String(o.category_id ?? cat ?? ''), source: kind,
    };
  }

  /** { seasons, whole }; whole is false when the portal didn't answer for some of them, so episodes may be missing. */
  async seasons(item) {
    if (item.episodes && item.episodes.length) {
      return { seasons: [{ id: item.id, name: 'Episodes', cmd: item.cmd, episodes: item.episodes.map((n) => ({ n, cmd: item.cmd, series: n })) }], whole: true };
    }
    const types = item.source === 'movie' ? ['vod', 'series'] : ['series', 'vod'];
    for (const t of types) {
      const miss = { any: false };
      try { const seasons = await this.seasonsFrom(t, item, miss); if (seasons.length) return { seasons, whole: !miss.any }; } catch {}
    }
    return { seasons: [], whole: false };
  }

  async seasonsFrom(type, item, miss) {
    const cat = String(item.categoryId || '').replace(VOD_PREFIX, '') || '*';
    const r = await this.call({ type, action: 'get_ordered_list', movie_id: item.id, season_id: '0', episode_id: '0', category: cat, sortby: 'added', p: '1' });
    const rows = r.js && Array.isArray(r.js.data) ? r.js.data : [];
    const looksLikeSeasons = rows.length && !rows.some((o) => String(o.id) === item.id) && rows.every((o) =>
      (Array.isArray(o.series) && o.series.length > 0) || o.is_season === true || String(o.is_season) === '1' ||
      /season/i.test(o.name || '') || String(o.id).includes(':'));
    if (!looksLikeSeasons) return [];
    rows.sort((a, b) => (parseInt(a.season_number, 10) || 1e9) - (parseInt(b.season_number, 10) || 1e9));
    const out = [];
    for (let i = 0; i < rows.length; i++) {
      const o = rows[i];
      const sid = String(o.id);
      const num = parseInt(o.season_number, 10);
      const name = Number.isFinite(num) ? `Season ${num}` : (o.name || `Season ${i + 1}`);
      const listed = Array.isArray(o.series) ? o.series.map(Number).filter((n) => n > 0) : [];
      if (listed.length) { out.push({ id: sid, name, cmd: o.cmd, episodes: listed.map((n) => ({ n, cmd: o.cmd, series: n })) }); continue; }
      let eps = [];
      try { eps = await this.episodesOf(type, item, sid, miss); } catch { miss.any = true; }
      if (eps.length) out.push({ id: sid, name, cmd: o.cmd, episodes: eps });
    }
    return out;
  }

  async episodesOf(type, item, seasonId, miss) {
    const cat = String(item.categoryId || '').replace(VOD_PREFIX, '');
    const page = async (p) => {
      const r = await this.call({ type, action: 'get_ordered_list', movie_id: item.id, season_id: seasonId, episode_id: '0', category: cat || '*', sortby: 'added', p: String(p) });
      return r.js && typeof r.js === 'object' ? r.js : null;
    };
    const first = await page(1);
    if (!first) { miss.any = true; return []; }
    const rows = [...(first.data || [])];
    const perPage = (first.data || []).length;
    const total = parseInt(first.total_items, 10) || 0;
    if (perPage > 0 && total > perPage) {
      const pages = Math.min(Math.ceil(total / perPage), MAX_EPISODE_PAGES);
      if (pages * perPage < total) miss.any = true;
      for (let s = 2; s <= pages; s += 6) {
        const chunk = [];
        for (let p = s; p < s + 6 && p <= pages; p++) chunk.push(page(p).catch(() => null));
        const got = await Promise.all(chunk);
        if (got.some((js) => !js)) miss.any = true;
        got.forEach((js) => js && Array.isArray(js.data) && rows.push(...js.data));
        if (got.every((js) => !js || !js.data || !js.data.length)) break;
      }
    }
    const out = [];
    const seen = new Set();
    for (const o of rows) {
      let cmd = clean(o.cmd);
      if (!cmd && o.id != null) cmd = `${EPISODE_PREFIX}${type}|${item.id}|${seasonId}|${o.id}|${cat}`;
      if (!cmd) continue;
      const nums = String(o.name || '').match(/\d+/g);
      const n = parseInt(o.series_number, 10) || (nums ? parseInt(nums[nums.length - 1], 10) : out.length + 1);
      if (seen.has(n)) continue;
      seen.add(n);
      out.push({ n, cmd, name: clean(o.name), minutes: runtimeMinutes(o) });
    }
    return out.sort((a, b) => a.n - b.n);
  }

  async episodeFileCmd(ref) {
    const [type, movie, season, episode, cat] = ref.slice(EPISODE_PREFIX.length).split('|').concat(['', '', '', '', '']);
    const r = await this.call({ type, action: 'get_ordered_list', movie_id: movie, season_id: season, episode_id: episode, category: cat || '*', sortby: 'added', p: '1' });
    const files = (r.js && Array.isArray(r.js.data) ? r.js.data : [])
      .filter((o) => clean(o.cmd) && (o.file_type || 'video') === 'video');
    if (!files.length) throw new PortalError('The portal has no video file for this episode');
    files.sort((a, b) => (parseInt(b.quality, 10) || 0) - (parseInt(a.quality, 10) || 0));
    return files[0].cmd;
  }

  async vodLink(cmd0, episode) {
    const cmd = String(cmd0).startsWith(EPISODE_PREFIX) ? await this.episodeFileCmd(cmd0) : cmd0;
    const r = await this.call({ type: 'vod', action: 'create_link', cmd, series: episode ? String(episode) : '', forced_storage: '', disable_ad: '0', download: '0', force_ch_link_check: '0' });
    const link = (r.js && r.js.cmd) || '';
    if (!link) throw new PortalError('The portal did not return a stream link');
    return cleanCmd(link);
  }

  absolute(path) {
    path = clean(path);
    if (!path) return '';
    if (/^https?:/i.test(path)) return path;
    try {
      const b = new URL(this.endpoint);
      return `${b.protocol}//${b.host}` + (path.startsWith('/') ? path : `/stalker_portal/misc/logos/320/${path}`);
    } catch { return path; }
  }
}

function runtimeMinutes(o) {
  for (const k of ['time', 'duration', 'length', 'runtime']) {
    const v = clean(o[k]);
    if (!v || v === '0') continue;
    const parts = v.split(':').map((x) => parseInt(x, 10)).filter((x) => Number.isFinite(x));
    let min = null;
    if (parts.length === 3) min = parts[0] * 60 + parts[1] + (parts[2] >= 30 ? 1 : 0);
    else if (parts.length === 2) min = parts[0] >= 10 ? parts[0] + (parts[1] >= 30 ? 1 : 0) : parts[0] * 60 + parts[1];
    else { const m = v.match(/\d+/); if (m) { const n = parseInt(m[0], 10); min = n > 600 ? Math.round(n / 60) : n; } }
    if (min && min >= 1 && min <= 600) return min;
  }
  return null;
}

module.exports = { StalkerClient, PortalError, PortalRefused, normalizeMac, defaultSerial, defaultDeviceId, defaultUserAgent, isShowCategory, cleanCmd, VOD_PREFIX };

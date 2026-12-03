#!/usr/bin/env node
// Lodestar Web: serves the web app, talks to the Stalker portal for it, and relays streams
// (with the MAG headers the stream servers expect) to the browser and to a Chromecast.
// No npm packages needed: Node.js 18 or newer. ffmpeg is optional (casting live .ts channels).
'use strict';
const http = require('http');
const fs = require('fs');
const os = require('os');
const path = require('path');
const crypto = require('crypto');
const { spawn, spawnSync } = require('child_process');
const { Readable } = require('stream');
const sync = require('./lib/sync');
const { StalkerClient, PortalRefused, normalizeMac, defaultSerial, defaultDeviceId, defaultUserAgent } = require('./lib/stalker');

const VERSION = '1.1.0';
const PORT = Number(process.env.PORT || 8080);
const HOST = process.env.HOST || '0.0.0.0';
const PASSWORD = process.env.LODESTAR_PASSWORD || '';
const PUBLIC_URL = (process.env.PUBLIC_URL || process.env.RENDER_EXTERNAL_URL || '').replace(/\/$/, '');
const FFMPEG = process.env.FFMPEG || 'ffmpeg';
const PUBLIC_DIR = path.join(__dirname, 'public');
const SECRET = process.env.LODESTAR_SECRET || 'lodestar-web';
const HAS_FFMPEG = (() => { try { return spawnSync(FFMPEG, ['-version'], { timeout: 5000 }).status === 0; } catch { return false; } })();
const CAST_DIR = fs.mkdtempSync(path.join(os.tmpdir(), 'lodestar-cast-'));

// ---------------------------------------------------------------- helpers

const MIME = {
  '.html': 'text/html; charset=utf-8', '.js': 'text/javascript; charset=utf-8', '.css': 'text/css; charset=utf-8',
  '.svg': 'image/svg+xml', '.png': 'image/png', '.json': 'application/json', '.webmanifest': 'application/manifest+json',
  '.m3u8': 'application/vnd.apple.mpegurl', '.ts': 'video/mp2t', '.ico': 'image/x-icon',
};

function send(res, status, body, headers = {}) {
  const isObj = body && typeof body === 'object' && !Buffer.isBuffer(body);
  const data = isObj ? JSON.stringify(body) : body;
  res.writeHead(status, { 'Content-Type': isObj ? 'application/json' : 'text/plain; charset=utf-8', 'Cache-Control': 'no-store', ...headers });
  res.end(data);
}

const cors = { 'Access-Control-Allow-Origin': '*', 'Access-Control-Allow-Headers': '*', 'Access-Control-Allow-Methods': 'GET, HEAD, OPTIONS', 'Access-Control-Expose-Headers': 'Content-Length, Content-Range, Accept-Ranges' };

async function readJson(req, max = 1e6) {
  const chunks = [];
  let size = 0;
  for await (const c of req) { size += c.length; if (size > max) throw Object.assign(new Error('Request too large'), { status: 413 }); chunks.push(c); }
  if (!chunks.length) return {};
  return JSON.parse(Buffer.concat(chunks).toString('utf8'));
}

const b64url = (s) => Buffer.from(s).toString('base64url');
const unb64url = (s) => Buffer.from(s, 'base64url').toString('utf8');

function lanUrls() {
  const out = [];
  for (const list of Object.values(os.networkInterfaces())) {
    for (const a of list || []) if (a.family === 'IPv4' && !a.internal) out.push(`http://${a.address}:${PORT}`);
  }
  // Home networks first.
  return out.sort((a, b) => Number(/\/\/(192\.168|10\.)/.test(b)) - Number(/\/\/(192\.168|10\.)/.test(a)));
}

// Short log lines for the host's log page: hosts and errors only, never MACs or full links (they carry tokens).
function hostOf(u) { try { const x = new URL(u); return x.host + x.pathname.replace(/\/[^/]*$/, '/…'); } catch { return '?'; } }
function log(kind, msg) { console.log(`[${new Date().toISOString().slice(11, 19)}] ${kind}: ${msg}`); }

// ---------------------------------------------------------------- password

const authToken = PASSWORD ? crypto.createHmac('sha256', SECRET + PASSWORD).update('lodestar').digest('hex') : '';
function isAuthed(req) {
  if (!PASSWORD) return true;
  const m = /(?:^|;\s*)lodestar_auth=([a-f0-9]+)/.exec(req.headers.cookie || '');
  return !!m && m[1].length === authToken.length && crypto.timingSafeEqual(Buffer.from(m[1]), Buffer.from(authToken));
}

// ---------------------------------------------------------------- remembered profiles (encrypted cookie)

const COOKIE_KEY = crypto.createHash('sha256').update(SECRET + '|profiles|' + PASSWORD).digest();
const COOKIE_PARTS = 4, COOKIE_CHUNK = 3600;
function profileCookies(json, req) {
  const iv = crypto.randomBytes(12);
  const c = crypto.createCipheriv('aes-256-gcm', COOKIE_KEY, iv);
  const enc = Buffer.concat([iv, c.update(require('zlib').deflateRawSync(Buffer.from(json))), c.final(), c.getAuthTag()]).toString('base64url');
  if (enc.length > COOKIE_CHUNK * COOKIE_PARTS) return null;
  const secure = (req.headers['x-forwarded-proto'] || '').includes('https') ? '; Secure' : '';
  const out = [];
  for (let i = 0; i < COOKIE_PARTS; i++) {
    const part = enc.slice(i * COOKIE_CHUNK, (i + 1) * COOKIE_CHUNK);
    out.push(part ? `lodestar_p${i}=${part}; Path=/api/profiles; HttpOnly; SameSite=Lax; Max-Age=63072000${secure}` : `lodestar_p${i}=; Path=/api/profiles; Max-Age=0`);
  }
  return out;
}
function readProfileCookie(req) {
  const jar = Object.fromEntries((req.headers.cookie || '').split(/;\s*/).map((x) => { const i = x.indexOf('='); return [x.slice(0, i), x.slice(i + 1)]; }));
  let enc = '';
  for (let i = 0; i < COOKIE_PARTS && jar[`lodestar_p${i}`]; i++) enc += jar[`lodestar_p${i}`];
  if (!enc) return null;
  try {
    const buf = Buffer.from(enc, 'base64url');
    const d = crypto.createDecipheriv('aes-256-gcm', COOKIE_KEY, buf.subarray(0, 12));
    d.setAuthTag(buf.subarray(buf.length - 16));
    return require('zlib').inflateRawSync(Buffer.concat([d.update(buf.subarray(12, buf.length - 16)), d.final()])).toString('utf8');
  } catch { return null; }
}

// ---------------------------------------------------------------- sync and backup codes
// No password needed: the 8-character code is the key (31^8 codes), and guesses are rate-limited.
// The TV app syncs with the code alone.

const syncStore = new sync.SyncStore({
  dir: process.env.SYNC_DIR || path.join(__dirname, 'data', 'sync'),
  gistToken: process.env.SYNC_GIST_TOKEN || '', gistId: process.env.SYNC_GIST_ID || '',
  gistApi: process.env.SYNC_GIST_API || 'https://api.github.com', log,
});
const MAX_CODES = Number(process.env.SYNC_MAX_CODES || 500);
const syncMisses = new sync.Limiter(30, 3600e3);   // wrong codes typed, per address
const syncNew = new sync.Limiter(20, 24 * 3600e3);  // new codes made, per address
const clientIp = (req) => String(req.headers['x-forwarded-for'] || req.socket.remoteAddress || '').split(',')[0].trim();

async function syncApi(req, res, route) {
  if (route === 'sync/info') return send(res, 200, { storage: syncStore.where(), codes: syncStore.size });
  const code = sync.normalizeCode(route.slice(5));
  if (!code || req.method !== 'POST') return send(res, 404, { error: 'Unknown sync code' });
  const ip = clientIp(req);
  if (syncMisses.blocked(ip)) return send(res, 429, { error: 'Too many wrong codes. Try again in an hour.' });
  const body = await readJson(req, 8e6);
  const stored = await syncStore.get(code);
  if (!stored) {
    // "Restore from a code" must find one; a device turning sync on makes it.
    if (body.mustExist) {
      syncMisses.take(ip);
      await new Promise((r) => setTimeout(r, 500));
      return send(res, 404, { error: 'No backup has that code. Check it and try again.' });
    }
    if (syncStore.size >= MAX_CODES || !syncNew.take(ip)) return send(res, 429, { error: 'This server can\'t take more sync codes right now.' });
  }
  const merged = sync.merge(stored, body.doc, { join: !!body.join });
  merged.updatedAt = Date.now();
  syncStore.put(code, merged);
  return send(res, 200, { code, doc: merged, storage: syncStore.where() });
}

// ---------------------------------------------------------------- portal clients
// The browser keeps the profiles and sends the one in use with each call, so the server keeps
// nothing on disk and survives restarts (free hosts sleep and wipe their disk).

const clients = new Map(); // key -> { client, used, live }
function clientFor(req) {
  const raw = req.headers['x-lodestar-profile'];
  if (!raw) throw Object.assign(new Error('No profile chosen'), { status: 400 });
  let p;
  try { p = JSON.parse(unb64url(String(raw))); } catch { throw Object.assign(new Error('Bad profile'), { status: 400 }); }
  if (!p.portalUrl || !p.mac) throw Object.assign(new Error('The profile needs a portal URL and a MAC address'), { status: 400 });
  const fields = ['portalUrl', 'mac', 'stbModel', 'serial', 'deviceId', 'deviceId2', 'signature', 'login', 'password', 'timezone', 'language', 'userAgent', 'firmware', 'imageVersion', 'hwVersion'];
  const profile = {};
  for (const f of fields) profile[f] = typeof p[f] === 'string' ? p[f].trim() : '';
  const key = crypto.createHash('sha256').update(JSON.stringify(profile)).digest('hex');
  let e = clients.get(key);
  if (!e) { e = { client: new StalkerClient(profile), used: 0, live: null }; clients.set(key, e); }
  e.used = Date.now();
  return e;
}

setInterval(() => {
  const now = Date.now();
  for (const [k, e] of clients) if (now - e.used > 6 * 3600e3) clients.delete(k);
}, 600e3).unref();

// ---------------------------------------------------------------- stream relay

const streams = new Map(); // token -> { url, headers, created, used }
function registerStream(url, headers) {
  const tok = crypto.randomBytes(18).toString('base64url');
  streams.set(tok, { url, headers, created: Date.now(), used: Date.now() });
  return tok;
}
setInterval(() => {
  const now = Date.now();
  for (const [k, s] of streams) if (now - s.used > 12 * 3600e3) streams.delete(k);
}, 600e3).unref();

function streamType(url) {
  let u;
  try { u = new URL(url); } catch { return 'other'; }
  const ext = (u.searchParams.get('extension') || path.extname(u.pathname).slice(1)).toLowerCase();
  if (ext === 'm3u8' || ext === 'm3u') return 'hls';
  if (ext === 'ts' || ext === 'mpegts') return 'ts';
  if (['mp4', 'm4v', 'mov'].includes(ext)) return 'mp4';
  if (ext === 'webm') return 'webm';
  if (['mkv', 'avi', 'flv', 'wmv', 'mpg', 'mpeg'].includes(ext)) return 'other';
  return '';
}

function rewritePlaylist(text, baseUrl, tok) {
  const rel = (u) => {
    let abs;
    try { abs = new URL(u.trim(), baseUrl).href; } catch { return u; }
    const name = path.basename(new URL(abs).pathname) || 'x';
    return `/s/${tok}/u/${b64url(abs)}/${encodeURIComponent(name)}`;
  };
  return text.split(/\r?\n/).map((line) => {
    if (!line.trim()) return line;
    if (line.startsWith('#')) return line.replace(/URI="([^"]+)"/g, (_, u) => `URI="${rel(u)}"`);
    return rel(line);
  }).join('\n');
}

async function relay(req, res, tok, rest) {
  const s = streams.get(tok);
  if (!s) return send(res, 404, 'Stream expired. Press play again.', cors);
  s.used = Date.now();
  let target = s.url;
  const m = /^u\/([A-Za-z0-9_-]+)/.exec(rest || '');
  if (m) target = unb64url(m[1]);
  const headers = { ...s.headers };
  if (req.headers.range) headers.Range = req.headers.range;
  const ctrl = new AbortController();
  req.on('close', () => ctrl.abort());
  let up;
  try {
    up = await fetch(target, { headers, redirect: 'follow', signal: ctrl.signal });
  } catch (e) {
    if (e.name !== 'AbortError') log('stream', `unreachable ${hostOf(target)}: ${(e.cause && e.cause.code) || e.message}`);
    if (!res.headersSent) send(res, 502, `Stream server unreachable: ${(e.cause && e.cause.code) || e.message}`, cors);
    return;
  }
  if (up.status === 403 || up.status === 401) {
    // Some stream servers refuse the set-top box headers; try once as a plain player.
    log('stream', `HTTP ${up.status} from ${hostOf(up.url || target)}, retrying with plain headers`);
    try {
      const plain = { 'User-Agent': 'Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Safari/537.36' };
      if (headers.Range) plain.Range = headers.Range;
      const up2 = await fetch(target, { headers: plain, redirect: 'follow', signal: ctrl.signal });
      if (up2.ok) { s.headers = plain; up = up2; } else log('stream', `plain retry also HTTP ${up2.status} from ${hostOf(up2.url || target)}`);
    } catch {}
  }
  if (!up.ok) log('stream', `HTTP ${up.status} from ${hostOf(up.url || target)} (${up.headers.get('content-type') || 'no type'})`);
  const ct = up.headers.get('content-type') || '';
  const finalUrl = up.url || target;
  const looksM3u8 = /mpegurl/i.test(ct) || /\.m3u8?(\?|$)/i.test(new URL(finalUrl).pathname);
  if (looksM3u8 && up.ok) {
    const text = await up.text();
    if (text.trimStart().startsWith('#EXTM3U')) {
      return send(res, 200, rewritePlaylist(text, finalUrl, tok), { ...cors, 'Content-Type': 'application/vnd.apple.mpegurl' });
    }
    return send(res, 200, text, { ...cors, 'Content-Type': ct || 'application/octet-stream' });
  }
  const out = { ...cors, 'Cache-Control': 'no-store' };
  for (const h of ['content-type', 'content-length', 'content-range', 'accept-ranges', 'last-modified']) {
    const v = up.headers.get(h);
    if (v) out[h] = v;
  }
  if (!out['content-type'] || /octet-stream|text\/html/i.test(out['content-type'])) {
    const t = streamType(finalUrl) || streamType(target);
    out['content-type'] = t === 'ts' ? 'video/mp2t' : t === 'mp4' ? 'video/mp4' : t === 'webm' ? 'video/webm' : (out['content-type'] || 'application/octet-stream');
  }
  res.writeHead(up.status, out);
  if (req.method === 'HEAD' || !up.body) return res.end();
  const body = Readable.fromWeb(up.body);
  body.on('error', () => res.destroy());
  body.pipe(res);
}

// ---------------------------------------------------------------- ffmpeg to HLS (for Chromecast)
// The Chromecast's standard receiver plays HLS and MP4, not a raw MPEG-TS stream or MKV, so those
// are repackaged on the fly: video copied as is, audio turned into AAC.

const casts = new Map(); // token -> { proc, dir, used, live }
function startCast(tok) {
  const s = streams.get(tok);
  if (!s) return null;
  let c = casts.get(tok);
  if (c && c.proc.exitCode === null) return c;
  const dir = path.join(CAST_DIR, tok);
  fs.rmSync(dir, { recursive: true, force: true });
  fs.mkdirSync(dir, { recursive: true });
  const live = s.live !== false;
  const hdr = Object.entries(s.headers).filter(([k]) => k !== 'User-Agent').map(([k, v]) => `${k}: ${v}\r\n`).join('');
  const args = ['-hide_banner', '-loglevel', 'error', '-user_agent', s.headers['User-Agent'] || 'Lodestar', '-headers', hdr,
    '-reconnect', '1', '-reconnect_streamed', '1', '-reconnect_delay_max', '5', '-i', s.url,
    '-map', '0:v:0?', '-map', '0:a:0?', '-c:v', 'copy', '-c:a', 'aac', '-b:a', '160k', '-ac', '2',
    '-f', 'hls', '-hls_time', live ? '2' : '4',
    ...(live ? ['-hls_list_size', '8', '-hls_flags', 'delete_segments+omit_endlist'] : ['-hls_list_size', '0', '-hls_playlist_type', 'event']),
    '-hls_segment_filename', path.join(dir, 'seg%05d.ts'), path.join(dir, 'index.m3u8')];
  const proc = spawn(FFMPEG, args, { stdio: ['ignore', 'ignore', 'pipe'] });
  let err = '';
  proc.stderr.on('data', (d) => { err = (err + d).slice(-2000); });
  proc.on('error', () => {});
  proc.on('exit', (code) => { if (code) log('cast', `ffmpeg stopped (${code}): ${err.trim().split('\n').pop() || ''}`); });
  c = { proc, dir, used: Date.now(), live, err: () => err };
  casts.set(tok, c);
  return c;
}
setInterval(() => {
  const now = Date.now();
  for (const [k, c] of casts) {
    if (now - c.used > (c.live ? 60e3 : 30 * 60e3)) {
      try { c.proc.kill('SIGKILL'); } catch {}
      fs.rmSync(c.dir, { recursive: true, force: true });
      casts.delete(k);
    }
  }
}, 15e3).unref();

async function serveCast(req, res, tok, file) {
  if (!HAS_FFMPEG) return send(res, 501, 'ffmpeg is not installed on the server', cors);
  if (!/^(index\.m3u8|seg\d+\.ts)$/.test(file)) return send(res, 404, 'Not found', cors);
  const c = file === 'index.m3u8' ? startCast(tok) : casts.get(tok);
  if (!c) return send(res, 404, 'Stream expired', cors);
  c.used = Date.now();
  const p = path.join(c.dir, file);
  if (file === 'index.m3u8') {
    // Wait for the first segments, so the receiver starts with a playable list.
    for (let i = 0; i < 100; i++) {
      if (fs.existsSync(p) && (fs.readFileSync(p, 'utf8').match(/\.ts/g) || []).length >= 2) break;
      if (c.proc.exitCode !== null) return send(res, 502, `Could not repackage the stream: ${c.err().trim() || 'ffmpeg stopped'}`, cors);
      await new Promise((r) => setTimeout(r, 200));
    }
  }
  fs.readFile(p, (e, data) => {
    if (e) return send(res, 404, 'Not ready', cors);
    res.writeHead(200, { ...cors, 'Content-Type': MIME[path.extname(file)], 'Cache-Control': 'no-store' });
    res.end(data);
  });
}

// ---------------------------------------------------------------- API

function errorStatus(e) { return e.status || (e instanceof PortalRefused ? 403 : 502); }

async function api(req, res, url) {
  const route = url.pathname.slice(5);
  if (route === 'status') {
    return send(res, 200, { version: VERSION, needsPassword: !!PASSWORD, authed: isAuthed(req), ffmpeg: HAS_FFMPEG, lanUrls: lanUrls(), publicUrl: PUBLIC_URL });
  }
  if (route === 'auth' && req.method === 'POST') {
    const { password } = await readJson(req);
    if (!PASSWORD || password === PASSWORD) {
      const secure = (req.headers['x-forwarded-proto'] || '').includes('https') ? '; Secure' : '';
      return send(res, 200, { ok: true }, { 'Set-Cookie': `lodestar_auth=${authToken}; Path=/; HttpOnly; SameSite=Lax; Max-Age=31536000${secure}` });
    }
    await new Promise((r) => setTimeout(r, 800));
    return send(res, 401, { error: 'Wrong password' });
  }
  if (route.startsWith('sync/')) return syncApi(req, res, route);
  if (!isAuthed(req)) return send(res, 401, { error: 'Password needed' });
  if (route === 'profiles') {
    // Portal profiles (and previously typed portals/MACs) kept in an encrypted cookie, so they come back
    // when the browser's storage is cleared or the app is opened from a home-screen icon.
    if (req.method === 'POST') {
      const data = await readJson(req);
      const cookies = profileCookies(JSON.stringify({ profiles: data.profiles || [], history: data.history || {} }), req);
      if (!cookies) return send(res, 413, { error: 'Too many profiles to keep in a cookie' });
      return send(res, 200, { ok: true }, { 'Set-Cookie': cookies });
    }
    const raw = readProfileCookie(req);
    let data = { profiles: [], history: {} };
    if (raw) try { data = JSON.parse(raw); } catch {}
    return send(res, 200, data);
  }
  if (route === 'defaults') {
    const mac = normalizeMac(url.searchParams.get('mac') || '');
    const model = url.searchParams.get('model') || 'MAG250';
    return send(res, 200, { serial: defaultSerial(mac), deviceId: defaultDeviceId(mac), userAgent: defaultUserAgent(model) });
  }

  const e = clientFor(req);
  const c = e.client;
  switch (route) {
    case 'connect': {
      c.loggedIn = false;
      await c.login();
      const account = await c.accountInfo().catch(() => [['MAC', c.mac]]);
      return send(res, 200, { ok: true, account });
    }
    case 'account': return send(res, 200, { account: await c.accountInfo() });
    case 'keepalive': await c.keepAlive(); return send(res, 200, { ok: true });
    case 'live': {
      const fresh = url.searchParams.get('refresh') === '1';
      if (!e.live || fresh || Date.now() - e.live.at > 30 * 60e3) {
        const [genres, channels] = await Promise.all([c.liveGenres().catch(() => []), c.allChannels()]);
        e.live = { at: Date.now(), genres, channels };
      }
      return send(res, 200, { genres: e.live.genres, channels: e.live.channels });
    }
    case 'epg': {
      const ids = (url.searchParams.get('ids') || '').split(',').filter(Boolean).slice(0, 40);
      const size = Math.min(Number(url.searchParams.get('size') || 10), 40);
      const out = {};
      for (let i = 0; i < ids.length; i += 8) {
        await Promise.all(ids.slice(i, i + 8).map(async (id) => { out[id] = await c.shortEpg(id, size).catch(() => []); }));
      }
      return send(res, 200, out);
    }
    case 'vod/categories': return send(res, 200, { categories: await c.vodCategories(url.searchParams.get('kind') === 'series' ? 'series' : 'movie') });
    case 'vod/list': {
      const kind = url.searchParams.get('kind') === 'series' ? 'series' : 'movie';
      return send(res, 200, await c.vodPage(kind, url.searchParams.get('cat') || '', Number(url.searchParams.get('page') || 1), url.searchParams.get('search') || '', url.searchParams.get('keepShows') === '1'));
    }
    case 'vod/seasons': {
      if (req.method !== 'POST') break;
      const item = await readJson(req);
      return send(res, 200, { seasons: await c.seasons(item) });
    }
    case 'play': {
      if (req.method !== 'POST') break;
      const { kind, cmd, episode } = await readJson(req);
      const link = kind === 'live' ? await c.liveLink(cmd) : await c.vodLink(cmd, episode);
      log('play', `${kind} -> ${hostOf(link)} (${streamType(link) || 'unknown type'})`);
      if (!/^https?:\/\//i.test(link)) throw Object.assign(new Error(`The portal sent a link this app can't play: ${link.slice(0, 120)}`), { status: 502 });
      const tok = registerStream(link, c.playbackHeaders());
      streams.get(tok).live = kind === 'live';
      let type = streamType(link) || (kind === 'live' ? 'ts' : 'mp4');
      const name = type === 'hls' ? 'index.m3u8' : type === 'ts' ? 'live.ts' : type === 'mp4' ? 'video.mp4' : 'video';
      const src = `/s/${tok}/${name}`;
      let castSrc = src, castType = type === 'hls' ? 'application/x-mpegURL' : type === 'mp4' ? 'video/mp4' : type === 'webm' ? 'video/webm' : '';
      if ((type === 'ts' || type === 'other') && HAS_FFMPEG) { castSrc = `/cast/${tok}/index.m3u8`; castType = 'application/x-mpegURL'; }
      return send(res, 200, {
        src, type, castSrc, castType: castType || 'video/mp4', direct: link,
        hlsSrc: HAS_FFMPEG ? `/cast/${tok}/index.m3u8` : '', live: kind === 'live',
      });
    }
  }
  return send(res, 404, { error: 'Unknown call' });
}

// ---------------------------------------------------------------- static files

function serveStatic(req, res, url) {
  let p = decodeURIComponent(url.pathname);
  if (p === '/') p = '/index.html';
  const file = path.normalize(path.join(PUBLIC_DIR, p));
  if (!file.startsWith(PUBLIC_DIR)) return send(res, 403, 'Forbidden');
  fs.stat(file, (err, st) => {
    if (err || !st.isFile()) {
      // Single page app: unknown paths get the app.
      if (!path.extname(p)) return serveStatic(req, res, new URL('/', url));
      return send(res, 404, 'Not found');
    }
    const ext = path.extname(file);
    res.writeHead(200, {
      'Content-Type': MIME[ext] || 'application/octet-stream', 'Content-Length': st.size,
      'Cache-Control': ext === '.html' ? 'no-cache' : (p.startsWith('/vendor/') ? 'public, max-age=604800' : 'no-cache'),
    });
    if (req.method === 'HEAD') return res.end();
    fs.createReadStream(file).pipe(res);
  });
}

// ---------------------------------------------------------------- server

const server = http.createServer(async (req, res) => {
  let url;
  try { url = new URL(req.url, 'http://x'); } catch { return send(res, 400, 'Bad request'); }
  try {
    if (req.method === 'OPTIONS') return send(res, 204, '', cors);
    if (url.pathname.startsWith('/s/')) {
      const [, , tok, ...rest] = url.pathname.split('/');
      return await relay(req, res, tok, rest.join('/'));
    }
    if (url.pathname.startsWith('/cast/')) {
      const [, , tok, file] = url.pathname.split('/');
      return await serveCast(req, res, tok, file || '');
    }
    if (url.pathname.startsWith('/api/')) return await api(req, res, url);
    return serveStatic(req, res, url);
  } catch (e) {
    log('error', `${url.pathname.startsWith('/api/') ? url.pathname : 'request'}: ${String(e.message || e).split('\n')[0].replace(/([0-9A-F]{2}:){5}[0-9A-F]{2}/gi, 'MAC')}`);
    if (res.headersSent) return res.destroy();
    send(res, errorStatus(e), { error: e.message || String(e), refused: e instanceof PortalRefused });
  }
});
server.requestTimeout = 0;
server.listen(PORT, HOST, () => {
  console.log(`Lodestar Web ${VERSION} is running.`);
  console.log(`  On this computer:  http://localhost:${PORT}`);
  for (const u of lanUrls()) console.log(`  On your network:   ${u}`);
  if (PUBLIC_URL) console.log(`  Public address:    ${PUBLIC_URL}`);
  console.log(PASSWORD ? '  Password: on' : '  Password: off (set LODESTAR_PASSWORD to turn it on)');
  console.log(HAS_FFMPEG ? '  ffmpeg: found (live .ts channels can be cast)' : '  ffmpeg: not found (casting live .ts channels needs it)');
});
const cleanup = async () => {
  await Promise.race([syncStore.flush().catch(() => {}), new Promise((r) => setTimeout(r, 4000))]);
  for (const c of casts.values()) try { c.proc.kill('SIGKILL'); } catch {} fs.rmSync(CAST_DIR, { recursive: true, force: true }); process.exit(0); };
process.on('SIGINT', cleanup);
process.on('SIGTERM', cleanup);

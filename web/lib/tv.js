// Plays on a Chromecast from the server, for browsers that can't cast themselves (every browser on an iPhone).
// Finds Cast devices on the server's own network (mDNS) and talks to them (Cast v2: JSON messages in a small
// protobuf envelope over TLS, port 8009). No dependencies.
'use strict';
const dgram = require('dgram');
const os = require('os');
const tls = require('tls');

const RECEIVER = 'CC1AD845'; // Google's Default Media Receiver
const NS = {
  connection: 'urn:x-cast:com.google.cast.tp.connection', heartbeat: 'urn:x-cast:com.google.cast.tp.heartbeat',
  receiver: 'urn:x-cast:com.google.cast.receiver', media: 'urn:x-cast:com.google.cast.media',
};
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

// ---------------------------------------------------------------- finding devices

const SERVICE = '_googlecast._tcp.local';

function query() {
  const name = Buffer.concat([...SERVICE.split('.').map((l) => Buffer.concat([Buffer.from([l.length]), Buffer.from(l)])), Buffer.from([0])]);
  // One question: PTR, class IN, with the "answer me directly" bit.
  return Buffer.concat([Buffer.from([0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0]), name, Buffer.from([0, 12, 0x80, 1])]);
}

function readName(b, at) {
  const parts = [];
  let end = -1;
  for (let hops = 0; hops < 64; hops++) {
    const n = b[at];
    if (n === undefined) throw new Error('short packet');
    if ((n & 0xc0) === 0xc0) { if (end < 0) end = at + 2; at = ((n & 0x3f) << 8) | b[at + 1]; continue; }
    if (!n) { if (end < 0) end = at + 1; return { name: parts.join('.'), end }; }
    parts.push(b.toString('utf8', at + 1, at + 1 + n));
    at += n + 1;
  }
  throw new Error('bad name');
}

/** The TVs in one mDNS answer: [{ id, name, model, host, port }]. Speakers (no picture) are left out. */
function parseAnswer(b, from) {
  let at = 12;
  for (let i = b.readUInt16BE(4); i > 0; i--) at = readName(b, at).end + 4;
  const srv = new Map(), txt = new Map(), a = new Map();
  for (let i = b.readUInt16BE(6) + b.readUInt16BE(8) + b.readUInt16BE(10); i > 0 && at < b.length; i--) {
    const { name, end } = readName(b, at);
    const type = b.readUInt16BE(end), len = b.readUInt16BE(end + 8), d = end + 10;
    if (type === 33) srv.set(name, { port: b.readUInt16BE(d + 4), target: readName(b, d + 6).name });
    else if (type === 1) a.set(name, [...b.subarray(d, d + 4)].join('.'));
    else if (type === 16) {
      const t = {};
      for (let p = d; p < d + len; p += b[p] + 1) { const s = b.toString('utf8', p + 1, p + 1 + b[p]), eq = s.indexOf('='); if (eq > 0) t[s.slice(0, eq)] = s.slice(eq + 1); }
      txt.set(name, t);
    }
    at = d + len;
  }
  const out = [];
  for (const [name, t] of txt) {
    const s = srv.get(name);
    if (!name.endsWith(SERVICE) || !s || !t.id) continue;
    if (t.ca && !(Number(t.ca) & 1)) continue;
    out.push({ id: t.id, name: t.fn || 'Chromecast', model: t.md || '', host: a.get(s.target) || from, port: s.port });
  }
  return out;
}

function scan(ms) {
  const found = new Map();
  const socks = [];
  for (const list of Object.values(os.networkInterfaces())) for (const i of list || []) {
    if (i.family !== 'IPv4' || i.internal) continue;
    const s = dgram.createSocket('udp4');
    socks.push(s);
    s.on('error', () => {});
    s.on('message', (b, r) => { try { for (const d of parseAnswer(b, r.address)) found.set(d.id, d); } catch {} });
    s.bind(0, i.address, () => {
      try { s.setMulticastInterface(i.address); } catch {}
      const ask = () => { try { s.send(query(), 5353, '224.0.0.251', () => {}); } catch {} };
      ask();
      for (const k of [0.25, 0.5]) setTimeout(ask, ms * k).unref();
    });
  }
  return sleep(ms).then(() => { for (const s of socks) try { s.close(); } catch {} return [...found.values()]; });
}

// ---------------------------------------------------------------- talking to one device

const varint = (n) => { const o = []; while (n > 127) { o.push((n & 127) | 128); n = Math.floor(n / 128); } o.push(n); return Buffer.from(o); };
const field = (n, s) => { const d = Buffer.from(s); return Buffer.concat([Buffer.from([(n << 3) | 2]), varint(d.length), d]); };
function encode(src, dst, ns, json) {
  const body = Buffer.concat([Buffer.from([8, 0]), field(2, src), field(3, dst), field(4, ns), Buffer.from([40, 0]), field(6, JSON.stringify(json))]);
  const head = Buffer.alloc(4);
  head.writeUInt32BE(body.length);
  return Buffer.concat([head, body]);
}
function decode(b) {
  const f = {};
  let at = 0;
  const num = () => { let n = 0, m = 1, c; do { c = b[at++]; if (c === undefined) throw new Error('short message'); n += (c & 127) * m; m *= 128; } while (c & 128); return n; };
  while (at < b.length) {
    const tag = num();
    if ((tag & 7) === 0) f[tag >> 3] = num();
    else if ((tag & 7) === 2) { const n = num(); f[tag >> 3] = b.toString('utf8', at, at + n); at += n; }
    else throw new Error('unknown message');
  }
  return { src: f[2], dst: f[3], ns: f[4], data: f[6] ? JSON.parse(f[6]) : {} };
}

class Link {
  constructor(device, { onMedia = () => {}, onGone = () => {} }) {
    Object.assign(this, { device, onMedia, onGone, id: 1, waits: new Map(), app: null, media: null, dead: false, heard: Date.now() });
  }
  open() {
    return new Promise((ok, no) => {
      // Cast devices use self-signed certificates.
      const s = this.sock = tls.connect({ host: this.device.host, port: this.device.port, rejectUnauthorized: false });
      const timer = setTimeout(() => { this.close(); no(new Error(`${this.device.name} didn't answer`)); }, 7000);
      let buf = Buffer.alloc(0);
      s.on('secureConnect', () => {
        clearTimeout(timer);
        this.localAddress = s.localAddress;
        this.send('receiver-0', NS.connection, { type: 'CONNECT' });
        this.beat = setInterval(() => {
          if (Date.now() - this.heard > 20e3) return this.close();
          this.send('receiver-0', NS.heartbeat, { type: 'PING' });
        }, 5000);
        ok();
      });
      s.on('data', (d) => {
        this.heard = Date.now();
        buf = Buffer.concat([buf, d]);
        while (buf.length >= 4) {
          const n = buf.readUInt32BE(0);
          if (n > 1e6) return this.close();
          if (buf.length < n + 4) break;
          const m = buf.subarray(4, n + 4);
          buf = buf.subarray(n + 4);
          try { this.got(decode(m)); } catch {}
        }
      });
      s.on('error', (e) => { clearTimeout(timer); no(new Error(`${this.device.name} can't be reached (${e.code || e.message})`)); });
      s.on('close', () => { clearTimeout(timer); this.close(); });
    });
  }
  send(dst, ns, data) { if (!this.dead) this.sock.write(encode('lodestar', dst, ns, data)); }
  ask(dst, ns, data, ms = 10e3) {
    const requestId = this.id++;
    return new Promise((ok, no) => {
      const timer = setTimeout(() => { this.waits.delete(requestId); no(new Error(`${this.device.name} didn't answer`)); }, ms);
      this.waits.set(requestId, { ok: (d) => { clearTimeout(timer); ok(d); }, no: (e) => { clearTimeout(timer); no(e); } });
      this.send(dst, ns, { ...data, requestId });
    });
  }
  got({ src, ns, data }) {
    if (data.type === 'PING') return this.send(src, NS.heartbeat, { type: 'PONG' });
    if (ns === NS.connection && data.type === 'CLOSE' && this.app && src === this.app.transportId) return this.close();
    if (data.type === 'RECEIVER_STATUS') {
      const mine = ((data.status || {}).applications || []).find((x) => x.appId === RECEIVER);
      // Someone stopped it, or opened another app on the TV.
      if (this.app && (!mine || mine.sessionId !== this.app.sessionId)) { this.waits.get(data.requestId)?.ok(data); return this.close(); }
    }
    if (data.type === 'MEDIA_STATUS') for (const m of data.status || []) {
      // What played before also reports that it ended; that isn't about what plays now.
      if (m.mediaSessionId < (this.media ? this.media.mediaSessionId : this.oldId || 0)) continue;
      if (!this.media && m.mediaSessionId === this.oldId) continue;
      const same = this.media && this.media.mediaSessionId === m.mediaSessionId;
      this.media = { ...(same ? this.media : {}), ...m, heardAt: Date.now() };
      this.onMedia();
    }
    const w = this.waits.get(data.requestId);
    if (w) { this.waits.delete(data.requestId); w.ok(data); }
  }
  /** Joins the media player on the TV, opening it if it isn't there. */
  async launch() {
    const find = (d) => ((d.status || {}).applications || []).find((x) => x.appId === RECEIVER);
    let app = find(await this.ask('receiver-0', NS.receiver, { type: 'GET_STATUS' }));
    if (!app) {
      const d = await this.ask('receiver-0', NS.receiver, { type: 'LAUNCH', appId: RECEIVER }, 20e3);
      app = find(d);
      for (let i = 0; !app && i < 20; i++) { await sleep(500); app = find(await this.ask('receiver-0', NS.receiver, { type: 'GET_STATUS' })); }
      if (!app) throw new Error(`${this.device.name} wouldn't open its player`);
    }
    this.app = app;
    this.send(app.transportId, NS.connection, { type: 'CONNECT' });
  }
  async load(media, currentTime) {
    if (this.media) this.oldId = this.media.mediaSessionId;
    this.media = null;
    const d = await this.ask(this.app.transportId, NS.media, { type: 'LOAD', sessionId: this.app.sessionId, media, autoplay: true, ...(currentTime ? { currentTime } : {}) }, 30e3);
    if (d.type !== 'MEDIA_STATUS') throw new Error(`${this.device.name} couldn't play it${d.detailedErrorCode ? ` (error ${d.detailedErrorCode})` : ''}`);
    this.mediaId = d.status && d.status[0] && d.status[0].mediaSessionId;
  }
  command(type, extra = {}) { return this.ask(this.app.transportId, NS.media, { type, mediaSessionId: this.mediaId, ...extra }); }
  stopApp() { return this.ask('receiver-0', NS.receiver, { type: 'STOP', sessionId: this.app.sessionId }, 5000); }
  close() {
    if (this.dead) return;
    this.dead = true;
    clearInterval(this.beat);
    for (const w of this.waits.values()) w.no(new Error(`The connection to ${this.device.name} closed`));
    this.waits.clear();
    this.sock.destroy();
    this.onGone();
  }
}

// ---------------------------------------------------------------- what's playing

class Tvs {
  /** [fixed]: "Name=host:port,…" for networks where devices can't be found by themselves. */
  constructor({ fixed = '', log = () => {} } = {}) {
    this.log = log;
    this.fixed = fixed.split(',').map((x) => /^\s*(.+?)=([^:=]+)(?::(\d+))?\s*$/.exec(x)).filter(Boolean)
      .map((m) => ({ id: `fixed-${m[2]}-${m[3] || 8009}`, name: m[1], model: '', host: m[2], port: Number(m[3] || 8009), fixed: true }));
    this.known = new Map(); // id -> device with .seenAt
    this.scannedAt = 0;
    this.job = null;
  }
  async devices(fresh = false) {
    if (!this.scanning && Date.now() - this.scannedAt > (fresh ? 5e3 : 300e3)) {
      this.scanning = scan(2000).then((l) => {
        this.scannedAt = Date.now();
        for (const d of l) this.known.set(d.id, { ...d, seenAt: Date.now() });
        for (const [k, d] of this.known) if (Date.now() - d.seenAt > 30 * 60e3) this.known.delete(k);
      }).finally(() => { this.scanning = null; });
    }
    if (this.scanning) await this.scanning;
    return [...this.fixed, ...[...this.known.values()].sort((a, b) => a.name.localeCompare(b.name))];
  }
  /** What the page needs to show; null when nothing is on. */
  now() {
    const j = this.job;
    if (!j) return null;
    const m = (j.link && j.link.media) || {};
    const moved = j.state === 'playing' && m.heardAt ? (Date.now() - m.heardAt) / 1000 : 0;
    return { device: j.device.id, deviceName: j.device.name, src: j.src, title: j.title, live: j.live, state: j.state, error: j.error || '',
      time: (m.currentTime || 0) + moved, duration: (m.media && m.media.duration) || j.duration || 0 };
  }
  /**
   * Starts [what] on a TV and returns at once; now() tells how it goes. [ways] are functions that get the
   * server's address on the TV's network and return { media, seen, label } (or null to skip), tried in order until one plays.
   */
  async play(id, what, ways, onEnd) {
    const device = (await this.devices()).find((d) => d.id === id) || (await this.devices(true)).find((d) => d.id === id);
    if (!device) throw Object.assign(new Error('That TV isn\'t on the network any more.'), { status: 404 });
    const old = this.job;
    const j = this.job = { ...what, device, state: 'starting', onEnd, link: null };
    if (old) {
      // Same TV: keep the player open and just change what it plays.
      if (old.link && !old.link.dead && old.device.id === id) { j.link = old.link; old.link = null; }
      this.end(old, true);
    }
    this.run(j, ways).catch((e) => {
      if (this.job !== j) return;
      j.state = 'error';
      j.error = e.message;
      this.log('tv', `${device.name}: ${e.message}`);
      j.onEnd();
    });
  }
  async run(j, ways) {
    if (!j.link) { j.link = new Link(j.device, {}); await j.link.open(); }
    const link = j.link;
    link.onGone = () => { if (this.job === j) { if (j.state === 'starting') return; this.job = null; } j.onEnd(); };
    link.onMedia = () => this.update(j);
    if (!link.app) await link.launch();
    let last;
    for (const way of ways) {
      if (this.job !== j) return;
      try {
        const go = await way(link.localAddress);
        if (this.job !== j) return;
        if (!go) continue;
        const { media, seen, label } = go;
        await link.load(media, j.live ? 0 : j.startAt);
        await this.playing(j, seen);
        if (this.job !== j) return;
        this.log('tv', `${j.device.name} is playing (${label})`);
        this.update(j);
        if (j.state === 'starting') j.state = 'playing';
        return;
      } catch (e) {
        last = e;
        if (this.job !== j) return;
        this.log('tv', `${j.device.name}: ${e.message}`);
        if (link.dead) break;
      }
    }
    throw last;
  }
  async playing(j, seen) {
    for (let i = 0; i < 100; i++) {
      const m = j.link.media;
      if (this.job !== j) return;
      if (j.link.dead) throw new Error(`The connection to ${j.device.name} closed`);
      if (m && (m.playerState === 'PLAYING' || m.playerState === 'PAUSED')) return;
      if (m && m.playerState === 'IDLE' && m.idleReason === 'ERROR') throw new Error(seen() ? `${j.device.name} fetched the video but couldn't play it` : `${j.device.name} couldn't fetch the video`);
      if (i >= 40 && !seen()) throw new Error(`${j.device.name} never asked for the video`);
      await sleep(250);
    }
    throw new Error(`${j.device.name} didn't start playing in time`);
  }
  update(j) {
    const m = j.link && j.link.media;
    if (!m || j.state === 'error' || (j.state === 'starting' && m.playerState !== 'PLAYING' && m.playerState !== 'PAUSED')) return;
    if (m.media && m.media.duration) j.duration = m.media.duration;
    const s = { PLAYING: 'playing', PAUSED: 'paused', BUFFERING: 'buffering', LOADING: 'buffering' }[m.playerState];
    if (s) j.state = s;
    else if (m.playerState === 'IDLE' && m.idleReason === 'FINISHED') { j.state = 'ended'; j.onEnd(); }
    else if (m.playerState === 'IDLE' && m.idleReason === 'ERROR') { j.state = 'error'; j.error = `${j.device.name} stopped playing it`; j.onEnd(); }
  }
  end(j, stopApp) {
    if (j.link && !j.link.dead) {
      const l = j.link;
      l.onGone = () => {};
      (stopApp && l.app ? l.stopApp().catch(() => {}) : Promise.resolve()).then(() => l.close());
    }
    j.onEnd();
  }
  async control(action, value) {
    const j = this.job;
    if (!j) return;
    if (action === 'stop') { this.job = null; return this.end(j, true); }
    if (!j.link || j.link.dead || !j.link.mediaId) return;
    if (action === 'pause') await j.link.command('PAUSE');
    else if (action === 'play') await j.link.command('PLAY');
    else if (action === 'seek' && Number.isFinite(value) && !j.live) await j.link.command('SEEK', { currentTime: Math.max(0, value) });
    else throw Object.assign(new Error('Unknown action'), { status: 400 });
  }
}

module.exports = { Tvs, parseAnswer, encode, decode, NS, RECEIVER };

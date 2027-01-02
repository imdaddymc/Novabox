// A pretend Chromecast for testing lib/tv.js: same protocol over TLS, and it really fetches what it's told to play.
// node tools/fake-tv.js [port]   then start the server with LODESTAR_TVS="Test TV=127.0.0.1:8909"
'use strict';
const tls = require('tls'), fs = require('fs'), os = require('os'), path = require('path');
const { execFileSync } = require('child_process');
const { encode, decode, NS, RECEIVER } = require('../lib/tv');

function fakeTv({ port = 8909, refuse = () => false, log = () => {} } = {}) {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'faketv-'));
  execFileSync('openssl', ['req', '-x509', '-newkey', 'rsa:2048', '-nodes', '-days', '2', '-subj', '/CN=tv', '-keyout', `${dir}/k`, '-out', `${dir}/c`], { stdio: 'ignore' });
  const tv = { loads: [], launches: 0, app: null, media: null, n: 0 };
  const socks = new Set();
  const all = (src, ns, d) => { for (const s of socks) s.write(encode(src, '*', ns, d)); };
  const status = (requestId = 0) => ({ type: 'RECEIVER_STATUS', requestId, status: { applications: tv.app ? [tv.app] : [] } });
  const mstatus = (requestId = 0, m = tv.media) => ({ type: 'MEDIA_STATUS', requestId, status: m ? [{ ...m }] : [] });
  tv.stopApp = () => { tv.app = null; tv.media = null; all('receiver-0', NS.receiver, status()); };
  tv.server = tls.createServer({ key: fs.readFileSync(`${dir}/k`), cert: fs.readFileSync(`${dir}/c`) }, (s) => {
    socks.add(s);
    s.on('close', () => socks.delete(s)); s.on('error', () => {});
    let buf = Buffer.alloc(0);
    s.on('data', (d) => {
      buf = Buffer.concat([buf, d]);
      while (buf.length >= 4 && buf.length >= buf.readUInt32BE(0) + 4) { const n = buf.readUInt32BE(0); const m = decode(buf.subarray(4, n + 4)); buf = buf.subarray(n + 4); on(m); }
    });
    const reply = (m, d) => s.write(encode(m.dst, m.src, m.ns, d));
    async function on(m) {
      const d = m.data;
      if (d.type === 'PING') return reply(m, { type: 'PONG' });
      if (m.ns === NS.receiver) {
        if (d.type === 'LAUNCH') { tv.launches++; tv.app = { appId: RECEIVER, sessionId: `s${tv.launches}`, transportId: `t${tv.launches}` }; }
        if (d.type === 'STOP') { tv.app = null; tv.media = null; }
        return reply(m, status(d.requestId));
      }
      if (m.ns !== NS.media) return;
      if (d.type === 'LOAD') {
        tv.loads.push(d.media);
        if (tv.media && tv.media.playerState !== 'IDLE') { tv.media = { ...tv.media, playerState: 'IDLE', idleReason: 'INTERRUPTED' }; all(tv.app.transportId, NS.media, mstatus()); }
        const me = tv.media = { mediaSessionId: ++tv.n, playerState: 'BUFFERING', currentTime: d.currentTime || 0, media: d.media };
        reply(m, mstatus(d.requestId));
        let ok = false;
        try {
          if (refuse(d.media, tv.loads.length) === 'never') return;
          const get = (u) => fetch(u, { headers: { 'User-Agent': 'Mozilla/5.0 CrKey/1.56' } });
          const r = await get(d.media.contentId);
          ok = r.ok;
          if (/m3u8/.test(d.media.contentId)) { const seg = (await r.text()).split('\n').find((l) => l && !l.startsWith('#')); ok = ok && !!seg && (await get(new URL(seg, d.media.contentId))).ok; } else r.body.cancel();
          if (refuse(d.media, tv.loads.length)) ok = false;
        } catch (e) { log(e.message); }
        if (tv.media !== me) return;
        Object.assign(me, ok ? { playerState: 'PLAYING', media: { ...d.media, duration: d.media.streamType === 'LIVE' ? -1 : 60 } } : { playerState: 'IDLE', idleReason: 'ERROR' });
        log(`${me.playerState} ${d.media.metadata.title} ${d.media.contentId.replace(/\/(cast|s)\/[^/]+/, '/$1/…')}`);
        return tv.app && all(tv.app.transportId, NS.media, mstatus());
      }
      if (tv.media) {
        if (d.type === 'PAUSE') tv.media.playerState = 'PAUSED';
        if (d.type === 'PLAY') tv.media.playerState = 'PLAYING';
        if (d.type === 'SEEK') tv.media.currentTime = d.currentTime;
      }
      reply(m, mstatus(d.requestId));
    }
  });
  tv.ready = new Promise((r) => tv.server.listen(port, '127.0.0.1', () => { tv.port = tv.server.address().port; r(tv); }));
  tv.close = () => { for (const s of socks) s.destroy(); tv.server.close(); fs.rmSync(dir, { recursive: true, force: true }); };
  return tv;
}
module.exports = { fakeTv };
if (require.main === module) fakeTv({ port: Number(process.argv[2] || 8909), log: console.log }).ready.then((t) => console.log(`Fake TV on port ${t.port}`));

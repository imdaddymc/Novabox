'use strict';
const test = require('node:test');
const assert = require('node:assert');
const http = require('http');
const { Tvs, parseAnswer, encode, decode } = require('../lib/tv');
const { fakeTv } = require('../tools/fake-tv');

const until = async (f, ms = 8000) => { const t = Date.now(); while (!f()) { if (Date.now() - t > ms) throw new Error('timed out'); await new Promise((r) => setTimeout(r, 20)); } };

/** A fake TV, a Tvs pointed at it and a stream server; play(title, ways) starts something. */
async function setup(t, refuse) {
  const tv = await fakeTv({ port: 0, refuse }).ready;
  const web = http.createServer((q, r) => r.end('x')).listen(0, '127.0.0.1');
  await new Promise((r) => web.once('listening', r));
  const tvs = new Tvs({ fixed: `Test TV=127.0.0.1:${tv.port}` });
  tvs.scannedAt = Date.now();
  const [d] = await tvs.devices();
  t.after(() => { if (tvs.job) tvs.end(tvs.job, false); tv.close(); web.closeAllConnections(); web.close(); });
  const ended = [];
  const way = (name, seen = true) => async () => ({ media: { contentId: `http://127.0.0.1:${web.address().port}/${name}`, contentType: 'video/mp4', streamType: 'LIVE', metadata: { title: name } }, seen: () => seen, label: name });
  const play = (title, ways) => tvs.play(d.id, { src: title, title, live: true }, ways, () => ended.push(title));
  return { tv, tvs, way, play, ended, state: () => tvs.now() && tvs.now().state };
}

test('messages survive the envelope, long ones too', () => {
  const m = decode(encode('a', 'b', 'ns', { text: 'é'.repeat(300) }).subarray(4));
  assert.deepEqual(m, { src: 'a', dst: 'b', ns: 'ns', data: { text: 'é'.repeat(300) } });
});

test('reads a Chromecast from an mDNS answer, and skips speakers', () => {
  const name = (s) => Buffer.concat([...s.split('.').map((l) => Buffer.concat([Buffer.from([l.length]), Buffer.from(l)])), Buffer.from([0])]);
  const rr = (n, type, data) => { const h = Buffer.alloc(10); h.writeUInt16BE(type, 0); h.writeUInt16BE(1, 2); h.writeUInt16BE(data.length, 8); return Buffer.concat([name(n), h, data]); };
  const answer = (ca) => {
    const inst = 'Ultra-1._googlecast._tcp.local';
    const head = Buffer.from([0, 0, 0x84, 0, 0, 0, 0, 1, 0, 0, 0, 3]);
    const txt = Buffer.concat(['id=abc', 'fn=Bedroom TV', 'md=Chromecast Ultra', `ca=${ca}`].map((s) => Buffer.concat([Buffer.from([s.length]), Buffer.from(s)])));
    return Buffer.concat([head, rr('_googlecast._tcp.local', 12, name(inst)), rr(inst, 16, txt), rr(inst, 33, Buffer.concat([Buffer.from([0, 0, 0, 0, 0x1f, 0x49]), name('x.local')])), rr('x.local', 1, Buffer.from([192, 168, 18, 12]))]);
  };
  assert.deepEqual(parseAnswer(answer(201221), '1.1.1.1'), [{ id: 'abc', name: 'Bedroom TV', model: 'Chromecast Ultra', host: '192.168.18.12', port: 8009 }]);
  assert.deepEqual(parseAnswer(answer(199172), '1.1.1.1'), []);
});

test('plays, pauses, changes channel in the same player, and stops', async (t) => {
  const { tv, tvs, way, play, ended, state } = await setup(t);
  await play('one', [way('one')]);
  await until(() => state() === 'playing');
  await tvs.control('pause');
  assert.equal(state(), 'paused');
  await play('two', [way('two')]);
  await until(() => state() === 'playing');
  assert.equal(tvs.now().title, 'two');
  assert.equal(tv.launches, 1);
  assert.deepEqual(ended, ['one']);
  await tvs.control('stop');
  assert.equal(tvs.now(), null);
  await until(() => !tv.app);
  assert.ok(ended.includes('two'));
});

test('tries the next way after a refusal, and gives the reason when all fail', async (t) => {
  const { tv, tvs, way, play, state } = await setup(t, (m) => /bad/.test(m.contentId));
  await play('x', [way('bad'), async () => null, way('good')]);
  await until(() => state() === 'playing');
  assert.equal(tv.loads.length, 2);
  await play('y', [way('bad1'), way('bad2')]);
  await until(() => state() === 'error');
  assert.match(tvs.now().error, /fetched the video but couldn't play it/);
});

test('notices when someone else stops it on the TV', async (t) => {
  const { tv, tvs, way, play, ended, state } = await setup(t);
  await play('one', [way('one')]);
  await until(() => state() === 'playing');
  tv.stopApp();
  await until(() => tvs.now() === null);
  assert.deepEqual(ended, ['one']);
});

test('says so when the TV is off', async (t) => {
  const { tv, tvs, way, play, state } = await setup(t);
  tv.close();
  await play('one', [way('one')]);
  await until(() => state() === 'error');
  assert.match(tvs.now().error, /Test TV can't be reached/);
});

'use strict';
const test = require('node:test');
const assert = require('node:assert');
const { merge, normalizeCode } = require('../lib/sync');

test('codes', () => {
  assert.strictEqual(normalizeCode('k7qm-2xra'), 'K7QM2XRA');
  assert.strictEqual(normalizeCode('K7QM2XR'), null);
  assert.strictEqual(normalizeCode('K7QM2XR0'), null); // 0 is never used
});

test('newest list wins, join unions', () => {
  const a = { lists: { p: { favCh: { at: 5, items: [{ id: '1' }] } } } };
  const b = { lists: { p: { favCh: { at: 9, items: [{ id: '2' }] } } } };
  assert.deepStrictEqual(merge(a, b).lists.p.favCh.items, [{ id: '2' }]);
  assert.deepStrictEqual(merge(b, a).lists.p.favCh.items, [{ id: '2' }]);
  assert.deepStrictEqual(merge(a, b, { join: true }).lists.p.favCh.items.map((x) => x.id), ['2', '1']);
});

test('progress merges per entry and keeps fields from the older copy', () => {
  const a = { progress: { p: { 'm:1': { at: 5, pos: 10, cmd: 'x' }, 'm:2': { at: 9, pos: 3 } } } };
  const b = { progress: { p: { 'm:1': { at: 8, pos: 50, season: null } } } };
  const m = merge(a, b).progress.p;
  assert.strictEqual(m['m:1'].pos, 50);
  assert.strictEqual(m['m:1'].cmd, 'x');
  assert.strictEqual(m['m:2'].pos, 3);
});

test('profile tombstones win when newer', () => {
  const a = { profiles: { k: { at: 1, data: { name: 'A' } } } };
  const b = { profiles: { k: { at: 2, del: true } } };
  assert.strictEqual(merge(a, b).profiles.k.del, true);
  assert.strictEqual(merge(undefined, a).profiles.k.data.name, 'A');
});

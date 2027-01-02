'use strict';
const test = require('node:test');
const assert = require('node:assert');
const { StalkerClient } = require('../lib/stalker');

// Continue watching only trusts "the next season" or "no more episodes" when the whole list arrived.
const client = (broken) => {
  const c = new StalkerClient({ portalUrl: 'http://x/c/', mac: '00:1A:79:00:00:01' });
  c.call = async (q) => {
    if (q.season_id === '0') return { js: { data: [1, 2, 3].map((n) => ({ id: `9:${n}`, name: `Season ${n}`, season_number: String(n) })) } };
    if (q.season_id === broken) throw new Error('timeout');
    return { js: { total_items: 2, data: [1, 2].map((n) => ({ id: String(n), name: `Episode ${n}`, series_number: String(n), cmd: 'x' })) } };
  };
  return c;
};
const item = { id: '9', kind: 'series', source: 'movie', categoryId: '13' };

test('all seasons answered: whole', async () => {
  const r = await client().seasons(item);
  assert.equal(r.seasons.length, 3);
  assert.equal(r.whole, true);
});
test('a season that failed is left out, and the list is not whole', async () => {
  const r = await client('9:2').seasons(item);
  assert.deepEqual(r.seasons.map((s) => s.name), ['Season 1', 'Season 3']);
  assert.equal(r.whole, false);
});

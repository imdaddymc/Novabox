#!/usr/bin/env node
// A small fake Stalker portal for trying Lodestar Web without a provider.
// node tools/demo-portal.js  ->  portal URL http://localhost:8099/c/  (any MAC)
// Needs ffmpeg for the test streams.
'use strict';
const http = require('http');
const fs = require('fs');
const os = require('os');
const path = require('path');
const { spawn, spawnSync } = require('child_process');

const PORT = Number(process.env.DEMO_PORT || 8099);
const DIR = fs.mkdtempSync(path.join(os.tmpdir(), 'demo-portal-'));
const base = `http://localhost:${PORT}`;

const genres = [{ id: '1', title: 'News' }, { id: '2', title: 'Sports' }, { id: '3', title: 'Entertainment' }, { id: '4', title: 'Kids' }];
const names = ['Lodestar News', 'World Report', 'Arena Sports 1', 'Arena Sports 2', 'Cinema One', 'Drama House', 'Comedy Central Park', 'Kids Planet', 'Cartoon Bay', 'Nature HD', 'Music Box', 'Business Today'];
const channels = names.map((name, i) => ({
  id: String(100 + i), name, number: String(i + 1), tv_genre_id: String([1, 1, 2, 2, 3, 3, 3, 4, 4, 3, 3, 1][i]),
  cmd: i % 3 === 0 ? `ffmpeg ${base}/live/${i}/index.m3u8` : `ffmpeg ${base}/play/live.php?stream=${i}&extension=ts`, logo: '',
}));
const films = ['Midnight Harbor', 'The Last Orbit', 'Paper Kings', 'Red Canyon', 'Silent Tide', 'Northbound', 'Glass City', 'Echo Park', 'Iron Garden', 'Summer of 89', 'Blue Meridian', 'The Long Road'];
const vodCats = [{ id: '10', title: 'Action' }, { id: '11', title: 'Drama' }, { id: '12', title: 'Comedy' }, { id: '13', title: 'TV Shows' }];
const shows = ['Harbour Lights', 'The Cartographers', 'Night Shift'];
const colors = ['#c0504d', '#b08a2e', '#5a9a3a', '#2e9a6a', '#2e8ab0', '#4a5ab0', '#8a4ab0', '#b04a7a', '#b0684a', '#8a9a2e', '#3a6ab0', '#6a3ab0'];

function poster(i, title) {
  const c = colors[i % colors.length];
  const words = title.toUpperCase().split(' ');
  return `<svg xmlns="http://www.w3.org/2000/svg" width="300" height="450"><defs><linearGradient id="g" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="${c}"/><stop offset="1" stop-color="#1a1f33"/></linearGradient></defs><rect width="300" height="450" fill="url(#g)"/><circle cx="150" cy="150" r="70" fill="${colors[(i + 5) % colors.length]}" opacity=".85"/>${words.map((w, k) => `<text x="24" y="${330 + k * 40}" font-family="Arial" font-weight="bold" font-size="34" fill="#fff">${w}</text>`).join('')}</svg>`;
}

// Test media
const ff = (args) => spawnSync('ffmpeg', ['-hide_banner', '-loglevel', 'error', '-y', ...args], { stdio: 'inherit' });
const mp4 = path.join(DIR, 'film.mp4');
ff(['-f', 'lavfi', '-i', 'testsrc2=size=1280x720:rate=25', '-f', 'lavfi', '-i', 'sine=frequency=440', '-t', '60', '-c:v', 'libx264', '-preset', 'ultrafast', '-pix_fmt', 'yuv420p', '-c:a', 'aac', '-movflags', '+faststart', mp4]);
const liveProcs = [];
for (const i of [0, 3, 6, 9]) {
  const d = path.join(DIR, 'live', String(i));
  fs.mkdirSync(d, { recursive: true });
  liveProcs.push(spawn('ffmpeg', ['-hide_banner', '-loglevel', 'error', '-re', '-f', 'lavfi', '-i', `testsrc=size=1280x720:rate=25`, '-f', 'lavfi', '-i', `sine=frequency=${300 + i * 40}`,
    '-vf', `drawtext=text='${names[i]}':fontsize=64:fontcolor=white:x=40:y=40:box=1:boxcolor=black@0.5`,
    '-c:v', 'libx264', '-preset', 'ultrafast', '-g', '50', '-pix_fmt', 'yuv420p', '-c:a', 'aac', '-f', 'hls', '-hls_time', '2', '-hls_list_size', '6', '-hls_flags', 'delete_segments', path.join(d, 'index.m3u8')], { stdio: 'ignore' }));
}
process.on('exit', () => liveProcs.forEach((p) => p.kill('SIGKILL')));
process.on('SIGINT', () => process.exit(0));
process.on('SIGTERM', () => process.exit(0));

function epg(chId) {
  const now = Date.now() / 1000;
  const slot = 1800;
  const startBase = Math.floor(now / slot) * slot - slot;
  const titles = ['Morning Update', 'Live Report', 'Feature Film', 'Documentary', 'Highlights', 'Late Show', 'Weather', 'Panel Talk'];
  return Array.from({ length: 20 }, (_, k) => ({
    name: `${titles[(k + Number(chId)) % titles.length]}`, descr: 'A demo programme for testing the guide.',
    start_timestamp: startBase + k * slot * (1 + (Number(chId) % 2) * 0.5), stop_timestamp: startBase + (k + 1) * slot * (1 + (Number(chId) % 2) * 0.5),
  }));
}

function load(q) {
  const t = q.get('type'), a = q.get('action');
  if (t === 'stb' && a === 'handshake') return { token: 'demo-token-123' };
  if (t === 'stb' && a === 'get_profile') return { id: '42', name: 'Demo box', status: 0 };
  if (t === 'account_info') return { mac: 'demo', phone: '', end_date: '2027-12-31', tariff_plan: 'Demo plan (all channels)' };
  if (t === 'watchdog') return { data: [] };
  if (t === 'itv' && a === 'get_genres') return [{ id: '*', title: 'All' }, ...genres];
  if (t === 'itv' && a === 'get_all_channels') return { total_items: channels.length, data: channels };
  if (t === 'itv' && a === 'get_short_epg') return epg(q.get('ch_id'));
  if ((t === 'vod' || t === 'series') && a === 'get_categories') return t === 'vod' ? vodCats : [];
  if (t === 'vod' && a === 'get_ordered_list') {
    const mid = q.get('movie_id');
    if (mid) {
      const sid = q.get('season_id');
      if (sid === '0') return { total_items: 2, data: [1, 2].map((n) => ({ id: `${mid}:${n}`, name: `Season ${n}`, season_number: String(n), is_season: true })) };
      if (q.get('episode_id') === '0') return { total_items: 8, data: Array.from({ length: 8 }, (_, k) => ({ id: `${sid}:${k + 1}`, name: `Episode ${k + 1}`, series_number: String(k + 1) })) };
      return { data: [{ id: 'f1', cmd: `${base}/vod/film.mp4`, file_type: 'video', quality: '1080' }] };
    }
    const cat = q.get('category');
    const search = (q.get('search') || '').toLowerCase();
    let items = films.map((n, i) => ({ id: String(500 + i), name: n, cmd: `${base}/vod/film.mp4`, category_id: vodCats[i % 3].id, year: String(2012 + i), rating_imdb: (6 + (i % 4) * 0.8).toFixed(1), genres_str: vodCats[i % 3].title, director: 'A. Director', actors: 'Sam Lee, Ana Ruiz', time: String(90 + i * 3), description: `${n} is a demo film used to try out Lodestar Web. Nothing to see but test patterns, but the poster looks nice.`, screenshot_uri: `/posters/${i}.svg` }));
    const showItems = shows.map((n, i) => ({ id: String(900 + i), name: n, cmd: '', category_id: '13', year: String(2019 + i), rating_imdb: '8.1', genres_str: 'Drama', description: `${n}: a demo show with two seasons.`, screenshot_uri: `/posters/${i + 20}.svg` }));
    if (cat === '13') items = showItems;
    else if (cat && cat !== '*') items = items.filter((x) => x.category_id === cat);
    else items = [...items, ...showItems];
    if (search) items = items.filter((x) => x.name.toLowerCase().includes(search));
    return { total_items: items.length, max_page_items: 14, data: items.slice((Number(q.get('p') || 1) - 1) * 14, Number(q.get('p') || 1) * 14) };
  }
  // DEMO_LINK_SECONDS=20: links stop working after 20 seconds, like many real ones. DEMO_MASTER=1: HLS with a master playlist.
  if (t === 'itv' && a === 'create_link') {
    const link = (q.get('cmd') || '').replace('/index.m3u8', process.env.DEMO_MASTER ? '/master.m3u8' : '/index.m3u8');
    return { cmd: LINK_MS ? `${link}${link.includes('?') ? '&' : '?'}t=${Date.now()}` : link };
  }
  if (t === 'vod' && a === 'create_link') return { cmd: `ffmpeg ${base}/vod/film.mp4` };
  return [];
}

const LINK_MS = Number(process.env.DEMO_LINK_SECONDS || 0) * 1000;
http.createServer((req, res) => {
  const u = new URL(req.url, base);
  const expires = Number(u.searchParams.get('t')) + LINK_MS;
  if (LINK_MS && /m3u8$|live\.php$/.test(u.pathname) && !(Date.now() < expires)) { res.writeHead(403); return res.end('link expired'); }
  const mm = /^\/live\/\d+\/master\.m3u8$/.exec(u.pathname);
  if (mm) { res.writeHead(200, { 'Content-Type': 'application/vnd.apple.mpegurl' }); return res.end(`#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=2000000,RESOLUTION=1280x720\nindex.m3u8${u.search}\n`); }
  if (u.pathname.endsWith('portal.php') || u.pathname.endsWith('load.php')) {
    if (!/mac=/.test(req.headers.cookie || '')) { res.writeHead(403); return res.end('no mac'); }
    res.writeHead(200, { 'Content-Type': 'application/json' });
    return res.end(JSON.stringify({ js: load(u.searchParams) }));
  }
  const pm = /^\/posters\/(\d+)\.svg$/.exec(u.pathname);
  if (pm) {
    const i = Number(pm[1]);
    res.writeHead(200, { 'Content-Type': 'image/svg+xml' });
    return res.end(poster(i, i >= 20 ? shows[i - 20] : films[i]));
  }
  if (u.pathname === '/play/live.php') {
    if (!/stbapp/.test(req.headers['user-agent'] || '')) { res.writeHead(403); return res.end('MAG user agent needed'); }
    const i = Number(u.searchParams.get('stream') || 1);
    res.writeHead(200, { 'Content-Type': 'video/mp2t' });
    const p = spawn('ffmpeg', ['-hide_banner', '-loglevel', 'error', '-re', '-f', 'lavfi', '-i', 'testsrc2=size=1280x720:rate=25', '-f', 'lavfi', '-i', `sine=frequency=${300 + i * 40}`,
      '-vf', `drawtext=text='${names[i] || 'Live'}':fontsize=64:fontcolor=white:x=40:y=40:box=1:boxcolor=black@0.5`,
      '-c:v', 'libx264', '-preset', 'ultrafast', '-g', '50', '-pix_fmt', 'yuv420p', '-c:a', 'mp2', '-f', 'mpegts', 'pipe:1'], { stdio: ['ignore', 'pipe', 'ignore'] });
    p.stdout.pipe(res);
    req.on('close', () => p.kill('SIGKILL'));
    if (LINK_MS) setTimeout(() => { p.kill('SIGKILL'); res.destroy(); }, expires - Date.now());
    return;
  }
  let f = null;
  if (u.pathname === '/vod/film.mp4') f = mp4;
  const lm = /^\/live\/(\d+)\/(.+)$/.exec(u.pathname);
  if (lm) f = path.join(DIR, 'live', lm[1], path.basename(lm[2]));
  if (!f || !fs.existsSync(f)) { res.writeHead(404); return res.end(); }
  const st = fs.statSync(f);
  const type = f.endsWith('.m3u8') ? 'application/vnd.apple.mpegurl' : f.endsWith('.ts') ? 'video/mp2t' : 'video/mp4';
  const range = /bytes=(\d+)-(\d*)/.exec(req.headers.range || '');
  if (range) {
    const s = Number(range[1]), e = range[2] ? Number(range[2]) : st.size - 1;
    res.writeHead(206, { 'Content-Type': type, 'Content-Range': `bytes ${s}-${e}/${st.size}`, 'Content-Length': e - s + 1, 'Accept-Ranges': 'bytes' });
    return fs.createReadStream(f, { start: s, end: e }).pipe(res);
  }
  res.writeHead(200, { 'Content-Type': type, 'Content-Length': st.size, 'Accept-Ranges': 'bytes' });
  fs.createReadStream(f).pipe(res);
}).listen(PORT, () => console.log(`Demo portal on ${base}/c/ (any MAC)`));

# Lodestar Web

Lodestar in a web browser, with Chromecast. It logs in to the same Stalker / Ministra portals as the
Android TV app (portal URL + MAC address) and has the same look and the main features:

- **Live TV**: groups, channel filter, now/next with progress, a silent live preview, Recent and Favourites
- **TV guide**: channels against time, follows the clock, click a show to watch the channel
- **Movies and Series**: categories, posters, details, seasons and episodes, Continue watching with resume,
  watched ticks, Up next with a 10-second countdown. Shows that a portal files under Movies move to Series.
  A show whose latest episode is finished stays in Continue watching as "Next: S2 · E4" until its last one;
  the ✕ on a card takes it off
- **Colours**: the TV app's four flat colour schemes (Settings → Colours), remembered and synced between browsers
- **Favourites**, **Search** (channels, films, series), **Settings** (profiles with all the MAG STB fields, account info)
- **Player**: hls.js for HLS, mpegts.js for live .ts, the browser for MP4. Audio and subtitle pickers, scrub bar,
  ▲ ▼ channel zapping, channel list, retries then "Try again"
- **Chromecast / Google TV**: the Cast button in the menu. Start casting before or during playback; the
  player becomes a remote (play/pause, seek, change channel). Uses Google's standard Cast receiver
- Works with a mouse, touch, a keyboard (arrows, Enter, Esc) or a **game controller** (D-pad, A, B), so it
  never needs colour buttons

Profiles, favourites and watch progress are kept in the browser (per profile). Portal profiles, and the portals and MACs you typed before, are also kept in an encrypted cookie for two years, so they come back if the browser's storage is cleared; the profile form suggests them as you type. The server stores nothing.

## Why there's a small server

A browser can't talk to an IPTV portal by itself: the portal wants MAG box headers and a MAC cookie, sends no
CORS headers, and most streams are plain `http`. So `server.js` (Node.js, no packages to install) serves the
app, makes the portal calls for it and relays the streams. For the Chromecast it also repackages live `.ts`
channels and MKV files into HLS with **ffmpeg** (video copied, audio turned into AAC), because the standard
Cast receiver only plays HLS and MP4.

## Option 1: run it on your PC (free, no limits)

1. Install **Node.js LTS** from https://nodejs.org
2. Install **ffmpeg** (Windows: `winget install ffmpeg`), so live channels can be cast
3. Double-click `start.bat` (Windows) or run `./start.sh`. It opens http://localhost:8080
4. Add your portal URL and MAC, then press the Cast icon in the menu

Other devices on your Wi-Fi can open the "On your network" address the window prints. Casting needs Chrome or
Edge, and Chrome only allows it on `https` or `localhost` pages, so cast from the PC itself (or use option 2).
The Chromecast fetches streams from the PC, so keep it on while casting.

### Use it away from home (free Cloudflare link)

Double-click `start-online.bat` instead. The first time, it installs Cloudflare's free tunnel tool
(close the window and run it again afterwards) and asks for a password. It then prints an
`https://….trycloudflare.com` link that works on any device, anywhere, and can cast. Streams still come from
your home internet, so providers that block cloud servers keep working. The link changes each time you start it,
and your PC must stay on.

## Option 2: free hosting on Render

1. Sign up at https://render.com (free, no card needed for the free plan)
2. New → **Blueprint** → connect this GitHub repository. Render reads `render.yaml` and builds `web/`
3. When it asks for `LODESTAR_PASSWORD`, choose a password. **Don't leave it empty**: without it, anyone
   who finds the address can use your portal through it
4. Open the `https://….onrender.com` address it gives you, enter the password, add your profile

Being `https`, it can cast from any device, phones included. Things to know about the free plan:

- It **sleeps after 15 minutes** without visits; the first visit after that takes about a minute
- Every stream passes through it, and the free plan's monthly bandwidth is limited (check Render's pricing
  page; 100 GB is roughly 20 to 30 hours of HD). Settings → *How the Chromecast gets the stream* → *Straight from the provider* lets the TV fetch MP4
  films and HLS channels directly, which uses no Render bandwidth, but some portals refuse it
- Some providers block cloud (datacenter) addresses, and many allow one stream per MAC at a time. If the
  portal works on the TV but not here, run it on your PC instead

## What a Chromecast gets

With ffmpeg on the server, live channels are repackaged for casting: H.264 up to 1080p and HEVC are copied, anything
else becomes 1080p H.264, and sound becomes AAC. If the Chromecast turns the copy down, Lodestar tries once more with
everything converted to H.264, then shows why it failed.

Providers' links often stop working after a few minutes. The server then asks the portal for a new one and carries on,
so a cast isn't cut off.

## Play on TV from an iPhone

iPhone browsers (and Firefox and Safari) have no Cast button. There, Lodestar shows its own: the server finds the TVs on
its network and starts the cast itself, so it has to run at home, on the TVs' network. Closing the player leaves the TV
playing; press the Cast button and **Stop on TV** to end it. If a TV isn't found, name it yourself with
`LODESTAR_TVS="Bedroom TV=192.168.1.20"`.

Try it without a TV: `node tools/fake-tv.js`, then start the server with `LODESTAR_TVS="Test TV=127.0.0.1:8909"`.

## Sync and backup

Settings → **Sync and backup** shows a short code, like `K7QM-2XRA`. Enter it on Lodestar for TV (Settings → Sync
and backup → Enter a code) or in another browser, and favourites, the watchlist, Continue watching, portal
profiles and settings stay the same everywhere. Each device sends what changed and gets back the merged copy, so
an edit on the TV shows up here within a minute (or at once with **Sync now**).

The code is also the backup: a new TV or a reinstalled app gets everything back with **Restore from a sync code**.
**Download backup file** keeps the same things in a file you can read back into any browser.

Syncing needs no password: the code is the key (31⁸ possible codes, and wrong guesses are limited to 30 an hour).

### Lasting backups on Render's free plan

Render's free plan wipes the server's disk when it restarts or redeploys. Your devices each keep a full copy and
put it back the next time they sync, so nothing is lost while you use them. For a copy that is always there
(a brand-new TV with no other device around), let the server keep its codes in a **secret GitHub gist**, free:

1. On GitHub: Settings → Developer settings → Personal access tokens → **Tokens (classic)** → Generate new token.
   Name it "Lodestar sync", set no expiry, and tick only **gist**. Copy the token
2. On Render: your Lodestar service → **Environment** → Add environment variable `SYNC_GIST_TOKEN` with the token,
   then Save (Render redeploys)
3. Settings → Sync and backup in Lodestar Web now says the copy is kept safely. The server makes one secret gist
   called "Lodestar sync" with a file per code

Running on your PC? Codes are kept in `web/data/sync/` and survive restarts; the gist is optional.

## Settings that matter for casting

- **Address the Chromecast uses to reach this server**: worked out for you (your PC's network address when you
  open `localhost`, else the page's own address). Change it only if the TV can't reach that address
- **Live preview**: turn it off if your provider allows only one stream at a time

## Trying it without a portal

```
node tools/demo-portal.js     # a fake portal with test channels, films and a show (needs ffmpeg)
node server.js                # then add a profile with portal http://localhost:8099/c/ and any MAC
```

## Environment variables

| Name | What it does |
|---|---|
| `PORT` | Port to listen on (default 8080) |
| `LODESTAR_PASSWORD` | Asks for this password before anything works |
| `LODESTAR_SECRET` | Signs the login cookie (Render generates one) |
| `FFMPEG` | Path to ffmpeg if it isn't on the PATH |
| `SYNC_GIST_TOKEN` | A GitHub token with the `gist` scope: keeps sync codes in a secret gist so they survive restarts |
| `SYNC_GIST_ID` | Use this gist instead of finding or making the one called "Lodestar sync" |
| `SYNC_DIR` | Where sync codes are kept on disk (default `web/data/sync`) |

## Screenshots (demo portal)

| | |
|---|---|
| ![Live TV](docs/02-live.png) Live TV with live preview | ![Guide](docs/03-guide.png) TV guide |
| ![Movies](docs/04-movies.png) Movies | ![Details](docs/05-details.png) Film details |
| ![Continue watching](docs/06-continue-next.png) Finished shows wait on their next episode | ![Colours](docs/07-colours.png) Four colour schemes |
| ![Series](docs/08-series-details.png) Seasons and episodes | ![Casting](docs/17-casting.png) Casting: the player becomes a remote |
| ![Phone live](docs/12-phone-live.png) On a phone | ![Phone movies](docs/13-phone-movies.png) Movies on a phone |

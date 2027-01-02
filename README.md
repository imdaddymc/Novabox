# Lodestar

![Lodestar](docs/lodestar-banner.png)

*Formerly NovaBox. Since 1.5.2 the app is called Lodestar; it is the same app and updates in place.*

An IPTV portal player for Android TV and Google TV. It logs in to Stalker / Ministra
middleware portals with a MAC address (the same kind of portal MAG set-top boxes and
STB emulator apps use) and plays live TV, films and series.

Everything works with a plain D-pad controller: **arrows, OK and Back**. No action needs
the red, green, yellow or blue buttons.

## Features

- A **Compass Dial splash** at launch: the gold Lodestar star inside a compass dial, with a gold arc sweeping round while the app starts. If the portal takes longer to answer, the same screen stays up and says what it is doing
- Several portal profiles, each with its own **STB settings** laid out like a MAG box: STB model (MAG250 to
  MAG520), firmware, image and hardware version, user agent, screen resolution, MAC address, serial number,
  device IDs and signature. Empty fields show the value NovaBox will use. Plus optional portal login/password and time zone
- Live TV with categories, channel logos and a programme guide (now/next with progress). Once you move to the channels, the category list narrows to give them room, and a small, silent **live preview** of the channel you're on plays in the details panel (Settings → Picture and playback → Live preview turns it off). Press **Back** while watching a channel and it **keeps playing** in that panel, with sound, while you look for another; OK on a new channel switches to it, OK on the same one goes back to full screen without re-tuning, and leaving the Live tab stops it. **Favourites** does the same: the highlighted favourite channel plays in a live preview in a panel on the right, with what's on now and next; on a favourite film or series the panel shows its description
- **Real channel logos**: when the portal sends none, NovaBox looks the channel's name up in a public logo list (iptv-org, about 0.5 MB, refreshed monthly) and falls back to the initials when nothing fits
- **TV guide**: a grid of channels against time (Live TV → TV guide). It follows the clock and snaps to now when you come back. ▲ ▼ land on what's on now in the next channel (or the same time, after ◀ ▶ to a later show). Move through the next hours and press OK to watch
- **Reminders**: in the TV guide, press OK on a programme that hasn't started and choose **Remind me** (a bell marks it in the guide; OK again cancels it). When it starts, a card pops up on whatever you're watching or browsing, with **Watch now** to switch to the channel, or **Dismiss**. Reminders are saved on the TV, so they survive closing the app or restarting the TV; if Lodestar wasn't open when the programme started, the card shows the next time you open it while the programme is still on
- **Multi-view**: watch 2 to 4 live channels at once. In the live player press OK, then **Multi-view**. Move between pictures with the arrows; OK on a picture offers **Sound from this picture**, **Change channel**, **Full screen** and **Remove**; OK on the **+** picture adds a channel (picked from Favourites, Recent, All channels or a category). Only one picture plays sound, marked with a speaker. With 3 or 4 pictures each is capped at 960×540 to spare the TV's decoders. Many providers limit how many streams one MAC address can open at once; a picture that can't get a stream says so
- **Recently added** at the top of the Movies and Series categories: the newest titles on the whole portal, newest first, with the date each was added
- **Recent channels** category (hold OK on a channel, or use **Remove from Recent**, to take it off), and **Back to …** in the live menu (or the remote's last-channel key) to jump to the previous channel
- **Continue watching**: films and episodes pick up where you stopped (saved on the TV, no extra data). Hold OK on a title to remove it from the list. Watched episodes get a ✓ and the show offers the next one
- **Next episode in Continue watching (2.17)**: finish an episode without starting the next, and the show stays in the list as "Next: S2 · E4". After a season's last episode it moves to the next season, and after the show's last one it leaves (it comes back if a new episode appears). Removing it works as for any other title (`data/NextUp.kt`)
- **Continue watching on the TV's home screen**: unfinished films and episodes also go in the row on the TV's own home screen, and picking one there starts it where you stopped. Settings → Starting up turns it off. The TV's launcher decides which apps it shows in that row: some Google TV versions list only the big streaming services
- **Plan ending soon**: when your provider sends the date your plan ends, a small card tells you a week before, and again at 3 days, 1 day and on the last day. Settings → Account shows the date
- **Next episode**: a button in the player goes straight on to the next episode, and a show you haven't started opens on **Play episode 1**
- **Long shows**: every episode is listed, even for daily shows with hundreds of episodes. Long seasons open near the episode you last watched, or at the newest ones
- **Episode lengths** on each episode button: the portal's length when it sends one, else the length once played, else the show's usual length (marked ~). Debrid episodes show it once played
- **Autoplay**: when a portal episode ends, the next one (or the next season's first) starts after a 10-second "Up next". Press Cancel to stop
- **Pausing at Up next (2.16.2)** holds its countdown too, and the next episode is looked for once more if the first look failed
- **Skip intro and credits, learned by ear**: while an episode plays, NovaBox takes a light audio fingerprint of its first eight and last five minutes. Once two episodes of a show share a stretch, that's the intro or the end credits; if only part of the intro was heard at first, later episodes complete it. From then on a **Skip intro** button shows during the intro (OK jumps past it), and when the credits start, **Up next** offers the next episode (Cancel keeps watching the credits). Nothing to set up or mark, and nothing leaves the TV. It costs about 31 small FFTs per second, only during those thirteen minutes, and up to about 200 KB per show (at most 40 shows, about 8 MB). Settings → Picture and playback turns it off. Videos whose sound goes to the TV undecoded (Dolby passthrough) can't be listened to, so they don't get it
- **Credits seen on screen (2.16.1)**: many shows end each episode on different music, so near the end the app also looks at a small copy of the picture every two seconds (`data/CreditsLook.kt`). About ten seconds of lettering on a dark, empty picture brings up the next-episode prompt, and it goes away again if the story comes back. Credits over moving pictures aren't recognised: for those a **Next episode** button shows for the last minute (30 s for shorter shows), or from where you pressed Next episode before (`data/CreditsGuess.kt`).
- **Opens straight away**: your channel list and categories are saved on the TV (about 0.1 MB for a portal with 5,800 channels) and shown at once, then refreshed from the portal in the background. If the portal can't be reached, the saved lists still work
- **Audio and Subtitles** buttons in the player, and in the live menu (**Audio (2)** when a channel has a choice). The remote's own audio-language and subtitle keys open them too. The language you pick is remembered for the next videos
- **Picture on the timeline**: while you move along a film's or episode's timeline, a small picture above the time shows the frame it would start at. The video waits behind it; OK starts there (or it does so by itself after a moment), Back returns to where you were. The picture comes from the same stream, so it doesn't count as a second one with your provider
- **Picture** settings: always play the best quality, match the TV's frame rate to the film, HDR output, and an optional light sharpen filter
- **Edit categories**: hide the categories you never use and put the rest in your own order, separately for Live TV, Movies and Series. Open it with the sliders button in the TV guide or above the Movies and Series categories, or from Settings → Categories. OK hides or shows a category; ▶ reaches **Move** (▲ ▼ carry it, OK drops it) and **To top**. **Hide all** is the quick way to keep only a few, and **Reset** brings back the provider's list. Channels in hidden categories also leave All channels and channel up/down, but search still finds them. The provider's list itself isn't changed
- **Sound timing**: when voices and lips don't match, open **Audio and sync** in the player (or the live menu) and press ◀ ▶ to move the sound earlier or later, 0.05 s at a time, up to 3 s either way; hold to go faster. You hear the change at once. It is remembered for that channel, show or film, and **Use for all channels and films** covers a TV or soundbar that is always off. It also works with Dolby sound. Multi-view doesn't use it
- **Find subtitles online**: when a film or episode has no subtitles, open **Subtitles** in the player and choose **Find subtitles online** (from OpenSubtitles.com). If they run early or late, shift them half a second at a time; they are kept on the TV for the next time you watch. It needs a free OpenSubtitles API key, typed once in that panel or in Settings → Subtitles
- **Subtitle size**: in the player's Subtitles panel or Settings → Subtitles. Subtitles sent as pictures keep their own size
- Films and series by category, with posters, details, seasons and episodes. Shows a portal files under Movies are moved to the Series tab
  (categories named like "TV shows", "Web series", "Dramas"), so Movies keeps only films
- Favourites (♥) for channels, films and series, and a separate **Watchlist** for films and series to watch later, saved on the device for each profile
- **Episode descriptions** on a series page: move along the episodes and the one you're on shows its title and plot underneath. The portal's own text is used first; what it leaves out is looked up on TVmaze (free, no account) by show, season and episode, and kept on the TV for a week
- **Episode pictures** on a series page: each episode's card shows a still from it, with the number and length underneath. The provider's own picture is used first, else TVmaze's. Seasons without any pictures keep the plain number cards
- **Sync and backup** (Settings → Sync and backup): one short code, like `K7QM-2XRA`, keeps favourites, the
  watchlist, Continue watching (where you stopped in each film and episode), portal profiles and settings the same
  on this TV, on [Lodestar Web](web/) and on other TVs. Changes go across within a minute. The code is also your
  backup: on a new TV or after a reinstall, choose **Restore from a sync code** on the first screen and everything
  comes back. The codes are kept by your Lodestar Web server (see [Sync and backup](web/README.md#sync-and-backup))
- Search across channels, films and series, or only the films or only the series from the top of Movies and Series
- Account info from the portal (expiry date, plan)
- The provider authorizes one MAC address per profile: NovaBox keeps the MAC you enter and never changes it.
  If the portal turns it down, the error screen shows the MAC that was sent
- Network check (Settings → Run network check, or from the "Couldn't connect" screen): tests the TV's connection, internet access and speed, the portal's address, server and login, and a live stream, then says what to fix. The stream is measured on its video and compared with what that channel needs, so a channel that plays well no longer shows a false 0.0 Mbps warning. Since 2.14 it also shows the Wi-Fi band and link speed, how steadily the router answers, dips in the internet speed and the TV's free memory
- Colours (Settings → Colours, 2.15): four flat schemes, Navy and gold, Charcoal and coral, Pine and cream, and Daylight blue. OK on one changes the whole app at once, and the choice follows a sync code to other TVs. The colours live in `ui/Theme.kt`
- Quick start and lists (2.16): the lists, first posters, seasons and TV guide from last time show at once and are refreshed behind them, and a film's better copy or an episode's file is looked up while you're on its page. At most six requests go to the portal at once for a show's seasons. Saved copies live in `data/DiskStore.kt`, and every transition time in `ui/Motion.kt`
- Playback log (Settings → Network, or from the network check; 2.14): each start step by step (portal link, playlist, video, first picture), and each stop to buffer with its length, the speed arriving and needed, the Wi-Fi and memory at that moment and a likely cause. While its screen is open, a phone or computer on the same Wi-Fi can read or save it at the address shown. It stays on the TV, and leaves out stream links, the MAC address and passwords. With adb: `adb shell cat /sdcard/Android/data/com.novabox.tv/files/playback-log.txt`
- **Free TV**: channels that broadcasters stream free to the public, by country (from the
  community list at iptv-org). No portal, profile or login needed; works even with no profiles set up.
  An **HD · 1080p and up** category, the sharpest feed of each channel first, and if a feed fails NovaBox
  tries the channel's other feeds. Once a month it checks every stream and hides the ones that are offline
  (Info panel → Check channels now runs it any time); new channels arrive whenever the list refreshes
- **Check for updates** (Settings → App updates): downloads the newest NovaBox from this repository and
  installs it over the current one. Profiles, favourites and settings are kept
- **Automatic updates** (Settings → App updates → Automatic updates: On): checks once a day, downloads new
  versions in the background and installs them when the TV next starts up. If Android needs a confirm press
  (the first self-update after installing with Downloader), NovaBox asks the next time you open it
- **Developer tools** (Settings → Developer tools → Unlock): adds a **Debrid** tab (cloud icon) for your own
  Real-Debrid account. Link it with a code shown on the TV (no password typed), then browse and search your RD
  torrents and downloads as poster cards (posters from IMDb's public search, no key needed) and play them in the
  film player. Seasons and episodes of the same show share one card. It only shows what is already in your
  account; it doesn't search torrent sites. When an episode ends, the next one in your account starts after a
  10-second "Up next" (press Cancel to stop)
- **VPN app** (Settings → VPN app, with developer tools unlocked): pick the VPN app you use, like Surfshark, and
  NovaBox opens it with one press from Settings or the Debrid sidebar so you can check it's connected. NovaBox
  shows whether a VPN is on but never requires one
- Stream resolution (720p, 1080p, 4K…) shown briefly in the top-right corner when a new stream starts
- Media3/ExoPlayer playback (HLS, MPEG-TS, MP4), with the portal's MAG headers sent to stream servers

## Lodestar Web (browser + Chromecast)

The [`web/`](web/) folder has a web version of Lodestar: live TV, guide, movies, series, favourites and search in
any browser, with casting to a Chromecast or Google TV. Run it on your PC or host it free on Render; see
[web/README.md](web/README.md).

## Screenshots

| | |
|---|---|
| ![Splash screen](docs/screenshots/00-splash.png) The Compass Dial splash at launch | |
| ![Home with all tabs](docs/screenshots/01-home-tabs.png) Live TV and the tab bar | ![Free TV](docs/screenshots/02-free-tv.png) Free TV: no login needed |
| ![Choose a country](docs/screenshots/03-free-tv-country.png) Free TV country picker | ![Free TV category](docs/screenshots/04-free-tv-category.png) Free TV categories |
| ![Settings](docs/screenshots/05-settings-updates.png) Settings with App updates | ![Update available](docs/screenshots/06-update-available.png) An update is available |
| ![Android confirm](docs/screenshots/07-update-confirm.png) Android's update prompt | ![Error screen](docs/screenshots/08-error-free-tv-button.png) Connection error, with a Free TV shortcut |
| ![Developer tools](docs/screenshots/09-developer-tools.png) Settings → Developer tools | ![Link code](docs/screenshots/10-debrid-link-code.png) Linking Real-Debrid with a code |
| ![Debrid posters](docs/screenshots/13-debrid-posters.png) Your RD torrents as poster cards | ![Show with seasons](docs/screenshots/14-debrid-show-seasons.png) One card per show, with a chip per season |
| ![Download episodes](docs/screenshots/15-debrid-download-episodes.png) Downloads: a show's episodes on one card | ![Automatic updates](docs/screenshots/16-automatic-updates.png) Settings → Automatic updates |
| ![Update ready](docs/screenshots/17-update-ready.png) When Android needs a press, NovaBox asks on open | ![Sidebar as icons](docs/screenshots/18-debrid-sidebar-icons.png) Debrid sidebar shrinks to icons while you browse |
| ![Sidebar open](docs/screenshots/19-debrid-sidebar-open.png) Press Left and it opens again | ![VPN app](docs/screenshots/20-vpn-app.png) Settings → VPN app (shown with a test VPN app) |
| ![TV guide](docs/screenshots/21-tv-guide.png) TV guide grid | ![Continue watching](docs/screenshots/22-continue-watching.png) Continue watching |
| ![Resume](docs/screenshots/23-resume-film.png) Films resume where you stopped | ![Series](docs/screenshots/24-series-watched-next.png) Watched episodes and "Next" |
| ![Subtitles](docs/screenshots/25-subtitles-picker.png) Subtitles picker | ![Back to channel](docs/screenshots/26-back-to-last-channel.png) Back to the last channel |
| ![Up next](docs/screenshots/27-debrid-up-next.png) Debrid: Up next | ![Free TV HD](docs/screenshots/28-free-tv-hd-check.png) Free TV: HD category and the monthly check |
| ![Picture](docs/screenshots/29-picture-settings.png) Settings → Picture | ![STB settings](docs/screenshots/30-stb-settings.png) STB settings in a profile |
| ![Icon tabs](docs/screenshots/31-icon-tabs.png) Icon tabs: the one you are on shows its name | ![Player](docs/screenshots/32-player-icons.png) Player buttons as icons |
| ![Continue an episode](docs/screenshots/33-continue-episode.png) Continue watching picks up the episode | ![Episode lengths](docs/screenshots/34-episode-lengths.png) Episode lengths on the buttons |
| ![Scrubbing](docs/screenshots/35-scrub-bar.png) Scrub along the progress bar; exit sits on the far right | ![Skip intro](docs/screenshots/36-skip-intro.png) Skip intro, learned from the show's sound |
| ![Live preview](docs/screenshots/37-live-preview-recent.png) Live preview, narrow categories and Remove from Recent | ![Add to watchlist](docs/screenshots/45-add-to-watchlist.png) Add to watchlist on a film's page |
| ![Watchlist](docs/screenshots/43-watchlist-grid.png) The Watchlist at the top of Movies and Series | ![Bookmarks](docs/screenshots/46-bookmarks-in-grid.png) A bookmark marks watchlist titles |
| ![Reminder in the guide](docs/screenshots/50-guide-reminder-bell.png) A bell marks a programme with a reminder | ![Reminder card](docs/screenshots/51-reminder-popup.png) When it starts: Watch now or Dismiss |
| ![Recently added](docs/screenshots/53-recently-added.png) Recently added, newest first |![Edit categories](docs/screenshots/2.10/01-edit-categories.png) Edit categories: hide what you never watch |
| ![Moving a category](docs/screenshots/2.10/02-moving.png) Carry a category to its new place | ![Edit button](docs/screenshots/2.10/03-movies-edit-button.png) The Edit categories button in Movies |
| ![Find subtitles](docs/screenshots/2.10/06-find-subtitles.png) Find subtitles online | ![Subtitles panel](docs/screenshots/2.10/07-found-panel.png) Timing and size of subtitles |
| ![Sound timing](docs/screenshots/2.11/01-sound-later.png) Sound timing, for voices that don't match the lips | ![Timeline picture](docs/screenshots/2.12/01-timeline-picture.png) A picture of the spot you're moving to (shown with a test video) |

## Using Surfshark with NovaBox

NovaBox doesn't run a VPN itself. When the Surfshark app is connected, NovaBox's traffic (Debrid included) goes through it.

1. On the TV, open the Google Play Store, search for **Surfshark**, install it and sign in.
2. In Surfshark, open **Settings → VPN settings → Bypasser** (split tunnelling) if you only want some apps on the VPN,
   choose **Route via VPN**, and add **NovaBox**. Skip this step to put the whole TV on the VPN.
3. Connect Surfshark to a location.
4. In NovaBox, go to **Settings → Developer tools** (unlock it if needed), then **VPN app → Choose VPN app → Surfshark**.
5. From now on, the lock button in the Debrid sidebar (or **Open Surfshark** in Settings) opens Surfshark. The
   button reads **VPN on** when NovaBox's connection is going through a VPN.

If Real-Debrid refuses a link while the VPN is on, try a different Surfshark location: some VPN servers are blocked by Real-Debrid.

## Controls

| Where | How |
|---|---|
| Tab menu (left side) | Live TV · Movies · Series · Favourites · Free TV · Search · (Debrid) · Settings. ▲ ▼ change tab, ▶ or OK goes into it; ◀ or Back from the page opens it again |
| Add a favourite | The **Favourite** button on a channel's panel (▶ from the list), a film's or series' page, or in the player menu. A ♥ marks favourites in the lists |
| Watchlist | **Add to watchlist** on a film's or series' page. Browse it under **Watchlist** at the top of the Movies and Series categories. It's separate from favourites: a title can be in either or both. A bookmark marks watchlist titles in the grids; hold OK on one in the Watchlist to take it off. A watchlist film you finish leaves the watchlist and offers to become a favourite |
| New episodes | Shows on your watchlist or favourites are checked a little after start-up and every 3 hours. New episodes pop up as a card in the top right: **Watch** plays the first new one, **Dismiss** or Back closes it, and it hides by itself after 7 seconds |
| Search | Choose the **Search** tab, press OK on the search box and type with the on-screen keyboard |
| Search only movies or series | **Search movies** / **Search series** is the first row of that tab's category list: press OK and type, or ▶ for the box and Voice |
| Back | From posters or channels, goes to their category. Further down a category list, goes to the top of it; at the top, opens the tab menu. In the TV guide, returns to the channel still playing first, and the next Back goes to the categories. On the tab menu, exits the app |
| Live player | ▲ ▼ change channel · ◀ channel list, ◀ again for its categories (▲ ▼ then stay within the category you pick from) · OK menu (Channel list, Back to the last channel, Audio and sync, Subtitles, Multi-view, ♥ favourite) · Back closes the menu or the player |
| TV guide | Arrows move through channels and times · OK on a show that's on now watches it · OK on a later show sets or cancels a **reminder** (or watches the channel now) |
| Multi-view | Arrows move between pictures · OK opens the picture's menu (sound, change channel, full screen, remove) or, on **+**, adds a channel · Back leaves multi-view |
| A stream won't load | NovaBox tries 3 times (other feeds of the same Free TV channel first), then asks: **Try again** or **Close player**. ▲ ▼ still change channel |
| Film player | OK shows the controls, on the timeline: ◀ ▶ move along it (hold to go faster) with a picture of the spot above, OK jumps there, Back cancels; when not moving, OK plays or pauses; ▼ goes to Play and the other buttons (back 10 s, forward 30 s, skip intro, next episode, start over, audio and sync, subtitles; the focused one shows its name) · ◀ ▶ also work with the controls hidden · Back hides the controls, then leaves |

## Install on Google TV (sideload)

You need the `NovaBox.apk` file (the optimised build; `NovaBox-debug.apk` also works) and a phone or computer on the same Wi-Fi network as the TV.

1. **Turn on developer mode on the TV.** Settings → System → About → scroll to
   *Android TV OS build* and press OK on it 7 times until it says you're a developer.
2. **Allow installs from your file app.** Settings → Apps → Security & restrictions →
   Unknown sources → turn on the app you'll use (for example *Send Files to TV* or *Downloader*).
3. **Get the APK onto the TV.** Pick one:
   - **Send Files to TV** (simplest): install it from the Play Store on both the TV and your
     Android phone, then send the APK from the phone.
   - **Downloader** by AFTVnews: upload the APK somewhere you can link to (Google Drive direct
     link, Dropbox, your own server), type the link into Downloader and install.
   - **ADB from a computer**: Settings → System → Developer options → turn on *USB debugging*
     / *Wireless debugging*, note the TV's IP address, then:
     ```
     adb connect <tv-ip>:5555
     adb install -r NovaBox.apk
     ```
     The TV shows a prompt the first time; choose *Allow*.
4. Open the file and choose **Install**. NovaBox then appears in *Apps* on the home screen.
   To put it in your favourites row, long-press OK on it and choose *Add to favourites*.

Google Play Protect may warn that the app is from an unknown developer, because a debug
build isn't signed with a store key. Choose *Install anyway*.

## First run

Enter your provider's **portal URL** (for example `http://example.com:8080/c/`) and the
**MAC address** registered with them (usually starting `00:1A:79`; colons are optional). Most portals need nothing
else. If yours checks the serial number, device ID or signature, enter those in the profile too.

No portal yet? Choose **Skip and watch Free TV**.

Had Lodestar before, or use Lodestar Web? Choose **Restore from a sync code** and enter the code from
Settings → Sync and backup on the other TV or in the browser: profiles, favourites, watchlist, Continue watching
and settings come back.

## Updating

From version 1.1.0 on, use **Settings → App updates → Check for updates**. The first time, Android asks
you to allow NovaBox to install apps: turn it on, press Back, and the update carries on by itself.
Choose *Update* on Android's screen; NovaBox closes, then open it again from your apps.

Version 1.0.0 has no update button, so install 1.1.0 over it once with Downloader (same link as
before). Your profiles are kept because every NovaBox build is signed with the same key.

## Build it yourself

Requirements: JDK 17 or newer and the Android SDK (platform 35, build-tools 35).

```
echo "sdk.dir=/path/to/Android/Sdk" > local.properties
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
# LODESTAR_SYNC_SERVER=https://your-lodestar-web  sets the server offered for sync codes
# LODESTAR_SUBS_KEY=...  the OpenSubtitles key the build comes with (it can be read out of the APK)
./gradlew testDebugUnitTest    # portal protocol tests against a mock portal
```

Publishing a release: copy `app-release.apk` to `release/NovaBox.apk` and
`baselineProfiles/0/app-release.dm` to `release/NovaBox.dm`, and keep `"dm"` in `release/version.json`.
The app's updater installs the `.dm` with the APK so Android compiles it as it installs (a much faster
first start on slow TV chips). To install by hand with the same effect: `adb install-multiple -r NovaBox.apk NovaBox.dm`.

## Project layout

- `data/StalkerClient.kt`: portal protocol (handshake, profile, channels, EPG, VOD, series, stream links, keep-alive)
- `data/Stores.kt`: profiles, favourites, watchlist and settings
- `data/Sync.kt`: sync and backup codes, shared with Lodestar Web (`web/lib/sync.js` keeps and merges them)
- `data/FreeTv.kt`: Free TV country lists
- `data/Updater.kt`: in-app updates from `release/version.json`
- `data/Logos.kt`: channel logos by name from `release/logos.tsv.gz` (rebuild it with `tools/build_logos.py`)
- `data/RealDebrid.kt`: Real-Debrid device-code login, library and link unrestricting
- `data/Posters.kt`: release-name parsing, IMDb poster lookup and show grouping for the Debrid tab
- `ui/`: Compose for TV screens (tab bar, live TV, films/series, details, favourites, search, settings, profile editor)
- `player/PlayerActivity.kt`: Media3 player with the live TV overlay and channel list

NovaBox doesn't include any channels or content. Use it only with a service you're subscribed to.

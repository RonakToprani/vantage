# Vantage

*A vantage point: the place you look out from.*

A home screen for a Fire TV / Android TV that is smooth, ad-free and yours: a full-bleed photo of
the day with its location, a large clock with a time-of-day greeting, live weather, live markets,
your apps as their own banners, and a radio dial of free live stations. Native Android (Java),
no web view, nothing running on a server.

Measured on a 2023 TCL 55" Fire TV (Fire OS 7.7, Mali-G31 GPU): 0 janky frames, 5–6 ms per frame
while navigating.

## What it does

- **Centre view**: date, clock, "Good evening, Ronak.", weather with an icon (Open-Meteo, Celsius,
  highs/lows, sunset, moon phase). Down shows the apps row; Back returns to the centre.
- **Apps**: configured favourites first, then every TV app on the device, using each app's own
  16:9 banner. "Fire TV Home" and "Settings" tiles reach Amazon's screens.
- **Markets**: five tickers (Yahoo Finance, every 30 s). Up/Right focuses them; OK opens a detail
  view with today's intraday trace.
- **Photos**: places only. Six regional editions of the daily photo archive (wildlife filtered out by
  caption) plus Wikimedia Commons' featured landscape photographs, refreshed once a day, cached on
  the TV, rotated every 2 hours; the caption names the place (and the photographer for Commons images). Your own photos in
  `/sdcard/Android/data/com.cinemahome.tv/files/Pictures` take priority.
- **Radio**: twelve SomaFM stations (free, listener-supported, no ads) plus three others, each
  checked for a direct HTTPS stream, a title per song and the station's own artwork: Kishore Kumar
  Radio (1970s Hindi film songs), Jamz (current hip-hop and R&B) and Power 181 (current Top 40).
  ▶❚❚ toggles, ◀◀/▶▶ tune, or OK on the station line for the on-screen dial with the stations'
  logos and what's playing now. Any direct MP3/AAC stream url works in `config.json`, with an
  optional `logo` (a url, or `asset:name.png` under `assets/logos`).
- **Home button**: an accessibility service shows the home screen as an overlay the instant Amazon's
  launcher appears (about 200 ms after Home), or immediately when Home is pressed inside Vantage
  itself. A few seconds later the app's own activity takes over underneath, so Amazon's launcher is
  paused rather than left running; both share the same photo, weather and quotes, so nothing
  visibly changes. Press Home once and wait: every further press restarts Fire OS's 5-second
  app-switch lock. On wake from sleep the service checks what is in front and brings Vantage back
  if it is Amazon's home. The Fire TV Home tile is the way to Amazon's screen: it parks there for
  45 s (or until you open an app); after that, Home brings Vantage back. Nothing of Amazon's is
  disabled. (Fire OS gives apps no way to see a Home press while Amazon's home is already showing,
  hence the fixed window.)
- **Screensaver** (optional, off by default): the same photos with a large clock, as an Android dream.

## Install

Needs `adb` and a Docker host to build (the Dockerfile fetches the Android SDK).

```sh
cd android && docker build -o out .          # -> android/out/CinemaHome.apk
cd .. && ./install.sh <tv-ip>                 # installs, enables the Home overlay, launches
```

Settings live in `android/app/src/main/assets/config.json` (name, location, tickers, apps, stations).
A copy at `/sdcard/Android/data/com.cinemahome.tv/files/config.json` on the TV overrides it without a rebuild.

## Remove

```sh
./uninstall.sh <tv-ip>    # clears the accessibility setting, restores the screensaver, uninstalls
```

## Repo layout

- `android/` — the app (Java, no dependencies beyond the platform; the package id is still `com.cinemahome.tv` from the working title). `HomeController` holds the screen
  logic; `MainActivity` and the `HomeWatch` overlay both host it.
- `install.sh`, `uninstall.sh` — put it on a TV, take it off again.
- `design/` — the mockups, renders and notes from the design phase; not needed to build or run.

Sister project: [Aero](https://github.com/RonakToprani/tv), the party-game console (phones as
controllers) that this home screen launches from its first tile. Separate repo on purpose.

Data sources: Open-Meteo (weather), Yahoo Finance chart API (quotes), Bing image archive and Wikimedia Commons featured landscapes (photos),
somafm.com/channels.json (station logos, now playing). All free; none need keys.

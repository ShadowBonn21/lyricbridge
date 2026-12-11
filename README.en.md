# LyricBridge

**Read in:** [Русский](README.md) · [中文](README.zh.md) · [日本語](README.ja.md)

Shows synced song lyrics **on the lockscreen** for any Android player — Tidal, Spotify, Yandex Music, VK, Deezer, local players and others. No root required.

Works on **ColorOS 16 and 17 — both the Chinese and the Global build**.

Developed and tested on **OPPO Find X7 Ultra (PHY110)**, ColorOS 17 (Android 17), kernel 6.1.157.

Author: **[@shadow1_bonnie](https://t.me/shadow1_bonnie)**

---

## What's new in 0.6

A major interface and feature update.

**Interface**
- Material You design: colors come from the system palette and match the device theme.
- Three tabs instead of one long screen: Lyrics, Settings, About.
- Language is detected automatically from the system (Russian / English / others); the manual switch is gone.
- A modern player-style Now Playing card: cover as the background, the playing app's icon, title and artist, smooth progress, time and controls.
- Play/pause, next and previous buttons right inside the app, plus one-tap jump to the player.

**Lyrics**
- Load local `.lrc` files.
- Search lrclib with artist, duration and match percentage; the chosen variant is **pinned permanently** to the track and used in any player.
- Manual search with a free-form query.
- Source chain: pinned lyrics → local file → player metadata → cache → providers in order.

**Settings**
- Exclude apps: metadata from selected apps is ignored.
- App icons in the exclusion list; recently seen apps are marked and moved to the top.
- Custom API providers: add, edit, enable/disable and reorder.
- Permissions section that marks what has already been granted.
- Shizuku: automatic service binding after reboot when permission is granted.
- Service and Shizuku statuses get a check mark once connected.

---

## How it works

ColorOS has a built-in "lyrics on lockscreen" layer, but it only turns on for apps from the SystemUI whitelist and only if the app itself provides LRC in the `MediaSession` metadata.

LyricBridge works around this:

1. **Reads the active `MediaSession`** of any player through `NotificationListenerService` — the system itself provides title, artist, duration, artwork and position.
2. **Finds the lyrics** in the open [lrclib.net](https://lrclib.net) database, in a local file, in the user's pinned choice, or in player metadata when the player publishes LRC (`ucar.media.metadata.LYRICS_WHOLE`, `lyricInfo` — as QQ Music, Kugou and NetEase do).
3. **Publishes its own proxy `MediaSession`** with the `lyricInfo` key (JSON with `songName`, `artist`, `lyric`, `songId` and more) — that is exactly what `LyricParser` in SystemUI reads.
4. **Masks as a whitelisted package** (`com.netease.cloudmusic`); otherwise ColorOS will not enable the lyric layer.
5. Controls — play/pause/next/prev/seek — are **forwarded to the real player**.

### Key technical details

| Component | Role |
|---|---|
| `MediaListener` | `NotificationListenerService`: tracks sessions, fetches lyrics, publishes the proxy session and notification |
| `Lrc` | `.lrc` parser with timecodes |
| `LyricsApi` | lrclib client: exact request → field search → title search, matching title, artist and duration |
| `Providers` | source chain and user-defined providers |
| `Store` | settings, pinned lyrics, exclusions, recent apps |
| `ShizukuHelper` | service binding through Shizuku |
| `Widgets` | wave progress and hand-drawn icons |
| `MainActivity` | tabs, statuses, permissions |

Lessons learned the hard way:

- Metadata must be published **on lyric line change**, but not more often — otherwise SystemUI restarts the animation and the text flickers.
- `PlaybackState` position must not be pushed too often — the card redraws and the lyrics panel disappears.
- `speed` must be `0` when paused, otherwise the system drifts ahead in time.
- On track change the accumulated LRC and artwork must be reset, otherwise the previous song's text or cover is shown.
- A `[00:00.00]` stub does not replace missing lyrics: ColorOS renders the panel only for real lines.
- Restarting a track with the previous button requires republishing metadata, otherwise the panel stays at the old position.

---

## Install

1. Install the APK from [Releases](../../releases) (or build it yourself).
2. Open the app and grant **notification access** (Settings → Notifications → Notification access → LyricBridge).
3. Allow **notifications**.
4. Play a track in any player and lock the screen.

If lyrics do not appear, press **Rebind service** in Settings. ColorOS does not rebind the listener after a reinstall or reboot by itself; the button either brings the service up or opens the right settings screen. With Shizuku permission granted, the app binds the service automatically.

---

## Build

The project builds **without Gradle**, directly with the Android SDK tools.

Requires: Android SDK (build-tools 35, platform android-35), JDK.

```powershell
# build + push to device
powershell -ExecutionPolicy Bypass -File .\build_one.ps1

# build only (produces LyricBridge.apk)
powershell -ExecutionPolicy Bypass -File .\build.ps1
```

`build.ps1` runs: `aapt2 compile` → `aapt2 link` → `javac` → `d8` → pack `classes.dex` → `zipalign` → `apksigner`.

A debug keystore (`debug.keystore`) is generated before the build and is not committed.

---

## Layout

```
AndroidManifest.xml
src/com/lyricbridge/app/
  MainActivity.java     UI, tabs, permissions
  MediaListener.java    core: sessions, lyrics, proxy session, notification
  LyricsApi.java        lrclib + JSON parsing
  Providers.java        source chain and custom providers
  Store.java            settings, pins, exclusions, recent apps
  ShizukuHelper.java    service binding through Shizuku
  OpenPlayerActivity.java  jump to the player
  Widgets.java          wave progress, control icons
  Lrc.java              LRC parser
res/values/strings.xml
res/drawable/           icons
libs/                   Shizuku API
build.ps1               APK build
build_one.ps1           build + install
test/                   lyrics matching unit test
```

---

## Limitations

- Works **only on ColorOS** (uses its whitelist and metadata keys).
- Package masking is a forced measure: without root the lyric layer cannot be enabled otherwise.
- Tapping the system media card opens this app — Android does not allow replacing that intent; the app has its own button to jump to the player.
- For tracks with an instrumental intro the panel may appear from the first real lyric line.
- Lyrics are matched by title, artist and duration; rare editions and remixes may not be found.
- The lyrics cache is stored locally, so found tracks open instantly and offline.

---

## Disclaimer

The project does not modify players and does not bypass their protection: it reads public `MediaSession` metadata and shows lyrics in its own session. Use it on your own device.

---

Made by **[@shadow1_bonnie](https://t.me/shadow1_bonnie)** · LyricBridge v0.6.1 Beta

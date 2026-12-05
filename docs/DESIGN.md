# Road Trip Hero: design

Synchronized movie playback from a parent's phone ("HQ") to several back-seat tablets, over
the phone's Wi-Fi hotspot. Videos live on the phone; nothing is streamed from the internet.

## Decisions so far

| Topic | Decision |
|---|---|
| Apps | One APK. Each device picks **HQ** or **back-seat tablet** on first launch. Shared logic lives in the pure-Kotlin `:core` module. |
| Access levels | **HQ** (parent phone), **Navigator** (full playback: seek, skip, browse, start games), **Passenger** (play/pause, "Are we there yet?"), **Car Seat** (touch locked, screen pinned; hold the corner lock 2 s, then slide, for basic controls). |
| Min Android | API 24 (7.0). Current Compose Material 3 needs it. No Fire tablet runs Android 6, so nothing is lost. Target API 36, compile API 37.2. |
| Network | The phone's normal hotspot (the user turns it on). The name and password stay the same, so tablets reconnect automatically on later trips. Tablets find HQ at the Wi-Fi gateway address, then by mDNS (NSD), then by a typed-in address. |
| Audio | Plan for the worst case: several devices playing out loud at once. Per-device mode is **Speaker**, **Headphones only** (the default: muted unless headphones are connected) or **Muted**. HQ can also play the audio itself for the car stereo. Each device has a manual timing nudge for speakers that lag, such as Bluetooth. |
| Sync target | ≤ 20 ms between audible devices (beyond that it sounds like an echo). |
| Distribution | GitHub Releases plus a built-in updater. Tablets can also update straight from HQ's APK over the hotspot. F-Droid maybe later, so no Google Play Services or other proprietary dependencies. |
| License | GPL-3.0-or-later. Dependencies are Apache-2.0 (AndroidX, Media3, kotlinx). |

## How sync works

1. **Clock sync** (`core/ClockSync.kt`). Tablets ping HQ: 10/s at first, then 1/s. Each ping/pong gives an NTP-style
   offset estimate. Wi-Fi delay is one-sided noise on top of a stable floor, so only the quarter of
   samples with the smallest round trip are trusted, and their median is used.
2. **One shared state** (`core/Protocol.kt` `PlaybackState`). HQ says "at HQ time *T* the video is
   at position *P*, playing or paused". Every play or seek is scheduled 1.5 s in the future, so all
   devices can load and park at *P* first.
3. **Exact start** (`player/SyncedPlayer.kt`). Each device schedules `play()` for *T* minus its
   own learned start-up latency, which is measured after every start and saved.
4. **Drift correction** (`core/DriftController.kt`). Every 50 ms: compare the actual position with
   the expected one. Under 8 ms, do nothing. Up to 400 ms, nudge playback speed by up to ±5% (pitch is
   corrected, so it isn't noticeable). Beyond that, seek, aiming ahead by a learned per-device seek
   latency.
5. **Slowest device** (`hq/Hq.kt`). If a tablet is still loading 2.5 s after a start, HQ pauses
   everyone and resumes once it's ready. This can be switched off.

Transport: one JSON object per line over TCP port 47630 (control). Video comes over HTTP with Range support
on port 47631, which also serves `/apk` for updates.

## Status

**Done (v0.1, the sync test build):**
- HQ server and foreground service
- library picker
- remote control
- device list with per-device roles, sound modes, volume and timing
- tablet auto-discovery and synced playback
- Navigator, Passenger and Car Seat screens
- screen pinning
- sync stats overlay
- updater
- CI

**Done since (v0.2–0.3):**
- car Wi-Fi (Wi-Fi Direct) with QR code, three-word password
- Up next queue, bookmarks, folder library, Navigator browsing
- browser player for iPads/iPhones (WebSocket + same sync method)
- "Are we there yet?": destination by search (Nominatim) or share from a map app; one OSRM route request,
  then GPS progress on HQ; straight-line × 1.25 fallback; 10-second overlay on tablets (not Car Seat)
- games: Car Bingo, Memory Match, Dots & Boxes, Buzzer Trivia. HQ runs every game
  (core/GameEngine.kt) and broadcasts `GameState`; screens send `GameAction`. Navigator or HQ opens a lobby,
  Passengers and Navigators opt in each round, Car Seat never plays. The shows pause while a game is on.
  Android UI in ui/games/GameUi.kt (also HQ's Games tab); browser UI in assets/web/games.js.

**Done in v0.5:**
- more games: License Plate Hunt, Tap Race, Co-op Coloring; easy/hard trivia; trip champs tally; HQ can play
- notices (`Notice`): message, rest stop (pauses, bookmarks, resumes after), quiet time (now, after this
  video, or a timer; screens go dark)
- own show per tablet: `PlaybackState.channel` is "" for the car's show or the device id. Every state HQ sends
  takes its epoch from one counter, so a screen switching shows never drops the new state as stale. Own-show
  Up next is the rest of the folder.
- allowed folders per tablet (`DeviceConfig.folders`): HQ filters that screen's catalog and refuses its
  commands for other videos; the screen hides a disallowed car show ("Something else is on")
- Trip Prep (hq/TripPrep.kt, Media3 Transformer): checks container and codecs, converts to H.264/AAC MP4 at
  the same size, 720p or 480p, one at a time on the main looper, using the hardware encoder. The converted copy
  keeps the library id, swaps in only when that video isn't on any screen, and can be undone (the original file
  is never touched).

**Done in v0.5.1 (first device notes):**
- labels shrink to fit (ui/FitText.kt, Compose autoSize) instead of being cut off; game pills in a row share it
- HQ Settings cards: full width on phones, equal-size tiles on bigger screens (ui/Tiles.kt); rename HQ
- Trip Prep: nothing ticked to start; quick picks (won't play on iPads / heavy / both / none); only videos that
  need fixing are listed (switch to show all); converted ones listed apart with Undo
- library search (core `Folders.search`, mirrored in app.js): every word, any order, accents ignored
- Bluetooth timing: a tablet-local offset (`Prefs.btAudioOffsetMs`) added only while Bluetooth audio is
  connected; set from the player's corner button. Not on the web (browsers can't tell Bluetooth apart).
- browser QR: with the car Wi-Fi on, two codes (join Wi-Fi, then open the player), since one QR holds one thing
- manual HQ address accepts "http://", a port or a path; Done retries even if unchanged

**Done in v0.5.2:**
- Trip Prep copies are saved next to the original as "Name (RTH 720p).mp4" (or "(RTH)" for same size): the
  Transformer writes a temp file in app storage, which is then copied in with `DocumentsContract.createDocument`
  in the original's parent folder. Needs write access to the added folder: new folders ask for read+write;
  older ones are re-picked once from Trip Prep ("Allow"). Videos added one by one (no folder access) keep
  their copy in app storage. Copies from 0.5.0/0.5.1 move next to their originals when Trip Prep opens.
  Rescans skip the copies (`Library.knownIds`); Undo deletes the copy.

**Done in v0.5.3:**
- first-launch tour (ui/Tour.kt): 7 cards on HQ, 4 on a tablet (for the grown-up setting it up); replay from
  Settings. `Prefs.hqTourSeen` / `tabletTourSeen`.
- battery optimization: the tour's last card and a reminder card in HQ and tablet settings open Android's
  "always run in background" prompt (`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`); the card hides once allowed.
- README screenshots of the player (playback, Up next, search), made in headless Chromium with a fake HQ.

**Done in v0.5.4:**
- the tour shows real screenshots (res/drawable-nodpi/tour_*.webp): captured over adb from a demo library of
  made-up shows, cropped, with a yellow ring on the key control; IPs blurred. Picture beside the words on wide
  screens, above them on phones. README gains an "On the HQ phone" gallery.

**Done in v0.5.4:**
- the tour shows real screenshots (res/drawable-nodpi/tour_*.webp), captured over adb from a demo library of
  made-up shows, cropped, with a yellow ring on the key control; IPs blurred. Picture beside the words on wide
  screens, above them on phones. New cards: "On the road" (what the tablets show for a message, rest stop and
  quiet time) and "Are we there yet?" (HQ's trip card next to the tablet pop-up); tablet roles side by side.
- README: an "On the HQ phone" gallery and Android tablet captures for the road tools.

**Next, roughly in order:**
1. Real-trip feedback on v0.5 (own shows and Trip Prep especially).
2. Ideas: more coloring pictures, per-tablet messages, a "how far have we come" trip summary.

## Screen sizes to support

| Device class | Pixels | Approx. landscape dp |
|---|---|---|
| Small Android handhelds | 640×480 | ~640×480 (smallest; a test case) |
| Fire 7 | 1024×600 | ~1024×600 |
| Fire HD 8, Onn 8/10, generic | 1280×800 | ~960×600 |
| Galaxy Tab A7 Lite / A9 | 1340×800 | ~1000×600 |
| Fire HD 10, Galaxy Tab A8/A9+, Onn 11 Pro | 1920×1200 | ~1280×800 |

Kid controls scale with screen height (80–140 dp). Everything must work at 640×480.

## Test plan for the sync build

1. Turn on the HQ phone's hotspot. Connect every tablet to it.
2. Install the APK everywhere. Choose HQ on the phone and "back-seat tablet" on the others.
3. HQ → Devices: turn on **Show sync stats on tablets**. Set every tablet's sound to **Speaker**.
4. Add a video with clear sharp sounds (a clapping or drum video is ideal). Play.
5. Watch `err` on each tablet. It should settle within ±10 ms in a few seconds. Listen for echo.
6. Try: seeking from HQ, pausing from a Navigator, walking a tablet out of Wi-Fi range and back,
   and "Play audio on this phone" with the car's Bluetooth.
7. Report the `err`, `seek-lat` and `start-lat` numbers for each device.

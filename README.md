<p align="center"><img src="assets/RTH_SUV.png" width="420" alt="Road Trip Hero"></p>

# Road Trip Hero

Synchronized movies for the back seat. A parent's phone ("HQ") plays videos stored on it to
several kids' tablets at once, in step, over the phone's own Wi-Fi. No internet, no streaming
services, no accounts.

**Status:** in active development, and tested on real road trips with a handful of Android
tablets and iPhones.

## Features

**Watching**
- **Synced playback** on cheap tablets: clock sync plus small speed corrections keep screens within a few frames of each other, so you can play out loud.
- **iPads and iPhones too**, in Safari: scan a QR code on HQ. Save it to the Home Screen for an app icon. Nothing to install.
- **Big, kid-sized controls:** play, pause, back 10 seconds, forward 30, previous and next.
- **Up next queue, bookmarks and a folder library**, run from HQ or from a Navigator tablet, with **search** that finds any video by title or folder.
- **Its own show:** any tablet can watch something different from everyone else.
- **Allowed videos per tablet:** limit the little one's screen to a "Little ones" folder. Anything else shows "Something else is on".
- **Trip Prep:** converts videos on the phone, using its video hardware, so they play everywhere (MKV → MP4 for iPads), and shrinks big ones to 720p or 480p for older tablets. Copies are saved next to the originals as `Movie (RTH 720p).mp4`, and the originals are never changed.

<p align="center">
  <img src="docs/screenshots/playback.png" width="400" alt="Playback controls on a tablet">
  <img src="docs/screenshots/up-next.png" width="400" alt="Up next queue">
  <img src="docs/screenshots/search.png" width="400" alt="Searching the library">
</p>

**On the road**
- **"Are we there yet?"** Set a destination on HQ (search, or share from a map app). Tablets get a button that shows time and distance left, with a little car on a road. Uses OpenStreetMap.
- **Rest stop button:** pauses every screen, bookmarks the spot, and shows "Rest stop!" until you're back on the road.
- **Messages to the back seat:** "Snack time! 🍎", "Look out the window! 👀" or your own words, on every screen.
- **Quiet time:** now, after this video, or on a timer. Every screen pauses and goes dark.

<p align="center">
  <img src="docs/screenshots/tablet-eta.png" width="400" alt="Are we there yet? on a tablet">
  <img src="docs/screenshots/tablet-message.png" width="400" alt="A message from HQ on a tablet">
  <img src="docs/screenshots/tablet-reststop.png" width="400" alt="Rest stop on a tablet">
  <img src="docs/screenshots/tablet-quiet.png" width="400" alt="Quiet time on a tablet">
</p>

**Games** (everyone opts in each round; the parent can play too)
- 🚗 **Car Bingo**: spot things out the window.
- 🃏 **Memory Match**: take turns finding pairs.
- ✏️ **Dots & Boxes**: close a box and go again.
- ❓ **Buzzer Trivia**: easy and hard question sets, with a bonus point for the fastest right answer.
- 🗺️ **License Plate Hunt**: claim U.S. states and Canadian provinces as you spot them.
- ⚡ **Tap Race**: ten seconds of the fastest tapping you can do.
- 🎨 **Co-op Coloring**: everyone colors the same picture at once.
- **Trip champs**: a running tally of wins for the whole trip.

<p align="center">
  <img src="docs/screenshots/games.png" width="400" alt="Picking a game">
  <img src="docs/screenshots/license-plates.png" width="400" alt="License Plate Hunt">
  <img src="docs/screenshots/coloring.png" width="400" alt="Co-op Coloring">
</p>

**Set-up**
- **Access levels** for each tablet, set from HQ:
  - **Navigator:** full controls, browsing, starts games.
  - **Passenger:** play/pause, "Are we there yet?", plays games.
  - **Car Seat:** the screen is locked, with a grown-up unlock.
- **Car Wi-Fi:** HQ makes its own network with a QR code and a three-word password, and tablets rejoin it automatically.
- **Sound per device:** speaker, headphones only (wired or Bluetooth), or muted. HQ can also play the sound through the car stereo. Bluetooth headphones get their own timing nudge.
- **A quick tour** the first time you open the app (replay it from Settings), plus a reminder to stop Android's battery saver from putting the app to sleep mid-trip.
- **Built-in updater:** from GitHub releases, or straight from the HQ phone with no internet.

**On the HQ phone**

<p align="center">
  <img src="docs/screenshots/hq-remote.png" width="260" alt="Remote: playback for every screen, car tools">
  <img src="docs/screenshots/hq-library.png" width="260" alt="Library with search and Trip Prep">
  <img src="docs/screenshots/hq-devices.png" width="260" alt="Devices: roles, sound and allowed videos per tablet">
</p>
<p align="center">
  <img src="docs/screenshots/hq-trip-prep.png" width="260" alt="Trip Prep">
  <img src="docs/screenshots/hq-games.png" width="260" alt="Games, with the parent playing too">
  <img src="docs/screenshots/hq-settings.png" width="260" alt="Settings">
</p>

See [docs/DESIGN.md](docs/DESIGN.md) for how it works.

## Install

Download the APK from [Releases](https://github.com/amruthwo/RoadTripHero/releases) onto the phone
and each tablet (Android 7.0 or newer). On Fire tablets, allow "Apps from unknown sources" first.
iPads and iPhones need no install: open the address shown on HQ's Devices tab.

### First trip

1. On the parent's phone, open Road Trip Hero and choose **This is the HQ phone**. Add a folder of videos in **Library**.
2. Under **Devices**, turn on the car Wi-Fi. Join it on each tablet by scanning the QR code.
3. Open Road Trip Hero on each tablet and choose **This is a back-seat tablet**. Tablets find HQ by themselves.
4. Give each tablet a name and an access level under **Devices**, then press play.

## Build

```sh
./gradlew :core:test :app:assembleDebug
```

Requires JDK 21+ and the Android SDK (compile SDK 37.2).

## License

GPL-3.0-or-later. See [LICENSE](LICENSE). Artwork in `assets/` by the project author.

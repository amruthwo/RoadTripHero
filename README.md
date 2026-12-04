<p align="center"><img src="assets/RTH_SUV.png" width="420" alt="Road Trip Hero"></p>

# Road Trip Hero

Synchronized movies for the back seat. A parent's phone ("HQ") plays videos stored on it to
several kids' tablets at once, perfectly in step, over the phone's Wi-Fi hotspot. No internet,
no streaming services, no accounts.

**Status: early development.** The current build is for testing sync on real devices.

## Features

- **Synced playback** across cheap tablets: clock sync plus small inaudible speed corrections, aiming for under 20 ms between devices playing out loud.
- **Access levels** for each tablet, set from HQ:
  - **Navigator:** full controls.
  - **Passenger:** play/pause only.
  - **Car Seat:** the screen is locked, with a grown-up unlock.
- **Sound per device:** speaker, headphones only, or muted. HQ can also play the sound through the car stereo.
- **Remembers devices:** tablets find HQ automatically and get friendly names like "Clever Grape".
- **Built-in updater:** from GitHub releases, or straight from the HQ phone with no internet.

Planned: QR pairing, background conversion to 480p/720p for weak tablets, bookmarks and queue,
an **"Are we there yet?"** trip-progress overlay (OpenStreetMap), and simple car games.
See [docs/DESIGN.md](docs/DESIGN.md).

## Install

Download the APK from [Releases](https://github.com/amruthwo/RoadTripHero/releases) onto the phone
and each tablet (Android 7.0 or newer). On Fire tablets, allow "Apps from unknown sources" first.

## Build

```sh
./gradlew :core:test :app:assembleDebug
```

Requires JDK 21+ and the Android SDK (compile SDK 37.2).

## License

GPL-3.0-or-later. See [LICENSE](LICENSE). Artwork in `assets/` by the project author.

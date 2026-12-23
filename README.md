# GeoShred MIDI

![Version](https://img.shields.io/badge/version-v1.1.0-39E61C)
![Platform](https://img.shields.io/badge/platform-Android%208.0%2B-1E293B)
![License](https://img.shields.io/badge/license-MIT-22C55E)

![GeoShred MIDI Banner](assets/banners/banner.png)

**Expressive Android MPE and MIDI fretboard, piano, and isomorphic grid controller for DAWs and hardware/software synthesizers.**

GeoShred MIDI turns an Android tablet or phone into a low-latency stringed and keyboard MPE controller over USB-C, Wi-Fi RTP-MIDI, or Bluetooth LE MIDI. *It produces no internal audio — it controls external MPE and MIDI instruments.*

---

## Feature Highlights

- **Three Playing Surfaces:** Instant switching between **Fretboard** (6 tunings incl. All Fourths & Standard Guitar), **Piano** (MPE keys), and **Isomorphic Grid**.
- **v1.1 Silk-Slide Physics Engine:** C2 quintic attack taper, velocity-adaptive One-Euro touch denoising, and rest-only pitch rounding (`Snap`, `Round`, or `Slide`).
- **Per-Finger MPE & Standard MIDI:** Lower-Zone MPE (`Ch 1` master, `Ch 2–16` members, `±48` semitones default), vertical `CC 74` timbre, pressure/S Pen aftertouch, and Standard MIDI fallback.
- **Musical Configuration:** 25 scales (Western, Pentatonic, Symmetric, Chromatic, Indian Ragas, Custom), microtonal offsets (`12-TET`, Just Intonation, Shruti), whammy ribbon, sustain, and user presets.
- **Three Transports:** USB-C MIDI (`dlopen("libamidi.so")` on API 29+ with Java fallback on API 26–28), Wi-Fi RTP-MIDI, and Bluetooth LE MIDI.

---

## Screenshots

| Fretboard Surface | Piano MPE Surface |
| :---: | :---: |
| ![Fretboard](assets/screenshots/fretboard.png) | ![Piano MPE](assets/screenshots/piano.png) |

| Isomorphic Grid Surface | Expression & Tuning Settings |
| :---: | :---: |
| ![Isomorphic Grid](assets/screenshots/isomorphic-grid.png) | ![Expression Settings](assets/screenshots/expression-settings.png) |

---

## Supported Platforms

| Component | Requirement |
| :--- | :--- |
| **Android Device** | Android 8.0 or newer (`minSdk 26`, `targetSdk 34`; Android 10+ recommended for `AMidi`) |
| **CPU Architectures** | Universal (`arm64-v8a`, `armeabi-v7a`, `x86_64`) |
| **Computer / DAW** | Windows, macOS, or Linux with an MPE or standard MIDI DAW/synth (tested design targets: Ableton Live, REAPER) |

---

## Download & Installation

Download the release files from [**GitHub Releases**](https://github.com/MayankSutradhar0305/GeoShred-MIDI/releases):
- `GeoShred-MIDI-v1.1.0-Android.apk` — Universal signed Android APK (`com.geoshred.midi`)
- `GeoShred-MIDI-v1.1.0-Source.zip` — Source code archive
- `SHA256SUMS.txt` — File verification checksums

---

## Quick Start

1. Install **`GeoShred-MIDI-v1.1.0-Android.apk`** on your Android device.
2. Connect via **USB-C data cable** to your computer, pull down the notification shade, tap **USB**, and select **MIDI**.
3. Open your DAW, enable your Android MIDI input (turn **MPE ON** in your DAW/synth with `±48` pitch-bend range), and play.

👉 Full MPE, `rtpMIDI`, and BLE setup: **[docs/SETUP_GUIDE.md](docs/SETUP_GUIDE.md)**
👉 MPE engine & 250 Hz tick details: **[docs/MPE_ENGINE_NOTES.md](docs/MPE_ENGINE_NOTES.md)**

---

## Compatibility & External Requirements

- **MPE Synthesizers:** Different synths expose MPE pitch-bend range differently (`±48` default in GeoShred MIDI). Disable MPE in `TUNE EXPR` when driving non-MPE synths.
- **Wi-Fi RTP-MIDI on Windows:** Requires external **rtpMIDI** software (Tobias Erichsen); macOS includes Network MIDI in Audio MIDI Setup.

---

## Troubleshooting

- **Stepped or jumped pitch bends:** Match MPE ON and `±48` pitch-bend range on both GeoShred MIDI and your synth plugin.
- **No sound:** Load a software synth on an armed DAW track.

👉 Full troubleshooting guide: **[docs/TROUBLESHOOTING.md](docs/TROUBLESHOOTING.md)**

---

## Build from Source

See **[docs/BUILD_GUIDE.md](docs/BUILD_GUIDE.md)** for JDK 17, Android SDK 34, NDK `26.1.10909125`, CMake `3.22.1`, test, and release signing commands.

---

## Release Checklist & Project Policies

- Release QA checklist: **[RELEASE_CHECKLIST.md](RELEASE_CHECKLIST.md)**
- Version history: **[CHANGELOG.md](CHANGELOG.md)**
- Contributing: **[CONTRIBUTING.md](CONTRIBUTING.md)**
- Security reporting: **[SECURITY.md](SECURITY.md)**
- License: **[LICENSE](LICENSE)** — MIT License

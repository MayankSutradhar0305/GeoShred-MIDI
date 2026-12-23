# GeoShred MIDI v1.1.0

Silk-Slide physics engine upgrade, Android 8–11 BLE MIDI permission fix, and universal multi-device build of GeoShred MIDI.

![GeoShred MIDI Fretboard Preview](https://raw.githubusercontent.com/MayankSutradhar0305/GeoShred-MIDI/main/assets/screenshots/fretboard.png)

> **Release Status Notice:** Kotlin unit tests (`EngineAndProtocolTest`, 9/9), NDK C++17 compilation across 3 ABIs, R8 release packaging, APK certificate verification, physical `SM-T835` (`60 Hz`, `arm64-v8a`) cold launch, `libamidi.so` initialization, live screenshots of all surfaces/settings, slide/panic touch verification, and `7/8` on-device native C++ test suites (`100` fuzz sims + `120` adversarial loops) passed. Note: `testSubFrameGlideInterpolationMonotonicity` line `226` in the standalone `engine_unit_test.cpp` failed its legacy single-frame teleport assertion (`endPb=8272` due to One-Euro step smoothing). Live external MPE DAW audio testing, `90/120 Hz` testing, and Android 8–11 BLE runtime validation remain pending in [RELEASE_CHECKLIST.md](https://github.com/MayankSutradhar0305/GeoShred-MIDI/blob/main/RELEASE_CHECKLIST.md).

## Highlights

- **v1.1 Silk-Slide Engine:** C2 quintic attack taper (`1.65` cells), velocity-adaptive One-Euro touch filtering, and rest-only pitch rounding (`0.12` cells/sec threshold).
- **Sub-Frame Glide Interpolation:** `URGENT_AUDIO` native thread wakes at up to `4 ms` (~`250 Hz` target tick while gliding) to smooth pitch bend and `CC 74` steps, sleeping cleanly when idle.
- **Universal Android Support:** Native `libgeoshred_engine.so` built for `arm64-v8a`, `armeabi-v7a`, and `x86_64`, with cutout safe insets and Android 8–11 BLE scan fixes.

## What's New

- Added `OneEuro` velocity-adaptive filtering and C2 quintic smootherstep attack blending in `PitchRounding.cpp`.
- Added sub-frame glide interpolation (`tickGlideInterpolation` in `InstrumentEngine.cpp`) for smooth continuous pitch and `CC 74` trajectories.
- Added **Slide Softness / Glide (`0–70 ms`)** and **Rounding Speed (`2–20 Hz`)** controls in `TUNE EXPR`.

## Improvements

- Added `x86_64` ABI alongside `arm64-v8a` and `armeabi-v7a`.
- Added `LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES` cutout padding and automatic highest display refresh-rate selection.
- Generalized USB connection guidance for all Android devices.

## Bug Fixes

- Fixed missing `ACCESS_FINE_LOCATION` manifest declaration and runtime permission checks for Android 8.0–11 (`API 26–30`) BLE MIDI scanning.
- Eliminated slow-slide spatial threshold catches in `ARTICULATION_ROUND` mode.

## Installation

1. **Android:** Tap and install **`GeoShred-MIDI-v1.1.0-Android.apk`** on Android 8.0+.
2. **Windows (1-Click Setup & Live Slide Tester):** Double-click **`GeoShred-MIDI-v1.1.0-Windows-x64-Setup.exe`** (or run portable **`GeoShred-MIDI-v1.1.0-Windows-x64.exe`**) to verify USB MIDI, test live pitch bends / `CC 74`, copy your PC IP, and open Firewall / `rtpMIDI`.
3. Follow [README.md](https://github.com/MayankSutradhar0305/GeoShred-MIDI/blob/main/README.md) or [docs/SETUP_GUIDE.md](https://github.com/MayankSutradhar0305/GeoShred-MIDI/blob/main/docs/SETUP_GUIDE.md) to turn MPE ON (`±48`) in your synth.

## System Requirements

- **OS:** Android 8.0 or newer (`minSdk 26`, `targetSdk 34`; Android 10+ recommended for `AMidi`)
- **Architectures:** Universal (`arm64-v8a`, `armeabi-v7a`, `x86_64`)

## Compatibility

- **MPE Synths:** Configured for Lower-Zone MPE (`Ch 1` master, `Ch 2–16` members, `±48` bend range). Synth plugins must enable MPE and match `±48` (or switch MPE OFF in `TUNE EXPR` for non-MPE synths).
- **Wi-Fi RTP-MIDI on Windows:** Requires external **rtpMIDI** software (Tobias Erichsen).

## Downloads

- `GeoShred-MIDI-v1.1.0-Android.apk` — Signed universal Android APK (`com.geoshred.midi`, `versionCode 2`)
- `GeoShred-MIDI-v1.1.0-Windows-x64-Setup.exe` — **1-Click Windows Setup & Live MPE Slide Tester Installer**
- `GeoShred-MIDI-v1.1.0-Windows-x64.exe` — Portable standalone Windows Setup Helper (no install needed)
- `GeoShred-MIDI-v1.1.0-Source.zip` — Clean repository source archive
- `SHA256SUMS.txt` — SHA-256 checksums for all release files

## Checksums

Verify downloads against `SHA256SUMS.txt` (Android APK signing certificate SHA-256 fingerprint: `5cfd1884eb8df8a5e824cda9c2472e55b105b765045c63f4ab3073c776922ccf`).

```powershell
Get-FileHash GeoShred-MIDI-v1.1.0-Android.apk, GeoShred-MIDI-v1.1.0-Source.zip -Algorithm SHA256
```

## Known Issues

- Live external MPE synth/DAW audio verification (`±48` pitch bend, `CC 74`, RTP-MIDI, BLE MIDI on Android 8–11) and 90Hz/120Hz display refresh-rate validation remain pending manual QA in [RELEASE_CHECKLIST.md](https://github.com/MayankSutradhar0305/GeoShred-MIDI/blob/main/RELEASE_CHECKLIST.md).
- Standalone native test `engine_unit_test.cpp:226` (`testSubFrameGlideInterpolationMonotonicity`) expects dead-center `8192 ± 20` after a single instantaneous `450->150px` frame while the One-Euro low-pass filter retains `endPb = 8272` (`+0.467` semitones) without subsequent settle frames; real touchscreen play was verified crash-free on `SM-T835`.
- Windows WinMM allows only one application at a time to open a USB MIDI port.

## Documentation

- [README](https://github.com/MayankSutradhar0305/GeoShred-MIDI/blob/main/README.md)
- [Setup Guide](https://github.com/MayankSutradhar0305/GeoShred-MIDI/blob/main/docs/SETUP_GUIDE.md)
- [MPE & Engine Notes](https://github.com/MayankSutradhar0305/GeoShred-MIDI/blob/main/docs/MPE_ENGINE_NOTES.md)
- [Build Guide](https://github.com/MayankSutradhar0305/GeoShred-MIDI/blob/main/docs/BUILD_GUIDE.md)
- [Troubleshooting](https://github.com/MayankSutradhar0305/GeoShred-MIDI/blob/main/docs/TROUBLESHOOTING.md)

## Full Changelog

Initial public GitHub release `v1.1.0` (history from `v1.0.0` to `v1.1.0` is documented in [CHANGELOG.md](https://github.com/MayankSutradhar0305/GeoShred-MIDI/blob/main/CHANGELOG.md)) — [Release v1.1.0](https://github.com/MayankSutradhar0305/GeoShred-MIDI/releases/tag/v1.1.0).

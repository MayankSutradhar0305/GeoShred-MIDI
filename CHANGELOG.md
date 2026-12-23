# Changelog

All notable changes to **GeoShred MIDI** are documented in this file.

The format follows [Keep a Changelog](https://keepachangelog.com/) and [Semantic Versioning](https://semver.org/).

## [Unreleased]

## [1.1.0] - 2026-12-23

### Added
- v1.1 **Silk-Slide & Pitch Rounding Engine** in C++17: C2 quintic smootherstep attack taper (`1.65` cell widths), velocity-adaptive One-Euro touch filtering, and rest-only time-rate rounding (`0.12` cells/sec threshold).
- Sub-frame glide interpolation loop (`4 ms` / up to `250 Hz` target tick while voices glide, blocking sleep when idle) on the `URGENT_AUDIO` sender thread (`tickGlideInterpolation`).
- **Slide Softness / Glide (`0–70 ms`, default `24 ms`)** and **Rounding Speed (`2–20 Hz`, default `7 Hz`)** controls in `TUNE EXPR`.
- Windows Setup & Live MPE Connection Assistant (`GeoShred-MIDI-v1.1.0-Windows-x64.exe`) and 1-click Windows Setup Installer (`GeoShred-MIDI-v1.1.0-Windows-x64-Setup.exe`) with live MPE Pitch Bend (`±48`) / CC74 tester, PC IP/rtpMIDI launch, and Windows Firewall rule helper.
- Added `x86_64` ABI alongside `arm64-v8a` and `armeabi-v7a`.
- Added `LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES`, display cutout safe insets, and automatic highest display refresh-rate selection.

### Changed
- Bumped `versionCode` to `2` and `versionName` to `1.1.0`.
- Generalized in-app USB connection tip for all Android devices.
- Enforced strict release signing in Gradle so release builds fail explicitly without keystore credentials instead of falling back to debug signing.

### Fixed
- Added `ACCESS_FINE_LOCATION` (`maxSdkVersion="30"`) and runtime checks for Android 8.0–11 (`API 26–30`) BLE MIDI scanning in `AndroidManifest.xml`, `BleMidiTransport.kt`, and `MainActivity.kt`.
- Eliminated slow-slide spatial threshold jumps in `ARTICULATION_ROUND` mode (`PitchRounding.cpp`).

## [1.0.0] - 2026-12-07

### Added
- Initial Fretboard, Piano, and Isomorphic Grid surfaces backed by C++17 engine (`libgeoshred_engine.so`).
- Lower-Zone MPE (`Ch 1` master, `Ch 2–16` members, `±48` bend default) and Standard MIDI mode.
- USB-C MIDI (`dlopen("libamidi.so")` on API 29+ with Java `MidiInputPort` fallback on API 26–28), Wi-Fi RTP-MIDI, and BLE MIDI transports.
- 25 scales (Western, Pentatonic, Symmetric, Chromatic, Indian Ragas, Custom), 6 tunings, microtonal offsets, whammy ribbon, sustain, and user presets.

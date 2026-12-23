# GeoShred MIDI Troubleshooting Guide

---

## Pitch Slides, MPE & Audio

### No sound when playing notes
- **Symptom:** Visual touch glows appear, and **Hold Test C4** sends MIDI, but no audio plays.
- **Possible Cause:** GeoShred MIDI produces **no internal sound** — it sends MIDI/MPE only. Either the DAW track isn't armed or no synth plugin is loaded.
- **Solution:** Load an instrument plugin on an armed DAW track and confirm the Android MIDI input is enabled.

### Pitch slides cut off, retrigger, or bend the wrong distance
- **Symptom:** Sliding 2 frets bends an octave or stalls/retriggers harshly.
- **Possible Cause:** Receiver synth pitch-bend range doesn't match GeoShred MIDI's `±48` MPE range, or synth is in single-channel mode with MPE still enabled.
- **Solution:**
  - For MPE synths: Enable **MPE** in the synth and set pitch-bend range to **`±48`**.
  - For classic non-MPE synths: Open **TUNE EXPR** in GeoShred MIDI, turn **MPE OFF**, and set **Std Bend Range** to match your synth (`±2` or `±12`).

---

## USB-C, Wi-Fi & Bluetooth MIDI

### USB-C MIDI does not connect or drops out
- **Symptom:** Status stays on waiting or stops sending mid-session.
- **Possible Cause:** Android USB mode is still set to Charging/MTP, another Windows app holds the USB MIDI port, or a device vendor `AMidi` quirk occurred.
- **Solution:**
  1. Set Android USB mode to **MIDI** from the notification shade.
  2. Close other Windows DAWs/MIDI apps (WinMM allows one app per port).
  3. In **USB MIDI** dialog, toggle **Force Java USB MIDI compatibility** if `libamidi.so` behaves inconsistently on a specific Android device.

### BLE MIDI scan shows no devices
- **Symptom:** Tapping **Scan BLE MIDI** finds nothing.
- **Possible Cause:** Missing Location permission on Android 8–11 (`API 26–30`) or Bluetooth permission on Android 12+, or receiver is not advertising BLE MIDI UUID `03B80E5A-EDE8-4B33-A751-6CE34EC4C700`.
- **Solution:** Grant requested permissions and tap **Scan BLE MIDI** again.

---

## Build Issues

### Release build fails with "Release signing keystore not configured"
- **Symptom:** `./gradlew assembleRelease` stops before building.
- **Possible Cause:** Public repositories intentionally exclude `.jks` keys and passwords.
- **Solution:** Use `./gradlew assembleDebug` for development, or supply `KEYSTORE_FILE`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD` environment variables (see [BUILD_GUIDE.md](BUILD_GUIDE.md)).

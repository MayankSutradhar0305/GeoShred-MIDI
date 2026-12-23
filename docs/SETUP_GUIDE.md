# GeoShred MIDI Setup Guide

---

## 1. Install on Android

1. Download **`GeoShred-MIDI-v1.1.0-Android.apk`** onto your Android phone or tablet (Android 8.0 / API 26+; Android 10+ recommended for native `AMidi` USB performance).
2. Open the APK file and allow **"Install unknown apps"** if prompted.

---

## 2. Connect to Your Computer / DAW

### Option A: USB-C Cable (Recommended — Lowest Lag)
1. Connect a **USB-C data cable** between your Android device and your computer.
2. Pull down the Android notification shade, tap the **USB** entry, and select **MIDI**.
3. Open **GeoShred MIDI**. Tap **USB MIDI** on the right utility strip to view status or press **Hold Test C4**.

### Option B: Wi-Fi RTP-MIDI (Requires External Software on Windows)
- **Windows:** Install and run **rtpMIDI** (Tobias Erichsen), start a session (port `5004`), and allow it in Windows Firewall on Private networks.
- **macOS:** Open **Audio MIDI Setup > Window > Show MIDI Studio > Network** and enable a session.

Then in GeoShred MIDI: tap **USB MIDI** on the right strip, enter your computer's local IP and port (`5004`), and tap **Connect RTP**.

### Option C: Bluetooth LE MIDI
1. Turn on **Bluetooth** on your Android device.
2. Tap **USB MIDI** on the right strip and tap **Scan BLE MIDI** (grant Bluetooth / Location permissions if requested).
3. Select your computer or BLE MIDI receiver.

---

## 3. Configure Your DAW for MPE Slides

1. Enable your Android MIDI port in your DAW's MIDI Preferences (**Ableton Live:** turn on **MPE** for that input; **REAPER:** enable MIDI input).
2. On your synth plugin (e.g., Vital, Surge XT, GeoSWAM):
   - Turn **MPE ON**.
   - Set **MPE Pitch Bend Range = ±48 semitones** (matching GeoShred MIDI's default `mpeBendRange = 48`).
3. **Using a non-MPE synth?** Tap **TUNE EXPR** on the right strip, switch **MPE OFF** (Standard MIDI mode), and match **Std Bend Range** (`±2`, `±12`, or `±24`) to your synth.

👉 Deep dive into MPE, Silk-Slide, and 250 Hz engine timing: **[MPE_ENGINE_NOTES.md](MPE_ENGINE_NOTES.md)**

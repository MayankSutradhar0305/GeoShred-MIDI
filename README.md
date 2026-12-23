# GeoShred MIDI

[![Download Android App](https://img.shields.io/badge/Download%20Android-GeoShred%20MIDI%20APK-39E61C?style=for-the-badge&logo=android)](https://github.com/MayankSutradhar0305/GeoShred-MIDI/releases/latest/download/GeoShred-MIDI-v1.1.0-Android.apk)
[![Download Windows Setup Tool](https://img.shields.io/badge/Download%20Windows-1--Click%20Setup%20Tool-0078D6?style=for-the-badge&logo=windows)](https://github.com/MayankSutradhar0305/GeoShred-MIDI/releases/latest/download/GeoShred-MIDI-v1.1.0-Windows-x64-Setup.exe)

![GeoShred MIDI Banner](assets/banners/banner.png)

**Play smooth, guitar-like pitch slides, vibrato, and MPE chords on your Android tablet or phone with your Windows music software (DAW / synth).**

> **Important:** GeoShred MIDI sends MPE/MIDI control signals only — open a synthesizer in your DAW (like Vital, Surge XT, or GeoSWAM) to hear sound.

---

## Download (1-Click)

Pick your device below — downloads start right away:

| Device | What to Download | How to Use |
| :--- | :--- | :--- |
| **Android** *(8.0 or newer)* | [**Download GeoShred MIDI Android App (.apk)**](https://github.com/MayankSutradhar0305/GeoShred-MIDI/releases/latest/download/GeoShred-MIDI-v1.1.0-Android.apk) | Tap to install on your tablet or phone |
| **Windows 10 / 11** *(Recommended)* | [**Download Windows Setup Tool (Setup.exe)**](https://github.com/MayankSutradhar0305/GeoShred-MIDI/releases/latest/download/GeoShred-MIDI-v1.1.0-Windows-x64-Setup.exe) | Double-click once — installs Desktop helper & live slide tester |
| **Windows** *(No Install / Portable)* | [**Download Portable Windows Setup Helper (.exe)**](https://github.com/MayankSutradhar0305/GeoShred-MIDI/releases/latest/download/GeoShred-MIDI-v1.1.0-Windows-x64.exe) | Double-click to test MPE slides & set up Wi-Fi right away |

👉 See all files and checksums on [**Releases**](https://github.com/MayankSutradhar0305/GeoShred-MIDI/releases).

---

## Easy Setup (Windows + Android)

### Step 1 — Install on Android (1 Minute)
1. On your Android 8.0+ tablet or phone, tap **Download GeoShred MIDI Android App (.apk)** above.
2. Open the downloaded file and tap **Install**.
   *(If prompted, tap **Settings → Allow from this source** once.)*

### Step 2 — Setup on Windows (1 Click)
1. Click **Download Windows Setup Tool (Setup.exe)** above.
2. Double-click the downloaded file and click **Install → Finish**.
   *(If a blue "Windows protected your PC" box appears, click **More info → Run anyway**.)*
3. **GeoShred MIDI Setup Helper** opens automatically and monitors your Windows MIDI connection.

---

## Step 3 — Connect & Play Slides (2 Minutes)

### Option A — USB Cable (Fastest & Easiest)
1. Plug a **USB-C data cable** between your Android device and Windows PC.
2. On Android, swipe down from the top of the screen, tap the **USB** notification, and pick **MIDI**.
3. Open **GeoShred MIDI** on Android.
4. *(Optional test)* Click **Start Live Slide Test** inside **GeoShred MIDI Setup Helper** on Windows and slide a finger — you will see live notes, pitch slides, and `CC 74` expression!
5. Open your DAW / synth plugin:
   - Enable Android MIDI input (turn **MPE ON** in your synth and set **Pitch Bend Range = ±48**).
   - *Using a normal (non-MPE) synth?* Tap **TUNE EXPR** on the right side of GeoShred MIDI and switch **MPE OFF**.

### Option B — Wireless Wi-Fi
1. Make sure both devices are on the **same Wi-Fi**.
2. In **GeoShred MIDI Setup Helper** on Windows, click **Download Free rtpMIDI** *(if needed)*, click **Allow Wi-Fi MIDI in Firewall**, and click **Copy PC IP**.
3. In GeoShred MIDI on Android, tap **USB MIDI** on the right strip, type your PC IP + port `5004`, and tap **Connect RTP**.

---

## Screenshots (Captured on Android Tablet)

| Fretboard Surface | Piano MPE Surface |
| :---: | :---: |
| ![Fretboard](assets/screenshots/fretboard.png) | ![Piano MPE](assets/screenshots/piano.png) |

| Isomorphic Grid Surface | Expression & Tuning Settings |
| :---: | :---: |
| ![Isomorphic Grid](assets/screenshots/isomorphic-grid.png) | ![Expression Settings](assets/screenshots/expression-settings.png) |

---

## Quick Help

- **Slides jump or bend too little/too far?** Make sure both GeoShred MIDI and your synth plugin have **MPE ON** and **Pitch Bend Range = ±48**.
- **No sound?** Load a software synth on an armed DAW track, and close **GeoShred Live Test** before opening your DAW (Windows allows only one app per USB MIDI port).

---

<details>
<summary><strong>More Documentation &amp; Developer Links</strong></summary>

- Detailed MPE / rtpMIDI / BLE Setup Guide: **[docs/SETUP_GUIDE.md](docs/SETUP_GUIDE.md)**
- MPE & 250 Hz Silk-Slide Engine Notes: **[docs/MPE_ENGINE_NOTES.md](docs/MPE_ENGINE_NOTES.md)**
- Troubleshooting: **[docs/TROUBLESHOOTING.md](docs/TROUBLESHOOTING.md)**
- Build from Source (JDK / NDK / CMake): **[docs/BUILD_GUIDE.md](docs/BUILD_GUIDE.md)**
- Release QA Checklist: **[RELEASE_CHECKLIST.md](RELEASE_CHECKLIST.md)**
- Changelog: **[CHANGELOG.md](CHANGELOG.md)** | Security: **[SECURITY.md](SECURITY.md)** | License: **[LICENSE](LICENSE)** (MIT)

</details>

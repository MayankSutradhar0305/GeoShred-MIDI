# GeoShred MIDI MPE & Engine Reference

Details below reflect the implemented C++17 native engine (`app/src/main/cpp/`) and Kotlin state models (`EngineModels.kt`).

---

## 1. MPE & Standard MIDI Modes

### Lower-Zone MPE Channel Allocation (Default: Enabled)

```
Touch Fingers (Up to 15) ──► LRU Channel Allocator (MpeAllocator.cpp)
   ├── Master Controls (Whammy PB, Sustain CC64, RPN 0x0006/0x0000) ──► MIDI Ch 1
   └── Per-Finger Voices (PB ±48 + CC74 + Ch Pressure BEFORE NoteOn) ──► MIDI Ch 2..16
```

- **Master Channel:** MIDI **Channel 1** (receives global Whammy pitch bend and Sustain `CC 64`).
- **Member Channels:** MIDI **Channels 2–16** (`15` member channels allocated LRU; steals oldest active voice when full).
- **MPE Initialization Sequence (`MidiPacketBuilder::writeMpeInit`):**
  1. `RPN 0x0006` on Channel 1 -> sets Lower Zone member count (`15`).
  2. `RPN 0x0000` on Channel 1 -> sets Master pitch-bend range (`±12` semitones default).
  3. `RPN 0x0000` on Channel 2 -> sets Member pitch-bend range (`±48` semitones default).
- **Per-Note Message Ordering:** Pitch Bend (`0xE0`), `CC 74` Timbre (`0xB0`), and Channel Pressure (`0xD0`) are always sent *before* `Note On` (`0x90`), preventing pitch swoops at note attack.

### Standard MIDI Fallback (MPE: Off)
- Sends notes on a single configured MIDI channel (`stdChannel`, default **Channel 1**), configurable polyphony cap (`1–15`, oldest voice stolen), and standard pitch bend range (`±2` semitones default — raise to `±12` or `±24` to match your synth for wide slides).

> **Receiver Compatibility Note:** Not all synthesizers support MPE or `±48` pitch bend identically. Always match your synth's MPE toggle and pitch-bend range (`±48` for MPE synths like Vital, Surge XT, or SWAM; or disable MPE in `TUNE EXPR` for classic synths).

---

## 2. Silk-Slide Engine & 250 Hz Interpolation

### Articulation Mode Comparison

| Mode | Initial Attack | During Horizontal Slide | At Rest / Pause | Best For |
| :--- | :--- | :--- | :--- | :--- |
| **Snap** | Quantized to scale | Stepped scale transitions | Locked to scale note | Discrete piano / synth leads |
| **Round** | Snapped in-tune | Smooth glide (no spatial cliff) | Softly settles toward scale when speed < `0.12` cells/s | Guitar / expressive fretted leads |
| **Slide** | Snapped in-tune | Continuous microtonal glide (C2 taper + One-Euro filter) | Holds exact finger pitch + vibrato | Fretless strings / Raga / Gamaka |

- **Engine Tick vs Physical MIDI Transmission Rate:**
  - While voices are gliding (`hasGlidingVoices_ == true`), the `URGENT_AUDIO` sender thread (`PRIO -19`) wakes every **`4 ms` (~`250 Hz` target interpolation cadence)** to compute smoothed pitch-bend and `CC 74` steps, and sleeps at 0% CPU when no voices are gliding.
  - *Important:* `250 Hz` is the internal C++ engine interpolation frequency. Actual MIDI packet emission rate over the wire is bounded by deadband filtering and downstream transport hardware (Android USB MIDI host polling, Wi-Fi RTP-MIDI packet scheduling, or BLE connection intervals).

---

## 3. Surfaces, Scales & Panic

- **Surfaces:** `Fretboard` (guitar/strings, 6 tunings incl. All Fourths & Standard Guitar), `Piano` (continuous or key-snapped), `Isomorphic Grid`.
- **Scales & Microtonality:** `25` scale presets (Western, Pentatonic, Symmetric, Chromatic, Indian Ragas, Custom 12-bit mask) + `12-TET`, `5-Limit Just Intonation`, and `Indian Shruti` cent offsets.
- **ALL OFF (Panic):** `MidiPacketBuilder::writeAllChannelReset` sends Sustain Off (`CC 64=0`), All Notes Off (`CC 123=0`), All Sound Off (`CC 120=0`), Reset All Controllers (`CC 121=0`), and Center Pitch Bend (`8192`) across all 16 channels (`1–16`).

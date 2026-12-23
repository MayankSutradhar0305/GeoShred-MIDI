# GeoShred MIDI Release Checklist

## Verified Checks (Build Host + SM-T835 Android 10 Device)
- [x] Kotlin JVM unit tests passed (`EngineAndProtocolTest`: `9/9` tests, `0` failures)
- [x] Universal release APK built (`arm64-v8a`, `armeabi-v7a`, `x86_64`) with R8 minification (`GeoShred-MIDI-v1.1.0-Android.apk`, `versionCode 2`, `versionName 1.1.0`)
- [x] Release APK signing verified (`apksigner verify --print-certs`, SHA-256 fingerprint `5cfd1884eb8df8a5e824cda9c2472e55b105b765045c63f4ab3073c776922ccf`)
- [x] Strict release signing enforced (release tasks fail without keystore; never falls back to debug key)
- [x] Source ZIP regenerated with forward-slash (`/`) paths (`GeoShred-MIDI-v1.1.0-Source.zip`) and checksums verified (`SHA256SUMS.txt`)
- [x] Private keystores, passwords, and build caches excluded from repository
- [x] Installed signed `GeoShred-MIDI-v1.1.0-Android.apk` on `SM-T835` (`arm64-v8a`, API 29, `60 Hz`), verified `libamidi.so` init, all 3 surfaces, `TUNE EXPR`, touch slide swipes, `ALL OFF` panic, and zero runtime crashes
- [x] Captured genuine screenshots (`fretboard.png`, `piano.png`, `isomorphic-grid.png`, `expression-settings.png`) into `assets/screenshots/` and embedded them in `README.md` and `GITHUB_RELEASE.md`
- [x] Executed standalone `app/src/test/cpp/engine_unit_test.cpp` on `SM-T835` (`arm64-v8a`): `7/8` suites passed (including `100` fuzz sims + `120` adversarial loops); `1/8` (`line 226` One-Euro single-frame teleport assertion `endPb=8272`) documented in `Audit/cpp_device_tests.txt`

## Remaining Manual Hardware, DAW & Repository Checks (Required Before Publishing)
- [ ] Test `GeoShred-MIDI-v1.1.0-Android.apk` on `armeabi-v7a` and `x86_64` devices/emulators
- [ ] Test individual finger tracking, multi-finger MPE channel allocation, `±48` pitch bends, and `CC 74` expression into an external MPE DAW/synth
- [ ] Test slow pitch slides (`Round` and `Slide` modes) on physical 90Hz and 120Hz Android touchscreen hardware
- [ ] Test USB-C MIDI (`AMidi` + Java compatibility mode on API 26–28), Wi-Fi RTP-MIDI, and Android 8–11 BLE MIDI scan/output
- [ ] Confirm `MayankSutradhar0305/GeoShred-MIDI` CI and Release workflows pass on GitHub Actions and publish draft release after owner QA sign-off
- [ ] Confirm offline backup of `geoshred-release.jks` and credentials is stored safely

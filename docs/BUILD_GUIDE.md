# Building GeoShred MIDI from Source

---

## Requirements

- **OS:** Windows, macOS, or Linux
- **JDK:** JDK 17 (`JAVA_HOME`)
- **Android Studio:** Ladybug or newer (optional for CLI builds)
- **Android SDK:** `compileSdk 34`, `build-tools 34.0.0`, `platform-tools`, `minSdk 26`
- **Android NDK & CMake:** NDK `26.1.10909125` + CMake `3.22.1` (for `libgeoshred_engine.so`)
- **Gradle / Kotlin:** Gradle `8.9` wrapper (`./gradlew`), AGP / Kotlin `2.0.21`

---

## Run JVM Unit Tests

```bash
./gradlew testDebugUnitTest
```

> Note: `app/src/test/cpp/engine_unit_test.cpp` contains standalone C++17 engine & fuzz tests that can be compiled with a host C++17 compiler or NDK `clang++` for Android targets.

---

## Build Debug APK

```bash
./gradlew assembleDebug
```
Output: `app/build/outputs/apk/debug/app-debug.apk`

---

## Build Signed Release APK

Release builds fail explicitly if no release keystore is configured, protecting update signing continuity.

Set environment variables or create `keystore/keystore.properties`:
```powershell
$env:KEYSTORE_FILE = "../keystore/geoshred-release.jks"
$env:KEYSTORE_PASSWORD = "<store-password>"
$env:KEY_ALIAS = "geoshred"
$env:KEY_PASSWORD = "<key-password>"

.\gradlew.bat assembleRelease
```
Output: `app/build/outputs/apk/release/app-release.apk`

Verify signature:
```powershell
& "$env:LOCALAPPDATA\Android\Sdk\build-tools\34.0.0\apksigner.bat" verify --print-certs app\build\outputs\apk\release\app-release.apk
```

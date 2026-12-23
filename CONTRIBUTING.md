# Contributing to GeoShred MIDI

Contributions are welcome!

## Development Setup

- JDK 17 (`JAVA_HOME`)
- Android SDK (`compileSdk 34`, `build-tools 34.0.0`, `platform-tools`, `minSdk 26`)
- Android NDK `26.1.10909125` + CMake `3.22.1`

See [docs/BUILD_GUIDE.md](docs/BUILD_GUIDE.md) for exact build steps.

## Workflow

1. Fork the repository and create a branch from `main`.
2. Preserve MPE channel allocation ordering (Pitch Bend, CC74, and Pressure sent before Note On) and all-channel panic resets.
3. Never commit private keystores (`*.jks`), `keystore.properties`, or `local.properties`.

## Testing Before Opening a Pull Request

```bash
./gradlew testDebugUnitTest assembleDebug
```

When reporting issues or submitting PRs, please note your Android device, Android OS version, DAW/synth plugin (plus whether MPE is enabled), and MIDI transport.

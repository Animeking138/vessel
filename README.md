# Vessel

Lightweight Android media player built on libVLC. Plays nearly any container and codec, themed and reconfigured through a single JSON file.

- Android 7.0+ (minSdk 24), arm64 build
- No Compose, no image-loader, no analytics: low RAM, fast cold start
- Debug APKs are built in GitHub Actions

## Install

```bash
gh run download -R Animeking138/vessel -n vessel-debug -D ~/vessel-apk
adb install -r ~/vessel-apk/app-debug.apk
```

## Build

CI only for now. Locally needs JDK 17 + Android SDK 35 + Gradle 8.9:

```bash
gradle assembleDebug
```

## Status

M0-M3: scaffold + libVLC playback, library, player controls, themes, gestures, background audio.

M3 status: foreground playback service + MediaSession notification live on device (audio continued after HOME tap, notification present).

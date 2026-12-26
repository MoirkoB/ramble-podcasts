<img src="docs/ramble.svg" alt="Ramble icon" width="96" height="96">

# Ramble

Ramble is a podcast player for Android, with a focus on simplicity, foldable phones and Android Auto.

## Features

- RSS subscriptions, including private feeds, and OPML import/export.
- Unplayed episodes, oldest first, across all active podcasts or one podcast at a time. Choose which podcasts appear on your phone and in the car.
- Streaming, offline downloads, automatic downloads and per-podcast playback speed.
- Background feed checks and grouped notifications for new episodes.
- Episode chapters, including JSON and YouTube comment imports.
- Compact and dual-pane layouts for foldable screens.
- Android Auto browsing and playback controls.
- Local backups and optional listening-progress sync through Google Drive.

Ramble requires Android 9 or later. No account is required for playback.

## Build

Open the project in Android Studio with JDK 21, Android SDK 36 and Build Tools 35.

```sh
./gradlew :app:assembleDebug
```

On Windows use `gradlew.bat`. The APK is in `app/build/outputs/apk/debug/`.

See [DEVELOPMENT.md](DEVELOPMENT.md) for the code structure, tests and release builds.

## Links

- [Changelog](CHANGELOG.md)
- [Privacy policy](docs/privacy.html)
- [Website source](docs/)

When reporting a bug, include the app version, device and steps to reproduce it. Don't include private RSS URLs or account details.

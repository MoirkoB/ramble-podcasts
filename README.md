<img src="docs/ramble.svg" alt="Ramble icon" width="96" height="96">

# Ramble

Ramble is a podcast and audiobook player for Android, with a focus on simplicity, foldable phones and Android Auto. On supported foldables, the player adapts to horizontal half-open Flex posture and to near-square cover displays.

## Features

- RSS subscriptions, including private feeds, and OPML import/export.
- Audiobookshelf subscriptions: unfinished audiobooks, alphabetical by series (or standalone title), then numeric volume order, with account progress sync, streaming, and offline audiobook downloads.
- Unplayed episodes, oldest first, across all active podcasts or one podcast at a time. Choose which podcasts appear on your phone and in the car.
- Streaming, offline downloads, automatic downloads and per-podcast playback speed.
- Background feed checks and grouped notifications for new episodes.
- Episode chapters, including JSON and YouTube comment imports, and chapter-relative audiobook progress. Audiobook library rows show whole-book percentages.
- Compact and dual-pane layouts for foldable screens, swipe between subscriptions in portrait, and a full-width artwork-tinted mini-player.
- Automatic system light/dark appearance; grouped settings with adaptive navigation.
- Android Auto browsing and playback controls.
- Local backups and optional listening-progress sync through Google Drive.

Ramble requires Android 9 or later. No account is required for RSS playback. Audiobookshelf requires your own ABS account and server (HTTPS or private LAN/Tailscale HTTP). Audiobookshelf streaming and offline audiobook downloads are supported. Books are kept together in managed app storage; listening-session statistics are not included yet.

## Connect your Audiobookshelf library

1. Open Settings → Manage Subscriptions → Add ABS.
2. Enter your Audiobookshelf server address and sign in with your account or API key. Choose HTTPS or HTTP for a private LAN/Tailscale server.
3. Select the Audiobookshelf subscription to browse unfinished books, sorted by total book length on your phone.

Listening progress syncs with your Audiobookshelf account across clients. You can stream or download books (including multi-file audiobooks and their chapters) for offline playback. Downloads respect the Wi-Fi-only setting. With Remove finished episodes enabled, Ramble also periodically cleans up finished local downloads, including progress synced from another device. The audiobook player shows progress for the current chapter, while podcast progress remains episode-wide.

## Build

Open the project in Android Studio with JDK 21, Android SDK 36 and Build Tools 36.1.0.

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


### Updating a sideloaded Ramble installation
Settings → Updates checks the public [GitHub Releases](https://github.com/MoirkoB/ramble-podcasts-abs/releases) repository, no GitHub credentials needed. Automatic checks run at most once per 24 hours on foreground entry. The app only offers stable tags newer than its own numeric version. Publish a stable tag matching the version name (e.g. `2.0.10` or `v2.0.10`) with exactly one asset named `Ramble-2.0.10.apk`. Version code must be strictly higher than the installed app and the package and signing certificate must match. The user confirms download and installation; no silent updates. For Play-distributed builds, use Play's update mechanism instead.

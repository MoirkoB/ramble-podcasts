# Ramble

Ramble is an Android podcast player with a simple library and playback controls you can reach quickly. Follow several shows, browse one at a time or all at once, and pick up where you left off.

- **Library:** Add RSS feeds, including private feeds, or bring subscriptions over with OPML. Browse unplayed episodes oldest first.
- **Listening:** Stream or download episodes, jump to chapters, and set playback speed per show. Choose where downloads go and whether to use Wi-Fi only.
- **Foldables:** The player can put episode details beside playback on a large inner display. On short cover screens, playback takes priority and details open separately.
- **Android Auto:** Choose a podcast or browse all unplayed episodes, oldest first, and play through the car’s media interface. The car decides which extra controls to show.
- **Backups and sync:** Export subscriptions and settings. Optional Google Drive sync shares listening progress and played status between phones, not feeds or audio.

## Build from source

Use JDK 21, Android SDK Platform 36 and Build Tools 35. Open the repo in Android Studio, or run the included Gradle wrapper:

```sh
./gradlew :app:assembleDebug :app:testReleaseUnitTest :app:lintRelease
```

On Windows use `gradlew.bat`. The debug APK is written to `app/build/outputs/apk/debug/`. The project has no default subscriptions and does not require Google credentials for ordinary playback. See [DEVELOPMENT.md](DEVELOPMENT.md) for testing, release signing and Drive setup.

## Website

The static site and privacy policy are in [docs](docs/). View them locally with `python3 -m http.server 8000 --directory docs`. If this repo hosts the site, set GitHub Pages to `main` and `/docs`. If the site lives in a separate Pages repo, keep its existing URLs, including `privacy.html`, when updating it.

## Reporting an issue

Include the app version, device and steps to reproduce it. For Android Auto, say whether you were on a car display or the Desktop Head Unit. Leave out private feed URLs, Google account details, backups and any personal information in a log.

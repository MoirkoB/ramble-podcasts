# Development

## Requirements

- JDK 21
- Android SDK 36
- Android Build Tools 36.1.0

If using Android Studio, set the Gradle JDK to 21.

## Building

Debug APK

```sh
./gradlew :app:assembleDebug
```

Release APK

```sh
./gradlew :app:assembleRelease
```

See [RELEASING.md](RELEASING.md) for signing and publishing instructions.

## Project structure

The source is under [app/src/main/java/app/ramblepodcast](app/src/main/java/app/ramblepodcast/).

| Package | Contents |
|---|---|
| `artwork` | Cover art and caching |
| `data` | Feeds, subscriptions, chapters and downloads |
| `data.backup` | Backups and OPML |
| `data.sync` | Google Drive sync |
| `playback` | Playback service and Android Auto |
| `ui` | Compose screens and components |

## Testing

### Unit tests and lint

```sh
./gradlew :app:testDebugUnitTest :app:testReleaseUnitTest :app:lintRelease
node tests/comment_link_fixture.cjs
```

### Playback tests

Start the local test server.

```sh
python3 tests/fixture_server.py
```

In a separate terminal, install and run the tests on a fresh emulator.

```sh
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest

adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk

adb shell am instrument -w \
  -e feed http://10.0.2.2:19879/feed.xml \
  app.ramblepodcast.test/app.ramblepodcast.playback.PlaybackSmoke
```

Debug builds allow HTTP for the local test feed. Release builds require HTTPS for RSS feeds.

### Manual testing

| Area | Checks |
|---|---|
| Playback | Seeking, chapters, speed and downloads |
| Interface | Scrolling and artwork zoom |
| Foldables | Folded, unfolded and cover screen layouts |
| Flex mode | Layout transitions, hinge clearance and uninterrupted playback |
| Android Auto | Browsing, seeking, speed and autoplay stopping at a different podcast |
| Audiobookshelf | Sign-in, streaming, downloads and progress sync |

Test Flex mode on both Flip and Fold devices. Folding the device vertically like a book should retain the standard layout.

## Audiobookshelf

Ramble connects directly to Audiobookshelf using a username and password or an API key. HTTP is available for private networks and Tailscale.

Audiobookshelf is the source of truth for book progress. Playback positions are measured across the entire book, including books split into multiple audio files.

Credentials are encrypted using Android Keystore and excluded from backups, OPML exports and Google Drive sync.

### Tests

| Test | Coverage |
|---|---|
| `AbsClientTest` | Authentication, pagination, track ordering and progress sync |
| `PlaybackOrderTest` | Book ordering and completion filtering |
| `OfflineBookTest` | Download integrity, seeking and revision changes |

Additional HTTP integration tests are available in [tests/run_abs_http_fixture.sh](tests/run_abs_http_fixture.sh).

Use a real Audiobookshelf server to verify playback and progress sync against another client.

## Google Drive

Google Drive is optional. Playback works without a Google account.

To configure sync for a development build, follow these steps.

1. Register an Android OAuth client for `app.ramblepodcast` using the signing certificate's SHA-1 fingerprint.
2. Enable the Google Drive API.
3. Configure the `drive.appdata` scope.

[Google Drive app data documentation](https://developers.google.com/workspace/drive/api/guides/appdata)

## Compatibility

Keep the following stable across releases.

- Application ID and signing certificate
- Episode IDs
- Saved preference keys
- Existing media action IDs

Download and catalogue updates go through `Store`. Run network requests and file operations outside its lock. Keep the staging file until the destination has been verified.

## Website

GitHub Pages publishes the root of `main`. The homepage and privacy policy redirect to the files in `docs/`.

Preview it locally with this command.

```sh
python3 -m http.server 8000 --directory docs
```

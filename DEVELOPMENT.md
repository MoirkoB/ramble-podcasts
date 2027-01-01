# Development

Use JDK 21, Android SDK 36 and Build Tools 36.1.0. In Android Studio, set the Gradle JDK to 21.

## Structure

The namespace and application ID are both `app.ramblepodcast`. Source files are under [app/src/main/java/app/ramblepodcast](app/src/main/java/app/ramblepodcast/).

| Package | Contents |
| --- | --- |
| `data` | RSS, subscriptions, catalog, chapters and downloads |
| `data.backup` | Backup and OPML files |
| `data.sync` | Google Drive listening-progress sync |
| `artwork` | Cover loading, cache and media artwork |
| `playback` | Media service, playback order and Android Auto |
| `ui` | Compose library, player, settings and shared components |

Keep the application ID, signing certificate, episode IDs and persisted preference keys stable across updates. Older media action IDs are preserved for compatibility with existing clients.

When changing downloads, coordinate catalog and download-row updates through `Store`. Run network and file-copy work outside its lock. Keep the staging file until the destination has been verified.

## Tests

`app/src/test` contains JVM unit tests. Run them with:

```sh
./gradlew :app:testDebugUnitTest :app:testReleaseUnitTest :app:lintRelease
node tests/comment_link_fixture.cjs
```

`app/src/androidTest` contains an on-device playback smoke test. Run it on a fresh emulator with the synthetic feed, not your personal library.

```sh
python3 tests/fixture_server.py
# In another terminal:
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w -e feed http://10.0.2.2:19879/feed.xml app.ramblepodcast.test/app.ramblepodcast.playback.PlaybackSmoke
```

Debug builds allow the local RSS HTTP fixture. RSS addresses require HTTPS in release; ABS HTTP is separately validated for private LAN/Tailscale connections.

Manually check playback, downloads, chapters, scrolling and artwork zoom on the phone. Check folded, unfolded and cover-screen layouts, enter and exit horizontal Flex on a Z Flip and Fold without stopping playback, open/close the handle-only details sheet and check that the physical hinge does not cut through the artwork or controls. Vertical half-open book posture must retain the ordinary layout. In Android Auto, verify podcast browsing, seek controls, speed changes and that autoplay stops at a different podcast.

To regenerate the car speed icons, run `python3 tests/generate_car_speed_icons.py`.

## Drive sync

Playback doesn't require a Google account. To test sync, register an Android OAuth client for `app.ramblepodcast` and the SHA-1 of the APK's signing certificate. Enable the Drive API and use the `drive.appdata` scope. See [Drive app data](https://developers.google.com/workspace/drive/api/guides/appdata).

## Release

```sh
./gradlew :app:assembleRelease
```

Sign the APK with the established release key. For Google Play, build a signed Android App Bundle with the upload key. Keep keys, passwords, APKs, local SDK paths, private feeds and backups out of Git.

### GitHub Releases

The [release workflow](.github/workflows/release.yml) builds and tests the source, then signs and publishes only when explicitly requested. It uses GitHub's repository-scoped `GITHUB_TOKEN`, not a personal access token.

One-time setup: under repository Settings → Secrets and variables → Actions, create these repository secrets:

- `RAMBLE_KEYSTORE_B64`: Base64-encoded contents of the existing PKCS#12 release keystore.
- `RAMBLE_SIGNING_PASSWORD`: the existing release keystore password.

The workflow uses the established `singleshow` key alias and verifies the APK's certificate against the original release certificate. Never commit the keystore or password, including Base64-encoded copies.

To release, update the version name and version code in `app/build.gradle.kts`, add the corresponding entry to CHANGELOG.md, and merge the source to main. In Actions → Ramble release → Run workflow, enter the version and tick Publish. Leave Publish unchecked for a build-only run. Alternatively, creating a branch named `release/<version>` directly at the current main commit requests a release. The workflow rejects version mismatches, older releases, duplicate releases and mismatched signing certificates. Test failures block publication.

The GitHub release tag must equal the three-component version name, and the APK must be named `Ramble-<version>.apk`. The built-in updater checks releases at most once per 24 hours when foregrounded, or on demand. It checks version code, package, signing certificate and available SHA-256 before making the APK available for user-confirmed installation. It never silently installs updates. Play-distributed installations should use Play's update mechanism instead.

The static website is in `docs/`. To preview it, run `python3 -m http.server 8000 --directory docs`. GitHub Pages serves the `main` branch from `/docs`; keep the existing privacy policy URL.

## Audiobookshelf

The Add ABS dialog connects directly to an Audiobookshelf server via HTTPS or explicitly selected private LAN/Tailscale HTTP with either a user login or API key. It uses the official library, item, cover and media-progress API; access/refresh tokens are encrypted with an Android Keystore key and never enter RSS, OPML, Drive progress synchronization or portable backup exports. ABS is the authoritative account for book progress. Playback streams the item's individual audio tracks and uses absolute book time, including chapters and cross-file seeks. Offline audiobook bundles use app-managed storage and atomically commit the track manifest only when all file lengths are verified. The durable download job honors the Wi-Fi-only preference. A separate network job retries queued playback positions. Server listening-session statistics are not included.

Tests: `AbsClientTest` verifies library pagination, ebook exclusion, auth rotation, progress payloads, track ordering, absolute seeking and conflict policy. `PlaybackOrderTest` covers the book ordering and completion filtering on both phone and car. OfflineBookTest checks complete and corrupt manifests, multi-file seeking and revision invalidation. The standalone host fixture (`tests/run_abs_http_fixture.sh`, with JAR paths from the Gradle cache) makes real local HTTP calls and checks auth, browse, chapters/tracks, cover no credentialed redirects, verified audio lengths and interrupted HTTP range resume. An actual ABS server/device is required to verify sign-in, streaming, chapter seeking, and progress changes in the official client or Absorb.

# Developing Ramble

## Project layout

- `MainActivity.kt` and the Compose screens render the library, settings and player.
- `Playback.java` owns the Android media session, player and Android Auto library.
- `Store.java` coordinates subscriptions, downloads and listening state. `Feed.java` parses RSS, Atom and chapters. The download archive has a separate codec.
- `tests/` has a local HTTP playback fixture and a Node fixture for the comment reader. They use synthetic data.
- `docs/` contains the GitHub Pages site.

The Android application ID is `app.ramblepodcast`; the internal source namespace is `app.singleshow.podcast`. Keep the app ID, signing certificate and persisted data keys stable when shipping an in-place update.

## Checks

```sh
./gradlew :app:testReleaseUnitTest :app:lintRelease
node tests/comment_link_fixture.cjs
```

Use a test feed to check stream, pause, skip, resume, download, offline playback and chapters. Check both large and compact foldable layouts. Use the Android Auto Desktop Head Unit and a parked car for browsing and playback. Compare the behavior with a previous build before changing layouts or navigation.

To run the Android playback fixture with a configured emulator, start `python3 tests/fixture_server.py`. Build and install the debug app plus its instrumentation APK:

```sh
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w -e feed http://10.0.2.2:19879/feed.xml app.ramblepodcast.test/app.singleshow.podcast.PlaybackSmoke
```

The loopback fixture is debug-only. Don’t use an actual private RSS URL in tests or logs.

For Android Auto, check Unplayed in both directions. With autoplay enabled, finish two adjacent episodes of the same show, then check that it stops at a different show. In Now Playing, test both seek buttons and change speed while playing and paused. The host can put the speed button in the extra controls.

The car speed drawables are checked in. To regenerate them, run `python3 tests/generate_car_speed_icons.py`.

## Chapter imports

In an episode, open **Chapters** to import Podcast Namespace JSON or timestamps from a YouTube comment. Preview the result before saving it. To reuse a public commenter’s timestamp lists, enter their handle in **Preferred YouTube author**. The app remembers that choice for the podcast on the current device. Leave it blank for the normal comment picker. No show or author is built in.

## Drive sync

Normal playback does not need Google sign-in. For optional device-to-device sync, create an Android OAuth client for the application ID and the certificate SHA-1 of the APK you are testing, enable the Drive API, and allow only `drive.appdata`. Play installations use the app signing certificate shown in Play Console, not necessarily your upload certificate. Set up the same feed on both devices, connect the same Google account, and test pause, resume, played state and disconnect. See [Google’s app data guide](https://developers.google.com/workspace/drive/api/guides/appdata).

## Release builds

```sh
./gradlew :app:assembleRelease
```

Sign the release APK with the established release key to allow upgrades. For Play use a signed Android App Bundle and the Play upload key. Keep keys, passphrases, output APKs, local SDK paths and private user data out of Git. The source export does not contain signing material.

Ramble does not include Google account IDs, OAuth project credentials, or example subscriptions from anyone’s real library.

## Upload to GitHub

For an existing repository, copy the contents of this source ZIP into a local clone, keeping the clone’s `.git/` directory intact. Review `git status --short`, then stage the source, docs and tests. Put APKs in GitHub Releases instead of committing them to the repo.

GitHub shows the repository owner and commit attribution separately from the source. If you do not want your personal email on commits, enable email privacy in GitHub settings and configure your local Git checkout with the noreply address GitHub provides. Replacing files does not remove older versions from Git history.

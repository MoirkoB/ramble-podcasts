# Developing Ramble

## Finding the code

The Android sources are in [app/src/main/java/app/singleshow/podcast](app/src/main/java/app/singleshow/podcast/). The application ID is `app.ramblepodcast`. Keep that ID, the signing certificate and the persisted keys stable across updates.

| Area | Start here | Responsibility |
| --- | --- | --- |
| Activity | `MainActivity.kt`, `PhonePlayback.kt`, `ChapterPicker.kt` | Activity lifecycle, media connection and document results |
| Library | `LibraryScreen.kt`, `EpisodeList.kt`, `EpisodeSelection.kt` | Navigation, visible episodes and batch actions |
| Player | `PlayerOverlay.kt`, `EpisodeScreen.kt`, `PlayerLayout.kt`, `CompactPlayer.kt` | Expansion gestures and compact, stacked and dual-pane layouts |
| Chapters and notes | `ChapterState.kt`, `EpisodeDetails.kt`, `ChapterList.kt`, `EpisodeChapters.java` | Chapter sources, saved imports, linked notes and navigation |
| Playback | `Playback.java`, `PlaybackOrder.java` | Media session, audio focus, progress, notification and autoplay |
| Android Auto | `CarLibrary.java`, `CarEpisodeRoute.java`, `CarPodcastRoute.java` | Podcast folders, unplayed episode pages and playback order |
| Library data | `Store.java`, `Feed.java`, `StableIds.java` | Catalog snapshots, subscriptions, preferences, feed parsing and identity |
| Downloads | `EpisodeDownloads.java`, `EpisodeArchive.java` | DownloadManager rows, retries, folder placement and archived episodes |
| Requests and artwork | `PodcastHttp.java`, `ArtworkCache.java`, `Artwork.kt` | Allowed URLs, response limits, cached thumbnails and large previews |
| Backup and sync | `BackupCodec.java`, `AutomaticBackup.java`, `ListeningSync.java`, `DriveProgressTransport.java` | Portable backups, recovery copies and optional progress sync |

The static site and privacy policy live in [docs](docs/). The local playback server, comment-reader fixture and icon generator live in [tests](tests/).

## Behavior to preserve

- The phone publishes its visible oldest-first episode IDs. Played episodes are excluded. Manual skips follow the visible order. Android Auto keeps the order of the entire selected list, including rows on other pages. Choose the next episode before marking the current one played. A different podcast ends autoplay.
- Treat feed URLs and episode IDs as persistent identity. The original single-feed format and newer namespaced episodes both have existing data on disk. Keep the ID prefixes, hash input, cache names and backup keys compatible.
- Use the `Store` monitor when changing download rows and the catalog together. Network probes and document copies run outside the monitor. Recheck the row and destination before committing a copy. Delete the staging file only after verification and a successful commit.
- Register the folder picker before the chapter picker. Save the pending chapter episode ID across activity recreation so the result returns to the correct episode.

## Checks

```sh
./gradlew :app:testDebugUnitTest :app:testReleaseUnitTest :app:lintRelease
node tests/comment_link_fixture.cjs
```

The [unit tests](app/src/test/java/app/singleshow/podcast/) include the feed, artwork and ID3 fixtures. Both variants exercise URL handling because only debug builds allow the local test server.

Use a test feed to check stream, pause, skip, resume, download, offline playback and chapters. Check both large and compact foldable layouts. Check car browsing and playback on the Android Auto Desktop Head Unit and in a parked car. Compare the behavior with a previous build before changing layouts or navigation.

To run the Android playback fixture with a configured emulator, start `python3 tests/fixture_server.py`. Build and install the debug app plus its instrumentation APK:

```sh
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w -e feed http://10.0.2.2:19879/feed.xml app.ramblepodcast.test/app.singleshow.podcast.PlaybackSmoke
```

The loopback fixture is debug-only. Don’t use an actual private RSS URL in tests or logs.

For Android Auto, check that Podcasts is the only tab and both individual podcasts and All episodes show unplayed episodes oldest first. With autoplay enabled, finish two adjacent episodes of the same show, then check that it stops at a different show. In Now Playing, test both seek buttons and change speed while playing and paused. The host can put the speed button in the extra controls.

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

Review `git status --short` and `git diff --cached` before pushing. Keep private feed URLs, OPML exports, backups, signing archives, credentials and local SDK paths out of the repository. Ignore rules only apply to untracked files. Put APKs in GitHub Releases instead of committing them to the repo.

GitHub shows the repository owner and commit attribution separately from the source. If you do not want your personal email on commits, enable email privacy in GitHub settings and configure your local Git checkout with the noreply address GitHub provides. Replacing files does not remove older versions from Git history.

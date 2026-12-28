# Changes

## 1.6.0

- Keep a prepared, paused player ready for quick resume, including Android Auto, without repeating foreground promotion, audio focus acquisition or unchanged speed settings. Release focus when another app takes it or the audio route disconnects, and release idle resources after three minutes.
- Search YouTube using the current episode title in the chapter importer, choose a video and preview timestamp comments without leaving Ramble. Keep manual comment-link and text import.

## 1.5.16

- Start and resume playback without waiting for Drive progress sync, including Android Auto. Keep progress sync in the background.
- Publish the paused state before saving and syncing progress. Reuse chronological episode order when publishing media session controls.

## 1.5.15

- Notify when feed scans discover new episodes, combining unread alerts across podcasts.
- Add a global notification switch in Settings.

## 1.5.14

- Preserve the original identity of removed migrated podcasts in portable backups so re-adding the same feed retains listening history.
- Shorten the podcast manager action to Remove.

## 1.5.13

- Move download location into Download manager.
- Download episodes automatically when playback begins, subject to the Wi-Fi setting.
- Simplify and reorder download settings.
- Add confirmed podcast removal, preserving downloads and history.
- Centre the caught-up message.
- Rename the remaining launcher resources to Ramble.

## 1.5.12

- Add a podcast manager with separate phone and car visibility.
- Always check for episodes, continue playback within the same podcast and use episode artwork colours.
- Move the unfolded player side-swap control into the player.

## 1.5.11

- Rename the code namespace to `app.ramblepodcast` and organise packages by responsibility.
- Share artwork decoding, episode-date ordering and Android Auto browse routes.
- Remove redundant tests and update developer documentation.
- Restore existing background jobs after an app update.

## 1.5.10

- Show only unplayed episodes in the phone library, oldest first; remove the remaining list toggle.
- Manual episode skips follow the unplayed list instead of the full feed.
- Keep older backups compatible without restoring obsolete filter preferences.

## 1.5.9

- Show unplayed episodes oldest first on the phone. Use the toolbar icon to include played episodes.
- Replace the downloaded label with an icon; remove the filter sheet and downloaded-only option.
- Use the displayed chronological order for autoplay.

## 1.5.8

- Simplify Android Auto to Podcasts. Each podcast and All episodes show only unplayed episodes, oldest first.
- Keep download actions and same-podcast autoplay, including across pages.
- Redraw Android Auto’s 15-second back and 30-second forward icons.

## 1.5.7

- Share the podcast title lookup between playback and Android Auto.
- Remove an unused download size helper and icon and simplify launcher icon resources.
- Use the regular subscription methods in the playback test and remove the test-only shortcuts from the app.
- Simplify preference updates, link handling and text escaping with AndroidX Core extensions.

## 1.5.6

- Release the memory used by a decoded thumbnail if Ramble cannot create its cache file.
- Separate the phone screens, Android Auto browsing, downloads, chapters and artwork caching into smaller components.
- Add regression tests for Android Auto page order, episode IDs and URL handling. Run the feed, artwork and ID3 fixtures with the standard unit tests.

## 1.5.5

- Show the oldest unplayed episodes first in Android Auto, with an option to reverse the order.
- When autoplay is on, continue only if the next episode in the selected list is from the same podcast.
- Show the current speed on the car player and tap it to cycle presets. Replace the seek icons with sharper 15- and 30-second icons.

## 1.5.4

- Retain the original episode identity, artwork variants and chapter details for newly archived downloads. Old downloads still open without a migration.
- Keep rejected download-folder selections from leaving new folder grants behind.
- Prevent a late Drive authorization result from undoing a disconnect.
- Read archived episodes from one preference snapshot, parse dates once per sort, and decode less artwork for small list rows.
- Make the preferred YouTube timestamp author a local per-podcast setting instead of building in a show and handle.

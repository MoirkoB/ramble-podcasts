# Changes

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

# Changes

## 2.1.3

- License Ramble under GPLv3 and add an About entry with the project license and third-party notices.

## 2.1.2

- Choose how often Ramble automatically checks for updates when opened: hourly, daily, weekly or monthly. Automatic checks can be disabled; manual checks are always available.

## 2.1.1

- Protect Audiobookshelf listening history when the server returns incomplete, ambiguous or mismatched progress. Keep valid updates for other books.
- Recheck Hardcover progress before the first automatic update. Preserve intentional seeks on established matches and refresh the settings screen when local data changes.
- Keep audiobook chapter selection consistent across the mini-player and full player. Refresh embedded chapters and download warnings when the episode changes.
- Allow a fresh download if Android removes a cached update before installation.
- Clean up unused code and resources, consolidate refresh logic and update the release shrinker for Kotlin 2.4.

## 2.1.0

- Optional Hardcover sync for audiobooks. Sends whole-book progress as whole percentages, automatically matches unambiguous currently-reading books, and lets you choose or change matches manually. Uses Hardcover OAuth and retries offline updates.
- Add the Ramble website link alongside GitHub in About.

## 2.0.10

- Replace the App settings category with About, add a GitHub link and remove redundant text from Updates. Keep the existing update checks and installation flow.

## 2.0.9

- GitHub Releases update checker with daily foreground checks and manual Settings entry; verifies numeric tag, APK version code, package, certificate, file size and available SHA-256. User-confirmed Android installation only.

- Show a live whole-book percentage to one decimal place in the player’s existing upper bar for Audiobookshelf titles. Chapter-relative seeking and cover dimensions are unchanged.
- On opening Chapters for podcasts or books, position the current chapter at the top once, including delayed chapter loads and the end of the list. Manual scrolling stays independent.

- Correct Audiobookshelf progress payloads: ordinary listening and seeks omit the explicit completion flag; real completion and reset are distinct. Verify the server’s absolute position and percentage before acknowledging a pending update.
- Persist and reconcile interrupted writes, serialize server snapshots with writes, isolate outgoing progress from RSS scans, and do not let one failed update prevent other books from refreshing. Protect against stale account credentials and malformed progress.
- Replaying a finished audiobook reopens it only on a successful playback start. Use measured whole-book duration for outgoing progress. Podcast and Android Auto behavior preserved.
- Remove the redundant Audiobookshelf subtitle so renamed and default subscriptions use the same presentation.

## 2.0.8

- Redesign the small near-square cover player using approved mock F: one complete, fitted square cover with a color-only glow, title and chapter above a fixed full-width thumb-friendly playback panel, larger play/pause and skip buttons, and description/chapter access below. Keep all playback actions, chapter seeking, and download progress; show detailed duration/storage information in the details view. Full-size, Fold, tabletop and other compact layouts retain their previous layout.
- Playback speed dialog has exactly five presets in a single row (1×, 1.25×, 1.5×, 1.75×, 2×); retain the 0.75–2.50× slider and Apply/Cancel. Very narrow windows/large text scroll the single row. Android Auto cycles the same five presets.

## 2.0.7

- In unfolded portrait and near-square library views, the mini-player lives in a square artwork-led card at the bottom of the subscription pane while the episode list uses the full height. Compact and short-landscape windows retain the horizontal dock.
- On a vertically half-open Fold, animate the library divider and sidebar card together to the actual hinge, and back to the original sidebar width on flattening. Horizontal tabletop and the full player remain unchanged.
- Fix the split Settings sidebar by using explicit themed surfaces and foreground color roles, rather than inheriting the unthemed window background and black text.

## 2.0.6

- Sort unfinished Audiobookshelf titles alphabetically by series or standalone book title, then ascending by the actual numeric series sequence (including fractional volumes). Books without a numeric position follow numbered books within that series. Phone and Android Auto use the same order. No UI or settings changes.
- Cache series information on library refresh and for new downloads. Resolve ambiguous minified series labels using structured ABS metadata, and list multi-series books once under their first listed membership.

## 2.0.5

- Sort unfinished Audiobookshelf books by oldest release date on phone and Android Auto, using publication year when only the year is available and placing undated books last. Existing podcast order, controls and screen designs remain unchanged.
- Cache the release date when refreshing the ABS library and when downloading a book; pre-upgrade caches receive dates on their next successful refresh.

## 2.0.4

- Restore the original phone and car subscription-column icons from 1.9.0, including accessible descriptions.
- Give the anchored Rename/Remove menu an opaque contrasting themed surface, border and shadow, distinct from the subscriptions card.
- Blend subscription palettes directly from the horizontal pager position, with adjacent artwork hues prefetched; the committed playback queue remains independent of swipe previews.
- Restore 1.9.0 total-book-length sorting in the phone library while continuing to display remaining time and completion percentages.
- Show a small original downloaded checkmark just after the listening-time metadata; an animated filling ring in the same position while downloading, otherwise no icon. Download actions stay in the player and bulk selection.

## 2.0.3

- Restore Ramble's original purple/peach palette and selected-feed theme source, combined-feed name and waveform, the selected subscription artwork and the original empty-list wording.
- Retain artwork-derived theming; use a second muted-colour pass for dark covers with no qualifying vivid pixels.
- Distinguish downloaded and not-downloaded rows with filled checkmark vs unfilled arrow; show measured or indeterminate progress for pending downloads.

## 2.0.2

- Drive the compact library heading from the visible pager page. Commit the queue on settlement, keep each feed's list position and ignore row actions during drags. Added viewport regression tests.
- Restore the original app mark, separate the short landscape and unfolded headers, and pin All episodes in the sidebar. Use compact round download controls, clear progress tracks, labelled bulk actions and the illustrated empty state.
- Apply artwork colours to light and dark surfaces. Refine the dock handle, playback ring and text hierarchy. Keep the existing close control.
- Group setup into subscription and import choices. Give subscriptions, downloads, backup and sync direct destinations on wide screens. Group the phone/car controls, download preferences, backup actions and sync status. Retain the single-column phone settings and original data paths.

## 2.0.1

- Replace instant subscription changes after a swipe with a finger-tracking horizontal pager that settles one feed at a time. Keep the header and mini-player fixed, restore each feed’s scroll, and only publish the settled feed’s playback order.

## 2.0.0

- Complete the approved Ramble library and management UI redesign while retaining the 1.9.0 player, controls, Flex layout and artwork.
- Swipe horizontally to adjacent phone subscriptions in chooser order; no gesture hint. Restore list position per subscription. Keep the dock fixed and disable paging while multi-selecting. All episodes remains selectable.
- Compact episode rows show up to three lines, one podcast metadata line, square artwork with progress beneath, highlighted current title, and individual download, cancel, retry and remove controls. Audiobook rows show author and whole-book progress and remaining time; phone books are ordered by time remaining, unknown duration last.
- The full-width mini-player keeps its pull handle and play/pause progress ring, with artwork-derived colour, episode title, and a concise show/chapter and remaining-time subtitle. The title fragment truncates before the time.
- Adaptive subscription and settings sidebars on roomy windows, with compact fallback for narrow or large-font windows. Keep the existing cover and physical Flex player arrangements.
- Refresh failures retain cached items with inline Retry; simplified empty states and grouped initial setup. Selection actions have icons and visible labels.
- Group settings, preserve separate phone/car subscription switches, and preview original subscription labels before saving. Cancellation leaves names unchanged. Clear the override only on Save.
- Downloads display artwork, count, size, location and trash actions with distinct offline-loss confirmations. Download preferences collapse in the split pane; compact settings switches remain. Storage choices show the active destination, and existing downloads are not moved.
- Separate Backup and import from Sync across phones. Collapsible backup groups preserve recovery and automatic backup controls. Sync errors remain visible; connection explanation and Disconnect are in Sync details.
- Respect system light/dark mode and playing artwork, with the original Ramble waveform and launcher icons preserved. No new runtime dependencies, preference keys, storage schema, or playback/service changes.
- Add unit coverage for adaptive breakpoints, swipe intent and chooser ordering, unknown/short/long durations, and book-wide remaining labels.

## 1.9.0

- Add a soft artwork glow to the full player using the existing dynamic theme. Show the podcast name and publication date, or the audiobook author when available.
- Allow three lines for long titles. Tap the two-line chapter pill to open Chapters. Keep the collapsed details handle and the Flex and dual-pane layouts.
- Use a rounded-square play button, standalone timed skip controls and a lower timeline. Chapter separators narrow on dense timelines. Drag to preview the target timestamp and chapter.
- Preserve chapter-relative audiobook seeking and speed-adjusted remaining time.

## 1.8.0

- Add automatic horizontal half-open Flex mode. The player artwork moves above the measured crease and playback controls below, using a continuous reversible layout animation; wide Fold tabletop places episode details beside the artwork. Fully unfolded portrait and landscape retain their existing two-pane layout.
- Compact near-square cover displays use larger artwork beside the original seek and playback controls, with separate Description and Chapters buttons.
- The collapsed sliding details sheet shows only its grab handle. The tabs appear when opened; the selected tab and scroll state are retained. In Flex, open notes stay below the crease and a compact play/pause button remains accessible.

## 1.7.4

- Audiobooks always display current-chapter progress when chapter information is available. Remove the Appearance switch; podcasts keep full-episode progress, and book-wide listening progress still syncs.
- Fresh launches open the library, with playback and manual player expansion unchanged. Remove the automatic player launch setting and the now-empty Appearance section.
- When Remove finished episodes is enabled, periodically remove completed local downloads, including completion synchronized from another device. Protect currently opened audio and preserve listening history.
- Display whole-book listening percentages on audiobook library rows.

## 1.7.3

- An invalid Audiobookshelf resume range now clears the validator so the next attempt can download from the start. Mixed-case text, JSON and ZIP responses are rejected.
- Offline downloads validate track timing, file sizes and manifest limits before replacing a saved book manifest.
- Ignore late progress acknowledgements for a disconnected or replaced subscription. Save the sync timestamp and pending status together.
- Reuse parsed download records and compiled patterns during RSS and audiobook processing. Avoid an unused seek range when displaying chapter progress.
- Remove the obsolete cancel icon. The player still uses the stop icon inside the download progress ring.

## 1.7.2

- Rename Download manager to Manage Downloads.
- Show real byte-based progress around the player’s cancel-download icon for podcasts and audiobooks; unknown totals remain indeterminate.
- Reduce expensive repeated network and cancellation-record queries during audiobook transfer; Android’s job cancellation remains immediate.

- Optional chapter-relative audiobook seek bar in Settings → Appearance. Elapsed and remaining labels follow the current chapter; book-wide playback, sync and podcast controls are unchanged.

## 1.7.1

- Offline Audiobookshelf downloads for single-file and multi-file audiobooks, with persistent transfer queue and resumed partial files when the server supports validators/ranges.
- Book-wide offline seeking, chapters, cover and queued progress reconciliation after connectivity returns.
- Download on play, Wi-Fi-only setting, deletion of completed downloads and manual download/cancel controls on phone and Android Auto.
- Original Ramble-style audiobook tile, not third-party branding. Audiobook bundles are managed in app storage.

## 1.7.0

- Audiobookshelf account subscriptions beside RSS in Manage Subscriptions.
- Audio books only, shortest unfinished books first on phone and Android Auto.
- Authenticated streaming and book-wide seeking across multiple files, with server chapters and artwork.
- Playback progress and completion synchronized with the ABS account; pending progress is retried and newer changes are respected.
- ABS credentials are kept in the Android Keystore-protected local store, not OPML or portable backups. HTTPS is the default; private LAN/Tailscale HTTP is an explicit option. Audiobook downloads and listening-session statistics are not included in this initial integration.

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

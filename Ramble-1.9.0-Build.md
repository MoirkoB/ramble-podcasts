# Ramble 1.9.0 player handoff

Build from Ramble-1.9.0-Source.zip directly. The patch is an alternative for an unchanged checkout of Ramble 1.8.0. Apply it once with `git apply Ramble-1.8.0-to-1.9.0.patch` at the project root. The full ZIP already includes it.

Keep application ID `app.ramblepodcast`, version code 56 and the established release certificate. Use JDK 21, SDK 36, Build Tools 36.1.0 and the included Gradle wrapper. Resolve AndroidX Window 1.5.1 normally.

```sh
./gradlew :app:testDebugUnitTest :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease
node tests/comment_link_fixture.cjs
```

Sign the release APK with the existing Ramble key. Verify the signing certificate against the previous release before testing an in-place upgrade. Keep the key outside the source archive. See DEVELOPMENT.md for the playback smoke test.

## Player acceptance checks

- Check a short title, a three-line title and an episode without chapters. Confirm the show and date remain readable with light, dark and monochrome artwork. For audiobooks check the author when supplied.
- Tap the chapter pill, switch tabs, collapse the sheet and reopen from its handle. Check a transition from a single-line chapter to two lines without the timeline moving.
- Scrub across short and dense chapters, to both endpoints and backwards. The popup follows the seek target and vanishes on release. Check timestamp-only seeking without chapters and chapter-relative audiobook seeking. Test 1.5× remaining time.
- Check 15-second rewind, 30-second advance, pause, speed, download progress, artwork zoom, large system fonts and narrow screens.
- Check Flip cover, flat portrait, landscape, Fold dual-pane, and both directions of Flex transition during playback. Confirm that the controls remain clear of the hinge. Compact screens retain their dedicated layout.
- Compare on-device spacing against the approved portrait mockups. Controls should be low, with a segmented track above, a single details handle below and room to tap each skip icon.

## Local verification

All 135 debug JVM tests passed across 35 suites in an isolated offline copy. The JavaScript comment fixture passed. The local SDK had Build Tools 35.0.0 and lacked AndroidX Window 1.5.1, so that copy used 35.0.0 and a compile-only substitute for the window posture API. Neither substitution is in the delivered project. The real dependency build, lint, device rendering, posture events and signing still need verification.

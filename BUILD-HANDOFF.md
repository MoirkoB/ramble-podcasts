# Ramble 2.0.2 · source handoff

Build this tree directly. It includes the edits on top of Ramble 2.0.1. No patch application or additional UI implementation is needed. Application ID app.ramblepodcast, version code 59. Keep the established release signing certificate and private signing procedure outside the source archive.

Use JDK 21, Android SDK 36, Build Tools 36.1.0 and the included Gradle wrapper. With dependencies available, run from this directory

    ./gradlew :app:testDebugUnitTest :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease
    node tests/comment_link_fixture.cjs

Follow the existing signing workflow for the release output. Verify the signed package and certificate against the prior installed release before distributing an update. Do not uninstall or clear user data. The source archive includes no signing keys or APK.

## Verification still required on Android

- Test on a seeded library with a short podcast, an empty feed and Audiobookshelf. Swipe slowly past halfway, reverse, then swipe rapidly twice. The heading follows the nearest page and the queue changes only after settling. Check All episodes, the dropdown, Back, refresh, long-press selection, per-feed scroll and the stationary dock. There is no discovery hint.
- Fold or rotate while viewing a feed and a settings detail. Confirm a persistent sidebar and full-width dock in wide layouts, the gear in the sidebar on short screens, and no duplicate feed dropdown on wide screens. Check large text and dark/light mode changes.
- Check audiobook percentages, author line, missing chapter fallback and remaining book time. Confirm the player details handle still opens description and chapters.
- Verify grouped setup on a fresh emulator, phone/car switches, cancelling rename after original-name preview, download confirmation, folder selection, backups and sync failures. Use synthetic data for smoke tests. See DEVELOPMENT.md.

## Local checks before packaging

The workspace lacked Android SDK and cached Gradle 8.13. Network access to the Gradle distribution was unavailable. No Android compilation, instrumentation, visual comparison of a running build, lint or signing took place here. A local JDK harness invoked 26 Java test methods using a minimal assertion adapter, including SubscriptionViewportTest. The Node comment fixtures and XML and resource-reference checks passed. The host checks do not replace Gradle or device verification.

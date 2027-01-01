# Releasing Ramble

[GitHub Actions](https://github.com/MoirkoB/ramble-podcasts-abs/actions/workflows/release.yml) builds, tests, signs and publishes releases.

## Preparing a release

1. Increment `versionCode` and update `versionName` in [app/build.gradle.kts](app/build.gradle.kts).
2. Add a new entry to [CHANGELOG.md](CHANGELOG.md).
3. Merge the changes into `main`.

Use a three-part version number, such as `2.0.10`. The changelog heading must match the version exactly.

```markdown
## 2.0.10

- Fixed ...
- Added ...
```

GitHub Actions uses this entry as the release notes.

## Publishing

1. Open **Actions → Ramble release → Run workflow**.
2. Select `main`.
3. Enter the version number.
4. Tick **Sign and publish to GitHub Releases**.
5. Select **Run workflow**.

Leave the checkbox unchecked to run the build and tests without publishing.

Alternatively, creating or updating a `release/<version>` branch at the latest commit on `main` triggers publication automatically.

## Signing

The workflow uses the existing PKCS#12 release keystore with the `singleshow` alias.

Both secrets are stored under **Settings → Secrets and variables → Actions**.

| Repository secret | Value |
|---|---|
| `RAMBLE_KEYSTORE_B64` | Base64-encoded release keystore |
| `RAMBLE_SIGNING_PASSWORD` | Keystore password |

Keep a separate backup of the signing key. Existing installations require the same signing certificate to receive updates.

## In-app updates

The updater relies on the following naming convention.

| Item | Example |
|---|---|
| Version | `2.0.10` |
| GitHub tag | `2.0.10` |
| APK filename | `Ramble-2.0.10.apk` |

The APK must have a higher version code than the installed build, the same application ID and the same signing certificate.

The updater also verifies the SHA-256 checksum when available.

## Failed releases

Check the failed step in GitHub Actions before retrying.

| Failure | What to check |
|---|---|
| Version mismatch | Workflow input, Gradle version and changelog heading |
| Source mismatch | The release commit must match the latest commit on `main` |
| Duplicate release | Check for an existing release or unpublished draft |
| Signing failure | Repository secrets, keystore and signing certificate |
| Failed tests | Build, lint and test logs |

If publication fails after a draft has been created, review the draft before retrying.

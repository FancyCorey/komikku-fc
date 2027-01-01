# Release channels

Use a **public release** for everyday reading. **Development builds** are separate apps for testing changes; they are not updates to the public app.

## Public releases

Public Komikku FC uses the package ID `app.komikku.kmk`. Published releases are signed with the project's production signing key and have the updater enabled. See [Update compatibility](release-notes.md#app-updates) if you have an older installation.

A new public release must keep that package ID and signing identity and use a higher Android `versionCode`. The Komikku FC version shown under **What’s new in Komikku FC** is a separate label. For the Android versioning rules, see [Version your app](https://developer.android.com/studio/publish/versioning).

<p align="center"><a href="diagrams/guide-flows/release-channels/public-releases.svg"><img src="diagrams/guide-flows/release-channels/public-releases.svg" width="239" alt="An update requires a newer version code and the same app ID and signing identity."></a></p>

<p align="center"><img src="visual-guide/v0.9.3-fix2/about.png" width="280" alt="Stable About screen with Check for updates and the Komikku FC feature version"></p>
<p align="center"><em>v0.9.3-fix2 · Open More > About to check for updates and see the feature version.</em></p>

## Development builds

Debug builds use `app.komikku.dev` and the Android debug key. They install beside the public app, have their own data, and do not enable the public in-app updater. Installing one does not update the public app or copy its library.

The push CI and manual development workflows produce debug APKs for testing, not public releases. The inherited pull-request workflow builds preview APKs; it can use signing and an updater for pull requests from this repository, but those APKs are not the public `app.komikku.kmk` release. See [Build and verification](build-and-verify.md#repository-automation).

Keep unpublished development history locally or in a private repository if it must remain private. A branch in a public repository is public. Private release files require authenticated access and cannot serve as this app's anonymous public update feed.

<p align="center"><a href="diagrams/guide-flows/release-channels/development-builds.svg"><img src="diagrams/guide-flows/release-channels/development-builds.svg" width="467" alt="Dev uses separate app data from the public build."></a></p>

<p align="center"><img src="visual-guide/v0.9.3-dev/about.png" width="280" alt="The development app shows Debug under Version and checks for a preview release"></p>
<p align="center"><em>v0.9.3 development build · Look for Debug under Version.</em></p>

## For release maintainers

The [Release build workflow](../../.github/workflows/build_release.yml) builds the `kmkPublicTest` variant, enables the updater, and signs the APKs with the production signing key. Despite its name, this is the variant used for public releases. A local build uses a debug key unless re-signed; it cannot replace the installed public app.

The workflow checks the tag against the feature version, runs formatting and unit tests, builds the APKs, verifies their package/version/signing identity, and creates a **draft release** with checksums and a release manifest. A draft is not visible to the updater; publishing the reviewed draft makes it available.

Before creating the draft, the workflow checks that the remote tag still points to the commit it built. If the tag moved or was deleted during the build, it stops and keeps the signed build artifact in the Actions run for review. It also leaves any existing release or draft alone. If a draft was created but an upload failed, review the signed build record and finish the upload to that draft explicitly.

<p align="center"><a href="diagrams/guide-flows/release-channels/for-release-maintainers.svg"><img src="diagrams/guide-flows/release-channels/for-release-maintainers.svg" width="271" alt="A reviewed tag starts signing. Verify the draft files and upgrade before publishing."></a></p>

### Signing and Google Drive sync

Keep the release keystore and its passwords outside the repository. Preserve the same signing identity for future public updates.

Set these GitHub repository secrets:

- `SIGNING_KEY`: the release keystore encoded as Base64.
- `ALIAS`: the key's name inside the keystore.
- `KEY_STORE_PASSWORD`: the keystore password.
- `KEY_PASSWORD`: the key password.

Google Drive sync requires Google Play services and an Android OAuth client registered for the application's ID and signing certificate. Use the same Google Cloud project to keep access to existing Drive app data. App updates and local backups work without Google Play services. See [Google Drive sync](feature-guides/backups.md#google-drive-sync) for choosing which data to sync.

<p align="center"><a href="diagrams/guide-flows/release-channels/signing-and-google-drive-sync.svg"><img src="diagrams/guide-flows/release-channels/signing-and-google-drive-sync.svg" width="480" alt="Drive access requires a registered app ID and signing certificate."></a></p>

<p align="center"><img src="visual-guide/v0.9.3-dev/storage-cloud.png" width="280" alt="Google Drive appears under Sync in Data and storage"></p>
<p align="center"><em>v0.9.3 development build · This is where readers connect Google Drive.</em></p>

### Release checklist

1. Build a development APK and check the intended changes on a device.
2. Integrate the approved code into the public release branch.
3. Increase Android's `versionCode` and update the Komikku FC feature version. Prepare `docs/kmk/releases/<tag>.md` before tagging. Remove the preview label and check the previous release link before the workflow copies the text into the draft. Its first line must be `# Komikku FC <tag>` followed by the release notes. The workflow reads this file from the tagged checkout. Android's `versionName` is separate.
4. Run the verification commands in [Build and verification](build-and-verify.md).
5. Create a new, unused tag matching the feature version. Never reuse or move a published tag.
6. Review the workflow APKs, `SHA256SUMS.txt`, `CERTIFICATE_SHA256.txt`, and `RELEASE_MANIFEST.json`.
7. Install the signed APK over an earlier public build and confirm that it updates successfully, preserving app data.
8. Publish the reviewed draft release.
9. Integrate the release commits into `master` and update its [release notes](release-notes.md) from candidate wording to published wording. The default branch should describe the latest public release.

The workflow can also be started manually for an existing `v*` tag. Use that to rebuild a reviewed tag only after the signing secrets are configured. Do not move a published tag or treat a rebuild as permission to replace published assets.

<p align="center"><a href="diagrams/guide-flows/release-channels/release-checklist.svg"><img src="diagrams/guide-flows/release-channels/release-checklist.svg" width="270" alt="Run checks, tag the candidate, verify signed APKs and test an upgrade before release."></a></p>

<p align="center"><img src="visual-guide/v0.9.3-fix2/about.png" width="280" alt="About shows Check for updates and the Komikku FC feature version"></p>
<p align="center"><em>v0.9.3-fix2 · After the signed upgrade, check the installed feature version in About.</em></p>

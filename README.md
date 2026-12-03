<div align="center">

<a href="https://github.com/FancyCorey/komikku-fc">
  <img width="160" height="160" src="./.github/readme-images/app-icon.png" alt="Komikku FC app icon"/>
</a>

# Komikku FC

A free, open-source manga reader based on
[Komikku](https://github.com/komikku-app/komikku), with additional tools for
personal recommendations, source comparison, ratings, and local tracking.

[![Latest release](https://img.shields.io/github/v/release/FancyCorey/komikku-fc?label=Download&labelColor=06599d&color=043b69)](https://github.com/FancyCorey/komikku-fc/releases/latest)
[![Build status](https://img.shields.io/github/actions/workflow/status/FancyCorey/komikku-fc/build_push.yml?label=Build)](https://github.com/FancyCorey/komikku-fc/actions/workflows/build_push.yml)
[![License: Apache-2.0](https://img.shields.io/github/license/FancyCorey/komikku-fc)](./LICENSE)

**Requires Android 8.0 or newer.**

</div>

## Before You Install

Download Komikku FC from this fork's Releases page. Read the release's
compatibility and installation notes before updating. Development builds and
older screenshots can differ from the published APK.

Komikku FC does not host manga or include content sources. Users choose and
manage compatible source extensions themselves.

## What Komikku FC Adds

- **For You:** personal recommendations based on your ratings, recent reading, filters, and
  selected sources.
- **Ratings and versions:** Love, Like, Dislike, or mark a manga Not
  interested, then manage matching versions from other sources.
- **Source tools:** evaluate source suitability, compare versions, and find
  sources that may fit your preferences.
- **Local tracking:** keep reading status and progress on the device without
  requiring an external tracking account.
- **Reader tools:** configurable reading modes, timers, schedules, and
  continuity options.

These additions sit alongside Komikku's library, downloads, local reading,
categories, themes, backups, updates, and supported external trackers.

## Screenshots

These screens show the **v0.9.0 development build**. The [visual guide](./docs/kmk/visual-guide/README.md) also includes examples from earlier releases.

### Find your first manga

<img src="./docs/kmk/visual-guide/v0.9.0/library-get-started.png" width="280" alt="Empty Library with a checklist for getting started"/>

### Manage tracked manga groups

<img src="./docs/kmk/visual-guide/v0.9.0/tracked-manga-groups.png" width="280" alt="Tracked manga groups with search, reading status filters and Tidy up"/>

## Get Started

Browse the [user guide](./docs/kmk/user-guide.md) for instructions or the
[feature guides](./docs/kmk/feature-guides/README.md) for a closer look at individual tools.
The [documentation index](./docs/kmk/README.md) links to release notes and contributor resources.

1. Open the [latest release](https://github.com/FancyCorey/komikku-fc/releases/latest).
2. Read its compatibility, signing, and update notes.
3. Choose the universal APK if you are unsure which file fits your device.
4. Back up your library before updating or moving from another app.

## Keeping Up to Date

Use **More > About > Check for updates** to look for a newer published release.
Background checks need network access, and update notifications need Android
notification permission. Keep the same public installation when updating;
development builds are separate apps. See the [release notes](./docs/kmk/release-notes.md#app-updates)
for update compatibility details.

## Help and Bug Reports

The general [Komikku FAQ](https://komikku-app.github.io/docs/faq/general) is
still useful for shared reader behavior. For a Komikku FC problem, search this
repository's [open issues](https://github.com/FancyCorey/komikku-fc/issues)
and [release notes](https://github.com/FancyCorey/komikku-fc/releases) first.

When reporting a bug, include:

- the app version from **More > About > Version**;
- clear steps that reproduce the problem;
- what you expected and what happened instead; and
- a screenshot or crash log when it helps explain the issue.

[Open a Komikku FC issue](https://github.com/FancyCorey/komikku-fc/issues/new/choose).
Do not report Komikku FC-specific behavior to the upstream Komikku project.

## Contributing

Contributions are welcome. Please read [CONTRIBUTING.md](./CONTRIBUTING.md)
before opening a pull request. Major behavior changes should begin with an
issue so their scope can be discussed first. Participation is governed by the
[Code of Conduct](./CODE_OF_CONDUCT.md).

## Credits and License

Komikku FC is built from the work of contributors to
[Komikku](https://github.com/komikku-app/komikku),
[TachiyomiSY](https://github.com/jobobby04/TachiyomiSY), and
[Mihon](https://github.com/mihonapp/mihon).

The application does not host or provide manga, and its developers are not
affiliated with content providers. Repository source is generally available
under the [Apache License 2.0](./LICENSE); the
[`core:image-decoder` module](./core/image-decoder/LICENSE) uses Mozilla Public
License 2.0. Third-party components retain their own terms; see the
[component notes](./docs/kmk/third-party-components.md).


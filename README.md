<div align="center">

<a href="https://github.com/FancyCorey/komikku-fc">
  <img width="160" height="160" src="./docs/kmk/assets/komikku-fc-round.svg" alt="Komikku FC logo"/>
</a>

# Komikku FC

A free, open-source manga reader based on
[Komikku](https://github.com/komikku-app/komikku), with additional tools for
personal recommendations, source comparison, ratings, and local tracking.

[![Latest release](https://img.shields.io/github/v/release/FancyCorey/komikku-fc?label=Download&labelColor=06599d&color=043b69)](https://github.com/FancyCorey/komikku-fc/releases/latest)
[![Build status](https://img.shields.io/github/actions/workflow/status/FancyCorey/komikku-fc/build_push.yml?label=Build)](https://github.com/FancyCorey/komikku-fc/actions/workflows/build_push.yml)
[![License: Apache-2.0](https://img.shields.io/github/license/FancyCorey/komikku-fc)](./LICENSE)
[![Discord](https://img.shields.io/badge/Discord-Join%20the%20server-5865F2?logo=discord&logoColor=white)](https://discord.gg/TCPj3wSswr)

**Requires Android 8.0 or newer.**

</div>

**[Join the Komikku FC Discord](https://discord.gg/TCPj3wSswr)** to ask for help, suggest features and hear about new versions.

## Before You Install

Download Komikku FC from this fork's Releases page. Read the release's
compatibility and installation notes before updating. Development builds and
older screenshots can differ from the published APK.

Komikku FC does not host manga or include content sources. Users choose and
manage compatible source extensions themselves.

<p align="center"><img src="docs/kmk/visual-guide/v0.9.3/backup-options.png" width="280" alt="Back up your library and local tracking before updating."></p>
<p align="center"><em>v0.9.3 · Back up your library and local tracking before updating.</em></p>

## What Komikku FC Adds

### Find something to read

- **[For You](docs/kmk/feature-guides/recommendations.md)** recommends manga based on your ratings and recent reading. Choose which sources it uses, focus on a tag, or hide a manga without rating it.
- **[Similar manga](docs/kmk/feature-guides/recommendations.md#more-recommendations-for-a-manga)** looks for stories that share a manga's distinctive themes.
- **[Source checks](docs/kmk/feature-guides/source-evaluation.md)** show which sources fit your taste before you rely on them.

### Read across sources

- **[Manga groups](docs/kmk/feature-guides/local-tracking.md#manage-groups-you-already-have)** link versions of the same manga. Rate them together, share reading progress and pick the main source.
- **[Best Version](docs/kmk/feature-guides/versions.md)** puts the same chapter from several sources side by side.
- **[Switch sources in the reader](docs/kmk/feature-guides/reading.md#switch-between-sources)** when a chapter is missing or another version looks better.

### Keep your progress

- **[Local tracking](docs/kmk/feature-guides/local-tracking.md)** saves your status, progress, score and dates on your device. No account needed.
- **[MangaBaka and Comick](docs/kmk/feature-guides/local-tracking.md#sign-in-to-mangabaka-or-comick)** can receive your local changes when you connect them in **Settings > Tracking**.
- **[Backups and sync](docs/kmk/feature-guides/backups.md)** can include your ratings, tags and manga groups. Sync with Google Drive, SyncYomi or WebDAV.
- **[Reading schedule](docs/kmk/feature-guides/reading.md#reading-schedule)** and reading timers help you stop when you meant to.

### Coming in v0.9.7

This version isn't released yet.

- Sub-categories in the library, and a finder for duplicate manga.
- Bookmarks for single pages, hidden chapters and reading a finished manga again.
- Trending, popular and top-rated manga from AniList in For You, and sequels and prequels on manga pages.
- Import for a MangaBaka library.
- Search for another source under every name a manga group uses.
- Press and hold an extension to select several and uninstall them together.
- A faster Library and History when you have opened thousands of manga.
- Extensions are no longer marked as orphaned when you’re offline or a repository is down.

Komikku FC carries over Komikku's library, reader, downloads, file backups, and Google Drive sync. To transfer your **Local tracking** progress, include it in a [file backup](./docs/kmk/feature-guides/backups.md#what-komikku-fc-adds-to-a-backup).

<p align="center"><img src="docs/kmk/visual-guide/v0.8.24/for-you-rows.png" width="280" alt="For You recommendations displayed by source"></p>
<p align="center"><em>v0.8.24 · For You shows recommendations grouped by source.</em></p>

## Screenshots

### Compare chapters across sources

<img src="./docs/kmk/visual-guide/v0.9.3/best-version-comparison-phone.png" width="300" alt="Compare manga editions with an exact chapter match, a nearby chapter and an unavailable chapter"/>

*Komikku FC v0.9.3 · Sample titles. Source B has chapter 24. Source C offers chapter 23 as the closest match.*

[Compare versions](./docs/kmk/feature-guides/versions.md#compare-from-search-or-the-reader) · [More v0.9.3 screens](./docs/kmk/visual-guide/README.md#komikku-fc-v093)

### Back up your library

Open **Settings > Data and storage > Create backup** and choose what to include.

<img src="./docs/kmk/visual-guide/v0.9.1/create-backup.png" width="300" alt="Create backup with separate options for ratings and manga groups, and local tracking"/>

*Komikku FC v0.9.1. Select ratings and manga groups separately from local tracking.*

[Backups and restores](./docs/kmk/feature-guides/backups.md)

### Shape your recommendations

<img src="./docs/kmk/visual-guide/v0.9.6-fix1/your-taste.png" width="300" alt="Your taste settings: hide manga you already know, a minimum chapter count, and how much recent reading counts"/>

*Komikku FC v0.9.6-fix1 Dev. Choose what For You hides and how much your recent reading counts.*

[Your taste](./docs/kmk/feature-guides/recommendation-settings.md#your-taste) · [More screenshots](./docs/kmk/visual-guide/README.md)

## Get Started

Browse the [user guide](./docs/kmk/user-guide.md) for instructions or the
[feature guides](./docs/kmk/feature-guides/README.md) for a closer look at individual tools.
The [documentation index](./docs/kmk/README.md) links to release notes and contributor resources.

1. Open the [latest release](https://github.com/FancyCorey/komikku-fc/releases/latest).
2. Read its compatibility, signing, and update notes.
3. Choose the universal APK if you are unsure which file fits your device.
4. Back up your library before updating or moving from another app.
5. Install the APK, follow [Get manga](./docs/kmk/user-guide.md#get-manga), and add your first title to the Library.

<p align="center"><img src="docs/kmk/visual-guide/v0.9.0/how-to-get-manga.png" width="280" alt="Get Started — Find the source setup instructions"></p>
<p align="center"><em>v0.9.0 development build · Find the source setup instructions.</em></p>

## Keeping Up to Date

Use **More > About > Check for updates** to look for a newer published release.
Background checks need network access, and update notifications need Android
notification permission. Back up your library, then install an update over
your current public app. See the [release notes](./docs/kmk/release-notes.md#app-updates)
for update compatibility details.

<p align="center"><img src="docs/kmk/visual-guide/v0.9.3-fix2/about.png" width="300" alt="Stable About screen shows Check for updates and the Komikku FC feature version"></p>
<p align="center"><em>v0.9.3-fix2 · Find the public update check in About.</em></p>

## Help and Bug Reports

For a Komikku FC problem, start with [Troubleshooting](./docs/kmk/feature-guides/troubleshooting.md)
and the [release notes](https://github.com/FancyCorey/komikku-fc/releases). The
[Komikku FAQ](https://komikku-app.github.io/docs/faq/general) covers shared reader behavior.

When reporting a bug, include:

- the Komikku FC version from **More > About > What’s new in Komikku FC**;
- clear steps that reproduce the problem;
- what you expected and what happened instead; and
- a screenshot or crash log when it helps explain the issue.

Ask in the [Komikku FC Discord](https://discord.gg/TCPj3wSswr) or open a
[GitHub issue](https://github.com/FancyCorey/komikku-fc/issues/new/choose).

<p align="center"><img src="docs/kmk/visual-guide/v0.8.25/troubleshooting.png" width="280" alt="Help and Bug Reports — Locate diagnostics when a source fails"></p>
<p align="center"><em>v0.8.25 development build · Locate diagnostics when a source fails.</em></p>

## Contributing

Contributions are welcome. Please read [CONTRIBUTING.md](./CONTRIBUTING.md)
before opening a pull request. Explain the scope of major behavior changes in a
draft pull request. Participation is governed by the
[Code of Conduct](./CODE_OF_CONDUCT.md).

## Credits and License

Komikku FC is built from the work of contributors to
[Komikku](https://github.com/komikku-app/komikku),
[TachiyomiSY](https://github.com/jobobby04/TachiyomiSY),
[TachiyomiJ2K](https://github.com/Jays2Kings/tachiyomiJ2K), and
[Mihon](https://github.com/mihonapp/mihon).

Several v0.9.7 features started as ideas from two other Komikku forks,
[xkana-shii/komikku](https://github.com/xkana-shii/komikku) and
[Hyoukan](https://github.com/PineappleTwilight/hyoukan). Komikku FC has its own
versions of them.

The application does not host or provide manga, and its developers are not
affiliated with content providers. Repository source is generally available
under the [Apache License 2.0](./LICENSE); the
[`core:image-decoder` module](./core/image-decoder/LICENSE) uses Mozilla Public
License 2.0. Third-party components retain their own terms; see the
[component notes](./docs/kmk/third-party-components.md).

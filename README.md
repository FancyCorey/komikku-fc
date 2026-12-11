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

**Requires Android 8.0 or newer.**

</div>

## Before You Install

Download Komikku FC from this fork's Releases page. Read the release's
compatibility and installation notes before updating. Development builds and
older screenshots can differ from the published APK.

Komikku FC does not host manga or include content sources. Users choose and
manage compatible source extensions themselves.

```mermaid
flowchart TB
  U{"Already using the public Komikku FC app?"}
  U -->|Yes| B["Back up your library and choose a newer release"]
  U -->|No| I["Check your Android version and pick the universal APK if unsure"]
  B --> D["Download from this repository’s latest release"]
  I --> D
```

<p align="center"><img src="docs/kmk/visual-guide/v0.9.3/backup-options.png" width="280" alt="Back up your library and local tracking before updating."></p>
<p align="center"><em>v0.9.3 · Back up your library and local tracking before updating.</em></p>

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
- **Backups:** save your library to a file or [sync it with Google Drive](./docs/kmk/feature-guides/backups.md#google-drive-sync).

These additions sit alongside Komikku's library, downloads, local reading,
categories, themes, backups, updates, and supported external trackers.

```mermaid
flowchart TB
  R["Rate manga or read from your library"] --> F["Find suggestions in For You"]
  F --> V["Compare versions or open a title"]
  V --> T["Keep progress with local tracking"]
```

<p align="center"><img src="docs/kmk/visual-guide/v0.8.24/for-you-rows.png" width="280" alt="For You recommendations displayed by source"></p>
<p align="center"><em>v0.8.24 · For You shows recommendations grouped by source.</em></p>

## Screenshots

### Compare chapters across sources

```mermaid
flowchart TB
  S["Open Best Version"] --> C["Compare the same chapter"]
  C --> M{"Exact match available?"}
  M -->|Yes| P["Preview it"]
  M -->|No| N["Review the closest chapter"]
```

<img src="./docs/kmk/visual-guide/v0.9.3/best-version-comparison-phone.png" width="300" alt="Compare manga editions with an exact chapter match, a nearby chapter and an unavailable chapter"/>

*Komikku FC v0.9.3 · Sample titles. Source B has chapter 24. Source C offers chapter 23 as the closest match.*

[Compare versions](./docs/kmk/feature-guides/versions.md#compare-from-search-or-the-reader) · [More v0.9.3 screens](./docs/kmk/visual-guide/README.md#komikku-fc-v093)

### Back up your library

```mermaid
flowchart TB
  D["Data and storage"] --> B["Create backup"]
  B --> C["Choose your library, ratings and tracking options"]
  C --> F["Save the backup file"]
```

<img src="./docs/kmk/visual-guide/v0.9.1/create-backup.png" width="300" alt="Create backup with separate options for ratings and manga groups, and local tracking"/>

*Komikku FC v0.9.1. Select ratings and manga groups separately from local tracking.*

[Backups and restores](./docs/kmk/feature-guides/backups.md)

### Preload chapters while reading

```mermaid
flowchart TB
  D["Choose a download-ahead amount and turn on online preload"] --> R["Read a title from your library"]
  R --> P["Upcoming chapters preload"]
  P --> E["The app queues temporary copies for removal once read"]
```

<img src="./docs/kmk/visual-guide/v0.9.1/preload-while-reading.png" width="300" alt="Downloads settings with Preload while reading online turned on"/>

*Komikku FC v0.9.1. Preload while reading online is on.*

[Download ahead](./docs/kmk/feature-guides/downloads.md#preload-while-reading-online) · [More screenshots](./docs/kmk/visual-guide/README.md#komikku-fc-v091)

## Get Started

Browse the [user guide](./docs/kmk/user-guide.md) for instructions or the
[feature guides](./docs/kmk/feature-guides/README.md) for a closer look at individual tools.
The [documentation index](./docs/kmk/README.md) links to release notes and contributor resources.

1. Open the [latest release](https://github.com/FancyCorey/komikku-fc/releases/latest).
2. Read its compatibility, signing, and update notes.
3. Choose the universal APK if you are unsure which file fits your device.
4. Back up your library before updating or moving from another app.

```mermaid
flowchart TB
  I["Install the public APK"] --> E["Use Get Started to set up a source"]
  E --> L["Add your first manga to the library"]
```

<p align="center"><img src="docs/kmk/visual-guide/v0.9.0/how-to-get-manga.png" width="280" alt="Get Started — Find the source setup instructions"></p>
<p align="center"><em>v0.9.0 development build · Find the source setup instructions.</em></p>

## Keeping Up to Date

Use **More > About > Check for updates** to look for a newer published release.
Background checks need network access, and update notifications need Android
notification permission. Keep the same public installation when updating;
development builds are separate apps. See the [release notes](./docs/kmk/release-notes.md#app-updates)
for update compatibility details.

```mermaid
flowchart TB
  M["More, then About"] --> C["Check for updates"]
  C --> B["Back up if there is an update"]
  B --> U["Install over your current public APK"]
```

<p align="center"><img src="docs/kmk/visual-guide/v0.9.3-fix2/about.png" width="300" alt="Stable About screen shows Check for updates and the Komikku FC feature version"></p>
<p align="center"><em>v0.9.3-fix2 · Find the public update check in About.</em></p>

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

```mermaid
flowchart TB
  S["Search the issue list and release notes"] --> E{"Does this solve the issue?"}
  E -->|No| R["Report the version and steps on this repository"]
```

<p align="center"><img src="docs/kmk/visual-guide/v0.8.25/troubleshooting.png" width="280" alt="Help and Bug Reports — Locate diagnostics when a source fails"></p>
<p align="center"><em>v0.8.25 development build · Locate diagnostics when a source fails.</em></p>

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

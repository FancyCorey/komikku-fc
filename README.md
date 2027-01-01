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

[Join the Komikku FC Discord](https://discord.gg/TCPj3wSswr) for help and feature suggestions.

## Get started

1. [Download the latest stable release](https://github.com/FancyCorey/komikku-fc/releases/latest). Choose the universal APK if you’re unsure which one fits your device.
2. [Back up your library](docs/kmk/feature-guides/backups.md) before updating or moving from another app.
3. Install the APK and follow [Get manga](docs/kmk/user-guide.md#get-manga) to add your first title. You choose and manage your own sources.

## What Komikku FC adds

- **[For You](docs/kmk/feature-guides/recommendations.md)** suggests manga based on your ratings and recent reading. Choose a theme to explore or hide a title without rating it.
- **[Best Version](docs/kmk/feature-guides/versions.md#preview-pages)** compares the same chapter across sources. In Fix 1, pinch once and keep the same zoom as you scroll.
- **[Manga groups and local tracking](docs/kmk/feature-guides/local-tracking.md)** link editions and keep your reading status and progress on your device. You can share progress with an external tracker, including MangaBaka or Comick.
- **[Source checks](docs/kmk/feature-guides/source-evaluation.md)** help you find sources that fit your taste. **[OCR search](docs/kmk/feature-guides/ocr.md)** finds text in downloaded chapters.
- **[Backup options](docs/kmk/feature-guides/backups.md#what-komikku-fc-adds-to-a-backup)** include ratings, tags, manga groups and local tracking. You can choose which data to include.

<p align="center"><img src="docs/kmk/visual-guide/v0.9.6-fix1/your-taste.png" width="280" alt="Your taste settings with controls to hide known manga and include recent reading"></p>
<p align="center"><em>Fix 1 · Choose what For You hides and how it uses recent reading.</em></p>

[User guide](docs/kmk/user-guide.md) · [Feature guides](docs/kmk/feature-guides/README.md) · [Screenshots](docs/kmk/visual-guide/README.md) · [Release notes](docs/kmk/release-notes.md)

## New in v0.9.7

[Read the release notes](docs/kmk/releases/v0.9.7.md). If you sync across devices, update them all before syncing.

- **Library:** organize manga with sub-categories, use **Find duplicates** in the Library menu and filter History by category.
- **Chapters:** bookmark single pages, hide chapters and read a finished manga again.
- **Discover:** what’s trending, popular and top rated on AniList in For You, and sequels and prequels on manga pages.
- **MangaBaka:** import your library from a file.
- **Switch sources:** search for a manga under every name its group uses.
- **Extensions:** press and hold one to select several and uninstall them together. Being offline no longer marks extensions as orphaned.
- **Tracking:** put your preferred tracker first. When you add a tracker without a start date, it can use the earliest date already recorded.
- **Sync:** [share local tracking or a saved For You page](docs/kmk/feature-guides/backups.md#choose-what-to-sync) across your devices. Both options are off by default.

## Help and bug reports

Start with [Troubleshooting](docs/kmk/feature-guides/troubleshooting.md) or ask on Discord. For a reproducible bug, [open a GitHub issue](https://github.com/FancyCorey/komikku-fc/issues/new/choose) with your version from **More > About** and the steps that triggered it.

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

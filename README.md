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

## Coming in v0.9.7

Work in progress. Sub-categories will help organize your Library, and **Find duplicates** will be available from the Library menu.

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
[TachiyomiSY](https://github.com/jobobby04/TachiyomiSY), and
[Mihon](https://github.com/mihonapp/mihon).

The application does not host or provide manga, and its developers are not
affiliated with content providers. Repository source is generally available
under the [Apache License 2.0](./LICENSE); the
[`core:image-decoder` module](./core/image-decoder/LICENSE) uses Mozilla Public
License 2.0. Third-party components retain their own terms; see the
[component notes](./docs/kmk/third-party-components.md).

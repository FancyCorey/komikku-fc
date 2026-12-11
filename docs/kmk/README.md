# Komikku FC documentation

Komikku FC helps you find manga, compare sources, track reading, and manage your library.

## Start here

- **New to the app?** Follow the [User guide](user-guide.md) for step-by-step instructions.
- **Looking for one feature?** Choose a [Feature guide](feature-guides/README.md) for its controls, limits, and troubleshooting.
- **Want to see the screens?** Open the [Visual feature guide](visual-guide/README.md).
- **Want the bigger picture?** Read [How Komikku FC works](how-kmk-works.md) to see how recommendations, sources, reading, and saved data fit together.
- **Looking for changes?** Read the [release history](release-notes.md) or jump to [v0.9.3](releases/v0.9.3.md), [v0.9.2](releases/v0.9.2.md), [v0.9.1](releases/v0.9.1.md) or [v0.9.0](releases/v0.9.0.md).

```mermaid
flowchart TB
  N["New to the app?"] --> U["User guide"]
  F["One feature?"] --> G["Feature guide"]
  V["See the app?"] --> S["Visual guide"]
```

<p align="center"><img src="visual-guide/v0.9.0/how-to-get-manga.png" width="280" alt="Start here — Find out how to add your first source"></p>
<p align="center"><em>v0.9.0 development build · Find out how to add your first source.</em></p>

## Privacy and help

- [Privacy and data](privacy-and-data.md): what is stored on your device, what uses the network, and what to check before sharing.
- [Links, extensions, and recovery](security-and-integration.md): trust choices, failed operations, cancellation, and recovery limits.
- [Security policy](../../SECURITY.md): how to report a vulnerability without posting sensitive details publicly.
- [Third-party components](third-party-components.md): additional libraries and their terms.

```mermaid
flowchart TB
  Q["Choose the help you need"]
  Q --> P["Privacy and data"]
  Q --> F["Failed actions and recovery"]
  Q --> S["Private security reporting"]
```

<p align="center"><img src="visual-guide/v0.8.24/hide-names-setting.png" width="280" alt="Privacy and help — Hide identifying labels before sharing screenshots"></p>
<p align="center"><em>v0.8.24 · Hide identifying labels before sharing screenshots.</em></p>

## For contributors

- [Feature and code map](feature-and-code-map.md): find the code behind a feature and the states to preserve when changing it.
- [Build and verification](build-and-verify.md): prepare your tools, build a development APK, and run automated checks.
- [Contributing](../../CONTRIBUTING.md): report issues, propose changes, and submit code.
- [Release channels](release-channels.md): development versus public builds, signing, updates, and release checks.
- [Diagram sources](diagrams/README.md): edit and render the guide diagrams.
- [Technical reference](technical-reference/README.md) for feature routes, source files, and screenshots by version.

## Important limits

Komikku FC keeps Komikku's familiar Library, Browse, Reader, Settings, backup, tracking, and extension screens. Its added tools use the app's existing saved data and settings.

A failed source does not necessarily stop every other source, but some extension crashes can still stop the app. Cancelling pending work does not undo files already written, extensions already installed, or tracker updates already sent.

**Name hiding** changes supported labels—not saved data or file contents—and it does not hide manga artwork or every name on every screen. Check screenshots and files before sharing. See [Privacy and data](privacy-and-data.md).

```mermaid
flowchart TB
  F["Source fails"] --> C["Other sources can keep working"]
  X["Cancel"] --> W["Finished work can stay saved"]
  H["Hide names"] --> R["Check before sharing"]
```

<p align="center"><img src="visual-guide/v0.8.24/for-you-failed-source.png" width="280" alt="Important limits — Check a source that could not return results"></p>
<p align="center"><em>v0.8.24 · Check a source that could not return results.</em></p>

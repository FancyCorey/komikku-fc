# Komikku FC documentation

Komikku FC helps you find manga, compare sources, track reading, and manage your library.

## Start here

- **New to the app?** Follow the [User guide](user-guide.md) for step-by-step instructions.
- **Looking for one feature?** Choose a [Feature guide](feature-guides/README.md) for its controls, limits, and troubleshooting.
- **Want to see the screens?** Open the [Visual feature guide](visual-guide/README.md).
- **Want the bigger picture?** Read [How Komikku FC works](how-kmk-works.md) to see how recommendations, sources, reading, and saved data fit together.
- **Looking for changes?** Read the [v0.9.7 release notes](releases/v0.9.7.md) or browse the [full release history](release-notes.md).

<p align="center"><a href="diagrams/guide-flows/kmk-index/start-here.svg"><img src="diagrams/guide-flows/kmk-index/start-here.svg" width="480" alt="Start with the user guide, a feature guide or the screenshot gallery."></a></p>

<p align="center"><img src="visual-guide/v0.9.0/how-to-get-manga.png" width="280" alt="Start here — Find out how to add your first source"></p>
<p align="center"><em>v0.9.0 development build · Find out how to add your first source.</em></p>

## Privacy and help

- [Privacy and data](privacy-and-data.md): what is stored on your device, what uses the network, and what to check before sharing.
- [Links, extensions, and recovery](security-and-integration.md): trust choices, failed operations, cancellation, and recovery limits.
- [Security policy](../../SECURITY.md): how to report a vulnerability without posting sensitive details publicly.
- [Third-party components](third-party-components.md): additional libraries and their terms.

<p align="center"><a href="diagrams/guide-flows/kmk-index/privacy-and-help.svg"><img src="diagrams/guide-flows/kmk-index/privacy-and-help.svg" width="480" alt="Choose privacy guidance, recovery steps or private security reporting."></a></p>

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

<p align="center"><a href="diagrams/guide-flows/kmk-index/important-limits.svg"><img src="diagrams/guide-flows/kmk-index/important-limits.svg" width="480" alt="Other sources may continue after a failure. Check saved work and visible names before sharing."></a></p>

<p align="center"><img src="visual-guide/v0.8.24/for-you-failed-source.png" width="280" alt="Important limits — Check a source that could not return results"></p>
<p align="center"><em>v0.8.24 · Check a source that could not return results.</em></p>

# Technical reference

Use the [feature and code map](../feature-and-code-map.md) to find implementation files. These XML files record feature routes and screenshot details.

## Files

For screenshots from [v0.9.5](../visual-guide/README.md#komikku-fc-v095), [v0.9.6](../visual-guide/README.md#komikku-fc-v096), [v0.9.6-fix1](../visual-guide/README.md#komikku-fc-v096-fix1) and [v0.9.7](../visual-guide/README.md#komikku-fc-v097), use the visual guide. The individual screenshot manifests below cover earlier builds.

- [Feature reference](feature-reference.xml) lists routes, screen states, privacy notes, guides, and source files.
- [v0.9.4 screenshots](screenshot-manifest-v0.9.4.xml) show the updated For You and storage settings and the reader reset prompt.
- [v0.9.3-fix2 screenshots](screenshot-manifest-v0.9.3-fix2.xml) include the phone tracking panel, About, What’s New, and illustrated sample states.
- [v0.9.3-fix1 highlights](screenshot-manifest-v0.9.3-fix1.xml) show the updated What’s new screen.
- [Guide screenshots](screenshot-manifest-v0.9.3-dev.xml) include development screens and sample states. Each entry identifies its build.
- [v0.9.3 screens](screenshot-manifest-v0.9.3.xml) show comparisons, tracking, and storage cleanup.
- [v0.9.2 screens](screenshot-manifest-v0.9.2.xml) include the earlier OCR illustrations.
- [v0.9.1 screenshots](screenshot-manifest-v0.9.1.xml) show backup options, online chapter preloading, and release highlights.
- [v0.9.0 screenshots](screenshot-manifest-v0.9.0.xml) show setup, the Library checklist, Tracked manga groups, Manage group, Find new sources, and What’s New in development builds.
- [v0.8.25 screenshots](screenshot-manifest-v0.8.25.xml) show a development build.
- [v0.8.24 screenshots](screenshot-manifest-v0.8.24.xml) show Recommendation Settings, For You, Focus, source evaluation, tracking, the reader, and What's New.
- [v0.8.23 screenshots](screenshot-manifest-v0.8.23.xml) show What's New, decimal chapter progress, Local Tracking refresh, and the alternate-source chooser.
- [Earlier screenshots](screenshot-manifest.xml) include an older Best Version screen without **View in Reader**.

The [visual guide](../visual-guide/README.md) shows the images. Use the [feature guides](../feature-guides/README.md) for current controls.

## Keeping the reference current

Each screenshot entry describes the build it came from and records a SHA-256 hash for checking the image file. Screenshots can still show manga titles, artwork, or reading progress. Check the image before sharing it.

Update a feature entry when its route, visible states, privacy behavior, documentation page, or implementation owner changes. Update a screenshot entry when the image changes, then recompute its SHA-256 hash and repeat the privacy review. A source-only change does not require a new screenshot when the visible screen and behavior remain unchanged.

### Reviewing screenshots and guide changes for GitHub

Include an inline screenshot in each subsection that explains a feature. Place it near the step or result it illustrates. Keep diagrams for decisions and relationships. If a screenshot shows only where to start, say so in the caption. Add the version below each image and identify sample data or later layouts.

1. Follow the instructions from the same starting screen as the reader. Compare the visible labels, order and result with the text.
2. Open the image at full size. Check each caption and alt text against the screen, and check the crop for private information or artwork you cannot share. Label older layouts with their version.
3. Preview the Markdown at phone and desktop widths. Open the images and follow the links to their headings. Read each diagram at the size it appears on the page.
4. After correcting a problem, preview the affected page and its incoming links again. When the revision is on GitHub, repeat the check on that revision.

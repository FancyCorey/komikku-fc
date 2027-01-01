# Links, extensions, and recovery

Komikku FC opens manga through websites and extensions, connects to trackers you choose, and saves files through Android. These services and files are not automatically trustworthy because the app can open them. Use sources you trust, keep a backup, and check what you share.

## Opening links

If a manga link is rejected or does not open, check the address and find the manga through **Browse** instead. Do not try to bypass a rejected address. A working link does not prove that its website is safe. See [Links, Undo, and file safety](feature-guides/safety.md).

<p align="center"><a href="diagrams/guide-flows/security-and-integration/opening-links.svg"><img src="diagrams/guide-flows/security-and-integration/opening-links.svg" width="480" alt="If a manga link cannot open directly, find it in Browse."></a></p>

<p align="center"><img src="visual-guide/v0.9.3-dev/browse-home.png" width="280" alt="Opening links — Find a source directly in Browse if a link fails"></p>
<p align="center"><em>v0.9.3 development build · Find a source directly in Browse if a link fails.</em></p>

## Extensions and unavailable sources

An extension is installed code that can contact its own services. Source evaluation checks whether a source works with the app; it is not a security certification. Supported source checks can report a failed request while other sources continue, but they cannot prevent every extension failure or make an unavailable chapter load.

Check the displayed result before retrying. Cancelling stops the pending task, but does not necessarily reverse work that already finished. See [Extensions](feature-guides/extensions.md), [Source evaluation](feature-guides/source-evaluation.md), and [Troubleshooting](feature-guides/troubleshooting.md).

<p align="center"><a href="diagrams/guide-flows/security-and-integration/extensions-and-unavailable-sources.svg"><img src="diagrams/guide-flows/security-and-integration/extensions-and-unavailable-sources.svg" width="480" alt="Read the extension warning. Retry when the source is available or use another source."></a></p>

<p align="center"><img src="visual-guide/v0.9.3-dev/browse-extensions.png" width="280" alt="Extensions and unavailable sources — Check the extension and its language before updating"></p>
<p align="center"><em>v0.9.3 development build · Check the extension and its language before updating.</em></p>

## Undo and backups

Open **History > Action history** to review supported recorded changes. Use **Undo** when offered. If the affected value has changed since that action, Undo can report a conflict instead of replacing your current choice.

Undo is not a complete backup. Undoing a chapter's read or bookmark change does not undo reading history or tracker progress. A local reversal cannot guarantee reversal of a tracker update or extension installation. See [file safety](feature-guides/safety.md#undoing-supported-changes) and [Backups](feature-guides/backups.md).

<p align="center"><a href="diagrams/guide-flows/security-and-integration/undo-and-backups.svg"><img src="diagrams/guide-flows/security-and-integration/undo-and-backups.svg" width="461" alt="Use Undo if the change supports it. Otherwise check current data and backups."></a></p>

<p align="center"><img src="visual-guide/action-history-undo.png" width="280" alt="Undo and backups — Find Undo next to a supported change"></p>
<p align="center"><em>From the v0.8.20-fix5 guide · Find Undo next to a supported change.</em></p>

## Incomplete files and shared diagnostics

Successful exports are kept. If an incomplete export can be identified, the app can offer **Keep** or **Remove** for that file. Remove targets that file only, not its folder; a failed removal leaves the file in place. If the app cannot identify the file, it cannot offer that cleanup safely.

Source evaluation's copied diagnostics replace raw error text with a short category. They can still include source and extension names when name hiding is off. Name hiding changes those names to neutral labels; it does not hide manga titles, account information, notifications, or everything in a screenshot or export.

Read any file, screenshot, or log before sharing it. See [Sharing](feature-guides/sharing.md) and [Privacy and data](privacy-and-data.md). Report security concerns through the [security policy](../../SECURITY.md).

<p align="center"><a href="diagrams/guide-flows/security-and-integration/incomplete-files-and-shared-diagnostics.svg"><img src="diagrams/guide-flows/security-and-integration/incomplete-files-and-shared-diagnostics.svg" width="480" alt="Check incomplete files before removal and inspect diagnostic text before sharing."></a></p>

<p align="center"><img src="visual-guide/v0.9.3-dev/incomplete-export.png" width="280" alt="Incomplete files and shared diagnostics — Decide what to do with the unfinished export"></p>
<p align="center"><em>v0.9.3 development build · sample data · Decide what to do with the unfinished export.</em></p>

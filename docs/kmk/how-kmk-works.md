# How Komikku FC works

Komikku FC uses your reading choices to help you find manga, compare sources, and keep track of progress. This page explains how those tools fit together. For instructions, use the [user guide](user-guide.md) or [feature guides](feature-guides/README.md). Contributors can use the [feature and code map](feature-and-code-map.md).

## What the app uses

Komikku FC builds on Komikku's library, reader, downloads, tracking, backups, and extension support.

- **On your device:** your library, reading history, ratings, preferences, local tracking, and OCR text index.
- **Online:** installed extensions contact manga sources to browse, search, and load chapters. Connected external trackers contact their own services.
- **Through Android:** permissions, storage access, and the file chooser used for exports and backups.

Komikku FC does not add a separate recommendation account or server. Local tools can use saved data, but online searches still need a working source and connection.

<p align="center"><a href="diagrams/guide-flows/how-kmk-works/what-the-app-uses.svg"><img src="diagrams/guide-flows/how-kmk-works/what-the-app-uses.svg" width="267" alt="Extensions request manga from sources. The app saves library and reading progress locally."></a></p>

<p align="center"><img src="visual-guide/v0.9.3-dev/browse-home.png" width="280" alt="What the app uses — Select a source to browse its manga"></p>
<p align="center"><em>v0.9.3 development build · Select a source to browse its manga.</em></p>

## How For You finds manga

For You can show saved results when you return to the page. Refreshing asks sources for new results, using your preferences, recent reading, and previously shown manga.

<p align="center"><a href="diagrams/how-kmk-works/recommendations.svg"><img src="diagrams/how-kmk-works/recommendations.svg" width="230" alt="Refresh For You using saved preferences and recent reading, search sources, filter results, then remember what was shown."></a></p>

The app favors matches to your taste when enough are available. New releases can add variety, but still pass through your filters. A title with an unknown chapter count may appear even when you set a minimum. Each row also has a result limit, so passing the filters does not guarantee a place.

**Lower repeated picks** moves recently repeated suggestions lower in the list. This changes their order, not your library or reading progress. Manga you have interacted with—such as by rating or tracking them—can be exempt when that information is available. See [Recommendations](feature-guides/recommendations.md).

<p align="center"><img src="visual-guide/v0.8.24/for-you-rows.png" width="280" alt="How For You finds manga — Look for the tags matched by each source"></p>
<p align="center"><em>v0.8.24 · Look for the tags matched by each source.</em></p>

## Ratings can change

Choose **Love**, **Like**, **Dislike**, or **Not interested**. You can choose another rating or clear it later. Each rating has a marker and collection.

<p align="center"><a href="diagrams/how-kmk-works/ratings.svg"><img src="diagrams/how-kmk-works/ratings.svg" width="271" alt="Choose a rating, save it, then change or clear it later."></a></p>

Some successful changes offer **Undo** in **Action History**. Undo can restore the previous value if the current value still matches. It cannot undo every action, and it does not replace a backup. See [Ratings](feature-guides/ratings.md).

<p align="center"><img src="visual-guide/v0.8.24/group-rating-menu.png" width="280" alt="Ratings can change — Replace the current group rating or clear it"></p>
<p align="center"><em>v0.8.24 · Replace the current group rating or clear it.</em></p>

## Reading, schedules, and rating prompts

The reading schedule is optional and off by default. The reader checks it when opening and returning to the foreground. If restricted hours begin while you are reading, the grace message explains whether you may finish the current chapter. Changing chapters does not bypass the restriction. The manual reading timer is separate.

After you finish the latest available chapter, the app can offer a rating when you leave the reader. This needs **Ask for a rating after finishing**, an unrated manga, and a normal reader session without an active alternate-source session. No offer appears if the schedule blocks the session at completion.

<p align="center"><a href="diagrams/how-kmk-works/completion.svg"><img src="diagrams/how-kmk-works/completion.svg" width="300" alt="After finishing the latest chapter, an eligible session can offer a rating on exit. Saving the rating may lead to an optional other-version search."></a></p>

**Ask about other sources** controls the separate follow-up after a rating. Cancelling that search offer keeps the rating you already saved. See [Reading](feature-guides/reading.md).

<p align="center"><img src="visual-guide/v0.8.25/reader-schedule-enable-switch.png" width="280" alt="Reading, schedules, and rating prompts — Choose when to use a reading schedule"></p>
<p align="center"><em>v0.8.25 development build · Choose when to use a reading schedule.</em></p>

## Switching sources and sharing progress

Within an active source pair, **Choose another source** lets you move in either direction. Chapter suggestions use chapter numbers or the closest available number; check the contents yourself because matching numbers do not guarantee matching pages.

Local tracking applies saved progress when a manga opens or refreshes. To join a saved group, open the manga’s tracking panel, choose **Track on other sources**, and tap **Add here** beside the group. Confirmed versions can share progress when sharing is enabled. See [Join a group with Add here](feature-guides/local-tracking.md#join-a-group-with-add-here).

When a participating version opens or refreshes, an available confirmed chapter match takes priority. Otherwise the app uses the highest chapter number available at or below the saved progress.

<p align="center"><a href="diagrams/local-tracking/chapter-match.svg"><img src="diagrams/local-tracking/chapter-match.svg" width="472" alt="Use the confirmed chapter match if available. Otherwise mark chapters through the highest available number at or below saved progress."></a></p>

<p align="center"><img src="visual-guide/v0.9.3-dev/tracking-middle.png" width="280" alt="Tracking settings for sharing progress between versions"></p>
<p align="center"><em>v0.9.3 development build · Review sharing options in Settings &gt; Tracking.</em></p>

## When work stops

One source failing does not necessarily erase useful results from another. Some extension crashes can still stop the app.

Cancelling stops pending work where supported. It does not reverse an extension already installed, a file already exported, or an update already sent to an external tracker. Check the result before retrying or assuming nothing changed.

<p align="center"><a href="diagrams/source-evaluation/failure-handling.svg"><img src="diagrams/source-evaluation/failure-handling.svg" width="396" alt="A source check failure can leave other checks running. Finished results can remain available when you stop or cancel."></a></p>

<p align="center"><img src="visual-guide/v0.8.24/for-you-failed-source.png" width="280" alt="For You shows an extension error and retry controls for failed source rows"></p>
<p align="center"><em>v0.8.24 · Use Try again on a failed source row or Retry on the failure card.</em></p>

## Privacy and backups

- **Name hiding** replaces supported labels on screen. It does not change saved identifiers, requests, or exported file contents. Titles, artwork, reading context, tag suggestions, and counts can remain visible. Inspect the whole screen or file before sharing it.
- **OCR text** is kept locally and can be rebuilt from downloaded pages. It is excluded from backup and sync. Clearing the text index does not delete the pages.
- **Backups** can include ratings, settings, linked versions, and local tracking when you select their separate options. Sensitive settings are optional; protect any backup you share.

[Sync options](feature-guides/backups.md#choose-what-to-sync) let you share local tracking and saved lists from For You separately. A saved page keeps the order you saw when you saved it. Your live suggestions can still differ between devices.

See [Privacy and data](privacy-and-data.md) and [Backups](feature-guides/backups.md).

<p align="center"><a href="diagrams/guide-flows/how-kmk-works/privacy-and-backups.svg"><img src="diagrams/guide-flows/how-kmk-works/privacy-and-backups.svg" width="264" alt="Choose what to back up and keep the file private."></a></p>

<p align="center"><img src="visual-guide/v0.9.3/backup-options.png" width="280" alt="Privacy and backups — Check which details your file will contain"></p>
<p align="center"><em>v0.9.3 · Check which details your file will contain.</em></p>

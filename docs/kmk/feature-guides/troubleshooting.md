# Troubleshooting sources and reading

Start with the action that failed and the message on that page. A source is the website or service used by an extension. One source may fail while another still works; this does not mean your library is lost.

## A source cannot load

If you see **Open site**, tap it and complete the site’s check. Return to the manga and tap **Retry**. In the reader, you keep your place in the chapter.

Check your connection and open the source's website. If the website opens but the app still shows an error, check **Browse > Extensions** for an update, then use **Retry** when the failing page offers it. If the error persists, try another source or [report the problem](#the-app-closes-or-an-action-stops-partway-through).

The app temporarily avoids repeated calls to a recently failed source. This does not uninstall or permanently disable the extension. A retry can still fail if the underlying problem has not changed.

Source evaluation has a separate restriction for extensions associated with a detected crash during evaluation. A normal connection failure and an evaluation crash restriction are not the same thing. Follow the message on the evaluation page rather than repeatedly forcing the source to run.

<p align="center"><a href="../diagrams/guide-flows/troubleshooting/a-source-cannot-load.svg"><img src="../diagrams/guide-flows/troubleshooting/a-source-cannot-load.svg" width="415" alt="Check the connection and source website before updating an extension or retrying."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/review-extensions.png" width="280" alt="Review the trust warning for an installed extension the app has not loaded."></p>
<p align="center"><em>v0.9.3 development build with sample data · Review the trust warning for an installed extension the app has not loaded.</em></p>

## A cover is missing after removing an extension

In **Tracked manga groups**, a version from a missing source can show a custom cover or a copy the app already saved. The group can use another version's cover. If the Main source is no longer installed, another available version becomes Main if there is one. The original version stays in the group.

On other screens, Komikku FC may try the saved image address if it can reach the image without the extension. If no cover loads, the app shows a placeholder.

Open **Library > Tracked manga groups** and check the group's versions. If you want to read from the missing source again, check **Browse > Extensions** for its extension.

<p align="center"><a href="../diagrams/guide-flows/troubleshooting/a-cover-is-missing-after-removing-an-extension.svg"><img src="../diagrams/guide-flows/troubleshooting/a-cover-is-missing-after-removing-an-extension.svg" width="381" alt="Open an available group version or check the removed extension in Browse."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/group-list.png" width="280" alt="Tracked manga groups with a placeholder on one group"></p>
<p align="center"><em>v0.9.3 development build · Sample groups. The book icon shows what an unavailable cover looks like.</em></p>

## For You shows few or no manga

1. Open **Settings > Recommendations > For You feed** and check enabled sources.
2. In **Your taste**, check recommendation languages, tag filters, and minimum chapter count.
3. Read each source row's message, then refresh For You after changing a setting.
4. If results are still missing, use **Check source** when offered, or open **Settings > Recommendations > Troubleshooting** to see the loading problem and its options.

<p align="center"><a href="../diagrams/guide-flows/troubleshooting/for-you-shows-few-or-no-manga.svg"><img src="../diagrams/guide-flows/troubleshooting/for-you-shows-few-or-no-manga.svg" width="413" alt="Check enabled sources and filters. Review empty results separately from failed searches."></a></p>

<p align="center"><img src="../visual-guide/v0.8.24/for-you-feed-sources.png" width="260" alt="For You feed source list with enabled switches"></p>
<p align="center"><em>v0.8.24 · Check which sources are enabled under For You feed.</em></p>

A strong source-fit rating does not guarantee many visible recommendations. Fit describes the source's usefulness; shown results also depend on your manga filters and what the source returned.

An empty list does not prove the source has no manga. If its searches return no manga without an error, For You tries its Popular page, still using your filters. If manga return but none share a tag with your taste, **Show looser matches** under **For You feed** can show a few eligible ones instead of an empty row.

**Settings > Recommendations > Troubleshooting** lists sources that failed to load, and any sources the automatic check is skipping on For You. See [Recommendations](recommendations.md), [Recommendation settings](recommendation-settings.md), and [Sources](sources.md) for the controls that affect this list.

In **Suggested sources for you**, clear a search that finds nothing before changing your settings. Also check dismissed suggestions, dislikes, content filters, languages, and repository availability.

## A For You source keeps failing

Tap **Try again** on one row or **Retry** on the failure card for all failed sources. If it keeps failing, it moves to the resting sources card at the end of the feed. For You checks it quietly later and brings it back when it works. An extension update in **Browse > Extensions** can fix it sooner. You can still open the source in Browse. [See what the error messages mean](recommendations.md#when-a-source-fails).

<p align="center"><img src="../visual-guide/v0.8.24/for-you-failed-source.png" width="260" alt="Failed For You rows with Try again, Check source, Manage extension and Don't use in For You"></p>
<p align="center"><em>v0.8.24 · Check source and Don’t use in For You on a failed row.</em></p>

<p align="center"><a href="../diagrams/recommendations/failed-source.svg"><img src="../diagrams/recommendations/failed-source.svg" width="460" alt="Read the failed row's hint and use Check source when offered. Keep a source that works for reading, manage a broken extension, or disable the source only in For You."></a></p>

For You can retry a slow source up to three times per refresh while online. If it still fails, select **Try again**. The time limit for each attempt adapts to other sources in that refresh, between 30 seconds and 3 minutes. It can still time out on a slow connection; it is not an unlimited wait.

**Don't use in For You** affects recommendations only; it does not uninstall the extension. Turn the source back on under **For You feed**.

## A large download stops partway

An ordinary image or page-list failure does not automatically suppress every later download from that source. Open **More > Download queue**. If the queue is paused, tap **Resume**. If chapters failed, check their messages and use the source menu to retry failed chapters. A broken or incompatible extension can still hold back reading and downloading; it may need an update or replacement. See [Extensions](extensions.md).

<p align="center"><a href="../diagrams/guide-flows/troubleshooting/a-large-download-stops-partway.svg"><img src="../diagrams/guide-flows/troubleshooting/a-large-download-stops-partway.svg" width="361" alt="Resume a paused queue. Check the error before retrying failed chapters."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/more.png" width="280" alt="More screen showing a paused Download queue with three chapters remaining"></p>
<p align="center"><em>v0.9.3 development build · Tap Download queue to check the paused chapters.</em></p>

## Preview or reader pages fail

In **Find best version**, tap **Retry** if a chapter list fails. If the comparison opens but the chapter does not load, tap **Retry loading chapter**. Choose **Back to versions** to check a different chapter or source.

In **v0.9.6**, if a chapter won’t open, check the message in the reader. If you’re offline, reconnect and tap **Retry**. **Back** returns to the screen you came from.

To check another edition, tap **Try another source**. [Find Best Version](versions.md) opens at the chapter you tried to read. This shortcut is available for ordinary chapter requests when the manga is available. Previews and text search results stay tied to the edition you chose.

<p align="center"><img src="../visual-guide/v0.9.6/reader-offline.png" width="280" alt="Offline reader with Retry, Try another source and Back buttons"></p>
<p align="center"><em>v0.9.6 development build · An offline chapter on a phone.</em></p>

If the reader’s source list is empty and names missing extensions, tap **Open Extensions** and install one. The list fills in when you return. Saved versions stay in their group either way.

If alternate-source switching cannot find the matching chapter, check the chapter list and its scanlator or release-group labels. Choose the appropriate chapter instead of assuming different sources number every chapter identically. See [Reading](reading.md) and [Compare versions](versions.md).

For downloaded-page text searches, check that the pages are still downloaded and process those pages again if old results no longer open. See [Search downloaded pages](ocr.md).

<p align="center"><a href="../diagrams/guide-flows/troubleshooting/preview-or-reader-pages-fail.svg"><img src="../diagrams/guide-flows/troubleshooting/preview-or-reader-pages-fail.svg" width="354" alt="Identify whether the chapter list, comparison or reader failed before retrying."></a></p>

<p align="center"><img src="../visual-guide/v0.8.25/reader-alternate-source-compare-versions.png" width="280" alt="If the reader cannot find an alternate source, use Compare versions to check other editions."></p>
<p align="center"><em>v0.8.25 development build · If the reader cannot find an alternate source, use Compare versions to check other editions.</em></p>

## Free up space without losing ratings or tracking

**Settings > Advanced > Clean up non-library manga** removes saved data for manga outside your library from the sources you choose. It keeps every manga you rated, grouped or tracked, on this device or with a tracker, so ratings, groups and tracker links stay. Turn off **Keep entries with read chapters** only if you also want to remove reading progress for the other manga.

<p align="center"><img src="../visual-guide/v0.9.6/cleanup.png" width="280" alt="Manga to remove shows how many entries each selected source would lose."></p>
<p align="center"><em>v0.9.6 development build · Manga to remove shows how many entries each selected source would lose.</em></p>

Cleanup doesn’t clear cached pages or delete downloaded chapters. To clear cached pages, use **Clear chapter cache** in **Settings > Data and storage**.

## The app closes or an action stops partway through

A recoverable source error may leave other results available, but not every crash can be caught. If the app closes, reopen it and inspect the current state before repeating a restore, migration, or bulk installation. Some work may already have completed.

| Interrupted action | Check before continuing |
| --- | --- |
| Reading | Current chapter and tracker progress. |
| Restore or migration | Which items returned or moved, and any reported failures. |
| Bulk installation | Which extensions actually installed. |
| App keeps closing | Record the app version and the steps that reproduce it. |

For a repeatable problem, include the app version from **More > About > Version**, the steps taken, the expected result, and what happened. A screenshot or crash log can help, but a crash report may not be available for every closure.

Open **Settings > Advanced > Share crash logs**, or tap **Share crash logs** on the crash screen. The app asks before collecting a report. Choose **Continue to share** to collect it. If collection succeeds, Android opens the share sheet. The report can include device, extension, source, and activity details, so check the receiving app before sharing. Choose **Cancel** to leave without collecting a report.

Check screenshots and logs before sharing: logs can contain source names and technical details, and screenshots can expose manga titles or account information. Name hiding does not anonymize everything. See [Sharing](sharing.md) for what may be included.

For interrupted restores and supported Undo actions, see [Backups](backups.md) and [Links, Undo, and file safety](safety.md). Cancellation is not a promise that all completed work was reversed.

<p align="center"><a href="../diagrams/guide-flows/troubleshooting/the-app-closes-or-an-action-stops-partway-throug.svg"><img src="../diagrams/guide-flows/troubleshooting/the-app-closes-or-an-action-stops-partway-throug.svg" width="480" alt="Reopen the app, check saved work and report repeat failures with steps to reproduce them."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/advanced.png" width="280" alt="The app closes or an action stops partway through — Find Share crash logs under Advanced"></p>
<p align="center"><em>v0.9.3 development build · Find Share crash logs under Advanced.</em></p>

## Skip an app update

Choose **Skip this version** on the update screen to stop reminders for it. The app can still offer later versions. To check for the skipped update yourself, go to **More > About > Check for updates**.

## Notifications

In v0.9.7, tapping a notification opens the page it’s about. If it concerns a setting, the app opens Settings and briefly highlights that setting.

# Troubleshooting sources and reading

Start with the action that failed and the message on that page. A source is the website or service used by an extension. One source may fail while another still works; this does not mean your library is lost.

## A source cannot load

Check your connection, then check whether the source's website is available. If an extension update is available, read its details before updating. Retry the failed action when the page offers it.

If it still fails, try another source or report the problem with the steps below.

The app temporarily avoids repeated calls to a recently failed source. This does not uninstall or permanently disable the extension. A retry can still fail if the underlying problem has not changed.

Source evaluation has a separate restriction for extensions associated with a detected crash during evaluation. A normal connection failure and an evaluation crash restriction are not the same thing. Follow the message on the evaluation page rather than repeatedly forcing the source to run.

<details>
<summary>Show screenshot · A source cannot load</summary>

<p align="center"><img src="../visual-guide/v0.8.24/for-you-failed-source.png" width="280" alt="A source cannot load — Check the message and retry the affected source"></p>
<p align="center"><em>v0.8.24 · Check the message and retry the affected source.</em></p>

</details>

## A cover is missing after removing an extension

In **Tracked manga groups**, a version from a missing source can show a custom cover or a copy the app already saved. The group can use another version's cover. If the Main source is no longer installed, another available version becomes Main if there is one. The original version stays in the group.

On other screens, Komikku FC may try the saved image address if it can reach the image without the extension. If no cover loads, the app shows a placeholder.

<details>
<summary>Show screenshot · A cover is missing after removing an extension</summary>

<p align="center"><img src="../visual-guide/v0.9.0/tracked-manga-groups.png" width="280" alt="A cover is missing after removing an extension — Group names and source counts remain visible without cover art"></p>
<p align="center"><em>v0.9.0 development build · Group names and source counts remain visible without cover art.</em></p>

</details>

## For You shows few or no manga

1. Open **Recommendation Settings > For You feed** and check enabled sources.
2. In **Your taste**, check recommendation languages, tag filters, and minimum chapter count.
3. Read each source row's message, then refresh For You after changing a setting.
4. If results are still missing, use **Check source** when offered, or open **Recommendation Settings > Troubleshooting** (v0.8.25; before that, [Source evaluation](source-evaluation.md)) to see the loading problem and its options.

<p align="center"><img src="../visual-guide/v0.8.24/for-you-feed-sources.png" width="260" alt="For You feed source list with enabled switches"></p>
<p align="center"><em>v0.8.24 · Check which sources are enabled under For You feed.</em></p>

A strong source-fit rating does not guarantee many visible recommendations. Fit describes the source's usefulness; shown results also depend on your manga filters and what the source returned.

An empty list does not prove the source has no manga. If its searches return no manga without an error, For You tries its Popular page, still using your filters. If manga return but none share a tag with your taste, **Show looser matches** under **For You feed** can show a few eligible ones instead of an empty row.

**Recommendation Settings > Troubleshooting** lists sources that failed to load, and any sources the automatic check is skipping on For You. See [Recommendations](recommendations.md), [Recommendation settings](recommendation-settings.md), and [Sources](sources.md) for the controls that affect this list.

In **Suggested for you**, clear a search that finds nothing before changing your settings. Also check dismissed suggestions, dislikes, content filters, languages, and repository availability.

## A For You source keeps failing

Tap **Try again** on one row or **Retry** on the failure card for all failed sources. If a row disappears after three failed retries, update the extension in **Browse > Extensions**, then refresh For You. You can still open the source in Browse. [See what the error messages mean](recommendations.md#when-a-source-fails).

<p align="center"><img src="../visual-guide/v0.8.24/for-you-failed-source.png" width="260" alt="Failed For You rows with Try again, Check source, Manage extension and Don't use in For You"></p>
<p align="center"><em>v0.8.24 · Check source and Don’t use in For You on a failed row.</em></p>

<img src="../diagrams/recommendations/failed-source.svg" width="460" alt="Read the failed row's hint and use Check source when offered. Keep a source that works for reading, manage a broken extension, or disable the source only in For You.">

A source that takes too long ends as an error row with **Try again**. The limit adapts to other sources in that refresh, between 30 seconds and 3 minutes. It can still time out on a slow connection; it is not an unlimited wait.

**Don't use in For You** affects recommendations only; it does not uninstall the extension. Turn the source back on under **For You feed**.

## A large download stops partway

An ordinary image or page-list failure does not automatically suppress every later download from that source. Check the failed chapter's message in the download queue and retry it when appropriate. A broken or incompatible extension can still hold back reading and downloading; it may need an update or replacement. See [Extensions](extensions.md).

<details>
<summary>Show screenshot · A large download stops partway</summary>

<p align="center"><img src="../visual-guide/v0.9.3-dev/more.png" width="280" alt="A large download stops partway — Check how many chapters remain in the download queue"></p>
<p align="center"><em>v0.9.3 development build · Check how many chapters remain in the download queue.</em></p>

</details>

## Preview or reader pages fail

In **Find best version**, tap **Retry** if a chapter list fails. If the comparison opens but the chapter does not load, tap **Retry loading chapter**. Choose **Back to versions** to check a different chapter or source.

<p align="center"><img src="../visual-guide/best-version-preview-comparison.png" width="260" alt="Best Version preview comparison"></p>
<p align="center"><em>From the v0.8.20-fix5 guide · Earlier page previews. To open a chapter now, use Compare chapters.</em></p>

If the chapter cannot load in the reader either, check the source or another linked version before retrying the preview.

If the chapter is unavailable, choose another chapter or version to compare.

If alternate-source switching cannot find the matching chapter, check the chapter list and its scanlator or release-group labels. Choose the appropriate chapter instead of assuming different sources number every chapter identically. See [Reading](reading.md) and [Compare versions](versions.md).

For downloaded-page text searches, check that the pages are still downloaded and process those pages again if old results no longer open. See [Search downloaded pages](ocr.md).

## The app closes or an action stops partway through

A recoverable source error may leave other results available, but not every crash can be caught. If the app closes, reopen it and inspect the current state before repeating a restore, migration, or bulk installation. Some work may already have completed.

| Interrupted action | Check before continuing |
| --- | --- |
| Reading | Current chapter and tracker progress. |
| Restore or migration | Which items returned or moved, and any reported failures. |
| Bulk installation | Which extensions actually installed. |
| App keeps closing | Record the app version and the steps that reproduce it. |

For a repeatable problem, include the app version from **More > About > Version**, the steps taken, the expected result, and what happened. A screenshot or crash log can help, but a crash report may not be available for every closure.

In v0.9.0, **Share crash logs** in Advanced settings and on the crash screen asks before collecting a report. Choose **Continue to share** to collect it. If collection succeeds, Android opens the share sheet. The report can include device, extension, source, and activity details, so check the receiving app before sharing. Choose **Cancel** to leave without collecting a report.

Check screenshots and logs before sharing: logs can contain source names and technical details, and screenshots can expose manga titles or account information. Name hiding does not anonymize everything. See [Sharing](sharing.md) and the repository's [issue tracker](https://github.com/FancyCorey/komikku-fc/issues).

For interrupted restores and supported Undo actions, see [Backups](backups.md) and [Links, Undo, and file safety](safety.md). Cancellation is not a promise that all completed work was reversed.

<details>
<summary>Show screenshot · The app closes or an action stops partway through</summary>

<p align="center"><img src="../visual-guide/v0.9.3-dev/advanced.png" width="280" alt="The app closes or an action stops partway through — Find Share crash logs under Advanced"></p>
<p align="center"><em>v0.9.3 development build · Find Share crash logs under Advanced.</em></p>

</details>

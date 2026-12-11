# Troubleshooting sources and reading

Start with the action that failed and the message on that page. A source is the website or service used by an extension. One source may fail while another still works; this does not mean your library is lost.

## A source cannot load

Check your connection and open the source's website. If the website opens but the app still shows an error, check **Browse > Extensions** for an update, then use **Retry** when the failing page offers it. If the error persists, try another source or [report the problem](#the-app-closes-or-an-action-stops-partway-through).

The app temporarily avoids repeated calls to a recently failed source. This does not uninstall or permanently disable the extension. A retry can still fail if the underlying problem has not changed.

Source evaluation has a separate restriction for extensions associated with a detected crash during evaluation. A normal connection failure and an evaluation crash restriction are not the same thing. Follow the message on the evaluation page rather than repeatedly forcing the source to run.

```mermaid
flowchart TD
  A["Check connection and source website"] --> B{"Does the website load?"}
  B -->|No| C["Wait or use another source"]
  B -->|Yes| D["Check the extension for an update"]
  D --> E["Retry the action in the app"]
```

<p align="center"><img src="../visual-guide/v0.9.3-dev/review-extensions.png" width="280" alt="Review the trust warning for an installed extension the app has not loaded."></p>
<p align="center"><em>v0.9.3 development build with sample data · Review the trust warning for an installed extension the app has not loaded.</em></p>

## A cover is missing after removing an extension

In **Tracked manga groups**, a version from a missing source can show a custom cover or a copy the app already saved. The group can use another version's cover. If the Main source is no longer installed, another available version becomes Main if there is one. The original version stays in the group.

On other screens, Komikku FC may try the saved image address if it can reach the image without the extension. If no cover loads, the app shows a placeholder.

Open **Library > Tracked manga groups** and check the group's versions. If you want to read from the missing source again, check **Browse > Extensions** for its extension.

```mermaid
flowchart TD
  A["Open Tracked manga groups"] --> B["Inspect the group's versions"]
  B --> C{"Another version is available?"}
  C -->|Yes| D["Open the available version"]
  C -->|No| E["Check Browse → Extensions"]
```

<p align="center"><img src="../visual-guide/v0.9.3-dev/group-list.png" width="280" alt="Tracked manga groups with a placeholder on one group"></p>
<p align="center"><em>v0.9.3 development build · Sample groups. The book icon shows what an unavailable cover looks like.</em></p>

## For You shows few or no manga

1. Open **Recommendation Settings > For You feed** and check enabled sources.
2. In **Your taste**, check recommendation languages, tag filters, and minimum chapter count.
3. Read each source row's message, then refresh For You after changing a setting.
4. If results are still missing, use **Check source** when offered, or open **Recommendation Settings > Troubleshooting** to see the loading problem and its options.

```mermaid
flowchart TD
  A["Check enabled sources and filters"] --> B["Refresh For You"]
  B --> C{"What does the row show?"}
  C -->|No matches| D["Review filters or try looser matches"]
  C -->|Load error| E["Use Check source if offered"]
```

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

An ordinary image or page-list failure does not automatically suppress every later download from that source. Open **More > Download queue**. If the queue is paused, tap **Resume**. If chapters failed, check their messages and use the source menu to retry failed chapters. A broken or incompatible extension can still hold back reading and downloading; it may need an update or replacement. See [Extensions](extensions.md).

```mermaid
flowchart TD
  A["More → Download queue"] --> B{"What stopped?"}
  B -->|Queue is paused| C["Resume"]
  B -->|Chapters failed| D["Read the error"]
  D --> E["Retry failed chapters from the source menu"]
```

<p align="center"><img src="../visual-guide/v0.9.3-dev/more.png" width="280" alt="More screen showing a paused Download queue with three chapters remaining"></p>
<p align="center"><em>v0.9.3 development build · Tap Download queue to check the paused chapters.</em></p>

## Preview or reader pages fail

In **Find best version**, tap **Retry** if a chapter list fails. If the comparison opens but the chapter does not load, tap **Retry loading chapter**. Choose **Back to versions** to check a different chapter or source.

If the reader also fails, try opening the chapter from **Browse > Sources**. If the chapter is unavailable there, compare a different chapter or version.

If alternate-source switching cannot find the matching chapter, check the chapter list and its scanlator or release-group labels. Choose the appropriate chapter instead of assuming different sources number every chapter identically. See [Reading](reading.md) and [Compare versions](versions.md).

For downloaded-page text searches, check that the pages are still downloaded and process those pages again if old results no longer open. See [Search downloaded pages](ocr.md).

```mermaid
flowchart TD
  A{"Where did loading fail?"} -->|Chapter list| B["Retry"]
  A -->|Pages| C{"Which screen?"}
  C -->|Comparison| D["Retry loading chapter"]
  C -->|Reader| E["Check source in Browse"]
  D -->|Still fails| F["Compare another chapter or version"]
  E -->|Still fails| F
```

<p align="center"><img src="../visual-guide/v0.8.25/reader-alternate-source-compare-versions.png" width="280" alt="If the reader cannot find an alternate source, use Compare versions to check other editions."></p>
<p align="center"><em>v0.8.25 development build · If the reader cannot find an alternate source, use Compare versions to check other editions.</em></p>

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

Check screenshots and logs before sharing: logs can contain source names and technical details, and screenshots can expose manga titles or account information. Name hiding does not anonymize everything. See [Sharing](sharing.md) and the repository's [issue tracker](https://github.com/FancyCorey/komikku-fc/issues).

For interrupted restores and supported Undo actions, see [Backups](backups.md) and [Links, Undo, and file safety](safety.md). Cancellation is not a promise that all completed work was reversed.

```mermaid
flowchart TD
  A["Reopen the app"] --> B["Check what already completed"]
  B --> C["Retry only the remaining work"]
  B --> D["If it repeats, record version and steps"]
  D --> E["Review diagnostics before sharing"]
```

<p align="center"><img src="../visual-guide/v0.9.3-dev/advanced.png" width="280" alt="The app closes or an action stops partway through — Find Share crash logs under Advanced"></p>
<p align="center"><em>v0.9.3 development build · Find Share crash logs under Advanced.</em></p>

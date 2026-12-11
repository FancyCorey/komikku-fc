# Komikku FC user guide

Use this guide for the main steps, then follow a feature link when you need more detail. The [visual guide](visual-guide/README.md) shows the main screens.

Jump to:

- **Set up:** [Get manga](#get-manga).
- **Discover:** [For You](#for-you), [recommendation settings](#recommendation-settings), [checking new sources against your taste](#checking-new-sources-against-your-taste-source-evaluation), [sources to try](#sources-to-try).
- **Rate and track:** [manga preferences](#manga-preferences), [local tracking](#local-tracking), [other versions and Best Version](#find-other-versions-and-best-version).
- **Read:** [reader controls](#reader-controls), [OCR search](#ocr-search-for-downloads).
- **Manage and recover:** [name hiding and Action History](#name-hiding-and-action-history), [exports](#export-and-cleanup), [backups](#backup-and-restore), [extensions](#extension-operations), [troubleshooting](#privacy-and-troubleshooting).

## Get manga

At the end of setup, tap **Finish and show me how** to open **How to get manga**. In an empty library, tap **How to get manga** on the **Get started** card. You can open it again any time from **More** or from **Settings > Browse**.

1. Tap **Open extension stores** and add a store you trust. Tap **Add** and paste its address, or use **Add repository** on the store’s website.
2. Tap **Open Extensions** to go to **Browse > Extensions**, then install an extension from that store. Follow any Android prompts.
3. Open **Browse > Sources**, choose a source, and add a manga to your library.

You supply your own extension store or read files from **Local**. See [Managing extensions](feature-guides/extensions.md) for installation and trust.

```mermaid
flowchart TD
    A["Open How to get manga"] --> B["Add a store you trust"]
    B --> C["Install an extension"]
    C --> D["Browse its source"]
    D --> E["Add a manga to Library"]
```

<p align="center"><img src="visual-guide/v0.9.3-dev/setup-entry.png" width="280" alt="Get manga — Open the setup guide for adding a source"></p>
<p align="center"><em>v0.9.3 development build · Open the setup guide for adding a source.</em></p>

## For You

1. Open **Browse**.
2. Select the **For You** tab.
3. Recommendations appear in rows by source, with their strongest matching tags. You can use the rows already shown while others load.
4. Select a manga card to open its details, or select the arrow at the end of a row to see more results from that source.
5. Use refresh after changing ratings, filters, source order, or discovery settings.

![A For You refresh uses saved choices and recent reading, searches sources, filters results, and remembers what appeared.](diagrams/how-kmk-works/recommendations.svg)

<p align="center"><img src="visual-guide/for-you-evaluation-mode.png" width="260" alt="For You with personalized manga rows, matching tags, and hidden source names"></p>

*For You with name hiding on. The recommendations stay visible while source names are hidden.*

What affects the results:

- **Your filters:** language, blocked genres and tags, source choices, and exclusions apply before a manga is shown.
- **Minimum chapters:** For You starts by checking the first eight cards in each row for unknown counts. With data saving on, it checks up to 20 titles and skips extra checks as you scroll. Titles below your minimum are removed as their counts come in.
- **Variety:** personalized matches remain the majority when enough are available. A smaller selection from each source's recent catalogue can add variety, but must pass the same filters.
- **Repeat display:** untouched cards you have seen repeatedly can move lower, not disappear. Library manga and rated or tracked manga are not lowered by this rule.

See [Recommendation settings](feature-guides/recommendation-settings.md) to change these choices and how long repeat display is remembered.

If a source fails, you can still open the results that loaded. Tap **Retry** on the failure card to retry the failed sources together. For one source, use **Try again** on its row.

A row labelled as looser matches shows a few manga that do not share a tag with your taste. See [Recommendations](feature-guides/recommendations.md#how-a-refresh-finds-manga).

Use **Focus** at the top of For You to narrow the page to a few tags for now: tap a tag once to include it, again to exclude it, and once more to clear it.

### Top Picks and bulk actions

1. Open **Top Picks** from For You to review the strongest combined matches.
2. Use a manga card's selection action to enter selection mode, then select additional cards to include them. On a touch screen, the selection action may be a press-and-hold gesture.
3. Apply Love, Like, or Dislike from the selection bar. Open **More** for Not interested or Clear rating. With one card selected, version comparison and Open are also available.
4. Read the completion message before leaving selection mode. Supported local changes also appear in Action History.

```mermaid
flowchart TD
    A["Open Top Picks"] --> B["Select manga cards"]
    B --> C["Apply a rating or open More"]
    C --> D["Check the result message"]
```

<p align="center"><img src="visual-guide/top-picks-preference-actions.png" width="280" alt="Top Picks and bulk actions — Choose an action for the selected recommendations"></p>
<p align="center"><em>From the v0.8.20-fix5 guide · Choose an action for the selected recommendations.</em></p>

### Recommendation bundles

1. From the For You overflow menu, choose **Export Top Picks** to create a versioned recommendation bundle through Android's document picker. Source-row and rated-collection export actions create the same bundle format for their current list.
2. To import one, open **Settings > Data and storage > Import recommendation bundle** and choose the JSON file.
3. Review resolved, missing-source, ambiguous, unsupported, and already-in-library entries on the import screen.
4. Select the ready entries you want, then confirm the separate library-add action.

Opening a bundle never adds manga automatically. Invalid structure and unresolved sources remain visible instead of being guessed.

```mermaid
flowchart TD
    A["Export a recommendation list"] --> B["Open the bundle to import"]
    B --> C["Review entry matches"]
    C --> D["Select ready entries"]
    D --> E["Confirm Add to library"]
```

<p align="center"><img src="visual-guide/recommendation-bundle-export.png" width="280" alt="Recommendation bundles — Open the export menu in For You"></p>
<p align="center"><em>From the v0.8.20-fix5 guide · Open the export menu in For You.</em></p>

### Group recommendations

1. Open a Loved, Liked, Disliked, or linked-version collection.
2. Open an item's menu and choose its recommendation action, or select a confirmed group and choose **See group recommendations**.
3. Review the progressive source rows. A row can time out or fail without removing results from another source.
4. Open a source row to continue beyond its configured initial preview.

```mermaid
flowchart TD
    A["Open a confirmed group"] --> B["See group recommendations"]
    B --> C["Review rows as they load"]
    C --> D["Open a row for more results"]
```

<p align="center"><img src="visual-guide/group-recommendations.png" width="280" alt="Group recommendations — Compare recommendations for the group"></p>
<p align="center"><em>From the v0.8.20-fix5 guide · Compare recommendations for the group.</em></p>

## Recommendation settings

1. From For You, select the settings icon, or open **Settings > Recommendation Settings**.
2. Choose an entry: **Your taste**, **For You feed**, **Focus modes**, **Find new sources**, **Check new sources against your taste**, **Speed and data**, **Groups and ratings**, or **Troubleshooting**. Each row shows its current value.
3. Change a setting with the switches, choices, and dialogs used elsewhere in Komikku.
4. Return to For You and refresh when asked to reload recommendations.

On a wider screen, the list of entries stays beside the page you opened.

![Open Recommendation Settings, choose a feature, and open its settings page.](diagrams/recommendation-settings/navigation.svg)

<p align="center"><img src="visual-guide/v0.8.24/recommendation-settings.png" width="260" alt="Recommendation Settings first page with one entry per feature"></p>

*The first page lists one entry per feature, each with its current value.*

You can configure:

- Source order and languages.
- Blocked genres and tags, and recent reading.
- Minimum chapters and result limits.
- Looser matches and data saving.
- An automatic source check on a schedule you choose.
- The share of recent-catalogue results.
- How long visible cards keep their position.
- Evaluation, matching, quality checks, cache, and diagnostics.
- Search for individual settings by name.
- Review taste diagnostics, rating-derived tag suggestions, source-quality history, and explicit recovery actions.

Number settings are checked before use so an invalid saved value does not create an unlimited search or result list.

<p align="center"><img src="visual-guide/v0.8.24/speed-and-data.png" width="260" alt="Speed and data with Use less data on recommendations"></p>

*Speed and data: data saving, result limits, and discovery history.*

## Manga preferences

For chapter progress and reading status, see [Local tracking](feature-guides/local-tracking.md).

See [Ratings and linked versions](feature-guides/ratings.md) to manage your choices and undo supported changes.

1. Open a manga.
2. Use the preference action to choose **Love**, **Like**, **Dislike**, or **Not interested**.
3. The main preference button changes to show your choice. Choosing Love, Like, or Dislike while Not interested is active replaces Not interested in one saved change.
4. Use **Clear rating** or **Undo not interested** to return to neutral.
5. Open the corresponding Loved, Liked, Disliked, or Not interested collection from the heart icon in For You to review those entries.

Open **History** and tap the clock to [undo supported changes](feature-guides/reading.md#action-history), including bulk For You ratings.

Action History keeps a limited record in memory, not a permanent backup. Undo is available only while its entry remains, and can refuse to overwrite a newer choice.

![Save a preference for a manga and revisit it to change or clear the rating.](diagrams/how-kmk-works/ratings.svg)

<p align="center"><img src="visual-guide/v0.8.24/manga-page.png" width="280" alt="Manga preferences — Look for the current rating below the cover"></p>
<p align="center"><em>v0.8.24 · Look for the current rating below the cover.</em></p>

## Local tracking

1. Open a manga and select **Trackers**.
2. In **Local tracking**, select the status, chapter, score, or date to change it. The chapter picker supports scrolling and direct entry, including zero and decimal chapter numbers.
3. Open or refresh a manga to apply its saved local progress to its available chapters.
4. To keep confirmed copies from other sources caught up, enable **Share progress across a group** in **Settings > Tracking**. Select the local tracker title to open **Confirmed sources** and turn **Keep reading progress in sync** off for a version you want to keep separate.

To add this manga to a group you already have, choose **Track on other sources** and tap **Add here** beside the matching group. To add more versions, select them from the results and tap the button that says how many sources you’ll track. See [Join a group with Add here](feature-guides/local-tracking.md#join-a-group-with-add-here).

For example, progress at chapter 15 can mark available chapters through the matching point read on another participating version. A confirmed chapter match takes priority; otherwise the app uses the highest available number at or below 15. This does not download pages, make later chapters unread, or send an outside tracker update. If you mark an earlier chapter unread but leave saved progress farther ahead, loading or refreshing can mark it read again. See [Local tracking](feature-guides/local-tracking.md) for matching limits and separate external-tracker settings.

![Open or refresh a version that shares progress. Use the confirmed chapter match when available, or the highest available number at or below saved progress.](diagrams/local-tracking/chapter-match.svg)

<p align="center"><img src="visual-guide/v0.9.3-dev/local-progress.png" width="280" alt="Local tracking — Open Your progress to update the chapter or reading status"></p>
<p align="center"><em>v0.9.3 development build · sample data · Open Your progress to update the chapter or reading status.</em></p>

## Checking new sources against your taste (Source evaluation)

Komikku samples manga from extensions you haven’t installed yet. To check For You searches on sources with saved results, use **Recommendation Settings > Your taste > Source match**.

1. Open **Recommendation Settings** and select **Check new sources against your taste**, or choose it from the For You menu.
2. For one batch, choose a size under **Sources to check at once** and tap **Check N sources**. For all remaining eligible sources, use **Run all eligible sources** when available. See [Start a check](feature-guides/source-evaluation.md#before-starting-a-check) for filters, installer setup, and cleanup.
3. Review the results and any cleanup warnings. After a single batch, use **Continue next batch** if more sources are waiting.

![Check one batch or run all eligible sources. After a single batch, continue if sources remain.](diagrams/source-evaluation/overview.svg)

In **Find new sources**, use **Refresh suggestions** to recheck eligible saved results. To repeat For You search checks on a schedule, turn on **Check sources automatically**. The scheduled check runs only on installed sources with eligible saved evaluations.

<p align="center"><img src="visual-guide/v0.8.24/source-evaluation.png" width="260" alt="v0.8.24 Source evaluation screen with the older Start evaluation button disabled and an extension-list warning"></p>

*v0.8.24 · This earlier screen shows the extension-list warning and the disabled Start evaluation button. In v0.9.0, Check N sources starts a batch, and Installer and cleanup is under Find new sources.*

Source evaluation samples how well a source fits your preferences and separately checks recommendation searches. It is not a complete catalogue inspection or a security guarantee. Copied diagnostics show short error categories and counts, but can include source and extension names when name hiding is off. Review the text before sharing it. See [Source evaluation](feature-guides/source-evaluation.md) for sorting, resets, the automatic check, and recovery actions.

## Sources to try

See [Sources to try and source priority](feature-guides/sources.md) for suggestion, filtering, and installation handoff states.

```mermaid
flowchart TD
    A["Open Suggested for you"] --> B["Review a source suggestion"]
    B --> C["Choose Install"]
    C --> D["Check the install result"]
```

<p align="center"><img src="visual-guide/sources-to-try-evaluation-mode.png" width="260" alt="Sources to try with ranked suggestions and hidden source names"></p>

*Sort source suggestions by fit, name, or language before choosing an installation action.*

1. Open **Recommendation Settings > Find new sources** and select **Suggested for you**.
2. Review compatible non-installed source suggestions based on your taste and source evaluations.
3. Choose a suggestion to install its extension using your selected installation method. Follow any prompts and check whether installation succeeded.
4. Return to evaluation or For You after installation if the new source needs assessment.

If the installed-source list or a network response is unavailable, the app shows an unavailable or failed state. The screen does not invent results when real source information is missing.

## Find other versions and Best Version

To find matching versions and share a rating, choose **Share rating with other sources** from the manga’s rating menu.

See [Finding and comparing manga versions](feature-guides/versions.md) for search, linking, comparison, and migration handoff.

<p align="center"><img src="visual-guide/linked-versions-evaluation-mode.png" width="260" alt="Matching manga versions grouped under hidden source names"></p>

*Linked versions in a rated collection.*

1. Open the manga’s three-dot menu and choose **Find Best Version**.
2. Check the versions found on other sources. Keep the ones that are the same manga.
3. Choose chapters that cover the same part of the story.
4. Compare the page samples, or tap **Preview chapter** to inspect the selected chapter. Press **Back** to return to the comparison. Chapter previews leave your reading progress unchanged.
5. Choose **Keep current version**, or choose **Select as best version** to review **Copy** and **Migrate**.

<p align="center"><img src="visual-guide/best-version-chapter-selection.png" width="300" alt="Best Version chapter selection with hidden source names"></p>
<p align="center"><em>Choose comparable chapter samples.</em></p>

<p align="center"><img src="visual-guide/best-version-preview-comparison.png" width="300" alt="Best Version page previews with hidden source names"></p>
<p align="center"><em>Compare page previews from the selected chapters.</em></p>

Viewing the comparison leaves your library entry in place. Select another version and confirm **Copy** or **Migrate** to apply the chosen steps. The confirmed link is saved before those steps run.

![After you confirm Copy or Migrate, Komikku FC saves the link and applies the selected steps. If a step fails, review the result before retrying.](diagrams/versions/migration-result.svg)

The comparison above shows the earlier layout, before the **Preview chapter** button.

If you cancel a search, or one source fails, versions you already accepted remain selected. Migration shows which steps succeeded and which failed. It does not claim to reverse changes that already finished or happened outside the app.

## Reader controls

See [Reading schedule, completion, and chapter navigation](feature-guides/reading.md) for schedule checks, completion prompts, linked-version ratings, and Jump to last read.

![When a series uses a reader preset, it applies before the first page. Closing the reader restores your usual settings.](diagrams/reading/reader-preset.svg)

<p align="center"><img src="visual-guide/v0.9.3-dev/reader-layout.png" width="280" alt="Reader controls — Choose how the reader displays pages"></p>
<p align="center"><em>v0.9.3 development build · Choose how the reader displays pages.</em></p>

### Switch between sources

Open the reader's alternate-source chooser and select another source offering the same manga. Review the suggested chapter and the translation-group name when available, then open your choice. The chooser starts with the first chapter sharing your current chapter number; without an exact match, it suggests the closest available number, favoring the lower number in a tie.

While that reading pair is active, **Choose another source** lets you choose a chapter from the other source in either direction. Returning to the source you started from does not end the pair. If the pair is unavailable after the session ends, open the alternate-source chooser again. Switching does not add manga to your library or bypass reading-time restrictions. See [Switch between sources](feature-guides/reading.md#switch-between-sources) for the complete steps.

```mermaid
flowchart TD
    A["Open alternate sources"] --> B["Choose a matching manga"]
    B --> C["Review the suggested chapter"]
    C --> D["Open the chapter"]
    D --> E["Use Choose another source to switch again"]
```

<p align="center"><img src="visual-guide/reading-schedule.png" width="260" alt="Reading schedule with recurring time windows"></p>
<p align="center"><em>Choose recurring reading windows.</em></p>

<p align="center"><img src="visual-guide/reader-completion-preference.png" width="260" alt="Reader completion prompt with all four manga preferences"></p>
<p align="center"><em>Choose a preference after completing the latest chapter.</em></p>

### Jump to last read

1. Open a manga with chapter progress.
2. Select **Jump to last read** in the manga toolbar.
3. The chapter list scrolls to the resolved last-read position without changing read state.

The action is unavailable when no valid read position exists.

```mermaid
flowchart TD
    A["Open a manga with progress"] --> B["Tap Jump to last read"]
    B --> C["Chapter list scrolls to that position"]
```

<p align="center"><img src="visual-guide/v0.9.3-dev/jump-to-last-read.png" width="300" alt="Jump to last read — Tap the clock with the arrow beside Filter"></p>
<p align="center"><em>v0.9.3 development build · sample data · Tap the clock with the arrow beside Filter.</em></p>

### Reading schedule

1. Open **Settings**, then **Reader**.
2. Configure the optional reading schedule, mode, weekdays, and time windows.
3. The reader evaluates the local schedule when it opens and when it returns to the foreground.

In v0.8.25 the reader's schedule dialog also has an **Enable reading schedule** switch, so you can turn it on without leaving the manga.

The schedule is off by default. If you open the reader during a restricted time, reading is blocked immediately. If the restriction begins while you are reading, the visible grace message explains whether you may finish the current chapter. Switching chapters cannot bypass the restriction.

```mermaid
flowchart TD
    A["Set reading windows"] --> B["Reader opens or resumes"]
    B --> C{"Reading allowed now?"}
    C -->|Yes| D["Continue reading"]
    C -->|No| E["Follow the restriction message"]
```

<p align="center"><img src="visual-guide/v0.8.25/reader-schedule-enable-switch.png" width="280" alt="Reading schedule — Add a time window for reading"></p>
<p align="center"><em>v0.8.25 development build · Add a time window for reading.</em></p>

### Completion rating

Enable **Ask for a rating after finishing** under **Recommendation Settings > Groups and ratings** for an offer when you leave after reaching the end of the latest chapter. Already-rated manga do not trigger it; reading that chapter again can still qualify if the manga remains unrated. Choose a rating or skip the prompt. **Ask about other sources** controls the later offer to rate other versions; dismissing that offer keeps the rating you already saved.

![Finish the latest chapter in an eligible session and leave the reader. Save or skip the rating, then choose whether to search other versions if asked.](diagrams/how-kmk-works/completion.svg)

<p align="center"><img src="visual-guide/reader-linked-version-follow-up.png" width="260" alt="Reader follow-up for applying the preference to matching versions"></p>
<p align="center"><em>Reader follow-up for applying the preference to matching versions.</em></p>

## About and the original Komikku

In v0.8.25, **More > About** has two sections. **Komikku FC** has **What's new in Komikku FC** (a few highlights first, then the full notes for each version), What's coming, the Komikku FC privacy notes, licenses and this repository. **Original Komikku** has **What's new in Komikku**, the original project's release notes, fetched from GitHub, Help translate, Komikku's privacy policy (written for the original app), Sponsor, the website, Discord and GitHub. The Sponsor item reads **Sponsor the original developer**.

```mermaid
flowchart TD
    A["More, then About"] --> B["Komikku FC release notes"]
    A --> C["Original Komikku release notes"]
```

<p align="center"><img src="visual-guide/v0.8.25/about-komikku-fc.png" width="260" alt="About page, Komikku FC section"></p>
<p align="center"><em>About: the Komikku FC section.</em></p>

<p align="center"><img src="visual-guide/v0.8.25/about-original-komikku.png" width="260" alt="About page, Original Komikku section"></p>
<p align="center"><em>About: the Original Komikku section.</em></p>

<p align="center"><img src="visual-guide/v0.8.25/whats-new-cards.png" width="260" alt="What’s new in Komikku FC with a few highlights first, then one card per version"></p>
<p align="center"><em>What’s new in Komikku FC: highlights, then one card per version.</em></p>

<p align="center"><img src="visual-guide/v0.8.25/original-komikku-whats-new.png" width="260" alt="Original Komikku release notes as cards"></p>
<p align="center"><em>Original Komikku's release notes.</em></p>

## Name hiding and Action History

See [Name hiding and exports](feature-guides/sharing.md) for presentation privacy and [Ratings and linked versions](feature-guides/ratings.md) for reversible actions.

Name hiding (**Settings > Advanced > Developer tools > Hide source names and related labels**) replaces supported source names and other labels with neutral text. It does not change saved data, actions, source requests, or network behavior. Download queue headings use neutral source labels too. Chapter titles and artwork remain visible. Review the whole screenshot before sharing it.

```mermaid
flowchart TD
    A["Open Action History"] --> B{"Undo available?"}
    B -->|Yes| C["Tap Undo and check the result"]
    B -->|No| D["Keep the current choice"]
```

<p align="center"><img src="visual-guide/browse-evaluation-mode.png" width="260" alt="Browse with source names replaced by name hiding"></p>

*Browse keeps its normal layout and navigation while name hiding replaces source names.*

Open **Action History** to review supported reversible actions. If the same value changed again after the original action, the app refuses to undo it instead of overwriting newer data. Some outside actions, such as updates sent to a tracking service, can be listed but cannot be reversed locally.

<p align="center"><img src="visual-guide/action-history-undo.png" width="360" alt="Action History with a completed local preference change and its Undo action"></p>
<p align="center"><em>Action History with a completed local preference change and its Undo action.</em></p>

## Export and cleanup

See [Name hiding and exports](feature-guides/sharing.md) for chooser, cancellation, success, and exact-file cleanup states.

Extension, recommendation, and library exports use Android's document picker. Choose where to save the file there. Public builds keep successful exports.

If an export is incomplete, fails, or is cancelled, the app can offer **Keep** or **Remove** for the file it identified. Remove affects only that file; it does not scan other storage. A failed removal leaves the file in place. Cancelling an export does not by itself remove an already-created file.

![Remove targets the identified incomplete file. If removal fails, the file stays in place.](diagrams/safety/remove-file.svg)

<p align="center"><img src="visual-guide/v0.9.3-dev/incomplete-export.png" width="280" alt="Remove incomplete export file with Keep and Remove buttons"></p>
<p align="center"><em>v0.9.3 development build · sample data · Keep or remove just the incomplete file.</em></p>

## OCR search for downloads

See [Searching downloaded pages with OCR](feature-guides/ocr.md) for indexing, cancellation, search, and cleanup.

1. Open **More > Search text in downloads**.
2. Choose a page limit and tap **Make downloads searchable**. To scan again, open **More options > Manage searchable text**.
3. Follow progress on the screen or in the notification. Tap **Cancel indexing** to stop.
4. Search the recognized text and select a result to return to its manga, chapter, and page context.
5. Use the result menu or index controls to clear one chapter, one manga, failed rows, old-version rows, or the entire index.

![Search for words and select a result to open its saved chapter and page. If the page is unavailable, check your downloads before scanning again.](diagrams/ocr/search-result.svg)

Recognition runs on the device. The extracted text stays on the device, is excluded from backup and sync, and can be removed without deleting downloaded pages. It works best with Latin-script text; stylized or non-Latin pages may produce incomplete results.

<p align="center"><img src="visual-guide/ocr-search-downloads.png" width="260" alt="Search text in downloads with a summary of searchable pages and its controls"></p>
<p align="center"><em>The earlier OCR Search Downloads layout. Open Manage searchable text for these controls in v0.9.0.</em></p>

## Backup and restore

See [Backup and restore](feature-guides/backups.md) for choosing what to save, protecting your file, and checking partial restore results.

Backups can include ratings, recommendation choices, linked and preferred versions, source-quality information, and Local Tracking. Source evaluation results and run history are not included.

Choose the data you need:

- **Ratings, tags and manga groups** and **Local tracking** are separate choices. Include both to save linked reading progress.
- **App settings** saves recommendation controls stored as preferences.
- **Sensitive settings** can include tracker sign-in details. This option is off by default; protect any backup that includes it.

A partial restore reports what could not be restored instead of calling the entire operation successful.

OCR text is excluded from backup because it can be regenerated from local downloads. Action History also cannot roll back changes made by outside services or installed packages.

![On restore, Komikku FC can use the saved preferred version when the current choice is missing or older.](diagrams/backups/preferred-version.svg)

<p align="center"><img src="visual-guide/backup-and-restore.png" width="260" alt="Data and storage settings with backup, restore, scheduling, and privacy guidance"></p>
<p align="center"><em>Data and storage settings with backup, restore, scheduling, and privacy guidance.</em></p>

## Extension operations

See [Extension management](feature-guides/extensions.md) for isolation, consent, installation, removal, export, and cleanup.

Choose the ordinary installer under **Settings > Advanced > Extensions > Extension installer**. Available methods depend on your build; private installation is not offered in public builds. Android prompts depend on the method and permissions. Source evaluation has a separate installer choice for its checks. A failing extension does not necessarily affect unrelated sources, but a source failure is not a guarantee that every crash will be contained. Extension export uses Android's document picker and acts only on extensions you select. Cleanup is limited to the document created by that export.

![Choose an extension action, review its confirmation, and check the outcome.](diagrams/extensions/action-result.svg)

<p align="center"><img src="visual-guide/extension-export-confirmation.png" width="260" alt="Extension export confirmation explaining the executable package boundary"></p>
<p align="center"><em>Extension export confirmation explaining the executable package boundary.</em></p>

## Privacy and troubleshooting

- Turn on name hiding before sharing screenshots that would otherwise show source names.
- Review screenshots for title preferences, account state, reader pages, notifications, status bars, and document paths.
- Review a diagnostic summary before publishing it; do not publish raw errors or logs.
- A source-specific error should be retried or reassessed independently; it should not require clearing app data.
- Backup and restore protect supported local app data, but they are not a substitute for reversing tracker writes, extension installation, or other external effects.

```mermaid
flowchart TD
    A["Before sharing"] --> B["Enable name hiding"]
    B --> C["Inspect the whole image or file"]
    C --> D["Share only after review"]
```

<p align="center"><img src="visual-guide/v0.8.24/hide-names-setting.png" width="280" alt="Privacy and troubleshooting — Check which names are hidden before sharing"></p>
<p align="center"><em>v0.8.24 · Check which names are hidden before sharing.</em></p>

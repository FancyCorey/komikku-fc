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

<p align="center"><a href="diagrams/guide-flows/user-guide/get-manga.svg"><img src="diagrams/guide-flows/user-guide/get-manga.svg" width="275" alt="Diagram for Get manga"></a></p>

<p align="center"><img src="visual-guide/v0.9.3-dev/setup-entry.png" width="280" alt="Get manga — Open the setup guide for adding a source"></p>
<p align="center"><em>v0.9.3 development build · Open the setup guide for adding a source.</em></p>

## For You

1. Open **Browse**.
2. Select the **For You** tab.
3. Recommendations appear in rows by source, with their strongest matching tags. You can use the rows already shown while others load.
4. Select a manga card to open its details, or select the arrow at the end of a row to see more results from that source.
5. Use refresh after changing ratings, filters, source order, or discovery settings.

<p align="center"><a href="diagrams/how-kmk-works/recommendations.svg"><img src="diagrams/how-kmk-works/recommendations.svg" width="230" alt="A For You refresh uses saved choices and recent reading, searches sources, filters results, and remembers what appeared."></a></p>

<p align="center"><img src="visual-guide/for-you-evaluation-mode.png" width="260" alt="For You with personalized manga rows, matching tags, and hidden source names"></p>

*From the v0.8.20-fix5 guide · For You with source names hidden.*

What affects the results:

- **Your filters:** language, blocked genres and tags, source choices, and exclusions apply before a manga is shown.
- **Minimum chapters:** For You starts by checking the first eight cards in each row for unknown counts. With data saving on, it checks up to 20 titles and skips extra checks as you scroll. Titles below your minimum are removed as their counts come in.
- **Variety:** personalized matches remain the majority when enough are available. A smaller selection from each source's recent catalogue can add variety, but must pass the same filters.
- **Repeat display:** untouched cards you have seen repeatedly can move lower. In the Fix 1 preview, cards you pass four times rest for a while. Library manga and rated or tracked manga are not affected by this rule.

See [Recommendation settings](feature-guides/recommendation-settings.md) to change these choices and how long repeat display is remembered.

If a source fails, you can still open the results that loaded. Tap **Retry** on the failure card to retry the failed sources together. For one source, use **Try again** on its row.

A row labelled as looser matches shows a few manga that do not share a tag with your taste. See [Recommendations](feature-guides/recommendations.md#how-a-refresh-finds-manga).

Use **Focus** at the top of For You to narrow the page to a few tags for now: tap a tag once to include it, again to exclude it, and once more to clear it.

### Top Picks and bulk actions

1. Open **Top Picks** from For You to review the strongest combined matches.
2. Use a manga card's selection action to enter selection mode, then select additional cards to include them. On a touch screen, the selection action may be a press-and-hold gesture.
3. Tap **Rate** and choose Love, Like, Dislike, or Not interested. Tap **Track locally** to track the selection. With one card selected, you can also open the manga or compare versions.
4. Read the completion message before leaving selection mode. Supported local changes also appear in Action History.

<p align="center"><a href="diagrams/guide-flows/user-guide/top-picks-and-bulk-actions.svg"><img src="diagrams/guide-flows/user-guide/top-picks-and-bulk-actions.svg" width="278" alt="Diagram for Top Picks and bulk actions"></a></p>

<p align="center"><img src="visual-guide/top-picks-preference-actions.png" width="280" alt="Top Picks and bulk actions — Choose an action for the selected recommendations"></p>
<p align="center"><em>From the v0.8.20-fix5 guide · Choose an action for the selected recommendations.</em></p>

### Recommendation bundles

1. From the For You overflow menu, choose **Export Top Picks** to create a versioned recommendation bundle through Android's document picker. Source-row and rated-collection export actions create the same bundle format for their current list.
2. To import one, open **Settings > Data and storage > Import recommendation bundle** and choose the JSON file.
3. Review resolved, missing-source, ambiguous, unsupported, and already-in-library entries on the import screen.
4. Select the ready entries you want, then confirm the separate library-add action.

Opening a bundle never adds manga automatically. Invalid structure and unresolved sources remain visible instead of being guessed.

<p align="center"><a href="diagrams/guide-flows/user-guide/recommendation-bundles.svg"><img src="diagrams/guide-flows/user-guide/recommendation-bundles.svg" width="257" alt="Diagram for Recommendation bundles"></a></p>

<p align="center"><img src="visual-guide/recommendation-bundle-export.png" width="280" alt="Recommendation bundles — Open the export menu in For You"></p>
<p align="center"><em>From the v0.8.20-fix5 guide · Open the export menu in For You.</em></p>

### Group recommendations

1. Open a Loved, Liked, Disliked, or linked-version collection.
2. Open an item's menu and choose its recommendation action, or select a confirmed group and choose **See group recommendations**.
3. Review the progressive source rows. A row can time out or fail without removing results from another source.
4. Open a source row to continue beyond its configured initial preview.

<p align="center"><a href="diagrams/guide-flows/user-guide/group-recommendations.svg"><img src="diagrams/guide-flows/user-guide/group-recommendations.svg" width="274" alt="Diagram for Group recommendations"></a></p>

<p align="center"><img src="visual-guide/group-recommendations.png" width="280" alt="Group recommendations — Compare recommendations for the group"></p>
<p align="center"><em>From the v0.8.20-fix5 guide · Compare recommendations for the group.</em></p>

## Recommendation settings

1. From For You, select the settings icon, or open **Settings > Recommendations**.
2. Choose **Your taste**, **For You feed**, **Focus modes**, **Find new sources**, **Automatic checks**, **Speed and data**, **Groups and ratings**, or **Troubleshooting**. Each row shows its current value.
3. Change a setting with the switches, choices, and dialogs used elsewhere in Komikku.
4. Return to For You and refresh when asked to reload recommendations.

On a wider screen, the list of entries stays beside the page you opened.

<p align="center"><a href="diagrams/recommendation-settings/navigation.svg"><img src="diagrams/recommendation-settings/navigation.svg" width="259" alt="Open For You settings, choose a feature, and open its settings page."></a></p>

<p align="center"><img src="visual-guide/v0.8.24/recommendation-settings.png" width="260" alt="Recommendation Settings first page with one entry per feature"></p>

*v0.8.24 · The first page lists recommendation settings and their current values.*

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

*v0.8.24 · Speed and data shows data saving, result limits, and discovery history.*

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

<p align="center"><a href="diagrams/how-kmk-works/ratings.svg"><img src="diagrams/how-kmk-works/ratings.svg" width="271" alt="Save a preference for a manga and revisit it to change or clear the rating."></a></p>

<p align="center"><img src="visual-guide/v0.8.24/manga-page.png" width="280" alt="Manga preferences — Look for the current rating below the cover"></p>
<p align="center"><em>v0.8.24 · Look for the current rating below the cover.</em></p>

## Local tracking

To keep progress on your device, follow the steps below. To share it with [MangaBaka or Comick](feature-guides/local-tracking.md#sign-in-to-mangabaka-or-comick), sign in under **Settings > Tracking** and link the manga.

1. Open a manga, then tap **Tracking** or the tracker count below its title.
2. Under **Your progress**, select the status, chapter, score, or date to change it. The chapter picker supports scrolling and direct entry, including zero and decimal chapter numbers.
3. Open or refresh a manga to apply its saved local progress to its available chapters.
4. To keep confirmed copies from other sources caught up, enable **Share progress across a group** in **Settings > Tracking**. Tap **Your progress** to open **Confirmed sources** and turn **Keep reading progress in sync** off for a version you want to keep separate.

To add this manga to a group you already have, choose **Track on other sources** and tap **Add here** beside the matching group. To add more versions, select them from the results and tap the button that says how many sources you’ll track. See [Join a group with Add here](feature-guides/local-tracking.md#join-a-group-with-add-here).

For example, progress at chapter 15 can mark available chapters through the matching point read on another participating version. A confirmed chapter match takes priority; otherwise the app uses the highest available number at or below 15. This does not download pages, make later chapters unread, or send an outside tracker update. If you mark an earlier chapter unread but leave saved progress farther ahead, loading or refreshing can mark it read again. See [Local tracking](feature-guides/local-tracking.md) for matching limits and separate external-tracker settings.

<p align="center"><a href="diagrams/local-tracking/chapter-match.svg"><img src="diagrams/local-tracking/chapter-match.svg" width="472" alt="Open or refresh a version that shares progress. Use the confirmed chapter match when available, or the highest available number at or below saved progress."></a></p>

<p align="center"><img src="visual-guide/v0.9.3-dev/local-progress.png" width="280" alt="Local tracking — Open Your progress to update the chapter or reading status"></p>
<p align="center"><em>v0.9.3 development build · sample data · Open Your progress to update the chapter or reading status.</em></p>

## Checking new sources against your taste (Source evaluation)

Komikku samples manga from extensions you haven’t installed yet. To check For You searches on sources with saved results, use **Settings > Recommendations > Your taste > Source match**.

1. Open **Settings > Recommendations > Find new sources > Check new sources against your taste**, or choose **Check new sources against your taste** from the For You menu.
2. For one batch, choose a size under **Sources to check at once** and tap **Check N sources**. For all remaining eligible sources, use **Run all eligible sources** when available. See [Start a check](feature-guides/source-evaluation.md#before-starting-a-check) for filters, installer setup, and cleanup.
3. Review the results and any cleanup warnings. After a single batch, use **Continue next batch** if more sources are waiting.

<p align="center"><a href="diagrams/source-evaluation/overview.svg"><img src="diagrams/source-evaluation/overview.svg" width="314" alt="Check one batch or run all eligible sources. After a single batch, continue if sources remain."></a></p>

In **Find new sources**, use **Refresh suggestions** to recheck eligible saved results. To schedule For You search checks on installed sources with eligible saved evaluations, use **Settings > Recommendations > Automatic checks**.

<p align="center"><img src="visual-guide/v0.8.24/source-evaluation.png" width="260" alt="v0.8.24 Source evaluation screen with the older Start evaluation button disabled and an extension-list warning"></p>

*v0.8.24 · This earlier screen shows the extension-list warning and the disabled Start evaluation button. In v0.9.0, Check N sources starts a batch, and Installer and cleanup is under Find new sources.*

Source evaluation samples how well a source fits your preferences and separately checks recommendation searches. It is not a complete catalogue inspection or a security guarantee. Copied diagnostics show short error categories and counts, but can include source and extension names when name hiding is off. Review the text before sharing it. See [Source evaluation](feature-guides/source-evaluation.md) for sorting, resets, the automatic check, and recovery actions.

## Sources to try

See [Sources to try and source priority](feature-guides/sources.md) for suggestion, filtering, and installation handoff states.

<p align="center"><a href="diagrams/guide-flows/user-guide/sources-to-try.svg"><img src="diagrams/guide-flows/user-guide/sources-to-try.svg" width="275" alt="Diagram for Sources to try"></a></p>

<p align="center"><img src="visual-guide/sources-to-try-evaluation-mode.png" width="260" alt="Sources to try with ranked suggestions and hidden source names"></p>

*From the v0.8.20-fix5 guide · Earlier layout for sorting source suggestions.*

1. Open **Settings > Recommendations > Find new sources** and select **Suggested for you**.
2. Review compatible non-installed source suggestions based on your taste and source evaluations.
3. Choose a suggestion to install its extension using your selected installation method. Follow any prompts and check whether installation succeeded.
4. Return to evaluation or For You after installation if the new source needs assessment.

If the installed-source list or a network response is unavailable, the app shows an unavailable or failed state. The screen does not invent results when real source information is missing.

## Find other versions and Best Version

To find matching versions and share a rating, choose **Share rating with other sources** from the manga’s rating menu.

See [Finding and comparing manga versions](feature-guides/versions.md) for search, linking, comparison, and migration handoff.

<p align="center"><img src="visual-guide/linked-versions-evaluation-mode.png" width="260" alt="Matching manga versions grouped under hidden source names"></p>

*From the v0.8.20-fix5 guide · Earlier view of linked editions.*

1. On the manga page, tap **More > Find best version**. If the manga has a saved group, its versions open directly. Otherwise, select matching editions and tap **Group and compare**.
2. Check which sources have your chapter. Tap **Choose chapter** when a source uses a different number.
3. Tap **Compare chapters** to compare pages. **Full preview** opens the reader without changing your progress or history. Tap **Back to versions** to return to the chapter list.
4. Tap **Read** to continue with your chosen edition, or choose **Copy or migrate** to review the library transfer options.

<p align="center"><img src="visual-guide/v0.9.3/best-version-comparison-phone.png" width="300" alt="Chapter 24 is unavailable on Source A, available on Source B, and close to chapter 23 on Source C."></p>
<p align="center"><em>v0.9.3 · Sample manga. Compare an available chapter or choose a nearby chapter on another source.</em></p>

<p align="center"><img src="visual-guide/best-version-preview-comparison.png" width="300" alt="Two editions with rendered chapter previews in the earlier Best Version layout."></p>
<p align="center"><em>From the v0.8.20-fix5 guide · Earlier comparison layout with source names hidden.</em></p>

Viewing the comparison leaves your library entry in place. Select another version and confirm **Copy** or **Migrate** to apply the chosen steps. The confirmed link is saved before those steps run.

<p align="center"><a href="diagrams/versions/migration-result.svg"><img src="diagrams/versions/migration-result.svg" width="427" alt="After you confirm Copy or Migrate, Komikku FC saves the link and applies the selected steps. If a step fails, review the result before retrying."></a></p>

If you cancel a search, or one source fails, versions you already accepted remain selected. Migration shows which steps succeeded and which failed. It does not claim to reverse changes that already finished or happened outside the app.

## Reader controls

See [Reading schedule, completion, and chapter navigation](feature-guides/reading.md) for schedule checks, completion prompts, linked-version ratings, and Jump to last read.

<p align="center"><a href="diagrams/reading/reader-preset.svg"><img src="diagrams/reading/reader-preset.svg" width="335" alt="When a series uses a reader preset, it applies before the first page. Closing the reader restores your usual settings."></a></p>

<p align="center"><img src="visual-guide/v0.9.3-dev/reader-layout.png" width="280" alt="Reader controls — Choose how the reader displays pages"></p>
<p align="center"><em>v0.9.3 development build · Choose how the reader displays pages.</em></p>

### Switch between sources

Open the reader's alternate-source chooser and select another source offering the same manga. Review the suggested chapter and the translation-group name when available, then open your choice. The chooser starts with the first chapter sharing your current chapter number; without an exact match, it suggests the closest available number, favoring the lower number in a tie.

While that reading pair is active, **Choose another source** lets you choose a chapter from the other source in either direction. Returning to the source you started from does not end the pair. If the pair is unavailable after the session ends, open the alternate-source chooser again. Switching does not add manga to your library or bypass reading-time restrictions. See [Switch between sources](feature-guides/reading.md#switch-between-sources) for the complete steps.

<p align="center"><a href="diagrams/guide-flows/user-guide/switch-between-sources.svg"><img src="diagrams/guide-flows/user-guide/switch-between-sources.svg" width="267" alt="Diagram for Switch between sources"></a></p>

<p align="center"><img src="visual-guide/reading-schedule.png" width="260" alt="Reading schedule with recurring time windows"></p>
<p align="center"><em>From the v0.8.20-fix5 guide · Choose recurring reading windows.</em></p>

<p align="center"><img src="visual-guide/reader-completion-preference.png" width="260" alt="Reader completion prompt with all four manga preferences"></p>
<p align="center"><em>From the v0.8.20-fix5 guide · Rate a manga after reaching its latest chapter.</em></p>

### Jump to last read

1. Open a manga with chapter progress.
2. Select **Jump to last read** in the manga toolbar.
3. The chapter list scrolls to the resolved last-read position without changing read state.

The action is unavailable when no valid read position exists.

<p align="center"><a href="diagrams/guide-flows/user-guide/jump-to-last-read.svg"><img src="diagrams/guide-flows/user-guide/jump-to-last-read.svg" width="252" alt="Diagram for Jump to last read"></a></p>

<p align="center"><img src="visual-guide/v0.9.3-dev/jump-to-last-read.png" width="300" alt="Jump to last read — Tap the clock with the arrow beside Filter"></p>
<p align="center"><em>v0.9.3 development build · sample data · Tap the clock with the arrow beside Filter.</em></p>

### Reading schedule

1. Open **Settings**, then **Reader**.
2. Configure the optional reading schedule, mode, weekdays, and time windows.
3. The reader evaluates the local schedule when it opens and when it returns to the foreground.

In v0.8.25 the reader's schedule dialog also has an **Enable reading schedule** switch, so you can turn it on without leaving the manga.

The schedule is off by default. If you open the reader during a restricted time, reading is blocked immediately. If the restriction begins while you are reading, the visible grace message explains whether you may finish the current chapter. Switching chapters cannot bypass the restriction.

<p align="center"><a href="diagrams/guide-flows/user-guide/reading-schedule.svg"><img src="diagrams/guide-flows/user-guide/reading-schedule.svg" width="395" alt="Diagram for Reading schedule"></a></p>

<p align="center"><img src="visual-guide/v0.8.25/reader-schedule-enable-switch.png" width="280" alt="Reading schedule — Add a time window for reading"></p>
<p align="center"><em>v0.8.25 development build · Add a time window for reading.</em></p>

### Completion rating

Enable **Ask for a rating after finishing** under **Settings > Recommendations > Groups and ratings** for an offer when you leave after reaching the end of the latest chapter. Already-rated manga do not trigger it; reading that chapter again can still qualify if the manga remains unrated. Choose a rating or skip the prompt. **Ask about other sources** controls the later offer to rate other versions; dismissing that offer keeps the rating you already saved.

<p align="center"><a href="diagrams/how-kmk-works/completion.svg"><img src="diagrams/how-kmk-works/completion.svg" width="300" alt="Finish the latest chapter in an eligible session and leave the reader. Save or skip the rating, then choose whether to search other versions if asked."></a></p>

<p align="center"><img src="visual-guide/reader-linked-version-follow-up.png" width="260" alt="Reader follow-up for applying the preference to matching versions"></p>
<p align="center"><em>From the v0.8.20-fix5 guide · Earlier follow-up for applying a rating to matching versions.</em></p>

## About and the original Komikku

In v0.8.25, **More > About** has two sections. **Komikku FC** has **What's new in Komikku FC** (a few highlights first, then the full notes for each version), What's coming, the Komikku FC privacy notes, licenses and this repository. **Original Komikku** has **What's new in Komikku**, the original project's release notes, fetched from GitHub, Help translate, Komikku's privacy policy (written for the original app), Sponsor, the website, Discord and GitHub. The Sponsor item reads **Sponsor the original developer**.

<p align="center"><a href="diagrams/guide-flows/user-guide/about-and-the-original-komikku.svg"><img src="diagrams/guide-flows/user-guide/about-and-the-original-komikku.svg" width="460" alt="Diagram for About and the original Komikku"></a></p>

<p align="center"><img src="visual-guide/v0.8.25/about-komikku-fc.png" width="260" alt="About page, Komikku FC section"></p>
<p align="center"><em>v0.8.25 · The Komikku FC section of About.</em></p>

<p align="center"><img src="visual-guide/v0.8.25/about-original-komikku.png" width="260" alt="About page, Original Komikku section"></p>
<p align="center"><em>v0.8.25 · The Original Komikku section of About.</em></p>

<p align="center"><img src="visual-guide/v0.8.25/whats-new-cards.png" width="260" alt="What’s new in Komikku FC with a few highlights first, then one card per version"></p>
<p align="center"><em>v0.8.25 · Highlights appear above the list of versions.</em></p>

<p align="center"><img src="visual-guide/v0.8.25/original-komikku-whats-new.png" width="260" alt="Original Komikku release notes as cards"></p>
<p align="center"><em>v0.8.25 · Original Komikku’s release notes.</em></p>

## Name hiding and Action History

See [Name hiding and exports](feature-guides/sharing.md) for presentation privacy and [Ratings and linked versions](feature-guides/ratings.md) for reversible actions.

Name hiding (**Settings > Advanced > Developer tools > Hide source names and related labels**) replaces supported source names and other labels with neutral text. It does not change saved data, actions, source requests, or network behavior. Download queue headings use neutral source labels too. Chapter titles and artwork remain visible. Review the whole screenshot before sharing it.

<p align="center"><a href="diagrams/guide-flows/user-guide/name-hiding-and-action-history.svg"><img src="diagrams/guide-flows/user-guide/name-hiding-and-action-history.svg" width="480" alt="Diagram for Name hiding and Action History"></a></p>

<p align="center"><img src="visual-guide/browse-evaluation-mode.png" width="260" alt="Browse with source names replaced by name hiding"></p>

*From the v0.8.20-fix5 guide · Browse with source names hidden.*

Open **Action History** to review supported reversible actions. If the same value changed again after the original action, the app refuses to undo it instead of overwriting newer data. Some outside actions, such as updates sent to a tracking service, can be listed but cannot be reversed locally.

<p align="center"><img src="visual-guide/action-history-undo.png" width="360" alt="Action History with a completed local preference change and its Undo action"></p>
<p align="center"><em>From the v0.8.20-fix5 guide · Undo appears beside a saved rating in Action history.</em></p>

## Export and cleanup

See [Name hiding and exports](feature-guides/sharing.md) for chooser, cancellation, success, and exact-file cleanup states.

Extension, recommendation, and library exports use Android's document picker. Choose where to save the file there. Public builds keep successful exports.

If an export is incomplete, fails, or is cancelled, the app can offer **Keep** or **Remove** for the file it identified. Remove affects only that file; it does not scan other storage. A failed removal leaves the file in place. Cancelling an export does not by itself remove an already-created file.

<p align="center"><a href="diagrams/safety/remove-file.svg"><img src="diagrams/safety/remove-file.svg" width="409" alt="Remove targets the identified incomplete file. If removal fails, the file stays in place."></a></p>

<p align="center"><img src="visual-guide/v0.9.3-dev/incomplete-export.png" width="280" alt="Remove incomplete export file with Keep and Remove buttons"></p>
<p align="center"><em>v0.9.3 development build · sample data · Keep or remove just the incomplete file.</em></p>

## OCR search for downloads

See [Searching downloaded pages with OCR](feature-guides/ocr.md) for indexing, cancellation, search, and cleanup.

1. Open **More > Search text in downloads**.
2. Choose a page limit and tap **Make downloads searchable**. To scan again, open **More options > Manage searchable text**.
3. Follow progress on the screen or in the notification. Tap **Cancel indexing** to stop.
4. Search the recognized text and select a result to return to its manga, chapter, and page context.
5. Use the result menu or index controls to clear one chapter, one manga, failed rows, old-version rows, or the entire index.

<p align="center"><a href="diagrams/ocr/search-result.svg"><img src="diagrams/ocr/search-result.svg" width="364" alt="Search for words and select a result to open its saved chapter and page. If the page is unavailable, check your downloads before scanning again."></a></p>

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

<p align="center"><a href="diagrams/backups/preferred-version.svg"><img src="diagrams/backups/preferred-version.svg" width="366" alt="On restore, Komikku FC can use the saved preferred version when the current choice is missing or older."></a></p>

<p align="center"><img src="visual-guide/backup-and-restore.png" width="260" alt="Data and storage settings with backup, restore, scheduling, and privacy guidance"></p>
<p align="center"><em>From the v0.8.20-fix5 guide · Earlier backup and restore settings.</em></p>

## Extension operations

See [Extension management](feature-guides/extensions.md) for isolation, consent, installation, removal, export, and cleanup.

Choose the ordinary installer under **Settings > Advanced > Extensions > Extension installer**. Available methods depend on your build; private installation is not offered in public builds. Android prompts depend on the method and permissions. Source evaluation has a separate installer choice for its checks. A failing extension does not necessarily affect unrelated sources, but a source failure is not a guarantee that every crash will be contained. Extension export uses Android's document picker and acts only on extensions you select. Cleanup is limited to the document created by that export.

<p align="center"><a href="diagrams/extensions/action-result.svg"><img src="diagrams/extensions/action-result.svg" width="295" alt="Choose an extension action, review its confirmation, and check the outcome."></a></p>

<p align="center"><img src="visual-guide/extension-export-confirmation.png" width="260" alt="Extension export confirmation explaining the executable package boundary"></p>
<p align="center"><em>From the v0.8.20-fix5 guide · Confirm export of an installed extension.</em></p>

## Privacy and troubleshooting

- Turn on name hiding before sharing screenshots that would otherwise show source names.
- Review screenshots for title preferences, account state, reader pages, notifications, status bars, and document paths.
- Review a diagnostic summary before publishing it; do not publish raw errors or logs.
- A source-specific error should be retried or reassessed independently; it should not require clearing app data.
- Backup and restore protect supported local app data, but they are not a substitute for reversing tracker writes, extension installation, or other external effects.

<p align="center"><a href="diagrams/guide-flows/user-guide/privacy-and-troubleshooting.svg"><img src="diagrams/guide-flows/user-guide/privacy-and-troubleshooting.svg" width="274" alt="Diagram for Privacy and troubleshooting"></a></p>

<p align="center"><img src="visual-guide/v0.8.24/hide-names-setting.png" width="280" alt="Privacy and troubleshooting — Check which names are hidden before sharing"></p>
<p align="center"><em>v0.8.24 · Check which names are hidden before sharing.</em></p>

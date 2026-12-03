# Komikku FC public release notes

The in-app **What’s new in Komikku FC** screen keeps the version history. Use the guides linked here for steps and settings.

## Release status

The latest published Komikku FC feature version is **v0.8.25**. **v0.9.0** is in development.

[Download v0.8.25](https://github.com/FancyCorey/komikku-fc/releases/tag/v0.8.25) or read the [v0.9.0 release draft](releases/v0.9.0.md).

## In development for v0.9.0

- **Reader and local chapters.** Retry fetches a fresh copy of a failed page. In Local, other chapters still appear when one archive cannot be opened.
- **Getting started.** New readers learn where manga comes from without leaving the app. Setup ends with **Finish and show me how**, which opens **How to get manga**: add an extension store, install an extension, then find manga in **Browse**. Komikku FC still provides no manga, extensions or stores. An empty library shows a **Get started** checklist that ticks itself off and can be hidden, and **Browse → Extensions** and **Extension stores** explain what to do when nothing is there yet. Open **How to get manga** again any time from **More** or from **Settings → Browse**.
- **Tracked manga groups.** Open **Library → Tracked manga groups**. A group holds the same manga on several sources. Groups show as a cover grid like the library, or as a list (the button at the top switches), with filters for **Reading**, **Plan to read**, **Completed**, **Love**, **Like**, **Dislike** and **Not interested**. Long-press groups to select them, then choose **Merge**. Each list row shows its sources, rating, reading status and chapter. A group's cover comes from its Main source, or the next source with a picture. Open a group to see its rating and progress summary. Tap a source’s cover or title to open its manga page. Use the three dots to make it the **Main** source, move it or remove it. The group menu has **Share rating and progress again**, **Merge with another group** and **Split up group**. If a group's Main source is no longer installed, another available version becomes Main if there is one. The original version stays in the group and becomes Main again when its source returns, unless you chose a different Main. See [Manage groups you already have](feature-guides/local-tracking.md#manage-groups-you-already-have).
- **Tidy up and groups with the same name.** When there is something to review, a **Tidy up** card at the top of Tracked manga groups opens **Find matching manga** for library manga, which never offers names whose numbers differ, or lets you compare the Main covers of existing groups that share a name. Tap **Merge all matching groups** once to start merging; it takes exact names only and asks first with the count. **Undo** restores group membership for the whole selection. Groups marked **Not the same manga** stay separate.
- **Track locally finds your groups.** For a manga outside **Local** that is not in a group yet, **Track locally** offers the groups it could join. The group with its name is already chosen, several groups with the name are listed without a choice made, close names come after, and a group holding a title you marked **Not the same manga** cannot be chosen. **Add to group** brings the group's local tracking, with **Undo**. With no matching group, the manga is tracked on its own. If you choose statuses manually, dismissing the prompt leaves that manga unchanged. If tracking setup stopped, choose **Retry setup**. See [Track locally with your groups](feature-guides/local-tracking.md#track-locally-with-your-groups).
- **Track locally for several manga:** select manga in For You, the library or a rated list and choose **More > Track locally**. Tap **Choose a group** on a row, then **Apply** to save that choice for the batch. When only some sources are ready to track, the button shows how many. **Done** returns to the previous screen.
- **Tracking sheet.** Local tracking shows labelled **Status**, **Chapter**, **Score**, **Start date** and **Finish date** under **Your progress**. **Manga group** and **Track it on other sources** explain what they do, and **Sync with your trackers** appears only when a tracker is connected.
- **Automatic grouping.** For You shows one notice when eligible exact-title matches join your saved groups. Tap a group to open it, or **Undo** to reverse the joins in the notice. On a manga page use **Undo grouping**. [Automatic grouping in For You](feature-guides/recommendations.md#when-for-you-adds-manga-to-your-groups)
- **Remove local tracking** in a manga’s **Trackers** stops local tracking for that version. Other versions keep their tracking. [Remove local tracking](feature-guides/local-tracking.md#remove-local-tracking-from-one-version)
- **Missing-source covers.** In tracked manga groups, a version from a missing source can only show a custom cover or a copy the app already saved. The group can use another version's cover. On other screens, the app can still try the saved image address if the image is reachable without the extension. [Missing-source covers](feature-guides/troubleshooting.md#a-cover-is-missing-after-removing-an-extension)
- **For You.** The toolbar has **Focus** and **Your ratings**; **Refresh** and **Recommendation Settings** are in the menu. Sources that could not load are named on one card with **Retry**, and your cards stay while the others finish. The For You tab sits right after Sources. **Repeat history**, in **Recommendation Settings > For You feed**, lists the manga For You has shown. Clear one or all of them, and tap **Undo** if you change your mind. See [When a source fails](feature-guides/recommendations.md#when-a-source-fails).
- **Your taste.** See how **Prefer**, **Avoid** and **Block** affect recommendations. **Hide manga you already know** also hides rated manga. At the bottom of **Your taste**, **Source match** checks whether For You searches find manga that fit your taste on sources with eligible saved evaluations. [Recent-reading settings](feature-guides/recommendation-settings.md#use-recent-reading)
- **Find new sources.** **Check new sources against your taste** installs extensions to sample their manga and tries to remove them afterward. Turn on **Check sources automatically** to repeat For You search checks on eligible installed sources. Open **Suggested for you** to choose extensions to install.
- **For You and Top Picks.** A closer match to a manga you loved can rank higher. On a For You card, **More → Why this?** shows the match and what helped place it. Focus keeps the edition that matches your filter. Top Picks stays strict while source rows can show looser matches.
- **Source checks.** Source evaluation reports separate **Catalogue** and **For You search** samples. **Check source** on a failed For You row checks whether the first page of Popular returns usable titles, returns none, or fails to load.
- **Backups and sync.** Restore offers only sections that contain data. **Ratings, tags and manga groups** is its own section, also in **Choose what to sync**, where it is off by default on each device. Select **Local tracking** to include removed-version choices in a file backup. On restore, tracking or removal already set on this device takes precedence. See [Restore and check the result](feature-guides/backups.md#restore-and-check-the-result).
- **Local folders.** A manga from **Local** keeps its own reading status and chapter progress. Include **Local tracking** in a file backup to save it. [Track a Local source folder](feature-guides/local-tracking.md#track-a-local-source-folder)
- **Local tracking numbers.** Pasting a score or chapter number preserves what you typed. You can use the decimal separator for your language or a period.
- **External trackers.** Removing an older AniList link uses the remote entry found for that manga. If a tracker cannot confirm removal, check your list on that service. [Tracking guide](feature-guides/local-tracking.md#connect-an-external-tracker)
- **Reading schedule.** Choose **Block reading at these times** or **Only allow reading at these times**. Undo a saved schedule edit in one step, including the enable switch. See [Reading schedule](feature-guides/reading.md#reading-schedule).
- **Reader and text search.** Retry a chapter that failed to open on another source; **Back to original source** returns to that source. If a chapter can’t be matched, choose it from the list. **Search text in downloads** (formerly OCR Search Downloads) uses plain words, and a result’s **More actions** button opens its menu directly. [Switch sources](feature-guides/reading.md#switch-to-another-source) · [Search text in downloads](feature-guides/ocr.md#search-and-navigation)
- **Clearer settings.** Recommendation Settings names say what each setting does, such as **Lower repeated picks**, **Detail pages per source** and **Skip sources that find nothing**. **Reset the recheck reminder** says that it brings back the suggestion to recheck sources.
- **Clearer messages.** Messages in **For You**, source checks, groups, exports and the reader say what went wrong and what to do next. A source that didn’t load in the last refresh says so instead of **Error**, and **Not interested** is written the same way everywhere.
- **Find best version.** Each possible match has a tick, so you can see which ones will be compared. When a site asks for a browser check, the message says so.
- **Move and Merge search.** **Move to another group** and **Merge with another group** have a search box, filled in with the first word of the title.
- **Local tracking editors.** **Score** edits only the score; **Start date** and **Finish date** open their date picker directly.
- **Reader presets:** Before replacing a named preset, you can see that the change also applies to series using it.
- **Download queue:** The queue reports how many chapters it added. Its headings use neutral labels when you hide source names. See [Downloads](feature-guides/downloads.md#when-a-download-fails).
- **Account settings and calendar:** Drive sign-in explains unavailable configuration or browser access. Cancelling MangaBaka sign-in keeps the existing account. The open calendar updates its weekday order when you change language. It restores the selected month and list when Android recreates the screen.
- **Bulk migration.** Cancelling a batch leaves the interrupted and pending titles available to retry. Titles that already finished are removed from the list.
- **Recent reading respects your ratings.** For the same reading activity, For You favors suggestions related to manga you love over manga you like. For You and Top Picks hide manga you mark **Dislike** or **Not interested**, including the rest of their group. Reading those titles adds no recent interest.
- **Download from one scanlator:** a manga with chapters from several scanlators has **From one scanlator…** in its download menu: pick a scanlator, **Unread** or **All**, and optionally **Use only** that scanlator for the manga. The dialog says what its button will do. You can reopen it from the download menu after choosing **Use only**. See [Downloads](feature-guides/downloads.md#download-from-one-scanlator).
- **One copy of each chapter.** When a series has several scanlators, **Download next** and **Download unread** queue one copy per eligible number and prefer the scanlator you read most recently. Numbers already read, downloaded, or queued are skipped.
- **Reader and Downloads settings.** Alternate-source offers, download-ahead requirements, and local download indexing are explained beneath their controls. [Alternate sources](feature-guides/reading.md#choose-when-it-is-offered) · [Download settings](feature-guides/downloads.md#download-ahead)
- **Sharing lists.** Rotating the screen in the file picker keeps your export selection. When importing a recommendation list, installing a missing source keeps your choices. After a partial import, the summary explains which items still need attention. See [Share a recommendation list](feature-guides/sharing.md#share-a-recommendation-list).
- **Existing groups:** **Track it on other sources** no longer stops at conflicts: it tracks the sources it can, leaves sources from another group where they are, skips sources marked **Not the same manga**, says what it did and returns to the manga. Sources already in the group but never confirmed stay in it without sharing rating or progress. To combine two groups, open **Tracked manga groups** and choose **Merge with another group**. Separate same-name groups stay separate on rated pages. Restoring a backup keeps the newer membership for each source, with the current membership winning a tie.
- **For You refresh loads less:** the detail-page setting is one allowance for a source's whole search, a title whose tags are already known is not opened again, and a slow source no longer holds up the others while its detail pages load. With a minimum chapter count set, For You starts with the first cards in each row. Scrolling can check more cards when data saving is off.
- **Downloads into a chosen folder:** pages are saved in the app's own storage first, and the finished chapter is then copied into your download folder.
- **Download errors say why:** a failed chapter or page names the site's HTTP status, a timeout, no connection, or no pages when that is known. Downloads do not start without a usable download folder, and the notice opens **Storage location**. See [When a download fails](feature-guides/downloads.md#when-a-download-fails).
- **Library exports.** Rotating the screen while choosing where to save keeps your title selection. If the list fails to load, you can retry.
- **Suggestions on a manga page.** Fixed missing related titles for sources that have an enhanced version in Komikku.
- **Komikku and Mihon fixes.** An extension update must match the installed package name and signing key. Another store can supply a matching update. Update rows name the store the update comes from. Global search keeps both results when two sources finish together and clears sources that were stuck loading. You can set custom smart-update intervals and filter your library by them in every build. LANraragi reads manga details from newer servers. With **Hide source names and related labels** on, extension store messages use the same labels as the Extensions screen.

### Tablet checks and limitations for v0.9.0

On an earlier development build, a tablet listed 120 same-name sets. Choosing which group to keep, keeping a set apart and reopening it were checked. The Track locally picker showed three same-name groups with the rated group first. The tablet check stopped before Merge, so it did not exercise Undo either. The scanlator dialog was checked on an earlier build, including reopening it after **Use only**.

The earlier tablet check measured For You during a cold start and a separate refresh with the app already open. Release-build performance has yet to be measured.

On an Android 11 emulator, marking a title **Not interested** removed it from For You and Top Picks. Undo brought it back. At twice the normal text size, the Focus dialog kept its action buttons visible when two tags were selected and when a search found no tags.

The download notification can still encounter Android’s foreground-job restriction. If Android stops the app during the final chapter copy, a temporary file or folder can remain in the chosen download folder. See [When a download fails](feature-guides/downloads.md#when-a-download-fails).

## What changed in v0.8.25

- **Sponsor wording:** the sponsor button on the More screen and the Sponsor item in About now read **Sponsor the original developer**. Where it opens is unchanged.
- **Reading schedule switch:** the reading schedule dialog in the Reader has an **Enable reading schedule** switch, so a schedule can be turned on without leaving the manga, and adding the first time window while it is off switches it on. Back returns to the Reader. Settings > Reader keeps its own switch.
- **About page:** **More > About** has a **Komikku FC** section (What's new, What's coming, privacy, licenses, and this repository) and an **Original Komikku** section (Komikku's own What's new, Help translate, its privacy policy written for the original app, Sponsor, website, Discord, and GitHub).
- **What's new as cards:** each version is a card you open, and only the newest starts open.
- **For You’s first load:** more of the initial work runs in the background so Browse can respond while recommendations load. The check used an emulator with software rendering. Performance on low-memory phones remains unmeasured.
- **Arrange sources on For You:** **More options > Arrange sources** reorders, enables and disables sources right on the page. **Done** refreshes For You only if the order changed.
- **Source evaluation split by job:** it now only tries sources you have not installed. Its **Installer and cleanup** settings and its reassess buttons, now one **Update results** button, moved up to **Find new sources**. **Source match**, the check of the sources you already use, is at the bottom of **Your taste**. The diagnostics (crashed or blocked sources, loading problems, Copy diagnostics) are at the top of **Troubleshooting** itself, above a **Reset and clear** group of four actions that each say what they do and ask before they run; two old reset buttons that did the same thing are now one.
- **For You ranking:** a title with many tags no longer outscores a focused one just by matching more of them, tags on almost all your rated titles count slightly less, a tag's weight levels off smoothly instead of stopping at a hard cap, and a single Dislike on a tag counts for half. On generated data it ranks your loved titles higher. Checked once against a real library, it ranked about the same as before, so no improvement is claimed for real libraries. Rating age decay is built but stays off, because it made no measurable difference there. See [How a title is scored](feature-guides/recommendations.md#how-a-title-is-scored).
- **Preview from Best Version:** Open in reader is now a preview that leaves no reading history, progress or tracker update.
- **Automatic check triggers:** besides missing or outdated results, the automatic check also runs when your ratings changed by 100 or more since the last check or when an extension was updated. It never installs or removes anything. This stores one extra number, the rated-title count at the last check, on your device.
- **New members of a linked group:** adding a confirmed version can share the existing rating, local tracking, tracker entry and matched chapter progress, according to your settings. If a newly linked version has no chapter list, the app tries to load it from its source. **Share rating and progress** applies the same rules to an existing group. See [Local tracking](feature-guides/local-tracking.md#when-you-add-another-source).
- **Group library automatically:** **Manage linked manga versions** can list the library titles that are not in a group yet next to the group they most likely belong to, found by name and by the other names group members use. Exact matches are pre-checked and nothing is grouped until you choose **Group selected**.
- **Reader presets:** the first tab of the reader settings has a **Preset** row. Save the reader as it is now for a series, switch between presets, update or delete one. A preset applies when the reader opens, your usual settings come back when you leave, and it follows the series to its linked versions. See [Reading](feature-guides/reading.md).
- **More like what you loved:** For You can add a few cards from a search for a title you loved and from tags that sit next to your favorites, and a row says when it includes them. It uses up to three extra searches per refresh, is skipped while saving data, and can be turned off under **For You feed**.
- **Source fit labels:** a source's label also weighs how you reacted to its titles, with small samples pulled toward neutral, and a source whose search results carry no genres says **Cannot judge** instead of Weak.
- **Trackers after a library update:** the tracker of each linked group is refreshed once after a library update when **Sync reading progress from connected trackers** is on, so progress made on any version reaches the others without opening them.
- **Minimum chapter count everywhere it can apply:** For You now checks every displayed title whose chapter count is unknown (before, the first 20, and none while saving data; saving data now checks the first 20), and a manga's and a group's Recommendations use and check the same counts. Known short titles stay hidden when you return, and each new count updates the screen as it arrives without waiting for slower sources. The library recommendation search lists titles from sites such as MangaUpdates and AniList, which have no chapter list, so it is not filtered. The For You **Focus** panel has a **Minimum chapter count** row, the same setting as under Your taste.
- **Focus on small screens:** Saved modes, chapter limits and tags share one scrolling list, so long lists and larger text leave every choice reachable.
- **Clearer rated lists:** Select, group management and export share the More actions menu, leaving more room for the collection's name. Search and switching collections stay on the toolbar.
- **Fallback covers on rated lists:** if the first cover fails to load, the app tries other available covers for the linked title. A placeholder appears if none loads.
- **Primary version in Manage linked manga versions:** the primary version is listed first and marked, and **Set as primary** in a title's menu chooses it.
- **Track other versions finds your existing group:** **Already in your groups** lists the groups with this title or another of its names; **Add here** joins one, and the versions you pick then join it instead of a new group.
- **Group rating reaches every confirmed version:** changing a rating on a manga page, with the Group rating button, or from a rated list now also changes confirmed versions that are not in local tracking, and a newly confirmed version gets the group's rating whether or not it is tracked. With automatic rating sharing enabled, a version you rated yourself keeps that rating when it joins, and unconfirmed versions are never changed.
- **Browse tabs fit a phone:** with For You, Browse has five tabs, and on a phone Sources and Extensions were cut short. The tab row now scrolls instead, so every name is whole; For You is at the end of the row.
- **Dropped and On hold stay set:** copying a chapter from another version no longer changes a status you chose. Before, Dropped went back to Reading the next time a library update ran or you opened another version.
- **Compare versions from the Reader:** the alternate-source chooser has **Compare versions**, which opens Best Version above the Reader. Each other version offers **Read from this version**. Nothing is migrated and your library is not changed. Back returns to the Reader.
- **The last chapter shows what linked versions have after it:** at the end of a series the reader checks the versions you confirmed as the same manga for a chapter after the one you finished. One version ahead gives the normal Next row, with the chapter and the source, and tapping it reads from that source. Several open **Continue reading from**, a short list of only those versions with their next and latest chapter, and choosing one reads on without a chapter list. If that chapter is gone by the time you tap it, the reader says so and offers Retry, and it never offers the chapter you just finished as the next one. If nothing is ahead, nothing is linked, or you are saving data, the screen is the same as before. Continuing from another source now starts at the chapter after the one you finished, not the same chapter again. See [Reading](feature-guides/reading.md).
- **Grouping respects Not the same manga:** adding, moving or merging titles you marked **Not the same manga** asks first instead of linking them, and **Share rating and progress** stops for that group until the mismatch is resolved. Removing a title, moving it, **Ungroup all** and **Undo** take back the confirmation that grouping made, so the reader no longer offers that version to continue from; confirmations you made yourself are kept. If a title is linked but sharing does not finish, the screen says so and offers **Retry**.
- **Separate a version without losing progress:** Removing a version gives it its own local tracker with the saved progress, rating, dates and lists. Moving it separates it from the old group before joining the new one. Undo uses current progress, including reading done since removal. Existing external tracker entries are kept.
- **Manage linked manga versions is easier to use:** a group's actions are in its menu and each title's **Move** and **Remove** in its own, and **Move** and **Merge into group** show a list of groups with covers where the chosen one is marked.
- **Reader presets apply to the whole series:** choosing a preset or **Usual settings** reaches every version confirmed as the same manga, and the row says how many.
- **What's new and About:** What's new in Komikku FC starts with a few highlights and shows its version once; About names What's new in Komikku FC and What's new in Komikku apart. Source match, when it has nothing to check, has a button that opens Try sources before installing.
- **Track other versions and opening a manga touch only that manga:** they used to replay the saved progress of every tracked manga in your library each time. They now update only that manga's own record. A library update and a restore still refresh every group. No speed claim is made until it has been timed on a device.
- **What you read lately counts for more on For You:** a tag you rated well and also read within your window now counts for the larger of its older weight and (half of it plus three times its recent weight). A little recent reading changes nothing and none of it ever lowers a tag, but a lot of it can lift the tag above an older rating. On one real library with 17 titles read in 16 days this changed 13 of the top 20 candidates, where before it changed 5. Blocked and disliked tags are still never boosted. See [How a title is scored](feature-guides/recommendations.md#how-a-title-is-scored).

### Known limitations in v0.8.25

- MangaBaka sign-in is unavailable in the published build. Encrypted database upgrades and signed-in external tracker updates were outside the 0.8.25 release checks.
- The signed upgrade from 0.8.24 retained a saved category in the test profile. A populated library and encrypted database were outside that check. Keep a current backup before updating.
- The download queue can show source names even with **Hide technical names in screenshots** on. Some confirmed-version descriptions can show Markdown markers, and the reader timer’s **60 min** button can wrap on narrow screens.

## App Updates

Download [Komikku FC v0.8.25](https://github.com/FancyCorey/komikku-fc/releases/tag/v0.8.25) from this fork’s Releases page. Choose an APK for your device and follow the installation notes. The [v0.8.24 release](https://github.com/FancyCorey/komikku-fc/releases/tag/v0.8.24) is also available. Google Drive sync is unavailable in the published v0.8.25 APKs. You can still [back up and restore locally](feature-guides/backups.md).

### Upstream Komikku changes in v0.8.24

- **Komikku changes:** includes upstream changes through 12 October 2026, including a new database engine with fixes for "database is locked" errors, cleanup of leftover rows in your database, screen transition and back gesture fixes, and newer libraries. Back up your library before updating.

### Added in v0.8.24

- **Recent-reading recommendations:** For You can give extra weight to the tags of manga you read in the last 1 to 30 days. Older ratings still count. Blocked and disliked tags are never boosted, and titles rated Dislike or Not interested are ignored.
- **Use less data on recommendations:** Automatic, Always, and Never choices under **Speed and data**. Saving data has three effects:
  - it skips optional discovery pages;
  - it tries fewer searches per source;
  - it stops For You once about half the usual rows are ready.

  A manga's Recommendations and the library recommendation search look in at most 6 sources instead of 20. Your filters are unchanged.
- **Looser matches:** when a source returns manga but none of them match your taste, its row can show up to four of them, labelled as looser matches, instead of an empty row. Blocked tags, dislikes, and ratings still apply, and Top Picks stays strict. Turn it off under **For You feed**.
- **Help for failing sources:** a failing For You row says what probably went wrong and offers Try again, Open site, Check source, Manage extension, and Don't use in For You. Check source tells whether the source still works when browsing or is broken altogether.
- **Automatic source check:** Find new sources can re-check your sources on a schedule: every 7, 14, or 30 days, or any number of days from 1 to 90. It is off until you turn it on, and it can wait for Wi-Fi and for the battery not to be low. It never installs or removes a source, and it never changes your source order.
- **Alternate sources in Reader settings:** a new **Settings > Reader** section explains how reading from another source works and lets you choose when it is offered. The first time you use it, a short explanation shows what will happen and how to come back.

### Improved and fixed in v0.8.24

- **Clearer group rating for linked versions:** Track Other Versions now makes the confirmed group's current rating easier to see and change. Group rating already existed; this is an improvement, not a new rating system. The control shows the rating or Not rated and can change every locally tracked confirmed version at once. New locally tracked versions receive the group rating when automatic sync is on, without overwriting a rating you set yourself. See [Linked versions and ratings](feature-guides/recommendation-settings.md#groups-and-ratings).

- Recommendation Settings is rebuilt with one entry per feature: Your taste, For You feed, Focus modes, Find new sources, Source evaluation, Speed and data, Linked versions and ratings, and Troubleshooting. Each row shows its current value, and the selected row keeps its filled icon. Every earlier setting is still available.
- Source evaluation can also be opened from the For You menu. It shows results right after its Start button and explains when Start is unavailable.
- Focus tags are now grouped chips. Tags that sources number differently, such as Adventure (157) and Adventure 27, are shown as one tag. When your sources use both a plural and a singular spelling, the plural joins the singular.
- The minimum chapter count now applies to titles you have never opened. After a refresh, For You checks up to 20 of the shown titles and remembers their counts for two weeks.
- A source that is far slower than the others in the same refresh now ends as an error row with Try again. The time limit follows how long your other sources took, between 30 seconds and 3 minutes.
- When a source's searches find nothing, For You now falls back to that source's Popular page. An empty earlier result is no longer reused from the cache.
- One failed image or page list no longer makes the rest of a large download from that source fail. Reading and downloading are held back only when the extension itself is broken or incompatible.
- Pulling down to refresh a tracked manga tries to upload newer reading progress. Opening a manga asks your trackers for progress at most once every 15 minutes, and not at all while offline.
- Versions tracked on the same tracker entry now share their tracker progress and their private or public setting. Versions confirmed as the same manga through another version (A = B and B = C) share one local-tracking record.
- Titles you rated, added, or read since an earlier For You refresh no longer reappear after Refresh.
- Closing the Focus picker without Apply keeps your previous focus, and Clear focus always clears it.
- The local-tracking versions list is titled Confirmed versions and hides source names when name hiding is on.
- The reading timer screen has larger text and three sections: how long, when to warn you, and what happens when time is up.

### Added in v0.8.23

- **OCR search:** search text in downloaded pages, follow indexing progress, recover interrupted indexing, and open results in the Reader.
- **Updater recovery:** resume interrupted app updates and extension operations, and clean up incomplete downloads or installs.

The v0.8.23 feature set also improves Best Version search, linked-version tracking, reader source switching, For You recommendations, extension recovery, accessibility, restore behavior, and app identity. See the in-app **What's new** screen and the complete release notes for all included changes.

### Fix one updates in v0.8.23.1

- Retry interrupted app-update work. A retry does not guarantee that a partial download resumes from its previous byte.
- Retry a failed alternate-source search or chapter lookup from the Reader.
- Apply the selected warning and chapter-end choices when starting the reading timer.
- Prevent a second extension-recovery attempt from interrupting an install already in progress.

Use **More > About > Check for updates** to check manually. Automatic discovery depends on the installed version's update checker, the published release, network access, and your update settings; notifications also require Android notification permission. Installing over an existing app requires a compatible package and signing certificate. Do not assume a development APK can replace your public installation.

Some older releases compare Komikku's version rather than the Komikku FC feature version and may miss a newer fork release. If no update appears, check the Releases page and read that release's installation instructions. Choose an APK compatible with your device and current installation. If Android reports an incompatible update, keep your existing installation and back up your data rather than uninstalling it to force the update.

## Komikku FC feature overview
This overview covers features introduced across multiple releases. Expand a topic for details.

<details>
<summary>For You, settings, and source checks</summary>

[Open the guide](feature-guides/recommendations.md).

- Personalized For You and Top Picks views with your manga filters, results from sources that remain available, optional recent-catalogue discoveries, repeat-display reordering, bulk rating actions, and status explanations for each source.
- For You can:
  - give extra weight to recently read manga;
  - show labelled looser matches in a source's own row;
  - suggest next steps for a failing source;
  - end a source that is far slower than the rest of the refresh;
  - fall back to a source's Popular page when its searches find nothing.
- A data-saving mode for recommendations can be set to Always or Never, or to Automatic, which saves data on metered or slow connections.
- Recommendations based on rated or linked manga groups, with results appearing source by source, a configurable initial result count, and separate explanations for slow or failed sources.
- Shareable recommendation bundles and an import review that identifies missing or uncertain matches before you choose what to add to your library.
- Searchable Recommendation Settings with one entry per feature: Your taste, For You feed, Focus modes, Find new sources, Check new sources against your taste, Speed and data, Groups and ratings, and Troubleshooting. Together they cover taste and tags, languages, known or rated manga, minimum chapters, source priority, matching, result limits, discovery, data saving, cache, and maintenance.
- Focus modes list tags as grouped chips: format, demographic, and presentation and access first, then your own tags, then genres grouped by kind. Unrecognized tags are folded under More tags.
- Rating-derived tag suggestions, taste diagnostics, source-quality marks and history, Source evaluation continuation and reassessment, an optional scheduled source check, and searchable or sortable Sources to Try.
- Settings switches stay beside their labels while long labels and descriptions wrap within the available space.
- Tracking and recommendation settings explain their effect in everyday language, including which linked manga versions are affected and whether progress comes from the app or a connected tracker.
- Active For You tag filters continue searching eligible sources within the existing attempt limit when earlier results do not match, rather than stopping after enough unfiltered rows.
- When a minimum is set, For You checks visible titles with unknown chapter counts and removes titles below the minimum as their counts arrive. Data saving caps new checks at 20. Counts are remembered for up to two weeks, and titles whose counts remain unknown can still appear.
- For You source diagnostics distinguish the current refresh count from the rolling Top Picks contribution behind a “Great fit” label.

</details>

<details>
<summary>Ratings and linked-version groups</summary>

[Open the guide](feature-guides/ratings.md).

- Love, Like, Dislike, and Not Interested as equal preference choices, with searchable collections, bulk actions, linked-version groups, preferred versions, and Action History undo that protects later changes and shows accurate counts for group additions and moves.
- Rating can include unrated confirmed versions, and group management merges every selected group and exposes the same commands from More and the overflow menu.
- Rated Manga can choose a confirmed group's primary version from the version read most, then the one rated first. The behavior can be turned off, and a manual primary always wins.
- Best Version adds the selected manga to its confirmed link group only after identity confirmation succeeds and before migration begins. Link group management shows covers and titles and supports adding, moving, merging, removing, ungrouping, and undoing changes. Cancelling an ungroup keeps the existing group intact.

</details>

<details>
<summary>Local and external tracking</summary>

[Open the guide](feature-guides/local-tracking.md).

- New Local Tracking entries infer Plan to read, Reading, or Completed from actual reading state; On hold and Dropped remain manual choices.
- Sharing ratings, linked-version local tracking, automatic local status, importing tracker progress, tracking from ratings, and sharing progress between confirmed versions start enabled and can be changed independently.
- When a confirmed source has fewer chapters than the saved Local Tracking progress, the shared chapter number stays at the higher value while that source is marked read through its highest available chapter at or below it. A saved chapter URL is preferred when its row exists; fallback chapter numbers resolve duplicate scanlation rows consistently.
- The tracker's Local Tracking row has a shortcut to Tracking settings before local tracking exists; settings use the available width without an unrelated settings category pane beside them.
- Adding an external tracker prevents repeated submissions while linking; if follow-up synchronization fails after the link is saved, the app reports the partial result and keeps the link. If the tracker accepts the title but Komikku cannot save the local link, the app warns you to check the tracker before trying again.
- Local Tracking uses the same scrollable chapter picker as external trackers, while still allowing decimal or unusual chapter numbers to be entered manually.
- Local progress can be corrected from chapter zero onward, and the local tracker title opens its confirmed source versions without replacing the separate global search for new versions.
- Each confirmed local version can independently join or leave reading-progress sharing, and later tracking updates preserve that choice.
- Tracker refresh applies imported progress to local tracking and confirmed versions' chapter read marks. If a source is still loading its chapter list, the app waits for it; leaving the page cancels pending work.
- Whole-number tracker progress can follow a complete consecutive reading order when a source begins at a later chapter number, keeping read chapters and Resume aligned. Gapped and fractional sequences are left unchanged rather than guessed.
- Tracking settings can turn reading-order matching off for imported tracker progress and use chapter numbers only; exact chapter matches continue to sync normally.
- Turning off linked-version local tracking now prevents rating and tracker-refresh paths from attaching or consolidating other confirmed versions, while a rated manga can still start its own local tracking when that separate setting is enabled.
- Opening or refreshing another version that shares your Local Tracking entry marks chapters through your saved progress as read, including duplicate translations, independently of external-tracker sync. Versions opted out of sharing do not replay inherited progress, and saved chapter matches are not replaced with guesses.
- Opening the Tracking sheet also refreshes local read markers, so its saved chapter and the chapter list agree immediately when reconciliation succeeds.
- Starting a reading date or changing the local reading status no longer restores an older chapter number over the chapter just finished.
- Linked-version loading ignores stale results after the dialog closes and handles disappearing sources without escaping as an app crash.

</details>

<details>
<summary>Best Version and matching sources</summary>

[Open the guide](feature-guides/versions.md).

- Cross-source matching and Best Version comparison with chapter selection, independent preview retry, full-screen samples, a keep-current baseline, and a separate handoff to Komikku's migration flow.
- Find Best Version searches the sources and languages available to global search while respecting your Results per source limit. Previously confirmed matches start selected, your title-matching default applies to other results, and preview settings control automatic page samples.
- Every Best Version card offers **View in Reader**, including cards whose preview samples failed, so you can inspect the full chapter and return to the comparison screen.
- Best Version previews now show **Preview failed** with **Retry** when a sample image stays unresolved, instead of leaving a blank preview area.
- Best Version fullscreen previews can retry a page when its image download or decoding fails, while keeping pages that already loaded intact.
- Best Version lets you continue with matches already found while slower sources are still searching.
- Same-manga source search marks a slow source as timed out in Best Version, version matching, and alternate-source reading while results from other sources can still appear.
- Best Version fullscreen previews keep the title and source readable over light manga pages with a dark header scrim.
- Best Version empty results now clearly offer **Keep current version** when no alternate match is found.

</details>

<details>
<summary>Reader, timer, and alternate sources</summary>

[Open the guide](feature-guides/reading.md).

- Active-reading timer, recurring reading schedule, deferred completion preference and linked-version rating, group rating from Track Other Versions, and Jump to last read.
- Completion rating can be offered on leaving an eligible primary-source reader session after reaching the latest chapter's end. Already-rated manga are skipped; reading that chapter again can still qualify while unrated. Follow-up choices exclude already-rated versions.
- An Alternate sources section in Settings > Reader chooses when reading from another source is offered: when chapters are missing, when a source has no next chapter, or both.
- Alternate-source reading remains discoverable and switchable without adding a manga to the library or leaving selection shading, favorite icons, or workflow markers on ordinary cards. Adding it to the library remains an explicit action.
- Long-pressing search results while choosing alternate versions now selects them without changing whether they are in the library.
- Local Tracking includes a settings shortcut that returns to the tracking sheet, and active alternate-source reading keeps a persistent source-switch action.
- Alternate-source chapter selection starts at the closest matching chapter and shows scanlation groups beside duplicate chapter numbers. You can change the selected chapter before opening it.
- The alternate-source chooser identifies the source you are currently reading from before listing other matches, so switching sources is easier to understand.
- Switching back offers the primary source's chapters at your current reading position. Saved source links are available from either manga so you can switch again later.
- Reader errors show reader-specific messages for network, file, and extension failures, with a page-load message for other reader errors.

</details>

<details>
<summary>Backups, OCR, and extension recovery</summary>

[Open the guide](feature-guides/backups.md).

- Restoring Local Tracking reconciles saved progress with chapter rows so read markers and Resume return together.
- Cancelling a restore finishes applying its local reading progress before stopping. Library restore removes OCR records whose pages no longer exist, while keeping valid indexed pages.
- If an extension replacement is interrupted, the app restores the previous version before retrying. Cleanup problems with one extension do not block other extensions, and files the app cannot identify are left untouched.
- Installed extensions cannot replace the built-in Local source used by on-device manga.
- Local OCR indexing and search for downloaded pages can be cancelled; indexed pages can be removed by manga or chapter. Recognized text is not included in backups or sync.
- Komikku FC backup and restore support for ratings, recommendation settings, linked manga and preferred versions, source quality, and Local Tracking. Source evaluation results and run history are not included in exported backups and are not rebuilt by restore. Taste profile and Local tracking are separate backup choices; include both for linked reading progress.
- Android document-based recommendation and extension export with exact-created-file cleanup, plus supported package install and removal operations.

</details>

<details>
<summary>Privacy, undo, and change history</summary>

[Open the guide](feature-guides/sharing.md).

- Name hiding, diagnostics with limited identifying details, Action History entries that distinguish supported undo from events you cannot reverse locally, navigation warnings, and recovery information for extension failures. Fatal crashes are not guaranteed to be contained.
- A grouped in-app Komikku FC change history that remains separate from Komikku's own release notes.

</details>

## Guides

The [feature guides](feature-guides/README.md) cover recommendations, ratings, local tracking, source comparison, reading tools, downloads, backups, and extension management. The [local tracking guide](feature-guides/local-tracking.md) explains linked versions and automatic progress settings.

## Compatibility with Komikku

The v0.8.24 release included Komikku v1.14.1 and subsequent upstream changes through 12 October 2026. Komikku FC continues to use Komikku's existing Library, Browse, Reader, Settings, backup, tracking, extension, and migration flows. Recoverable source failures can leave other sources available; not every fatal crash can be contained. Cancelling stops further work, but changes already completed or partially saved can remain. Cancellation is not rollback, including for changes in Android or on an outside service.

## Fork identity

Komikku FC is an independent fork. It has its own app logo, uses the package name `app.komikku.kmk`, and uses this fork's releases for its own updates. Supported launchers can use the monochrome logo for themed icons. The repository is now `FancyCorey/komikku-fc`; links using the former `komikku-KMK` name redirect to it. Official Komikku releases and support channels remain separate.

## Limitations recorded in earlier releases

Name hiding covers supported labels, not every screen. In v0.8.25, download queue headings can still show source names with name hiding enabled. The v0.9.0 development build uses neutral labels for those headings. Check the whole image before sharing a screenshot; manga artwork and reader pages are not hidden.

**Text and layout:** descriptions in **Confirmed versions** can show Markdown markers such as asterisks instead of formatting. The reading timer's **60 min** button can wrap onto two lines on narrow screens.

**Update checks still limited:** encrypted-database upgrades on the new database engine and external-tracker updates on a signed-in device were not confirmed before this release. Keep a current backup before updating, and check progress on your tracker after using it.

**Undo after bulk changes:** preference changes made to several manga at once in For You are recorded in Action History, but their completion message has no **Undo** button. Use Action History to reverse a supported change if a later edit has not replaced it.

**Local files:** Local Tracking cannot be started for titles from the built-in Local source. Choosing **Track locally** does not save an entry and shows a general error. Use a title from an installed source, or an external tracker, instead.

**Unknown chapter counts:** the minimum chapter count only removes titles whose chapter list has been checked. A title can stay visible while its count is unknown, and this extra check does not run while saving data.

**Looser matches:** these come from what a source returned for your search, not a quality assessment. Poor source tags can still lead to unrelated titles.

**Slow sources:** a source is stopped as too slow only after other sources in the same refresh have finished. If you use very few sources, it can take up to 3 minutes to show an error.

**MangaBaka:** the tracker is unavailable in this release because its sign-in is not configured.

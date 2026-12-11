# Feature and code map

Find the code behind each feature and the states to check when changing it. For instructions and diagrams, see the [feature guides](feature-guides/README.md).

## [Getting started](feature-guides/extensions.md)

Open **How to get manga** from setup or the empty Library. The Library checklist follows store, extension, and library setup.

**Code:** [Setup guide](../../app/src/main/java/exh/gettingstarted/GettingStartedScreen.kt), [Library checklist](../../app/src/main/java/exh/gettingstarted/GetStartedCard.kt).

**States to preserve:** no store, no extension, empty library, completed step, dismissed checklist.

<details>
<summary>Show screenshot · Getting started</summary>

<p align="center"><img src="visual-guide/v0.9.0/library-get-started.png" width="280" alt="Getting started — Start with the Library checklist"></p>
<p align="center"><em>v0.9.0 development build · Start with the Library checklist.</em></p>

</details>

## [For You](feature-guides/recommendations.md)

Personalized source rows, recent-reading preferences, filters, and fewer repeated suggestions.

**Code:** [For You screen model](../../app/src/main/java/exh/recs/BrowsePersonalRecommendationsScreenModel.kt), [For You tab](../../app/src/main/java/exh/recs/BrowsePersonalRecommendationsTab.kt).

**States to preserve:** loading, loaded, partial, empty, recoverable error.

<details>
<summary>Show screenshot · For You</summary>

<p align="center"><img src="visual-guide/v0.8.24/for-you-rows.png" width="280" alt="For You — Review matches in a source row"></p>
<p align="center"><em>v0.8.24 · Review matches in a source row.</em></p>

</details>

## [Top Picks and recommendation bundles](feature-guides/recommendations.md)

Review combined top matches; export or import a validated recommendation set.

**Code:** [Top Picks screen](../../app/src/main/java/exh/recs/TopPicksScreen.kt), [Recommendation sharing](../../app/src/main/java/exh/recs/share/).

**States to preserve:** loaded, partial, export chooser, import review, invalid, library-add result.

<details>
<summary>Show screenshot · Top Picks and recommendation bundles</summary>

<p align="center"><img src="visual-guide/top-picks-preference-actions.png" width="280" alt="Top Picks and recommendation bundles — Select a manga to see preference actions"></p>
<p align="center"><em>From the v0.8.20-fix5 guide · Select a manga to see preference actions.</em></p>

</details>

## [Group recommendations](feature-guides/recommendations.md)

Find related manga for a rated or linked group with progressive source rows.

**Code:** [Group recommendations](../../app/src/main/java/exh/recs/group/), [Group preview loading](../../app/src/main/java/exh/recs/GroupPreviewLoadCoordinator.kt).

**States to preserve:** loading, partial, loaded, row timeout, row error, cancelled.

<details>
<summary>Show screenshot · Group recommendations</summary>

<p align="center"><img src="visual-guide/group-recommendations.png" width="280" alt="Group recommendations — Review suggestions for a group"></p>
<p align="center"><em>From the v0.8.20-fix5 guide · Review suggestions for a group.</em></p>

</details>

## [Ratings and preferences](feature-guides/ratings.md)

Love, Like, Dislike, Not Interested, collections, reversible transitions.

**Code:** [Rating collections](../../app/src/main/java/exh/recs/loved/), [Manga screen model](../../app/src/main/java/eu/kanade/tachiyomi/ui/manga/MangaScreenModel.kt).

**States to preserve:** neutral, loved, liked, disliked, not interested.

<details>
<summary>Show screenshot · Ratings and preferences</summary>

<p align="center"><img src="visual-guide/v0.8.24/group-rating-menu.png" width="280" alt="Ratings and preferences — Set a group rating"></p>
<p align="center"><em>v0.8.24 · Set a group rating.</em></p>

</details>

## [Local tracking](feature-guides/local-tracking.md)

Save status, chapter, score and dates without an external account; share progress across participating confirmed versions.

**Code:** [Record chapter progress](../../app/src/main/java/eu/kanade/domain/track/interactor/RecordLocalTrackedChapterProgress.kt), [Import tracker progress](../../app/src/main/java/eu/kanade/domain/track/interactor/SyncLocalTrackingFromExternal.kt), [Local tracker storage](../../data/src/main/java/tachiyomi/data/tracker/LocalTrackerRepositoryImpl.kt).

**States to preserve:** untracked, planned, reading, on hold, completed, dropped, shared, opted out.

<details>
<summary>Show screenshot · Local tracking</summary>

<p align="center"><img src="visual-guide/v0.9.3-dev/local-progress.png" width="280" alt="Local tracking — View the chapter saved on this device"></p>
<p align="center"><em>v0.9.3 development build · sample data · View the chapter saved on this device.</em></p>

</details>

## [Tracked manga groups](feature-guides/local-tracking.md#manage-groups-you-already-have)

Open groups from the Library, choose a main source, and review matching manga or same-name groups before merging.

**Code:** [Group management](../../app/src/main/java/exh/recs/links/LinkGroupManagementScreen.kt), [Same-name groups](../../app/src/main/java/exh/recs/links/SameNameGroupsScreen.kt), [Group actions](../../app/src/main/java/exh/recs/links/TrackedMangaGroupActions.kt).

**States to preserve:** list and detail, filtered results, keep apart, merge confirmation, partial failure, undo.

<details>
<summary>Show screenshot · Tracked manga groups</summary>

<p align="center"><img src="visual-guide/v0.9.0/tracked-manga-groups.png" width="280" alt="Tracked manga groups — Open a group or start another one"></p>
<p align="center"><em>v0.9.0 development build · Open a group or start another one.</em></p>

</details>

## [Source evaluation](feature-guides/source-evaluation.md)

Evaluate source fit, continue or reassess work, re-check on a schedule, show short explanations.

**Code:** [Source evaluation](../../app/src/main/java/exh/recs/evaluation/).

**States to preserve:** ready, running, partial, completed, cancelled, failed.

<details>
<summary>Show screenshot · Source evaluation</summary>

<p align="center"><img src="visual-guide/v0.9.3-dev/check-detail.png" width="280" alt="Source evaluation — Inspect the sample behind a source&#x27;s result"></p>
<p align="center"><em>v0.9.3 development build · Inspect the sample behind a source's result.</em></p>

</details>

## [Taste and source-quality diagnostics](feature-guides/source-evaluation.md)

Explain rating-derived tag suggestions, source observations, quality marks, and recovery actions.

**Code:** [Taste and source diagnostics](../../app/src/main/java/exh/recs/settings/RecommendationDiagnosticsSettingsScreen.kt), [Source-quality history](../../app/src/main/java/exh/recs/settings/QualitySignalHistoryScreen.kt).

**States to preserve:** summary, history, limited evidence, marked, cleared.

<details>
<summary>Show screenshot · Taste and source-quality diagnostics</summary>

<p align="center"><img src="visual-guide/v0.9.3-dev/preferred-tags.png" width="280" alt="Taste and source-quality diagnostics — Check the tags you prefer"></p>
<p align="center"><em>v0.9.3 development build · Check the tags you prefer.</em></p>

</details>

## [Sources To Try](feature-guides/sources.md)

Suggest non-installed sources from taste and evaluation signals.

**Code:** [Source suggestions](../../app/src/main/java/exh/recs/discovery/), [Recommendation settings](../../app/src/main/java/exh/recs/settings/).

**States to preserve:** loading, suggestions, empty, install screen, unavailable.

<details>
<summary>Show screenshot · Sources To Try</summary>

<p align="center"><img src="visual-guide/sources-to-try-evaluation-mode.png" width="280" alt="Sources To Try — Review suggestions before installing"></p>
<p align="center"><em>From the v0.8.20-fix5 guide · Review suggestions before installing.</em></p>

</details>

## [Cross-source matching](feature-guides/versions.md)

Find related versions, create links and groups, choose a primary version.

**Code:** [Same-manga matching](../../app/src/main/java/exh/recs/matching/).

**States to preserve:** searching, candidates, selected, linked, no matches, partial failure.

<details>
<summary>Show screenshot · Cross-source matching</summary>

<p align="center"><img src="visual-guide/v0.8.24/track-other-versions.png" width="280" alt="Cross-source matching — Compare covers before selecting editions"></p>
<p align="center"><em>v0.8.24 · Compare covers before selecting editions.</em></p>

</details>

## [Best Version](feature-guides/versions.md)

Compare linked versions, inspect a full chapter with View in Reader even when previews fail, and confirm migration separately.

**Code:** [Best Version](../../app/src/main/java/exh/recs/bestversion/).

**States to preserve:** loading, comparable, preview failed, reader return, insufficient data, confirmed, cancelled, failed.

<details>
<summary>Show screenshot · Best Version</summary>

<p align="center"><img src="visual-guide/v0.9.3/best-version-comparison-phone.png" width="280" alt="Best Version — Check the available chapter on each source"></p>
<p align="center"><em>v0.9.3 · sample data · Check the available chapter on each source.</em></p>

</details>

## [Source runtime](feature-guides/troubleshooting.md)

Report recoverable failures for the affected source and preserve cancellation; fatal crashes are not guaranteed to be contained.

**Code:** [Source failure handling](../../app/src/main/java/eu/kanade/tachiyomi/source/SourceRuntime.kt).

**States to preserve:** success, skipped, recoverable failure, cancellation.

<details>
<summary>Show screenshot · Source runtime</summary>

<p align="center"><img src="visual-guide/v0.8.25/troubleshooting.png" width="280" alt="Source runtime — Review source diagnostics"></p>
<p align="center"><em>v0.8.25 development build · Review source diagnostics.</em></p>

</details>

## [Alternate-source reading](feature-guides/reading.md)

Switch both ways within an active source pair, review matching chapters and translation labels, and correct a match; Add to library remains a separate explicit action.

**Code:** [Reader bridge](../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/bridge/), [alternate-source dialog](../../app/src/main/java/eu/kanade/presentation/reader/AlternateSourceReaderDialog.kt).

**States to preserve:** choosing source, choosing chapter, suggested match, corrected match, switched, cancelled, unavailable.

<details>
<summary>Show screenshot · Alternate-source reading</summary>

<p align="center"><img src="visual-guide/v0.8.23/source-switching-chooser.png" width="280" alt="Alternate-source reading — Select the source you want to try"></p>
<p align="center"><em>v0.8.23 · Select the source you want to try.</em></p>

</details>

## [Reader controls](feature-guides/reading.md)

Timer, local schedule, completion prompt, linked-version ratings, jump to last read.

**Code:** [Reader](../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/), [Manga screen model](../../app/src/main/java/eu/kanade/tachiyomi/ui/manga/MangaScreenModel.kt).

**States to preserve:** allowed, restricted, grace, completed, prompt after exit, no read position.

<details>
<summary>Show screenshot · Reader controls</summary>

<p align="center"><img src="visual-guide/v0.9.3-dev/reader-layout.png" width="280" alt="Reader controls — Choose the reader layout"></p>
<p align="center"><em>v0.9.3 development build · Choose the reader layout.</em></p>

</details>

## [Downloads](feature-guides/downloads.md)

Choose chapters from one scanlator, keep one copy per chapter number, and look up finished chapters in the chosen download folder.

**Code:** [Scanlator dialog](../../app/src/main/java/eu/kanade/presentation/manga/components/DownloadFromScanlatorDialog.kt), [Manga download actions](../../app/src/main/java/eu/kanade/tachiyomi/ui/manga/MangaScreenModel.kt), [Download folders](../../app/src/main/java/eu/kanade/tachiyomi/data/download/DownloadProvider.kt).

**States to preserve:** no eligible chapters, queued, partially queued with retry, folder unavailable, older shared folder.

<details>
<summary>Show screenshot · Downloads</summary>

<p align="center"><img src="visual-guide/v0.9.3-dev/choose-scanlator.png" width="280" alt="Downloads — Select a translation team for downloads"></p>
<p align="center"><em>v0.9.3 development build · sample data · Select a translation team for downloads.</em></p>

</details>

## [OCR search](feature-guides/ocr.md)

Build and search a local text index for downloaded chapter pages.

**Code:** [OCR](../../app/src/main/java/exh/ocr/), [OCR storage](../../data/src/main/sqldelight/tachiyomi/data/ocr_indexed_page.sq).

**States to preserve:** no index, indexing, searchable, partial, cancelled, failed.

<details>
<summary>Show screenshot · OCR search</summary>

<p align="center"><img src="visual-guide/v0.9.3-dev/ocr-home.png" width="280" alt="OCR search — Make downloaded pages searchable"></p>
<p align="center"><em>v0.9.3 development build · Make downloaded pages searchable.</em></p>

</details>

## [Name hiding](feature-guides/sharing.md)

Hide supported source and repository labels; exports and other screens can still reveal names.

**Code:** [Name-hiding helpers](../../app/src/main/java/exh/util/).

**States to preserve:** disabled, enabled, reversible action available, outside action cannot be undone.

<details>
<summary>Show screenshot · Name hiding</summary>

<p align="center"><img src="visual-guide/v0.8.24/hide-names-setting.png" width="280" alt="Name hiding — Turn on name hiding"></p>
<p align="center"><em>v0.8.24 · Turn on name hiding.</em></p>

</details>

## [Export and diagnostics](feature-guides/sharing.md)

Export through Android's document picker; diagnostic reports limit identifying details but still need review before sharing.

**Code:** [Settings exports](../../app/src/main/java/exh/recs/settings/), [evaluation diagnostics](../../app/src/main/java/exh/recs/evaluation/).

**States to preserve:** ready, chooser, success, cancelled, failed, created-file cleanup.

<details>
<summary>Show screenshot · Export and diagnostics</summary>

<p align="center"><img src="visual-guide/v0.9.3-dev/incomplete-export.png" width="280" alt="Export and diagnostics — Keep or remove the incomplete export"></p>
<p align="center"><em>v0.9.3 development build · sample data · Keep or remove the incomplete export.</em></p>

</details>

## [Backup and portability](feature-guides/backups.md)

Save supported ratings, settings, linked and preferred versions, source quality and Local Tracking through separate backup choices; evaluation results and run history are excluded.

**Code:** [Backup creation](../../app/src/main/java/eu/kanade/tachiyomi/data/backup/create/), [backup restore](../../app/src/main/java/eu/kanade/tachiyomi/data/backup/restore/), [taste data](../../data/src/main/java/tachiyomi/data/taste/).

**States to preserve:** selected, file created, restored, partial, failed.

<details>
<summary>Show screenshot · Backup and portability</summary>

<p align="center"><img src="visual-guide/v0.9.3/backup-options.png" width="280" alt="Backup and portability — Select the reading data to back up"></p>
<p align="center"><em>v0.9.3 · Select the reading data to back up.</em></p>

</details>

## [Extension operations](feature-guides/extensions.md)

Use the selected installer, manage saved safety restrictions, and export only selected extensions; installation and trust remain separate.

**Code:** [Extension manager and installers](../../app/src/main/java/eu/kanade/tachiyomi/extension/), [APK export](../../app/src/main/java/eu/kanade/tachiyomi/extension/util/ExtensionApkExporter.kt).

**States to preserve:** ready, consent, success, cancelled, failed, created-file cleanup.

<details>
<summary>Show screenshot · Extension operations</summary>

<p align="center"><img src="visual-guide/v0.9.3-dev/browse-extensions.png" width="280" alt="Extension operations — Check which extensions have updates"></p>
<p align="center"><em>v0.9.3 development build · Check which extensions have updates.</em></p>

</details>

## [Security and integration](feature-guides/safety.md)

Check outside input, report failures without leaking raw details, preserve cancellation, and limit saved changes.

**Code:** [Deep links and WebView](security-and-integration.md), [source runtime](../../app/src/main/java/eu/kanade/tachiyomi/source/SourceRuntime.kt), [Action History](../../app/src/main/java/exh/util/EvaluationModeActionHistoryScreen.kt).

**States to preserve:** accepted, rejected, isolated failure, cancelled, confirmed change.

<details>
<summary>Show screenshot · Security and integration</summary>

<p align="center"><img src="visual-guide/action-history-undo.png" width="280" alt="Security and integration — Review a reversible change"></p>
<p align="center"><em>From the v0.8.20-fix5 guide · Review a reversible change.</em></p>

</details>

## [Komikku FC change history](feature-guides/overview.md)

Present current and historical Komikku FC changes in grouped, readable release families.

**Code:** [Release-note content](../../app/src/main/java/exh/recs/KmkRecsReleaseNotes.kt), [What's New screen](../../app/src/main/java/eu/kanade/tachiyomi/ui/more/KmkRecsWhatsNewScreen.kt).

**States to preserve:** current family, collapsed older family, expanded history, acknowledged.

<details>
<summary>Show screenshot · Komikku FC change history</summary>

<p align="center"><img src="visual-guide/v0.9.1/whats-new.png" width="280" alt="Komikku FC change history — Check the feature highlights for a release"></p>
<p align="center"><em>v0.9.1 · Check the feature highlights for a release.</em></p>

</details>

## Settings

Recommendation settings use the app's normal list and section patterns. The first page lists one entry per feature: Your taste, For You feed, Focus modes, Find new sources, Check new sources against your taste, Speed and data, Groups and ratings, and Troubleshooting. Recommendation and repeat-display choices are saved as settings and checked before use.

<details>
<summary>Show screenshot · Settings</summary>

<p align="center"><img src="visual-guide/v0.9.3-dev/rec-index.png" width="280" alt="Settings — Find the settings for a feature"></p>
<p align="center"><em>v0.9.3 development build · Find the settings for a feature.</em></p>

</details>

## Failure behavior

Recoverable source failures can leave other rows available; not every fatal crash can be contained. Cancellation stops further work but can leave completed or partially saved changes. Short error categories are not a guarantee that every report or screenshot hides personal details. A screen that needs a missing extension, network response, tracker account, or Android document provider should explain the unavailable action rather than implying success. Check the feature's guide for its specific failure and recovery choices.

<details>
<summary>Show screenshot · Failure behavior</summary>

<p align="center"><img src="visual-guide/v0.8.24/for-you-failed-source.png" width="280" alt="Failure behavior — Retry the source that failed"></p>
<p align="center"><em>v0.8.24 · Retry the source that failed.</em></p>

</details>

## Known limitation

Bulk preference changes made from For You can be reversed through Action History. The confirmation message does not yet include its own **Undo** button, so the reversal is available but less obvious than it should be.

<details>
<summary>Show screenshot · Known limitation</summary>

<p align="center"><img src="visual-guide/action-history-undo.png" width="280" alt="Known limitation — Look for Undo beside a recorded change"></p>
<p align="center"><em>From the v0.8.20-fix5 guide · Look for Undo beside a recorded change.</em></p>

</details>

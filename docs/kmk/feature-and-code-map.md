# Feature and code map

Find the code behind each feature and the states to check when changing it. For instructions and diagrams, see the [feature guides](feature-guides/README.md).

## [Getting started](feature-guides/extensions.md)

Open **How to get manga** from setup or the empty Library. The Library checklist follows store, extension, and library setup.

**Code:** [Setup guide](../../app/src/main/java/exh/gettingstarted/GettingStartedScreen.kt), [Library checklist](../../app/src/main/java/exh/gettingstarted/GetStartedCard.kt).

**States to preserve:** no store, no extension, empty library, completed step, dismissed checklist.

<p align="center"><a href="diagrams/guide-flows/feature-and-code-map/getting-started.svg"><img src="diagrams/guide-flows/feature-and-code-map/getting-started.svg" width="266" alt="Follow the Library checklist to install a trusted extension and add your first manga."></a></p>

<p align="center"><img src="visual-guide/v0.9.0/library-get-started.png" width="280" alt="Getting started — Start with the Library checklist"></p>
<p align="center"><em>v0.9.0 development build · Start with the Library checklist.</em></p>

## [For You](feature-guides/recommendations.md)

Personalized source rows, recent-reading preferences, filters, and fewer repeated suggestions.

**Code:** [For You screen model](../../app/src/main/java/exh/recs/BrowsePersonalRecommendationsScreenModel.kt), [For You tab](../../app/src/main/java/exh/recs/BrowsePersonalRecommendationsTab.kt).

**States to preserve:** loading, loaded, partial, empty, recoverable error.

<p align="center"><a href="diagrams/recommendations/more-like-what-you-loved.svg"><img src="diagrams/recommendations/more-like-what-you-loved.svg" width="347" alt="For You can supplement its usual rows with a search based on a loved title."></a></p>

<p align="center"><img src="visual-guide/v0.8.24/for-you-rows.png" width="280" alt="For You — Review matches in a source row"></p>
<p align="center"><em>v0.8.24 · Review matches in a source row.</em></p>

## [Top Picks and recommendation bundles](feature-guides/recommendations.md)

Review combined top matches; export or import a validated recommendation set.

**Code:** [Top Picks screen](../../app/src/main/java/exh/recs/TopPicksScreen.kt), [Recommendation sharing](../../app/src/main/java/exh/recs/share/).

**States to preserve:** loaded, partial, export chooser, import review, invalid, library-add result.

<p align="center"><a href="diagrams/guide-flows/feature-and-code-map/top-picks-and-recommendation-bundles.svg"><img src="diagrams/guide-flows/feature-and-code-map/top-picks-and-recommendation-bundles.svg" width="480" alt="Export a recommendation bundle from Top Picks. The recipient reviews matches before adding titles."></a></p>

<p align="center"><img src="visual-guide/top-picks-preference-actions.png" width="280" alt="Top Picks and recommendation bundles — Select a manga to see preference actions"></p>
<p align="center"><em>From the v0.8.20-fix5 guide · Select a manga to see preference actions.</em></p>

## [Group recommendations](feature-guides/recommendations.md)

Find related manga for a rated or linked group with progressive source rows.

**Code:** [Group recommendations](../../app/src/main/java/exh/recs/group/), [Group preview loading](../../app/src/main/java/exh/recs/GroupPreviewLoadCoordinator.kt).

**States to preserve:** loading, partial, loaded, row timeout, row error, cancelled.

<p align="center"><a href="diagrams/guide-flows/feature-and-code-map/group-recommendations.svg"><img src="diagrams/guide-flows/feature-and-code-map/group-recommendations.svg" width="269" alt="Results appear by source. A failed source does not remove results from the others."></a></p>

<p align="center"><img src="visual-guide/group-recommendations.png" width="280" alt="Group recommendations — Review suggestions for a group"></p>
<p align="center"><em>From the v0.8.20-fix5 guide · Review suggestions for a group.</em></p>

## [Ratings and preferences](feature-guides/ratings.md)

Love, Like, Dislike, Not Interested, collections, reversible transitions.

**Code:** [Rating collections](../../app/src/main/java/exh/recs/loved/), [Manga screen model](../../app/src/main/java/eu/kanade/tachiyomi/ui/manga/MangaScreenModel.kt).

**States to preserve:** neutral, loved, liked, disliked, not interested.

<p align="center"><a href="diagrams/how-kmk-works/ratings.svg"><img src="diagrams/how-kmk-works/ratings.svg" width="271" alt="Rating choices change future recommendations."></a></p>

<p align="center"><img src="visual-guide/v0.8.24/group-rating-menu.png" width="280" alt="Ratings and preferences — Set a group rating"></p>
<p align="center"><em>v0.8.24 · Set a group rating.</em></p>

## [Local tracking](feature-guides/local-tracking.md)

Save status, chapter, score and dates without an external account; share progress across participating confirmed versions.

**Code:** [Record chapter progress](../../app/src/main/java/eu/kanade/domain/track/interactor/RecordLocalTrackedChapterProgress.kt), [Import tracker progress](../../app/src/main/java/eu/kanade/domain/track/interactor/SyncLocalTrackingFromExternal.kt), [Local tracker storage](../../data/src/main/java/tachiyomi/data/tracker/LocalTrackerRepositoryImpl.kt).

**States to preserve:** untracked, planned, reading, on hold, completed, dropped, shared, opted out.

<p align="center"><a href="diagrams/local-tracking/linked-record.svg"><img src="diagrams/local-tracking/linked-record.svg" width="253" alt="Manga versions linked through a shared version can keep the same local tracking record."></a></p>

<p align="center"><img src="visual-guide/v0.9.3-dev/local-progress.png" width="280" alt="Local tracking — View the chapter saved on this device"></p>
<p align="center"><em>v0.9.3 development build · sample data · View the chapter saved on this device.</em></p>

## [Tracked manga groups](feature-guides/local-tracking.md#manage-groups-you-already-have)

Open groups from the Library, choose a main source, and review matching manga or same-name groups before merging.

**Code:** [Group management](../../app/src/main/java/exh/recs/links/LinkGroupManagementScreen.kt), [Same-name groups](../../app/src/main/java/exh/recs/links/SameNameGroupsScreen.kt), [Group actions](../../app/src/main/java/exh/recs/links/TrackedMangaGroupActions.kt).

**States to preserve:** list and detail, filtered results, keep apart, merge confirmation, partial failure, undo.

<p align="center"><a href="diagrams/local-tracking/add-version.svg"><img src="diagrams/local-tracking/add-version.svg" width="277" alt="Review and add a matching edition to a tracked group."></a></p>

<p align="center"><img src="visual-guide/v0.9.0/tracked-manga-groups.png" width="280" alt="Tracked manga groups — Open a group or start another one"></p>
<p align="center"><em>v0.9.0 development build · Open a group or start another one.</em></p>

## [Source evaluation](feature-guides/source-evaluation.md)

Evaluate source fit, continue or reassess work, re-check on a schedule, show short explanations.

**Code:** [Source evaluation](../../app/src/main/java/exh/recs/evaluation/).

**States to preserve:** ready, running, partial, completed, cancelled, failed.

<p align="center"><a href="diagrams/source-evaluation/failure-handling.svg"><img src="diagrams/source-evaluation/failure-handling.svg" width="396" alt="A source check can keep results from other sources when one fails."></a></p>

<p align="center"><img src="visual-guide/v0.9.3-dev/check-detail.png" width="280" alt="Source evaluation — Inspect the sample behind a source&#x27;s result"></p>
<p align="center"><em>v0.9.3 development build · Inspect the sample behind a source's result.</em></p>

## [Taste and source-quality diagnostics](feature-guides/source-evaluation.md)

Explain rating-derived tag suggestions, source observations, quality marks, and recovery actions.

**Code:** [Taste and source diagnostics](../../app/src/main/java/exh/recs/settings/RecommendationDiagnosticsSettingsScreen.kt), [Source-quality history](../../app/src/main/java/exh/recs/settings/QualitySignalHistoryScreen.kt).

**States to preserve:** summary, history, limited evidence, marked, cleared.

<p align="center"><a href="diagrams/source-evaluation/read-a-result.svg"><img src="diagrams/source-evaluation/read-a-result.svg" width="269" alt="Read the available signals behind a source check."></a></p>

<p align="center"><img src="visual-guide/v0.9.3-dev/preferred-tags.png" width="280" alt="Taste and source-quality diagnostics — Check the tags you prefer"></p>
<p align="center"><em>v0.9.3 development build · Check the tags you prefer.</em></p>

## [Sources To Try](feature-guides/sources.md)

Suggest non-installed sources from taste and evaluation signals.

**Code:** [Source suggestions](../../app/src/main/java/exh/recs/discovery/), [Recommendation settings](../../app/src/main/java/exh/recs/settings/).

**States to preserve:** loading, suggestions, empty, install screen, unavailable.

<p align="center"><a href="diagrams/guide-flows/feature-and-code-map/sources-to-try.svg"><img src="diagrams/guide-flows/feature-and-code-map/sources-to-try.svg" width="257" alt="Review extensions suggested for your taste before choosing one to install."></a></p>

<p align="center"><img src="visual-guide/sources-to-try-evaluation-mode.png" width="280" alt="Sources To Try — Review suggestions before installing"></p>
<p align="center"><em>From the v0.8.20-fix5 guide · Review suggestions before installing.</em></p>

## [Cross-source matching](feature-guides/versions.md)

Find related versions, create links and groups, choose a primary version.

**Code:** [Same-manga matching](../../app/src/main/java/exh/recs/matching/).

**States to preserve:** searching, candidates, selected, linked, no matches, partial failure.

<p align="center"><a href="diagrams/local-tracking/chapter-match.svg"><img src="diagrams/local-tracking/chapter-match.svg" width="472" alt="Confirm matches between chapters from different versions."></a></p>

<p align="center"><img src="visual-guide/v0.8.24/track-other-versions.png" width="280" alt="Cross-source matching — Compare covers before selecting editions"></p>
<p align="center"><em>v0.8.24 · Compare covers before selecting editions.</em></p>

## [Best Version](feature-guides/versions.md)

Compare linked versions and use **Full preview** to inspect a chapter in the reader. Confirm any library transfer separately.

**Code:** [Best Version](../../app/src/main/java/exh/recs/bestversion/).

**States to preserve:** loading, comparable, preview failed, reader return, insufficient data, confirmed, cancelled, failed.

<p align="center"><a href="diagrams/versions/migration-result.svg"><img src="diagrams/versions/migration-result.svg" width="427" alt="Check which data copied before completing a migration."></a></p>

<p align="center"><img src="visual-guide/v0.9.3/best-version-comparison-phone.png" width="280" alt="Best Version — Check the available chapter on each source"></p>
<p align="center"><em>v0.9.3 · sample data · Check the available chapter on each source.</em></p>

## [Source runtime](feature-guides/troubleshooting.md)

Report recoverable failures for the affected source and preserve cancellation; fatal crashes are not guaranteed to be contained.

**Code:** [Source failure handling](../../app/src/main/java/eu/kanade/tachiyomi/source/SourceRuntime.kt).

**States to preserve:** success, skipped, recoverable failure, cancellation.

<p align="center"><a href="diagrams/recommendations/failed-source.svg"><img src="diagrams/recommendations/failed-source.svg" width="346" alt="A recoverable source failure can be retried alongside usable sources."></a></p>

<p align="center"><img src="visual-guide/v0.8.25/troubleshooting.png" width="280" alt="Source runtime — Review source diagnostics"></p>
<p align="center"><em>v0.8.25 development build · Review source diagnostics.</em></p>

## [Alternate-source reading](feature-guides/reading.md)

Switch both ways within an active source pair, review matching chapters and translation labels, and correct a match; Add to library remains a separate explicit action.

**Code:** [Reader bridge](../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/bridge/), [alternate-source dialog](../../app/src/main/java/eu/kanade/presentation/reader/AlternateSourceReaderDialog.kt).

**States to preserve:** choosing source, choosing chapter, suggested match, corrected match, switched, cancelled, unavailable.

<p align="center"><a href="diagrams/guide-flows/feature-and-code-map/alternate-source-reading.svg"><img src="diagrams/guide-flows/feature-and-code-map/alternate-source-reading.svg" width="267" alt="Choose another source, check the chapter and return to the original source from the reader."></a></p>

<p align="center"><img src="visual-guide/v0.8.23/source-switching-chooser.png" width="280" alt="Alternate-source reading — Select the source you want to try"></p>
<p align="center"><em>v0.8.23 · Select the source you want to try.</em></p>

## [Reader controls](feature-guides/reading.md)

Timer, local schedule, completion prompt, linked-version ratings, jump to last read.

**Code:** [Reader](../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/), [Manga screen model](../../app/src/main/java/eu/kanade/tachiyomi/ui/manga/MangaScreenModel.kt).

**States to preserve:** allowed, restricted, grace, completed, prompt after exit, no read position.

<p align="center"><a href="diagrams/reading/reader-preset.svg"><img src="diagrams/reading/reader-preset.svg" width="335" alt="Reader presets let you apply saved settings to a manga."></a></p>

<p align="center"><img src="visual-guide/v0.9.3-dev/reader-layout.png" width="280" alt="Reader controls — Choose the reader layout"></p>
<p align="center"><em>v0.9.3 development build · Choose the reader layout.</em></p>

## [Downloads](feature-guides/downloads.md)

Choose chapters from one scanlator, keep one copy per chapter number, and look up finished chapters in the chosen download folder.

**Code:** [Scanlator dialog](../../app/src/main/java/eu/kanade/presentation/manga/components/DownloadFromScanlatorDialog.kt), [Manga download actions](../../app/src/main/java/eu/kanade/tachiyomi/ui/manga/MangaScreenModel.kt), [Download folders](../../app/src/main/java/eu/kanade/tachiyomi/data/download/DownloadProvider.kt).

**States to preserve:** no eligible chapters, queued, partially queued with retry, folder unavailable, older shared folder.

<p align="center"><a href="diagrams/guide-flows/feature-and-code-map/downloads.svg"><img src="diagrams/guide-flows/feature-and-code-map/downloads.svg" width="269" alt="Select chapters, queue the eligible ones and find completed files in the download folder."></a></p>

<p align="center"><img src="visual-guide/v0.9.3-dev/choose-scanlator.png" width="280" alt="Downloads — Select a translation team for downloads"></p>
<p align="center"><em>v0.9.3 development build · sample data · Select a translation team for downloads.</em></p>

## [OCR search](feature-guides/ocr.md)

Build and search a local text index for downloaded chapter pages.

**Code:** [OCR](../../app/src/main/java/exh/ocr/), [OCR storage](../../data/src/main/sqldelight/tachiyomi/data/ocr_indexed_page.sq).

**States to preserve:** no index, indexing, searchable, partial, cancelled, failed.

<p align="center"><a href="diagrams/guide-flows/feature-and-code-map/ocr-search.svg"><img src="diagrams/guide-flows/feature-and-code-map/ocr-search.svg" width="262" alt="Index downloaded chapters, search the recognized words and open the matching page."></a></p>

<p align="center"><img src="visual-guide/v0.9.3-dev/ocr-home.png" width="280" alt="OCR search — Make downloaded pages searchable"></p>
<p align="center"><em>v0.9.3 development build · Make downloaded pages searchable.</em></p>

## [Name hiding](feature-guides/sharing.md)

Hide supported source and repository labels; exports and other screens can still reveal names.

**Code:** [Name-hiding helpers](../../app/src/main/java/exh/util/).

**States to preserve:** disabled, enabled, reversible action available, outside action cannot be undone.

<p align="center"><a href="diagrams/guide-flows/feature-and-code-map/name-hiding.svg"><img src="diagrams/guide-flows/feature-and-code-map/name-hiding.svg" width="480" alt="Name hiding changes supported labels. Review the entire screenshot before sharing."></a></p>

<p align="center"><img src="visual-guide/v0.8.24/hide-names-setting.png" width="280" alt="Name hiding — Turn on name hiding"></p>
<p align="center"><em>v0.8.24 · Turn on name hiding.</em></p>

## [Export and diagnostics](feature-guides/sharing.md)

Export through Android's document picker; diagnostic reports limit identifying details but still need review before sharing.

**Code:** [Settings exports](../../app/src/main/java/exh/recs/settings/), [evaluation diagnostics](../../app/src/main/java/exh/recs/evaluation/).

**States to preserve:** ready, chooser, success, cancelled, failed, created-file cleanup.

<p align="center"><a href="diagrams/guide-flows/feature-and-code-map/export-and-diagnostics.svg"><img src="diagrams/guide-flows/feature-and-code-map/export-and-diagnostics.svg" width="480" alt="Check the export result and look for an incomplete file before sharing."></a></p>

<p align="center"><img src="visual-guide/v0.9.3-dev/incomplete-export.png" width="280" alt="Export and diagnostics — Keep or remove the incomplete export"></p>
<p align="center"><em>v0.9.3 development build · sample data · Keep or remove the incomplete export.</em></p>

## [Backup and portability](feature-guides/backups.md)

[Optional sync](feature-guides/backups.md#choose-what-to-sync) lets readers share local tracking or saved For You pages. Test each choice separately, then together. Check that a second device can review conflicts, keep its own feed and receive a saved-page removal after reconnecting.

**Sync code:** [Tracking review and merge](../../app/src/main/java/eu/kanade/tachiyomi/data/sync/optional/OptionalSync.kt) · [Saved pages](../../app/src/main/java/eu/kanade/tachiyomi/data/sync/optional/SavedPages.kt) · [For You menu](../../app/src/main/java/exh/recs/BrowsePersonalRecommendationsTab.kt)

Save supported ratings, settings, linked and preferred versions, source quality and Local Tracking through separate backup choices; evaluation results and run history are excluded.

**Code:** [Backup creation](../../app/src/main/java/eu/kanade/tachiyomi/data/backup/create/), [backup restore](../../app/src/main/java/eu/kanade/tachiyomi/data/backup/restore/), [taste data](../../data/src/main/java/tachiyomi/data/taste/).

**States to preserve:** selected, file created, restored, partial, failed.

<p align="center"><a href="diagrams/backups/preferred-version.svg"><img src="diagrams/backups/preferred-version.svg" width="366" alt="Restore a saved preferred version when it remains valid."></a></p>

<p align="center"><img src="visual-guide/v0.9.3/backup-options.png" width="280" alt="Backup and portability — Select the reading data to back up"></p>
<p align="center"><em>v0.9.3 · Select the reading data to back up.</em></p>

## [Extension operations](feature-guides/extensions.md)

Use the selected installer, manage saved safety restrictions, and export only selected extensions; installation and trust remain separate.

**Code:** [Extension manager and installers](../../app/src/main/java/eu/kanade/tachiyomi/extension/), [APK export](../../app/src/main/java/eu/kanade/tachiyomi/extension/util/ExtensionApkExporter.kt).

**States to preserve:** ready, consent, success, cancelled, failed, created-file cleanup.

<p align="center"><a href="diagrams/extensions/action-result.svg"><img src="diagrams/extensions/action-result.svg" width="295" alt="Check the result after confirming an extension action."></a></p>

<p align="center"><img src="visual-guide/v0.9.3-dev/browse-extensions.png" width="280" alt="Extension operations — Check which extensions have updates"></p>
<p align="center"><em>v0.9.3 development build · Check which extensions have updates.</em></p>

## [Security and integration](feature-guides/safety.md)

Check outside input, report failures without leaking raw details, preserve cancellation, and limit saved changes.

**Code:** [Deep links and WebView](security-and-integration.md), [source runtime](../../app/src/main/java/eu/kanade/tachiyomi/source/SourceRuntime.kt), [Action History](../../app/src/main/java/exh/util/EvaluationModeActionHistoryScreen.kt).

**States to preserve:** accepted, rejected, isolated failure, cancelled, confirmed change.

<p align="center"><a href="diagrams/guide-flows/feature-and-code-map/security-and-integration.svg"><img src="diagrams/guide-flows/feature-and-code-map/security-and-integration.svg" width="480" alt="Supported links open their action. Unrecognized input shows an error."></a></p>

<p align="center"><img src="visual-guide/action-history-undo.png" width="280" alt="Security and integration — Review a reversible change"></p>
<p align="center"><em>From the v0.8.20-fix5 guide · Review a reversible change.</em></p>

## [Komikku FC change history](feature-guides/overview.md)

Present current and historical Komikku FC changes in grouped, readable release families.

**Code:** [Release-note content](../../app/src/main/java/exh/recs/KmkRecsReleaseNotes.kt), [What's New screen](../../app/src/main/java/eu/kanade/tachiyomi/ui/more/KmkRecsWhatsNewScreen.kt).

**States to preserve:** current family, collapsed older family, expanded history, acknowledged.

<p align="center"><a href="diagrams/guide-flows/feature-and-code-map/komikku-fc-change-history.svg"><img src="diagrams/guide-flows/feature-and-code-map/komikku-fc-change-history.svg" width="278" alt="Open What’s New in About to read highlights or expand an earlier release."></a></p>

<p align="center"><img src="visual-guide/v0.9.1/whats-new.png" width="280" alt="Komikku FC change history — Check the feature highlights for a release"></p>
<p align="center"><em>v0.9.1 · Check the feature highlights for a release.</em></p>

## Settings

The **For You** settings list opens **Your taste**, **For You feed**, **Focus modes**, **Find new sources**, **Automatic checks**, **Speed and data**, **Groups and ratings**, and **Troubleshooting**. To check new extensions, open **Find new sources**. **Automatic checks** schedules checks for installed sources. Recommendation and repeat-display choices are saved as settings and checked before use.

<p align="center"><a href="diagrams/recommendation-settings/navigation.svg"><img src="diagrams/recommendation-settings/navigation.svg" width="259" alt="Open Recommendations in Settings, then choose a feature."></a></p>

<p align="center"><img src="visual-guide/v0.9.3-dev/rec-index.png" width="280" alt="Settings — Find the settings for a feature"></p>
<p align="center"><em>v0.9.3 development build · Find the settings for a feature.</em></p>

## Failure behavior

Recoverable source failures can leave other rows available; not every fatal crash can be contained. Cancellation stops further work but can leave completed or partially saved changes. Short error categories are not a guarantee that every report or screenshot hides personal details. A screen that needs a missing extension, network response, tracker account, or Android document provider should explain the unavailable action rather than implying success. Check the feature's guide for its specific failure and recovery choices.

<p align="center"><a href="diagrams/source-evaluation/failure-handling.svg"><img src="diagrams/source-evaluation/failure-handling.svg" width="396" alt="A failed source check does not have to discard successful results."></a></p>

<p align="center"><img src="visual-guide/v0.8.24/for-you-failed-source.png" width="280" alt="Failure behavior — Retry the source that failed"></p>
<p align="center"><em>v0.8.24 · Retry the source that failed.</em></p>

## Known limitation

Bulk preference changes made from For You can be reversed through Action History. The confirmation message does not yet include its own **Undo** button, so the reversal is available but less obvious than it should be.

<p align="center"><a href="diagrams/guide-flows/feature-and-code-map/known-limitation.svg"><img src="diagrams/guide-flows/feature-and-code-map/known-limitation.svg" width="278" alt="Open Action history after a bulk change and look for Undo beside the change."></a></p>

<p align="center"><img src="visual-guide/action-history-undo.png" width="280" alt="Known limitation — Look for Undo beside a recorded change"></p>
<p align="center"><em>From the v0.8.20-fix5 guide · Look for Undo beside a recorded change.</em></p>

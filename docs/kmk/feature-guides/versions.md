# Finding and comparing manga versions

Find the same manga on other sources, confirm the correct matches, and compare their chapters and pages. Looking at another version does not move your library entry; migration needs a separate confirmation.

## Where you find it

On a manga page, tap **More** below the title, then **Find best version**. If the manga is already in a group, its saved versions open right away. Otherwise, check which results are the same manga and tap **Group and compare**. Use **Add a source** to look for more versions later.

Choosing **Group and compare** saves the group even if you leave without copying or migrating. Check the titles and covers before you confirm.

<p align="center"><a href="../diagrams/guide-flows/versions/where-you-find-it.svg"><img src="../diagrams/guide-flows/versions/where-you-find-it.svg" width="431" alt="Diagram for Where you find it"></a></p>

<p align="center"><img src="../visual-guide/v0.8.24/manga-page.png" width="280" alt="Where you find it — Open More below the manga title"></p>
<p align="center"><em>v0.8.24 · Open More below the manga title.</em></p>

<a name="from-the-reader"></a>

## Compare from search or the reader

- **Global Search.** When the same title appears on multiple sources, tap **Compare versions** above the results. Open the saved group or choose matching versions from your search.
- **Reader.** Tap **Compare sources** in the source chooser for the current chapter or in the **Next** list for the following chapter. Tap **Read** to return to the reader with your choice. Copy and migration are unavailable here.

<p align="center"><img src="../visual-guide/v0.8.25/reader-alternate-source-compare-versions.png" width="280" alt="Reader source chooser with the Compare versions action"></p>
<p align="center"><em>v0.8.25 development build · Compare versions was the label in the earlier reader source chooser.</em></p>

Look for **Main version** to identify the group’s main edition. Check the chapter number and translation group on each source. If several teams released the same chapter, tap **Choose a version**. The list opens near that chapter and shows team names when available. For example, if two teams released chapter 42, pick one to start. You can try the other from **Versions** while comparing.

Use **Change chapter** to return to your selection. If the nearest match has a different number, use **Choose chapter** to pick the right one. Use **Retry** if a chapter list fails to load.

<p align="center"><img src="../visual-guide/v0.9.3/best-version-comparison-phone.png" width="300" alt="Source B has chapter 24. Source A lacks it and Source C offers chapter 23."></p>
<p align="center"><em>v0.9.3 · Phone layout with sample chapters. Source B has chapter 24, while Source C offers nearby chapter 23.</em></p>

[See the tablet layout](../visual-guide/v0.9.3/best-version-comparison-tablet.png).

<p align="center"><a href="../diagrams/guide-flows/versions/compare-from-search-or-the-reader.svg"><img src="../diagrams/guide-flows/versions/compare-from-search-or-the-reader.svg" width="293" alt="Diagram for Compare from search or the reader"></a></p>

## Preview pages

| What you want to check | Try this |
| --- | --- |
| Translation | Find the same conversation in both versions. Page numbers can differ. |
| Image quality | Zoom in on small text or thin lines. Use **Fit page** before switching. |
| Missing pages or chapters | Compare the scenes before and after the gap. Check the number before opening a nearby chapter. |

Tap **Compare chapters** beside a matched chapter. In the Fix 1 preview, tall pages fill the width of the comparison on a phone. Drag vertically to read the rest. Pinch over the panel you want to inspect, then drag sideways to line it up and keep scrolling. The zoom and position stay the same from page to page, in both directions. Each version keeps its own zoom, and **Fit page** clears it. In paged mode, the zoom carries over when you turn the page. On a phone, tap a source name to switch versions. Scroll down to see the rest of a tall page. On a wide tablet, you can see both versions side by side. Devices with less memory show one at a time. Use **Versions** to pick a different edition or **Next version** when available to cycle through the others. Each version keeps its place. **Back to versions** returns to the chapter list.

Use the arrows beside the page number to move one page at a time. Tap the page number to jump to a scene. You can also scroll in webtoon mode or swipe across in paged mode. Zoom to check the lettering and use **Fit page** to restore the view. If one page fails, retry that page. Use **Full preview** to open the regular reader with your reader settings. Previewing leaves your reading progress and history as they were.

Tap **Read** to start reading the selected version. When a library transfer is available, tap **Copy or migrate** beside the version you want and check the destination before you confirm.

<p align="center"><img src="../visual-guide/v0.9.3/best-version-controls-tablet-ltr.png" width="600" alt="Back to versions, Versions and Next version controls above a chapter comparison."></p>
<p align="center"><em>v0.9.3 · Comparison controls on a tablet.</em></p>

<p align="center"><img src="../visual-guide/best-version-preview-comparison.png" width="420" alt="Best Version preview showing chapter pages for comparison"></p>
<p align="center"><em>v0.8.20-fix5 · Earlier Best Version preview with source names hidden.</em></p>

<p align="center"><a href="../diagrams/guide-flows/versions/preview-pages.svg"><img src="../diagrams/guide-flows/versions/preview-pages.svg" width="291" alt="Diagram for Preview pages"></a></p>

## Migration result

After a successful transfer, tap **Done** to open the destination. If the transfer stops, check both versions before you retry.

<p align="center"><a href="../diagrams/versions/migration-result.svg"><img src="../diagrams/versions/migration-result.svg" width="460" alt="Confirm Migrate or Copy, save the confirmed relationship, then apply migration steps. Check a failed or partial result before retrying; it does not undo the saved link."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-fix2/migration-complete.png" width="320" alt="Migration complete with a Done button"></p>
<p align="center"><em>v0.9.3-fix2 candidate · Compose example. A completed migration opens the destination when you tap Done.</em></p>

### Before you confirm

**Keep current version** finishes the comparison without starting a transfer. **Copy** keeps the original and its downloads. **Migrate** removes the original from your library if saved. It keeps the original’s downloads unless download removal is enabled. Neither Copy nor Migrate has automatic Undo. Either action can update connected trackers when **Tracking** is enabled. After selecting a transfer, check the impact summary and use **Confirm copy** or **Confirm migration**. Choose **Cancel** to go back.

Both actions refresh the destination’s chapter list and add it to your library if needed. The confirmation lists what else can change with your transfer options. A version outside your library can still have saved progress. Transferring chapters can replace read status, bookmarks, and last-page progress on matching chapters. Transferring categories replaces the destination’s categories. A nonblank note can replace a saved note when **Notes** is enabled. A blank note leaves it in place.

**Copy** sets the destination’s **Date added** to now. **Migrate** uses the original’s date. If the original has no date, Migrate clears the destination’s date or leaves it unset. These date rules apply even with all transfer options off.

<p align="center"><img src="../visual-guide/v0.9.3-dev/copy-or-migrate.png" width="280" alt="Before you confirm — Review which data will move before confirming"></p>
<p align="center"><em>v0.9.3 development build · Sample destination. Choose Copy or Migrate and check the options before confirming.</em></p>

<p align="center"><a href="../diagrams/guide-flows/versions/before-you-confirm.svg"><img src="../diagrams/guide-flows/versions/before-you-confirm.svg" width="480" alt="Diagram for Before you confirm"></a></p>

### After you confirm

**Copy** and **Migrate** group the two versions before transferring data. If both already have groups, those groups merge. If a group changed while you were choosing, check it again. The app respects **Keep apart** and **Not the same manga**.

When **Track a group together** is on, opening or refreshing a linked manga can bring its versions into one local tracker. This can happen even when **Tracking** is off in the transfer options. [Local tracking](local-tracking.md#track-locally-with-your-groups)

If a transfer fails, the link and earlier changes can stay in place. Check both versions and the result message before trying again. If you leave the screen, reopen Best Version from the original title to see the result while the app is still running.

When **Rate a group together** is on, an unrated destination can receive the group’s rating, even outside local tracking. An existing rating stays in place. [Ratings](ratings.md#rate-a-whole-group-at-once)

<p align="center"><a href="../diagrams/guide-flows/versions/after-you-confirm.svg"><img src="../diagrams/guide-flows/versions/after-you-confirm.svg" width="315" alt="Diagram for After you confirm"></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-fix2/migration-interrupted.png" width="320" alt="Interrupted migration says the link was saved and asks you to check both versions"></p>
<p align="center"><em>v0.9.3-fix2 candidate · Compose example. If interrupted, check both editions before trying again.</em></p>

## Data, privacy, and recovery

Back up your library before replacing entries. Supported backups can include the links between versions and your preferred version for a linked group. The comparison can open existing downloads and cached pages. To keep a chapter for offline reading, download it from its manga page. Name hiding replaces source names on screen without changing which manga you compare or choose. A backup cannot undo changes made to a connected tracker account.

Komikku FC handles finding, linking, and comparing versions. If you choose another version, Komikku then takes you through its normal library-migration steps.

<p align="center"><img src="../visual-guide/v0.9.1/create-backup.png" width="280" alt="Data, privacy, and recovery — Back up your library and tracking details before making changes"></p>
<p align="center"><em>v0.9.1 · Back up your library and tracking details before making changes.</em></p>

<p align="center"><a href="../diagrams/guide-flows/versions/data-privacy-and-recovery.svg"><img src="../diagrams/guide-flows/versions/data-privacy-and-recovery.svg" width="270" alt="Diagram for Data, privacy, and recovery"></a></p>

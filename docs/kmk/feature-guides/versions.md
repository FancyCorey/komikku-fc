# Finding and comparing manga versions

Find the same manga on other sources, confirm the correct matches, and compare their chapters and pages. Looking at another version does not move your library entry; migration needs a separate confirmation.

## Where you find it

Open a manga’s rating menu and choose **Group other versions**. Confirm which results are the same manga. **Find Best Version** lets you compare their chapters and pages before choosing whether to replace your library entry.

Find Best Version searches sources available to global search, using your enabled-language and disabled-source settings, and honors your **Results per source** limit. Previously confirmed versions start selected; your title-matching default applies to other results. Your preview sample size and **Avoid first pages in preview** setting control automatic page samples. You can change every selection before confirming the comparison.

## What the workflow helps you decide

The matching screen answers “are these the same manga?” The Best Version screen answers “which confirmed version is more useful to me?” Keeping those questions separate prevents a search result from becoming trusted merely because its title looks similar. The reader can inspect candidates, reject mismatches, compare chapter samples, retry failed previews, and keep the current version without starting migration.

| Action | What it changes |
| --- | --- |
| Group other versions | Select and confirm genuine matches to save their links. Your library entry stays where it is. |
| Choose chapters | Pick samples covering the same part of the story. Only the comparison changes. |
| Review previews | Compare pages; each source's temporary preview can succeed or fail separately. |
| Keep current version | End the comparison without migrating. |
| Select as best version | Review **Migrate**, **Copy**, or **Cancel**. Migrate replaces the current library entry; Copy keeps it too; Cancel applies neither library change. |

## From the reader

**In v0.8.25:** the reader's alternate-source chooser has **Compare versions**, which opens this comparison for the manga you are reading. Each other version shows **Read from this version** instead of Select as best. Choosing it goes back to the reader to pick a chapter on that source. Nothing is migrated, and the comparison does not change your library. **Open in reader** on a comparison card is a preview: it leaves no reading history, no read progress and no tracker update.

<p align="center"><img src="../visual-guide/v0.8.25/best-version-from-reader.png" width="260" alt="Best Version opened from the reader with a note that nothing is migrated"></p>
<p align="center"><em>Best Version opened from the reader; it says nothing is migrated.</em></p>

## What the comparison looks like

<p align="center"><img src="../visual-guide/best-version-chapter-selection.png" width="300" alt="Best Version screen with comparable chapter choices under neutral source labels"></p>
<p align="center"><em>Chapter selection: choose comparable chapters from each version.</em></p>

<p align="center"><img src="../visual-guide/best-version-preview-comparison.png" width="300" alt="Best Version screen with loaded page previews under neutral source labels"></p>
<p align="center"><em>Preview comparison: sample pages from each version side by side.</em></p>

With name hiding enabled, source names appear as neutral labels. Chapter choices and page previews work the same way.

These are older captures and do not show **View in Reader**, which current builds offer on the comparison cards.

## Read a chapter before choosing

Choose **View in Reader** on the current version or another version to inspect its selected chapter. This action is available even when the small previews fail. When you start Best Version from a manga page, it opens the full reader. In v0.8.25, when you start the comparison from an already-open reader, it uses a full-screen preview with page navigation and zoom instead. This keeps your original reader and the comparison available when you go back.

Press **Back** to return to the comparison screen. Opening the reader does not select a best version or start migration. In v0.8.24 this counts as ordinary reading and can update progress. In v0.8.25 it is a preview: it leaves your reading history, chapter progress and trackers unchanged. It also leaves the download queue and automatic downloads alone.

If a candidate's chapter list cannot be loaded, use **Retry** for the failed candidates; successful and unavailable candidates keep their own results. If a chapter cannot be found, choose a chapter from that candidate's own list. A failed thumbnail alone does not mean that the full reader will fail.

## Matching and comparison overview

Find matches, confirm which ones belong together, then compare chapters and pages. Only choose another version if you want to continue to migration or copying. Confirm matches yourself; a similar title is not enough.

## Prepare comparable versions

1. Search from your current manga and select the correct versions.
2. Wait for their chapter lists, then choose samples covering the same part of the story.
3. Read any unavailable or failure message. Choose another chapter, or retry a failed list when offered.

A missing chapter or preview is displayed as unavailable; it is not treated as a failed migration.

Automatic chapter matching helps you find a starting point; it does not guarantee that two translations divide the story into the same chapters. When numbering or availability differs, choose a chapter that covers the same part of the story. A failure from one source does not stop you comparing the others.

## Check pages or open the reader

Compare loaded previews or open them full screen. Use **Retry failed previews** to retry the failed versions, or **View in Reader** to inspect the full chapter. If the chapter cannot open there either, read the message and choose another chapter or source. Press Back to return to comparison; see [Read a chapter before choosing](#read-a-chapter-before-choosing).

Each linked version tracks its own preview. If one preview fails, the other comparisons remain visible.

## Migration result

<img src="../diagrams/versions/migration-result.svg" width="460" alt="Confirm Migrate or Copy, save the confirmed relationship, then apply migration steps. Check a failed or partial result before retrying; it does not undo the saved link.">

### Before you confirm

**Keep current version** finishes the comparison without starting a transfer. **Copy** keeps the original and its downloads. **Migrate** removes the original from your library if saved. It keeps the original’s downloads unless download removal is enabled. Neither Copy nor Migrate has automatic Undo. Either action can update connected trackers when **Tracking** is enabled. Choose **Cancel** to return to the comparison.

Both actions refresh the destination’s chapter list and add it to your library if needed. The confirmation lists what else can change with your transfer options. A version outside your library can still have saved progress. Transferring chapters can replace read status, bookmarks, and last-page progress on matching chapters. Transferring categories replaces the destination’s categories. A nonblank note can replace a saved note when **Notes** is enabled. A blank note leaves it in place.

**Copy** sets the destination’s **Date added** to now. **Migrate** uses the original’s date. If the original has no date, Migrate clears the destination’s date or leaves it unset. These date rules apply even with all transfer options off.

### After you confirm

Both actions link the selected version to the original before transferring data. If the original has a group, the selected version joins it. Otherwise Best Version uses the selected version’s group if it has one, or starts a new group. If both versions are already in separate confirmed groups, confirming Copy or Migrate combines both groups into the original’s group. That group keeps its primary, or takes the other group’s primary if it has none. If the groups changed, are kept apart, or still need identity confirmation, review them before trying again.

When **Track linked versions together** is on, opening or refreshing a linked manga can bring its versions into one local tracker. This can happen even when **Tracking** is off in the transfer options. [Local tracking](local-tracking.md#track-locally-with-your-groups)

If a transfer fails, the link and earlier changes can stay in place. Check both versions and the result message before trying again. If you leave the screen, reopen Best Version from the original title to see the result while the app is still running.

When **Rate linked versions together** is on, an unrated destination can receive the group’s rating, even outside local tracking. An existing rating stays in place. [Ratings](ratings.md#rate-a-whole-group-at-once)

## Data, privacy, and recovery

Back up your library before replacing entries. Supported backups can include the links between versions and your preferred version for a linked group. Small page previews are not downloaded chapters for offline reading. Name hiding replaces source names on screen without changing which manga you compare or choose. A backup cannot undo changes made to a connected tracker account.

Komikku FC handles finding, linking, and comparing versions. If you choose another version, Komikku then takes you through its normal library-migration steps.

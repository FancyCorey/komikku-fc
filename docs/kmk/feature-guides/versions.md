# Finding and comparing manga versions

Find the same manga on other sources, confirm the correct matches, and compare their chapters and pages. Looking at another version does not move your library entry; migration needs a separate confirmation.

## Where you find it

On a manga page, tap **More** below the title, then **Find best version**. If the manga is already in a group, its saved versions open right away. Otherwise, check which results are the same manga and tap **Group and compare**. Use **Add a source** to look for more versions later.

## Compare from search or the reader

- **Global Search.** When the same title appears on multiple sources, tap **Compare versions** above the results. Open the saved group or choose matching versions from your search.
- **Reader.** Open the source chooser and tap **Compare versions** to compare your current chapter. If **Next** offers other sources, use **Compare versions** to check the next chapter. Use **Continue** when you already know which source to read.

The comparison shows the chapter, source, and translation group when known. If a source uses different chapter numbers, use **Choose chapter** and check the number shown before you tap **Read**. If a chapter list fails to load, tap **Retry**. The other results stay available.

<p align="center"><img src="../visual-guide/v0.9.2/best-version-comparison-phone.png" width="320" alt="Phone comparison with a missing chapter, an exact match and a chapter to check manually"></p>

*v0.9.2. In this screenshot, **Preview** is the button now called **Compare chapter**.*

[See the tablet layout from the same version](../visual-guide/v0.9.2/best-version-comparison-tablet.png).

## Preview pages

Tap **Compare chapter** to open the matched chapter. Use **Next version** to try another source or **Versions** to pick one. Phones show one source at a time. A wide tablet can show two side by side. Each version keeps its place when you switch.

Use the arrows beside the page number to move one page at a time. Tap the page number to jump to a scene. You can also scroll in webtoon mode or swipe across in paged mode. Zoom to check the lettering and use **Fit page** to restore the view. If one page fails, retry that page. Use **Full preview** to open the regular reader with your reader settings. Previewing leaves your reading progress and history as they were.

Tap **Read** to start reading the selected version. When a library transfer is available, tap **Copy or migrate** beside the version you want and check the destination before you confirm.

## Migration result

<img src="../diagrams/versions/migration-result.svg" width="460" alt="Confirm Migrate or Copy, save the confirmed relationship, then apply migration steps. Check a failed or partial result before retrying; it does not undo the saved link.">

### Before you confirm

**Keep current version** finishes the comparison without starting a transfer. **Copy** keeps the original and its downloads. **Migrate** removes the original from your library if saved. It keeps the original’s downloads unless download removal is enabled. Neither Copy nor Migrate has automatic Undo. Either action can update connected trackers when **Tracking** is enabled. Choose **Cancel** to return to the comparison.

Both actions refresh the destination’s chapter list and add it to your library if needed. The confirmation lists what else can change with your transfer options. A version outside your library can still have saved progress. Transferring chapters can replace read status, bookmarks, and last-page progress on matching chapters. Transferring categories replaces the destination’s categories. A nonblank note can replace a saved note when **Notes** is enabled. A blank note leaves it in place.

**Copy** sets the destination’s **Date added** to now. **Migrate** uses the original’s date. If the original has no date, Migrate clears the destination’s date or leaves it unset. These date rules apply even with all transfer options off.

### After you confirm

Both actions link the selected version to the original before transferring data. If the original has a group, the selected version joins it. Otherwise Best Version uses the selected version’s group if it has one, or starts a new group. If both versions are already in separate confirmed groups, confirming Copy or Migrate combines both groups into the original’s group. That group keeps its primary, or takes the other group’s primary if it has none. If the groups changed, are kept apart, or still need identity confirmation, review them before trying again.

When **Track a group together** is on, opening or refreshing a linked manga can bring its versions into one local tracker. This can happen even when **Tracking** is off in the transfer options. [Local tracking](local-tracking.md#track-locally-with-your-groups)

If a transfer fails, the link and earlier changes can stay in place. Check both versions and the result message before trying again. If you leave the screen, reopen Best Version from the original title to see the result while the app is still running.

When **Rate a group together** is on, an unrated destination can receive the group’s rating, even outside local tracking. An existing rating stays in place. [Ratings](ratings.md#rate-a-whole-group-at-once)

## Data, privacy, and recovery

Back up your library before replacing entries. Supported backups can include the links between versions and your preferred version for a linked group. The comparison can open existing downloads and cached pages. To keep a chapter for offline reading, download it from its manga page. Name hiding replaces source names on screen without changing which manga you compare or choose. A backup cannot undo changes made to a connected tracker account.

Komikku FC handles finding, linking, and comparing versions. If you choose another version, Komikku then takes you through its normal library-migration steps.

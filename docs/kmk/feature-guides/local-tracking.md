# Local tracking

Local tracking remembers your reading status and chapter progress in Komikku FC. You do not need a MyAnimeList, AniList, or other tracking account.

## Open your progress

1. Open a manga and select **Trackers**.
2. Find its **Local tracking** entry. Tracked versions show **Your progress**. For an untracked version, tap **Track locally**. With **Start tracking when you rate a manga** enabled, saving Love, Like, or Dislike can also start local tracking.
3. Select the reading status, chapter number, score, or date to change it. In v0.9.0, chapter numbers and scores accept either a period or your decimal separator. An invalid entry stays in the field for correction. Clear the field to remove the saved value.

<p align="center"><img src="../visual-guide/v0.9.3-dev/local-progress.png" width="320" alt="Your progress with Status, Chapter, Score, Start date and Finish date fields"></p>
<p align="center"><em>v0.9.3 development build · Sample manga with chapter 4 saved under Your progress.</em></p>

The chapter picker lets you scroll to a chapter. You can also enter a number, including zero or a decimal such as `4.1`.

The tracking sheet and Local tracking details show the same start and finish dates. You can choose the same day for both, and saving only a score keeps your saved dates. Dates based on a recorded time can show a different day if you change your device's time zone. This can also affect a date you picked to match an automatically recorded one.

```mermaid
%%{init: {"flowchart": {"nodeSpacing": 16, "rankSpacing": 34, "padding": 8, "wrappingWidth": 125}}}%%
flowchart TD
    A["Open manga and tap Trackers"] --> B{"Your progress shown?"}
    B -->|Yes| D["Tap a field to edit it"]
    B -->|No| C["Tap Track locally"] --> D
```

## Remove local tracking from one version

Open that manga’s **Trackers**, tap **Remove local tracking** under **Your progress**, then confirm. This version stops tracking locally. Other versions keep their local tracking, and the group, rating, connected trackers, and library entries stay as they are. To start tracking this version again, open **Trackers** and choose **Track locally**.

<p align="center"><img src="../visual-guide/v0.9.3-dev/remove-local-tracking.png" width="280" alt="Remove local tracking from one version — Confirm removal for this version only"></p>
<p align="center"><em>v0.9.3 development build · sample data · Confirm removal for this version only.</em></p>

Include **Local tracking** when creating and restoring a [file backup](backups.md#restore-and-check-the-result) to carry this removal to another device. If that device already has a choice for the same version, restore keeps its current choice.

```mermaid
%%{init: {"flowchart": {"nodeSpacing": 16, "rankSpacing": 34, "padding": 8, "wrappingWidth": 125}}}%%
flowchart TD
    A["Tap Remove local tracking"] --> B{"Confirm removal?"}
    B -->|Cancel| C["Keep this version tracked"]
    B -->|Confirm| D["Stop tracking this version"]
    D --> E["Other versions keep their tracking"]
```

## Track a Local source folder

Open a manga from **Local**, open **Trackers**, and tap **Track locally**. The folder keeps its own reading status and chapter progress.

<p align="center"><img src="../visual-guide/v0.9.3-dev/track-local-folder.png" width="280" alt="Track a Local source folder — Tap Track locally on the folder&#x27;s tracking sheet"></p>
<p align="center"><em>v0.9.3 development build · sample data · Tap Track locally on the folder's tracking sheet.</em></p>

Include **Local tracking** when you create a file backup. Use Komikku FC v0.9.0 or later to restore this folder's tracking. Older versions such as v0.8.25 can't restore it.

```mermaid
%%{init: {"flowchart": {"nodeSpacing": 16, "rankSpacing": 34, "padding": 8, "wrappingWidth": 125}}}%%
flowchart TD
    A["Local source"] --> B["Manga folder"]
    B --> C["Chapters in that folder"]
    B --> D["Track locally"]
    D --> E["Reading status and progress for that folder"]
```

## Keep another source caught up

A linked version is the same manga from another source that you have confirmed belongs with this one. It is not an app version or software update.

<p align="center"><img src="../visual-guide/v0.8.23/local-tracking-refresh-read-markers.png" width="280" alt="Keep another source caught up — Check the read markers in the other version after refreshing"></p>
<p align="center"><em>v0.8.23 · Check the read markers in the other version after refreshing.</em></p>

When you open or refresh a manga, the app applies its saved local progress to the chapters available for that version. This also works when checking connected external trackers is turned off.

With **Share progress across a group** enabled, participating confirmed versions can also catch up with progress recorded on another version. For example, if you read through chapter 15 on one source, opening or refreshing a linked version can mark its chapters through the matching point as read. This does not send an update to an outside tracker account.

The app first looks for an available chapter match you confirmed. If there is no match, or its chapter is missing from this source, it uses the highest available chapter number at or below your saved progress.

For example:

- Saved progress is 15, but the source has 14 and 16: mark through 14, not 16.
- Saved progress is 126, but the source ends at 110: mark available chapters through 110 and keep shared progress at 126.

Recognized decimal numbers such as 4.1 count too. Multiple translations with the same number can all be marked read through that point.

<img src="../diagrams/local-tracking/chapter-match.svg" width="460" alt="Use an available confirmed chapter match first; otherwise use the highest available chapter number at or below saved progress.">

A chapter match you previously confirmed takes priority over comparing numbers. If two sources use different numbering, the matched chapter can therefore have a different number. Unnumbered chapters need an identifiable chapter match; the app cannot reliably guess their place from the title alone. No matching available chapter means there may be nothing to mark yet.

Sources sometimes number chapters differently or offer several translations of the same chapter. Check the selected chapter when switching sources rather than assuming every source uses the same numbers.

When switching sources, the chapter chooser selects the first available chapter with the same number. If there is no exact match, it selects the closest available number; equally close numbers favor the lower chapter. Several translations can share a number. The translation group's name appears when the source supplies it, so you can choose another entry before opening it. The automatic choice is not a judgment of translation quality.

### Versions linked through another version

When your settings let confirmed sources share local tracking, a match can connect versions through a third source. For example, if you confirmed A = B and B = C, then A, B, and C share one record even though you never confirmed A = C directly. Opening or refreshing any of them gathers its already-linked versions, so progress does not wait for you to open one particular version.

When local tracking starts, it begins at the chapter you read most recently on any linked version. If the latest history entry points to a chapter that disappeared, the app looks for the most recent read it can still find. If chapters are marked read further than that on any linked version, it starts there instead. Chapters can be marked read by hand, from a backup, or from a tracker.

<img src="../diagrams/local-tracking/linked-record.svg" width="281" alt="Confirm A with B and B with C; all three versions share one local-tracking record.">

<p align="center"><img src="../visual-guide/v0.9.3-dev/tracking-middle.png" width="280" alt="Tracking settings with Share progress across a group enabled"></p>
<p align="center"><em>v0.9.3 development build · Turn on Share progress across a group to apply saved progress to participating sources.</em></p>

### When you add another source

Choosing **Track on other sources** in a manga's **Trackers**, adding a manga to a group, creating a group, or merging groups can share the group’s saved data without opening each source. The app links existing tracker entries locally. A separate sync can still contact the tracker, and loading missing chapters requires the manga source:

- Grouping confirms the sources as the same manga. If local tracking sharing is enabled and a source is already tracked, the confirmed sources can join that local record.
- With **Rate a group together** on, a newly joined source without a rating can receive the group’s rating. A rating you already set is kept.
- An existing tracker entry can be shared with sources that do not have an entry on that service, when **Track a group together** is on.
- Saved progress is applied where the app can match it to available chapters. For newly linked sources with no chapter list, the app tries to fetch chapters in the background and then applies progress. A source error or a missing match can leave progress unset on that source.

<img src="../diagrams/local-tracking/add-version.svg" width="300" alt="After confirmation, sharing follows your settings. Existing records can be shared, and sources need a chapter match to show saved progress.">

Opening a manga, using **Track on other sources** and refreshing a tracker apply saved progress to that manga’s linked record. Library updates and restores can reconcile records across the library.

Copying a chapter from another source never changes a status you chose. **On hold** and **Dropped** stay set; only you change them, or reading on this device.

After a library update, the app also refreshes the tracker of each group once when **Sync reading progress from connected trackers** is on, so progress made on any source reaches the others without opening them.

<p align="center"><img src="../visual-guide/v0.9.3-dev/group-sharing.png" width="280" alt="When you add another source — Check Track a group together before adding another source"></p>
<p align="center"><em>v0.9.3 development build · Check Track a group together before adding another source.</em></p>

### Join a group with Add here

1. Open the manga’s **Trackers** and choose **Track on other sources**.
2. If **Already in your groups** appears above the search results, check the group name and source count. Tap **Add here** beside the group that holds the same manga. This adds the manga you opened. You can do it before selecting any search results.
3. To add more versions to the group, select them from the results below. Tap the button showing the count, for example **Track 2 other sources**.

<p align="center"><img src="../visual-guide/v0.9.3-dev/add-here.png" width="280" alt="Join a group with Add here — Check the group name before choosing Add here"></p>
<p align="center"><em>v0.9.3 development build · sample data · Check the group name before choosing Add here.</em></p>

If the manga was untracked, joining starts local tracking. With **Track a group together** on, it uses a confirmed version’s local tracker if one exists. Otherwise it starts its own tracker with the chosen status. Rating and progress sharing follow your settings and apply to confirmed versions. A saved **Not the same manga** decision can block the join.

If the group changed before you tapped, choose again from the updated list. If the group was saved but local tracking didn’t finish, tap **Retry setup**. If only sharing stopped, tap **Retry**. Both buttons resume the work on this screen.

**Group the same manga automatically** is on by default in **Recommendation Settings > Groups and ratings**. An eligible manga you open or see in For You can join a single existing group with the same title, ignoring case and extra spaces. The app skips ambiguous matches, groups that already contain that source, separate local trackers that would need to be merged, and matches you marked **Not the same manga** or **Keep apart**. Use **Undo grouping** on the manga page or **Undo** on the [For You notice](recommendations.md#when-for-you-adds-manga-to-your-groups). Undo also prevents that match from being added again automatically.

If **Already in your groups** doesn’t appear, you can also open **Library > Tracked manga groups**, select the group and choose **Add a source**. This works for manga in your library even when no sources are enabled for search. Use **Move** if the manga is already in another group.

When you select versions in **Track on other sources** or share a rating, you confirm they belong together. If they’re in different groups, the groups merge. Your sharing settings still apply.

If you marked two versions **Not the same manga** or chose **Keep apart**, the app won’t combine them. Review the group before trying again.

After tracking, you return to the previous screen. If sharing couldn’t finish, open the group and choose **Sync group**.

```mermaid
%%{init: {"flowchart": {"nodeSpacing": 16, "rankSpacing": 34, "padding": 8, "wrappingWidth": 125}}}%%
flowchart TD
    A["Track on other sources"] --> B{"Same manga under Already in your groups?"}
    B -->|Yes| C["Check the group and tap Add here"]
    B -->|No| D["Search for other versions"]
    C --> E{"What does the result say?"}
    E -->|Setup stopped| G["Tap Retry setup"]
    E -->|Sharing stopped| H["Tap Retry"]
    E -->|Saved| F["Check the group"]
```

## Track several manga from For You

Hold a manga in **For You**, then select the others and tap **Track locally** in the bottom bar. Titles under **Not in a group** are shown first. **Already tracked** means the edition already has a tracking record. Tap **Find group** to join an existing group. To search other sources and build a new group from the versions you pick, tap **Create a group**.

<p align="center"><img src="../visual-guide/v0.9.2/for-you-track-locally-phone.png" width="320" alt="For You selection bar with Track locally, Rate and More"></p>
<p align="center"><em>v0.9.2 candidate · Phone toolbar showing Track locally after you select manga.</em></p>

[See the selection bar at tablet width](../visual-guide/v0.9.2/for-you-track-locally-tablet.png).

Check the cover, title and source before choosing a group. A version can have its own local tracking record while it is outside a group. After starting a batch, you can go back to For You while tracking continues. Tap **View progress** or **View results** to open the same batch. Tap **Done** when you finish reviewing the results. After **Create a group**, you return to the batch when tracking is finished. If a version needs your attention, **Tracking results** explains what happened.

```mermaid
flowchart TD
    A["Hold a title and select more"] --> B["Tap Track locally"]
    B --> C["Check groups and start tracking"]
    C --> D["Return via View progress or View results"]
    D --> E["Review Tracking results and tap Done"]
```

### Track locally with your groups

For a manga outside **Local**, **Track locally** offers matching groups when the manga is on its own.

- The group with the manga's name, or one of its other names, is already chosen. **Add to group** joins it and gives the manga the group's local tracking, with **Undo**.
- If every source in two saved groups is linked by confirmed matches, the picker shows one choice. Tracking into that choice combines the groups. Opening the picker alone keeps them as they are.
- When several groups still share the name, you choose which one to join. The group on your rated lists comes first, and each says whether it is **in your rated lists** or **not in your rated lists**.
- Groups with a close name come after and are never chosen for you. Search finds any group by any of its names.
- A group holding a title you marked **Not the same manga** as this one cannot be chosen.
- **On its own** tracks only this manga. **Track locally** uses this option when no group matches. If automatic tracking status is off, pick a status to start. Cancelling leaves this manga unchanged. Use **Track on other sources** to add sources later.

In the library or a rated list, select several manga and choose **More > Track locally**. In For You, **Track locally** is in the bottom bar.

- Tap **Choose a group** to pick a saved group. If several groups share a name, **Review groups with this name** shows their members before you decide whether to merge.
- Manga without a group are tracked on their own when you tap **Track**. Choose **Track on other sources** to find more versions. You can still search your groups by another name. Your other choices stay in place when you return.
- Choose **Skip** to leave out a manga or **Include** to put it back in the batch. The tracking button shows how many manga are ready.
- If a manga is in the wrong group, tap **Already in** or open the row’s menu. Choose **Move to another group** to pick the right one, or **Remove from group** to take it out. This is saved straight away and works whether or not the manga is tracked yet. A manga you remove keeps its tracking on its own. Tap **Undo** to put it back.

When the batch finishes, check which manga were newly tracked, already tracked, or still need your attention. If you cancel a status prompt, earlier changes stay saved. Tap **Done** to go back.

If tracking setup stops after a manga joins a group, the membership is already saved. For one manga, choose **Retry setup** in its open Trackers dialog, or **Undo** to reverse the join. For a batch, tap **Retry setup** on the affected row. Other rows keep their results.

<p align="center"><img src="../visual-guide/v0.9.3-dev/pick-tracked-group.png" width="300" alt="Track locally with your groups — Check the selected group and tap Add to group"></p>
<p align="center"><em>v0.9.3 development build · sample data · Check the selected group and tap Add to group.</em></p>

```mermaid
%%{init: {"flowchart": {"nodeSpacing": 16, "rankSpacing": 34, "padding": 8, "wrappingWidth": 125}}}%%
flowchart TD
    A["Tap Track locally"] --> B{"Which group fits?"}
    B -->|Confirmed choice| C["Select the group and tap Add to group"]
    B -->|No match or prefer separate tracking| D["Track on its own"]
    B -->|Unsure in a batch| E["Skip this row and review later"]
```

### Manage groups you already have

To start a group, open **New group** and pick editions. Use **Search sources** to pick manga outside your library. With one pick, **Find other versions** looks for more editions of that manga. Open **Review group** to see the editions and what happens to their tracking before you save.

Existing tracking keeps its status and progress. Turn on **Start local tracking for untracked editions** on the review page if you want to start tracking the eligible editions. You can also use **Start tracking** later from the saved group.

A group holds the same manga on several sources. From a manga's **Trackers**, tap **Manga group** to open its group. For a manga that is not in a group, you can choose an existing group or create one.

Open **Library → Tracked manga groups** and search for a title. Saved groups can include manga you haven’t rated or tracked locally. Titles you track locally on their own appear under **Locally tracked (no group)**. Groups show as a cover grid, like the library, with the number of sources and your chapter on each cover; the button at the top switches to a list, where each row also shows the rating and reading status. Use the filters under the search box to show only **Reading**, **Plan to read**, **Completed**, **Love**, **Like**, **Dislike** or **Not interested**. To merge groups, long-press one, tap the others, then choose **Merge**: the group with the most sources stays unless you pick another, and **Undo merge** reverses it. If artwork is hidden or missing, use the title and source count to identify it. **New group** lets you choose editions from your library or search across sources. Select a group to open it. On wide screens the list stays beside the selected group.

<p align="center"><img src="../visual-guide/v0.9.0/tracked-manga-groups.png" width="360" alt="Tracked manga groups with Search groups, status filters, a Tidy up card with Review, and a New group button"></p>
<p align="center"><em>v0.9.0 development build · Search and filter your groups. When Tidy up appears, tap Review to check possible matches.</em></p>

- The group page shows its cover and title, a rating and progress summary, and **Open manga**. Each source row shows the title and source, and **Main** marks the Main source. When two copies on one source share a name, the second reads **Source 2**.
- Tap a source's cover or title to open its manga page. Go back to compare another source. Use the three dots beside a source to choose **Use as main**, **Move** or **Remove**. If only the link is saved, tapping the row opens that manga through its installed source. The Main source supplies the group’s title and cover. A version from a missing source can still show a custom cover or a copy the app already saved. See [Missing-source covers](troubleshooting.md#a-cover-is-missing-after-removing-an-extension).
- When the Main source has no cover, or its picture fails to load, the group shows the next source's cover.
- If the Main source is no longer installed, another available version becomes Main if there is one. The original version stays in the group. When its source returns, it becomes Main again unless you chose a different Main in the meantime.
- **Add a source** adds manga from your library to the group. For sources that aren’t in your library, choose **Search other sources**, select the matches and confirm. The group menu offers **Sync group**, **Merge with another group** and **Split up group**. Sharing uses your existing settings.
- **Move** changes one source. **Merge with another group** combines the groups. Both have a search box, filled in with the first word of the title. Check which group stays before confirming. Use the named **Undo** action to reverse your last group edit while it is available.
- If you marked two titles **Not the same manga**, grouping never overrules it. Adding, moving or merging them asks first: **Confirm same manga** if they are the same after all, **Keep apart** if not, and nothing is linked until you choose. **Sync group** stops for that group until you resolve the mismatch; it does not share with only part of the group.
- If the sharing action reports a failure, use **Retry**. If progress still has not caught up after a background fetch, open the source to check whether its chapter list is available.
- **Remove**, **Move**, **Split up group** and **Undo** take back the "same manga" confirmation that grouping made. A confirmation you made yourself, or a decision you changed since, is kept.
- When removing a source splits its local tracker from the group, both trackers keep their saved progress and can advance independently. The removed source keeps its rating, dates and lists, and chapters already marked read stay read. Moving a source first separates it from the old group, then joins it to the new one. **Undo** brings the groups back together using their current progress, including reading done since removal. Sources that still point to the same external tracker entry continue to share progress on that service.

If an action fails, check which titles are still in the group before retrying. If the group looks right but progress has not caught up, choose **Sync group**.

```mermaid
%%{init: {"flowchart": {"nodeSpacing": 16, "rankSpacing": 34, "padding": 8, "wrappingWidth": 125}}}%%
flowchart TD
    A["Open a saved group"] --> B{"What do you want to change?"}
    B -->|Group title and cover| C["Use as main on a source"]
    B -->|Group membership| D["Add a source, Move or Remove"]
    B -->|Sharing fell behind| E["Sync group"]
```

### Tidy up

When there is something to review, a **Tidy up** card at the top of **Tracked manga groups** shows how many library manga may belong to a group and how many groups share a name. Tap **Review** to start. The card is hidden when there is nothing to review.

- **Find matching manga** suggests groups for manga in your library. Names whose numbers differ, such as volume 1 and volume 11, are never offered. Covers help you compare. **Same name as a group** lists exact matches, which start checked; **Similar names** lists close ones for you to check. Tap **Change** to pick a different group, or uncheck a title to leave it alone. Tap **Add to groups** to apply your choices. If there are no matches, your existing groups stay as they are.

<p align="center"><img src="../visual-guide/v0.8.25/group-library-automatically.png" width="280" alt="Tidy up — Review suggested matches before grouping library entries"></p>
<p align="center"><em>v0.8.25 development build · Earlier review screen. Check or change suggestions before applying them.</em></p>

```mermaid
flowchart TD
    A["Tidy up shows suggestions"] --> B["Tap Review"]
    B --> C["Compare each manga with its suggested group"]
    C --> D["Keep, Change or uncheck each suggestion"]
    D --> E["Tap Add to groups"]
```

### Review groups with the same name

Open **Groups with the same name** from the Tidy up card to review groups that share a title or an alternate name. A group with no rated manga can appear here even if you have never seen it in a rated list.

1. Compare the groups by their Main covers, names, and source counts. Tap **Open group** to see each source and its own cover.
2. Choose **Keep this** for the group you want to keep. The app initially picks the one with the most rated sources and checks the other eligible groups. Untick any you want to keep separate. If two groups contain sources you marked **Not the same manga**, uncheck one before merging.
3. To handle several titles at once, tap **Merge all matching groups** at the bottom. It merges only groups whose names are exactly the same, and asks first with the count. Matches found by an alternate name are merged one at a time from their own card. Each title keeps its own group. If two matches compete for the same group, the app shows what it left for you to decide.
4. To handle just one title, tap **Merge** on its card. If the sources joined but sharing their ratings or tracking stopped, tap **Retry**.

During a bulk merge, the screen shows the current title and how many titles are in the batch. You can leave this screen and return while the app is running. Closing the app completely can stop unfinished work. Reopen the review and use **Refresh** to see what still needs merging. A title can finish merging even if sharing its rating or tracking needs another try.

**Undo all merges** restores the original groups and their Main sources. If you see **Grouping restored** with **Finish restoring groups**, tap it to finish updating the same-manga confirmations and shared ratings or progress. If you have since changed the groups or confirmations, the app keeps those edits. This recovery is available during the same app session.

If the groups represent different manga, choose **Keep apart** to hide the suggestion. To bring it back, open the kept-apart list and choose **Review again**.

<p align="center"><img src="../visual-guide/v0.9.3-dev/same-review.png" width="280" alt="Review groups with the same name — Compare the groups and their sources before merging"></p>
<p align="center"><em>v0.9.3 development build · sample data · Compare the groups and their sources before merging.</em></p>

```mermaid
%%{init: {"flowchart": {"nodeSpacing": 16, "rankSpacing": 34, "padding": 8, "wrappingWidth": 125}}}%%
flowchart TD
    A["Compare Main covers and sources"] --> B{"Same manga?"}
    B -->|Yes| C["Choose Keep this and check matches"]
    C --> D["Merge the checked groups"]
    B -->|Different manga| E["Keep apart"]
```

### Stop sharing with one source

1. Select the manga title in its **Local tracking** entry to open **Confirmed sources**, which lists its confirmed sources. Selecting one there opens its full manga page. **Track on other sources**, below the entry, is a separate search for more sources.
2. Find the source you want to keep separate.
3. Clear **Keep reading progress in sync** for that source. Select it again to rejoin progress sharing.

<p align="center"><img src="../visual-guide/v0.8.24/confirmed-versions.png" width="260" alt="Confirmed versions dialog with Keep reading progress in sync for each version"></p>
<p align="center"><em>v0.8.24 · Earlier layout titled Confirmed versions. Use the checkbox beside a source to change its progress sharing.</em></p>

This changes progress sharing for that source, not your rating, whether the manga is in your library, or an external tracker account.

```mermaid
%%{init: {"flowchart": {"nodeSpacing": 16, "rankSpacing": 34, "padding": 8, "wrappingWidth": 125}}}%%
flowchart TD
    A["Tap the title in Local tracking"] --> B["Confirmed sources"]
    B --> C{"Keep reading progress in sync?"}
    C -->|Checked| D["This source participates"]
    C -->|Cleared| E["This source stays separate for progress"]
```

### Review same-manga matches

Open **Recommendation Settings > Groups and ratings > Review same-manga matches**. Compare each edition by its cover, title, and source. Use the arrows to move between pages or jump to the first or last page. The page count updates after a refresh.

<p align="center"><img src="../visual-guide/v0.9.3-dev/main-source-and-review.png" width="280" alt="Review same-manga matches — Open Review same-manga matches under Groups and ratings"></p>
<p align="center"><em>v0.9.3 development build · Open Review same-manga matches under Groups and ratings.</em></p>

```mermaid
flowchart TD
    A["Groups and ratings"] --> B["Review same-manga matches"]
    B --> C["Compare covers, titles and sources"]
    C --> D["Use arrows to review another page"]
    D --> E["Refresh to update the page count"]
```

## Change automatic behavior

Open **Settings > Tracking**, or select the settings icon beside the local tracker.

| Setting | What it changes |
| --- | --- |
| Open track menu on adding to library | Opens the tracker menu after adding a manga when you have a connected tracker account. Opening the menu does not by itself select an external match. |
| Update progress after reading | Sends chapters you read to connected tracking services. This is off by default and separate from local progress sharing. |
| Update progress when marked as read | Chooses Always, Ask, or Never for sending newer progress when you manually mark chapters read. With Ask, accept the update message to send it; dismissing the message leaves that update unsent. |
| Start tracking when you rate a manga | Creates local tracking when you rate a manga, so you do not need to start it separately. |
| Share progress across a group | Keeps participating, confirmed copies of the same manga caught up with local progress. |
| Update local progress from trackers | Uses a higher chapter reported by a connected tracker to bring local progress forward. |
| Sync reading progress from connected trackers | Uses connected trackers' newer progress to mark chapters read, and enables automatic tracker checks when you open a manga. Manual refresh can still upload with this off. |
| Match progress when chapter numbers differ | Uses reading order when importing tracker progress from a source whose numbering starts later. Turn it off to compare chapter numbers only. |
| Select entries using source metadata | When adding an external tracker, tries the tracker link supplied by the manga source before opening title search. If that match cannot be registered, title search still opens. This does not confirm links between local manga versions. |

**Match progress when chapter numbers differ** applies to importing external-tracker progress. It first tries chapter numbers. Reading order is a fallback for whole-number progress when the source's main chapters start above 1 and are consecutive through that position. It does not automatically convert every numbering difference between linked local versions.

Local tracking and external tracker accounts are separate. Sending chapters you read to a connected service is controlled by **Update progress after reading**; sharing local progress does not enable that setting for you.

<p align="center"><img src="../visual-guide/v0.9.3-dev/tracking-top.png" width="280" alt="Change automatic behavior — Choose when reading progress goes to your trackers"></p>
<p align="center"><em>v0.9.3 development build · Choose when reading progress goes to your trackers.</em></p>

```mermaid
%%{init: {"flowchart": {"nodeSpacing": 16, "rankSpacing": 34, "padding": 8, "wrappingWidth": 125}}}%%
flowchart TD
    A{"Which direction should progress go?"}
    A -->|Between confirmed sources| B["Share progress across a group"]
    A -->|Reading to a connected tracker| C["Update progress after reading"]
    A -->|Connected tracker to read markers| D["Sync reading progress from connected trackers"]
```

### Refreshing and opening a tracked manga

Pulling down to refresh a tracked manga always tries to upload newer reading progress, even with **Sync reading progress from connected trackers** off. Connection or tracker errors can still prevent an upload. The setting decides whether the tracker's progress marks local chapters read. Queued uploads that the tracker already has are dropped instead of being sent again.

With that setting on, opening a manga asks its trackers for progress at most once every 15 minutes in the current app session, and skips the automatic check while offline. Going back and forth between pages does not repeat those requests. Pull down to request an update straight away; manual refresh is not suppressed by that interval or the offline check.

Local tracking still applies saved local progress when external syncing is off or an automatic network check is skipped.

<p align="center"><img src="../visual-guide/v0.8.24/manga-page.png" width="280" alt="Refreshing and opening a tracked manga — Pull down on the manga page to refresh its chapters"></p>
<p align="center"><em>v0.8.24 · Pull down on the manga page to refresh its chapters.</em></p>

```mermaid
%%{init: {"flowchart": {"nodeSpacing": 16, "rankSpacing": 34, "padding": 8, "wrappingWidth": 125}}}%%
flowchart TD
    A["Open or refresh a manga"] --> B["Apply saved local progress"]
    A --> C{"Which action did you take?"}
    C -->|Pull down to refresh| D["Try uploading newer progress"]
    C -->|Open normally| E["Check the tracker if sync is on, online and due"]
```

### Sources that share a tracker entry

Two versions using the same external tracker entry share its saved record in Komikku FC. When reading, a tracker edit, or a refresh updates that record, the other version's tracker entry follows. Uploads still depend on the relevant settings and a successful tracker request. Changing the entry's private/public setting is shared too.

Mirroring that external tracker record makes no extra network requests. By itself it does not mark another source's chapters read; that happens when you open the manga and apply progress. Local progress sharing, described above, is a separate path.

With **Track a group together** on, adding a tracker entry also links it to confirmed versions that do not have one yet.

When you link a new tracker entry, the app can send your reading progress and start date together. If the manga is already on your tracker, automatic linking keeps the progress, status and dates on that service.

**Update progress when marked as read** is a separate choice for manual read marking. It applies when a connected tracker is available and the selected chapters are farther ahead than saved tracker progress. Marking chapters unread does not send a lower chapter through this action.

To check whether two versions share an entry, open **Trackers** on each manga and compare the linked titles on the service. The link count in a batch tells you how many editions use the service.

```mermaid
%%{init: {"flowchart": {"nodeSpacing": 16, "rankSpacing": 34, "padding": 8, "wrappingWidth": 125}}}%%
flowchart TD
    A["Source A tracker link"] --> C["One saved external tracker record"]
    B["Source B tracker link"] --> C
    C --> D["Edits to the record appear on both links"]
    C --> E["Open a manga to apply progress to its chapters"]
```

<p align="center"><img src="../visual-guide/v0.9.3-dev/linked-versions.png" width="280" alt="The group summary shows how many editions are linked on each service."></p>
<p align="center"><em>v0.9.3 development build · The group summary shows how many editions are linked on each service.</em></p>

### Close the tracking panel

In v0.9.3-fix2 on phones, scroll to the top of the tracker list. Keep pulling down until the panel moves about halfway down, then release to return to the manga page. If the pull is short, the panel returns to its open position so you can keep scrolling. You can also press Android **Back** to close it.

```mermaid
%%{init: {"flowchart": {"nodeSpacing": 16, "rankSpacing": 34, "padding": 8, "wrappingWidth": 125}}}%%
flowchart TD
    A["Tracker list on a phone"] --> B["Scroll to the top"]
    B --> C["Pull down on the panel and release"]
    C --> D{"Was the pull far enough?"}
    D -->|Yes| E["Panel closes"]
    D -->|Short pull| F["Panel returns to its open position"]
    A -->|Android Back| E
```

<p align="center"><img src="../visual-guide/v0.9.3-fix2/tracking-panel.png" width="280" alt="Track locally panel open at the bottom of a phone manga screen"></p>
<p align="center"><em>v0.9.3-fix2 · Sample title. Pull the open panel down and release to return to the manga.</em></p>

### Connect an external tracker

**Settings > Tracking > Link external trackers automatically** is on by default. When you start local tracking or For You adds a version to a tracked group, the app looks for a match on your signed-in trackers. You don’t need to open **See all**. If the match is clear, it can add the manga to your tracker list and sync progress. Ambiguous matches stay manual.

**From v0.9.3-fix1** · When a version automatically joins a tracked group in For You or when you open a manga, the app waits 12 seconds before checking trackers. Tap **Undo** during that time to cancel the join. To share links, turn on **Link external trackers automatically** in Tracking and **Track a group together** in Groups and ratings.

For each signed-in tracker, the app first checks whether a version already has a link. If it can verify that entry, it fills in missing links for the other eligible versions. If nobody has a link, it checks up to four distinct titles from the group. MyAnimeList also checks the alternative titles on each result. A new MyAnimeList entry can start at the group’s saved chapter even if the new source is behind. An existing entry keeps its online progress. Different names for the same entry count once. If links disagree or the match is unclear, choose the entry yourself in **External tracking**.

**From v0.9.3-fix2** · The same matching rules apply separately to MyAnimeList, AniList, Kitsu, Shikimori, Bangumi, MangaUpdates and MangaBaka. The app checks other names listed by each tracker. If the tracker uses a different title, two distinct group titles can confirm a match when each search returns only the same entry. A single loose match is never enough.

A new entry can start at the group’s saved chapter. A verified existing entry keeps its progress. If one service fails or the results disagree, you can still link the others. Open **External tracking** to review any missing link.

<p align="center"><img src="../visual-guide/v0.9.3/automatic-tracking.png" width="300" alt="Tracking settings with Link external trackers automatically turned on"></p>
<p align="center"><em>v0.9.3 · Turn off automatic linking here if you prefer to choose each match.</em></p>

Turn this off to choose when to link. Your existing tracker entries stay in place. Undoing a group change doesn’t remove entries already sent to a tracker.

| What you see | What to do |
| --- | --- |
| A check mark beside a tracker | The manga is linked. An existing tracker entry keeps its reading status when linked automatically. |
| **Link failed** | Tap **Try again** to retry failed links. |
| **Check link** | Open the tracker first. A lost connection can hide a successful save. |

<p align="center"><img src="../visual-guide/v0.9.3/aggregator-tracker-tags-phone.png" width="280" alt="MyAnimeList has a check mark. AniList is outlined."></p>
<p align="center"><em>v0.9.3 · Sample edition at double text size. It’s linked to MyAnimeList only.</em></p>

Each row in **Track locally** shows a tag for each signed-in tracker that supports batch linking. A tag with a check mark means the title is linked there. An outlined tag means it isn't linked yet. The **External trackers** card counts how many titles are linked on each tracker.

Tap **Link on all trackers** to link the included titles on the accounts shown. Skipped titles stay out of the batch. The app first tries a verified group link. Otherwise it searches up to four names for one matching tracker entry. For short titles such as *Kiss*, two different searches must agree.

If the match is unclear, open the manga's **Trackers** to choose it yourself. Use **Trackers** to link MDList or to upload progress to MangaBaka. Self-hosted trackers link by source.

To change one title, open its row menu and tap **External tracking**. A single signed-in tracker can reuse a saved match when it can verify the entry. With **Track a group together** on, it can also reuse one confirmed match from the manga's group. If the tracker needs a choice, use **Find a match** and confirm the title yourself.

If you also choose to remove a title from the online tracker, a failed request leaves its remote status uncertain. Check your list on that service before trying again.

In **Settings > Tracking**, select a service to sign in. Some services open their sign-in page in your browser; others show a login dialog. When the source-provided tracker link is unavailable or cannot be registered, choose the matching manga in title search when adding ordinary external tracking. Signing in does not turn on **Update progress after reading**.

The enhanced-services section lists integrations tied to compatible manga sources. Missing-source information means the matching source is not installed, not that your local tracker needs an account. Local tracking continues without signing in to any of these services.

Applying local progress marks chapters read; it does not make later chapters unread or create missing pages. If you mark an earlier chapter unread but leave the tracker farther ahead, the next load or refresh can mark it read again. Check the saved tracker progress when you want to move your reading position back.

```mermaid
%%{init: {"flowchart": {"nodeSpacing": 16, "rankSpacing": 34, "padding": 8, "wrappingWidth": 125}}}%%
flowchart TD
    A["Check each signed-in tracker"] --> B{"Can the app verify a saved group link?"}
    B -->|Yes| C["Reuse the verified entry"]
    B -->|No saved link| D["Search by group titles"]
    D -->|Clear match| E["Link the matching entry"]
    B -->|Links disagree| F["Choose the entry in External tracking"]
    D -->|Unclear match| F
```

## When progress looks wrong

- Confirm the manga versions are actually linked, not merely similar search results.
- Check that progress sharing is enabled and that this version participates.
- Refresh the manga so its chapter list is available.
- If chapter numbers differ, inspect the chapter list and choose the correct chapter yourself.
- If a source fails to load, retry when it is available; a tracker cannot create missing chapter content.

See [ratings and linked versions](ratings.md), [comparing versions](versions.md), and [backups](backups.md) for related actions.

<p align="center"><img src="../visual-guide/v0.8.23/local-tracking-decimal-progress.png" width="280" alt="When progress looks wrong — Check the saved chapter number, including any decimal part"></p>
<p align="center"><em>v0.8.23 · Check the saved chapter number, including any decimal part.</em></p>

```mermaid
%%{init: {"flowchart": {"nodeSpacing": 16, "rankSpacing": 34, "padding": 8, "wrappingWidth": 125}}}%%
flowchart TD
    A{"Are these sources confirmed and sharing progress?"}
    A -->|No| B["Check Confirmed sources and sharing settings"]
    A -->|Yes| C["Refresh the affected source"]
    C --> D{"Do the chapter numbers match?"}
    D -->|No| E["Check numbering and choose the chapter"]
    D -->|Yes| F["Compare the saved chapter with the read markers"]
```

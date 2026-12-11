# Rating manga and managing linked versions

Save how you feel about a manga with Love, Like, Dislike, or Not interested. You can revisit those choices, change them, and keep matching versions from different sources together.

Select manga in **For You** and tap **Rate** to see all four ratings. Your rated collections offer the same choices when you change a rating.

## Where you find it

On a manga page, tap the rating button below the title and choose **Love**, **Like**, **Dislike**, or **Not interested**. The For You menu opens each collection. Choose **Share rating with other sources** in the rating menu to find matching editions. Select only editions of the same manga, then tap **Group selected sources**. This confirms your picks and merges their existing groups. You can leave other matches unconfirmed. Your sharing settings decide whether a newly linked edition inherits a rating or reading progress. Grouping alone leaves your library selection as it was.

<p align="center"><img src="../visual-guide/v0.8.24/manga-page.png" width="260" alt="Manga page with the Like preference selected"></p>
<p align="center"><em>v0.8.24 · The preference button shows the current choice, here Like.</em></p>

```mermaid
%%{init: {"flowchart": {"nodeSpacing": 16, "rankSpacing": 34, "padding": 8, "wrappingWidth": 125}}}%%
flowchart TD
    A["Manga page"] --> B["Open the rating menu"]
    B --> C["Choose a rating for this manga"]
    B --> D["Share rating with other sources"]
    D --> E["Check matching editions before grouping"]
```

## Choose or clear a rating

Each manga has one current rating. Choosing Like after Love replaces Love; choosing Not interested replaces the previous rating too. **Clear rating** removes the choice and returns the manga to an unrated state. Not interested has its own collection and visible marker, just like the other choices.

<p align="center"><img src="../visual-guide/top-picks-preference-actions.png" width="320" alt="Selected manga in Top Picks with Clear rating in the actions menu"></p>
<p align="center"><em>v0.8.20-fix5 · Earlier Top Picks layout showing Clear rating for selected manga.</em></p>

Open the Loved, Liked, Disliked, or Not interested collection from For You to review your choices. A manga appears in the collection for its current rating. Linking versions does not merge their chapter lists or make them a single library entry.

```mermaid
%%{init: {"flowchart": {"nodeSpacing": 16, "rankSpacing": 34, "padding": 8, "wrappingWidth": 125}}}%%
flowchart TD
    A["Open the current rating"] --> B{"Change or clear?"}
    B -->|Choose another rating| C["Move to that rating collection"]
    B -->|Clear rating| D["Return to unrated"]
```

## When a rating changes tracking

**Dislike** or **Not interested** can set an unfinished tracked manga to **Dropped**. This applies to local tracking and connected trackers that support that status. If the rating set the status to **Dropped**, clearing it or switching to **Love** or **Like** can restore the previous status while it is still **Dropped**. Switching between **Dislike** and **Not interested** keeps the status. If an online tracker cannot update, check its status before trying again. While **Hide source names and related labels** is on, rating changes skip these automatic status updates.

<p align="center"><img src="../visual-guide/v0.9.3-dev/dropped-status.png" width="300" alt="When a rating changes tracking — Check for Dropped under Your progress"></p>
<p align="center"><em>v0.9.3 development build · sample data · Check for Dropped under Your progress.</em></p>

```mermaid
%%{init: {"flowchart": {"nodeSpacing": 16, "rankSpacing": 34, "padding": 8, "wrappingWidth": 125}}}%%
flowchart TD
    A["Rate Dislike or Not interested"] --> B["An unfinished tracked manga can become Dropped"]
    B --> C["Clear the rating or choose Love or Like"]
    C --> D{"Still Dropped?"}
    D -->|Yes| E["Restore the status this rating replaced"]
    D -->|Status changed since| F["Keep the newer status"]
```

## Settings that affect rating

| Setting | What it does |
| --- | --- |
| Rate a group together | Setting or clearing a rating can also apply to confirmed versions of the same manga from other sources, including versions outside local tracking. Turn it off when you want to rate them separately. |
| Start tracking when you rate a manga | Starts local tracking when you save Love, Like, or Dislike. Not interested does not start tracking this way. Check [automatic tracker linking](local-tracking.md#connect-an-external-tracker) first if you want to keep new entries local. |
| Track a group together | Lets other confirmed versions join local tracking when one version is tracked. This is separate from giving those versions the same rating. |
| Ask for a rating after finishing | Offers a rating after you finish the latest available chapter. You do not have to rate it. |
| Ask about other sources | After the reader rating prompt, offers a separate choice about giving that rating to other versions. Cancelling that follow-up does not undo the rating you already saved. |
| Use top-right rating actions | Changes whether rating actions are in the top-right menu or on each rated manga card. |
| Choose the main source automatically | Chooses the entry shown for a linked group when you have not chosen one yourself; see below. |

If you rate several manga in For You and only some ratings save, those manga still qualify for automatic local tracking. You can retry the others.

The recommendation settings contain the linked-version, prompt, action-placement, and automatic-primary controls. **Start tracking when you rate a manga** is in Tracking settings. See [Recommendation settings](recommendation-settings.md) and [Local tracking](local-tracking.md) for the related controls.

These settings do different jobs:

- **Rating sharing:** setting or clearing a rating includes confirmed versions, even those outside local tracking, when **Rate a group together** is on.
- **New confirmations:** a version you newly confirm, including through Best Version, can receive the group's rating with rating sharing on. An existing rating you gave that version is kept. A similar title alone is not confirmation.
- **Starting tracking:** saving Love, Like, or Dislike can create local tracking when **Start tracking when you rate a manga** is on.
- **Linking tracking:** **Track a group together** can attach other confirmed versions to that record. This attachment alone does not give them the rating you just saved. A later rating action can include them, or you can choose a rating on an individual manga page.

Turning off linked tracking does not stop the current version from starting local tracking under its separate setting. Turning off automatic creation does not stop an existing tracking record from being shared when linked tracking is on.

When **Rate a group together** is on, clearing a rating also clears it from confirmed versions, including those outside local tracking. It does not delete local tracking or erase chapter progress. Versions that have not been confirmed as the same manga still need your explicit selection.

<p align="center"><img src="../visual-guide/v0.9.3-dev/group-sharing.png" width="280" alt="Settings that affect rating — Choose separately whether to share ratings and tracking"></p>
<p align="center"><em>v0.9.3 development build · Choose separately whether to share ratings and tracking.</em></p>

```mermaid
flowchart TD
    A["Save a rating"] --> B["Rate a group together controls rating sharing"]
    A --> C["Start tracking when you rate controls new local tracking"]
    C --> D["Track a group together controls who can join that record"]
```

## Rate a whole group at once

Open a manga's **Trackers**, then choose **Track on other sources** in its **Local tracking** entry. The **Group rating** button above the Track button shows the confirmed group's current rating, or **Not rated**.

<p align="center"><img src="../visual-guide/v0.8.24/track-other-versions.png" width="260" alt="Track it on other sources with the Group rating button (earlier layout)"></p>
<p align="center"><em>v0.8.24 · Track it on other sources, with Group rating above the Track button (earlier layout).</em></p>

<p align="center"><img src="../visual-guide/v0.8.24/group-rating-menu.png" width="260" alt="Group rating choices"></p>
<p align="center"><em>v0.8.24 · Choose a rating, or Not rated, for every confirmed version.</em></p>

Select it to choose Love, Like, Dislike, or Not interested, or **Not rated** to clear the rating, for every version you confirmed as the same manga at once. **In v0.8.25** that includes confirmed versions that are not in local tracking; before, only locally tracked ones changed. This includes versions you have not opened yet; versions that are not confirmed are never changed. If existing versions have different ratings, the button uses the most recently updated rating. Loading or saving errors appear on the screen so you can try again.

In v0.8.25, confirming a version through **Best Version** gives it the group's rating when **Rate a group together** is on, even if the version is outside local tracking. A rating you set yourself stays in place.

```mermaid
%%{init: {"flowchart": {"nodeSpacing": 16, "rankSpacing": 34, "padding": 8, "wrappingWidth": 125}}}%%
flowchart TD
    A["Trackers"] --> B["Track on other sources"]
    B --> C["Group rating"]
    C -->|Choose a rating| D["Set it on confirmed versions"]
    C -->|Not rated| E["Clear it on confirmed versions"]
```

## What Action History can restore

After a supported rating change, open [Action history](reading.md#action-history) and use **Undo** if it is offered. The app checks for later changes before restoring the earlier choice. If you changed the rating again, Undo may report a conflict rather than overwrite your newer rating.

<p align="center"><img src="../visual-guide/action-history-undo.png" width="360" alt="Action history with an Undo action"></p>
<p align="center"><em>From the v0.8.20-fix5 guide · A supported change listed in Action history with Undo.</em></p>

Undoing a local rating is not a promise to undo changes on a tracker website, reinstall extensions, or restore every related reading-progress change. Check the action shown in the history screen.

```mermaid
%%{init: {"flowchart": {"nodeSpacing": 16, "rankSpacing": 34, "padding": 8, "wrappingWidth": 125}}}%%
flowchart TD
    A["Open Action History"] --> B{"Undo available?"}
    B -->|Yes| C["Tap Undo and check the result"]
    C -->|Restored| D["Earlier rating returns"]
    C -->|Conflict| E["Newer rating stays"]
    B -->|No| F["Change the current rating directly if needed"]
```

## Linked-version behavior

Linked versions are entries for the same manga from different sources, not different releases of the app. Use **View group** to inspect them and **Manage group** to change the group. Check that the entries really are the same manga before combining them.

**In v0.9.0**, grouped view keeps distinct saved groups separate even when their titles and authors match. If an older group contains one confirmed pair and two unrelated members, and all four qualify for the current rated list, you see one two-version card and two individual cards. Flat view shows four rows. An unrelated member follows its own saved rating. Returning from group management refreshes the list.

To combine entries, select two or more matching versions in a rated collection, choose the merge-into-group action, and review the confirmation. Cancel if the selection is wrong. You can also select all entries in a group, remove selected entries from a group, or ungroup it. Removing a version from a group does not clear its rating or delete its manga data.

**Find other versions** searches for editions to group. Choose **Add versions to library** to save selected editions in your library. You can also request recommendations from one version or from the linked group.

```mermaid
flowchart TD
    A["Four editions qualify for the rated list"] --> B["Grouped view"]
    A --> C["Flat view"]
    B --> D["One paired card and two separate cards"]
    C --> F["Four individual rows"]
```

<p align="center"><img src="../visual-guide/v0.9.3-dev/group-sharing.png" width="280" alt="Settings for sharing progress and ratings between linked versions."></p>
<p align="center"><em>v0.9.3 development build · Settings for sharing progress and ratings between linked versions.</em></p>

## Which version represents a group?

The primary version is the manga entry whose title and cover represent a linked group in a rated collection. It is not a different app version, does not add other versions to your library, and does not move chapters between sources.

With **Choose the main source automatically** enabled in the recommendation settings, the app prefers the linked version with the most chapters marked read. If several versions have the same count, it prefers the one rated first. This is a useful starting point, not a judgment about which translation is best.

Choosing a primary version yourself takes precedence over that automatic choice while your chosen version is available in the collection. Turn the setting off if you do not want reading counts to decide the default. Removing a version or making its source unavailable can require the group to display another available member.

To manage chapter progress separately, see [Local tracking](local-tracking.md). Rating and selecting a primary version do not, by themselves, turn on updates to outside tracker accounts.

<p align="center"><img src="../visual-guide/v0.9.3-dev/main-source-and-review.png" width="280" alt="Which version represents a group? — Choose how the app picks the main source"></p>
<p align="center"><em>v0.9.3 development build · Choose the main source automatically in Groups and ratings.</em></p>

```mermaid
%%{init: {"flowchart": {"nodeSpacing": 16, "rankSpacing": 34, "padding": 8, "wrappingWidth": 125}}}%%
flowchart TD
    A["Open View group"] --> B["Check the edition used for the group"]
    B --> C{"Prefer a different available edition?"}
    C -->|Yes| D["Open Manage group and use that source as main"]
    C -->|No| E["Keep the current title and cover"]
```

## Preference states

Every rating replaces the previous choice in one action and moves the manga to the corresponding collection. **Clear rating** returns the manga to unrated and removes it from the rated collection.

<p align="center"><img src="../visual-guide/reader-completion-preference.png" width="280" alt="Reader rating prompt with Love, Like, Dislike and Mark not interested"></p>
<p align="center"><em>v0.8.20-fix5 · The reader’s optional end-of-chapter prompt shows all four ratings.</em></p>

```mermaid
%%{init: {"flowchart": {"nodeSpacing": 16, "rankSpacing": 34, "padding": 8, "wrappingWidth": 125}}}%%
flowchart TD
    A["Choose one rating"] --> B["Loved, Liked, Disliked or Not interested"]
    B -->|Change rating| D["Move to the new collection"]
    B -->|Clear rating| C["Unrated"]
```

## Change a rating and revisit it

1. Choose or clear a rating and check its saved value and collection.
2. To reverse a supported change, open [Action history](reading.md#action-history) and select **Undo** if offered.
3. Read the result. If Undo reports a conflict or is unavailable, check the current rating and change it directly if needed.

Only supported saved changes can have an Undo action. Read any failure or conflict message; a message about one action does not mean every related setting or progress change was reversed.

<p align="center"><img src="../visual-guide/action-history-undo.png" width="280" alt="Change a rating and revisit it — Undo a recent rating from Action history"></p>
<p align="center"><em>From the v0.8.20-fix5 guide · Undo a recent rating from Action history.</em></p>

```mermaid
flowchart TD
    A["Save or clear a rating"] --> B["Check the manga and its rated list"]
    B --> C["To reverse it, check Action History"]
    C --> D["If Undo is unavailable, edit the manga's rating"]
```

## Create or merge a group

To start with unrated manga, open **Library > Tracked manga groups > New group**. Pick at least two editions from your library or **Search sources**. Tap **Review group** to check which editions will share tracking before you save. [Manage groups](local-tracking.md#manage-groups-you-already-have)

1. Open a rated collection and select at least two versions of the same manga.
2. Choose the merge-into-group action and check the confirmation. Cancel to correct a wrong selection.
3. Confirm, then review the linked versions. If saving fails, read the message and check the selection before retrying.

The confirmation also applies when combining existing groups.

<p align="center"><img src="../visual-guide/v0.9.3-dev/group-list.png" width="280" alt="Create or merge a group — Start a group from the bottom of the tracked groups page"></p>
<p align="center"><em>v0.9.3 development build · sample data · Start a group from the bottom of the tracked groups page.</em></p>

```mermaid
flowchart TD
    A["Choose where to start"] --> B["Tracked manga groups: New group"]
    A --> C["Rated list: select matching versions"]
    B --> D["Review group and tracking choices"]
    C --> E["Review the merge confirmation"]
    D --> F["Save the group"]
    E --> F
```

## Maintain a group

Changing the primary version or merging groups keeps a group together. **Ungroup** separates its members. Removing one version affects the grouped display as follows:

<img src="../diagrams/ratings/remove-member.svg" width="440" alt="After removing a version, keep a multi-version group if at least two members remain; otherwise show a separate entry. Ratings are kept.">

With fewer than two versions, the rated collection no longer shows a multi-version group. Removing a version or ungrouping does not clear its rating.

<p align="center"><img src="../visual-guide/v0.8.25/manage-linked-versions.png" width="280" alt="Maintain a group — Open a group&#x27;s menu to manage its versions"></p>
<p align="center"><em>v0.8.25 development build · Open a group's menu to manage its versions.</em></p>

## Grouped display

The displayed version is chosen in this order:

1. Your chosen primary, if available in the collection.
2. The most-read eligible version if automatic selection is on, with the earliest rating breaking ties.
3. Otherwise, the collection's default group choice.

Your collection and sort settings still apply.

Collections come from the saved preferences and linked versions, so they stay consistent across screens.

Not interested is a full preference with its own collection and marker. It can be changed or cleared like the other choices, and supported local changes can be undone from Action History when nothing newer has replaced them.

If the displayed cover fails to load, the app tries other available covers from the group before showing a placeholder.

```mermaid
%%{init: {"flowchart": {"nodeSpacing": 16, "rankSpacing": 34, "padding": 8, "wrappingWidth": 125}}}%%
flowchart TD
    A{"Chosen primary available in this collection?"}
    A -->|Yes| B["Show the chosen primary"]
    A -->|No| C{"Automatic selection on?"}
    C -->|No| F["Show the collection default"]
    C -->|Yes| D{"Most-read versions tied?"}
    D -->|No| E["Show the most-read eligible version"]
    D -->|Yes| G["Show the one rated first"]
```

<p align="center"><img src="../visual-guide/v0.9.3-dev/main-source-and-review.png" width="280" alt="Choose how the app determines the main edition for a group."></p>
<p align="center"><em>v0.9.3 development build · Choose how the app determines the main edition for a group.</em></p>

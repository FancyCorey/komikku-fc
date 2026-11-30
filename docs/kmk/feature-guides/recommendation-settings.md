# Configuring personalized recommendations

Use Recommendation Settings to choose what For You recommends, which sources it searches, and how much data it uses. You can also manage linked manga versions and rating prompts here.

## Where you find it

Open **Settings > Recommendation Settings**, or open For You and select its settings action. The first page lists one entry per feature, and each row shows that feature's current value:

| Entry | What it covers |
| --- | --- |
| Your taste | Ratings and manga you already know, minimum chapter count, recent reading, preferred and blocked tags, taste suggestions, recommendation languages, and (v0.8.25) **Source match**. |
| For You feed | Showing the For You tab, looser matches, the For You preview, new-release exploration, repeat display, and source order. |
| Focus modes | Saved Focus modes used by For You's Focus control. |
| Find new sources | [Trying sources before installing](source-evaluation.md), [suggested sources to install](sources.md), the automatic source check, and (v0.8.25) **Check older results again** with **Update results**, and **Installer and cleanup**. |
| Check new sources against your taste | (v0.9.0; Try sources before installing in v0.8.25) The [evaluation page](source-evaluation.md) itself, without going through Find new sources first. It was called Source evaluation before v0.8.25, when it also held Source match, the diagnostics and the reset buttons; those moved to Your taste and Troubleshooting. |
| Speed and data | Data saving, result limits, extra details, extra pages, and discovery history. |
| Groups and ratings | Rating prompts, tracking a group together, same-manga matching, and Best Version previews. |
| Troubleshooting | Source diagnostics and loading problems, Reset and clear, sources skipped by the automatic check, taste diagnostics, and source tag quality. |

<p align="center"><img src="../visual-guide/v0.8.24/recommendation-settings.png" width="260" alt="Recommendation Settings first page listing one entry per feature"></p>
<p align="center"><em>The first page lists one entry per feature, each with its current value.</em></p>

On a phone, choose an entry to open its page, then press Back to return to the list. On a wider screen, the list stays on the left and the chosen page opens beside it. In both layouts, the row for the page you are on keeps a filled icon. **Source evaluation** can also be opened from the For You menu.

## How the settings are organized

Each page groups related controls under short headings. Settings search finds settings by name or summary and opens their pages. In v0.9.0, search for **tracked manga groups** (older words such as **linked manga** also work) and choose **Manga groups** to open group management directly. See [Manage groups you already have](local-tracking.md#manage-groups-you-already-have).

## Your taste

### Choose how much there is to read

Set **Minimum chapter count** to a number from 0 to 50. **0** means **Off**, which is the default, so there is no minimum. Choosing 1 to 50 hides manga with a known count below your choice. This changes recommendations, not your library or saved reading progress.

<p align="center"><img src="../visual-guide/v0.8.24/your-taste.png" width="260" alt="Your taste page with known-manga choices, minimum chapter count and recent reading"></p>
<p align="center"><em>Your taste: known manga, minimum chapter count, and recent reading.</em></p>

Some sources do not give a chapter count with their search results. For You checks the chapter lists of displayed titles with unknown counts and removes titles below your minimum as results arrive. With data saving active, it checks up to 20 titles. Checked counts are remembered for up to two weeks. Titles with unknown counts can still appear.

The setting does not guarantee that every suggested manga has the requested number of chapters. Lower the number or turn it off if too few results remain.

### Use recent reading

**Use recent reading** is on by default. It favors tags from manga you read recently, alongside your saved ratings. Choose a **Recent reading window** from 1 to 30 days (7 by default). How much you read and how recently you read it affect the boost, and in v0.8.25 a tag you rated well and read in the window counts for the larger of its older weight and (half of it plus three times its recent weight), so a little recent reading changes nothing and a lot can lift it. Blocked and disliked tags are not boosted. For equal reading activity, Love gives twice the recent-reading boost of Like before the per-tag limit. Unrated reading still counts. Dislike or Not interested on a manga or a confirmed version prevents that work from contributing recent interest.

**Minimum chapters counted** controls how strongly very short manga affect recent-reading suggestions. It ranges from 1 to 50 (3 by default). For example, at 3, reading a one-chapter manga counts as one third of a full read for this calculation, rather than a full read. It does not change your reading progress or hide short manga; **Minimum chapter count** above is the separate filter for that.

### Control familiar manga and tags

In 0.9.0, For You always leaves out titles marked **Dislike** or **Not interested**, including their confirmed versions. Under **Ratings and known manga**, choose whether liked and loved titles can reappear or whether to hide all rated titles. **Hide manga you already know** also hides titles you have rated, added to your library, or started reading.

<p align="center"><img src="../visual-guide/v0.8.24/your-taste-tags.png" width="260" alt="Preferred tags shown as neutral placeholders"></p>
<p align="center"><em>Preferred and blocked tags. Name hiding replaces tag names with placeholders.</em></p>

Add a genre or tag as **Preferred** to favor matching manga, or as **Blocked** to exclude matches. You can edit or delete your saved choices. Taste suggestions come from your rated manga, and a suggestion is saved as preferred or blocked only when you choose that action. A suggestion is not a setting already applied for you.

**Languages for recommendations** chooses the languages For You can search. Sources to Try also uses them for its suggestions.

### Source match

**In v0.8.25:** at the bottom of Your taste, **Source match** checks whether For You's searches work on the sources you use, so you can see how your taste meets your sources in one place. It never installs anything and works on sources that already have a result; if there are none it says so, with a **Try sources before installing** button that opens that page. See [Source match](source-evaluation.md#source-match).

## For You feed

| Setting | What it changes |
| --- | --- |
| Show For You tab | Shows or hides the For You tab in Browse. While it is hidden, your settings are kept and apply again when you show it. |
| Show looser matches | When a source returns manga but none of them match your taste, its row can show up to four of them instead of being empty. These rows are labelled "Looser matches: its tags don't match your taste". Blocked tags, dislikes, and ratings still apply, and looser matches never enter Top Picks. It is on by default. |
| Preview For You | Shows the saved recommendation snapshot. It is not a live source check. |
| Explore new releases | Sets how much For You looks beyond your usual source order for newer manga, from Off to a percentage of its searches. |
| More like what you loved | Adds a few cards from a search for a title you loved and from tags next to your favorites, using up to three extra searches per refresh. Skipped while saving data. It is on by default. See [More like what you loved](recommendations.md#more-like-what-you-loved). |
| Wait before showing a title again | Moves titles you were recently shown later in the list for the chosen number of days. **Clear repeat history** forgets what was shown. |
| Source order | Enable or disable each source for recommendations and arrange their priority. You can reset the order, or apply a suggested order based on source fit when that action is offered. |

<p align="center"><img src="../visual-guide/v0.8.24/for-you-feed.png" width="260" alt="For You feed settings with the looser matches switch"></p>
<p align="center"><em>For You feed: looser matches, the preview, new-release exploration, and repeat display.</em></p>

<p align="center"><img src="../visual-guide/v0.8.24/for-you-feed-sources.png" width="260" alt="Source priority list with one-line status tags"></p>
<p align="center"><em>Each source row shows one-line tags. Boosted is outlined because it is your own choice.</em></p>

<p align="center"><img src="../visual-guide/v0.8.25/for-you-feed-exploration.png" width="260" alt="For You feed settings with Explore new releases, New-release coverage, and the More like what you loved switch"></p>
<p align="center"><em>More like what you loved, below the new-release settings (v0.8.25).</em></p>

Each source row shows one-line tags for its current state. **Boosted** is outlined because it is your own choice, while tags such as **Great fit** and **Top Picks** describe results. The number beside **Great fit** describes the source's earlier contribution to Top Picks, not how many manga must appear now. The **Shown** count describes the latest refresh after filters and duplicate handling.

## Focus modes

Saved **Focus modes** can be renamed, deleted, and moved up or down here. They are the same modes used by For You's Focus control, not a separate set of settings. Deleting a saved mode does not delete manga from your library. See [Recommendations](recommendations.md#focus-on-what-you-want-now) for choosing tags in Focus.

<p align="center"><img src="../visual-guide/v0.8.24/focus-modes-settings.png" width="260" alt="Focus modes page with no saved modes yet"></p>
<p align="center"><em>Saved Focus modes are listed here once you save one from For You.</em></p>

## Find new sources

This page contains three things:

- **Check new sources against your taste** (called Try sources before installing in v0.8.25, and Source evaluation before that) checks whether sources can give useful recommendations. Some checks temporarily install extensions; see [Source evaluation](source-evaluation.md) before starting.
- **Suggested for you** opens Sources to Try, which suggests extensions to install. See [Sources](sources.md).
- **Automatic check** re-checks your installed sources on a schedule.

<p align="center"><img src="../visual-guide/v0.8.24/find-new-sources.png" width="260" alt="Find new sources page with Source evaluation, Suggested for you and Automatic check"></p>
<p align="center"><em>Find new sources, with the automatic check turned off.</em></p>

### Automatic check

| Setting | What it changes |
| --- | --- |
| Check automatically | Off by default. When on, it re-checks sources whose evaluation result is missing or out of date. It never installs or removes a source and never changes your source order. |
| How often | Every 7, 14, or 30 days, or a custom number of days from 1 to 90. The default is 14 days. Checking more often can use more data. |
| Only on unmetered networks | Waits for a connection Android reports as unmetered, usually Wi-Fi. It is on by default. |
| Only when battery is not low | Skips the check while the battery is low. It is on by default. |
| Use results on For You | For You skips a source only when its latest check found no usable picks and For You has shown nothing from it in at least three recent refreshes. Your source order and choices are never changed. |

The network and battery requirements apply for the whole check, not only when it starts. If they stop being met partway through, the check stops, and a later scheduled check picks up the sources that are still out of date. Turning **Check automatically** off also stops a check it has already started. A check you start yourself from Source evaluation is not affected by these settings.

Look under **Troubleshooting** to see sources skipped by **Use results on For You**. Turn that switch off to stop automatic skipping; your other source choices and content filters still apply. The app also avoids skipping every available source at once.

## Speed and data

### Use less data on recommendations

| Choice | What it does |
| --- | --- |
| Automatic | Uses less data when Android reports a metered or slow connection. A metered connection is one marked as having a data limit or usage charge. This is the default. |
| Always | Reduces optional searching on every connection. |
| Never | Uses your normal search settings, without these extra reductions. Other search limits still apply. |

<p align="center"><img src="../visual-guide/v0.8.24/speed-and-data.png" width="260" alt="Speed and data page with Use less data on recommendations set to Automatic"></p>
<p align="center"><em>Use less data on recommendations, set to Automatic.</em></p>

While saving data, For You:

- skips the optional extra discovery page and new-release exploration;
- tries fewer search variations per source;
- stops once about half the usual number of rows are ready, so sources further down your list may not be searched.

A manga's Recommendations and the library recommendation search look in at most 6 sources instead of 20 and fetch fewer manga details. Your filters stay on, but For You does not make the extra chapter-count requests described above. Titles with unknown chapter counts may therefore remain visible.

### Choose result and search limits

A limit is not a promise that the source will return that many suitable manga.

| Setting | What it changes |
| --- | --- |
| Results per source | Limits the manga cards shown in each For You source row. It does not turn off your manga filters. |
| Results shown first per source | Sets the initial number displayed for each source in group recommendations. Open a source to see more. This is separate from the For You row limit. |
| Extra details per source | Limits how many results receive additional manga details before ordering. More detail can help ordering, but takes additional time and source requests. |
| Search more pages | **Off** checks only the first page. **Standard** checks one additional page per source. **Extended** can check up to three additional pages. More searching can use more data and take longer. |
| Extra results to check | Limits extra manga checked on additional pages. A value of 0 turns off that extra checking. Raising it does not guarantee more manga will pass your filters. |

### Manage remembered discoveries

**Reset For You discovery history** clears remembered discoveries and their search-page progress. Confirm the reset, then refresh For You to discover again from the beginning. This does not clear your ratings, seen-manga history, or source settings.

## Groups and ratings

A linked version is the same manga available from another source. It is not a software update or a different version of the app. These controls can also be found through settings search.

<p align="center"><img src="../visual-guide/v0.8.24/linked-versions-settings.png" width="260" alt="Groups and ratings page (earlier layout)"></p>
<p align="center"><em>Rating prompts, linked-version tracking, and same-manga matching.</em></p>

| Setting | What it lets you choose |
| --- | --- |
| Results per source | Show 1 to 10 possible matches from each source when finding other versions of a manga. This is separate from the For You result limit and does not change normal search. |
| Select matches by default | Start with all possible matches selected, none selected, or exact title matches selected. Check the results yourself before confirming; similar titles are not proof that the manga is the same. |
| Use top-right rating actions | Put rating actions in the top-right menu instead of directly on each rated manga card. This changes where you act, not the saved rating. |
| Ask for a rating after finishing | Offer to rate the manga after you finish its latest available chapter. Declining does not change your rating. |
| Ask about other versions | After rating a manga, offer to apply the rating to versions on other sources. Cancelling the follow-up keeps the original rating you saved. |
| Rate a group together | Also give your rating to the versions you confirmed as the same manga on other sources (in v0.8.25, whether or not you track them locally). A newly confirmed version receives the group's rating, unless you have already rated that version yourself. Leave this off to rate versions separately. |
| Track a group together | Starting local tracking on one version can also start it on linked versions, and linking an external tracker entry to one version also links it to confirmed versions that do not have one yet. |
| Choose reading status automatically | Use chapter progress to choose Plan to read, Reading, or Completed. On hold and Dropped remain choices you can make yourself. |
| Choose a primary version automatically | When you have not chosen a version yourself, use the most-read linked version for the group's cover and title; equal read counts prefer the earlier rating. Your explicit choice takes precedence. |
| Review same-manga matches | Check which versions are confirmed as the same manga and which matches were rejected or still need review. |

See [Ratings](ratings.md) for group actions and [Local tracking](local-tracking.md) for chapter progress, refresh, and stopping progress sharing with one version.

### Choose comparison previews

The **Best Version** section sets how Best Version compares versions. **Best version preview pages** sets how many sample pages appear for each source. More samples give you more to compare, but require more image loading. **Avoid first pages in preview** skips the first one or two pages when choosing samples, which can avoid credits, covers, and advertisements.

These settings change the small comparison samples, not the chapter itself. **View in Reader** opens the selected full chapter even when thumbnail previews fail. Press Back to return to the comparison. See [Comparing versions](versions.md).

**Quality signal history** opens the recorded quality information for your sources.

## Troubleshooting

| Section | What it shows |
| --- | --- |
| Source diagnostics | **In v0.8.25:** at the top of the page itself, not behind another screen. Sources that failed to load since the app started, with **Details** to retry, update, reinstall, uninstall or disable loading; crashed or blocked extensions; **Copy diagnostics**; and **View evaluation warning**. When nothing has failed, the page shows **No issues found**. Before v0.8.25 a **Sources with problems** row opened the Source evaluation page for these. |
| Reset and clear | **In v0.8.25:** four actions, each with a line saying what it does and a confirmation that names it: Forget disliked sources, Show hidden suggestions again, Clear Not interested titles, and Reset the ratings baseline. See [Reset and clear](source-evaluation.md#reset-and-clear). |
| Skipped on For You | Sources that **Use results on For You** is currently skipping, and why. This section appears only when the automatic check and that switch are both on. |
| Taste diagnostics | How your ratings and tags were turned into a taste profile. |
| Source details and tag checks | How well each source's tags match the genres For You understands. The first 20 sources are listed straight away, with **Show all** for the rest. |

<p align="center"><img src="../visual-guide/v0.8.24/troubleshooting.png" width="260" alt="Troubleshooting page listing sources with problems, then taste diagnostics"></p>
<p align="center"><em>Troubleshooting after four sources failed to load (v0.8.24 layout, where Sources with problems opened Source evaluation; see the v0.8.25 layout below).</em></p>

These sections explain what the app knows about your sources and preferences. Details supplied by a source can still be missing or wrong.

## Apply a change

Settings are saved automatically; there is no Save button. Return to For You and refresh when prompted to use your new choices.

## Navigation map

![Open Recommendation Settings, choose a feature, then open its page.](../diagrams/recommendation-settings/navigation.svg)

Each entry opens one page, and Find new sources also links to Source evaluation and Sources to Try. **Search settings** is a separate way to jump directly to a control; it is not another entry.

## Search for a setting

![Search for a setting, choose a result, then review or change its value.](../diagrams/recommendation-settings/search.svg)

Search results explain both the setting and the page that contains it. In v0.9.0, changing your search takes you to the first match. Open a result and tap Back to return to your place.

## Quick-access panel

![Open the edge panel, choose a settings shortcut, or close it with Back or the handle.](../diagrams/recommendation-settings/quick-access.svg)

For You and Rated Manga offer a quick-access panel from a handle at the screen edge. It lists the same entries as the first Recommendation Settings page, so you can open a settings page without going through Settings first. Close it with **Back** or by choosing an entry.

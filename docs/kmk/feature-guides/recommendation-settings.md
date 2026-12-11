# Configuring personalized recommendations

Use Recommendation Settings to choose what For You recommends, which sources it searches, and how much data it uses. You can also manage linked manga versions and rating prompts here.

## Where you find it

Open **Settings > Recommendation Settings**, or tap the gear in the For You toolbar. The first page lists one entry per feature, and each row shows that feature's current value.

| Entry | What it covers |
| --- | --- |
| Your taste | Ratings and manga you already know, minimum chapter count, recent reading, preferred and blocked tags, taste suggestions, recommendation languages, and **Source match**. |
| For You feed | Showing the For You tab, looser matches, the For You preview, new-release exploration, repeat display, and source order. |
| Focus modes | Saved Focus modes used by For You's Focus control. |
| Find new sources | [Check new sources against your taste](source-evaluation.md), [Suggested for you](sources.md), **Refresh suggestions**, **Check sources automatically**, and **How checks install extensions**. |
| Check new sources against your taste | The [evaluation page](source-evaluation.md), with run options, progress, and saved results. |
| Speed and data | Data saving, result limits, extra details, extra pages, and discovery history. |
| Groups and ratings | Rating prompts, tracking a group together, same-manga matching, and Best Version previews. |
| Troubleshooting | Source diagnostics and loading problems, Reset and clear, sources skipped by the automatic check, taste diagnostics, and source tag quality. |

<p align="center"><img src="../visual-guide/v0.8.24/recommendation-settings.png" width="260" alt="Recommendation Settings first page listing one entry per feature"></p>
<p align="center"><em>v0.8.24 · The first page lists one entry per feature, each with its current value.</em></p>

On a phone, choose an entry to open its page, then press Back to return to the list. On a wider screen, the list stays on the left and the chosen page opens beside it. In both layouts, the row for the page you are on keeps a filled icon. The For You menu also has **Check new sources against your taste**.

## How the settings are organized

Each page groups related controls under short headings. Settings search finds settings by name or summary and opens their pages. In v0.9.0, search for **tracked manga groups** (older words such as **linked manga** also work) and choose **Manga groups** to open group management directly. See [Manage groups you already have](local-tracking.md#manage-groups-you-already-have).

<details>
<summary>Show screenshot · How the settings are organized</summary>

<p align="center"><img src="../visual-guide/v0.9.3-dev/rec-index.png" width="280" alt="How the settings are organized — Choose a settings page by what you want to change"></p>
<p align="center"><em>v0.9.3 development build · Choose a settings page by what you want to change.</em></p>

</details>

## Your taste

<details>
<summary>Show screenshot · Your taste</summary>

<p align="center"><img src="../visual-guide/v0.9.3-dev/preferred-tags.png" width="280" alt="Your taste — Check the tags you prefer"></p>
<p align="center"><em>v0.9.3 development build · Check the tags you prefer.</em></p>

</details>

### Choose how much there is to read

Set **Minimum chapter count** to a number from 0 to 50. **0** means **Off**, which is the default, so there is no minimum. Choosing 1 to 50 hides manga with a known count below your choice. This changes recommendations, not your library or saved reading progress.

<p align="center"><img src="../visual-guide/v0.8.24/your-taste.png" width="260" alt="Your taste page with known-manga choices, minimum chapter count and recent reading"></p>
<p align="center"><em>v0.8.24 · Your taste: known manga, minimum chapter count, and recent reading.</em></p>

Some sources do not give a chapter count with their search results. For You checks the chapter lists of displayed titles with unknown counts and removes titles below your minimum as results arrive. With data saving active, it checks up to 20 titles. Checked counts are remembered for up to two weeks. Titles with unknown counts can still appear.

The setting does not guarantee that every suggested manga has the requested number of chapters. Lower the number or turn it off if too few results remain.

### Use recent reading

**Use recent reading** is on by default. It favors tags from manga you read recently, alongside your saved ratings. Under **Count reading from the last**, choose 1 to 30 days (7 by default). **Minimum length for recent reading** makes a very short manga count less: one with fewer chapters than this counts as this long. The more you read with a tag and the more recently you read it, the more the tag can rise. Blocked and disliked tags are not boosted. For equal reading activity, Love gives twice the recent-reading boost of Like before the per-tag limit. Unrated reading still counts. Dislike or Not interested on a manga or a confirmed version prevents that work from contributing recent interest.

**Minimum chapters counted** controls how strongly very short manga affect recent-reading suggestions. It ranges from 1 to 50 (3 by default). For example, at 3, reading a one-chapter manga counts as one third of a full read for this calculation, rather than a full read. It does not change your reading progress or hide short manga; **Minimum chapter count** above is the separate filter for that.

<details>
<summary>Show screenshot · Use recent reading</summary>

<p align="center"><img src="../visual-guide/v0.9.3-dev/taste-main.png" width="280" alt="Use recent reading — Choose how far back to count recent reading"></p>
<p align="center"><em>v0.9.3 development build · Choose how far back to count recent reading.</em></p>

</details>

### Control familiar manga and tags

In 0.9.0, For You always leaves out titles marked **Dislike** or **Not interested**, including their confirmed versions. Under **Ratings and known manga**, choose whether liked and loved titles can reappear or whether to hide all rated titles. **Hide manga you already know** also hides titles you have rated, added to your library, or started reading.

<p align="center"><img src="../visual-guide/v0.8.24/your-taste-tags.png" width="260" alt="Preferred tags shown as neutral placeholders"></p>
<p align="center"><em>v0.8.24 · Preferred and blocked tags. Name hiding replaces tag names with placeholders.</em></p>

Add a genre or tag as **Preferred** to favor matching manga, or as **Blocked** to exclude matches. You can edit or delete your saved choices. Taste suggestions come from your rated manga, and a suggestion is saved as preferred or blocked only when you choose that action. A suggestion is not a setting already applied for you.

**Languages for recommendations** chooses the languages For You can search. Suggested for you also uses them for its suggestions.

### Source match

At the bottom of **Your taste**, **Source match** checks For You searches for sources with eligible saved evaluations. It can temporarily install a missing extension when Private installer is available. If no saved checks are eligible, open **Check new sources against your taste** from the empty state. See [Source match](source-evaluation.md#source-match).

<details>
<summary>Show screenshot · Source match</summary>

<p align="center"><img src="../visual-guide/v0.8.25/your-taste-source-match.png" width="280" alt="Source match — Check whether installed sources can find manga for you"></p>
<p align="center"><em>v0.8.25 development build · Check whether installed sources can find manga for you.</em></p>

</details>

## For You feed

| Setting | What it changes |
| --- | --- |
| Show For You tab | Shows or hides the For You tab in Browse. While it is hidden, your settings are kept and apply again when you show it. |
| Show looser matches | When a source returns manga but none of them match your taste, its row can show up to four of them under **Shown without a taste match**. Your filters still apply, and these manga stay in the source row. It is on by default. |
| Preview For You | Shows your last For You results without starting a new search. |
| Explore new releases | Choose how many sources For You searches for newer manga. For You skips these searches while data saving is active. |
| More like what you loved | Adds a few cards from a search for a title you loved and from tags next to your favorites, using up to three extra searches per refresh. Skipped while saving data. It is on by default. See [More like what you loved](recommendations.md#more-like-what-you-loved). |
| Lower repeated picks | For You moves a manga lower when it has shown it before and you haven’t opened, saved or rated it. **Keep it lower for** sets how many days that lasts. **Repeat history** lists the manga For You has shown, starting with the ones that may appear lower. Tap **Clear** on a manga, or **Clear all**, to show them normally again. Tap **Undo** to put them back. Your ratings, library and tracking don’t change. |
| Source order | Enable or disable each source for recommendations and arrange their priority. You can reset the order, or apply a suggested order based on source fit when that action is offered. |

<p align="center"><img src="../visual-guide/v0.8.24/for-you-feed.png" width="260" alt="For You feed settings with the looser matches switch"></p>
<p align="center"><em>v0.8.24 · For You feed: looser matches, the preview, new-release exploration, and repeat display.</em></p>

<p align="center"><img src="../visual-guide/v0.8.24/for-you-feed-sources.png" width="260" alt="Source priority list with one-line status tags"></p>
<p align="center"><em>v0.8.24 · Each source row shows one-line tags. Boosted is outlined because it is your own choice.</em></p>

<p align="center"><img src="../visual-guide/v0.8.25/for-you-feed-exploration.png" width="260" alt="For You feed settings with Explore new releases, New-release coverage, and the More like what you loved switch"></p>
<p align="center"><em>More like what you loved, below the new-release settings (v0.8.25).</em></p>

**Higher priority** identifies sources at the top of your enabled order. **Great fit** describes fit evidence. The **Top Picks** count records past contributions, and **Shown** counts matches in the latest refresh after filters and duplicate handling.

## Focus modes

Saved **Focus modes** can be renamed, deleted, and moved up or down here. They are the same modes used by For You's Focus control, not a separate set of settings. Deleting a saved mode does not delete manga from your library. See [Recommendations](recommendations.md#focus-on-what-you-want-now) for choosing tags in Focus.

<p align="center"><img src="../visual-guide/v0.8.24/focus-modes-settings.png" width="260" alt="Focus modes page with no saved modes yet"></p>
<p align="center"><em>v0.8.24 · Saved Focus modes are listed here once you save one from For You.</em></p>

## Find new sources

Use this page to choose or check sources.

- **Check new sources against your taste** opens the run screen. Use **Check N sources** for one batch or **Run all eligible sources** for all remaining eligible sources. See [Start a check](source-evaluation.md#before-starting-a-check) for setup and cleanup.
- **Suggested for you** shows extensions you can choose to install. See [Sources](sources.md).
- **Refresh suggestions**, directly under **Suggested for you**, checks saved results again with your current ratings, newer extension versions or outdated results. It is unavailable while a check runs and when there is nothing to recheck. See [Refresh suggestions](source-evaluation.md#update-results).
- **Check sources automatically** repeats For You search checks on a schedule.
- **How checks install extensions** controls how the app installs extensions for checks and tries to remove them afterward. When the installer is ready, the row shows the one in use; tap it to change it.
- If a check left an extension installed, a notice at the top offers **Request uninstall**.

<p align="center"><img src="../visual-guide/v0.8.24/find-new-sources.png" width="260" alt="Find new sources page with Source evaluation, Suggested for you and Automatic check"></p>
<p align="center"><em>Find new sources in v0.8.24, when the switch was labelled Check automatically.</em></p>

### Automatic check

| Setting | What it changes |
| --- | --- |
| Check sources automatically | Off by default. Tests whether For You can still find matches on installed sources. See [which sources are checked](source-evaluation.md#automatic-check). |
| How often | Every 7, 14, or 30 days, or a custom number of days from 1 to 90. The default is 14 days. Check this row for the next run. **Waiting to check** means the check is due and Android has yet to start it. |
| Only on connections that don’t count data | Waits for a connection Android treats as not counting data, such as most Wi-Fi networks. On by default. |
| Only when battery is not low | Skips the check while the battery is low. It is on by default. |
| Skip sources that find nothing | For You skips a source only when its latest check found no usable picks and For You has shown nothing from it in at least three recent refreshes. Your source order and choices are never changed. |

The network and battery requirements apply for the whole check, not only when it starts. If they stop being met partway through, the check stops, and a later scheduled check picks up the sources that are still out of date. Turning **Check sources automatically** off also stops a check it has already started. A check you start yourself from Source evaluation is not affected by these settings.

Look under **Troubleshooting** to see sources skipped by **Skip sources that find nothing**. Turn that switch off to stop automatic skipping; your other source choices and content filters still apply. The app also avoids skipping every available source at once.

<details>
<summary>Show screenshot · Automatic check</summary>

<p align="center"><img src="../visual-guide/v0.9.3-dev/find-schedule.png" width="280" alt="Automatic check — Set the interval and network conditions for automatic checks"></p>
<p align="center"><em>v0.9.3 development build · Set the interval and network conditions for automatic checks.</em></p>

</details>

## Speed and data

<details>
<summary>Show screenshot · Speed and data</summary>

<p align="center"><img src="../visual-guide/v0.9.3-dev/data-and-discovery-history.png" width="280" alt="Speed and data — Choose when to use less data"></p>
<p align="center"><em>v0.9.3 development build · Choose when to use less data.</em></p>

</details>

### Use less data on recommendations

| Choice | What it does |
| --- | --- |
| Automatic | Uses less data when Android reports a metered or slow connection. A metered connection is one marked as having a data limit or usage charge. This is the default. |
| Always | Reduces optional searching on every connection. |
| Never | Uses your normal search settings, without these extra reductions. Other search limits still apply. |

<p align="center"><img src="../visual-guide/v0.8.24/speed-and-data.png" width="260" alt="Speed and data page with Use less data on recommendations set to Automatic"></p>
<p align="center"><em>v0.8.24 · Use less data on recommendations, set to Automatic.</em></p>

While saving data, For You:

- skips the optional extra discovery page and new-release exploration;
- tries fewer search variations per source;
- stops once about half the usual number of rows are ready, so sources further down your list may not be searched.

A manga’s Recommendations and the library recommendation search use at most 6 sources instead of 20 and fetch fewer details. During a For You refresh, data saving caps the initial chapter-count check at 20 titles and skips checks triggered by scrolling.

### Choose result and search limits

A limit is not a promise that the source will return that many suitable manga.

| Setting | What it changes |
| --- | --- |
| Results per source | Limits the manga cards shown in each For You source row. It does not turn off your manga filters. |
| Results per source in group recommendations | Sets the initial number displayed for each source in group recommendations. Open a source to see more. This is separate from the For You row limit. |
| Detail pages per source | When a manga is missing tags, For You opens its page to read them. This sets how many pages each source can open per refresh. More pages can help ordering, but take more time and source requests. |
| Search more pages | **Off** checks only the first page. **Standard** checks one additional page per source. **Extended** can check up to three additional pages. More searching can use more data and take longer. |
| Results from extra pages | Limits extra manga checked on additional pages. A value of 0 turns off that extra checking. Raising it does not guarantee more manga will pass your filters. |

<details>
<summary>Show screenshot · Choose result and search limits</summary>

<p align="center"><img src="../visual-guide/v0.9.3-dev/speed-data.png" width="280" alt="Choose result and search limits — Set separate limits for results and detail pages"></p>
<p align="center"><em>v0.9.3 development build · Set separate limits for results and detail pages.</em></p>

</details>

### Manage remembered discoveries

**Reset For You discovery history** clears remembered discoveries and their search-page progress. Confirm the reset, then refresh For You to discover again from the beginning. This does not clear your ratings, seen-manga history, or source settings.

<details>
<summary>Show screenshot · Manage remembered discoveries</summary>

<p align="center"><img src="../visual-guide/v0.9.3-dev/data-and-discovery-history.png" width="280" alt="Manage remembered discoveries — Find Reset For You discovery history below the search limits"></p>
<p align="center"><em>v0.9.3 development build · Find Reset For You discovery history below the search limits.</em></p>

</details>

## Groups and ratings

A linked version is the same manga available from another source. It is not a software update or a different version of the app. These controls can also be found through settings search.

<p align="center"><img src="../visual-guide/v0.8.24/linked-versions-settings.png" width="260" alt="Groups and ratings page (earlier layout)"></p>
<p align="center"><em>v0.8.24 · Rating prompts, linked-version tracking, and same-manga matching.</em></p>

| Setting | What it lets you choose |
| --- | --- |
| Results per source | Show 1 to 10 possible matches from each source when finding other versions of a manga. This is separate from the For You result limit and does not change normal search. |
| Select matches by default | Start with all possible matches selected, none selected, or exact title matches selected. Check the results yourself before confirming; similar titles are not proof that the manga is the same. |
| Use top-right rating actions | Put rating actions in the top-right menu instead of directly on each rated manga card. This changes where you act, not the saved rating. |
| Ask for a rating after finishing | Offer to rate the manga after you finish its latest available chapter. Declining does not change your rating. |
| Ask about other sources | After you rate a manga you just finished, offer to apply the rating to versions on other sources. Cancelling the follow-up keeps the original rating you saved. |
| Rate a group together | Also give your rating to the versions you confirmed as the same manga on other sources (in v0.8.25, whether or not you track them locally). A newly confirmed version receives the group's rating, unless you have already rated that version yourself. Leave this off to rate versions separately. |
| Track a group together | Starting local tracking on one version can also start it on linked versions, and linking an external tracker entry to one version also links it to confirmed versions that do not have one yet. |
| Choose reading status automatically | Use chapter progress to choose Plan to read, Reading, or Completed. On hold and Dropped remain choices you can make yourself. |
| Choose a primary version automatically | When you have not chosen a version yourself, use the most-read linked version for the group's cover and title; equal read counts prefer the earlier rating. Your explicit choice takes precedence. |
| Review same-manga matches | Check which versions are confirmed as the same manga and which matches were rejected or still need review. |

To choose external tracker matches yourself, turn off **Settings > Tracking > Link external trackers automatically**. This separate setting is on by default. See [automatic linking](local-tracking.md#connect-an-external-tracker).

See [Ratings](ratings.md) for group actions and [Local tracking](local-tracking.md) for chapter progress, refresh, and stopping progress sharing with one version.

### Choose comparison previews

The **Best Version** section sets how Best Version compares versions. **Sample pages per source** sets how many sample pages appear for each source. More samples give you more to compare, but require more image loading. **Avoid first pages in preview** skips the first one or two pages when choosing samples, which can avoid credits, covers, and advertisements.

These settings control which sample pages appear. Tap **Preview chapter** to inspect the full chapter even if the sample images fail. Press **Back** to return to the comparison. See [Comparing versions](versions.md).

**Quality signal history** opens the recorded quality information for your sources.

<details>
<summary>Show screenshot · Choose comparison previews</summary>

<p align="center"><img src="../visual-guide/v0.9.3-dev/comparison-options.png" width="280" alt="Choose comparison previews — Choose how many sample pages to load per source"></p>
<p align="center"><em>v0.9.3 development build · Choose how many sample pages to load per source.</em></p>

</details>

## Troubleshooting

| Section | What it shows |
| --- | --- |
| Source diagnostics | **In v0.8.25:** at the top of the page itself, not behind another screen. Sources that failed to load since the app started, with **Details** to retry, update, reinstall, uninstall or disable loading; crashed or blocked extensions; **Copy diagnostics**; and **View evaluation warning**. When nothing has failed, the page shows **No issues found**. Before v0.8.25 a **Sources with problems** row opened the Source evaluation page for these. |
| Reset and clear | **In v0.8.25:** four actions, each with a line saying what it does and a confirmation that names it: Forget disliked sources, Show hidden suggestions again, Clear Not interested titles, and Reset the recheck reminder. See [Reset and clear](source-evaluation.md#reset-and-clear). |
| Skipped on For You | Sources that **Skip sources that find nothing** is currently skipping, and why. This section appears only when the automatic check and that switch are both on. |
| Taste diagnostics | How your ratings and tags were turned into a taste profile. |
| Source details and tag checks | How well each source's tags match the genres For You understands. The first 20 sources are listed straight away, with **Show all** for the rest. |

<p align="center"><img src="../visual-guide/v0.8.24/troubleshooting.png" width="260" alt="Troubleshooting page listing sources with problems, then taste diagnostics"></p>
<p align="center"><em>The v0.8.24 layout. Open Source diagnostics on the current page.</em></p>

These sections explain what the app knows about your sources and preferences. Details supplied by a source can still be missing or wrong.

## Apply a change

Settings are saved automatically; there is no Save button. Return to For You and refresh when prompted to use your new choices.

<details>
<summary>Show screenshot · Apply a change</summary>

<p align="center"><img src="../visual-guide/v0.8.24/for-you-rows.png" width="280" alt="Apply a change — Return to For You to see the source rows after a refresh"></p>
<p align="center"><em>v0.8.24 · Return to For You to see the source rows after a refresh.</em></p>

</details>

## Navigation map

![Open Recommendation Settings, choose a feature, then open its page.](../diagrams/recommendation-settings/navigation.svg)

Each entry opens one page. **Find new sources** links to **Check new sources against your taste** and **Suggested for you**. **Search settings** is a separate way to jump directly to a control; it is not another entry.

<details>
<summary>Show screenshot · Navigation map</summary>

<p align="center"><img src="../visual-guide/v0.9.3-dev/settings.png" width="280" alt="Navigation map — Open Recommendation Settings from the main settings list"></p>
<p align="center"><em>v0.9.3 development build · Open Recommendation Settings from the main settings list.</em></p>

</details>

## Search for a setting

![Search for a setting, choose a result, then review or change its value.](../diagrams/recommendation-settings/search.svg)

Search results explain both the setting and the page that contains it. In v0.9.0, changing your search takes you to the first match. Open a result and tap Back to return to your place.

<details>
<summary>Show screenshot · Search for a setting</summary>

<p align="center"><img src="../visual-guide/v0.9.3-dev/search-group-settings.png" width="280" alt="Search for a setting — Search for a setting by name, then tap the result"></p>
<p align="center"><em>v0.9.3 development build · Search for a setting by name, then tap the result.</em></p>

</details>

## Quick-access panel

![Open the edge panel, choose a settings shortcut, or close it with Back or the handle.](../diagrams/recommendation-settings/quick-access.svg)

On a rated manga list, use the handle at the edge of the screen to open settings shortcuts. Close the panel with **Back** or choose an entry. In For You, use the gear in the toolbar to open Recommendation Settings.

<p align="center"><img src="../visual-guide/v0.9.3-dev/quick-access.png" width="300" alt="Quick-access panel — Tap the edge handle to open shortcuts. Tap the cross to close them"></p>
<p align="center"><em>v0.9.3 development build · sample data · Tap the edge handle to open shortcuts. Tap the cross to close them.</em></p>

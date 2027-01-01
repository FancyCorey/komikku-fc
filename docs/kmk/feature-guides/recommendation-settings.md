# Configuring personalized recommendations

Choose what appears in For You, which sources it searches and how much data it uses. You can also manage linked manga versions and rating prompts here.

## Where you find it

Open **Settings > Recommendations**, or tap the gear in the For You toolbar. The first page lists one entry per feature, and each row shows that feature's current value.

| Entry | What it covers |
| --- | --- |
| Your taste | Ratings and manga you already know, minimum chapter count, recent reading, preferred and blocked tags, taste suggestions, recommendation languages, and **Source match**. |
| For You feed | Showing the For You tab, looser matches, the For You preview, new-release exploration, repeat display, and source order. |
| Focus modes | Saved Focus modes used by For You's Focus control. |
| Find new sources | [Check sources against your taste](source-evaluation.md), [Suggested sources for you](sources.md), **Refresh suggestions**, and **How checks install extensions**. |
| Automatic checks | Check whether For You can still find manga on installed sources. Choose when the checks run and whether to skip sources that keep finding nothing. |
| Speed and data | Data saving, result limits, extra details, extra pages, and discovery history. |
| Groups and ratings | Rating prompts, tracking a group together, same-manga matching, and Best Version previews. |
| Troubleshooting | Source diagnostics and loading problems, Reset and clear, sources skipped by the automatic check, taste diagnostics, and source tag quality. |

On a phone, choose an entry to open its page, then press Back to return to the list. On a wider screen, the list stays on the left and the chosen page opens beside it. In both layouts, the row for the page you are on keeps a filled icon. The For You menu also has **Check sources against your taste**.

<p align="center"><img src="../visual-guide/v0.9.4/for-you-settings.png" width="280" alt="Recommendation settings list with Automatic checks and Focus modes"></p>
<p align="center"><em>v0.9.4 preview · This screen was called For You. Open Recommendations in Settings today.</em></p>

<p align="center"><a href="../diagrams/guide-flows/recommendation-settings/where-you-find-it.svg"><img src="../diagrams/guide-flows/recommendation-settings/where-you-find-it.svg" width="355" alt="Open Recommendations in Settings or tap the gear in For You."></a></p>

## How the settings are organized

Each page groups related controls under short headings. [Settings search](#search-for-a-setting) finds controls by name or summary and opens their pages. In v0.9.0, search for **tracked manga groups** (older words such as **linked manga** also work) and choose **Manga groups** to open group management directly. See [Manage groups you already have](local-tracking.md#manage-groups-you-already-have).

<p align="center"><a href="../diagrams/guide-flows/recommendation-settings/how-the-settings-are-organized.svg"><img src="../diagrams/guide-flows/recommendation-settings/how-the-settings-are-organized.svg" width="480" alt="Browse by feature or search by a word in the setting."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/rec-index.png" width="280" alt="Tap a topic to open its settings page."></p>
<p align="center"><em>v0.9.3 development build · Tap a topic to open its settings page.</em></p>

## Your taste

Open **Your taste** to review the ratings, reading history, tags, and languages that shape your recommendations.

In Fix 1, tag suggestions and diagnostics load when you open them. If the app can’t read your ratings, tap **Retry**. A request for more ratings means the check finished and there isn’t enough information yet.

<p align="center"><img src="../visual-guide/v0.9.6-fix1/your-taste.png" width="280" alt="Minimum chapter count filters suggestions. Influence of short manga changes how much short series shape your recommendations."></p>
<p align="center"><em>v0.9.6-fix1 Dev · Minimum chapter count filters suggestions. Influence of short manga changes how much short series shape your recommendations.</em></p>

<p align="center"><a href="../diagrams/guide-flows/recommendation-settings/your-taste.svg"><img src="../diagrams/guide-flows/recommendation-settings/your-taste.svg" width="480" alt="Choose ratings, recent reading, tags and languages under Your taste."></a></p>

### Choose how much there is to read

Set **Minimum chapter count** to a number from 0 to 50. **0** means **Off**, which is the default, so there is no minimum. Choosing 1 to 50 hides manga with a known count below your choice. This changes recommendations, not your library or saved reading progress.

<p align="center"><img src="../visual-guide/v0.8.24/your-taste.png" width="260" alt="Your taste page with known-manga choices, minimum chapter count and recent reading"></p>
<p align="center"><em>v0.8.24 · Your taste: known manga, minimum chapter count, and recent reading.</em></p>

Some sources do not give a chapter count with their search results. For You checks the chapter lists of displayed titles with unknown counts and removes titles below your minimum as results arrive. With data saving active, it checks up to 20 titles. Checked counts are remembered for up to two weeks. Titles with unknown counts can still appear.

The setting does not guarantee that every suggested manga has the requested number of chapters. Lower the number or turn it off if too few results remain.

<p align="center"><a href="../diagrams/guide-flows/recommendation-settings/choose-how-much-there-is-to-read.svg"><img src="../diagrams/guide-flows/recommendation-settings/choose-how-much-there-is-to-read.svg" width="480" alt="Zero turns off minimum chapter count. Higher values filter out known shorter series."></a></p>

### Use recent reading

**Recent reading influence** controls how strongly recent reads affect For You. Choose **Low** for a small nudge, **Balanced** for the usual mix, or **High** or **Very high** to follow your current interests more closely. **Off** stops recent reads from influencing your picks.

**Use recent reading** is on by default. It favors tags from manga you read recently, alongside your saved ratings. Under **Count reading from the last**, choose 1 to 30 days (7 by default). The more you read with a tag and the more recently you read it, the more the tag can rise. Blocked and disliked tags are not boosted. For equal reading activity, Love gives twice the recent-reading boost of Like before the per-tag limit. Unrated reading still counts. Dislike or Not interested on a manga or a confirmed version prevents that work from contributing recent interest.

**Influence of short manga** controls how strongly very short manga affect recent-reading suggestions. It ranges from 1 to 50 (3 by default). For example, at 3, reading a one-chapter manga counts as one third of a full read for this calculation, rather than a full read. It does not change your reading progress or hide short manga; **Minimum chapter count** above is the separate filter for that.

<p align="center"><img src="../visual-guide/v0.9.3-dev/preferred-tags.png" width="280" alt="Your taste showing the recent-reading window and minimum reading length above tag preferences"></p>
<p align="center"><em>v0.9.3 development build · Set the recent-reading window and minimum length above Tag preferences.</em></p>

<p align="center"><a href="../diagrams/guide-flows/recommendation-settings/use-recent-reading.svg"><img src="../diagrams/guide-flows/recommendation-settings/use-recent-reading.svg" width="452" alt="Recent reading can boost tags based on how recently and how much you read."></a></p>

### Control familiar manga and tags

For You leaves out titles marked **Dislike** or **Not interested**, including their confirmed versions. Under **Ratings and known manga**, choose whether liked and loved titles can reappear or whether to hide all rated titles. These choices still apply to Top Picks when **Hide manga you already know** is on. That switch hides titles you have rated, added to your library, or started reading from source rows in For You.

Add a genre or tag as **Preferred** to favor matching manga, or as **Blocked** to exclude matches. You can edit or delete your saved choices. Taste suggestions come from your rated manga, and a suggestion is saved as preferred or blocked only when you choose that action. A suggestion is not a setting already applied for you.

**Languages for recommendations** chooses the languages For You can search. Suggested sources for you also uses them for its suggestions.

<p align="center"><img src="../visual-guide/v0.9.3-dev/blocked-tags.png" width="280" alt="Blocked tags and an unapplied preferred-tag suggestion in Your taste"></p>
<p align="center"><em>v0.9.3 development build · Review your blocked tags. Tap Prefer to apply a suggested preference.</em></p>

<p align="center"><a href="../diagrams/guide-flows/recommendation-settings/control-familiar-manga-and-tags.svg"><img src="../diagrams/guide-flows/recommendation-settings/control-familiar-manga-and-tags.svg" width="407" alt="Use Ratings and known manga for familiar titles or Tag preferences for topics."></a></p>

### Source match

In **Your taste**, find **Source match** above **Languages for recommendations**. It checks For You searches for sources with eligible saved evaluations. It can temporarily install a missing extension when Private installer is available. If no saved checks are eligible, open **Check sources against your taste** from the empty state. See [Source match](source-evaluation.md#source-match).

<p align="center"><img src="../visual-guide/v0.8.25/your-taste-source-match.png" width="280" alt="Source match showing that no saved checks are available"></p>
<p align="center"><em>v0.8.25 development build · The empty state appears when there are no eligible saved checks.</em></p>

<p align="center"><a href="../diagrams/guide-flows/recommendation-settings/source-match.svg"><img src="../diagrams/guide-flows/recommendation-settings/source-match.svg" width="480" alt="Source match checks existing results when eligible. Otherwise, check new sources first."></a></p>

## For You feed

| Setting | What it changes |
| --- | --- |
| Show For You tab | Shows or hides the For You tab in Browse. While it is hidden, your settings are kept and apply again when you show it. |
| Show looser matches | When a source returns manga but none of them match your taste, its row can show up to four of them under **Shown without a taste match**. Your filters still apply. It is on by default. |
| Preview For You | Shows your last For You results without starting a new search. |
| Explore new releases | Choose how many sources For You searches for newer manga. For You skips these searches while data saving is active. |
| More like what you loved | Adds a few cards from a search for a title you loved and from tags next to your favorites, using up to three extra searches per refresh. Skipped while saving data. It is on by default. See [More like what you loved](recommendations.md#more-like-what-you-loved). |
| Lower repeated picks | For You moves a manga lower when it has shown it before and you haven’t opened, saved or rated it. **Keep it lower for** sets how many days that lasts. **Repeat history** lists the manga For You has shown, starting with the ones that may appear lower. Tap **Clear** on a manga, or **Clear all**, to show them normally again. Tap **Undo** to put them back. Your ratings, library and tracking don’t change. |
| Rest manga you keep passing | Leaves out a manga after For You has shown it four times and you haven’t opened, saved, rated or tracked it. It can return when the **Keep it lower for** time ends. Needs **Lower repeated picks**. |
| Hidden manga | Lists the manga you [hid from For You](recommendations.md#hide-manga-without-rating-it). Select the ones you want back and tap **Unhide**, or tap **Unhide all**. |
| Source order | Enable or disable each source for recommendations and arrange their priority. You can reset the order, or apply a suggested order based on source fit when that action is offered. |

<p align="center"><img src="../visual-guide/v0.8.24/for-you-feed.png" width="260" alt="For You feed settings with the looser matches switch"></p>
<p align="center"><em>v0.8.24 · For You feed: looser matches, the preview, new-release exploration, and repeat display.</em></p>

<p align="center"><img src="../visual-guide/v0.8.24/for-you-feed-sources.png" width="260" alt="Source priority list with one-line status tags"></p>
<p align="center"><em>v0.8.24 · Each source row shows one-line tags. Boosted is outlined because it is your own choice.</em></p>

<p align="center"><img src="../visual-guide/v0.8.25/for-you-feed-exploration.png" width="260" alt="For You feed settings with Explore new releases, New-release coverage, and the More like what you loved switch"></p>
<p align="center"><em>More like what you loved, below the new-release settings (v0.8.25).</em></p>

**Higher priority** identifies sources at the top of your enabled order. **Great fit** describes fit evidence. The **Top Picks** count records past contributions, and **Shown** counts matches in the latest refresh after filters and duplicate handling.

<p align="center"><a href="../diagrams/guide-flows/recommendation-settings/for-you-feed.svg"><img src="../diagrams/guide-flows/recommendation-settings/for-you-feed.svg" width="480" alt="Change discovery, arrange sources or preview the latest results from For You feed."></a></p>

## Focus modes

Tap **Open Focus on For You** to choose tags or apply a saved mode. If the tab is hidden, turn off **Hide For You tab** in **Settings > Browse** first.

Rename, reorder, or delete saved modes under **Focus modes**. Deleting a mode leaves your library intact. See [Recommendations](recommendations.md#focus-on-what-you-want-now) for choosing tags in Focus.

<p align="center"><img src="../visual-guide/v0.9.4/focus-modes.png" width="280" alt="Focus modes with Open Focus on For You"></p>
<p align="center"><em>v0.9.4 development preview · Open the Focus picker from Settings.</em></p>

<p align="center"><a href="../diagrams/guide-flows/recommendation-settings/focus-modes.svg"><img src="../diagrams/guide-flows/recommendation-settings/focus-modes.svg" width="480" alt="Apply Focus tags now or save a mode to reuse them."></a></p>

## Find new sources

Use **Check sources against your taste** for new extensions and **Refresh suggestions** to revisit previous results.

- **Check sources against your taste** opens the run screen. Use **Check N sources** for one batch or **Run all eligible sources** for all remaining eligible sources. See [Start a check](source-evaluation.md#before-starting-a-check) for setup and cleanup.
- **Suggested sources for you** shows extensions you can choose to install. See [Sources](sources.md).
- **Refresh suggestions**, directly under **Suggested sources for you**, checks saved results again with your current ratings, newer extension versions or outdated results. It is unavailable while a check runs and when there is nothing to recheck. See [Refresh suggestions](source-evaluation.md#refresh-suggestions).
- **How checks install extensions** controls how the app installs extensions for checks and tries to remove them afterward. When the installer is ready, the row shows the one in use; tap it to change it.
- If a check left an extension installed, a notice at the top offers **Request uninstall**.

<p align="center"><img src="../visual-guide/v0.9.3-dev/find-new.png" width="280" alt="Find new sources with a check entry, suggestions and Refresh suggestions"></p>
<p align="center"><em>v0.9.3 development build · Choose a new-source check, review suggestions or refresh saved results.</em></p>

<p align="center"><a href="../diagrams/guide-flows/recommendation-settings/find-new-sources.svg"><img src="../diagrams/guide-flows/recommendation-settings/find-new-sources.svg" width="480" alt="Which action to use for a new check, saved results or installer setup"></a></p>

## Automatic checks

Open **Settings > Recommendations > Automatic checks** to schedule searches on installed sources.

| Setting | What it changes |
| --- | --- |
| Recheck installed sources automatically | Off by default. Tests whether For You can still find matches on installed sources. See [which sources are checked](source-evaluation.md#automatic-check). |
| How often | Every 7, 14, or 30 days, or a custom number of days from 1 to 90. The default is 14 days. Check this row for the next run. **Waiting to check** means the check is due and Android has yet to start it. |
| Only on unmetered connections | Also runs on other connections that don’t count toward a data limit. On by default. |
| Only when battery is not low | Skips the check while the battery is low. It is on by default. |
| Skip sources that find nothing | For You skips a source only when its latest check found no usable picks and For You has shown nothing from it in at least three recent refreshes. Your source order and choices are never changed. |

The network and battery requirements apply for the whole check, not only when it starts. If they stop being met partway through, the check stops, and a later scheduled check picks up the sources that are still out of date. Turning **Recheck installed sources automatically** off also stops a check it has already started. A check you start yourself from Source evaluation is not affected by these settings.

Look under **Troubleshooting** to see sources skipped by **Skip sources that find nothing**. Turn that switch off to stop automatic skipping; your other source choices and content filters still apply. The app also avoids skipping every available source at once.

<p align="center"><img src="../visual-guide/v0.9.4/automatic-checks.png" width="280" alt="Automatic checks with schedule, network, and battery options"></p>
<p align="center"><em>v0.9.4 development preview · Choose when installed sources are checked.</em></p>

<p align="center"><a href="../diagrams/guide-flows/recommendation-settings/automatic-check.svg"><img src="../diagrams/guide-flows/recommendation-settings/automatic-check.svg" width="336" alt="Choose an interval in Automatic checks. Review skipped sources in Troubleshooting."></a></p>

## Speed and data

Open **Speed and data**. **Use less data on recommendations** is first. Below it, choose how much For You searches and how many results it shows.

<p align="center"><img src="../visual-guide/v0.9.3-dev/speed-data.png" width="280" alt="Speed and data with result limits, detail limits and extra search pages"></p>
<p align="center"><em>v0.9.3 development build · Choose limits for results, details and extra pages.</em></p>

<p align="center"><a href="../diagrams/guide-flows/recommendation-settings/speed-and-data.svg"><img src="../diagrams/guide-flows/recommendation-settings/speed-and-data.svg" width="245" alt="Set data and search limits or reset discovery history under Speed and data."></a></p>

### Use less data on recommendations

| Choice | What it does |
| --- | --- |
| Automatic | Uses less data when Android reports a metered or slow connection, or while Battery Saver is on. A metered connection is one marked as having a data limit or usage charge. This is the default. |
| Always | Reduces optional searching on every connection. |
| Never | Uses your normal search settings, without these extra reductions. Other search limits still apply. |

<p align="center"><img src="../visual-guide/v0.8.24/speed-and-data.png" width="260" alt="Speed and data page with Use less data on recommendations set to Automatic"></p>
<p align="center"><em>v0.8.24 · Use less data on recommendations, set to Automatic.</em></p>

While saving data, For You:

- skips the optional extra discovery page and new-release exploration;
- tries fewer search variations per source;
- stops once about half the usual number of rows are ready, so sources further down your list may not be searched.

A manga’s Recommendations and the library recommendation search use at most 6 sources instead of 20 and fetch fewer details. During a For You refresh, data saving caps the initial chapter-count check at 20 titles and skips checks triggered by scrolling.

<p align="center"><a href="../diagrams/guide-flows/recommendation-settings/use-less-data-on-recommendations.svg"><img src="../diagrams/guide-flows/recommendation-settings/use-less-data-on-recommendations.svg" width="480" alt="Automatic reduces searches on slower or metered connections. Always and Never override it."></a></p>

### Choose result and search limits

Choose a limit based on whether you want to show more cards, look up missing tags, or search extra pages. The [Speed and data screen](#speed-and-data) shows these controls together.

| Setting | What it changes |
| --- | --- |
| Results per source | Limits the manga cards shown in each For You source row. It does not turn off your manga filters. |
| Results per source in group recommendations | Sets the initial number displayed for each source in group recommendations. Open a source to see more. This is separate from the For You row limit. |
| Detail pages per source | For You can open detail pages to find missing tags. This limit applies per source on each refresh. Boosted sources get twice the limit. Choose **Off** (0) to skip these lookups for every source. |
| Search more pages | **Off** checks only the first page. **Standard** checks one additional page per source. **Extended** can check up to three additional pages. More searching can use more data and take longer. |
| Results from extra pages | Limits extra manga checked on additional pages. A value of 0 turns off that extra checking. Raising it does not guarantee more manga will pass your filters. |

<p align="center"><a href="../diagrams/guide-flows/recommendation-settings/choose-result-and-search-limits.svg"><img src="../diagrams/guide-flows/recommendation-settings/choose-result-and-search-limits.svg" width="480" alt="Choose separate limits for cards shown, missing details and additional search results."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/speed-data.png" width="280" alt="Set the results per source, detail page limit, and how many additional pages the app searches."></p>
<p align="center"><em>v0.9.3 development build · Set the results per source, detail page limit, and how many additional pages the app searches.</em></p>

### Manage remembered discoveries

**Reset For You discovery history** clears remembered discoveries and their search-page progress. Confirm the reset, then refresh For You to discover again from the beginning. This does not clear your ratings, seen-manga history, or source settings.

<p align="center"><img src="../visual-guide/v0.9.3-dev/data-and-discovery-history.png" width="280" alt="Manage remembered discoveries — Find Reset For You discovery history below the search limits"></p>
<p align="center"><em>v0.9.3 development build · Find Reset For You discovery history below the search limits.</em></p>

<p align="center"><a href="../diagrams/guide-flows/recommendation-settings/manage-remembered-discoveries.svg"><img src="../diagrams/guide-flows/recommendation-settings/manage-remembered-discoveries.svg" width="276" alt="Confirm the discovery history reset, then refresh For You to search again."></a></p>

<a name="linked-versions-and-ratings"></a>

## Groups and ratings

A group connects versions of the same manga from different sources. When the reader asks **Treat these as the same manga?**, tap the gear to review how the group shares ratings, progress and tracking before you confirm.

<p align="center"><img src="../visual-guide/v0.9.6-fix1/group-sharing-gear.png" width="260" alt="Group settings gear beside Treat these as the same manga in the reader"></p>
<p align="center"><em>v0.9.6-fix1 · Check what the versions will share before you group them.</em></p>

| Setting | What it lets you choose |
| --- | --- |
| Title matches per source | Show 1 to 10 possible matches from each source when finding other versions of a manga. This is separate from the For You result limit and does not change normal search. |
| Which versions start selected | Start with all possible matches selected, none selected, or exact title matches selected. Check the results yourself before confirming; similar titles are not proof that the manga is the same. |
| Use top-right rating actions | Put rating actions in the top-right menu instead of directly on each rated manga card. This changes where you act, not the saved rating. |
| Ask for a rating after finishing | Offer to rate the manga after you finish its latest available chapter. Declining does not change your rating. |
| Ask about other sources | After you rate a manga you just finished, offer to apply the rating to versions on other sources. Cancelling the follow-up keeps the original rating you saved. |
| Rate a group together | Rating one version also rates the other confirmed versions in its group. Leave this off to rate versions separately. |
| Track a group together | Starting local tracking on one version can also start it on linked versions, and linking an external tracker entry to one version also links it to confirmed versions that do not have one yet. |
| Choose reading status automatically | Use chapter progress to choose Plan to read, Reading, or Completed. On hold and Dropped remain choices you can make yourself. |
| Choose the main source automatically | When you have not chosen a version yourself, use the most-read linked version for the group's cover and title; equal read counts prefer the earlier rating. Your explicit choice takes precedence. |
| Review same-manga matches | Check which versions are confirmed as the same manga and which matches were rejected or still need review. |

From **Groups and ratings**, open **Tracking** to manage tracker updates and automatic links. **Settings > Tracking** links back to **Track a group together**.

To choose external tracker matches yourself, turn off **Link external trackers automatically** in **Tracking**. See [automatic linking](local-tracking.md#connect-an-external-tracker).

See [Ratings](ratings.md) for group actions and [Local tracking](local-tracking.md) for chapter progress, refresh, and stopping progress sharing with one version.

<p align="center"><img src="../visual-guide/v0.9.3-dev/group-sharing.png" width="280" alt="Groups and ratings with controls for shared ratings, tracking and automatic grouping"></p>
<p align="center"><em>v0.9.3 development build · Choose which actions apply across versions of the same manga.</em></p>

<p align="center"><a href="../diagrams/guide-flows/recommendation-settings/groups-and-ratings.svg"><img src="../diagrams/guide-flows/recommendation-settings/groups-and-ratings.svg" width="471" alt="Groups and ratings includes rating prompts, group sharing, version matching and preview options."></a></p>

### Choose comparison previews

The **Best Version** section sets how Best Version compares versions. **Sample pages per source** sets how many sample pages appear for each source. More samples give you more to compare, but require more image loading. **Avoid first pages in preview** skips the first one or two pages when choosing samples, which can avoid credits, covers, and advertisements.

These settings control which sample pages appear. Tap **Preview chapter** to inspect the full chapter even if the sample images fail. Press **Back** to return to the comparison. See [Comparing versions](versions.md).

**Quality signal history** opens the recorded quality information for your sources.

<p align="center"><img src="../visual-guide/v0.9.3-dev/comparison-options.png" width="280" alt="Choose comparison previews — Choose how many sample pages to load per source"></p>
<p align="center"><em>v0.9.3 development build · Choose how many sample pages to load per source.</em></p>

<p align="center"><a href="../diagrams/guide-flows/recommendation-settings/choose-comparison-previews.svg"><img src="../diagrams/guide-flows/recommendation-settings/choose-comparison-previews.svg" width="480" alt="Choose how many sample pages to load and whether to skip the first pages."></a></p>

## Troubleshooting

| Section | What it shows |
| --- | --- |
| Source diagnostics | At the top of the page. Sources that failed to load since the app started, with **Details** to retry, update, reinstall, uninstall or disable loading; crashed or blocked extensions; **Copy diagnostics**; and **View evaluation warning**. When nothing has failed, the page shows **No issues found**. |
| Reset and clear | Choose a reset and confirm it. The actions are Forget disliked sources, Show hidden suggestions again, Clear Not interested titles, and Reset the recheck reminder. See [Reset and clear](source-evaluation.md#reset-and-clear). |
| Skipped on For You | Sources that **Skip sources that find nothing** is currently skipping, and why. This section appears only when the automatic check and that switch are both on. |
| Taste diagnostics | How your ratings and tags were turned into a taste profile. |
| Source details and tag checks | How well each source's tags match the genres For You understands. The first 20 sources are listed straight away, with **Show all** for the rest. |

These sections explain what the app knows about your sources and preferences. Details supplied by a source can still be missing or wrong.

<p align="center"><img src="../visual-guide/v0.8.25/troubleshooting.png" width="280" alt="Troubleshooting showing Source diagnostics and Reset and clear"></p>
<p align="center"><em>v0.8.25 · Open Details for the source-loading warning or scroll to Reset and clear.</em></p>

<p align="center"><a href="../diagrams/guide-flows/recommendation-settings/troubleshooting.svg"><img src="../diagrams/guide-flows/recommendation-settings/troubleshooting.svg" width="455" alt="Open Source diagnostics for failures or Skipped on For You for automatic exclusions."></a></p>

## Apply a change

Settings save automatically. Return to For You and refresh when prompted to use your new choices.

<p align="center"><a href="../diagrams/guide-flows/recommendation-settings/apply-a-change.svg"><img src="../diagrams/guide-flows/recommendation-settings/apply-a-change.svg" width="272" alt="Save the setting, return to For You and refresh if prompted."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/speed-data.png" width="280" alt="The note below Display and performance tells you that changes apply on the next For You refresh."></p>
<p align="center"><em>v0.9.3 development build · The note below Display and performance tells you that changes apply on the next For You refresh.</em></p>

## Navigation map

<p align="center"><a href="../diagrams/recommendation-settings/navigation.svg"><img src="../diagrams/recommendation-settings/navigation.svg" width="259" alt="Open Recommendations in Settings, then choose a feature."></a></p>

Each entry opens one page. **Find new sources** links to **Check sources against your taste** and **Suggested sources for you**. **Search settings** is a separate way to jump directly to a control; it is not another entry.

<p align="center"><img src="../visual-guide/v0.9.3-dev/settings.png" width="280" alt="Navigation map — Open Recommendation Settings from the main settings list"></p>
<p align="center"><em>v0.9.3 development build · Open Recommendation Settings from the main settings list.</em></p>

## Search for a setting

<p align="center"><a href="../diagrams/recommendation-settings/search.svg"><img src="../diagrams/recommendation-settings/search.svg" width="257" alt="Search for a setting, choose a result, then review or change its value."></a></p>

Search results explain both the setting and the page that contains it. In v0.9.0, changing your search takes you to the first match. Open a result and tap Back to return to your place.

<p align="center"><img src="../visual-guide/v0.9.3-dev/search-group-settings.png" width="280" alt="Search for a setting — Search for a setting by name, then tap the result"></p>
<p align="center"><em>v0.9.3 development build · Search for a setting by name, then tap the result.</em></p>

## Quick-access panel

<p align="center"><a href="../diagrams/recommendation-settings/quick-access.svg"><img src="../diagrams/recommendation-settings/quick-access.svg" width="433" alt="Open the edge panel, choose a settings shortcut, or close it with Back or the handle."></a></p>

On a rated manga list, use the handle at the edge of the screen to open settings shortcuts. Close the panel with **Back** or choose an entry. In For You, use the gear in the toolbar to open Recommendation settings.

<p align="center"><img src="../visual-guide/v0.9.3-dev/quick-access.png" width="300" alt="Quick-access panel — Tap the edge handle to open shortcuts. Tap the cross to close them"></p>
<p align="center"><em>v0.9.3 development build · sample data · Tap the edge handle to open shortcuts. Tap the cross to close them.</em></p>

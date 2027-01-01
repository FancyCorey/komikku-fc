# Personalized recommendations and discovery

For You suggests manga from your chosen installed sources. It combines matches for your taste with newer discoveries and applies your filters. It can also move repeatedly shown manga lower when the app has no recorded interaction with them.

## Where you find it

Open **Browse**, then select **For You**. Use **Focus** in the toolbar to narrow the feed, the gear to open **Recommendations**, and the heart to open your rated lists. To refresh, pull down or choose **Refresh** from the menu.

If you switch apps, new chapter checks for recommendations wait until you return. For You keeps the details it already has. Requests already in progress can finish.

Want to open these picks on another device? Enable [Saved For You pages](backups.md#choose-what-to-sync) on both devices. In the For You menu, tap **Save for other devices** and review the titles. Sync the first device, then the second. Choose **Saved pages** on the second device to see the list.

In Fix 1, open a manga or your settings and press **Back** to continue browsing the same feed. For a day after loading, For You only checks on your device for titles to hide. It builds the feed again when you change a rating, tag, group or recommendation setting. Pull down at the top for fresh results. If you lose your connection, you can still browse available recommendations. Reconnect and refresh when you want new ones. The menu also opens [Check sources against your taste](source-evaluation.md).

<p align="center"><img src="../visual-guide/v0.9.3-dev/browse-home.png" width="280" alt="Browse with Sources, For You and Extensions tabs"></p>
<p align="center"><em>v0.9.3 development build · Tap For You from Browse.</em></p>

<p align="center"><a href="../diagrams/guide-flows/recommendations/where-you-find-it.svg"><img src="../diagrams/guide-flows/recommendations/where-you-find-it.svg" width="480" alt="Open For You in Browse. Use Focus, the settings gear or the heart for rated manga."></a></p>

## What For You is designed to do

For You filters manga from your chosen sources, then mixes personalized picks with newer discoveries. Personalized results remain the majority when enough are available. Newer discoveries still use your blocked genres, languages, and source rules.

Your taste comes from ratings and preferred and blocked tags. **Use recent reading**, on by default, also boosts tags from manga read within your chosen window. The boost depends on how much and how recently you read. Reading more of a tag lately can raise it above tags you rated highly in the past. Blocked and avoided tags get no boost. With the same amount of recent reading, a loved manga gives its tags a stronger boost than a liked manga. An unrated manga still counts. For You also leaves out titles you marked **Dislike** or **Not interested** and their confirmed versions, including in Top Picks.

When repeat rotation is enabled, the page remembers manga shown in recent results. A manga shown more than once within your chosen time window can move lower instead of disappearing. That effect fades as the last showing gets older and ends when it falls outside the window. Manga saved in your library, rated, tracked, or with another recorded interaction are exempt. The app does not treat a lack of interaction as a dislike.

With **Hide manga you already know** on, each refresh filters out titles you have since rated, added to your library, or started reading, including titles remembered from earlier refreshes. Confirmed editions can count as the same work. If the app only finds a matching title, open the manga to review the possible group.

On the For You page, hold a card to select it, then choose **More → Why this?** to see what helped place that pick. A focused row can show a different edition when that edition matches the filter.

<p align="center"><img src="../visual-guide/v0.8.24/your-taste-tags.png" width="280" alt="What For You is designed to do — Preferred tags help shape your recommendations"></p>
<p align="center"><em>v0.8.24 · Preferred tags help shape your recommendations.</em></p>

<p align="center"><a href="../diagrams/guide-flows/recommendations/what-for-you-is-designed-to-do.svg"><img src="../diagrams/guide-flows/recommendations/what-for-you-is-designed-to-do.svg" width="480" alt="For You ranks eligible discoveries using your preferences and optional recent reading."></a></p>

## What you see on the page

- Topic shortcuts provide fast entry points into broad recommendation groups.
- Each source row shows its own results, loading status, or an explanation when results are unavailable.
- A row labelled **Shown without a taste match** contains looser matches. See [When a source's manga don't match your taste](#when-a-sources-manga-dont-match-your-taste).
- Tap a card to open its manga page. Press and hold a card to select it for actions such as **Rate**.
- Name hiding can hide source labels in screenshots. It does not change which manga are recommended or hide every personal detail. See [Sharing](sharing.md).

The order can change as new results arrive and previously shown manga move lower. Your filters still apply.

<p align="center"><a href="../diagrams/guide-flows/recommendations/what-you-see-on-the-page.svg"><img src="../diagrams/guide-flows/recommendations/what-you-see-on-the-page.svg" width="480" alt="Open a topic or manga, or check the source row when results are missing."></a></p>

<p align="center"><img src="../visual-guide/v0.9.7/offline.png" width="300" alt="For You showing the offline message and Retry"></p>
<p align="center"><em>If there are no saved recommendations, reconnect and tap Retry.</em></p>

## When For You adds manga to your groups

Turn on **Settings > Recommendations > Groups and ratings > Group the same manga automatically**. When it’s on, For You can add eligible exact-title matches to your [saved manga groups](local-tracking.md#join-a-group-with-add-here). The notice shows the group if all the manga joined the same one, or a count if they joined different groups. Tap **Added to** to open that group. **See all** opens the [Track locally page](local-tracking.md) with every manga that joined. Either one dismisses the notice; later joins show a new one. If one is in the wrong group, tap **Already in** to move it to another group or remove it from the group; that page offers its own **Undo**. On the notice, **Undo** reverses all the joins it covers. The notice closes after 30 seconds. Closing it keeps the changes. If group membership is restored but some shared changes still need to be undone, use **Finish restoring groups** when offered.

When For You saves a new version to a group you track, [automatic linking](local-tracking.md#connect-an-external-tracker) can link it to supported trackers you’re signed in to. You don’t need to open **See all**. To choose links yourself, turn off **Settings > Tracking > Link external trackers automatically**.

<p align="center"><img src="../visual-guide/v0.9.3-dev/group-sharing.png" width="280" alt="Groups and ratings with automatic same-manga grouping enabled"></p>
<p align="center"><em>v0.9.3 development build · Turn on Group the same manga automatically under Groups and ratings.</em></p>

<p align="center"><a href="../diagrams/guide-flows/recommendations/when-for-you-adds-manga-to-your-groups.svg"><img src="../diagrams/guide-flows/recommendations/when-for-you-adds-manga-to-your-groups.svg" width="419" alt="A group notice lets you review or undo automatic matches."></a></p>

## Arrange Browse tabs

Hold a tab in **Browse** to open **Edit tabs**. Use the arrows to move a tab, or use its switch to show or hide it. Tap **OK** to apply your changes. Use **Reset** to restore the usual layout.

<p align="center"><img src="../visual-guide/v0.9.3-dev/browse-tabs.png" width="280" alt="Arrange Browse tabs — Decide which tabs appear in Browse"></p>
<p align="center"><em>v0.9.3 development build · Decide which tabs appear in Browse.</em></p>

<p align="center"><a href="../diagrams/guide-flows/recommendations/arrange-browse-tabs.svg"><img src="../diagrams/guide-flows/recommendations/arrange-browse-tabs.svg" width="480" alt="Press and hold a Browse tab to move, hide or restore tabs."></a></p>

## More recommendations for a manga

On a manga’s page, tap **See Recommendations** below the description. At the bottom of the suggestions, tap **See more recommendations**. Press **Back** to return to the manga.

If you liked the martial arts in a story, tap **Martial arts** when that tag appears above the results. The list narrows to matching suggestions. Tap **All results** to see the full list again. This choice only applies here.

To include installed sources, turn on **Search extensions for recommendations** in **Settings > Browse**. From a manga page, the search uses that edition's tags. To include tags from other confirmed editions, open [group recommendations](#recommendations-from-a-group).

In Fix 1, each source starts with up to five genres it supports. If it finds nothing, the app tries fewer genres, down to one. A source without matching filters gets one genre as a search term. If that also fails, the app tries the manga title.

<p align="center"><a href="../diagrams/guide-flows/recommendations/more-recommendations-for-a-manga.svg"><img src="../diagrams/guide-flows/recommendations/more-recommendations-for-a-manga.svg" width="331" alt="Open See Recommendations on a manga for more suggestions like it."></a></p>

## Sequels and prequels

In v0.9.7, a manga linked to AniList can show **Sequels and prequels** on its page. Tap a story to open your copy, or to search your sources if you don’t have it. The button only appears when AniList lists something.

## Popular on trackers

In v0.9.7, the end of For You shows what’s **Trending**, **Popular** and **Top rated** on AniList. Tap a manga to open your copy or search your sources for it. You don’t need an account, nothing about your library is sent, and your tracking never changes. Tags you block stay out.

To see more trackers, open the three-dot menu beside the list and tap **Choose trackers**. You can turn on AniList, Kitsu, MangaUpdates, MangaBaka and Shikimori, and drag them into the order you want. With more than one on, tap a name to see its list. MangaUpdates has no **Popular** list and Shikimori has no **Trending** list.

The same menu moves the lists to the top or bottom of For You, or hides them. To put them anywhere else, open **More options > Arrange sources** and drag **Popular on trackers** between two sources. To bring hidden lists back, open the **Tracker lists** tab there and choose **Top**, **Middle** or **Bottom**.

## Rate a source in Extensions

In **Browse > Extensions**, tap the three-dot menu on an installed or available extension. If the extension contains several sources, pick one first. Ratings stay saved when you uninstall the extension. **Not interested** hides the source from suggestions. You can show it again from the same menu.

<p align="center"><img src="../visual-guide/v0.9.3-dev/extension-menu.png" width="280" alt="Rate a source in Extensions — Rate a source without leaving Extensions"></p>
<p align="center"><em>v0.9.3 development build · Rate a source without leaving Extensions.</em></p>

<p align="center"><a href="../diagrams/guide-flows/recommendations/rate-a-source-in-extensions.svg"><img src="../diagrams/guide-flows/recommendations/rate-a-source-in-extensions.svg" width="281" alt="Open the extension menu and pick the source to rate if it offers several."></a></p>

## Arrange sources on the page

With **Arrange automatically** on, **For You feed** settings list the sources shown on the feed in their displayed order. Other sources remain below them so you can enable or reorder them. For You uses past source results, your source ratings, and how well new suggestions match your taste. After a refresh, sources with stronger matches can move up. **Love** lifts a source more than **Like**. **Dislike** keeps it out of For You.

Pin a source to keep it in the position you see. For You can still move a row with no matches or a loading error lower. Turn automatic ordering off to keep your saved order. **Reset priority** clears pins and brings back automatic ordering on both screens.

Open **More options > Arrange sources**. Drag the handles to reorder sources, or turn a source on or off with its switch. Tap **Done** or press **Back** to refresh For You after a change. If a switch fails to save, try it again. You can also change this list under **Settings > Recommendations > For You feed**.

<p align="center"><img src="../visual-guide/v0.8.25/arrange-sources.png" width="260" alt="Arrange sources panel on the For You page with draggable source rows and a Done button"></p>
<p align="center"><em>Arrange sources in v0.8.25.</em></p>

<p align="center"><a href="../diagrams/guide-flows/recommendations/arrange-sources-on-the-page.svg"><img src="../diagrams/guide-flows/recommendations/arrange-sources-on-the-page.svg" width="480" alt="Arrange sources lets you choose automatic or manual order and turn sources on or off."></a></p>

## How a refresh finds manga

When you return to For You, the app can reuse your last results. Changing your filters or rating manga prompts a new check. Pull down to refresh at any time, even when For You is empty.

For You searches your enabled sources in your chosen order, a few at a time. The next source starts as soon as a search slot is free. Once enough rows are ready, sources still searching are stopped, and they do not leave a loading row behind.

For each source, For You first searches for your taste. If those searches return no manga and did not fail, it tries the source's Popular page. Your filters still apply to those results; this does not guarantee a full row. Empty results are not reused from the cache, so the next refresh searches again.

<p align="center"><a href="../diagrams/guide-flows/recommendations/how-a-refresh-finds-manga.svg"><img src="../diagrams/guide-flows/recommendations/how-a-refresh-finds-manga.svg" width="306" alt="Refresh searches enabled sources and shows errors or filtered results for each."></a></p>

### When a source's manga don't match your taste

A source can return manga that all fail your taste matching, often because the source tags its manga poorly or not at all. With **Show looser matches** on, which is the default, that source's row shows up to four of those manga, labelled as looser matches, instead of an empty row.

Looser matches still respect your blocked tags, dislikes, ratings, known-manga choices, and minimum chapter count; only the requirement to share a tag with your taste is relaxed. They are picked from what the source already returned in this refresh, so no extra request is made. They stay in their own source's row, never enter Top Picks, and are not a judgement of quality. The source's status still counts the refresh as filtered out. Turn them off under **Settings > Recommendations > For You feed**.

<p align="center"><img src="../visual-guide/v0.8.24/for-you-feed.png" width="280" alt="Show looser matches turned on in For You feed settings"></p>
<p align="center"><em>v0.8.24 · Control looser matches from For You feed.</em></p>

<p align="center"><a href="../diagrams/guide-flows/recommendations/when-a-source-s-manga-don-t-match-your-taste.svg"><img src="../diagrams/guide-flows/recommendations/when-a-source-s-manga-don-t-match-your-taste.svg" width="372" alt="Depending on your settings, an empty row may show looser matches or stay empty."></a></p>

### When a source is much slower than the others

If a source takes too long, For You stops that attempt. For You retries temporary failures up to three times, then waits an hour before the next check. If that check fails too, it waits four hours, then a day. Refreshing or reopening the feed does not reset the wait. A site can require a longer wait. If a source needs a browser check or an extension update, fix that first. The time limit follows how long your other sources took, and it is always between 30 seconds and 3 minutes. Until the first source finishes, the limit is 3 minutes. On a slow connection every source takes longer, so the limit grows with them instead of cutting sources off at a fixed time.

<p align="center"><a href="../diagrams/guide-flows/recommendations/when-a-source-is-much-slower-than-the-others.svg"><img src="../diagrams/guide-flows/recommendations/when-a-source-is-much-slower-than-the-others.svg" width="408" alt="A source that runs out of time can be retried."></a></p>

<p align="center"><img src="../visual-guide/v0.8.24/for-you-failed-source.png" width="280" alt="Failed For You rows show Try again beside other recovery actions."></p>
<p align="center"><em>v0.8.24 · Failed For You rows show Try again beside other recovery actions.</em></p>

### When a source fails

For You pauses retries while offline. After three unsuccessful retries, the source rests. If the site asks for more time, **Try again** is unavailable during that wait.

In Fix 1, resting sources share one card at the end of the feed instead of returning as error rows. Tap the card to see every name, or **Retry** to try them now. When the wait is over, For You checks up to four of them after the feed has loaded. A source that works again adds its row. One that still fails stays on the card. For You skips these checks while it is saving data.

Choose **Try again** on one source or **Retry** on the failure card above the rows to retry the failed sources together. If a search is still running, the retry waits for it to finish. You can open cards in For You and Top Picks while you wait.

<p align="center"><img src="../visual-guide/v0.9.6/for-you-source-retry.png" width="280" alt="For You failure card naming the source that couldn't load, with Retry"></p>
<p align="center"><em>v0.9.6 development build · The failure card names the source that couldn’t load. Retry tries it again.</em></p>

After three failed retries that you start yourself on the same extension version, the source moves to the resting card. A successful search resets the count. You can still use the source in Browse. An update to its extension in **Browse > Extensions** gives it a fresh start on the next refresh.

A failed row explains what happened and what you can try.

| Message | Likely cause |
| --- | --- |
| Check your connection, then try again. | The device could not reach the site, or the connection timed out. |
| The site wants a browser check. Open it once, then try again. | The site asked for a browser check, such as a Cloudflare page. **Open site** opens it in the in-app browser. |
| The source took too long or returned an error. Try again later. | The site was overloaded, returned a server error, or was too slow for this refresh. |
| This extension may need an update. | The extension did not work with this version of the app. |
| This source couldn’t load. Try again or open it in WebView. | Any other error. Opening the source in WebView can show what the site is doing. |

<p align="center"><img src="../visual-guide/v0.8.24/for-you-failed-source.png" width="260" alt="Two failed For You rows with hints and actions"></p>
<p align="center"><em>v0.8.24 · Two failed rows show their own messages and recovery actions. The batch Retry card appeared in v0.9.0.</em></p>

<p align="center"><img src="../visual-guide/v0.8.24/for-you-check-source.png" width="260" alt="Check source result saying the source does not work when browsing either"></p>
<p align="center"><em>The v0.8.24 layout after a failed Popular check.</em></p>

The row offers these actions when they apply:

| Action | When to use it |
| --- | --- |
| Try again | Available on failed rows; searches that source again. |
| Open site | Offered for a browser check. Complete it in the in-app browser, return, then try again. |
| Check source | Offered after failures in most recent refreshes. Loads the source’s Popular page once. |
| Manage extension | Offered when an update is available, the repository no longer offers the extension, or Check source finds it broken. Open its page to update or remove it. |
| Don't use in For You | Offered after repeated failures or a failed Check source. Disables recommendations from it without uninstalling it or hiding it in Browse. Turn it back on under **For You feed**. |

**Check source** tries the first page of Popular once. Read the result on the failed row:

- **The Popular page loaded. For You searches may still fail.** Popular returned at least one usable manga.
- **The Popular page loaded but showed no titles.** Try another page in Browse to check what the source has.
- **The Popular page didn’t load.** The request failed or timed out. Try again or check for an extension update.

A note also appears when the extension has an update available or is no longer offered by its repository, which can mean the source stopped working. For a source that failed in most of its recent refreshes, the row also says how often, for example "This source failed in 17 of its last 17 refreshes".

<p align="center"><a href="../diagrams/guide-flows/recommendations/when-a-source-fails.svg"><img src="../diagrams/guide-flows/recommendations/when-a-source-fails.svg" width="458" alt="Complete a requested browser check before retrying, or follow the source’s error action."></a></p>

## Minimum chapter count

**Minimum chapter count** under **Your taste** hides manga with a known count below your choice. A new result's count is usually unknown until its chapter list loads. For You starts with the first eight cards in each row. As you scroll, it can check more cards when data saving is off. Titles below your minimum disappear as their counts come in. The app remembers checked counts for two weeks, so later refreshes can use them right away. For group and manga recommendations, Komikku checks the titles shown there. The minimum doesn’t apply to the library’s recommendation search, which uses catalogues such as MangaUpdates and AniList.

<p align="center"><img src="../visual-guide/v0.8.24/your-taste.png" width="260" alt="Minimum chapter count set to 40 under Your taste"></p>
<p align="center"><em>v0.8.24 · Minimum chapter count under Your taste.</em></p>

Titles with an unknown count stay visible until the app checks them. While saving data, For You limits the initial check and skips extra checks as you scroll.

<p align="center"><a href="../diagrams/guide-flows/recommendations/minimum-chapter-count.svg"><img src="../diagrams/guide-flows/recommendations/minimum-chapter-count.svg" width="300" alt="The minimum applies to known chapter counts. An unknown count can still pass."></a></p>

## Saving data

**Use less data on recommendations** under **Speed and data** can be Automatic, Always, or Never. Automatic saves data on a metered connection, such as a network marked as limited, or one Android reports as slow. Never keeps your normal configured limits; it does not make searches unlimited.

<p align="center"><img src="../visual-guide/v0.8.24/speed-and-data.png" width="260" alt="Use less data on recommendations set to Automatic"></p>
<p align="center"><em>v0.8.24 · Use less data on recommendations under Speed and data.</em></p>

While saving data, For You:

- skips the optional extra discovery page and new-release exploration;
- tries fewer search variations per source;
- checks up to 20 titles at first and skips chapter checks as you scroll;
- stops once about half the usual number of rows are ready, so sources further down your list may not be searched.

A manga's Recommendations and the library recommendation search look in at most 6 of your sources instead of 20 and fetch fewer details. Your filters are unchanged.

<p align="center"><a href="../diagrams/guide-flows/recommendations/saving-data.svg"><img src="../diagrams/guide-flows/recommendations/saving-data.svg" width="480" alt="Use Automatic for limited connections or choose when to reduce searches yourself."></a></p>

## Focus on what you want now

Add a tag in **Focus** to look for it across your For You sources. For example, choose Comedy to find comedies even if you mostly read action. Your hidden titles and blocked tags still stay out. **Apply** also saves the **Minimum chapter count** to **Your taste** if you changed it. **Clear focus** clears the active tags and keeps your saved minimum. **Save as…** saves the tag selection and match rule as a mode.

- Tap a tag once to include it, a second time to exclude it, and a third time to clear it.
- When you include at least two tags, **Match all** and **Match any** appear below the search field. **Match all** shows only manga that have every included tag. **Match any** shows manga that have at least one of them.
- An excluded tag removes every manga that has it, whichever match choice you use.

<p align="center"><img src="../visual-guide/v0.8.24/focus-picker.png" width="260" alt="Focus picker with one included and one excluded tag"></p>
<p align="center"><em>v0.8.24 · Manhwa is included (check mark) and Josei is excluded (minus sign).</em></p>

<p align="center"><img src="../visual-guide/v0.8.24/focus-categories.png" width="260" alt="Focus picker showing grouped tags and More tags folded"></p>
<p align="center"><em>v0.8.24 · Tags are grouped by kind, and unrecognized tags are folded under More tags.</em></p>

<p align="center"><img src="../visual-guide/v0.8.24/focus-active.png" width="260" alt="For You with an active focus and Show broader results"></p>
<p align="center"><em>v0.8.24 · An active focus, with Clear focus and Show broader results.</em></p>

Tags are grouped so the list stays short enough to scan:

1. **Format**, **Demographic**, and **Presentation and access** come first.
2. **Your tags** lists your strongest liked tags and every tag you have selected.
3. **Genres**, **Story and tropes**, **Settings and worlds**, **Characters**, and **Mature and relationships** follow. In each group, tags in what For You is showing now come first. Long groups show their first 12 tags with **Show all**.
4. **More tags**, folded, holds tags the app does not recognize.

Searching shows every matching tag unfolded. The same tag from different sources appears once: numbered copies such as Adventure (157) and Adventure 27 are one Adventure tag. A plural spelling such as Monsters joins Monster when your sources use both.

While a focus is active, tap **Show broader results** to return to your usual recommendations. Tap **Show focus results** to go back to your selected tags.

With at least one tag included or excluded, use **Save as…** beside **Apply** to name and save the selection. It stays available when the tag search finds no matches. Rename, reorder, or delete saved modes under **Settings > Recommendations > Focus modes**.

<p align="center"><a href="../diagrams/guide-flows/recommendations/focus-on-what-you-want-now.svg"><img src="../diagrams/guide-flows/recommendations/focus-on-what-you-want-now.svg" width="377" alt="Select tags, apply Focus and broaden the results if needed."></a></p>

## Top Picks, selection, and sharing

Top Picks combines the strongest currently available matches into a focused list. The per-source rows stay, so you can still see where broader discovery came from. Looser matches never appear in Top Picks.

<p align="center"><img src="../visual-guide/top-picks-preference-actions.png" width="260" alt="Top Picks in selection mode with preference actions"></p>
<p align="center"><em>From the v0.8.20-fix5 guide · Selecting manga in Top Picks to apply a preference.</em></p>

Hold a card, select any other manga, then tap **Rate** to choose **Love**, **Like**, **Dislike**, or **Not interested** for the selection. Single-item actions can open the manga or continue into [version comparison](versions.md). Press **Back** to clear the selection and stay on the page.

Top Picks, an individual source row, or a rated collection can also be exported as a recommendation bundle to share. Import opens a review screen first. Check the manga and source matches before adding anything to your library. Entries that cannot be matched or read are identified rather than silently added as another manga. See [Sharing](sharing.md).

<p align="center"><a href="../diagrams/guide-flows/recommendations/top-picks-selection-and-sharing.svg"><img src="../diagrams/guide-flows/recommendations/top-picks-selection-and-sharing.svg" width="473" alt="Press and hold a manga to rate several titles, or export a recommendation bundle."></a></p>

## Recommendations from a group

In a rated list, open the menu for a confirmed group with at least two versions and choose **See group recommendations**. The search uses titles and tags from all confirmed versions. Results appear source by source, and the preview-size setting controls how many appear at first. Leaving the page stops unfinished work; a slow or failing source affects its own row rather than the whole result.

<p align="center"><a href="../diagrams/guide-flows/recommendations/recommendations-from-a-group.svg"><img src="../diagrams/guide-flows/recommendations/recommendations-from-a-group.svg" width="274" alt="A group search uses confirmed titles and tags and shows results by source."></a></p>

## One source's row

| Outcome | What the row can show |
| --- | --- |
| Search fails or takes too long | An error hint and **Try again**. |
| Searches return no manga without an error | A Popular-page attempt, still subject to your filters. |
| Eligible manga match your taste | Matching manga. |
| No taste matches, but eligible looser matches exist and are enabled | Up to four looser matches, labelled as such. |
| Nothing is left to show | An explanation instead of invented results. |

Every path still applies your blocked tags, dislikes, ratings, and known-manga choices first.

<p align="center"><a href="../diagrams/guide-flows/recommendations/one-source-s-row.svg"><img src="../diagrams/guide-flows/recommendations/one-source-s-row.svg" width="388" alt="A source row may show matches, an empty result or a retry after failure."></a></p>

<p align="center"><img src="../visual-guide/v0.8.24/for-you-check-source.png" width="280" alt="The row shows the result after Check source could not load the Popular page."></p>
<p align="center"><em>v0.8.24 · Check the source from its row when there is a problem.</em></p>

## Which manga can appear

Before ranking, a manga must pass your language, source, rating, known-manga, and blocked-tag choices. With a minimum chapter count enabled:

- A known count below the minimum hides the manga.
- An unknown count can remain visible until the chapter list is checked. See [Minimum chapter count](#minimum-chapter-count).
- Passing the filters does not guarantee a visible place; result limits still apply.

These are **For You** rules, not a promise about every recommendation search. Newer discoveries use the same For You filters.

<p align="center"><img src="../visual-guide/v0.9.3-dev/taste-main.png" width="280" alt="Which manga can appear — Filter familiar manga and short series"></p>
<p align="center"><em>v0.9.3 development build · Filter familiar manga and short series.</em></p>

<p align="center"><a href="../diagrams/guide-flows/recommendations/which-manga-can-appear.svg"><img src="../diagrams/guide-flows/recommendations/which-manga-can-appear.svg" width="278" alt="Language, blocked items and chapter count narrow the list before scoring and result limits."></a></p>

## How a title is scored

For You ranks matches using tags from your ratings and [recent reading](recommendation-settings.md#use-recent-reading). Tags you consistently rate well count more. Tags on nearly everything you rate count a little less, and a long tag list carries less weight per tag. One manga you disliked has less effect on a tag than repeated dislikes. To see what raised or lowered a pick, hold its card and choose **More > Why this?**. To exclude a tag from future picks, choose **Block** under **Your taste**.

<p align="center"><a href="../diagrams/guide-flows/recommendations/how-a-title-is-scored.svg"><img src="../diagrams/guide-flows/recommendations/how-a-title-is-scored.svg" width="480" alt="Your ratings, tags and optional recent reading affect the scores explained by Why this?"></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-fix2/why-this.png" width="320" alt="Why this dialog showing tags that raised and lowered a recommendation and a similar loved title"></p>
<p align="center"><em>v0.9.3-fix2 candidate · Compose render with sample titles. Why this? shows why the title appeared.</em></p>

## More like what you loved

For You can run up to three extra searches per refresh, each on a different source.

- **A title you loved:** a plain search on the source for one of the titles you loved most recently. The source knows its own titles, so it can offer sequels and similar series that shared tags would miss. The title it asks about changes every few minutes.
- **Something different:** a text search for tags that often appear with your strongest tags but that you have not shown a clear opinion on yet, to keep For You from narrowing.

Each search adds at most about one card in six to that source's row, and the row says **Includes picks like a title you loved** or **Includes something different**. These cards go through the same filters as every other card: blocked tags, titles you already know, rated, hid or have in your library, language and minimum chapter count.

<p align="center"><a href="../diagrams/recommendations/more-like-what-you-loved.svg"><img src="../diagrams/recommendations/more-like-what-you-loved.svg" width="460" alt="On a For You refresh, unless data saving or the switch turns it off, up to three extra searches run, each on a different source: one for a title you loved and one for tags next to your favorites. Their cards pass the same filters as every other card, and a few join the row, which says so."></a></p>

The name of a title you loved is sent to a source as a search, like any search you type yourself. Turn the cards off with **More like what you loved** under **For You feed**. They are also skipped while [saving data](#saving-data).

<p align="center"><img src="../visual-guide/v0.8.25/for-you-feed-exploration.png" width="280" alt="More like what you loved — Choose whether to search for more manga like your favorites"></p>
<p align="center"><em>v0.8.25 development build · Choose whether to search for more manga like your favorites.</em></p>

## Hide manga without rating it

In Fix 1, you can pass on a manga that isn’t bad but isn’t for you. Press and hold the manga in For You, select any others, then tap **Hide**. Tap **Undo** if you change your mind.

| Choice | What it does |
| --- | --- |
| Hide | Leaves the manga and its confirmed copies out of For You. Your tags, library and tracking stay the same. |
| Not interested | A rating. It hides the manga and slightly lowers similar ones. |
| Dislike | A stronger rating. It lowers the manga’s tags. |

To bring manga back, tap the heart in For You and choose **Hidden manga**. Select the ones you want and tap **Unhide**, or tap **Unhide all**. You can tap **Undo** right after. The same list is under **Settings > Recommendations > For You feed**. Hidden manga are part of your app settings, so a backup that includes settings keeps them.

You can also just scroll past. After For You has shown a manga four times and you haven’t opened, saved, rated or tracked it, the manga rests until your **Keep it lower for** time ends. A row always keeps at least eight cards when it has them. Turn this off with **Rest manga you keep passing**.

## Why repeated cards can move lower

Turn on **Settings > Recommendations > For You feed > Lower repeated picks**. Set the window with **Keep it lower for**. Open **Repeat history** to clear a title or the whole history.

<p align="center"><img src="../visual-guide/v0.9.6/lower-repeated-picks.png" width="280" alt="For You feed settings with Lower repeated picks turned on and Keep it lower for set to 14 days"></p>
<p align="center"><em>v0.9.6 development build · Lower repeated picks and Keep it lower for in For You feed settings.</em></p>

A manga counts as shown once at least half of its card has stayed on screen. Cards further along a row, or in rows you haven’t scrolled to, don’t count. A manga is counted once per feed load, even if it appears in Top Picks and in its source’s row.

<p align="center"><a href="../diagrams/recommendations/repeat-display.svg"><img src="../diagrams/recommendations/repeat-display.svg" width="460" alt="Only repeatedly shown, untouched manga within the chosen window can move lower. Other manga keep normal ranking, and the effect fades over time."></a></p>

Moving a manga lower changes its position only. It does not delete the manga or remove your library entry, rating, or tracking.

The page keeps personalized results, looser matches, recent discoveries, filters, and source status separate so the result remains understandable and predictable.

<p align="center"><img src="../visual-guide/v0.8.24/for-you-feed-sources.png" width="280" alt="Repeat settings above source priority in the older For You feed layout"></p>
<p align="center"><em>v0.8.24 · The repeat controls were labelled Wait before showing a title again, Wait time and Clear repeat history.</em></p>

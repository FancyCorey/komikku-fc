# Personalized recommendations and discovery

For You suggests manga from your chosen installed sources. It combines matches for your taste with newer discoveries and applies your filters. It can also move repeatedly shown manga lower when the app has no recorded interaction with them.

## Where you find it

Open **Browse**, then select **For You**. The page shows topic shortcuts and a **Focus** control. Below them are recommendation rows for the sources that are eligible under the current settings. The page menu also opens [Check new sources against your taste](source-evaluation.md) and [Recommendation Settings](recommendation-settings.md).

<p align="center"><img src="../visual-guide/v0.8.24/for-you-rows.png" width="260" alt="For You rows with matching tags and neutral source labels"></p>
<p align="center"><em>For You with name hiding on: each row is one source.</em></p>

## What For You is designed to do

For You is not a single popularity list. It gathers manga from your chosen sources, applies your filters, and combines matches for your taste with newer discoveries. Personalized results remain the majority when enough are available. Newer discoveries still use your blocked genres, languages, and source rules.

Your taste comes from ratings and preferred and blocked tags. **Use recent reading**, on by default, also boosts tags from manga read within your chosen window. The boost depends on how much and how recently you read. **In v0.8.25:** a tag you rated well and also read within the window counts for the larger of its older weight and (half of it plus three times its recent weight). A little recent reading adds nothing and never lowers the tag; a lot of it can lift the tag above an older rating. Your long-term ratings still contribute, and blocked or disliked tags are not boosted. With the same amount of recent reading, a loved manga gives its tags a stronger boost than a liked manga. An unrated manga still counts. For You also leaves out titles you marked **Dislike** or **Not interested** and their confirmed versions, including in Top Picks.

When repeat rotation is enabled, the page remembers manga shown in recent results. A manga shown more than once within your chosen time window can move lower instead of disappearing. That effect fades as the last showing gets older and ends when it falls outside the window. Manga saved in your library, rated, tracked, or with another recorded interaction are exempt. The app does not treat a lack of interaction as a dislike.

With **Hide manga you already know** on, each refresh filters out titles you have since rated, added to your library, or started reading, including titles remembered from earlier refreshes. Confirmed editions can count as the same work. If the app only finds a matching title, open the manga to review the possible group.

On the For You page, select a card and choose **More → Why this?** to see what helped place that pick. A focused row can show a different edition when that edition matches the filter.

## What you see on the page

- Topic shortcuts provide fast entry points into broad recommendation groups.
- Each source row shows its own results, loading status, or an explanation when results are unavailable.
- A row labelled **Looser matches: its tags don't match your taste** contains looser matches. See [When a source's manga don't match your taste](#when-a-sources-manga-dont-match-your-taste).
- Manga cards keep the normal Komikku interaction model: opening a result leads to its manga page; it does not save a preference without telling you.
- Name hiding can hide source labels in screenshots. It does not change which manga are recommended or hide every personal detail. See [Sharing](sharing.md).

The order can change as new results arrive and previously shown manga move lower. Your filters still apply.

## Arrange sources on the page

**In v0.8.25:** **More options > Arrange sources** opens the source list on the For You page. Drag the handles to reorder, and use the switches to enable or disable a source. **Done** refreshes For You only if the order changed. It is the same list and order as Recommendation Settings, so there is one source order, not two.

In the v0.9.0 development build, **Done** and **Back** also refresh the feed when you turn a source on or off. If a change fails to save, the editor offers a retry. If sources fail while loading the feed, you can retry them and keep the rows that loaded.

<p align="center"><img src="../visual-guide/v0.8.25/arrange-sources.png" width="260" alt="Arrange sources panel on the For You page with draggable source rows and a Done button"></p>
<p align="center"><em>Arrange sources: drag the handles, then choose Done.</em></p>

## How a refresh finds manga

For You searches your enabled sources in your chosen order, a few at a time. The next source starts as soon as a search slot is free. Once enough rows are ready, sources still searching are stopped, and they do not leave a loading row behind.

For each source, For You first searches for your taste. If those searches return no manga and did not fail, it tries the source's Popular page. Your filters still apply to those results; this does not guarantee a full row. Empty results are not reused from the cache, so the next refresh searches again.

### When a source's manga don't match your taste

A source can return manga that all fail your taste matching, often because the source tags its manga poorly or not at all. With **Show looser matches** on, which is the default, that source's row shows up to four of those manga, labelled as looser matches, instead of an empty row.

Looser matches still respect your blocked tags, dislikes, ratings, known-manga choices, and minimum chapter count; only the requirement to share a tag with your taste is relaxed. They are picked from what the source already returned in this refresh, so no extra request is made. They stay in their own source's row, never enter Top Picks, and are not a judgement of quality. The source's status still counts the refresh as filtered out. Turn them off under **Recommendation Settings > For You feed**.

### When a source is much slower than the others

A source that takes far longer than the other sources in the same refresh is stopped and shown as an error row with **Try again**. The time limit follows how long your other sources took, and it is always between 30 seconds and 3 minutes. Until the first source finishes, the limit is 3 minutes. On a slow connection every source takes longer, so the limit grows with them instead of cutting sources off at a fixed time.

### When a source fails

In 0.9.0, choose **Try again** on one source or **Retry failed sources** above the rows to retry all the failures shown. If a search is still running, the retry waits for it to finish. You can open cards in For You and Top Picks while you wait.

A failed row explains what happened and what you can try.

| Message | Likely cause |
| --- | --- |
| Check your connection, then try again. | The device could not reach the site, or the connection timed out. |
| The site wants a browser check. Open it once, then try again. | The site asked for a browser check, such as a Cloudflare page. **Open site** opens it in the in-app browser. |
| The source took too long or returned an error. Try again later. | The site was overloaded, returned a server error, or was too slow for this refresh. |
| This extension may need an update. | The extension did not work with this version of the app. |
| This source could not load. Try again or open it in WebView. | Any other error. Opening the source in WebView can show what the site is doing. |

<p align="center"><img src="../visual-guide/v0.8.24/for-you-failed-source.png" width="260" alt="Two failed For You rows with hints and actions"></p>
<p align="center"><em>Failed rows: the likely cause, extension notes, and the actions that apply.</em></p>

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

**Check source** reports what happened on Popular:

- **Returned titles.** You can try browsing the source even when For You searches fail.
- **Returned no titles.** Try other pages in the source if you want to check whether it still has manga.
- **Failed to load.** Check for an extension update or choose **Don’t use in For You**.

A note also appears when the extension has an update available or is no longer offered by its repository, which can mean the source stopped working. For a source that failed in most of its recent refreshes, the row also says how often, for example "This source failed in 17 of its last 17 refreshes".

## Minimum chapter count

**Minimum chapter count** under **Your taste** hides manga with a known count below your choice. A new result's count is usually unknown until its chapter list loads. After showing its rows, For You checks the displayed titles with unknown counts, a few at a time. **In v0.8.25** it checks every displayed title (before, only the first 20), and while saving data it still checks the first 20 instead of none. In the v0.9.0 development version, For You starts with the first eight cards in each row. Scrolling can check more cards when data saving is off. Each completed check removes titles below your minimum immediately, even if another source is still loading. Counts are remembered for two weeks so later refreshes, and a manga's or a group's **Recommendations**, can filter them straight away; those screens check their own rows the same way. The library recommendation search lists titles from sites such as MangaUpdates and AniList, which have no chapter list to check, so the minimum does not apply there.

<p align="center"><img src="../visual-guide/v0.8.24/your-taste.png" width="260" alt="Minimum chapter count set to 40 under Your taste"></p>
<p align="center"><em>Minimum chapter count under Your taste.</em></p>

Titles with an unknown count stay visible until the app checks them. While saving data, For You limits the initial check and skips extra checks as you scroll.

## Saving data

**Use less data on recommendations** under **Speed and data** can be Automatic, Always, or Never. Automatic saves data on a metered connection, such as a network marked as limited, or one Android reports as slow. Never keeps your normal configured limits; it does not make searches unlimited.

<p align="center"><img src="../visual-guide/v0.8.24/speed-and-data.png" width="260" alt="Use less data on recommendations set to Automatic"></p>
<p align="center"><em>Use less data on recommendations under Speed and data.</em></p>

While saving data, For You:

- skips the optional extra discovery page and new-release exploration;
- tries fewer search variations per source;
- limits the initial minimum chapter check to 20 titles in v0.8.25 and v0.9.0;
- stops once about half the usual number of rows are ready, so sources further down your list may not be searched.

A manga's Recommendations and the library recommendation search look in at most 6 of your sources instead of 20 and fetch fewer details. Your filters are unchanged.

## Focus on what you want now

**Focus** narrows For You to your selected tags. **Apply** also saves the **Minimum chapter count** to **Your taste** if you changed it. **Clear focus** clears the active tags and keeps your saved minimum. **Save as…** saves the tag selection and match rule as a mode.

- Tap a tag once to include it, a second time to exclude it, and a third time to clear it.
- When you include at least two tags, **Match All** and **Match Any** appear below the search field. **Match All** shows only manga that have every included tag. **Match Any** shows manga that have at least one of them.
- An excluded tag removes every manga that has it, whichever match choice you use.

<p align="center"><img src="../visual-guide/v0.8.24/focus-picker.png" width="260" alt="Focus picker with one included and one excluded tag"></p>
<p align="center"><em>Manhwa is included (check mark) and Josei is excluded (minus sign).</em></p>

<p align="center"><img src="../visual-guide/v0.8.24/focus-categories.png" width="260" alt="Focus picker showing grouped tags and More tags folded"></p>
<p align="center"><em>Tags are grouped by kind, and unrecognized tags are folded under More tags.</em></p>

<p align="center"><img src="../visual-guide/v0.8.24/focus-active.png" width="260" alt="For You with an active focus and Show broader results"></p>
<p align="center"><em>An active focus, with Clear focus and Show broader results.</em></p>

Tags are grouped so the list stays short enough to scan:

1. **Format**, **Demographic**, and **Presentation and access** come first.
2. **Your tags** lists your strongest liked tags and every tag you have selected.
3. **Genres**, **Story and tropes**, **Settings and worlds**, **Characters**, and **Mature and relationships** follow. In each group, tags in what For You is showing now come first. Long groups show their first 12 tags with **Show all**.
4. **More tags**, folded, holds tags the app does not recognize.

Searching shows every matching tag unfolded. The same tag from different sources appears once: numbered copies such as Adventure (157) and Adventure 27 are one Adventure tag. A plural spelling such as Monsters joins Monster when your sources use both.

While a focus is active, **Show broader results** temporarily removes the Focus filter without clearing your choice.

With at least one tag included or excluded, use **Save as…** beside **Apply** to name and save the selection. It stays available when the tag search finds no matches. Rename, reorder, or delete saved modes under **Recommendation Settings > Focus modes**.

## Top Picks, selection, and sharing

Top Picks combines the strongest currently available matches into a focused list. The per-source rows stay, so you can still see where broader discovery came from. Looser matches never appear in Top Picks.

<p align="center"><img src="../visual-guide/top-picks-preference-actions.png" width="260" alt="Top Picks in selection mode with preference actions"></p>
<p align="center"><em>Selecting manga in Top Picks to apply a preference.</em></p>

Use a card's selection action to enter selection mode; on a touch screen, this may be a press-and-hold gesture. The selection bar can apply a preference or clear one across the chosen manga. Single-item actions can open the manga or continue into [version comparison](versions.md).

Top Picks, an individual source row, or a rated collection can also be exported as a recommendation bundle to share. Import opens a review screen first. Check the manga and source matches before adding anything to your library. Entries that cannot be matched or read are identified rather than silently added as another manga. See [Sharing](sharing.md).

## Recommendations from a group

Rated and linked-version groups can start a recommendation search using the whole group rather than one manga alone. Results appear source by source, and the preview-size setting controls how many appear at first. Leaving the page stops unfinished work; a slow or failing source affects its own row rather than the whole result.

<p align="center"><img src="../visual-guide/group-recommendations.png" width="260" alt="Group recommendations loading source by source"></p>
<p align="center"><em>Recommendations for a confirmed group arrive source by source.</em></p>

## One source's row

| Outcome | What the row can show |
| --- | --- |
| Search fails or takes too long | An error hint and **Try again**. |
| Searches return no manga without an error | A Popular-page attempt, still subject to your filters. |
| Eligible manga match your taste | Matching manga. |
| No taste matches, but eligible looser matches exist and are enabled | Up to four looser matches, labelled as such. |
| Nothing is left to show | An explanation instead of invented results. |

Every path still applies your blocked tags, dislikes, ratings, and known-manga choices first.

## Which manga can appear

Before ranking, a manga must pass your language, source, rating, known-manga, and blocked-tag choices. With a minimum chapter count enabled:

- A known count below the minimum hides the manga.
- An unknown count can remain visible until the chapter list is checked. See [Minimum chapter count](#minimum-chapter-count).
- Passing the filters does not guarantee a visible place; result limits still apply.

These are **For You** rules, not a promise about every recommendation search. Newer discoveries use the same For You filters.

## How a title is scored

**In v0.8.25:** each title's score still comes from how its tags match what you rated and read, and it still needs at least one tag you like to appear. Four details changed (and, separately, what you read lately counts for more; see [Use recent reading](recommendation-settings.md#use-recent-reading)):

- **Many tags no longer win by default.** A title with more than five tags has its tag score scaled down, so a long tag list cannot outscore a focused title just by matching more of them. Titles with five tags or fewer are unchanged.
- **Common tags count slightly less.** A tag found on almost all of the titles you rated says little about taste, so it counts a little less than a tag on only a few.
- **Strong tags keep getting stronger.** A tag's weight now levels off smoothly instead of stopping at a hard limit, so a tag backed by many ratings stays ahead of one backed by a few.
- **One Dislike counts for half.** A single Dislike on a tag lowers that tag by half as much; a second Dislike on it counts in full. Blocking a tag or giving it an explicit Dislike is still the way to say "never this".

These changes were measured on generated data (a made-up reader with a hidden taste), where a held-out loved title ranked better in 32 of 40 runs and worse in 7. That is evidence the change works as designed, not a promise about your own library.

They were also checked once against a real library of about 500 ratings, hiding each loved title in turn and ranking it among titles the owner had not rated. Compared fairly, against titles with about the same number of tags, the ranking was about the same as before, and tags alone placed a loved title better than chance but not by a wide margin. No improvement is claimed for real libraries. That is part of why v0.8.25 adds [More like what you loved](#more-like-what-you-loved).

**Rating age decay** is built but off. It would count older ratings a little less. On that real library it made no measurable difference, so it stays off until there is evidence it helps.

## More like what you loved

**In v0.8.25:** tags are a weak signal on their own, so For You can add a few cards another way. Each refresh may spend up to three extra searches, each on a different source:

- **A title you loved:** a plain search on the source for one of the titles you loved most recently. The source knows its own titles, so it can offer sequels and similar series that shared tags would miss. The title it asks about changes every few minutes.
- **Something different:** a text search for tags that often appear with your strongest tags but that you have not shown a clear opinion on yet, to keep For You from narrowing.

Each search adds at most about one card in six to that source's row, and the row says **Includes picks like a title you loved** or **Includes something different**. These cards go through the same filters as every other card: blocked tags, titles you already know, rated, hid or have in your library, language and minimum chapter count.

<img src="../diagrams/recommendations/more-like-what-you-loved.svg" width="460" alt="On a For You refresh, unless data saving or the switch turns it off, up to three extra searches run, each on a different source: one for a title you loved and one for tags next to your favorites. Their cards pass the same filters as every other card, and a few join the row, which says so.">

The name of a title you loved is sent to a source as a search, like any search you type yourself. Turn the cards off with **More like what you loved** under **For You feed**. They are also skipped while [saving data](#saving-data).

## Why repeated cards can move lower

With repeat rotation enabled:

<img src="../diagrams/recommendations/repeat-display.svg" width="460" alt="Only repeatedly shown, untouched manga within the chosen window can move lower. Other manga keep normal ranking, and the effect fades over time.">

Moving a manga lower changes its position only. It does not delete the manga or remove your library entry, rating, or tracking.

The page keeps personalized results, looser matches, recent discoveries, filters, and source status separate so the result remains understandable and predictable.

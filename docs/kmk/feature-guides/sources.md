# Find and choose recommendation sources

A source is a website or service whose manga you can browse through an installed extension. **Suggested sources for you** shows extensions you have not installed. The source list in **For You feed** controls which installed sources contribute recommendations and their priority.

Open **Settings > Recommendations**, then choose **Find new sources > Suggested sources for you** for extension suggestions, or **For You feed** for the source list.

## Find a source to try

Open **Browse > Extensions** and look for **Suggested sources for you**. It shows up to five suggestions rated **Strong fit** or **Worth trying**. **See all** opens the full list. In **Best fit** order, strong fits come first.

Tap **Check new sources** to try extensions you haven’t checked. **Recheck sources** opens the refresh choices for earlier checks. Choose **Recheck with my current ratings** if your taste has changed. A reminder appears when the number of manga you’ve rated changes by 20% from the last check, rounded up. With 2 rated manga, that takes 1 more rating. With 100, it takes 20.

Suggestions use your recommendation languages, content filters, source preferences, and available information about the source. Already-installed and untrusted extensions are not suggested. Dismissed, disliked, and poor-quality-marked suggestions are also excluded.

A suggestion is not proof that a source works well or is safe. Some suggestions come from similarities to sources you already use and still need testing. Saved Source evaluation results can help order the list; missing results do not mean that the source passed an evaluation.

1. Check your recommendation languages and content filters in **Settings > Recommendations**.
2. Open **Find new sources > Suggested sources for you** and search or sort the suggestions.
3. Choose **Install** for an extension you want to try, dismiss a suggestion you do not want, or open [Source evaluation](source-evaluation.md) to check sources first.

Use the search field to find a name, language, or repository. Search filters the suggestions already available; it does not search every manga website. Sort by **Best fit**, **Name A-Z**, or **Language**. Best fit is a recommendation order, not a security rating.

When the list is shortened, use **Show more** to see the remaining suggestions. If a search finds nothing, clear the search. If there are no suggestions at all, check your languages, filters, repositories, and dismissed suggestions.

<p align="center"><img src="../visual-guide/v0.9.3-dev/suggested-extensions.png" width="280" alt="Suggested for you section in Browse Extensions with a Strong fit suggestion and See all"></p>
<p align="center"><em>v0.9.3 development build · Scroll to Suggested for you in Extensions. Tap See all for the full list.</em></p>

<p align="center"><a href="../diagrams/guide-flows/sources/find-a-source-to-try.svg"><img src="../diagrams/guide-flows/sources/find-a-source-to-try.svg" width="475" alt="Diagram for Find a source to try"></a></p>

## Install deliberately

Open **Suggested sources for you** from **Settings > Recommendations > Find new sources**, or tap **See all** under **Browse > Extensions > Suggested sources for you**. Both routes offer actions for installing more than one extension.

- **Install** on a suggestion installs that extension.
- **Install visible extensions** installs the suggestions currently shown.
- **Select**, then **Install selected** installs selected suggestions that are currently shown. Hidden selections are not included.

None of these actions installs every available extension automatically.

Installation follows your configured extension installation method. Complete any permission or confirmation steps it requires. The app reports success only after the installation flow reports the extension installed.

| Result | What to check |
| --- | --- |
| Installed | Find the source in **Browse**. |
| Failed | Read the message and use Retry if offered. |
| Cancelled | Check the extension list before starting again. |
| Only some installed | Check which ones succeeded before retrying failures. |

Cancellation does not guarantee that completed installs were reversed. A failed or cancelled attempt can offer Retry; do not assume every selected extension was installed.

After installation, open **For You feed** to see whether the source is enabled. If it has an eligible saved check, use [Source match](source-evaluation.md#source-match) under **Your taste** to check its For You searches. See [Extensions](extensions.md) for installation and trust.

<p align="center"><a href="../diagrams/guide-flows/sources/install-deliberately.svg"><img src="../diagrams/guide-flows/sources/install-deliberately.svg" width="433" alt="Diagram for Install deliberately"></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/check-detail.png" width="280" alt="The separate Check new sources page shows Install next to an evaluated extension."></p>
<p align="center"><em>v0.9.3 development build · The separate Check new sources page shows Install next to an evaluated extension.</em></p>

## Set the priority of installed sources

In **For You feed**, use the source switch to include or exclude it from recommendations. **Don't use in For You** on a failing For You row turns the same switch off. Reorder rows by dragging or using the move actions. You can reset the order, or apply a fit-based suggested order when that action is available.

<p align="center"><img src="../visual-guide/v0.8.24/for-you-feed-sources.png" width="260" alt="Source priority with reorder handles and switches"></p>
<p align="center"><em>Source priority in v0.8.24.</em></p>

To let For You sort your sources while keeping pinned sources in place, open [Arrange sources](recommendations.md#arrange-sources-on-the-page) and turn on **Arrange automatically**.

A higher-priority source is considered earlier. It does not bypass your manga filters or guarantee more results. A source can have a strong fit rating but show few manga after chapter, taste, or other filters. Fit and the number currently shown describe different things.

The **Higher priority** badge identifies sources at the top of your enabled order. **Great fit** describes fit evidence. **Top Picks** counts past contributions, and **Shown** counts matches from the latest refresh. **Preview For You** shows your last saved results. See [Recommendation settings](recommendation-settings.md) and [Recommendations](recommendations.md).

<p align="center"><a href="../diagrams/guide-flows/sources/set-the-priority-of-installed-sources.svg"><img src="../diagrams/guide-flows/sources/set-the-priority-of-installed-sources.svg" width="480" alt="Diagram for Set the priority of installed sources"></a></p>

## Filter manga within a source

Tap the arrow on a source row in **For You** to browse that source. Komikku applies your blocked tags, hidden manga links and minimum known chapter count while you browse there. If the saved restrictions cannot be read, Browse withholds the results and asks you to reopen the source from For You.

Recommendation searches use a source's selector only when its label identifies a **genre**, **tag**, **category**, or **theme**. Format and status selectors are left unchanged. Unmatched labels are not guessed as genre filters; the requested terms remain in the source-search text.

<p align="center"><a href="../diagrams/guide-flows/sources/filter-manga-within-a-source.svg"><img src="../diagrams/guide-flows/sources/filter-manga-within-a-source.svg" width="480" alt="Diagram for Filter manga within a source"></a></p>

<p align="center"><img src="../visual-guide/v0.8.24/for-you-rows.png" width="280" alt="Tap the arrow beside the source name to browse that source from For You."></p>
<p align="center"><em>v0.8.24 · Tap the arrow beside the source name to browse that source from For You.</em></p>

## Rate a source

In **Browse > Extensions** or the source list in **Settings > Recommendations > For You feed**, open a source’s menu. **Love** gives it first priority in For You searches. **Like** gives the source a small boost in Top Picks. **Dislike** keeps it out of For You, and **Not interested** hides its suggestion.

<p align="center"><img src="../visual-guide/v0.9.3-dev/extension-menu.png" width="280" alt="Rate a source — Choose how you feel about a source"></p>
<p align="center"><em>v0.9.3 development build · Choose how you feel about a source.</em></p>

<p align="center"><a href="../diagrams/guide-flows/sources/rate-a-source.svg"><img src="../diagrams/guide-flows/sources/rate-a-source.svg" width="480" alt="Diagram for Rate a source"></a></p>

## Keep preference and quality separate

A source rating describes whether you want recommendations from a source. Quality marks describe a problem with that source's catalogue, such as poor quality or explicit content. Use the action that matches what you want to change.

| Choice | What it changes |
| --- | --- |
| Love, Like, Dislike, Not interested, or no rating | Your recommendation preference for the source. |
| Poor quality or explicit-content mark | A separate source-quality choice. Clear the mark to return that choice to neutral. |
| Dismiss | Hides the suggestion from Suggested sources for you. |
| For You source switch | Enables or disables an installed source for recommendations. |

In **Suggested sources for you**, **Clear dismissed suggestions** makes dismissed items eligible to appear again if their other conditions still allow them. It does not install them. **Clear all quality marks**, when offered, clears saved quality marks; it does not clear every dislike, dismissal, or disabled-source choice.

Changing a preference does not remove an extension or erase manga already in your library. Content marks and filters cannot guarantee that every explicit title will be detected.

For information you should check before sharing a screenshot or export, see [Sharing](sharing.md).

<p align="center"><img src="../visual-guide/v0.9.3-dev/check-menu.png" width="280" alt="Checked source menu with Mark source as poor and Mark source as too explicit"></p>
<p align="center"><em>v0.9.3 development build · Open the checked source’s menu to mark its catalogue as poor or too explicit.</em></p>

<p align="center"><a href="../diagrams/guide-flows/sources/keep-preference-and-quality-separate.svg"><img src="../diagrams/guide-flows/sources/keep-preference-and-quality-separate.svg" width="480" alt="Diagram for Keep preference and quality separate"></a></p>

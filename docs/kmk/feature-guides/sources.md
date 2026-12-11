# Find and choose recommendation sources

A source is a website or service whose manga you can browse through an installed extension. **Suggested for you** shows extensions you have not installed. The source list in **For You feed** controls which installed sources contribute recommendations and their priority.

Open **Recommendation Settings**, then choose **Find new sources > Suggested for you** for extension suggestions, or **For You feed** for the source list.

## Find a source to try

Open **Browse > Extensions** and look for **Suggested for you**. It shows up to five suggestions rated **Strong fit** or **Worth trying**. **See all** opens the full list. In **Best fit** order, strong fits come first.

Suggestions use your recommendation languages, content filters, source preferences, and available information about the source. Already-installed and untrusted extensions are not suggested. Dismissed, disliked, and poor-quality-marked suggestions are also excluded.

<p align="center"><img src="../visual-guide/sources-to-try-evaluation-mode.png" width="260" alt="Sources to Try suggestions with neutral labels"></p>
<p align="center"><em>From the v0.8.20-fix5 guide · Sources to Try is now called Suggested for you.</em></p>

A suggestion is not proof that a source works well or is safe. Some suggestions come from similarities to sources you already use and still need testing. Saved Source evaluation results can help order the list; missing results do not mean that the source passed an evaluation.

1. Check your recommendation languages and content filters in **Recommendation Settings**.
2. Open **Find new sources > Suggested for you** and search or sort the suggestions.
3. Choose **Install** for an extension you want to try, dismiss a suggestion you do not want, or open [Source evaluation](source-evaluation.md) to check sources first.

Use the search field to find a name, language, or repository. Search filters the suggestions already available; it does not search every manga website. Sort by **Best fit**, **Name A-Z**, or **Language**. Best fit is a recommendation order, not a security rating.

When the list is shortened, use **Show more** to see the remaining suggestions. If a search finds nothing, clear the search. If there are no suggestions at all, check your languages, filters, repositories, and dismissed suggestions.

## Install deliberately

Choose one of these actions:

- **Install** on a suggestion: install that extension.
- **Install visible:** install the suggestions currently shown.
- **Select**, then **Install selected:** install selected suggestions that are currently shown. Hidden selections are not included.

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

<p align="center"><img src="../visual-guide/v0.9.3-dev/suggested-extensions.png" width="280" alt="Install deliberately — Check the suggested extension before tapping its download arrow"></p>
<p align="center"><em>v0.9.3 development build · Check the suggested extension before tapping its download arrow.</em></p>

## Set the priority of installed sources

In **For You feed**, use the source switch to include or exclude it from recommendations. **Don't use in For You** on a failing For You row turns the same switch off. Reorder rows by dragging or using the move actions. You can reset the order, or apply a fit-based suggested order when that action is available.

<p align="center"><img src="../visual-guide/v0.8.24/for-you-feed-sources.png" width="260" alt="Source priority with reorder handles and switches"></p>
<p align="center"><em>Source priority in v0.8.24.</em></p>

To let For You sort your sources while keeping pinned sources in place, open [Arrange sources](recommendations.md#arrange-sources-on-the-page) and turn on **Arrange automatically**.

A higher-priority source is considered earlier. It does not bypass your manga filters or guarantee more results. A source can have a strong fit rating but show few manga after chapter, taste, or other filters. Fit and the number currently shown describe different things.

The **Higher priority** badge identifies sources at the top of your enabled order. **Great fit** describes fit evidence, and the **Top Picks** count records past contributions. **Preview For You** shows your last saved results. See [Recommendation Settings](recommendation-settings.md) and [Recommendations](recommendations.md).

## Filter manga within a source

Opening a source from For You carries its blocked-tag choices, hidden manga links, and minimum known chapter count into that visit. This is not a promise that every For You ranking or display rule applies in Browse. If the saved restrictions cannot be read, Browse withholds the results and asks you to reopen the source from For You.

Recommendation searches use a source's selector only when its label identifies a **genre**, **tag**, **category**, or **theme**. Format and status selectors are left unchanged. Unmatched labels are not guessed as genre filters; the requested terms remain in the source-search text.

<details>
<summary>Show screenshot · Filter manga within a source</summary>

<p align="center"><img src="../visual-guide/v0.9.3-dev/blocked-tags.png" width="280" alt="Filter manga within a source — Review blocked tags before browsing recommendations"></p>
<p align="center"><em>v0.9.3 development build · Review blocked tags before browsing recommendations.</em></p>

</details>

## Rate a source

In **Browse > Extensions** or the source list in **Recommendation Settings**, open a source’s menu. **Love** gives it first priority in For You searches. **Like** gives it more room for results. **Dislike** keeps it out of For You.

<details>
<summary>Show screenshot · Rate a source</summary>

<p align="center"><img src="../visual-guide/v0.9.3-dev/extension-menu.png" width="280" alt="Rate a source — Choose how you feel about a source"></p>
<p align="center"><em>v0.9.3 development build · Choose how you feel about a source.</em></p>

</details>

## Keep preference and quality separate

A source rating describes whether you want recommendations from a source. Quality marks describe a problem with that source's catalogue, such as poor quality or explicit content. They are separate choices; clearing one does not necessarily clear the other.

| Choice | What it changes |
| --- | --- |
| Love, Like, Dislike, or no rating | Your recommendation preference for the source. |
| Poor quality or explicit-content mark | A separate source-quality choice. Clear the mark to return that choice to neutral. |
| Dismiss | Hides the suggestion from Suggested for you. |
| For You source switch | Enables or disables an installed source for recommendations. |

In **Suggested for you**, **Clear dismissed suggestions** makes dismissed items eligible to appear again if their other conditions still allow them. It does not install them. **Clear all quality marks**, when offered, clears saved quality marks; it does not clear every dislike, dismissal, or disabled-source choice.

Changing a preference does not remove an extension or erase manga already in your library. Content marks and filters cannot guarantee that every explicit title will be detected.

For information you should check before sharing a screenshot or export, see [Sharing](sharing.md).

<details>
<summary>Show screenshot · Keep preference and quality separate</summary>

<p align="center"><img src="../visual-guide/v0.9.3-dev/check-menu.png" width="280" alt="Keep preference and quality separate — Quality marks describe problems with the source"></p>
<p align="center"><em>v0.9.3 development build · Quality marks describe problems with the source.</em></p>

</details>

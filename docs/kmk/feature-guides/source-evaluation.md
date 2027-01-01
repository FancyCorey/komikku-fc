# Evaluating recommendation source quality

Source evaluation helps you decide which manga sources are worth using for recommendations. It checks a sample of manga and saves a result with a short explanation. A source is a manga website or service accessed through an extension. Some checks temporarily install an extension, then try to remove it, so read the installation and cleanup warning before starting.

## Where you find it

Open **Settings > Recommendations** and choose the check you need.

| Job | Where it is |
| --- | --- |
| Check sources you have not installed against your taste | **Settings > Recommendations > Find new sources > Check sources against your taste**. You can also open it from settings search or the For You menu. Here you choose what to check, see progress, and review past results. |
| **Refresh suggestions** (check saved results again) | On **Settings > Recommendations > Find new sources**, directly under **Suggested sources for you**. |
| How checks install extensions | At the bottom of **Settings > Recommendations > Find new sources**. |
| Check For You searches for sources with saved evaluations (**Source match**) | In **Settings > Recommendations > Your taste**, above **Languages for recommendations**. |
| Browse suggested extensions and choose which to install | **Settings > Recommendations > Find new sources > Suggested sources for you**. |
| Schedule checks of installed sources | **Settings > Recommendations > Automatic checks**. |
| Diagnostics and **Reset and clear** | **Settings > Recommendations > Troubleshooting**, at the top and directly below. |

<p align="center"><img src="../visual-guide/v0.9.0/find-new-sources.png" width="300" alt="Find new sources with shortcuts for checking new sources and viewing suggestions"></p>
<p align="center"><em>Find new sources in the v0.9.0 development build.</em></p>

<p align="center"><a href="../diagrams/guide-flows/source-evaluation/where-you-find-it.svg"><img src="../diagrams/guide-flows/source-evaluation/where-you-find-it.svg" width="452" alt="Open Recommendations, then Find new sources or Your taste."></a></p>

<a id="before-starting-a-check"></a>

## Start a check

1. Open **Check sources against your taste**. For a short first check, set **Sources to check at once** to **10**.
2. To change which sources to try, open **More setup options**. **Skip sources already checked** leaves out sources with saved results. **Include explicit and hentai sources** adds sources marked as sexually explicit to this check. For You still uses its own content settings.
3. In **Find new sources > How checks install extensions**, review how extensions will be installed and removed. If the installer is already ready, the row shows the one in use, for example **Installer: Private (recommended)**. Tap it to change it. Android may ask you to confirm installs or removals. Every source check uses the installer you choose there. Komikku doesn't save this choice: after Android fully closes the app, checks go back to **Private**. If you pick an installer other than Private, Komikku asks you to confirm again before the next check. In **Shizuku setup**, **Use for this run** uses Shizuku for the next check you start on that page only, and asks you to confirm first. The row then reads **Installer for the next check: Shizuku**.
4. Back on **Check new sources**, tap **Check N sources** for one batch. The button shows how many sources it can check in that batch. To check all remaining eligible sources in successive batches, choose the separate **Run all eligible sources** button instead.

You can leave the page while the check runs. Tap the check notification to return to its progress, or open the page again to tap **Cancel**.

After a single batch, tap **Continue next batch** if more sources are waiting. Progress appears where you tapped. The results and remaining count update when the batch finishes. **Run all eligible sources** moves to the next batch automatically.

Check the summary for extensions left installed. If removal needs confirmation, tap **Start uninstall for N leftover extensions** and follow Android's prompts. If a check stopped before it could clean up, **An extension from a check may still be installed** appears at the top of **Find new sources** and of the check page. Tap **Request uninstall** and confirm the removal Android asks about. While another check is running, the button is hidden until it ends. If cleanup failed, open **Browse > Extensions** to check what is still installed.

If **Check N sources** is disabled, read the message below it or check for an extension-list warning at the top of the page.

| Reason | What to do |
| --- | --- |
| The installer needs setup | The message names the installer in use. Tap **Set up installer** to open **Find new sources** at **How checks install extensions**. When you come back, the check uses the installer you chose. If a check is running, that section says you can change the installer when the check ends. |
| No new sources to check with these settings | Open **Find new sources > Refresh suggestions** to see which saved results can be checked again. |
| Could not load the extension list | Check your internet connection or add an extension store in **Browse > Extensions**. |
| No sources match your settings | Check your languages, content filters and available extensions. |

<p align="center"><img src="../visual-guide/v0.9.3-dev/check-sources.png" width="280" alt="Start a check — Choose a batch size and check whether any sources are eligible"></p>
<p align="center"><em>v0.9.3 development build · Choose a batch size and check whether any sources are eligible.</em></p>

<p align="center"><a href="../diagrams/guide-flows/source-evaluation/start-a-check.svg"><img src="../diagrams/guide-flows/source-evaluation/start-a-check.svg" width="300" alt="Choose sources, review the installation warning and check the result when the batch finishes."></a></p>

<a id="reassess-results"></a>
<a id="update-results"></a>

## Refresh suggestions

On **Find new sources**, tap **Refresh suggestions**, directly under **Suggested sources for you**. The dialog shows what can be checked again. The row is unavailable while a check runs (it says **Available when the current check ends.**) and when none of the three choices has anything to check (**Nothing to refresh right now.**). When your rated-title count increases or decreases by 20% of the count at evaluation, rounded up to at least one title, the row says **Your suggestions may be out of date.** You can refresh at any time before that.

| Choice | When you can use it | What it does |
| --- | --- | --- |
| Recheck with my current ratings | Eligible saved results are available. | Checks those extensions again against your current ratings. |
| Check newer extension versions | Extensions you checked have been updated since their result. | Checks only those updated extensions again. |
| Recheck outdated results | Some saved results have reached the age limit for a recheck. | Checks those extensions in batches. If a batch stops, the choice reads **Continue checking outdated results** with the number left, and **Start over** begins again from the first. |

Results appear in **Check new sources**, and **Suggested sources for you** may change. Checks install extensions temporarily, and Android may ask you to confirm each removal. If the installer is not ready, the dialog shows **Set up installer**, which scrolls the page to **How checks install extensions**. If a check stops early, **Retry** on its summary repeats the same kind of check: an outdated-results check continues with the extensions it had not reached. When every outdated result has been checked, the page says **Finished checking outdated results.** Tap **Dismiss** to hide it.

When a previously checked extension has a newer version, the evaluation page offers **Check newer extension versions**. Tap it to open **Refresh suggestions** and review the available checks.

<p align="center"><img src="../visual-guide/v0.9.3-dev/find-new.png" width="280" alt="Find new sources with Refresh suggestions directly below Suggested for you"></p>
<p align="center"><em>v0.9.3 · Refresh suggestions appears below the list, now called Suggested sources for you.</em></p>

<p align="center"><a href="../diagrams/guide-flows/source-evaluation/refresh-suggestions.svg"><img src="../diagrams/guide-flows/source-evaluation/refresh-suggestions.svg" width="476" alt="Choose which suggestions to recheck according to what changed."></a></p>

## Source match

In **Your taste**, find **Source match** above **Languages for recommendations**. It tests whether For You searches find manga that fit your taste, using sources with eligible saved evaluations. It probes installed extensions directly and can temporarily install a missing extension when Private installer is available. If there are no saved checks that Source match can use, choose **Check sources against your taste**.

<p align="center"><img src="../visual-guide/v0.8.25/your-taste-source-match.png" width="260" alt="Your taste scrolled to its Source match section"></p>
<p align="center"><em>v0.8.25 · Earlier layout showing Source match when no saved checks are eligible.</em></p>

**In v0.8.25:** a source's **Great fit**, **Good fit** and similar tags on For You also take your own reactions into account: how many of its titles you loved or liked, and how many you disliked or marked Not interested. A handful of reactions never decides anything; with enough of them a Mixed source can show as a Good fit and a Good fit can drop to Mixed. Errors are never changed by reactions.

When a source's search works but most of its results come without genres, the check cannot tell whether it matches your taste. It then says **Can’t judge: results have no genres** instead of Weak, and the source is not skipped by the automatic check.

<p align="center"><a href="../diagrams/guide-flows/source-evaluation/source-match.svg"><img src="../diagrams/guide-flows/source-evaluation/source-match.svg" width="300" alt="Source match checks search results against saved evaluations for eligible extensions."></a></p>

## What an evaluation means

An evaluation samples popular and recent manga and compares their tags with your preferences. The results can show separate **Catalogue** and **For You search** lines. Each line describes its own sample. **New matches** counts fitting manga the app could identify as new to you. **Already known** counts titles it recognized from your library, ratings, or reading history. A count such as **8 of 12 samples had tags** shows how much of the sample had tags to compare. If the sample could not establish a match count, it shows **New matches not measured**.

For a source that keeps failing in For You, [Check source](recommendations.md#when-a-source-fails) checks the first page of Popular. Use **Source match** for the separate For You search check. See [Read one source’s result](#read-one-sources-result) for an example.

<p align="center"><a href="../diagrams/guide-flows/source-evaluation/what-an-evaluation-means.svg"><img src="../diagrams/guide-flows/source-evaluation/what-an-evaluation-means.svg" width="447" alt="Compare the sample of manga with how well the source handles For You searches."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/check-detail.png" width="280" alt="An expanded result shows Catalogue and For You search separately."></p>
<p align="center"><em>v0.9.3 development build · An expanded result shows Catalogue and For You search separately.</em></p>

## Automatic check

In **Settings > Recommendations > Automatic checks**, turn on **Recheck installed sources automatically** to test For You searches on a schedule. It is off by default. Choose every 7, 14, or 30 days, or set an interval from 1 to 90 days. Only installed sources with eligible saved evaluations are included. **How often** shows when Android can next run the check. If it is due and Android has yet to run it, the row says **Waiting to check**. To update saved extension suggestions yourself, use **Refresh suggestions** in **Find new sources**.

On a scheduled run, Komikku tests a source if its For You search result is missing or out of date, the installed extension version changed, or the number of rated titles went up or down by at least 100 since the last automatic check. A source whose searches found nothing or all failed can also be retried after 24 hours. Komikku stores the last rated-title count on your device.

By default, the check waits for a connection Android treats as not counting data, such as most Wi-Fi networks, and for the battery not to be low. It stops if either requirement changes while it runs. A later check can pick up sources it missed. Turning **Recheck installed sources automatically** off also stops an active check. These settings apply only to scheduled checks, which use installed sources and leave your source order as it is.

With **Skip sources that find nothing** on, For You skips a source only when two things are both true:

- its latest check found no matches, or every search failed;
- For You has shown nothing from it in at least three recent refreshes.

**Settings > Recommendations > Troubleshooting** lists sources skipped by this setting. Turn **Skip sources that find nothing** off to stop this automatic skipping. Your other source choices and content filters still apply. If skipping would leave no sources at all, the app keeps them available.

<p align="center"><a href="../diagrams/source-evaluation/automatic-check.svg"><img src="../diagrams/source-evaluation/automatic-check.svg" width="336" alt="A source can be skipped after an empty check and three empty refreshes if another source remains."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/find-schedule.png" width="280" alt="Automatic check settings with an interval, network and battery conditions, and automatic skipping"></p>
<p align="center"><em>v0.9.3 development build · The earlier layout shows the options now under Automatic checks.</em></p>

## Progress and result states

| State | Meaning | Available action |
| --- | --- | --- |
| Ready | Available sources have not yet been checked with these settings. | Start a check. |
| Running | The app is checking sources and saving progress. | You can leave the page or cancel. |
| Cancelling | The app is stopping the check. | Wait before starting another check. |
| Completed | The selected sources have been checked. | Check again if your preferences or sources change. |
| Cancelled | You stopped before all selected sources were checked. | Review the results and continue any remaining checks. |
| Failed | The operation itself could not continue. | Retry after the stated condition changes. |
| Connectivity lost | The queue stopped because the required connection was lost. | Restore the connection, then use the retry action shown by the screen. |
| No actionable work | The queue had no source it could process with the current inputs. | Review the setup and available sources before starting again. |

<p align="center"><img src="../visual-guide/v0.9.3-dev/check-running.png" width="300" alt="Progress and result states — The counter shows how much of the batch has finished"></p>
<p align="center"><em>v0.9.3 development build · The counter shows how much of the batch has finished.</em></p>

<p align="center"><a href="../diagrams/guide-flows/source-evaluation/progress-and-result-states.svg"><img src="../diagrams/guide-flows/source-evaluation/progress-and-result-states.svg" width="475" alt="After a check stops, review saved results and resume only the unfinished work."></a></p>

## Why Great fit can show only a few manga

The source-fit badge summarizes earlier For You refreshes. **Great fit** means the source has often supplied useful matches; it is not a promise that every refresh will show the same number of manga.

The Top Picks count records how often the source contributed to that row. The current **Shown** count reports matches visible after the latest refresh, including your filters and duplicate handling. These counts measure different things. A source can have a strong history and show only one match today.

If too few manga appear, check your minimum chapter count, blocked tags, languages, and other recommendation filters. Compare the source's current explanation with its history before excluding it. See [Recommendation settings](recommendation-settings.md).

<p align="center"><img src="../visual-guide/v0.9.3-dev/arrange-automatically.png" width="280" alt="Arrange sources rows showing Great fit badges, Top Picks counts and Shown counts"></p>
<p align="center"><em>v0.9.3 development build · Read the Great fit badge and earlier Top Picks count alongside the latest Shown count.</em></p>

<p align="center"><a href="../diagrams/guide-flows/source-evaluation/why-great-fit-can-show-only-a-few-manga.svg"><img src="../diagrams/guide-flows/source-evaluation/why-great-fit-can-show-only-a-few-manga.svg" width="480" alt="Great fit reflects past results. The number shown now depends on filters and duplicates."></a></p>

## Taste and source-quality diagnostics

**Settings > Recommendations > Troubleshooting** also shows your rating counts, suggestions based on repeated ratings, how much manga information a source provides, and its past results. A suggestion needs support from more than one rated manga; one rating does not automatically create a rule for an entire genre.

<p align="center"><img src="../visual-guide/source-quality-diagnostics.png" width="260" alt="Source quality diagnostics"></p>
<p align="center"><em>From the v0.8.20-fix5 guide · Source quality information for one source.</em></p>

Source-quality marks describe the source's collection, not your opinion of one manga. Use source actions to change those marks; see [Sources](sources.md) for their location and effects. Showing quality-marked results on the evaluation page does not remove the marks. These choices are separate from rating manga. The check is not a security audit or a guarantee that an extension is safe to install.

<p align="center"><a href="../diagrams/guide-flows/source-evaluation/taste-and-source-quality-diagnostics.svg"><img src="../diagrams/guide-flows/source-evaluation/taste-and-source-quality-diagnostics.svg" width="479" alt="Check ratings and tag coverage before changing a source quality mark."></a></p>

## Show and sort past results

Use the past-results controls to show or hide installed sources and sources with quality marks. Showing a hidden result does not clear its quality mark, install an extension, or enable recommendations from it.

Sort by Best fit, Newest, Source name, Extension name, For You compatibility, or Explicit risk. Sorting changes the list order; it does not run another evaluation or change a saved result.

**Clear all** beside past results asks for confirmation before clearing saved Source evaluation results. It does not uninstall the extensions. Check the outcome before assuming the clear succeeded.

<p align="center"><img src="../visual-guide/v0.9.3-dev/check-sort.png" width="280" alt="Show and sort past results — Choose how to sort the checked sources"></p>
<p align="center"><em>v0.9.3 development build · Choose how to sort the checked sources.</em></p>

<p align="center"><a href="../diagrams/guide-flows/source-evaluation/show-and-sort-past-results.svg"><img src="../diagrams/guide-flows/source-evaluation/show-and-sort-past-results.svg" width="470" alt="Show and sort saved results or confirm Clear all to remove them."></a></p>

## Reset and clear

Open **Settings > Recommendations > Troubleshooting**, then scroll below the diagnostics. Read what the action clears before confirming. Cancel the confirmation if you want to keep the saved information.

| Action | What it clears or resets |
| --- | --- |
| Forget disliked sources | Sources you told the app not to suggest can be suggested again. Other filters, quality marks, and disabled-source choices can still exclude them. |
| Show hidden suggestions again | Makes suggestions you hid eligible again when their other conditions allow them. It does not install them. |
| Clear Not interested titles | Clears the Not interested rating from every manga marked that way. These titles can appear in For You again if they pass your other filters. |
| Reset the recheck reminder | Clears the reminder until the next completed source check. The reminder then uses the rated-title count from when that check began. It does not erase your ratings or run a check. |

None of these actions repairs an unavailable source or guarantees that new recommendations will appear. For the separate discovery-history reset and its scope, see [Recommendation settings](recommendation-settings.md).

<p align="center"><img src="../visual-guide/v0.8.25/troubleshooting.png" width="280" alt="Troubleshooting scrolled far enough to show the first Reset and clear actions"></p>
<p align="center"><em>v0.8.25 · Scroll below Source diagnostics for Reset and clear.</em></p>

<p align="center"><a href="../diagrams/guide-flows/source-evaluation/reset-and-clear.svg"><img src="../diagrams/guide-flows/source-evaluation/reset-and-clear.svg" width="300" alt="Read what the reset clears. Cancel to keep your current choices."></a></p>

## Diagnostics

Open **Settings > Recommendations > Troubleshooting**, then find **Source diagnostics** above [Reset and clear](#reset-and-clear). **View evaluation warning** shows the installation and cleanup warning again without starting a check.

**Copy Diagnostics** puts a short report on your clipboard; it does not send it anywhere. The report includes the app version, time, evaluation options, counts, current job stage, and Shizuku setup status. Source and extension names can appear when name hiding is off. Name hiding replaces those names with generic labels. This report uses error categories rather than raw errors and does not include extension package names or signature hashes. Read the copied text before sharing it; this does not describe the contents of other logs or screenshots.

If a source-loading warning appears under Source diagnostics, open **Details**. Sources that failed to load are listed here, on **Settings > Recommendations > Troubleshooting**. The available actions depend on the problem:

| Action | What it does |
| --- | --- |
| Try loading again | Clears the temporary failure so the next request can try this source again. |
| Update | Requests an available update for an installed extension. Follow any Android installation prompts and check the outcome. |
| Reinstall | Requests installation of the extension version currently available. This is not a promise that the failure will be fixed. |
| Uninstall | Requests removal of the installed extension. Check Extensions afterwards to confirm removal. |
| Disable | Asks for confirmation before saving a block against loading that extension again. It does not uninstall it or remove your manga. |

Not every problem offers every action. Retry does not remove the separate saved safety restrictions described below.

<p align="center"><a href="../diagrams/guide-flows/source-evaluation/diagnostics.svg"><img src="../diagrams/guide-flows/source-evaluation/diagnostics.svg" width="480" alt="Review source errors, copy a diagnostic report or read the installation warning."></a></p>

<p align="center"><img src="../visual-guide/v0.8.25/troubleshooting.png" width="280" alt="Open Troubleshooting to see problems that need attention."></p>
<p align="center"><em>v0.8.25 development build · Open Troubleshooting to see problems that need attention.</em></p>

## Quarantined and blocked extensions

Expand **Safety diagnostics** when it appears, then select the quarantined or blocked count to see its list. These lists describe different restrictions:

- **Quarantined extensions** were set aside after a suspected fatal crash during evaluation. Future evaluations skip them, but quarantine does not uninstall them or prevent their use elsewhere in the app. Remove a crashing installed extension from Extensions rather than assuming this list protects ordinary browsing and reading.
- **Blocked extensions** have a saved restriction against loading their code in the app. An installed extension remains installed until you uninstall it from Extensions or Android Settings.

For an extension the app stopped checking, **Allow future checks** clears the saved restriction. **Clear quarantine** asks before clearing the whole list. Try a previously crashing extension again only after its problem has been fixed.

In the blocked list, **Allow again** appears for entries that can be removed. It clears that extension's saved load restriction. **Allow all** asks for confirmation before clearing saved load restrictions. Neither action installs an extension, removes evaluation quarantine, or proves that an extension is now safe. Restrictions built into the app are separate and cannot be removed by clearing these saved lists. A newer-version notice is a reason to investigate an update, not proof that the crash has been fixed.

Check the lists after a clear or allow action. If a previously crashing extension is still installed, allowing it again can cause another crash. Cancel a confirmation to keep the restrictions.

<p align="center"><a href="../diagrams/guide-flows/source-evaluation/quarantined-and-blocked-extensions.svg"><img src="../diagrams/guide-flows/source-evaluation/quarantined-and-blocked-extensions.svg" width="480" alt="Review quarantined and blocked extensions separately in Troubleshooting."></a></p>

<p align="center"><img src="../visual-guide/v0.8.25/troubleshooting.png" width="280" alt="Open Safety diagnostics from Troubleshooting to find the saved restrictions."></p>
<p align="center"><em>v0.8.25 development build · Open Safety diagnostics from Troubleshooting to find the saved restrictions.</em></p>

## Evaluation overview

<p align="center"><a href="../diagrams/source-evaluation/overview.svg"><img src="../diagrams/source-evaluation/overview.svg" width="314" alt="Choose one batch with Check N sources or all remaining eligible sources with Run all eligible sources. Review the batch results. If sources remain, choose Continue next batch for a single run or let Run all continue automatically."></a></p>

Use **Check N sources** when you want to review one batch before continuing. Use **Run all eligible sources** to keep going through the remaining batches. Closing the app or restarting the device can interrupt either run.

<p align="center"><img src="../visual-guide/v0.9.3-dev/check-sources.png" width="280" alt="Start a source check from this page. Batch controls depend on what is left to check."></p>
<p align="center"><em>v0.9.3 development build · Start a source check from this page. Batch controls depend on what is left to check.</em></p>

## Read one source's result

Open **Details** on a checked source. Compare the **Catalogue** and **For You search** lines, then check how many sampled titles had tags. If an error appears, open its details before deciding whether to recheck or install the extension.

<p align="center"><a href="../diagrams/source-evaluation/read-a-result.svg"><img src="../diagrams/source-evaluation/read-a-result.svg" width="269" alt="Read a source&#x27;s match, search result and warnings before choosing what to do."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/check-detail.png" width="280" alt="Read one source&#x27;s result — Look at how many sample titles were new to you"></p>
<p align="center"><em>v0.9.3 development build · Look at how many sample titles were new to you.</em></p>

<a id="continue-or-reassess"></a>

## Continue or start over

<p align="center"><a href="../diagrams/source-evaluation/continue-or-reassess.svg"><img src="../diagrams/source-evaluation/continue-or-reassess.svg" width="300" alt="Resume a saved check if its settings and extensions still match. Otherwise start a new check. Save each batch and continue while sources remain."></a></p>

If you change settings or extensions, the app starts a fresh check rather than mixing results from different setups.

<p align="center"><img src="../visual-guide/v0.9.3-dev/continue-check.png" width="300" alt="Continue or start over — Continue next batch shows how many sources remain"></p>
<p align="center"><em>v0.9.3 development build · Continue next batch shows how many sources remain.</em></p>

## Failure isolation

<p align="center"><a href="../diagrams/source-evaluation/failure-handling.svg"><img src="../diagrams/source-evaluation/failure-handling.svg" width="396" alt="One source failure can leave other checks running; stopping or cancelling leaves unfinished work."></a></p>

If one source fails, other sources can keep running. If the connection drops, reconnect and tap **Retry** on the summary. After cancelling, use **Continue next batch** when available to resume unfinished checks.

<p align="center"><img src="../visual-guide/v0.9.3-dev/retry-after-disconnect.png" width="300" alt="Failure isolation — Finished results stay saved when the connection drops. Tap Retry to continue"></p>
<p align="center"><em>v0.9.3 development build · Finished results stay saved when the connection drops. Tap Retry to continue.</em></p>

## From checks to a result

<p align="center"><a href="../diagrams/source-evaluation/understand-results.svg"><img src="../diagrams/source-evaluation/understand-results.svg" width="253" alt="Manga match and recommendation-search reliability are checked separately."></a></p>

Catalogue fit and search compatibility answer different questions. A source can offer manga you like even when its searches are unreliable. Neither result guarantees that every manga will appear after your current filters are applied.

<p align="center"><img src="../visual-guide/v0.9.3-dev/checked-source-rows.png" width="280" alt="From checks to a result — Compare how well the sample fits with how well search works"></p>
<p align="center"><em>v0.9.3 development build · Compare how well the sample fits with how well search works.</em></p>

# Evaluating recommendation source quality

Source evaluation helps you decide which manga sources are worth using for recommendations. It checks a sample of manga and saves a result with a short explanation. A source is a manga website or service accessed through an extension. Some checks temporarily install an extension, then try to remove it, so read the installation and cleanup warning before starting.

## Where you find it

In v0.8.25, the checks and their controls are grouped by what you need to do.

| Job | Where it is |
| --- | --- |
| Check sources you have not installed against your taste | **Recommendation Settings > Find new sources > Check new sources against your taste** (Try sources before installing in v0.8.25), also a row on the Recommendation Settings list and an item in the For You menu. It holds the run options, **Start**, progress and past results. |
| Installer and cleanup, and **Update results** (check older results again) | On **Recommendation Settings > Find new sources** itself, below the automatic check. They used to be at the bottom of the evaluation page. |
| Check For You searches for sources with saved evaluations (**Source match**) | At the bottom of **Recommendation Settings > Your taste**. |
| Browse suggested extensions and choose which to install | **Recommendation Settings > Find new sources > Suggested for you**. |
| Diagnostics and **Reset and clear** | **Recommendation Settings > Troubleshooting**, at the top and directly below. |

Before v0.8.25, Source evaluation also held the installed-source check, installer controls, diagnostics and reset buttons.

<p align="center"><img src="../visual-guide/v0.8.24/source-evaluation.png" width="260" alt="Source evaluation with run options, Start and the reason it is unavailable"></p>
<p align="center"><em>v0.8.24 layout showing the run options and the reason Start is unavailable.</em></p>

The page is laid out in this order:

1. Readiness and progress.
2. Run options and the **Start** or **Continue** button.
3. Past results, directly below the buttons.

The installer settings and **Update results** are no longer on this page; see Find new sources above.

For a short check, choose a batch size and tap **Start**. To check everything that qualifies, choose **Run all eligible sources**. The background worker continues in batches and keeps your language, content and installation settings. Android may still ask you to confirm an installation. Use **Stop** to interrupt the run.

When **Start** cannot be used, a line under it says why:

| Message | What to do |
| --- | --- |
| Start is unavailable until an extension installer is ready. Set one up under Find new sources, Installer and cleanup. | Set up the installer under **Find new sources > Installer and cleanup**. |
| There are no new sources to check with your current settings. Choose Update results to check saved results again. | Open **Find new sources > Check older results again > Update results**. |
| No extension list is available yet. Check your extension repositories in Browse. | Add or refresh an extension repository. |
| No sources match your current settings. Check your languages, content filters and available extensions. | Check **Your taste** and your extension repositories. |

## Update results

**In v0.8.25:** **Update results**, under **Check older results again** on **Find new sources**, replaces three separate reassess buttons. It opens a short list of choices, each with a line saying what it does, and only the ones that apply are shown:

- **Reassess sources** (also labelled **Reassess using current tastes**) checks eligible saved results against your current ratings. The chooser shows how many extensions qualify or explains why the check is unavailable. Choosing reassessment again after stopping starts a fresh check with your current ratings.
- **Reassess updated extensions** checks again the results whose extension has been updated.
- **Reassess outdated** checks again the results marked out of date. If an earlier run stopped part way, **Continue** and **Start over** appear here.

<p align="center"><img src="../visual-guide/v0.8.25/find-new-sources-page.png" width="260" alt="Find new sources with the automatic check, Check older results again with Update results, and Installer and cleanup"></p>
<p align="center"><em>Find new sources, scrolled to Check older results again and Installer and cleanup.</em></p>

<p align="center"><img src="../visual-guide/v0.8.25/update-results-dialog.png" width="260" alt="Update results dialog listing Reassess sources with its description"></p>
<p align="center"><em>The Update results choices.</em></p>

<p align="center"><img src="../visual-guide/v0.8.25/try-sources-page.png" width="260" alt="Try sources before installing with run options, Start and past results"></p>
<p align="center"><em>Check new sources against your taste holds only the run and its results (shown in v0.8.25, when it was called Try sources before installing).</em></p>

## Source match

**Source match** is at the bottom of **Your taste**. It tests whether For You searches find manga that fit your taste, using sources with eligible saved evaluations. It probes installed extensions directly and can temporarily install a missing extension when Private installer is available. If there are no saved checks that Source match can use, choose **Check new sources against your taste**.

<p align="center"><img src="../visual-guide/v0.8.25/your-taste-source-match.png" width="260" alt="Your taste scrolled to its Source match section"></p>
<p align="center"><em>Source match at the bottom of Your taste.</em></p>

**In v0.8.25:** a source's **Great fit**, **Good fit** and similar tags on For You also take your own reactions into account: how many of its titles you loved or liked, and how many you disliked or marked Not interested. A handful of reactions never decides anything; with enough of them a Mixed source can show as a Good fit and a Good fit can drop to Mixed. Errors are never changed by reactions.

When a source's search works but most of its results come without genres, the check cannot tell whether it matches your taste. It then says **Cannot judge, results carry no genres** instead of Weak, and the source is not skipped by the automatic check.

## What an evaluation means

An evaluation samples popular and recent manga and compares their tags with your preferences. **New matches** counts fitting manga in the sample that you haven’t already saved, rated, or read. **Already known** counts works the app could identify in your library, ratings, or reading history. **Sample coverage** tells you how many titles had tags. The For You search check has its own sample.

## Before starting a check

1. Under **Sources to check at once**, pick how many sources to try before stopping for a break. Choose **10** for a short first check. If more sources are waiting when it stops, select **Continue** to check the next set.
2. Open **More setup options** if you want to change which sources are checked:
   - **Skip already-evaluated sources** leaves sources with saved results out of this check. To update old results, open **Find new sources > Check older results again**.
   - **Include explicit/hentai candidates** lets the check try sources marked as sexually explicit. With the option off, the check follows your usual explicit-content filter. For You keeps its own content settings.
3. Review **Installer and cleanup**. Follow any setup instructions or warning before selecting **Start**.

The installer chosen here applies only to source evaluation, not ordinary extension installation. Some methods need Android confirmation prompts or extra setup. If **Start** is unavailable, follow the reason shown beneath it.

Read the warning before confirming. A check may install an extension, contact its source, and then try to uninstall the extension. Removal may need your confirmation or fail; check any message about extensions left installed. Wait for this check to finish before starting another extension check.

The saved result shows how well the source fits, how much information supports that result, when it was checked, and a short explanation. A source providing too little information needs your review; that alone does not mean its manga are a poor match.

## Reassess results

An old result can stop describing the source well when your taste or the extension changes. In v0.8.25 the **Check older results again** section has one **Update results** button (see above), which offers the actions below that apply, each with a line saying what it does. Before v0.8.25 each was its own button:

| Action | When it appears | What it does |
| --- | --- | --- |
| Reassess sources, or Reassess using current tastes | Saved results exist. The label is **Reassess sources**, with a note that reassessment is recommended, once you have added many ratings since the last check. | Checks already evaluated sources again against your current taste. |
| Reassess updated extensions | Extensions you evaluated have been updated since their result. | Checks only those updated extensions again. |
| Reassess outdated (number of sources) | Some saved results no longer match your current settings or installed extensions. | Checks the outdated sources that the current run can process, and says how many were left out and why. **Continue reassessing outdated** resumes it. |

<p align="center"><img src="../visual-guide/v0.8.24/source-evaluation-reassess.png" width="260" alt="Reassessment section recommending a reassessment after new ratings"></p>
<p align="center"><em>Reassessment is recommended after many new ratings.</em></p>

Reassessment uses the same installer, warnings, and cleanup as a normal check.

## Automatic check

In **Recommendation Settings > Find new sources**, turn on **Check automatically** to repeat source checks on a schedule. It is off until you turn it on. Choose every 7, 14, or 30 days, or set an interval from 1 to 90 days. The check looks for installed sources with eligible saved evaluations and missing or outdated search results.

<p align="center"><img src="../visual-guide/v0.8.24/find-new-sources.png" width="260" alt="Automatic check settings under Find new sources"></p>
<p align="center"><em>The automatic check settings are under Find new sources.</em></p>

**In v0.8.25:** it also re-checks when your ratings changed by 100 or more since its last check, or when an extension was updated. The app stores one extra number for this, the count of rated titles at the last check, on your device only.

By default, the check waits for a connection Android treats as not counting data, such as most Wi-Fi networks, and for the battery not to be low. It stops if either requirement changes while it runs. A later check can pick up sources it missed. Turning **Check automatically** off also stops an active check. These settings apply only to scheduled checks, which use installed sources and leave your source order as it is.

With **Use results on For You** on, For You skips a source only when two things are both true:

- its latest check found no usable picks;
- For You has shown nothing from it in at least three recent refreshes.

**Recommendation Settings > Troubleshooting** lists sources skipped by this setting. Turn **Use results on For You** off to stop this automatic skipping. Your other source choices and content filters still apply. If skipping would leave no sources at all, the app keeps them available.

![Automatic check: wait for requirements, check sources, then decide whether For You may skip a source.](../diagrams/source-evaluation/automatic-check.svg)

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

Leaving the page does not mark unchecked sources as complete. **Continue** uses saved progress if your settings and installed extensions still match that check.

## Why Great fit can show only a few manga

The source-fit badge summarizes earlier For You refreshes. **Great fit** means the source has often supplied useful matches; it is not a promise that every refresh will show the same number of manga.

The Top Picks count records how often the source contributed to that row. The current **Shown** count reports matches visible after the latest refresh, including your filters and duplicate handling. These counts measure different things. A source can have a strong history and show only one match today.

If too few manga appear, check your minimum chapter count, blocked tags, languages, and other recommendation filters. Compare the source's current explanation with its history before excluding it. See [Recommendation settings](recommendation-settings.md).

## Taste and source-quality diagnostics

**Recommendation Settings > Troubleshooting** also shows your rating counts, suggestions based on repeated ratings, how much manga information a source provides, and its past results. A suggestion needs support from more than one rated manga; one rating does not automatically create a rule for an entire genre.

<p align="center"><img src="../visual-guide/source-quality-diagnostics.png" width="260" alt="Source quality diagnostics"></p>
<p align="center"><em>Source quality information for one source.</em></p>

Source-quality marks describe the source's collection, not your opinion of one manga. Use source actions to change those marks; see [Sources](sources.md) for their location and effects. Showing quality-marked results on the evaluation page does not remove the marks. These choices are separate from rating manga. The check is not a security audit or a guarantee that an extension is safe to install.

## Show and sort past results

Use the past-results controls to show or hide installed sources and sources with quality marks. Showing a hidden result does not clear its quality mark, install an extension, or enable recommendations from it.

Sort by Best fit, Newest, Source name, Extension name, For You compatibility, or Explicit risk. Sorting changes the list order; it does not run another evaluation or change a saved result.

**Clear all** beside past results asks for confirmation before clearing saved Source evaluation results. It does not uninstall the extensions. Check the outcome before assuming the clear succeeded.

## Reset and clear

**In v0.8.25:** these actions are on **Recommendation Settings > Troubleshooting**, below the diagnostics. Each row says what it does, and each asks before it runs, naming the action and saying it can't be undone. Cancel the confirmation if you want to keep the saved information.

| Action | What it clears or resets |
| --- | --- |
| Forget disliked sources | Sources you told the app not to suggest can be suggested again. Other filters, quality marks, and disabled-source choices can still exclude them. This replaces two older buttons, Reset disliked sources and Clear disliked suggestion sources, which did exactly the same thing. |
| Show hidden suggestions again | Makes Sources to try suggestions you hid eligible again when their other conditions allow them. It does not install them. |
| Clear Not interested titles | Titles you marked Not interested can show up in For You again. Your ratings are not changed. |
| Reset the ratings baseline | Source evaluation stops suggesting a re-check until your ratings change by 100 again. It does not erase your ratings or run a new evaluation. |

None of these actions repairs an unavailable source or guarantees that new recommendations will appear. For the separate discovery-history reset and its scope, see [Recommendation settings](recommendation-settings.md).

## Diagnostics

**In v0.8.25:** the diagnostics are at the top of **Recommendation Settings > Troubleshooting**, under **Source diagnostics**. **View evaluation warning** shows the installation and cleanup warning again without starting a check.

<p align="center"><img src="../visual-guide/v0.8.25/troubleshooting.png" width="260" alt="Troubleshooting with Source diagnostics at the top, then Reset and clear"></p>
<p align="center"><em>Troubleshooting: the source-loading warning with Details, Copy diagnostics, then Reset and clear.</em></p>

**Copy Diagnostics** puts a short report on your clipboard; it does not send it anywhere. The report includes the app version, time, evaluation options, counts, current job stage, and Shizuku setup status. Source and extension names can appear when name hiding is off. Name hiding replaces those names with generic labels. This report uses error categories rather than raw errors and does not include extension package names or signature hashes. Read the copied text before sharing it; this does not describe the contents of other logs or screenshots.

If a source-loading warning appears under Source diagnostics, open **Details**. Sources that failed to load are listed here, on **Recommendation Settings > Troubleshooting**. The available actions depend on the problem:

| Action | What it does |
| --- | --- |
| Allow next load attempt | Clears the temporary failure so the next request can try this source again. |
| Update | Requests an available update for an installed extension. Follow any Android installation prompts and check the outcome. |
| Reinstall | Requests installation of the extension version currently available. This is not a promise that the failure will be fixed. |
| Uninstall | Requests removal of the installed extension. Check Extensions afterwards to confirm removal. |
| Disable | Asks for confirmation before saving a block against loading that extension again. It does not uninstall it or remove your manga. |

Not every problem offers every action. Retry does not remove the separate saved safety restrictions described below.

## Quarantined and blocked extensions

Expand **Safety diagnostics** when it appears, then select the quarantined or blocked count to see its list. These lists describe different restrictions:

- **Quarantined Extensions** were set aside after a suspected fatal crash during evaluation. Future evaluations skip them, but quarantine does not uninstall them or prevent their use elsewhere in the app. Remove a crashing installed extension from Extensions rather than assuming this list protects ordinary browsing and reading.
- **Blocked Extensions** have a saved restriction against loading their code in the app. An installed extension remains installed until you uninstall it from Extensions or Android Settings.

For an extension the app stopped checking, **Allow future checks** clears the saved restriction. **Clear quarantine** asks before clearing the whole list. Try a previously crashing extension again only after its problem has been fixed.

In the blocked list, **Allow again** appears for entries that can be removed. It clears that extension's saved load restriction. **Allow all** asks for confirmation before clearing saved load restrictions. Neither action installs an extension, removes evaluation quarantine, or proves that an extension is now safe. Restrictions built into the app are separate and cannot be removed by clearing these saved lists. A newer-version notice is a reason to investigate an update, not proof that the crash has been fixed.

Check the lists after a clear or allow action. If a previously crashing extension is still installed, allowing it again can cause another crash. Cancel a confirmation to keep the restrictions.

## Evaluation overview

![Check a group of sources, read its results, then Continue if more remain.](../diagrams/source-evaluation/overview.svg)

After each group, select **Continue** if more sources are waiting. You can leave the page while a check runs, but closing the app or restarting the device may interrupt it.

## Read one source's result

![Read a source's match, search result and warnings before choosing what to do.](../diagrams/source-evaluation/read-a-result.svg)

Catalogue quality and recommendation-search compatibility are separate signals. A source can succeed at one and fail at the other.

## Continue or reassess

![Continue saved work when settings match, or start a new check; repeat until no sources remain.](../diagrams/source-evaluation/continue-or-reassess.svg)

If you change settings or extensions, the app starts a fresh check rather than mixing results from different setups.

## Failure isolation

![One source failure can leave other checks running; stopping or cancelling leaves unfinished work.](../diagrams/source-evaluation/failure-handling.svg)

A problem with one source does not necessarily stop the others. Cancelling never marks unchecked sources as completed.

## From checks to a result

![Manga match and recommendation-search reliability are checked separately.](../diagrams/source-evaluation/understand-results.svg)

Catalogue fit and search compatibility answer different questions. A source can offer manga you like even when its searches are unreliable. Neither result guarantees that every manga will appear after your current filters are applied.

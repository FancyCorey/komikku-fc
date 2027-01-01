# How Komikku FC features work together

Komikku FC is an independent Android manga reader based on Komikku. It keeps the familiar library, reader, downloads, and backups, and adds tools for recommendations, linked manga versions, local tracking, page-text search, and optional reading limits.

## Choose the guide you need

Looking for a specific setting? [Browse all feature guides](README.md). For a first read, start with [Get manga](../user-guide.md#get-manga).

<p align="center"><a href="../diagrams/guide-flows/overview/choose-the-guide-you-need.svg"><img src="../diagrams/guide-flows/overview/choose-the-guide-you-need.svg" width="479" alt="Choose reading and discovery guides for manga, or backup and troubleshooting guides for recovery."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/rec-index.png" width="280" alt="The app groups recommendation controls by task."></p>
<p align="center"><em>v0.9.3 development build · The app groups recommendation controls by task.</em></p>

## Start with your manga

An extension connects the app to a manga source. That source supplies its own titles, chapter lists, and pages. What is available can differ between sources, and a source can be temporarily unavailable.

Open **More > How to get manga** for setup. To read online, add an [extension store](extensions.md) you trust and install an extension in **Browse > Extensions**. Then open **Browse > Sources**, pick the source, and find a chapter. Add the manga to your library if you want to keep it there. To read files you already have, follow **Read your own files** in the setup guide.

<p align="center"><a href="../diagrams/guide-flows/overview/start-with-your-manga.svg"><img src="../diagrams/guide-flows/overview/start-with-your-manga.svg" width="480" alt="Install a trusted extension or open your own files in Local source."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/setup-entry.png" width="280" alt="Start with your manga — Find out how to add a source"></p>
<p align="center"><em>v0.9.3 development build · Find out how to add a source.</em></p>

## Ratings and progress are different

A rating tells the app what you think of a manga. Tracking remembers your chapter progress. For You can use both ratings and recent reading to suggest manga; the recent-reading setting decides whether that extra signal is used.

<p align="center"><a href="../diagrams/overview/ratings-and-reading.svg"><img src="../diagrams/overview/ratings-and-reading.svg" width="480" alt="Ratings and optional recent reading influence For You; tracked chapter progress helps you resume reading."></a></p>

Settings can start local tracking when you rate a manga, or share ratings and progress across confirmed versions. Those remain separate choices. Linking versions is not a copy of all library data; external tracker linking has its own setting. See [Local tracking](local-tracking.md) and [Ratings](ratings.md).

<p align="center"><img src="../visual-guide/v0.9.3-dev/local-progress.png" width="280" alt="Ratings and progress are different — Local tracking remembers your chapter and reading status"></p>
<p align="center"><em>v0.9.3 development build · sample data · Local tracking remembers your chapter and reading status.</em></p>

## Compare before changing versions

Different sources can offer different translations, chapter numbering, or image quality. Comparing previews or opening a candidate in the reader does not automatically migrate your library entry. Read the confirmation choices before copying or migrating data.

Open **More > Find best version** on the manga page. Choose **Compare chapters** to check the pages, then **Back to versions** to try another chapter. [Compare versions or transfer your library entry](versions.md#preview-pages).

<p align="center"><a href="../diagrams/guide-flows/overview/compare-before-changing-versions.svg"><img src="../diagrams/guide-flows/overview/compare-before-changing-versions.svg" width="423" alt="Compare chapters before choosing whether to keep looking, copy or migrate."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3/best-version-comparison-phone.png" width="280" alt="Compare before changing versions — Compare sources for the same chapter"></p>
<p align="center"><em>v0.9.3 · sample data · Compare sources for the same chapter.</em></p>

## Save data before making large changes

Open **Settings > Data and storage > Create backup** and review the items selected before saving.

A backup contains the data selected in the backup options, not every file or account detail on your device. Downloaded chapter images need separate handling. Restoring is not an undo button for everything you have done, including changes on external services.

Save the backup somewhere you can access later and trust. See [Backups](backups.md) for sensitive-data options and what a restore keeps or replaces. Before installing an update, read its release notes and use the correct build for your installed app. If the app cannot find the update, follow the [manual update instructions](../release-notes.md).

<p align="center"><a href="../diagrams/guide-flows/overview/save-data-before-making-large-changes.svg"><img src="../diagrams/guide-flows/overview/save-data-before-making-large-changes.svg" width="480" alt="Back up app data and keep a separate copy of chapter files."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3/backup-options.png" width="280" alt="Save data before making large changes — Choose what to include in a backup"></p>
<p align="center"><em>v0.9.3 · Choose what to include in a backup.</em></p>

## Know what is shared

Recommendations do not require a separate Komikku FC recommendation account. That does not make all app activity offline: installed sources receive requests for manga and pages, connected trackers can receive updates, and exports or backups can contain personal reading information.

- **Saved on your device:** settings, ratings, reading history, and local progress.
- **Network activity:** requests to manga sources and connected trackers; some SDKs and optional services also use the network. See [Privacy and data](../privacy-and-data.md).
- **Files you save:** exports and backups can contain reading preferences or account information, depending on their options. Check their contents before sharing.

Open **Settings > Advanced > Developer tools** and turn on **Hide source names and related labels** to replace supported identifying labels on screen. It does not hide manga titles or artwork, sanitize exported files, or change the source an action uses. Check screenshots and files yourself before sharing them.

<p align="center"><a href="../diagrams/guide-flows/overview/know-what-is-shared.svg"><img src="../diagrams/guide-flows/overview/know-what-is-shared.svg" width="480" alt="Check visible details in screenshots and the contents of backups and exports."></a></p>

<p align="center"><img src="../visual-guide/v0.8.24/hide-names-setting.png" width="280" alt="Hide technical names in screenshots enabled in Advanced settings"></p>
<p align="center"><em>v0.8.24 · The name-hiding switch under its earlier label.</em></p>

## Read What's New

Open **More > About > What's new in Komikku FC**. The in-app history explains Komikku FC feature changes separately from Komikku's upstream release information. Scroll past Highlights and expand a version to read its changes. To install an update, follow the [update instructions](../release-notes.md).

<p align="center"><a href="../diagrams/guide-flows/overview/read-what-s-new.svg"><img src="../diagrams/guide-flows/overview/read-what-s-new.svg" width="267" alt="Open What’s New in About and expand a version to read its details."></a></p>

<p align="center"><img src="../visual-guide/v0.9.6-fix1/whats-new.png" width="280" alt="Open a version to see the changes and their guides."></p>
<p align="center"><em>v0.9.6-fix1 Dev · Open a version to see the changes and their guides.</em></p>

# Privacy and data

Komikku FC stores your ratings, preferences and reading progress on your device. Browsing a source, using a connected tracker or enabling sync can send information to that service.

## What is saved on your device

- Your ratings, including **Not interested**, and the manga cards For You has shown.
- Source evaluations, source-quality choices, linked versions, and feature settings.
- Reading progress and local tracking information.
- Text recognized from downloaded chapter pages by OCR.
- The automatic source check's schedule, network and battery choices, and last-run time. The app stores the number of titles you had rated at the last check so it can suggest when to refresh. This count stays on the device.
- Small **Action History** records used to undo supported changes.
- In v0.8.25, reader presets (named sets of reader settings) and which series uses which. They are saved with your settings.

For You also remembers checked chapter counts for up to two weeks, with a limit of 3,000 titles. This avoids loading the same chapter lists again just to apply your minimum chapter count.

<p align="center"><a href="diagrams/guide-flows/privacy-and-data/what-is-saved-on-your-device.svg"><img src="diagrams/guide-flows/privacy-and-data/what-is-saved-on-your-device.svg" width="462" alt="Ratings, progress, recognized words and supported undo records are saved on this device."></a></p>

<p align="center"><img src="visual-guide/v0.9.3-dev/preferred-tags.png" width="280" alt="What is saved on your device — Check which tags are saved as preferences"></p>
<p align="center"><em>v0.9.3 development build · Check which tags are saved as preferences.</em></p>

## What uses the network

Browsing, For You, source checks, finding other versions, loading manga details, checking chapter counts, installing extensions, and external tracking can contact their sources or services.

In v0.8.25, For You can run up to three extra searches per refresh, one of which asks a source about the name of a title you loved. Turn **More like what you loved** off under **For You feed** to stop them; they are also skipped while saving data. Tracking other versions can load a version's chapter list from its source in the background.

**Use less data on recommendations** reduces optional searching; it does not make recommendations work offline or stop every network request. See [Speed and data](feature-guides/recommendation-settings.md#speed-and-data).

<p align="center"><a href="diagrams/guide-flows/privacy-and-data/what-uses-the-network.svg"><img src="diagrams/guide-flows/privacy-and-data/what-uses-the-network.svg" width="480" alt="Browsing contacts sources, tracking contacts tracker services and updates check GitHub."></a></p>

<p align="center"><img src="visual-guide/v0.9.3-dev/data-and-discovery-history.png" width="280" alt="What uses the network — Adjust how much data recommendations can use"></p>
<p align="center"><em>v0.9.3 development build · Adjust how much data recommendations can use.</em></p>

<a name="ratings-tags-and-manga-groups-sync-in-v090"></a>

### Syncing ratings, tags and manga groups

Syncing **Ratings, tags and manga groups** is off by default on each device. If you turn it on under **Choose what to sync**, your configured sync service can receive your manga ratings, tag preferences, linked versions and source-quality choices. Turning it off stops this device from sending or applying taste changes. Copies already on the server stay there.

Use a [file backup](feature-guides/backups.md) to move local tracking, or [sync between devices](feature-guides/backups.md#choose-what-to-sync). Sync has two separate choices, both off by default.

- **Tracked manga** shares status, progress, lists, dates, scores and groups. Local files and groups with private links stay on the device.
- **Saved For You pages** sends titles, source labels, manga addresses, order and capture date when you save a page and sync. Your other device keeps its own live feed.

<p align="center"><a href="diagrams/guide-flows/privacy-and-data/ratings-tags-and-manga-groups-sync-in-v0-9-0.svg"><img src="diagrams/guide-flows/privacy-and-data/ratings-tags-and-manga-groups-sync-in-v0-9-0.svg" width="480" alt="Turning off ratings sync stops new exchanges. Existing copies can remain on the service."></a></p>

<p align="center"><img src="visual-guide/v0.9.3-dev/sync-options.png" width="280" alt="Choose what to sync with ratings, tags and manga groups listed separately"></p>
<p align="center"><em>v0.9.3 development build · sample data · Check which data is selected for sync.</em></p>

### OCR and Google ML Kit

OCR reads downloaded page images on your device. Google says ML Kit does not send the images or recognized text to its servers. It can still contact Google for updates, compatibility information, and technical usage metrics. See Google's [ML Kit privacy terms](https://developers.google.com/ml-kit/terms#privacy).

**What technical information may ML Kit send?**

Google's [Android data disclosure](https://developers.google.com/ml-kit/android-data-disclosure) lists device and app information, per-installation identifiers, performance measurements, API configuration, input and output sizes, feature versions, event types, and error codes. Sizes are not the image or text contents. Google says the listed data is encrypted during transfer and not shared with third parties.

That disclosure covers Google's latest SDKs. This app uses text recognition version 16.0.1; its exact network events have not been independently measured.

<p align="center"><a href="diagrams/guide-flows/privacy-and-data/ocr-and-google-ml-kit.svg"><img src="diagrams/guide-flows/privacy-and-data/ocr-and-google-ml-kit.svg" width="480" alt="Recognition and search run on the device. ML Kit may connect for updates and technical metrics."></a></p>

<p align="center"><img src="visual-guide/v0.9.3-dev/ocr-home.png" width="280" alt="OCR and Google ML Kit — Choose when to make downloads searchable"></p>
<p align="center"><em>v0.9.3 development build · Choose when to make downloads searchable.</em></p>

### Analytics, Google Drive, and updates

The inherited analytics and crash-reporting code is not enabled for the public Komikku FC app, `app.komikku.kmk`. This is separate from ML Kit's technical metrics and requests made by extensions or trackers.

Drive sync is optional. Komikku FC uses Google Play services to sign in to the Google account you choose. Komikku FC uses a short-lived access token to read and write its private app-data folder in your Google Drive. The app uses this folder to sync the backup sections you select, such as your library, chapters and categories. Your selected account stays on your device. The account and Drive authorization are excluded from exported backups. Komikku FC does not use Drive data for advertising or analytics.

To remove your cloud backup, use **Clear Sync Data from Google Drive** in **Settings > Data and storage**. Use **Disconnect Google Drive** to stop syncing on that device. Existing cloud backups stay in Drive. Your local library remains available.

The updater is available only in builds that enable it. When enabled, it checks this fork's repository, not the original app's repository.

<p align="center"><a href="diagrams/guide-flows/privacy-and-data/analytics-google-drive-and-updates.svg"><img src="diagrams/guide-flows/privacy-and-data/analytics-google-drive-and-updates.svg" width="480" alt="Disconnect stops sync on this device. Clear Sync Data removes the Drive copy."></a></p>

<p align="center"><img src="visual-guide/v0.9.3-dev/storage-cloud.png" width="280" alt="Analytics, Google Drive, and updates — Check the selected sync service"></p>
<p align="center"><em>v0.9.3 development build · Check the selected sync service.</em></p>

## Backups and exports

Selected backup options can save ratings, recommendation preferences, links, source-quality choices, and other supported app data. Source evaluation results, evaluation run history, and OCR text are excluded. OCR text can be rebuilt from your downloaded pages.

Leave **Include sensitive settings** off to keep Discord sign-in details out of new backups. Treat older backups as private, even if you left this option off.

Restoring a backup does not undo tracker updates already sent, uninstall extensions, restore the clipboard, or replace a full device backup.

Exports use Android’s file chooser. After a failed export, Komikku can offer to remove the file it created when it can identify that file. If the result is unknown, check the file before sharing it or exporting again.

<p align="center"><a href="diagrams/guide-flows/privacy-and-data/backups-and-exports.svg"><img src="diagrams/guide-flows/privacy-and-data/backups-and-exports.svg" width="480" alt="Rebuild OCR text and recheck sources after restoring a backup if needed."></a></p>

<p align="center"><img src="visual-guide/v0.9.3/backup-options.png" width="280" alt="Backups and exports — Review backup contents before saving"></p>
<p align="center"><em>v0.9.3 · Review backup contents before saving.</em></p>

## Before sharing a screenshot or file

**Name hiding is not a full privacy filter.** It replaces supported source and repository labels. In v0.8.25, the download queue can still show source names when hiding is enabled. In v0.9.0, queue headings also use neutral labels.

It does not automatically hide manga titles, artwork, account information, reader pages, notifications, or Android controls. Check the whole screenshot before sending it. If you also share a screen-layout file (XML), check that separately for names, identifiers, paths, and links.

Source evaluation's **Copy Diagnostics** uses short error categories instead of raw error messages. If name hiding is off, that text can include source and extension names. Other logs and exported files can reveal more. Read them before sharing; turning on name hiding does not redact file contents.

See [Sharing](feature-guides/sharing.md), [Backups](feature-guides/backups.md), and [File safety](feature-guides/safety.md).

<p align="center"><a href="diagrams/guide-flows/privacy-and-data/before-sharing-a-screenshot-or-file.svg"><img src="diagrams/guide-flows/privacy-and-data/before-sharing-a-screenshot-or-file.svg" width="480" alt="Review screenshots and exported files separately to spot identifying details."></a></p>

<p align="center"><img src="visual-guide/v0.8.24/hide-names-setting.png" width="280" alt="Before sharing a screenshot or file — Check name hiding before taking a screenshot"></p>
<p align="center"><em>v0.8.24 · Check name hiding before taking a screenshot.</em></p>

## Clearing data and undo

OCR text can be cleared for one chapter, one manga, a status group, or the whole index without deleting the downloaded pages. **Action History** can undo only supported changes; it cannot guarantee reversal of an external tracker update or an Android installation.

<p align="center"><a href="diagrams/guide-flows/privacy-and-data/clearing-data-and-undo.svg"><img src="diagrams/guide-flows/privacy-and-data/clearing-data-and-undo.svg" width="480" alt="Clear the OCR index to remove recognized text. Use Action history to undo supported changes."></a></p>

<p align="center"><img src="visual-guide/v0.9.3-dev/ocr-actions.png" width="280" alt="Clearing data and undo — Manage the text index separately from downloaded chapters"></p>
<p align="center"><em>v0.9.3 development build · Manage the text index separately from downloaded chapters.</em></p>

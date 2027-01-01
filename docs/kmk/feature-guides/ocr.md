# Search text in downloaded pages

**Search text in downloads** reads text from downloaded pages belonging to manga in your library and saves it for searching on your device. Use it to find a phrase inside a page, not just a manga title. OCR means recognizing text in an image; it can misread words or miss them entirely.

## Where you find it

Open **More > Search text in downloads**. The search field stays above the scrolling results. If you have yet to process any pages, **Make downloads searchable** stays available while you type. Open **Manage searchable text** from the screen's menu to change the page limit, scan again, or clear saved text.

<p align="center"><a href="../diagrams/guide-flows/ocr/where-you-find-it.svg"><img src="../diagrams/guide-flows/ocr/where-you-find-it.svg" width="480" alt="Open Search text in downloads from More to search or manage the index."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/more-tools.png" width="280" alt="Where you find it — Open Search text in downloads from More"></p>
<p align="center"><em>v0.9.3 development build · Open Search text in downloads from More.</em></p>

## What Search text in downloads is for

First process your downloads, then enter the words you want to find. Processing can take time, storage, and battery. The current text reader uses Latin-script recognition, so do not expect reliable results for every language, unusual lettering, or low-quality image.

The all-download action processes downloads and Local source chapter images for manga in your library. Downloads belonging to manga outside the library are not included in the all-download action. This feature does not fetch every remote chapter or upload your page images for recognition. A page with no recognized text cannot provide a search match, even if the image contains words you can see.

<p align="center"><a href="../diagrams/guide-flows/ocr/what-search-text-in-downloads-is-for.svg"><img src="../diagrams/guide-flows/ocr/what-search-text-in-downloads-is-for.svg" width="273" alt="The app recognizes text locally and searches the words saved from downloaded and local pages."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/ocr-home.png" width="280" alt="What Search text in downloads is for — Start with Make downloads searchable"></p>
<p align="center"><em>v0.9.3 development build · Start with Make downloads searchable.</em></p>

## Choose how much to process

Indexing means reading the page images and saving their recognized text for search. Choose the action you need:

- **Make all downloads searchable** processes missing pages and retries empty or failed results. It skips unchanged pages with usable text saved by the current recognition version.
- **Read all pages again** also processes pages that already have saved text, within your chosen page limit.

Both actions ask for confirmation before starting.

Choose **Unlimited**, 50, 100, 250, or 500 pages. The limit applies to the downloaded pages considered before already-successful pages are skipped, not just new recognition attempts. It is not a per-manga allowance. Repeating a limited run does not necessarily advance to the next set of pages; increase the limit or choose Unlimited to include more downloads. A limited or cancelled run can leave some downloads unprocessed.

<p align="center"><a href="../diagrams/guide-flows/ocr/choose-how-much-to-process.svg"><img src="../diagrams/guide-flows/ocr/choose-how-much-to-process.svg" width="424" alt="Scan missing text or read every page again. Confirm the scan you want."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/ocr-page-limit.png" width="280" alt="Choose how much to process — Limit how many pages to scan"></p>
<p align="center"><em>v0.9.3 development build · Limit how many pages to scan.</em></p>

## Work, cancellation, and results

Processing runs in the background. Cancelling stops further work. If the app could not list the pages in some chapters, it reports those chapters separately from individual pages that failed during recognition. Successfully saved text remains searchable. Check the chapter files and storage access, then run OCR again to retry.

Search puts stronger word matches higher. Changing the query clears the previous results. If a search fails, **Retry** uses the words still in the search box. Finishing an index run or clearing saved text refreshes the current search.

<p align="center"><a href="../diagrams/guide-flows/ocr/work-cancellation-and-results.svg"><img src="../diagrams/guide-flows/ocr/work-cancellation-and-results.svg" width="475" alt="Stopping a scan keeps completed results. After a full scan, review unreadable and failed items."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/ocr-actions.png" width="280" alt="Search page menu with Manage searchable text."></p>
<p align="center"><em>v0.9.3 development build · Open Manage searchable text to scan again after checking the affected downloads.</em></p>

## Before sharing a result

Result cards can show recognized page text, manga and chapter titles, source names, and page numbers. These can reveal what you read. Name hiding can hide supported source labels, but not manga titles or recognized text. Inspect the whole screenshot before sharing it; see [Sharing](sharing.md).

<p align="center"><a href="../diagrams/guide-flows/ocr/before-sharing-a-result.svg"><img src="../diagrams/guide-flows/ocr/before-sharing-a-result.svg" width="437" alt="Review the manga, chapter and visible excerpt before sharing a search result."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/ocr-result.png" width="280" alt="Before sharing a result — Check the title and text excerpt before sharing a result"></p>
<p align="center"><em>v0.9.3 development build · sample data · Check the title and text excerpt before sharing a result.</em></p>

## Entry and indexing

1. Open **More > Search text in downloads**.
2. For a first scan, tap **Pages to read** to set a limit, then choose **Make downloads searchable**. For a short run, choose 50.
3. To scan again, open **Manage searchable text**, set the limit, and choose **Make all downloads searchable** or **Read all pages again**.
4. Read the warning and confirm. Watch the progress on screen or in the notification. Tap **Stop** to end the scan. Text already saved remains searchable.

<p align="center"><a href="../diagrams/guide-flows/ocr/entry-and-indexing.svg"><img src="../diagrams/guide-flows/ocr/entry-and-indexing.svg" width="480" alt="Start the first scan from Make downloads searchable. Later scans are under Manage searchable text."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/ocr-home.png" width="280" alt="First scan screen with Pages to read and Make downloads searchable"></p>
<p align="center"><em>v0.9.3 development build · Set Pages to read before starting your first scan.</em></p>

Leaving the screen does not itself cancel the background run. Android can still stop work; do not assume every download was processed just because you left it running.

## Page processing

Only recognized text can supply a search match. An empty or failed result does not prove the page has no words. Inspect its image and consider the recognition limits before retrying a large run.

<p align="center"><a href="../diagrams/guide-flows/ocr/page-processing.svg"><img src="../diagrams/guide-flows/ocr/page-processing.svg" width="480" alt="Readable pages supply searchable text. Inspect empty or failed pages before retrying."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/ocr-page-limit.png" width="280" alt="Choose how many pages can be processed in a scan."></p>
<p align="center"><em>v0.9.3 development build · Choose how many pages can be processed in a scan.</em></p>

## Search and navigation

<p align="center"><img src="../visual-guide/v0.9.3-dev/ocr-result.png" width="280" alt="A matching page with the manga title, chapter, page number and recognized text"></p>
<p align="center"><em>v0.9.3 development build · Sample result. Tap the card to open the matching page.</em></p>

<p align="center"><a href="../diagrams/ocr/search-result.svg"><img src="../diagrams/ocr/search-result.svg" width="420" alt="Search recognized words, select a result and open its saved page. If it is no longer available, check your downloads and process them again."></a></p>

*Behavior diagram · Opening a saved page in the v0.9.2 candidate.*

When you select a result, the screen shows that it is checking the saved page before opening the reader. If the page was moved, replaced, or removed, check the chapter files and process them again. A result saved without file details can also require reprocessing. To clear old matches without opening the page, use the result’s three-dot menu (**More actions**) and choose **Clear searchable text for this chapter** or **Clear searchable text for this manga**. The selected chapter opens from local storage. Moving to another chapter uses the reader's usual loading behavior. Reading can update your progress.

## Privacy and cleanup

The search index is the saved text, not the downloaded page images. You can clear:

- One chapter or manga from an OCR result's menu.
- Empty or failed entries in **Manage searchable text**.
- Entries made by an older OCR version, when that option appears in **Manage searchable text**.
- All recognized text with **Clear searchable text** in **Manage searchable text**.

These actions do not delete your downloaded pages. You can recognize the text again later.

Removing a manga from your library does not automatically clear its saved OCR text. Use the chapter or manga cleanup action when you want to remove it. **Clean up non-library manga** also removes OCR entries for the non-library manga it deletes (it keeps rated, grouped and tracked manga), and restoring library entries cleans up OCR entries that no longer match a manga or chapter. Neither action deletes the downloaded page files through OCR cleanup.

Recognized text stays on the device and is excluded from Komikku FC backup and sync. The recognition SDK can still send technical usage information; see [Privacy and data](../privacy-and-data.md#ocr-and-google-ml-kit).

<p align="center"><a href="../diagrams/guide-flows/ocr/privacy-and-cleanup.svg"><img src="../diagrams/guide-flows/ocr/privacy-and-cleanup.svg" width="441" alt="Clear recognized text for one result or in bulk. Page images stay on the device."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/ocr-actions.png" width="280" alt="Screen menu with Manage searchable text"></p>
<p align="center"><em>v0.9.3 development build · Open the three-dot menu to find the scan and cleanup controls.</em></p>

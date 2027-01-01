# Downloads

Download chapters to read without a connection. Use the queue to manage pending chapters, choose a translation team when a manga has several, or free up space after reading.

## Open the download queue from History

Tap the download icon at the top of **History** to open the queue. While a chapter downloads, tap its progress card or swipe it up. You can also press and hold **History** or **Updates** in the navigation bar or side rail.

Queued chapters show the manga cover when it’s available. You can also open the queue from a download notification or **More > Download queue**.

Drag a chapter or source to reorder it. Use a source’s menu to retry its failed chapters or cancel its queued chapters. Swipe a chapter to bring up a cancellation prompt. Finished downloads stay on your device.

<p align="center"><a href="../diagrams/guide-flows/downloads/open-the-download-queue-from-history.svg"><img src="../diagrams/guide-flows/downloads/open-the-download-queue-from-history.svg" width="384" alt="Tap the download card in History or Updates, or open the queue from More."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/more.png" width="300" alt="Open the download queue from More — The same queue is available in More, with the number of chapters left"></p>
<p align="center"><em>v0.9.3 development build · The same queue is available in More, with the number of chapters left.</em></p>

## One copy of each chapter

Some series list the same chapter several times, once for each scanlator (the group that translated it). **Download next** and **Download unread**, on a manga screen and from a library selection, take each chapter number once when a series has several scanlators:

- The app prefers the scanlator you read most recently. If there is no reading history, it prefers the scanlator with the most chapters marked read. When no preferred copy is eligible, it chooses the first eligible copy.
- A chapter number already read, downloaded or queued in any scanlator's list is skipped.
- Eligible chapters without a recognized number are kept.

Turn **Settings > Downloads > Download one copy of each chapter** off to let eligible copies from multiple scanlators enter the queue. The switch applies to **Download next** and **Download unread**. Bookmark downloads, explicit chapter selections, and bulk downloads for merged Library entries use their own rules.

<p align="center"><a href="../diagrams/guide-flows/downloads/one-copy-of-each-chapter.svg"><img src="../diagrams/guide-flows/downloads/one-copy-of-each-chapter.svg" width="433" alt="Skip chapters already read, saved or queued. For the rest, queue one translation per chapter."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/downloads.png" width="280" alt="One copy of each chapter — Turn on Download one copy of each chapter to avoid duplicate translations"></p>
<p align="center"><em>v0.9.3 development build · Turn on Download one copy of each chapter to avoid duplicate translations.</em></p>

## Download ahead

In **Settings > Downloads > Download ahead**, choose how many unread chapters to queue with **Auto download while reading**. The check starts once you pass about a quarter of a downloaded chapter, and requires the next chapter to be downloaded too.

<p align="center"><a href="../diagrams/guide-flows/downloads/download-ahead.svg"><img src="../diagrams/guide-flows/downloads/download-ahead.svg" width="374" alt="While reading a download, the next chapter must already be downloaded before more are queued."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/download-ahead.png" width="280" alt="Download ahead — Choose how many unread chapters to save ahead"></p>
<p align="center"><em>v0.9.3 development build · Choose how many unread chapters to save ahead.</em></p>

### Preload while reading online

Choose an amount in **Auto download while reading**, then turn on **Preload while reading online**. After you read past about a quarter of a chapter in a library title, the app can save upcoming chapters if there is a next chapter. The app queues its temporary downloads for removal once read, subject to your download protections. Downloads you start yourself follow the usual delete settings.

<p align="center"><a href="../diagrams/guide-flows/downloads/preload-while-reading-online.svg"><img src="../diagrams/guide-flows/downloads/preload-while-reading-online.svg" width="300" alt="Enable online preloading and choose how many upcoming chapters to save temporarily."></a></p>

<p align="center"><img src="../visual-guide/v0.9.1/preload-while-reading.png" width="280" alt="Preload while reading online — Preload upcoming chapters while reading online"></p>
<p align="center"><em>v0.9.1 · Preload upcoming chapters while reading online.</em></p>

## Recheck downloaded chapters

The app keeps a list of your downloaded chapters, so it doesn’t have to search the download folder each time. With automatic checks on, the app checks the download folder after launch and checks each manga’s folder when you open it.

**Settings > Downloads > How often to check for downloaded chapters** controls how often the app checks the whole folder while it stays open. Choose **Manual** to skip scheduled checks and checks when you open a manga. Pull down to refresh a manga and check its folder. If the saved list is missing, the app rebuilds it once, even in Manual mode.

If the download badges still look wrong, use **Settings > Advanced > Reindex downloads** to check everything now. It doesn’t delete any chapters.

<p align="center"><a href="../diagrams/guide-flows/downloads/recheck-downloaded-chapters.svg"><img src="../diagrams/guide-flows/downloads/recheck-downloaded-chapters.svg" width="480" alt="After moving files outside the app, wait for a check or use Reindex downloads."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/download-interval.png" width="280" alt="Recheck downloaded chapters — Choose when to check for files added or removed outside the app"></p>
<p align="center"><em>v0.9.3 development build · Choose when to check for files added or removed outside the app.</em></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/reindex-downloads.png" width="280" alt="Advanced settings with Reindex downloads under Data."></p>
<p align="center"><em>v0.9.3 development build · Tap Reindex downloads to check for files now.</em></p>

## Download from one scanlator

When a manga has chapters from more than one scanlator, its download menu has **From one scanlator…**.

1. Choose **Unread** or **All**.
2. Choose a scanlator. The one you read is listed first and marked; the others follow by how many chapters they have left, with the chapter range. When the list is longer than the dialog, the dialog says how many more are below.
3. Optionally tick **Use only *name* for this manga**. This sets the manga's scanlator filter, so the chapter list shows only that scanlator.
4. The line above the buttons says what the button will do, for example that it downloads 27 chapters and shows only that scanlator. Choose the button.

If some chapters cannot enter the queue, the dialog keeps your choices and shows what happened. Tap **Retry** to try queuing the remaining chapters. If you chose **Use only**, your saved scanlator filter changes once the request succeeds.

After **Use only**, **From one scanlator…** is still offered, and the dialog says which scanlator the manga shows. Choose another scanlator to switch, or untick the box and choose **Show all scanlators** to show every scanlator again.

<p align="center"><a href="../diagrams/guide-flows/downloads/download-from-one-scanlator.svg"><img src="../diagrams/guide-flows/downloads/download-from-one-scanlator.svg" width="480" alt="Pick a translation team and chapters. Show all scanlators clears the filter."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/choose-scanlator.png" width="280" alt="Download from one scanlator — Choose a team and check how many chapters will download"></p>
<p align="center"><em>v0.9.3 development build · sample data · Choose a team and check how many chapters will download.</em></p>

## When a download fails

The queue message counts the chapters added. For example, **Queued 2 of 3 chapters** means only two entered the queue. If none enter, the message explains whether the source is unavailable, the chapters are already present, or there are no eligible chapters.

If a chapter fails after it was queued, open **Download queue** to find it. The error notification gives the reason when available, such as the site’s HTTP status, a timeout, no connection, or no pages found.

Downloads do not start when the app cannot open your download folder, which can happen after restoring a backup on another device or reinstalling. The notice opens **Settings > Data and storage** with **Storage location** highlighted; choose the folder again there.

Pages are saved in the app's own storage while a chapter downloads, and the finished chapter is then copied into your download folder. An interrupted chapter can reuse pages in app storage while it remains queued.

If Android stops the app during the final copy, a temporary file or folder can remain in your download folder and take up space.

<p align="center"><a href="../diagrams/guide-flows/downloads/when-a-download-fails.svg"><img src="../diagrams/guide-flows/downloads/when-a-download-fails.svg" width="480" alt="Check storage access, retry a failed transfer or reindex a saved file that is missing from the list."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/storage-top.png" width="280" alt="Data and storage shows Storage location near the top."></p>
<p align="center"><em>v0.9.3 development build · Use Storage location to reselect a folder the app can no longer open.</em></p>

## Sources that share a download folder

When two sources use the same folder name, Komikku FC saves new downloads separately for each source. Older shared folders stay in place. If the storage folder is temporarily unavailable, your download badges keep showing the last known state.

On a manga's chapter list, turning on the **Downloaded** filter also checks its older shared folders. Matching chapters appear as the check finishes. If two sources could own the same file, the chapter stays hidden from this view and the file stays on disk.

<p align="center"><a href="../diagrams/guide-flows/downloads/sources-that-share-a-download-folder.svg"><img src="../diagrams/guide-flows/downloads/sources-that-share-a-download-folder.svg" width="431" alt="If an older shared folder has no clear source, the file stays on disk."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/storage-top.png" width="280" alt="Sources that share a download folder — Check the storage location before moving any download folders"></p>
<p align="center"><em>v0.9.3 development build · Check the storage location before moving any download folders.</em></p>

## Removing chapters after reading

**Settings > Downloads > Delete downloads after reading** chooses which chapter is removed when you finish one. **Last read chapter** removes the chapter you just finished once you move on to the next chapter or leave the reader. If the file is still in use, the app queues it for another attempt. **Second to last read chapter** removes the chapter before it. **Excluded categories** keeps downloads in the categories you choose. Turn off **Allow deleting bookmarked chapters** to keep bookmarks downloaded. **Delete downloads when you mark chapters as read** is a separate switch. It removes a downloaded chapter when you mark it read yourself, for example from the chapter list.

To delete older downloads for one manga, hold a chapter, tap the **Select read** icon at the top, then tap **Delete**. Use the **Select unread** icon to select unread chapters for download. Both actions follow the chapter filters.

<p align="center"><a href="../diagrams/guide-flows/downloads/removing-chapters-after-reading.svg"><img src="../diagrams/guide-flows/downloads/removing-chapters-after-reading.svg" width="480" alt="The delete setting determines which read chapter to remove. Bookmark and category protections still apply."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/delete-after-reading.png" width="280" alt="Removing chapters after reading — Choose when to delete read chapters and which chapters to protect"></p>
<p align="center"><em>v0.9.3 development build · Choose when to delete read chapters and which chapters to protect.</em></p>

## Free up space

Go to **Settings > Data and storage > Storage cleanup**. Choose what to remove.

| What takes up space | What to use |
| --- | --- |
| Chapters you downloaded for manga you no longer keep in your library | **Delete downloads outside library** |
| Temporary pages from reading online | Clear the chapter cache |
| Small images used to preview pages | Clear the page preview cache |

Clearing either cache asks for confirmation. Your downloaded chapters stay on the device.

In v0.9.7, go to **Settings > Data and storage > Space used by downloads** to see which manga take the most space. Select a manga to review how much space you can free. Queued chapters and files the app can’t identify stay in place. If your storage provider keeps chapters as separate page files, open the manga to manage those chapters individually.

<p align="center"><img src="../visual-guide/v0.9.7/data-storage.png" width="440" alt="Tablet view of Data and storage with Space used by downloads under Storage cleanup"></p>
<p align="center"><em>Tap Space used by downloads to check individual manga.</em></p>

<p align="center"><a href="../diagrams/guide-flows/downloads/free-up-space.svg"><img src="../diagrams/guide-flows/downloads/free-up-space.svg" width="480" alt="Data and storage offers cleanup for downloads outside your library, reader pages and previews."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3/storage-cleanup.png" width="300" alt="Data and storage settings with separate options for downloads, chapter pages and previews"></p>
<p align="center"><em>v0.9.3 · Choose the files you want to remove in Storage cleanup.</em></p>

In **History**, tap the download icon, then **Clean up**. Choose **Read chapters** or **Manga outside your library** and tap **Delete**.

<p align="center"><img src="../visual-guide/v0.9.5/cleanup.png" width="280" alt="Choose read chapters or manga outside your library"></p>
<p align="center"><em>v0.9.5 development build · Choose read chapters or manga outside your library.</em></p>

**Settings > Data and storage > Storage cleanup** also has **Delete downloads outside library**. Check the count and confirm before cleanup starts. Deleted chapters can only be downloaded again if the source still has them.

The count can be lower than the number of files in the folder. Cleanup skips queued manga and downloads it can’t identify, including chapters whose saved address no longer matches the source.

<p align="center"><img src="../visual-guide/v0.9.7/cleanup-confirmation.png" width="280" alt="Delete 1 download confirmation with the number of affected manga and a Cancel button"></p>
<p align="center"><em>v0.9.7 Dev · Check the count before deleting downloads.</em></p>

For more cleanup options, open **Settings > Advanced > Clean up downloaded chapters**.

See [Troubleshooting](troubleshooting.md) when a source keeps failing.

## App size

From v0.9.7, the app leaves out debugging data from its image reader. The download is smaller, and nothing changes in how you use it.

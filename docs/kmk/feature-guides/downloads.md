# Downloads

Download chapters to read without a connection. This guide covers what Komikku FC adds to downloading: one copy of each chapter when a series has several scanlators, downloading from one scanlator, and messages that say why a download failed.

## Open the download queue from History

When chapters are queued, **History** and **Updates** show a card with the manga cover and download status. Tap the card or swipe it up to open the queue. You can also press and hold **History** or **Updates** in the navigation bar or side rail. Close the sheet to return to the same page.

Queued chapters show the manga cover when it’s available. You can also open the queue from a download notification or **More > Download queue**.

Drag a chapter or source to reorder it. Use a source’s menu to retry its failed chapters or cancel its queued chapters. Swipe a chapter to bring up a cancellation prompt. Finished downloads stay on your device.

## One copy of each chapter

Some series list the same chapter several times, once for each scanlator (the group that translated it). **Download next** and **Download unread**, on a manga screen and from a library selection, take each chapter number once when a series has several scanlators:

- The app prefers the scanlator you read most recently. If there is no reading history, it prefers the scanlator with the most chapters marked read. When no preferred copy is eligible, it chooses the first eligible copy.
- A chapter number already read, downloaded or queued in any scanlator's list is skipped.
- Eligible chapters without a recognized number are kept.

Turn **Settings > Downloads > Download one copy of each chapter** off to let eligible copies from multiple scanlators enter the queue. The switch applies to **Download next** and **Download unread**. Bookmark downloads, explicit chapter selections, and bulk downloads for merged Library entries use their own rules.

## Download ahead

In **Settings > Downloads > Download ahead**, choose how many unread chapters to queue with **Auto download while reading**. The check starts once you pass about a quarter of a downloaded chapter, and requires the next chapter to be downloaded too.

### Preload while reading online

Turn on **Preload while reading online** to save upcoming chapters of manga in your library as you read. The app removes the preloaded chapters after you read them. Downloads you start yourself follow your usual delete settings.

## Recheck downloaded chapters

**Settings > Downloads > How often to check for downloaded chapters** controls when the app can rescan chapter files on this device. When the interval has elapsed, the app can rescan the next time it needs an updated download index. Choose **Manual** to skip interval-based scans. If you moved files yourself and the download badges still look wrong, use **Settings > Advanced > Reindex downloads** to rescan now.

## Download from one scanlator

When a manga has chapters from more than one scanlator, its download menu has **From one scanlator…**.

1. Choose **Unread** or **All**.
2. Choose a scanlator. The one you read is listed first and marked; the others follow by how many chapters they have left, with the chapter range. When the list is longer than the dialog, the dialog says how many more are below.
3. Optionally tick **Use only *name* for this manga**. This sets the manga's scanlator filter, so the chapter list shows only that scanlator.
4. The line above the buttons says what the button will do, for example that it downloads 27 chapters and shows only that scanlator. Choose the button.

If some chapters cannot enter the queue, the dialog keeps your choices and shows what happened. Tap **Retry** to try queuing the remaining chapters. If you chose **Use only**, your saved scanlator filter changes once the request succeeds.

After **Use only**, **From one scanlator…** is still offered, and the dialog says which scanlator the manga shows. Choose another scanlator to switch, or untick the box and choose **Show all scanlators** to show every scanlator again.

## When a download fails

The queue message counts the chapters added. For example, **Queued 2 of 3 chapters** means only two entered the queue. If none enter, the message explains whether the source is unavailable, the chapters are already present, or there are no eligible chapters.

If a chapter fails after it was queued, open **Downloads** to find it. The error notification gives the reason when available, such as the site’s HTTP status, a timeout, no connection, or no pages found.

Downloads do not start when the app cannot open your download folder, which can happen after restoring a backup on another device or reinstalling. The notice opens **Settings > Data and storage** with **Storage location** highlighted; choose the folder again there.

Pages are saved in the app's own storage while a chapter downloads, and the finished chapter is then copied into your download folder. An interrupted chapter can reuse pages in app storage while it remains queued.

If Android stops the app during the final copy, a temporary file or folder can remain in your download folder and take up space.

## Sources that share a download folder

When two sources use the same folder name, Komikku FC saves new downloads separately for each source. Older shared folders stay in place. While sources reload or Android cannot provide the download folder, the app keeps its last known list of downloads.

On a manga's chapter list, turning on the **Downloaded** filter also checks its older shared folders. Matching chapters appear as the check finishes. If two sources could own the same file, the chapter stays hidden from this view and the file stays on disk.

## Removing chapters after reading

**Settings > Downloads > After reading automatically delete** chooses which chapter is removed when you finish one. **Last read chapter** removes the chapter you just finished when you leave the reader. **Second to last read chapter** removes the chapter before it. **Exclude categories** keeps downloads in the categories you choose. Turn off **Allow deleting bookmarked chapters** to keep bookmarks downloaded. **After manually marked as read** is a separate switch. It removes a downloaded chapter when you mark it read yourself, for example from the chapter list.

To delete older downloads for one manga, hold a chapter, tap the **Select read** icon at the top, then tap **Delete**. Use the **Select unread** icon to select unread chapters for download. Both actions follow the chapter filters.

Open **Download queue > More > Clean downloads outside library** to free space. Review the number of manga and tap **Delete**. You can leave while the app clears the files. The cleanup keeps your reading progress and tracking and skips manga with downloads in the queue.

For more cleanup options, open **Settings > Advanced > Clean up downloaded chapters**.

See [Troubleshooting](troubleshooting.md) when a source keeps failing.

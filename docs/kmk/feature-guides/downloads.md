# Downloads

Download chapters to read without a connection. Use the queue to manage pending chapters, choose a translation team when a manga has several, or free up space after reading.

## Open the download queue from History

When chapters are queued, **History** and **Updates** show a card with the manga cover and download status. Tap the card or swipe it up to open the queue. You can also press and hold **History** or **Updates** in the navigation bar or side rail. Close the sheet to return to the same page.

Queued chapters show the manga cover when it’s available. You can also open the queue from a download notification or **More > Download queue**.

Drag a chapter or source to reorder it. Use a source’s menu to retry its failed chapters or cancel its queued chapters. Swipe a chapter to bring up a cancellation prompt. Finished downloads stay on your device.

```mermaid
flowchart TB
  H["History or Updates"] --> C["Tap the download card"]
  M["More"] --> Q["Download queue"]
  C --> Q
  Q --> A["Reorder, retry or cancel queued chapters"]
```

<p align="center"><img src="../visual-guide/v0.9.3-dev/more.png" width="300" alt="Open the download queue from More — The same queue is available in More, with the number of chapters left"></p>
<p align="center"><em>v0.9.3 development build · The same queue is available in More, with the number of chapters left.</em></p>

## One copy of each chapter

Some series list the same chapter several times, once for each scanlator (the group that translated it). **Download next** and **Download unread**, on a manga screen and from a library selection, take each chapter number once when a series has several scanlators:

- The app prefers the scanlator you read most recently. If there is no reading history, it prefers the scanlator with the most chapters marked read. When no preferred copy is eligible, it chooses the first eligible copy.
- A chapter number already read, downloaded or queued in any scanlator's list is skipped.
- Eligible chapters without a recognized number are kept.

Turn **Settings > Downloads > Download one copy of each chapter** off to let eligible copies from multiple scanlators enter the queue. The switch applies to **Download next** and **Download unread**. Bookmark downloads, explicit chapter selections, and bulk downloads for merged Library entries use their own rules.

```mermaid
flowchart TB
  S["Download next or Download unread"] --> D{"Chapter number already read, saved or queued?"}
  D -->|Yes| K["Skip this number"]
  D -->|No| P["Queue one copy, preferring the last team you read"]
```

<p align="center"><img src="../visual-guide/v0.9.3-dev/downloads.png" width="280" alt="One copy of each chapter — Turn on Download one copy of each chapter to avoid duplicate translations"></p>
<p align="center"><em>v0.9.3 development build · Turn on Download one copy of each chapter to avoid duplicate translations.</em></p>

## Download ahead

In **Settings > Downloads > Download ahead**, choose how many unread chapters to queue with **Auto download while reading**. The check starts once you pass about a quarter of a downloaded chapter, and requires the next chapter to be downloaded too.

```mermaid
flowchart TB
  R["Read a downloaded chapter"] --> P["Pass about a quarter of the chapter"]
  P --> D{"Next chapter already downloaded?"}
  D -->|Yes| N["Queue more unread chapters"]
  D -->|No| W["Continue reading"]
```

<p align="center"><img src="../visual-guide/v0.9.3-dev/download-ahead.png" width="280" alt="Download ahead — Choose how many unread chapters to save ahead"></p>
<p align="center"><em>v0.9.3 development build · Choose how many unread chapters to save ahead.</em></p>

### Preload while reading online

Choose an amount in **Auto download while reading**, then turn on **Preload while reading online**. After you read past about a quarter of a chapter in a library title, the app can save upcoming chapters if there is a next chapter. The app queues its temporary downloads for removal once read, subject to your download protections. Downloads you start yourself follow the usual delete settings.

```mermaid
flowchart TB
  S["Choose a download-ahead amount and enable online preload"]
  S --> R["Read past a quarter of a chapter in a library title"]
  R --> N{"Next chapter available?"}
  N -->|Yes| P["Preload upcoming chapters"]
  N -->|No| K["Keep reading"]
  P --> D["Queue temporary copies for removal after reading"]
```

<p align="center"><img src="../visual-guide/v0.9.1/preload-while-reading.png" width="280" alt="Preload while reading online — Preload upcoming chapters while reading online"></p>
<p align="center"><em>v0.9.1 · Preload upcoming chapters while reading online.</em></p>

## Recheck downloaded chapters

**Settings > Downloads > How often to check for downloaded chapters** controls when the app can rescan chapter files on this device. When the interval has elapsed, the app can check the files the next time it needs to update the download list. Choose **Manual** to skip interval-based scans. If you moved files yourself and the download badges still look wrong, use **Settings > Advanced > Reindex downloads** to rescan now.

```mermaid
flowchart TB
  C["You copy, move or delete files outside the app"] --> B["Download badges look out of date"]
  B --> W["Wait for the app’s next download check"]
  B --> I["Use Reindex downloads to update now"]
```

<p align="center"><img src="../visual-guide/v0.9.3-dev/download-interval.png" width="280" alt="Recheck downloaded chapters — Choose when to check for files added or removed outside the app"></p>
<p align="center"><em>v0.9.3 development build · Choose when to check for files added or removed outside the app.</em></p>

## Download from one scanlator

When a manga has chapters from more than one scanlator, its download menu has **From one scanlator…**.

1. Choose **Unread** or **All**.
2. Choose a scanlator. The one you read is listed first and marked; the others follow by how many chapters they have left, with the chapter range. When the list is longer than the dialog, the dialog says how many more are below.
3. Optionally tick **Use only *name* for this manga**. This sets the manga's scanlator filter, so the chapter list shows only that scanlator.
4. The line above the buttons says what the button will do, for example that it downloads 27 chapters and shows only that scanlator. Choose the button.

If some chapters cannot enter the queue, the dialog keeps your choices and shows what happened. Tap **Retry** to try queuing the remaining chapters. If you chose **Use only**, your saved scanlator filter changes once the request succeeds.

After **Use only**, **From one scanlator…** is still offered, and the dialog says which scanlator the manga shows. Choose another scanlator to switch, or untick the box and choose **Show all scanlators** to show every scanlator again.

```mermaid
flowchart TB
  M["Open From one scanlator"]
  M --> S["Choose a team and which chapters to queue"]
  S --> Q{"Did the request succeed?"}
  Q -->|No| R["Retry remaining chapters"]
  Q -->|Yes| A["Apply Use only if selected"]
  M --> F["Show all scanlators clears an existing filter"]
```

<p align="center"><img src="../visual-guide/v0.9.3-dev/choose-scanlator.png" width="280" alt="Download from one scanlator — Choose a team and check how many chapters will download"></p>
<p align="center"><em>v0.9.3 development build · sample data · Choose a team and check how many chapters will download.</em></p>

## When a download fails

The queue message counts the chapters added. For example, **Queued 2 of 3 chapters** means only two entered the queue. If none enter, the message explains whether the source is unavailable, the chapters are already present, or there are no eligible chapters.

If a chapter fails after it was queued, open **Downloads** to find it. The error notification gives the reason when available, such as the site’s HTTP status, a timeout, no connection, or no pages found.

Downloads do not start when the app cannot open your download folder, which can happen after restoring a backup on another device or reinstalling. The notice opens **Settings > Data and storage** with **Storage location** highlighted; choose the folder again there.

Pages are saved in the app's own storage while a chapter downloads, and the finished chapter is then copied into your download folder. An interrupted chapter can reuse pages in app storage while it remains queued.

If Android stops the app during the final copy, a temporary file or folder can remain in your download folder and take up space.

```mermaid
flowchart TB
  E["A download fails"] --> D{"What does the message say?"}
  D -->|Folder unavailable| S["Choose the storage location again"]
  D -->|Connection or site error| R["Open the queue and retry when available"]
  D -->|Saved file missing from app| I["Reindex downloads"]
```

<p align="center"><img src="../visual-guide/v0.9.3-dev/reindex-downloads.png" width="280" alt="When a download fails — Re-index downloads if a saved chapter is missing from the list"></p>
<p align="center"><em>v0.9.3 development build · Re-index downloads if a saved chapter is missing from the list.</em></p>

## Sources that share a download folder

When two sources use the same folder name, Komikku FC saves new downloads separately for each source. Older shared folders stay in place. If the storage folder is temporarily unavailable, your download badges keep showing the last known state.

On a manga's chapter list, turning on the **Downloaded** filter also checks its older shared folders. Matching chapters appear as the check finishes. If two sources could own the same file, the chapter stays hidden from this view and the file stays on disk.

```mermaid
flowchart TB
  D{"Where is the chapter stored?"}
  D -->|New source folder| N["Use the source that saved it"]
  D -->|Older shared folder| A{"Can the app identify one source?"}
  A -->|Yes| Y["Show the chapter after checking"]
  A -->|No| K["Leave the file on disk"]
```

<p align="center"><img src="../visual-guide/v0.9.3-dev/storage-top.png" width="280" alt="Sources that share a download folder — Check the storage location before moving any download folders"></p>
<p align="center"><em>v0.9.3 development build · Check the storage location before moving any download folders.</em></p>

## Removing chapters after reading

**Settings > Downloads > After reading automatically delete** chooses which chapter is removed when you finish one. **Last read chapter** removes the chapter you just finished when you leave the reader. **Second to last read chapter** removes the chapter before it. **Exclude categories** keeps downloads in the categories you choose. Turn off **Allow deleting bookmarked chapters** to keep bookmarks downloaded. **After manually marked as read** is a separate switch. It removes a downloaded chapter when you mark it read yourself, for example from the chapter list.

To delete older downloads for one manga, hold a chapter, tap the **Select read** icon at the top, then tap **Delete**. Use the **Select unread** icon to select unread chapters for download. Both actions follow the chapter filters.

```mermaid
flowchart TB
  R["Finish a downloaded chapter"] --> D{"After reading automatically delete"}
  D -->|Last chapter| L["Remove the finished download when you leave the reader"]
  D -->|Second to last| P["Remove the previous chapter’s download"]
  D -->|Never| K["Keep the download"]
  L --> S["Category and bookmark exclusions still apply"]
  P --> S
```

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

```mermaid
flowchart TB
  S["Data and storage"] --> C["Storage cleanup"]
  C --> D["Delete downloads outside your library"]
  C --> T["Clear temporary reader pages"]
  C --> P["Clear page previews"]
  D --> R["Review the count when cleanup finishes"]
```

<p align="center"><img src="../visual-guide/v0.9.3/storage-cleanup.png" width="300" alt="Data and storage settings with separate options for downloads, chapter pages and previews"></p>
<p align="center"><em>v0.9.3 · Choose the files you want to remove in Storage cleanup.</em></p>

**Delete downloads outside library** starts immediately. You can also find it in the download queue’s **More** menu. You can leave the screen. A message tells you how many downloads were deleted and how many titles they came from.

Cleanup skips manga in your library or download queue. It also keeps files it can’t identify and folders your storage provider can’t remove safely. It keeps reading progress and tracking. To read a deleted chapter offline again, download it again.

For more cleanup options, open **Settings > Advanced > Clean up downloaded chapters**.

See [Troubleshooting](troubleshooting.md) when a source keeps failing.

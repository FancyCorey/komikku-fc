# Library and chapters

These tools arrive in v0.9.7. Your library looks the same until you use them.

## Sub-categories

A category can sit inside another one, for example **Manhwa** with **Reading** and **Finished** inside it.

1. Open **More > Categories** and tap the pencil beside a category.
2. Under **Main category**, choose the category it belongs in. To move several at once, edit the main category and tap **Move other categories in here**.
3. In your Library, open the main category and tap the arrow to show its sub-categories. Tap one to see only its manga, or **All** to see everything. Tap the arrow again to hide the row.

**Other** holds manga that are in the main category but in none of its sub-categories. Deleting a main category doesn’t delete its sub-categories or manga. The app says what will happen before you confirm.

<p align="center"><img src="../visual-guide/v0.9.7/subcategories.png" width="300" alt="Reading selected under Adventure with two manga in the list"></p>
<p align="center"><em>Tap All to see the whole category again.</em></p>

### Export a category

To save a list, open **Settings > Data and storage > Export > Library list**. Pick the CSV columns and a category. A parent includes its sub-categories. Choose **Uncategorized** for manga outside your categories.

<p align="center"><img src="../visual-guide/v0.9.7/category-export.png" width="300" alt="CSV export dialog with Adventure selected above Reading and Finished"></p>
<p align="center"><em>Choosing Adventure exports both Reading and Finished.</em></p>

## Let a category do more

Tap the pencil beside a category in **More > Categories**. You can set a reading mode for each category. The other choices appear when you use automatic updates or a tracker.

| Setting | What it does |
| --- | --- |
| Reading mode | Opens the manga in this category in that mode. Manga with a reading mode of their own keep it. |
| Check for new chapters | With automatic library updates on, choose how often to check this category. |
| Add manga by reading status | Sign in to a tracker to see this option. Choose a status such as **On hold**. When the status changes, the manga moves with it. |

A sub-category follows its main category’s reading mode and update choice until you give it its own.

<p align="center"><img src="../visual-guide/v0.9.7/edit-category.png" width="300" alt="Edit category with Adventure selected as the main category for Reading"></p>
<p align="center"><em>Reading uses the same reading mode as Adventure until you choose another one.</em></p>

## Find duplicates

In the Library, open the menu and tap **Find duplicates**. The list shows manga that may be the same story from different sources. Tap a cover to check one, then select those that belong together to [group them](local-tracking.md#manage-groups-you-already-have). Nothing is removed from your library.

<p align="center"><img src="../visual-guide/v0.9.7/duplicates.png" width="300" alt="Two editions of Moon Harbor selected in Find duplicates"></p>
<p align="center"><em>Check the editions, then tap Add to groups.</em></p>

## Tidy the chapter list

**Show each chapter once** also keeps a later translation from adding another alert or increasing the Updates badge. Chapter 12.5 still counts separately from chapter 12.

- **Hide a chapter:** press and hold a chapter, then tap **Hide**. To bring it back, open the chapter filter and tap **Hidden chapters**.
- **Show each chapter once:** this option appears in the chapter filter when the app finds copies from different groups. Choose it to see one copy per chapter. The other copies aren’t deleted.

Hidden chapters don’t count as unread. Backups and sync keep both choices.

<p align="center"><img src="../visual-guide/v0.9.7/show-once.png" width="300" alt="Chapter filter with Show each chapter once checked"></p>
<p align="center"><em>Turn this off to see all versions of a chapter again.</em></p>

<p align="center"><img src="../visual-guide/v0.9.7/hidden-chapters.png" width="300" alt="Hidden chapters dialog with Chapter 4 and Show all"></p>
<p align="center"><em>Tap Chapter 4 to put it back in the list.</em></p>

## Read a manga again

Once you’ve read every chapter, open the menu on the manga page and tap **Read again**. The app asks first. It then marks every chapter as unread, also in linked versions, and starts your progress over on linked trackers. Your history and ratings stay. If one tracker fails, the app tells you which trackers already reset. Your chapters stay marked as read. Tap **Retry** to finish. Manga from a server that keeps your progress itself, such as Komga, don’t have this option.

<p align="center"><img src="../visual-guide/v0.9.7/read-again.png" width="300" alt="Start this manga over confirmation for a finished manga"></p>
<p align="center"><em>Check which progress will reset before you tap Read again.</em></p>

## History and sorting

- In **History**, tap the filter icon to show only some categories.
- To sort *The Example* under E, turn on **Ignore “The”, “A” and “An” when sorting by title** in **Settings > Library**.

<p align="center"><img src="../visual-guide/v0.9.7/history-categories.png" width="300" alt="History category filter showing Reading and Finished under Adventure"></p>
<p align="center"><em>Sub-categories follow the main category unless you choose them separately.</em></p>

## Search and saved searches

Try `category:Adventure status:reading`, `tracker:local` or `category:"Plan to read"`. A parent category includes its sub-categories. Add a minus sign to leave out matches, as in `-status:completed`. If you renamed a manga, either title works.

<p align="center"><img src="../visual-guide/v0.9.7/category-search.png" width="300" alt="Library search for category:Reading showing two titles under Adventure"></p>
<p align="center"><em>Reading has two titles. The other sub-category has no matches.</em></p>

### Resume after an interruption

If Android closes Komikku FC in the background, reopen the task from Recents to resume your global search or return to the page you were reading. Incognito reading and previews don’t save a page for later.

### Missing covers

If a source reports a cover is missing or gone, the app checks for a replacement link. It waits 15 minutes before trying another repair for that manga. Custom covers stay in place.

### Search selected sources

If you use source categories, they appear beside **Pinned** and **All** when you search every source. Tap one to search only those sources.

When you browse one source, press and hold a saved search to rename or delete it. Saving a search under a name you already use offers to replace the old one.

package exh.recs

// KMK -->
object KmkRecsReleaseNotes {
    const val VERSION_CODE = 804
    const val VERSION_NAME = "KMK-Recs v0.9.7"
    const val DISPLAY_VERSION_NAME = "Komikku FC v0.9.7"

    /**
     * KMK v0.8.25: the short list shown first on What's new, one line each. The full notes below still say everything. Keep it to
     * the changes most people will notice, in plain words, and update it with each version.
     */
    val HIGHLIGHTS = listOf(
        "Organize your library with sub-categories.",
        "Bookmark single pages and hide chapters you don’t want to see.",
        "See what’s trending, popular and top rated on AniList in For You.",
    )

    /** Projects the retained historical notes into the current public product name. */
    fun displayMarkdown(): String = MARKDOWN.replace("KMK-Recs", "Komikku FC")

    // KMK v0.8.10-fix9: every KMK-Recs entry, including every historical entry back to v0.4.2, now
    // follows the same official Komikku changelog structure -- version heading, one short summary
    // paragraph, "What's Changed" heading, and New/Improved/Fixed sub-headings with bold area-label
    // bullets -- rendered by WhatsNewScreen's existing MarkdownRender (GFMFlavourDescriptor), the
    // same renderer used for the real official upstream changelog preview. Historical entries were
    // previously left in their original flat-bullet format (a v0.8.9/v0.8.10 scope decision); the
    // user later asked for every entry to be converted. The conversion is lossless: every version
    // heading, and every individual bullet's content, was preserved -- only reorganized into
    // categories and reworded where a bullet had a redundant leading label (e.g. "Fix: ...", "New:
    // ...") that is now expressed by its category heading instead. See the v0.8.10-fix9
    // implementation report for the exact conversion approach and verification.
    val MARKDOWN = """
        ## KMK-Recs v0.9.7

        Organize your library with sub-categories, bookmark single pages and see what’s popular on AniList.

        #### What's Changed

        ##### New

        - **Library search:** Search by category, tracker or reading status. A title you renamed still turns up under its original name. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/library.md#search-and-saved-searches)
        - **Tracked manga sync:** Tap **Sync now**, then review your tracked manga. If two devices disagree, choose which changes to keep. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/backups.md#choose-what-to-sync)
        - **Saved For You pages:** Save the manga visible in For You and open the list on another device without replacing its recommendations. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/backups.md#choose-what-to-sync)
        - **CSV export:** Export your whole library, one category with its sub-categories, or only uncategorized manga. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/library.md#sub-categories)
        - **Chapter alerts:** With **Show each chapter once** on, another translation of the same chapter won’t alert you again. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/library.md#tidy-the-chapter-list)
        - **Covers:** When a cover link expires, Komikku FC asks the source for a new one. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/library.md#search-and-saved-searches)
        - **Resume:** When Android closes the app in the background, reopening the task can bring back your page or global search. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/library.md#search-and-saved-searches)
        - **Sub-categories:** Put a category inside another one. Tap the arrow beside the open category to show or hide its sub-categories. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/library.md#sub-categories)
        - **Categories:** A category can have its own reading mode, check for new chapters less often, and fill itself from the reading status on your tracker. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/library.md#let-a-category-do-more)
        - **Find duplicates:** In the Library menu, find manga you saved from more than one source and group them. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/library.md#find-duplicates)
        - **Select manga for a group:** In **New group**, search your library for a title, then tap **Select all** to pick all matching ungrouped manga. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/local-tracking.md#manage-groups-you-already-have)
        - **Bookmarked pages:** Press and hold a page while reading and tap **Bookmark page**. Find it again under **Bookmarked pages** on the manga page. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/reading.md#bookmark-a-page)
        - **Chapter list:** Hide chapters you don’t want to see, or turn on **Show each chapter once** when several groups release the same chapter. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/library.md#tidy-the-chapter-list)
        - **Read again:** Once you’ve read every chapter, you can start a manga over. Your history and ratings stay. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/library.md#read-a-manga-again)
        - **Popular on trackers:** At the end of For You, see what’s trending, popular and top rated on AniList. You can add Kitsu, MangaUpdates, MangaBaka and Shikimori, put the lists between any two sources or hide them. You don’t need an account. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/recommendations.md#popular-on-trackers)
        - **Sequels and prequels:** If a manga is linked to AniList, its page can list the stories that come before and after it. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/recommendations.md#sequels-and-prequels)
        - **MangaBaka library:** Import your list from a file. The app looks for each title in your sources, and you choose what to add. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/backups.md#import-a-mangabaka-library)
        - **Uninstall several extensions:** Press and hold an extension, tap the others, then tap **Uninstall selected**. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/extensions.md#install-and-remove)
        - **Automatic extension updates:** Turn this on in **Settings > Advanced** to install updates when you open the app. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/extensions.md#update-extensions-automatically)
        - **Space used by downloads:** See which manga take the most space and delete their downloads. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/downloads.md#free-up-space)
        - **Save mobile data:** Turn this on to preload at most two pages on a metered connection, such as mobile data. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/reading.md#loading-and-storage)

        ##### Improved

        - **Library and History:** Both open faster when you’ve opened thousands of manga. History can be filtered by category. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/library.md#history-and-sorting)
        - **Title sorting:** In **Settings > Library**, ignore “The”, “A” and “An” when sorting by title. For example, *The Example* appears under E. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/library.md#history-and-sorting)
        - **Search:** Search only the sources in one category. Press and hold a saved search to rename or delete it. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/library.md#search-and-saved-searches)
        - **Switching sources:** The search uses every name a manga has in its group. If the app isn’t sure two versions match, it shows both so you can compare them. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/reading.md#switch-to-another-source)
        - **Extension problems:** When an installed extension doesn’t work, the top of the Extensions list says why. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/extensions.md#if-an-extension-cannot-load)
        - **Tracking sheet:** Your progress comes first, and services you haven’t added share one compact area. Choose **Show first** in a tracker’s menu to move it up. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/local-tracking.md#connect-an-external-tracker)
        - **Sync with your trackers:** Compare the details that differ and choose what to keep. If a change fails, retry just the part that failed. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/local-tracking.md#compare-and-sync-tracking-details)
        - **Earlier tracking values:** Open **Earlier values** in the tracking menu to restore a detail Komikku FC replaced. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/local-tracking.md#restore-an-earlier-tracking-value)
        - **Download cleanup:** **Delete downloads outside library** now shows how many downloads it found and asks before deleting. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/downloads.md#free-up-space)
        - **Site checks:** When a site wants to check you’re human, the message says so and **Open site** takes you there. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/troubleshooting.md)
        - **Smaller download:** The app no longer includes debugging data that you never use. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/downloads.md#app-size)

        ##### Fixed

        - **Tracking dates:** Your original start date is kept when you add a tracker or read a manga again. If a new tracker has no start date, it gets the oldest one the app knows. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/local-tracking.md#connect-an-external-tracker)
        - **Download counts:** Counts of downloaded chapters appear soon after the library opens, and checking your download folder takes much less time. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/downloads.md#recheck-downloaded-chapters)
        - **Orphaned extensions:** Extensions are no longer marked as orphaned when you’re offline or a repository is down. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/extensions.md#if-an-extension-cannot-load)
        - **Reading from Best Version:** After you tap **Read** on another version, use the pin to make it your main version or the heart to save it to your library. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/versions.md#preview-pages)
        - **Keep your place in the reader:** If you swipe back while the next chapter is loading, the reader stays on the page you swiped back to when it finishes loading. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/reading.md#loading-and-storage)
        - **Background data:** When you switch apps, queued chapter checks wait and For You skips extra manga details. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/recommendations.md#where-you-find-it)
        - **Source loading:** A source that makes a second request to the same site no longer gets stuck waiting for the site check. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/troubleshooting.md#a-source-cannot-load)
        - **Sensitive settings:** New backups leave out Discord sign-in details unless you include sensitive settings. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/backups.md#protect-your-backup)
        - **Google Drive:** An interrupted sync no longer blocks the next one. Tap **Sync now** to retry and review any conflicting changes. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/backups.md#google-drive-sync)
        - **Sync across devices:** Turn off sync on older devices until every device is updated to v0.9.7. WebDAV and SyncYomi can bring back a removed page bookmark or re-hide a chapter you unhid. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/backups.md#syncing-across-app-versions)
        - **Notifications:** Tapping a notification opens the page it’s about. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/troubleshooting.md#notifications)
        - **Skip this version:** On the update screen, skip this version to stop reminders for it. Later versions can still be offered. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/troubleshooting.md#skip-an-app-update)

        ## KMK-Recs v0.9.6-fix1

        Review large library removals before syncing and compare chapters across the full width of your phone.

        #### What's Changed

        ##### Improved

        - **Google Drive:** When a device comes back online, sync compares your changes with the last sync it finished. If a sync would remove many titles, you can review the counts before you continue. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/backups.md#google-drive-sync)
        - **Manga pages:** Saved chapters can appear while extensions start. The app prepares cover colors in the background. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/reading.md#what-changes-and-what-stays-familiar)
        - **Downloaded chapters:** Chapters you downloaded or restored no longer stay missing until you use **Reindex downloads**. The app checks your download folder soon after it opens, and checks a manga’s own folder when you open or refresh it. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/downloads.md#recheck-downloaded-chapters)
        - **Best Version:** Chapter comparisons use the full phone width. Pinch once and the zoom stays as you scroll from page to page. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/versions.md#preview-pages)
        - **Use as main:** Tapped the pin by mistake? Tap **Undo** to bring back your previous main source. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/reading.md#switch-to-another-source)
        - **Change main source:** Press and hold a group. Select more groups or tap **Select all**. Tap **Change main source** in the toolbar (two opposing arrows on phones). The dialog shows how many groups will change. One **Undo** reverses the change. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/local-tracking.md#manage-groups-you-already-have)
        - **Repeated sources:** A source that lists the same manga more than once takes one row in its group. Tap the line below it to see the others. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/local-tracking.md#manage-groups-you-already-have)
        - **Scrolling:** For You, your rated lists and Tracked manga keep nearby covers ready as you scroll. In **Your taste**, choose how much recent reading shapes your feed. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/recommendations.md#where-you-find-it)
        - **Hide a manga:** Press and hold a manga in For You and tap **Hide**. Recommendations you see several times without opening can be set aside temporarily. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/recommendations.md#hide-manga-without-rating-it)
        - **Sources that keep failing:** Look for one card at the end of For You. The app checks failed sources again in the background and restores the ones that work. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/recommendations.md#when-a-source-fails)
        - **Automatic tracker linking:** When a search for the full title finds one entry, the app can link it even if the tracker uses another name. If it looks like a remake or another edition, you choose. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/local-tracking.md#connect-an-external-tracker)
        - **Track locally:** **Find group** and **Create a group** now sit beside the group, apart from your external trackers. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/local-tracking.md#track-several-manga-from-for-you)

        ##### Fixed

        - **Comick sign-in:** Sign out and back in without getting stuck on “ComicK needs a reload”. In Comick, allow library changes and tap **Allow access**. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/local-tracking.md#sign-in-to-mangabaka-or-comick)
        - **Sync errors:** Expand the Google Drive notification to see where sync stopped. If another device is syncing, let it finish and tap **Sync now** again. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/backups.md#google-drive-sync)
        - **Recommendations:** Tag suggestions and diagnostics now show when they’re loading. If the check fails, tap **Retry**. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/recommendation-settings.md#your-taste)
        - **For You:** Return from a manga or from settings to the same feed. It updates when you change a rating, group or setting, or when you pull down to refresh. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/recommendations.md#where-you-find-it)
        - **Switching sources:** The reader lists only versions you can open. If a saved version needs an extension you don’t have, a note names it. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/reading.md#switch-to-another-source)
        - **Local tracking:** A linked tracker can now mark a manga Completed locally even when automatic chapter marking is off. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/local-tracking.md#change-automatic-behavior)
        - **Similar manga:** Similar manga now favor distinctive shared themes. Tap a tag to narrow the results. Installed sources try fewer genres if a search comes up empty. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/recommendations.md#more-recommendations-for-a-manga)
        - **Returning to the app:** With a storage folder set, the app is less likely to close shortly after you switch to another app. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/reading.md#what-changes-and-what-stays-familiar)
        - **Source actions:** When an extension finishes loading, the manga page updates its source name and available actions. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/reading.md#what-changes-and-what-stays-familiar)
        - **Taps and Back:** Tapping twice quickly opens a page once. While you’re selecting manga in For You or a rated list, Back clears the selection first. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/recommendations.md#top-picks-selection-and-sharing)

        ## KMK-Recs v0.9.6

        You can now connect MangaBaka and Comick in **Settings > Tracking**. Send changes from local tracking to either account or both. In the reader, switch your main source without leaving the chapter.

        #### What's Changed

        ##### New

        - **MangaBaka and Comick:** Sign in to each service separately. A check mark beside its name shows which accounts are connected. Signing out clears the saved sign-in details on this device and asks MangaBaka to end the session. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/local-tracking.md#sign-in-to-mangabaka-or-comick)
        - **Tracking edits:** Change progress, status, score or dates on a locally tracked manga. Linked accounts receive the changes they support. Clearing a field only clears it locally. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/local-tracking.md#connect-an-external-tracker)
        - **Use as main:** Tap the pin to make the version you’re reading your main source. If the previous version is in your library, choose **Migrate** or **Copy** when you leave the reader. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/reading.md#switch-to-another-source)
        - **Same manga:** If the version is outside your group, confirm that it’s the same manga before switching. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/reading.md#switch-to-another-source)
        - **Settings where you need them:** Tap the gear on the rating prompt, source chooser, end-of-chapter panel or group picker to open the relevant setting. The download menu also links to **Download settings**. Back returns you to where you were. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/reading.md#where-you-find-it)

        ##### Improved

        - **Add to library:** Tap the heart to save another version without changing your main source. Tap the filled heart to undo. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/reading.md#switch-to-another-source)
        - **Settings wording:** Look for **Recommendation settings** in place of For You settings. The descriptions explain what changes when you adjust a setting. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/recommendation-settings.md#how-the-settings-are-organized)
        - **Automatic retry:** After three retries for a temporary failure, For You waits an hour before trying that source again. Reopening the feed keeps the wait. This also fixes a crash during refresh. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/recommendations.md#when-a-source-fails)
        - **Remove read downloads:** With **Last read chapter** selected, the app can remove a finished download as you move on to the next chapter. You no longer have to leave the reader. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/downloads.md#removing-chapters-after-reading)
        - **Google Drive:** If a Google permission step is left unfinished, the app tells you that you’re signed out. Sync also checks for newer changes in Drive before writing. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/backups.md#google-drive-sync)

        ##### Fixed

        - **Group details:** You can still see the sources while a group updates. On tablets, **New group** now has one search box. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/local-tracking.md#manage-groups-you-already-have)
        - **Reader buttons:** Open the controls while a chapter loads. Tapping a link at the end of a chapter no longer turns the page or opens the menu. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/reading.md#page-layout-and-controls)
        - **Local source:** You can browse your local manga folders again without the app closing. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/local-tracking.md#track-a-local-source-folder)
        - **Opening a manga:** The manga page no longer shows just the title on a black screen while it loads. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/troubleshooting.md#preview-or-reader-pages-fail)
        - **Crash reports:** The crash screen now asks you to attach the crash log to your report. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/troubleshooting.md#the-app-closes-or-an-action-stops-partway-through)
        - **Group entries:** When two versions come from the same site, **Manage group** shows their web addresses or labels them Entry 1 and Entry 2. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/local-tracking.md#manage-groups-you-already-have)
        - **Loading the next chapter:** Press **Back** while the next chapter loads to stay on your current page. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/reading.md#moving-between-chapters)
        - **Retry:** After reconnecting, tap **Retry** to load pages that failed while you were offline. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/troubleshooting.md#preview-or-reader-pages-fail)
        - **Undo Dislike:** If a tracker is offline when you undo a Dislike, the app saves the earlier status and restores it later. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/ratings.md#what-action-history-can-restore)
        - **Lower repeated picks:** Only manga cards you scroll into view count as seen. Loading a row won’t push unseen titles down. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/recommendations.md#why-repeated-cards-can-move-lower)
        - **Clean up non-library manga:** Check **Manga to remove** before choosing a source. Cleanup keeps manga you rated, grouped or tracked, including their tracker links. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/troubleshooting.md#free-up-space-without-losing-ratings-or-tracking)

        [All changes since v0.9.5](https://github.com/FancyCorey/komikku-fc/compare/v0.9.5...v0.9.6)

        ## KMK-Recs v0.9.5

        Organize your tracked manga, find later chapters on other sources and manage downloads from History.

        #### What's Changed

        ##### New

        - **Manga groups:** Sort tracked manga, organize groups into categories and search by initials or part of a title. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/local-tracking.md)
        - **Downloads:** Open Downloads from History even with an empty queue. While a chapter downloads, tap its progress card to open the queue. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/downloads.md)
        - **Later chapters:** At the end of a source, check other versions in the group for later chapters. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/reading.md)

        ##### Improved

        - **Best Version:** Scroll through tall pages and switch versions on a phone. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/versions.md)
        - **External tracking:** Tap a tracker in Track locally to review its match. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/local-tracking.md)
        - **Source suggestions:** Check sources from Extensions and see when new ratings make a refresh worthwhile. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/source-evaluation.md)

        ##### Fixed

        - **For You:** The feed stays visible while versions join groups. The group notice closes after 30 seconds. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/recommendations.md)
        - **Download cleanup:** Refreshing a manga applies your automatic deletion setting to downloaded chapters you’ve read. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/downloads.md)
        - **Tall pages:** Downloads split one tall image at a time to use less memory and discard unfinished pieces on retry. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/downloads.md)
        - **Small screens:** Settings tabs wrap long labels when you use larger text. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/recommendation-settings.md)

        [All changes since v0.9.4](https://github.com/FancyCorey/komikku-fc/compare/v0.9.4...v0.9.5)

        ## KMK-Recs v0.9.4

        This update makes For You follow the order you set, improves how manga groups link to trackers, and gives scheduled source checks their own settings page.

        #### What's Changed

        ##### Improved

        - **For You order:** Source rows follow the order shown in For You feed settings. The settings also show how many sources are enabled. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/recommendation-settings.md#for-you-feed)
        - **For You settings:** Manage scheduled checks under Automatic checks. Open the Focus picker from Focus modes, and find Groups and ratings from Tracking. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/recommendation-settings.md#automatic-checks)
        - **Tracker links:** Add here can reuse the group’s confirmed tracker entry. Automatic linking can use one exact title match among unrelated results. If the match is unclear, pick the entry in Trackers. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/local-tracking.md#connect-an-external-tracker)
        - **Manga groups:** Versions you select can join an existing group without dropping its other members. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/local-tracking.md#keep-another-source-caught-up)

        ##### Fixed

        - **Library and reader:** Resume uses the right chapter list for merged manga. Best Version opens the alternate chapter you chose at the page you were comparing. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/reading.md#switch-between-sources)
        - **Ratings and confirmations:** Not interested is available in the Library menu. Clearing a rating in For You asks for confirmation and offers Undo after you clear it. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/ratings.md)
        - **Backups and sync:** Data and storage shows why automatic backups are paused when no folder is set. Restored groups keep their local tracking progress, and a successful restore updates the last sync time. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/backups.md)
        - **Downloads:** A paused download notification opens the queue. When you cancel unfinished downloads from a chapter menu, the app shows what it will remove. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/downloads.md#open-the-download-queue-from-history)
        - **Search and extensions:** Switching between Pinned and All in global search keeps results that already loaded. An extension catalogue that fails to load can be retried, and extension removal is confirmed before it starts. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/extensions.md)
        - **Other reliability fixes:** A source timeout is less likely to interrupt work from other titles. Restarting a download after a connection drops no longer appends a second copy to the partial app update. Clearing saved browser data and resetting all per-series reader settings now ask for confirmation. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/troubleshooting.md)

        [All changes since v0.9.3-fix2](https://github.com/FancyCorey/komikku-fc/compare/v0.9.3-fix2...v0.9.4)

        ## KMK-Recs v0.9.3-fix2

        This update completes the automatic tracker linking fix and makes the tracking panel easier to close on phones.

        #### What's Changed

        ##### Fixed

        - **Automatic tracker linking:** The same matching rules now apply across seven trackers, including AniList and MyAnimeList. If two different titles in a group each find the same single entry, the app can link it. Existing entries keep their progress. If the match is unclear, you choose it. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/local-tracking.md#connect-an-external-tracker)
        - **Tracking panel on phones:** Pull down about halfway and release to close the panel. You can still scroll the tracker list. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/local-tracking.md#close-the-tracking-panel)

        [All changes since v0.9.3-fix1](https://github.com/FancyCorey/komikku-fc/compare/v0.9.3-fix1...v0.9.3-fix2)

        ## KMK-Recs v0.9.3-fix1

        Keep the same tracker entry when another version joins your manga group.

        #### What's Changed

        ##### Fixed

        - **Group tracking:** A manga can join a tracked group automatically in For You or when you open it. You have 12 seconds to undo. With group sharing on, the app then reuses a verified tracker entry for the other versions. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/local-tracking.md#sources-that-share-a-tracker-entry)
        - **MyAnimeList:** If the group has no link, the app checks up to four group titles. The app now checks alternative titles from MyAnimeList too. If more than one entry matches, you choose the right one. New entries can start at the group’s saved chapter. Existing entries keep their online progress. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/local-tracking.md#connect-an-external-tracker)

        ##### Improved

        - **Feature guides:** Each section now includes a screenshot labelled with the app version. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/README.md)

        To choose links yourself, turn off **Settings > Tracking > Link external trackers automatically**. Existing links stay in place.

        [All changes since v0.9.3](https://github.com/FancyCorey/komikku-fc/compare/v0.9.3...v0.9.3-fix1)

        ## KMK-Recs v0.9.3

        Find new manga by tag, compare chapters across sources and link your local reading list to supported trackers.

        #### What's Changed

        ##### New

        - **Manga groups:** Start a group from your library or search other sources. Review the editions before saving. You can start local tracking for new editions without changing existing progress. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/local-tracking.md#manage-groups-you-already-have)
        - **External tracking:** Automatic linking is on by default. When you start tracking a title locally or For You saves a new version to a group you track, the app looks for unique matches on supported trackers you’re signed in to. It skips uncertain matches. A new link can add the manga to your online list and sync progress. Manually grouping manga without starting local tracking won’t create an online entry. Undoing a group change won’t remove an entry already sent. To link manually, turn off **Settings > Tracking > Link external trackers automatically**. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/local-tracking.md#connect-an-external-tracker)
        - **Batch linking:** In **Track locally**, **Link on all trackers** reuses verified group links where possible. **Try again** retries failed links only. If you see **Check link**, check your online list before trying again. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/local-tracking.md#connect-an-external-tracker)
        - **Source ratings:** Rate sources directly in **Extensions**, including ones you haven’t installed. Your ratings stay saved after you uninstall an extension. **Not interested** hides a suggestion. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/recommendations.md#rate-a-source-in-extensions)
        - **Storage cleanup:** In **Data and storage > Storage cleanup**, **Delete downloads outside library** starts immediately. You can leave the screen. The app reports how many downloads it removed and skips queued titles and files it can’t identify. Cache sizes load in the background. Clearing either cache asks for confirmation. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/downloads.md#free-up-space)

        ##### Improved

        - **Best Version:** Open saved versions directly, or use **Group and compare** to save your picks. Check the chapter if several match. Scroll, zoom, jump to a page or switch versions without losing your place. **Full preview** leaves history and progress alone. **Read** starts at the previewed page. You can also copy or migrate a library entry. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/versions.md#preview-pages)
        - **Track locally:** Use **Create a group** to find other versions or **Find group** to join an existing one. **Track on other sources** returns to your selection after saving. Each result counts once. Empty sections stay hidden. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/local-tracking.md#track-several-manga-from-for-you)
        - **Group sharing:** Choosing versions to track or share a rating confirms your selection. Other unconfirmed versions no longer block saving. Groups can merge unless you chose **Keep apart** or **Not the same manga**. Use **Sync group** to retry sharing. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/local-tracking.md#when-you-add-another-source)
        - **Finding manga:** Look under **Locally tracked (no group)** for individual titles. Search and filters work there too. In **Review same manga matches**, compare covers, jump to the first or last page and keep scrolling during a refresh. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/local-tracking.md#review-same-manga-matches)
        - **Focus:** Find manga by the tags you pick, even outside your usual recommendations. Hidden titles and blocked tags stay out. Switch between focused and broader results without clearing your choices. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/recommendations.md#focus-on-what-you-want-now)
        - **Ratings:** **Rate** offers Love, Like, Dislike and Not interested in For You and your rated lists. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/recommendations.md#top-picks-selection-and-sharing)
        - **Source checks:** **Continue next batch** shows progress and updates the remaining count. Tap the notification to return to the check. **Set up installer** opens the settings you need. If an extension stays installed, you can request removal when the check ends. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/source-evaluation.md#start-a-check)
        - **Refresh suggestions:** In **Find new sources**, recheck saved results below **Suggested for you**, even before the reminder appears. Continue a paused batch or start over. **How often** shows when an automatic check is due or says **Waiting to check**. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/source-evaluation.md#refresh-suggestions)
        - **Download queue:** Open the queue from History or Updates. Reorder chapters or sources, retry failures by source or cancel queued chapters. Use **Select read** and **Select unread** in the chapter toolbar. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/downloads.md#open-the-download-queue-from-history)
        - **For You:** Returning reuses saved results. Changing filters checks for new matches. Arrange sources keeps pinned sources in place. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/recommendations.md#how-a-refresh-finds-manga)
        - **Automatic grouping:** The notice clears after you open **See all** or its group. The cover has more space around it. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/recommendations.md#when-for-you-adds-manga-to-your-groups)
        - **Shared lists:** When you import recommendations, saved covers help you identify manga. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/sharing.md#share-a-recommendation-list)

        ##### Fixed

        - **Source retries:** After three failed online retries, For You hides the source and its error until the extension updates. A successful search resets the count. The source is still available in Browse. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/recommendations.md#when-a-source-fails)
        - **Downloaded chapters:** Before deleting a finished chapter, the app checks that it still belongs to the same manga, is still read and isn’t protected by your bookmark settings. New deletion requests stay queued while earlier ones finish. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/downloads.md#removing-chapters-after-reading)
        - **Reading history:** If clearing history fails, you can retry without selecting the entries again. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/reading.md#action-history)
        - **Settings and backups:** Changing a setting no longer rewrites large saved lists. If storage is unavailable, pending changes to those lists can be recovered later. When you include app settings, the backup stops if a saved list can’t be read or updated. For You previews stay on this device. [Guide](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/feature-guides/backups.md#what-komikku-fc-adds-to-a-backup)

        ##### Upstream Komikku updates

        - **Global Search:** Results from a cancelled search no longer appear in the next search. [Commit](https://github.com/FancyCorey/komikku-fc/commit/12892ea7fa296b977514fef851c841b6c5f59bfb)
        - **Source filters:** Global Search does less work when checking pinned and disabled sources. [Commit](https://github.com/FancyCorey/komikku-fc/commit/fe08057440d1cab4e400e3a1919cfbe7bbbd8cbb)
        - **Extension errors:** A failing extension is less likely to crash the app during a search or while you’re reading. [Commit](https://github.com/FancyCorey/komikku-fc/commit/354246c79efd9a9240cac90401db879e4ae564e6)
        - **Long release notes:** What’s New, upcoming changes and update screens scroll more smoothly. [Commit](https://github.com/FancyCorey/komikku-fc/commit/64cfa682570f612c9ca5c0931366b00a54fe95fc)

        [See the screens](https://github.com/FancyCorey/komikku-fc/blob/master/docs/kmk/visual-guide/README.md#komikku-fc-v093) · [All changes since v0.9.2](https://github.com/FancyCorey/komikku-fc/compare/v0.9.2...v0.9.3)

        ## KMK-Recs v0.9.2

        Compare versions from search or the reader, and track several manga from For You.

        #### What's Changed

        ##### New

        - **Compare versions:** Check the same chapter on two sources, switch previews on a phone, or compare side by side on a tablet.
        - **Bulk tracking:** Select several manga in For You and tap Track locally in the bottom bar.

        ##### Improved

        - **Action history:** Tap the clock icon at the top of History.
        - **Clear prompts:** See which history entries, source marks, or other records will be removed before you tap Clear.
        - **Suggested extensions:** Best fit shows Strong fit above Worth trying in Extensions and See all.
        - **For You source order:** With automatic ordering on, fresh matches can move their source up after Refresh. Reset priority restores automatic ordering.

        ## KMK-Recs v0.9.1-fix1

        Fixes for suggested extensions and automatic download deletion.

        #### What's Changed

        ##### Fixed

        - **Suggested extensions:** See all lists each suggested extension once. Dismissed suggestions stay hidden if an install fails. Source check results show more detail when names match.
        - **Delete after reading:** Finished chapter downloads are removed when you leave the reader if you’ve turned on automatic deletion. Your category and bookmark settings also apply when you tap Mark as read on an update notification.

        ## KMK-Recs v0.9.1

        Find and rate sources, save chapters ahead, move manga between sources, and connect Google Drive.

        #### What's Changed

        ##### New

        - **Rate sources:** Love, Like or Dislike a source from its menu in Extensions or Recommendation Settings. Love searches it first, Like gives it more space, and Dislike keeps it out of For You. Suggested extensions also have Not interested.
        - **Arrange sources automatically:** Turn on Arrange automatically to order sources by match quality and reading history. Sources you move stay put.
        - **Preload while reading online:** Under Settings, Downloads, library entries you read online save the next chapters ahead and delete each one after you read it. Chapters you download yourself follow your delete settings.
        - **Dropped when you lose interest:** Dislike or Not interested on an unfinished tracked manga sets it to Dropped in local tracking and your online trackers. Taking the rating back restores the previous status.
        - **Suggested extensions:** Extensions lists up to five extensions you haven't installed that Find new sources rated a Strong fit or Worth trying, under Suggested for you. The Sources menu also opens Recommendation Settings.
        - **Trust extensions together:** With two or more untrusted extensions, tap Review all in Extensions. Check each one, then trust them together at the end of the list.
        - **Arrange Browse:** Long-press any Browse tab to reorder the tabs or hide Feed, For You and Migrate.
        - **More recommendations:** A manga's suggestions page has See more recommendations. Back returns you to the manga.
        - **New group searches your sources:** New group looks for the manga in your other sources, so you can pick several versions at once.

        ##### Improved

        - **Google Drive sign-in:** Connect to Google Drive from Data and storage. Drive sync uses Google Play services.
        - **Migration:** Migration lists any steps that failed. Old downloads stay if their chapters didn’t move.
        - **Share rating with other sources:** Finding versions for a new group is faster. Each source stops searching once it finds the exact title.
        - **Sources that keep failing:** After three failures, a source waits until you refresh For You, search, or retry it.

        ##### Fixed

        - **For You:** An empty page can be pulled to refresh instead of moving to the next tab, and For You checks again when you return after rating manga.
        - **Best Version Copy or Migrate:** The prompt is shorter. Each choice has one line, and it still says when Migrate deletes downloads and that the change can't be undone.

        ## KMK-Recs v0.9.0

        Tracked manga groups and local tracking in plain words, a tidier For You, clearer Recommendation Settings, downloads from one scanlator, clearer download errors, and the latest fixes from Komikku.

        #### What's Changed

        ##### New

        - **Getting started:** New readers learn where manga comes from without leaving the app. Setup ends with Finish and show me how, which opens How to get manga: add an extension store, install an extension, then find manga in Browse. Komikku FC still provides no manga, extensions or stores. An empty library shows a Get started checklist that ticks itself off and can be hidden, and Browse, Extensions and Extension stores explain what to do when nothing is there yet. Open How to get manga again any time from More or from Settings, then Browse.
        - **Tracked manga groups in Library:** A group holds versions of a manga from several sources. It can include manga you haven’t rated or tracked locally. Groups show as a cover grid like the library, or as a list, with filters for Reading, Plan to read, Completed, Love, Like, Dislike and Not interested. Long-press groups to select them and choose Merge; the group with the most sources stays unless you pick another. Each list row shows how many sources it has, its rating, reading status and chapter. Open a group to see its cover, a rating and progress summary, and Open manga. Tap a source's cover or title to open its manga page. Covers from available sources can load as you scroll. Use the three dots on a source to make it the Main source, move it or remove it. The group menu has Share rating and progress again, Merge with another group and Split up group. New group starts one from your library.
        - **Tidy up:** When there is something to review, a card at the top of Tracked manga groups counts library manga that may belong to a group and groups that share a name. **Find matching manga** never offers names whose numbers differ, shows covers, and lists same names and similar names separately.
        - **Groups with the same name:** Compare the Main covers of groups that share a name. Tap **Merge all matching groups** once to start merging: it takes groups with exactly the same name and asks first with the count. Groups marked **Not the same manga** stay separate. Undo restores group membership for the whole selection. Groups that only share another name are merged one at a time. Use Retry if sharing stops.
        - **Track locally finds your groups:** For a manga outside **Local** that is not in a group yet, **Track locally** offers the groups it could join. The group with its name is already chosen, several groups with the name are listed without a choice made, close names come after, and a group holding a title you marked Not the same manga cannot be chosen. Add to group joins it and brings the group's local tracking, with Undo. With no matching group, the manga is tracked on its own. If you choose statuses manually, dismissing the prompt leaves that manga unchanged.
        - **Track locally for several manga:** Select manga in For You, the library or a rated list and choose Track locally in More. Tap Choose a group on a row, or review groups with the same name before choosing. Skip leaves that manga out. When only some sources are ready, the tracking button shows how many. Done takes you back.
        - **Download from one scanlator:** When a manga has chapters from several scanlators, its download menu has From one scanlator. Pick a scanlator, Unread or All, and optionally use only that scanlator for this manga, which sets the scanlator filter. The dialog says what the button will do, and opens again afterwards so you can switch or show every scanlator again.
        - **One copy of each chapter:** Download next and Download unread, on the manga screen and in the library, take each chapter number once when a series has several scanlators: from the scanlator you read most recently, skipping numbers already read, downloaded or queued in any of them. Turn it off under Settings, Downloads, Download one copy of each chapter.
        - **Library exports:** Rotating the screen in the file picker keeps your selection. An empty library explains how to get started. If the list fails to load, tap to retry.
        - **Recommendation bundles:** If several extensions are offered for a missing source, review the choices before installing. If the extension is installed but the source is still unavailable, tap Refresh on that row to check again. Installing a missing source keeps your choices. After an import, you can retry the remaining titles. If a title was added but its categories could not be saved, the summary tells you.

        ##### Improved

        - **Tracking sheet:** Local tracking shows labelled Status, Chapter, Score, Start date and Finish date under Your progress, saved on this device with no account. Manga group and Track it on other sources explain what they do. Sync with your trackers appears only when a tracker is connected.
        - **Track locally:** If a manga joins a group but tracking setup fails, use Retry setup in the Trackers dialog or on that manga’s row when tracking several manga. You can still undo the join from the Trackers dialog.
        - **Group the same manga automatically:** When a manga you open, or one For You finds, has exactly the same title as one of your groups, Komikku adds it to that group. It skips titles shared by several groups and anything you marked Not the same manga or Keep apart. For You shows when automatic grouping can be undone and when there are shared changes left to restore. See all opens the Track locally page with every manga that joined. If one is in the wrong group, tap Already in to move it to another group or remove it from the group, and tap Undo if you change your mind. This also works when you track several manga at once. To turn automatic grouping off, open Recommendation Settings, then Groups and ratings.
        - **Group covers:** A group shows its Main source's cover, or tries another version's cover if that picture is missing or fails to load. In tracked manga groups, a version from a missing source can only show a custom cover or a copy the app already saved. On other screens, the app can still try the saved image address if the image is reachable without the extension.
        - **Move and Merge search:** Move to another group and Merge with another group have a search box, filled in with the first word of the title.
        - **Tracking with saved groups:** Track it on other sources skips unconfirmed versions already in the group when sharing ratings and progress for this action.
        - **Local tracking editors:** Score edits only the score; Start date and Finish date open their date picker directly.
        - **Site checks:** When a site asks for a browser check, Find best version and recommendations say so instead of reporting no network.
        - **Main source comes back:** If a group's Main source is no longer installed, another available version becomes Main if there is one. The original version stays in the group and becomes Main again when its source returns, unless you chose a different Main.
        - **For You:** The toolbar has Focus and Your ratings; Refresh and Recommendation Settings are in the menu, and pulling down also refreshes. Sources that could not load are named on one card with Retry. Retry one failed source or all failed sources, and your cards stay while the others finish. The side panel is gone, rows show the language name, and the For You tab sits right after Sources. Leaving Arrange sources updates the feed when your source choices changed. Clear focus keeps your saved chapter minimum. Repeat history, in Recommendation Settings > For You feed, lists the manga For You has shown, starting with the ones that may appear lower. Clear one manga or all of them, and tap Undo if you change your mind.
        - **Recommendation Settings:** Your taste explains tag preferences and when rated manga are hidden. Source menus say when an action removes a preference or dislike.
        - **Find new sources:** Turn on **Check sources automatically** to test For You searches on eligible installed sources. Check new sources against your taste temporarily installs extensions to sample their manga. Source match tests searches on sources you’ve checked before. Suggested for you lets you choose which extensions to install.
        - **Why this? in For You:** After selecting a card, open More and choose Why this? to see its taste match and what helped place it. Focus keeps the edition that matches your filter. Top Picks still requires a positive match while source rows can show looser results.
        - **More useful source checks:** Results can show new matches, manga you already know, and how much of the sample has tags. Check source tells you whether Popular returned titles, came back empty, or failed to load.
        - **Search text in downloads:** The former OCR Search Downloads uses plain words: Make downloads searchable, Pages to read, Read all pages again and Clear searchable text.
        - **Find best version:** Choose the sources to compare. Use Preview chapter to read without saving progress.
        - **Reading schedule:** Choose Block reading at these times or Only allow reading at these times, then add the times.
        - **Other sources in the reader:** Retry the selected chapter if it fails to open. Back to original source returns to that source. If a chapter can’t be matched, choose it from the list. The linked-source chooser shows how many chapters each version has ahead.
        - **Backups:** Restore offers only sections that contain data. Restore and sync notifications say when they finished with errors. Ratings, tags and manga groups is its own section, also in Choose what to sync.
        - **Source checks:** Run all eligible sources continues through the queue in batches. Update results shows which saved results can be checked again, and is greyed out when there is nothing to update. Find new sources shows progress and lets you stop a check.
        - **Ratings and recent reading:** Reading a manga you love gives its tags a stronger boost than reading one you like. Titles marked Dislike or Not interested and the rest of their group stay out of For You and Top Picks, and add no recent interest.
        - **Reader presets:** Saving with an existing name now asks before replacing settings used by other series.
        - **Reader and local chapters:** Retry fetches a fresh copy of a failed page. In Local, other chapters still appear when one archive cannot be opened.
        - **Clearer settings:** Recommendation Settings names say what each setting does: Lower repeated picks, Minimum length for recent reading, Detail pages per source, Results from extra pages and Skip sources that find nothing. Reset the recheck reminder says that it brings back the suggestion to recheck sources, and Choose the main source automatically says it uses the source you’ve read the most.
        - **Clearer messages:** Messages in For You, source checks, groups, exports and the reader say what went wrong and what to do next. A source that didn’t load in the last refresh says so instead of Error, and Not interested is written the same way everywhere.
        - **Downloads:** The queue tells you how many chapters it added and explains when none qualify. Its headings follow Hide source names and related labels.
        - **Manga details:** Opening a dialog can reuse the sorted chapter list, and looking up queued downloads takes one pass over the queue.
        - **Ratings, tags and manga groups sync:** Turn it on separately on each device. Turning it off keeps existing server copies. Use a file backup to transfer local tracking.
        - **Google Drive:** Data and storage explains when this build cannot sign in or Android cannot open a browser. Delete sync data confirms which Google Drive files are removed.
        - **MangaBaka:** Cancelling browser sign-in keeps your existing account connected.
        - **Calendar:** Changing language updates the first day of the week in the open calendar. The calendar also remembers the month and list you were viewing when Android recreates the screen.
        - **Bulk migration:** If you cancel partway through, titles that finished stay off the retry list.
        - **For You refresh loads less:** The detail-page setting is now one allowance for a source's whole search instead of one per search step, a title whose tags are already known is not opened again, and a source gives its place back while its detail pages load, so a slow source no longer holds up the others. After a refresh only the first cards of each row have their chapter count checked; scrolling can check more cards when data saving is off.
        - **Downloads into a chosen folder:** Pages are saved in the app's own storage first and the finished chapter is then copied into your download folder, instead of looking through that folder for every page. While a chapter is queued, its downloaded pages can be reused. If Android stops the app during the final copy, a temporary file or folder can remain in your download folder.
        - **Download errors say why:** A failed chapter or page says why when it is known: the site's HTTP status, a timeout, no connection, or no pages. A source's own error text is still never shown. Downloads do not start without a usable download folder; the notice opens Data and storage with Storage location highlighted.
        - **Extension stores:** With Hide source names and related labels on, the new messages about extension stores use the same labels as the Extensions screen.

        ##### Fixed

        - **Local folders.** Open **Trackers** on a manga from **Local** and tap **Track locally** to keep that folder's reading status and chapter progress separate. Include **Local tracking** in a file backup to save it.
        - **Local tracking numbers:** Paste a score or chapter number using a period or your decimal separator. Invalid entries stay visible so you can correct them before saving.
        - **Local tracking dates:** The tracker sheet and Details show the same dates. You can set the start and finish to the same day.
        - **AniList:** Removing an older tracking link from your AniList now uses the list entry found for that manga. If a tracker cannot confirm removal, the app tells you to check your list there.
        - **Reading schedule:** Undo in Action History restores whether the schedule was enabled, its mode, and its times together.
        - **Sources with the same download folder:** New downloads stay separate by source. Older shared folders stay in place, so a chapter can be missing from Downloaded if the app can't tell which source its file belongs to.
        - **Search text in downloads:** Reading pages reports unreadable chapters separately from failed pages. Search results check that the saved page is still available on your device before opening it. Use a result’s More actions button to clear saved text for its chapter or manga.
        - **Local archives.** Fixed a buffering error that could mix up part of a page image. Editing Local manga details keeps the other ComicInfo fields and preserves encryption on the metadata archive.
        - **Crash logs.** Sharing from Advanced settings or the crash screen asks before collecting diagnostic information.
        - **Selected extension export.** The app reports how many extensions were saved and tells you if any were skipped. It warns if an export file may be incomplete.
        - **Rated lists:** Empty and error messages have room beside the settings shortcut.
        - **Update message:** The dialog names the version you installed and links to What's new.
        - **Groups:** Track it on other sources no longer stops at conflicts: it tracks the sources it can, leaves sources from another group where they are, skips sources marked Not the same manga, says what it did and returns to the manga. Sources already in the group but never confirmed stay in it without sharing rating or progress. Rated lists keep separate same-name groups apart. Restoring an older membership keeps a newer group choice for that source. Two copies with the same name on one source are numbered, for example Source 2.
        - **Local tracking backups:** Each tracker’s sources and chapter progress are saved together, even if you change a group during backup.
        - **Best Version:** Copy and Migrate show what can change for a manga already in your library. Empty notes on the original manga leave the destination’s notes in place.
        - **Suggestions on a manga page:** Fixed missing related titles for sources that have an enhanced version in Komikku.
        - **Extension updates from the right store:** From Komikku: an update is matched to an installed extension by package name and signing key, so another store can supply a matching update. An update signed by a different key is refused with a message, update rows name the store the update comes from, and a repo that now points to a store signed by another key is reported instead of silently replacing it.
        - **Global search:** From Komikku and Mihon: sources no longer stay loading forever, search no longer leaks threads, and two searches finishing at once no longer lose a result.
        - **Smart update intervals:** From Komikku: a custom smart-update interval can be set and filtered by in every build.
        - **LANraragi:** From Komikku: metadata from newer LANraragi servers parses again.

        ## KMK-Recs v0.8.25

        Linked versions that share their rating and progress and respect Not the same manga, a last chapter that can continue from a linked version, reader presets, and an About page that separates Komikku FC from the original Komikku.

        #### What's Changed

        ##### New

        - **Arrange sources on For You:** Choose Arrange sources in the For You menu to drag your sources into order on the page itself. It shows the same rows as Recommendation Settings, For You feed, so you no longer need to remember source names in settings. Done refreshes For You when the order changed.
        - **Original Komikku release notes:** About now has an Original Komikku section with Komikku's own What's new. It shows one card per release, newest open, loads when you open it, and offers Retry if it cannot load.

        - **Linked versions share everything when you add one:** Adding a version to a group, creating a group, or choosing Track other versions on a manga screen now confirms the versions as the same manga and gives each one the group's tracking entry, its tracker entry and its rating if it has none of its own. That includes the manga you are on. A version you never opened loads its chapter list in the background, so its chapter follows a moment later. Each group card has Share rating and progress for groups you made before.
        - **Group library automatically:** Manage linked manga versions can list the library titles that are not in a group yet next to the group they most likely belong to, found by name and by the other names group members use. Exact matches are pre-checked and nothing is grouped until you choose Group selected.
        - **Reader presets:** The first tab of the reader settings has a Preset row. Save the reader as it is now for a series, switch between presets, update or delete one. A preset applies when the reader opens, your usual settings come back when you leave, and it follows the series to its linked versions.
        - **More like what you loved:** For You can add a few cards from a search for a title you loved and from tags that sit next to your favorites, and a row says when it includes them. It uses up to three extra searches per refresh, is skipped while saving data, and can be turned off under For You feed.
        - **The last chapter shows what linked versions have after it:** At the end of a series the reader checks the versions you confirmed as the same manga for a chapter after the one you finished. One version ahead gives the normal Next row with the chapter and the source, and tapping it reads from that source. Several open Continue reading from, a short list of only those versions with their next and latest chapter, and choosing one reads on without a chapter list. If that chapter is gone by the time you tap it, the reader says so and offers Retry, and it never offers the chapter you just finished as the next one. If nothing is ahead, nothing is linked, or you are saving data, the screen is the same as before. Continuing from another source now starts at the chapter after the one you finished, and never replaces a chapter match you saved.

        ##### Improved

        - **About page:** Links are grouped by project. Komikku FC has What's new, Komikku FC privacy and this app's GitHub page. Original Komikku has its What's new, Help translate, privacy policy, sponsor link, website, Discord and GitHub. The original project's privacy policy is labelled as written for the original app.
        - **What's new:** Komikku FC's history shows each version as its own card. The newest is open and older versions show one line until you open them, so the page no longer builds the whole history at once.
        - **Compare versions from the reader:** The reader's source chooser now has Compare versions. It opens Best Version above the reader; each other version offers Read from this version, and your pick goes back to the reader to choose the chapter. Nothing is migrated and your library is not changed, and Back returns to the reader.
        - **Source evaluation, split by job:** Source evaluation now only tries sources you have not installed. Its installer settings and its reassess buttons, now one Update results button that says what each choice does, moved up to Find new sources. Source match, the check of the sources you already use, is on Your taste. The diagnostics (crashed or blocked sources, loading problems, Copy diagnostics) are on Troubleshooting itself, above a new Reset and clear group whose four actions each say what they do and ask before they run. Two reset buttons that did the same thing are now one.
        - **For You ranking:** A title with many tags no longer outscores a focused one just by matching more of them. Tags found on almost all of your rated titles count slightly less, a tag's weight now levels off smoothly instead of stopping at a hard cap, and a single Dislike on a tag counts for half. On generated data it ranks your loved titles higher. Checked once against a real library, it ranked about the same as before, so no improvement is claimed for real libraries. Rating age decay is built but stays off, because it made no measurable difference there.
        - **Source fit labels:** A source's label also weighs how you reacted to its titles, with small samples pulled toward neutral, and a source whose search results carry no genres now says Cannot judge instead of Weak.
        - **Trackers after a library update:** The tracker of each linked group is refreshed once after a library update when Sync local tracking from trackers is on, so progress made on any version reaches the others without opening them.
        - **Preview from Best Version:** Open in reader from Best Version and Compare versions is now a preview: it leaves no reading history, no read progress and no tracker update.
        - **Automatic source check:** Besides missing and out-of-date results, it now also re-checks the sources you have installed when your ratings have changed a lot or an extension was updated since it was evaluated. It still never installs or removes anything.
        - **Grouping respects Not the same manga:** Adding, moving or merging titles you marked Not the same manga asks first instead of linking them, and Share rating and progress stops for that group until the mismatch is resolved. Removing a title, moving it, Ungroup all and Undo take back the confirmation that grouping made, so the reader no longer offers that version to continue from; confirmations you made yourself are kept. If a title is linked but sharing does not finish, the screen says so and offers Retry.
        - **Separate a version without losing progress:** Removing a version gives it its own local tracker with the saved progress, rating, dates and lists. Moving it separates it from the old group before joining the new one. Undo uses current progress, including reading done since removal. Existing external tracker entries are kept.
        - **Manage linked manga versions:** A group's actions are in its menu and each title's Move and Remove in its own, and Move and Merge into group show a list of groups with covers where the chosen one is marked.
        - **Reader presets apply to the whole series:** Choosing a preset or Usual settings reaches every version confirmed as the same manga, and the row says how many.
        - **What's new and About:** What's new in Komikku FC starts with a few highlights and shows its version once, and About names What's new in Komikku FC and What's new in Komikku apart. Source match, when it has nothing to check, has a button that opens Try sources before installing.
        - **Track other versions and opening a manga touch only that manga:** They used to replay the saved progress of every tracked manga in your library each time. They now update only that manga's own record. A library update and a restore still refresh every group. No speed claim is made until it has been timed on a device.
        - **What you read lately counts for more on For You:** A tag you rated well and also read within your window counts for the larger of its older weight and (half of it plus three times its recent weight). A little recent reading changes nothing and none of it lowers the tag; a lot of it can lift it above an older rating. Blocked and disliked tags are never boosted.
        - **For You loading:** For You now prepares its first results in the background instead of on the main thread, while Browse is still opening.
        - **Sponsorship:** The sponsor button on the More screen now says "Sponsor the original developer". The sponsorship page belongs to the original Komikku developer, not to the maintainer of Komikku FC. The page it opens is unchanged.

        ##### Fixed

        - **Minimum chapter count everywhere it can apply:** For You now checks every displayed title whose chapter count is unknown, not only the first 20, and while saving data it checks the first 20 instead of none. A manga's and a group's Recommendations use and check the same counts. Known short titles stay hidden when you return, and each new count updates the screen as it arrives without waiting for slower sources. The library recommendation search lists titles from sites such as MangaUpdates and AniList, which have no chapter list, so it is not filtered. The Focus panel on For You has a Minimum chapter count row, the same setting as under Your taste.
        - **Focus on small screens:** Saved modes, chapter limits and tags share one scrolling list, so long lists and larger text leave every choice reachable.
        - **Clearer rated lists:** Select, group management and export share the More actions menu, leaving more room for the collection's name. Search and switching collections stay on the toolbar.
        - **Covers survive a dead source:** A rated title with linked versions shows the next version's cover when the shown version's source is down or gone. Fallback uses the displayed cover request, avoiding a separate test load of the same image.
        - **Primary version in Manage linked manga versions:** The primary version is listed first and marked, and Set as primary in a title's menu chooses it.
        - **Track other versions finds your existing group:** Already in your groups lists the groups with this title or another of its names. Add here joins one, and the versions you pick then join it instead of a new group.
        - **Group rating reaches every confirmed version:** Changing a rating on a manga page, with the Group rating button, or from a rated list now also changes confirmed versions that are not in local tracking, and a newly confirmed version gets the group's rating whether or not it is tracked. A version you rated yourself still keeps its own rating when it joins, and unconfirmed versions are never changed.
        - **Browse tabs fit a phone:** With For You, Browse has five tabs, and on a phone Sources and Extensions were cut short. The tab row now scrolls instead, so every name is whole; For You is at the end of the row.
        - **Dropped and On hold stay set:** Copying a chapter from another version no longer changes a status you chose. Before, Dropped went back to Reading the next time a library update ran or you opened another version.
        - **Reading schedule:** The schedule editor you open from the reader now has its own Enable reading schedule switch, the same setting as Settings, Reader. A schedule you set up from a manga is no longer left switched off without saying so. The switch is applied when you tap Save, and Cancel or Back keeps what you had. Adding the first time window while the schedule is off now switches it on, and you can switch it off again before saving.

        ## KMK-Recs v0.8.24

        Updated to the latest Komikku. Recommendations that follow what you read lately, ratings that stay in step across linked versions, and more dependable tracker updates.

        #### What's Changed

        ##### New

        - **Recent-reading recommendations:** For You can learn from what you read recently. The tags of manga you read in the last few days count more than your older ratings, which still contribute. Turn it on or off, choose a window of 1 to 30 days, and set the minimum chapters counted in Recommendation Settings under Your taste. Blocked and disliked tags are never boosted, and titles you rated Dislike or Not interested are ignored.
        - **Group rating for linked versions:** Track Other Versions shows the current rating of the confirmed group, or Not rated, and lets you change it for every locally tracked confirmed version at once using the usual rating choices. A newly confirmed, locally tracked version receives the group's rating when automatic rating sync is on, without overwriting a rating you set yourself.
        - **Use less data on recommendations:** New Automatic, Always and Never choices in Recommendation Settings under Speed and data. When saving data, For You skips the optional extra discovery page and Latest exploration, tries fewer search variations per source, and stops once about half the usual number of rows are ready, so sources further down your list may not be searched. A manga's Recommendations and the library recommendation search look in at most 6 of your sources instead of 20 and fetch fewer details. Automatic saves data on a metered or slow connection. Your filters are unchanged.
        - **Looser matches:** When a source returns manga but none of them match your taste, often because the source tags its manga poorly, For You now shows up to four of them in that source's row, labelled as looser matches, instead of an empty row. Your blocked tags, dislikes and ratings still apply, and Top Picks stays strict. Turn it off in Recommendation Settings under For You feed.
        - **Help for failing sources:** When a source fails on For You, its row now says what probably went wrong and what to try: check your connection, open the site once for a browser check, wait for the site, or update the extension. For a source that keeps failing, Check source tells whether it still works when browsing or is broken altogether, Manage extension opens the extension to update or remove it, and Don't use in For You stops using it for recommendations only. A note also shows when the extension is no longer offered by its repository or has an update.
        - **Automatic source check:** Find new sources can re-check your sources on a schedule you choose: every 7, 14 or 30 days, or any number of days from 1 to 90. It is off until you turn it on, can wait for Wi-Fi and for the battery not to be low, only re-checks sources whose result is missing or out of date, and never installs or removes a source or changes your source order. With Use results on For You on, For You skips a source only when its latest check found no usable picks and recent For You refreshes showed nothing from it either; Troubleshooting lists any skipped source.
        - **Alternate sources in Reader settings:** A new section in Settings, Reader explains how reading from another source works and lets you choose whether to offer it when chapters are missing, when a source has no next chapter, or both. The first time you use it, a short explanation shows what will happen and how to come back.

        ##### Improved

        - **Tracker refresh:** Pulling down to refresh a tracked manga now always uploads your newer reading progress, even with "Sync reading progress from connected trackers" off. That setting still decides whether the tracker's progress marks your chapters as read.
        - **Tracker retries:** Queued progress uploads that the tracker already has are dropped instead of being sent again.
        - **Trackers when opening a manga:** Opening a manga asks your trackers for its progress at most once every 15 minutes, and not at all while you are offline, so going back and forth no longer repeats the requests or shows a tracker error for each tracker when there is no connection. Pull down to refresh to ask right away.
        - **For You source scheduling:** The next source starts as soon as a search slot is free, instead of waiting for a whole group of five sources to finish, and sources still running are cancelled once enough rows are ready.
        - **Best Version:** Confirming a Best Version also applies the confirmed group's rating to the chosen version when that version is locally tracked and automatic rating sync is on.
        - **Recommendation Settings:** Rebuilt to look and work like the rest of Settings, with one entry per major feature: Your taste, For You feed, Focus modes, Find new sources, Source evaluation, Speed and data, Linked versions and ratings (including Best Version), and Troubleshooting. Each row shows its current value, its icon fills in when you open it and stays filled for the page you are on, the tab row that repeated on every page is gone, and Languages now sits with Your taste. Source evaluation, also in the For You menu, shows its results right after the Start button, says why Start is unavailable when it is, and source loading problems are listed under Troubleshooting instead of a permanent warning. Every setting is still there.
        - **Komikku updates:** Includes the latest Komikku changes, among them a new database engine with fixes for "database is locked" errors, cleanup of leftover rows in your database, screen transition and back gesture fixes, and newer libraries. Your library carries over when you update.
        - **Reading timer:** The timer screen is easier to read, with larger text and three clear sections: how long, when to warn you, and what happens when time is up.

        ##### Fixed

        - **Downloads:** One failed image or page list no longer makes the rest of a large download from that source fail. After any ordinary error, such as a timeout or a missing page, Komikku FC used to refuse that source for a minute without trying it, so queued chapters failed one after another and retries could not get through. Reading and downloading are now held back only when the extension itself is broken or incompatible, and a failed image no longer holds back searching.
        - **Hide manga you already know:** Titles remembered from earlier For You refreshes are now checked against what you have since rated, added or read, so a title you liked no longer reappears after Refresh.
        - **Rating linked versions:** Group ratings now save for linked versions you have not opened yet.
        - **Tracker progress on other versions:** When two versions of a manga are tracked on the same tracker entry, reading one, changing it in the tracking sheet, or refreshing it now updates the other's tracker progress straight away. Only the tracker record is shared: no extra tracker requests are made and no chapters are marked on other sources until you open them. With "Track linked versions together" on, linking a tracker entry to one version also links it to the other confirmed versions that do not have one yet.
        - **Local tracking across linked versions:** Versions you confirmed as the same manga through another version (for example A = B and B = C) now share one local-tracking record. Starting local tracking begins at the chapter you read most recently, or further when chapters are marked read beyond anything you read (by hand, from a backup, or from a tracker) on any linked version, and opening or refreshing a manga gathers its already-linked versions, so progress no longer waits for you to open one particular version.
        - **Reading from an alternate source:** Pressing Back in the search opened from the reader returns to the reader instead of your library. The search buttons are now "Search more sources" and "Search another title", the top-bar button says "Return to primary source", and the chapter choice uses "Read this chapter" and "Stay on this source". The end-of-chapter button is now "Continue from another source", with a one-line note that you can come back from the top bar.
        - **Tracker privacy on linked versions:** Making a tracker entry private or public from one version now applies to the other versions that share that entry, so a later change made from another version no longer undoes it.
        - **Minimum chapter count:** The minimum chapter count now also applies to titles you have never opened. After For You has shown its rows, it checks the chapter lists of up to 20 shown titles a few at a time, removes those below your minimum and remembers their counts for two weeks. It does not check when saving data.
        - **Slow sources:** A source that is far slower than the others in the same refresh now ends as an error row with Try again, instead of keeping For You loading until it gives up. The limit follows how long your other sources took, at least 30 seconds and at most 3 minutes, so a slow connection does not cut sources off.
        - **Focus tags:** Focus is easier to scan. Tags that sources number differently, such as Adventure (157) and Adventure 27, are one Adventure tag, and plural spellings such as Monsters join Monster when your sources use both. Tags are now chips in sections: Format, Demographic, and Presentation and access first, then your own tags, then genres grouped by kind (Genres, Story and tropes, Settings and worlds, Characters, Mature and relationships) with the tags in what For You is showing now first, and unrecognized tags folded under More tags. Tap a tag to include it, again to exclude it, and once more to clear it.
        - **Troubleshooting:** The tag-quality list shows its first 20 sources, with Show all for the rest.
        - **Taste reading:** Your taste profile, taste suggestions and Troubleshooting read your rated manga in a few batches instead of one at a time.
        - **Sources that found nothing:** When none of a source's searches found anything, For You now tries that source's Popular page as intended; before, it gave up with an empty row. An empty earlier result is also no longer reused from the cache, so the source is searched again on the next refresh.
        - **For You after enough rows:** Sources still searching when For You already had enough rows no longer leave a loading row behind, so the refresh finishes properly.
        - **Automatic source check requirements:** The automatic check now waits for Wi-Fi and for the battery not to be low for the whole check, not only when it starts, and turning the automatic check off also stops a check it already started. A check you start yourself is not affected.
        - **For You feed source list:** Labels such as Boosted, Great fit and Top Picks no longer break across lines. Each is a one-line tag, and Boosted is outlined because it is your own setting rather than a result.
        - **Linked versions list:** Opening a version from the local-tracking versions list shows its full page instead of a cramped view inside the sheet. The list is now titled Confirmed versions, so it is no longer confused with the Track other versions search. Confirmed versions, group management, the linked-version list and skipped-source diagnostics hide source names when Hide technical names in screenshots is on. Name hiding also applies to For You failure actions and suggested export filenames.
        - **Focus picker:** Closing the Focus picker without Apply keeps your previous focus instead of filtering For You by the unapplied choice, and Clear focus always clears it.
        - **Failing source counts:** The note under a failing source counts the same recent refreshes that decide whether it keeps failing, so it no longer shows a small all-time share next to Don't use in For You.
        - **Wording:** Source evaluation is named the same way everywhere, Sources to Try uses one spelling, and Taste diagnostics now says that recent reading is used when Use recent reading is on.

        ## KMK-Recs v0.8.23.1

        The v0.8.23 feature set, with follow-up fixes for updates, reading, and extension recovery.

        #### What's Changed

        ##### New
        - **OCR search:** search text in downloaded pages, follow indexing progress, recover interrupted indexing, and open results in the Reader.
        - **Updater recovery:** resume interrupted app updates and extension operations, and clean up incomplete downloads or installs.

        ##### Improved
        - **Find Best Version search:** search sources available to global search while honoring your configured results-per-source limit. Previously confirmed versions start selected; title-selection and preview settings continue to apply.
        - **Local tracking continuity:** preserve mapped chapter progress across linked manga versions and refreshes, including safe handling for missing, duplicate, decimal, and offset chapter labels.
        - **Direct Tracking settings:** the tracker's Local Tracking row has a shortcut to Tracking settings before local tracking exists; settings use the available width without an unrelated settings category pane beside them.
        - **Recommendation Settings access:** open Recommendation Settings directly from the main Settings screen, as well as from For You.
        - **Shorter linked sources:** keep the shared Local Tracking chapter at the higher saved progress while marking chapters only through the highest available chapter at or below it. A saved URL match wins when available; missing URL rows fall back by number, with duplicate scanlation rows resolved consistently.
        - **Alternate-source reading:** keep reader navigation and source switching aligned with the selected chapter instead of reopening an already-resolved chooser.
        - **Recommendation stability:** invalidate hidden-title and source-genre caches when their inputs change, and keep source evaluation work cancellable and recoverable.
        - **For You refresh:** successful source results are applied in batches as source requests finish. Refresh time still depends on how quickly your sources respond.
        - **Extension lifecycle:** make private extension downloads, installation, recovery, and cleanup explicit so interrupted work can be retried safely.
        - **Focused recommendations:** continue checking eligible sources within the existing search limit when earlier results do not match your selected tags.
        - **Source filter handoff:** preserve source formats and statuses as source data while applying only clearly labelled genre, tag, category, or theme selectors; unsupported labels remain text-search terms.
        - **App identity:** use the Komikku FC logo in the launcher, splash screen, app header, and notifications, with a monochrome version for supported themed launchers.

        ##### Fixed
        - **Fix one — app-update retry:** retry interrupted app-update work; retrying does not guarantee that a partial download resumes from its previous byte.
        - **Fix one — alternate-source retry:** retry a failed source search or chapter lookup from the Reader.
        - **Fix one — reading timer:** use your selected warning and chapter-end choices when starting the timer.
        - **Fix one — extension recovery:** a second recovery attempt no longer interrupts an installation already in progress.
        - **Android page sizes:** improve compatibility on devices using 16 KB memory pages.
        - **External tracking:** prevent repeated add requests while linking is in progress, and keep a saved link when follow-up synchronization fails. If the tracker accepts a title but Komikku cannot save the link locally, the app warns you to check the tracker before trying again.
        - **Linked-version accessibility:** restore screen-reader labels and expanded or collapsed state for the group expand button.
        - **Open-source licenses:** keep available license text in the app and provide a browser link when a library lists its license by URL.
        - **Live screen state:** keep source-feed sorting availability in sync with saved searches, and refresh debug-menu label formatting when the app language changes.
        - **Reader errors:** show reader-specific messages for network, file, and extension failures, with a page-load message for other reader errors.
        - **For You source filters:** keep your profile restrictions active when a source-filter context cannot be restored, and explain how to reopen the source.
        - **Reader state:** reuse the existing reader route and state when OCR or alternate-source actions hand a chapter back to reading.
        - **Jump to last read:** recheck the saved chapter if the displayed list changes during the jump, and cancel positioning when you leave the manga screen.
        - **Backup and restore:** retain the relationships needed for local progress and recommendation data without storing source packages or credentials.
        - **Best Version partial results:** continue with matches already found while slower sources are still searching; later results cannot change the comparison after you continue.
        - **Best Version fullscreen previews:** retry a page when its image download or decoding fails, while keeping already loaded pages intact.
        - **Same-manga source search:** a slow source is marked as timed out in Best Version, version matching, and alternate-source reading while results from other sources can still appear.
        - **Confirmed versions:** save the selected source as a confirmed link-group member only after identity confirmation succeeds, before migration starts.
        - **Link group management:** inspect covers and titles, add or move one version, merge groups, remove one member or ungroup a whole group, and undo a saved change. Cancelling an ungroup keeps the existing group intact.
        - **Action History:** show the correct number of versions added to or moved between groups.
        - **Interrupted restore:** finish local progress reconciliation before stopping a cancelled restore, and remove orphaned OCR pages without deleting valid entries.
        - **Interrupted extension replacement:** the app restores the previous version before retrying. Cleanup problems with one extension do not block others, and files the app cannot identify are left untouched.

        ## KMK-Recs v0.8.22

        Smoother rating and local-tracking workflows for manga with multiple source versions.

        #### What's Changed

        ##### New
        - **Manga ratings:** rate alternate versions from the same workflow, with already-rated versions left out of the follow-up list.
        - **Automatic local status:** new local tracking starts as Plan to read, Reading, or Completed from the manga's real reading state; On hold and Dropped remain manual choices.
        - **Automatic primary version:** when you have not chosen a primary for a confirmed group, Rated Manga shows the version you have read most, then the one you rated first. This can be turned off, and a manual primary always wins.

        ##### Improved
        - **Future updates:** update checks use this fork's releases. Installing over an existing app still requires a compatible package and signing certificate; read the published release's installation instructions.
        - **Clearer settings:** Tracking and recommendation settings now explain their effect in everyday language, including which manga versions are affected, where progress comes from, and what will happen when you turn a setting on. Tracking settings layout also stays readable on tablets.
        - **Local chapter picker:** Local Tracking now uses the same scrollable chapter picker as external trackers, with manual entry still available for decimal or unusual chapter numbers.
        - **Group management:** merge every selected group and its members in one action, with the same actions available from the overflow menu and More menu.
        - **Cross-version progress:** confirmed source versions share the latest safely mapped reading progress so chapter lists and Resume stay aligned.
        - **Local progress correction:** tap the local chapter value to correct your saved chapter, including zero, decimal numbers, and sources whose chapters do not begin at one.
        - **Confirmed local versions:** tap the local tracker title to browse its confirmed source versions; finding and adding more versions remains a separate global search action.
        - **Per-version progress choice:** each confirmed version can independently join or leave local reading-progress sharing without losing that choice during later status updates.
        - **Progress from connected trackers:** when enabled, a higher chapter reported by a connected tracker brings local progress forward. Sending chapters you read to those accounts is a separate setting and off by default; manual Mark as read updates have their own Always, Ask, or Never choice.
        - **Tracker refresh:** imported progress marks available chapters through the matching point as read, keeping the chapter list and Resume caught up when the match succeeds.
        - **Different chapter numbering:** when a source begins at a later chapter number, whole-number tracker progress can follow a complete consecutive reading order, so the matching chapters are marked read instead of leaving Resume at the beginning. Gapped and fractional chapter sequences are left unchanged rather than guessed.
        - **Chapter-number matching control:** Tracking settings can now turn reading-order matching off for imported tracker progress and use chapter numbers only, while exact chapter matches continue to sync normally.
        - **Automatic workflow defaults:** rating propagation, linked-version local tracking, automatic local status, tracker-to-local updates, tracking from ratings, and progress sharing across confirmed versions start enabled and remain independently configurable.
        - **Refresh reliability:** tracker replay now waits for refreshed chapter rows, retains progress when a linked source is still loading, and stops cleanly when navigation cancels the refresh.
        - **Alternate-source boundary:** alternate-source reading preserves discoverability and switching without implicitly adding the manga to the library or leaving favorite/badge decoration on ordinary manga cards; rated/version and matching cards keep only their own workflow indicators, and selection-mode search long-presses no longer change library state.
        - **Alternate-source library choice:** while reading an alternate source, Add to library is an explicit overflow action; dismissing the flow leaves the source outside the library.
        - **Tracking navigation:** Local Tracking now has a settings gear that returns to the tracking sheet, and an active alternate-source reader exposes a persistent source-switch action.
        - **Alternate-source chapters:** the chapter picker selects the closest chapter to the one you are reading and shows scanlation groups so duplicate chapter numbers are easier to distinguish.
        - **Alternate-source chooser:** the reader now identifies the source you are currently reading from before listing alternate matches, so switching sources is easier to understand.
        - **Switching sources:** the reader keeps a two-way source switch available for the whole reading session. It opens the closest matching chapter and keeps the saved source links available from either side. A temporary mapping conflict can now be retried with the selected source and chapter instead of reopening the chooser in a loop.
        - **Settings clarity:** settings use the original Komikku row layout and plain-language labels, so switches stay beside their setting and testing options explain what they do.
        - **Reader quality check:** every Best Version card now offers View in Reader, including cards whose preview samples failed, so you can inspect the full chapter and return to this comparison screen.
        - **Direct Tracking settings:** opening settings from the tracker uses the available width without an unrelated settings category pane beside it.

        ##### Fixed
        - **App updates:** update checks now compare Komikku FC release versions correctly, ignore unfinished releases, and download an APK rather than a release information file.
        - **Best Version preview requests:** a failed source request is no longer retried through a second generic request; unavailable samples stay visibly failed and can be retried.
        - **Best Version preview timeout:** a sample image that stays unresolved now produces a visible Preview failed message with Retry instead of leaving a blank preview area.
        - **Best Version preview loading:** samples that have not entered the lazy preview row no longer trigger a false timeout warning; only image requests that are still in progress count as pending.
        - **Best Version fullscreen readability:** the preview title and source now sit on a dark header scrim so they remain readable over light manga pages.
        - **Completion rating flow:** completion prompts appear only for a new final-chapter completion and do not return during rereads after a rating is saved.
        - **For You chapter minimum:** fresh manga whose source chapter list has not been loaded locally are no longer mistaken for zero-chapter manga and removed from For You. The setting now filters only candidates with a known local chapter count below the selected minimum, so a high threshold does not collapse a source row to one or two cards.
        - **For You source results:** the source card now makes the difference clear between the current refresh count and the rolling Top Picks contribution used by a “Great fit” badge.
        - **Alternate-version selection:** selection shading and markers are cleared when leaving the selection workflow and no longer remain on ordinary manga cards.
        - **Settings switch layout:** switches stay beside their labels instead of dropping below them in narrow phone, tablet, and split-screen settings panes. Long labels and descriptions still wrap within the available space.
        - **Linked-version refresh safety:** opening linked versions while refreshing no longer publishes stale results after the dialog closes or lets a disappearing source escape as an app-level crash.
        - **Tracking preference boundaries:** turning off linked-version local tracking now prevents rating and tracker-refresh paths from attaching or consolidating other confirmed versions, while a rated manga can still start its own local tracking when that separate setting is enabled.
        - **Restored progress:** restoring Local Tracking now reconciles saved chapter progress with local chapter rows so read markers and Resume are restored together.
        - **Local tracker chapter display:** fractional progress now shows clean chapter numbers such as 4.1 instead of exposing floating-point storage digits.
        - **Local tracking while reading:** setting the reading status or start date no longer replaces the chapter you just finished with older progress.
        - **Shared tracker refresh:** refreshing a linked version now applies its shared Local Tracking progress even without a separate rating group, including sources with several translations of the same chapter.
        - **Tracking sheet refresh:** opening the tracking sheet now reconciles Local Tracking progress before displaying the chapter list, keeping the saved chapter and read markers together when reconciliation succeeds.
        - **Local source identity:** installed extensions can no longer replace the built-in Local source used by on-device manga.

        ## KMK-Recs v0.8.21-fix2

        Local tracking gains a full status/list workflow, and rating actions across the reader completion prompt, manga detail, and Rated Manga are fenced against duplicate taps.

        #### What's Changed

        ##### New
        - **Local tracking status/list workflow:** Track locally now opens a status list (Reading, Plan to read, On hold, Completed, Dropped) instead of only toggling on and off. Changing status is reversible; Remove local tracking is a separate, explicit action from the same dialog.

        ##### Improved
        - **Komikku FC naming:** the app's own display name and repository README now read Komikku FC, alongside the What's New screen's existing forward-facing naming.

        ##### Fixed
        - **Duplicate-tap protection:** rating actions (Love/Like/Dislike/Not interested) on the reader completion prompt, the manga detail page, and Rated Manga's bulk-rating action now ignore a second tap while the first is still being saved, so a fast double-tap can no longer record two ratings or leave the screen in an inconsistent state.

        ## KMK-Recs v0.8.21

        Focused recommendations, Komikku FC naming, and native-library packaging changes for newer Android devices.

        #### What's Changed

        ##### New
        - **For You focus:** temporarily focus recommendations on one or more existing genre groups from the For You surface, then clear the focus or explicitly show all results again. Durable taste, Not Interested, source, language, quality, library, and exposure rules remain authoritative.

        ##### Improved
        - **Feature information:** the guides explain ratings, recommendation filters, settings navigation, comparing versions, source recovery, linked manga, chapter matching, and tag information. See each guide for its available actions and limitations.
        - **Documentation and comparison:** Komikku FC guides use reader-facing explanations and diagrams alongside the original Komikku workflows.

        ##### Planned
        - **Local tracking:** planned at this point in the history and added in later entries. See v0.8.21-fix2 and v0.8.22 for local status, chapter progress, backup, and sharing controls.
        - **More focus choices:** broader theme, tag, and mood focus choices were planned beyond the existing genre-group focus. A planned choice is not an available setting.

        ##### Fixed
        - **Android compatibility:** rebuilt the bundled native libraries with 16 KB ELF load-segment alignment and verified the universal APK with the deterministic alignment checker.
        - **What's New:** the current feature release and historical rendered entries now use the forward-facing Komikku FC name while retaining technical compatibility identifiers internally.

        ## KMK-Recs v0.8.20-fix5

        A visual polish follow-up that adds theme-aware empty-state illustrations to the recommendation, source-evaluation, action-history, best-version, and reader-schedule flows.

        #### What's Changed

        ##### New
        - **Empty states:** added compact, theme-aware illustrations for For You, Source Evaluation, Action History, Find Best Version, and Reader Schedule without changing the underlying actions or state behavior.

        ## KMK-Recs v0.8.20-fix4

        A corrective follow-up that makes tracker changes visible in Evaluation Mode Action History, tightens embedded WebView URL handling, and documents the remaining externally irreversible operations honestly.

        #### What's Changed

        ##### New
        - **Action History:** successful tracker status, score, and chapter-progress changes now appear as visibility-only entries with a guarded action to send the previous value back through the tracker service when the manga, track, and login state are still available.

        ##### Fixed
        - **Tracker writes:** ordinary remote failures now propagate after the existing error feedback, so Action History never records a write that did not complete.
        - **WebView:** navigation now accepts only parsed `http` and `https` URLs and rejects local, JavaScript, intent, and scheme-prefix lookalike URLs.
        - **Action History consistency:** receipt privacy fields and download deletion results are now tested and recorded only after confirmed file deletion.

        ## KMK-Recs v0.8.20-fix3

        A corrective follow-up that makes schedule deletion explicit, keeps Evaluation Mode redaction consistent in Source Priority summaries, and exposes the metadata and tag evidence observed for each evaluated source.

        #### What's Changed

        ##### Fixed
        - **Reader schedule:** removing a time window now requires confirmation, preventing an accidental tap from immediately changing the saved draft.
        - **Evaluation Mode:** the Source Priority summary now uses the same generic source label as its rows while preserving the enabled-source count.
        - **Source diagnostics:** Management and diagnostics now shows the latest per-source metadata coverage, enrichment, confidence, and tag-evidence counts without exposing raw sampled tags or source-specific private data.

        ## KMK-Recs v0.8.20-fix2

        A corrective follow-up that keeps Source Evaluation's reassessment counts aligned with the sources the current run can actually process, and makes successful user-initiated extension installs visible in Evaluation Mode Action History across all supported install routes.

        #### What's Changed

        ##### Fixed
        - **Source Evaluation:** completion reconciliation now uses the same actionable stale-source queue as "Reassess outdated", including the current explicit-source setting, so excluded sources cannot inflate the work count or make completion state disagree with the action.
        - **Action History:** successful extension installs from Browse > Extensions, Sources To Try, recommendation bundle import, and Source Evaluation are now recorded consistently as visibility-only events when Evaluation Mode is enabled. Failed, cancelled, and temporary evaluation installs remain absent.

        ## KMK-Recs v0.8.20-fix1

        A narrowly scoped fix pass addressing three defects found during final code validation of v0.8.20: manga detail ratings now appear in Action History, Source Evaluation no longer shows a confusing "skipped sources" warning next to its reassess action, and completed migrations/extension installs are now visible (but not falsely undoable) in Action History.

        #### What's Changed

        ##### Fixed
        - **Action History:** rating or clearing a rating from the manga detail page (not just For You/Loved/Liked/Disliked) now appears in Evaluation Mode's Action History with a working Undo, matching every other rating surface.
        - **Source Evaluation:** removed the pre-run "N skipped source(s)" disclosure next to "Reassess outdated" -- the action already only ever counted actionable sources, so the disclosure only ever described sources the action was never going to touch, which read as a warning even though nothing was blocked.
        - **Action History:** a completed Best Version migration or a confirmed source install is now recorded as a visibility-only Action History entry, clearly labeled as not undoable (migrations and installs have no safe automatic inverse -- this does not add a fake Undo).

        ## KMK-Recs v0.8.20

        Small correctness and test-hygiene fixes found during a full remediation audit of the recommendation feature: one unlocalized button and one flaky test.

        #### What's Changed

        ##### Fixed
        - **Find Best Version:** the error screen's "Back" button (shown when the origin manga can't be loaded, or the selected version has no chapters) is now localized like every other button on the screen, instead of always showing English text.
        - **Tests:** `LinkedVersionListBuilderTest` no longer fails intermittently depending on which other test classes ran first in the same test process.

        ## KMK-Recs v0.8.19

        A new developer-only "Evaluation Mode" setting relabels source, extension, and repository names (and preferred/blocked tag labels) with generic placeholders everywhere they're shown, so screenshots and screen recordings can be captured without exposing private source or repository identity. Manga titles are never affected.

        #### What's Changed

        ##### New
        - **Settings > Advanced > Developer tools:** a new "Evaluation Mode" switch. While enabled, source names, extension icons, extension-repository names, and preferred/blocked tag labels are shown as generic placeholders ("Source A", "Repo 1", "Like Tag 1", ...) across Browse, Extensions, extension-repository management, manga detail, OCR search, Recommends, For You, Source Evaluation, Rated collections, and Find Best Version. Manga titles, including disliked-manga titles, are never changed. This is purely a display-layer toggle -- it never alters stored data, network behavior, or any source/repository management action itself.

        ## KMK-Recs v0.8.18-fix1

        A follow-up to v0.8.18: manga detail's Copy link is reachable again from the "More" menu, extension export no longer runs on the UI thread, and the right-edge quick-access panel moved from Recommendation Settings onto For You and Loved/Liked/Disliked, where it now also reaches Source Evaluation's Home/For You action.

        #### What's Changed

        ##### New
        - **Manga detail:** "Copy link" is back as an explicit "More" menu action -- it was reachable by long-press before v0.8.18 moved WebView into the overflow menu, which had no long-press affordance.
        - **Source Evaluation:** a "Go to For You" app-bar action returns you straight to the For You tab.
        - **For You / Loved / Liked / Disliked:** a right-edge quick-access panel now lets you jump between these four surfaces without backing out through Browse.

        ##### Improved
        - **Extensions:** exporting one or several installed extensions now runs its file-copy work off the main thread, so a large export can no longer freeze the UI.
        - **Recommendation Settings:** the right-edge quick-access panel was removed from every settings detail screen -- the existing quick-access row remains there; the panel now lives only on the browsing/collection surfaces above.

        ## KMK-Recs v0.8.18

        Best Version comparison now includes your current version as a baseline you can keep, unavailable-chapter sources no longer spin forever, and full-screen previews respect your own reading-mode preferences. Source Evaluation and manga detail are less cluttered, extensions can now be exported for backup/sharing, and Recommendation Settings gained a right-edge quick-access panel.

        #### What's Changed

        ##### New
        - **Find Best Version:** your current version now appears in the comparison as a clearly labeled baseline, selected by default -- choosing it just keeps what you already have, with no migration performed.
        - **Extensions:** installed extensions can now be exported as a file, from Extension Details (single) or from a new selection mode on the Extensions page (multiple, as one zip). Only the extension file itself is included -- no ratings, history, or other personal data.
        - **Recommendation Settings:** a compact right-edge quick-access panel is now available on every detail screen, alongside the existing quick-access row -- tap the edge handle to jump straight to another section.

        ##### Improved
        - **Find Best Version:** a candidate whose chapter is already known to be unavailable is now clearly marked and skipped instead of spinning forever or trying to load anyway.
        - **Find Best Version:** the full-screen comparison view now takes your own reader display preferences (webtoon-style side padding) into account for a fairer comparison.
        - **Source Evaluation:** removed the top-right "Sources to try" shortcut -- it's now redundant with the Recommendation Settings quick-access row already on this screen.
        - **Manga detail:** WebView, Merge, and Find best version moved into one "More" menu instead of crowding the action row as equal-weight buttons; every action is still one tap away.

        ## KMK-Recs v0.8.17-fix1

        A live-device follow-up: For You's selection bar gained a working Clear Rating, real success/failure feedback, and a route to rate other versions after a single rating; Source Evaluation's Details/Errors/Install actions and For You's action buttons now line up consistently; Recommendation Settings detail screens gained a quick-access row to jump between them; and Find Best Version no longer hangs on a slow source, explains its progress more accurately, and lets a failed candidate be retried on its own.

        #### What's Changed

        ##### New
        - **For You:** selecting manga now has a Clear Rating action, alongside Love/Like/Dislike/Not interested.
        - **For You:** after rating exactly one selected manga, you can continue straight into rating its other versions on different sources, the same flow already available from manga detail and Rated collections.
        - **Recommendation Settings:** every detail screen (For You sources, Taste and filters, Source Evaluation, Sources to try, Management and diagnostics) now has a quick-access row near the top, so you can jump between them without backing out to the index.
        - **Find Best Version:** a failed or timed-out candidate can now be retried on its own, without restarting the whole comparison.

        ##### Improved
        - **For You:** applying Love/Like/Dislike/Not interested/Clear Rating now shows a short confirmation, and a failure is never silently swallowed.
        - **For You:** the selection bar's action buttons now line up consistently, instead of drifting depending on label length.
        - **Source Evaluation:** the `Details`/`Errors`/`Install` row actions now use one consistent layout, fixing `Install` appearing visually disconnected from the other two.
        - **Find Best Version:** the "N/N pages loaded" summary was rewritten to "Prepared N of N preview samples", so it no longer implies every preview image itself rendered successfully.

        ##### Fixed
        - **Find Best Version:** a single slow or hanging source could previously leave the whole comparison screen stuck on a loading spinner, even after every other source's preview had already finished. Each candidate now has a bounded timeout, so the screen always reaches a usable state.
        - **Find Best Version:** when no alternate match is found, the confirmation action now clearly says it keeps the current version.
        - **Reader:** after rating a manga from the "finished latest chapter" prompt, a continuation offering to rate other versions is now shown reliably, with wording that doesn't claim confirmed other versions exist unless they do.

        ## KMK-Recs v0.8.17

        A For You diagnostics pass and Komikku v1.14.1 upstream reconciliation: source status lines in For You sources now explain themselves on tap instead of relying on one dense line, several universal-UI surfaces were re-audited for readability, and the app picks up Komikku's delegated-source loading fix, chapter-hash download-folder migration, and repository URL fix.

        #### What's Changed

        ##### Improved
        - **For You sources:** each source's status line (for example "No matches" or "Filtered out") can now be tapped to see a full plain-language explanation of why — for example, that a search returned nothing at all versus that results were found but excluded by ratings, blocked tags, or a missing positive taste match. The compact line itself is now shorter; the fuller detail moved behind the tap instead of being crammed into one line.
        - Re-audited Sources to Try, Rated manga collections, Group recommendations, and Best Version against the universal readability/interaction standard — all confirmed already compliant (concise rows, one visible action plus overflow, official selection-mode components). No changes were needed.

        ##### Fixed
        - Picked up Komikku v1.14.1: delegated source loading (used by Pururin, MangaDex, NHentai, LANraragi, and 8Muses) now matches upstream's corrected logic; extension repository URLs no longer get a duplicated `/repo.json` suffix; and a one-time migration corrects any download folder naming affected by the chapter-URL-hash preference for existing installs.

        ## KMK-Recs v0.8.16-fix1

        A UI readability and responsive-polish pass over v0.8.16: Source Evaluation rows and reassessment wording are clearer, For You's selection bar adapts to phone width, the For You preview is now full-screen, Recommendation Settings subtitles are simpler, and Find Best Version previews now load real source-aware images instead of sometimes showing broken placeholders.

        #### What's Changed

        ##### Improved
        - **Source Evaluation:** past-evaluation rows are easier to read at a glance — the status line and the `Details`/`Errors`/`Install` actions are larger and now sit together in one row that wraps cleanly on narrow screens instead of always stacking.
        - **Source Evaluation:** the "Reassess outdated" completion message no longer reads as full success when sources were skipped — it now says how many were reassessed and how many were skipped as two separate, clearer sentences. The skipped-sources note is now labeled "N skipped source(s)".
        - **For You:** the selection action bar now adapts to screen width — Love/Like/Dislike stay directly visible, and Not interested/Find best version/Open move into a "More" menu on narrower screens instead of crowding six buttons into one row. Every action is still available; none were removed.
        - **For You sources:** "Preview For You" now opens as a full-screen, read-only preview instead of a small capped dialog, closer to how the real For You page looks and scrolls.
        - **Recommendation Settings:** index subtitles are shorter and describe what each section does for you, instead of describing implementation details (for example, Source Evaluation's subtitle no longer talks about temporarily installing extensions — that detail still lives inside the Source Evaluation screen itself).

        ##### Fixed
        - **Find Best Version:** preview images now load through the same source-aware page-preview path the rest of the app already uses, instead of loading a raw image link directly. This fixes candidates that previously reported "pages loaded" while actually showing broken image placeholders; a page that still can't load now shows a clear "Preview failed" message instead of a silent broken icon.

        ## KMK-Recs v0.8.16

        Best Version and For You polish: "Find best version" is now its own manga action instead of living inside the Love/Like/Dislike dropdown, Best Version previews clearly show which source each candidate is from with a full-screen compare view, migrating to a new version now opens that version instead of the old one, For You gained long-press multi-select, and older What's New entries collapse by default so the changelog stays readable.

        #### What's Changed

        ##### New
        - **Manga detail:** "Find best version" is now a separate, always-visible action next to the other manga actions instead of a hidden entry inside the Love/Like/Dislike dropdown — it's a source-quality comparison workflow, not a rating.
        - **Best Version:** candidate rows during confirmation, chapter selection, and preview comparison now show the source name alongside the title, so it's always clear which extension a candidate came from.
        - **Best Version:** each candidate's page preview has a full-screen, read-only comparison view (source name, title, and every sampled page in one scrollable view) in addition to the existing single-page zoom.
        - **For You:** long-pressing a manga card now enters selection mode. While selecting, tapping other cards toggles them, and a bottom bar offers Love/Like/Dislike, Not interested, and (with exactly one card selected) Find best version and Open — for both Top Picks and per-source rows.
        - **KMK What's New:** the current version family stays expanded, older families (v0.7.x, v0.6.x, ...) are now collapsed by default with a short summary, and expanding one reveals the full historical entries exactly as before — nothing was deleted or reformatted.

        ##### Fixed
        - **Best Version:** after a migration or copy finishes, tapping Done now opens the manga you migrated to instead of returning to the old entry. If the new manga can't be resolved for some reason, it falls back to closing the screen instead of crashing or navigating incorrectly.

        ## KMK-Recs v0.8.15-fix1

        A second Source Evaluation reassessment fix, and the Details/Errors/Install action model: "Reassess outdated" no longer counts blocked/explicit sources as actionable work, and each past-evaluation row now has clear Details, Errors, and (when safe) Install actions.

        #### What's Changed

        ##### New
        - **Source Evaluation:** each past-evaluation row can now show up to three clear actions — `Details` (full catalogue evidence), `Errors` (only shown when there's actually error information), and `Install` (only shown when the source can genuinely be installed directly — never for an already-installed, blocked/quarantined, incompatible, or no-longer-available source). Install reuses the same installer path and safety prompts used everywhere else in the app.
        - **Source Evaluation:** a page-level "Sources to try" shortcut opens the existing curated install/rating screen directly, so acting on a Strong Fit or Worth Trying source doesn't require backing out of Source Evaluation first.

        ##### Fixed
        - **Source Evaluation:** fixed a second cause of the "Reassess outdated" advancing without any database change — the stale-reassessment queue could include sources blocked by the explicit-content filter; the runner correctly skipped them without writing anything, but still advanced the reassessment progress past them. The actionable count and action now only ever include sources the current run can genuinely process; a blocked/excluded source can no longer count as completed work.
        - **Source Evaluation:** if the internal step that clears out a source's old outdated results fails, that source is no longer silently counted as handled — it stays available for the next reassessment attempt, and a short in-app note explains that some sources couldn't be fully updated.

        ## KMK-Recs v0.8.15

        Source Evaluation reassessment fix and a readability pass: "Reassess outdated" now does real work or explains why it can't, past-evaluation rows are easier to scan, and several Recommendation Settings summaries are shorter and clearer.

        #### What's Changed

        ##### Fixed
        - **Source Evaluation:** "Reassess outdated" could report "Evaluation completed" without actually changing anything — the underlying database write wasn't guaranteed to finish before the run was marked done, and a source that couldn't be installed or loaded couldn't replace its old outdated results with a current one. Both are fixed: every result is now saved before a run finishes, and a source-level failure now correctly clears out its old outdated entries. A run that truly couldn't process anything now says so plainly instead of claiming success.

        ##### Improved
        - **Source Evaluation:** past-evaluation rows show a short status line (fit plus when it was last checked) instead of a long line packing in every technical detail at once. The full details (catalogue fit percent, metadata confidence, evidence strength) are still available by expanding the row.
        - **Recommendation Settings:** several summaries (same-manga matching, enrichment amount, group preview size) were shortened to plainer, first-glance wording, with the more technical detail still included. Two summaries that displayed incorrectly on some devices ("1–2" and "2×") were corrected.
        - Added a running readability audit covering every KMK-added Recommendation Settings and For You surface, to track what's been reviewed and what's still pending.

        ## KMK-Recs v0.8.14-fix1

        Recommendation Settings structural completion: "Sources and languages" is now "For You sources" with languages moved to Management and diagnostics, the For You preview shows actual manga covers and titles, and Source Evaluation's outdated-reassessment display is clearer.

        #### What's Changed

        ##### New
        - **For You sources:** "Preview For You" now shows a real read-only snapshot of your last For You refresh — Top Picks and source rows with manga covers and titles, not just source order and status. Tapping a card does nothing; it never searches sources, uses the network beyond loading the already-cached covers, or opens a manga.

        ##### Improved
        - **Recommendation Settings:** the "Sources and languages" screen is renamed "For You sources" and no longer includes language selection — language now lives in Management and diagnostics, since it affects the whole recommendation system, not just source ordering. Every language setting is preserved, only relocated. The Preview For You action moved to the top of the screen.
        - **Recommendation Settings search:** "language" now opens Management and diagnostics; category-level search results no longer show a subtitle that just repeats the row's own title (for example "Taste and filters" under "Taste and filters").
        - **Source Evaluation:** the "Reassess outdated" action now appears before the excluded-sources note instead of after it, and that note is now a collapsed "N outdated source(s) outside this run" disclosure instead of an always-visible card, so it no longer reads as if it were blocking the reassess action.
        - **Source Evaluation:** the "Show details" / "Hide details" toggles on past-evaluation rows, and the row overflow menu, now use a normal-size tap target instead of a small icon-only one.

        ## KMK-Recs v0.8.14

        Recommendation Settings structural cleanup: "For You" and "Matching and versions" are no longer separate destinations, and Source Evaluation's stale-reassessment reporting and layout are clearer.

        #### What's Changed

        ##### Improved
        - **Recommendation Settings:** the index is now exactly five sections — Sources and languages, Taste and filters, Source Evaluation, Sources to try, and Management and diagnostics. "For You" and "Matching and versions" are gone as separate destinations; every control they had (rating visibility, hide known manga, minimum chapter count, find other versions, Best Version preview, group preview budget) moved into Taste and filters or Management and diagnostics. Nothing was removed, and search still finds every control in its new place.
        - **Source Evaluation:** a past-evaluation row that shows "Outdated" now says whether it can actually be reassessed right now ("reassess needed") or is outside the current run ("not included in this run", e.g. because you've since installed it or changed your language filter) — it no longer suggests an action the reassess button can't perform. The completion message after a reassessment run now states exactly how many outdated sources were left outside the run and why.
        - **Source Evaluation:** the first screen is less cluttered — batch size stays visible, but the skip/include-explicit toggles, candidate counts, and installer-mode selector are now tucked behind "More setup options" / "Installer details" disclosures. The installer selector still shows automatically whenever the installer isn't ready, so setup problems are never hidden.
        - **Source Evaluation:** a few technical terms ("probe", "eligible") in primary screen text were replaced with plainer wording ("test", "ready to test").

        ## KMK-Recs v0.8.13-fix1

        Recommendation Settings and Source Evaluation clarity fixes: search no longer flickers, settings are grouped more intuitively, a read-only For You preview was added, and stale source evaluation reporting is now truthful.

        #### What's Changed

        ##### New
        - **Source Priority:** added a read-only "Preview For You layout" action showing source order, enabled/liked/disliked/boosted state, and the last For You status for each source, without leaving settings or making any network request.

        ##### Improved
        - **Recommendation Settings search:** results no longer briefly dim/fade while typing. Category and control search results are now visually distinguishable, and searches like "fil" no longer return several identical-looking Source Evaluation rows.
        - **Recommendation Settings:** language selection moved from For You to Source Priority, since it controls which sources can appear in For You at all. Group recommendation preview limits moved from For You to Matching and versions, since they control group-recommendation previews, not the main For You page. Every previously available language and setting is still present, only relocated.
        - **Source Evaluation:** the stale/outdated reassessment button and count now always describe only what can actually be reassessed. The completion message after a reassessment run now says when some outdated sources remain excluded, instead of reading as if everything had been processed.
        - **Source Evaluation:** quarantine/blocked diagnostics are now collapsed by default to reduce clutter, while the counts stay visible and one tap away.

        ## KMK-Recs v0.8.13

        For You recommendation quality fix: sources no longer get stuck showing "No matches" because of an old search strategy, and generic or unrelated results are reduced.

        #### What's Changed

        ##### Improved
        - **For You:** a source is no longer permanently stuck on the least reliable search strategy after it previously worked once but has since stopped finding anything. For You now tries a fresh strict-to-lenient search chain instead of repeating the same fruitless search every time.
        - **For You:** stopped repeatedly checking extra pages for a broad text search that already found nothing on the first page, so a source with no matches reports that faster instead of quietly working through more pages first.
        - **For You:** a manga now needs an actual matching preferred or liked tag to appear in For You. A source you generally like is still ranked higher when it also has a real tag match, but liking a source alone no longer makes an otherwise unrelated manga show up.
        - **For You:** the source status line for "No matches" and "Filtered" now explains more clearly why a source didn't show results.

        ## KMK-Recs v0.8.12-fix1

        Corrective follow-up to v0.8.12: a serious app error during For You recommendation loading could be silently hidden instead of being reported.

        #### What's Changed

        ##### Fixed
        - **For You:** a rare, serious device error (such as the app running critically low on memory) while loading recommendations from a source, or while trying the new Popular-catalogue fallback, could previously be silently treated as "no matches" instead of being surfaced. Recoverable per-source problems (a broken or incompatible extension, for example) are still contained the same way as before — only genuinely serious errors are no longer hidden.

        ## KMK-Recs v0.8.12

        Recommendation Settings structural follow-up: language selector fix, another settings move, clearer counts and errors, and a targeted For You false no-match fix.

        #### What's Changed

        ##### New
        - **Recommendation Settings:** Same Manga Matching and Best Version Preview moved out of Source Priority into their own "Matching and versions" destination, so Source Priority is only about ranking and enabling sources.
        - **Taste and Tags:** stored tag preferences (Preferred/Blocked/Disliked/Other) now reveal 10 more at a time with a distinct "Show all" action, instead of one "Show more" that revealed everything at once.

        ##### Improved
        - **Recommendation Settings:** the language chip list is no longer limited to languages your currently installed sources happen to use — your selected languages and any language an available (not yet installed) extension supports also stay visible, so a selected non-English language never silently disappears from the list.
        - **Taste Suggestions:** rating-derived Preferred/Blocked suggestion groups now use the same bounded "Show 10 more / Show all / Show fewer" reveal as stored tag preferences, instead of revealing every suggestion at once.
        - **Source Evaluation:** the stale-reassessment button and remaining count already reflected only the actionable (workable) rows, not the total outdated count — this pass confirmed that behavior in code and added a small test-covered helper so the completion message can never be shown just because the remaining rows happen to be unreachable.
        - **For You / Matching and versions:** row errors from a broken or incompatible extension no longer show a raw internal wrapper class name (e.g. "RecoverableSourceRuntimeException: ...") — they show the same plain, non-fatal message every other classified source error already used.

        ##### Fixed
        - **For You:** a source whose text search only matches manga titles (not genres) could report "No matches" for every tag-based search attempt even though its Popular catalogue actually has matching manga — the same manga a user would find by browsing manually. For You now gives the source's Popular catalogue one bounded, single-page chance before reporting no matches, going through the exact same blocked/adult/known/rated/seen/min-chapter filtering as every other result.

        ## KMK-Recs v0.8.11

        Recommendation Settings navigation cleanup and UI/layout polish across the Komikku fork's added screens.

        #### What's Changed

        ##### Improved
        - **Recommendation Settings:** the "Source Evaluation" and "Background, network, and installer behavior" entries opened the exact same screen — the duplicate entry is gone, and Source Evaluation search results no longer repeat the same title/summary for different controls.
        - **Recommendation Settings:** ordinary toggle, list, and action rows now match the rest of Komikku's settings screens.
        - **Taste and Tags:** rating-derived tag suggestions are now grouped into Preferred and Blocked sections, each showing up to 10 with Show more / Show fewer, so Blocked suggestions are no longer buried behind a long Preferred list.
        - **Sources To Try:** each suggestion card now keeps Install as the one visible action; Dismiss, like/dislike, and quality marks moved into a single overflow menu so cards no longer crowd phone screens.
        - **Source Priority:** each row now keeps the drag handle, source name, and enable switch visible; like/dislike for For You moved into an overflow menu.
        - **Source Evaluation:** the screen is now organized into named sections (Run evaluation, Installer and cleanup, Reassessment, For You search compatibility, Diagnostics and recovery) instead of one long mixed page, and For You search compatibility now explains how it differs from catalogue evaluation.
        - **For You:** Loved/Liked/Disliked are now grouped under one "Rated manga" menu and Export Top Picks moved to the overflow menu, so the top bar has fewer always-visible icons. Refresh and Settings remain immediately visible; nothing was removed or hidden behind long-press.

        ##### Fixed
        - **Loved/Liked/Disliked:** selecting multiple versions and choosing "Group" could appear to do nothing — the versions were actually grouped, but the screen didn't refresh to show it until something unrelated (like rating another manga) happened to reload the list. Grouping now updates the display immediately and shows a confirmation message.

        ## KMK-Recs v0.8.10-fix9

        Historical changelog cleanup, UI conformance polish, and source-runtime hygiene after the fix8 stability pass.

        #### What's Changed

        ##### New
        - **Taste and Tags:** Preferred, Disliked, and Blocked tags are now grouped into clearly separated sections instead of one continuous list, so Blocked tags are no longer buried behind a long Preferred list. Each group shows up to 10 tags with Show more / Show fewer.

        ##### Improved
        - **What's New:** every historical KMK-Recs entry now uses the same What's Changed / New / Improve / Fix structure as recent releases, instead of the older flat bullet-list format. No entry, version, or detail was removed — only reorganized for readability.

        ##### Fixed
        - **Source runtime:** a Suwayomi tracking client read that bypassed the shared source-runtime safety boundary is now guarded the same way other source client/header reads are, so a broken source can no longer crash Suwayomi sync.
        - **Source runtime:** a few background migration and library-update paths that caught every error too broadly now correctly let fatal app/VM errors through instead of silently swallowing them, while still isolating ordinary per-item failures.

        ## KMK-Recs v0.8.10

        Deferred reader rating prompt, searchable settings and rated collections, taste suggestions and diagnostics, and Source Evaluation/backup hardening.

        #### What's Changed

        ##### New
        - **Taste and Tags:** a new "Suggestions from your ratings" section proposes tags to prefer or block, based on genres shared by manga you've rated Love/Like/Dislike. A tag needs at least 3 of your own rated manga behind it before it's suggested — a single Dislike never turns into a blocked-tag suggestion. Adding a suggestion uses the same add/edit tag action already available, so it's fully reversible.
        - **Management and Diagnostics:** a new "Taste diagnostics" section shows your rating counts, how many of your rated manga back each of your already-set tag preferences, and a plain-language summary of which signals are currently used (ratings, genres, explicit tag preferences) and which are not (reading history, extension content).
        - **Settings:** Recommendation Settings search now covers every individual control with a stable target, not just section-level entries.
        - **Loved/Liked/Disliked:** the Rated collections screen can now be searched by title or source.
        - **Sources To Try:** can now be searched, and sorted by best fit, name, or language.

        ##### Improved
        - **Reader:** the completion rating prompt (Love/Like/Dislike/Not Interested) now waits until you actually leave the reader instead of interrupting mid-read.
        - **Sources To Try:** every suggestion reason now shows real explanatory text, including an explicit "not enough evidence yet" state instead of ever showing nothing.
        - **Source Evaluation:** the "Evaluation completed" summary no longer lingers indefinitely — it's cleared once you leave the screen. A still-running evaluation is unaffected and keeps reporting progress normally.

        ##### Fixed
        - **Backup restore:** a truncated or corrupted backup file (including a truncated gzip-compressed one, or a near-empty file) no longer crashes the restore — it now shows the same clear "invalid backup" message as other malformed-backup cases.


        ## KMK-Recs v0.8.9

        Official-style What's New formatting, and search for Recommendation Settings.

        #### What's Changed

        ##### New
        - **Settings:** Recommendation Settings now has a search action — search across For You, Source Priority, Taste and Tags, Source Evaluation, Sources To Try, installer/background behavior, and Management/Diagnostics, and jump straight to the right screen.
        - **What's New:** changes are grouped under New, Improved and Fixed. Every past KMK-Recs entry remains available exactly as originally written.

        ##### Improved
        - **Settings:** search results show a category label so similarly named settings in different sections stay easy to tell apart, and a setting that's currently unavailable is shown as unavailable rather than left out of results silently.


        ## KMK-Recs v0.8.8

        Reading schedule enforcement fix (v0.8.7-fix1), a chapter-completion rating prompt, a Recommendation Settings index, and an outdated-evaluation fix.

        #### What's Changed

        ##### New
        - after you finish the latest available chapter of a manga, an optional prompt offers Love/Like/Dislike/Not Interested/dismiss. Rating never fires twice for the same completion, and never appears while the reading schedule is restricting you.
        - after rating from that prompt, if the manga has confirmed other versions on different sources, you're offered the chance to rate those too, using the same version-matching tool already used elsewhere.

        ##### Improved
        - Recommendation Settings now opens to a concise index of sections (For You, Source Priority, Taste and Tags, Source Evaluation, Sources To Try, Background/Installer, Management) instead of one long screen. Source Evaluation opens directly from the index. No preference or existing setting behavior changed — this is navigation only.

        ##### Fixed
        - (v0.8.7-fix1) the reading schedule could grant a fresh reading allowance every time you left a restricted reader and opened a different manga — restriction was never actually enforced across reader sessions, only shown as a toast. Reading is now genuinely blocked, immediately, for a reader opened while restricted; only a reader that was already open when a restriction begins may finish its current chapter, with no extra chapter and no way to bypass it via manual chapter selection, deep links, rotation, or backgrounding.
        - Source Evaluation could show sources as "Outdated — reassess needed" that "Continue reassessing outdated" would never actually process (for example, because you'd since installed that source, changed your language filter, or disliked it) — silently doing nothing instead of explaining why. This now shows a clear explanation instead of a confusing no-op.

        ## KMK-Recs v0.8.7

        Reading schedule fix, and rated/settings UI refinements.

        #### What's Changed

        ##### New
        - the reading schedule time picker now follows your device's 12-hour or 24-hour display preference instead of always showing 24-hour time.
        - you can now add a "Whole day" window instead of only a specific time range.
        - reading schedule windows can now be edited in place (pencil icon) instead of only deleted and re-added.
        - the Rated (Loved/Liked/Disliked) bulk-selection bar's More menu now offers "Select all in group" when your current selection belongs to one confirmed group, not only from the per-item menu.
        - Clear Rating and Mark Not Interested (bulk selection) now show an Undo option right after you confirm them.

        ##### Improved
        - in the reading schedule dialog, Save commits your changes and Cancel (or tapping outside/back) discards them — tapping outside no longer accidentally saves a half-finished edit.
        - Daily recommendations, Ratings and Known Manga, Tags, Source Priority, Same-Manga Matching, and Sources To Try in Recommendation Settings now show a one-line summary of their current state (selected languages, visibility mode and chapter minimum, preferred/blocked tag counts, enabled source count and top source, results-per-source and preselect setting, suggestion count) so you can see what's configured without expanding every section.

        ##### Fixed
        - the reading schedule's "Add window" flow could silently do nothing after you picked days — no time picker would appear. This is fixed: selecting weekdays now reliably opens the time picker.

        ## KMK-Recs v0.8.6

        Group recommendation loading performance and a configurable preview size.

        #### What's Changed

        ##### New
        - "Initial results per extension" setting in Recommendation Settings (5/10/15/20/30, default 10) controls how many manga cards each extension shows in a group (Loved/Liked/Rated group) recommendation preview. Open a source row to keep loading more through the existing full search.

        ##### Improved
        - group recommendation source rows now run with a bounded number active at once instead of starting every eligible extension simultaneously, so results appear progressively instead of all-or-nothing.
        - a single slow or failing extension in a group recommendation now times out and shows its own row error instead of the possibility of stalling the screen.
        - This setting is scoped to group recommendation previews only — it does not change For You's existing "Results per source" setting, and normal global search remains completely unaffected and uncapped.

        ##### Fixed
        - leaving the recommendations screen mid-load now reliably cancels the in-flight search instead of continuing in the background.
        - cancelling a group recommendation load (navigating away) is no longer occasionally shown as a row error.

        ## KMK-Recs v0.8.5

        Optional reading schedule.

        #### What's Changed

        ##### New
        - an optional reading schedule (Settings > Reader > Reading schedule) that can restrict or allow reading during chosen days and times.
        - add or remove any number of recurring time windows, each covering one or more days of the week, using the same time picker already used elsewhere in the app.

        ##### Improved
        - like the active-reading timer, a reading-schedule window never interrupts a chapter you're already reading — it lets you finish the chapter first.

        ## KMK-Recs v0.8.4

        Active-reading timer.

        #### What's Changed

        ##### New
        - a reading timer in the reader (tap the timer icon in the bottom bar). Choose 15, 30, or 60 minutes, or set a custom duration.
        - optional warnings before time is up, and a choice to finish your current chapter — optionally one extra chapter — instead of being cut off mid-story.

        ##### Improved
        - manual chapter selection and going back to the previous chapter never count toward the one-extra-chapter allowance; only continuing forward naturally after time is up does.
        - the timer only counts while you're actively reading — it pauses automatically the moment you leave and resumes when you come back, unless you paused it yourself.

        ## KMK-Recs v0.8.3

        Recommendation Settings reorganized.

        #### What's Changed

        ##### Improved
        - Recommendation Settings is now organized into For You behavior, Source priority, Source evaluation, Source management, and Discovery/cache management sections, matching the rest of the app's settings layout.

        ## KMK-Recs v0.8.2

        Configurable For You results per source.

        #### What's Changed

        ##### New
        - For You now has a "Results per source" setting (5/10/15/20/30, default 10) in Recommendation Settings.

        ##### Improved
        - your top 3 boosted sources always show at least 20 results, even if you pick a smaller number for other sources.

        ## KMK-Recs v0.8.1-fix4

        Source quality marks and final cleanup.

        #### What's Changed

        ##### New
        - you can now mark a source as poor or too explicit as a source/library, separate from your For You recommendation preference. Use it for sources whose overall library is bad, misleading, or too lewd/hentai-heavy — even if some individual results looked fine.
        - sources marked poor or too explicit are hidden from Sources To Try and Source Evaluation by default, and no longer feed For You once installed. Nothing is deleted — past evaluation history is preserved and can be shown again with "Show disliked sources".
        - a "Clear source quality marks" recovery action in Recommendation Settings removes every source/library mark at once.

        ##### Improved
        - What's New and other in-app text no longer reference build-channel wording; XML string comments and documentation were normalized.

        ##### Fixed
        - after a stale/outdated Source Evaluation reassessment finishes, the screen now shows a clear "Outdated reassessment complete" message instead of just quietly removing the action.

        ## KMK-Recs v0.8.1-fix3

        Source Evaluation continuation fix.

        #### What's Changed

        ##### Improved
        - the unassessed queue and the outdated-reassessment queue track progress independently — switching between them, or changing batch size, never discards either queue's progress. A "Restart outdated reassessment" action lets you explicitly start that queue over from the beginning.

        ##### Fixed
        - after a Source Evaluation batch finished reassessing sources, rows still marked "Outdated — reassess needed" could no longer be continued into — the screen reported 0 unassessed extensions remaining even though outdated rows were still visible in the results list.
        - reassessing stale/outdated sources is now a separate, first-class queue with its own "Reassess outdated (N)" / "Continue reassessing outdated (N remaining)" action and its own progress cursor, so it can no longer be silently absorbed into the "already evaluated" count.

        ## KMK-Recs v0.8.1-fix2

        Version visibility and sync validation.

        #### What's Changed

        ##### Fixed
        - opening Loved Manga no longer crashes with a "GetCrossSourceGroupPrimary" dependency error. The three primary-version interactors added in v0.8.0 were never registered, so any screen that needed them (Loved Manga, Linked Versions, backup, restore) could crash.
        - the KMK-Recs What's new dialog and version number are now shown reliably, and never suppressed by the regular Komikku update dialog on the same launch.
        - syncing your chosen primary version between devices now rejects malformed rows the same way restoring a backup already did.

        ## KMK-Recs v0.8.1-fix1

        Rated Manga and Source Evaluation polish.

        #### What's Changed

        ##### New
        - Source Evaluation rows can show an expandable "Details" section — enrichment counts, metadata sample counts, and liked/disliked/blocked/adult-risk counts — explaining why a source got its verdict.

        ##### Improved
        - the linked-version list now explains that the star sets the primary version, since that action isn't in the card menu directly.

        ##### Fixed
        - removing a linked version from the version list now asks for confirmation first, matching the same safeguard already used elsewhere.
        - your chosen primary version per group is now included in backup, restore, and sync — it used to be lost when restoring or syncing.
        - pressing "Select" in Loved/Liked/Disliked now enters selection mode without selecting anything. Long-press still selects the item you pressed.

        ## KMK-Recs v0.8.0

        Rated Manga bulk selection and group actions.

        #### What's Changed

        ##### New
        - selection mode adds a bottom action bar — Change rating, Clear rating, Group, and More (Mark not interested, Remove from group).
        - each card has a menu with Recommendation, Rating, and Group actions, including "See group recommendations" (only shown for confirmed linked groups with 2+ versions), "Find other versions", and "Favorite other versions".
        - a focused "Linked versions" screen shows every version in a confirmed group — source, language, title, rating, favorite status, installed/missing status, last updated, and which one is the primary version.
        - you can set a primary version per group, which controls the cover/title shown in the rated list. Recommendations still use the whole group's metadata, not just the primary version.
        - Merge Selected Into Group, Remove From Group, and Ungroup actions, all confirmed before running. Merging never happens automatically by title — only by manual selection.

        ##### Improved
        - long-press in Loved / Liked / Disliked now enters bulk selection instead of opening recommendations. A "Select" button in the app bar does the same thing.
        - clearing a rating never deletes the manga, favorites, history, or version links.

        ## KMK-Recs v0.7.47

        Source Evaluation tag enrichment and scoring fix.

        #### What's Changed

        ##### Improved
        - Source Evaluation scoring is now version 3; all previous results are treated as outdated until reassessed.

        ##### Fixed
        - Source Evaluation now fetches full manga details for a bounded set of catalogue samples that are missing tags on the list page, instead of scoring sources only on what Popular/Latest happen to expose. Sources that were previously marked weak just because their list pages omitted tags are re-evaluated fairly.
        - sources with too little usable tag evidence are now shown as "needs manual review" instead of being confidently marked weak.
        - sources with a mix of liked tags and blocked/adult tags (BL/GL/adult/explicit signals) can no longer reach "Strong fit" purely because of broad positive tags — blocked and adult-risk evidence now gates the verdict.
        - source evaluation results scored under older app versions are now clearly shown as outdated and no longer sort above current, freshly-checked results.

        ## KMK-Recs v0.7.46

        Polish and OCR safety cleanup.

        #### What's Changed

        ##### Improved
        - OCR errors are now shown as safer, clearer messages instead of raw technical text.
        - OCR page-error logs no longer include manga titles or chapter names.
        - OCR index cleanup controls are easier to find — you can now clear OCR text for a single chapter or manga right from a search result, plus a quick way to clear empty/failed rows.
        - Source Evaluation error rows show clearer, translated messages instead of raw technical text.
        - Documentation and versioning were refreshed.

        ## KMK-Recs v0.7.45

        Final v0.7 release. This closes the v0.7 feature line and hardens the fork for everyday use.

        #### What's Changed

        ##### Improved
        - Loved/Liked/Disliked Rated Manga views now show grouped (duplicate-collapsed) display by default. You can still switch to a flat list, and that choice now survives background refreshes.
        - Recommendation Settings now shows how often each source has contributed to your Top Picks (e.g. "Great fit · Top Picks 5"), when it has contributed at least once.
        - Clarified that OCR ships in the same build as KMK-Recs (it was never actually a separate build, despite older docs saying so) — this is now documented accurately, including its local-only storage and backup/export exclusion.

        ##### Fixed
        - checking a non-installed source's For You search compatibility now requires the Private installer. If Private isn't available, those checks are skipped with a clear message instead of silently using Shizuku/Current, where a leftover extension could previously go unnoticed.
        - Source Evaluation error rows no longer show raw internal exception text — errors are now classified into a small set of clear categories (network unavailable, timed out, unsupported, internal error).

        ## KMK-Recs v0.7.44


        #### What's Changed

        ##### New
        - Added test coverage for the shared query-attempt policy and for the background For You search compatibility job's conflict-guard decision.

        ##### Improved
        - Loved/Liked group recommendations now actually search using every linked version's combined tags and titles, not just the primary version's — a source that can't match the primary version's exact tags now falls back through progressively looser tag attempts, then a title search across every linked version, before giving up on that row.
        - group recommendations now honor the same source language/priority/disabled/disliked-source rules as For You, and the same favorite/rated/Not Interested/known/min-chapter visibility rules — previously they only excluded exact duplicates and Not Interested titles.
        - Source Evaluation rows are more compact — detailed error/reason text is now collapsed behind a "Show details" toggle instead of always taking up space, and the remaining hardcoded English error labels are now translatable. The Shizuku setup card's action buttons and the compatibility-check action buttons now wrap instead of crowding on narrow phones.
        - Loved/Liked group recommendations ("Recommendations from this") now use the same provider/extension row layout as a single manga's Recommendations page, seeded by every confirmed linked version of that title instead of just one. Cross-extension genre search rows now search by the group's combined tags, not one version's tags alone. Versions already in the group never appear as recommendations. The old single-grid group recommendations screen was removed.
        - "Mark as seen" is renamed "Not interested" to honestly describe what it does — the title still stays hidden from For You and group recommendations, but similar manga are now also mildly deprioritized (much less strongly than Dislike). Your existing seen list is unaffected; nothing needs to be re-marked.

        ##### Fixed
        - `RecommendationCandidateVisibilityPolicyTest` and two other test classes that build a favorite manga no longer fail with an unrelated Injekt error — the whole recommendation test suite is clean again.
        - For You no longer gives up on a source after one overly strict tag search — it now tries up to three progressively looser attempts (same shared policy grouped recommendations use) before marking a source as having no results, and no longer "locks in" a search strategy that produced zero results.
        - "For You search compatibility" checks (missing/outdated/re-check all) now run as a background job, the same way full Source Evaluation does. Leaving the Source Evaluation screen no longer stops a check in progress — it keeps running, shows its own notification with progress, and you can tap the notification or reopen Source Evaluation to see current progress or cancel it.
        - Source Evaluation and For You search compatibility run one at a time. If you start one while the other is active, Komikku asks you to wait so the two checks don’t install and remove the same extensions at once.

        ## KMK-Recs v0.7.42-fix2


        #### What's Changed

        ##### New
        - a "Recheck outdated" action lets you re-check only sources with stale results, without re-running every source like "Re-check all" does.

        ##### Fixed
        - Source Evaluation's sort menu no longer offers "Search reliability" — that sort ordered a field the app never actually measures. It's replaced with "For You compatibility", which truthfully orders sources by their real search-compatibility result: current good results first, then weak, then no-matches, then errors, then outdated results, then not-yet-checked, then ineligible sources last.
        - a source whose search-compatibility result is out of date (an older scoring version, or expired) now clearly shows "Outdated - recheck" instead of silently displaying its old result as if it were still current.
        - "Re-check all" now actually rechecks every eligible source, including ones with outdated results — previously it could silently skip them.
        - Best Fit sort no longer uses the retired "search reliability" figure as a tie-breaker; it now uses the real current search-compatibility result as a true tie-breaker, only after catalogue fit is equal.

        ## KMK-Recs v0.7.42-fix1


        #### What's Changed

        ##### Fixed
        - the manual "Check search compatibility" / "Re-check all" actions and diagnostics counts in Source Evaluation now use the exact same eligibility rules as automatic evaluation. A source with inconclusive catalogue evidence is no longer skipped by the manual check just because its individual verdict looked unfavorable.
        - search compatibility results computed before this update are now automatically re-checked instead of silently being treated as still current.
        - Source Evaluation rows no longer show a misleading "search 0%" figure — that field was never a real search measurement. Rows now show catalogue metadata confidence instead.

        ## KMK-Recs v0.7.42


        #### What's Changed

        ##### Improved
        - Source Evaluation now scores catalogue fit (Popular/Latest samples) separately from search compatibility, instead of pooling both into one number. The redundant, less accurate tag-search probe that used to run inside Source Evaluation was removed — search compatibility is measured only by the dedicated probe, and its results are now labeled "For You search: Good/Great/…" instead of the misleading "Recommendations: Good/Great/…".
        - Catalogue-fit matching now uses the exact same taste-matching logic as For You itself, including tag aliases and blocked-tag hard exclusion, instead of a simpler approximation.
        - A source with sparse Popular/Latest tag metadata is no longer penalized as a poor fit — a new confidence signal tracks how much usable tag data was actually sampled, and a source with inconclusive catalogue evidence is still checked for search compatibility rather than being silently skipped.
        - Existing Source Evaluation results are automatically treated as outdated and eligible for reassessment, since the scoring rules changed.

        ## KMK-Recs v0.7.41


        #### What's Changed

        ##### Improved
        - Cancellation is never recorded as a failed retry.

        ##### Fixed
        - cached and remembered candidates now obey exactly the same visibility rules as live results. A manga hidden by the minimum-chapter filter, or that is known/rated/seen/favorited/disliked, can no longer reappear just because it came from the cache or discovery memory.
        - group-seeded recommendations no longer run short. Hidden candidates (already in library, rated, seen, below the chapter minimum, or part of the seed group) no longer use up the 20-result budget — the search keeps scanning bounded chunks until it collects 20 visible results or exhausts its safe limits.
        - discovery retry state is now truthful. A page that used up all its retries is recorded as permanently exhausted (keeping its diagnostic) instead of a generic error, and a due retry of the final page (page 20) can run while a brand-new page past the cap (page 21) is never created.
        - unknown extension errors are now treated as permanent rather than retried forever. Only genuine connectivity, I/O, and timeout failures are retried; HTTP 4xx and unexpected extension crashes stop after one record.

        ## KMK-Recs v0.7.40


        #### What's Changed

        ##### Improved
        - Discovery retry: transient network failures (timeout, no connection, I/O errors) on additional-page probes now record retry metadata (attempt count, next-retry timestamp, failure kind) and are retried with bounded exponential backoff (5 min → 10 min → 20 min, capped at 24 hours, max 3 attempts). HTTP 4xx errors and UnsupportedOperation are recorded as permanent and not retried.
        - Discovery timeout: additional-page probes are now bounded to 20 seconds. A timeout is recorded as a retryable failure so the page is retried on the next refresh.
        - Group-seeded recommendations now use the user's real language preference, source priority order, and liked/disliked source exclusions — the same source selection logic that For You uses — instead of always searching all English sources without priority or exclusions.
        - Group-seeded recommendations now apply the full For You visibility filter (favorites hidden, rated hidden per visibility setting, seen manga hidden, known manga hidden when enabled, min-chapter threshold) using a shared policy object.
        - For You and group-seeded recommendations now share `RecommendationSourceSelector` and `RecommendationCandidateVisibilityPolicy` so both flows produce consistent results.

        ##### Fixed
        - extra-page discovery candidates were dropped when For You memory was empty — they are now merged and ranked with the same path as page-1 and remembered candidates, so no valid candidates are silently lost.
        - the same merge defect applied to the cached path — the early-return short-circuit on empty memory has been removed from both paths.

        ## KMK-Recs v0.7.39


        #### What's Changed

        ##### Improved
        - For You rolling discovery: each refresh now tracks which pages were evaluated in a new `recommendation_discovery_progress` table (migration 57). Empty, filtered, and error pages are recorded so they are not retried on every refresh — only unevaluated pages are probed.
        - Discovery advances progressively: after page 1 is evaluated, page 2 is probed on the next refresh; after page 2, page 3; and so on up to 20 pages per source/query before the discovery path is considered exhausted.
        - Reset For You discovery history now also clears the progress table so discovery restarts from page 1 on the next refresh.
        - Rated group recommendations remain unchanged (full cross-source group seeding was already implemented in v0.7.38 via GroupRecommendationSeedBuilder).

        ## KMK-Recs v0.7.38


        #### What's Changed

        ##### Improved
        - For You discovery memory: discovered candidate manga are now remembered between refreshes. On the next For You refresh, remembered candidates are merged with newly discovered ones and re-ranked against the current taste profile — strong past candidates are not lost just because they didn't appear in the latest batch.
        - Additional page discovery: after page-1 results are recorded, For You now probes page 2 (and page 3 on subsequent refreshes) to expand the candidate pool beyond what a single search page returns. Each additional page is bounded to 20 new candidates.
        - Group-seeded recommendations: the recommendation seed is now built from ALL confirmed linked versions of a manga, not just the one being viewed. Sparse group members (fewer than 2 local genres) are enriched with live metadata — bounded to 8 members, 5 seconds per member, 20 seconds total — before the weighted tag seed is computed. Tags contributed by more group members receive higher weight in scoring.
        - Group seed scoring: a new GroupSeedRecommendationScorer adds a seed-tag score on top of the personal taste score — tags that appear across 2+ group members score 1.0 (strong match), single-member tags score 0.3 (weak match), both scaled by the tag's group weight.
        - Reset For You discovery history: new button in Recommendation Settings → Management clears all remembered For You candidates without affecting ratings, seen manga, or source settings.

        ## KMK-Recs v0.7.37


        #### What's Changed

        ##### Improved
        - Group-seeded recommendations no longer stay on the loading spinner indefinitely. The total load time is now bounded by a 45-second screen timeout; if time runs out with partial results they are shown, and if none are found the screen shows the empty state.
        - Localization of each candidate (NetworkToLocalManga) now has a 5-second per-candidate timeout. Candidates that take too long are skipped without blocking subsequent results.
        - The screen now stops early once 20 results are collected rather than continuing to query all remaining sources and plans.
        - Reduced source and candidate caps to values appropriate for a quick single-manga drill-down: 5 sources max, 8 raw candidates per source.
        - Source-aware deduplication: candidates are now keyed by (sourceId, url) pairs instead of url alone, so the same path on different sources is no longer incorrectly merged.
        - Cross-source link group rating exclusivity: if a confirmed linked group contains members with different ratings (e.g. one version Loved, another Liked), the group now appears in only one rating tab — the tab that matches the most-recently-updated member's rating. Previously, both tabs could show the same grouped manga.
        - CancellationException is now re-thrown inside the per-source try/catch so navigating away from the screen correctly cancels the in-flight recommendation load.

        ## KMK-Recs v0.7.36


        #### What's Changed

        ##### Improved
        - Rated Manga UI parity: Liked and Disliked manga screens now share the full Loved Manga feature set — sort chips, group-duplicates toggle, version badges, cross-source link management, and export. Export filenames are rating-appropriate (kmk_liked_manga.json, kmk_disliked_manga.json).
        - Discoverability: each Loved/Liked card shows a small Explore icon overlay (top-left) that opens "Recommendations from this" without requiring a long-press. Long-press still works as a shortcut. Disliked cards omit the overlay to avoid confusing semantics.
        - Library toolbar shortcuts: Loved Manga, Liked Manga, and Disliked Manga are now accessible from the Library overflow menu, not only from Browse > For You.

        ##### Fixed
        - Crash fix: group-seeded recommendations no longer crash when tapping a result. All candidates are now localized via NetworkToLocalManga before being shown, so MangaScreen always opens a valid local DB id. Candidates that fail localization are silently skipped.

        ## KMK-Recs v0.7.35


        #### What's Changed

        ##### Improved
        - Rated Manga: "Liked" and "Disliked" views accessible from the For You toolbar (thumbs-up and thumbs-down icons). Show manga rated LIKE or DISLIKE respectively; same installed-source filter and grid as Loved Manga.
        - Group-seeded recommendations: long-press any Loved Manga card to open "Recommendations from [title]" — searches installed sources using the seed manga's genre tags (boosted in the taste profile), filters out the seed group members from results.

        ##### Fixed
        - `NetworkOnMainThreadException` crash in the recommendation-quality probe — all source calls (`getFilterList`, `getSearchManga`, `getMangaDetails`) now run on the IO dispatcher. The exception is classified as an internal probe error and does not reduce source quality scores.

        ## KMK-Recs v0.7.34


        #### What's Changed

        ##### Improved
        - Source Evaluation: per-source error category labels on rec-quality ERROR rows (e.g. "Ext not found", "Install failed", "Search timed out") so the failure type is visible without expanding the error detail (C1).
        - Source Evaluation: "Retry" button in the post-run summary card when the run ended due to connectivity loss, allowing one-tap restart without resetting results (C2).
        - Source Evaluation: profile-changed banner shown when the taste profile has grown by 5+ entries since evaluation was last run, prompting a re-run for fresh results (C3).

        ## KMK-Recs v0.7.33


        #### What's Changed

        ##### Improved
        - Best Version compare: fullscreen page dialog state survives screen rotation and back-stack navigation via three rememberSaveable primitives (I1).
        - Best Version compare: tap to dismiss fullscreen preview when zoomed at 1× (I2).
        - Best Version compare: per-thumbnail Fit/Crop toggle button using ContentScale.Fit or ContentScale.Crop so narrow covers display correctly without cropping (I3).

        ## KMK-Recs v0.7.32


        #### What's Changed

        ##### Improved
        - For You source stats: 30-day rolling window for fit labels — recent run rates are preferred over all-time rates when at least 3 runs have occurred in the last 30 days, giving more accurate Great/Good/Mixed/Error labels as source quality changes over time (D1).
        - For You source stats: tracks how many times each source contributed manga to the final Top Picks row, surfaced in the SourceFitStats as topPicksContributionCount (D2).

        ## KMK-Recs v0.7.31


        #### What's Changed

        ##### Improved
        - Recommendation Settings: configurable enrichment cap — the number of candidate manga per source enriched with full metadata can now be set to 1/2/3/5/10/15/20 (default 5). Boosted sources always get 2× the cap. Higher values are more accurate but slower (J).

        ## KMK-Recs v0.7.30


        #### What's Changed

        ##### Improved
        - Loved Manga: new "Manage Cross-Source Links" screen accessible from the app bar, showing all cross-source link groups with expand/collapse and per-link or whole-group delete (B).

        ## KMK-Recs v0.7.29


        #### What's Changed

        ##### Improved
        - Recommendation Settings source priority list: each source now shows a "Last checked: X ago" timestamp below the status label when at least one run has been recorded, using the system's relative-time formatter (A1).
        - For You screen: pull-to-refresh gesture on the recommendations list — pulling down restarts the For You run with the same settings (A2).
        - Loved Manga screen: live updates when your Loved Manga list changes in the database — ratings applied on other screens are reflected immediately without requiring a manual refresh (A3).
        - Source Evaluation safety diagnostics: quarantine/blocked-package row can now be collapsed/expanded by the user (A4).

        ## KMK-Recs v0.7.28


        #### What's Changed

        ##### Improved
        - Backup/restore: For You "Seen" dismissals are now included in Komikku backups (proto field 626). The restore is additive — any dismissals accumulated after the backup was created are preserved, never cleared. Old backups without the new field restore cleanly with no seen keys (proto default = empty list). 6 round-trip tests added in SeenMangaKeyBackupTest covering: single-key round-trip, multi-key round-trip, merge-new-keys, no-duplicate-on-overlap, empty-backup-leaves-existing-unchanged, empty-existing-produces-backup-set.

        ## KMK-Recs v0.7.27


        #### What's Changed

        ##### Improved
        - Recommendation Settings: new "Best Version History" browser in the Management section. Shows all past Best Version decisions grouped by the origin manga, with the selected source name, selected title (when different from origin), chapter used, and date confirmed. Each record can be deleted individually (removes only the quality signal — does not affect library entries, ratings, or cross-source links). The action bar has a "Clear all history" button with a confirmation dialog.

        ## KMK-Recs v0.7.26


        #### What's Changed

        ##### Improved
        - Recommendation Settings: new "Minimum chapter count" filter in the Ratings & Known Manga section. When set above 0, For You hides results whose locally-known chapter count is below the threshold (options: Off, 5, 10, 20, 50). Manga with no locally-known chapters (untracked) are never filtered so you don't miss newly-released series. Changing the setting invalidates the For You cache so results refresh on the next load.

        ## KMK-Recs v0.7.25


        #### What's Changed

        ##### Improved
        - For You now detects when the device has no internet connection before starting recommendation queries. Instead of silently failing or showing a cascade of per-source errors, the screen shows a clear "No internet connection" message with a Retry button. Tapping Retry re-checks connectivity and resumes normally if online.

        ## KMK-Recs v0.7.20


        #### What's Changed

        ##### Improved
        - For You blocked-tag filtering is now applied at query time on sources that expose TriState genre filters, not only post-fetch. When a source's filter list contains a TriState entry matching a blocked tag (by name or built-in synonym), it is set to exclude before the query runs. Post-fetch filtering always remains active as the fallback, so no recommendations slip through regardless of filter support.
        - Internal: added 7 tests for the blocked-genre query-time exclusion logic in GenreFilterMapperTest (exclude TriState, no downgrade of INCLUDE entries, no crash on missing filter, no mutation of CheckBox, forceTextOnly bypasses exclusion, built-in synonym matches blocked label, empty filterList safety).
        - Local Source: confirmed keep-excluded. Local Source (id 0) is intentionally excluded from For You source searches. A separate synthetic "Already Known" row based only on local DB metadata remains a future option if there is a clear use case.

        ## KMK-Recs v0.7.19


        #### What's Changed

        ##### Improved
        - Recommendation Settings: the source fit badge in the Source Priority list now reflects rolling history across For You runs rather than just the most recent run. After at least 3 runs, each source receives a label (Great fit, Good fit, Mixed, No matches, Often filtered, Often errors) based on its reliability, shown-rate, and average visible candidates over time.
        - Recommendation Settings: a "Suggest priority order based on fit" button appears below the source list after at least 3 sources have 3+ run history. Tapping it moves sources with the best rolling fit to the top while leaving no-data sources at the bottom. You can reorder further after applying.
        - Internal: rolling source fit stats (run count, shown/no-match/filtered/error/hidden-by-duplicate counts, total visible candidates, timestamps) are now persisted in a preference after each For You run. The accumulator skips Disabled/OutsideAttemptLimit statuses so only actually-searched sources are counted.

        ## KMK-Recs v0.7.18


        #### What's Changed

        ##### Improved
        - Source Evaluation: if the device loses connectivity mid-batch, the runner now stops cleanly with a "Connection lost mid-run" status rather than hanging or failing with a generic error. Extensions already completed are saved; the options section re-appears so you can retry when back online.
        - Source Evaluation: extension repositories unavailable at startup (empty available-extension list after candidates load) now surface a non-blocking "Extension list unavailable" info card so the cause of zero candidates is clear.
        - Source Evaluation: the Management section now shows "Clear N dismissed suggestion(s)" and "Clear N disliked suggestion source(s)" buttons when hidden suggestions exist, allowing recovery without navigating to Settings.
        - Source Evaluation: blocked packages that have a newer available version now show a "Newer version available — remove block to test" hint in the Blocked Packages dialog so you can decide whether to re-test.
        - Localization: all remaining hardcoded English strings in the Source Evaluation screen error display have been moved to typed ScreenErrorKey variants backed by KMR string resources (candidate load failure, offline error, crash recovery message).

        ## KMK-Recs v0.7.17


        #### What's Changed

        ##### Improved
        - Bundle import: when multiple available extensions could match a missing source (same package name, different signing keys), the import preview now shows an "Ambiguous source" badge and lists each candidate with its own install button so you can choose which one to install. Previously the first match was silently picked.
        - Source Evaluation: installer mode descriptions (Private, Shizuku, Current) are now localization strings. The copy has been clarified: Private describes silent internal cleanup; Shizuku explains system-package install and Android uninstall prompts; Current explains confirmation dialogs per install/uninstall.
        - Localization: all remaining hardcoded user-visible English strings in the bundle import and source evaluation installer flows have been moved to KMR string resources.
        - Internal: added 6 tests for the new bundle source ambiguity resolver (resolveAvailableExtension: NotFound when no pkgName, NotFound when no match, Unambiguous on exact pkgName+sigHash, Ambiguous on multiple pkgName+sigHash, pkgName-only fallback when sigHash unmatched, Ambiguous on pkgName-only with multiple extensions).

        ## KMK-Recs v0.7.16


        #### What's Changed

        ##### Improved
        - Backup: Best Version quality signals (your "Best Version" picks across sources) are now included in backups and sync. Picks restore by origin+selected source identity; duplicates are skipped.
        - Backup/Sync: Fixed cross-source manga link groups missing from device sync payload — they were backed up correctly but not synced between devices.
        - Source Evaluation: switching to Shizuku or Current installer mode now resets the one-time consent so the risk notice re-surfaces when the risk profile changes.
        - Source Evaluation: after a Shizuku or Current-mode run, extensions that could not be cleaned up silently now show an "Uninstall N left-behind extension(s)" button in the summary card so you can trigger the system prompts in one tap without going to Browse > Extensions. Previously the cleanup count was shown but the status was never accurately recorded — both bugs are now fixed.
        - Source Evaluation: if the app stopped during a check and left an extension installed, reopening Source Evaluation shows a warning with an "Uninstall leftover extension" button.
        - Internal: added migration round-trip tests (KmkMigrationTest — 9 execution tests against real in-memory SQLite, 4 structural tests), proto collision tests (TasteBackupRoundTripTest — 5 new tests covering proto fields 620–625), and OCR backup exclusion tests (KmkOcrExclusionTest — 3 structural tests confirming OCR text is never included in backup or sync payloads). Bundle import now throttles metadata fetches at 200ms per item during bulk adds.

        ## KMK-Recs v0.7.15


        #### What's Changed

        ##### Improved
        - Source Evaluation: evidence strength labels (Strong evidence, Moderate evidence, Weak evidence, Low confidence) and verdict badges (Strong Fit, Worth Trying, Neutral, Weak, Poor Search, Explicit, Ecchi, Rejected, Error, Review) are now localization strings instead of hardcoded English.
        - Source Evaluation: last-evaluated age label (Last evaluated today / Last evaluated N days ago) is now a localization string.
        - Loved Manga: when "Group clear duplicates" is on but no clear duplicates are found, a compact note ("No clear duplicates found.") is shown so it is clear the control is working.

        ## KMK-Recs v0.7.14


        #### What's Changed

        ##### Improved
        - Recommendation Settings: removed the redundant "Daily recommendations" header above the language selector (the language selector IS the daily rec control).
        - Recommendation Settings: source fit badge labels ("Great fit", "Good fit", "Low fit", etc.) and suggestion expand/collapse buttons are now using localization strings instead of hardcoded English.
        - Recommendation Settings: added a compact hint below the hide-known-manga toggle: "Refresh For You after changing ratings, tags, source preferences, or known-manga settings."
        - Same manga matching: preselect setting summary now notes "Turn off if a source returns too many wrong matches."
        - Source status ordering in Recommendation Settings: verified correct — sources with results, then no results, then disliked. Tests already covered this.
        - Same-manga matching settings verified: Love/Like/Dislike/Seen/Favorite/Best-version searches all read the cap and preselect preferences. Normal global search is not capped.
        - Loved Manga: added sort options (Most recent, Oldest first, Title A–Z, Source). Sort applies before grouping.

        ## KMK-Recs v0.7.13


        #### What's Changed

        ##### Improved
        - Recommendation Quality checks now enrich raw search results with manga details before scoring. Many extensions return search results without genre/tag metadata; the check now fetches details for up to 5 candidates per query plan so the scorer can see actual tags. This matches how For You already works and prevents good sources from being falsely marked as weak or no-matches.
        - Recommendation Quality checks now show a compact diagnostics summary after running: how many sources were checked, how many had install/load issues, how many had search errors, how many had no results, how many were weak, and how many were good recommenders.
        - Recommendation Quality rows now show a subdued reason for No matches and Weak outcomes (not just Error). For example: "Search returned no results for taste profile tags" or "3 result(s) had no genre even after enrichment".
        - Source Evaluation failure categories are now classified: install/load issues and search errors are counted separately in the diagnostics summary.

        ## KMK-Recs v0.7.12


        #### What's Changed

        ##### Improved
        - Recommendation Quality error results now show a brief reason in red below the quality label. Previously every failure showed only "Error" with no detail. Now the reason is visible — for example "Install failed or timed out", "Extension not found in available sources", or the specific search error from the probe.
        - Recommendation Settings reorganized per Phase 6/7 plan: Daily recommendations at top (language selector), then Ratings and known manga, Tags, Source priority, Same manga matching (moved up from below Sources To Try), Source status, Management (Sources To Try and cleanup actions), and Experimental — Source Evaluation at the bottom.
        - Source Evaluation section in Recommendation Settings is now labeled "Experimental — Source Evaluation" to clarify it is an advanced tool separate from daily recommendation controls.

        ##### Fixed
        - Fixed: stale v0.8.0 version markers in source comments corrected to v0.7.11.

        ## KMK-Recs v0.7.11


        #### What's Changed

        ##### Improved
        - Source Evaluation now requires a one-time acknowledgment before the first run. A warning dialog explains that evaluation temporarily installs extension packages, runs network probes, and then attempts to remove them. After acknowledging, the dialog does not appear again.
        - "View evaluation warning" button (next to Copy Diagnostics in Source Evaluation) lets you re-read the warning at any time without starting an evaluation. Tapping "I understand, continue" from this path never starts evaluation.
        - After an evaluation batch completes, the summary now shows a warning in red if any extensions could not be cleaned up automatically and need a manual uninstall from Browse > Extensions.
        - "Reassess updated extensions" and "Continue next batch" now show the same first-run consent dialog before starting, so the warning is always seen before any install/probe work begins.

        ##### Fixed
        - Fixed: confirming the warning from "View evaluation warning" no longer accidentally starts evaluation.

        ## KMK-Recs v0.7.10


        #### What's Changed

        ##### Improved
        - Non-installed promising sources are now resolved from the complete available extension repository, temporarily installed, probed, and cleaned up as intended.
        - Installed extension matching is now more robust: the app tries exact sig+pkg, then pkg-only, then sig+name, then name+lang before reporting an error, so extensions that had a signing key change are still found.
        - Source lookup within an installed extension is now more robust: the app tries exact source id, then name+lang, then name, then normalized name+lang, then normalized name before reporting an error.
        - Error messages now identify the specific stage that failed (available list unavailable / extension not found / extension match ambiguous / install failed / source not found after install / etc.) instead of collapsing all failures into a generic error.

        ##### Fixed
        - Fixed Recommendation Quality checks for Strong Fit and Worth Trying sources. Previously, running "Evaluate recommendations" when no evaluation batch had been run in the current session caused every non-installed promising source to immediately become an Error with "Extension not found in available sources". Now the full available extension list is loaded directly from the extension manager instead of relying on the screen-local candidate pool.

        ## KMK-Recs v0.7.9


        #### What's Changed

        ##### New
        - Added defensive state handling: if a selected Best Version key no longer resolves to a real candidate, the dialog is dismissed automatically rather than rendering an empty or broken state.

        ##### Improved
        - Sampled page thumbnails in the Best Version preview are now tappable. Tap any thumbnail to open it fullscreen.
        - Fullscreen page preview supports pinch-to-zoom and pan. Close with the close button or back.
        - Closing fullscreen preview returns to the comparison screen with all previews, candidates, and selected chapter intact.

        ##### Fixed
        - Fixed the Cancel button in the Best Version migration confirmation dialog. Pressing Cancel now correctly closes the dialog and returns to the comparison screen. Previously, Cancel set a fake sentinel key that kept the dialog stuck open.

        ## KMK-Recs v0.7.8


        #### What's Changed

        ##### New
        - Added Find best version in the rating menu on manga detail pages. Use it to search for the same manga across installed sources, visually compare sampled chapter pages, and migrate or copy to the better version.

        ##### Improved
        - Recommendation Quality checks now work for promising sources (Strong Fit, Worth Trying) that are not currently installed. The app temporarily loads the extension to run the check, then cleans it up silently.
        - Errors in the Recommendation Quality section now reflect the real failure reason — install failure, source not found, probe error — instead of marking every non-installed source as "Error".
        - Source Evaluation installed-extension display now updates immediately after extensions are installed or uninstalled, without needing to reopen the screen.
        - Recommendation Settings source priority list now updates immediately after extensions are installed or uninstalled, without needing to restart the app.
        - Choose a chapter and preview a sample of pages side by side from each candidate source before deciding.
        - Migrate or copy to the selected better version — chapter history, categories, tracking, and downloads are preserved using Komikku's existing migration behavior.
        - Configure how many results to show per source for same-manga searches (1, 2, 5, or 10) in Recommendation Settings > Same manga matching. This applies to Love/Like/Dislike/Seen/Favorite/Best-version searches. Normal global search is unaffected.
        - Configure whether same-manga results start selected or unselected by default.
        - Configure preview sample size (2, 5, or 10 pages) and whether early pages are skipped in the preview.

        ## KMK-Recs v0.7.7


        #### What's Changed

        ##### Improved
        - Installed evaluation rows can now be shown or hidden without reopening Source Evaluation. When installed rows are hidden, the toggle shows "Show installed". When installed rows are visible, the toggle shows "Hide installed". Tapping it again immediately hides installed rows.
        - Promising sources (Strong Fit and Worth Trying) now have a visible Recommendation Quality section in Source Evaluation. The section shows how many promising sources have not yet been checked and provides an "Evaluate recommendations" button to run recommendation-quality checks for those sources directly from the screen. A "Re-check all" option re-runs checks for all promising sources including already-checked ones.
        - Recommendation-quality results are now easier to see. Promising rows without a result show "Recommendations: Not checked" so it is clear a check is available but has not run yet.

        ## KMK-Recs v0.7.6


        #### What's Changed

        ##### Improved
        - Source Evaluation batches now support continuation. After a batch completes, a "Continue next batch (N remaining)" button appears to evaluate the next slice without restarting from scratch. Progress is stored per filter fingerprint and expires after 7 days.
        - Past evaluation results now hide extensions that are currently installed by default. Use "Show installed" to reveal them. A "Hidden installed: N" count shows how many are hidden.
        - Source Evaluation now runs a second-stage recommendation-quality probe for STRONG_FIT and WORTH_TRYING sources. The probe queries each source with your top taste tags, scores the raw results against your profile, and stores a verdict (Great / Good / Mixed / Weak / No matches / Error / Too little evidence). Results appear as a third line on each past evaluation row.

        ## KMK-Recs v0.7.5


        #### What's Changed

        ##### New
        - Add selected manga to your library directly from the import preview. Duplicate and category behavior matches Komikku's existing library flows.

        ##### Improved
        - Export Top Picks, For You source rows, and Loved Manga as a shareable JSON bundle. Use the menu in the For You tab, Top Picks screen, or Loved Manga screen.
        - Import a recommendation bundle from a JSON file. Go to Settings > Data storage > Import recommendation bundle.
        - The import preview shows each manga's status: ready to add, already in library, missing source, or needing manual review.
        - If the bundle requires an extension that is not installed, Komikku offers to install it directly from the import preview.

        ## KMK-Recs v0.7.4


        #### What's Changed

        ##### New
        - Added SourceRecommendationFitEligibility and SourceRecommendationFitScorer pure helpers. These enable future bounded recommendation-quality probing for STRONG_FIT and WORTH_TRYING sources only. Actual probe execution is deferred.

        ##### Improved
        - Source Evaluation now records which extension version was installed at evaluation time. If a new version of the extension is released, the Source Evaluation screen shows a notice with the count of updated extensions and a "Reassess updated extensions" button to re-evaluate them.

        ##### Fixed
        - Fixed stale documentation: Favorite other versions and alternate-title cross-extension matching were incorrectly marked as deferred. Both are fully implemented as of v0.7.0.

        ## KMK-Recs v0.7.3


        #### What's Changed

        ##### Improved
        - Loved Manga now hides entries from sources that are no longer installed.

        ## KMK-Recs v0.7.2


        #### What's Changed

        ##### Improved
        - Improved Loved Manga duplicate grouping by using confirmed matching versions first.
        - Group clear duplicates now handles more same-manga versions while avoiding title-only merges.

        ## KMK-Recs v0.7.1


        #### What's Changed

        ##### Improved
        - Seen other versions now remains available after marking the current manga as seen.

        ##### Fixed
        - Fixed a crash when opening Seen other versions from manga details.

        ## KMK-Recs v0.7.0


        #### What's Changed

        ##### New
        - Added Loved Manga view: tap the heart icon in the For You tab to see all manga you have rated Love, sorted by most recently loved.

        ##### Improved
        - Enable "Group clear duplicates" in the Loved Manga view to collapse the same manga from multiple sources into one entry. Grouping uses exact title and description matching — no taste ratings are deleted or merged.
        - A version count badge shows on grouped entries when multiple sources have the same manga.

        ## KMK-Recs v0.6.20


        #### What's Changed

        ##### New
        - Added "Reassess sources" button in Source Evaluation to re-evaluate sources against your current taste profile at any time.
        - Added a Source management section in Source Evaluation with options to reset disliked sources, reset the reassessment baseline, and clear the seen manga list.
        - Added "Mark as seen" action to the rating menu on manga detail pages. Marking a manga as seen removes it from For You recommendations without affecting your taste ratings.
        - Added "Seen other versions" action in the rating menu to mark alternate versions of a manga across extensions as seen using the same cross-extension matching workflow.

        ##### Improved
        - Recommendation Settings now shows source status grouped as: sources with results first, sources with no results below them, and disliked sources last.
        - Source Evaluation now tracks how many manga ratings have been added since the last evaluation. When 100 or more new ratings are counted, a prompt appears recommending reassessment.
        - Source Evaluation past results now show evidence strength (Strong, Moderate, Weak, Low confidence) and how long ago each source was last evaluated.
        - Marking manga as seen invalidates the For You recommendation cache so changes take effect on the next refresh.

        ## KMK-Recs v0.6.19


        #### What's Changed

        ##### New
        - Added a low-confidence warning when the taste profile does not have enough rated manga or tags for reliable personalized scoring. Evaluation still runs, but source-fit scores may be less accurate.

        ##### Improved
        - Source Evaluation now continues running in the background after leaving the screen. A foreground notification shows the current extension being evaluated. Tapping the notification opens the Source Evaluation screen directly.
        - Shizuku setup controls are now hidden by default when using Private (recommended) or Current installer. They appear automatically when Shizuku mode is selected, and can be expanded with a "Shizuku setup" link.
        - Quarantined extensions and blocked extension packages are no longer shown as prominent cards at the top of Source Evaluation. They are now accessible via a compact "Safety diagnostics" section below the evaluation options.
        - Candidate count now shows "N unassessed extensions remaining" when skip-already-evaluated is on, making it clear how many extensions still need evaluation.
        - Starting evaluation now shows an error message when the device has no internet connection instead of silently doing nothing.

        ## KMK-Recs v0.6.18


        #### What's Changed

        ##### New
        - Added package-level extension load quarantine: known crash-causing extensions are now blocked before their code is loaded into Komikku, preventing native SIGSEGV crashes at startup.
        - New "Blocked Extensions" card in Source Evaluation shows which packages are blocked, with "Allow again" option per-package and "Allow all" to remove all blocks.

        ##### Improved
        - Digital Comic Museum is now blocked from loading (removable from Source Evaluation > Blocked Extensions if you want to re-enable it after uninstalling and reinstalling a fixed version).
        - Source Evaluation diagnostics now include blocked package count and static guard status.

        ## KMK-Recs v0.6.17


        #### What's Changed

        ##### New
        - Added a removable quarantine seed for Digital Comic Museum, based on repeated native crash logs showing it in the fatal network stack.

        ##### Improved
        - Source Evaluation crash recovery now runs during app startup, so a crashing extension can be quarantined before you reopen the Source Evaluation screen.
        - Improved unsafe-extension guidance: the Quarantined Extensions dialog now explains that if a quarantined installed extension still crashes Komikku outside Source Evaluation, you should uninstall or disable it manually from the Extensions screen.

        ## KMK-Recs v0.6.16


        #### What's Changed

        ##### New
        - Added "Copy Diagnostics" button to Source Evaluation for sharing state info when investigating issues.

        ##### Improved
        - Source Evaluation now survives fatal native crashes (SIGSEGV / stack overflow) from extension code. A probe marker is written to SQLite before each risky network call; if the process dies, the marker is detected on next screen open, the extension is quarantined, and the marker is cleared.
        - Quarantined extensions are automatically skipped in future Source Evaluation candidate selection and shown in a "Quarantined Extensions" card on the Source Evaluation screen.
        - You can view, individually remove, or clear all quarantined extensions from the Source Evaluation screen.
        - Candidate diagnostics now shows how many extensions are hidden due to quarantine.

        ## KMK-Recs v0.6.15


        #### What's Changed

        ##### New
        - Added sorting for Source Evaluation past results: Best fit (default), Newest, Source name, Extension name, Search reliability, and Explicit risk.

        ##### Improved
        - Improved Source Evaluation result rows: compact score info (fit %, search %) shown as subtitle; error messages are truncated to prevent layout issues.
        - "Clear all" on Source Evaluation past results now asks for confirmation before deleting. The dialog clarifies that only evaluation cache is cleared.

        ##### Fixed
        - Fixed Source Evaluation results stability after larger evaluation batches (50+ sources). Malformed or duplicate result rows are now sanitized before rendering, and stable Compose keys prevent list identity conflicts.

        ## KMK-Recs v0.6.14


        #### What's Changed

        ##### Improved
        - Source Evaluation now treats slow source timeouts as per-source failures instead of cancelling the whole run. A single hanging source (such as Asia2) will be marked as an error and skipped; evaluation continues with the next candidate.
        - Source priority reset is now protected by a confirmation dialog and moved out of the top bar. Tap "Restore default source order" near the Source Priority section and confirm before the order is changed.

        ## KMK-Recs v0.6.13


        #### What's Changed

        ##### New
        - Added diagnostic logging (logcat tag "KMK SourceEvaluation install:") to help verify install and cleanup paths when investigating prompt behavior.

        ##### Improved
        - Source Evaluation now uses Private installer for silent cleanup by default. Evaluated extensions are temporarily stored inside Komikku and removed automatically without any Android uninstall prompt.
        - Extensions already installed before evaluation started are detected and skipped rather than accidentally uninstalled during cleanup.
        - Choosing Shizuku or Current installer (which system-installs extensions) now shows a warning dialog before starting, with options to switch to Private or continue with Android prompts enabled.
        - Private installer chip is now labeled "Private (recommended)" to make the recommended choice clear.
        - Shizuku setup card shows "Shizuku is ready, but Private is recommended for silent cleanup" when Shizuku is selected and Private is available, and offers a "Use Private" action to switch.

        ## KMK-Recs v0.6.12


        #### What's Changed

        ##### Improved
        - Source Evaluation now evaluates the broad pool of available non-installed extensions matching your language and preferences, instead of only the small Sources To Try candidates list.
        - Candidate diagnostics: shows how many extensions are eligible, how many are hidden due to already-evaluated or explicit-content filters.
        - Shizuku UX improvements: status now distinguishes "selected and ready" from "selected but not ready yet"; Refresh status button lets you force a state re-read; screen auto-refreshes Shizuku state on resume.

        ##### Fixed
        - Fixed skip-already-evaluated filter: now correctly matches evaluations at extension level rather than source level, so evaluated extensions are properly hidden.

        ## KMK-Recs v0.6.11


        #### What's Changed

        ##### New
        - Added Shizuku setup controls to Source Evaluation: install/open shortcuts, temporary use for evaluation, stop-using action, and uninstall shortcut through Android.

        ##### Improved
        - Source Evaluation now reads real Shizuku status (installed, running, permission granted) instead of always treating Shizuku as unavailable.

        ## KMK-Recs v0.6.10


        #### What's Changed

        ##### Fixed
        - Fixed a crash when opening Source Evaluation from Recommendation Settings.

        ## KMK-Recs v0.6.9


        #### What's Changed

        ##### New
        - Added defensive fallback: if source_evaluation is temporarily unavailable, Sources To Try renders using metadata-only suggestions instead of crashing. The fallback logs the error and emits an empty evaluation list.

        ##### Improved
        - No evaluation data is deleted. No uninstall/reinstall required.

        ##### Fixed
        - updating from a pre-v0.6.8 APK no longer crashes For You / Recommendation Settings with "no such table: source_evaluation". A missing SQLite migration (47.sqm) has been added to create the source_evaluation table on upgrade.

        ## KMK-Recs v0.6.8


        #### What's Changed

        ##### New
        - Added Source Evaluation: temporarily install non-installed extensions one at a time, probe their content (popular, latest, and search results), score how well they match your taste profile, and store the verdict in the database.

        ##### Improved
        - Source evaluation verdicts are now used by Sources To Try: strong-fit sources appear at the top (score 0.90), worth-trying sources at 0.75, explicit-heavy sources are filtered when block-explicit is on, and rejected sources are hidden.
        - Evaluation uses Private installer by default so install and cleanup are silent. Shizuku and Current installer are also supported with appropriate batch-size limits.
        - The installer override is temporary — your global extension installer preference is never changed by a Source Evaluation run.
        - Batch sizes: 10, 25, 50, and 100 (100 shows a warning). 500/1000 batches are not yet implemented.
        - Explicit-heavy and ecchi-heavy verdicts remain distinct — they are never merged.
        - Open Source Evaluation from Recommendation Settings > Source Evaluation.

        ## KMK-Recs v0.6.7


        #### What's Changed

        ##### New
        - Added "Block explicit porn/hentai sources" toggle under Settings > Browse > NSFW content.

        ##### Improved
        - When enabled, clearly explicit sources (NHentai, E-Hentai, ExHentai, Pururin, Tsumino, 8Muses, HBrowse, HentaiFox, and others identified by name or package) are hidden from Browse > Sources, Browse > Extensions (available), and Sources To Try.
        - Ecchi-only sources are not blocked by this setting. Only sources with explicit hentai/porn keywords or known explicit IDs are affected.
        - Installed explicit extensions remain visible and manageable so they can be updated or uninstalled.
        - The setting is off by default; existing users are not surprised by hidden sources on update.

        ## KMK-Recs v0.6.6


        #### What's Changed

        ##### New
        - Added selective uninstall to Browse > Extensions: tap "Select extensions" in the overflow menu to enter selection mode, choose installed/untrusted extensions, then tap "Uninstall selected (N)" to uninstall them.

        ##### Improved
        - A confirmation dialog shows how many extensions will be uninstalled before proceeding. Android may ask you to confirm each uninstall separately.
        - Available (non-installed) extensions and extensions actively downloading/installing cannot be selected.
        - Cancel exits selection mode and clears the selection without uninstalling.
        - Normal extension install, update, open, trust, and update-all behavior is unchanged.

        ## KMK-Recs v0.6.5


        #### What's Changed

        ##### New
        - Added selective install to Sources To Try: tap Select to enter selection mode, choose specific suggested sources, then tap Install selected (N) to install only those.

        ##### Improved
        - Cancel exits selection mode and clears the selection.
        - Install visible suggestions remains available as the quick action.

        ## KMK-Recs v0.6.4


        #### What's Changed

        ##### Fixed
        - Fixed "Install visible suggestions" in Sources To Try: all visible suggestions now install reliably instead of stopping after the first one or two.

        ## KMK-Recs v0.6.3


        #### What's Changed

        ##### New
        - Added "Install visible suggestions" button in Sources To Try to install all currently visible suggestions in one tap.
        - Added scope note below Sources To Try explaining the difference: installed source dislikes affect For You only; Sources To Try dislikes hide future suggestions.

        ##### Improved
        - Individual install buttons are disabled while an install is in progress for that suggestion.
        - Clarified Like/Dislike accessibility labels: installed source thumbs are labeled "Like for For You" / "Dislike for For You"; suggestion thumbs are labeled "Like source suggestion" / "Dislike source suggestion."
        - Source priority ordering persistence verified: ordering tests extended to cover malformed-id robustness.

        ## KMK-Recs v0.6.2


        #### What's Changed

        ##### New
        - Added Like and Dislike controls to installed source rows and Sources To Try suggestion rows in Recommendation Settings.

        ##### Improved
        - Liked non-installed sources appear in Sources To Try even without metadata similarity, and rank above neutral suggestions.
        - Disliked non-installed sources are hidden from Sources To Try.
        - Disliked installed sources are excluded from For You recommendation searches (thumbs down = avoided, not uninstalled).
        - Dismiss remains separate from Dislike: dismiss means "not now," dislike means "avoid long-term."
        - Liked/disliked preferences persist across restarts. Changes immediately update Sources To Try and affect the next For You run.

        ## KMK-Recs v0.6.1


        #### What's Changed

        ##### Improved
        - Sources To Try is now selective: a source only appears when it has meaningful similarity to one of your already-installed sources.
        - Language, repo, base URL, and generic keywords no longer qualify a source on their own.
        - If no strong suggestions exist, the section shows an honest empty state instead of listing all available extensions.
        - Language preference changes now trigger immediate suggestion refresh.

        ## KMK-Recs v0.6.0


        #### What's Changed

        ##### New
        - Added Sources To Try in Recommendation Settings: suggests non-installed extensions worth trying for For You based on your recommendation language and installed source metadata.

        ##### Improved
        - Suggestions are labeled Potential fit or Worth trying — not proven good until installed and tested with For You.
        - Each suggestion shows the reason it was surfaced and has Install and Dismiss actions.
        - Install uses the existing extension install flow. After install, the source disappears from suggestions automatically.
        - Dismissed suggestions stay hidden until you refresh extensions.

        ## KMK-Recs v0.5.1


        #### What's Changed

        ##### Improved
        - Reduced matching results to 2 per source to keep the confirmation list tighter and reduce wrong-match risk.
        - The manga you are rating no longer appears as a candidate in the matching list.

        ## KMK-Recs v0.5.0


        #### What's Changed

        ##### New
        - Added Love other versions, Like other versions, and Dislike other versions actions to the rating menu on manga detail pages.

        ##### Improved
        - Searching for matching versions is capped per source so the confirmation list stays manageable, while normal global search remains unchanged.
        - Sources are filtered by your recommendation language preference and sorted by source priority order.

        ## KMK-Recs v0.4.4


        #### What's Changed

        ##### Improved
        - Recommendation Settings now shows when a source\'s results were hidden by duplicate handling, rather than showing it simply as matched.
        - Source statuses in Recommendation Settings now update automatically when For You finishes running.
        - Source status list now clearly labels statuses as coming from the last For You refresh.
        - Top Picks drill-down now shows a loading message when opened while For You is still running, and an empty-state message when no results are available yet.

        ## KMK-Recs v0.4.3


        #### What's Changed

        ##### Improved
        - For You now keeps filling from your source priority list so empty sources do not take up final recommendation slots.
        - Recommendation Settings now shows the latest For You status for each source, including no matches, filtered results, errors, and sources not yet reached.
        - Top Picks can now be opened to view up to 50 ranked recommendations.
        - Local KMK-Recs What\'s New now only shows user-facing recommendation changes.

        ## KMK-Recs v0.4.2


        #### What's Changed

        ##### New
        - Added local KMK-Recs What\'s New notes (this screen).

        ##### Improved
        - Top Picks duplicate matching now merges on exact title + author OR exact title + artist independently, so entries are correctly unified even when only one contributor field is shared across sources.
        - Hide known manga setting is now consistent with cached recommendations: changing the setting invalidates the cache and cached rows are filtered the same way as fresh results.

    """.trimIndent()
}
// KMK <--

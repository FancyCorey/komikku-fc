# Reading and chapter navigation

Read chapters, switch between sources, manage optional reading times, and find your last-read position.

The diagrams describe behavior in Komikku FC v0.9.3-fix2. Screenshot captions identify the build or guide each image comes from.

Jump to [timer and schedule basics](#what-changes-and-what-stays-familiar), [reader settings](#page-layout-and-controls), [completion ratings](#completion-and-rating-behavior), [last-read position](#jump-to-last-read), or [switching sources](#switch-between-sources).

## Where you find it

Tap the gear on the rating prompt, source chooser or end-of-chapter panel to change the settings for that screen. Press **Back** to return. In the **Track locally** group picker, the gear opens group settings. On a manga page, open the download menu for **Download settings**.

<p align="center"><img src="../visual-guide/v0.9.6-fix1/source-chooser-gear.png" width="260" alt="Choose another source with a settings gear at the top right and Compare sources below"></p>
<p align="center"><em>v0.9.6-fix1 · Tap the gear to change alternate source settings. Use the magnifying glass to search instead.</em></p>

- **Timer:** open the timer action inside the reader.
- **Schedule:** open it from the timer dialog or **Settings > Reader > Reading schedule**. Turn it on to apply your chosen times.
- **Completion rating:** configure **Settings > Recommendations > Groups and ratings**. An eligible rating offer appears after you leave the reader.
- **Jump to last read:** look in the manga toolbar when a valid reading position exists in the displayed chapter list.

<p align="center"><a href="../diagrams/guide-flows/reading/where-you-find-it.svg"><img src="../diagrams/guide-flows/reading/where-you-find-it.svg" width="480" alt="Find layout in Reader settings, the timer in the reader, chapter position on the manga and Undo in History."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/settings.png" width="280" alt="Settings screen with the Reader entry"></p>
<p align="center"><em>v0.9.3 development build · Open Reader for layout, navigation and schedule settings.</em></p>

## What changes and what stays familiar

**Opening a saved manga in Fix 1.** If chapters are already on your device, you can start browsing them while the extension loads. Once the source is ready, its name and available actions update on the same page. If you use cover colors, the page starts with the app’s colors and changes to the cover palette when it’s ready.

These controls are optional. When disabled, they do not restrict ordinary reading. Dismissing a timer or schedule message does not change chapter progress or bypass an active restriction.

The schedule entry in the reader opens the same choices found under **Settings > Reader**, so there is only one place to manage the schedule. Changes are saved with the app's other settings.

**Reading schedule** lets you choose days and time windows, then either block reading during those windows or allow reading only during them. In Settings, turn on Enable reading schedule to open Configure schedule. In the reader’s schedule dialog, choose Save to apply the changes. If an allowed period ends while you are already reading, you can finish that chapter; a new chapter waits until reading is allowed again.

The **manual timer** is separate from the schedule. It counts active reading time rather than time spent with the app in the background. The timer dialog has three sections:

- **How long**: pick a preset or a custom number of minutes.
- **Warn me before time is up**: choose the warnings.
- **When time is up**: choose **Let me finish the current chapter**, and optionally **Allow one extra chapter after that**.

These choices apply from the moment you start the timer. The extra allowance, when enabled, is for one next chapter reached by normal forward reading, not arbitrary chapter-list jumps. A timer allowance does not override a schedule restriction.

<p align="center"><a href="../diagrams/guide-flows/reading/what-changes-and-what-stays-familiar.svg"><img src="../diagrams/guide-flows/reading/what-changes-and-what-stays-familiar.svg" width="478" alt="Use the timer for a reading duration or set a schedule for recurring time windows."></a></p>

<p align="center"><img src="../visual-guide/v0.8.25/reader-schedule-enable-switch.png" width="280" alt="What changes and what stays familiar — Turn the schedule on only when you want it"></p>
<p align="center"><em>v0.8.25 development build · Turn the schedule on only when you want it.</em></p>

## Page layout and controls

Open **Settings > Reader** to change the default reading mode and its controls. Paged, Long strip, and Long strip with gaps sections have their own options; changing a scrolling gesture does not change the paged reader's gesture setting. Some options are unavailable until a related setting is enabled.

Use the sections below to look up a particular control.

<p align="center"><a href="../diagrams/guide-flows/reading/page-layout-and-controls.svg"><img src="../diagrams/guide-flows/reading/page-layout-and-controls.svg" width="480" alt="Choose paged reading, a continuous strip or a strip with gaps."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/reader-layout.png" width="280" alt="Page layout and controls — Choose a default reading mode and tap layout"></p>
<p align="center"><em>v0.9.3 development build · Choose a default reading mode and tap layout.</em></p>

| Setting | What it changes |
| --- | --- |
| Double tap animation speed | Chooses how quickly the view moves when you zoom with a double tap. It does not make pages download faster. |
| Show reading mode | Briefly shows the current reading mode when you open the reader. |
| Show tap zones overlay | Briefly shows the areas you can tap for navigation when you open the reader. It does not change the tap layout itself. |
| Smaller tap zones | Makes the navigation areas smaller in supported tap layouts, leaving more room for opening the reader menu. It does not resize the manga page. |
| Force horizontal seekbar | Uses the horizontal page-position bar instead of the vertical bar. The vertical-bar placement options are unavailable while this is enabled. |
| Show vertical seekbar in landscape | Allows the vertical page-position bar when the screen is sideways, unless the horizontal bar is forced. |
| Left-handed vertical seekbar | Places the vertical page-position bar on the other side. This does not reverse the chapter's reading direction. |
| Wide images zoom mode | Chooses how the paged reader's automatic wide-image zoom works: fit the image height or use double the starting scale. Enable wide-image zoom with a compatible image scale setting first. |
| Disable zoom in | Limits zooming in within the paged reader. Its Double tap to zoom option is unavailable while this is enabled. Long strip has separate gesture controls. |
| Smart scale on wide screen | In the Long strip reader, choose Fit screen or a target page proportion. On a wide display, a target proportion can narrow the reading area; it does not stretch the artwork or improve the original image resolution. |
| Apply Smart scale to Long strip with gaps | Allows that scaling choice in the continuous vertical mode with gaps as well. It is off by default. |
| Pinch to zoom | Enables or disables two-finger zoom in the Long strip reader. Double tap to zoom is a separate choice. |

For other reader adjustments, use the relevant section:

- **Display** controls rotation, background, fullscreen, keeping the screen awake, and the page number.
- **E-Ink** controls page-change flashes and their duration, interval, and color. These are display choices, not image-quality improvements.
- **Reading** controls skipping already-read, filtered, or duplicate chapters and showing chapter transitions.
- **Paged** and **Long strip** control tap layouts, page scaling, border cropping, zoom, page transitions, and handling wide or double pages. Splitting double pages and rotating them to fit are alternative choices; enabling either turns the other off.
- **Long strip with gaps** controls page-sized tap scrolling and border cropping for that mode.
- **Navigation** controls volume-key navigation and its direction. **Actions** controls long-press actions and separate manga folders for saved images.
- **Page downloading** controls preloading, simultaneous page downloads, and cache size. These can affect data use and storage; they cannot repair an unavailable source.

Check the page and navigation behavior after changing a setting. A zoom or scaling choice does not replace comparing the actual pages from different sources; see [Versions](versions.md).

### Display

Under **Settings > Reader > Display**, choose how the reader uses your screen:

| Setting | What it changes |
| --- | --- |
| Default rotation | Chooses the reader's starting screen orientation. |
| Background color | Chooses the area behind the pages: black, gray, white, or automatic. It does not recolor the artwork. |
| Fullscreen | Hides the system bars while reading. |
| Show content in cutout area | Allows fullscreen content in the screen area around a camera cutout. This choice is available only on a screen with a cutout while Fullscreen is enabled. |
| Keep screen on | Keeps the display awake while the reader is open. |
| Show page number | Shows your page position while reading. |

<p align="center"><a href="../diagrams/guide-flows/reading/display.svg"><img src="../diagrams/guide-flows/reading/display.svg" width="459" alt="Fullscreen hides system bars. Cutout options depend on the screen."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/reader-display.png" width="280" alt="Display — Choose how the reader uses the screen"></p>
<p align="center"><em>v0.9.3 development build · Choose how the reader uses the screen.</em></p>

### E-Ink

These settings are intended to reduce lingering images on an E-Ink display. They do not improve the source's page resolution.

| Setting | What it changes |
| --- | --- |
| Flash on page change | Enables brief screen flashes as you move through pages. Turn this off if you do not want flashes. |
| Flash duration | Chooses how long a flash lasts. It is available when page-change flashes are enabled. |
| Flash every | Chooses how many page changes occur between flashes. It is available when page-change flashes are enabled. |
| Flash with | Chooses a black, white, or white-then-black flash. It is available when page-change flashes are enabled. |

<p align="center"><a href="../diagrams/guide-flows/reading/e-ink.svg"><img src="../diagrams/guide-flows/reading/e-ink.svg" width="480" alt="Enable Flash on page change to select the interval, duration and color."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/reader-e-ink-and-skipping.png" width="280" alt="E-Ink — Adjust screen flashes on an E-Ink display"></p>
<p align="center"><em>v0.9.3 development build · Adjust screen flashes on an E-Ink display.</em></p>

### Moving between chapters

If you change your mind while the next chapter loads, press **Back** to stay on your current page. At the end of a chapter, tap **Find another source** or the linked chapter directly. You can open the reader controls while pages load.

Under **Settings > Reader > Reading**, choose which chapters ordinary next/previous navigation passes over. Skipping is not the same as marking a chapter read.

| Setting | What it changes |
| --- | --- |
| Skip chapters marked read | Passes over chapters already marked read when moving between chapters. |
| Skip filtered chapters | Passes over chapters excluded by the manga's chapter filters. |
| Skip duplicate chapters | Passes over another entry with the same chapter number, such as a second translation. Matching numbers do not guarantee identical contents. |
| Always show chapter transition | Shows the between-chapter transition even when the adjacent chapter's pages are already loaded. |

<p align="center"><a href="../diagrams/guide-flows/reading/moving-between-chapters.svg"><img src="../diagrams/guide-flows/reading/moving-between-chapters.svg" width="480" alt="Chapter skip settings determine which chapter opens next."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/reader-e-ink-and-skipping.png" width="280" alt="Moving between chapters — Choose which chapters the reader skips"></p>
<p align="center"><em>v0.9.3 development build · Choose which chapters the reader skips.</em></p>

### Paged

These choices apply to the paged reader, which moves between individual pages rather than a continuous strip.

| Setting | What it changes |
| --- | --- |
| Tap zones | Chooses where to tap for the previous or next page, or disables tap navigation. |
| Invert tap zones | Reverses the horizontal, vertical, or both tap directions. This choice is unavailable when tap navigation is disabled. |
| Scale type | Chooses how an image fits the available reading area. This changes its displayed size, not the original image. |
| Zoom start position | Chooses which part of a zoomed page is shown first. |
| Crop borders | Removes surrounding borders from the displayed page. It does not edit the source image. |
| Animate page transitions | Enables animation when moving between pages. |
| Automatically zoom into wide images | Starts wide images zoomed in when the chosen Scale type supports this. Wide images zoom mode chooses the starting zoom. |
| Double tap to zoom | Allows zooming with a double tap unless Disable zoom in is enabled. |
| Pan wide images | Uses navigation to move across an image wider than the visible area before changing pages. It is unavailable when tap navigation is disabled. |
| Split wide pages | Shows the halves of a wide page separately. Enabling this turns off Rotate wide pages to fit. |
| Invert split page placement | Reverses which half appears first. It is available while Split wide pages is enabled. |
| Rotate wide pages to fit | Rotates wide pages to fit the display. Enabling this turns off Split wide pages. |
| Flip orientation of rotated wide pages | Changes the direction of the rotation. It is available while Rotate wide pages to fit is enabled. |

<p align="center"><a href="../diagrams/guide-flows/reading/paged.svg"><img src="../diagrams/guide-flows/reading/paged.svg" width="480" alt="Split a wide page into halves or rotate the whole page to fit."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/reader-paged.png" width="280" alt="Paged — Adjust the layout for one page at a time"></p>
<p align="center"><em>v0.9.3 development build · Adjust the layout for one page at a time.</em></p>

<a id="webtoon"></a>

### Long strip

These choices apply to the continuous Long strip reader. Its settings are separate from the Paged choices above.

| Setting | What it changes |
| --- | --- |
| Tap zones | Chooses where to tap to move through the strip, or disables tap navigation. |
| Invert tap zones | Reverses the selected tap directions. It is unavailable when tap navigation is disabled. |
| Side padding | Adds space along the sides of the strip, reducing the width available for pages. |
| Sensitivity for hiding menu on scroll | Chooses how much scrolling hides the reader menu. Higher sensitivity needs less movement. |
| Crop borders | Crops surrounding borders when displaying pages in this mode. |
| Split wide pages | Displays the halves of wide pages separately. Enabling it turns off Rotate wide pages to fit in this mode. |
| Invert split page placement | Reverses the order of those halves. It is available while splitting is enabled. |
| Rotate wide pages to fit | Rotates wide pages instead of splitting them. Enabling it turns off Split wide pages in this mode. |
| Flip orientation of rotated wide pages | Changes the rotation direction while Rotate wide pages to fit is enabled. |
| Double tap to zoom | Enables zooming with a double tap; Pinch to zoom is a separate choice. |
| Disable zoom out | Prevents shrinking the view below its normal starting scale. It does not turn off zooming in. |
| Animate page transitions | Enables animated movement when navigating through the strip. |

The Smart scale and Pinch to zoom choices are described in the first table. Check the result on an actual page; these settings cannot add detail missing from the source image.

<p align="center"><a href="../diagrams/guide-flows/reading/long-strip.svg"><img src="../diagrams/guide-flows/reading/long-strip.svg" width="437" alt="Adjust side padding or page scaling for width. Zoom to inspect a detail."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/reader-long-strip.png" width="280" alt="Long strip — Long strip has its own scrolling and display options"></p>
<p align="center"><em>v0.9.3 development build · Long strip has its own scrolling and display options.</em></p>

<a id="vertical"></a>

### Long strip with gaps

| Setting | What it changes |
| --- | --- |
| Tap scroll by page | Uses the page size instead of the screen size for tap scrolling in this mode. |
| Crop borders | Crops surrounding borders in the continuous vertical reader. This is separate from the Paged and Long strip crop settings. |

<p align="center"><a href="../diagrams/guide-flows/reading/long-strip-with-gaps.svg"><img src="../diagrams/guide-flows/reading/long-strip-with-gaps.svg" width="480" alt="Long strip with gaps has its own page scrolling and border cropping choices."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/reader-long-strip-gaps-navigation.png" width="280" alt="Long strip with gaps — Long strip with gaps has separate tap and crop controls"></p>
<p align="center"><em>v0.9.3 development build · Long strip with gaps has separate tap and crop controls.</em></p>

### Navigation and actions

| Section and setting | What it changes |
| --- | --- |
| Navigation > Volume keys | Allows the volume buttons to move through the reader. |
| Navigation > Invert volume keys | Reverses the buttons' navigation directions. It is available when Volume keys is enabled. |
| Actions > Show actions on long tap | Opens page actions when you press and hold a page. |
| Actions > Save pages into separate folders | Places saved page images in folders named after their manga. This concerns saved images, not downloaded chapter organization. |

<p align="center"><a href="../diagrams/guide-flows/reading/navigation-and-actions.svg"><img src="../diagrams/guide-flows/reading/navigation-and-actions.svg" width="480" alt="Use volume keys to turn pages or press and hold a page to open actions."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/reader-long-strip-gaps-navigation.png" width="280" alt="Navigation and actions — Set up volume keys and long presses"></p>
<p align="center"><em>v0.9.3 development build · Set up volume keys and long presses.</em></p>

### Bookmark a page

In v0.9.7, press and hold a page and tap **Bookmark page**. To return to it, open the menu on the manga page and tap **Bookmarked pages**. Press and hold the page again to remove its bookmark. Backups and sync include your bookmarked pages.

<p align="center"><img src="../visual-guide/v0.9.7/bookmark-page.png" width="300" alt="The reader’s long-press menu with Bookmark page below the sharing actions"></p>
<p align="center"><em>Press and hold the page you want to find again.</em></p>

### Loading and storage

If you swipe back in the paged reader while the next chapter loads, the page you returned to stays on screen when loading finishes.

Under **Settings > Reader > Page downloading**, choose how much the reader loads ahead:

| Setting | What it changes |
| --- | --- |
| Pages to load ahead | Loads nearby pages ahead of your reading position. Larger amounts use more data and temporary storage; they do not guarantee that every page will be ready. |
| Save mobile data | When enabled, preloads at most two pages on a metered connection, such as mobile data. If preloading is off, it stays off. |
| Pages loading at once | Load 1 to 4 pages at a time. If a source limits requests, lower this number. A saved value of 0 from an older version displays as 1. |
| Reader cache size | Sets the space available for temporary reader images. This is not a chapter-download backup; cached pages can be removed and need loading again. |
| Load the whole chapter in advance | Queues the entire chapter for loading instead of only loading around your current page. It can use data for pages you never reach. |

These choices cannot repair missing pages or an unavailable source. Use ordinary chapter downloads when you want to keep chapters for offline reading.

<p align="center"><a href="../diagrams/guide-flows/reading/loading-and-storage.svg"><img src="../diagrams/guide-flows/reading/loading-and-storage.svg" width="480" alt="Preload pages to read ahead or download a chapter to keep it offline."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/reader-page-loading.png" width="280" alt="Loading and storage — Control page preloading and cache size"></p>
<p align="center"><em>v0.9.3 development build · Control page preloading and cache size.</em></p>

### Other reader options

The additional reader-options section under **Settings > Reader** contains these choices.

| Setting | What it changes |
| --- | --- |
| Retry failed pages first | Prioritizes retrying the current failed page. It does not retry every failed page immediately or guarantee success. |
| Preserve reading position on read entries | Keeps the saved page position when reopening a chapter already marked read, instead of treating it as a fresh reread. An explicitly requested page still takes priority. |
| Detect long strips automatically | Chooses a suitable default mode for manga detected as long-strip format. A reading mode you set for that manga takes priority. |
| Reader Bottom Buttons | Chooses which supported buttons appear along the reader's bottom controls. Hiding a button does not disable its feature. |
| Page layout | Chooses single pages, paired pages, or automatic layout. Splitting double-page images is a different setting and can prevent paired-page display. |
| Invert double pages | Swaps the paired-page ordering where supported. This option is unavailable with single-page layout and does not apply while double-page splitting is enabled. |
| Center margin | Adds space at the center of the selected wide or paired-page layouts, useful when the display has a hinge or an area you want to leave clear. It does not add pages to the chapter. |
| Archive reader mode | Chooses how pages inside chapter archives such as CBZ or CBR are loaded: directly from the file, through memory, or through a temporary disk cache. Memory and storage limits can cause the reader to use a fallback; the chapter contents are not changed. |

<p align="center"><a href="../diagrams/guide-flows/reading/other-reader-options.svg"><img src="../diagrams/guide-flows/reading/other-reader-options.svg" width="480" alt="Turn off double-page splitting before pairing pages. Check order and center margin."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/reader-controls.png" width="280" alt="Other reader options — Choose which controls appear in the reader"></p>
<p align="center"><em>v0.9.3 development build · Choose which controls appear in the reader.</em></p>

## Reader presets

**In v0.8.25:** the first tab of the reader settings has a **Preset** row at the top, under **For this series** and above **Reading mode**, in the same chip format. A preset is a saved set of reader settings for a series, for example a webtoon look for one series and a landscape page layout for a comic.

<p align="center"><img src="../visual-guide/v0.8.25/reader-presets.png" width="260" alt="Reader settings, first tab, with the Preset row under For this series showing Usual settings, a saved preset called Webtoon, and the Save as preset, Update and Delete chips"></p>
<p align="center"><em>v0.8.25 · The Preset row with Webtoon saved and in use.</em></p>

- Open the row to pick **Usual settings** or a saved preset, or choose **Save current settings as a preset** and give it a name. If that name already exists, choose **Go back** to enter a different name or **Replace preset** to update every series using it.
- When a preset is in use, the row also offers **Update “name”** to save what the reader looks like now into it, and **Delete “name”**.
- A preset applies when the reader opens that series and your usual settings come back when you leave, so it never leaks into other series.
- Choosing a preset, or **Usual settings**, applies to the series and to every version you confirmed as the same manga, wherever you choose it. When there are linked versions, the row says how many.

<p align="center"><a href="../diagrams/reading/reader-preset.svg"><img src="../diagrams/reading/reader-preset.svg" width="460" alt="Open a series in the reader. If it uses a preset, the preset's settings apply before the first page appears; otherwise your usual settings apply. Closing the reader brings your usual settings back."></a></p>

A preset holds the cropping, page layout, scaling, zoom, background, tap zones and their inversion, dual-page options, webtoon side padding, and the default reading mode and orientation. A series that has its own reading mode or orientation keeps it. App-wide choices such as keep screen on, volume keys, brightness, color filters and the reading schedule stay as they are. If the app is closed while a preset is applied, your usual settings are put back the next time it starts.

## Completion and rating behavior

Under **Settings > Recommendations > Groups and ratings**, **Ask for a rating after finishing** controls the completion offer. **Ask about other sources** controls the later offer to rate other versions after saving a rating. Neither setting chooses a rating for you.

<p align="center"><a href="../diagrams/guide-flows/reading/completion-and-rating-behavior.svg"><img src="../diagrams/guide-flows/reading/completion-and-rating-behavior.svg" width="480" alt="After an eligible chapter, save a rating or dismiss the prompt without rating."></a></p>

<p align="center"><img src="../visual-guide/reader-completion-preference.png" width="260" alt="Completion rating offer after the final chapter"></p>
<p align="center"><em>From the v0.8.20-fix5 guide · Earlier completion prompt. The current dismissal button is Cancel.</em></p>

The offer is for an unrated manga after reaching the end of its latest available chapter, in a regular reader session that is not schedule-blocked or using an active alternate-source pair. Reading that chapter again can still qualify if the manga remains unrated.

1. Leave the reader after that completion. The offer does not cover the final page while you are reading.
2. Choose a rating, or use **Cancel** or Back to leave without saving one. Love, Like, Dislike, and Not interested are available.
3. After saving, **Ask about other sources** can offer to find versions to rate, even without a confirmed group. Review and select those versions if you accept. Dismissing this later offer keeps your first rating and does not rate other versions.

## Jump to last read

On manga with long chapter lists, **Jump to last read** scrolls to your saved reading position. It does not mark chapters read, change progress, or open the reader. If there is no saved position, or your current chapter filter hides it, the action is unavailable rather than jumping to an unrelated chapter.

<p align="center"><a href="../diagrams/guide-flows/reading/jump-to-last-read.svg"><img src="../diagrams/guide-flows/reading/jump-to-last-read.svg" width="480" alt="Jump to last read scrolls to the saved chapter when it is visible in the list."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/jump-to-last-read.png" width="300" alt="Jump to last read — Tap the clock with the arrow beside Filter"></p>
<p align="center"><em>v0.9.3 development build · sample data · Tap the clock with the arrow beside Filter.</em></p>

## Switch between sources

An alternate source is another source offering the same manga. The **primary source** here means the one you started reading from, not the version of the app. Switching sources does not automatically add the other manga to your library.

<p align="center"><a href="../diagrams/guide-flows/reading/switch-between-sources.svg"><img src="../diagrams/guide-flows/reading/switch-between-sources.svg" width="269" alt="Read the matching chapter from an alternate source and switch back to the original."></a></p>

<p align="center"><img src="../visual-guide/v0.8.24/reader-alternate-sources.png" width="280" alt="Reader settings with the two Alternate sources offer switches"></p>
<p align="center"><em>v0.8.24 · The Alternate sources switches control when the reader offers to switch.</em></p>

### Choose when it is offered

Open **Settings > Reader > Alternate sources**. Both switches are on by default, with a description under each switch.

| Setting | What you see at the end of a chapter |
| --- | --- |
| Offer when chapters are missing | **Find another source** when the app detects a gap in the chapter numbers. |
| Offer when this source has no next chapter | A **Next** row when a linked version can continue the story, or an offer to look for another source. |

<p align="center"><a href="../diagrams/guide-flows/reading/choose-when-it-is-offered.svg"><img src="../diagrams/guide-flows/reading/choose-when-it-is-offered.svg" width="431" alt="A gap in chapter numbers and the end of the current source can each trigger an offer."></a></p>

<p align="center"><img src="../visual-guide/v0.8.24/reader-alternate-sources.png" width="260" alt="Settings, Reader, Alternate sources section"></p>
<p align="center"><em>Alternate sources in the v0.8.24 Reader settings layout.</em></p>

The first time you tap **Find another source**, **Read from another source?** explains how to pick the source and chapter. Choose **Continue** to go on, or **Not now** to stay where you are. While reading on the other source, tap **Back to original source** in the top bar to return.

### Switch to another source

1. Tap **Find another source**. At the last chapter, the reader searches installed sources if there are no known versions. Versions with later chapters appear first. If none are found, the reader tells you whether it could check every version shown. Below the list, **Search more sources** looks through every source in your languages, and **Search by title yourself** opens the search page. If the manga is in a group, both also look for the other names it has there. Select a version. If the app asks **Is this the same manga?**, compare the two versions it shows, then choose **Yes, same manga** or **No, pick another**. Confirmation can group versions or combine existing groups. In Fix 1, the list shows only versions you can open. A note names saved versions whose extension isn’t installed. If a source didn’t respond, or only its downloaded chapters are available, its row says so.
2. In **Choose the matching chapter**, review the suggested chapter. The first chapter with the same number is selected when available. Otherwise, the closest available number is suggested; if two are equally close, the lower number wins. For example, if you are on chapter 5 and the other source has only 4 and 6, it suggests 4.
3. Check the chapter name and translation-group label when supplied by the source. Several translations may have the same chapter number. You can select a different entry, then choose **Read this chapter**, or **Stay on this source** to cancel.
4. If the chapter won’t open, tap **Retry**. **Back to original source** takes you back to the version you started from.
5. Already reading from another source and want a third one? Tap the swap icon in the bottom bar. The reader goes back to the original first and then opens the list.
6. To save this version to your library, tap the **heart**. The heart fills in when the version is saved. Tap it again to remove that version.

<p align="center"><img src="../visual-guide/v0.9.6-fix1/reader-heart.png" width="260" alt="Reader toolbar with an empty heart next to the three-dot menu"></p>
<p align="center"><em>v0.9.6-fix1 · Tap the heart to save the version you’re reading.</em></p>

**Make this version the main source**

Tap the **pin** in the reader toolbar. If you see **Treat these as the same manga?**, check the titles and sources before choosing **Yes, use as main**. The gear opens [group sharing settings](recommendation-settings.md#groups-and-ratings).

<p align="center"><img src="../visual-guide/v0.9.6-fix1/reader-pin.png" width="260" alt="Pin to the left of the curved arrow, with the saved heart filled in"></p>
<p align="center"><em>v0.9.6-fix1 · Use as main changes which version opens when you leave the reader.</em></p>

Tap **Undo** to restore your previous main version. If the pin added a version to your library, Undo removes it again. The versions stay grouped.

If you opened another version with **Read** in [Best Version](versions.md#preview-pages), tap the heart to save it without changing your main version. After you save it or make it the main version, Back takes you to your library. If a library transfer is needed, you can choose **Copy** or **Migrate** first.

Tap **Compare sources** in the chooser to [compare the current chapter](versions.md#preview-pages). When **Next** offers a list of sources, the same button compares the next chapter. Tap **Read** on your preferred version to return to the reader, or go back without choosing. This comparison has no library transfer options.

**At the end of a source:** when the last chapter ends, the reader asks the versions you confirmed as the same manga whether any has a chapter after the one you finished. If one does, the **Next** row offers **Continue reading from** and names the source. Tapping it opens the next chapter, using your saved match if you have one. If several do, the Next row opens **Continue reading from**, a short list of only those versions: each shows its latest chapter and the number of available chapters ahead, and the furthest ahead comes first.

Choosing one goes straight on to the chapter after the one you finished, without a chapter list; any confirmation the reader needs, such as **Is this the same manga?**, comes first. To search more sources, open the full chooser with the swap icon. If the version no longer has that chapter when you tap it, the reader says so and offers **Retry**, and Back returns to the end of the chapter; it never offers the chapter you just finished as the next one. If no linked version has a later chapter, the reader tells you which check finished. If a source failed to respond or some versions couldn’t be checked, the result is incomplete. A different source may still have a later chapter.

The reader asks at most six versions, two at a time, and reuses its answer for half an hour. It only asks versions you confirmed, never a guess from a search. Turn it off with **Offer when this source has no next chapter** under **Settings > Reader > Alternate sources**.

The suggested chapter number is not a guarantee that the contents match. Some sources split chapters or start numbering at a different point. If the app warns that the match is uncertain, check the pages before continuing. If the chapter you are reading is the right one, use **Save this chapter as the match** when offered. **This chapter is not the match** saves your decision and keeps the chapter open. If you have read ahead and the other source lacks that chapter, choose a suitable chapter from its list instead.

This shortcut depends on an active reading pair and available chapters. If the session ends or cannot be restored, open the alternate-source chooser again rather than expecting the old pair to remain available. Reading-time restrictions still apply when switching sources. See [Versions](versions.md) for comparing page quality and choosing a preferred version, and [Local tracking](local-tracking.md) for sharing progress across linked manga.

## Chapter reading sequence

If a page does not load, check its error message. Opening an alternate source is a separate choice, not an automatic replacement for every failed page.

<p align="center"><a href="../diagrams/guide-flows/reading/chapter-reading-sequence.svg"><img src="../diagrams/guide-flows/reading/chapter-reading-sequence.svg" width="480" alt="Retry a failed page or look for the next chapter on another source."></a></p>

<p align="center"><img src="../visual-guide/v0.8.25/reader-alternate-source-compare-versions.png" width="300" alt="Sample alternate-source chooser with the message No usable alternatives were found"></p>
<p align="center"><em>v0.8.25 · Sample manga in the alternate-source chooser. When the first search finds no usable match, you can search more sources.</em></p>

## Completion preference

<p align="center"><a href="../diagrams/reading/completion-rating.svg"><img src="../diagrams/reading/completion-rating.svg" width="460" alt="After an eligible completion, leaving the reader can offer a rating. Skipping changes nothing; saving keeps the rating even if you dismiss the later other-versions offer."></a></p>

The prompt appears after leaving the reader, not over the final page. Declining the offer does not change your rating; selecting a rating does.

<p align="center"><img src="../visual-guide/reader-completion-preference.png" width="280" alt="Completion preference — Choose a rating when you finish reading"></p>
<p align="center"><em>From the v0.8.20-fix5 guide · Choose a rating when you finish reading.</em></p>

## Reading schedule

| Situation | What happens |
| --- | --- |
| Schedule is off, or reading is allowed | Open and read normally. |
| You open the reader while restricted | Reading is blocked immediately. Wait until reading is allowed, then reopen it. |
| A restriction begins while you are already reading | You may finish the current chapter, but cannot start another while restricted. |

**In v0.8.25:** the reading schedule dialog in the reader has an **Enable reading schedule** switch, so you can turn the schedule on without leaving the manga. When it is off, the dialog says the schedule will not apply until enabled. Back returns to the reader. Adding the first time window while the schedule is off switches it on, and you can switch it off again before saving. Settings > Reader keeps its own switch.

After saving a schedule edit, open [Action history](#action-history) and choose **Undo**. This restores the previous time windows, mode and enable switch together. If you changed the schedule again, the app keeps your newer settings.

<p align="center"><a href="../diagrams/guide-flows/reading/reading-schedule.svg"><img src="../diagrams/guide-flows/reading/reading-schedule.svg" width="456" alt="A schedule can prevent starting a chapter while letting you finish the current one."></a></p>

<p align="center"><img src="../visual-guide/v0.8.25/reader-schedule-enable-switch.png" width="260" alt="Reading schedule dialog with the Enable reading schedule switch and the note about what it does"></p>
<p align="center"><em>v0.8.25 · The reading schedule dialog with its enable switch.</em></p>

Switching sources does not bypass a schedule restriction. The schedule is off by default; the manual timer has its own separate choices.

## Switching a source pair

**Choose another source** opens the other source's chapter list while a pair is active. Review the suggested number and translation-group label, then choose **Read this chapter** or **Stay on this source**. You can switch back the same way. If the pages do not correspond, correct the chapter match rather than trusting the number alone.

<p align="center"><a href="../diagrams/guide-flows/reading/switching-a-source-pair.svg"><img src="../diagrams/guide-flows/reading/switching-a-source-pair.svg" width="379" alt="Check the other source’s chapter list before switching an active pair."></a></p>

<p align="center"><img src="../visual-guide/v0.8.23/source-switching-chooser.png" width="300" alt="Earlier alternate-source chooser with a sample manga selected"></p>
<p align="center"><em>v0.8.23 · Sample data in the earlier source chooser. The current chapter-selection steps are described above.</em></p>

## Action history

Open **History** and tap the clock at the top to see recent app actions. The chapters you’ve read stay on the main History screen. You can also open **Action history** from **More > Settings > Advanced**.

<p align="center"><a href="../diagrams/guide-flows/reading/action-history.svg"><img src="../diagrams/guide-flows/reading/action-history.svg" width="480" alt="History shows reading activity. Tap the clock to review changes and available undo actions."></a></p>

<p align="center"><img src="../visual-guide/v0.9.2/action-history-empty.png" width="280" alt="Empty Action history screen with the message No recent actions recorded"></p>
<p align="center"><em>Development capture · Action history with no recent actions. The History shortcut was added in v0.9.2.</em></p>

When you clear reading history, action history, or saved source marks, the prompt explains what will be removed. Choose **Cancel** to keep it. After you clear selected reading history, a message confirms which entries changed. If the action fails, you can retry without selecting them again. See [what you can undo](safety.md#undoing-supported-changes).

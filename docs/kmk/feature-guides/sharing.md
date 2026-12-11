# Sharing screenshots and files safely

You can share recommendation lists, export installed extensions or a library list, or take screenshots. Before sharing a library list, review the columns you chose and check the CSV for reading details you want to keep private.

## Hide labels in screenshots

Open **Settings > Advanced** and, under **Developer tools**, turn on **Hide source names and related labels**. This guide calls it name hiding. Supported source, extension, repository, and preference-tag labels become neutral labels. These labels can change after restarting the app.

<p align="center"><img src="../visual-guide/v0.8.24/hide-names-setting.png" width="360" alt="Hide technical names in screenshots switch turned on"></p>
<p align="center"><em>v0.8.24 · Settings, Advanced, Developer tools: Hide technical names in screenshots.</em></p>

This changes supported screen labels and the suggested filename for For You source exports, not saved data or file contents. Manga titles, artwork, reader pages, ratings, history, account names, notifications, and Android controls are not hidden automatically. Download queue headings also use neutral source labels.

Before taking a screenshot, check the whole screen and cover or crop anything you do not want to share.

Rotating the screen while choosing an export destination keeps your selection. If Android closes the app and the selection expires, choose Export again. The file picker may have created an empty document that you can remove in Files.

## Share a recommendation list

1. Use the export action in **For You** or **Top Picks**.
2. Choose where to save the file in Android's document picker. Cancelling before choosing a destination does not create an export file through this action.
3. Read the result, then check the completed file before sharing it. A failed or uncertain result needs checking before you retry.

Someone importing the file sees a review screen. Opening it alone does not add its manga to their library. Installing a missing source keeps the choices you already made. After a partial import, only the titles that still need adding stay selected for retry. If a title was added but its categories could not be saved, you can assign them in the library.

If the review offers several extensions for a missing source, compare the store and any version or signing key shown before choosing **Install**. With name hiding on, options with identical labels are numbered. If the extension is installed but the source is still unavailable, tap **Refresh** on that row to check again without reinstalling. If the review asks you to trust the extension, do so in **Browse > Extensions** only if you trust it, then return to the bundle and tap **Refresh**.

<p align="center"><img src="../visual-guide/recommendation-bundle-export.png" width="260" alt="Exporting a recommendation bundle"></p>
<p align="center"><em>From the v0.8.20-fix5 guide · Exporting Top Picks as a recommendation bundle.</em></p>

**Name hiding does not hide information inside exported files.** Recommendation files can contain real manga titles and links, source and extension names, repository names, cover links, descriptions, genres, recommendation scores, and the preference groups that matched. These details can reveal your reading interests, even without account information.

An extension export contains the selected installed extension package, or an archive of selected packages. It is not a backup of your library, ratings, reading history, or tracker accounts. Share only extensions you trust and have permission to distribute.

## If an export fails

A successful export is kept at the location you chose. Normal exports do not offer to remove a successfully saved file.

Android can create the destination file before the export finishes. If the app knows that the write failed, was interrupted, or left an incomplete file, it can offer **Keep** or **Remove** for that file. Remove targets only the file created by this export, not older files with similar names or other files in the folder.

If the app cannot confirm whether the export finished, it leaves the file as it is and explains that the result is unknown. Check it yourself before sharing or retrying. If removal fails, the file remains; you can retry removal or keep it.

**Keep** leaves the file in place. **Remove** attempts to delete that identified file only. See [Incomplete exports](safety.md#incomplete-exports) for the removal steps and limits.

<p align="center"><img src="../visual-guide/v0.9.3-dev/incomplete-export.png" width="280" alt="If an export fails — Only the unfinished file is affected by this choice"></p>
<p align="center"><em>v0.9.3 development build · sample data · Only the unfinished file is affected by this choice.</em></p>

## Check before sending

For screenshots, inspect the whole image, including the status bar and notifications. Crop or cover information you do not want to share. For exported files, check their contents separately: neutral screen labels do not make the files anonymous.

| Sharing | Check first |
| --- | --- |
| Screenshot | Manga titles and artwork, page text, ratings, accounts, reading history, notifications, and any source names still visible. |
| Exported file | Real names, links, and reading-interest details inside the file, not just its name or the screen used to create it. |

If you cannot remove details you want to keep private, do not send the image or file. Send checked material only to your intended recipient.

Name hiding is a screenshot aid, not a privacy guarantee. Check each image or file yourself.

<details>
<summary>Show screenshot · Check before sending</summary>

<p align="center"><img src="../visual-guide/browse-evaluation-mode.png" width="280" alt="Check before sending — Check that source names are hidden before sharing"></p>
<p align="center"><em>From the v0.8.20-fix5 guide · Check that source names are hidden before sharing.</em></p>

</details>

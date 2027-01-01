# Back up and restore your library

Use Komikku's normal backup screen to save your library together with Komikku FC ratings, recommendation choices, linked versions, and local reading progress. You choose what to include and what to restore.

## Where you find it

Open **Settings > Data and storage**. Tap **Create backup** to save a copy or **Restore backup** to read an existing file. Ratings, manga groups and local tracking appear among the available sections.

Automatic backups need a storage location. Choose one under **Storage location** at the top of Data and storage. Until you do, the line under **Automatic backup frequency** says automatic backups are paused and shows when the last one ran.

<p align="center"><a href="../diagrams/guide-flows/backups/where-you-find-it.svg"><img src="../diagrams/guide-flows/backups/where-you-find-it.svg" width="480" alt="Open Data and storage in Settings to create or restore a backup."></a></p>

<p align="center"><img src="../visual-guide/backup-and-restore.png" width="260" alt="Backup and restore choices"></p>
<p align="center"><em>From the v0.8.20-fix5 guide · Backup and restore actions in Data and storage.</em></p>

## What Komikku FC adds to a backup

Use the app's normal backup actions to choose a file location or schedule. Alongside library data, a backup can include your ratings, recommendation settings, linked manga versions and preferred versions, plus saved source-quality choices.

Check these options before creating the file:

| Option | What it saves |
| --- | --- |
| Ratings, tags and manga groups | Your manga ratings, tag preferences and alternate tag names, disabled recommendation sources, linked versions, tracked group categories (0.9.6 file backups), preferred versions, saved For You focus modes, source-quality choices, and saved alternate-source pairs and chapter matches. |
| Tracking | Include your library and tracking data to keep external tracker links, progress, status and scores. Sign in to Comick and MangaBaka again on a new device. Their sessions stay on the original device, even with sensitive settings enabled. |
| Local tracking | Local reading status, last-read chapter, score, dates, lists, linked source entries, each version's saved progress and sharing choice, and which versions you removed from local tracking. |
| App settings | App preferences, including recommendation controls stored as settings. Select this as well as Ratings, tags and manga groups if you want those controls back. |
| Source settings | Settings belonging to your installed configurable sources. |
| Include sensitive settings | Can include sign-in details, the SyncYomi API key and the WebDAV password. This also controls whether a new backup includes Discord accounts. This is off by default for backups. Leave it off unless you need those details in the file. |

You can select **Ratings, tags and manga groups** by itself to save just that data. Scheduled backups keep older copies until a new backup passes validation.

The **Preview For You** list stays on this device. After restoring on another device, refresh **For You** to see recommendations there.

For a backup of linked reading progress, include **Ratings, tags and manga groups** and **Local tracking**, along with the library and chapter data you want to keep. These are separate choices: saving ratings does not automatically save local tracking. A backup does not undo changes on a tracker website or other outside service.

<p align="center"><a href="../diagrams/guide-flows/backups/what-komikku-fc-adds-to-a-backup.svg"><img src="../diagrams/guide-flows/backups/what-komikku-fc-adds-to-a-backup.svg" width="480" alt="Choose library data, ratings, progress and settings before saving the file."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3/backup-options.png" width="280" alt="What Komikku FC adds to a backup — Include Local tracking to keep progress alongside your library"></p>
<p align="center"><em>v0.9.3 · Include Local tracking to keep progress alongside your library.</em></p>

## Syncing across app versions

Before your first v0.9.7 sync, turn sync off on every device still running an older version. In **Settings > Data and storage > Sync**, set **Service** to **Off**. Wait until every device is updated to v0.9.7 before turning sync back on.

- **Google Drive:** An older version may stop syncing if the shared Drive file contains data it can’t read.
- **WebDAV:** Some v0.8 releases can sync and overwrite the shared copy without keeping data added by newer versions. A sync that appears to succeed on an older device can drop newer data from WebDAV.
- **WebDAV and SyncYomi:** Removing an individual page bookmark or unhiding a chapter leaves no deletion record for these services to sync. A copy that still has the bookmark or hide can bring it back on the next sync. This can happen even after every device is updated.

## Choose what to sync

In **Settings → Data and storage → Sync → Choose what to sync**, **Ratings, tags and manga groups** is off until you enable it on this device. Turn it on to sync ratings, tag choices, linked and preferred versions, source-quality signals, and saved alternate-source pairs and chapter matches. Turning it off stops sending changes from this device and stops applying incoming taste data here. When sync rewrites a backup it has read, it keeps the taste data already on the server.

Before using the two options below, follow the steps for [syncing across app versions](#syncing-across-app-versions). Both options are off by default. Turn on the ones you want on each device.

- **Tracked manga** shares local status, progress, groups, lists, dates, scores and sharing exceptions. Local files and groups with private links stay on the device. Tap **Sync now**, then return to **Choose what to sync** to review your first merge. If both devices changed the same entry, choose what to keep. Tap **Later** to leave those changes pending. **Tracking** is a separate option for external tracker entries.
- **Saved For You pages** lets you send a selection without replacing the other device’s feed. Open **Browse → For You**, tap **Save for other devices** in the menu, review the visible manga and save. The page includes titles, source names, manga addresses, order and the date you saved it.

Sync the device where you saved the page first, then sync the other device. Open **For You → Saved pages** from the menu. Removing a page removes it on your other devices when they sync. You can’t use saved pages in incognito mode.

Keep using a file backup for saved focus modes and seen manga keys. If you use SyncYomi, finish a normal sync on one device before turning on these options.

With **SyncYomi v1**, let the first device finish its initial sync before starting sync on a second device. Komikku checks again just before creating the first backup, but the server can still accept a competing first upload between that check and the upload.

<p align="center"><a href="../diagrams/guide-flows/backups/choose-what-to-sync.svg"><img src="../diagrams/guide-flows/backups/choose-what-to-sync.svg" width="468" alt="Sync choices for taste, local progress and saved lists"></a></p>

<p align="center"><img src="../visual-guide/v0.9.7/sync-tracked.png" width="280" alt="Choose what to sync with Tracked manga off and Tracking on"></p>
<p align="center"><em>v0.9.7 Dev · Tracked manga shares local progress. Tracking is a separate choice for external trackers.</em></p>

<p align="center"><img src="../visual-guide/v0.9.7/sync-saved.png" width="280" alt="Saved For You pages is off under Recommendations in Choose what to sync"></p>
<p align="center"><em>v0.9.7 Dev · Scroll down to share saved lists without changing the other device’s For You feed.</em></p>

## Restore and check the result

1. Create a fresh backup of your current data before restoring over it.
2. Choose a backup you trust. The app shows which sections have data. Keep the sections you want to restore checked. For a file containing only ratings, tags and groups, only **Ratings, tags and manga groups** is available.
3. Read the completion message. If it reports errors, open the error report to see which parts need attention, including settings that could not be applied.
4. Check your library, ratings, linked and preferred versions, and local chapter progress before retrying anything.

With **Local tracking** selected for backup and restore, a file can carry your choices to remove individual versions, even when it contains no tracked versions. If the file conflicts with a choice already on this device, the current choice wins. A version you already track stays tracked, and a version you removed stays out of local tracking.

Cancelling stops the remaining work and keeps entries already restored. Check the result notification for errors, then review the affected sections before retrying. You may need to reinstall a source extension or sign in again. A backup can restore only fields it saved.

<p align="center"><a href="../diagrams/guide-flows/backups/restore-and-check-the-result.svg"><img src="../diagrams/guide-flows/backups/restore-and-check-the-result.svg" width="271" alt="Back up the destination first, restore the sections you need and check your library and progress."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/storage-top.png" width="280" alt="Restore and check the result — Restore backup sits beside Create backup"></p>
<p align="center"><em>v0.9.3 development build · Restore backup sits beside Create backup.</em></p>

## Google Drive sync

In **Settings > Data and storage > Sync**, tap **Service**, select **Google Drive**, then tap **Sign in**. Google Drive must be enabled in your build and requires Google Play services. Under **Choose what to sync**, select the parts of your library to keep in Drive. Tap **Sync now** to sync them. On another device, sign in with the same account, choose the data to sync there, and tap **Sync now**.

If you close Google’s permission screen before finishing, return to **Sign in** and complete the request. If another device changes the Drive file during sync, the app checks the newer version before saving. If the changes keep overlapping, let the other device finish and tap **Sync now** again.

**Returning after a long break in Fix 1.** Suppose you remove a series on your phone while your tablet is offline. When the tablet reconnects, sync checks what changed since its last completed sync. Opening the tablet or having a larger library doesn’t give it priority. A category you rename can still appear under both names on another device.

If you’re updating more than one device, follow the steps for [syncing across app versions](#syncing-across-app-versions) before you tap **Sync now**.

**Different choices on two devices.** If you set a different reading mode or chapter sort for the same manga on each device, the choice already in Drive is used. If you wrote different notes, sync pauses so you can check both copies.

**Review library removals.** If sync pauses, tap **Sync now** to see separate counts for this device and Drive. Tap **Cancel** if either looks wrong. Check both libraries and make a local backup before you confirm. To accept the changes, tap **Sync now** in the dialog.

**If sync stops.** Expand the sync notification to see which step failed. If two devices have different notes for the same manga, save both versions before editing them. If they link to different tracker entries, check the links on both devices. Reconnecting your account helps with sign-in errors. It won’t resolve a disagreement between two copies.

You can back up and restore a local file on any supported device. Local backups exclude your Drive account and its authorization.

<p align="center"><a href="../diagrams/guide-flows/backups/google-drive-sync.svg"><img src="../diagrams/guide-flows/backups/google-drive-sync.svg" width="265" alt="Sign in on both devices and sync the same categories, starting on the device with your changes."></a></p>

<p align="center"><img src="../visual-guide/v0.9.6-fix1/drive-sync.png" width="280" alt="In Data and storage, select Google Drive, sign in and choose what to sync."></p>
<p align="center"><em>v0.9.6-fix1 Dev · In Data and storage, select Google Drive, sign in and choose what to sync.</em></p>

## Import a MangaBaka library

In v0.9.7, you can import your MangaBaka list from a file.

1. On mangabaka.org, go to **Library > Import / Export** and save your list as a file.
2. In the app, open **Settings > Data and storage > Import a MangaBaka library** and choose the file.
3. The app looks for each title in your pinned sources, or in all of them if none are pinned. Check the results, then add the ones you want.

<p align="center"><img src="../visual-guide/v0.9.7/mangabaka-import.png" width="300" alt="Import a MangaBaka library in the Export section of Data and storage"></p>
<p align="center"><em>Choose Import a MangaBaka library, then select your file.</em></p>

The app checks for an exact match using the names in your file. Tap a title marked **Not found** to search for it yourself. Titles already in your library show **In library**.

<p align="center"><img src="../visual-guide/v0.9.7/sample-match.png" width="300" alt="One checked match at chapter 2 and one title marked Not found"></p>
<p align="center"><em>Only the checked title will be added.</em></p>

The import brings over your score and dates. It marks chapters as read up to your saved progress when it can match the chapters. Nothing is sent to MangaBaka.

## Protect your backup

Keep the backup somewhere you trust. It can reveal your library, ratings, reading preferences, and any sensitive settings you included. Hiding its location in a settings summary does not encrypt the file or make it safe to share publicly.

If a manual backup fails after the app has registered its destination, the file may be incomplete. If prompted, choose **Keep** to leave it in place or **Remove** to delete that file. If the app cannot verify the destination after returning from the file picker, it leaves the file in place. Check a kept file before relying on it.

<p align="center"><a href="../diagrams/guide-flows/backups/protect-your-backup.svg"><img src="../diagrams/guide-flows/backups/protect-your-backup.svg" width="418" alt="Leave sensitive settings off unless you need to move sign-in details. Keep the file private."></a></p>

<p align="center"><img src="../visual-guide/v0.9.1/create-backup.png" width="280" alt="Protect your backup — Review what the file will contain before you save it"></p>
<p align="center"><em>v0.9.1 · Review what the file will contain before you save it.</em></p>

## Preferred versions after restoring

<p align="center"><a href="../diagrams/backups/preferred-version.svg"><img src="../diagrams/backups/preferred-version.svg" width="366" alt="Restore valid saved preferences without replacing a newer or equally recent current choice; if the chosen version is unavailable, show another group member."></a></p>

**In v0.9.0**, restore checks each version by source and URL. An older backup membership cannot move a version out of a newer group. If the timestamps match, your current membership stays. A saved primary version can be restored only if it belongs to that group after the memberships are restored.

If one backup lists the same edition (the same source and URL) in two groups, restore can combine the groups, including any others linked through that edition. A newer move on this device or a saved decision to keep editions apart can prevent that merge. Matching display names alone leave the groups separate.

The preferred version is the copy shown for a linked group. A valid saved choice replaces your current choice only if it is newer, or if you have no choice saved. A tie keeps the current choice. Invalid backup choices can be ignored.

If the preferred version is no longer in the group, the app can show another available member. This does not migrate your manga to another source.

<p align="center"><img src="../visual-guide/v0.9.0/manage-group-members.png" width="280" alt="Manage group shows a Main badge next to one sample edition."></p>
<p align="center"><em>v0.9.0 development build · Open Manage group and look for Main next to an edition.</em></p>

## What a backup does not save

- **Downloaded pages:** copy your download folder separately to keep those files.
- **OCR text:** rebuild recognized text from the downloaded pages when needed.
- **Action History:** temporary Undo entries are not included.
- **Source evaluation:** results and run history are not included, unlike the saved source-quality choices listed above.
- **Outside-service changes:** restoring does not undo tracker updates or reinstall extension packages.

Sign-in details depend on the sensitive-settings option. You may need to sign in again after restoring; do not assume every backup excludes those details.

See [Local tracking](local-tracking.md) for shared chapter progress and [Ratings](ratings.md) for linked groups and preferred versions.

<p align="center"><a href="../diagrams/guide-flows/backups/what-a-backup-does-not-save.svg"><img src="../diagrams/guide-flows/backups/what-a-backup-does-not-save.svg" width="480" alt="Copy chapter files separately, rebuild the search index and reinstall trusted extensions."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/storage-bottom.png" width="280" alt="What a backup does not save — Downloads take up space separately from your backup"></p>
<p align="center"><em>v0.9.3 development build · Downloads take up space separately from your backup.</em></p>

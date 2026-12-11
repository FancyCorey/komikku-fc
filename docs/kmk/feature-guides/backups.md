# Back up and restore your library

Use Komikku's normal backup screen to save your library together with Komikku FC ratings, recommendation choices, linked versions, and local reading progress. You choose what to include and what to restore.

## Where you find it

Open **Settings > Data and storage**. Tap **Create backup** to save a copy or **Restore backup** to read an existing file. Ratings, manga groups and local tracking appear among the available sections.

```mermaid
flowchart LR
  S["Settings"] --> D["Data and storage"]
  D --> C["Create backup"]
  D --> R["Restore backup"]
```

<p align="center"><img src="../visual-guide/backup-and-restore.png" width="260" alt="Backup and restore choices"></p>
<p align="center"><em>From the v0.8.20-fix5 guide · Backup and restore actions in Data and storage.</em></p>

## What Komikku FC adds to a backup

Use the app's normal backup actions to choose a file location or schedule. Alongside library data, a backup can include your ratings, recommendation settings, linked manga versions and preferred versions, plus saved source-quality choices.

Check these options before creating the file:

| Option | What it saves |
| --- | --- |
| Ratings, tags and manga groups | Your manga ratings, tag preferences and alternate tag names, disabled recommendation sources, linked versions, preferred versions, saved For You focus modes, source-quality choices, and saved alternate-source pairs and chapter matches. |
| Local tracking | Local reading status, last-read chapter, score, dates, lists, linked source entries, each version's saved progress and sharing choice, and which versions you removed from local tracking. |
| App settings | App preferences, including recommendation controls stored as settings. Select this as well as Ratings, tags and manga groups if you want those controls back. |
| Source settings | Settings belonging to your installed configurable sources. |
| Include sensitive settings | Optional private settings such as tracker sign-in details, the SyncYomi API key, and the WebDAV password. This is off by default for backups. Leave it off unless you need those details in the file. |

You can select **Ratings, tags and manga groups** by itself to save just that data. Scheduled backups keep older copies until a new backup passes validation.

The **Preview For You** list stays on this device. After restoring on another device, refresh **For You** to see recommendations there.

For a backup of linked reading progress, include **Ratings, tags and manga groups** and **Local tracking**, along with the library and chapter data you want to keep. These are separate choices: saving ratings does not automatically save local tracking. A backup does not undo changes on a tracker website or other outside service.

```mermaid
flowchart TB
  C["Select backup choices"] --> D["Library, ratings and progress"]
  D --> F["Save selected data in a file"]
  S["App and source settings"] --> F
```

<p align="center"><img src="../visual-guide/v0.9.3/backup-options.png" width="280" alt="What Komikku FC adds to a backup — Include Local tracking to keep progress alongside your library"></p>
<p align="center"><em>v0.9.3 · Include Local tracking to keep progress alongside your library.</em></p>

## Choose what to sync

In **Settings → Data and storage → Sync → Choose what to sync**, **Ratings, tags and manga groups** is off until you enable it on this device. Turn it on to sync ratings, tag choices, linked and preferred versions, source-quality signals, and saved alternate-source pairs and chapter matches. Turning it off stops sending changes from this device and stops applying incoming taste data here. When sync rewrites a backup it has read, it keeps the taste data already on the server.

Use a file backup to transfer **Local tracking**, saved For You focus modes, and seen manga keys. The **Tracking** sync option still covers the tracker entries saved with your library.

With **SyncYomi v1**, let the first device finish its initial sync before starting sync on a second device. Komikku checks again just before creating the first backup, but the server can still accept a competing first upload between that check and the upload.

```mermaid
flowchart TB
  S["Choose what to sync"] --> R["Enable ratings, tags and groups on this device"]
  R --> D["Share selected data between devices"]
  L["Local tracking and saved focus modes"] --> B["Transfer with a file backup"]
```

<p align="center"><img src="../visual-guide/v0.9.3-dev/sync-options.png" width="280" alt="Choose what to sync — Check which groups of data you want to share between devices"></p>
<p align="center"><em>v0.9.3 development build · sample data · Check which groups of data you want to share between devices.</em></p>

## Restore and check the result

1. Create a fresh backup of your current data before restoring over it.
2. Choose a backup you trust. The app shows which sections have data. Keep the sections you want to restore checked. For a file containing only ratings, tags and groups, only **Ratings, tags and manga groups** is available.
3. Read the completion message. If it reports errors, open the error report to see which parts need attention, including settings that could not be applied.
4. Check your library, ratings, linked and preferred versions, and local chapter progress before retrying anything.

With **Local tracking** selected for backup and restore, a file can carry your choices to remove individual versions, even when it contains no tracked versions. If the file conflicts with a choice already on this device, the current choice wins. A version you already track stays tracked, and a version you removed stays out of local tracking.

Cancelling stops the remaining work and keeps entries already restored. Check the result notification for errors, then review the affected sections before retrying. You may need to reinstall a source extension or sign in again. A backup can restore only fields it saved.

```mermaid
flowchart TB
  B["Back up this device first"] --> R["Choose a backup to restore"]
  R --> C["Select the sections to restore"]
  C --> O["Read the result"]
  O --> V["Check library and progress before retrying errors"]
```

<p align="center"><img src="../visual-guide/v0.9.3-dev/storage-top.png" width="280" alt="Restore and check the result — Restore backup sits beside Create backup"></p>
<p align="center"><em>v0.9.3 development build · Restore backup sits beside Create backup.</em></p>

## Google Drive sync

In **Settings > Data and storage**, select **Google Drive** and sign in. Under **Choose what to sync**, select the parts of your library to keep in Drive. Tap **Sync now** to sync them. On another device, sign in with the same account, choose the data to sync there, and tap **Sync now**.

Drive sync requires Google Play services. You can back up and restore a local file on any supported device. Local backups exclude your Drive account and its authorization.

```mermaid
flowchart TB
  A["Sign in and select categories on the first device"]
  A --> G["Tap Sync now"]
  G --> B["Sign in with the same account on the second device"]
  B --> R["Choose categories and tap Sync now"]
```

<p align="center"><img src="../visual-guide/v0.9.3-dev/storage-cloud.png" width="280" alt="Google Drive sync — Choose Google Drive under Sync, then sign in"></p>
<p align="center"><em>v0.9.3 development build · Choose Google Drive under Sync, then sign in.</em></p>

## Protect your backup

Keep the backup somewhere you trust. It can reveal your library, ratings, reading preferences, and any sensitive settings you included. Hiding its location in a settings summary does not encrypt the file or make it safe to share publicly.

If a manual backup fails after the app has registered its destination, the file may be incomplete. If prompted, choose **Keep** to leave it in place or **Remove** to delete that file. If the app cannot verify the destination after returning from the file picker, it leaves the file in place. Check a kept file before relying on it.

```mermaid
flowchart TB
  B["Choose what the backup will contain"] --> S{"Need to transfer sign-in settings?"}
  S -->|Yes| P["Include sensitive settings and keep the file private"]
  S -->|No| O["Leave Include sensitive settings off"]
  O --> K["Keep the file somewhere you trust"]
  P --> K
```

<p align="center"><img src="../visual-guide/v0.9.1/create-backup.png" width="280" alt="Protect your backup — Review what the file will contain before you save it"></p>
<p align="center"><em>v0.9.1 · Review what the file will contain before you save it.</em></p>

## Preferred versions after restoring

![Restore valid saved preferences without replacing a newer or equally recent current choice; if the chosen version is unavailable, show another group member.](../diagrams/backups/preferred-version.svg)

**In v0.9.0**, restore checks each version by source and URL. An older backup membership cannot move a version out of a newer group. If the timestamps match, your current membership stays. A saved primary version can be restored only if it belongs to that group after the memberships are restored.

If one backup lists the same edition (the same source and URL) in two groups, restore can combine the groups, including any others linked through that edition. A newer move on this device or a saved decision to keep editions apart can prevent that merge. Matching display names alone leave the groups separate.

The preferred version is the copy shown for a linked group. A valid saved choice replaces your current choice only if it is newer, or if you have no choice saved. A tie keeps the current choice. Invalid backup choices can be ignored.

If the preferred version is no longer in the group, the app can show another available member. This does not migrate your manga to another source.

<p align="center"><img src="../visual-guide/v0.9.3-dev/main-source-and-review.png" width="280" alt="Preferred versions after restoring — Check the main source for a group after restoring"></p>
<p align="center"><em>v0.9.3 development build · Check the main source for a group after restoring.</em></p>

## What a backup does not save

- **Downloaded pages:** copy your download folder separately to keep those files.
- **OCR text:** rebuild recognized text from the downloaded pages when needed.
- **Action History:** temporary Undo entries are not included.
- **Source evaluation:** results and run history are not included, unlike the saved source-quality choices listed above.
- **Outside-service changes:** restoring does not undo tracker updates or reinstall extension packages.

Sign-in details depend on the sensitive-settings option. You may need to sign in again after restoring; do not assume every backup excludes those details.

See [Local tracking](local-tracking.md) for shared chapter progress and [Ratings](ratings.md) for linked groups and preferred versions.

```mermaid
flowchart LR
  D["Downloaded pages"] --> C["Copy the download folder separately"]
  O["OCR text"] --> R["Rebuild it from downloaded pages"]
  X["Extension packages"] --> E["Install trusted extensions again"]
  T["Changes already sent to a tracker"] --> W["Review those changes on the service"]
```

<p align="center"><img src="../visual-guide/v0.9.3-dev/storage-bottom.png" width="280" alt="What a backup does not save — Downloads take up space separately from your backup"></p>
<p align="center"><em>v0.9.3 development build · Downloads take up space separately from your backup.</em></p>

# Links, Undo, and file safety

Komikku FC can open manga links, undo supported local changes, and help remove an incomplete export. These are different actions: Undo is not a backup, and checking a link does not prove that its website or extension is trustworthy.

## Opening links

Only open links and install extensions from places you trust. If a link is rejected or cannot open, check the address and search for the manga through **Browse > Sources**. Do not keep retrying an unfamiliar address just to make it open.

After a link opens, check that the manga and source are the ones you expected.

A source can be unavailable even when its address is correct. [Source evaluation](source-evaluation.md) checks how a source works with the app; it is not a security check of that source.

```mermaid
flowchart TD
  A["Open a manga link you trust"] --> B{"Did the expected manga open?"}
  B -->|Yes| C["Check the source before reading"]
  B -->|No| D["Check the address or search in Browse"]
```

<p align="center"><img src="../visual-guide/v0.9.3-dev/browse-home.png" width="280" alt="Sources tab in Browse showing installed sources"></p>
<p align="center"><em>v0.9.3 development build · If a link fails, open a known source in Browse and search for the title.</em></p>

## When an action fails

Read the message for the action that failed. A temporary connection problem may be worth retrying. A rejected link, missing manga, or conflicting Undo needs a different next step.

| Problem | Next step |
| --- | --- |
| Connection failed | Check the connection, then retry if appropriate. |
| Manga or chapter is missing | Find it again; retrying the old reference may not help. |
| Undo reports a conflict | Check the current choice before changing it directly. |
| You cancelled | Leave the action stopped unless you choose to start it again. |

Cancelling does not necessarily reverse work already completed. For example, an interrupted restore may have restored some items. See [Backups](backups.md) and [Troubleshooting](troubleshooting.md) for the relevant recovery steps.

```mermaid
flowchart TD
  A["Read the message"] --> B{"Connection failed?"}
  B -->|Yes| C["Check network and retry"]
  B -->|No| D{"Was it cancelled?"}
  D -->|Yes| E["Check completed work"]
  D -->|No| F["Find missing items or review the Undo conflict"]
```

<p align="center"><img src="../visual-guide/v0.9.3-dev/retry-after-disconnect.png" width="280" alt="After a lost connection, the results of completed checks stay saved."></p>
<p align="center"><em>v0.9.3 development build · After a lost connection, the results of completed checks stay saved.</em></p>

## Undoing supported changes

Open **History** and tap the clock at the top to review [Action history](reading.md#action-history). Use **Undo** when it is offered for the change you want to reverse. Not every action is reversible.

```mermaid
flowchart TD
  A["History → clock → Action history"] --> B{"Does the row offer Undo?"}
  B -->|Yes| C["Tap Undo and check the result"]
  B -->|No| D["Review any follow-up or change the item directly"]
  C -->|Conflict or partial result| E["Review each affected item"]
```

<p align="center"><img src="../visual-guide/action-history-undo.png" width="360" alt="Action history showing Undo beside a rating change"></p>
<p align="center"><em>v0.8.20-fix5 · Undo is available for this rating change.</em></p>

Undo checks the value affected by that action before restoring it. If that value no longer matches what the action saved, Undo can report a conflict instead of replacing your current choice. Check the current setting or manga state and make the change directly if needed.

| Undo result | What to do |
| --- | --- |
| Restored | The supported value was put back. Check the item if you expected other changes too. |
| Conflict or unavailable | One or more items could not be restored. Check what was restored and review the remaining items. |
| Partly restored | Some items were restored. Check the remaining items before trying another action. |
| Failed | Check the item and message before retrying. Do not assume it was restored. |

Some rows offer a follow-up such as Re-download or Migrate back. A follow-up starts a new action. If the row only shows View only, change the item directly when appropriate. Clearing Action history removes its rows and the recovery options they offer.

Undoing a chapter's read or bookmark change does not undo reading history or tracker progress. Keep a [backup](backups.md) for recovery across installations; do not rely on Action history as a complete record of your library.

## Incomplete exports

A successful export is kept. If an export fails or is interrupted after the app has identified the file it created, it can offer **Keep** or **Remove** for that file. Remove targets that file only, not its folder.

Choose **Keep** to leave the incomplete file. If you choose **Remove**, check whether removal succeeds:

<img src="../diagrams/safety/remove-file.svg" width="420" alt="Remove targets only the identified file. Check the result: success removes it; failure leaves it in place.">

If the app cannot identify the export or removal fails, open the folder you chose and check the specific file before removing it yourself.

Before sending a file, screenshot, or log to someone else, check it for manga titles, recognized page text, links, account details, and other information you do not want to share. Name hiding does not hide everything and does not anonymize exported data. See [Sharing](sharing.md) for what it changes.

To report a security concern, follow the [security policy](../../../SECURITY.md).

<p align="center"><img src="../visual-guide/v0.9.3-dev/incomplete-export.png" width="280" alt="Remove incomplete export file dialog with Keep and Remove"></p>
<p align="center"><em>v0.9.3 development build · Keep leaves the file for later inspection. Remove targets the export file.</em></p>

# Managing extensions

Extensions connect Komikku FC to manga sources. Install only extensions you trust. Installing an extension, trusting it, and choosing a source for recommendations are different actions.

## Where you find it

Open **Browse > Extensions** to install, update, trust, remove, or export extensions. If the list is empty, tap **How to get manga** for help adding your first extension store. [Suggested for you](sources.md) suggests extensions you do not have yet.

<p align="center"><img src="../visual-guide/browse-evaluation-mode.png" width="260" alt="Browse with installed sources"></p>
<p align="center"><em>From the v0.8.20-fix5 guide · Installed sources in Browse.</em></p>

<p align="center"><img src="../visual-guide/extension-export-confirmation.png" width="260" alt="Extension export confirmation"></p>
<p align="center"><em>From the v0.8.20-fix5 guide · Exporting an installed extension.</em></p>

## Installation and trust

1. Open **Settings > Advanced > Extensions > Installer** and choose an offered method.
2. Return to **Browse > Extensions** and choose **Install** or **Update** for an extension you trust.
3. Follow any Android prompt, then check the result in the extension list.

If [For You hid a source after three failed retries](recommendations.md#when-a-source-fails), refresh For You after updating its extension.

The installer controls how the extension is added. Private installation keeps it inside the app and is not offered in public builds. Other methods can install an Android package or need extra setup. **Shizuku** is a separate helper app that must be installed and set up first; selecting it when it is missing shows a warning and leaves your installer choice unchanged.

Confirmation prompts depend on the method and permissions. A missing prompt does not by itself mean an operation failed.

If more than one installed extension needs your approval, **Review all** lets you check them in one list and trust them together at the end.

Set the installer for source checks under **Recommendation Settings > Find new sources > How checks install extensions**. Changing either installer choice does not install an extension. See [Check new sources against your taste](source-evaluation.md) for cleanup warnings.

- **Install or update:** get the selected extension using your installer choice. Read permission, trust, and compatibility warnings.
- **Trust:** allow an untrusted installed extension to load. Check its origin first; this is not a safety guarantee.
- **Remove:** remove the extension, not its manga from your library. Its sources may stop loading manga.
- **Export:** save a copy of installed extension files. Check what you are sharing and whether you may distribute it.
- **Evaluate:** check recommendation fit separately. A successful installation does not prove the source is useful or safe.

<p align="center"><img src="../visual-guide/v0.9.3-dev/installer.png" width="280" alt="Installation and trust — Select the installer used for extension updates"></p>
<p align="center"><em>v0.9.3 development build · Select the installer used for extension updates.</em></p>

## If an extension cannot load

Read its trust or compatibility warning in **Browse > Extensions**. Resolve the warning only if you trust the extension, or choose another one. Repeatedly retrying its manga will not fix an incompatible extension. Other extensions may still work. See [Safety](safety.md) and [Troubleshooting](troubleshooting.md).

<details>
<summary>Show screenshot · If an extension cannot load</summary>

<p align="center"><img src="../visual-guide/v0.8.25/troubleshooting.png" width="280" alt="If an extension cannot load — Check which sources had trouble loading"></p>
<p align="center"><em>v0.8.25 development build · Check which sources had trouble loading.</em></p>

</details>

## Install and remove

<img src="../diagrams/extensions/action-result.svg" width="295" alt="Choose an extension action, respond to any confirmation, then check whether it succeeded, failed or was cancelled.">

Do not assume the requested version was installed just because you pressed its button. Check the result after a cancelled or failed install or update. Supported action-history entries are not a backup of extension files or a guarantee that every package action can be undone.

<details>
<summary>Show screenshot · Install and remove</summary>

<p align="center"><img src="../visual-guide/extension-export-confirmation.png" width="280" alt="Install and remove — Check which extension you selected before exporting"></p>
<p align="center"><em>From the v0.8.20-fix5 guide · Check which extension you selected before exporting.</em></p>

</details>

## Exported-file cleanup

Choose installed extensions to export, then choose a destination in Android's document picker. Check the result before sharing the file:

| Result | What happens next |
| --- | --- |
| Cancel before choosing a destination | No export file is created by this action. |
| Export succeeds | Public builds keep the completed file. If some extensions were skipped, the result gives the saved and skipped counts. |
| Incomplete file identified after failure or cancellation | If offered, choose **Keep** or **Remove** for that file only. |
| File or result cannot be identified reliably | The app cannot safely offer Remove. Check the file yourself. |

Export copies an already-installed extension file without modifying or re-signing it. A multiple-extension archive also includes extension names, versions, package identifiers, signatures, and repository information. It does not contain your library or tracker account data. Name hiding does not hide these details inside the export.

Development builds can offer **Keep** or **Remove** after a successful export. They identify the export as successful and wait for your choice. Cleanup targets only the file created by this export. A failed removal leaves it in place. See [Sharing](sharing.md) for more about cleanup and cancellation.

<details>
<summary>Show screenshot · Exported-file cleanup</summary>

<p align="center"><img src="../visual-guide/v0.9.3-dev/incomplete-export.png" width="280" alt="Exported-file cleanup — Keep or remove just the unfinished file"></p>
<p align="center"><em>v0.9.3 development build · sample data · Keep or remove just the unfinished file.</em></p>

</details>

## Continue to Source evaluation

**Suggested for you** lets you choose which extensions to install. To check manga from an extension before installing it yourself, open [Check new sources against your taste](source-evaluation.md). After installing, you can check its For You searches in [Source match](source-evaluation.md#source-match) if it has an eligible saved evaluation.

Keep your extension list private unless you intend to share it: names and repositories can identify your reading setup.

<details>
<summary>Show screenshot · Continue to Source evaluation</summary>

<p align="center"><img src="../visual-guide/v0.9.3-dev/find-new.png" width="280" alt="Continue to Source evaluation — Open Check new sources against your taste to compare extensions"></p>
<p align="center"><em>v0.9.3 development build · Open Check new sources against your taste to compare extensions.</em></p>

</details>

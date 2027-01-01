# Managing extensions

Extensions connect Komikku FC to manga sources. Install only extensions you trust. Installing an extension, trusting it, and choosing a source for recommendations are different actions.

## Where you find it

Open **Browse > Extensions** to install, update, trust, remove, or export extensions. If the list is empty, tap **How to get manga** for help adding your first extension store. [Suggested sources for you](sources.md) suggests extensions you do not have yet.

<p align="center"><a href="../diagrams/guide-flows/extensions/where-you-find-it.svg"><img src="../diagrams/guide-flows/extensions/where-you-find-it.svg" width="480" alt="Open Extensions in Browse to manage installation, updates and trust."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/browse-extensions.png" width="260" alt="The Extensions tab in Browse shows pending extension updates"></p>
<p align="center"><em>v0.9.3 development build · Browse > Extensions lists extensions and updates.</em></p>

## Installation and trust

1. Open **Settings > Advanced > Extensions > Installer** and choose an offered method.
2. Return to **Browse > Extensions** and choose **Install** or **Update** for an extension you trust.
3. Follow any Android prompt, then check the result in the extension list.

If [For You hid a source after three failed retries](recommendations.md#when-a-source-fails), refresh For You after updating its extension.

The installer controls how the extension is added. Private installation keeps it inside the app and is not offered in public builds. Other methods can install an Android package or need extra setup. **Shizuku** is a separate helper app that must be installed and set up first; selecting it when it is missing shows a warning and leaves your installer choice unchanged.

Confirmation prompts depend on the method and permissions. A missing prompt does not by itself mean an operation failed.

If more than one installed extension needs your approval, **Review all** lets you check them in one list and trust them together at the end.

<p align="center"><img src="../visual-guide/v0.9.3-dev/review-extensions.png" width="280" alt="Review extensions screen with a trust warning and a checklist of installed extensions"></p>
<p align="center"><em>v0.9.3 development build · Sample extensions that are installed and waiting for a trust decision.</em></p>

Set the installer for source checks under **Settings > Recommendations > Find new sources > How checks install extensions**. Changing either installer choice does not install an extension. See [Check sources against your taste](source-evaluation.md) for cleanup warnings.

- **Install or update:** get the selected extension using your installer choice. Read permission, trust, and compatibility warnings.
- **Trust:** allow an untrusted installed extension to load. Check its origin first; this is not a safety guarantee.
- **Remove:** remove the extension, not its manga from your library. Its sources may stop loading manga.
- **Export:** save a copy of installed extension files. Check what you are sharing and whether you may distribute it.
- **Evaluate:** check recommendation fit separately. A successful installation does not prove the source is useful or safe.

<p align="center"><a href="../diagrams/guide-flows/extensions/installation-and-trust.svg"><img src="../diagrams/guide-flows/extensions/installation-and-trust.svg" width="300" alt="Review the extension when prompted, then check the installed list."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/installer.png" width="280" alt="Installation and trust — Select the installer for extension installs and updates"></p>
<p align="center"><em>v0.9.3 development build · Select the installer for extension installs and updates.</em></p>

## If an extension cannot load

Read its trust or compatibility warning in **Browse > Extensions**. Resolve the warning only if you trust the extension, or choose another one. Repeatedly retrying its manga will not fix an incompatible extension. Other extensions may still work. See [Safety](safety.md) and [Troubleshooting](troubleshooting.md).

In v0.9.7, extensions that are installed but don’t work are at the top of the list, with the reason. A failed connection alone won’t mark an extension as **Orphaned**. You may still see that label if you have no extension stores enabled or none of them list the extension.

<p align="center"><a href="../diagrams/guide-flows/extensions/if-an-extension-cannot-load.svg"><img src="../diagrams/guide-flows/extensions/if-an-extension-cannot-load.svg" width="480" alt="Check the extension’s origin and compatibility before trusting or updating it."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/browse-extensions.png" width="280" alt="Extension rows in Browse with update and management controls."></p>
<p align="center"><em>v0.9.3 development build · This is where you can open the affected extension. A warning appears only when there is a compatibility or trust problem.</em></p>

## Install and remove

<p align="center"><a href="../diagrams/extensions/action-result.svg"><img src="../diagrams/extensions/action-result.svg" width="295" alt="Choose an extension action, respond to any confirmation, then check whether it succeeded, failed or was cancelled."></a></p>

Do not assume the requested version was installed just because you pressed its button. Check the result after a cancelled or failed install or update. Supported action-history entries are not a backup of extension files or a guarantee that every package action can be undone.

<p align="center"><img src="../visual-guide/v0.9.3-dev/browse-extensions.png" width="280" alt="Browse Extensions shows an update button and a More menu next to each extension"></p>
<p align="center"><em>v0.9.3 development build · Update an extension from its row, or open its More menu to manage it.</em></p>

To remove several extensions, open **Browse > Extensions**. Press and hold one extension, select the others and tap **Uninstall selected**. The buttons stay at the top while you scroll. Android asks about each extension that other apps can use too.

## Update extensions automatically

In v0.9.7, turn on **Update extensions automatically** in **Settings > Advanced**. Updates install when you open the app. If Android needs your permission, you get a notification instead. The switch is unavailable when your installer or Android version can’t do this.

## Exported-file cleanup

<p align="center"><img src="../visual-guide/extension-export-confirmation.png" width="260" alt="Extension export confirmation"></p>
<p align="center"><em>From the v0.8.20-fix5 guide · Exporting an installed extension.</em></p>

Choose installed extensions to export, then choose a destination in Android's document picker. Check the result before sharing the file:

| Result | What happens next |
| --- | --- |
| Cancel before choosing a destination | No export file is created by this action. |
| Export succeeds | Public builds keep the completed file. If some extensions were skipped, the result gives the saved and skipped counts. |
| Incomplete file identified after failure or cancellation | If offered, choose **Keep** or **Remove** for that file only. |
| File or result cannot be identified reliably | The app cannot safely offer Remove. Check the file yourself. |

Export copies an already-installed extension file without modifying or re-signing it. A multiple-extension archive also includes extension names, versions, package identifiers, signatures, and repository information. It does not contain your library or tracker account data. Name hiding does not hide these details inside the export.

Development builds can offer **Keep** or **Remove** after a successful export. They identify the export as successful and wait for your choice. Cleanup targets only the file created by this export. A failed removal leaves it in place. See [Sharing](sharing.md) for more about cleanup and cancellation.

<p align="center"><a href="../diagrams/guide-flows/extensions/exported-file-cleanup.svg"><img src="../diagrams/guide-flows/extensions/exported-file-cleanup.svg" width="480" alt="If an export fails, check which file is incomplete before deciding whether to keep it."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/incomplete-export.png" width="280" alt="Exported-file cleanup — Keep or remove just the unfinished file"></p>
<p align="center"><em>v0.9.3 development build · sample data · Keep or remove just the unfinished file.</em></p>

## Continue to Source evaluation

**Suggested sources for you** lets you choose which extensions to install. To check manga from an extension before installing it yourself, open [Check sources against your taste](source-evaluation.md). After installing, you can check its For You searches in [Source match](source-evaluation.md#source-match) if it has an eligible saved evaluation.

Keep your extension list private unless you intend to share it: names and repositories can identify your reading setup.

<p align="center"><a href="../diagrams/guide-flows/extensions/continue-to-source-evaluation.svg"><img src="../diagrams/guide-flows/extensions/continue-to-source-evaluation.svg" width="336" alt="Review a suggested extension directly or compare sources first."></a></p>

<p align="center"><img src="../visual-guide/v0.9.3-dev/find-new.png" width="280" alt="Continue to Source evaluation — Open Check new sources against your taste to compare extensions"></p>
<p align="center"><em>v0.9.3 development build · Open Check new sources against your taste to compare extensions.</em></p>

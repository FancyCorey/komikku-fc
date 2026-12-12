# Security policy

## Supported source

Security fixes are applied to the current `master` branch and to releases identified as supported on the repository's Releases page. Older builds may contain known defects and should not be treated as supported merely because an APK remains downloadable.

## Report a vulnerability

Use [GitHub's private vulnerability reporting flow](https://github.com/FancyCorey/komikku-fc/security/advisories/new) when it is available. Include the affected version or commit, the reachable behavior, impact, and the smallest safe reproduction. Do not attach credentials, private manga content, account data, raw backups, unrestricted logs, or device databases.

If the private form is unavailable, ask the maintainer for a private reporting channel before sharing details.

See [Troubleshooting](docs/kmk/feature-guides/troubleshooting.md) for ordinary app and source problems. Report vulnerabilities inherited from official Komikku to the upstream project through its private reporting process.

## Security boundaries

Installed extensions and configured trackers can communicate with their own services. Komikku FC cannot guarantee the behavior of third-party extensions or services. Reports should distinguish a Komikku FC defect from an extension, source website, Android document provider, or remote tracker issue.

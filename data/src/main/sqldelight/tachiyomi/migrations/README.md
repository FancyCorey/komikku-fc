# SQLDelight migrations

The number in each `.sqm` filename is the schema version before that migration runs. For example, [81.sqm](81.sqm) moves a database at version 81 to version 82.

When merging upstream, compare the migration files and their source schemas before choosing a number. Keep the order required by earlier migrations and verify upgrades from previously published schemas. See [Build and verify Komikku FC](../../../../../../docs/kmk/build-and-verify.md) for host checks.

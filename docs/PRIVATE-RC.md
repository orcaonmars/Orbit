# Installing and rolling back a build

This page covers the install and rollback steps for a signed Orbit build. Version 1.0.0 (versionCode 11) is on the
[Releases](https://github.com/orcaonmars/Orbit/releases) page. For a given build, check its SHA-256 against the
checksum published with it, and keep the matching release notes.

## Install and upgrade rehearsal

Use a disposable emulator or an explicitly approved test device. Keep personal data and provider keys out of
synthetic acceptance runs. Verify the APK SHA-256 against its receipt before installing.

The default debug APK uses `com.hydrogen.ai` and the development certificate. It can install beside the public
`io.github.orcaonmars.orbit` app. `adb install -r` upgrades a matching debug installation; it preserves app data
only when Android accepts the package and certificate. Record the installed APK hash, previous version,
certificate compatibility and before/after fixture contents. A debug upgrade cannot prove a production upgrade.
The optimized release APK is unsigned and requires separate owner approval for production signing and testing.

## Rollback and recovery

Before upgrading a real installation, export a backup to a trusted location and verify it can be read on a
separate test installation. Exports may contain sensitive conversation content. Keep the prior trusted APK
and its checksum. Do not assume a lower versionCode or different signing certificate can replace an installed
app. Do not uninstall a personal app to force a downgrade: uninstalling deletes its local data.

If a build fails, stop sending new messages, preserve its data and diagnostic evidence, and use an approved
recovery plan. Orbit protects newer-schema or recovery-limited chat files from ordinary saves; confirmed
Delete all data deliberately clears that local history and is irreversible. External backups and exports are
separate copies and must be managed at their destinations.

## Release holds

Production signing, public installation, paid provider traffic, canonical branch changes, push/tag/publication,
held security work and final release approval remain with their designated owners. Host and emulator tests do
not replace physical-device, approved provider, independent security review or external beta acceptance.

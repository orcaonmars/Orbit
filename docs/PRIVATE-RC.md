# Private Orbit 1.0 candidate

Version 1.0.0-rc.1, versionCode 10. This is a development candidate, not an approved production release.
Use the candidate-specific evidence receipt for the exact source revision, artifact hash and outstanding gates.
The release-lead branch preserves the original provider-independent Android workspace direction.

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

If a candidate fails, stop sending new messages, preserve its data and diagnostic evidence, and use an approved
recovery plan. Orbit protects newer-schema or recovery-limited chat files from ordinary saves; confirmed
Delete all data deliberately clears that local history and is irreversible. External backups and exports are
separate copies and must be managed at their destinations.

## Release holds

Production signing, public installation, paid provider traffic, canonical branch changes, push/tag/publication,
held security work and final release approval remain with their designated owners. Host and emulator tests do
not replace physical-device, approved provider, independent security review or external beta acceptance.

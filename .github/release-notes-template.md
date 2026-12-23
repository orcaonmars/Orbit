Orbit for Android {{VERSION}}.

Install `Orbit-Android-{{VERSION}}.apk`. It needs Android 8.0 or newer, and updates an Orbit you installed from this repository.

## Verify this download

1. Compare the file's SHA-256 with the list below. In PowerShell: `Get-FileHash <file>`. On Linux: `sha256sum <file>`.
2. Check that this repository built it, with the [GitHub CLI](https://cli.github.com): `gh attestation verify <file> -R orcaonmars/Orbit`
3. Check who signed it, with `apksigner` from the Android SDK: `apksigner verify --print-certs <file>`. It should show `CN=Orcaonmars` and this certificate SHA-256: `109d4c786e18c81137accd7469dce7a24e6c1f66cd441661389808f06a479cf0`

```
{{SHA256SUMS}}
```

# Security

Pagoda keeps saved chats on your device. Review the selected service before sending content.

Read [how Pagoda protects your data](docs/SECURITY.md). To report a suspected vulnerability privately, email orcaonmars@gmail.com with “Pagoda security” in the subject, or use **Security → Report a vulnerability** on GitHub if the button is shown. Don’t open a public issue with reproduction details, credentials or private files.

## Verify a download

1. Compare the APK with the SHA-256 in its release notes. In PowerShell: `Get-FileHash <file>`. On Linux: `sha256sum <file>`.
2. Check who signed it, with `apksigner` from the Android SDK: `apksigner verify --print-certs <file>`. Every release shows
   `CN=Orcaonmars` and this certificate SHA-256: `109d4c786e18c81137accd7469dce7a24e6c1f66cd441661389808f06a479cf0`
3. Releases from 1.2.0 on also have a signed statement of which commit and workflow built them. Check it with the
   [GitHub CLI](https://cli.github.com): `gh attestation verify <file> -R orcaonmars/Orbit`

These show where a file came from, not that it has no bugs.

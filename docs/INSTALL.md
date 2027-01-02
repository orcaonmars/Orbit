# Install Pagoda on Android

Pagoda needs Android 8.0 or later. Pick one of these. All of them give you the same file, signed with the same key, so you
can change your mind later without losing your chats.

## From GitHub

1. On your phone, open the [latest release](https://github.com/orcaonmars/Orbit/releases/latest) and download the `.apk` file under **Assets**.
2. Open the file. If Android asks, allow your browser to install apps.
3. Open Pagoda and [connect a provider](PROVIDERS.md).

To check the file first, follow [Verify a download](../SECURITY.md#verify-a-download).

### Samsung Auto Blocker

If your Galaxy blocks the APK, [verify the download](../SECURITY.md#verify-a-download) first.
Open **Settings > Security and privacy > Auto Blocker**. Turn it off, install Pagoda,
then turn it back on.

### Google Play Protect

If Google Play Protect asks to **Scan this app**, let it scan. You may see the prompt
again for a new version. Stop if it warns that the app is harmful.

## With Obtainium

[Obtainium](https://obtainium.imranr.dev/) installs apps from their own release pages and tells you about updates.

[Add Pagoda to Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22io.github.orcaonmars.orbit%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Forcaonmars%2FOrbit%22%2C%22author%22%3A%22Orcaonmars%22%2C%22name%22%3A%22Pagoda%22%7D) on a phone that has Obtainium. The link holds the same settings as [this file](../packaging/obtainium.json).

To add it by hand, choose **Add app** and fill in:

| Field | Value |
| --- | --- |
| App source URL | `https://github.com/orcaonmars/Orbit` |
| Filter APKs by regular expression | `Pagoda-Android-.*\.apk` |

The filter matches downloads from 1.2.0 onward. The 1.1.0 release uses `Orbit-1.1.0.apk`.

## Check the signing certificate

On a computer with the Android SDK Build Tools, run `apksigner verify --print-certs <file>`.
Replace `<file>` with the path to the APK. The command must succeed. Compare the **certificate SHA-256 digest**
with the one in [SECURITY.md](../SECURITY.md#verify-a-download). Stop if they differ.
The APK checksum changes with each release. The certificate identifies the signer.

**About Pagoda** in the app shows where your copy was installed from and its certificate. A changed copy could show anything
there, so the check on a computer is the one to trust.

## If Android stops the install

Google is starting to check who makes the apps you install, country by country from January 2027. Pagoda's developer isn't
registered yet, so a phone with that check stops a normal install. The [Android setup](https://support.google.com/android/answer/17588095?hl=en) takes 24 hours the first time.

1. Turn on developer options: open **Settings → About phone** and tap **Build number** seven times.
2. Open **Settings → System → Developer options** and turn on **Allow apps from unverified developers**.
3. Follow the steps on screen. The phone restarts and starts a 24-hour wait. If a caller or a message told you to do this, stop: that is a common scam.
4. After the wait, choose how long the setting stays on. Updates need it too.
5. Install Pagoda and choose **Install anyway**, only if the file came from the release page above.

With a computer you can skip the wait: `adb install -r path/to/the-orbit.apk`.

Names differ between phones. [Dates, details and what changes later](DEVELOPER-VERIFICATION.md).

## If an update fails

Don't uninstall Pagoda to get around it. That deletes its chats and keys. [Back up your chats](FAQ.md) first, then check that
the file came from the release page. Android refuses an update signed with a different key, and that is meant to protect you.

## IzzyOnDroid and other stores

There is no confirmed Pagoda listing yet. If you find one, check that its package is `io.github.orcaonmars.orbit` and its source is `orcaonmars/Orbit`.

# Google's developer verification and Pagoda

Google is starting to check who makes the Android apps you install, wherever they come from. This page says what that
means if you get Pagoda from GitHub or Obtainium. Checked on December 22, 2026.

**Pagoda is not registered yet.** Its developer, [Orcaonmars](https://github.com/orcaonmars), has not finished verification with Google.

## When

- Since September 30, 2026: Brazil, Indonesia, Singapore and Thailand, for apps from participating stores.
- From [January 2027](https://developer.android.com/blog/posts/android-developer-verification-2027): all other countries, step by
  step over several months. It then covers every way to install an app, including a browser and Obtainium. Google hasn't given a date per country.

It applies to certified Android phones, which is nearly every phone sold with Google Play, on Android 8 or later.

## While Pagoda is not registered

Once the check reaches your phone, a normal install of Pagoda is stopped. You can still install it in one of two ways.

**Allow apps from unverified developers.** You set this up once, and it takes 24 hours:

1. [Turn on developer options](https://developer.android.com/studio/debug/dev-options#enable).
2. Open **Settings → System → Developer options** and turn on **Allow apps from unverified developers**.
3. Follow the steps on screen. The phone asks whether someone is pushing you to do this, restarts, and starts the 24-hour wait.
   If a caller or a message told you to do it, stop: that is a common scam.
4. After the wait, choose seven days or no end date.
5. Install Pagoda. The phone still shows a warning. Choose **Install anyway** only if the file came from
   [Pagoda's releases](https://github.com/orcaonmars/Orbit/releases/latest).

This setting allows other unverified apps too, so read every warning. Names can differ between phones. See [Google's steps](https://support.google.com/android/answer/17588095).

**Use a computer.** Google says installing over USB with [ADB](https://developer.android.com/tools/adb) needs no verification and no wait:

```sh
adb install -r path/to/the-orbit.apk
```

**Updates need the same.** Google says an update to an unregistered app fails while the setting is off. This also goes for updates
from Obtainium. If you choose seven days, later updates need the setting again.

**Don't uninstall Pagoda to get around a failed update.** That deletes its chats and keys. The Pagoda you have keeps its data, and
Google's pages describe checks on installing and updating, not on apps that are already there. [Back up your chats](FAQ.md) first if you want to be safe.

## After Pagoda is registered

Google says users then keep "the same install experience they have today". You would install and update from GitHub or Obtainium
without the setting above. Android's usual question about installing from your browser or Obtainium stays.

Registration ties the app's ID, `io.github.orcaonmars.orbit`, to its signing key. It doesn't mean that Google reviewed Pagoda, and Pagoda
won't be on Google Play. These stay different:

- **Your own build** is signed with your key, not Pagoda's, so it counts as unregistered. Install it with ADB.
- **A store that signs Pagoda with its own key** needs that key registered as well.

This page will be updated when registration is done. Pagoda never asks you for an ID, a fee or a code to install it.

## For the maintainer

- Without Google Play, registration goes through the [Android Developer Console](https://developer.android.com/developer-verification/guides/android-developer-console).
  A full account has a one-time US$25 fee and needs an ID and proof of address. A limited account is free and needs no ID, but
  covers at most 50 invited devices, so it doesn't fit public downloads.
- Google's pages don't say which of those details, if any, other people can see. Find that out before signing up.
- Register the package name and the SHA-256 of the release certificate. Google then asks for proof: an APK signed with the release key
  that has a short text from the console in `assets/adi-registration.properties`. Add that file only when the console gives the text.
- Never send anyone the signing key or its password. The proof needs neither.
- See Google's [open-source guide](https://developer.android.com/developer-verification/guides/open-source-app-registration) and
  [FAQ](https://developer.android.com/developer-verification/guides/faq).

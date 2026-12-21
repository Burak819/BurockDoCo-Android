# Releasing Burock DoCo for Android

The code lives here. Users download from the public repository **Burak819/BurockDoCo-Download**, which also holds the
Windows releases.

## Rules

- **An Android release is never "Latest".** The Windows app and its download link read `releases/latest/…`; an Android
  release in that place would break both. Always create it with `--latest=false`, and check afterwards (step 6).
- **Tag = `android-v` + version**; short when the third number is 0 (`android-v1.0`), in full otherwise
  (`android-v1.0.1`). The same tag goes on the source code here and on the release there: the GPL asks for the source of
  exactly the published version.
- **`versionCode` goes up by one with every release.** Android and the app compare only this number.
- **File names never change:** `BurockDoCo-Android.apk`, `BurockDoCo-Android.apk.sha256`, `android-latest.json`.
- **`android-latest.json` goes to the main branch last**, when the APK is already there. Installed apps read it from
  `https://raw.githubusercontent.com/Burak819/BurockDoCo-Download/main/android-latest.json`.
- **Never lose the signing key or its password** (next section).

## Signing key

Android and the app itself only accept an update that is signed with the same key as the installed version. The key is
only on the release computer, never in this repository:

- Key: `%USERPROFILE%\.burockdoco-android\release.jks` (alias `burockdoco`, valid for 100 years)
- Password: `%USERPROFILE%\.burockdoco-android\release.password`, encrypted with Windows DPAPI. Only the same Windows
  user on the same computer can read this file, so **copying it is not a backup of the password**.

The SHA-256 of the key's certificate is public and stands in `engine/AppUpdater.kt` (`CERTIFICATE`). The app installs
nothing that is signed with another one, and the build script stops if the APK does not match it.

> **If the key or the password is lost, the app can never be updated again.** Nobody can replace them, GitHub and Google
> included. Every user would have to uninstall the app, lose their settings, history and accounts, and install a new one.
> If both fall into someone else's hands, they can sign fake updates.

Backup, once and in two different places:

1. Copy `release.jks` and `release.password` to a private OneDrive folder.
2. Copy `release.jks` to a USB stick that is not kept next to the computer.
3. Write the password down in a password manager or on paper, not next to the key.

Never commit the key or the password and never paste them into a chat, an issue or a log.

**Creating the key** was done once with `scripts\create-signing-key.ps1`. It asks for the password in the terminal and
refuses to overwrite an existing key.

**A new release computer:** copy `release.jks` from the backup into `%USERPROFILE%\.burockdoco-android\`, then save the
password there (it is asked for, not shown):

```powershell
powershell -ExecutionPolicy Bypass -File scripts\create-signing-key.ps1 -PasswordOnly
```

## Steps

1. In `app/build.gradle.kts` raise `versionCode` by one and set `versionName`. Update the libraries and their license
   texts if needed.
2. Run the tests: `gradlew.bat :app:testDebugUnitTest`, and try the app on a phone.
3. Write the "what's new" text of the app: a UTF-8 file, first line Turkish, second line English. Then build:

   ```powershell
   powershell -ExecutionPolicy Bypass -File scripts\build-release.ps1 -NotesFile whats-new.txt
   ```

   The script signs the APK, checks the certificate, package name, processor type and that it is no debug build, and puts
   the three files into `dist\`. It prints the tag to use. Install that APK on a phone, over the version before.
4. Commit, tag the commit the APK was built from (`git tag android-v1.0.1`) and push both.
5. Create the release. The notes name the source: this repository and the tag.

   ```powershell
   gh release create android-v1.0.1 -R Burak819/BurockDoCo-Download --latest=false --title "Burock DoCo Android 1.0.1" --notes-file notes.md dist\BurockDoCo-Android.apk dist\BurockDoCo-Android.apk.sha256
   ```

   Then copy `dist\android-latest.json` to the main branch of BurockDoCo-Download, change the tag in the download links
   of its two README files, and push.
6. Check:
   - `gh release view -R Burak819/BurockDoCo-Download` still shows the Windows release, and
     `https://github.com/Burak819/BurockDoCo-Download/releases/latest/download/latest.json` opens.
   - The downloaded APK has the SHA-256 of the one in `dist\`.
   - The address of `android-latest.json` above shows the new version (GitHub may take five minutes).
   - An installed older version offers the update; the new one says it is up to date.

If something is wrong with a release, publish a higher version. A lower `versionCode` cannot be installed over a higher
one, and the app does not offer it.

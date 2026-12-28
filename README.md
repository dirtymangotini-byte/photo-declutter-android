# Photo Declutter

Photo Declutter is a free, open-source Android app that helps you clean up your photo library. It finds duplicate and near-duplicate photos, burst shots, likely blurry photos, screenshots, and saved chat images. You review one photo at a time and choose what to keep.

It is made for one person on their own phone. No account is needed. Nothing is uploaded. There are no ads, subscriptions, analytics, or AI services.

## What it does

- **Duplicates and bursts:** groups identical and very similar photos using a perceptual hash made on the phone. Burst photos taken within seconds of each other are grouped too. Each group marks a best-guess keeper: highest resolution first, then sharpest.
- **Blurry photos:** shows a sharpness estimate, worst first. A photo is marked only after you confirm.
- **Screenshots and saved chat images:** a separate section, found by their folder path.
- **Swipe deck:** swipe left to mark for delete and right to keep. Buttons do the same job. Undo and a progress count are always shown.
- **Review last month:** photos taken in the previous calendar month. An optional monthly reminder is off by default.
- **Review and delete:** shows every marked photo, the count, and the space it should free. Deletion uses Android's own confirmation dialog.
- **Settings:** monthly reminder, update check, and What's new.

## Privacy and permissions

All photo checking happens on the phone. The app does not request internet access except for the optional update check to this repository's GitHub releases. No photo data leaves the phone.

Photo Declutter asks for the smallest set of permissions:

- Photo access. Android 13 uses `READ_MEDIA_IMAGES`. Android 14 and newer also uses `READ_MEDIA_VISUAL_USER_SELECTED`, so you can share only some photos. Android 12 and older uses `READ_EXTERNAL_STORAGE`.
- Notifications, only when you turn on the monthly reminder on Android 13 or newer.
- Install unknown apps, only when you choose to install an update.
- Internet, only for the update check.

The app never asks for write access to your photos. Deletion is always confirmed by Android. Android 8, 9, and 10 do not have the batch system delete dialog, so on those versions the app shows the marked list and asks you to delete in the phone's Gallery instead.

**Only local photos on this phone are listed and can be deleted.** Google Photos cloud-only items are not in the phone's media list, so Photo Declutter never sees or deletes them. Videos are not included in 1.0.0.

## Install

Download the latest APK from the [releases page](https://github.com/dirtymangotini-byte/photo-declutter-android/releases/latest). Open it on the phone and allow installs from this source when Android asks. The APK is signed with a fixed public debug key stored in this repository, not a Play key. Every release uses the same key, so newer APKs install over older ones.

The `android-latest` release always holds the newest APK for older installs.

## Updates

Photo Declutter checks this repository's GitHub releases quietly at most once a day when the app opens, and when you tap **Check for updates** in About. If a newer build exists, the app shows its What's new and lets you download it. Network errors stay silent. The only network destinations are `api.github.com` and this repository's release downloads.

## Build

You need JDK 17 and Android SDK platform 36 with build-tools 36.0.0.

```bash
./gradlew assembleDebug
./gradlew testDebugUnitTest
./gradlew connectedDebugAndroidTest   # needs a running emulator or phone
```

## Release

The release workflow runs automatically on a green push to `main`. If the tag for the version in `app/build.gradle.kts` (for example `v1.0.0`) does not exist, it builds the signed APK, creates the tag, publishes that version's release, and updates the `android-latest` release. It never moves an old version tag. To release a new version, raise `versionCode` and `versionName`, add that version to `CHANGELOG.md`, and push to `main` after CI is green.

## Project layout

- `app/src/main/java/com/mangotini/declutter/` — app code
- `app/src/test/` — unit tests
- `app/src/androidTest/` — emulator UI tests, including a generated library of 3,000 photos
- `.github/workflows/` — CI and release workflows
- `CHANGELOG.md` — release notes, also shown inside the app
- `signing/debug.keystore` — public fixed key used for every build (alias `androiddebugkey`, store and key password `android`)

## Licence

Photo Declutter is free software under the GNU General Public License, version 3 or later. See [LICENSE](LICENSE).

# <img src="apple/Sources/Assets.xcassets/AppIcon.appiconset/AppIcon.png" width="36" height="36" alt=""> BeamPrompter

Read a script over your front camera while you record. The saved video includes your picture and audio. The script, cues and controls stay off camera.

## Downloads

| | Android | iPhone and iPad |
| --- | --- | --- |
| Download | [Signed APK](https://github.com/HighkickDude/beamprompter/releases/latest) | [Unsigned IPA](https://github.com/HighkickDude/beamprompter/releases/download/ios-3/BeamPrompter-unsigned.ipa) · [Installation guide](apple/README.md) |
| Requirements | ARM64 Android 8+ | iOS or iPadOS 17+ and personal signing |
| Scrolling | Fixed speed or offline voice sync | Fixed speed or Apple on-device voice sync where supported |
| Scripts | Organized by project | Saved in the app |
| Video | MP4 saved to the gallery | Review in **Takes** and export to Photos |

**Installing the IPA** requires a Mac or Windows PC and an Apple Account to sign the app for your device. With a free account, refresh it every seven days.

## Record a take

1. Paste a script or import a `.txt` file. Put directions like `[SMILE]` in brackets to skip them while reading.
2. Tap **Prompt** and then the camera icon. Allow camera and microphone access.
3. Tap **Record**. Tap any word or scroll back to repeat a line. Tap **Stop** when you finish.
4. On Android, wait for the save confirmation and look in `Movies/BeamPrompter`. On iPhone and iPad, open **Takes** in the script library.

**Android voice sync** — In **Settings → Speech model**, choose a language and tap **Download & use**. The app downloads the model once. Fixed speed works without a model. Manage updates under **Settings → Updates**.

**Privacy** — BeamPrompter keeps scripts and recordings on your device and requires no in-app account. Your device's backup and photo sync settings still apply.

## Build from source

**Android** requires JDK 17, Android SDK 35, Bash and curl. From the repository root, run

```sh
bash scripts/fetch-deps.sh
./gradlew testReleaseUnitTest assembleRelease
```

The [release workflow](.github/workflows/build-apk.yml) publishes signed APKs and the [speech models](app/src/main/assets/models.json) used by the app. A local build needs the same signing key to update an existing installation.

**iPhone and iPad** — Follow the [Xcode setup instructions](apple/README.md).

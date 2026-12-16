# <img src="docs/icon.svg" width="36" height="36" alt=""> BeamPrompter

Read a script over your front camera while you record. The saved video includes your picture and audio. The script, cues and controls stay off camera.

**[Open in Safari on iPhone or iPad](https://highkickdude.github.io/beamprompter/)** · **[Download the latest Android APK](https://github.com/HighkickDude/beamprompter/releases/latest)**

## Choose a version

| | Web in Safari | Android app | Native iPhone and iPad app |
| --- | --- | --- | --- |
| Get started | Open the link above | Install the APK on ARM64 Android 8+ | [Build and sign with Xcode](apple/README.md) for iOS or iPadOS 17+ |
| Scrolling | Set a reading speed | Fixed speed or offline voice sync | Fixed speed or Apple on-device voice sync where supported |
| Scripts | Saved in this browser | Organized by project | Saved in the app |
| Video | Save or share before closing the page | MP4 saved to the gallery | Review in **Takes** and export to Photos |

The native Apple app is available as source code. There is no App Store or TestFlight download yet.

## Record a take

1. Paste a script or import a `.txt` file. Put directions like `[SMILE]` in brackets to skip them while reading.
2. In Safari, tap **Open camera**. In the Android or native Apple app, tap **Prompt** and then the camera icon. Allow camera and microphone access.
3. Tap **Record**. Tap any word or scroll back to repeat a line. Tap **Stop** when you finish.
4. In Safari, keep the page open and choose **Share / Save** or **Download** to keep your take. On Android, wait for the save confirmation and look in `Movies/BeamPrompter`.

**Android voice sync** — In **Settings → Speech model**, choose a language and tap **Download & use**. The app downloads the model once. Fixed speed works without a model. Manage updates under **Settings → Updates**.

**Privacy** — No account is required. BeamPrompter keeps scripts and recordings on your device. Libraries are separate across devices and browsers. Your device's backup and photo sync settings still apply.

## Build from source

**Android** requires JDK 17, Android SDK 35, Bash and curl. From the repository root, run

```sh
bash scripts/fetch-deps.sh
./gradlew testReleaseUnitTest assembleRelease
```

The [release workflow](.github/workflows/build-apk.yml) publishes signed APKs and the [speech models](app/src/main/assets/models.json) used by the app. A local build needs the same signing key to update an existing installation.

**iPhone and iPad** — Follow the [Xcode setup instructions](apple/README.md).

**Web** — Serve [`docs/`](docs/) over HTTPS for camera access. No build step is required.

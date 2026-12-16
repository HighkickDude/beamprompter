<img src="assets/icon.svg" width="64" height="64" alt="">

# BeamPrompter

Read a script over your front camera while recording yourself on a phone or tablet.
The video contains your picture and microphone audio. The script, cues and controls stay on screen.

**[Open the web prompter](https://highkickdude.github.io/beamprompter/)** &nbsp; · &nbsp;
**[Download the Android APK](https://github.com/HighkickDude/beamprompter/releases/latest)** &nbsp; · &nbsp;
**[Build the iPhone and iPad app](apple/README.md)**

## Record your first take

**iPhone and iPad in Safari** &nbsp; Open the [web prompter](https://highkickdude.github.io/beamprompter/),
paste or import a script, then tap **Open camera**. Allow camera and microphone access.
Tap **Record**, read the script, then tap **Stop**. Review the take and use **Share / Save**
or **Download** before leaving the page. Keep the tab open during recording. Long takes
need more memory. Choose **Rehearse** to read without the camera.

**Android** &nbsp; Install the latest APK on an ARM64 phone or tablet running Android 8 or later.
Choose a script, tap **Prompt**, then the video camera icon. Allow camera and microphone
access and wait for the preview. Tap **Record**, then **Stop** when you finish. Wait for
the saved message. The MP4 appears in your gallery under `Movies/BeamPrompter`. Older
Android versions also need storage access. Leave space for the temporary recording while the
app saves. The selected mic feeds both the video and voice sync at 16 kHz mono.

**Native iPhone and iPad app** &nbsp; The [SwiftUI project](apple/) targets iOS and iPadOS 17 and later.
It requires Xcode and Apple signing for installation on a device. In **Prompt**, enable the
camera and tap **Record**. Open **Takes** in the library to play, share or save a movie to Photos.

| Version | Scrolling | Where scripts are saved |
| --- | --- | --- |
| Web | Adjustable fixed speed | Current browser on this device |
| Android | Fixed speed or offline voice sync with a downloaded model | App library, organized by project |
| Native iPhone and iPad | Fixed speed or Apple on-device speech recognition where supported | App library |

No GitHub account is required. BeamPrompter does not upload scripts, microphone audio or video.
Device backups, photo sync and the destinations you share to depend on your settings.
Each version keeps a separate library. Import a plain text file to use the same script on another device.

## Android features

- **Offline streaming speech recognition** with [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx),
  with a choice of 12 models in Settings:
  - **Light**, for any phone: Kroko English, German, French and Spanish, and Vosk Russian.
  - **Balanced:** Fast Conformer English, Zipformer English, Chinese and Korean, and a
    Zipformer that covers 8 languages (Arabic, Chinese, English, Indonesian, Japanese, Russian,
    Thai, Vietnamese).
  - **Heavy:** NVIDIA Nemotron English and Nemotron 3.5 Multilingual (28 languages, with
    automatic detection or a language you set).

  The list lives in `app/src/main/assets/models.json`.
- **Cues**: text in square brackets, like `[SMILE]` or `[COUNT 1-2-3 ON FINGERS]`, is shown in its
  own color and never waited for.
- **Script library**: scripts are filed in projects. Create, rename, duplicate, move and delete them,
  or import `.txt` files.
- **Mirrored text for the glass**, plus a vertical flip, with controls that stay readable on the tablet.
- **Eye-line markers**: the line you're reading sits level with the camera lens.
- **Text and layout options**: font, weight, size, line spacing, letter spacing, alignment, ALL CAPS,
  side margins (up to 480 dp), text and background colors, how the current word is marked, how dim
  the text already read is, progress bar, scroll smoothness.
- **Microphone choice**: built-in mics, USB-C and wireless receivers, headset jacks and Bluetooth
  headsets, with a level meter to test them.
- **Countdown** of 1 to 10 seconds before a take, or none.
- **Fixed-speed mode** (words per minute) when you don't want voice sync.
- **Remote control**: Bluetooth clickers and keyboards work: Space/Enter start and stop, ↑/↓ nudge,
  R goes back to the top.
- **Pickups and retakes**: tap a word to carry on from it, or scroll the script by hand and it
  carries on from the line left on the eye-line. Start a passage over out loud and voice sync goes
  back to it after three words (four when it's more than about 40 words back). Tap beside the text,
  or long-press, to show or hide the controls.
- **Updates itself** from this repository's Releases page.

`design/mockup.html` is an interactive mockup of the first version, which opens in any browser.

## Android speech models and updates

Recording works at fixed speed without downloading a model. For voice sync, go to
**Settings → Speech model**, expand a group, and tap **Download & use**. The first
download is about 30–670 MB depending on the model. If the RTF figure in the prompter
turns red, the model is falling behind. Try a lighter one.

Updates and models download from public GitHub releases. The app checks for updates once
on startup by default. Change automatic checks and installation under **Settings → Updates**.
Android may ask for permission to install updates.

**Upgrading from builds 3–8** &nbsp; Install the latest APK over your existing app to preserve
your library and settings. The new app drops the saved GitHub token on first launch.
If you created a token just for BeamPrompter, you can revoke it in your GitHub account.

## Build Android

Needs JDK 17 and the Android SDK (Android Studio includes both).

```bash
bash scripts/fetch-deps.sh          # sherpa-onnx AAR
./gradlew testReleaseUnitTest assembleRelease
```

For an offline test build with a model inside the APK, run
`BUNDLE_MODEL=<model id> bash scripts/fetch-deps.sh` first (`scripts/fetch-model.sh --list` lists the ids).

### Signing and updates

Android installs an update only if it's signed with the same key as the installed app. The cloud
build signs with the key in the repository secrets `BEAM_KEYSTORE_BASE64`, `BEAM_KEYSTORE_PASSWORD`
and `BEAM_KEY_ALIAS`; local builds use `keystore/keystore.properties` (git-ignored). Keep a backup of
`keystore/`: if the key is lost, the next build can't update the app, and it has to be reinstalled.

The cloud build numbers each build with its run number and publishes it as a `build-N` release. The
speech models are published once each as `model-<id>` releases (marked pre-release) that the app
downloads. To offer another sherpa-onnx streaming transducer, add it to `models.json` and push.

## Rig tips

- Within about 1.5 m of the tablet in a quiet room, the built-in mics are fine. Farther away, or with fan
  noise, plug a USB-C lavalier or a wireless receiver (DJI Mic, Rode Wireless) into the tablet and pick
  it in Settings → Microphone.
- On a 70/30 beamsplitter, set brightness to about 75–85%. Black pixels stay invisible on the glass.
- Set **Eye-line height** (tune icon in the prompter) so the red markers sit level with the lens.

## Project layout

```
apple/                            native iOS and iPadOS app, XcodeGen project and tests
docs/                             static web prompter served by GitHub Pages
app/src/main/java/com/beamprompter/
  recording/                      Android camera takes, audio encoding and gallery export
  MainActivity.kt                 permissions, fullscreen, keep screen on
  data/ScriptLibrary.kt           projects and scripts, saved as JSON
  data/PrompterSettings.kt        every display, playback, mic and update setting
  engine/VoiceSyncAligner.kt      matches what was heard to the script (fuzzy, windowed)
  engine/OfflineSpeechEngine.kt   microphone → sherpa-onnx streaming recognizer
  engine/SpeechModels.kt          model catalog and one-time download
  engine/MicDevices.kt            lists microphones
  update/GitHubReleases.kt        public release listings and resumable downloads
  update/AppUpdater.kt            downloads and installs new builds
  ui/AppViewModel.kt              app state, voice/fixed-speed sync, countdown
  ui/LibraryScreen.kt             projects, scripts, editor
  ui/PrompterScreen.kt            mirrored prompter, HUD, settings panel
  ui/SettingsContent.kt           settings sections and the Settings screen
scripts/fetch-deps.sh             downloads the AAR (git-ignored)
scripts/fetch-model.sh            downloads a speech model
.github/workflows/build-apk.yml   cloud build, model publishing
```

Created in [T3 Code](https://t3.codes).

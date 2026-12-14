<img src="assets/icon.svg" width="64" height="64" alt="">

# BeamPrompter

A voice-synced teleprompter for a beamsplitter rig, built for the Samsung Galaxy Tab S8+ and
working on Android phones too.
Speech recognition runs fully offline on the tablet, and the script follows your voice:
it waits while you ad-lib and catches up if you skip a line.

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

## Install on the tablet

The app is about 50 MB. It downloads the speech model you pick (30–670 MB) once.

1. On the tablet, open `github.com/<you>/beamprompter/releases/latest` and tap the `.apk`.
2. Tap the APK in **My Files**. If Samsung blocks unknown apps, tap **Settings**, allow **My Files**,
   go back and tap **Install**. If Play Protect warns about an unknown developer, choose
   **More details → Install anyway** (normal for a self-built app).
3. Open **BeamPrompter**, tap **Grant Mic**, then **Set up** on the banner.
4. The repository is private, so the app needs a read-only token to download from it. Tap
   **Create a token on GitHub** and make a fine-grained token with:
   - **Repository access:** Only select repositories → `beamprompter`
   - **Permissions:** Contents → Read-only
   - **Expiration:** as long as you like (when it expires, paste a new one here)

   Copy the token, paste it into **GitHub token** and tap **Save**.
5. Under **Speech model**, pick one for your language and device and tap **Download & use**.
6. Tap **Allow BeamPrompter to install updates** under Updates and switch it on.

From then on, the app checks for a new build once each time it starts, downloads it in the
background, and installs it when you're in the script library (never during a take). Turn that off
in Settings → Updates to install updates yourself.

During voice sync the top bar shows a speed figure (RTF, decoding time ÷ speaking time).
Green means the model comfortably keeps up; red means it falls behind, and a lighter model is the
better choice.

## Build it yourself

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
app/src/main/java/com/beamprompter/
  MainActivity.kt                 permissions, fullscreen, keep screen on
  data/ScriptLibrary.kt           projects and scripts, saved as JSON
  data/PrompterSettings.kt        every display, playback, mic and update setting
  engine/VoiceSyncAligner.kt      matches what was heard to the script (fuzzy, windowed)
  engine/OfflineSpeechEngine.kt   microphone → sherpa-onnx streaming recognizer
  engine/SpeechModels.kt          model catalog and one-time download
  engine/MicDevices.kt            lists microphones
  update/GitHubReleases.kt        reads the private repo's releases with the token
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

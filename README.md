<img src="assets/icon.svg" width="64" height="64" alt="">

# BeamPrompter

A voice-synced teleprompter for a beamsplitter rig, built for the Samsung Galaxy Tab S8+.
Speech recognition runs fully offline on the tablet, and the script follows your voice:
it waits while you ad-lib and catches up if you skip a line.

- **Offline streaming speech recognition** with [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx)
  and NVIDIA's Nemotron Speech Streaming 0.6B model (English, int8, 160 ms chunks).
- **Mirrored text for the glass**, plus a vertical flip, with controls that stay readable on the tablet.
- **Eye-line markers**: the line you're reading sits level with the camera lens.
- **Manual speed mode** (words per minute) when you don't want voice sync.
- **Remote control**: Bluetooth clickers and keyboards work: Space/Enter start and stop, ↑/↓ nudge,
  R goes back to the top. Long-press a word to jump there for a pickup.
- The script and rig settings are kept between launches.

`design/mockup.html` is an interactive mockup of the app that opens in any browser.

## Install on the tablet

The APK is about 700 MB because the speech model is inside it.

1. Get `BeamPrompter-….apk` onto the tablet, by any of:
   - **Cloud build:** every push to `main` builds the APK and publishes it on the repo's **Releases**
     page. On the tablet, open `github.com/<you>/beamprompter/releases/latest` and tap the `.apk`.
   - **USB:** copy the APK to the tablet's Download folder.
   - **adb:** with USB debugging on, run `adb install -r app/build/outputs/apk/debug/app-debug.apk`.
2. Tap the APK in **My Files**. If Samsung blocks unknown apps, tap **Settings**, allow **My Files**,
   go back and tap **Install**. If Play Protect warns about an unknown developer, choose
   **More details → Install anyway** (normal for a self-built app).
3. Open **BeamPrompter**, tap **Grant Mic**, wait for "Offline ASR ready" to turn green, then tap **Prompt**.

During voice sync the top bar shows a speed figure (RTF, decoding time ÷ speaking time).
Green means the model comfortably keeps up; red means it falls behind, and the lighter
Zipformer model (below) is the better choice.

## Build it yourself

Needs JDK 17 and the Android SDK (Android Studio includes both).

```bash
bash scripts/fetch-deps.sh                     # sherpa-onnx AAR + Nemotron model (~700 MB download)
bash scripts/fetch-deps.sh zipformer-en-fp32   # or: the lighter Zipformer model from 2023
./gradlew testDebugUnitTest assembleDebug
```

The APK lands in `app/build/outputs/apk/debug/app-debug.apk`. On GitHub, **Run workflow** on the
Actions tab lets you pick the model.

## Rig tips

- Within about 1.5 m of the tablet in a quiet room, the built-in mics are fine. Farther away, or with fan
  noise, plug a USB-C lavalier or a wireless receiver (DJI Mic, Rode Wireless) into the tablet.
- On a 70/30 beamsplitter, set brightness to about 75–85%. Black pixels stay invisible on the glass.
- Set **Eye-Line Height** (tune icon) so the red markers sit level with the lens.

## Project layout

```
app/src/main/java/com/beamprompter/
  MainActivity.kt                 permissions, fullscreen, keep screen on
  engine/VoiceSyncAligner.kt      matches what was heard to the script (fuzzy, windowed)
  engine/OfflineSpeechEngine.kt   microphone → sherpa-onnx streaming recognizer
  ui/TeleprompterViewModel.kt     state, voice/manual sync, countdown
  ui/TeleprompterScreen.kt        editor, mirrored prompter, HUD, settings
  ui/PrompterPrefs.kt             remembers script and rig settings
scripts/fetch-deps.sh             downloads the AAR and model (both git-ignored)
.github/workflows/build-apk.yml   cloud build
```

Created in [T3 Code](https://t3.codes).

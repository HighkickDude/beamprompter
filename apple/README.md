# BeamPrompter for iPhone and iPad

BeamPrompter runs on iOS and iPadOS 17 or later. The IPA requires personal signing. Opening it in Files alone won't install it. There is no App Store or TestFlight release yet.

## Install the IPA with AltStore Classic

1. Set up [AltStore Classic](https://faq.altstore.io/altstore-classic) using a Mac or Windows PC and your Apple Account. This third-party tool signs apps for your own device. Setup requires Developer Mode.
2. Download [BeamPrompter-unsigned.ipa](https://github.com/HighkickDude/beamprompter/releases/download/ios-3/BeamPrompter-unsigned.ipa) to Files on your iPhone or iPad.
3. With AltServer running on your computer, open **My Apps** in AltStore Classic, tap **+** and select the IPA.
4. With a free Apple Account, [refresh the app](https://faq.altstore.io/altstore-classic/your-altstore) before the seven-day signing period ends. Keep AltServer available for refreshes.

## Build and install with Xcode

Use a Mac with a current Xcode and the iOS SDK. From this directory, generate the project using [XcodeGen](https://github.com/yonaskolb/XcodeGen).

```sh
brew install xcodegen
xcodegen generate
open BeamPrompter.xcodeproj
```

Select the **BeamPrompter** scheme. For a physical device, choose your development team under **Signing & Capabilities** and a unique bundle identifier if needed. Connect your iPhone or iPad, select it as the destination, and choose **Product → Run**. Run **Product → Test** to exercise script matching. The generated project is ignored by Git. Keep any custom signing settings in mind when regenerating it.

## Read and record

1. Open the sample, create a script or import a UTF-8 text file. Text inside square brackets appears in amber and is skipped during playback.
2. Tap **Prompt**. Use the sliders button to choose the speed, countdown, text and cue sizes, margins, eye-line, mirror mode or preview brightness. For **Voice sync**, select a language supported for on-device recognition on your device. Fixed speed works without speech services.
3. For a rehearsal, leave the camera off and tap **Start**. To film, tap the camera button first, allow access to the camera and microphone, frame your shot and tap **Record**. Keep the device in the same orientation during the take.
4. Tap a word to restart there or drag a line to the markers. In voice mode, repeating a distinctive phrase can move the script back. If recognition stops unexpectedly, the prompter continues at your fixed speed.
5. Tap **Stop** to save. The camera switches off after each recording. The movie contains camera video and microphone audio only. Return to the script library and open **Takes** to review, share, delete or save a copy to Photos.

## Storage and capabilities

Scripts live in Application Support. Movies are local QuickTime files in the app's Documents folder, also exposed in Files. Export important takes before deleting the app. The app asks for permission to add to Photos only when exporting a take. There is no GitHub sign-in or upload step.

Apple's on-device Speech framework handles voice matching. The Android speech-model catalog, project folders, external microphone selector and APK updater are Android-specific. The Apple version uses the system audio route. Test front-camera framing, audio, interruptions, language availability and export on physical hardware. The simulator is useful for editing and fixed-speed reading.

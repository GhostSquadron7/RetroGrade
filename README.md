# RetroGrade — Free Instant Polaroid Camera for Android

> **Every moment deserves a print.**

**RetroGrade** is a native Android instant Polaroid camera and analog photo studio built with **Kotlin**, **Jetpack Compose**, **Material 3**, **CameraX**, **Camera2Interop**, **Room**, and **DataStore**.

RetroGrade processes all camera photos and edits **100% locally on your device** and does not require a paid subscription, cloud account, or internet connection.

---

## Direct APK Download

- **Latest Android APK (direct download):** [https://github.com/GhostSquadron7/RetroGrade/releases/download/v1.2.0/RetroGrade.apk](https://github.com/GhostSquadron7/RetroGrade/releases/download/v1.2.0/RetroGrade.apk)
- **Source Code Repository:** [https://github.com/GhostSquadron7/RetroGrade](https://github.com/GhostSquadron7/RetroGrade)
- **All Versions & Release History:** [https://github.com/GhostSquadron7/RetroGrade/releases](https://github.com/GhostSquadron7/RetroGrade/releases)

> **Note:** If the direct APK download link returns **404 Not Found**, check the [Releases page](https://github.com/GhostSquadron7/RetroGrade/releases) until the first release (`v0.1.0`) has finished publishing.

---

## Screenshots

*Screenshots will be added once captured from a physical Android device or emulator.*

| Live Instant Camera | Dynamic Island Polaroid Ejection | Photo Studio Editor | Local Print Box Gallery |
| :---: | :---: | :---: | :---: |
| *(Screenshot placeholder)* | *(Screenshot placeholder)* | *(Screenshot placeholder)* | *(Screenshot placeholder)* |

---

## Features

- **Native Instant Camera (CameraX + Camera2):** Live viewfinder with mechanical shutter curtains, circular shutter button, multi-camera switching, pinch & step zoom, tap-to-focus, exposure compensation, self-timer (`OFF` / `3s` / `10s`), hardware LED flash with automatic warm screen-flash simulation, front/webcam selfie mirroring, and mechanical shutter audio & haptics.
- **Dynamic Island Polaroid Ejection & Development:** Dynamically measures the device display cutout, smoothly expands a black pill overlay, and physically ejects each captured photo from the capsule. Photos gradually develop over ~4 seconds—**shake your phone** (hardware accelerometer) to reveal prints faster, tap **Skip**, and add handwritten border captions.
- **Five Instant Print Formats:** Classic Polaroid, Mini Polaroid, Square Instant, Vertical Photo Strip (3-frame triptych), and Standard Photograph.
- **Complete Offline Photo Studio:** 12+ vintage film filters (Polaroid 600, Kodachrome, Warm Portra, Faded 1978, Retro Pop, Mint 400, Silver B&W, Cream Mono, Heirloom Sepia, Golden Hour, Pastel Haze), brightness/contrast/saturation/exposure/temperature/grain/vignette sliders, 8 Polaroid frame colorways, retro date stamp, crop & rotate, draggable stickers, draggable text labels, freehand brush drawing, and Undo/Redo.
- **Paginated Local Gallery (Print Box):** Room-backed indexed pagination, newest/oldest sorting, favorites filter, pinch-to-zoom full-screen viewer, non-destructive re-editing, Android Share Sheet, and full-resolution export to `Pictures/RetroGrade` via MediaStore.
- **Adaptive Performance Profiles:** Auto-detects device RAM (3GB–8GB+) with `Auto`, `Balanced`, `Performance`, and `Low Memory` modes in Settings while always preserving full-resolution (`2400px`, JPEG 96) final prints.
- **Emulator Webcam Testing Mode (Debug Builds Only):** Inspects and switches dynamic Camera2/CameraX virtual and external webcam inputs on Android Emulator without exposing developer controls in production builds.

---

## Compatibility & App Details

- **Minimum Android Version:** Android 8.0 Oreo (**API 26**)
- **Target / Compile SDK:** Android API 37
- **Application ID:** `com.aistudio.snapora.vxkrmp`
- **Architecture:** MVVM, 100% Kotlin & Jetpack Compose

---

## Installation Instructions (Android Phone)

1. Open the [direct download link](https://github.com/GhostSquadron7/SNAPORA/releases/latest/download/RetroGrade.apk) in your phone's browser.
2. Once `RetroGrade.apk` finishes downloading, tap it in your notifications or **Files** app.
3. If Android prompts you, enable **Install unknown apps** for your browser or Files app.
4. Tap **Install**, launch **RetroGrade**, and grant **Camera** permission to start shooting instant prints.

> **Testing Build Notice:** Early releases built without production keystore secrets are clearly marked as **Testing Builds (Debug-Signed)**. When switching later from a debug-signed testing APK to a production-signed release APK, uninstall the testing build first so Android accepts the new signing certificate.

---

## Privacy

- **100% Local Processing:** Camera preview, photo capture, filters, development animations, gallery storage, and exports all run strictly on your device.
- **Zero Cloud or Accounts:** No login, no paid subscriptions, no cloud uploads, no ads, and no analytics or tracking SDKs.
- **Minimal Permissions:** Uses only `CAMERA`, `VIBRATE`, and legacy `WRITE_EXTERNAL_STORAGE` (strictly capped at Android 8–9 / `maxSdkVersion="28"`). Declares **no `INTERNET` permission** and uses Android's zero-permission Photo Picker for importing photos.

---

## Automated GitHub Actions Builds & Releases

### Continuous Integration (`.github/workflows/android-build.yml`)
- Runs automatically on every push or pull request to `main`/`master` and supports manual runs via **Actions → Run workflow**.
- Compiles Kotlin, runs Android Lint (`:app:lintDebug`), executes all JVM/Robolectric unit tests (`:app:testDebugUnitTest`), builds the debug testing APK, renames it to **`RetroGrade.apk`**, and uploads it as a downloadable artifact.

### Automatic GitHub Releases (`.github/workflows/android-release.yml`)
Whenever you publish a version tag starting with `v` (for example `v0.1.0`):

```bash
git tag v0.1.0
git push origin v0.1.0
```

GitHub Actions automatically:
1. Runs Lint and all unit tests.
2. Builds the APK (signed production APK + Play Store AAB if signing secrets are configured, or debug-signed testing APK otherwise).
3. Verifies `RetroGrade.apk` exists and generates its SHA-256 checksum.
4. Publishes a **normal GitHub Release** (not a prerelease) with version info, installation instructions, and **`RetroGrade.apk`** attached so `.../releases/latest/download/RetroGrade.apk` always points to the newest release while keeping older releases archived.

### Preparing Signed Production APKs & Play Store AABs
Never commit a keystore or password to Git. Instead, add these repository secrets under **Settings → Secrets and variables → Actions**:

| GitHub Secret | Description |
| --- | --- |
| `KEYSTORE_BASE64` | Base64-encoded upload keystore (`base64 -w 0 my-upload-key.jks`) |
| `STORE_PASSWORD` | Keystore password |
| `KEY_PASSWORD` | Key password for the `upload` alias |

Once configured, both CI and Release workflows automatically generate a signed production `RetroGrade.apk` and Play Store `RetroGrade.aab`.

---

## Building Locally in Android Studio

1. Install **Android Studio** with **JDK 21** and Android SDK 37.
2. Clone this repository and open the root folder in Android Studio.
3. Run tests and build the debug APK:
   ```bash
   ./gradlew :app:testDebugUnitTest
   ./gradlew :app:lintDebug
   ./gradlew :app:assembleDebug
   ```
   Debug APK output: `app/build/outputs/apk/debug/app-debug.apk`.

---

## Version History

- **`v0.1.0` (Initial Testing Release — pending first tag push):** Full native CameraX instant camera, Dynamic Island Polaroid ejection & shake-to-develop animation, 5 print formats, offline Photo Studio editor, paginated local Print Box gallery, adaptive RAM performance profiles, self-timer, screen-flash simulation, and debug-only emulator webcam testing mode.

---

## Known Limitations

- Initial releases before configuring GitHub Actions signing secrets are **debug-signed testing builds**, not Play Store production releases.
- Live camera features (autofocus, exposure compensation, hardware LED flash, optical/digital zoom) depend on each Android device's Camera2 hardware capabilities; unsupported controls gracefully hide or fall back (e.g., warm screen-flash simulation).
- **Camera Testing Mode** for Android Emulator laptop webcams is compiled only in debug builds (`BuildConfig.DEBUG`) and is excluded from production release builds.

---

## Reporting Bugs

Found an issue or device-specific camera quirk? Open an issue at [https://github.com/GhostSquadron7/Snapora/issues](https://github.com/GhostSquadron7/Snapora/issues).

Please include:
1. Device model and Android version (e.g., Pixel 8, Android 15).
2. RetroGrade version tag (e.g., `v0.1.0`).
3. Steps to reproduce and whether it happened on front, rear, or emulator webcam.

---

## License

Released under the [MIT License](LICENSE).

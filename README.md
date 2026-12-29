# RetroGrade — Free Instant Polaroid Camera for Android

> **Every moment deserves a print.**

**RetroGrade** is a native Android instant Polaroid camera and analog photo studio built with **Kotlin**, **Jetpack Compose**, **Material 3**, **CameraX**, **Camera2Interop**, **Room**, and **DataStore**.

RetroGrade processes all camera photos, film presets, print frames, and edits **100% locally on your device** with no subscriptions, no cloud accounts, and no ads.

---

## Direct APK Download (v1.3.1)

- **Latest Stable Android APK (v1.3.1):** [https://github.com/GhostSquadron7/RetroGrade/releases/download/v1.3.1/RetroGrade.apk](https://github.com/GhostSquadron7/RetroGrade/releases/download/v1.3.1/RetroGrade.apk)
- **Always-Latest Direct Download:** [https://github.com/GhostSquadron7/RetroGrade/releases/latest/download/RetroGrade.apk](https://github.com/GhostSquadron7/RetroGrade/releases/latest/download/RetroGrade.apk)
- **Source Code Repository:** [https://github.com/GhostSquadron7/RetroGrade](https://github.com/GhostSquadron7/RetroGrade)
- **All Versions & Release History:** [https://github.com/GhostSquadron7/RetroGrade/releases](https://github.com/GhostSquadron7/RetroGrade/releases)

---

## What's New in v1.3.1

- **Seamless Physical & Logical Lens Switching:** Eliminates redundant camera device/session teardowns during logical multi-camera zoom transitions, reuses open logical `CameraDevice` instances across physical-stream switches, holds the last preview frame cleanly with atomic color-normalization staging to avoid black flashes, and prevents lens hunting near crossover thresholds via adaptive focal-gap hysteresis and short switch cooldowns.
- **Smooth Hardware Zoom Transitions:** Coalesces rapid pinch/slider zoom gestures onto the Camera2 handler thread and applies smooth logarithmic ease-out zoom glides for quick-access stops (`0.5× | 1× | 2× | 3× | 6× | 8×`, capped at `10×`) while snapping immediately when the shutter is pressed.
- **Intelligent Autofocus & Sensor-Accurate Tap-to-Focus:** Maps viewfinder taps accurately across sensor orientation, display rotation, front-camera mirroring, aspect-ratio crop, and active zoom crop; tracks real Camera2/CameraX AF lock states (`FOCUSING`, `LOCKED_SUCCESS`, `LOCKED_FAILED`); cancels obsolete AF triggers; resumes continuous picture autofocus automatically; optimizes close-up/macro lens selection in Smart Hybrid mode; and waits briefly (up to 450 ms) for scanning AF to settle on non-flash shots.
- **Exposure, OIS Stabilization & Centralized Camera State:** Preserves AE/AF metering regions across tap-to-focus, keeps OIS active while preventing EIS video-stabilization interference on still streams, and coordinates camera lifecycle transitions through a centralized `CameraEngineState` state machine with clean background/pause resource teardown.

---

## Features

- **Native Instant Camera (CameraX + Camera2):** Live viewfinder with mechanical shutter curtains, circular orange shutter button, Universal Hybrid Optical & Digital Zoom Engine, native flash synchronization & warm screen-flash fallback, tap-to-focus, exposure compensation, self-timer (`OFF` / `3s` / `10s`), front selfie mirroring, and mechanical shutter audio & haptics.
- **Dynamic Island Polaroid Ejection & Development:** Dynamically measures the device display cutout, expands the capsule overlay, and ejects each captured print. Shake your phone (accelerometer) to develop faster, tap **Skip**, and add handwritten border captions.
- **Five Instant Print Formats:** Classic Polaroid, Mini Polaroid, Square Instant, Vertical Photo Strip (Single Shot & Triple Shot), and Standard Photograph (`3:4`, `4:3`, `9:16`, `1:1`).
- **Complete Offline Photo Studio:** 26 curated analog film presets (Original, Polaroid & Instant, Professional 35mm, Vintage & Editorial, Night & Flash), 20 print & poster frames with custom border colours/thickness/texture, automatic RetroGrade Signature watermark, exposure/contrast/saturation/temperature/grain/vignette sliders, retro date stamp, crop & rotate, draggable stickers, text overlays, freehand brush drawing, and Undo/Redo.
- **Paginated Local Gallery (Print Box):** Room-backed indexed pagination, newest/oldest sorting, favorites filter, pinch-to-zoom full-screen viewer, non-destructive re-editing, Android Share Sheet, and full-resolution export to `Pictures/RetroGrade` via MediaStore.
- **Adaptive Performance Profiles:** Auto-detects device RAM with `Auto`, `Balanced`, `Performance`, and `Low Memory` modes in Settings while preserving full-resolution final prints.
- **Camera Hardware Diagnostics:** Runtime Camera2 inspection of physical/logical lenses, focal lengths, OIS, RAW capability, and exportable hardware report.

---

## Compatibility & App Details

- **Current Version:** `v1.3.1` (`versionCode = 5`)
- **Minimum Android Version:** Android 8.0 Oreo (**API 26**)
- **Target / Compile SDK:** Android API 36
- **Application ID:** `com.aistudio.snapora.vxkrmp`
- **Architecture:** MVVM, 100% Kotlin & Jetpack Compose

---

## Installation & Updating on Android

### Updating from an Existing RetroGrade Installation (v1.3.0 → v1.3.1)
1. Open **RetroGrade → Settings → Check for Updates**.
2. Tap **Download & Install** when **v1.3.1** appears.
3. RetroGrade verifies the APK's SHA-256 checksum, application ID, `versionCode`, and signing certificate before launching Android's native installer — all saved photos, edits, and settings are preserved in place.

### First-Time Installation
1. Open the [direct download link](https://github.com/GhostSquadron7/RetroGrade/releases/latest/download/RetroGrade.apk) in your phone's browser.
2. Once `RetroGrade.apk` finishes downloading, tap it in your notifications or **Files** app.
3. If Android prompts you, allow **Install unknown apps** for your browser or Files app.
4. Tap **Install**, launch **RetroGrade**, and grant **Camera** permission to start shooting instant prints.

> **Signing Compatibility Notice:** Upgrades between matching-signed builds install directly over previous versions without uninstalling. When switching between a debug-signed testing APK and a production-signed release APK, Android requires uninstalling the mismatched build first.

---

## Privacy

- **100% Local Photography:** Camera preview, photo capture, film presets, print frames, development animations, gallery storage, and exports all run strictly on your device.
- **Zero Cloud Photo Uploads or Accounts:** No login, no subscriptions, no ads, and no analytics or tracking SDKs.
- **Minimal Permissions:** Uses `CAMERA`, `VIBRATE`, on-demand `INTERNET` + `ACCESS_NETWORK_STATE` + `REQUEST_INSTALL_PACKAGES` strictly for user-initiated GitHub release update checks & verified APK installs, and legacy `WRITE_EXTERNAL_STORAGE` (capped at Android 8–9 / `maxSdkVersion="28"`). Uses Android's zero-permission Photo Picker for importing photos.

---

## Automated GitHub Actions Builds & Releases

### Continuous Integration (`.github/workflows/android-build.yml`)
- Runs automatically on pushes and pull requests to `main`/`master` and via manual **Actions → Run workflow**.
- Compiles Kotlin, runs Android Lint (`:app:lintDebug`), executes all JVM/Robolectric unit tests (`:app:testDebugUnitTest`), builds `RetroGrade.apk`, and uploads downloadable artifacts.

### Automatic GitHub Releases (`.github/workflows/android-release.yml`)
Whenever a version tag starting with `v` is published (e.g., `v1.3.1`):

```bash
git tag v1.3.1
git push origin v1.3.1
```

GitHub Actions automatically:
1. Runs Android Lint and all unit/Robolectric tests.
2. Builds the APK (signed production APK + AAB when signing secrets are configured, or debug-signed testing APK otherwise).
3. Verifies `RetroGrade.apk`, computes `RetroGrade.apk.sha256`, and generates `update.json` containing the exact `applicationId`, `versionName`, `versionCode`, `minSdk`, `apkFileName`, `apkSizeBytes`, and `sha256`.
4. Publishes a **stable GitHub Release** with `RetroGrade.apk`, `RetroGrade.apk.sha256`, and `update.json` attached.

### Production Signing Secrets
Configure these repository secrets under **Settings → Secrets and variables → Actions** (never commit keystores or passwords):

| GitHub Secret | Description |
| --- | --- |
| `KEYSTORE_BASE64` | Base64-encoded upload keystore (`base64 -w 0 my-upload-key.jks`) |
| `STORE_PASSWORD` | Keystore password |
| `KEY_PASSWORD` | Key password for the `upload` alias |

---

## Building Locally in Android Studio

1. Install **Android Studio** with **JDK 21** and Android SDK 36.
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

- **`v1.3.1` (`versionCode 5`) — Seamless Camera & Autofocus Optimization:** Zero-rebind logical zoom switching, CameraDevice reuse on physical-stream switches, preview frame retention with atomic sensor color-norm staging, coalesced smooth hardware zoom glides, orientation/crop-aware tap-to-focus with real AF lock telemetry and bounded shutter AF readiness, close-up macro optimization in Smart Hybrid mode, OIS/EIS interference prevention, and centralized `CameraEngineState` lifecycle management.
- **`v1.3.0` (`versionCode 4`) — Creative Frames, Signature & In-App Updates:** Added 8 new layered Poster Collection frames with editable text areas on Postcard & Art Print, automatic default RetroGrade Signature watermark on every capture across all modes, native GitHub in-app update checker with verified streaming APK installation, physical Volume Button Shutter & Zoom, and updated `0.5× | 1× | 2× | 3× | 6× | 8×` zoom selector with a 10× maximum hybrid zoom cap.
- **`v1.2.0` (`versionCode 3`):** Native camera flash synchronization & exposure metering fix, Vintage Heritage & Modern Minimalist print frame customization studio, 26 curated film presets, Universal Hybrid Optical & Digital Zoom Engine, and developer credit in Settings.
- **`v1.1.0` (`versionCode 2`):** Dual Single Shot & Triple Shot vertical photo strip modes, camera hardware diagnostics, and permanent light-mode theme stability.
- **`v1.0.0` (`versionCode 1`):** Initial stable RetroGrade release featuring native CameraX instant camera, Dynamic Island Polaroid ejection & shake-to-develop animation, 5 print formats, offline Photo Studio editor, and paginated Print Box gallery.

---

## Reporting Bugs

Found an issue or device-specific camera quirk? Open an issue at [https://github.com/GhostSquadron7/RetroGrade/issues](https://github.com/GhostSquadron7/RetroGrade/issues).

Please include:
1. Device model and Android version (e.g., Pixel 8, Android 15).
2. RetroGrade version (e.g., `v1.3.1`).
3. Steps to reproduce and whether it happened on front or rear camera.

---

## License

Released under the [MIT License](LICENSE).

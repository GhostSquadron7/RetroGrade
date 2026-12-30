# RetroGrade — Rediscover the Art of Analogue Photography

> **Every moment deserves a print.**

RetroGrade is a retro-inspired Android camera and photo editing application that brings the nostalgic charm of analogue film photography into the modern smartphone experience. Combining classic instant-camera aesthetics, cinematic colour grading and vintage photographic effects with modern camera technology, RetroGrade transforms everyday moments into timeless memories.

Designed with a distinctive retro-modern interface, RetroGrade offers a complete photography experience — from capturing a moment to creating a personalized vintage photographic print.

Key Features

30 Film Presets — A curated collection of film-inspired colour profiles, including Polaroid, Kodak, Fujifilm, cinematic, vintage and instant-film aesthetics.

Authentic Light Leak Effects — Four distinctive light leak presets: Soft Amber Haze, Sun Flare, Golden Edge and Amber Torch.

Real-Time Film Preview — Experience film grading directly through the camera viewfinder before capturing a photograph.

Five Camera Modes — Classic, Mini, Square, Strip and Standard, with single-shot and triple-shot photo strip capabilities.

Adaptive Camera Controls — Device-dependent optical, hybrid and digital zoom, autofocus, flash synchronization and hardware volume-button shutter support.

Photo Studio — Edit captured or imported photographs with film presets, image adjustments, creative frames and personalized captions.

Vintage Caption Typography — Three selectable handwritten Polaroid caption styles, including the original Classic font, Pinyon Script and Mrs Saint Delafield.

Creative Photo Frames — Classic Polaroid borders, Magazine Covers, Film Posters and customizable photographic presentations.

Personalized Photo Prints — Custom border captions, nostalgic date stamps and optional RetroGrade watermarks.

Retro-Modern Interface — A carefully crafted cream, charcoal and terracotta-orange design with a dynamic island-inspired camera interface.

Offline Photography — Built-in film presets and caption fonts available without an internet connection.

Integrated App Updates — GitHub-powered in-app updates for convenient access to new releases.

Design Philosophy

RetroGrade is built around the belief that photography is not just about capturing what a moment looks like, but preserving what it feels like.

By combining the imperfections, warmth and character of traditional film with the convenience of modern digital photography, RetroGrade celebrates an era when every photograph felt personal, intentional and worth keeping.

Not just a camera. A little nostalgia in your pocket.

Made with ❤️ by Soumyadeep

---

## Direct APK Download (v1.3.4)

- **Latest Stable Android APK (v1.3.4):** [https://github.com/GhostSquadron7/RetroGrade/releases/download/v1.3.4/RetroGrade.apk](https://github.com/GhostSquadron7/RetroGrade/releases/download/v1.3.4/RetroGrade.apk)
- **Always-Latest Direct Download:** [https://github.com/GhostSquadron7/RetroGrade/releases/latest/download/RetroGrade.apk](https://github.com/GhostSquadron7/RetroGrade/releases/latest/download/RetroGrade.apk)
- **Source Code Repository:** [https://github.com/GhostSquadron7/RetroGrade](https://github.com/GhostSquadron7/RetroGrade)
- **All Versions & Release History:** [https://github.com/GhostSquadron7/RetroGrade/releases](https://github.com/GhostSquadron7/RetroGrade/releases)

---

## What's New in v1.3.4

- **Four Authentic Analogue Light Leak Film Presets (30 Total Built-In Presets):** Added a brand-new **Light Leaks** collection with four permanent, XMP-driven film presets — **Light Leak Daylight - Soft Amber Haze** (`Amber Haze`), **Light Leak Daylight - Sun Flare** (`Sun Flare`), **Light Leak Daylight - Golden Edge** (`Golden Edge`), and **Light Leak Night - Amber Torch** (`Amber Torch`).
- **True Localized Radial & Linear Light Leak Rendering Engine:** Extended both the GPU AGSL live camera shader (API 33+, plus API 26–32 preview overlay) and the CPU full-resolution export/Photo Studio grading engine to evaluate Adobe XMP circular radial hotspots and linear directional stray-light washes using optical Screen blending in upright normalized photo coordinates.
- **Vintage Polaroid Caption Font Styles:** Added a compact horizontal **Classic | Antique | Signature** font selector directly beneath the Polaroid Border Caption input in Photo Studio, bundling offline **Pinyon Script** (`Antique`) and **Mrs Saint Delafield** (`Signature`) alongside the preserved default **Classic** handwritten font (`Caveat`), with real-time preview, balanced anti-clipping typography, Undo/Redo history, and full-resolution export parity.
- **Seamless Camera, Photo Studio, Polaroid & Export Parity:** Light leak masks stay strictly inside the photographic image area (never bleeding onto Polaroid frames, poster borders, typography, or watermarks), respond smoothly to Photo Studio's preset intensity slider, and preserve exact alignment across portrait, landscape, front-camera mirroring, and all 5 instant print formats.
- **Seamless In-Place Upgrade from v1.3.2 / v1.3.3:** Signed with RetroGrade's permanent release keystore (`retrograde-release.jks`, alias `retrograde`) for smooth in-app updates via **Settings → Check for Updates**.

---

## Features

- **Native Instant Camera (CameraX + Camera2):** Live viewfinder with mechanical shutter curtains, circular orange shutter button, Universal Hybrid Optical & Digital Zoom Engine, native flash synchronization & warm screen-flash fallback, tap-to-focus, exposure compensation, self-timer (`OFF` / `3s` / `10s`), front selfie mirroring, and mechanical shutter audio & haptics.
- **Dynamic Island Polaroid Ejection & Development:** Dynamically measures the device display cutout, expands the capsule overlay, and ejects each captured print. Shake your phone (accelerometer) to develop faster, tap **Skip**, and add handwritten border captions.
- **Five Instant Print Formats:** Classic Polaroid, Mini Polaroid, Square Instant, Vertical Photo Strip (Single Shot & Triple Shot), and Standard Photograph (`3:4`, `4:3`, `9:16`, `1:1`).
- **Complete Offline Photo Studio:** 30 curated analog film presets (Original, Polaroid & Instant, Professional 35mm, Vintage & Editorial, Night & Flash, and Light Leaks), 20 print & poster frames with custom border colours/thickness/texture, automatic RetroGrade Signature watermark, exposure/contrast/saturation/temperature/grain/vignette sliders, retro date stamp, crop & rotate, draggable stickers, text overlays, freehand brush drawing, and Undo/Redo.
- **Paginated Local Gallery (Print Box):** Room-backed indexed pagination, newest/oldest sorting, favorites filter, pinch-to-zoom full-screen viewer, non-destructive re-editing, Android Share Sheet, and full-resolution export to `Pictures/RetroGrade` via MediaStore.
- **Adaptive Performance Profiles:** Auto-detects device RAM with `Auto`, `Balanced`, `Performance`, and `Low Memory` modes in Settings while preserving full-resolution final prints.
- **Camera Hardware Diagnostics:** Runtime Camera2 inspection of physical/logical lenses, focal lengths, OIS, RAW capability, and exportable hardware report.

---

## Compatibility & App Details

- **Current Version:** `v1.3.4` (`versionCode = 8`)
- **Minimum Android Version:** Android 8.0 Oreo (**API 26**)
- **Target / Compile SDK:** Android API 36
- **Application ID:** `com.aistudio.snapora.vxkrmp`
- **Architecture:** MVVM, 100% Kotlin & Jetpack Compose

---

## Installation & Updating on Android

### Updating from a Permanently Signed Release (`v1.3.2+`)
1. Open **RetroGrade → Settings → Check for Updates**.
2. Tap **Download & Install** when a newer version appears.
3. RetroGrade verifies the APK's SHA-256 file checksum, signing certificate SHA-256 fingerprint, application ID, and `versionCode` before launching Android's native installer — all saved photos, edits, and settings are preserved in place.

### One-Time Migration from Earlier Testing Builds (`v1.3.0` / `v1.3.1`)
Earlier `v1.3.0` and `v1.3.1` GitHub testing releases were signed with ephemeral CI debug keys whose private keys were destroyed when those CI runners finished. Because Android requires matching signing certificates for in-place updates, migrating from those testing builds to the permanent `v1.3.2+` release key requires a one-time manual reinstall:
1. **Export/preserve your photos first:** Open RetroGrade's **Print Box** and export/save any prints you want to keep into device storage (`Pictures/RetroGrade`). Already-saved gallery images remain safe in shared storage.
2. **Note your preferences:** Uninstalling removes app-private Print Box edit history, favorite presets, and Settings preferences.
3. **Uninstall the older testing build manually** (RetroGrade will never uninstall itself automatically).
4. **Install `RetroGrade.apk` (`v1.3.4`)** from GitHub Releases. Every release from `v1.3.2` onward uses the same permanent signing key so future updates install smoothly in place.

### First-Time Installation
1. Open the [direct download link](https://github.com/GhostSquadron7/RetroGrade/releases/latest/download/RetroGrade.apk) in your phone's browser.
2. Once `RetroGrade.apk` finishes downloading, tap it in your notifications or **Files** app.
3. If Android prompts you, allow **Install unknown apps** for your browser or Files app.
4. Tap **Install**, launch **RetroGrade**, and grant **Camera** permission to start shooting instant prints.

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
Whenever a version tag starting with `v` is published (e.g., `v1.3.4`):

```bash
git tag v1.3.4
git push origin v1.3.4
```

GitHub Actions automatically:
1. Fails fast if permanent production signing secrets or the pinned public certificate fingerprint are missing (debug-signed APKs are **never** published to Releases).
2. Runs Android Lint (`:app:lintDebug`, `:app:lintVitalRelease`) and all unit/Robolectric tests.
3. Builds the permanently signed release APK & AAB via `:app:assembleRelease :app:bundleRelease` and deletes the temporary keystore file on exit.
4. Runs `.github/scripts/verify-release-apk.sh` (`apksigner verify --print-certs` + `aapt2 dump badging`) to confirm signature validity, non-debug DN, exact certificate SHA-256 pin match, `applicationId`, `versionName`, `versionCode`, `minSdk`, and generates `RetroGrade.apk.sha256` + `update.json` (including both `sha256` and `signingCertSha256`).
5. Publishes a **stable GitHub Release** with `RetroGrade.apk`, `RetroGrade.apk.sha256`, `update.json`, and `RetroGrade.aab`.

### Permanent Release Signing Configuration
Official releases are signed with the permanent release keystore (`retrograde-release.jks`, JKS format, alias `retrograde`, RSA 2048-bit, 36,500-day validity — stored securely offline and **never committed to Git**).

Configured under **GitHub Repository → Settings → Secrets and variables → Actions**:

| Secret / Variable | Requirement | Description |
| --- | --- | --- |
| `KEYSTORE_BASE64` | Required Secret | Single-line Base64-encoded `retrograde-release.jks` |
| `STORE_PASSWORD` | Required Secret | Keystore password |
| `KEY_PASSWORD` | Required Secret | Key password for alias `retrograde` |
| `EXPECTED_SIGNING_CERT_SHA256` | Optional Variable/Secret | Public 64-hex SHA-256 certificate fingerprint to lock future builds against accidental key rotation (or store in `signing/expected-release-cert-sha256.txt`) |

To inspect the public SHA-256 fingerprint locally (never share private keys or passwords):

```bash
keytool -list -v -keystore retrograde-release.jks -alias retrograde | grep "SHA256:"
```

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

- **`v1.3.4` (`versionCode 8`) — Analogue Light Leak Presets & Vintage Polaroid Caption Fonts:** Added the new **Light Leaks** collection with 4 XMP-powered film presets (**Soft Amber Haze**, **Sun Flare**, **Golden Edge**, **Amber Torch**) bringing the total to 30 built-in presets with localized radial & linear light leak rendering; added offline **Antique (Pinyon Script)** and **Signature (Mrs Saint Delafield)** Polaroid Border Caption fonts alongside default **Classic** inside Photo Studio with real-time preview, Undo/Redo, and export parity.
- **`v1.3.3` (`versionCode 7`) — Premium Magazine & Cinematic Poster Frames + Smart Auto-Hide Preset Carousel:** Introduced the redesigned full-bleed `Magazine Cover` poster frame and matte-black light-leak `Film Poster` frame with bundled handwritten `Alex Brush` script and Signature-controlled centered branding; transformed the camera's Film Preset Carousel into a default-collapsed, 3-second inactivity auto-hiding dock with unobstructed adaptive zoom selector positioning below the live preview.
- **`v1.3.2` (`versionCode 6`) — Permanent Release Signing & Seamless Updates:** Mandated permanent release signing (`assembleRelease`) in GitHub Actions with `apksigner` certificate-pin verification and `aapt2` manifest checks, removed debug-signed release fallbacks, added `signingCertSha256` to `update.json`, and enhanced in-app signing mismatch detection to stop repeated incompatible download prompts and show photo-safe migration guidance.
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
2. RetroGrade version (e.g., `v1.3.4`).
3. Steps to reproduce and whether it happened on front or rear camera.

---

## License

Released under the [MIT License](LICENSE).

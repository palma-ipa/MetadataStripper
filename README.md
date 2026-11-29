# Metadata Stripper

An Android app that removes hidden metadata (GPS location, phone model, dates, author, XMP,
comments, thumbnails and so on) from photos. It's built with Kotlin, Jetpack Compose and
Material 3, and uses dynamic colour (Material You).

- **Lossless.** JPEG, PNG and WebP files are cleaned by cutting out the metadata blocks. The
  image data is never re-compressed, so quality stays identical, pixel for pixel.
- **Offline.** The app has no internet permission. Your originals are never modified; it
  writes a cleaned copy instead.
- **Verified.** Every cleaned file is scanned again, and the app shows a "Verified: nothing
  left behind" badge when the second scan finds nothing.
- **Share target.** In your gallery, tap *Share → Strip metadata*. Batches of up to 100
  photos work.
- Can keep the rotation flag so photos don't end up sideways. This is optional.
- HEIC and other formats are converted to a high-quality JPEG (95%), which strips their
  metadata too.

## Build the APK

You need **JDK 17** (Android Studio bundles one) and the **Android SDK**.

### Option A: Android Studio (easiest)
1. Unzip the project, then open the folder with *File → Open*.
2. Wait for the Gradle sync to finish. Android Studio downloads everything it needs.
3. Choose *Build → Generate Signed App Bundle / APK → APK*, create a new key store, and
   pick the `release` variant.
4. The APK is written to `app/release/app-release.apk`.

### Option B: Command line
```bash
./scripts/create-keystore.sh      # once: creates release.jks + keystore.properties
./gradlew assembleRelease
# → app/build/outputs/apk/release/app-release.apk
```
If no keystore is configured, the release APK is signed with the debug key. That APK still
installs fine; you just can't publish updates to it with a different key later.

**Keep `release.jks` and its password safe.** Updates must be signed with the same key.

### Option C: GitHub (no Android setup on your computer)
1. Create a GitHub repository and push this folder to it.
2. The workflow in `.github/workflows/build.yml` runs automatically. Open
   *Actions → Build APK → Artifacts* and download the APK.
3. Optional: to sign with your own key, add these repository secrets: `KEYSTORE_BASE64`
   (the output of `base64 -w0 release.jks`), `KEYSTORE_PASSWORD`, `KEY_ALIAS` and
   `KEY_PASSWORD`.

## Install on your phone
Copy the APK to your phone and open it. Android will ask you to allow *Install unknown
apps* for the app you opened it from (Files or Chrome, for example). On Xiaomi phones
(MIUI/HyperOS), confirm the security prompt.

## Run the tests
```bash
./gradlew test
```
The stripping engine (`core/MetadataStripper.kt`) is pure Kotlin. The tests check real
JPEG, PNG and WebP sample files for leaks, rotation handling and idempotency.

## Project layout
```
app/src/main/java/app/metastripper/
├── core/MetadataStripper.kt   lossless JPEG / PNG / WebP metadata removal (pure Kotlin)
├── data/                      file I/O, metadata report, settings, models
├── ui/                        Compose screens: Home, Review, Processing, Done, Settings
├── MainActivity.kt            entry point + "Share to" handling
└── MainViewModel.kt           app state
```

## What is removed / kept

| Removed | Kept (needed to display the image correctly) |
|---|---|
| EXIF (GPS, camera, dates, serial numbers, embedded thumbnail) | Image data (untouched) |
| XMP, IPTC / Photoshop blocks, comments | ICC colour profile |
| PNG text chunks, eXIf and tIME | Adobe colour-transform marker (CMYK JPEGs) |
| Extra images (MPF, depth / HDR gain maps, motion-photo video appended to the file) | Rotation only, if that setting is on |
| Any hidden data after the end of the image | |

Videos aren't supported yet.

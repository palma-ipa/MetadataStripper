# Metadata Stripper

[![Build APK](https://github.com/palma-ipa/MetadataStripper/actions/workflows/build.yml/badge.svg)](https://github.com/palma-ipa/MetadataStripper/actions/workflows/build.yml)
![Android 10+](https://img.shields.io/badge/Android-10%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.1-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)
![Offline](https://img.shields.io/badge/Network%20access-none-2E7D32)
![License: GPL-3.0](https://img.shields.io/badge/License-GPL--3.0-blue)

**Remove the hidden data from your photos — without changing a single pixel.**

Photos can carry a surprising amount of information beyond the image itself: where you were
when you took them, your device model, timestamps, author details, embedded thumbnails and
even a second image hidden inside the file. Metadata Stripper removes all of that, writes a
clean copy, and then scans the result again to prove nothing was left behind.

![Metadata Stripper screenshot](docs/screenshot.jpg)

> **Built with AI assistance.** This project was "vibecoded": designed, implemented and
> documented through an iterative conversation with Claude. It is a real, tested Android
> app, but it is also an experiment in what can be built that way — so read the code with
> that in mind, and please open an issue if you find something odd.

## Features

- **Lossless cleaning.** JPEG, PNG and WebP files are cleaned by cutting metadata blocks out
  of the file. The compressed image data is never re-encoded, so quality stays identical,
  pixel for pixel.
- **Works offline.** The app has no `INTERNET` permission. Nothing is uploaded anywhere.
- **Your originals stay untouched.** A cleaned copy is written to a separate file; the source
  photo is never modified.
- **Verified results.** Every cleaned file is scanned a second time. Only when that scan
  finds nothing does the app show the *"Verified: nothing left behind"* badge.
- **Share target.** In any gallery, tap **Share → Strip metadata**. Batches of up to 100
  photos are supported.
- **Review before saving.** The app shows what it found (GPS, camera, dates, author, XMP,
  comments, extra images, and so on) so you know what is being removed.
- **Rotation control.** Optionally preserve the EXIF rotation flag so photos don't end up
  sideways; otherwise orientation is baked in and the flag is dropped.
- **Other formats.** HEIC and unsupported formats are converted to high-quality JPEG (95%),
  which removes their metadata as part of the conversion.
- **Material You.** Jetpack Compose with Material 3 and dynamic colour that follows your
  phone's theme.

## What gets removed

| Removed | Kept (needed to display the image correctly) |
|---|---|
| EXIF: GPS, camera model, dates, serial numbers, embedded thumbnail | Image data (byte-for-byte untouched) |
| XMP, IPTC / Photoshop resource blocks, JPEG comments | ICC colour profile |
| PNG text chunks, `eXIf` and `tIME` chunks | Adobe colour-transform marker (CMYK JPEGs) |
| Extra embedded images: MPF, depth / HDR gain maps, motion-photo video | Rotation flag, only if you enable that setting |
| Any hidden data appended after the end of the image | |

**Videos are not supported yet.**

## Get the app

Download the APK from the **Actions → Build APK → Artifacts** page, or build it yourself
below. Copy the APK to your phone and open it; Android will ask you to allow *Install unknown
apps* for the app you opened it from (Files, Chrome, your file manager, etc.). On Xiaomi
devices (MIUI / HyperOS), confirm the security prompt as well.

The app requires **Android 10 (API 29) or newer**.

## Build from source

You need **JDK 17** (bundled with Android Studio) and the **Android SDK** with platform 35.

### Android Studio

1. Open this folder with **File → Open**.
2. Wait for Gradle sync to finish; dependencies are downloaded automatically.
3. Choose **Build → Generate Signed App Bundle / APK → APK** and select the `release` variant.

The APK is written to `app/release/app-release.apk`.

### Command line

```bash
./scripts/create-keystore.sh      # once: creates release.jks + keystore.properties
./gradlew assembleRelease
# → app/build/outputs/apk/release/app-release.apk
```

The script asks for a certificate name and a keystore password. **Keep `release.jks` and its
password safe** — updates must be signed with the same key.

If no keystore is configured, the release APK is signed with the debug key. It installs and
works fine, but you cannot later publish updates to it with a different key.

### GitHub Actions

Every push to `main` runs `.github/workflows/build.yml`: it runs the tests, builds the APK and
uploads it as the `metadata-stripper-apk` artifact. To sign it with your own key, add these
repository secrets:

| Secret | Value |
|---|---|
| `KEYSTORE_BASE64` | `base64 -w0 release.jks` |
| `KEYSTORE_PASSWORD` | keystore password |
| `KEY_ALIAS` | key alias (default in the script: `metadata-stripper`) |
| `KEY_PASSWORD` | key password |

## Run the tests

```bash
./gradlew test
```

The stripping engine in `core/MetadataStripper.kt` is pure Kotlin with no Android
dependencies. The tests use real JPEG, PNG and WebP sample files and check for leaks,
rotation handling and idempotency (running the stripper twice changes nothing).

## Project layout

```text
app/src/main/java/app/metastripper/
├── core/MetadataStripper.kt   lossless JPEG / PNG / WebP metadata removal (pure Kotlin)
├── data/                      file I/O, metadata report, settings, models
├── ui/                        Compose screens: Home, Review, Processing, Done, Settings
├── MainActivity.kt            entry point + "Share to" handling
└── MainViewModel.kt           app state
```

## Privacy

No internet permission, no analytics, no accounts, no cloud. All processing happens on your
device, and the app never touches the original file. The only permission beyond file sharing
is `ACCESS_MEDIA_LOCATION`, used to *show* you location metadata that will be removed.

## License

This project is licensed under the **GNU General Public License v3.0**. You may use, modify
and distribute it under the terms of that license; derivative works must also be released
under GPL-3.0. See [LICENSE](LICENSE) for the full text.

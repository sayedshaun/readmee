<div align="center">
  <img src="docs/icon.svg" width="112" alt="ReadMee icon">
  <h1>ReadMee</h1>
  <p><strong>An Android app that reads your PDFs and EPUBs aloud, on your phone.</strong></p>
  <p>
    <img src="https://img.shields.io/badge/Android-8.0%2B-2E4374" alt="Android 8.0 or newer">
    <img src="https://img.shields.io/badge/Kotlin-2.0-2E4374" alt="Kotlin 2.0">
    <img src="https://img.shields.io/badge/languages-31-94560F" alt="31 languages">
  </p>
  <p><a href="https://sayedshaun.github.io/readmee/">Website</a> · <a href="#features">Features</a> · <a href="#build-it">Build it</a> · <a href="#how-it-works">How it works</a></p>
</div>

ReadMee turns books and documents into audio with a natural voice. Speech and text recognition run on the device: there is no account, and no server that receives your books.

## Features

- **PDF and EPUB:** add books in the app, or open and share them from other apps.
- **Scanned PDFs:** pages without text are read with on-device text recognition, which works out the writing system by itself.
- **Follow along:** the sentence being read is highlighted. Tap any line to jump there.
- **Chapters:** taken from the book's own contents, with fallbacks when it has none.
- **10 voices, 31 languages:** each book's language is detected on import.
- **0.5× to 3× speed:** the pitch stays natural.
- **Background listening:** control it from the notification, lock screen, headphones or Bluetooth.
- **Sleep timer:** 5 to 60 minutes, or the end of the chapter, with a gentle fade.
- **Remembers your place** in every book.
- **Light and dark themes**, wallpaper colors and adjustable text size.

<details>
<summary><strong>Supported languages</strong></summary>
<br>

Arabic, Bulgarian, Croatian, Czech, Danish, Dutch, English, Estonian, Finnish, French, German, Greek, Hindi, Hungarian, Indonesian, Italian, Japanese, Korean, Latvian, Lithuanian, Polish, Portuguese, Romanian, Russian, Slovak, Slovenian, Spanish, Swedish, Turkish, Ukrainian and Vietnamese.

</details>

### What it can't open

- Password-protected PDFs
- Copy-protected (DRM) EPUBs
- Books in languages the voices don't speak

## When it uses the internet

ReadMee goes online to download its models from Hugging Face. After that, it works offline.

| Download | Size | When |
| --- | --- | --- |
| Voice | About 145 MB | Once, before you first listen |
| Text recognition | About 31 MB | The first time you add a scanned PDF. Some scripts need an extra model. |

You can remove either one in Settings.

## Build it

You need:

- A full JDK 17 (one that includes `jlink`)
- Android SDK 35, NDK 27.1.12297006 and CMake 3.22.1, all available in Android Studio's SDK Manager

With a phone connected and USB debugging on:

```bash
git clone https://github.com/sayedshaun/readmee.git
cd readmee
./gradlew installDebug
```

Gradle finds the SDK through `ANDROID_HOME`, or `sdk.dir` in `local.properties`. Opening the project in Android Studio sets this up for you.

Run the unit tests:

```bash
./gradlew testDebugUnitTest
```

<details>
<summary><strong>Signing a release build</strong></summary>
<br>

Create `app/keystore.properties`. Git ignores it, along with keystore files.

```properties
storeFile=your-key.jks
storePassword=...
keyAlias=...
keyPassword=...
```

`storeFile` is relative to `app/`. Then run `./gradlew assembleRelease`.

</details>

## How it works

```mermaid
flowchart LR
    PDF --> T{Has text?}
    T -- yes --> C[Clean text and find chapters]
    T -- no --> O[Text recognition] --> C
    EPUB --> C
    C --> L[(Library)]
    L --> S[Split into passages] --> V[Speech model] --> A[Audio]
```

Passages are synthesized ahead of time and streamed through one audio track, so playback doesn't pause between sentences.

The code is in `app/src/main/java/com/readmee/app`:

| Package | What it does |
| --- | --- |
| `pdf` | Reads PDFs and EPUBs, finds chapters, renders covers |
| `ocr` | Recognizes text on scanned pages and restores reading order |
| `text` | Cleans text and detects language |
| `tts` | Manages the voice model, splits text, generates speech |
| `playback` | Plays, seeks, changes speed, runs the sleep timer |
| `service` | Keeps imports and playback running in the background |
| `data` | Library, reading positions and settings |
| `ui` | Library, player and settings screens in Jetpack Compose |

A small C bridge in `app/src/main/cpp` lets text recognition share the ONNX Runtime that ships with sherpa-onnx.

## Built with

- [Supertonic 3](https://huggingface.co/Supertone/supertonic-3) for the voices, run by [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx)
- [PaddleOCR](https://github.com/PaddlePaddle/PaddleOCR) for text recognition
- [PdfBox-Android](https://github.com/TomRoush/PdfBox-Android) and [jsoup](https://jsoup.org) for reading PDFs and EPUBs
- Jetpack Compose, Room, DataStore and OkHttp

The models have their own licenses. Check them before you redistribute the models.

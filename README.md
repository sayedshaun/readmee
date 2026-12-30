<div align="center">
  <img src="docs/icon.svg" width="120" alt="">
  <h1>ReadMee</h1>
  <p><strong>An Android app that reads your PDFs and EPUBs aloud, on your phone.</strong></p>
  <p>
    <img src="https://img.shields.io/badge/Android-8.0%2B-2E4374?style=for-the-badge&logo=android&logoColor=white" alt="Android 8.0 or newer">
    <img src="https://img.shields.io/badge/Kotlin-2.0-2E4374?style=for-the-badge&logo=kotlin&logoColor=white" alt="Kotlin 2.0">
    <img src="https://img.shields.io/badge/Jetpack_Compose-2E4374?style=for-the-badge&logo=jetpackcompose&logoColor=white" alt="Jetpack Compose">
    <a href="LICENSE"><img src="https://img.shields.io/badge/License-Apache_2.0-2E4374?style=for-the-badge" alt="Apache 2.0 license"></a>
  </p>
  <p>
    <img src="https://img.shields.io/badge/voices-10-94560F?style=flat-square" alt="10 voices">
    <img src="https://img.shields.io/badge/languages-31-94560F?style=flat-square" alt="31 languages">
    <img src="https://img.shields.io/badge/speech-on--device-94560F?style=flat-square" alt="On-device speech">
    <img src="https://img.shields.io/badge/account-not_needed-94560F?style=flat-square" alt="No account needed">
  </p>
  <p><a href="https://github.com/sayedshaun/readmee/releases/latest"><strong>Download the latest release</strong></a> &nbsp;•&nbsp; <a href="https://sayedshaun.github.io/readmee/">Website</a> &nbsp;•&nbsp; <a href="#features">Features</a> &nbsp;•&nbsp; <a href="#build">Build</a></p>
</div>

<p align="center">
  <img src="docs/screenshots/player.webp" width="24%" alt="Player highlighting the sentence being read">
  <img src="docs/screenshots/library.webp" width="24%" alt="Library with a book to continue and four book covers">
  <img src="docs/screenshots/contents.webp" width="24%" alt="Chapter list with listening times">
  <img src="docs/screenshots/library-dark.webp" width="24%" alt="Library in the dark theme">
</p>

## Features

| | |
| --- | --- |
| 📚 **Any book** | Reads PDFs, scanned PDFs and EPUBs |
| 🗣️ **Natural voices** | 10 voices in 31 languages, detected automatically |
| ✨ **Follow along** | Highlights each sentence as it's read; tap any line to jump there |
| 🎧 **Background listening** | Lock screen, headphone and Bluetooth controls |
| ⏱️ **Your pace** | 0.5× to 3× speed, chapters and a sleep timer |
| 🔖 **Never lose your place** | Every book resumes where you stopped |

Speech and text recognition run on the device, with no account needed. ReadMee downloads the voice once (about 145 MB), and text recognition when you first add a scanned PDF (about 31 MB or more, depending on the script). After that, it works offline.

Password-protected PDFs and copy-protected EPUBs aren't supported.

## Install

1. On your Android phone (8.0 or newer), open the [latest release](https://github.com/sayedshaun/readmee/releases/latest) and download the APK.
2. Open the file. Android asks you to allow installs from your browser the first time.
3. Open ReadMee, download the voice and add a book.

To update, install the newer APK over the old one.

## Build

Requires a full JDK 17, Android SDK 35, NDK 27.1.12297006 and CMake 3.22.1.

```bash
git clone https://github.com/sayedshaun/readmee.git
cd readmee
./gradlew installDebug        # install on a connected phone
./gradlew testDebugUnitTest   # run the tests
```

If Gradle can't find the Android SDK, set `ANDROID_HOME` or open the project in Android Studio.

## Built with

Kotlin and Jetpack Compose, [Supertonic 3](https://huggingface.co/Supertone/supertonic-3) voices through [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx), [PaddleOCR](https://github.com/PaddlePaddle/PaddleOCR), [PdfBox-Android](https://github.com/TomRoush/PdfBox-Android) and [jsoup](https://jsoup.org).

## License

ReadMee is licensed under [Apache 2.0](LICENSE). The voice and text recognition models have their own licenses.

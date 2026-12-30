<div align="center">
  <img src="docs/icon.svg" width="96" alt="">
  <h1>ReadMee</h1>
  <p>An Android app that reads your PDFs and EPUBs aloud, on your phone.</p>
  <p><a href="https://sayedshaun.github.io/readmee/">Website</a></p>
</div>

## Features

- Reads PDFs, scanned PDFs and EPUBs
- 10 natural voices in 31 languages, detected automatically
- Highlights each sentence as it's read; tap any line to jump there
- Plays in the background, with lock screen and headphone controls
- 0.5× to 3× speed, sleep timer and chapters
- Remembers your place in every book

Speech and text recognition run on the device, with no account needed. ReadMee downloads the voice once (about 145 MB), and text recognition when you first add a scanned PDF (about 31 MB or more, depending on the script). After that, it works offline.

Password-protected PDFs and copy-protected EPUBs aren't supported.

## Build

Requires Android 8.0+, a full JDK 17, Android SDK 35, NDK 27.1.12297006 and CMake 3.22.1.

```bash
git clone https://github.com/sayedshaun/readmee.git
cd readmee
./gradlew installDebug        # install on a connected phone
./gradlew testDebugUnitTest   # run the tests
```

If Gradle can't find the Android SDK, set `ANDROID_HOME` or open the project in Android Studio.

## Built with

Kotlin and Jetpack Compose, [Supertonic 3](https://huggingface.co/Supertone/supertonic-3) voices through [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx), [PaddleOCR](https://github.com/PaddlePaddle/PaddleOCR), [PdfBox-Android](https://github.com/TomRoush/PdfBox-Android) and [jsoup](https://jsoup.org).

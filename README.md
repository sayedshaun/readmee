<div align="center">
  <img src="docs/icon.svg" width="120" alt="">
  <h1>ReadMee</h1>
  <p><strong>An Android app that reads your PDFs and EPUBs aloud, on your phone.</strong></p>
  <p>
    <img src="https://img.shields.io/badge/Android-8.0%2B-2E4374?style=for-the-badge&logo=android&logoColor=white" alt="Android 8.0 or newer">
    <a href="LICENSE"><img src="https://img.shields.io/badge/License-Apache_2.0-2E4374?style=for-the-badge" alt="Apache 2.0 license"></a>
  </p>
  <p>
    <img src="https://img.shields.io/badge/voices-10-94560F?style=flat-square" alt="10 voices">
    <img src="https://img.shields.io/badge/languages-31-94560F?style=flat-square" alt="31 languages">
    <img src="https://img.shields.io/badge/speech-on--device-94560F?style=flat-square" alt="On-device speech">
    <img src="https://img.shields.io/badge/account-not_needed-94560F?style=flat-square" alt="No account needed">
  </p>
  <p><a href="https://github.com/sayedshaun/readmee/releases/latest"><strong>Download the latest release</strong></a> &nbsp;•&nbsp; <a href="https://sayedshaun.github.io/readmee/">Website</a> &nbsp;•&nbsp; <a href="#features">Features</a> &nbsp;•&nbsp; <a href="#install">Install</a></p>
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

## Private and offline

Your books are read on your phone, and you don't need an account. ReadMee downloads its voice once (about 145 MB). The first time you add a scanned PDF, it also downloads text recognition (about 31 MB, or a little more for some languages). After that, it works without internet.

## Install

1. On your Android phone (8.0 or newer), open the [latest release](https://github.com/sayedshaun/readmee/releases/latest) and download the APK.
2. Open the file. Android asks you to allow installs from your browser the first time.
3. Open ReadMee, download the voice and add a book.

To update, install the newer APK over the old one.

## Good to know

- ReadMee can't open password-protected PDFs or copy-protected EPUBs.
- It can only read books in the 31 languages its voices speak.

## Help and contributing

Found a problem or have an idea? [Open an issue](https://github.com/sayedshaun/readmee/issues). To build the app or help improve it, see the [contributing guide](CONTRIBUTING.md).

## Credits

Voices by [Supertonic 3](https://huggingface.co/Supertone/supertonic-3), run with [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx). Text recognition by [PaddleOCR](https://github.com/PaddlePaddle/PaddleOCR).

## License

ReadMee is licensed under [Apache 2.0](LICENSE). The voice and text recognition models have their own licenses.

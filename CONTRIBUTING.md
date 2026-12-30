# Contributing to ReadMee

Thanks for helping. Bug reports, ideas and code are all welcome.

## Report a bug or suggest an idea

[Open an issue](https://github.com/sayedshaun/readmee/issues). For a bug, include:

- Your phone model and Android version
- The ReadMee version, shown at the bottom of Settings
- What you did, what you expected and what happened
- The kind of book: PDF, scanned PDF or EPUB, and its language

Please don't attach copyrighted books.

## Set up the project

You need:

- A full JDK 17 (one that includes `jlink`)
- Android SDK 35, NDK 27.1.12297006 and CMake 3.22.1, from Android Studio's SDK Manager

```bash
git clone https://github.com/sayedshaun/readmee.git
cd readmee
make setup     # install the git hooks
make install   # build and install on a connected phone
make check     # formatting, lint, tests and a debug build
```

Run `make` to see every command. Each one wraps Gradle, so `./gradlew` works too.

The hooks need [pre-commit](https://pre-commit.com). They format your Kotlin when you commit and run the unit tests when you push. If a hook changes a file, add it and commit again.

If Gradle can't find the Android SDK, set `ANDROID_HOME` or open the project in Android Studio.

A debug build can't be installed over a released version, because they are signed with different keys. Uninstalling the released app first deletes its library.

## Find your way around

The code is in `app/src/main/java/com/readmee/app`:

| Package | What it does |
| --- | --- |
| `pdf` | Reads PDFs and EPUBs, finds chapters, renders covers |
| `ocr` | Recognizes text on scanned pages and restores reading order |
| `text` | Cleans text and detects language |
| `tts` | Manages the voice model, splits text, generates speech |
| `playback` | Plays, seeks, changes speed, runs the sleep timer |
| `service` | Keeps imports and playback running in the background |
| `net` | Downloads models, resuming after interruptions |
| `data` | Library, reading positions and settings |
| `ui` | Library, player and settings screens in Jetpack Compose |

A small C bridge in `app/src/main/cpp` lets text recognition share the ONNX Runtime that ships with sherpa-onnx.

The website is on the `gh-pages` branch.

## Send a pull request

1. Fork the repo and create a branch from `main`.
2. Keep each pull request to one change.
3. Add or update tests when you change how text, chapters or page layout are handled.
4. Run `make check`, which is also what CI runs, and try the change on a phone or emulator.
5. Describe what changed and why. Add screenshots for visual changes.

Keep books on the device: changes shouldn't upload a book or its text anywhere.

By contributing, you agree that your work is licensed under [Apache 2.0](LICENSE).

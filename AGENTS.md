# ReadMee

Android app that reads PDFs and EPUBs aloud with on-device speech and text recognition. Kotlin, Jetpack Compose, one `app` module. See `CONTRIBUTING.md` for setup and a map of the packages.

## Commands

```bash
make format    # format Kotlin with ktlint
make test      # unit tests
make check     # formatting, Android Lint, tests and a debug build; same as CI
make install   # install on a connected device
make release   # minified build; signed if app/keystore.properties exists
```

Run `make check` before calling a change finished. Gradle uses a JDK 17 toolchain, so a full JDK 17 must be installed. Formatting rules are in `.editorconfig`; hooks are in `.pre-commit-config.yaml`. Don't skip hooks with `--no-verify`.

## Rules

- **Books stay on the device.** Never upload a book, its text or reading positions, and don't add analytics. The network is only for downloading models.
- **Cloud backup covers settings only.** If you store new data, keep `res/xml/data_extraction_rules.xml` and `res/xml/backup_rules.xml` in step with that.
- **Never commit** `app/keystore.properties`, `*.jks`, `local.properties` or APKs.
- **Don't add AI co-author lines** to commits.

## Things that are easy to break

- **Database:** a schema change needs a higher version and a migration in `ReadMeeDatabase.kt`, added in `AppContainer.kt`. Users' libraries must survive updates.
- **Languages:** `TtsLanguage` in `Models.kt` lists exactly what the voice model accepts. When it changes, update `OcrScript` in `OcrModels.kt` and check `LanguageDetector.kt`.
- **ONNX Runtime:** `cpp/onnx_model.c` finds the copy inside sherpa-onnx at run time. Don't add a second ONNX Runtime dependency. After updating sherpa-onnx, test a scanned PDF.
- **Release builds are minified.** Code reached through JNI or reflection needs a rule in `proguard-rules.pro`. Test a release build after changing dependencies or native code.
- **Playback:** one `PlaybackEngine` serves the UI, notification, lock screen and headset. Call it from the main thread.
- **Downloads:** use `ResumableDownloader`, so an interrupted download is never mistaken for a finished one.

## Conventions

- Dependencies are wired by hand in `di/AppContainer.kt`. There is no injection framework.
- Text cleaning, language detection, EPUB reading and page layout have unit tests. Add to them when you change that behavior.
- Write interface text in plain words and sentence case. Say what happened and what to do next.
- `README.md` is for everyday users: no code or build steps. Developer information goes in `CONTRIBUTING.md`.

## Website and releases

- The website is a single `index.html` on the `gh-pages` branch, published at https://sayedshaun.github.io/readmee/.
- Screenshots are in `docs/screenshots/` on `main`, with copies in `screenshots/` on `gh-pages`. Update both.
- For a release, raise `versionCode` and `versionName` in `app/build.gradle.kts`, then publish the signed APK as a GitHub release tagged `vX.Y.Z`. The website and README link to `releases/latest`.
- Commit, push or publish only when asked.

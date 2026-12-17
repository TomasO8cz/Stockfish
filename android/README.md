# Tvrdý Šachy – Android

Chess app around the Stockfish in this repository (the engine is unchanged; it talks UCI).

- `core/` – pure Kotlin/JVM: UCI client, rules engine (perft-verified), strength presets and adaptive
  rating, game analysis (centipawn loss, Win%/accuracy, move classes), experience book, PGN export.
  `gradle :core:test` runs without the Android SDK. Set `STOCKFISH_PATH` to a desktop Stockfish binary
  to also run the real-engine analysis test.
- `app/` – Compose UI (play, difficulty, history, post-game analysis). Needs the Android SDK:
  `gradle -PwithApp :app:assembleDebug`.
- `scripts/build-stockfish-android.sh` – builds the arm64 Stockfish with the NDK (r27c) and installs it as
  `app/src/main/jniLibs/arm64-v8a/libstockfish.so`, which the app runs from its native library dir.

Status: `core` and `app` build (`gradle -PwithApp :app:assembleDebug`, needs ANDROID_HOME and the arm64 libstockfish.so from the script). Not yet tested on a physical device.

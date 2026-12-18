# Chess Scan

Android app: photograph a chess board, read the position, and get Stockfish's five best moves with an overall evaluation.

* **Scan photo** – take a photo (or pick one), drag four corner handles onto the board, rotate so White is at the bottom, then
  *Recognise*. The result opens in the position editor so you can correct any square before analysing.
* **Best moves** – Stockfish 19 (MultiPV 5) with numbered arrows on the board, an evaluation bar and score (positive = White ahead),
  each line's continuation in SAN. Tap a suggestion to play it.
* **Next to move** – White/Black toggle under the board (re-analyses immediately).
* **New game** – choose your side (or random), an opening from a built-in list of 45 named lines, and optionally play against Stockfish
  at a chosen strength (about 1320–3190 Elo).
* **Edit board** – place/remove pieces, set side to move, castling rights and en-passant.

## Build

Needs JDK 17, the Android SDK (platform 34) and Gradle 8.9 (wrapper included).

    scripts/fetch-stockfish.sh          # downloads the official Stockfish Android arm64 build into jniLibs (≈100 MB)
    ./gradlew testDebugUnitTest         # rules/perft, UCI, controller, vision tests
    ./gradlew assembleRelease           # app/build/outputs/apk/release/app-release.apk

The recognition network (`app/src/main/assets/piece_net.bin`) is produced by `training/` (see `training/README.md`).

**Recognition is best-effort.** On held-out photos of the one real board/piece set it was trained on, it reads about 94% of pieces correctly
(about 2 wrong squares on a busy board); other boards, piece styles and lighting are untested and will be worse, which is why the
result always opens in the editor first.

## How it works

* `chess/` – own move generator, FEN, SAN, validation (verified by perft against the standard reference positions).
* `engine/` – UCI client; Stockfish runs as a child process from the app's native-library directory (`libstockfish.so`).
  Positions are validated before they reach the engine (Stockfish refuses illegal ones).
* `vision/` – homography, per-square crops (each extended upward so tall pieces are included), a small CNN written in plain Kotlin,
  and a decoder that enforces chess rules (one king per side, no pawns on the back ranks, ≤ 8 pawns).
* Photos you confirm are kept in the app's external files folder (`Android/data/za.chessscan/files/samples`) with the corner positions
  and the corrected FEN, so the network can be retrained on your own board and pieces. Nothing leaves the phone.

Licence: MIT for the project's own code (`LICENSE`). Stockfish (GPLv3) and the piece graphics (GPLv2+) keep their own licences, see `NOTICE.md`.

## Releases

Pushing a tag `vN` runs `.github/workflows/release.yml`: it fetches Stockfish, runs the unit tests, builds the APK and attaches
`chess-scan-vN.apk` to a GitHub release. To keep updates installing over earlier builds, store the signing key once:

    base64 -w0 ~/.android/debug.keystore | gh secret set ANDROID_KEYSTORE_B64

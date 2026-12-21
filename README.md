# Chess Scan

Android app: photograph a chess board, read the position, and get Stockfish's five best moves with an overall evaluation.

* **Scan photo** – take a photo (or pick one), drag four corner handles onto the board, rotate so White is at the bottom, then
  *Recognise*. The result opens in the position editor so you can correct any square before analysing.
* **Best moves** – Stockfish 19 (MultiPV 5) with numbered arrows on the board, an evaluation bar and score (positive = White ahead),
  each line's continuation in SAN. Tap a suggestion to play it.
* **Next to move** – White/Black toggle under the board (re-analyses immediately).
* **New game** – choose your side (or random), an opening from a built-in list of 48 named lines, and optionally play against Stockfish
  at a chosen strength (about 1320–3190 Elo).
* **Edit board** – place/remove pieces, set side to move, castling rights and en-passant.
* **Learn** – study an opening move by move, practise it from memory, or test yourself; learned lines come back for review on a
  spaced-repetition schedule.
* **Train** – tactics puzzles by theme (easiest first), famous opening traps, endgame drills and sparring against Stockfish, "find the
  best move" on any position, a game review that quizzes you on your biggest mistakes, and opening quizzes.

## Build

Needs JDK 17, the Android SDK (platform 34) and Gradle 8.9 (wrapper included).

    scripts/fetch-stockfish.sh          # downloads the official Stockfish Android arm64 build into jniLibs (≈100 MB)
    ./gradlew testDebugUnitTest         # rules/perft, UCI, controller, vision tests
    ./gradlew assembleRelease           # app/build/outputs/apk/release/app-release.apk

The recognition network (`app/src/main/assets/piece_net.bin`) is produced by `training/` (see `training/README.md`).

Screenshots of on-screen boards are found automatically and read by a second network (`flat_net.bin`).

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

Licence: GPLv3 (`LICENSE`), because it bundles Stockfish. Third-party credits and licences are in `NOTICE.md`.

## Releases

Pushing a tag `vN` runs `.github/workflows/release.yml`: it fetches Stockfish, runs the unit tests, builds the APK and attaches
`chess-scan-vN.apk` to a GitHub release. To keep updates installing over earlier builds, store the signing key once:

    base64 -w0 ~/.android/debug.keystore | gh secret set ANDROID_KEYSTORE_B64

## Training data

`app/src/main/assets/puzzles.tsv` holds 540 puzzles chosen by `training/make_puzzles.py` from the
[Lichess puzzle database](https://database.lichess.org/#puzzles) (CC0 / public domain). The traps, endgame drills, sparring lines and
opening ideas are written in `app/src/main/java/za/chessscan/train/`; the endgame and sparring positions and each trap were checked
against Stockfish. Progress is kept on the device only.

## Online play

Players can play each other from the app: create a game and share a code, join a code, or quick-match. The game server is a small
Cloudflare Worker with Durable Objects in `server/` (it validates every move, runs the clocks and relays moves over WebSockets).
It stores only the moves of a game for as long as the game lasts, and a finished game is deleted after an hour. No accounts, no names,
no chat. Online games disable the engine hints, except that a player may gift the other up to three hints per game, which the other spends on their own turn (their own engine then shows a move). See `server/README.md` to run or deploy your own server.

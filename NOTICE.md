# Licences

Chess Scan is released under the **GNU General Public Licence v3** (see `LICENSE`). This covers the source code written for this project:
the Kotlin app, the training scripts and the build scripts.

Third-party material it bundles or builds on, and how it is licensed:

- **Stockfish** (GPLv3) — the UCI chess engine bundled in the APK as `libstockfish.so` is the unmodified official Android build from
  https://github.com/official-stockfish/Stockfish (release sf_19; source code is in that repository). It is not stored in this repo
  (`scripts/fetch-stockfish.sh` downloads it) and runs as a separate process that the app talks to over UCI.
- **Chess piece graphics** (`app/src/main/res/drawable-nodpi/piece_*.png`) — the "cburnett" set by Colin M.L. Burnett (GPLv2+; also
  available under CC BY-SA 3.0), taken from the lichess project (https://github.com/lichess-org/lila/tree/master/public/piece/cburnett).
- **Piece-recognition network** (`app/src/main/assets/piece_net.bin`) — trained on synthetic renders of several open piece sets
  (fetched by `scripts/fetch-pieces.sh`, not stored in this repo; some are non-commercial licences) and on photos from the Roboflow
  RF100 "chess-pieces" dataset (Creative Commons). Only the trained weights and a few tiny test crops are included.
- **Screenshot-reading network** (`app/src/main/assets/flat_net.bin`) — trained only on synthetic squares rendered from the same open
  piece sets (some are non-commercial licences).
- **Tactics puzzles** (`app/src/main/assets/puzzles.tsv`) — a selection of puzzles from the Lichess puzzle database
  (https://database.lichess.org/#puzzles), which is released under Creative Commons CC0 (public domain). The selection script is
  `training/make_puzzles.py`.

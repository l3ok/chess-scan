# Third-party material

- **Stockfish** (GPLv3) — the UCI chess engine bundled as `libstockfish.so` is the official Android build from
  https://github.com/official-stockfish/Stockfish (release sf_19). Source: that repository. Chess Scan is therefore distributed under GPLv3 too.
- **Chess piece graphics** — "cburnett" set by Colin M.L. Burnett (GPLv2+), taken from the lichess project
  (https://github.com/lichess-org/lila/tree/master/public/piece/cburnett).
- The piece-recognition network is trained on synthetic renders of several open piece sets (fetched by `scripts/fetch-pieces.sh`, not
  stored in this repo; several are CC BY-NC-SA) and on photos from the Roboflow RF100 "chess-pieces" dataset (CC). Only the trained
  weights are shipped.

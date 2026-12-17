#!/bin/sh
# Downloads the open piece sets (lichess, various licences incl. non-commercial) used ONLY to render synthetic training data.
# They are not stored in this repo. Needs network; run from anywhere.
set -e
cd "$(dirname "$0")/../training"
for set in cburnett merida alpha staunty chessnut companion fresca cardinal pirouetti leipzig maestro gioco kosal california tatiana celtic governor mpchess dubrovny icpieces; do
  mkdir -p pieces/$set
  for p in wK wQ wR wB wN wP bK bQ bR bB bN bP; do
    curl -sf -o pieces/$set/$p.svg "https://raw.githubusercontent.com/lichess-org/lila/master/public/piece/$set/$p.svg" || echo "missing $set/$p"
  done
done

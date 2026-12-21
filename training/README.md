# Piece-recognition training

Python 3.12 venv with torch, numpy, pillow, cairosvg, opencv-python-headless, scipy. Run from this folder.

## Data
    ../scripts/fetch-pieces.sh    # lichess piece sets (SVG) -> pieces/<set>/{wK,...,bP}.svg (not stored in the repo)
    python synth.py 16 160 0      # training shards (synthetic boards: 16 x 160 boards x 64 squares)
    python synth.py 2 160 1000    # validation shards
    # real photos: Roboflow RF100 "chess-pieces" (HF: Francesco/chess-pieces-mjzgj, dataset.tar.gz) extracted to data/rf
    python real.py                # real crops anchored on piece boxes
    python calibrate.py           # fits playing-area corners (as fractions of the detected mat) -> uv.json
    python real_grid.py           # real GRID-aligned crops (what the app produces) + held-out eval sets + duplicate flags

## Train / ship (this is how the shipped model was made)
    python train.py 12 2          # synthetic + bbox-real, 12 epochs  -> data/net.pt   (cp to net1.pt)
    python train2.py 6 3          # fine-tune adding real grid-aligned crops -> data/net2.pt (cp to net.pt)
    python export.py              # -> app/src/main/assets/piece_net.bin + test fixtures (parity.bin, sample_board.*)

`train3.py` is the honest-measurement variant: it drops every real training photo whose piece layout also appears in a held-out
photo (the dataset repeats the same games across its splits). Score it with `eval_grid2.py data/net_clean.pt`.
`e2e_real.py` and `corners.json` are the earlier hand-marked check (those hand marks were off by up to ~30 px; superseded by `calibrate.py`).

## Screenshot network
`python flat.py` renders single squares from the piece sets, trains the same `Net` on them (about half an hour on 4 cores) and writes
`app/src/main/assets/flat_net.bin`. The app uses it when `BoardDetector` sees an upright, flat-coloured board; its crop is exactly one square.

`common.py` defines the crop geometry and **must match** `app/src/main/java/za/chessscan/vision/Geometry.kt`
(guarded by `VisionTest.cropsMatchThePythonTrainingPipeline`).

"""Builds app/src/main/assets/puzzles.tsv from the Lichess puzzle database (CC0, https://database.lichess.org/#puzzles).

usage: zstd -dc lichess_db_puzzle.csv.zst | python make_puzzles.py > puzzles.tsv

Keeps well-tested puzzles (popular, many plays, low rating deviation) for a handful of themes, spread evenly across
difficulty, so the app can serve them easiest-first. Format per line: id <TAB> fen <TAB> uci moves <TAB> rating <TAB> themes.
Like Lichess, the first move is the opponent's; the solver answers from the second move on.
"""
import csv, sys

THEMES = ["mateIn1", "mateIn2", "mateIn3", "fork", "pin", "skewer", "backRankMate", "discoveredAttack", "hangingPiece"]
PER_THEME = 60

pool = {t: [] for t in THEMES}
for row in csv.DictReader(sys.stdin):
    try:
        rating, dev, pop, plays = int(row["Rating"]), int(row["RatingDeviation"]), int(row["Popularity"]), int(row["NbPlays"])
    except ValueError:
        continue
    if pop < 92 or plays < 1500 or dev > 80 or rating < 500 or rating > 2300:
        continue
    moves = row["Moves"].split()
    if len(moves) > 8 or len(moves) < 2:
        continue
    have = row["Themes"].split()
    for t in THEMES:
        if t in have:
            pool[t].append((rating, row["PuzzleId"], row["FEN"], moves, [x for x in have if x in THEMES]))
            break   # one home theme per puzzle (the first in the list above), so the sets do not overlap

out, seen = [], set()
for t in THEMES:
    items = sorted(pool[t])
    if len(items) <= PER_THEME:
        pick = items
    else:
        pick = [items[int(i * (len(items) - 1) / (PER_THEME - 1))] for i in range(PER_THEME)]
    for rating, pid, fen, moves, themes in pick:
        if pid in seen:
            continue
        seen.add(pid)
        out.append("\t".join([pid, fen, " ".join(moves), str(rating), " ".join(themes)]))
sys.stdout.write("\n".join(out) + "\n")

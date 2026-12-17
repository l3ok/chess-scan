"""Square crops from the real-photo piece dataset (Roboflow 'chess-pieces', CC), in the app's crop geometry."""
import collections, glob, json, os, random
import numpy as np
from PIL import Image
from common import *

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.join(HERE, "data", "rf")
SQ = 70.0     # approximate square size (px) in these 640px photos
NAMES = {"white-pawn": 1, "white-knight": 2, "white-bishop": 3, "white-rook": 4, "white-queen": 5, "white-king": 6,
         "black-pawn": 7, "black-knight": 8, "black-bishop": 9, "black-rook": 10, "black-queen": 11, "black-king": 12}


def crop_at(img, x0, y0, sq):
    Hm = np.array([[sq, 0, x0 + 0.1 * sq], [0, sq, y0 + 0.6 * sq], [0, 0, 1.0]])
    return crop_cell(img, Hm, 0, 0)


def split(name, variants, seed):
    rnd = random.Random(seed)
    d = glob.glob(os.path.join(ROOT, f"**/{name}/_annotations.coco.json"), recursive=True)[0]
    root = os.path.dirname(d); j = json.load(open(d)); cats = {c["id"]: c["name"] for c in j["categories"]}
    by = collections.defaultdict(list)
    for a in j["annotations"]: by[a["image_id"]].append(a)
    X, Y = [], []
    for im in j["images"]:
        img = np.asarray(Image.open(os.path.join(root, im["file_name"])).convert("RGB"))
        boxes = by[im["id"]]
        for a in boxes:
            lab = NAMES.get(cats[a["category_id"]])
            if lab is None: continue
            bx, by_, bw, bh = a["bbox"]
            for _ in range(variants):
                sq = SQ * rnd.uniform(0.85, 1.2)
                cx = bx + bw / 2 + rnd.uniform(-0.08, 0.08) * sq
                bottom = by_ + bh + rnd.uniform(0.0, 0.45) * sq
                X.append(((crop_at(img, cx - 0.6 * sq, bottom - 1.6 * sq, sq) + 0.5) * 255).round().astype(np.uint8)); Y.append(lab)
        # empties: patches in the central area that avoid every box
        tries = 0; got = 0
        while got < max(2, len(boxes) // 3 * variants // 2) and tries < 80:
            tries += 1
            sq = SQ * rnd.uniform(0.85, 1.2)
            x0 = rnd.uniform(60, 640 - 60 - 1.2 * sq); y0 = rnd.uniform(60, 640 - 60 - 1.6 * sq)
            r = (x0, y0, x0 + 1.2 * sq, y0 + 1.6 * sq)
            if any(not (r[2] < b["bbox"][0] - 0.3 * sq or r[0] > b["bbox"][0] + b["bbox"][2] + 0.3 * sq or
                        r[3] < b["bbox"][1] - 0.3 * sq or r[1] > b["bbox"][1] + b["bbox"][3] + 0.3 * sq) for b in boxes): continue
            X.append(((crop_at(img, x0, y0, sq) + 0.5) * 255).round().astype(np.uint8)); Y.append(0); got += 1
    return np.stack(X), np.array(Y)


if __name__ == "__main__":
    xt, yt = split("train", 6, 1)
    xv, yv = split("valid", 1, 2)
    xs, ys = split("test", 1, 3)
    np.savez_compressed(os.path.join(HERE, "data", "real.npz"), xt=xt, yt=yt, xe=np.concatenate([xv, xs]), ye=np.concatenate([yv, ys]))
    print("train", xt.shape, np.bincount(yt, minlength=13), "eval", len(yv) + len(ys), np.bincount(np.concatenate([yv, ys]), minlength=13))

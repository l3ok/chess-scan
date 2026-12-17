"""Real grid-aligned crops: playing-area corners come from the detected mat outline (fixed fractional positions measured
from two hand-marked photos); labels come from the dataset's piece boxes mapped to cells. Mirrors what the app does."""
import glob, json, os, sys
import numpy as np
from PIL import Image
from common import *
from e2e_real import NAMES
from mat import find_mat

HERE = os.path.dirname(os.path.abspath(__file__)); D = os.path.join(HERE, "data")
UNIT = [(0, 0), (1, 0), (1, 1), (0, 1)]

def mat_h(q):
    return homography(UNIT, [tuple(p) for p in q])

def playing_uv():
    """Calibrated by calibrate.py (piece bases -> cell centres); falls back to the hand-marked estimate."""
    p = os.path.join(HERE, "uv.json")
    if os.path.exists(p): return np.array(json.load(open(p)))
    return playing_uv_hand()

def playing_uv_hand():
    """Playing-area corners in mat-unit coordinates, averaged over the hand-marked photos that share a clean mat quad."""
    spec = json.load(open(os.path.join(HERE, "corners.json")))
    acc = []
    for s in spec:
        d = glob.glob(os.path.join(D, "rf", f"**/{s['split']}/_annotations.coco.json"), recursive=True)[0]
        j = json.load(open(d)); root = os.path.dirname(d)
        im = [i for i in j["images"] if i["id"] == s["id"]][0]
        img = np.asarray(Image.open(os.path.join(root, im["file_name"])).convert("RGB"))
        q, _ = find_mat(img)
        if q is None or (q[:, 1].min() < 3): continue
        inv = np.linalg.inv(mat_h(q))
        acc.append([(inv @ np.array([x, y, 1.0]))[:2] / (inv @ np.array([x, y, 1.0]))[2] for x, y in s["corners"]])
    print("hand-marked photos used for uv:", len(acc))
    return np.mean(acc, axis=0)

def auto_corners(img, uv):
    q, _ = find_mat(img)
    if q is None or q[:, 1].min() < 3 or q[:, 0].min() < 3 or q[:, 0].max() > img.shape[1] - 3 or q[:, 1].max() > img.shape[0] - 3: return None
    Hm = mat_h(q)
    return np.array([plane_to_image(Hm, u, v) for u, v in uv])

def collect(split, uv):
    d = glob.glob(os.path.join(D, "rf", f"**/{split}/_annotations.coco.json"), recursive=True)[0]
    j = json.load(open(d)); root = os.path.dirname(d); cats = {c["id"]: c["name"] for c in j["categories"]}
    import collections
    by = collections.defaultdict(list)
    for a in j["annotations"]: by[a["image_id"]].append(a)
    out = []
    for im in j["images"]:
        img = np.asarray(Image.open(os.path.join(root, im["file_name"])).convert("RGB"))
        c = auto_corners(img, uv)
        if c is None: continue
        out.append((img, c, [(cats[a["category_id"]], a["bbox"]) for a in by[im["id"]]]))
        out[-1] = out[-1] + (os.path.basename(im["file_name"]),)
    return out

def truth_grid(c, boxes):
    inv = np.linalg.inv(board_homography(c)); t = np.zeros(64, int)
    for name, (x, y, w, h) in boxes:
        lab = NAMES.get(name)
        if lab is None: continue
        p = inv @ np.array([x + w / 2, y + h * 0.93, 1.0]); X, Y = p[0] / p[2], p[1] / p[2]
        cc, rr = int(np.floor(X)), int(np.floor(Y))
        if 0 <= cc < 8 and 0 <= rr < 8: t[rr * 8 + cc] = lab
    return t

def crops(items, draws, jitter, seed):
    rng = np.random.RandomState(seed); X, Y = [], []
    for img, c, boxes, *_ in items:
        t = truth_grid(c, boxes)
        for k in range(draws):
            cj = c + (rng.normal(0, jitter, c.shape) if k > 0 else 0)
            X.append(((crop_board(img, cj) + 0.5) * 255).round().astype(np.uint8)); Y.append(t)
    return np.concatenate(X), np.concatenate(Y)

if __name__ == "__main__":
    uv = playing_uv(); print("uv", uv.round(3).tolist())
    tr = collect("train", uv); va = collect("valid", uv); te = collect("test", uv)
    print("usable photos: train", len(tr), "valid", len(va), "test", len(te))
    xt, yt = crops(tr, 8, 6.0, 1)
    xe, ye = crops(va + te, 1, 0.0, 2)
    xj, yj = crops(va + te, 4, 6.0, 3)       # evaluation with user-like corner error
    # near-duplicate check: a held-out photo whose piece layout matches a training photo's is flagged
    trt = [truth_grid(c, b) for _, c, b, *_ in tr]
    dup = []
    for _, c, b, *_ in va + te:
        t = truth_grid(c, b); occ = t > 0
        best = max(((t[occ] == g[occ]).mean() if occ.any() else 0.0) for g in trt)
        dup.append(best)
    evt = [truth_grid(c, b) for _, c, b, *_ in va + te]
    train_dup = []
    for t in trt:
        occ = t > 0
        train_dup.append(max(((t[occ] == g[occ]).mean() if occ.any() else 0.0) for g in evt))
    np.savez_compressed(os.path.join(D, "real_grid.npz"), xt=xt, yt=yt, xe=xe, ye=ye, xj=xj, yj=yj, dup=np.array(dup), train_dup=np.array(train_dup))
    print("train photos matching a held-out layout (>=0.6):", int((np.array(train_dup) >= 0.6).sum()), "of", len(train_dup))
    print("train crops", xt.shape, "empties %.2f" % (yt == 0).mean(), "eval", xe.shape, "eval jittered", xj.shape)

"""Fit the playing-area corners (as fractions of the detected mat outline) so that the dataset's piece bases sit on cell centres.
Unsupervised: no hand-marked corners needed. Writes uv.json."""
import glob, json, os
import numpy as np
from scipy.optimize import minimize
from PIL import Image
from common import *
from mat import find_mat
from e2e_real import NAMES

HERE = os.path.dirname(os.path.abspath(__file__)); D = os.path.join(HERE, "data")
UNIT = [(0, 0), (1, 0), (1, 1), (0, 1)]

def photos():
    out = []
    for split in ("train", "valid", "test"):
        d = glob.glob(os.path.join(D, "rf", f"**/{split}/_annotations.coco.json"), recursive=True)[0]
        j = json.load(open(d)); root = os.path.dirname(d); cats = {c["id"]: c["name"] for c in j["categories"]}
        by = {}
        for a in j["annotations"]: by.setdefault(a["image_id"], []).append(a)
        for im in j["images"]:
            img = np.asarray(Image.open(os.path.join(root, im["file_name"])).convert("RGB"))
            q, _ = find_mat(img)
            if q is None or q.min() < 3 or q[:, 0].max() > img.shape[1] - 3 or q[:, 1].max() > img.shape[0] - 3: continue
            bases = np.array([[a["bbox"][0] + a["bbox"][2] / 2, a["bbox"][1] + a["bbox"][3] * 0.93] for a in by.get(im["id"], []) if cats[a["category_id"]] in NAMES])
            if len(bases): out.append((split, im["id"], q, bases))
    return out

def residuals(uv, data):
    uv = np.asarray(uv).reshape(4, 2)
    res = []
    for _, _, q, bases in data:
        corners = [plane_to_image(homography(UNIT, [tuple(p) for p in q]), u, v) for u, v in uv]
        inv = np.linalg.inv(board_homography(corners))
        p = (inv @ np.c_[bases, np.ones(len(bases))].T).T
        X, Y = p[:, 0] / p[:, 2], p[:, 1] / p[:, 2]
        res.append(np.c_[X - (np.floor(X) + 0.5), Y - (np.floor(Y) + 0.5)])
    return np.concatenate(res)

def loss(uv, data):
    r = residuals(uv, data)
    # piece bases sit slightly in front of the cell centre; a robust loss on the centred residual
    r = r - np.median(r, axis=0)
    return np.mean(np.minimum((r ** 2).sum(1), 0.25))

if __name__ == "__main__":
    data = photos(); print("photos with usable mat + pieces:", len(data), "pieces:", sum(len(d[3]) for d in data))
    start = np.array([[0.036, 0.01], [0.977, 0.041], [0.992, 0.931], [0.06, 0.95]]).ravel()
    print("loss at hand-marked start: %.4f" % loss(start, data))
    best = minimize(loss, start, args=(data,), method="Nelder-Mead", options={"xatol": 1e-4, "fatol": 1e-7, "maxiter": 4000, "maxfev": 6000})
    uv = best.x.reshape(4, 2)
    print("fitted uv:", uv.round(4).tolist(), "loss %.4f" % best.fun)
    r = residuals(best.x, data); print("median residual (cells):", np.median(r, axis=0).round(3), " MAD:", np.median(np.abs(r - np.median(r, axis=0)), axis=0).round(3))
    r0 = residuals(start, data); print("hand-marked MAD:", np.median(np.abs(r0 - np.median(r0, axis=0)), axis=0).round(3))
    json.dump(uv.tolist(), open(os.path.join(HERE, "uv.json"), "w"))

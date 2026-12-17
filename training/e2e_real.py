"""Full-pipeline check on real photos: hand-marked board corners -> app crop geometry -> net -> compare with dataset boxes."""
import glob, json, os, sys, collections
import numpy as np, torch
from PIL import Image, ImageDraw
from common import *
from net import Net

HERE = os.path.dirname(os.path.abspath(__file__)); D = os.path.join(HERE, "data")
def load(split, image_id):
    d = glob.glob(os.path.join(D, "rf", f"**/{split}/_annotations.coco.json"), recursive=True)[0]
    j = json.load(open(d)); root = os.path.dirname(d)
    im = [i for i in j["images"] if i["id"] == image_id][0]
    cats = {c["id"]: c["name"] for c in j["categories"]}
    boxes = [(cats[a["category_id"]], a["bbox"]) for a in j["annotations"] if a["image_id"] == image_id]
    return np.asarray(Image.open(os.path.join(root, im["file_name"])).convert("RGB")), boxes

def overlay(img, corners=None, boxes=None):
    im = Image.fromarray(img.copy()); d = ImageDraw.Draw(im)
    for x in range(0, 640, 50):
        d.line([(x, 0), (x, 640)], fill=(255, 0, 0) if x % 100 == 0 else (255, 160, 160), width=1); d.text((x + 2, 2), str(x), fill=(255, 0, 0))
    for y in range(0, 640, 50):
        d.line([(0, y), (640, y)], fill=(255, 0, 0) if y % 100 == 0 else (255, 160, 160), width=1); d.text((2, y + 2), str(y), fill=(255, 0, 0))
    if corners is not None:
        Hm = board_homography(corners)
        for i in range(9):
            a = plane_to_image(Hm, i, 0); b = plane_to_image(Hm, i, 8); d.line([a, b], fill=(0, 120, 255), width=2)
            a = plane_to_image(Hm, 0, i); b = plane_to_image(Hm, 8, i); d.line([a, b], fill=(0, 120, 255), width=2)
    return im

NAMES = {"white-pawn": 1, "white-knight": 2, "white-bishop": 3, "white-rook": 4, "white-queen": 5, "white-king": 6,
         "black-pawn": 7, "black-knight": 8, "black-bishop": 9, "black-rook": 10, "black-queen": 11, "black-king": 12}
CLS = ["."] + list("PNBRQK") + list("pnbrqk")

def evaluate(img, boxes, corners, net, jitter=0.0, seed=0):
    rng = np.random.RandomState(seed)
    c = np.array(corners, float)
    if jitter: c = c + rng.normal(0, jitter, c.shape)
    Hm = board_homography(c); inv = np.linalg.inv(Hm)
    truth = np.zeros(64, int)
    for name, (x, y, w, h) in boxes:
        lab = NAMES.get(name)
        if lab is None: continue
        bx, by = x + w / 2, y + h * 0.93             # base of the piece
        p = inv @ np.array([bx, by, 1.0]); X, Y = p[0] / p[2], p[1] / p[2]
        cc, rr = int(np.floor(X)), int(np.floor(Y))
        if 0 <= cc < 8 and 0 <= rr < 8: truth[rr * 8 + cc] = lab
    crops = crop_board(img, c)
    with torch.no_grad(): pred = net(torch.from_numpy(crops)).argmax(1).numpy()
    return truth, pred

if __name__ == "__main__":
    net = Net(); net.load_state_dict(torch.load(os.path.join(D, "net_shipped.pt"))); net.eval()
    spec = json.load(open(sys.argv[1] if os.path.exists(sys.argv[1]) else os.path.join(HERE, "corners.json")))
    tot = ok = 0; tot_e = ok_e = 0
    for s in spec:
        img, boxes = load(s["split"], s["id"])
        for seed in range(int(sys.argv[2]) if len(sys.argv) > 2 else 1):
            truth, pred = evaluate(img, boxes, s["corners"], net, jitter=float(sys.argv[3]) if len(sys.argv) > 3 else 0.0, seed=seed)
            occ = truth > 0
            ok += (pred[occ] == truth[occ]).sum(); tot += occ.sum(); ok_e += (pred[~occ] == 0).sum(); tot_e += (~occ).sum()
            if seed == 0:
                print(s["split"], s["id"], "pieces %d/%d" % ((pred[occ] == truth[occ]).sum(), occ.sum()), "empties %d/%d" % ((pred[~occ] == 0).sum(), (~occ).sum()))
                for r in range(8): print("  " + "".join(CLS[t] for t in truth[r * 8:r * 8 + 8]) + "   " + "".join(CLS[t] for t in pred[r * 8:r * 8 + 8]))
    print("TOTAL pieces %d/%d = %.3f, empties %d/%d = %.3f" % (ok, tot, ok / tot, ok_e, tot_e, ok_e / tot_e))

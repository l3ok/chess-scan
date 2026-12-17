"""Fold BatchNorm into the convs and write app/src/main/assets/piece_net.bin plus parity vectors for the Kotlin test."""
import os, struct, sys
import numpy as np, torch
from net import Net
from common import W, H

HERE = os.path.dirname(os.path.abspath(__file__)); D = os.path.join(HERE, "data")
APP = os.path.join(HERE, "..", "app", "src")
m = Net(); m.load_state_dict(torch.load(os.path.join(D, "net.pt"))); m.eval()

arrays = []
for blk in m.f:
    conv, bn = blk[0], blk[1]
    s = bn.weight / torch.sqrt(bn.running_var + bn.eps)
    w = conv.weight * s[:, None, None, None]
    b = bn.bias - bn.running_mean * s
    arrays += [w.detach().numpy(), b.detach().numpy()]
arrays += [m.fc1.weight.detach().numpy(), m.fc1.bias.detach().numpy(), m.fc2.weight.detach().numpy(), m.fc2.bias.detach().numpy()]
out = os.path.join(APP, "main", "assets", "piece_net.bin"); os.makedirs(os.path.dirname(out), exist_ok=True)
with open(out, "wb") as f:
    f.write(b"CSN1")
    for a in arrays: f.write(a.astype("<f4").tobytes())
print("wrote", out, os.path.getsize(out), "bytes;", sum(a.size for a in arrays), "floats")

real = np.load(os.path.join(D, "real.npz"))
rng = np.random.RandomState(0)
idx = rng.choice(len(real["ye"]), 6, replace=False)
xs = real["xe"][idx]
with torch.no_grad():
    x = torch.from_numpy(xs).float() / 255.0 - 0.5
    logits = m(x).numpy()
pout = os.path.join(APP, "test", "resources", "parity.bin"); os.makedirs(os.path.dirname(pout), exist_ok=True)
with open(pout, "wb") as f:
    f.write(struct.pack("<i", len(idx)))
    for xi, li in zip(x.numpy(), logits):
        f.write(xi.astype("<f4").tobytes()); f.write(li.astype("<f4").tobytes())
print("wrote", pout, "labels", real["ye"][idx].tolist(), "pred", logits.argmax(1).tolist())

# ---- crop-geometry parity + end-to-end sample (train/inference consistency guard) ----
import json, random
from PIL import Image
import synth
random.seed(777); np.random.seed(777)
sprites = synth.load_sprites()
img, corners, labels, set_name = synth.render_board(sprites)
res = os.path.join(APP, "test", "resources")
Image.fromarray(img).save(os.path.join(res, "sample_board.png"))
with open(os.path.join(res, "sample_board.raw"), "wb") as f:
    f.write(struct.pack("<ii", img.shape[1], img.shape[0])); f.write(img.astype(np.uint8).tobytes())
from common import crop_board, board_homography, crop_cell
crops = crop_board(img, corners)       # [64,3,H,W] row-major cells
with torch.no_grad():
    pred = m(torch.from_numpy(crops)).argmax(1).numpy()
sel = [0, 9, 27, 45, 63]
with open(os.path.join(res, "sample_board.json"), "w") as f:
    json.dump({"corners": corners.tolist(), "labels": labels.reshape(-1).tolist(), "python_pred": pred.tolist(), "set": set_name, "crop_cells": sel}, f)
with open(os.path.join(res, "sample_crops.bin"), "wb") as f:
    for k in sel: f.write(crops[k].astype("<f4").tobytes())
print("sample board: set", set_name, "python accuracy on it: %.3f" % (pred == labels.reshape(-1)).mean())

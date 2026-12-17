import glob, os, sys, time
import numpy as np, torch, torch.nn as nn, torch.nn.functional as F
from net import Net

torch.set_num_threads(4)
HERE = os.path.dirname(os.path.abspath(__file__)); D = os.path.join(HERE, "data")
EPOCHS = int(sys.argv[1]) if len(sys.argv) > 1 else 12
REAL_REPEAT = int(sys.argv[2]) if len(sys.argv) > 2 else 2

def load_shards(pattern):
    xs, ys = [], []
    for f in sorted(glob.glob(pattern)):
        d = np.load(f); xs.append(d["x"]); ys.append(d["y"])
    return np.concatenate(xs), np.concatenate(ys)

xs, ys = load_shards(os.path.join(D, "synth", "shard00*.npz"))       # shards 0000-0015 (train)
xs = xs.astype(np.uint8)
xv, yv = load_shards(os.path.join(D, "synth", "shard1*.npz"))        # 1000+ (val)
real = np.load(os.path.join(D, "real.npz"))
X = np.concatenate([xs] + [real["xt"]] * REAL_REPEAT); Y = np.concatenate([ys] + [real["yt"]] * REAL_REPEAT)
print("train", X.shape, "synth val", xv.shape, "real eval", real["xe"].shape, flush=True)
Xt = torch.from_numpy(X); Yt = torch.from_numpy(Y).long()

def prep(xb):   # uint8 [N,3,H,W] -> float in [-0.5,0.5]
    return xb.float() / 255.0 - 0.5

def augment(x):
    n = x.shape[0]
    flip = torch.rand(n) < 0.5
    x = torch.where(flip[:, None, None, None], x.flip(3), x)
    dx, dy = np.random.randint(-3, 4), np.random.randint(-3, 4)
    x = torch.roll(x, shifts=(dy, dx), dims=(2, 3))
    gain = 1 + (torch.rand(n, 1, 1, 1) - 0.5) * 0.5
    bias = (torch.rand(n, 1, 1, 1) - 0.5) * 0.25
    cast = 1 + (torch.rand(n, 3, 1, 1) - 0.5) * 0.12
    return (x * gain * cast + bias).clamp(-0.5, 0.5)

model = Net()
opt = torch.optim.AdamW(model.parameters(), lr=2e-3, weight_decay=1e-4)
BS = 256; steps = EPOCHS * ((len(Yt) + BS - 1) // BS)
sched = torch.optim.lr_scheduler.OneCycleLR(opt, max_lr=3e-3, total_steps=steps, pct_start=0.2)

def evaluate(x, y, name):
    model.eval(); preds = []
    with torch.no_grad():
        for i in range(0, len(y), 2048): preds.append(model(prep(torch.from_numpy(x[i:i + 2048]))).argmax(1))
    p = torch.cat(preds).numpy(); y = np.asarray(y)
    acc = (p == y).mean(); pc = y > 0
    piece_acc = (p[pc] == y[pc]).mean(); empty_acc = (p[~pc] == 0).mean() if (~pc).any() else float("nan")
    # colour/type-agnostic: 'is a piece' detection
    print(f"  {name}: acc {acc:.4f}  pieces {piece_acc:.4f}  empty {empty_acc:.4f}", flush=True)
    return p, y

for ep in range(EPOCHS):
    model.train(); perm = torch.randperm(len(Yt)); t = time.time(); tot = 0.0; n = 0
    for i in range(0, len(perm), BS):
        idx = perm[i:i + BS]
        xb = augment(prep(Xt[idx])); yb = Yt[idx]
        loss = F.cross_entropy(model(xb), yb, label_smoothing=0.05)
        opt.zero_grad(); loss.backward(); opt.step(); sched.step()
        tot += loss.item() * len(idx); n += len(idx)
    print(f"epoch {ep + 1}/{EPOCHS} loss {tot / n:.4f} ({time.time() - t:.0f}s)", flush=True)
    if (ep + 1) % 3 == 0 or ep + 1 == EPOCHS:
        evaluate(xv, yv, "synthetic val"); evaluate(real["xe"], real["ye"], "REAL held-out")
torch.save(model.state_dict(), os.path.join(D, "net.pt"))
p, y = evaluate(real["xe"], real["ye"], "REAL held-out (final)")
names = ["empty"] + list("PNBRQK") + list("pnbrqk")
conf = {}
for a, b in zip(y, p):
    if a != b: conf[(names[a], names[b])] = conf.get((names[a], names[b]), 0) + 1
print("top real confusions (true->pred):", sorted(conf.items(), key=lambda kv: -kv[1])[:12])

"""Fine-tune on synthetic + real (bbox-anchored) + real grid-aligned crops."""
import glob, os, sys, time
import numpy as np, torch, torch.nn.functional as F
from net import Net
torch.set_num_threads(4)
HERE = os.path.dirname(os.path.abspath(__file__)); D = os.path.join(HERE, "data")
EPOCHS = int(sys.argv[1]) if len(sys.argv) > 1 else 6
PIECE_REPEAT = int(sys.argv[2]) if len(sys.argv) > 2 else 3
rng = np.random.RandomState(0)

def shards(pattern):
    xs, ys = [], []
    for f in sorted(glob.glob(pattern)): d = np.load(f); xs.append(d["x"]); ys.append(d["y"])
    return np.concatenate(xs), np.concatenate(ys)

xs, ys = shards(os.path.join(D, "synth", "shard00*.npz")); xv, yv = shards(os.path.join(D, "synth", "shard1*.npz"))
real = np.load(os.path.join(D, "real.npz")); rg = np.load(os.path.join(D, "real_grid.npz"))
pc = np.where(rg["yt"] > 0)[0]; em = np.where(rg["yt"] == 0)[0]; em = rng.choice(em, min(len(em), 3 * len(pc)), replace=False)
gx = np.concatenate([rg["xt"][pc]] * PIECE_REPEAT + [rg["xt"][em]]); gy = np.concatenate([rg["yt"][pc]] * PIECE_REPEAT + [rg["yt"][em]])
X = np.concatenate([xs, real["xt"], gx]); Y = np.concatenate([ys, real["yt"], gy])
print("train", X.shape, "of which real-grid", len(gy), "pieces", int((gy > 0).sum()), flush=True)
Xt = torch.from_numpy(X); Yt = torch.from_numpy(Y).long()
prep = lambda xb: xb.float() / 255.0 - 0.5

def augment(x):
    n = x.shape[0]
    x = torch.where((torch.rand(n) < 0.5)[:, None, None, None], x.flip(3), x)
    x = torch.roll(x, shifts=(np.random.randint(-3, 4), np.random.randint(-3, 4)), dims=(2, 3))
    gain = 1 + (torch.rand(n, 1, 1, 1) - 0.5) * 0.5; bias = (torch.rand(n, 1, 1, 1) - 0.5) * 0.25; cast = 1 + (torch.rand(n, 3, 1, 1) - 0.5) * 0.12
    return (x * gain * cast + bias).clamp(-0.5, 0.5)

model = Net(); model.load_state_dict(torch.load(os.path.join(D, "net.pt")))
opt = torch.optim.AdamW(model.parameters(), lr=1e-3, weight_decay=1e-4)
BS = 256; steps = EPOCHS * ((len(Yt) + BS - 1) // BS)
sched = torch.optim.lr_scheduler.OneCycleLR(opt, max_lr=1.5e-3, total_steps=steps, pct_start=0.15)

def ev(x, y, name):
    model.eval()
    with torch.no_grad(): p = torch.cat([model(prep(torch.from_numpy(x[i:i + 2048]))).argmax(1) for i in range(0, len(y), 2048)]).numpy()
    occ = y > 0
    print(f"  {name}: pieces {(p[occ] == y[occ]).mean():.3f} empties {(p[~occ] == 0).mean():.3f} all {(p == y).mean():.4f}", flush=True)

for ep in range(EPOCHS):
    model.train(); perm = torch.randperm(len(Yt)); t = time.time(); tot = 0.0; n = 0
    for i in range(0, len(perm), BS):
        idx = perm[i:i + BS]
        loss = F.cross_entropy(model(augment(prep(Xt[idx]))), Yt[idx], label_smoothing=0.05)
        opt.zero_grad(); loss.backward(); opt.step(); sched.step(); tot += loss.item() * len(idx); n += len(idx)
    print(f"epoch {ep + 1}/{EPOCHS} loss {tot / n:.4f} ({time.time() - t:.0f}s)", flush=True)
    if (ep + 1) % 2 == 0 or ep + 1 == EPOCHS:
        ev(rg["xe"], rg["ye"], "REAL grid held-out (marked)"); ev(rg["xj"], rg["yj"], "REAL grid held-out (+6px)")
ev(xv, yv, "synthetic val"); ev(real["xe"], real["ye"], "REAL bbox-anchored held-out")
torch.save(model.state_dict(), os.path.join(D, "net2.pt"))

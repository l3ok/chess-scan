import sys, numpy as np, torch
from net import Net
m = Net(); m.load_state_dict(torch.load(sys.argv[1])); m.eval()
d = np.load("data/real_grid.npz"); dup = d["dup"]
def predict(x):
    with torch.no_grad(): return torch.cat([m(torch.from_numpy(x[i:i+2048]).float()/255-0.5).argmax(1) for i in range(0, len(x), 2048)]).numpy()
def report(name, x, y, per):
    p = predict(x); n = len(y) // 64
    P, Y = p.reshape(n, 64), y.reshape(n, 64); dupn = np.repeat(dup, per)
    npieces = (Y > 0).sum(1)
    for label, sel in [("all held-out boards", np.ones(n, bool)),
                       ("excluding near-duplicates of training boards (layout match < 0.6)", dupn < 0.6),
                       ("boards with >= 12 pieces", npieces >= 12),
                       ("boards with >= 12 pieces, not near-duplicates", (npieces >= 12) & (dupn < 0.6))]:
        if sel.sum() == 0: print(f"  [{name}] {label}: none"); continue
        p_, y_ = P[sel].ravel(), Y[sel].ravel(); occ = y_ > 0; wrong = (P[sel] != Y[sel]).sum(1)
        print(f"  [{name}] {label}: {sel.sum()//per} photos, {occ.sum()} pieces -> pieces {(p_[occ]==y_[occ]).mean():.3f}, empties {(p_[~occ]==0).mean():.3f}, wrong squares/board {wrong.mean():.1f}, boards <=3 wrong {np.mean(wrong<=3):.2f}")
print("layout-match with a training photo: median %.2f, share >=0.6: %.2f (of %d held-out photos)" % (np.median(dup), np.mean(dup >= 0.6), len(dup)))
report("marked corners", d["xe"], d["ye"], 1)
report("+6px corner error", d["xj"], d["yj"], 4)

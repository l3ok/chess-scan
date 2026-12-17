import sys, numpy as np, torch
from net import Net
path = sys.argv[1] if len(sys.argv) > 1 else "data/net.pt"
m = Net(); m.load_state_dict(torch.load(path)); m.eval()
d = np.load("data/real_grid.npz")
def run(x, y, name):
    with torch.no_grad(): p = torch.cat([m(torch.from_numpy(x[i:i+2048]).float()/255-0.5).argmax(1) for i in range(0, len(y), 2048)]).numpy()
    occ = y > 0
    print(f"{name}: pieces {(p[occ]==y[occ]).mean():.3f} ({occ.sum()})  empties {(p[~occ]==0).mean():.3f} ({(~occ).sum()})  "
          f"piece-vs-empty errors: missed {(p[occ]==0).mean():.3f}, phantom {(p[~occ]>0).mean():.3f}  all squares {(p==y).mean():.3f}")
    # whole boards with <=2 wrong squares
    n = len(y) // 64; bad = (p != y).reshape(n, 64).sum(1)
    print(f"   boards: mean wrong squares {bad.mean():.1f}/64, boards with <=3 wrong {np.mean(bad<=3):.2f}")
run(d["xe"], d["ye"], "REAL grid, marked corners ")
run(d["xj"], d["yj"], "REAL grid, +6px corner error")

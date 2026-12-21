"""Second network, for flat on-screen boards (screenshots). Renders single squares from the open piece sets
(scripts/fetch-pieces.sh), trains Net on them and writes app/src/main/assets/flat_net.bin.

    python flat.py [samples=160000] [epochs=14]

The crop is exactly the square (BoardRecognizer uses the same for flat boards), resampled to W x H.
"""
import io, os, random, struct, sys
from multiprocessing import Pool
import numpy as np, torch, torch.nn.functional as F
from PIL import Image, ImageDraw, ImageFilter
from common import W, H
from net import Net
from synth import load_sprites, hexrgb, THEMES, CODES

HERE = os.path.dirname(os.path.abspath(__file__))
FLAT_THEMES = THEMES + [("#EBECD0", "#739552"), ("#EAE9D2", "#4B7399"), ("#F0F1F0", "#8476BA"), ("#EDD6B0", "#B88762")]
HIGHLIGHTS = ["#F5F682", "#B9CA43", "#FF6B6B", "#6FB0E0", "#CDD26A", "#AAA23A"]
_sprites = None


def recolour(sp, white):
    """Screen piece styles differ mostly in shade: cream to white for White, black to mid grey for Black."""
    a = np.asarray(sp).astype(np.float32).copy()
    rgb = a[..., :3]
    if random.random() < 0.6:
        if white:
            rgb *= random.uniform(0.9, 1.0)
        else:
            rgb[:] = rgb * random.uniform(0.6, 1.0) + random.uniform(0, 80)
    a[..., :3] = np.clip(rgb, 0, 255)
    return Image.fromarray(a.astype(np.uint8), "RGBA")


def render(label):
    s = random.randint(34, 140)
    theme = random.choice(FLAT_THEMES)
    dark = random.random() < 0.5
    base = hexrgb(theme[1 if dark else 0])
    other = hexrgb(theme[0 if dark else 1])
    if random.random() < 0.15:
        hl = hexrgb(random.choice(HIGHLIGHTS))
        k = random.uniform(0.4, 1.0)
        base = tuple(int(b * (1 - k) + h * k) for b, h in zip(base, hl))
    pad = s // 4
    img = Image.new("RGB", (s + 2 * pad, s + 2 * pad), other)
    d = ImageDraw.Draw(img)
    d.rectangle([pad, pad, pad + s - 1, pad + s - 1], fill=base)
    if random.random() < 0.25:     # coordinate label in a corner
        ch = random.choice("12345678abcdefgh")
        fs = max(8, int(s * random.uniform(0.15, 0.24)))
        pos = (pad + 2, pad + 1) if ch.isdigit() else (pad + s - fs * 0.7, pad + s - fs * 1.15)
        d.text(pos, ch, fill=other, font_size=fs)
    img = img.convert("RGBA")
    if label:
        sp = _sprites[random.choice(list(_sprites))][CODES[label - 1]]
        sp = recolour(sp, CODES[label - 1][0] == "w")
        side = max(8, int(s * random.uniform(0.8, 1.04)))
        sp = sp.resize((side, side), Image.LANCZOS)
        x = pad + (s - side) // 2 + int(random.uniform(-0.04, 0.04) * s)
        y = pad + (s - side) // 2 + int(random.uniform(-0.04, 0.06) * s)
        if random.random() < 0.3:
            sh = Image.new("RGBA", sp.size, (0, 0, 0, 0))
            sh.putalpha(sp.getchannel("A").point(lambda v: v * 0.3))
            img.alpha_composite(sh, (max(0, x + s // 30), max(0, y + s // 30)))
        img.alpha_composite(sp, (max(0, x), max(0, y)))
    elif random.random() < 0.08:   # legal-move dot / premove ring on an empty square
        r = s * random.uniform(0.1, 0.18)
        c = pad + s / 2
        dot = Image.new("RGBA", img.size, (0, 0, 0, 0))
        ImageDraw.Draw(dot).ellipse([c - r, c - r, c + r, c + r], fill=(0, 0, 0, random.randint(30, 80)))
        img.alpha_composite(dot)
    img = img.convert("RGB")
    if random.random() < 0.2:
        img = img.filter(ImageFilter.GaussianBlur(random.uniform(0.3, 1.0)))
    if random.random() < 0.4:
        buf = io.BytesIO(); img.save(buf, "JPEG", quality=random.randint(40, 92)); img = Image.open(io.BytesIO(buf.getvalue())).convert("RGB")
    j = lambda: random.uniform(-0.035, 0.035) * s
    box = (pad + j(), pad + j(), pad + s + j(), pad + s + j())
    out = img.resize((W, H), Image.BILINEAR, box=box, reducing_gap=None)
    return np.asarray(out, np.uint8).transpose(2, 0, 1)


def shard(args):
    global _sprites
    seed, n = args
    random.seed(seed); np.random.seed(seed)
    _sprites = _sprites or load_sprites()
    y = np.array([0 if random.random() < 0.2 else random.randint(1, 12) for _ in range(n)])
    return np.stack([render(int(c)) for c in y]), y


def export(m, out):
    arrays = []
    for blk in m.f:
        conv, bn = blk[0], blk[1]
        s = bn.weight / torch.sqrt(bn.running_var + bn.eps)
        arrays += [(conv.weight * s[:, None, None, None]).detach().numpy(), (bn.bias - bn.running_mean * s).detach().numpy()]
    arrays += [m.fc1.weight.detach().numpy(), m.fc1.bias.detach().numpy(), m.fc2.weight.detach().numpy(), m.fc2.bias.detach().numpy()]
    with open(out, "wb") as f:
        f.write(b"CSN1")
        for a in arrays: f.write(a.astype("<f4").tobytes())


if __name__ == "__main__":
    total = int(sys.argv[1]) if len(sys.argv) > 1 else 160000
    epochs = int(sys.argv[2]) if len(sys.argv) > 2 else 14
    torch.manual_seed(1); torch.set_num_threads(4)
    with Pool(4) as p:
        parts = p.map(shard, [(i + 1, total // 40) for i in range(40)] + [(999, 4000)])
    X = torch.from_numpy(np.concatenate([a for a, _ in parts[:-1]])); Y = torch.from_numpy(np.concatenate([b for _, b in parts[:-1]])).long()
    xv = torch.from_numpy(parts[-1][0]); yv = torch.from_numpy(parts[-1][1]).long()
    prep = lambda x: x.float() / 255.0 - 0.5
    m = Net()
    opt = torch.optim.AdamW(m.parameters(), lr=1e-3, weight_decay=1e-4)
    BS = 256
    sched = torch.optim.lr_scheduler.OneCycleLR(opt, max_lr=3e-3, total_steps=epochs * ((len(Y) + BS - 1) // BS), pct_start=0.2)
    for ep in range(epochs):
        m.train(); perm = torch.randperm(len(Y))
        for i in range(0, len(perm), BS):
            idx = perm[i:i + BS]
            loss = F.cross_entropy(m(prep(X[idx])), Y[idx], label_smoothing=0.03)
            opt.zero_grad(); loss.backward(); opt.step(); sched.step()
        m.eval()
        with torch.no_grad():
            acc = (torch.cat([m(prep(xv[i:i + 1024])).argmax(1) for i in range(0, len(yv), 1024)]) == yv).float().mean()
        print(f"epoch {ep + 1}/{epochs} loss {loss.item():.3f} val {acc:.4f}", flush=True)
        torch.save(m.state_dict(), os.path.join(HERE, "data", "flat.pt"))
    export(m, os.path.join(HERE, "..", "app", "src", "main", "assets", "flat_net.bin"))

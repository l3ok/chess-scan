"""Synthetic board renders -> labelled square crops.

Each board: random colours/background, random camera (tilt/yaw/roll), pieces drawn as upright 'billboards'
(front-view sprites) standing on the projected square centres, shadows, then photo-like degradation.
Crops use the exact geometry of the app (common.py) with a little corner-placement noise.
"""
import glob, io, math, os, random, sys
import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageEnhance, ImageChops
import cairosvg
from common import *

HERE = os.path.dirname(os.path.abspath(__file__))
PIECE_DIR = os.path.join(HERE, "pieces")
CODES = ["wP", "wN", "wB", "wR", "wQ", "wK", "bP", "bN", "bB", "bR", "bQ", "bK"]   # label = index+1

THEMES = [("#EEEED2", "#769656"), ("#F0D9B5", "#B58863"), ("#DEE3E6", "#8CA2AD"), ("#FFFFFF", "#8A8A8A"),
          ("#E9E4D0", "#1F6B4D"), ("#EFEAD9", "#2F4F3A"), ("#E6C690", "#A9743F"), ("#F2E6C9", "#7A9E7E"),
          ("#EADFC8", "#6B4A2F"), ("#D9D9D9", "#5B6B7A"), ("#F5F0E1", "#3B6EA5"), ("#E8E0D0", "#8B2F2F")]


def hexrgb(h): return tuple(int(h[i:i + 2], 16) for i in (1, 3, 5))


def load_sprites():
    sets = {}
    for d in sorted(glob.glob(os.path.join(PIECE_DIR, "*"))):
        if not os.path.isdir(d): continue
        sp = {}
        for code in CODES:
            f = os.path.join(d, code + ".svg")
            if not os.path.exists(f): sp = None; break
            png = cairosvg.svg2png(url=f, output_width=160, output_height=160)
            sp[code] = Image.open(io.BytesIO(png)).convert("RGBA")
        if sp: sets[os.path.basename(d)] = sp
    return sets


def jitter(rgb, amt=18):
    return tuple(int(np.clip(v + random.uniform(-amt, amt), 0, 255)) for v in rgb)


def render_plane(theme, S=80):
    """Top-down board with a margin of 1 square, returns RGB image and S."""
    m = 1
    size = (8 + 2 * m) * S
    light, dark = jitter(hexrgb(theme[0])), jitter(hexrgb(theme[1]))
    img = Image.new("RGB", (size, size), jitter(random.choice([(235, 235, 235), (200, 170, 130), (90, 90, 95), (225, 215, 195), (60, 45, 35), (150, 160, 150)]), 25))
    d = ImageDraw.Draw(img)
    for r in range(8):
        for c in range(8):
            col = light if (r + c) % 2 == 0 else dark
            d.rectangle([(c + m) * S, (r + m) * S, (c + m + 1) * S - 1, (r + m + 1) * S - 1], fill=col)
    if random.random() < 0.5:   # coordinate-ish marks / border line
        d.rectangle([m * S - 2, m * S - 2, (8 + m) * S + 1, (8 + m) * S + 1], outline=jitter((40, 40, 40), 30), width=3)
    arr = np.asarray(img).astype(np.float32)
    arr += np.random.normal(0, random.uniform(0, 6), arr.shape)     # texture
    return Image.fromarray(np.clip(arr, 0, 255).astype(np.uint8)), S, m


def camera_corners(canvas):
    """Projected TL,TR,BR,BL of the board (plane [0,8]^2 centred) for a random camera; returns dst corners in canvas pixels."""
    tilt = math.radians(random.uniform(8, 58)); yaw = math.radians(random.uniform(-14, 14)); roll = math.radians(random.uniform(-6, 6))
    pts = np.array([[-4, -4, 0], [4, -4, 0], [4, 4, 0], [-4, 4, 0]], float)
    cx, sx = math.cos(tilt), math.sin(tilt)
    Rx = np.array([[1, 0, 0], [0, cx, -sx], [0, sx, cx]])
    cy, sy = math.cos(yaw), math.sin(yaw)
    Ry = np.array([[cy, 0, sy], [0, 1, 0], [-sy, 0, cy]])
    cz, sz = math.cos(roll), math.sin(roll)
    Rz = np.array([[cz, -sz, 0], [sz, cz, 0], [0, 0, 1]])
    D = random.uniform(11, 20)
    P = (Rz @ Rx @ Ry @ pts.T).T + np.array([0, 0, D])
    uv = P[:, :2] / P[:, 2:3]
    lo, hi = uv.min(0), uv.max(0)
    span = (hi - lo).max()
    fill = random.uniform(0.62, 0.95)
    scale = canvas * fill / span
    off = canvas / 2 - (lo + hi) / 2 * scale + np.random.uniform(-0.03, 0.03, 2) * canvas
    return uv * scale + off, roll


def tint(sprite, white):
    arr = np.asarray(sprite).astype(np.float32)
    rgb = arr[..., :3]
    if white:
        mult = np.array([random.uniform(0.93, 1.0), random.uniform(0.9, 1.0), random.uniform(0.78, 0.97)])
        rgb = rgb * mult
        rgb = rgb * random.uniform(0.85, 1.0)
    else:
        rgb = rgb * random.uniform(0.9, 1.1) + random.uniform(0, 28)
    arr[..., :3] = np.clip(rgb, 0, 255)
    return Image.fromarray(arr.astype(np.uint8), "RGBA")


def render_board(sprites, canvas=640):
    theme = random.choice(THEMES)
    plane, S, m = render_plane(theme)
    set_name = random.choice(list(sprites))
    sp = sprites[set_name]
    corners, roll = camera_corners(canvas)
    # homography from plane-image pixels (with margin) to canvas
    src_plane = [(m * S, m * S), ((8 + m) * S, m * S), ((8 + m) * S, (8 + m) * S), (m * S, (8 + m) * S)]
    Hm_px = homography(src_plane, corners)
    coeffs = np.linalg.inv(Hm_px)
    coeffs = (coeffs / coeffs[2, 2]).flatten()[:8]
    bg = Image.new("RGB", (canvas, canvas), jitter(random.choice([(235, 235, 235), (200, 170, 130), (90, 90, 95), (225, 215, 195), (60, 45, 35)]), 25))
    warped = plane.transform((canvas, canvas), Image.PERSPECTIVE, tuple(coeffs), Image.BICUBIC)
    mask = Image.new("L", plane.size, 255).transform((canvas, canvas), Image.PERSPECTIVE, tuple(coeffs), Image.BILINEAR)
    img = Image.composite(warped, bg, mask).convert("RGBA")

    Hm = board_homography(corners)
    labels = np.zeros((8, 8), int)
    density = random.uniform(0.1, 0.85)
    cells = [(r, c) for r in range(8) for c in range(8)]
    for r, c in cells:
        if random.random() < density: labels[r, c] = random.randint(1, 12)
    # sprite scale references
    k = random.uniform(0.62, 0.9)
    stretch = random.uniform(1.0, 1.7)
    order = []
    for r, c in cells:
        if labels[r, c] == 0: continue
        cx, cy = plane_to_image(Hm, c + 0.5 + random.uniform(-0.05, 0.05), r + 0.5 + random.uniform(-0.05, 0.05))
        x1, _ = plane_to_image(Hm, c + 1.0, r + 0.5); x0, _ = plane_to_image(Hm, c, r + 0.5)
        sqw = float(abs(x1 - x0))
        order.append((cy, cx, sqw, r, c))
    order.sort()
    shadow = Image.new("RGBA", img.size, (0, 0, 0, 0))
    sd = ImageDraw.Draw(shadow)
    for cy, cx, sqw, r, c in order:
        sd.ellipse([cx - sqw * 0.3, cy - sqw * 0.07 + sqw * 0.12, cx + sqw * 0.3, cy + sqw * 0.07 + sqw * 0.12], fill=(0, 0, 0, random.randint(50, 110)))
    sq0 = float(np.linalg.norm(corners[1] - corners[0]) / 8)
    shadow = shadow.filter(ImageFilter.GaussianBlur(max(1.0, sq0 * 0.05)))
    img = Image.alpha_composite(img, shadow)
    for cy, cx, sqw, r, c in order:
        code = CODES[labels[r, c] - 1]
        s = tint(sp[code], code[0] == "w")
        w_px = max(8, int(sqw * k)); h_px = max(8, int(sqw * k * stretch))
        s = s.resize((w_px, h_px), Image.LANCZOS)
        if abs(roll) > 0.01: s = s.rotate(-math.degrees(roll), resample=Image.BICUBIC, expand=True)
        by = cy + sqw * random.uniform(0.0, 0.2)   # sprite bottom sits slightly below the square centre
        img.alpha_composite(s, (int(cx - s.width / 2), int(by - s.height * 0.97)))
    img = img.convert("RGB")
    # photo degradation
    if random.random() < 0.7: img = img.filter(ImageFilter.GaussianBlur(random.uniform(0.3, 1.6)))
    img = ImageEnhance.Brightness(img).enhance(random.uniform(0.7, 1.25))
    img = ImageEnhance.Contrast(img).enhance(random.uniform(0.7, 1.25))
    img = ImageEnhance.Color(img).enhance(random.uniform(0.5, 1.2))
    arr = np.asarray(img).astype(np.float32) * np.array([random.uniform(0.95, 1.05) for _ in range(3)])
    arr += np.random.normal(0, random.uniform(0, 7), arr.shape)
    img = Image.fromarray(np.clip(arr, 0, 255).astype(np.uint8))
    if random.random() < 0.6:
        buf = io.BytesIO(); img.save(buf, "JPEG", quality=random.randint(35, 90)); img = Image.open(io.BytesIO(buf.getvalue())).convert("RGB")
    # corner placement noise (the user drags handles by hand)
    sq = np.linalg.norm(corners[1] - corners[0]) / 8
    noisy = corners + np.random.normal(0, random.uniform(0.01, 0.06) * sq, corners.shape)
    return np.asarray(img), noisy, labels, set_name


def make_shard(args):
    seed, n_boards, out = args
    random.seed(seed); np.random.seed(seed % (2 ** 32))
    sprites = load_sprites()
    X, Y = [], []
    for i in range(n_boards):
        img, corners, labels, _ = render_board(sprites)
        crops = crop_board(img, corners)
        X.append(((crops + 0.5) * 255).round().astype(np.uint8)); Y.append(labels.reshape(-1))
    np.savez_compressed(out, x=np.concatenate(X), y=np.concatenate(Y))
    return out


if __name__ == "__main__":
    from multiprocessing import Pool
    n_shards, per = int(sys.argv[1]), int(sys.argv[2])
    out_dir = os.path.join(HERE, "data", "synth"); os.makedirs(out_dir, exist_ok=True)
    base = int(sys.argv[3]) if len(sys.argv) > 3 else 0
    jobs = [(base + i + 1, per, os.path.join(out_dir, f"shard{base + i:04d}.npz")) for i in range(n_shards)]
    with Pool(4) as p:
        for o in p.imap_unordered(make_shard, jobs): print("wrote", o, flush=True)

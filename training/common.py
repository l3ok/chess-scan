"""Shared geometry for Chess Scan. MUST stay in sync with app/src/main/java/za/chessscan/vision/*.kt.

Board plane: X in [0,8] left->right, Y in [0,8] top->bottom (as the photo shows the board).
Cell (c, r) = column c, row r (0 = top). The crop for a cell covers plane region
X in [c+X0, c+X1], Y in [r+Y0, r+Y1] (extends upward so tall pieces that lean into the square above are included),
resampled to W x H with 2x2 supersampling and bilinear interpolation. Values are v/255 - 0.5, layout CHW.
"""
import numpy as np

W, H = 36, 48
X0, X1 = -0.1, 1.1
Y0, Y1 = -0.6, 1.0
SS = 2
CLASSES = 13   # 0 empty, 1..6 white P N B R Q K, 7..12 black p n b r q k


def homography(src, dst):
    """3x3 matrix mapping src[i] -> dst[i] for 4 point pairs."""
    A, b = [], []
    for (x, y), (u, v) in zip(src, dst):
        A.append([x, y, 1, 0, 0, 0, -u * x, -u * y]); b.append(u)
        A.append([0, 0, 0, x, y, 1, -v * x, -v * y]); b.append(v)
    h = np.linalg.solve(np.array(A, float), np.array(b, float))
    return np.append(h, 1.0).reshape(3, 3)


def plane_to_image(Hm, X, Y):
    d = Hm[2, 0] * X + Hm[2, 1] * Y + Hm[2, 2]
    return (Hm[0, 0] * X + Hm[0, 1] * Y + Hm[0, 2]) / d, (Hm[1, 0] * X + Hm[1, 1] * Y + Hm[1, 2]) / d


def board_homography(corners):
    """corners: TL, TR, BR, BL image points of the 8x8 playing area."""
    return homography([(0, 0), (8, 0), (8, 8), (0, 8)], corners)


_u = (np.arange(W * SS) + 0.5) / (W * SS)
_v = (np.arange(H * SS) + 0.5) / (H * SS)


def crop_cell(img, Hm, c, r):
    """img: float32/uint8 array [h, w, 3]. Returns float32 [3, H, W] in [-0.5, 0.5]."""
    X = c + X0 + _u * (X1 - X0)
    Y = r + Y0 + _v * (Y1 - Y0)
    XX, YY = np.meshgrid(X, Y)
    x, y = plane_to_image(Hm, XX, YY)
    h, w = img.shape[:2]
    x = np.clip(x - 0.5, 0, w - 1.001); y = np.clip(y - 0.5, 0, h - 1.001)
    x0 = np.floor(x).astype(int); y0 = np.floor(y).astype(int)
    fx = (x - x0)[..., None]; fy = (y - y0)[..., None]
    a = img[y0, x0].astype(np.float32); b = img[y0, x0 + 1].astype(np.float32)
    c_ = img[y0 + 1, x0].astype(np.float32); d = img[y0 + 1, x0 + 1].astype(np.float32)
    s = (a * (1 - fx) + b * fx) * (1 - fy) + (c_ * (1 - fx) + d * fx) * fy
    s = s.reshape(H, SS, W, SS, 3).mean(axis=(1, 3))     # 2x2 box average
    return (s / 255.0 - 0.5).transpose(2, 0, 1).astype(np.float32)


def crop_board(img, corners):
    Hm = board_homography(corners)
    return np.stack([crop_cell(img, Hm, c, r) for r in range(8) for c in range(8)])   # [64,3,H,W], row-major

"""Find the vinyl mat quadrilateral in the dataset photos (TL,TR,BR,BL)."""
import cv2, numpy as np

def order(pts):
    pts = np.array(pts, float)
    s = pts.sum(1); d = (pts[:, 0] - pts[:, 1])
    tl = pts[np.argmin(s)]; br = pts[np.argmax(s)]; tr = pts[np.argmax(d)]; bl = pts[np.argmin(d)]
    return np.array([tl, tr, br, bl])

def find_mat(img):
    lab = cv2.cvtColor(img, cv2.COLOR_RGB2LAB)
    hsv = cv2.cvtColor(img, cv2.COLOR_RGB2HSV)
    green = (hsv[..., 0] > 60) & (hsv[..., 0] < 100) & (hsv[..., 1] > 70)
    yellow = (lab[..., 2] > 136) & (lab[..., 0] > 150)
    mask = ((green | yellow) * 255).astype(np.uint8)
    mask = cv2.morphologyEx(mask, cv2.MORPH_CLOSE, np.ones((15, 15), np.uint8))
    mask = cv2.morphologyEx(mask, cv2.MORPH_OPEN, np.ones((9, 9), np.uint8))
    cs, _ = cv2.findContours(mask, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE)
    if not cs: return None, mask
    c = max(cs, key=cv2.contourArea)
    if cv2.contourArea(c) < 0.25 * img.shape[0] * img.shape[1]: return None, mask
    hull = cv2.convexHull(c)
    peri = cv2.arcLength(hull, True)
    for eps in np.linspace(0.01, 0.1, 40):
        ap = cv2.approxPolyDP(hull, eps * peri, True)
        if len(ap) == 4: return order(ap[:, 0, :]), mask
    return None, mask

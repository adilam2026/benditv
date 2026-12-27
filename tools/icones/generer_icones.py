import sys, numpy as np
from PIL import Image, ImageDraw, ImageFilter
SRC, OUT = sys.argv[1], sys.argv[2]
src = Image.open(SRC).convert('RGB')
BG_C, BG_E = np.array([16, 24, 60]), np.array([4, 7, 24])

def picto():
    c = np.asarray(src.crop((195, 165, 1075, 745))).astype(float)
    mx = c.max(2)
    a = np.clip((mx - 70) / 60.0, 0, 1)
    h, w = a.shape
    # Fondu sur les bords pour écarter tout reste du cadre néon.
    yy, xx = np.mgrid[0:h, 0:w]
    edge = np.minimum.reduce([xx, w - 1 - xx, yy, h - 1 - yy]) / 18.0
    a *= np.clip(edge, 0, 1)
    rgba = np.dstack([c, a * 255]).astype(np.uint8)
    return Image.fromarray(rgba, 'RGBA')

def wordmark():
    c = np.asarray(src.crop((150, 760, 1104, 1090))).astype(float)
    mx = c.max(2); a = np.clip((mx - 70) / 60.0, 0, 1)
    h, w = a.shape; yy, xx = np.mgrid[0:h, 0:w]
    a *= np.clip(np.minimum.reduce([xx, w - 1 - xx, yy, h - 1 - yy]) / 18.0, 0, 1)
    return Image.fromarray(np.dstack([c, a * 255]).astype(np.uint8), 'RGBA')

def bg(w, h):
    yy, xx = np.mgrid[0:h, 0:w]
    r = np.sqrt(((xx - w / 2) / (w / 2)) ** 2 + ((yy - h / 2) / (h / 2)) ** 2) / 1.42
    r = np.clip(r, 0, 1)[..., None]
    col = BG_C * (1 - r) + BG_E * r
    return Image.fromarray(np.dstack([col, np.full((h, w), 255)]).astype(np.uint8), 'RGBA')

P = picto(); WM = wordmark()

def place(canvas, img, width_frac, cy=0.5):
    W, H = canvas.size
    w = int(W * width_frac); h = int(img.height * w / img.width)
    im = img.resize((w, h), Image.LANCZOS)
    canvas.alpha_composite(im, ((W - w) // 2, int(H * cy - h / 2)))
    return canvas

def masked(img, shape):
    W, H = img.size; s = 4
    m = Image.new('L', (W * s, H * s), 0); d = ImageDraw.Draw(m)
    if shape == 'circle': d.ellipse((0, 0, W * s - 1, H * s - 1), fill=255)
    else: d.rounded_rectangle((0, 0, W * s - 1, H * s - 1), radius=int(W * s * 0.22), fill=255)
    m = m.resize((W, H), Image.LANCZOS)
    out = Image.new('RGBA', (W, H), (0, 0, 0, 0)); out.paste(img, (0, 0), m); return out

dens = {'mdpi': 1, 'hdpi': 1.5, 'xhdpi': 2, 'xxhdpi': 3, 'xxxhdpi': 4}
import os
for d, k in dens.items():
    adapt = int(108 * k); leg = int(48 * k)
    o = f'{OUT}/mipmap-{d}'; os.makedirs(o, exist_ok=True)
    bg(adapt, adapt).save(f'{o}/ic_benditv_background.png')
    fg = place(Image.new('RGBA', (adapt, adapt), (0, 0, 0, 0)), P, 0.62, 0.5)
    fg.save(f'{o}/ic_benditv_foreground.png')
    al = np.asarray(fg)[..., 3]
    mono = np.dstack([np.full_like(al, 255)] * 3 + [al]); Image.fromarray(mono, 'RGBA').save(f'{o}/ic_benditv_monochrome.png')
    base = place(bg(leg, leg), P, 0.80, 0.5)
    masked(base, 'rounded').save(f'{o}/ic_benditv.png')
    masked(place(bg(leg, leg), P, 0.74, 0.5), 'circle').save(f'{o}/ic_benditv_round.png')
# Écran de démarrage Android 12+ (icône masquée en cercle) : pictogramme seul.
sp = place(Image.new('RGBA', (1152, 1152), (0, 0, 0, 0)), P, 0.58, 0.5)
os.makedirs(f'{OUT}/drawable-xxxhdpi', exist_ok=True); sp.save(f'{OUT}/drawable-xxxhdpi/benditv_splash.png')
# Bannière Android TV : pictogramme à gauche, nom en toutes lettres à droite (la TV n'affiche pas le nom sous la bannière).
def banner(w, h):
    b = bg(w, h)
    ph = int(h * 0.66); pw = int(P.width * ph / P.height)
    b.alpha_composite(P.resize((pw, ph), Image.LANCZOS), (int(w * 0.04), (h - ph) // 2))
    ww = int(w * 0.44); wh = int(WM.height * ww / WM.width)
    b.alpha_composite(WM.resize((ww, wh), Image.LANCZOS), (int(w * 0.53), (h - wh) // 2))
    return b
os.makedirs(f'{OUT}/drawable-xhdpi', exist_ok=True)
banner(320, 180).convert('RGB').save(f'{OUT}/drawable-xhdpi/banner.png')
os.makedirs(f'{OUT}/store', exist_ok=True)
banner(1280, 720).convert('RGB').save(f'{OUT}/store/banniere-tv-1280x720.png')
place(bg(512, 512), P, 0.80, 0.5).convert('RGB').save(f'{OUT}/store/icone-play-512.png')

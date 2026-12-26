#!/usr/bin/env python3
"""Prépare le catalogue de démonstration des captures Google Play (voir .github/workflows/play-recette.yml).

Contenus autorisés uniquement :
- films et série en accès libre de la Blender Foundation (licence CC BY), récupérés sur Wikimedia Commons :
  images extraites des films et courts extraits vidéo ;
- logos de chaînes inventées, toutes nommées « Démo … », dessinés ici.
Rien de tout cela n'est intégré à l'application ni publié dans le dépôt : uniquement poussé sur l'émulateur.
Échec réseau : l'affiche est dessinée avec le titre seul."""
import json, os, subprocess, sys, time, urllib.parse, urllib.request
from PIL import Image, ImageDraw, ImageFilter, ImageFont

OUT = sys.argv[1] if len(sys.argv) > 1 else "out/store"
os.makedirs(OUT, exist_ok=True)
TMP = os.path.join(OUT, "_tmp"); os.makedirs(TMP, exist_ok=True)
UA = {"User-Agent": "BendiTV-CI-store-captures/1.0 (Blender open movies, CC BY)"}
API = "https://commons.wikimedia.org/w/api.php"
BOLD = "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"
REG = "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"
NIGHT, NIGHT2, RED = (8, 13, 54), (3, 5, 24), (226, 35, 44)

FILMS = {  # id : (titre affiché, recherches Commons, seconde de l'image)
    "sintel": ("Sintel", ["Sintel movie 4K webm", "Sintel Blender"], 420),
    "bbb": ("Big Buck Bunny", ["Big Buck Bunny 4K webm", "Big Buck Bunny"], 180),
    "tos": ("Tears of Steel", ["Tears of Steel Blender webm", "Tears of Steel"], 200),
    "ed": ("Elephants Dream", ["Elephants Dream webm", "Elephants Dream"], 300),
    "cosmos": ("Cosmos Laundromat", ["Cosmos Laundromat First Cycle webm", "Cosmos Laundromat"], 240),
    "spring": ("Spring", ["Spring Blender Open Movie webm", "Spring Blender Animation Studio"], 200),
    "sprite": ("Sprite Fright", ["Sprite Fright Blender Open Movie webm", "Sprite Fright"], 300),
    "charge": ("Charge", ["Charge Blender Open Movie webm", "Charge Blender Studio"], 150),
    "agent": ("Agent 327", ["Agent 327 Operation Barbershop webm", "Agent 327"], 120),
    "coffee": ("Coffee Run", ["Coffee Run Blender Open Movie webm", "Coffee Run Blender"], 60),
    "wingit": ("Wing It!", ["Wing It Blender Open Movie webm", "Wing It Blender Studio"], 100),
    "hero": ("Hero", ["Hero Blender Grease Pencil Showcase webm", "Hero Blender Open Movie"], 100),
    "caminandes": ("Caminandes", ["Caminandes Llama Drama webm", "Caminandes Llamigos webm"], 50),
}
CHANNELS = {
    "cinema": "Cinéma", "animation": "Animation", "classiques": "Classiques", "nature": "Nature",
    "voyages": "Voyages", "sciences": "Sciences", "musique": "Musique", "concerts": "Concerts",
    "kids": "Kids", "dessins": "Dessins", "sport": "Sport", "outdoor": "Outdoor", "info": "Info", "meteo": "Météo",
}
TINTS = [(30, 60, 160), (150, 30, 60), (20, 110, 120), (120, 70, 20), (80, 40, 140), (30, 120, 70), (160, 60, 30)]


def get(url, tries=7):
    for k in range(tries):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=90) as r:
                data = r.read()
            time.sleep(2.0)
            return data
        except Exception as e:
            if k == tries - 1:
                raise
            # Wikimedia limite le débit (429) : attendre nettement plus longtemps avant de réessayer.
            time.sleep((20 if "429" in str(e) else 5) * (k + 1))


def api(params):
    params = dict(params, format="json")
    return json.loads(get(API + "?" + urllib.parse.urlencode(params)))


MUST = {"sintel": "sintel", "bbb": "big buck bunny", "tos": "tears of steel", "ed": "elephants dream",
        "cosmos": "cosmos laundromat", "spring": "spring", "sprite": "sprite fright", "charge": "charge",
        "agent": "agent 327", "coffee": "coffee run", "wingit": "wing it", "hero": "hero", "caminandes": "caminandes"}


def find_video(fid, queries):
    """Vidéo Commons du film : le titre du fichier doit contenir le nom du film (pas une autre vidéo trouvée par la recherche)."""
    for rnd in range(3):
        for q in queries:
            name, vi = find_once(fid, q)
            if vi:
                return name, vi
        time.sleep(45 * (rnd + 1))
    return None, None


def find_once(fid, q):
    for q in [q]:
        try:
            d = api({"action": "query", "generator": "search", "gsrnamespace": "6", "gsrsearch": q + " filetype:video",
                     "gsrlimit": "10", "prop": "videoinfo", "viprop": "url|size|derivatives|mime", "viurlwidth": "1280"})
        except Exception as e:
            print(f"  recherche « {q} » : {e}"); continue
        pages = sorted((d.get("query") or {}).get("pages", {}).values(), key=lambda p: p.get("index", 99))
        for p in pages:
            vi = (p.get("videoinfo") or [None])[0]
            norm = p.get("title", "").lower().replace("_", " ")
            if vi and vi.get("width", 0) >= 1000 and MUST[fid] in norm and "making of" not in norm and "trailer" not in norm:
                print(f"  {q} -> {p['title']}")
                return p["title"], vi
    return None, None


def font(path, size):
    try:
        return ImageFont.truetype(path, size)
    except Exception:
        return ImageFont.load_default()


def frame_at(vi, sec, dst):
    """Image du film à la seconde voulue, extraite du flux vidéo par ffmpeg (jamais une vignette tierce)."""
    derivs = sorted(vi.get("derivatives") or [], key=lambda x: x.get("height", 0))
    pick = next((x for x in derivs if 480 <= x.get("height", 0) <= 1080), derivs[-1] if derivs else None)
    for src in ([pick["src"]] if pick else []) + [vi.get("url", "")]:
        if not src:
            continue
        for k in range(3):
            subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-user_agent", UA["User-Agent"], "-ss", str(sec), "-i", src,
                            "-frames:v", "1", "-vf", "format=yuvj420p", "-q:v", "2", dst], check=False, timeout=180)
            if os.path.exists(dst) and os.path.getsize(dst) > 8000:
                return True
            time.sleep(10 * (k + 1))
    return False


def poster(fid, title, frame):
    W, H = 600, 900
    if frame and os.path.exists(frame):
        im = Image.open(frame).convert("RGB")
        s = max(W / im.width, H / im.height)
        im = im.resize((int(im.width * s) + 1, int(im.height * s) + 1), Image.LANCZOS)
        x = (im.width - W) // 2
        im = im.crop((x, 0, x + W, H))
    else:
        im = Image.new("RGB", (W, H), NIGHT)
    grad = Image.new("L", (1, H))
    for y in range(H):
        grad.putpixel((0, y), int(max(0, (y - H * 0.45) / (H * 0.55)) * 235))
    shade = Image.new("RGB", (W, H), NIGHT2)
    im = Image.composite(shade, im, grad.resize((W, H)))
    d = ImageDraw.Draw(im)
    f = font(BOLD, 64 if len(title) < 12 else 50)
    words, lines, cur = title.split(), [], ""
    for w in words:
        if d.textlength((cur + " " + w).strip(), font=f) > W - 70:
            lines.append(cur); cur = w
        else:
            cur = (cur + " " + w).strip()
    lines.append(cur)
    y = H - 120 - 70 * (len(lines) - 1)
    d.rectangle((36, y - 26, 96, y - 20), fill=RED)
    for ln in lines:
        d.text((36, y), ln, font=f, fill=(255, 255, 255)); y += 70
    d.text((36, H - 46), "Blender Foundation · CC BY", font=font(REG, 22), fill=(200, 205, 230))
    im.save(os.path.join(OUT, f"poster-{fid}.jpg"), quality=90)


def clip(vi, name, start, length=120):
    derivs = sorted(vi.get("derivatives") or [], key=lambda x: x.get("height", 0))
    pick = next((x for x in derivs if 400 <= x.get("height", 0) <= 720), derivs[-1] if derivs else None)
    src = pick["src"] if pick else vi["url"]
    raw = os.path.join(TMP, name + ".src")
    try:
        open(raw, "wb").write(get(src))
    except Exception as e:
        print(f"  vidéo {name} : {e}"); return
    subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-ss", str(start), "-i", raw, "-t", str(length),
                    "-vf", "scale=-2:720", "-c:v", "libx264", "-preset", "veryfast", "-crf", "26", "-pix_fmt", "yuv420p",
                    "-c:a", "aac", "-b:a", "96k", os.path.join(OUT, name)], check=False)
    print(f"OK {name} ({os.path.getsize(os.path.join(OUT, name)) if os.path.exists(os.path.join(OUT, name)) else 0} octets)")


def logo(cid, word, k):
    S = 256
    im = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    base = Image.new("RGB", (S, S))
    c1, c2 = TINTS[k % len(TINTS)], NIGHT
    for y in range(S):
        t = y / S
        ImageDraw.Draw(base).line([(0, y), (S, y)], fill=tuple(int(c1[i] * (1 - t) + c2[i] * t) for i in range(3)))
    mask = Image.new("L", (S, S), 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, S - 1, S - 1), radius=48, fill=255)
    im.paste(base, (0, 0), mask)
    d = ImageDraw.Draw(im)
    d.text((S / 2, 78), "DÉMO", font=font(BOLD, 34), fill=(255, 255, 255, 170), anchor="mm")
    f = font(BOLD, 52 if len(word) <= 7 else 42)
    d.text((S / 2, 150), word, font=f, fill=(255, 255, 255), anchor="mm")
    d.rounded_rectangle((S / 2 - 30, 196, S / 2 + 30, 204), radius=4, fill=RED)
    im.save(os.path.join(OUT, f"logo-{cid}.png"))


credits = []
videos = {}
drawn = []
for fid, (title, queries, sec) in FILMS.items():
    name, vi = find_video(fid, queries)
    frame = None
    if vi:
        frame = os.path.join(TMP, fid + ".jpg")
        if not frame_at(vi, sec, frame):
            frame = None
        credits.append(f"{title}\t{name}\t{vi.get('descriptionurl', '')}")
        videos[fid] = vi
    poster(fid, title, frame)
    if fid == "sintel" and frame:
        im = Image.open(frame).convert("RGB")
        im.resize((1280, int(1280 * im.height / im.width)), Image.LANCZOS).save(os.path.join(OUT, "backdrop-sintel.jpg"), quality=90)
    print(f"{'OK' if frame else 'DESSINÉE'} affiche {fid}")
    if not frame:
        drawn.append(fid)

if "bbb" in videos:
    clip(videos["bbb"], "demo-a.mp4", 60)
if "sintel" in videos:
    clip(videos["sintel"], "demo-b.mp4", 300)
elif "spring" in videos:
    clip(videos["spring"], "demo-b.mp4", 60)
for k, (cid, word) in enumerate(CHANNELS.items()):
    logo(cid, word, k)
# Playlist de démonstration pour l'examen Google (films libres Blender, CC BY, hébergés par Wikimedia Commons).
m3u = ["#EXTM3U"]
for fid, vi in videos.items():
    derivs = sorted(vi.get("derivatives") or [], key=lambda x: x.get("height", 0))
    pick = next((x for x in derivs if 480 <= x.get("height", 0) <= 720), derivs[-1] if derivs else None)
    src = pick["src"] if pick else vi["url"]
    m3u.append(f'#EXTINF:-1 tvg-logo="{vi.get("thumburl", "")}" group-title="Films libres Blender (CC BY)",{FILMS[fid][0]}')
    m3u.append(src)
with open(os.path.join(OUT, "..", "demo.m3u"), "w") as c:
    c.write("\n".join(m3u) + "\n")
with open(os.path.join(OUT, "..", "affiches-dessinees.txt"), "w") as c:
    c.write("\n".join(drawn) + ("\n" if drawn else ""))
with open(os.path.join(OUT, "credits.txt"), "w") as c:
    c.write("\n".join(credits) + "\n")
subprocess.run(["rm", "-rf", TMP])
print("\n".join(sorted(os.listdir(OUT))))

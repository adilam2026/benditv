#!/usr/bin/env python3
"""Télécharge quelques vraies affiches de films anciens (domaine public aux États-Unis) et de vraies
photos horizontales depuis Wikimedia Commons, uniquement pour les captures de test.
Rien n'est publié ni intégré à l'application. Échec réseau : le test retombe sur des affiches dessinées."""
import json, os, sys, urllib.parse, urllib.request

OUT = sys.argv[1] if len(sys.argv) > 1 else "out/real"
os.makedirs(OUT, exist_ok=True)
UA = {"User-Agent": "BendiTV-CI-captures/1.0 (test screenshots)"}
API = "https://commons.wikimedia.org/w/api.php"

POSTERS = {  # vraies affiches verticales
    "poster-metropolis.jpg": "Metropolis 1927 film poster",
    "poster-nosferatu.jpg": "Nosferatu 1922 poster",
    "poster-general.jpg": "The General 1926 Buster Keaton poster",
    "poster-sherlock.jpg": "Sherlock Jr 1924 poster",
}
BACKDROPS = {  # vraies images horizontales
    "backdrop-nosferatu.jpg": "Nosferatu 1922 film still",
    "backdrop-general.jpg": "The General 1926 locomotive film still",
    "backdrop-desert.jpg": "Sahara desert dunes Morocco panorama",
}

def get(url):
    with urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=30) as r:
        return r.read()

def search(q, width):
    params = {"action": "query", "format": "json", "generator": "search", "gsrnamespace": "6",
              "gsrsearch": q + " filetype:bitmap", "gsrlimit": "12", "prop": "imageinfo",
              "iiprop": "url|size|mime", "iiurlwidth": str(width)}
    data = json.loads(get(API + "?" + urllib.parse.urlencode(params)))
    pages = sorted((data.get("query") or {}).get("pages", {}).values(), key=lambda p: p.get("index", 99))
    return [(p["title"], p["imageinfo"][0]) for p in pages if p.get("imageinfo")]

def fetch(name, q, portrait):
    try:
        for title, info in search(q, 500 if portrait else 1280):
            w, h = info.get("width", 0), info.get("height", 0)
            if info.get("mime") not in ("image/jpeg", "image/png") or not w or not h:
                continue
            if portrait and not (h > w * 1.25):
                continue
            if not portrait and not (w > h * 1.45):
                continue
            data = get(info.get("thumburl") or info["url"])
            if len(data) < 5000:
                continue
            open(os.path.join(OUT, name), "wb").write(data)
            with open(os.path.join(OUT, "credits.txt"), "a") as c:
                c.write(f"{name}\t{title}\t{info.get('descriptionurl','')}\n")
            print(f"OK {name} <- {title} ({w}x{h})")
            return
        print(f"ABSENT {name} : aucune image adaptée pour « {q} »")
    except Exception as e:
        print(f"ABSENT {name} : {e}")

for n, q in POSTERS.items():
    fetch(n, q, True)
for n, q in BACKDROPS.items():
    fetch(n, q, False)

#!/usr/bin/env python3
"""Télécharge quelques vraies affiches de films anciens (domaine public aux États-Unis) et de vraies
photos horizontales depuis Wikimedia Commons, uniquement pour les captures de test.
Rien n'est publié ni intégré à l'application. Échec réseau : le test retombe sur des affiches dessinées."""
import json, os, sys, urllib.parse, urllib.request

OUT = sys.argv[1] if len(sys.argv) > 1 else "out/real"
os.makedirs(OUT, exist_ok=True)
UA = {"User-Agent": "BendiTV-CI-captures/1.0 (test screenshots)"}
API = "https://commons.wikimedia.org/w/api.php"

POSTERS = {  # vraies affiches verticales (plusieurs recherches possibles, la première qui donne une image gagne)
    "poster-metropolis.jpg": ["Metropolis 1927 film poster", "Metropolis poster Schulz-Neudamm", "Metropolis German poster"],
    "poster-nosferatu.jpg": ["Nosferatu Plakat", "Nosferatu 1922 poster", "Nosferatu film poster"],
    "poster-general.jpg": ["The General 1926 Buster Keaton poster", "The General 1926 poster", "Buster Keaton General poster"],
    "poster-sherlock.jpg": ["Sherlock Jr 1924 poster", "Sherlock Jr. poster", "Buster Keaton Sherlock poster"],
}
BACKDROPS = {  # vraies images horizontales (photos de paysage, libres de droits sur Commons)
    "backdrop-nosferatu.jpg": ["Erg Chebbi dunes", "Sahara dunes Merzouga", "sand dunes panorama"],
    "backdrop-general.jpg": ["steam locomotive train panorama", "steam train viaduct", "railway viaduct panorama"],
    "backdrop-desert.jpg": ["Chefchaouen panorama", "Chefchaouwen panorama"],
}

def get(url):
    import time
    for attempt in range(4):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=30) as r:
                data = r.read()
            time.sleep(1.5)  # rester poli avec Wikimedia
            return data
        except Exception as e:
            if attempt == 3:
                raise
            time.sleep(5 * (attempt + 1))

def search(q, width):
    params = {"action": "query", "format": "json", "generator": "search", "gsrnamespace": "6",
              "gsrsearch": q + " filetype:bitmap", "gsrlimit": "25", "prop": "imageinfo",
              "iiprop": "url|size|mime", "iiurlwidth": str(width)}
    data = json.loads(get(API + "?" + urllib.parse.urlencode(params)))
    pages = sorted((data.get("query") or {}).get("pages", {}).values(), key=lambda p: p.get("index", 99))
    return [(p["title"], p["imageinfo"][0]) for p in pages if p.get("imageinfo")]

def fetch(name, queries, portrait):
    for q in queries:
        if fetch_one(name, q, portrait):
            return
    print(f"ABSENT {name} : aucune image adaptée")

def fetch_one(name, q, portrait):
    try:
        found = search(q, 500 if portrait else 1280)
        print(f"  recherche « {q} » : {len(found)} résultats")
        for title, info in found:
            w, h = info.get("width", 0), info.get("height", 0)
            if info.get("mime") not in ("image/jpeg", "image/png") or not w or not h:
                continue
            if portrait and not (h > w * 1.2):
                continue
            if not portrait and not (w > h * 1.3):
                continue
            try:
                data = get(info.get("thumburl") or info["url"])
            except Exception as e:
                print(f"  {title} : {e}")
                continue
            if len(data) < 5000:
                continue
            open(os.path.join(OUT, name), "wb").write(data)
            with open(os.path.join(OUT, "credits.txt"), "a") as c:
                c.write(f"{name}\t{title}\t{info.get('descriptionurl','')}\n")
            print(f"OK {name} <- {title} ({w}x{h})")
            return True
    except Exception as e:
        print(f"  recherche « {q} » : {e}")
    return False

for n, q in POSTERS.items():
    fetch(n, q, True)
for n, q in BACKDROPS.items():
    fetch(n, q, False)

#!/usr/bin/env python3
"""Génère une playlist M3U de N chaînes fictives (10 000 par défaut) pour tester
l'import, la recherche et le défilement. Les liens ne pointent vers aucun flux réel.

    python3 tools/generer_playlist_test.py 10000 > tools/out/10000.m3u
    python3 -m http.server 8000 --directory tools/out
    # puis, dans ZapTV : URL = http://<IP-du-PC>:8000/10000.m3u
"""
import sys

n = int(sys.argv[1]) if len(sys.argv) > 1 else 10000
groupes = ["Généralistes", "Info", "Sport", "Cinéma", "Jeunesse", "Musique", "Documentaires", "Régions"]
print("#EXTM3U")
for i in range(1, n + 1):
    g = groupes[i % len(groupes)] + f" {i % 25 + 1}"
    print(f'#EXTINF:-1 tvg-id="fictive{i}" group-title="{g}",Chaîne fictive n°{i} – é à ç')
    print(f"http://192.0.2.1/fictif/{i}.ts")

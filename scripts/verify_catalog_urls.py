#!/usr/bin/env python3
"""Comprueba que cada descarga del catálogo existe y mide lo que dice.

    python3 scripts/verify_catalog_urls.py [paquete ...]

Pide un solo byte de cada archivo y compara el total con el `size` del
catálogo. Los `gzip: true` guardan el tamaño descomprimido: ahí solo se
comprueba que el archivo responde. Sale con 1 si algo falla.
"""
import json
import sys
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

CATALOG = Path(__file__).parent.parent / "app/src/main/assets/langpack_catalog.json"


def check(item):
    pack, url, size, gzipped = item
    try:
        request = urllib.request.Request(url, headers={"Range": "bytes=0-0"})
        with urllib.request.urlopen(request, timeout=60) as r:
            total = int(r.headers.get("Content-Range", "/-1").split("/")[-1])
            if r.status != 206:
                return f"{pack}: responde {r.status} en vez de 206: {url}"
            if not gzipped and total != size:
                return f"{pack}: mide {total}, el catálogo dice {size}: {url}"
    except Exception as e:  # noqa: BLE001 - cualquier fallo es un resultado
        return f"{pack}: {e}: {url}"
    return None


wanted = set(sys.argv[1:])
items = []
for pack, entry in json.loads(CATALOG.read_text())["packs"].items():
    if wanted and pack not in wanted:
        continue
    for f in entry.get("files") or [entry]:
        if f.get("url"):
            items.append((pack, f["url"], f.get("size"), bool(f.get("gzip"))))
with ThreadPoolExecutor(6) as pool:
    failures = [r for r in pool.map(check, items) if r]
print(*failures, f"{len(items) - len(failures)} de {len(items)} descargas correctas", sep="\n")
sys.exit(bool(failures))

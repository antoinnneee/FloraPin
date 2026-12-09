#!/usr/bin/env python3
"""Génère l'index géographique hors ligne `app/src/main/assets/places-offline.bin.gz`.

Sources (licence CC BY 4.0 — https://www.geonames.org/) :
  - `FR.zip` : toutes les communes françaises, hameaux/lieux-dits (`PPL*`) et
    repères naturels majeurs (forêts/bois `FRST`, cols `PASS`, sommets `MT`/`PK`).
  - `cities1000.zip` : localités >= 1 000 hab. pour les pays couverts par les
    badges FloraPin (BE, CH, ES, GB, IE, IT, JP) et les outre-mer français.
  - `cities5000.zip` : villes >= 5 000 hab. pour le reste du monde.

Format binaire `FPL1` (compressé gzip) :
  - Magic 4 octets : `b"FPL1"`
  - `uint32` big-endian : nombre d'entrées N
  - N enregistrements triés par cellule spatiale 0,25° × 0,25° :
      `int32` latE4 (round(lat * 10_000))
      `int32` lonE4 (round(lon * 10_000))
      `uint8` kind (0=naturel, 1=lieu-dit/hameau, 2=commune/bourg, 3=ville)
      `uint8` nameLen (1..255)
      `bytes` nom UTF-8

Usage :
  python tools/build_offline_places.py [--cache-dir <dossier>]
"""

from __future__ import annotations

import argparse
import gzip
import math
import os
import re
import struct
import unicodedata
import urllib.request
import zipfile
from pathlib import Path

GEONAMES_BASE = "https://download.geonames.org/export/dump/"
SOURCES = ("FR.zip", "cities1000.zip", "cities5000.zip")

# Pays couverts en détail (>= 1 000 hab.) en plus de la France métropolitaine.
DETAILED_COUNTRIES = {
    "BE", "CH", "ES", "GB", "IE", "IT", "JP",
    # Outre-mer français et micro-États voisins
    "GP", "MQ", "GF", "RE", "YT", "NC", "PF", "PM", "WF", "BL", "MF",
    "AD", "LU", "MC",
}

KIND_NATURAL = 0
KIND_LOCALITY = 1
KIND_COMMUNE = 2
KIND_CITY = 3

FR_POPULATED_CODES = {
    "PPL", "PPLA", "PPLA2", "PPLA3", "PPLA4", "PPLA5", "PPLC", "PPLL", "PPLX",
}
FR_CITY_CODES = {"PPLC", "PPLA", "PPLA2", "PPLA3"}
FR_NATURAL_CODES = {"FRST", "PASS", "MT", "PK"}

NOISY_LOCALITY_RE = re.compile(
    r"(?:arrondissement|zone\s+industrielle|zone\s+d['’]activit|z\.?i\.?\b|z\.?a\.?c\.?\b|quartier\s+administratif|^(?:paris|lyon|marseille)\s+\d{2}\b)",
    re.IGNORECASE,
)


def normalize_key(text: str) -> str:
    decomposed = unicodedata.normalize("NFKD", text)
    ascii_only = "".join(ch for ch in decomposed if not unicodedata.combining(ch))
    return re.sub(r"[^a-z0-9]+", " ", ascii_only.lower()).strip()


def clean_name(raw: str) -> str:
    name = raw.strip()
    # Retire d'éventuels préfixes administratifs GeoNames.
    for prefix in ("Commune de ", "Commune d'", "Commune du ", "Commune des "):
        if name.startswith(prefix) and len(name) > len(prefix) + 1:
            name = name[len(prefix):].strip()
    return name


def ensure_downloads(cache_dir: Path) -> None:
    cache_dir.mkdir(parents=True, exist_ok=True)
    for filename in SOURCES:
        target = cache_dir / filename
        if not target.is_file():
            print(f"Téléchargement de {filename}...")
            urllib.request.urlretrieve(GEONAMES_BASE + filename, target)


def cell_sort_key(item: tuple[int, int, int, str]) -> tuple[int, int, int, int]:
    lat_e4, lon_e4, kind, _ = item
    cell_lat = math.floor((lat_e4 / 10_000.0 + 90.0) * 4.0)
    cell_lon = math.floor((lon_e4 / 10_000.0 + 180.0) * 4.0)
    return (cell_lat * 1440 + cell_lon, -kind, lat_e4, lon_e4)


def build_index(cache_dir: Path, output_path: Path) -> dict[str, int]:
    # Clé de dédoublonnage : (nom normalisé, cellule ~1 km) -> (latE4, lonE4, kind, name)
    places: dict[tuple[str, int, int], tuple[int, int, int, str]] = {}

    def put(lat: float, lon: float, kind: int, raw_name: str) -> None:
        name = clean_name(raw_name)
        if not name:
            return
        if len(name.encode("utf-8")) > 250:
            return
        norm = normalize_key(name)
        if not norm:
            return
        lat_e4 = round(lat * 10_000)
        lon_e4 = round(lon * 10_000)
        key = (norm, lat_e4 // 100, lon_e4 // 100)
        prev = places.get(key)
        if prev is None or kind > prev[2]:
            places[key] = (lat_e4, lon_e4, kind, name)

    # 1. France : recensement des communes (ADM4), lieux-dits/hameaux (P) et repères naturels (T/V)
    fr_adm4: dict[str, tuple[float, float, str]] = {}
    with zipfile.ZipFile(cache_dir / "FR.zip") as zf:
        with zf.open("FR.txt") as f:
            for raw_line in f:
                p = raw_line.decode("utf-8").split("\t")
                if p[6] == "A" and p[7] == "ADM4" and p[13]:
                    fr_adm4[p[13]] = (float(p[4]), float(p[5]), clean_name(p[1]))

        seen_adm4: set[str] = set()
        with zf.open("FR.txt") as f:
            for raw_line in f:
                p = raw_line.decode("utf-8").split("\t")
                fclass, fcode = p[6], p[7]
                lat, lon = float(p[4]), float(p[5])
                name = clean_name(p[1])
                if not name:
                    continue

                if fclass == "P" and fcode in FR_POPULATED_CODES:
                    if NOISY_LOCALITY_RE.search(name):
                        continue
                    pop = int(p[14] or 0)
                    admin4 = p[13]
                    is_section = fcode in ("PPLX", "PPLL")
                    is_city = not is_section and (pop >= 15_000 or fcode in FR_CITY_CODES)
                    adm4_entry = fr_adm4.get(admin4)
                    matches_adm4 = (
                        not is_section
                        and adm4_entry is not None
                        and normalize_key(name) == normalize_key(adm4_entry[2])
                    )
                    is_commune = (
                        not is_section
                        and (
                            is_city
                            or pop > 0
                            or fcode in ("PPLA4", "PPLA5")
                            or matches_adm4
                        )
                    )
                    if matches_adm4:
                        seen_adm4.add(admin4)
                    kind = KIND_CITY if is_city else (KIND_COMMUNE if is_commune else KIND_LOCALITY)
                    put(lat, lon, kind, name)
                elif fclass in ("T", "V") and fcode in FR_NATURAL_CODES:
                    put(lat, lon, KIND_NATURAL, name)

    # Communes françaises ADM4 éventuellement absentes de la classe P
    for code, (lat, lon, name) in fr_adm4.items():
        if code not in seen_adm4:
            put(lat, lon, KIND_COMMUNE, name)

    # 2. Pays détaillés (>= 1 000 hab.)
    with zipfile.ZipFile(cache_dir / "cities1000.zip") as zf:
        with zf.open("cities1000.txt") as f:
            for raw_line in f:
                p = raw_line.decode("utf-8").split("\t")
                cc = p[8]
                if cc not in DETAILED_COUNTRIES:
                    continue
                pop = int(p[14] or 0)
                fcode = p[7]
                kind = KIND_CITY if (pop >= 15_000 or fcode in ("PPLC", "PPLA", "PPLA2")) else KIND_COMMUNE
                put(float(p[4]), float(p[5]), kind, p[1])

    # 3. Reste du monde (>= 5 000 hab.)
    with zipfile.ZipFile(cache_dir / "cities5000.zip") as zf:
        with zf.open("cities5000.txt") as f:
            for raw_line in f:
                p = raw_line.decode("utf-8").split("\t")
                cc = p[8]
                if cc == "FR" or cc in DETAILED_COUNTRIES:
                    continue
                pop = int(p[14] or 0)
                fcode = p[7]
                kind = KIND_CITY if (pop >= 15_000 or fcode in ("PPLC", "PPLA", "PPLA2")) else KIND_COMMUNE
                put(float(p[4]), float(p[5]), kind, p[1])

    items = sorted(places.values(), key=cell_sort_key)

    payload = bytearray()
    payload += b"FPL1" + struct.pack(">I", len(items))
    for lat_e4, lon_e4, kind, name in items:
        encoded = name.encode("utf-8")
        payload += struct.pack(">iiBB", lat_e4, lon_e4, kind, len(encoded)) + encoded

    output_path.parent.mkdir(parents=True, exist_ok=True)
    compressed = gzip.compress(bytes(payload), compresslevel=9, mtime=0)
    output_path.write_bytes(compressed)

    counts = {
        "total": len(items),
        "natural": sum(1 for it in items if it[2] == KIND_NATURAL),
        "locality": sum(1 for it in items if it[2] == KIND_LOCALITY),
        "commune": sum(1 for it in items if it[2] == KIND_COMMUNE),
        "city": sum(1 for it in items if it[2] == KIND_CITY),
        "raw_bytes": len(payload),
        "gz_bytes": len(compressed),
    }
    return counts


def main() -> None:
    repo_root = Path(__file__).resolve().parent.parent
    parser = argparse.ArgumentParser(description="Construit l'index hors ligne FloraPin.")
    parser.add_argument(
        "--cache-dir",
        type=Path,
        default=repo_root / "tmp" / "geonames-cache",
        help="Dossier de cache des archives GeoNames téléchargées.",
    )
    parser.add_argument(
        "--output",
        type=Path,
        default=repo_root / "app" / "src" / "main" / "assets" / "places-offline.bin.gz",
        help="Chemin de sortie de l'asset binaire compressé.",
    )
    args = parser.parse_args()

    ensure_downloads(args.cache_dir)
    stats = build_index(args.cache_dir, args.output)
    print(
        f"Index écrit : {args.output}\n"
        f"  Total    : {stats['total']} lieux "
        f"(villes={stats['city']}, communes={stats['commune']}, "
        f"lieux-dits={stats['locality']}, sites naturels={stats['natural']})\n"
        f"  Taille   : {stats['raw_bytes'] / 1024:.1f} Ko brut → {stats['gz_bytes'] / 1024:.1f} Ko gzip"
    )


if __name__ == "__main__":
    main()

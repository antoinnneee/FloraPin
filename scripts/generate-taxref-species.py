#!/usr/bin/env python3
"""Génère le catalogue compact d'espèces végétales pour FloraPin à partir de TAXREF.

Source officielle : TAXREF v18.0 (PatriNat / OFB-CNRS-MNHN-IRD), Licence Ouverte 2.0.
Téléchargement : https://geonature.fr/data/inpn/taxonomie/TAXREF_v18_2025.zip

Usage :
    python scripts/generate-taxref-species.py <chemin/vers/TAXREF_v18_2025.zip> [sortie.tsv.gz]

Format de sortie (UTF-8, sans dépendance externe ; gzip auto si suffixe `.gz`) :
  Ligne 1 : `#TAXREF-PLANTS v18`
  Ligne 2 : `#f\t<Famille0>\t<Famille1>\t...`
  Lignes suivantes : `<scientific_name>\t<common_name>\t<family_idx>\t<alias1|alias2|...>\t<emoji>`
"""

from __future__ import annotations

import csv
import gzip
import io
import pathlib
import re
import sys
import zipfile

csv.field_size_limit(10_000_000)

REPO_ROOT = pathlib.Path(__file__).resolve().parent.parent
DEFAULT_OUT = REPO_ROOT / "app" / "src" / "main" / "assets" / "taxref-plants-v18.tsv"
SEED_SQL = REPO_ROOT / "backend" / "db" / "seed-species.sql"


def clean_field(value: str) -> str:
    """Nettoie les tabulations/retours à la ligne éventuels."""
    return " ".join(value.replace("\t", " ").replace("\r", " ").replace("\n", " ").split())


def split_vernacular(raw: str) -> list[str]:
    """Découpe une liste de noms vernaculaires séparés par des virgules."""
    return [clean_field(part) for part in raw.split(",") if clean_field(part)]


def load_seed_emojis() -> dict[str, str]:
    """Récupère les emojis du seed historique si le fichier existe encore."""
    if not SEED_SQL.exists():
        return {}
    pattern = re.compile(r"^\s*\('([^']+)',\s*'[^']*',\s*'[^']*',\s*'([^']*)'\)", re.MULTILINE)
    text = SEED_SQL.read_text(encoding="utf-8")
    return {m.group(1): m.group(2) for m in pattern.finditer(text) if m.group(2)}


def generate(zip_path: pathlib.Path, out_path: pathlib.Path) -> None:
    species: dict[str, tuple[str, str, str]] = {}  # cd_ref -> (sci, family, nom_vern_col)
    vern_fr: dict[str, list[str]] = {}
    vern_other: dict[str, list[str]] = {}

    with zipfile.ZipFile(zip_path) as zf:
        with zf.open("TAXREFv18.txt") as raw:
            reader = csv.DictReader(io.TextIOWrapper(raw, encoding="utf-8", newline=""), delimiter="\t")
            for row in reader:
                if row["REGNE"] != "Plantae":
                    continue
                if row["CD_NOM"] != row["CD_REF"]:
                    continue
                if row["RANG"] != "ES":
                    continue
                sci = clean_field(row["LB_NOM"])
                if not sci:
                    continue
                fam = clean_field(row["FAMILLE"])
                nom_vern = row.get("NOM_VERN") or ""
                species[row["CD_REF"]] = (sci, fam, nom_vern)

        with zf.open("TAXVERNv18.txt") as raw:
            reader = csv.DictReader(io.TextIOWrapper(raw, encoding="utf-8", newline=""), delimiter="\t")
            for row in reader:
                cd_nom = row.get("CD_NOM") or ""
                if cd_nom not in species:
                    continue
                label = row.get("LB_VERN") or ""
                if not label:
                    continue
                lang = (row.get("LANGUE") or "").lower()
                if lang.startswith("fr"):
                    vern_fr.setdefault(cd_nom, []).append(label)
                else:
                    vern_other.setdefault(cd_nom, []).append(label)

    # Normalise chaque espèce : nom commun FR prioritaire, puis tous alias dédupliqués.
    rows: list[tuple[str, str, str, list[str], str]] = []
    emojis = load_seed_emojis()
    for cd_ref, (sci, fam, vcol) in sorted(species.items(), key=lambda kv: kv[1][0]):
        names: list[str] = []
        seen: set[str] = set()
        for raw_list in (vern_fr.get(cd_ref, []), [vcol] if vcol else [], vern_other.get(cd_ref, [])):
            for raw_entry in raw_list:
                for part in split_vernacular(raw_entry):
                    norm = part.replace("|", "/").casefold()
                    if norm and norm not in seen:
                        seen.add(norm)
                        names.append(part.replace("|", "/"))
        common = names[0] if names else ""
        aliases = names[1:]
        rows.append((sci, common, fam, aliases, emojis.get(sci, "")))

    families = sorted({r[2] for r in rows})
    fam_index = {fam: i for i, fam in enumerate(families)}

    buf = io.StringIO()
    buf.write("#TAXREF-PLANTS v18 (PatriNat / MNHN, Licence Ouverte 2.0)\n")
    buf.write("#f\t" + "\t".join(families) + "\n")
    for sci, common, fam, aliases, emoji in rows:
        alias_str = "|".join(aliases)
        buf.write(f"{sci}\t{common}\t{fam_index[fam]}\t{alias_str}\t{emoji}\n")

    raw_bytes = buf.getvalue().encode("utf-8")
    out_path.parent.mkdir(parents=True, exist_ok=True)
    if out_path.suffix == ".gz":
        out_path.write_bytes(gzip.compress(raw_bytes, compresslevel=9, mtime=0))
    else:
        out_path.write_bytes(raw_bytes)

    print(f"Espèces écrites : {len(rows):,}")
    print(f"Familles uniques : {len(families):,}")
    print(f"Espèces avec nom commun : {sum(1 for r in rows if r[1]):,}")
    print(f"Alias locaux/régionaux : {sum(len(r[3]) for r in rows):,}")
    print(f"Emojis repris du seed : {sum(1 for r in rows if r[4]):,}")
    print(f"Taille brute : {len(raw_bytes) / 1024 / 1024:.2f} Mo")
    print(f"Taille écrite : {out_path.stat().st_size / 1024 / 1024:.2f} Mo ({out_path.stat().st_size:,} octets)")
    print(f"Sortie : {out_path}")


if __name__ == "__main__":
    if len(sys.argv) < 2:
        print(__doc__)
        sys.exit(1)
    src = pathlib.Path(sys.argv[1])
    dst = pathlib.Path(sys.argv[2]) if len(sys.argv) >= 3 else DEFAULT_OUT
    generate(src, dst)

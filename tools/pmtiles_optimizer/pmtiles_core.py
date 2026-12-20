#!/usr/bin/env python3
"""Moteur pur Python (stdlib) d'analyse, simulation et ré-encodage PMTiles v3 / MVT.

Permet :
- de simuler instantanément la taille finale selon une zone géographique et
  des réglages d'optimisation (sans fichier .pmtiles préalable) ;
- d'inspecter un vrai fichier .pmtiles v3 local (répartition par zoom/couche) ;
- de ré-encoder et alléger un vrai .pmtiles v3 (élagage des langues name:*,
  nettoyage des tags inutilisés, coupure de zoom max, buildings >= min_zoom,
  quantification extent 4096 -> 2048/1024, filtrage micro-bâtiments,
  recompression gzip-9 / brotli / zstd et déduplication PMTiles v3).
"""

from __future__ import annotations

import collections
import dataclasses
import gzip
import hashlib
import json
import math
import os
import struct
import threading
import zlib
from typing import Callable, Dict, Iterable, List, Optional, Sequence, Set, Tuple

try:
    import brotli as _brotli  # type: ignore
except Exception:
    _brotli = None

try:
    import zstandard as _zstd  # type: ignore
except Exception:
    _zstd = None


# ---------------------------------------------------------------------------
# Constantes PMTiles v3
# ---------------------------------------------------------------------------
PMTILES_MAGIC = b"PMTiles"
PMTILES_VERSION = 3
PMTILES_HEADER_SIZE = 127

COMP_UNKNOWN = 0
COMP_NONE = 1
COMP_GZIP = 2
COMP_BROTLI = 3
COMP_ZSTD = 4

TILE_MVT = 1

# Présets géographiques calibrés sur des archives OpenMapTiles / OpenFreeMap z0-z14
# (en Mo pour une archive complète standard avec bâtiments, toutes langues, gzip-6).
REGION_PRESETS: Dict[str, Dict[str, object]] = {
    "france": {
        "label": "France métropolitaine",
        "base_mb": 4050.0,
        "offline_20km_mb": 14.0,
        "layers": {
            "buildings": 0.56,
            "transportation": 0.16,
            "nature_water": 0.12,
            "labels_lang": 0.09,
            "poi_addresses": 0.07,
        },
    },
    "europe_west": {
        "label": "Europe de l'Ouest (8 pays FloraPin : FR, BE, CH, LU, DE, ES, IT, GB)",
        "base_mb": 17500.0,
        "offline_20km_mb": 15.0,
        "layers": {
            "buildings": 0.58,
            "transportation": 0.15,
            "nature_water": 0.11,
            "labels_lang": 0.09,
            "poi_addresses": 0.07,
        },
    },
    "belgium": {
        "label": "Belgique",
        "base_mb": 520.0,
        "offline_20km_mb": 15.5,
        "layers": {
            "buildings": 0.60,
            "transportation": 0.15,
            "nature_water": 0.09,
            "labels_lang": 0.09,
            "poi_addresses": 0.07,
        },
    },
    "switzerland": {
        "label": "Suisse",
        "base_mb": 640.0,
        "offline_20km_mb": 16.0,
        "layers": {
            "buildings": 0.48,
            "transportation": 0.17,
            "nature_water": 0.19,
            "labels_lang": 0.09,
            "poi_addresses": 0.07,
        },
    },
    "germany": {
        "label": "Allemagne",
        "base_mb": 4900.0,
        "offline_20km_mb": 16.5,
        "layers": {
            "buildings": 0.59,
            "transportation": 0.15,
            "nature_water": 0.10,
            "labels_lang": 0.09,
            "poi_addresses": 0.07,
        },
    },
    "spain": {
        "label": "Espagne",
        "base_mb": 2100.0,
        "offline_20km_mb": 11.5,
        "layers": {
            "buildings": 0.50,
            "transportation": 0.18,
            "nature_water": 0.16,
            "labels_lang": 0.09,
            "poi_addresses": 0.07,
        },
    },
    "italy": {
        "label": "Italie",
        "base_mb": 2650.0,
        "offline_20km_mb": 13.5,
        "layers": {
            "buildings": 0.53,
            "transportation": 0.17,
            "nature_water": 0.14,
            "labels_lang": 0.09,
            "poi_addresses": 0.07,
        },
    },
    "uk": {
        "label": "Royaume-Uni",
        "base_mb": 2350.0,
        "offline_20km_mb": 14.5,
        "layers": {
            "buildings": 0.54,
            "transportation": 0.17,
            "nature_water": 0.12,
            "labels_lang": 0.10,
            "poi_addresses": 0.07,
        },
    },
    "luxembourg": {
        "label": "Luxembourg",
        "base_mb": 85.0,
        "offline_20km_mb": 13.0,
        "layers": {
            "buildings": 0.55,
            "transportation": 0.16,
            "nature_water": 0.13,
            "labels_lang": 0.09,
            "poi_addresses": 0.07,
        },
    },
    "world": {
        "label": "Monde entier",
        "base_mb": 105000.0,
        "offline_20km_mb": 14.0,
        "layers": {
            "buildings": 0.52,
            "transportation": 0.18,
            "nature_water": 0.14,
            "labels_lang": 0.10,
            "poi_addresses": 0.06,
        },
    },
}

# Tags couramment inutiles pour un style 2D propre (sans extrusion 3D ni métadonnées brutes).
TAGS_3D = {
    "render_height",
    "render_min_height",
    "height",
    "min_height",
    "colour",
    "color",
    "hide_3d",
    "levels",
    "building:levels",
}
TAGS_EXTRA_METADATA = {
    "wikidata",
    "wikipedia",
    "osm_id",
    "network",
    "network_1",
    "network_2",
    "network_3",
    "network_4",
    "network_5",
    "network_6",
    "toll",
    "oneway",
    "surface",
    "smoothness",
    "ramp",
    "brunnel",
    "layer",
    "pmap:min_zoom",
    "pmap:kind_detail",
    "name:latin",
    "name:nonlatin",
    "name2",
    "name3",
    "script",
    "script2",
    "script3",
    "sort_key",
    "population",
    "population_rank",
}
HOUSENUMBER_TAGS = {"addr_housenumber", "housenumber", "addr:housenumber"}
BUILDING_LAYER_NAMES = {"building", "buildings"}
HOUSENUMBER_LAYER_NAMES = {"housenumber", "housenumbers", "addresses", "address"}
POI_LAYER_NAMES = {"poi", "pois"}


@dataclasses.dataclass
class OptimizerConfig:
    """Configuration choisie dans l'interface utilisateur (pilotée par sliders)."""

    max_zoom: int = 14  # 10..15
    buildings_min_zoom: int = 13  # 11 = tous les zooms, 12..15 = dès ce zoom, 16 = aucun bâtiment
    min_building_bbox_px: int = 0  # 0..48 px en coordonnées extent cible (0 = tout garder)
    target_extent: int = 2048  # 4096, 2048, 1024 ou 512
    simplify_tolerance_px: float = 0.0  # 0.0..4.0 px (Douglas-Peucker en coordonnées extent cible)
    drop_housenumbers: bool = True
    drop_urban_pois: bool = False
    languages: Tuple[str, ...] = ("fr", "en")  # vide = garder seulement le nom local
    keep_all_languages: bool = False
    strip_3d_tags: bool = True
    strip_extra_tags: bool = True
    strip_feature_ids: bool = True
    compression: str = "gzip"  # gzip | gzip6 | gzip9 | brotli | zstd
    gzip_level: int = 9  # 1..9

    @property
    def buildings_mode(self) -> str:
        if self.buildings_min_zoom >= 16:
            return "none"
        if self.min_building_bbox_px > 0:
            return "drop_micro"
        if self.buildings_min_zoom <= 11:
            return "all"
        return "keep_z13"

    @classmethod
    def from_dict(cls, data: Dict[str, object]) -> "OptimizerConfig":
        langs_raw = data.get("languages", ["fr", "en"])
        if isinstance(langs_raw, str):
            langs = tuple(x.strip().lower() for x in langs_raw.split(",") if x.strip())
        elif isinstance(langs_raw, list):
            langs = tuple(str(x).strip().lower() for x in langs_raw if str(x).strip())
        else:
            langs = ("fr", "en")

        if "buildings_min_zoom" in data and data["buildings_min_zoom"] is not None:
            b_min_z = max(0, min(16, int(data["buildings_min_zoom"])))
            min_bbox = max(0, min(128, int(data.get("min_building_bbox_px", 0) or 0)))
        else:
            b_mode = str(data.get("buildings_mode", "keep_z13"))
            min_bbox = max(0, min(128, int(data.get("min_building_bbox_px", 0) or 0)))
            if b_mode == "none":
                b_min_z = 16
            elif b_mode == "all":
                b_min_z = 11
            elif b_mode == "drop_micro":
                b_min_z = 13
                if min_bbox <= 0:
                    min_bbox = 12
            else:
                b_min_z = 13

        comp = str(data.get("compression", "gzip")).lower()
        gzip_lvl = int(data.get("gzip_level", 9 if comp != "gzip6" else 6) or 9)
        gzip_lvl = max(1, min(9, gzip_lvl))
        if comp in ("gzip6", "gzip9"):
            if "gzip_level" not in data:
                gzip_lvl = 6 if comp == "gzip6" else 9
            comp = "gzip"

        extent_val = int(data.get("target_extent", 2048) or 2048)
        extent_val = max(256, min(4096, extent_val))

        simp = float(data.get("simplify_tolerance_px", 0.0) or 0.0)
        simp = max(0.0, min(16.0, simp))

        return cls(
            max_zoom=max(0, min(16, int(data.get("max_zoom", 14)))),
            buildings_min_zoom=b_min_z,
            min_building_bbox_px=min_bbox,
            target_extent=extent_val,
            simplify_tolerance_px=simp,
            drop_housenumbers=bool(data.get("drop_housenumbers", True)),
            drop_urban_pois=bool(data.get("drop_urban_pois", False)),
            languages=langs,
            keep_all_languages=bool(data.get("keep_all_languages", False)),
            strip_3d_tags=bool(data.get("strip_3d_tags", True)),
            strip_extra_tags=bool(data.get("strip_extra_tags", True)),
            strip_feature_ids=bool(data.get("strip_feature_ids", True)),
            compression=comp,
            gzip_level=gzip_lvl,
        )


def capabilities() -> Dict[str, bool]:
    return {
        "gzip6": True,
        "gzip9": True,
        "brotli": _brotli is not None,
        "zstd": _zstd is not None,
    }


# ---------------------------------------------------------------------------
# Simulateur calibré (sans fichier .pmtiles préalable)
# ---------------------------------------------------------------------------
def simulate_preset(region_id: str, cfg: OptimizerConfig) -> Dict[str, object]:
    preset = REGION_PRESETS.get(region_id, REGION_PRESETS["france"])
    base_mb = float(preset["base_mb"])
    weights: Dict[str, float] = dict(preset["layers"])  # type: ignore

    # Facteur de zoom global (référence z14 = 1.00).
    zoom_factors_buildings = {15: 2.25, 14: 1.00, 13: 0.36, 12: 0.08, 11: 0.02, 10: 0.0}
    zoom_factors_other = {15: 1.75, 14: 1.00, 13: 0.56, 12: 0.28, 11: 0.14, 10: 0.07}
    z_key = min(15, max(10, cfg.max_zoom))
    zf_b = zoom_factors_buildings.get(z_key, 1.0)
    zf_o = zoom_factors_other.get(z_key, 1.0)

    # 1. Bâtiments
    b_mb = base_mb * weights["buildings"] * zf_b
    if cfg.buildings_min_zoom >= 16 or cfg.buildings_min_zoom > cfg.max_zoom:
        b_mb = 0.0
    elif cfg.buildings_min_zoom == 12:
        b_mb *= 0.97
    elif cfg.buildings_min_zoom == 13:
        b_mb *= 0.91
    elif cfg.buildings_min_zoom == 14:
        b_mb *= 0.68
    elif cfg.buildings_min_zoom == 15:
        b_mb *= 0.45

    if b_mb > 0:
        if cfg.min_building_bbox_px > 0:
            # Filtrage progressif des micro-bâtiments (cabanons, garages, petites annexes).
            micro_drop = min(0.55, (cfg.min_building_bbox_px / 48.0) * 0.48)
            b_mb *= 1.0 - micro_drop
        if cfg.strip_3d_tags:
            b_mb *= 0.87
        if cfg.strip_feature_ids:
            b_mb *= 0.96
        if cfg.target_extent <= 512:
            b_mb *= 0.62
        elif cfg.target_extent <= 1024:
            b_mb *= 0.73
        elif cfg.target_extent <= 2048:
            b_mb *= 0.86
        if cfg.simplify_tolerance_px > 0:
            b_mb *= max(0.60, 1.0 - 0.085 * cfg.simplify_tolerance_px)

    # 2. Routes & sentiers
    t_mb = base_mb * weights["transportation"] * zf_o
    if cfg.strip_extra_tags:
        t_mb *= 0.86
    if cfg.strip_feature_ids:
        t_mb *= 0.97
    if cfg.target_extent <= 512:
        t_mb *= 0.70
    elif cfg.target_extent <= 1024:
        t_mb *= 0.80
    elif cfg.target_extent <= 2048:
        t_mb *= 0.90
    if cfg.simplify_tolerance_px > 0:
        t_mb *= max(0.58, 1.0 - 0.09 * cfg.simplify_tolerance_px)

    # 3. Nature, forêts, eau
    n_mb = base_mb * weights["nature_water"] * zf_o
    if cfg.strip_extra_tags:
        n_mb *= 0.90
    if cfg.target_extent <= 512:
        n_mb *= 0.60
    elif cfg.target_extent <= 1024:
        n_mb *= 0.72
    elif cfg.target_extent <= 2048:
        n_mb *= 0.85
    if cfg.simplify_tolerance_px > 0:
        n_mb *= max(0.55, 1.0 - 0.10 * cfg.simplify_tolerance_px)

    # 4. Noms & langues
    l_mb = base_mb * weights["labels_lang"] * zf_o
    if not cfg.keep_all_languages:
        lang_count = max(1, len(cfg.languages))
        lang_keep = min(0.85, 0.22 + 0.06 * lang_count)
        l_mb *= lang_keep
    if cfg.strip_extra_tags:
        l_mb *= 0.88

    # 5. POIs & numéros de rue
    p_mb = base_mb * weights["poi_addresses"] * zf_o
    if cfg.drop_housenumbers and cfg.drop_urban_pois:
        p_mb *= 0.18
    elif cfg.drop_housenumbers:
        p_mb *= 0.55
    elif cfg.drop_urban_pois:
        p_mb *= 0.45
    if cfg.strip_extra_tags:
        p_mb *= 0.85

    # 6. Compression finale (par rapport à gzip-6 standard)
    if cfg.compression == "brotli":
        comp_factor = 0.80
    elif cfg.compression == "zstd":
        comp_factor = 0.82
    else:
        # gzip niveaux 1..9 (6 = 1.00, 9 = 0.94, 1 = 1.14)
        gzip_curve = {
            1: 1.14, 2: 1.10, 3: 1.07, 4: 1.04, 5: 1.02,
            6: 1.00, 7: 0.98, 8: 0.96, 9: 0.94,
        }
        comp_factor = gzip_curve.get(cfg.gzip_level, 1.00)

    b_mb *= comp_factor
    t_mb *= comp_factor
    n_mb *= comp_factor
    l_mb *= comp_factor
    p_mb *= comp_factor

    final_mb = b_mb + t_mb + n_mb + l_mb + p_mb
    saved_mb = max(0.0, base_mb - final_mb)
    saved_pct = (saved_mb / base_mb * 100.0) if base_mb > 0 else 0.0
    ratio = final_mb / base_mb if base_mb > 0 else 1.0

    # Évaluation honnête de l'impact visuel
    visual_level, visual_note = assess_visual_impact(cfg)

    return {
        "mode": "simulation",
        "region_id": region_id,
        "region_label": preset["label"],
        "original_mb": round(base_mb, 1),
        "estimated_mb": round(final_mb, 1),
        "saved_mb": round(saved_mb, 1),
        "saved_pct": round(saved_pct, 1),
        "offline_20km_mb": round(float(preset["offline_20km_mb"]) * ratio, 2),
        "visual_level": visual_level,
        "visual_note": visual_note,
        "breakdown": [
            {"id": "buildings", "label": "Bâtiments", "mb": round(b_mb, 1)},
            {"id": "transportation", "label": "Routes & sentiers", "mb": round(t_mb, 1)},
            {"id": "nature_water", "label": "Forêts, parcs & eau", "mb": round(n_mb, 1)},
            {"id": "labels_lang", "label": "Noms & langues", "mb": round(l_mb, 1)},
            {"id": "poi_addresses", "label": "POIs & adresses", "mb": round(p_mb, 1)},
        ],
    }


def assess_visual_impact(cfg: OptimizerConfig) -> Tuple[str, str]:
    if cfg.buildings_min_zoom >= 16 or cfg.buildings_min_zoom > cfg.max_zoom:
        return (
            "visible",
            "Les bâtiments sont retirés (idéal nature/randonnée, moins de repères en ville).",
        )
    if (
        cfg.max_zoom <= 12
        or cfg.target_extent <= 1024
        or cfg.simplify_tolerance_px >= 2.0
        or cfg.min_building_bbox_px >= 24
    ):
        return (
            "moderate",
            "Simplification perceptible en ville : les grandes formes restent nettes, les petits angles et annexes sont simplifiés.",
        )
    if (
        cfg.max_zoom == 13
        or cfg.min_building_bbox_px > 0
        or cfg.simplify_tolerance_px > 0
        or cfg.buildings_min_zoom >= 14
    ):
        return (
            "near_invisible",
            "Quasi invisible : tous les bâtiments principaux restent nets, sur-zoom vectoriel fluide dans MapLibre.",
        )
    if cfg.target_extent == 2048:
        return (
            "lossless",
            "Indétectable à l'œil nu (précision 0,25 px sous-pixel, tous les bâtiments conservés à z13–z14).",
        )
    return (
        "lossless",
        "Strictement sans perte visuelle (seules les langues et métadonnées inutilisées sont retirées).",
    )


# ---------------------------------------------------------------------------
# Utilitaires Protobuf & MVT v2.1 (pur Python)
# ---------------------------------------------------------------------------
def _read_varint(buf: bytes, pos: int) -> Tuple[int, int]:
    result = 0
    shift = 0
    while pos < len(buf):
        b = buf[pos]
        pos += 1
        result |= (b & 0x7F) << shift
        if not (b & 0x80):
            return result, pos
        shift += 7
    raise ValueError("Varint tronqué")


def _encode_varint(value: int) -> bytes:
    if value < 0:
        value &= (1 << 64) - 1
    out = bytearray()
    while True:
        byte = value & 0x7F
        value >>= 7
        if value:
            out.append(byte | 0x80)
        else:
            out.append(byte)
            break
    return bytes(out)


def _encode_packed_varints(values: Sequence[int]) -> bytes:
    out = bytearray()
    for v in values:
        if v < 0:
            v &= (1 << 64) - 1
        while True:
            byte = v & 0x7F
            v >>= 7
            if v:
                out.append(byte | 0x80)
            else:
                out.append(byte)
                break
    return bytes(out)


def _decode_packed_varints(buf: bytes) -> List[int]:
    out: List[int] = []
    pos = 0
    end = len(buf)
    while pos < end:
        v, pos = _read_varint(buf, pos)
        out.append(v)
    return out


def _encode_tag(field_number: int, wire_type: int) -> bytes:
    return _encode_varint((field_number << 3) | wire_type)


def _encode_len_delim(field_number: int, payload: bytes) -> bytes:
    return _encode_tag(field_number, 2) + _encode_varint(len(payload)) + payload


def _iter_proto_fields(buf: bytes) -> Iterable[Tuple[int, int, object]]:
    pos = 0
    end = len(buf)
    while pos < end:
        tag, pos = _read_varint(buf, pos)
        field_num = tag >> 3
        wire_type = tag & 7
        if wire_type == 0:
            val, pos = _read_varint(buf, pos)
            yield field_num, wire_type, val
        elif wire_type == 1:
            yield field_num, wire_type, buf[pos : pos + 8]
            pos += 8
        elif wire_type == 2:
            length, pos = _read_varint(buf, pos)
            yield field_num, wire_type, buf[pos : pos + length]
            pos += length
        elif wire_type == 5:
            yield field_num, wire_type, buf[pos : pos + 4]
            pos += 4
        else:
            raise ValueError(f"Wire type Protobuf non supporté: {wire_type}")


def _zigzag_decode(n: int) -> int:
    return (n >> 1) ^ -(n & 1)


def _zigzag_encode(n: int) -> int:
    return (n << 1) ^ (n >> 31)


def _rdp_simplify(points: List[Tuple[int, int]], eps_sq: float) -> List[Tuple[int, int]]:
    """Simplification Ramer-Douglas-Peucker itérative sur une liste de points (x, y)."""
    n = len(points)
    if n <= 2 or eps_sq <= 0.0:
        return points
    keep = bytearray(n)
    keep[0] = 1
    keep[n - 1] = 1
    stack = [(0, n - 1)]
    while stack:
        start, end = stack.pop()
        if end <= start + 1:
            continue
        x1, y1 = points[start]
        x2, y2 = points[end]
        dx = x2 - x1
        dy = y2 - y1
        seg_len_sq = dx * dx + dy * dy
        max_d_sq = -1.0
        idx = -1
        if seg_len_sq == 0:
            for k in range(start + 1, end):
                px, py = points[k]
                d_sq = (px - x1) ** 2 + (py - y1) ** 2
                if d_sq > max_d_sq:
                    max_d_sq = d_sq
                    idx = k
        else:
            for k in range(start + 1, end):
                px, py = points[k]
                # Distance perpendiculaire au carré au segment (x1,y1)-(x2,y2)
                num = (px - x1) * dy - (py - y1) * dx
                d_sq = (num * num) / seg_len_sq
                if d_sq > max_d_sq:
                    max_d_sq = d_sq
                    idx = k
        if max_d_sq > eps_sq and idx != -1:
            keep[idx] = 1
            stack.append((start, idx))
            stack.append((idx, end))
    return [points[k] for k in range(n) if keep[k]]


def _requantize_geometry(
    geom: List[int],
    geom_type: int,
    src_extent: int,
    dst_extent: int,
    simplify_tolerance_px: float = 0.0,
) -> Tuple[List[int], Tuple[int, int, int, int]]:
    """Re-quantifie et simplifie (optionnellement via Douglas-Peucker) une géométrie MVT
    de src_extent vers dst_extent, et renvoie (nouvelle_geom, (min_x, min_y, max_x, max_y))."""
    scale = dst_extent / float(src_extent) if src_extent > 0 else 1.0
    need_scale = src_extent != dst_extent
    eps_sq = simplify_tolerance_px * simplify_tolerance_px if simplify_tolerance_px > 0 else 0.0

    # Pour les points (geom_type == 1) ou si aucune simplification, on reste en flux direct rapide.
    out: List[int] = []
    i = 0
    n = len(geom)
    src_x = 0
    src_y = 0
    dst_x = 0
    dst_y = 0
    min_x = 1 << 30
    min_y = 1 << 30
    max_x = -(1 << 30)
    max_y = -(1 << 30)

    def _track_bbox(px: int, py: int) -> None:
        nonlocal min_x, min_y, max_x, max_y
        if px < min_x:
            min_x = px
        if py < min_y:
            min_y = py
        if px > max_x:
            max_x = px
        if py > max_y:
            max_y = py

    # Collecte par anneau / polyligne pour appliquer RDP proprement sur LineString (2) et Polygon (3).
    current_start: Optional[Tuple[int, int]] = None
    while i < n:
        cmd_int = geom[i]
        i += 1
        cmd_id = cmd_int & 0x7
        count = cmd_int >> 3
        if cmd_id == 7:  # ClosePath
            out.append(cmd_int)
            current_start = None
            continue
        if cmd_id not in (1, 2):  # MoveTo=1, LineTo=2
            return geom, (0, 0, dst_extent, dst_extent)

        points: List[Tuple[int, int]] = []
        for _ in range(count):
            if i + 1 >= n:
                break
            dx = _zigzag_decode(geom[i])
            dy = _zigzag_decode(geom[i + 1])
            i += 2
            src_x += dx
            src_y += dy
            qx = int(round(src_x * scale)) if need_scale else src_x
            qy = int(round(src_y * scale)) if need_scale else src_y
            _track_bbox(qx, qy)
            points.append((qx, qy))

        if cmd_id == 1:
            if points:
                current_start = points[-1]
        elif cmd_id == 2:
            if need_scale or eps_sq > 0.0:
                dedup: List[Tuple[int, int]] = []
                prev_x, prev_y = dst_x, dst_y
                for px, py in points:
                    if px != prev_x or py != prev_y:
                        dedup.append((px, py))
                        prev_x, prev_y = px, py
                if not dedup and points:
                    dedup = [points[-1]]
                points = dedup

            if eps_sq > 0.0 and geom_type in (2, 3) and current_start is not None and len(points) >= 2:
                if geom_type == 3:
                    # Anneau fermé : inclut le point de départ au début et à la fin pour préserver la fermeture.
                    ring = [current_start] + points + [current_start]
                    simp = _rdp_simplify(ring, eps_sq)
                    cand = simp[1:-1]
                    # Toujours garder au moins 2 points LineTo (3 sommets avec MoveTo) pour un polygone valide.
                    if len(cand) >= 2:
                        points = cand
                else:
                    line = [current_start] + points
                    simp = _rdp_simplify(line, eps_sq)
                    if len(simp) >= 2:
                        points = simp[1:]

        if not points:
            continue
        out.append((len(points) << 3) | cmd_id)
        for px, py in points:
            out.append(_zigzag_encode(px - dst_x))
            out.append(_zigzag_encode(py - dst_y))
            dst_x, dst_y = px, py

    if min_x > max_x:
        return out, (0, 0, 0, 0)
    return out, (min_x, min_y, max_x, max_y)


def _should_keep_key(key: str, cfg: OptimizerConfig) -> bool:
    low = key.lower()
    if cfg.strip_3d_tags and low in TAGS_3D:
        return False
    if cfg.drop_housenumbers and low in HOUSENUMBER_TAGS:
        return False
    if cfg.strip_extra_tags:
        if low in TAGS_EXTRA_METADATA:
            return False
        if low.startswith("pgf:") or low.startswith("ref:"):
            return False
    if not cfg.keep_all_languages and (
        low.startswith("name:") or low.startswith("name_") or low.startswith("pgf:name:")
    ):
        if low.startswith("pgf:name:"):
            lang = low.split(":", 2)[2]
        else:
            sep = ":" if ":" in low else "_"
            lang = low.split(sep, 1)[1]
        if lang not in cfg.languages:
            return False
    return True


def inspect_mvt_tile(raw_mvt: bytes) -> Dict[str, int]:
    """Renvoie la taille (en octets non compressés) de chaque couche MVT."""
    sizes: Dict[str, int] = {}
    for field_num, wire_type, payload in _iter_proto_fields(raw_mvt):
        if field_num != 3 or wire_type != 2 or not isinstance(payload, bytes):
            continue
        layer_name = "unknown"
        for lf, lw, lp in _iter_proto_fields(payload):
            if lf == 1 and lw == 2 and isinstance(lp, bytes):
                layer_name = lp.decode("utf-8", errors="replace")
                break
        sizes[layer_name] = sizes.get(layer_name, 0) + len(payload)
    return sizes


def optimize_mvt_tile(raw_mvt: bytes, zoom: int, cfg: OptimizerConfig) -> bytes:
    """Ré-encode une tuile MVT Protobuf selon [cfg]."""
    out_layers = bytearray()

    for field_num, wire_type, payload in _iter_proto_fields(raw_mvt):
        if field_num != 3 or wire_type != 2 or not isinstance(payload, bytes):
            continue

        name = ""
        version = 2
        extent = 4096
        keys: List[str] = []
        raw_values: List[bytes] = []
        raw_features: List[bytes] = []

        for lf, lw, lp in _iter_proto_fields(payload):
            if lf == 1 and lw == 2 and isinstance(lp, bytes):
                name = lp.decode("utf-8", errors="replace")
            elif lf == 2 and lw == 2 and isinstance(lp, bytes):
                raw_features.append(lp)
            elif lf == 3 and lw == 2 and isinstance(lp, bytes):
                keys.append(lp.decode("utf-8", errors="replace"))
            elif lf == 4 and lw == 2 and isinstance(lp, bytes):
                raw_values.append(lp)
            elif lf == 5 and lw == 0 and isinstance(lp, int):
                extent = lp
            elif lf == 15 and lw == 0 and isinstance(lp, int):
                version = lp

        low_name = name.lower()
        is_building = low_name in BUILDING_LAYER_NAMES
        if is_building:
            if cfg.buildings_min_zoom >= 16 or zoom < cfg.buildings_min_zoom:
                continue
        if cfg.drop_housenumbers and low_name in HOUSENUMBER_LAYER_NAMES:
            continue
        if cfg.drop_urban_pois and low_name in POI_LAYER_NAMES:
            continue

        # Prépare la table filtrée de clés et valeurs utilisées.
        allowed_key_idx = {
            idx for idx, k in enumerate(keys) if _should_keep_key(k, cfg)
        }
        new_keys: List[str] = []
        key_remap: Dict[int, int] = {}
        new_values: List[bytes] = []
        val_remap: Dict[int, int] = {}

        dst_extent = min(extent, cfg.target_extent) if cfg.target_extent > 0 else extent
        need_geom_transform = (
            dst_extent != extent
            or cfg.simplify_tolerance_px > 0.0
            or (is_building and cfg.min_building_bbox_px > 0)
        )
        encoded_features: List[bytes] = []

        for feat_bytes in raw_features:
            feat_id: Optional[int] = None
            feat_tags: List[int] = []
            geom_type = 0
            geom: List[int] = []
            raw_geom_packed: Optional[bytes] = None

            for ff, fw, fp in _iter_proto_fields(feat_bytes):
                if ff == 1 and fw == 0 and isinstance(fp, int):
                    feat_id = fp
                elif ff == 2 and fw == 2 and isinstance(fp, bytes):
                    feat_tags.extend(_decode_packed_varints(fp))
                elif ff == 2 and fw == 0 and isinstance(fp, int):
                    feat_tags.append(fp)
                elif ff == 3 and fw == 0 and isinstance(fp, int):
                    geom_type = fp
                elif ff == 4 and fw == 2 and isinstance(fp, bytes):
                    if not need_geom_transform and raw_geom_packed is None:
                        raw_geom_packed = fp
                    else:
                        if raw_geom_packed is not None:
                            geom.extend(_decode_packed_varints(raw_geom_packed))
                            raw_geom_packed = None
                        geom.extend(_decode_packed_varints(fp))
                elif ff == 4 and fw == 0 and isinstance(fp, int):
                    if raw_geom_packed is not None:
                        geom.extend(_decode_packed_varints(raw_geom_packed))
                        raw_geom_packed = None
                    geom.append(fp)

            if need_geom_transform:
                new_geom, bbox = _requantize_geometry(
                    geom, geom_type, extent, dst_extent, cfg.simplify_tolerance_px
                )
                if not new_geom:
                    continue
                if is_building and cfg.min_building_bbox_px > 0:
                    span = max(bbox[2] - bbox[0], bbox[3] - bbox[1])
                    if span < cfg.min_building_bbox_px:
                        continue
                out_geom_bytes = _encode_packed_varints(new_geom)
            else:
                if raw_geom_packed is not None:
                    out_geom_bytes = raw_geom_packed
                elif geom:
                    out_geom_bytes = _encode_packed_varints(geom)
                else:
                    continue

            new_tags: List[int] = []
            for ti in range(0, len(feat_tags) - 1, 2):
                ki = feat_tags[ti]
                vi = feat_tags[ti + 1]
                if ki not in allowed_key_idx or vi >= len(raw_values):
                    continue
                if ki not in key_remap:
                    key_remap[ki] = len(new_keys)
                    new_keys.append(keys[ki])
                if vi not in val_remap:
                    val_remap[vi] = len(new_values)
                    new_values.append(raw_values[vi])
                new_tags.append(key_remap[ki])
                new_tags.append(val_remap[vi])

            fbuf = bytearray()
            if feat_id is not None and not cfg.strip_feature_ids:
                fbuf += _encode_tag(1, 0) + _encode_varint(feat_id)
            if new_tags:
                fbuf += _encode_len_delim(2, _encode_packed_varints(new_tags))
            if geom_type:
                fbuf += _encode_tag(3, 0) + _encode_varint(geom_type)
            fbuf += _encode_len_delim(4, out_geom_bytes)
            encoded_features.append(bytes(fbuf))

        if not encoded_features:
            continue

        lbuf = bytearray()
        lbuf += _encode_tag(15, 0) + _encode_varint(version)
        lbuf += _encode_len_delim(1, name.encode("utf-8"))
        for ef in encoded_features:
            lbuf += _encode_len_delim(2, ef)
        for k in new_keys:
            lbuf += _encode_len_delim(3, k.encode("utf-8"))
        for v in new_values:
            lbuf += _encode_len_delim(4, v)
        if dst_extent != 4096:
            lbuf += _encode_tag(5, 0) + _encode_varint(dst_extent)

        out_layers += _encode_len_delim(3, bytes(lbuf))

    return bytes(out_layers)


# ---------------------------------------------------------------------------
# Compression / Décompression
# ---------------------------------------------------------------------------
def decompress_bytes(data: bytes, comp: int) -> bytes:
    if comp in (COMP_NONE, COMP_UNKNOWN) or not data:
        return data
    if comp == COMP_GZIP:
        return gzip.decompress(data)
    if comp == COMP_BROTLI:
        if _brotli is None:
            raise RuntimeError("Le module Python 'brotli' n'est pas installé pour lire cette archive.")
        return _brotli.decompress(data)
    if comp == COMP_ZSTD:
        if _zstd is None:
            raise RuntimeError("Le module Python 'zstandard' n'est pas installé pour lire cette archive.")
        return _zstd.ZstdDecompressor().decompress(data)
    raise ValueError(f"Compression PMTiles inconnue: {comp}")


def compress_bytes(data: bytes, mode: str, gzip_level: int = 9) -> Tuple[bytes, int]:
    lvl = max(1, min(9, int(gzip_level)))
    if mode == "gzip6":
        return gzip.compress(data, compresslevel=6, mtime=0), COMP_GZIP
    if mode == "gzip9":
        return gzip.compress(data, compresslevel=9, mtime=0), COMP_GZIP
    if mode == "gzip":
        return gzip.compress(data, compresslevel=lvl, mtime=0), COMP_GZIP
    if mode == "brotli":
        if _brotli is None:
            return gzip.compress(data, compresslevel=lvl, mtime=0), COMP_GZIP
        return _brotli.compress(data, quality=9), COMP_BROTLI
    if mode == "zstd":
        if _zstd is None:
            return gzip.compress(data, compresslevel=lvl, mtime=0), COMP_GZIP
        return _zstd.ZstdCompressor(level=15).compress(data), COMP_ZSTD
    return gzip.compress(data, compresslevel=lvl, mtime=0), COMP_GZIP


# ---------------------------------------------------------------------------
# PMTiles v3 : Hilbert zoom, lecture & écriture
# ---------------------------------------------------------------------------
_ZOOM_OFFSETS = [(4**z - 1) // 3 for z in range(25)]


def tile_id_to_zoom(tile_id: int) -> int:
    for z in range(len(_ZOOM_OFFSETS) - 1):
        if tile_id < _ZOOM_OFFSETS[z + 1]:
            return z
    return len(_ZOOM_OFFSETS) - 1


def _hilbert_rot(n: int, x: int, y: int, rx: int, ry: int) -> Tuple[int, int]:
    if ry == 0:
        if rx == 1:
            x = n - 1 - x
            y = n - 1 - y
        x, y = y, x
    return x, y


def zxy_to_tile_id(z: int, x: int, y: int) -> int:
    """Convertit des coordonnées (z, x, y) en TileID Hilbert PMTiles v3."""
    if z == 0:
        return 0
    if z < 0 or z >= len(_ZOOM_OFFSETS):
        raise ValueError(f"Zoom invalide: {z}")
    n = 1 << z
    if x < 0 or y < 0 or x >= n or y >= n:
        raise ValueError(f"Coordonnées hors bornes: z={z}, x={x}, y={y}")
    tx, ty = x, y
    d = 0
    s = n >> 1
    while s > 0:
        rx = 1 if (tx & s) > 0 else 0
        ry = 1 if (ty & s) > 0 else 0
        d += s * s * ((3 * rx) ^ ry)
        tx, ty = _hilbert_rot(n, tx, ty, rx, ry)
        s >>= 1
    return _ZOOM_OFFSETS[z] + d


def _find_entry_in_dir(entries: Sequence["DirEntry"], tile_id: int) -> Optional["DirEntry"]:
    """Recherche binaire PMTiles v3 dans un répertoire trié par tile_id."""
    lo = 0
    hi = len(entries) - 1
    while lo <= hi:
        mid = (lo + hi) >> 1
        e = entries[mid]
        if tile_id < e.tile_id:
            hi = mid - 1
        elif tile_id > e.tile_id:
            if e.run_length > 0 and tile_id < e.tile_id + e.run_length:
                return e
            lo = mid + 1
        else:
            return e
    if hi >= 0:
        cand = entries[hi]
        if cand.run_length == 0:
            return cand
        if cand.tile_id <= tile_id < cand.tile_id + cand.run_length:
            return cand
    return None


class PMTilesReader:
    """Lecteur aléatoire rapide et thread-safe d'une archive PMTiles v3 locale."""

    def __init__(self, file_path: str, max_leaf_cache: int = 32) -> None:
        self.file_path = file_path
        self.mtime = os.path.getmtime(file_path)
        self.size = os.path.getsize(file_path)
        self._lock = threading.Lock()
        self._fh = open(file_path, "rb")
        self.header = read_header(self._fh)
        self._fh.seek(self.header.root_dir_offset)
        root_raw = decompress_bytes(
            self._fh.read(self.header.root_dir_bytes),
            self.header.internal_compression,
        )
        self._root_entries = deserialize_directory(root_raw)
        self._leaf_cache: "collections.OrderedDict[Tuple[int, int], List[DirEntry]]" = (
            collections.OrderedDict()
        )
        self._max_leaf_cache = max_leaf_cache

    def close(self) -> None:
        with self._lock:
            if not self._fh.closed:
                self._fh.close()

    def _get_leaf(self, offset: int, length: int) -> List["DirEntry"]:
        key = (offset, length)
        cached = self._leaf_cache.get(key)
        if cached is not None:
            self._leaf_cache.move_to_end(key)
            return cached
        self._fh.seek(self.header.leaf_dirs_offset + offset)
        raw = decompress_bytes(self._fh.read(length), self.header.internal_compression)
        entries = deserialize_directory(raw)
        self._leaf_cache[key] = entries
        if len(self._leaf_cache) > self._max_leaf_cache:
            self._leaf_cache.popitem(last=False)
        return entries

    def get_tile_raw(self, z: int, x: int, y: int) -> Optional[Tuple[bytes, int]]:
        """Renvoie (octets_compressés, tile_compression) ou None si la tuile n'existe pas."""
        if z < self.header.min_zoom or z > self.header.max_zoom:
            return None
        try:
            tid = zxy_to_tile_id(z, x, y)
        except ValueError:
            return None
        with self._lock:
            entry = _find_entry_in_dir(self._root_entries, tid)
            depth = 0
            while entry is not None and entry.run_length == 0 and depth < 4:
                leaf = self._get_leaf(entry.offset, entry.length)
                entry = _find_entry_in_dir(leaf, tid)
                depth += 1
            if entry is None or entry.run_length == 0:
                return None
            if not (entry.tile_id <= tid < entry.tile_id + entry.run_length):
                return None
            self._fh.seek(self.header.tile_data_offset + entry.offset)
            return self._fh.read(entry.length), self.header.tile_compression

    def get_tile_mvt(self, z: int, x: int, y: int) -> Optional[bytes]:
        """Renvoie la tuile MVT décompressée, ou None si absente."""
        res = self.get_tile_raw(z, x, y)
        if res is None:
            return None
        data, comp = res
        return decompress_bytes(data, comp)


@dataclasses.dataclass
class PMTilesHeader:
    spec_version: int
    root_dir_offset: int
    root_dir_bytes: int
    json_metadata_offset: int
    json_metadata_bytes: int
    leaf_dirs_offset: int
    leaf_dirs_bytes: int
    tile_data_offset: int
    tile_data_bytes: int
    addressed_tiles_count: int
    tile_entries_count: int
    tile_contents_count: int
    clustered: int
    internal_compression: int
    tile_compression: int
    tile_type: int
    min_zoom: int
    max_zoom: int
    min_lon_e7: int
    min_lat_e7: int
    max_lon_e7: int
    max_lat_e7: int
    center_zoom: int
    center_lon_e7: int
    center_lat_e7: int


_HEADER_STRUCT = struct.Struct("<7sB11Q6B4iB2i")
assert _HEADER_STRUCT.size == PMTILES_HEADER_SIZE


def read_header(fh) -> PMTilesHeader:
    fh.seek(0)
    raw = fh.read(PMTILES_HEADER_SIZE)
    if len(raw) < PMTILES_HEADER_SIZE:
        raise ValueError("Fichier trop court pour être un PMTiles v3.")
    vals = _HEADER_STRUCT.unpack(raw)
    if vals[0] != PMTILES_MAGIC or vals[1] != PMTILES_VERSION:
        raise ValueError("En-tête PMTiles v3 invalide (magic ou version incorrecte).")
    return PMTilesHeader(*vals[1:])


def pack_header(h: PMTilesHeader) -> bytes:
    return _HEADER_STRUCT.pack(
        PMTILES_MAGIC,
        h.spec_version,
        h.root_dir_offset,
        h.root_dir_bytes,
        h.json_metadata_offset,
        h.json_metadata_bytes,
        h.leaf_dirs_offset,
        h.leaf_dirs_bytes,
        h.tile_data_offset,
        h.tile_data_bytes,
        h.addressed_tiles_count,
        h.tile_entries_count,
        h.tile_contents_count,
        h.clustered,
        h.internal_compression,
        h.tile_compression,
        h.tile_type,
        h.min_zoom,
        h.max_zoom,
        h.min_lon_e7,
        h.min_lat_e7,
        h.max_lon_e7,
        h.max_lat_e7,
        h.center_zoom,
        h.center_lon_e7,
        h.center_lat_e7,
    )


@dataclasses.dataclass
class DirEntry:
    tile_id: int
    offset: int
    length: int
    run_length: int


def deserialize_directory(raw: bytes) -> List[DirEntry]:
    pos = 0
    num, pos = _read_varint(raw, pos)
    tile_ids: List[int] = []
    last_id = 0
    for _ in range(num):
        delta, pos = _read_varint(raw, pos)
        last_id += delta
        tile_ids.append(last_id)
    run_lengths: List[int] = []
    for _ in range(num):
        rl, pos = _read_varint(raw, pos)
        run_lengths.append(rl)
    lengths: List[int] = []
    for _ in range(num):
        ln, pos = _read_varint(raw, pos)
        lengths.append(ln)
    offsets: List[int] = []
    for i in range(num):
        tmp, pos = _read_varint(raw, pos)
        if i > 0 and tmp == 0:
            offsets.append(offsets[i - 1] + lengths[i - 1])
        else:
            offsets.append(tmp - 1)
    return [
        DirEntry(tile_ids[i], offsets[i], lengths[i], run_lengths[i])
        for i in range(num)
    ]


def serialize_directory(entries: Sequence[DirEntry]) -> bytes:
    out = bytearray(_encode_varint(len(entries)))
    last_id = 0
    for e in entries:
        out += _encode_varint(e.tile_id - last_id)
        last_id = e.tile_id
    for e in entries:
        out += _encode_varint(e.run_length)
    for e in entries:
        out += _encode_varint(e.length)
    for i, e in enumerate(entries):
        if i > 0 and e.offset == entries[i - 1].offset + entries[i - 1].length:
            out += _encode_varint(0)
        else:
            out += _encode_varint(e.offset + 1)
    return bytes(out)


def read_all_entries(fh, header: PMTilesHeader) -> List[DirEntry]:
    fh.seek(header.root_dir_offset)
    root_raw = decompress_bytes(fh.read(header.root_dir_bytes), header.internal_compression)
    root_entries = deserialize_directory(root_raw)
    result: List[DirEntry] = []
    for entry in root_entries:
        if entry.run_length == 0:
            fh.seek(header.leaf_dirs_offset + entry.offset)
            leaf_raw = decompress_bytes(fh.read(entry.length), header.internal_compression)
            result.extend(deserialize_directory(leaf_raw))
        else:
            result.append(entry)
    return result


def _build_directories(entries: List[DirEntry]) -> Tuple[bytes, bytes]:
    """Construit root_dir et leaf_dirs (gzip) en respectant root <= 16 384 - 127 octets."""
    root_comp = gzip.compress(serialize_directory(entries), compresslevel=6, mtime=0)
    max_root = 16384 - PMTILES_HEADER_SIZE
    if len(root_comp) <= max_root:
        return root_comp, b""

    leaf_size = 4096
    while True:
        root_entries: List[DirEntry] = []
        leaf_blob = bytearray()
        for start in range(0, len(entries), leaf_size):
            chunk = entries[start : start + leaf_size]
            comp = gzip.compress(serialize_directory(chunk), compresslevel=6, mtime=0)
            root_entries.append(
                DirEntry(
                    tile_id=chunk[0].tile_id,
                    offset=len(leaf_blob),
                    length=len(comp),
                    run_length=0,
                )
            )
            leaf_blob += comp
        root_comp = gzip.compress(serialize_directory(root_entries), compresslevel=6, mtime=0)
        if len(root_comp) <= max_root or leaf_size >= len(entries):
            return root_comp, bytes(leaf_blob)
        leaf_size = int(leaf_size * 1.5)


def inspect_pmtiles_file(file_path: str, max_sample_tiles: int = 180) -> Dict[str, object]:
    """Inspecte un .pmtiles local réel et renvoie sa structure + un échantillon."""
    if not os.path.isfile(file_path):
        raise FileNotFoundError(f"Fichier introuvable : {file_path}")
    file_size = os.path.getsize(file_path)

    with open(file_path, "rb") as fh:
        header = read_header(fh)
        if header.tile_type != TILE_MVT:
            raise ValueError("Ce fichier PMTiles ne contient pas de tuiles vectorielles MVT.")
        fh.seek(header.json_metadata_offset)
        meta_raw = decompress_bytes(
            fh.read(header.json_metadata_bytes), header.internal_compression
        )
        metadata = json.loads(meta_raw.decode("utf-8")) if meta_raw else {}
        entries = read_all_entries(fh, header)

        by_zoom_bytes: Dict[int, int] = {}
        by_zoom_count: Dict[int, int] = {}
        unique_blobs: Dict[Tuple[int, int], int] = {}
        for e in entries:
            z = tile_id_to_zoom(e.tile_id)
            by_zoom_count[z] = by_zoom_count.get(z, 0) + e.run_length
            key = (e.offset, e.length)
            if key not in unique_blobs:
                unique_blobs[key] = z
                by_zoom_bytes[z] = by_zoom_bytes.get(z, 0) + e.length

        # Échantillonnage stratifié par zoom pour estimer les couches et simuler.
        layer_bytes: Dict[str, int] = {}
        zoom_buckets: Dict[int, List[DirEntry]] = {}
        for e in entries:
            z = tile_id_to_zoom(e.tile_id)
            zoom_buckets.setdefault(z, []).append(e)

        per_zoom = max(4, max_sample_tiles // max(1, len(zoom_buckets)))
        sampled = 0
        for z, bucket in sorted(zoom_buckets.items()):
            step = max(1, len(bucket) // per_zoom)
            for e in bucket[::step][:per_zoom]:
                fh.seek(header.tile_data_offset + e.offset)
                raw_mvt = decompress_bytes(fh.read(e.length), header.tile_compression)
                ls = inspect_mvt_tile(raw_mvt)
                for lname, lbytes in ls.items():
                    layer_bytes[lname] = layer_bytes.get(lname, 0) + lbytes
                sampled += 1

    total_layer_bytes = sum(layer_bytes.values()) or 1
    top_layers = sorted(layer_bytes.items(), key=lambda kv: kv[1], reverse=True)
    meta_layer_ids = [
        vl.get("id")
        for vl in (metadata.get("vector_layers") or [])
        if isinstance(vl, dict) and vl.get("id")
    ]
    all_layer_set = {str(x).lower() for x in meta_layer_ids} | {k.lower() for k in layer_bytes}
    if "buildings" in all_layer_set or "roads" in all_layer_set or "earth" in all_layer_set:
        schema = "protomaps"
    else:
        schema = "openmaptiles"
    return {
        "file_path": file_path,
        "file_name": os.path.basename(file_path),
        "file_size_bytes": file_size,
        "file_size_mb": round(file_size / (1024 * 1024), 2),
        "min_zoom": header.min_zoom,
        "max_zoom": header.max_zoom,
        "tile_compression": header.tile_compression,
        "addressed_tiles": header.addressed_tiles_count,
        "unique_tiles": header.tile_contents_count,
        "sampled_tiles": sampled,
        "metadata_name": metadata.get("name") or os.path.basename(file_path),
        "schema": schema,
        "vector_layers": meta_layer_ids or [k for k, _ in top_layers],
        "bounds": [
            round(header.min_lon_e7 / 1e7, 5),
            round(header.min_lat_e7 / 1e7, 5),
            round(header.max_lon_e7 / 1e7, 5),
            round(header.max_lat_e7 / 1e7, 5),
        ],
        "center": [
            round(header.center_lon_e7 / 1e7, 5),
            round(header.center_lat_e7 / 1e7, 5),
            header.center_zoom,
        ],
        "by_zoom": [
            {
                "zoom": z,
                "tiles": by_zoom_count.get(z, 0),
                "mb": round(by_zoom_bytes.get(z, 0) / (1024 * 1024), 2),
            }
            for z in sorted(by_zoom_count)
        ],
        "layers": [
            {
                "name": lname,
                "pct": round(lbytes / total_layer_bytes * 100.0, 1),
            }
            for lname, lbytes in top_layers[:12]
        ],
    }


_SAMPLE_CACHE_LOCK = threading.Lock()
_SAMPLE_CACHE: Dict[Tuple[str, float, int, int], Dict[str, object]] = {}


def _get_or_build_sample(file_path: str, max_sample_tiles: int = 44) -> Dict[str, object]:
    """Met en cache en mémoire un échantillon pondéré par poids des zooms d'un fichier
    .pmtiles réel pour que le déplacement des sliders recalcule la taille rapidement."""
    st = os.stat(file_path)
    cache_key = (os.path.abspath(file_path), st.st_mtime, st.st_size, max_sample_tiles)
    with _SAMPLE_CACHE_LOCK:
        cached = _SAMPLE_CACHE.get(cache_key)
        if cached is not None:
            return cached

    with open(file_path, "rb") as fh:
        header = read_header(fh)
        entries = read_all_entries(fh, header)

        by_zoom_unique_bytes: Dict[int, int] = {}
        zoom_buckets: Dict[int, List[DirEntry]] = {}
        seen: Set[Tuple[int, int]] = set()
        for e in entries:
            z = tile_id_to_zoom(e.tile_id)
            key = (e.offset, e.length)
            if key not in seen:
                seen.add(key)
                by_zoom_unique_bytes[z] = by_zoom_unique_bytes.get(z, 0) + e.length
                zoom_buckets.setdefault(z, []).append(e)

        total_bytes = sum(by_zoom_unique_bytes.values()) or 1
        sampled_by_zoom: Dict[int, List[Tuple[int, bytes]]] = {}
        for z, bucket in sorted(zoom_buckets.items()):
            share = by_zoom_unique_bytes.get(z, 0) / total_bytes
            quota = max(1, min(len(bucket), int(round(max_sample_tiles * share))))
            if share >= 0.05:
                quota = max(quota, min(len(bucket), 5))
            step = max(1, len(bucket) // quota)
            tiles_z: List[Tuple[int, bytes]] = []
            for e in bucket[::step][:quota]:
                fh.seek(header.tile_data_offset + e.offset)
                comp_in = fh.read(e.length)
                raw_mvt = decompress_bytes(comp_in, header.tile_compression)
                tiles_z.append((len(comp_in), raw_mvt))
            sampled_by_zoom[z] = tiles_z

    overhead = (
        header.root_dir_bytes
        + header.leaf_dirs_bytes
        + header.json_metadata_bytes
        + PMTILES_HEADER_SIZE
    )
    payload: Dict[str, object] = {
        "file_size": st.st_size,
        "tile_data_bytes": header.tile_data_bytes,
        "overhead": overhead,
        "by_zoom_unique_bytes": by_zoom_unique_bytes,
        "sampled_by_zoom": sampled_by_zoom,
    }
    with _SAMPLE_CACHE_LOCK:
        # Garde au plus 4 fichiers en cache mémoire.
        if len(_SAMPLE_CACHE) >= 4:
            _SAMPLE_CACHE.clear()
        _SAMPLE_CACHE[cache_key] = payload
    return payload


def estimate_real_pmtiles(
    file_path: str,
    cfg: OptimizerConfig,
    max_sample_tiles: int = 44,
) -> Dict[str, object]:
    """Applique réellement [cfg] sur un échantillon stratifié par zoom du fichier
    .pmtiles pour prédire très fidèlement la taille finale."""
    cached = _get_or_build_sample(file_path, max_sample_tiles=max_sample_tiles)
    file_size = int(cached["file_size"])  # type: ignore[arg-type]
    tile_data_bytes = int(cached["tile_data_bytes"])  # type: ignore[arg-type]
    overhead = int(cached["overhead"])  # type: ignore[arg-type]
    by_zoom_unique_bytes: Dict[int, int] = cached["by_zoom_unique_bytes"]  # type: ignore[assignment]
    sampled_by_zoom: Dict[int, List[Tuple[int, bytes]]] = cached["sampled_by_zoom"]  # type: ignore[assignment]

    estimated_tile_bytes = 0.0
    layer_totals: Dict[str, float] = {}
    sampled_count = 0

    for z, sample in sorted(sampled_by_zoom.items()):
        if z > cfg.max_zoom:
            continue
        orig_sum = 0
        opt_sum = 0
        zoom_layer_raw: Dict[str, int] = {}
        for orig_comp_len, raw_mvt in sample:
            orig_sum += orig_comp_len
            opt_mvt = optimize_mvt_tile(raw_mvt, z, cfg)
            comp_out, _ = compress_bytes(opt_mvt, cfg.compression, cfg.gzip_level)
            opt_sum += len(comp_out)
            for lname, lbytes in inspect_mvt_tile(opt_mvt).items():
                zoom_layer_raw[lname] = zoom_layer_raw.get(lname, 0) + lbytes
            sampled_count += 1

        ratio_z = (opt_sum / orig_sum) if orig_sum > 0 else 1.0
        est_z_bytes = by_zoom_unique_bytes.get(z, 0) * ratio_z
        estimated_tile_bytes += est_z_bytes
        raw_sum = sum(zoom_layer_raw.values()) or 1
        for lname, lbytes in zoom_layer_raw.items():
            layer_totals[lname] = layer_totals.get(lname, 0.0) + (
                est_z_bytes * (lbytes / raw_sum)
            )

    estimated_total = estimated_tile_bytes + overhead * (
        estimated_tile_bytes / max(1, tile_data_bytes)
    )
    original_mb = file_size / (1024 * 1024)
    estimated_mb = estimated_total / (1024 * 1024)
    saved_mb = max(0.0, original_mb - estimated_mb)
    saved_pct = (saved_mb / original_mb * 100.0) if original_mb > 0 else 0.0
    visual_level, visual_note = assess_visual_impact(cfg)

    top = sorted(layer_totals.items(), key=lambda kv: kv[1], reverse=True)
    breakdown = [
        {"id": lname, "label": lname, "mb": round(lbytes / (1024 * 1024), 2)}
        for lname, lbytes in top[:6]
    ]
    if len(top) > 6:
        rest = sum(lb for _, lb in top[6:])
        breakdown.append({"id": "other", "label": "Autres couches", "mb": round(rest / (1024 * 1024), 2)})

    return {
        "mode": "real_file",
        "file_name": os.path.basename(file_path),
        "sampled_tiles": sampled_count,
        "original_mb": round(original_mb, 2),
        "estimated_mb": round(estimated_mb, 2),
        "saved_mb": round(saved_mb, 2),
        "saved_pct": round(saved_pct, 1),
        "visual_level": visual_level,
        "visual_note": visual_note,
        "breakdown": breakdown,
    }


def optimize_pmtiles_file(
    input_path: str,
    output_path: str,
    cfg: OptimizerConfig,
    progress_cb: Optional[Callable[[int, int, int, int], None]] = None,
) -> Dict[str, object]:
    """Ré-encode intégralement [input_path] vers [output_path] en PMTiles v3 valide
    avec déduplication SHA-256 et RLE."""
    input_size = os.path.getsize(input_path)
    tmp_tiles_path = output_path + ".tiles.tmp"
    os.makedirs(os.path.dirname(os.path.abspath(output_path)), exist_ok=True)

    with open(input_path, "rb") as src:
        header = read_header(src)
        if header.tile_type != TILE_MVT:
            raise ValueError("Seuls les PMTiles vectoriels MVT sont pris en charge.")
        src.seek(header.json_metadata_offset)
        meta_raw = decompress_bytes(
            src.read(header.json_metadata_bytes), header.internal_compression
        )
        entries = read_all_entries(src, header)
        max_tile_id_excl = _ZOOM_OFFSETS[min(cfg.max_zoom + 1, len(_ZOOM_OFFSETS) - 1)]
        kept_entries: List[DirEntry] = []
        for e in entries:
            if e.tile_id >= max_tile_id_excl:
                continue
            clamped_rl = min(e.run_length, max_tile_id_excl - e.tile_id)
            if clamped_rl > 0:
                kept_entries.append(DirEntry(e.tile_id, e.offset, e.length, clamped_rl))
        kept_entries.sort(key=lambda e: e.tile_id)

        total = len(kept_entries)
        # Cache par (src_offset, src_length, zoom) -> (out_offset, out_length)
        src_cache: Dict[Tuple[int, int, int], Tuple[int, int]] = {}
        # Déduplication globale par sha256(comp_out) -> (out_offset, out_length)
        hash_dedup: Dict[bytes, Tuple[int, int]] = {}
        out_entries: List[DirEntry] = []
        out_tile_comp = COMP_GZIP
        tile_data_len = 0
        addressed_count = 0
        min_z = 255
        max_z = 0

        try:
            with open(tmp_tiles_path, "wb") as tile_sink:
                for idx, entry in enumerate(kept_entries):
                    z = tile_id_to_zoom(entry.tile_id)
                    if z < min_z:
                        min_z = z
                    if z > max_z:
                        max_z = z

                    cache_key = (entry.offset, entry.length, z)
                    mapped = src_cache.get(cache_key)
                    if mapped is None:
                        src.seek(header.tile_data_offset + entry.offset)
                        raw_mvt = decompress_bytes(
                            src.read(entry.length), header.tile_compression
                        )
                        opt_mvt = optimize_mvt_tile(raw_mvt, z, cfg)
                        comp_out, out_tile_comp = compress_bytes(
                            opt_mvt, cfg.compression, cfg.gzip_level
                        )
                        digest = hashlib.sha256(comp_out).digest()
                        dedup_loc = hash_dedup.get(digest)
                        if dedup_loc is None:
                            dedup_loc = (tile_data_len, len(comp_out))
                            tile_sink.write(comp_out)
                            tile_data_len += len(comp_out)
                            hash_dedup[digest] = dedup_loc
                        src_cache[cache_key] = dedup_loc
                        mapped = dedup_loc

                    out_offset, out_length = mapped
                    addressed_count += entry.run_length
                    if (
                        out_entries
                        and out_entries[-1].tile_id + out_entries[-1].run_length == entry.tile_id
                        and out_entries[-1].offset == out_offset
                        and out_entries[-1].length == out_length
                    ):
                        out_entries[-1].run_length += entry.run_length
                    else:
                        out_entries.append(
                            DirEntry(entry.tile_id, out_offset, out_length, entry.run_length)
                        )

                    if progress_cb and (idx % 25 == 0 or idx + 1 == total):
                        progress_cb(idx + 1, total, input_size, tile_data_len)

            # Assemblage final PMTiles v3 : Header -> Root -> Metadata -> Leaves -> Tile Data
            root_comp, leaf_comp = _build_directories(out_entries)
            effective_max_z = max_z if min_z <= max_z else min(header.max_zoom, cfg.max_zoom)
            if meta_raw:
                try:
                    meta_obj = json.loads(meta_raw.decode("utf-8"))
                    if isinstance(meta_obj, dict) and isinstance(meta_obj.get("maxzoom"), int):
                        if meta_obj["maxzoom"] > effective_max_z:
                            meta_obj["maxzoom"] = effective_max_z
                            meta_raw = json.dumps(meta_obj, ensure_ascii=False).encode("utf-8")
                except Exception:
                    pass
            meta_comp = gzip.compress(meta_raw, compresslevel=6, mtime=0) if meta_raw else b""

            root_off = PMTILES_HEADER_SIZE
            meta_off = root_off + len(root_comp)
            leaf_off = meta_off + len(meta_comp)
            data_off = leaf_off + len(leaf_comp)

            out_header = PMTilesHeader(
                spec_version=PMTILES_VERSION,
                root_dir_offset=root_off,
                root_dir_bytes=len(root_comp),
                json_metadata_offset=meta_off,
                json_metadata_bytes=len(meta_comp),
                leaf_dirs_offset=leaf_off,
                leaf_dirs_bytes=len(leaf_comp),
                tile_data_offset=data_off,
                tile_data_bytes=tile_data_len,
                addressed_tiles_count=addressed_count,
                tile_entries_count=len(out_entries),
                tile_contents_count=len(hash_dedup),
                clustered=1,
                internal_compression=COMP_GZIP,
                tile_compression=out_tile_comp,
                tile_type=TILE_MVT,
                min_zoom=min_z if min_z <= max_z else header.min_zoom,
                max_zoom=max_z if min_z <= max_z else min(header.max_zoom, cfg.max_zoom),
                min_lon_e7=header.min_lon_e7,
                min_lat_e7=header.min_lat_e7,
                max_lon_e7=header.max_lon_e7,
                max_lat_e7=header.max_lat_e7,
                center_zoom=min(header.center_zoom, cfg.max_zoom),
                center_lon_e7=header.center_lon_e7,
                center_lat_e7=header.center_lat_e7,
            )

            with open(output_path, "wb") as dst:
                dst.write(pack_header(out_header))
                dst.write(root_comp)
                dst.write(meta_comp)
                dst.write(leaf_comp)
                with open(tmp_tiles_path, "rb") as tile_src:
                    while True:
                        chunk = tile_src.read(1024 * 1024)
                        if not chunk:
                            break
                        dst.write(chunk)
        finally:
            if os.path.exists(tmp_tiles_path):
                os.remove(tmp_tiles_path)

    output_size = os.path.getsize(output_path)
    saved_bytes = max(0, input_size - output_size)
    saved_pct = (saved_bytes / input_size * 100.0) if input_size > 0 else 0.0
    return {
        "input_path": input_path,
        "output_path": output_path,
        "input_mb": round(input_size / (1024 * 1024), 2),
        "output_mb": round(output_size / (1024 * 1024), 2),
        "saved_mb": round(saved_bytes / (1024 * 1024), 2),
        "saved_pct": round(saved_pct, 1),
        "addressed_tiles": addressed_count,
        "unique_tiles": len(hash_dedup),
    }

#!/usr/bin/env python3
"""Tests unitaires du moteur PMTiles v3 / MVT et du serveur local FloraPin."""

from __future__ import annotations

import gzip
import json
import os
import sys
import tempfile
import threading
import time
import unittest
import urllib.request
from http.server import ThreadingHTTPServer
from typing import Dict, List, Sequence, Tuple

HERE = os.path.dirname(os.path.abspath(__file__))
if HERE not in sys.path:
    sys.path.insert(0, HERE)

import pmtiles_core as core
import server as srv


# ---------------------------------------------------------------------------
# Helpers pour construire des tuiles MVT Protobuf et archives PMTiles v3 valides
# ---------------------------------------------------------------------------
def _encode_mvt_string_value(text: str) -> bytes:
    return core._encode_len_delim(1, text.encode("utf-8"))


def _encode_mvt_int_value(val: int) -> bytes:
    return core._encode_tag(4, 0) + core._encode_varint(val)


def _encode_polygon_geom(x: int, y: int, w: int, h: int) -> List[int]:
    """Encode un rectangle MVT (MoveTo 1, LineTo 3, ClosePath 1)."""
    return [
        (1 << 3) | 1,  # MoveTo(1)
        core._zigzag_encode(x),
        core._zigzag_encode(y),
        (3 << 3) | 2,  # LineTo(3)
        core._zigzag_encode(w),
        core._zigzag_encode(0),
        core._zigzag_encode(0),
        core._zigzag_encode(h),
        core._zigzag_encode(-w),
        core._zigzag_encode(0),
        (1 << 3) | 7,  # ClosePath(1)
    ]


def _encode_point_geom(x: int, y: int) -> List[int]:
    return [
        (1 << 3) | 1,
        core._zigzag_encode(x),
        core._zigzag_encode(y),
    ]


def _build_mvt_layer(
    name: str,
    features: Sequence[Tuple[int, int, Dict[str, object], List[int]]],
    extent: int = 4096,
) -> bytes:
    """Construit un message Tile.Layer MVT v2.1."""
    keys: List[str] = []
    key_idx: Dict[str, int] = {}
    values: List[bytes] = []
    val_idx: Dict[bytes, int] = {}

    encoded_features: List[bytes] = []
    for fid, geom_type, props, geom in features:
        tags: List[int] = []
        for k, v in props.items():
            if k not in key_idx:
                key_idx[k] = len(keys)
                keys.append(k)
            raw_v = (
                _encode_mvt_int_value(v)
                if isinstance(v, int)
                else _encode_mvt_string_value(str(v))
            )
            if raw_v not in val_idx:
                val_idx[raw_v] = len(values)
                values.append(raw_v)
            tags.append(key_idx[k])
            tags.append(val_idx[raw_v])

        fbuf = bytearray()
        fbuf += core._encode_tag(1, 0) + core._encode_varint(fid)
        if tags:
            fbuf += core._encode_len_delim(2, core._encode_packed_varints(tags))
        fbuf += core._encode_tag(3, 0) + core._encode_varint(geom_type)
        fbuf += core._encode_len_delim(4, core._encode_packed_varints(geom))
        encoded_features.append(bytes(fbuf))

    lbuf = bytearray()
    lbuf += core._encode_tag(15, 0) + core._encode_varint(2)
    lbuf += core._encode_len_delim(1, name.encode("utf-8"))
    for ef in encoded_features:
        lbuf += core._encode_len_delim(2, ef)
    for k in keys:
        lbuf += core._encode_len_delim(3, k.encode("utf-8"))
    for v in values:
        lbuf += core._encode_len_delim(4, v)
    lbuf += core._encode_tag(5, 0) + core._encode_varint(extent)
    return core._encode_len_delim(3, bytes(lbuf))


def _decode_layer_details(raw_mvt: bytes) -> Dict[str, Dict[str, object]]:
    """Décode les noms de couches, clés, extents et nombre de features pour les assertions."""
    out: Dict[str, Dict[str, object]] = {}
    for fnum, wtype, payload in core._iter_proto_fields(raw_mvt):
        if fnum != 3 or wtype != 2 or not isinstance(payload, bytes):
            continue
        name = ""
        extent = 4096
        keys: List[str] = []
        feat_count = 0
        has_ids = False
        for lf, lw, lp in core._iter_proto_fields(payload):
            if lf == 1 and lw == 2 and isinstance(lp, bytes):
                name = lp.decode("utf-8")
            elif lf == 2 and lw == 2 and isinstance(lp, bytes):
                feat_count += 1
                for ff, fw, _ in core._iter_proto_fields(lp):
                    if ff == 1 and fw == 0:
                        has_ids = True
            elif lf == 3 and lw == 2 and isinstance(lp, bytes):
                keys.append(lp.decode("utf-8"))
            elif lf == 5 and lw == 0 and isinstance(lp, int):
                extent = lp
        out[name] = {
            "extent": extent,
            "keys": keys,
            "feature_count": feat_count,
            "has_ids": has_ids,
        }
    return out


def _make_sample_mvt(seed: int) -> bytes:
    """Génère une tuile MVT réaliste contenant bâtiments, routes, noms multilingues et adresses."""
    buildings: List[Tuple[int, int, Dict[str, object], List[int]]] = []
    for i in range(12):
        # 12 bâtiments normaux (largeur 120 en extent 4096 -> 60 en extent 2048)
        buildings.append(
            (
                1000 + seed * 100 + i,
                3,
                {
                    "class": "building",
                    "render_height": 14,
                    "render_min_height": 0,
                    "colour": "#d9d0c9",
                    "wikidata": f"Q{seed}{i}",
                },
                _encode_polygon_geom(100 + i * 180, 200 + (i % 4) * 200, 120, 90),
            )
        )
    for i in range(6):
        # 6 micro-cabanons (largeur 10 en extent 4096 -> 5 en extent 2048 < 12)
        buildings.append(
            (
                2000 + seed * 100 + i,
                3,
                {"class": "shed", "render_height": 3},
                _encode_polygon_geom(3000 + i * 40, 3000, 10, 8),
            )
        )

    place_props: Dict[str, object] = {
        "class": "town",
        "name": f"Saint-Florapin-{seed}",
        "name:fr": f"Saint-Florapin-{seed}",
        "name:en": f"Saint-Florapin-{seed}",
        "name:de": f"Sankt-Florapin-{seed}",
        "name:ja": "サン・フロラパン",
        "name:ru": "Сен-Флорапен",
        "name:ar": "سان فلورابين",
        "name:zh": "圣弗洛拉潘",
        "name:ko": "생플로라팽",
        "name:es": f"San Florapin {seed}",
        "wikidata": f"Q999{seed}",
    }
    places = [(3000 + seed, 1, place_props, _encode_point_geom(2048, 2048))]

    roads = [
        (
            4000 + seed * 10 + i,
            2,
            {"class": "path", "surface": "gravel", "oneway": 0, "brunnel": "none"},
            _encode_polygon_geom(50, 50 + i * 300, 3500, 40),
        )
        for i in range(5)
    ]

    housenumbers = [
        (
            5000 + seed * 10 + i,
            1,
            {"housenumber": str(i + 1)},
            _encode_point_geom(400 + i * 100, 400),
        )
        for i in range(10)
    ]

    return (
        _build_mvt_layer("building", buildings, extent=4096)
        + _build_mvt_layer("place", places, extent=4096)
        + _build_mvt_layer("transportation", roads, extent=4096)
        + _build_mvt_layer("housenumber", housenumbers, extent=4096)
    )


def _create_synthetic_pmtiles(path: str) -> None:
    """Écrit une archive PMTiles v3 valide avec des tuiles z12, z13 et z14."""
    z12_base = core._ZOOM_OFFSETS[12]
    z13_base = core._ZOOM_OFFSETS[13]
    z14_base = core._ZOOM_OFFSETS[14]

    # Deux tuiles z13 volontairement identiques pour tester la déduplication SHA-256.
    tiles_spec = [
        (z12_base + 1, _make_sample_mvt(1), 1),
        (z12_base + 2, _make_sample_mvt(2), 1),
        (z13_base + 10, _make_sample_mvt(10), 1),
        (z13_base + 11, _make_sample_mvt(10), 1),  # doublon exact de z13_base + 10
        (z13_base + 12, _make_sample_mvt(12), 1),
        (z14_base - 1, _make_sample_mvt(13), 2),  # run_length=2 traversant la frontière z13 -> z14
        (z14_base + 5, _make_sample_mvt(20), 1),
        (z14_base + 6, _make_sample_mvt(21), 1),
    ]

    tile_blob = bytearray()
    entries: List[core.DirEntry] = []
    addressed = 0
    for tid, raw_mvt, rl in tiles_spec:
        comp = gzip.compress(raw_mvt, compresslevel=6, mtime=0)
        entries.append(core.DirEntry(tid, len(tile_blob), len(comp), rl))
        tile_blob += comp
        addressed += rl

    root_comp, leaf_comp = core._build_directories(entries)
    meta_raw = json.dumps({"name": "FloraPin Test Archive", "maxzoom": 14}).encode("utf-8")
    meta_comp = gzip.compress(meta_raw, compresslevel=6, mtime=0)

    root_off = core.PMTILES_HEADER_SIZE
    meta_off = root_off + len(root_comp)
    leaf_off = meta_off + len(meta_comp)
    data_off = leaf_off + len(leaf_comp)

    header = core.PMTilesHeader(
        spec_version=core.PMTILES_VERSION,
        root_dir_offset=root_off,
        root_dir_bytes=len(root_comp),
        json_metadata_offset=meta_off,
        json_metadata_bytes=len(meta_comp),
        leaf_dirs_offset=leaf_off,
        leaf_dirs_bytes=len(leaf_comp),
        tile_data_offset=data_off,
        tile_data_bytes=len(tile_blob),
        addressed_tiles_count=addressed,
        tile_entries_count=len(entries),
        tile_contents_count=len(entries),
        clustered=1,
        internal_compression=core.COMP_GZIP,
        tile_compression=core.COMP_GZIP,
        tile_type=core.TILE_MVT,
        min_zoom=12,
        max_zoom=14,
        min_lon_e7=10000000,
        min_lat_e7=450000000,
        max_lon_e7=30000000,
        max_lat_e7=470000000,
        center_zoom=13,
        center_lon_e7=20000000,
        center_lat_e7=460000000,
    )

    with open(path, "wb") as fh:
        fh.write(core.pack_header(header))
        fh.write(root_comp)
        fh.write(meta_comp)
        fh.write(leaf_comp)
        fh.write(tile_blob)


# ---------------------------------------------------------------------------
# Tests unitaires
# ---------------------------------------------------------------------------
class TestPMTilesCore(unittest.TestCase):
    def test_simulate_presets_monotonic_reduction(self) -> None:
        raw_cfg = core.OptimizerConfig(
            max_zoom=14,
            buildings_min_zoom=11,
            drop_housenumbers=False,
            drop_urban_pois=False,
            keep_all_languages=True,
            strip_3d_tags=False,
            strip_extra_tags=False,
            strip_feature_ids=False,
            target_extent=4096,
            compression="gzip",
            gzip_level=6,
        )
        lossless_cfg = core.OptimizerConfig(
            max_zoom=14,
            buildings_min_zoom=13,
            drop_housenumbers=True,
            drop_urban_pois=False,
            languages=("fr", "en"),
            strip_3d_tags=True,
            strip_extra_tags=True,
            strip_feature_ids=True,
            target_extent=2048,
            compression="gzip",
            gzip_level=9,
        )
        balanced_cfg = core.OptimizerConfig(
            max_zoom=13,
            buildings_min_zoom=13,
            min_building_bbox_px=10,
            simplify_tolerance_px=0.5,
            drop_housenumbers=True,
            drop_urban_pois=True,
            languages=("fr", "en"),
            strip_3d_tags=True,
            strip_extra_tags=True,
            strip_feature_ids=True,
            target_extent=2048,
            compression="gzip",
            gzip_level=9,
        )
        nature_cfg = core.OptimizerConfig(
            max_zoom=13,
            buildings_min_zoom=16,
            drop_housenumbers=True,
            drop_urban_pois=True,
            languages=("fr",),
            strip_3d_tags=True,
            strip_extra_tags=True,
            strip_feature_ids=True,
            target_extent=2048,
            compression="gzip",
            gzip_level=9,
        )

        for region in ("france", "europe_west", "world"):
            r_raw = core.simulate_preset(region, raw_cfg)
            r_lossless = core.simulate_preset(region, lossless_cfg)
            r_balanced = core.simulate_preset(region, balanced_cfg)
            r_nature = core.simulate_preset(region, nature_cfg)

            self.assertAlmostEqual(r_raw["estimated_mb"], r_raw["original_mb"], delta=1.0)
            self.assertLess(r_lossless["estimated_mb"], r_raw["estimated_mb"])
            self.assertLess(r_balanced["estimated_mb"], r_lossless["estimated_mb"])
            self.assertLess(r_nature["estimated_mb"], r_balanced["estimated_mb"])
            self.assertEqual(r_lossless["visual_level"], "lossless")
            self.assertEqual(r_balanced["visual_level"], "near_invisible")
            self.assertEqual(r_nature["visual_level"], "visible")

    def test_inspect_estimate_and_optimize_real_pmtiles(self) -> None:
        with tempfile.TemporaryDirectory() as tmpdir:
            src_path = os.path.join(tmpdir, "sample.pmtiles")
            out_path = os.path.join(tmpdir, "sample-opt.pmtiles")
            _create_synthetic_pmtiles(src_path)

            # 1. Inspection
            info = core.inspect_pmtiles_file(src_path)
            self.assertEqual(info["min_zoom"], 12)
            self.assertEqual(info["max_zoom"], 14)
            self.assertEqual(info["metadata_name"], "FloraPin Test Archive")
            zooms = [z["zoom"] for z in info["by_zoom"]]
            self.assertEqual(zooms, [12, 13, 14])
            layer_names = {l["name"] for l in info["layers"]}
            self.assertIn("building", layer_names)
            self.assertIn("place", layer_names)
            self.assertIn("housenumber", layer_names)

            # 2. Estimation sur échantillon réel
            cfg = core.OptimizerConfig(
                max_zoom=13,
                buildings_min_zoom=13,
                min_building_bbox_px=12,
                simplify_tolerance_px=0.5,
                drop_housenumbers=True,
                drop_urban_pois=False,
                languages=("fr", "en"),
                keep_all_languages=False,
                strip_3d_tags=True,
                strip_extra_tags=True,
                strip_feature_ids=True,
                target_extent=2048,
                compression="gzip",
                gzip_level=9,
            )
            est = core.estimate_real_pmtiles(src_path, cfg)
            self.assertEqual(est["mode"], "real_file")
            self.assertGreater(est["saved_pct"], 25.0)

            # 3. Ré-encodage complet
            progress_events: List[Tuple[int, int]] = []
            res = core.optimize_pmtiles_file(
                src_path,
                out_path,
                cfg,
                progress_cb=lambda done, total, _in, _out: progress_events.append((done, total)),
            )
            self.assertTrue(os.path.isfile(out_path))
            self.assertTrue(progress_events)
            self.assertLess(os.path.getsize(out_path), os.path.getsize(src_path))
            self.assertGreater(res["saved_pct"], 30.0)

            # 4. Vérification stricte de l'archive PMTiles v3 résultante
            with open(out_path, "rb") as fh:
                out_header = core.read_header(fh)
                self.assertEqual(out_header.spec_version, 3)
                self.assertEqual(out_header.max_zoom, 13)
                self.assertEqual(out_header.min_zoom, 12)
                # 6 tuiles adressées conservées (2 en z12 + 3 en z13 + 1 de la frontière z13 clampée)
                self.assertEqual(out_header.addressed_tiles_count, 6)
                # Doublon z13 dédupliqué -> 5 contenus uniques au lieu de 6
                self.assertEqual(out_header.tile_contents_count, 5)

                fh.seek(out_header.json_metadata_offset)
                meta = json.loads(
                    core.decompress_bytes(
                        fh.read(out_header.json_metadata_bytes),
                        out_header.internal_compression,
                    ).decode("utf-8")
                )
                self.assertEqual(meta["maxzoom"], 13)

                entries = core.read_all_entries(fh, out_header)
                for e in entries:
                    z = core.tile_id_to_zoom(e.tile_id)
                    self.assertLessEqual(z, 13)
                    # Aucune tuile ne doit dépasser z13 même via run_length
                    self.assertLessEqual(core.tile_id_to_zoom(e.tile_id + e.run_length - 1), 13)

                    fh.seek(out_header.tile_data_offset + e.offset)
                    raw_mvt = core.decompress_bytes(fh.read(e.length), out_header.tile_compression)
                    layers = _decode_layer_details(raw_mvt)

                    # housenumber supprimée partout
                    self.assertNotIn("housenumber", layers)

                    if z == 12:
                        # keep_z13 / drop_micro coupe les bâtiments en z <= 12
                        self.assertNotIn("building", layers)
                    else:
                        # z13 : 12 bâtiments normaux conservés, 6 micro-cabanons filtrés
                        self.assertIn("building", layers)
                        b_info = layers["building"]
                        self.assertEqual(b_info["feature_count"], 12)
                        self.assertEqual(b_info["extent"], 2048)
                        self.assertFalse(b_info["has_ids"])
                        self.assertNotIn("render_height", b_info["keys"])
                        self.assertNotIn("colour", b_info["keys"])
                        self.assertNotIn("wikidata", b_info["keys"])
                        self.assertIn("class", b_info["keys"])

                    # Langues étrangères élaguées, fr/en conservées
                    self.assertIn("place", layers)
                    p_keys = set(layers["place"]["keys"])  # type: ignore[arg-type]
                    self.assertIn("name", p_keys)
                    self.assertIn("name:fr", p_keys)
                    self.assertIn("name:en", p_keys)
                    self.assertNotIn("name:ja", p_keys)
                    self.assertNotIn("name:ru", p_keys)
                    self.assertNotIn("name:de", p_keys)
                    self.assertNotIn("wikidata", p_keys)


    def test_rdp_simplification_and_hilbert_reader(self) -> None:
        # Vérifie que RDP conserve les points saillants et supprime les colinéaires.
        pts = [(0, 0), (10, 0), (20, 0), (30, 0), (30, 30), (0, 30)]
        simp = core._rdp_simplify(pts, eps_sq=1.0)
        self.assertEqual(simp, [(0, 0), (30, 0), (30, 30), (0, 30)])

        # Vérifie Hilbert zxy_to_tile_id sur z0, z1 et roundtrip PMTilesReader
        self.assertEqual(core.zxy_to_tile_id(0, 0, 0), 0)
        self.assertEqual(core.zxy_to_tile_id(1, 0, 0), 1)
        self.assertEqual(core.zxy_to_tile_id(1, 0, 1), 2)
        self.assertEqual(core.zxy_to_tile_id(1, 1, 1), 3)
        self.assertEqual(core.zxy_to_tile_id(1, 1, 0), 4)

        with tempfile.TemporaryDirectory() as tmpdir:
            src_path = os.path.join(tmpdir, "hilbert.pmtiles")
            _create_synthetic_pmtiles(src_path)
            reader = core.PMTilesReader(src_path)
            try:
                # Tuile absente -> None
                self.assertIsNone(reader.get_tile_mvt(0, 0, 0))
            finally:
                reader.close()


class TestLocalHttpServer(unittest.TestCase):
    def setUp(self) -> None:
        self.httpd = ThreadingHTTPServer(("127.0.0.1", 0), srv.OptimizerHandler)
        self.port = self.httpd.server_address[1]
        self.base_url = f"http://127.0.0.1:{self.port}"
        self.thread = threading.Thread(target=self.httpd.serve_forever, daemon=True)
        self.thread.start()

    def tearDown(self) -> None:
        self.httpd.shutdown()
        self.httpd.server_close()
        self.thread.join(timeout=2)

    def _get_json(self, path: str) -> Dict[str, object]:
        with urllib.request.urlopen(self.base_url + path, timeout=5) as resp:
            self.assertEqual(resp.status, 200)
            return json.loads(resp.read().decode("utf-8"))

    def _post_json(self, path: str, payload: Dict[str, object]) -> Dict[str, object]:
        headers = {"Content-Type": "application/json"}
        if getattr(self, "csrf_token", None):
            headers["X-FloraPin-Token"] = self.csrf_token
        req = urllib.request.Request(
            self.base_url + path,
            data=json.dumps(payload).encode("utf-8"),
            headers=headers,
            method="POST",
        )
        with urllib.request.urlopen(req, timeout=5) as resp:
            self.assertEqual(resp.status, 200)
            return json.loads(resp.read().decode("utf-8"))

    def test_http_endpoints_end_to_end(self) -> None:
        # GET /
        with urllib.request.urlopen(self.base_url + "/", timeout=5) as resp:
            self.assertEqual(resp.status, 200)
            html = resp.read().decode("utf-8")
            self.assertIn("FloraPin", html)
            self.assertIn("PMTiles", html)
            import re
            match = re.search(r'<meta name="florapin-token" content="([^"]+)">', html)
            self.assertIsNotNone(match)
            self.csrf_token = match.group(1)

        # GET /api/bootstrap
        boot = self._get_json("/api/bootstrap")
        self.assertIn("regions", boot)
        self.assertIn("capabilities", boot)
        self.assertIn("local_files", boot)
        self.assertTrue(boot["capabilities"]["gzip9"])

        # GET /vendor/maplibre-gl.js (si présent)
        if boot.get("has_maplibre"):
            with urllib.request.urlopen(self.base_url + "/vendor/maplibre-gl.js", timeout=5) as resp:
                self.assertEqual(resp.status, 200)
                self.assertGreater(len(resp.read()), 100000)

        # POST /api/preview (mode simulation)
        sim = self._post_json(
            "/api/preview",
            {
                "region_id": "europe_west",
                "max_zoom": 14,
                "buildings_mode": "keep_z13",
                "target_extent": 2048,
                "compression": "gzip9",
            },
        )
        self.assertEqual(sim["mode"], "simulation")
        self.assertLess(sim["estimated_mb"], sim["original_mb"])

        # POST /api/inspect + /api/preview (mode fichier réel) + /api/optimize
        with tempfile.TemporaryDirectory() as tmpdir:
            src_path = os.path.join(tmpdir, "in.pmtiles")
            out_path = os.path.join(tmpdir, "out.pmtiles")
            _create_synthetic_pmtiles(src_path)

            insp = self._post_json("/api/inspect", {"file_path": src_path})
            self.assertEqual(insp["max_zoom"], 14)

            prev = self._post_json(
                "/api/preview",
                {"file_path": src_path, "max_zoom": 13, "target_extent": 2048},
            )
            self.assertEqual(prev["mode"], "real_file")

            started = self._post_json(
                "/api/optimize",
                {
                    "input_path": src_path,
                    "output_path": out_path,
                    "max_zoom": 13,
                    "buildings_mode": "keep_z13",
                    "target_extent": 2048,
                    "compression": "gzip9",
                },
            )
            job_id = started["job_id"]
            self.assertTrue(job_id)

            final_job = None
            for _ in range(50):
                job = self._get_json(f"/api/job/{job_id}")
                if job["status"] in ("done", "error"):
                    final_job = job
                    break
                time.sleep(0.05)

            self.assertIsNotNone(final_job)
            self.assertEqual(final_job["status"], "done", msg=str(final_job.get("error")))
            self.assertTrue(os.path.isfile(out_path))
            self.assertLess(os.path.getsize(out_path), os.path.getsize(src_path))


if __name__ == "__main__":
    unittest.main()

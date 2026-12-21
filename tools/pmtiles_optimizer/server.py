#!/usr/bin/env python3
"""Serveur local pour l'interface interactive d'optimisation et prévisualisation PMTiles FloraPin.

Usage :
  python tools/pmtiles_optimizer/server.py
  (ou double-clic sur tools/pmtiles_optimizer/launch.bat)
"""

from __future__ import annotations

import argparse
import gzip
import hmac
import html
import json
import os
import re
import secrets
import sys
import threading
import urllib.parse
import uuid
import webbrowser
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from typing import Dict, List, Optional

HERE = os.path.dirname(os.path.abspath(__file__))
if HERE not in sys.path:
    sys.path.insert(0, HERE)

from pmtiles_core import (
    COMP_GZIP,
    COMP_NONE,
    COMP_UNKNOWN,
    REGION_PRESETS,
    OptimizerConfig,
    PMTilesReader,
    capabilities,
    decompress_bytes,
    estimate_real_pmtiles,
    inspect_pmtiles_file,
    optimize_mvt_tile,
    optimize_pmtiles_file,
    simulate_preset,
)

INDEX_HTML = os.path.join(HERE, "index.html")
VENDOR_DIR = os.path.join(HERE, "vendor")
DATA_DIR = os.path.join(HERE, "data")

_JOBS_LOCK = threading.Lock()
_JOBS: Dict[str, Dict[str, object]] = {}

_READERS_LOCK = threading.Lock()
_READERS: Dict[str, PMTilesReader] = {}

_TILE_ROUTE_RE = re.compile(r"^/tiles/(original|optimized)/(\d+)/(\d+)/(\d+)\.pbf$")
_MAX_JSON_BYTES = 1 * 1024 * 1024  # 1 Mio
_CSRF_HEADER = "X-FloraPin-Token"
_CSRF_TOKEN = secrets.token_urlsafe(32)


def _is_loopback_host(host_header: str, port: int) -> bool:
    if not host_header:
        return False
    allowed = {f"127.0.0.1:{port}", f"localhost:{port}"}
    return host_header.strip().lower() in allowed


def _is_loopback_origin(origin_header: Optional[str], port: int) -> bool:
    if not origin_header:
        return True
    allowed = {f"http://127.0.0.1:{port}", f"http://localhost:{port}"}
    return origin_header.strip().lower() in allowed


def _inject_csrf_token(raw_html: bytes, token: str) -> bytes:
    meta = f'<meta name="florapin-token" content="{html.escape(token, quote=True)}">'.encode("utf-8")
    marker = b"</head>"
    if marker in raw_html:
        return raw_html.replace(marker, meta + b"\n" + marker, 1)
    return meta + b"\n" + raw_html


def _get_reader(file_path: str) -> PMTilesReader:
    abs_path = os.path.abspath(file_path)
    st = os.stat(abs_path)
    with _READERS_LOCK:
        existing = _READERS.get(abs_path)
        if existing is not None:
            if existing.mtime == st.st_mtime and existing.size == st.st_size:
                return existing
            existing.close()
        reader = PMTilesReader(abs_path)
        _READERS[abs_path] = reader
        return reader


def _list_local_pmtiles() -> List[Dict[str, object]]:
    if not os.path.isdir(DATA_DIR):
        return []
    found: List[Dict[str, object]] = []
    for name in sorted(os.listdir(DATA_DIR)):
        if not name.lower().endswith(".pmtiles"):
            continue
        full = os.path.join(DATA_DIR, name)
        if not os.path.isfile(full):
            continue
        size_mb = round(os.path.getsize(full) / (1024 * 1024), 2)
        found.append({"name": name, "path": full, "size_mb": size_mb})
    return found


def _open_file_dialog(save: bool = False, initial: str = "") -> str:
    """Ouvre la boîte de dialogue Windows native via Tkinter."""
    import tkinter as tk
    from tkinter import filedialog

    root = tk.Tk()
    root.withdraw()
    try:
        root.attributes("-topmost", True)
    except Exception:
        pass
    try:
        if save:
            initialdir = os.path.dirname(initial) if initial else (DATA_DIR if os.path.isdir(DATA_DIR) else os.getcwd())
            initialfile = os.path.basename(initial) if initial else "france-florapin.pmtiles"
            path = filedialog.asksaveasfilename(
                title="Enregistrer le fichier PMTiles optimisé",
                defaultextension=".pmtiles",
                initialdir=initialdir,
                initialfile=initialfile,
                filetypes=[("Archives PMTiles", "*.pmtiles"), ("Tous les fichiers", "*.*")],
            )
        else:
            initialdir = DATA_DIR if os.path.isdir(DATA_DIR) else os.getcwd()
            path = filedialog.askopenfilename(
                title="Sélectionner une archive PMTiles",
                initialdir=initialdir,
                filetypes=[("Archives PMTiles", "*.pmtiles"), ("Tous les fichiers", "*.*")],
            )
        return path or ""
    finally:
        root.destroy()


class OptimizerHandler(BaseHTTPRequestHandler):
    def log_message(self, format: str, *args: object) -> None:
        return  # Garde la console propre

    def _send_json(self, status: int, payload: object) -> None:
        raw = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(raw)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(raw)

    def _send_tile(
        self,
        body: bytes,
        is_gzip: bool = False,
        extra_headers: Optional[Dict[str, str]] = None,
    ) -> None:
        self.send_response(HTTPStatus.OK)
        self.send_header("Content-Type", "application/x-protobuf")
        if is_gzip:
            self.send_header("Content-Encoding", "gzip")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        if extra_headers:
            for k, v in extra_headers.items():
                self.send_header(k, v)
        self.end_headers()
        self.wfile.write(body)

    def _read_json(self) -> Dict[str, object]:
        raw_length = self.headers.get("Content-Length", "0") or "0"
        length = int(raw_length)
        if length < 0:
            raise ValueError("Content-Length invalide.")
        if length > _MAX_JSON_BYTES:
            raise OverflowError("Corps JSON trop volumineux.")
        if length == 0:
            return {}
        raw = self.rfile.read(length)
        return json.loads(raw.decode("utf-8"))

    def _validate_request_origin(self, require_token: bool = False) -> Optional[tuple[int, str]]:
        port = self.server.server_address[1]
        if not _is_loopback_host(self.headers.get("Host", ""), port):
            return (HTTPStatus.FORBIDDEN, "En-tête Host non autorisé.")
        if not _is_loopback_origin(self.headers.get("Origin"), port):
            return (HTTPStatus.FORBIDDEN, "Origine cross-site refusée.")
        if require_token:
            supplied = (self.headers.get(_CSRF_HEADER) or "").strip()
            expected = getattr(self.server, "csrf_token", _CSRF_TOKEN)
            if not supplied or not hmac.compare_digest(supplied, expected):
                return (HTTPStatus.FORBIDDEN, "Jeton de session invalide ou manquant.")
        return None

    def do_GET(self) -> None:
        parsed = urllib.parse.urlsplit(self.path)
        path = parsed.path

        if path in ("/", "/index.html"):
            err = self._validate_request_origin(require_token=False)
            if err is not None:
                self._send_json(err[0], {"error": err[1]})
                return
            with open(INDEX_HTML, "rb") as fh:
                token = getattr(self.server, "csrf_token", _CSRF_TOKEN)
                body = _inject_csrf_token(fh.read(), token)
            self.send_response(HTTPStatus.OK)
            self.send_header("Content-Type", "text/html; charset=utf-8")
            self.send_header("Content-Length", str(len(body)))
            self.send_header("Cache-Control", "no-store")
            self.end_headers()
            self.wfile.write(body)
            return

        if path.startswith("/vendor/"):
            fname = os.path.basename(path[len("/vendor/") :])
            full = os.path.join(VENDOR_DIR, fname)
            if not fname or not os.path.isfile(full):
                self.send_error(HTTPStatus.NOT_FOUND)
                return
            ctype = "application/javascript; charset=utf-8" if fname.endswith(".js") else "text/css; charset=utf-8"
            with open(full, "rb") as fh:
                body = fh.read()
            self.send_response(HTTPStatus.OK)
            self.send_header("Content-Type", ctype)
            self.send_header("Content-Length", str(len(body)))
            self.send_header("Cache-Control", "public, max-age=86400")
            self.end_headers()
            self.wfile.write(body)
            return

        m = _TILE_ROUTE_RE.match(path)
        if m:
            self._handle_tile_request(m.group(1), int(m.group(2)), int(m.group(3)), int(m.group(4)), parsed.query)
            return

        if path == "/api/bootstrap":
            regions = [
                {
                    "id": rid,
                    "label": info["label"],
                    "base_mb": info["base_mb"],
                }
                for rid, info in REGION_PRESETS.items()
            ]
            self._send_json(
                HTTPStatus.OK,
                {
                    "regions": regions,
                    "capabilities": capabilities(),
                    "local_files": _list_local_pmtiles(),
                    "has_maplibre": os.path.isfile(os.path.join(VENDOR_DIR, "maplibre-gl.js")),
                },
            )
            return

        if path.startswith("/api/job/"):
            job_id = path.split("/api/job/", 1)[1]
            with _JOBS_LOCK:
                job = _JOBS.get(job_id)
            if not job:
                self._send_json(HTTPStatus.NOT_FOUND, {"error": "Tâche introuvable."})
                return
            self._send_json(HTTPStatus.OK, job)
            return

        self._send_json(HTTPStatus.NOT_FOUND, {"error": "Route introuvable."})

    def _handle_tile_request(self, variant: str, z: int, x: int, y: int, query_str: str) -> None:
        qs = urllib.parse.parse_qs(query_str)
        file_path = (qs.get("file") or [""])[0].strip()
        if not file_path or not os.path.isfile(file_path):
            self.send_response(HTTPStatus.NO_CONTENT)
            self.end_headers()
            return
        try:
            reader = _get_reader(file_path)
            raw_res = reader.get_tile_raw(z, x, y)
            if raw_res is None:
                self.send_response(HTTPStatus.NO_CONTENT)
                self.end_headers()
                return
            tile_bytes, tile_comp = raw_res

            if variant == "original":
                if tile_comp == COMP_GZIP:
                    self._send_tile(tile_bytes, is_gzip=True)
                elif tile_comp in (COMP_NONE, COMP_UNKNOWN):
                    self._send_tile(tile_bytes, is_gzip=False)
                else:
                    raw_mvt = decompress_bytes(tile_bytes, tile_comp)
                    self._send_tile(raw_mvt, is_gzip=False)
                return

            # variant == "optimized" : optimise la tuile MVT à la volée avec la config live !
            cfg_raw = (qs.get("cfg") or ["{}"])[0]
            cfg = OptimizerConfig.from_dict(json.loads(cfg_raw))
            if z > cfg.max_zoom:
                self.send_response(HTTPStatus.NO_CONTENT)
                self.end_headers()
                return

            raw_mvt = decompress_bytes(tile_bytes, tile_comp)
            opt_mvt = optimize_mvt_tile(raw_mvt, z, cfg)
            # Pour la prévisualisation rapide, on compresse en gzip-1 (le gain réel est mesuré dans /api/preview).
            gz_opt = gzip.compress(opt_mvt, compresslevel=1, mtime=0)
            self._send_tile(
                gz_opt,
                is_gzip=True,
                extra_headers={
                    "X-Orig-Raw-Bytes": str(len(raw_mvt)),
                    "X-Opt-Raw-Bytes": str(len(opt_mvt)),
                },
            )
        except Exception:
            self.send_response(HTTPStatus.NO_CONTENT)
            self.end_headers()

    def do_POST(self) -> None:
        err = self._validate_request_origin(require_token=True)
        if err is not None:
            self._send_json(err[0], {"error": err[1]})
            return
        ctype = (self.headers.get("Content-Type") or "").split(";", 1)[0].strip().lower()
        if ctype != "application/json":
            self._send_json(
                HTTPStatus.UNSUPPORTED_MEDIA_TYPE,
                {"error": "Content-Type application/json requis."},
            )
            return
        try:
            data = self._read_json()
        except OverflowError as exc:
            self._send_json(HTTPStatus.REQUEST_ENTITY_TOO_LARGE, {"error": str(exc)})
            return
        except Exception as exc:
            self._send_json(HTTPStatus.BAD_REQUEST, {"error": f"JSON invalide : {exc}"})
            return

        try:
            if self.path == "/api/preview":
                cfg = OptimizerConfig.from_dict(data)
                file_path = data.get("file_path")
                if isinstance(file_path, str) and file_path.strip():
                    result = estimate_real_pmtiles(file_path.strip(), cfg)
                else:
                    region_id = str(data.get("region_id", "france"))
                    result = simulate_preset(region_id, cfg)
                self._send_json(HTTPStatus.OK, result)
                return

            if self.path == "/api/inspect":
                file_path = str(data.get("file_path", "")).strip()
                result = inspect_pmtiles_file(file_path)
                self._send_json(HTTPStatus.OK, result)
                return

            if self.path == "/api/browse-open":
                path = _open_file_dialog(save=False)
                self._send_json(HTTPStatus.OK, {"path": path})
                return

            if self.path == "/api/browse-save":
                initial = str(data.get("initial", "")).strip()
                path = _open_file_dialog(save=True, initial=initial)
                self._send_json(HTTPStatus.OK, {"path": path})
                return

            if self.path == "/api/optimize":
                input_path = str(data.get("input_path", "")).strip()
                output_path = str(data.get("output_path", "")).strip()
                if not input_path or not output_path:
                    self._send_json(
                        HTTPStatus.BAD_REQUEST,
                        {"error": "Chemins d'entrée et de sortie requis."},
                    )
                    return
                if os.path.abspath(input_path) == os.path.abspath(output_path):
                    self._send_json(
                        HTTPStatus.BAD_REQUEST,
                        {"error": "Le fichier de sortie doit être différent du fichier source."},
                    )
                    return
                if not output_path.lower().endswith(".pmtiles"):
                    self._send_json(
                        HTTPStatus.BAD_REQUEST,
                        {"error": "Le fichier de sortie doit porter l'extension .pmtiles."},
                    )
                    return
                cfg = OptimizerConfig.from_dict(data)
                job_id = uuid.uuid4().hex[:12]
                with _JOBS_LOCK:
                    _JOBS[job_id] = {
                        "status": "running",
                        "done": 0,
                        "total": 0,
                        "written_bytes": 0,
                        "result": None,
                        "error": None,
                    }

                def worker() -> None:
                    def on_progress(done: int, total: int, _in_b: int, out_b: int) -> None:
                        with _JOBS_LOCK:
                            _JOBS[job_id]["done"] = done
                            _JOBS[job_id]["total"] = total
                            _JOBS[job_id]["written_bytes"] = out_b

                    try:
                        res = optimize_pmtiles_file(input_path, output_path, cfg, on_progress)
                        with _JOBS_LOCK:
                            _JOBS[job_id]["status"] = "done"
                            _JOBS[job_id]["result"] = res
                    except Exception as exc:
                        with _JOBS_LOCK:
                            _JOBS[job_id]["status"] = "error"
                            _JOBS[job_id]["error"] = str(exc)

                threading.Thread(target=worker, daemon=True).start()
                self._send_json(HTTPStatus.OK, {"job_id": job_id})
                return

            self._send_json(HTTPStatus.NOT_FOUND, {"error": "Route introuvable."})
        except Exception as exc:
            self._send_json(HTTPStatus.BAD_REQUEST, {"error": str(exc)})


def main() -> None:
    parser = argparse.ArgumentParser(description="Optimiseur PMTiles local FloraPin")
    parser.add_argument("--port", type=int, default=8765, help="Port HTTP local (défaut 8765)")
    parser.add_argument("--no-browser", action="store_true", help="Ne pas ouvrir le navigateur")
    args = parser.parse_args()

    server = ThreadingHTTPServer(("127.0.0.1", args.port), OptimizerHandler)
    server.csrf_token = _CSRF_TOKEN
    url = f"http://127.0.0.1:{args.port}"
    print(f"FloraPin PMTiles Optimizer prêt sur {url} (Ctrl+C pour quitter)")
    if not args.no_browser:
        webbrowser.open(url)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()
        with _READERS_LOCK:
            for r in _READERS.values():
                r.close()
            _READERS.clear()


if __name__ == "__main__":
    main()

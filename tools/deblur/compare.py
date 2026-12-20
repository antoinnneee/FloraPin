"""Comparaison hors application sur des extraits de fleurs à leur échelle native."""

import csv
import hashlib
import importlib.util
import json
import statistics
import time
import urllib.request
from pathlib import Path

import cv2
import numpy as np
import onnxruntime as ort
import torch
from PIL import Image
from skimage.metrics import peak_signal_noise_ratio, structural_similarity

ROOT = Path(__file__).resolve().parents[2]
CACHE = ROOT / "build/deblur"
OUT = ROOT / "dist/deblur"
RT = "https://raw.githubusercontent.com/ReaganWu/RT-Focuser/main/"
FILES = {
    "rt_focuser_model.py": (RT + "model/rt_focuser_model.py",
        "8581068490f3f44f4c9f2654fc800630d16bc50614dfb52c0e7c17e8ec35b6c1"),
    "rt.pth": (RT + "Pretrained_Weights/GoPro_RT_Focuser_Standard_256.pth",
        "6bc1310af51b2e47cf631c987ce7da1057aa469c3770d973195b2856014ad3fb"),
    "rt.onnx": (RT + "Pretrained_Weights/rt_focuser_wint8_afp16.onnx",
        "1943fa1f7dca041583d237ba66e7c89a272d3582b87f1b71dd143e84ff993d0e"),
    "restormer_arch.py": (
        "https://raw.githubusercontent.com/swz30/Restormer/main/basicsr/models/archs/restormer_arch.py",
        "3be243fa3c8e2cb2c9459eeac062b04d6084dbcc328292dae1c3e52ba6f7434a"),
    "restormer.pth": (
        "https://huggingface.co/deepinv/Restormer/resolve/main/single_image_defocus_deblurring.pth",
        "7dce451f33f8f5e0faf7c4e3996e5dcc1bd425ecd1ada99b0f9750e490fd4c9e"),
}
PHOTOS = {"anemone": "Anémone", "detail": "Fleurs bleues", "orchid": "Orchidée", "poppy": "Coquelicot"}
CASES = {"native": "Sans flou ajouté", "line5": "Bougé 5 px", "line11": "Bougé 11 px",
         "disk2": "Défocalisation simulée · rayon 2 px", "disk4": "Défocalisation simulée · rayon 4 px"}


def prepare():
    CACHE.mkdir(parents=True, exist_ok=True)
    for name, (url, digest) in FILES.items():
        path = CACHE / name
        if not path.exists():
            with urllib.request.urlopen(url, timeout=90) as response:
                data = response.read()
            if hashlib.sha256(data).hexdigest() != digest:
                raise ValueError(f"Téléchargement non conforme pour {name}")
            path.write_bytes(data)
        if hashlib.sha256(path.read_bytes()).hexdigest() != digest:
            raise ValueError(f"Empreinte incorrecte pour {name}")


def load_network(module, constructor, weights, device):
    spec = importlib.util.spec_from_file_location(module, CACHE / (module + ".py"))
    arch = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(arch)
    model = getattr(arch, constructor)()
    state = torch.load(CACHE / weights, map_location="cpu", weights_only=True)
    model.load_state_dict(state.get("params", state), strict=True)
    model.to(device).eval()

    return model


def load_model(module, constructor, weights, device):
    model = load_network(module, constructor, weights, device)

    def run(x):
        return model(torch.from_numpy(x).to(device)).cpu().numpy()

    return run


def samples():
    for flower in PHOTOS:
        path = ROOT / f"landing/public/img/flower-{flower}.webp"
        image = np.asarray(Image.open(path).convert("RGB"))
        y = {"detail": 350, "poppy": 195}.get(flower, 240)
        for case in CASES:
            if case == "native":
                degraded = image
            else:
                if case.startswith("line"):
                    kernel = np.ones((1, int(case[4:])), dtype=np.float32)
                else:
                    radius = int(case[4:])
                    u = np.arange(-radius, radius + 1) ** 2
                    kernel = (u[:, None] + u <= radius**2).astype(np.float32)
                degraded = cv2.filter2D(image, -1, kernel / kernel.sum())
            crop = np.s_[y-128:y+128, 112:368]
            yield flower, case, image[crop], degraded[crop]
        if flower == "detail":
            foreground = image[365:621, 60:316]
            yield flower, "foreground", foreground, foreground


def evaluate(ref, result):
    # Les bords de la tuile manquent de contexte pour les deux réseaux.
    a, b = (x[16:-16, 16:-16] for x in (ref, result))
    return {
        "psnr": None if np.array_equal(a, b) else round(peak_signal_noise_ratio(a, b, data_range=255), 3),
        "ssim": round(structural_similarity(a, b, data_range=255, channel_axis=2), 5),
        "mae": round(float(np.abs(a.astype(float) - b).mean()), 3),
    }


@torch.inference_mode()
def main():
    prepare()
    OUT.mkdir(parents=True, exist_ok=True)
    device = "cuda" if torch.cuda.is_available() else "cpu"
    options = ort.SessionOptions()
    options.intra_op_num_threads = 4
    session = ort.InferenceSession(str(CACHE / "rt.onnx"), options, providers=["CPUExecutionProvider"])
    models = {
        "onnx": lambda x: session.run(None, {"input": x.astype(np.float16)})[0],
        "rt": load_model("rt_focuser_model", "RT_Focuser_Standard", "rt.pth", device),
        "restormer": load_model("restormer_arch", "Restormer", "restormer.pth", device),
    }
    for run in models.values():
        run(np.full((1, 3, 256, 256), 0.5, dtype=np.float32))
    rows = []
    for flower, case, ref, blurred in samples():
        prefix = f"{flower}-{case}"
        Image.fromarray(ref).save(OUT / f"{prefix}-ref.png")
        x = np.ascontiguousarray(blurred.transpose(2, 0, 1)[None], dtype=np.float32) / 255
        for name, run in [("input", None), *models.items()]:
            result, ms = blurred, None
            if run:
                start = time.perf_counter()
                prediction = run(x)
                ms = round(1000 * (time.perf_counter() - start), 2)
                if prediction.shape != x.shape or not np.isfinite(prediction).all():
                    raise ValueError(f"Sortie inattendue pour {prefix} / {name}")
                rgb = prediction[0].transpose(1, 2, 0).astype(np.float32)
                result = np.rint(rgb.clip(0, 1) * 255).astype(np.uint8)
            Image.fromarray(result).save(OUT / f"{prefix}-{name}.png")
            rows.append(dict(flower=flower, case=case, model=name, ms=ms, **evaluate(ref, result)))
    with (OUT / "mesures.csv").open("w", newline="", encoding="utf-8") as file:
        writer = csv.DictWriter(file, fieldnames=rows[0])
        writer.writeheader()
        writer.writerows(rows)
    for name in models:
        print(name, "médiane (ms)", statistics.median(r["ms"] for r in rows if r["model"] == name))
    report = Path(__file__).with_name("report.html").read_text(encoding="utf-8")
    data = dict(rows=rows, photos=PHOTOS, cases=CASES,
                device=torch.cuda.get_device_name() if device == "cuda" else "CPU")
    (OUT / "index.html").write_text(report.replace("/*DATA*/", json.dumps(data)), encoding="utf-8")


if __name__ == "__main__":
    main()

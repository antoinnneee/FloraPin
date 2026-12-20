"""Reprendre un affinage FENet dans une copie indépendante."""
import argparse
import os
from pathlib import Path
import re
import shutil
import sys


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--project", type=Path, default=Path(__file__).resolve().parents[3] / "FloraPin-Enhance")
    parser.add_argument("--stage", type=int, choices=(81, 82, 83), default=81)
    parser.add_argument("--model", choices=("nano", "large"), default="nano")
    parser.add_argument("--run", default="suite", help="Nom de la copie à créer ou reprendre")
    parser.add_argument("--extra", type=int, help="Étapes supplémentaires pour une nouvelle copie")
    parser.add_argument("--lr-scale", type=float, help="Multiplicateur des taux initiaux du nouveau cycle")
    parser.add_argument("--every", type=int, default=500, help="Intervalle de validation et sauvegarde")
    parser.add_argument("--dry-run", action="store_true", help="Vérifier la reprise sans écrire")
    parser.add_argument("--from-run", help="Copie source à prolonger dans un nouveau --run")
    args = parser.parse_args()
    if args.from_run is not None and (not re.fullmatch(r"[A-Za-z0-9_-]+", args.from_run) or not args.extra):
        parser.error("--from-run nécessite un nom valide et --extra")
    if not re.fullmatch(r"[A-Za-z0-9_-]+", args.run):
        parser.error("Nom de copie invalide")
    if args.every < 1 or (args.extra is not None and args.extra < 1):
        parser.error("Les nombres d’étapes doivent être positifs")
    if args.lr_scale is not None and (not args.extra or not 0 < args.lr_scale <= 1):
        parser.error("--lr-scale nécessite --extra et une valeur dans ]0, 1]")
    root = args.project.resolve()
    if not (root / "enhance/refine.py").is_file():
        parser.error("Projet introuvable, préciser --project")
    os.chdir(root)
    sys.path.insert(0, str(root))
    import torch
    from enhance import refine as r

    if args.stage == 83:
        if args.model != "nano" or args.from_run or args.lr_scale:
            parser.error("V8.3 utilise Nano suite4 à 732250 étapes et son propre calendrier de taux")
        train83(args, parser, r, torch)
        return

    large = args.model == "large"
    name = next(n for n in r.lineage(args.stage) if n.endswith("-large") == large)
    source = Path("runs") / name
    folder = Path("runs") / (name + "-" + args.run + "-resume")
    existing = folder.exists()
    if existing and args.extra:
        parser.error("Copie existante. Omettre --extra et --lr-scale pour la reprendre ou changer --run")
    checkpoint = source
    if existing:
        checkpoint = folder
    elif args.from_run:
        checkpoint = Path("runs") / f"{name}-{args.from_run}-resume"
    for path in {source, checkpoint}:
        for file in ("last.pt", "best.pt"):
            if not (path / file).is_file():
                parser.error(f"Fichier manquant : {path / file}")
    original = torch.load(source / "last.pt", map_location="cpu", weights_only=True)["state"]["config"]
    job = r.Run(name, original["steps"], True, None, None, args.stage)
    job.folder = folder
    initial_rates = job.sched.base_lrs
    if checkpoint != source:
        ck = torch.load(checkpoint / "last.pt", map_location=r.DEVICE, weights_only=True)
        job.state = ck["state"]
        cfg = job.state["config"]
        if cfg != dict(original, name=checkpoint.name, steps=cfg["steps"]):
            parser.error("Configuration de la copie incompatible")
        for key in ("net", "ema", "optim", "sched", "scaler"):
            getattr(job, key).load_state_dict(ck[key])
        del ck
    start = job.state["step"]
    cfg = job.state["config"]
    cfg["name"] = folder.name
    if args.extra:
        cfg["steps"] = start + args.extra
        floor = job.sched.eta_min
        for group, base in zip(job.optim.param_groups, initial_rates):
            rate = max(floor, base * (args.lr_scale or 0.25))
            group["lr"] = group["initial_lr"] = rate
        job.sched = torch.optim.lr_scheduler.CosineAnnealingLR(job.optim, args.extra, eta_min=floor)
    end = cfg["steps"]
    print(f"{checkpoint.name} ({r.DEVICE}) : {start} -> {end} | {folder}", flush=True)
    if start >= end:
        print(f"Cycle terminé. Pour prolonger cette copie : --from-run {args.run} --run {args.run}-2 --extra 1000")
        return
    if args.dry_run:
        return

    from enhance import motion
    from enhance.wsp import flower_lists
    r.cv2.setNumThreads(1)
    torch.set_num_threads(3)
    torch.manual_seed(710)
    pools = r.extended(motion.banks(r.DEVICE))
    if args.stage == 82:
        from enhance.fresh_real import prepare
        real = torch.as_tensor(prepare(), device=r.DEVICE).permute(0, 1, 4, 2, 3)
        pools = (*pools[:2], real, pools[3])
    controls = (r.validation(list(r.selection())), r.realdata.controls(r.DEVICE),
                r.sidd.bank("validation", r.DEVICE).float() / 255, r.detail.controls(r.DEVICE),
                motion.controls(r.DEVICE, flower_lists()[0]))
    if not existing:
        folder.mkdir()
        shutil.copyfile(checkpoint / "best.pt", folder / "best.pt")
        job.state["phase"] = "Apprentissage"
        job.save()
    while job.state["step"] < end:
        job.train(pools, controls, min(end, job.state["step"] + args.every))


def train83(args, parser, r, torch):
    from enhance import v83
    name = "nano-v8.3-" + args.run
    folder = Path("runs") / name
    resume = folder.exists()
    if resume and not (folder / "last.pt").is_file():
        parser.error(f"Sauvegarde absente dans {folder}, choisir un autre --run")
    config, train, val = v83.inputs()
    steps = args.extra or 50000
    if resume:
        state = torch.load(folder / "last.pt", map_location="cpu", weights_only=True)["state"]
        steps = state["config"]["steps"]
        if args.extra and args.extra != steps:
            parser.error("Durée différente du cycle existant, omettre --extra")
        if not (folder / "best.pt").is_file():
            parser.error("Meilleur modèle V8.3 absent")
    print(f"{v83.PARENT} (732250) -> {name} | {steps} étapes | {len(train)} nouvelles paires", flush=True)
    if args.dry_run:
        if resume:
            r.Run(name, steps, True, None, None, 83, (config, train))
        else:
            r.load(Path("runs") / v83.PARENT / "best.pt", r.DEVICE)
        return
    from enhance import motion
    from enhance.wsp import flower_lists
    r.cv2.setNumThreads(1)
    torch.set_num_threads(3)
    torch.manual_seed(83)
    pools = r.extended(motion.banks(r.DEVICE))
    controls = (r.validation(list(r.selection())), r.realdata.controls(r.DEVICE),
                r.sidd.bank("validation", r.DEVICE).float() / 255, r.detail.controls(r.DEVICE),
                motion.controls(r.DEVICE, flower_lists()[0]), v83.validation(val, r.DEVICE))
    job = r.Run(name, steps, resume, pools, controls, 83, (config, train))
    while job.state["step"] < steps:
        job.train(pools, controls, min(steps, job.state["step"] + args.every))
    print(f"Cycle terminé, meilleur point V8.3 à {job.state['best']['step']} étapes")


if __name__ == "__main__":
    main()

#!/usr/bin/env python3
"""Fast iteration scorecard: compare a Merona render directory against LR exports.

Unlike scorecard.py this is optimised for the tuning loop: it downsamples to
--max-dim (default 960), runs pairs in parallel, and prints the aggregate.

    score_dir.py --root ~/Downloads/merona-color-bench --merona /tmp/opencode/itA
"""
from __future__ import annotations

import argparse
import csv
import json
import sys
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

import numpy as np
from PIL import Image

sys.path.insert(0, str(Path(__file__).resolve().parent))
from metrics import BANDS, metrics  # noqa: E402


def load(path: Path, max_dim: int) -> np.ndarray:
    im = Image.open(path).convert("RGB")
    im.thumbnail((max_dim, max_dim), Image.LANCZOS)
    return np.asarray(im, np.float32) / 255.0


def one(args) -> dict | None:
    root, merona, pid, sid, category, max_dim = args
    ref_dir = Path(root) / "reference_exports" / pid
    lp = ref_dir / f"{sid}.jpg"
    if not lp.exists():
        # the reference editor appends " (1)", " (2)"… when a name collides on device. The
        # benchmark README promises filenames do not matter, so match on the id prefix.
        matches = sorted(ref_dir.glob(f"{sid} *.jpg")) if ref_dir.is_dir() else []
        if not matches:
            return None
        lp = matches[0]
    cp = Path(merona) / pid / f"{sid}.png"
    if not cp.exists():
        cp = Path(merona) / pid / f"{sid}.jpg"
    if not cp.exists():
        return None
    ref = load(lp, max_dim)
    cand = load(cp, max_dim)
    if ref.shape != cand.shape:
        ci = Image.fromarray((cand * 255).astype(np.uint8)).resize(
            (ref.shape[1], ref.shape[0]), Image.LANCZOS)
        cand = np.asarray(ci, np.float32) / 255.0
    m = metrics(ref, cand)
    m.update({"preset": pid, "sample": sid, "category": category})
    return m


def agg(group: list[dict]) -> dict:
    out = {k: float(np.mean([x[k] for x in group]))
           for k in ["mae", "rmse", "psnr", "ssim_luma", "de2000_mean", "de2000_median",
                     "de2000_p95", "luma_bias"]}
    out["rgb_bias"] = [float(np.mean([x["rgb_bias"][i] for x in group])) for i in range(3)]
    out["sharpness"] = float(np.mean([x["edges"]["sharpness_ratio"] for x in group]))
    out["deciles"] = []
    for b in range(10):
        vals = [x["luma_deciles"][b]["luma_residual"] for x in group
                if x["luma_deciles"][b].get("luma_residual") is not None]
        out["deciles"].append(float(np.mean(vals)) if vals else 0.0)
    out["de_deciles"] = []
    for b in range(10):
        vals = [x["luma_deciles"][b]["de2000"] for x in group
                if x["luma_deciles"][b].get("de2000") is not None]
        out["de_deciles"].append(float(np.mean(vals)) if vals else 0.0)
    out["hues"] = {}
    for name, _ in BANDS:
        vals = []
        for x in group:
            v = next((v for v in x["hue_bands"] if v["band"] == name), None)
            if v and v.get("de2000") is not None:
                vals.append(v)
        out["hues"][name] = (
            float(np.mean([v["de2000"] for v in vals])) if vals else 0.0,
            float(np.mean([v["luma_residual"] for v in vals])) if vals else 0.0,
        )
    skin = [x["skin"] for x in group if x.get("skin")]
    out["skin"] = (
        (float(np.mean([s["de2000"] for s in skin])),
         float(np.mean([s["luma_residual"] for s in skin]))) if skin else None
    )
    dec_rmse = float(np.sqrt(np.mean([d * d for d in out["deciles"]])))
    hue_de = float(np.mean([v[0] for v in out["hues"].values() if v[0] > 0]))
    out["hue_de2000"] = hue_de
    out["decile_luma_rmse"] = dec_rmse
    out["composite"] = 0.55 * out["de2000_mean"] + 0.25 * dec_rmse + 0.20 * hue_de
    return out


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default=str(Path.home() / "Downloads" / "merona-color-bench"))
    ap.add_argument("--merona", required=True)
    ap.add_argument("--max-dim", type=int, default=960)
    ap.add_argument("--json")
    ap.add_argument("--workers", type=int, default=8)
    ap.add_argument(
        "--samples",
        default="",
        help="comma-separated sample ids to score (holdout validation); default all",
    )
    ap.add_argument(
        "--presets",
        default="",
        help="comma-separated preset ids to score; default all",
    )
    args = ap.parse_args()
    root = Path(args.root).expanduser()
    samples = list(csv.DictReader(open(root / "manifest.csv")))
    presets = list(csv.DictReader(open(root / "preset_manifest.csv")))
    if args.samples:
        keep = {x.strip() for x in args.samples.split(",") if x.strip()}
        samples = [s for s in samples if s["sample_id"] in keep]
    if args.presets:
        keep = {x.strip() for x in args.presets.split(",") if x.strip()}
        presets = [p for p in presets if p["preset_id"] in keep]
    if not samples or not presets:
        raise SystemExit("empty selection")
    jobs = [(str(root), args.merona, p["preset_id"], s["sample_id"], s["category"], args.max_dim)
            for p in presets for s in samples]
    with ProcessPoolExecutor(max_workers=args.workers) as ex:
        res = [r for r in ex.map(one, jobs, chunksize=2) if r is not None]
    if not res:
        raise SystemExit("no pairs")
    pids = [p["preset_id"] for p in presets]
    overall = agg(res)
    per_preset = {p: agg([x for x in res if x["preset"] == p]) for p in pids}
    result = {"overall": overall, "per_preset": per_preset, "pairs": res}
    if args.json:
        Path(args.json).write_text(json.dumps(result, indent=2))
    print(f"OVERALL n={len(res)} dE {overall['de2000_mean']:.3f} MAE {overall['mae']:.2f} "
          f"luma {overall['luma_bias']:+.2f} SSIM {overall['ssim_luma']:.4f} "
          f"comp {overall['composite']:.3f} sharp {overall['sharpness']:.3f}")
    print("deciles", " ".join(f"{x:+.1f}" for x in overall["deciles"]))
    print("de_dec  ", " ".join(f"{x:.1f}" for x in overall["de_deciles"]))
    print("hues   ", " ".join(f"{k}:{v[0]:.1f}/{v[1]:+.1f}" for k, v in overall["hues"].items()))
    print("skin   ", overall["skin"])
    for p, a in per_preset.items():
        print(f"{p:18s} dE {a['de2000_mean']:5.2f} MAE {a['mae']:5.2f} luma {a['luma_bias']:+5.1f} "
              f"comp {a['composite']:5.2f} dec {' '.join(f'{x:+.0f}' for x in a['deciles'])}")


if __name__ == "__main__":
    main()

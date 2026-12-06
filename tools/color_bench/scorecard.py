#!/usr/bin/env python3
"""Pair the reference editor exports with Merona renders and produce the colour scorecard.

Expected root layout (the benchmark pack):

    samples/<sample_id>.jpg
    merona_exports/<preset_id>/<sample_id>.png   (or .jpg)
    reference_exports/<preset_id>/<any name>.jpg
    reference_exports/_neutral/<any name>.jpg   (optional)

the reference editor filenames are matched to sample ids by image structure (gradient
correlation), so automatic LR filenames are fine. A filename stem match is
preferred when present.

Usage:
    scorecard.py --root ~/Downloads/merona-color-bench --label "0.8.19 baseline"
"""
from __future__ import annotations

import argparse
import csv
import json
import re
from collections import defaultdict
from pathlib import Path

import numpy as np
from PIL import Image
from scipy.ndimage import gaussian_filter, sobel

from metrics import BANDS, luma, metrics


def fingerprint(path: Path) -> np.ndarray:
    """Structure-only fingerprint: blurred luma gradients at 48x48, unit norm."""
    im = Image.open(path).convert("L").resize((48, 48), Image.LANCZOS)
    a = np.asarray(im, dtype=np.float32) / 255.0
    a = gaussian_filter(a, 0.7)
    gx, gy = sobel(a, 0), sobel(a, 1)
    g = np.hypot(gx, gy)
    g = gaussian_filter(g, 0.6)
    g -= g.mean()
    n = np.linalg.norm(g)
    return (g / n).ravel() if n > 1e-6 else g.ravel()


def pair_exports(root: Path, preset: str, sample_ids: list[str]) -> dict[str, Path]:
    ref_dir = root / "reference_exports" / preset
    out: dict[str, Path] = {}
    if not ref_dir.exists():
        return out
    fps = {sid: fingerprint(root / "samples" / f"{sid}.jpg") for sid in sample_ids}
    for f in sorted(ref_dir.iterdir()):
        if f.suffix.lower() not in {".jpg", ".jpeg", ".png", ".webp", ".heic"}:
            continue
        stem = f.stem
        # Prefer a filename hit (covers the common case where LR keeps the name).
        hit = next((sid for sid in sample_ids if stem == sid or stem.startswith(sid + "-") or stem.startswith(sid + "_")), None)
        if hit is None:
            fp = fingerprint(f)
            scores = {sid: float(np.dot(fp, v)) for sid, v in fps.items()}
            hit, score = max(scores.items(), key=lambda kv: kv[1])
            if score < 0.45:
                print(f"  ?? {preset}/{f.name}: best {hit} corr={score:.2f}, skipped")
                continue
        if hit in out:
            print(f"  !! duplicate {preset}/{hit}: keeping {out[hit].name}, ignoring {f.name}")
            continue
        out[hit] = f
    return out


def merona_file(root: Path, preset: str, sid: str) -> Path | None:
    for ext in (".png", ".jpg", ".jpeg"):
        p = root / "merona_exports" / preset / f"{sid}{ext}"
        if p.exists():
            return p
    return None


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default=str(Path.home() / "Downloads" / "merona-color-bench"))
    ap.add_argument("--label", default="current")
    ap.add_argument("--json", default=None)
    ap.add_argument("--markdown", default=None)
    args = ap.parse_args()

    root = Path(args.root).expanduser()
    samples = list(csv.DictReader(open(root / "manifest.csv")))
    presets = list(csv.DictReader(open(root / "preset_manifest.csv")))
    sample_ids = [s["sample_id"] for s in samples]
    by_sample = {s["sample_id"]: s for s in samples}

    pairs: list[dict] = []
    for p in presets:
        pid = p["preset_id"]
        matched = pair_exports(root, pid, sample_ids)
        if not matched:
            print(f"{pid}: no the reference editor exports")
            continue
        for sid, ref_path in sorted(matched.items()):
            c_path = merona_file(root, pid, sid)
            if c_path is None:
                print(f"  missing Merona render for {pid}/{sid}")
                continue
            ref, cand = np.asarray(Image.open(ref_path).convert("RGB"), np.float32) / 255.0, None
            cim = Image.open(c_path).convert("RGB")
            if cim.size != (ref.shape[1], ref.shape[0]):
                cim = cim.resize((ref.shape[1], ref.shape[0]), Image.LANCZOS)
            cand = np.asarray(cim, np.float32) / 255.0
            m = metrics(ref, cand)
            m.update({
                "preset": pid,
                "sample": sid,
                "category": by_sample[sid]["category"],
                "reference_file": str(ref_path.relative_to(root)),
                "merona_file": str(c_path.relative_to(root)),
            })
            pairs.append(m)
        print(f"{pid}: {len(matched)} pairs")

    if not pairs:
        raise SystemExit("no complete pairs found")

    # Aggregate.
    def mean(key: str) -> float:
        return float(np.mean([p[key] for p in pairs]))

    def agg(group: list[dict]) -> dict:
        out = {
            "pairs": len(group),
            "mae": float(np.mean([p["mae"] for p in group])),
            "rmse": float(np.mean([p["rmse"] for p in group])),
            "psnr": float(np.mean([p["psnr"] for p in group])),
            "ssim_luma": float(np.mean([p["ssim_luma"] for p in group])),
            "de2000_mean": float(np.mean([p["de2000_mean"] for p in group])),
            "de2000_median": float(np.mean([p["de2000_median"] for p in group])),
            "de2000_p95": float(np.mean([p["de2000_p95"] for p in group])),
            "luma_bias": float(np.mean([p["luma_bias"] for p in group])),
            "rgb_bias": [float(np.mean([p["rgb_bias"][i] for p in group])) for i in range(3)],
            "sharpness_ratio": float(np.mean([p["edges"]["sharpness_ratio"] for p in group])),
            "luma_deciles": [],
            "hue_bands": [],
            "skin": {},
        }
        for b in range(10):
            vals = [p["luma_deciles"][b] for p in group if p["luma_deciles"][b].get("luma_residual") is not None]
            out["luma_deciles"].append({
                "bin": b,
                "luma_residual": float(np.mean([v["luma_residual"] for v in vals])) if vals else None,
                "de2000": float(np.mean([v["de2000"] for v in vals])) if vals else None,
            })
        for name, _ in BANDS:
            vals = [next(x for x in p["hue_bands"] if x["band"] == name) for p in group]
            vals = [v for v in vals if v.get("de2000") is not None]
            out["hue_bands"].append({
                "band": name,
                "de2000": float(np.mean([v["de2000"] for v in vals])) if vals else None,
                "luma_residual": float(np.mean([v["luma_residual"] for v in vals])) if vals else None,
            })
        skin = [p["skin"] for p in group if p.get("skin")]
        if skin:
            out["skin"] = {
                "de2000": float(np.mean([s["de2000"] for s in skin])),
                "luma_residual": float(np.mean([s["luma_residual"] for s in skin])),
            }
        # Transparent composite: 55% global dE, 25% decile luma RMSE, 20% mean hue dE.
        dec_rmse = float(np.sqrt(np.mean([(d["luma_residual"] or 0.0) ** 2 for d in out["luma_deciles"]])))
        hue_vals = [h["de2000"] for h in out["hue_bands"] if h["de2000"] is not None]
        hue_de = float(np.mean(hue_vals)) if hue_vals else 0.0
        out["composite_gap"] = 0.55 * out["de2000_mean"] + 0.25 * dec_rmse + 0.20 * hue_de
        out["decile_luma_rmse"] = dec_rmse
        out["hue_de2000"] = hue_de
        return out

    overall = agg(pairs)
    per_preset = {p["preset_id"]: agg([x for x in pairs if x["preset"] == p["preset_id"]]) for p in presets}
    per_category = {c: agg([x for x in pairs if x["category"] == c]) for c in sorted({x["category"] for x in pairs})}

    result = {
        "label": args.label,
        "overall": overall,
        "per_preset": per_preset,
        "per_category": per_category,
        "pairs": pairs,
    }
    jpath = Path(args.json) if args.json else root / f"scorecard-{re.sub(r'[^A-Za-z0-9]+', '-', args.label)}.json"
    jpath.write_text(json.dumps(result, indent=2))
    print(f"\nwrote {jpath}")

    # CSV, one row per pair.
    cpath = jpath.with_suffix(".csv")
    with open(cpath, "w", newline="") as f:
        w = csv.writer(f)
        w.writerow(["preset", "sample", "category", "mae", "rmse", "psnr", "ssim", "de_mean",
                    "de_median", "de_p95", "luma_bias", "r_bias", "g_bias", "b_bias", "sharpness"])
        for p in pairs:
            w.writerow([p["preset"], p["sample"], p["category"], f"{p['mae']:.3f}", f"{p['rmse']:.3f}",
                        f"{p['psnr']:.3f}", f"{p['ssim_luma']:.4f}", f"{p['de2000_mean']:.3f}",
                        f"{p['de2000_median']:.3f}", f"{p['de2000_p95']:.3f}", f"{p['luma_bias']:.3f}",
                        *[f"{v:.3f}" for v in p["rgb_bias"]], f"{p['edges']['sharpness_ratio']:.4f}"])
    print(f"wrote {cpath}")

    print(f"\n=== {args.label}: {len(pairs)} pairs ===")
    print(f"overall  dE {overall['de2000_mean']:.2f}  MAE {overall['mae']:.2f}  "
          f"luma bias {overall['luma_bias']:+.2f}  SSIM {overall['ssim_luma']:.4f}  "
          f"composite {overall['composite_gap']:.2f}")
    print(f"worst hue: " + ", ".join(
        f"{h['band']} {h['de2000']:.1f}" for h in sorted(overall["hue_bands"], key=lambda h: -(h["de2000"] or 0))[:3]))
    print(f"decile residuals: " + " ".join(
        f"{d['luma_residual']:+.0f}" for d in overall["luma_deciles"] if d["luma_residual"] is not None))
    for pid, a in per_preset.items():
        print(f"  {pid:18s} dE {a['de2000_mean']:5.2f}  MAE {a['mae']:5.2f}  luma {a['luma_bias']:+5.1f}  "
              f"composite {a['composite_gap']:5.2f}  n={a['pairs']}")

    if args.markdown:
        md = [f"## {args.label}", "",
              f"Pairs: **{len(pairs)}** · overall ΔE2000 **{overall['de2000_mean']:.2f}** · "
              f"MAE **{overall['mae']:.2f}/255** · luma bias **{overall['luma_bias']:+.2f}** · "
              f"SSIM **{overall['ssim_luma']:.4f}** · composite gap **{overall['composite_gap']:.2f}**", "",
              "| preset | pairs | ΔE2000 | MAE | luma bias | composite |", "|---|---:|---:|---:|---:|---:|"]
        for pid, a in per_preset.items():
            md.append(f"| {pid} | {a['pairs']} | {a['de2000_mean']:.2f} | {a['mae']:.2f} | {a['luma_bias']:+.2f} | {a['composite_gap']:.2f} |")
        md += ["", "| hue band | ΔE2000 | luma residual |", "|---|---:|---:|"]
        for h in overall["hue_bands"]:
            if h["de2000"] is not None:
                md.append(f"| {h['band']} | {h['de2000']:.2f} | {h['luma_residual']:+.2f} |")
        md += ["", "| luma decile | residual | ΔE2000 |", "|---|---:|---:|"]
        for d in overall["luma_deciles"]:
            if d["luma_residual"] is not None:
                md.append(f"| {d['bin']} | {d['luma_residual']:+.2f} | {d['de2000']:.2f} |")
        Path(args.markdown).write_text("\n".join(md) + "\n")
        print(f"wrote {args.markdown}")


if __name__ == "__main__":
    main()

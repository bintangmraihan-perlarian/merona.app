#!/usr/bin/env python3
"""Colour-benchmark metrics for Merona vs the reference editor.

All inputs are sRGB 8-bit images. The scorecard is deliberately signed where it
matters: a positive luma residual means Merona is brighter than the reference editor.

Usage:
    metrics.py REFERENCE.png CANDIDATE.png [--json out.json]
"""
from __future__ import annotations

import argparse
import json
import sys

import numpy as np
from PIL import Image
from scipy.ndimage import gaussian_filter, sobel
from skimage.color import deltaE_ciede2000, rgb2hsv, rgb2lab
from skimage.metrics import structural_similarity

BANDS = [("red", 0), ("orange", 45), ("yellow", 90), ("green", 135),
         ("aqua", 180), ("blue", 225), ("purple", 270), ("magenta", 315)]


def load(path: str) -> np.ndarray:
    return np.asarray(Image.open(path).convert("RGB"), dtype=np.float32) / 255.0


def luma(rgb: np.ndarray) -> np.ndarray:
    return 0.2126 * rgb[..., 0] + 0.7152 * rgb[..., 1] + 0.0722 * rgb[..., 2]


def metrics(ref: np.ndarray, cand: np.ndarray) -> dict:
    if ref.shape != cand.shape:
        raise SystemExit(f"shape mismatch: {ref.shape} vs {cand.shape}")
    d = (cand - ref) * 255.0
    absd = np.abs(d)
    mse = float((d ** 2).mean())
    psnr = 99.0 if mse == 0 else float(10.0 * np.log10(255.0 ** 2 / mse))
    ssim_l = float(structural_similarity(luma(ref), luma(cand), data_range=1.0))
    lab_ref, lab_cand = rgb2lab(ref), rgb2lab(cand)
    de = deltaE_ciede2000(lab_ref, lab_cand)
    y_ref, y_cand = luma(ref), luma(cand)

    out: dict = {
        "pixels": int(ref.shape[0] * ref.shape[1]),
        "mae": float(absd.mean()),
        "rmse": float(np.sqrt(mse)),
        "psnr": psnr,
        "ssim_luma": ssim_l,
        "de2000_mean": float(de.mean()),
        "de2000_median": float(np.median(de)),
        "de2000_p95": float(np.percentile(de, 95)),
        "luma_bias": float((y_cand - y_ref).mean() * 255.0),
        "rgb_bias": [float((cand[..., i] - ref[..., i]).mean() * 255.0) for i in range(3)],
        "luma_deciles": [],
        "hue_bands": [],
        "skin": {},
        "edges": {},
    }

    # Signed luma residual in reference-luminance deciles, plus ΔE per decile.
    dec = np.clip((y_ref * 10).astype(np.int32), 0, 9)
    for b in range(10):
        m = dec == b
        if not m.any():
            out["luma_deciles"].append({"bin": b, "count": 0})
            continue
        out["luma_deciles"].append({
            "bin": b,
            "count": int(m.sum()),
            "luma_residual": float((y_cand[m] - y_ref[m]).mean() * 255.0),
            "de2000": float(de[m].mean()),
            "rgb_bias": [float((cand[..., i][m] - ref[..., i][m]).mean() * 255.0) for i in range(3)],
        })

    hsv = rgb2hsv(ref)
    hue = hsv[..., 0] * 360.0
    sat, val = hsv[..., 1], hsv[..., 2]
    chroma_mask = (sat > 0.15) & (val > 0.08)
    for name, centre in BANDS:
        delta = np.abs(((hue - centre + 180) % 360) - 180)
        m = chroma_mask & (delta < 22.5)
        if m.sum() < 50:
            out["hue_bands"].append({"band": name, "count": int(m.sum())})
            continue
        out["hue_bands"].append({
            "band": name,
            "count": int(m.sum()),
            "de2000": float(de[m].mean()),
            "luma_residual": float((y_cand[m] - y_ref[m]).mean() * 255.0),
            "rgb_bias": [float((cand[..., i][m] - ref[..., i][m]).mean() * 255.0) for i in range(3)],
        })

    skin = (hue >= 12) & (hue <= 48) & (sat >= 0.15) & (sat <= 0.70) & (val >= 0.18)
    if skin.sum() > 50:
        out["skin"] = {
            "count": int(skin.sum()),
            "de2000": float(de[skin].mean()),
            "luma_residual": float((y_cand[skin] - y_ref[skin]).mean() * 255.0),
            "rgb_bias": [float((cand[..., i][skin] - ref[..., i][skin]).mean() * 255.0) for i in range(3)],
        }

    g_ref = np.hypot(sobel(y_ref, 0), sobel(y_ref, 1))
    g_cand = np.hypot(sobel(y_cand, 0), sobel(y_cand, 1))
    hi = g_ref > np.percentile(g_ref, 90)
    lo = g_ref < np.percentile(g_ref, 50)
    out["edges"] = {
        "sharpness_ratio": float(g_cand[hi].mean() / max(g_ref[hi].mean(), 1e-9)),
        "edge_luma_ratio": float(y_cand[hi].mean() / max(y_ref[hi].mean(), 1e-9)),
        "flat_hp_ref": float((y_ref - gaussian_filter(y_ref, 1.5))[lo].std() * 255.0),
        "flat_hp_cand": float((y_cand - gaussian_filter(y_cand, 1.5))[lo].std() * 255.0),
    }
    return out


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("reference")
    ap.add_argument("candidate")
    ap.add_argument("--json")
    args = ap.parse_args()
    ref, cand = load(args.reference), load(args.candidate)
    m = metrics(ref, cand)
    if args.json:
        with open(args.json, "w") as f:
            json.dump(m, f, indent=2)
    print(f"pixels       {m['pixels']}")
    print(f"MAE          {m['mae']:.2f}/255")
    print(f"RMSE         {m['rmse']:.2f}/255")
    print(f"PSNR         {m['psnr']:.2f} dB")
    print(f"SSIM (luma)  {m['ssim_luma']:.4f}")
    print(f"dE2000       mean {m['de2000_mean']:.2f}  median {m['de2000_median']:.2f}  p95 {m['de2000_p95']:.2f}")
    print(f"luma bias    {m['luma_bias']:+.2f}/255")
    print(f"RGB bias     {m['rgb_bias'][0]:+.2f} {m['rgb_bias'][1]:+.2f} {m['rgb_bias'][2]:+.2f}")
    print("luma deciles (ref luma -> residual / dE):")
    for b in m["luma_deciles"]:
        if b.get("count"):
            print(f"  {b['bin']}: {b['luma_residual']:+6.2f} / {b['de2000']:5.2f}  n={b['count']}")
    print("hue bands (dE / luma residual):")
    for b in m["hue_bands"]:
        if b.get("count"):
            print(f"  {b['band']:8s} {b['de2000']:5.2f} / {b['luma_residual']:+6.2f}  n={b['count']}")
    if m["skin"]:
        print(f"skin         dE {m['skin']['de2000']:.2f}  luma {m['skin']['luma_residual']:+.2f}")
    print(f"sharpness    {m['edges']['sharpness_ratio']:.3f}x edges, "
          f"flat high-pass {m['edges']['flat_hp_ref']:.2f} -> {m['edges']['flat_hp_cand']:.2f}")


if __name__ == "__main__":
    main()

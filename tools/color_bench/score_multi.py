#!/usr/bin/env python3
"""Multi-metric re-score of saved Merona renders against the reference editor exports.

Diagnostic for the question "is the CIEDE2000 gap a metric artefact?": scores
the same pairs with CAM16-UCS DE', BT.2124 DE ITP, a chroma-weighted DE2000 and
a high-chroma subset. It does not render or change the pipeline.

Requires ``colour-science`` in addition to the scorecard deps:

    pip install colour-science

    score_multi.py --merona /tmp/opencode/s_full_c1 --json /tmp/opencode/m.json

Pair selection and downscaling match ``score_dir.py`` (960 px longest edge,
LANCZOS) so ``de00`` reproduces the published scorecard.
"""
from __future__ import annotations

import argparse
import csv
import json
import warnings
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

import numpy as np
import colour
from PIL import Image
from scipy.stats import spearmanr
from skimage.color import deltaE_ciede2000, rgb2lab
from colour.appearance.cam16 import InductionFactors_CAM16

warnings.filterwarnings("ignore")

MAX_DIM = 960
# sRGB / D65 viewing conditions for CAM16-UCS.
XYZ_W = np.array([95.047, 100.0, 108.883])
L_A = 64.0 / np.pi  # ~20.37, colour-science's default sRGB adaptation luminance
Y_B = 20.0
ITP_PEAK = 10000.0  # BT.2100 PQ peak luminance, cd/m^2


def load(path: Path) -> np.ndarray:
    im = Image.open(path).convert("RGB")
    im.thumbnail((MAX_DIM, MAX_DIM), Image.LANCZOS)
    return np.asarray(im, np.float32) / 255.0


def cam16_ucs(rgb: np.ndarray) -> np.ndarray:
    xyz = colour.sRGB_to_XYZ(rgb) * 100.0
    cam = colour.XYZ_to_CAM16(
        xyz, XYZ_W, L_A, Y_B,
        InductionFactors_CAM16(F=1.0, c=0.69, N_c=1.0))
    return colour.JMh_CAM16_to_CAM16UCS(
        np.stack([cam.J, cam.M, cam.h], axis=-1))


def itp(rgb: np.ndarray) -> np.ndarray:
    """sRGB -> BT.2020 -> ICtCp, PQ encoded at the BT.2100 10000 cd/m2 peak."""
    rgb2020 = colour.RGB_to_RGB(
        rgb, colour.RGB_COLOURSPACES["sRGB"],
        colour.RGB_COLOURSPACES["ITU-R BT.2020"], chromatic_adaptation_transform=None)
    return colour.RGB_to_ICtCp(np.clip(rgb2020, 0, 1), method="Dolby 2016", L_p=ITP_PEAK)


def one(args):
    root, merona, pid, sid = args
    ref_dir = Path(root) / "reference_exports" / pid
    rp = ref_dir / f"{sid}.jpg"
    if not rp.exists():
        matches = sorted(ref_dir.glob(f"{sid} *.jpg")) if ref_dir.is_dir() else []
        if not matches:
            return None
        rp = matches[0]
    cp = Path(merona) / pid / f"{sid}.png"
    if not cp.exists():
        cp = Path(merona) / pid / f"{sid}.jpg"
    if not cp.exists():
        return None

    ref, cand = load(rp), load(cp)
    if ref.shape != cand.shape:
        ci = Image.fromarray((cand * 255).astype(np.uint8)).resize(
            (ref.shape[1], ref.shape[0]), Image.LANCZOS)
        cand = np.asarray(ci, np.float32) / 255.0

    lab_r, lab_c = rgb2lab(ref), rgb2lab(cand)
    de = deltaE_ciede2000(lab_r, lab_c)
    c_r = np.hypot(lab_r[..., 1], lab_r[..., 2])

    # Chroma-weighted DE00: weight by reference chroma, normalised to mean 1 and
    # capped at 3 so a handful of neon pixels cannot dominate.
    w = np.clip(c_r / max(c_r.mean(), 1e-3), 0.0, 3.0)
    de_cw = float((de * w).sum() / w.sum())
    hi = c_r > 40.0
    de_hi = float(de[hi].mean()) if hi.sum() > 1000 else float("nan")

    jr, jc = cam16_ucs(ref), cam16_ucs(cand)
    cam = np.sqrt(((jr - jc) ** 2).sum(-1))

    ir, ic = itp(ref), itp(cand)
    # BT.2124 weights: 1, 1/4, 1 on (I, Ct, Cp), scaled by 720.
    ditp = 720.0 * np.sqrt(
        (ir[..., 0] - ic[..., 0]) ** 2
        + 0.25 * (ir[..., 1] - ic[..., 1]) ** 2
        + (ir[..., 2] - ic[..., 2]) ** 2)

    return {
        "preset": pid, "sample": sid,
        "de00": float(de.mean()),
        "de00_med": float(np.median(de)),
        "de00_p90": float(np.percentile(de, 90)),
        "de00_cw": de_cw,
        "de00_hi": de_hi,
        "hi_frac": float(hi.mean()),
        "cam16": float(cam.mean()),
        "cam16_p90": float(np.percentile(cam, 90)),
        "itp": float(ditp.mean()),
        "itp_p90": float(np.percentile(ditp, 90)),
        "n": int(de.size),
    }


KEYS = ["de00", "de00_med", "de00_p90", "de00_cw", "de00_hi",
        "cam16", "cam16_p90", "itp", "itp_p90"]


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default=str(Path.home() / "Downloads" / "merona-color-bench"))
    ap.add_argument("--merona", required=True)
    ap.add_argument("--json")
    ap.add_argument("--samples", default="")
    ap.add_argument("--presets", default="")
    ap.add_argument("--workers", type=int, default=8)
    a = ap.parse_args()
    root = Path(a.root).expanduser()

    samples = [r["sample_id"] for r in csv.DictReader(open(root / "manifest.csv"))]
    presets = [r["preset_id"] for r in csv.DictReader(open(root / "preset_manifest.csv"))]
    if a.samples:
        keep = {x.strip() for x in a.samples.split(",") if x.strip()}
        samples = [s for s in samples if s in keep]
    if a.presets:
        keep = {x.strip() for x in a.presets.split(",") if x.strip()}
        presets = [p for p in presets if p in keep]

    jobs = [(str(root), a.merona, p, s) for p in presets for s in samples]
    with ProcessPoolExecutor(max_workers=a.workers) as ex:
        res = [r for r in ex.map(one, jobs, chunksize=1) if r]
    if not res:
        raise SystemExit("no pairs")

    overall = {k: float(np.nanmean([r[k] for r in res])) for k in KEYS}
    overall["n"] = len(res)
    per = {}
    for p in presets:
        g = [r for r in res if r["preset"] == p]
        if g:
            per[p] = {k: float(np.nanmean([r[k] for r in g])) for k in KEYS}
    rank = {
        k: float(spearmanr([r["de00"] for r in res], [r[k] for r in res]).statistic)
        for k in ["de00_cw", "cam16", "itp"]
    }
    out = {
        "overall": overall, "per_preset": per, "rank_vs_de00": rank,
        "config": {"max_dim": MAX_DIM, "xyz_w": XYZ_W.tolist(), "L_A": L_A,
                   "Y_b": Y_B, "itp_peak_nits": ITP_PEAK},
        "pairs": res,
    }
    if a.json:
        Path(a.json).write_text(json.dumps(out, indent=2))

    print(f"{'preset':18s} {'dE00':>6s} {'med':>6s} {'P90':>6s} {'C-wtd':>6s} "
          f"{'hiC':>6s} {'CAM16':>6s} {'ITP':>7s}")
    for p, m in per.items():
        print(f"{p:18s} {m['de00']:6.2f} {m['de00_med']:6.2f} {m['de00_p90']:6.2f} "
              f"{m['de00_cw']:6.2f} {m['de00_hi']:6.2f} {m['cam16']:6.2f} {m['itp']:7.2f}")
    print(f"{'OVERALL':18s} {overall['de00']:6.2f} {overall['de00_med']:6.2f} "
          f"{overall['de00_p90']:6.2f} {overall['de00_cw']:6.2f} {overall['de00_hi']:6.2f} "
          f"{overall['cam16']:6.2f} {overall['itp']:7.2f}   n={overall['n']}")
    print("spearman vs dE00:", " ".join(f"{k} {v:+.3f}" for k, v in rank.items()))


if __name__ == "__main__":
    main()

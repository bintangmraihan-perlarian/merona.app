#!/usr/bin/env python3
"""Render the full sample × preset matrix through Merona's Rust core on the host.

This calls core/examples/bench, which uses the same `image_render` and the same
`EditParams` mapping as the Android app. It is the fast iteration path; the APK
is still used for spot-check verification of real exports.

Outputs:
    <out>/<preset_id>/<sample_id>.png   lossless, used for metrics
    <out>/<preset_id>/<sample_id>.jpg   quality 95, for eyeballing

Usage:
    render_all.py --root ~/Downloads/merona-color-bench [--only preset] [--force]
"""
from __future__ import annotations

import argparse
import csv
import os
import subprocess
import sys
import tempfile
from pathlib import Path

import numpy as np
from PIL import Image

HERE = Path(__file__).resolve().parent
REPO = HERE.parents[1]
BENCH = REPO / "core" / "target" / "release" / "examples" / "bench"


def rgb_to_ppm(path: Path, out: Path) -> tuple[int, int]:
    im = Image.open(path).convert("RGB")
    out.write_bytes(b"P6\n%d %d\n255\n" % im.size + im.tobytes())
    return im.size


def ppm_to_images(ppm: Path, png: Path, jpg: Path) -> None:
    im = Image.open(ppm).convert("RGB")
    im.save(png)
    # The JPEG copy is only for eyeballing; MERONA_BENCH_NO_JPG=1 skips it so the
    # tuning loop (210 pairs x lossless PNGs) does not fill a small /tmp tmpfs.
    if os.environ.get("MERONA_BENCH_NO_JPG") != "1":
        im.save(jpg, quality=95, subsampling=0, optimize=True)


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default=str(Path.home() / "Downloads" / "merona-color-bench"))
    ap.add_argument("--out", default=None)
    ap.add_argument("--only", default=None, help="one preset id")
    ap.add_argument("--samples", default=None, help="comma-separated sample ids")
    ap.add_argument("--force", action="store_true")
    ap.add_argument("--max-dim", type=int, default=1920)
    ap.add_argument(
        "--params",
        choices=("preset", "export"),
        default="preset",
        help="where to read the edit settings from: the preset XMP (product path) or the "
        "the reference editor export's embedded XMP (renderer fidelity path)",
    )
    args = ap.parse_args()

    root = Path(args.root).expanduser()
    out = Path(args.out).expanduser() if args.out else root / "merona_exports"
    samples = list(csv.DictReader(open(root / "manifest.csv")))
    presets = list(csv.DictReader(open(root / "preset_manifest.csv")))
    if args.samples:
        wanted = set(args.samples.split(","))
        samples = [s for s in samples if s["sample_id"] in wanted]
    if args.only:
        presets = [p for p in presets if p["preset_id"] == args.only]

    with tempfile.TemporaryDirectory() as td:
        td = Path(td)
        ppm_cache: dict[str, Path] = {}
        for s in samples:
            sid = s["sample_id"]
            src = root / "samples" / s["file"]
            ppm = td / f"{sid}.ppm"
            rgb_to_ppm(src, ppm)
            ppm_cache[sid] = ppm
        total = len(samples) * len(presets)
        done = 0
        for p in presets:
            pid = p["preset_id"]
            preset = root / "presets" / f"{pid}.xmp"
            (out / pid).mkdir(parents=True, exist_ok=True)
            for s in samples:
                sid = s["sample_id"]
                png = out / pid / f"{sid}.png"
                jpg = out / pid / f"{sid}.jpg"
                done += 1
                if png.exists() and jpg.exists() and not args.force:
                    continue
                ppm_out = td / f"out-{pid}-{sid}.ppm"
                source = preset
                if args.params == "export":
                    source = root / "reference_exports" / pid / f"{sid}.jpg"
                cmd = [str(BENCH), str(ppm_cache[sid]), str(source), str(ppm_out), str(args.max_dim)]
                r = subprocess.run(cmd, capture_output=True, text=True)
                if r.returncode != 0:
                    print(f"FAIL {pid}/{sid}: {r.stderr.strip()}", file=sys.stderr)
                    continue
                ppm_to_images(ppm_out, png, jpg)
                ppm_out.unlink(missing_ok=True)
                if done % 15 == 0 or done == total:
                    print(f"{done}/{total}  {pid}/{sid}", flush=True)
    print(f"done -> {out}")


if __name__ == "__main__":
    main()

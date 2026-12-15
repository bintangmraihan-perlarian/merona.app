# Colour benchmark

Merona's colour work is measured against **the reference editor**: a commercial mobile photo
editor whose presets Merona imports. The product name is omitted from this repository for
trademark reasons; the methodology and numbers do not depend on it.

The goal is measurable parity. Ground truth is the reference editor's
export of the same photo with the same preset and no other edits. Merona renders the same pair
through the actual `core::image_render` pipeline, and every operator change is scored.

## Corpus

- **30 photos** covering portraits and skin, backlit architecture, foliage, blue sky,
  snow/high-key, night/low-key, neon, tungsten interiors, underwater, food, fur/feather detail, and
  a near-neutral monochrome scene. Longest edge 1920 px, sRGB, quality 94.
- **7 film-style presets**, anonymized here as:

  | label | character |
  |---|---|
  | Lifestyle | warm, low-contrast negative |
  | Portrait 400 | soft portrait negative |
  | Fine 100 | saturated fine-grain negative |
  | Soft 400 | pastel portrait negative |
  | Tungsten 800 | cool tungsten cinema stock |
  | Mono 400 | high-contrast black and white |
  | Vivid 50 | saturated slide film |

- **210 pairs** (30 x 7). The corpus is not redistributed with this repository; the harness in
  `tools/color_bench/` expects a local directory with `samples/`, `presets/`, and
  `reference_exports/<preset>/`.

## Method

1. **Reference.** Same JPEG, same preset, full-size sRGB JPEG export, no watermark or extra edits.
2. **Merona.** The same JPEG and preset through `core::image_render`, which is the exact function the
   Android app calls. `tools/color_bench/render_all.py` renders the matrix; `core/examples/bench.rs`
   mirrors `Preset.toParams()` from the Kotlin UI.
3. **Score.** Both sides are downscaled to 960 px on the long edge (LANCZOS) and compared with
   CIEDE2000. The scorecard also reports MAE, RMSE, PSNR, SSIM (luma), signed luma residual per
   decile, and ΔE per hue band. A composite gap
   `0.55·ΔE + 0.25·decile luma RMSE + 0.20·hue ΔE` is used only as a ranking aid.
4. **Iterate.** One operator at a time in `core/src/render/mod.rs`; rebuild, re-render, append the
   delta below. A change does not ship if it improves the mean but regresses a band that was
   already matched.

## Current result: 0.9.4

The colour pipeline is unchanged from 0.8.37, where the 210-pair mean reached 3.145. Object
removal does not alter the preset renderer.

| preset | mean ΔE2000 | median | P90 |
|---|---:|---:|---:|
| Mono 400 | **1.84** | 1.44 | 3.98 |
| Fine 100 | **2.09** | 1.97 | 3.57 |
| Portrait 400 | **2.51** | 2.22 | 4.49 |
| Soft 400 | **2.54** | 2.33 | 4.34 |
| Tungsten 800 | 3.62 | 3.06 | 6.85 |
| Lifestyle | 4.57 | 4.04 | 8.08 |
| Vivid 50 | 4.85 | 4.01 | 10.10 |
| **all 210** | **3.15** | **2.72** | **5.91** |

Overall MAE is **7.98 / 255** and luma bias **+1.15 / 255**.

Four of seven presets are under 3.0. The residual is concentrated in the two most extreme looks
(Lifestyle, Vivid 50) and in saturated colour.

### Is it a metric artefact?

The same 210 renders were re-scored with CAM16-UCS ΔE′, ΔE ITP (BT.2124), a chroma-weighted
ΔE2000, a high-chroma subset (C\* > 40) and P90 (`tools/color_bench/score_multi.py`).

| metric | overall | Vivid 50 | Lifestyle | Tungsten 800 |
|---|---:|---:|---:|---:|
| ΔE2000 mean (reported) | **3.15** | 4.85 | 4.57 | 3.62 |
| ΔE2000 median | 2.72 | 4.01 | 4.04 | 3.06 |
| ΔE2000 P90 | 5.91 | 10.10 | 8.08 | 6.85 |
| ΔE2000 chroma-weighted | 3.90 | 7.48 | 5.14 | 4.73 |
| ΔE2000, C\* > 40 | 5.09 | 9.36 | 5.81 | 5.56 |
| CAM16-UCS ΔE′ | 3.72 | 6.03 | 5.15 | 4.12 |
| ΔE ITP | 3.38 | 6.19 | 4.17 | 3.47 |

- CAM16-UCS ranks the seven presets **identically** to CIEDE2000 (Spearman ρ = 1.000); ΔE ITP
  agrees at ρ = 0.821 and keeps the same three presets at the bottom.
- The hard-three / easy-four ratio is 1.94× (CIEDE2000), 1.90× (CAM16) and 1.88× (ITP). Nothing is
  compressed by changing metrics.
- Chroma weighting makes the gap **worse** (3.15 → 3.90; Vivid 50 4.85 → 7.48), confirming that the
  error is in saturated colour, not hidden in a tail.

CIEDE2000 therefore remains the reported criterion; the other metrics corroborate it.

## Iteration log

Each row is one shipped change, scored on the full 210 after it landed. A row is only listed once
it beat the previous state on the mean without a regression that was not explicitly accepted.

| # | version | change | ΔE2000 |
|---:|---|---|---:|
| 0 | 0.8.19 | first 210-pair baseline | 5.540 |
| 1 | 0.8.20 | compress large Shadows/Highlights | 5.218 |
| 2 | 0.8.21 | high-key shadow boost; chroma-preserving shadow lift; scene-gated midtone lift | 5.107 |
| 3 | 0.8.22 | `crs:Look` profile support; low-key attenuation; colour gate | 4.554 |
| 4 | 0.8.23 | gradient grain; selective shadow mask | 4.480 |
| 5 | 0.8.24 | tone-response calibration: contrast/whites/highlights, curve order, vivid curve, dehaze/grading, tone-weighted grain | 4.192 |
| 6 | 0.8.25 | profile calibration: 70/30 gamut blend, standard + vivid hue correction, warm-hue saturation | 4.043 |
| 7 | 0.8.26 | baseline-profile hue calibration + standard-profile yellow term | 4.015 |
| 8 | 0.8.27 | scene-contrast-adaptive shadows for high-dynamic-range frames | 3.949 |
| 9 | 0.8.28 | narrow shadow mask below 0.35 luma | 3.926 |
| 10 | 0.8.29 | point-curve white-end release above 0.80 | 3.922 |
| 11 | 0.8.30 | black-and-white mixer (`crs:GrayMixer*`) | 3.857 |
| 12 | 0.8.31 | stop applying imported `crs:ColorGrade*` (the references carry none) | 3.815 |
| 13 | 0.8.32 | clean re-exports; model the declared Look profile | 3.318 |
| 14 | 0.8.33 | prove the Look is inert on JPEG; rebuild negative Shadows as a broad per-channel gamma | 3.255 |
| 15 | 0.8.34 | HSL band weights normalised to a partition of unity; saturation and positive-luminance refit | 3.165 |
| 16 | 0.8.35 | sharpening calibrated from an isolation pair; colour grading rebuilt | 3.162 |
| 17 | 0.8.36 | clarity rebuilt as a broad local-contrast operator; dehaze black offset | 3.162 |
| 18 | 0.8.37 | point-curve interpolation → monotone cubic (Fritsch-Carlson) | **3.145** |

## Findings

- **Tone was the largest lever, not hue.** Matching candidate luma before measuring colour moved the
  analysis pass from 5.49 to 3.45 ΔE; lifestyle looks improved by more than a point.
- **Per-preset tone curves differ.** A single global 1-D luma correction barely helps (5.35 → 5.31);
  a per-preset correction would reach 4.58. The general fix has to be a local tone operator.
- **Operator-by-operator refits do not survive composition.** Shadows, highlights, whites, blacks,
  contrast, HSL luminance, HSL saturation and HSL band centres were each fitted against isolation
  exports. Several improved their own pair by 0.3-0.9 ΔE and then cost 0.1-1.2 ΔE on the 210. The
  pipeline sits at a joint optimum: a change that is more faithful in isolation can expose an
  over-saturation elsewhere.
- **The HSL operators are individually faithful** (1.7-4.3 ΔE against their own isolation pairs),
  but moving the green band centre 88° → 77° still costs +0.036 on the 210. The residual is slider
  interaction, not the shape of one slider.
- **Global colour maps are closed.** Global chroma, hue rotation, eight-band chroma, a polynomial
  colour map and a 3-D LUT were all fitted on 15 photos and validated on the other 15. None beat the
  existing pipeline on the holdout.

The remaining gap needs a per-pixel learned correction (the per-pair oracle is ≈2.71 ΔE) or a
different product decision. It is not a single missing operator.

## Harness validation

Host render vs a real device export of the same photo and preset:

| metric | value |
|---|---|
| size | 1080 × 1920 both |
| MAE | 1.64 / 255 |
| ΔE2000 mean | 1.19 |
| ΔE2000 median | 0.92 |
| SSIM (luma) | 0.9871 |
| luma bias | −0.07 / 255 |

The residual is JPEG encoding plus grain seed. On the current build, a vivid-style pair measured
ΔE **0.71** and MAE **0.86 / 255** between host and device. Host gains below roughly 0.3 ΔE are not
verifiable on a device without a paired A/B.

## Reproducing

The corpus is not included (size and licensing). To reproduce:

1. Put the corpus at a local root with `samples/`, `presets/`, `reference_exports/<preset>/`, and
   the two manifests.
2. `cd core && cargo build --release --example bench`
3. `python3 tools/color_bench/render_all.py --root <corpus> --merona <out>`
4. `python3 tools/color_bench/score_dir.py --root <corpus> --merona <out> --json score.json`
5. Optional metric cross-check: `pip install colour-science`, then
   `python3 tools/color_bench/score_multi.py --root <corpus> --merona <out>`.

## Limitations

- The seven presets are samples, not targets. No parameter was fitted per preset on the final
  build; every shipped change is global.
- CIEDE2000 is a proxy, not human preference. CAM16-UCS and ΔE ITP are reported as a check, not as
  a replacement.
- The corpus is 30 photos; it cannot resolve differences below about 0.06 ΔE on a 56-pair subset.
  Final decisions used the full 210.
- Exact reproduction of a commercial editor's adaptive tone map is not claimed.


<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/assets/merona-horizontal-color-dark.svg">
    <source media="(prefers-color-scheme: light)" srcset="docs/assets/merona-horizontal-color-light.svg">
    <img alt="Merona" src="docs/assets/merona-horizontal-color-light.svg" width="360">
  </picture>
</p>

Merona (Indonesian for colourful) is a camera and photo editor for Android. It imports presets,
develops photos with a GPU pipeline, and exports presets that the reference mobile editor can
import.

<p>
  <img alt="Android 10+" src="https://img.shields.io/badge/Android-10%2B-3DDC84?logo=android&logoColor=white">
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-Compose-7F52FF?logo=kotlin&logoColor=white">
  <img alt="Rust" src="https://img.shields.io/badge/core-Rust%20%2B%20wgpu-000000?logo=rust&logoColor=white">
  <img alt="Version" src="https://img.shields.io/badge/version-0.9.7-blue">
  <img alt="License: MIT" src="https://img.shields.io/badge/license-MIT-blue">
  <a href="https://github.com/bintangmraihan-perlarian/merona.app/actions/workflows/ci.yml"><img alt="CI" src="https://github.com/bintangmraihan-perlarian/merona.app/actions/workflows/ci.yml/badge.svg"></a>
</p>

![Merona editor](docs/shots/editor.jpg)

## Screenshots

<table>
  <tr>
    <td align="center"><img src="docs/shots/home.jpg" width="220"><br><sub>Library</sub></td>
    <td align="center"><img src="docs/shots/filters.jpg" width="220"><br><sub>Presets</sub></td>
    <td align="center"><img src="docs/shots/sky.jpg" width="220"><br><sub>Sky Swap</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/shots/regions.jpg" width="220"><br><sub>Regions</sub></td>
    <td align="center"><img src="docs/shots/editor.jpg" width="220"><br><sub>AI studio</sub></td>
    <td align="center"><img src="docs/shots/tools.jpg" width="220"><br><sub>Develop</sub></td>
  </tr>
</table>

## Branding

The Merona mark is **Tone Curve**: a rounded frame divided by the optical S-curve of photographic
tone grading. Paper White is the light plane; Golden Hour Amber is the warm plane. The app uses the
identity in the adaptive launcher icon, Android 13 monochrome icon, splash canvas, and Settings
lockup. The local `branding/` masters are excluded from Git; committed runtime and documentation
assets live under `app/src/main/res/` and `docs/assets/`.

See [docs/BRANDING.md](docs/BRANDING.md) for colours, usage, and clear-space rules.

## Features

- Preset import: `.xmp`, DNG-wrapped XMP, and legacy `.lrtemplate`. Global adjustments are applied.
  Presets with local masks are imported globally and flagged, because mask geometry authored on
  one photo does not transfer to another.
- Preset export: a standard `.xmp` packet plus a DNG carrier.
- Editing: exposure, contrast, highlights, shadows, whites, and blacks; HDR; master and
  per-channel tone curves; white balance, vibrance, saturation, eight-band HSL, colour grading,
  and camera calibration; texture, clarity, dehaze, grain, vignette, sharpening, and noise
  reduction; four blur modes; crop, rotate, and flip.
- Library: sidecars, undo and redo, hold to compare, copy and paste edits, preset strength from
  0 to 200 percent, save as preset, batch export, and an optional film border.
- Camera: photo, video, and pro modes; dynamic optical lens switching discovered from Camera2
  physical sensors and 35mm-equivalent focal lengths; EV, shutter, ISO, white balance, and focus;
  live preset preview in the viewfinder. The device gallery gets the filtered JPEG. Merona Home
  keeps the full original frame with the filter and crop as editable sidecar data, so the filter
  can be removed or changed later. The launcher icon, splash canvas, and Settings brand lockup use
  the Merona Tone Curve identity.
- Object removal: brush over an object, run a model on the phone, then keep the fill or run it
  again. One finger paints; two fingers zoom and drag the photo. The brush slider shows the live
  size on the image and in source pixels. Accepted removals survive a restart and stay undoable
  in the editing session, including after reopening the photo. They are blended into
  full-resolution exports. The model weights are downloaded on demand, not bundled.
- AI studio: Depth Studio with depth blur, bokeh, focus pin, background blur, and lighting cards;
  Regions selective editing with multiple masks and local Light, Curve, Colour, Grading, Blur,
  Effects, and Detail controls; Detail Boost and Detail 2x; Clean Detail low-light recovery;
  Grade Assist suggestions; Sky Grade with photographic Merona Skies swap. All steps are
  non-destructive and apply on export.
- Regions works without a model download. Manual brush, linear and radial gradients, colour-range
  and luminance-range masks, invert, feather, matte colour and opacity, and cutout are available
  immediately. Auto Person, Auto Object, and Sky masks reuse the optional model packs. Multiple
  regions can carry separate local Light, Curve, Colour, Grading, Blur, Effects, and Detail edits.
- Sky Swap projects downloadable HDR sky plates onto a spherical sky field with horizon alignment.
  Scene Match relights the foreground, adds haze and edge light wrap, and protects skin tones so a
  golden-hour or night sky fits the whole scene. Regions adds Tap Select with SlimSAM, plus a
  Foreground mask derived from the sky mask.

## Object removal models

Models run through ONNX Runtime on the phone. Nothing is uploaded. Download one in Settings, then
pick it as the default. The editor lists the installed models and asks before the first use.

| model | download | RAM | speed | best for |
|---|---:|---:|---|---|
| MI-GAN | 28 MB | 4 GB+ | 1 to 3 s | Small objects, streets, landscapes |
| LaMa | 103 MB | 4 GB+ | 4 to 15 s | Large objects, busy backgrounds |
| LaMa Compact | 37 MB | 4 GB+ | 5 to 20 s | Large objects, low storage |

The first run loads the weights and takes longer. The source and licence for each model are shown
in Settings. MI-GAN is MIT. The LaMa exports are Apache-2.0.

AI feature packs add the rest of the AI studio:

| pack | contents | download | RAM | license |
|---|---|---:|---:|---|
| Portrait & Depth | MODNet, Depth Anything V2 Small, U2Netp | 130 MB | 4 GB+ | Apache-2.0 |
| Tap Select | SlimSAM quantized tap-to-select encoder and decoder | 14 MB | 4 GB+ | Apache-2.0 |
| Detail 2x | Native Real-ESRGAN x2plus plus General x4v3 variants | 82 MB | 6 GB+ | BSD-3-Clause |
| Clean Detail | Retinexformer low-light ONNX | 6.8 MB | 4 GB+ | MIT |
| Sky Grade | SkyWater SegFormer B2 | 99 MB | 4 GB+ | MIT |
| Merona Skies | Five Poly Haven CC0 2K HDR sky plates | 23 MB | 4 GB+ | CC0 |

ZITS, MAT, Stable Diffusion inpainting, and Flux Fill are not offered. They need desktop-class
GPUs and multi-gigabyte weights, so they cannot run on a phone in a reasonable time or memory
budget. Listing them as downloads would be misleading. More detail is in
[docs/AI_FEATURES.md](docs/AI_FEATURES.md).

## Preset compatibility

Merona targets preset-level interoperability, not edit round-trips.

| direction | what is supported |
|---|---|
| import | `.xmp`, DNG-wrapped XMP, `.lrtemplate`; global settings, curves, HSL, grading, grain, optics |
| import limits | local masks are detected and flagged, then applied as global settings only |
| export | `.xmp` and a DNG carrier that the reference mobile editor imports |
| not claimed | image and edit round-trip, or byte-identical rendering |

Merona is not affiliated with, endorsed by, or sponsored by any camera, film, or software vendor.
XMP and DNG are format names. The `crs:` namespace is an interoperability identifier. Product
names are otherwise omitted from this repository.

## Colour benchmark

Ground truth is the reference editor's export of the same photo with the same preset and no other
edits. The current build is scored on 30 photos and 7 film-style presets (210 pairs) at 960 px on
the long edge with CIEDE2000.

| preset | mean ΔE2000 |
|---|---:|
| Mono 400 | **1.84** |
| Fine 100 | **2.09** |
| Portrait 400 | **2.51** |
| Soft 400 | **2.54** |
| Tungsten 800 | 3.62 |
| Lifestyle | 4.57 |
| Vivid 50 | 4.85 |
| **all 210** | **3.15** |

Four of the seven presets are under 3.0. The remaining error is concentrated in the two most
extreme looks and in saturated colour. CAM16-UCS ranks the presets in the same order and ΔE ITP
agrees, so the gap is not caused by the metric.

Host render against a real device export is ΔE 0.71 and MAE 0.86/255. This is the noise floor for
on-device claims.

## Build

Requirements: JDK 21, Android SDK (platform 36, build-tools 36), Rust stable, `cargo-ndk`, and the
Gradle wrapper in this repo. Point the build at your SDK with `local.properties`:

```properties
sdk.dir=/path/to/android-sdk
```

```sh
export JAVA_HOME=/path/to/jdk-21
export ANDROID_HOME=/path/to/android-sdk

./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The Gradle build runs the host `cargo build`, generates the UniFFI Kotlin bindings, cross-compiles
the Rust core for `arm64-v8a` and `x86_64` with `cargo ndk`, and packages the APK. ONNX Runtime is
included as a dependency; the removal weights are not. Download a model in Settings on first use.

Core alone:

```sh
cd core
cargo test
cargo build --release --example bench
```

The `bench` example is the host renderer used by the colour benchmark.

## Architecture

```
core/   Rust and wgpu. Preset parsing, image maths, the edit graph. No Android imports.
app/    Kotlin and Compose. Screens, gestures, camera plumbing, model inference.
docs/   Benchmark, architecture, preset formats, design language.
tools/  Host benchmark harness. The image corpus is not included.
```

The boundary is UniFFI. Colour rendering and removal patch blending live in `core/`. The working
space is linear-light f32 with wide-gamut ProPhoto-style primaries. Output is converted to sRGB at
the end. The renderer is a single fragment pass. Model download, SHA verification, ONNX Runtime
inference, the AI studio compositor (`app/ai/AiEffects.kt`), and region mask compositing
(`app/ai/Regions.kt`) live in `app/`. AI settings are stored in `ai-edits` sidecars, regions in
`regions`, and cached maps in `ai-cache`.

More detail: [architecture](docs/ARCHITECTURE.md), [AI features](docs/AI_FEATURES.md),
[object removal](docs/OBJECT_REMOVAL.md), [preset formats](docs/PRESETS.md),
[design language](docs/DESIGN.md), [benchmark](docs/BENCHMARK.md), and
[releasing](docs/RELEASING.md).

## Status

Current release: 0.9.7 (versionCode 66). The app is not on a store yet. Signed APKs are built
locally. Known gaps:

- Regions supports ordered mask-based selective edits with local Light, Curve, Colour, Grading,
  Blur, Effects, and Detail controls. Optics (lens correction and colour fringing) and AI
  enhancement remain whole-image only. AI masks cover people-first portraits, a light
  single-object fallback, and sky; arbitrary multi-object segmentation, face restoration,
  generative expand, and healing layers are not implemented;
- Detail 2x streams tiles into the output, so export is limited by output memory (up to 48 MP
  output) rather than a 4 MP cap. Very large exports can take minutes;
- Merona Skies uses 2K HDR plates in this release; Tap Select runs on the editing preview and can
  take several seconds per tap;
- camera lens stops depend on the physical sensors and zoom range exposed by Camera2. Devices that
  hide physical IDs fall back to the logical zoom range;
- Clean Detail uses the Retinexformer ONNX fallback and is intentionally exposure-gated;
- local adjustments in imported presets are applied globally;
- three looks remain above 3 ΔE2000;
- iOS and desktop shells are future ports of the same core.

## License

MIT. See [LICENSE](LICENSE). Model and runtime notices are in
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

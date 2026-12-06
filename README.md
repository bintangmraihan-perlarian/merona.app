# Merona

**Merona** — Indonesian for *colourful* — is a film-inspired camera and darkroom for Android.
Import presets, develop photos with a real GPU pipeline, and export presets that the reference
mobile editor can open again.

<p>
  <img alt="Android 16+" src="https://img.shields.io/badge/Android-16%2B-3DDC84?logo=android&logoColor=white">
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-Compose-7F52FF?logo=kotlin&logoColor=white">
  <img alt="Rust" src="https://img.shields.io/badge/core-Rust%20%2B%20wgpu-000000?logo=rust&logoColor=white">
  <img alt="Version" src="https://img.shields.io/badge/version-0.8.37-blue">
  <img alt="License: MIT" src="https://img.shields.io/badge/license-MIT-blue">
  <a href="https://github.com/bintangmraihan-perlarian/merona.app/actions/workflows/ci.yml"><img alt="CI" src="https://github.com/bintangmraihan-perlarian/merona.app/actions/workflows/ci.yml/badge.svg"></a>
</p>

Merona is not a filter app that stamps a look on top of a photo. The preset is parsed into a typed
edit graph and rendered through the same linear-light pipeline the camera uses, so the file you
import is the file you edit. The engine is Rust + wgpu; the UI is Kotlin + Compose.

![Merona editor](docs/shots/editor.jpg)

## Screenshots

<table>
  <tr>
    <td align="center"><img src="docs/shots/home.jpg" width="220"><br><sub>Library</sub></td>
    <td align="center"><img src="docs/shots/filters.jpg" width="220"><br><sub>Presets</sub></td>
    <td align="center"><img src="docs/shots/tools.jpg" width="220"><br><sub>Develop</sub></td>
  </tr>
</table>

## What it does

- **Preset import** — `.xmp`, DNG-wrapped XMP, and legacy `.lrtemplate`. Global adjustments are
  applied; presets that carry local masks are imported globally and flagged, because mask geometry
  authored on one photo does not transfer to another.
- **Preset export** — a standard `.xmp` packet plus a DNG carrier, the two formats the reference
  mobile editor accepts.
- **Full develop tools** — exposure, contrast, highlights, shadows, whites, blacks, HDR; master and
  per-channel tone curves; white balance, vibrance, saturation, eight-band HSL, colour grading and
  camera calibration; texture, clarity, dehaze, grain, vignette, sharpening and noise reduction;
  four blur modes; crop, rotate and flip.
- **Non-destructive library** — sidecars, undo/redo, hold-to-compare, copy/paste edits, preset
  strength 0–200 %, save-as-preset, batch export and an optional film border.
- **Camera** — photo, video and pro modes; multi-lens zoom; EV, shutter, ISO, white balance and
  focus; live GPU preset preview in the viewfinder.

## Preset compatibility

Merona targets **preset-level** interoperability, not edit round-trips:

| direction | what is supported |
|---|---|
| import | `.xmp`, DNG-wrapped XMP, `.lrtemplate`; global settings, curves, HSL, grading, grain, optics |
| import limits | local masks are detected and flagged, then applied as global settings only |
| export | `.xmp` and a DNG carrier that the reference mobile editor imports |
| not claimed | image + edit round-trip, or byte-identical rendering |

Merona is not affiliated with, endorsed by, or sponsored by any camera, film, or software vendor.
Format names (XMP, DNG) and the `crs:` namespace are interoperability identifiers; product names
are otherwise omitted from this repository.

## Measured colour parity

Ground truth is the reference editor's own export of the same photo with the same preset and no
other edits. The current build is scored on **30 photos × 7 film-style presets = 210 pairs**, at
960 px on the long edge, with CIEDE2000.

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

Four of the seven presets are under 3.0. The residual is concentrated in the two most extreme
creative looks and in saturated colour; it is not a metric artefact — CAM16-UCS ranks the presets
identically and ΔE ITP agrees (see [the benchmark](docs/BENCHMARK.md)).

This is a parity measurement, not a claim of exactness. Host render vs a real device export is
ΔE **0.71** / MAE **0.86 / 255**, which is the noise floor for any on-device claim.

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

The Gradle build runs, in order: host `cargo build` → UniFFI Kotlin bindings → `cargo ndk` for
`arm64-v8a` and `x86_64` → APK.

Core alone:

```sh
cd core
cargo test
cargo build --release --example bench   # host renderer used by the benchmark
```

## Architecture

```
core/   Rust + wgpu. Preset parsing, image maths, the edit graph. No Android imports.
app/    Kotlin + Compose. Screens, gestures, camera plumbing. No pixel maths.
docs/   Benchmark, architecture, preset formats, design language.
tools/  Host benchmark harness (optional; the image corpus is not included).
```

The boundary is UniFFI. Anything that touches pixels lives in `core/`, even when it would be
20 lines shorter in Kotlin. The working space is linear-light f32 with a wide-gamut ProPhoto-style
primaries set; output is converted to sRGB at the end. The renderer is a single fragment pass.

More detail: [architecture](docs/ARCHITECTURE.md) · [preset formats](docs/PRESETS.md) ·
[design language](docs/DESIGN.md) · [benchmark](docs/BENCHMARK.md) ·
[releasing](docs/RELEASING.md).

## Status

Current release: **0.8.37** (versionCode 58). The app is not on a store yet; signed APKs are built
locally. Known gaps are tracked honestly in the [changelog](CHANGELOG.md):

- masking UI, healing, generative remove and AI tools are not implemented;
- local adjustments in imported presets are applied globally;
- the three hardest looks remain above 3 ΔE2000;
- iOS and desktop shells are future ports of the same core, not rewrites.

## License

MIT — see [LICENSE](LICENSE).

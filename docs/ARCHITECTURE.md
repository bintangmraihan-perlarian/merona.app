# Architecture

Merona is two layers with one hard boundary.

```
┌───────────────────────────────┐
│ app/  Kotlin + Jetpack Compose│  screens, gestures, camera plumbing
└───────────────┬───────────────┘
                │ UniFFI
┌───────────────▼───────────────┐
│ core/  Rust + wgpu            │  presets, image maths, edit graph, GPU render
└───────────────────────────────┘
```

## Principles

1. **Pixel maths lives in the core.** Anything that touches pixels belongs in `core/`, even when it
   would be shorter in Kotlin. The app decodes containers and draws UI; it does not implement
   colour.
2. **One engine, several shells.** Android is the first shell. iOS and desktop are future shells
   over the same Rust core, not rewrites.
3. **Presets are data, not code.** A preset is a partial set of parameter deltas. Absent means
   "leave the user's value alone", and unknown parameters survive a round trip.
4. **Linear light, f32.** The working image is linear-light RGB f32. 8-bit sRGB intermediates are
   not acceptable for the edit pipeline; conversion happens once at the end.
5. **No silent loss.** If an imported preset contains something Merona cannot apply (for example
   local masks), the import succeeds globally and surfaces a warning.

## The render pipeline

`core/src/render/mod.rs` is a single wgpu fragment pass. The ordering matters because it mirrors the
tone/colour behaviour the presets were authored against:

1. optics: lens correction, chromatic aberration;
2. white balance in linear light;
3. camera calibration primaries;
4. tone: exposure, contrast, highlights, shadows, whites, blacks, point curves, HDR expansion;
5. colour: vibrance, saturation, eight-band HSL, split toning and grading;
6. local contrast: texture, clarity, dehaze;
7. glow, blur, sharpening, noise reduction, vignette, grain;
8. output transform to display sRGB, per-channel curves, grading in display space, profile
   calibration.

The shader samples the source texture for its local operators, so the pass stays single-pass and
all local radii are expressed as a fraction of the short side. That keeps the look stable between
the 2560 px preview and a full-resolution export.

### Working space

- Linear-light f32, ProPhoto-style primaries (a wide gamut that contains the film looks).
- A display-sRGB intermediate is used deliberately for per-channel curves and grading, because the
  reference pipeline applies those in display space.
- The final encode is sRGB. Gamut mapping is luminance-preserving; it does not clip saturated
  colours to white.

## Preset boundary

Merona targets **preset-level** interoperability:

- import `.xmp`, DNG-wrapped XMP, and legacy `.lrtemplate`;
- apply every global adjustment Merona models: tone, curves, HSL, grading, grain, optics,
  calibration, black-and-white mixer;
- detect local adjustments and apply the globals only, with a warning;
- export `.xmp` and a DNG carrier that the reference mobile editor imports.

It does **not** claim image + edit round-trip or byte-identical rendering. See
[PRESETS.md](PRESETS.md).

## Export

- **JPEG** for photos: full-resolution or a chosen long edge, sRGB, optional film border.
- **Preset DNG** for presets: a small neutral holder image with the XMP packet in TIFF tag 700,
  the same container shape commercial preset packs use, plus a plain `.xmp` sidecar.

## Testing

- **55 Rust unit tests** cover the XMP/LRT/DNG parsers, the preset round trip, curves, render
  invariants and export.
- The host renderer (`core/examples/bench.rs`) mirrors `Preset.toParams()` from Kotlin, so the
  benchmark and the app run the same parameter mapping.
- Host-vs-device parity is measured explicitly; the current noise floor is ΔE 0.71 / MAE 0.86 / 255
  on a real export.

## Performance

- Preview max edge: 2560 px; export: full resolution.
- One GPU pass; local operators use a fixed number of taps (up to 16 for the largest blur).
- The camera uses a separate GLES 3.0 path with a baked 3D LUT for 60 fps live preview, produced by
  the same core engine.

## Layout

```
core/
  src/preset/     XMP, DNG, LRT readers and writers
  src/render/     WGSL pipeline, curve interpolation, LUT bake
  src/image/      decode, resize, crop, rotate
  src/edit/       edit document, sidecar serialisation
  examples/       host renderer for the benchmark

app/
  src/main/java/app/merona/photo/          Compose screens
  src/main/java/app/merona/photo/camera/   Camera2 + GLES live filters
  src/main/java/app/merona/photo/ui/       editor, presets, crop, design system
```

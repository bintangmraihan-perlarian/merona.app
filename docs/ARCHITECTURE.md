# Architecture

Merona has two layers and one boundary.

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

1. **Colour maths lives in the core.** The colour render pipeline and removal patch blending live
   in `core/`, even when they would be shorter in Kotlin. The app decodes containers, draws UI,
   downloads and verifies models, runs ONNX Runtime inference, and hosts the AI studio compositor
   and sidecars. Moving the AI studio compositor into `core/` is a future cleanup.
2. **One engine, several shells.** Android is the first shell. iOS and desktop are future shells
   over the same Rust core, not rewrites.
3. **Presets are data, not code.** A preset is a partial set of parameter deltas. Absent means
   "leave the user's value alone", and unknown parameters survive a round trip.
4. **Linear light, f32.** The working image is linear-light RGB f32. 8-bit sRGB intermediates are
   not acceptable for the edit pipeline; conversion happens once at the end.
5. **Imports keep their settings.** If an imported preset contains something Merona cannot apply
   (for example local masks), the import succeeds globally and surfaces a warning.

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
- A display-sRGB intermediate is used for per-channel curves and grading, because the reference
  pipeline applies those in display space.
- The final encode is sRGB. Gamut mapping is luminance-preserving; it does not clip saturated
  colours to white.

## Preset boundary

Merona targets **preset-level** interoperability:

- import `.xmp`, DNG-wrapped XMP, and legacy `.lrtemplate`;
- apply every global adjustment Merona models: tone, curves, HSL, grading, grain, optics,
  calibration, black-and-white mixer;
- detect local adjustments and apply the globals only, with a warning;
- export `.xmp` and a DNG carrier that the reference mobile editor imports.

It does not claim an image and edit round-trip, or byte-identical rendering. See
[PRESETS.md](PRESETS.md).

## Object removal

Object removal is a separate path from the colour pipeline:

1. The editor shows the full working frame, with no crop or rotation, so the mask is painted
   directly in source coordinates.
2. Strokes are rasterised into a source-size mask. The bounding box is expanded by a margin and
   clamped to the frame.
3. The crop is resized to the model input, usually 512x512. ONNX Runtime runs the downloaded
   graph. MI-GAN takes uint8 RGB and a uint8 mask; LaMa takes float RGB in 0..1 and a float mask.
   Both use 1 or 255 for the hole.
4. The NCHW model output is read plane by plane (R, G, B), resized back, given a feathered alpha
   from the painted mask, and blended into the linear working image by `image_apply_patch` in
   `merona-core`.
5. Keep stores the patch and adds an undo entry. Run again repeats the same model. Cancel drops
   the candidate but keeps the mask for adjustment.

Accepted patches live in `filesDir/retouch/<photo>/`. The sidecar records the source rectangle and
the working-image dimensions, so an export at 4096 px scales the patch instead of downsampling the
whole photo. ONNX Runtime lives in the app layer because it is a platform runtime, not colour
maths; the blend stays in Rust.

Only models that run on a phone are offered. The model manager downloads from the publisher,
checks SHA-256, and stores the weights under the app-specific external files directory. ZITS, MAT,
Stable Diffusion inpainting, and Flux Fill are desktop-class and are not offered.

## AI studio

0.9.7 adds feature packs, a non-destructive AI stack, region-based selective editing, and the
current brand/camera plumbing on top of the colour pipeline:

- **Model packs**: `AiPackCatalog` defines grouped packs and per-file pins;
  `AiPackRepository` downloads through DownloadManager, checks each SHA-256, installs under
  `models/<pack-id>/`, and cleans stale files. Packs are never bundled.
- **Vision inference**: `VisionEngine` runs MODNet, Depth Anything V2 Small, U2Netp, SkyWater,
  SlimSAM, Real-ESRGAN x4v3/x2plus, and Retinexformer through ONNX Runtime CPU. Calls are
  serialized and sessions are switched one at a time so 4 GB phones only hold one model session
  in memory.
- **Analysis cache**: matte, depth, and sky maps are cached as PNGs under
  `filesDir/ai-cache/<photo>/` and can be regenerated. Changing geometry invalidates the maps.
- **AI sidecars**: Depth Studio, Detail, Clean Detail, Sky, brush strokes, and matte model choice
  are saved in `filesDir/ai-edits/<photo>.json`. Export re-renders from the original at full
  resolution; no baked AI pixels are stored in the sidecar.
- **Compositor**: `AiEffects` applies Clean Detail, Sky Grade or Sky Swap with Scene Match
  foreground relighting, Depth Studio focus and lighting, then Detail Boost or Detail 2x. Sky plates
  are projected onto a spherical sky field aligned to the detected horizon; Detail tiles stream
  into the final bitmap; slider drags use a small live preview and settle to full preview
  resolution on release. SlimSAM Tap Select runs through the shared serialized ONNX Runtime engine. Preview and export share the path; export uses
  background workers and maps. Map and blur work is done on reduced-resolution fields, while
  focus pins and brush strokes remain in normalized coordinates.
- **Undo and export**: AI state participates in history alongside colour params and removals.
  Export, share, and batch export load the same sidecar. Camera captures can store a Clean Detail
  step while keeping the full original.

### Regions

`app/ai/Regions.kt` stores ordered regions and their masks. A region is a mask plus a local
adjustment stack, not a pixel layer. Masks are rebuilt from editable brush strokes, gradient
parameters, or a colour/luminance rule at preview or export resolution; model masks are cached.
`RegionEffects` renders each active region with the existing Rust colour pipeline, then blends it
through its mask in list order, after global colour and AI. Sidecars live in
`filesDir/regions/`. Local controls exclude lens geometry and AI models. The shared Compose
mask overlay handles brush, gradient, sampling, and two-finger zoom/pan.

### Camera and brand

`CameraController.lensChoices` enumerates back cameras and physical sensor IDs, converts each
available focal length with its physical sensor size to a 35mm-equivalent ratio, and exposes the
real optical zoom stops. The logical multi-camera zoom ratio switches sensors; devices without
physical IDs fall back to the logical zoom range. CameraScreen reserves a preview region between
the top bar and bottom controls so the aspect-fit viewfinder never overlaps the shutter.

The Tone Curve launcher resources live in `app/src/main/res/`; local brand masters remain ignored
under `branding/`. Public brand usage is documented in [BRANDING.md](BRANDING.md).

Details are in [AI_FEATURES.md](AI_FEATURES.md).

## Export

- **JPEG** for photos: full-resolution or a chosen long edge, sRGB, optional film border.
- **Preset DNG** for presets: a small neutral holder image with the XMP packet in TIFF tag 700,
  the same container shape commercial preset packs use, plus a plain `.xmp` sidecar.

## Testing

- **57 Rust unit tests** cover the XMP/LRT/DNG parsers, the preset round trip, curves, render
  invariants, patch blending, and export.
- The host renderer (`core/examples/bench.rs`) mirrors `Preset.toParams()` from Kotlin, so the
  benchmark and the app run the same parameter mapping.
- Host-vs-device parity is measured explicitly; the current noise floor is ΔE 0.71 / MAE 0.86 / 255
  on a real export. AI studio flows, pack installation, model inference, undo, sidecars, and export
  were exercised on the Android emulator.

## Performance

- Preview max edge: 2560 px; export: full resolution.
- One GPU pass; local operators use a fixed number of taps (up to 16 for the largest blur).
- The camera uses a separate GLES 3.0 path with a baked 3D LUT for 60 fps live preview, produced by
  the same core engine. A capture writes the filtered, aspect-cropped JPEG to MediaStore and the
  untouched full frame to app storage with a sidecar holding the preset and crop.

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
  src/main/java/app/merona/photo/ai/       feature packs, downloads, ONNX vision engines, AI effects, removal store
  src/main/java/app/merona/photo/camera/   Camera2 + GLES live filters and capture-time AI
  src/main/java/app/merona/photo/ui/       editor, AI studio panels, presets, crop, design system
```

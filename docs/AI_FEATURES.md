# AI studio features

Merona 0.9.7 adds a shared AI workspace under the AI tab. Every feature runs on the phone after a
one-time model pack download. Models are never bundled in the APK. The source, size, RAM estimate,
and licence for each pack are shown in Settings and in the model manager.

## Feature packs

- **Portrait & Depth**: MODNet fp32 (25.9 MB) for portrait hair and shoulder alpha, Depth Anything
  V2 Small fp32 (99.1 MB) for relative depth, and U2Netp (4.6 MB) for a light single-object mask.
- **Tap Select**: SlimSAM quantized vision encoder and prompt decoder (14 MB) for tapping an
  object in Regions to build a mask.
- **Detail 2x**: native Real-ESRGAN x2plus for true balanced 2x, plus Real-ESRGAN General x4v3
  texture variants for Detail Boost and cleanup (82 MB total).
- **Clean Detail**: Retinexformer low-light ONNX model (6.8 MB).
- **Sky Grade**: SkyWater SegFormer B2 fp32 (99.3 MB).
- **Merona Skies**: five photographic 2K HDR sky plates from Poly Haven (CC0, 23 MB) for Sky
  Swap. Tone mapping runs on the phone and the result is cached.

Downloads use Android DownloadManager, keep Wi-Fi-only as the default, and verify each file with
SHA-256 before installation. Feature packs are stored under
`Android/data/app.merona.photo/files/models/<pack-id>/`.

## Editor flows

### Depth Studio

Depth Studio uses the cached portrait or object matte and depth map. Open it from AI, then use the
Focus, Light, and Depth tabs.

- **Focus**: Drift depth blur with Amount, Blur, Depth of field, Bokeh glow, Focus plane, and
  Background blur (subject protected). Tap the photo to move the focus pin. Focus is based on
  relative nearness, not fake f-stops. Keeping the subject sharp also adds a protected background
  blur, covering depth-map misses such as water and distant walls. Slider drags use a fast live
  preview and settle to full preview resolution on release.
- **Light**: None, Atelier, Rim, Beam, Daybreak, and Torch cards with Amount, Light X/Y, Power,
  Softness, Warmth, Background light, Background warmth, and card-specific Fill, Rim width, Spot
  size, Falloff, Brightness, and Air controls. Rim is limited to a soft edge band rather than
  flooding the subject. Graphite adds a monochrome finish over any card.
- **Depth**: Show depth map, Show matte, Analyze or Refresh maps, Save depth PNG, and Refine
  subject brush with Add and Subtract modes.

Depth Studio is non-destructive. Focus, light, and Graphite settings live in `ai-edits` and export
re-renders them at full resolution. The focus pin and map caches are keyed to the photo. Changing
geometry after analysis clears stale maps.

### Regions and selective editing

Regions opens without any model pack. Add a region and paint with the brush, draw a linear or
radial gradient, pick a colour range from the photo, choose a luminance range, or refine with
Auto Person (MODNet), Auto Object (U2Netp), and Sky (SkyWater). Automatic sources require their
packs; manual masks and cutout never do.

Multiple regions live in one ordered list. Each has its own mask, colour tag, feather, invert,
strength, and local adjustment stack. Local tabs are Light, Curve, Colour, Grading, Blur, Effects,
and Detail. Lens correction, colour-fringing removal, vignette, and AI enhancement stay global.
Global Edit remains the base edit for the whole image; local controls are neutral by default and
apply only through the selected region mask. Overlapping regions apply in list order.

The matte overlay is on by default while masking and hides automatically in the Adjust tab. Its
colour and display opacity are per region and never affect export. One finger paints a live
stroke or drags a gradient handle; the brush size ring appears only while resizing; two fingers
zoom and pan, cancelling an in-progress brush stroke. Masks are
stored as editable strokes and settings in `filesDir/regions/<photo>.json`; cached automatic masks
are disposable. Save cutout PNG exports the selected region mask.

### Detail 2x

Detail 2x is a non-destructive enhancement node.

- **Detail Boost** keeps the source dimensions.
- **Detail 2x** doubles export width and height.
- **Balanced** uses the native Real-ESRGAN x2plus model for true 2x.
- **Keep texture** and **Strong cleanup** use the General x4v3 variants with area-averaged
  downsampling.

Export runs tiled inference in a background worker and streams each finished tile into the final
bitmap, so memory stays bounded per tile instead of holding full-image float accumulators. Output
is limited by device memory up to 48 MP. Very large exports can take minutes and may fail if memory
runs out. The export dialog and share path apply the same node, so dimensions and pixels match.

### Clean Detail

Clean Detail is exposure-gated. On already bright or heavily highlight-clipped photos the panel
says the photo is already bright and leaves the toggle off; the user can still enable it manually.
The model estimates one scalar illumination gain shared by all channels, so it lifts shadows
without changing colour. A strength slider blends the linear-light correction over the original
texture, with highlight roll-off built in. A separate RGB gain is never used, preventing red or
magenta casts. Large exports run the model on a small proxy
to compute the correction rather than processing every pixel through the neural network.

In Camera, the Low-light AI button enables a capture-time step. The viewfinder stays responsive;
on capture the untouched original is kept in Merona Home with Clean Detail in the AI sidecar, and
the enhanced filtered JPEG goes to Pictures/Merona. The original and the AI step remain editable
in the editor.

### Grade Assist

Grade Assist uses classical image statistics on a proxy: luminance percentiles, highlight and
shadow clipping, contrast spread, saturation, and white balance signals. It offers two to four
plain-language directions such as Natural, Bright & Open, Rich Contrast, and Warm Film, each with
a short reason and a live thumbnail.

Choosing a suggestion previews normal editable Merona parameters. Amount scales the suggestion
from neutral. Apply writes the result as normal edit parameters with one undo entry; every slider
remains editable and nothing is applied automatically.

### Sky Grade and Sky Swap

Sky Grade uses SkyWater to build a soft sky mask, separating sky from water and people. If no clear
sky is found the tool says so. Sky-only controls adjust Exposure, Highlights, Dehaze, Clarity,
Contrast, Saturation, and Temperature without touching the subject.

Sky Swap uses the downloadable Merona Skies pack: photographic CC0 HDR captures (Clear Day,
Golden Hour, Dusk, Storm, Night), tone mapped on the phone. The plate is sampled through a
perspective spherical sky projection aligned to the detected horizon, so Scale, Position X/Y, and
Rotation keep the clouds' photographed perspective at every setting and wrap cleanly across the
sky. Match scene light balances exposure against the detected sky.

Scene Match then relights the foreground toward the new sky. It uses time-of-day exposure and
colour profiles, directional light from Light X/Y, atmospheric haze near the sky boundary, edge
light wrap around subjects, and optional skin-tone protection. Every part has a strength control
and can be disabled. The renderer then blends behind the detected mask. Complex reflections, fine
branches, and water may need mask refinement; the Foreground Region source can retouch the scene
manually after the swap. Swapping is a composite, not generative sky synthesis.

## Sidecars, undo, and export

AI settings are stored in `filesDir/ai-edits/<photo>.json`. Cached mattes, depth, and sky maps live
in `filesDir/ai-cache/<photo>/` and are disposable. Undo and redo cover AI state changes, accepted
removals, and AI controls in the current session. Export, share, and batch export load the AI
sidecar and apply the stack after object removal, geometry, and colour rendering:

1. Clean Detail
2. Sky Grade or Sky Swap
3. Depth Studio focus, light, and Graphite
4. Detail Boost or Detail 2x

## Model sources and licences

- MODNet: https://huggingface.co/Xenova/modnet, Apache-2.0.
- Depth Anything V2 Small: https://huggingface.co/onnx-community/depth-anything-v2-small, Apache-2.0.
- U2Netp: https://huggingface.co/BritishWerewolf/U-2-Netp, Apache-2.0.
- Real-ESRGAN General x4v3: https://huggingface.co/openpixels-app/browser-models, BSD-3-Clause.
- Real-ESRGAN x2plus ONNX: https://huggingface.co/swyrocks/unfade-realesrgan-x2plus-onnx,
  BSD-3-Clause.
- SlimSAM 77-uniform quantized ONNX: https://huggingface.co/Xenova/slimsam-77-uniform,
  Apache-2.0.
- Retinexformer ONNX sample: https://github.com/Kazuhito00/Retinexformer-ONNX-Sample, MIT code;
  check the upstream checkpoint dataset notices before redistribution.
- SkyWater SegFormer B2: https://huggingface.co/Realcat/skywater_seg, MIT; confirm the upstream
  licence notice before redistribution.
- Merona Skies: Poly Haven pure-sky HDRIs, CC0. Credits and source list are in
  [THIRD_PARTY_NOTICES.md](../THIRD_PARTY_NOTICES.md).
- Copies of the notices are collected in [THIRD_PARTY_NOTICES.md](../THIRD_PARTY_NOTICES.md).

## Known limits

- MODNet is people-first. U2Netp is a light single-object fallback, not a universal segmenter.
- Depth is relative, so focus and lighting controls use 0 to 100 rather than metres or f-stops.
- Detail 2x streams tiles and supports up to 48 MP output. Very large exports depend on device
  memory and can take minutes.
- Region local edits exclude lens correction, colour-fringing removal, vignette, and AI models.
- Tap Select runs on the editing preview and can take several seconds per tap.
- Clean Detail is conservative and intentionally gated for dark photos.
- Sky Swap is a designed composite and has limits on water and glass reflections. Merona Skies
  uses 2K HDR plates in this release. Scene Match is controlled colour and light processing, not
  generative relighting.
- AOT-GAN, face restoration, diffusion inpainting, and generative expand are not offered.

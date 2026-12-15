# AI studio features

Merona 0.9.3 adds a shared AI workspace under the AI tab. Every feature runs on the phone after a
one-time model pack download. Models are never bundled in the APK. The source, size, RAM estimate,
and licence for each pack are shown in Settings and in the model manager.

## Feature packs

- **Portrait & Depth**: MODNet fp32 (25.9 MB) for portrait hair and shoulder alpha, Depth Anything
  V2 Small fp32 (99.1 MB) for relative depth, and U2Netp (4.6 MB) for a light single-object mask.
- **Detail 2x**: Real-ESRGAN General x4v3 in balanced, keep-texture, and strong-cleanup variants
  (14.6 MB total).
- **Clean Detail**: Retinexformer low-light ONNX model (6.8 MB).
- **Sky Grade**: SkyWater SegFormer B2 fp32 (99.3 MB).

Downloads use Android DownloadManager, keep Wi-Fi-only as the default, and verify each file with
SHA-256 before installation. Feature packs are stored under
`Android/data/app.merona.photo/files/models/<pack-id>/`.

## Editor flows

### Depth Studio

Depth Studio uses the cached portrait or object matte and depth map. Open it from AI, then use the
Focus, Light, and Depth tabs.

- **Focus**: Drift depth blur with Amount, Blur, Depth of field, Bokeh glow, Focus plane, and Keep
  everyone sharp. Tap the photo to move the focus pin. Focus is based on relative nearness, not
  fake f-stops.
- **Light**: None, Atelier, Rim, Beam, Daybreak, and Torch cards with Amount, Light X/Y, Power,
  Softness, Warmth, Background light, Background warmth, and card-specific Fill, Rim width, Spot
  size, Falloff, Brightness, and Air controls. Graphite adds a monochrome finish over any card.
- **Depth**: Show depth map, Show matte, Analyze or Refresh maps, Save depth PNG, and Refine
  subject brush with Add and Subtract modes.

Depth Studio is non-destructive. Focus, light, and Graphite settings live in `ai-edits` and export
re-renders them at full resolution. The focus pin and map caches are keyed to the photo. Changing
geometry after analysis clears stale maps.

### Regions

The Regions button opens the shared mask workspace. Auto Person runs MODNet, Auto Object runs
U2Netp, and both can be refined with Add/Subtract brush strokes stored in the editable sidecar.
Show matte previews the mask. Save cutout PNG writes a transparent subject cutout to
Pictures/Merona. The same mask feeds Depth Studio lighting and edge refinement.

### Detail 2x

Detail 2x is a non-destructive enhancement node.

- **Detail Boost** keeps the source dimensions.
- **Detail 2x** doubles export width and height.
- Texture levels: Balanced, Keep texture, and Strong cleanup.

The editor shows a fast proxy preview. Export runs the full tiled model in a background worker.
Because phone CPU time grows steeply with pixels, AI detail export is limited to 1 MP. Larger
photos should be cropped first; the panel shows the current size and warns when over the limit.
The export dialog and share path apply the same node, so dimensions and pixels match.

### Clean Detail

Clean Detail is exposure-gated. On already bright or heavily highlight-clipped photos the panel
says the photo is already bright and leaves the toggle off; the user can still enable it manually.
The Strength slider blends a smooth low-frequency exposure and colour correction over the
original texture, with highlight protection built in. Large exports run the model on a small proxy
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

Sky Swap offers procedural Merona Skies (Clear Day, Golden Hour, Dusk, Storm, Night) with Scale,
Position X/Y, Rotation, Blend, and Match scene light controls. It blends the chosen sky behind the
detected mask. Complex reflections, fine branches, and water may need mask refinement. Swapping is
a composite, not generative sky synthesis.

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
- Retinexformer ONNX sample: https://github.com/Kazuhito00/Retinexformer-ONNX-Sample, MIT code;
  check the upstream checkpoint dataset notices before redistribution.
- SkyWater SegFormer B2: https://huggingface.co/Realcat/skywater_seg, MIT; confirm the upstream
  licence notice before redistribution.
- Copies of the notices are collected in [THIRD_PARTY_NOTICES.md](../THIRD_PARTY_NOTICES.md).

## Known limits

- MODNet is people-first. U2Netp is a light single-object fallback, not a universal segmenter.
- Depth is relative, so focus and lighting controls use 0 to 100 rather than metres or f-stops.
- Detail export is capped at 1 MP on phone CPU; larger images need cropping.
- Clean Detail is conservative and intentionally gated for dark photos.
- Sky Swap is a designed composite and has limits on water and glass reflections.
- AOT-GAN, face restoration, diffusion inpainting, and generative expand are not offered.

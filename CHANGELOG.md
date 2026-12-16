# Changelog

Every signed build from **0.1.0** through **0.9.7**, newest first. The table is the short version:
what changed, when it was built, and the one measurable effect. Detailed write-ups live in
[docs/BENCHMARK.md](docs/BENCHMARK.md) for the colour iterations.

The 210-pair mean CIEDE2000 is quoted in the colour rows; it starts when the corpus starts
(0.8.19). Earlier builds predate the benchmark.

| Version | Built | What changed |
|---|---|---|
| 0.9.7 | 2026-12-16 17:20 | Merona now uses the Tone Curve adaptive launcher icon, monochrome icon, obsidian splash canvas, and Settings brand lockup. Camera2 lens discovery reads physical back sensors and 35mm-equivalent focal lengths, so phones with ultrawide, main, and 5x telephoto lenses show the actual optical stops instead of a hardcoded 3x button. |
| 0.9.6 | 2026-12-16 17:00 | Sky Swap gets horizon alignment and Scene Match foreground relighting with exposure, warmth, directional light, haze, edge light wrap, and skin protection. Regions adds Tap Select with SlimSAM and a Foreground mask source. Detail 2x adds native Real-ESRGAN x2plus and streams tiles into the final bitmap, removing the 4 MP cap up to 48 MP output. Model licence metadata now uses full-width rows, and the camera viewfinder fits between the top bar and shutter controls. |
| 0.9.5 | 2026-12-16 11:00 | Sky Swap now uses spherical perspective projection for the HDR sky plates, preventing clamped vertical colour streaks at small scale or high pan. Depth Studio rim light is edge-limited instead of flooding the subject, depth blur has a stronger falloff plus background blur protection, and AI sliders use a fast live preview while dragging. Regions keeps the brush size ring only while resizing, paints live strokes during a drag, and gives Delete a clean compact action button. |
| 0.9.4 | 2026-12-15 21:45 | Regions becomes a multi-mask selective editor with local Light, Curve, Colour, Grading, Blur, Effects, and Detail controls. Manual brush, linear/radial gradients, colour and luminance ranges, feather, invert, colour/opacity matte, two-finger zoom, cutout, and model-free Regions work without downloads; Person, Object, and Sky are optional masks. Detail 2x uses area-averaged native 4x downsampling, larger overlap tiles, a real AI preview, and a 4 MP export limit. Clean Detail uses one luminance gain in linear light, removing the red cast. Sky Swap uses five downloadable CC0 2K HDR Poly Haven sky plates tone mapped on device, plus Depth Studio brush size. |
| 0.9.3 | 2026-12-15 20:35 | On-device AI studio. AI hub adds Depth Studio (Drift focus blur, Atelier/Rim/Beam/Daybreak/Torch lighting, Graphite monochrome, focus pin, depth and matte views, refine brush), Regions (MODNet portrait and U2Netp object masks, cutout PNG), Detail Boost and Detail 2x with Real-ESRGAN x4v3, Clean Detail low-light with exposure gate and camera capture step, Grade Assist with explainable suggestions and amount, and Sky Grade plus procedural Sky Swap. Four feature packs download on demand with SHA-256 checks; AI state persists in sidecars, works with undo/redo, save thumbnails, share, single and batch export. |
| 0.9.2 | 2026-12-15 18:42 | Object removal reads ONNX output as NCHW planes instead of RGB interleaved, fixing the black-and-white tiled grid fill. Undo cancels an object-removal candidate, reverts accepted removals, and also reverts persisted removals after reopening a photo in the session. Camera captures keep the untouched full frame in Merona Home with filter and crop sidecar data; the viewfinder stays filtered and the device gallery gets the filtered JPEG. Model catalogue now lists MI-GAN (28 MB), LaMa (103 MB, dynamic, fp16-stored weights), and LaMa Compact (37 MB, quantized); the older 208 MB LaMa export is replaced and stale model files are removed. |
| 0.9.1 | 2026-12-14 22:30 | Object removal fixes. A live ring on the photo and a source-pixel diameter show the brush size while the slider moves. During masking, one finger paints, two fingers pinch to zoom up to 6x and drag the photo. AOT-GAN is removed because its face-only checkpoint filled general photos with black-and-white artifacts; leftover AOT-GAN files are deleted and the default clears. |
| 0.9.0 | 2026-12-06 21:30 | Object removal. Brush a mask on the full frame, run a downloaded ONNX model on the phone, then keep the fill or run it again. Model manager in Settings lists MI-GAN (28 MB), LaMa (208 MB), and AOT-GAN (61 MB) with RAM, speed, source, and licence; weights download on demand and are checked against SHA-256. Accepted removals persist in a sidecar, participate in undo/redo, and are composited into full-resolution exports. ONNX Runtime 1.32 runs inference; patch blending stays in `merona-core`. 57 Rust tests. |
| 0.8.37 | 2026-12-01 19:55 | Point-curve interpolation replaced piecewise-linear with monotone cubic (Fritsch-Carlson), which is what the reference editor uses: curve-only isolation pairs improve 4.12 / 3.68 / 3.07 / 2.91 → 3.05 / 2.76 / 2.36 / 2.43 dE; ΔE2000 3.162 → **3.145**, Tungsten 800 **3.82 → 3.62** |
| 0.8.36 | 2026-12-01 04:05 | Clarity rebuilt as a broad (~0.5 % of short side) luminance local-contrast operator and Dehaze's black offset raised 0.10 → 0.16, both from isolation exports; positive sliders only; negative branches keep the old behaviour, so the 210 is unchanged at **3.162** |
| 0.8.35 | 2026-12-01 03:10 | Sharpening calibrated against a reference-editor isolation pair (3.85 → 2.75, matches Amount 40 within 7%); colour grading rebuilt; mobile imports it under the legacy `SplitToning*` keys and the tint is a per-channel gain, not an additive delta; ΔE2000 3.165 → **3.162** |
| 0.8.34 | 2026-12-01 01:40 | HSL band weights are now a partition of unity (they were summed, applying ~1.7x the slider in warm hues and ~1.1x in cool ones); saturation gain 1.15 → 1.0 and positive-luminance 0.26 → 0.44 re-calibrated against the averaged model; ΔE2000 **3.255 → 3.165**, Fine 100 2.47 → 2.08, Soft 400 2.72 → 2.54 |
| 0.8.33 | 2026-11-30 21:40 | A/B export proves the reference editor ignores the `<crs:Look>` block on JPEGs (vivid profile is a raw-only profile); the Vivid γ1.40 stage is removed and Vivid 50's darkness is modelled as its real negative-Shadows operator; ΔE2000 **3.318 → 3.255**, Vivid 50 **5.26 → 4.82** |
| 0.8.32 | 2026-11-30 14:10 | Clean reference re-export baseline; reference Look approximation, `sceneStd` retune and the XMP `LookName` fix; ΔE2000 **5.056 → 3.318** (the Look premise was later disproved; see 0.8.33) |
| 0.8.31 | 2026-11-30 05:30 | Imported presets no longer apply `ColorGrade*`; the references carry none, so grading import is zeroed; ΔE2000 **3.85 → 3.32** on the clean subset |
| 0.8.30 | 2026-11-29 23:20 | the reference editor's B&W mixer (`crs:GrayMixer*`) implemented; Mono 400 **2.98 → 1.94** |
| 0.8.29 | 2026-11-29 12:05 | Release the point curve's white end toward identity above 0.80 so highlight-heavy presets keep speculars (Tungsten 800 255→235 no longer crushes the top); ΔE2000 3.926 → 3.922, Tungsten 800 4.75 → 4.72 |
| 0.8.28 | 2026-11-29 11:05 | Concentrated the normal-frame shadow lift below 0.35 luma (`pow 3.60 → 5.20`) so Shadow-heavy film looks stop double-lifting the midtones; ΔE2000 3.949 → 3.926, Lifestyle 4.43 → 4.29, Tungsten 800 4.90 → 4.75 |
| 0.8.27 | 2026-11-29 09:40 | Scene-contrast-adaptive Shadows: high-dynamic-range frames (backlit subject under a bright sky) get the broad plateau mask the reference editor uses, evenly lit frames keep the narrow toe mask; ΔE2000 4.015 → 3.949, Lifestyle 4.57 → 4.43, backlit pagoda frame 5.30 → 3.98 |
| 0.8.26 | 2026-11-29 08:10 | Extends the profile hue calibration to Merona's baseline rendering (presets without `crs:Look`) and adds a yellow term to the Color calibration; ΔE2000 4.043 → 4.015, Lifestyle 4.71 → 4.57 |
| 0.8.25 | 2026-11-29 07:05 | Profile calibration from measured per-band hue/chroma error: restored the 70/30 gamut blend, standard profile + Vivid hue corrections (luma-preserving) and warm-hue saturation; ΔE2000 4.192 → 4.043, Portrait 400 4.22 → 3.86, Soft 400 3.85 → 3.78, Vivid 50 5.57 → 5.33, skin 5.79 → 5.60 |
| 0.8.24 | 2026-11-29 03:40 | Tone-response calibration: lighter Contrast/Whites/Highlights, point curve moved after the basic panel, vivid profile curve, narrower whites mask, softer negative Dehaze/Grading, tone-weighted grain; ΔE2000 4.480 → 4.192, Vivid 50 6.29 → 5.57, Tungsten 800 5.33 → 5.03, Fine 100 3.78 → 3.30 |
| 0.8.23 | 2026-11-29 02:05 | Replaced value-noise grain with gradient noise (removes the faint bottom-left → top-right diagonal band in flat grain fields), scaled to the reference editor grain energy, and made the shadow mask more selective; ΔE2000 4.554 → 4.480, LOF8 4.97 → 4.69 |
| 0.8.22 | 2026-11-29 01:10 | Iteration 3: honours `crs:Look` (standard profile/Vivid/Monochrome), gates standard profile by tone so Fine 100 is not double-corrected; Vivid 50 9.55 → 6.35, overall 5.08 → 4.55, skin 6.83 → 6.05 |
| 0.8.21 | 2026-11-29 00:20 | Iteration 2: high-key shadow boost recovers the pagoda, chroma-preserving shadow lift restores Portrait 400 red saturation, scene-gated midtone lift cuts ΔE2000 to 5.11 and skin to 6.88 |
| 0.8.20 | 2026-11-28 23:22 | First 210-pair Merona ↔ the reference editor colour benchmark; compressed large Shadows/Highlights (`1.65/2.55 → 1.15/2.75`, highlight `0.12 → 0.09`), cutting ΔE2000 5.54 → 5.22 and MAE 14.11 → 12.77 without regressing any preset |
| 0.8.19 | 2026-11-28 21:02 | Defaulted Ultra HDR Gain Map baking to OFF (restores vanished thin backlit twigs & matches the reference editor SDR default, toggleable via top-left SDR/HDR pill), added black-toe anchor on Shadows, and replaced gritty sand noise with smooth bilinear film grain |
| 0.8.18 | 2026-11-28 20:36 | Reverted chunky 4K grain cell scaling back to fine `1.0-1.5px` (with smooth 4K amplitude taper) and tightened deep-shadow gamma lift (`1.75` / `pow 2.75`) so backlit darks open fully without over-lifting midtones |
| 0.8.17 | 2026-11-28 20:20 | Upgraded Shadows to a black-anchored gamma/power lift (fixes deep backlit foreground shadows from `-45/255` to match the reference editor) and added resolution-scaled film grain for consistent 4K particle size |
| 0.8.16 | 2026-11-28 20:03 | Added the reference editor PV2012+ scene-adaptive Shadows/Highlights weighting (fixes high-key bright & low-key dark scenes), nudged 1px Sharpening to `~0.99×`, and added the reference editor-style swipe left/right between photos in Editor |
| 0.8.15 | 2026-11-28 19:25 | Added Home `+` Import Source menu (Photo Gallery + File Manager) with multi-photo import, plus phone-gallery style long-press & drag range multi-selection with edge auto-scroll on Home & Filters |
| 0.8.14 | 2026-11-28 04:54 | Fixed pure-emerald ProPhoto→sRGB gamut desaturation (`sample_189` outlier), anchored top-decile specular whites in Highlights, and nudged 1px Sharpening from `0.94×` toward `~0.98×` |
| 0.8.13 | 2026-11-28 04:32 | Flattened 10-decile luma S-wave (`Shadows 0.88/2.0`, gentler S-curve Contrast, HDR knee `0.97`), calmed Aqua/Blue/Purple Vibrance, refined Green HSL (`88°`), and dialed 1px Sharpening/Grain to `~1.00×` |
| 0.8.12 | 2026-11-28 04:01 | Calibrated from 11-pair full-res benchmark: lifted Highlights (`-16/255 → ~0`), boosted 8-neighbour isotropic Sharpening (`0.77× → ~1.0×`), and matched 1px organic Film Grain (`0.55× → ~1.0×`) |
| 0.8.11 | 2026-11-28 03:23 | Upgraded Sharpening to 8-neighbour isotropic (`1.0x` fine leaf/stone edge crispness), matched the reference editor's crisp 1px organic film grain in bright skies, switched Contrast to smooth S-curve & boosted neutral overcast cloud recovery |
| 0.8.10 | 2026-11-28 02:54 | Fixed 0.8.9 HDR highlight desaturation washing out bright blue skies & wispy clouds (gated desaturation strictly to near-neutral blown whites + improved cloud-vs-sky HDR roll-off) |
| 0.8.9 | 2026-11-28 02:42 | Clamped Ultra HDR Gain Map `>= 1.0` (fixes crushed backlit shadows), added film-like HDR highlight desaturation toward white (fixes overcast sky/sunset colour arcs), raised Highlights mask (`0.55`) & balanced Shadows (`0.78`) |
| 0.8.8 | 2026-11-28 02:05 | Replaced additive HSL luminance lift with multiplicative lift (cured milky green/yellow leaves), restored valley mid-shadow depth, and raised HDR knee to `0.96` for crisp bright overcast skies |
| 0.8.7 | 2026-11-28 01:51 | Calibrated Melissa-RGB Yellow/Green HSL centres (`56°`/`92°`) for emerald foliage, lifted Shadows/Blacks midtones (`~+0.25 EV`), and softened sky Vibrance/Highlights saturation for pastel cyan skies |
| 0.8.6 | 2026-11-28 01:38 | Eliminated synthetic CA leaf fringing & lens-warp blur, added edge-aware Ultra HDR gain-map gating & luminance-only local detail, moved RGB Tone Curves + Color Grading to display sRGB, protected blue sky in Highlights |
| 0.8.5 | 2026-11-28 01:22 | Fixed Sharpening/Color NR/Clarity graded-vs-raw colour-shift bug, made Camera Calibration white-point-preserving & moved before Tone/HSL, cooled neutral Red bias & lifted airy cyan skies |
| 0.8.4 | 2026-11-28 01:07 | Calibrated Red/Orange HSL (`4°`/`32°`) & tighter shadow contrast, airier HSL luminance lift + finer film grain, sharper `2560px` static preview, and tappable top-left `HDR`/`SDR` gain-map toggle |
| 0.8.3 | 2026-11-28 00:50 | Fixed overcast sky HDR ring artifact, calibrated Melissa-RGB Green/Yellow HSL centres (`104°`/`66°`), added local tone micro-contrast + 2048px preview sharpness, balanced cyan-green Tint & Shadows |
| 0.8.2 | 2026-11-28 00:39 | Upgraded GPU pipeline to Melissa RGB (ProPhoto RGB working space) + linear Bradford White Balance & luminance-preserving sRGB gamut mapping |
| 0.8.1 | 2026-11-28 00:27 | Fixed `ALPHA_8` Ultra HDR gain-map decode, inverted `Tint` sign, the reference editor-aligned Blue HSL (`222°`) & cool-boosted Vibrance, eliminated double-dimmed grey skies and greenish foliage banding |
| 0.8.0 | 2026-11-27 21:51 | Fixed inverted Highlights/Blacks & milky Shadows/Whites in WGSL tone shader; added local HDR toggle/slider + Android 14+ Ultra HDR Gain Map decoding |
| 0.7.3 | 2026-11-27 21:23 | Fixed Android MediaProvider XMP redaction on GPS-tagged reference-editor DNGs (`ACCESS_MEDIA_LOCATION` + `setRequireOriginal` + NUL stripping) |
| 0.7.2 | 2026-11-27 21:10 | Fixed inverted crop rotation direction on apply; hardened multi-XMP DNG/JPEG preset extraction with import diagnostics |
| 0.7.1 | 2026-11-27 20:51 | Replaced `quick-xml` with pure-Rust XMP parser so reference-editor DNGs import all 100+ parameters cleanly on arm64 |
| 0.7.0 | 2026-11-27 20:40 | Undo/Redo, Hold-for-Original, Preset Strength 0-200%, Save as Preset, Export Options + Film Border & Batch Export, Camera Multi-Lens Zoom & Horizon Level, RGB Calibration & Flip H/V |
| 0.6.3 | 2026-11-27 19:34 | Reference-editor DNG import fix (permissive XMP parser, fast 512 KB header read, compact `.xmp` storage, `GrainFrequency` support) |
| 0.6.2 | 2026-11-27 18:47 | Real frosted backdrop Liquid Glass, LiquidGlassDialog modals, GLES 3.0 3D-LUT live camera filters, rotating camera icons, Pro Auto reset & mode isolation |
| 0.6.1 | 2026-11-27 15:08 | AGSL optical Liquid Glass, tap-to-add/drag-out curves, 4 blur modes, selective copy sheet, fixed DNG/preset import + tabs, persistent camera settings |
| 0.6.0 | 2026-11-27 00:08 | Edited Home previews, 16 curated EmulsionPresets, RGB curves/HSL/grading, 60fps GPU camera filters |
| 0.5.1 | 2026-11-26 23:28 | Home persistence fix, the reference editor crop & ruler sliders, real tap-AF/AE + vertical EV dial, Pro dial |
| 0.5.0 | 2026-11-26 22:54 | Complete liquid-glass UI rework, HSV green-wrap shader fix, camera overhaul, freeform crop & full-res export |
| 0.4.4 | 2026-11-25 23:37 | Camera crash found and fixed; crop no longer blacks out; dial matches the reference editor |
| 0.4.3 | 2026-11-25 23:18 | Crop rewritten on eight handles; pinch zoom; hue shift calmed |
| 0.4.2 | 2026-11-25 22:52 | Home thumbnails, long-press selection, camera rebuilt on TextureView |
| 0.4.1 | 2026-11-25 22:33 | Filter cards share one photographic scene; live camera filter |
| 0.4.0 | 2026-11-25 22:17 | Clear glass, working back button, imports that survive, capture that works |
| 0.3.2 | 2026-11-25 21:56 | Camera controls, pro readout, light/dark/system theme |
| 0.3.1 | 2026-11-25 21:50 | Glass panels stop swallowing the screen; edits persist |
| 0.3.0 | 2026-11-25 18:53 | Liquid glass, four-tab shell, editor chrome, crop, edit groups |
| 0.2.0 | 2026-11-24 22:02 | Real app: gallery of the phone's photos, editor opens them |
| 0.1.0 | 2026-11-24 21:15 | The engine: presets in and out, a real GPU render, exports |

## Notable releases

- **0.9.7**: Merona adaptive launcher icon and Settings branding, plus dynamic Camera2 lens discovery for ultrawide and telephoto sensors.
- **0.9.6**: horizon-aware sky with scene relighting, SlimSAM tap-to-select, native x2 streaming detail, responsive licence cards, and a fixed camera viewfinder layout.
- **0.9.5**: spherical sky projection, corrected rim lighting and stronger depth/background blur, live AI slider preview, and cleaner Regions drawing and actions.
- **0.9.4**: multi-region selective editing, manual and auto masks, local adjustments, better Detail and Clean Detail pipelines, and photographic sky plates.
- **0.9.3**: on-device AI studio with depth focus and portrait lighting, regions and cutout,
  Detail 2x, Clean Detail, Grade Assist, and Sky Grade with sky swap.
- **0.9.2**: fixed inpainting output decode, undo coverage for object removal, non-destructive
  camera filters with the original frame preserved in Merona Home, and a refreshed model list
  with a dynamic LaMa export and a 37 MB quantized LaMa Compact.
- **0.9.1**: projected brush size, pinch zoom and pan while masking, and the broken face-only
  AOT-GAN model removed.
- **0.9.0**: on-device object removal with downloadable models, a model manager, persistent
  removals, and full-resolution export compositing.
- **0.8.37**: monotone-cubic tone-curve interpolation; the 210-pair mean reaches **3.145**.
- **0.8.30**: black-and-white mixer; the mono preset drops below 2.0.
- **0.8.19**: first 210-pair colour benchmark, and the baseline every later iteration is measured
  against.
- **0.7.0**: undo/redo, hold-to-compare, preset strength, save-as-preset, batch export, camera
  multi-lens zoom.
- **0.1.0**: the engine: presets in and out, a real GPU render, exports.

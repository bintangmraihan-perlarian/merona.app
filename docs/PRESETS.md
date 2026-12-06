# Preset formats

A preset is **a partial set of parameter deltas**, not a complete edit. An absent field means
"leave the current value"; Merona keeps unknown fields so an import → export round trip does not
silently drop settings it does not model.

## What Merona imports

| format | how it is read |
|---|---|
| `.xmp` | the XMP packet's `crs:*` attributes, curves and Look block |
| DNG-wrapped XMP | the TIFF container is walked to tag 700 (`XMLPacket`), then parsed as XMP |
| `.lrtemplate` | the legacy Lua-table format: `value.settings` keys and flat `x, y` curve lists |

A DNG preset and its `.xmp` sidecar are not always identical. The DNG variant may rewrite the
camera profile to an embedded profile and omit empty strings; Merona reads both and warns when the
profile changes how the preset renders.

## What Merona applies

| group | fields |
|---|---|
| tone | `Exposure2012`, `Contrast2012`, `Highlights2012`, `Shadows2012`, `Whites2012`, `Blacks2012` |
| curves | `ToneCurvePV2012`, `ToneCurvePV2012Red/Green/Blue` |
| colour | `Temperature`/`IncrementalTemperature`, `Tint`/`IncrementalTint`, `Vibrance`, `Saturation` |
| HSL | `HueAdjustment*`, `SaturationAdjustment*`, `LuminanceAdjustment*` for eight bands |
| grading | `SplitToning*`, `ColorGrade*` |
| black and white | `ConvertToGrayscale`, `GrayMixer*` |
| detail | `Texture`, `Clarity2012`, `Dehaze`, `Sharpness`, `LuminanceSmoothing`, `ColorNoiseReduction` |
| effects | `GrainAmount`, `GrainSize`, `GrainRoughness`, `PostCropVignetteAmount` |
| optics | `LensProfileEnable`, `AutoLateralCA` |
| calibration | `RedHue`, `RedSaturation`, `GreenHue`, `GreenSaturation`, `BlueHue`, `BlueSaturation` |
| profile | the `crs:Look` block: standard, vivid or monochrome |

Values are kept as text in the parsed model and converted at the UI boundary. This is what lets an
unknown parameter survive a round trip even when Merona does not render it.

## Local adjustments

Presets can carry gradient or radial masks:

- `GradientBasedCorrections`
- `CircularGradientBasedCorrections`

Merona detects them, applies the **global** settings, and flags the import as "contains local
adjustments (applied globally only)". Mask geometry authored on one photo is meaningless on
another, so this is intentional rather than a silent approximation.

## Look profiles

The `crs:Look` block names a baseline profile. Merona models three:

| profile label | behaviour |
|---|---|
| standard | neutral baseline with hue calibration |
| vivid | stronger colour rendering with its own hue calibration |
| monochrome | black-and-white baseline |

Third-party presets that spell these names differently are matched by suffix, so an imported
"Vivid" profile and a local "Vivid" label select the same path.

## Export

Merona writes two artefacts:

1. **`.xmp`** — a standard packet with the modelled fields and all four tone curves.
2. **DNG carrier** — a small neutral holder image with the XMP packet in TIFF tag 700. This is the
   container shape commercial mobile preset packs use, and the one the reference mobile editor
   accepts.

Export is preset-level: the settings are preserved, but the receiving editor applies its own
rendering. No edit round-trip is claimed.

## Deliberately not supported

- DRM-protected or encrypted preset packs. Merona only reads ordinary, unencrypted files the user
  already owns.
- Copying a rendered image's look back into parameters (no reverse engineering of another app's
  pipeline).
- Applying a preset's local mask geometry to a different photo.

## Compatibility statement

Merona is not affiliated with, endorsed by, or sponsored by any camera, film, or software vendor.
XMP and DNG are open format names; the `crs:` namespace is a format identifier. Product names are
otherwise omitted from this repository.

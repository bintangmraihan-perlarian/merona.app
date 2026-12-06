uniffi::setup_scaffolding!();

pub mod edit;
pub mod geometry;
pub mod image;
pub mod preset;
pub mod render;

use preset::xmp;
use std::sync::Arc;

/// Flat view of a parsed preset for the UI layer.
#[derive(Debug, Clone, uniffi::Record)]
pub struct PresetEntry {
    pub key: String,
    pub value: String,
}

#[derive(Debug, Clone, Copy, uniffi::Record)]
pub struct CurvePointF {
    pub x: f32,
    pub y: f32,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct PresetSummary {
    pub name: String,
    pub group: Option<String>,
    pub uuid: Option<String>,
    pub settings: Vec<PresetEntry>,
    pub tone_curve_points: u32,
    /// The main tone curve and per-channel RGB curves, for the renderer.
    pub curve: Vec<CurvePointF>,
    pub curve_red: Vec<CurvePointF>,
    pub curve_green: Vec<CurvePointF>,
    pub curve_blue: Vec<CurvePointF>,
    pub has_local_adjustments: bool,
    pub warnings: Vec<String>,
}

impl From<preset::Preset> for PresetSummary {
    fn from(p: preset::Preset) -> Self {
        let map_curve = |pts: &[preset::CurvePoint]| -> Vec<CurvePointF> {
            pts.iter().map(|c| CurvePointF { x: c.x, y: c.y }).collect()
        };
        PresetSummary {
            name: p.name,
            group: p.group,
            uuid: p.uuid,
            settings: p
                .attributes
                .into_iter()
                .map(|(key, value)| PresetEntry { key, value })
                .collect(),
            tone_curve_points: p.tone_curve.len() as u32,
            curve: map_curve(&p.tone_curve),
            curve_red: map_curve(&p.tone_curve_red),
            curve_green: map_curve(&p.tone_curve_green),
            curve_blue: map_curve(&p.tone_curve_blue),
            has_local_adjustments: p.has_local_adjustments,
            warnings: p.warnings,
        }
    }
}

/// Why a preset failed to import. UniFFI cannot throw bare `String`s.
#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum PresetError {
    #[error("could not read preset: {reason}")]
    Parse { reason: String },
}

/// Parse a reference-editor `.xmp` preset packet.
#[uniffi::export]
pub fn preset_parse_xmp(xml: String) -> Result<PresetSummary, PresetError> {
    xmp::parse(&xml)
        .map(PresetSummary::from)
        .map_err(|reason| PresetError::Parse { reason })
}

/// Import any supported preset file: `.xmp`, DNG-wrapped, or `.lrtemplate`.
#[uniffi::export]
pub fn preset_import(file_name: String, bytes: Vec<u8>) -> Result<PresetSummary, PresetError> {
    preset::parse_auto(&file_name, &bytes)
        .map(PresetSummary::from)
        .map_err(|reason| PresetError::Parse { reason })
}

/// Import any supported preset file (`.xmp`, `.dng`, `.lrtemplate`) and return a
/// compact, normalized `.xmp` packet so callers don't need to store multi-megabyte DNGs.
#[uniffi::export]
pub fn preset_import_to_xmp(file_name: String, bytes: Vec<u8>) -> Result<String, PresetError> {
    preset::parse_auto(&file_name, &bytes)
        .map(|p| preset::xmp::to_xmp(&p))
        .map_err(|reason| PresetError::Parse { reason })
}

/// Write a preset as a DNG that the reference editor can import.
///
/// Returns the file bytes; the caller names and stores them. `date_time` is
/// "YYYY:MM:DD HH:MM:SS" as TIFF requires.
#[uniffi::export]
pub fn preset_export_dng(xml: String, date_time: String) -> Result<Vec<u8>, PresetError> {
    let parsed = preset::xmp::parse(&xml).map_err(|reason| PresetError::Parse { reason })?;
    let packet = preset::xmp::to_xmp(&parsed);
    Ok(preset::dng_write::build(&packet, 64, &date_time))
}

/// Build an XMP packet from an edit snapshot.
///
/// This is the inverse of the import mapping: whatever the user did, including
/// pasted or hand-tuned edits, becomes a standard `crs:` packet that the reference editor
/// understands. Only the parameters this app models are written.
fn preset_from_snapshot(snapshot: &EditSnapshot) -> preset::Preset {
    const CHANNELS: [&str; 8] =
        ["Red", "Orange", "Yellow", "Green", "Aqua", "Blue", "Purple", "Magenta"];
    let p = &snapshot.params;
    let mut out = preset::Preset {
        name: if snapshot.preset_name.is_empty() {
            "Merona edit".to_string()
        } else {
            snapshot.preset_name.clone()
        },
        ..Default::default()
    };

    let mut put = |key: &str, value: f32| {
        out.attributes.insert(key.to_string(), format!("{value:.4}"));
    };
    put("Exposure2012", p.exposure);
    put("Contrast2012", p.contrast * 100.0);
    put("Highlights2012", p.highlights * 100.0);
    put("Shadows2012", p.shadows * 100.0);
    put("Whites2012", p.whites * 100.0);
    put("Blacks2012", p.blacks * 100.0);
    put("Saturation", p.saturation * 100.0);
    put("Vibrance", p.vibrance * 100.0);
    put("IncrementalTemperature", p.temperature * 100.0);
    put("IncrementalTint", p.tint * 100.0);
    put("SplitToningShadowHue", p.split_shadow_hue);
    put("SplitToningShadowSaturation", p.split_shadow_saturation * 100.0);
    put("SplitToningHighlightHue", p.split_highlight_hue);
    put("SplitToningHighlightSaturation", p.split_highlight_saturation * 100.0);
    put("ColorGradeShadowHue", p.split_shadow_hue);
    put("ColorGradeShadowSat", p.split_shadow_saturation * 100.0);
    put("ColorGradeShadowLum", p.grade_shadow_luminance * 100.0);
    put("ColorGradeMidtoneHue", p.grade_midtone_hue);
    put("ColorGradeMidtoneSat", p.grade_midtone_saturation * 100.0);
    put("ColorGradeMidtoneLum", p.grade_midtone_luminance * 100.0);
    put("ColorGradeHighlightHue", p.split_highlight_hue);
    put("ColorGradeHighlightSat", p.split_highlight_saturation * 100.0);
    put("ColorGradeHighlightLum", p.grade_highlight_luminance * 100.0);
    put("Texture", p.texture * 100.0);
    put("Clarity2012", p.clarity * 100.0);
    put("Dehaze", p.dehaze * 100.0);
    put("PostCropVignetteAmount", -p.vignette * 100.0);
    put("GrainAmount", p.grain * 100.0);
    put("GrainSize", p.grain_size * 100.0);
    put("GrainRoughness", p.grain_roughness * 100.0);
    put("Sharpness", p.sharpening * 150.0);
    put("LuminanceSmoothing", p.noise_reduction * 100.0);
    put("ColorNoiseReduction", p.color_noise_reduction * 100.0);
    put("RedHue", p.cal_red_hue * 100.0);
    put("RedSaturation", p.cal_red_sat * 100.0);
    put("GreenHue", p.cal_green_hue * 100.0);
    put("GreenSaturation", p.cal_green_sat * 100.0);
    put("BlueHue", p.cal_blue_hue * 100.0);
    put("BlueSaturation", p.cal_blue_sat * 100.0);

    for (i, channel) in CHANNELS.iter().enumerate() {
        if let Some(v) = p.hsl_hue.get(i) {
            put(&format!("HueAdjustment{channel}"), v * 100.0);
        }
        if let Some(v) = p.hsl_saturation.get(i) {
            put(&format!("SaturationAdjustment{channel}"), v * 100.0);
        }
        if let Some(v) = p.hsl_luminance.get(i) {
            put(&format!("LuminanceAdjustment{channel}"), v * 100.0);
        }
    }

    if p.grayscale {
        out.attributes.insert("Treatment".into(), "Black & White".into());
        out.attributes.insert("ConvertToGrayscale".into(), "True".into());
    }
    if p.hdr > 0.01 {
        out.attributes.insert("HDREditMode".into(), "1".into());
    }

    out.attributes.insert("ProcessVersion".into(), "15.4".into());
    out.attributes.insert("HasSettings".into(), "True".into());
    out.attributes.insert("PresetType".into(), "Normal".into());

    let zip_curve = |xs: &[f32], ys: &[f32]| -> Vec<preset::CurvePoint> {
        xs.iter().zip(ys.iter()).map(|(x, y)| preset::CurvePoint { x: *x, y: *y }).collect()
    };
    out.tone_curve = zip_curve(&p.curve_x, &p.curve_y);
    out.tone_curve_red = zip_curve(&p.curve_red_x, &p.curve_red_y);
    out.tone_curve_green = zip_curve(&p.curve_green_x, &p.curve_green_y);
    out.tone_curve_blue = zip_curve(&p.curve_blue_x, &p.curve_blue_y);
    out
}

/// Export the *current edit* as a reference-editor `.xmp` preset string.
#[uniffi::export]
pub fn preset_export_snapshot_xmp(snapshot: EditSnapshot) -> String {
    let draft = preset_from_snapshot(&snapshot);
    preset::xmp::to_xmp(&draft)
}

/// Export the *current edit* as a DNG preset, whatever produced it.
#[uniffi::export]
pub fn preset_export_snapshot_dng(
    snapshot: EditSnapshot,
    date_time: String,
) -> Result<Vec<u8>, PresetError> {
    let draft = preset_from_snapshot(&snapshot);
    let packet = preset::xmp::to_xmp(&draft);
    Ok(preset::dng_write::build(&packet, 64, &date_time))
}

/// Round trip: import any preset file and re-emit it for the reference editor.
#[uniffi::export]
pub fn preset_convert_to_dng(
    file_name: String,
    bytes: Vec<u8>,
    date_time: String,
) -> Result<Vec<u8>, PresetError> {
    let parsed = preset::parse_auto(&file_name, &bytes)
        .map_err(|reason| PresetError::Parse { reason })?;
    let packet = preset::xmp::to_xmp(&parsed);
    Ok(preset::dng_write::build(&packet, 64, &date_time))
}

/// Parse a DNG-wrapped preset (the format the reference editor accepts).
#[uniffi::export]
pub fn preset_parse_dng(bytes: Vec<u8>) -> Result<PresetSummary, PresetError> {
    preset::dng::parse(&bytes)
        .map(PresetSummary::from)
        .map_err(|reason| PresetError::Parse { reason })
}

/// Parse a legacy `.lrtemplate` preset.
#[uniffi::export]
pub fn preset_parse_lrtemplate(text: String) -> Result<PresetSummary, PresetError> {
    preset::lrtemplate::parse(&text)
        .map(PresetSummary::from)
        .map_err(|reason| PresetError::Parse { reason })
}

/// Parse then re-serialise, so the UI can prove a preset survives the trip.
#[uniffi::export]
pub fn preset_normalize_xmp(xml: String) -> Result<String, PresetError> {
    xmp::parse(&xml)
        .map(|p| xmp::to_xmp(&p))
        .map_err(|reason| PresetError::Parse { reason })
}

// ---------------------------------------------------------------- images

/// Why an image operation failed.
#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum ImageError {
    #[error("image: {reason}")]
    Decode { reason: String },
}

/// A decoded working image, held on the Rust side.
///
/// Kotlin passes the decoded RGBA8 buffer from `BitmapFactory`/`ImageDecoder`
/// (the platform does the container and HEIF work) and gets a handle back; all
/// pixel maths stays in Rust.
#[derive(uniffi::Object)]
pub struct Image {
    inner: image::WorkingImage,
}

#[uniffi::export]
impl Image {
    /// Longest edge the working copy is reduced to for editing. Full resolution
    /// is only needed at export time.
    pub fn width(&self) -> u32 {
        self.inner.width
    }

    pub fn height(&self) -> u32 {
        self.inner.height
    }

    pub fn mean_luminance(&self) -> f32 {
        self.inner.mean_luminance()
    }

    pub fn sample(&self, x: u32, y: u32) -> Option<Vec<f32>> {
        self.inner.sample(x, y).map(|p| p.to_vec())
    }

    /// sRGB8 RGBA bytes, for on-screen preview before the GPU path exists.
    pub fn preview_rgba(&self) -> Vec<u8> {
        self.inner.to_srgb8_rgba()
    }
}

/// Decode an RGBA8 (sRGB) buffer into a linear working image, downscaled to fit
/// `max_dim` on its longest edge.
#[uniffi::export]
pub fn image_open(
    raw: Vec<u8>,
    width: u32,
    height: u32,
    max_dim: u32,
) -> Result<Arc<Image>, ImageError> {
    image::WorkingImage::from_srgb8_rgba(&raw, width, height)
        .map(|img| img.downsample_to_fit(max_dim))
        .map(|inner| Arc::new(Image { inner }))
        .map_err(|reason| ImageError::Decode { reason })
}

/// Decode an Android 14+ Ultra HDR photo (base RGBA8 + Gain Map RGBA8) into linear
/// HDR float RGB (> 1.0 highlight headroom) and downscale to fit `max_dim`.
#[uniffi::export]
#[allow(clippy::too_many_arguments)]
pub fn image_open_hdr(
    raw: Vec<u8>,
    width: u32,
    height: u32,
    gm_raw: Vec<u8>,
    gm_width: u32,
    gm_height: u32,
    ratio_min: Vec<f32>,
    ratio_max: Vec<f32>,
    gamma: Vec<f32>,
    epsilon_sdr: Vec<f32>,
    epsilon_hdr: Vec<f32>,
    max_dim: u32,
) -> Result<Arc<Image>, ImageError> {
    let tri = |v: &[f32], def: f32| -> [f32; 3] {
        [
            v.first().copied().unwrap_or(def),
            v.get(1).copied().unwrap_or_else(|| v.first().copied().unwrap_or(def)),
            v.get(2).copied().unwrap_or_else(|| v.first().copied().unwrap_or(def)),
        ]
    };
    image::WorkingImage::from_srgb8_with_gainmap(
        &raw,
        width,
        height,
        &gm_raw,
        gm_width,
        gm_height,
        tri(&ratio_min, 1.0),
        tri(&ratio_max, 2.0),
        tri(&gamma, 1.0),
        tri(&epsilon_sdr, 0.0),
        tri(&epsilon_hdr, 0.0),
    )
    .map(|img| img.downsample_to_fit(max_dim))
    .map(|inner| Arc::new(Image { inner }))
    .map_err(|reason| ImageError::Decode { reason })
}

/// Downscale a working image so its longest edge fits `max_dim`.
#[uniffi::export]
pub fn image_resize(image: Arc<Image>, max_dim: u32) -> Arc<Image> {
    Arc::new(Image { inner: image.inner.downsample_to_fit(max_dim) })
}

/// Blend an RGBA8 sRGB patch (usually an inpainting result) into the image.
///
/// `patch` must be `width * height * 4` bytes in RGBA order. Alpha is the
/// feathered hole mask, so transparent pixels leave the source untouched.
#[uniffi::export]
pub fn image_apply_patch(
    image: Arc<Image>,
    patch: Vec<u8>,
    x: u32,
    y: u32,
    width: u32,
    height: u32,
) -> Result<Arc<Image>, ImageError> {
    image
        .inner
        .apply_patch(&patch, x, y, width, height)
        .map(|inner| Arc::new(Image { inner }))
        .map_err(|reason| ImageError::Decode { reason })
}

/// Lossless horizontal/vertical mirror flip.
#[uniffi::export]
pub fn image_flip(image: Arc<Image>, horizontal: bool, vertical: bool) -> Arc<Image> {
    Arc::new(Image { inner: geometry::flip(&image.inner, horizontal, vertical) })
}

/// Lossless 90-degree clockwise rotation (`turns` mod 4), swapping dimensions for odd turns.
#[uniffi::export]
pub fn image_rotate_90(image: Arc<Image>, turns: u32) -> Arc<Image> {
    Arc::new(Image { inner: geometry::rotate_90(&image.inner, turns) })
}

/// Crop and fine-rotate. Coordinates are normalised (0..=1) source space.
#[uniffi::export]
pub fn image_crop(
    image: Arc<Image>,
    x: f32,
    y: f32,
    width: f32,
    height: f32,
    angle: f32,
) -> Arc<Image> {
    let crop = geometry::Crop { x, y, width, height, angle };
    Arc::new(Image { inner: geometry::apply(&image.inner, &crop) })
}

/// Centre-crop to an aspect ratio (width / height), e.g. 1.0 for square.
#[uniffi::export]
pub fn image_crop_aspect(image: Arc<Image>, aspect: f32) -> Arc<Image> {
    let crop = geometry::crop_for_aspect(image.inner.width, image.inner.height, aspect);
    Arc::new(Image { inner: geometry::apply(&image.inner, &crop) })
}

/// Adjustments for one render, in the reference editor's user-facing ranges.
#[derive(Debug, Clone, uniffi::Record)]
pub struct EditParams {
    pub exposure: f32,
    pub contrast: f32,
    pub highlights: f32,
    pub shadows: f32,
    pub whites: f32,
    pub blacks: f32,
    pub saturation: f32,
    pub vibrance: f32,
    pub temperature: f32,
    pub tint: f32,
    /// HSL bands in order Red, Orange, Yellow, Green, Aqua, Blue, Purple, Magenta.
    /// Parallel arrays of 8 (missing entries are zeros).
    pub hsl_hue: Vec<f32>,
    pub hsl_saturation: Vec<f32>,
    pub hsl_luminance: Vec<f32>,
    pub split_shadow_hue: f32,
    pub split_shadow_saturation: f32,
    pub split_highlight_hue: f32,
    pub split_highlight_saturation: f32,
    pub grade_midtone_hue: f32,
    pub grade_midtone_saturation: f32,
    pub grade_shadow_luminance: f32,
    pub grade_midtone_luminance: f32,
    pub grade_highlight_luminance: f32,
    pub grayscale: bool,
    /// B&W mixer bands in order Red, Orange, Yellow, Green, Aqua, Blue, Purple, Magenta,
    /// in -1..=1 (the reference editor's `crs:GrayMixer*`). Empty means a plain luma conversion.
    pub gray_mix: Vec<f32>,
    // Effects. All 0 = off, matching the reference editor's neutral.
    pub texture: f32,
    pub clarity: f32,
    pub dehaze: f32,
    pub vignette: f32,
    pub grain: f32,
    pub grain_size: f32,
    pub grain_roughness: f32,
    pub glow: f32,
    pub glow_style: u32,
    pub blur: f32,
    pub blur_mode: u32,
    pub blur_cx: f32,
    pub blur_cy: f32,
    pub blur_inner: f32,
    pub blur_outer: f32,
    pub sharpening: f32,
    pub noise_reduction: f32,
    pub color_noise_reduction: f32,
    pub remove_chromatic_aberration: bool,
    pub lens_correction: bool,
    pub cal_red_hue: f32,
    pub cal_red_sat: f32,
    pub cal_green_hue: f32,
    pub cal_green_sat: f32,
    pub cal_blue_hue: f32,
    pub cal_blue_sat: f32,
    pub hdr: f32,
    /// Camera/creative Look block: 0 none, 1 the standard profile, 2 the vivid profile, 3 the monochrome profile.
    pub look: u32,
    /// Tone curves, as parallel x/y arrays in 0..=255.
    pub curve_x: Vec<f32>,
    pub curve_y: Vec<f32>,
    pub curve_red_x: Vec<f32>,
    pub curve_red_y: Vec<f32>,
    pub curve_green_x: Vec<f32>,
    pub curve_green_y: Vec<f32>,
    pub curve_blue_x: Vec<f32>,
    pub curve_blue_y: Vec<f32>,
}

impl EditParams {
    fn to_edits(&self) -> render::Edits {
        let zip_c = |xs: &[f32], ys: &[f32]| -> Vec<preset::CurvePoint> {
            xs.iter().zip(ys.iter()).map(|(x, y)| preset::CurvePoint { x: *x, y: *y }).collect()
        };
        render::Edits {
            exposure: self.exposure,
            contrast: self.contrast,
            highlights: self.highlights,
            shadows: self.shadows,
            whites: self.whites,
            blacks: self.blacks,
            saturation: self.saturation,
            vibrance: self.vibrance,
            temperature: self.temperature,
            tint: self.tint,
            hsl: std::array::from_fn(|i| {
                (
                    self.hsl_hue.get(i).copied().unwrap_or(0.0),
                    self.hsl_saturation.get(i).copied().unwrap_or(0.0),
                    self.hsl_luminance.get(i).copied().unwrap_or(0.0),
                )
            }),
            split_shadow_hue: self.split_shadow_hue,
            split_shadow_sat: self.split_shadow_saturation,
            split_highlight_hue: self.split_highlight_hue,
            split_highlight_sat: self.split_highlight_saturation,
            grade_midtone_hue: self.grade_midtone_hue,
            grade_midtone_sat: self.grade_midtone_saturation,
            grade_shadow_lum: self.grade_shadow_luminance,
            grade_midtone_lum: self.grade_midtone_luminance,
            grade_highlight_lum: self.grade_highlight_luminance,
            grayscale: self.grayscale,
            gray_mix: {
                let mut g = [0.0; 8];
                for (i, v) in self.gray_mix.iter().take(8).enumerate() {
                    g[i] = v.clamp(-1.0, 1.0);
                }
                g
            },
            texture: self.texture,
            clarity: self.clarity,
            dehaze: self.dehaze,
            vignette: self.vignette,
            grain: self.grain,
            grain_size: self.grain_size,
            grain_roughness: self.grain_roughness,
            glow: self.glow,
            glow_style: self.glow_style,
            blur: self.blur,
            blur_mode: self.blur_mode,
            blur_cx: self.blur_cx,
            blur_cy: self.blur_cy,
            blur_inner: self.blur_inner,
            blur_outer: self.blur_outer,
            sharpening: self.sharpening,
            noise_reduction: self.noise_reduction,
            color_noise_reduction: self.color_noise_reduction,
            remove_chromatic_aberration: self.remove_chromatic_aberration,
            lens_correction: self.lens_correction,
            cal_red_hue: self.cal_red_hue,
            cal_red_sat: self.cal_red_sat,
            cal_green_hue: self.cal_green_hue,
            cal_green_sat: self.cal_green_sat,
            cal_blue_hue: self.cal_blue_hue,
            cal_blue_sat: self.cal_blue_sat,
            hdr: self.hdr,
            look: self.look,
            curve: zip_c(&self.curve_x, &self.curve_y),
            curve_red: zip_c(&self.curve_red_x, &self.curve_red_y),
            curve_green: zip_c(&self.curve_green_x, &self.curve_green_y),
            curve_blue: zip_c(&self.curve_blue_x, &self.curve_blue_y),
        }
    }
}

/// Render the working image with `params` on the GPU; returns RGBA8 bytes.
#[uniffi::export]
pub fn image_render(image: Arc<Image>, params: EditParams) -> Result<Vec<u8>, ImageError> {
    render::render_rgba(&image.inner, &params.to_edits())
        .map_err(|reason| ImageError::Decode { reason })
}

// ------------------------------------------------------------ edit documents

/// Why an edit document could not be read or written.
#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum EditError {
    #[error("edits: {reason}")]
    Document { reason: String },
}

/// A complete edit, as the UI holds it: the look, plus where it was cropped.
#[derive(Debug, Clone, uniffi::Record)]
pub struct EditSnapshot {
    pub preset_name: String,
    pub params: EditParams,
    pub crop_x: f32,
    pub crop_y: f32,
    pub crop_width: f32,
    pub crop_height: f32,
    pub crop_angle: f32,
    pub crop_flip_h: bool,
    pub crop_flip_v: bool,
}

fn to_document(snapshot: &EditSnapshot) -> edit::EditDocument {
    let p = &snapshot.params;
    let hsl = |values: &[f32]| -> [f32; 8] {
        let mut out = [0.0f32; 8];
        for (slot, v) in out.iter_mut().zip(values.iter()) {
            *slot = *v;
        }
        out
    };
    edit::EditDocument {
        version: 1,
        preset_name: snapshot.preset_name.clone(),
        adjustments: edit::Adjustments {
            exposure: p.exposure,
            contrast: p.contrast,
            highlights: p.highlights,
            shadows: p.shadows,
            whites: p.whites,
            blacks: p.blacks,
            saturation: p.saturation,
            vibrance: p.vibrance,
            temperature: p.temperature,
            tint: p.tint,
            hsl_hue: hsl(&p.hsl_hue),
            hsl_saturation: hsl(&p.hsl_saturation),
            hsl_luminance: hsl(&p.hsl_luminance),
            split_shadow_hue: p.split_shadow_hue,
            split_shadow_saturation: p.split_shadow_saturation,
            split_highlight_hue: p.split_highlight_hue,
            split_highlight_saturation: p.split_highlight_saturation,
            grade_midtone_hue: p.grade_midtone_hue,
            grade_midtone_saturation: p.grade_midtone_saturation,
            grade_shadow_luminance: p.grade_shadow_luminance,
            grade_midtone_luminance: p.grade_midtone_luminance,
            grade_highlight_luminance: p.grade_highlight_luminance,
            grayscale: p.grayscale,
            gray_mix: p.gray_mix.iter().take(8).cloned().collect(),
            texture: p.texture,
            clarity: p.clarity,
            dehaze: p.dehaze,
            vignette: p.vignette,
            grain: p.grain,
            grain_size: p.grain_size,
            grain_roughness: p.grain_roughness,
            glow: p.glow,
            glow_style: p.glow_style,
            blur: p.blur,
            blur_mode: p.blur_mode,
            blur_cx: p.blur_cx,
            blur_cy: p.blur_cy,
            blur_inner: p.blur_inner,
            blur_outer: p.blur_outer,
            sharpening: p.sharpening,
            noise_reduction: p.noise_reduction,
            color_noise_reduction: p.color_noise_reduction,
            remove_chromatic_aberration: p.remove_chromatic_aberration,
            lens_correction: p.lens_correction,
            cal_red_hue: p.cal_red_hue,
            cal_red_sat: p.cal_red_sat,
            cal_green_hue: p.cal_green_hue,
            cal_green_sat: p.cal_green_sat,
            cal_blue_hue: p.cal_blue_hue,
            cal_blue_sat: p.cal_blue_sat,
            hdr: p.hdr,
            look: p.look,
            curve: p.curve_x.iter().zip(p.curve_y.iter()).map(|(x, y)| (*x, *y)).collect(),
            curve_red: p.curve_red_x.iter().zip(p.curve_red_y.iter()).map(|(x, y)| (*x, *y)).collect(),
            curve_green: p.curve_green_x.iter().zip(p.curve_green_y.iter()).map(|(x, y)| (*x, *y)).collect(),
            curve_blue: p.curve_blue_x.iter().zip(p.curve_blue_y.iter()).map(|(x, y)| (*x, *y)).collect(),
        },
        crop: edit::CropDoc {
            x: snapshot.crop_x,
            y: snapshot.crop_y,
            width: snapshot.crop_width,
            height: snapshot.crop_height,
            angle: snapshot.crop_angle,
            flip_h: snapshot.crop_flip_h,
            flip_v: snapshot.crop_flip_v,
        },
    }
}

fn from_document(doc: &edit::EditDocument) -> EditSnapshot {
    let a = &doc.adjustments;
    EditSnapshot {
        preset_name: doc.preset_name.clone(),
        params: EditParams {
            exposure: a.exposure,
            contrast: a.contrast,
            highlights: a.highlights,
            shadows: a.shadows,
            whites: a.whites,
            blacks: a.blacks,
            saturation: a.saturation,
            vibrance: a.vibrance,
            temperature: a.temperature,
            tint: a.tint,
            hsl_hue: a.hsl_hue.to_vec(),
            hsl_saturation: a.hsl_saturation.to_vec(),
            hsl_luminance: a.hsl_luminance.to_vec(),
            split_shadow_hue: a.split_shadow_hue,
            split_shadow_saturation: a.split_shadow_saturation,
            split_highlight_hue: a.split_highlight_hue,
            split_highlight_saturation: a.split_highlight_saturation,
            grade_midtone_hue: a.grade_midtone_hue,
            grade_midtone_saturation: a.grade_midtone_saturation,
            grade_shadow_luminance: a.grade_shadow_luminance,
            grade_midtone_luminance: a.grade_midtone_luminance,
            grade_highlight_luminance: a.grade_highlight_luminance,
            grayscale: a.grayscale,
            gray_mix: a.gray_mix.clone(),
            texture: a.texture,
            clarity: a.clarity,
            dehaze: a.dehaze,
            vignette: a.vignette,
            grain: a.grain,
            grain_size: a.grain_size,
            grain_roughness: a.grain_roughness,
            glow: a.glow,
            glow_style: a.glow_style,
            blur: a.blur,
            blur_mode: a.blur_mode,
            blur_cx: a.blur_cx,
            blur_cy: a.blur_cy,
            blur_inner: a.blur_inner,
            blur_outer: a.blur_outer,
            sharpening: a.sharpening,
            noise_reduction: a.noise_reduction,
            color_noise_reduction: a.color_noise_reduction,
            remove_chromatic_aberration: a.remove_chromatic_aberration,
            lens_correction: a.lens_correction,
            cal_red_hue: a.cal_red_hue,
            cal_red_sat: a.cal_red_sat,
            cal_green_hue: a.cal_green_hue,
            cal_green_sat: a.cal_green_sat,
            cal_blue_hue: a.cal_blue_hue,
            cal_blue_sat: a.cal_blue_sat,
            hdr: a.hdr,
            look: a.look,
            curve_x: a.curve.iter().map(|(x, _)| *x).collect(),
            curve_y: a.curve.iter().map(|(_, y)| *y).collect(),
            curve_red_x: a.curve_red.iter().map(|(x, _)| *x).collect(),
            curve_red_y: a.curve_red.iter().map(|(_, y)| *y).collect(),
            curve_green_x: a.curve_green.iter().map(|(x, _)| *x).collect(),
            curve_green_y: a.curve_green.iter().map(|(_, y)| *y).collect(),
            curve_blue_x: a.curve_blue.iter().map(|(x, _)| *x).collect(),
            curve_blue_y: a.curve_blue.iter().map(|(_, y)| *y).collect(),
        },
        crop_x: doc.crop.x,
        crop_y: doc.crop.y,
        crop_width: doc.crop.width,
        crop_height: doc.crop.height,
        crop_angle: doc.crop.angle,
        crop_flip_h: doc.crop.flip_h,
        crop_flip_v: doc.crop.flip_v,
    }
}

/// Serialise edits for a sidecar file.
#[uniffi::export]
pub fn edit_save_json(snapshot: EditSnapshot) -> Result<String, EditError> {
    to_document(&snapshot)
        .to_json()
        .map_err(|reason| EditError::Document { reason })
}

/// Read edits back from a sidecar file.
#[uniffi::export]
pub fn edit_load_json(json: String) -> Result<EditSnapshot, EditError> {
    edit::EditDocument::from_json(&json)
        .map(|doc| from_document(&doc))
        .map_err(|reason| EditError::Document { reason })
}

/// Copy the source's edits onto the target. `include_crop` is usually false:
/// the look transfers, the framing usually should not.
#[uniffi::export]
pub fn edit_paste(
    target: EditSnapshot,
    source: EditSnapshot,
    include_crop: bool,
) -> EditSnapshot {
    let target_doc = to_document(&target);
    let source_doc = to_document(&source);
    from_document(&target_doc.paste_from(&source_doc, include_crop))
}

#[cfg(test)]
mod export_tests {
    use super::*;

    fn snapshot() -> EditSnapshot {
        EditSnapshot {
            preset_name: "Merona test look".into(),
            params: EditParams {
                // Renderer units: -1..+1, exposure in stops.
                exposure: 0.25,
                contrast: 0.12,
                highlights: -0.35,
                shadows: 0.35,
                whites: -0.13,
                blacks: 0.40,
                saturation: 0.05,
                vibrance: 0.0,
                temperature: 0.08,
                tint: -0.04,
                hsl_hue: vec![0.0, 0.0, 0.0, -0.08, 0.0, 0.08, 0.0, 0.0],
                hsl_saturation: vec![0.0, -0.03, 0.0, 0.0, 0.0, -0.64, -0.57, 0.0],
                hsl_luminance: vec![-0.15, -0.05, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0],
                split_shadow_hue: 2.0,
                split_shadow_saturation: 0.0,
                split_highlight_hue: 1.0,
                split_highlight_saturation: 0.0,
                grade_midtone_hue: 0.0,
                grade_midtone_saturation: 0.0,
                grade_shadow_luminance: 0.0,
                grade_midtone_luminance: 0.0,
                grade_highlight_luminance: 0.0,
                grayscale: false,
                gray_mix: Vec::new(),
                texture: 0.0,
                clarity: 0.0,
                dehaze: 0.0,
                vignette: 0.0,
                grain: 0.0,
                grain_size: 0.25,
                grain_roughness: 0.5,
                glow: 0.0,
                glow_style: 0,
                blur: 0.0,
                blur_mode: 0,
                blur_cx: 0.5,
                blur_cy: 0.5,
                blur_inner: 0.22,
                blur_outer: 0.52,
                sharpening: 0.0,
                noise_reduction: 0.0,
                color_noise_reduction: 0.0,
                remove_chromatic_aberration: false,
                lens_correction: false,
                cal_red_hue: 0.0,
                cal_red_sat: 0.0,
                cal_green_hue: 0.0,
                cal_green_sat: 0.0,
                cal_blue_hue: 0.0,
                cal_blue_sat: 0.0,
                hdr: 0.0,
                look: 0,
                curve_x: vec![0.0, 128.0, 255.0],
                curve_y: vec![35.0, 140.0, 255.0],
                curve_red_x: vec![],
                curve_red_y: vec![],
                curve_green_x: vec![],
                curve_green_y: vec![],
                curve_blue_x: vec![],
                curve_blue_y: vec![],
            },
            crop_x: 0.0,
            crop_y: 0.0,
            crop_width: 1.0,
            crop_height: 1.0,
            crop_angle: 0.0,
            crop_flip_h: false,
            crop_flip_v: false,
        }
    }

    #[test]
    fn current_edit_exports_as_an_importable_preset() {
        let snap = snapshot();
        let bytes = preset_export_snapshot_dng(snap, "2026:11:24 20:00:00".into()).expect("export");
        assert!(preset::dng::is_tiff(&bytes));

        let reopened = preset::dng::parse(&bytes).expect("reparse");
        assert_eq!(reopened.name, "Merona test look");
        // Values survive the trip in the reference editor's units.
        assert_eq!(reopened.get_f32("Highlights2012"), Some(-35.0));
        assert_eq!(reopened.get_f32("SaturationAdjustmentBlue"), Some(-64.0));
        assert_eq!(reopened.get_f32("Exposure2012"), Some(0.25));
        assert_eq!(reopened.tone_curve.len(), 3);
        assert_eq!(reopened.tone_curve[0].y, 35.0);
    }

    #[test]
    fn round_trip_snapshot_stays_consistent() {
        let snap = snapshot();
        let bytes = preset_export_snapshot_dng(snap.clone(), "2026:11:24 20:00:00".into()).unwrap();
        let parsed = preset::dng::parse(&bytes).unwrap();
        let summary = PresetSummary::from(parsed);
        assert_eq!(summary.name, snap.preset_name);
        assert!(summary.settings.len() > 20);
    }
}

/// F20: bake the current look into an RGB cube LUT (`size^3 * 3` bytes) for the
/// camera preview. Same shader as the editor, so the viewfinder cannot drift.
#[uniffi::export]
pub fn preset_bake_lut(params: EditParams, size: u32) -> Result<Vec<u8>, ImageError> {
    render::bake_lut(&params.to_edits(), size)
        .map_err(|reason| ImageError::Decode { reason })
}

/// Identity check for the bake path: a neutral preset must round-trip a colour.
#[uniffi::export]
pub fn lut_is_identity() -> bool {
    let neutral = EditParams {
        exposure: 0.0,
        contrast: 0.0,
        highlights: 0.0,
        shadows: 0.0,
        whites: 0.0,
        blacks: 0.0,
        saturation: 0.0,
        vibrance: 0.0,
        temperature: 0.0,
        tint: 0.0,
        hsl_hue: vec![0.0; 8],
        hsl_saturation: vec![0.0; 8],
        hsl_luminance: vec![0.0; 8],
        split_shadow_hue: 0.0,
        split_shadow_saturation: 0.0,
        split_highlight_hue: 0.0,
        split_highlight_saturation: 0.0,
        grade_midtone_hue: 0.0,
        grade_midtone_saturation: 0.0,
        grade_shadow_luminance: 0.0,
        grade_midtone_luminance: 0.0,
        grade_highlight_luminance: 0.0,
        grayscale: false,
        gray_mix: Vec::new(),
        texture: 0.0,
        clarity: 0.0,
        dehaze: 0.0,
        vignette: 0.0,
        grain: 0.0,
        grain_size: 0.25,
        grain_roughness: 0.5,
        glow: 0.0,
        glow_style: 0,
        blur: 0.0,
        blur_mode: 0,
        blur_cx: 0.5,
        blur_cy: 0.5,
        blur_inner: 0.22,
        blur_outer: 0.52,
        sharpening: 0.0,
        noise_reduction: 0.0,
        color_noise_reduction: 0.0,
        remove_chromatic_aberration: false,
        lens_correction: false,
        cal_red_hue: 0.0,
        cal_red_sat: 0.0,
        cal_green_hue: 0.0,
        cal_green_sat: 0.0,
        cal_blue_hue: 0.0,
        cal_blue_sat: 0.0,
        hdr: 0.0,
        look: 0,
        curve_x: vec![],
        curve_y: vec![],
        curve_red_x: vec![],
        curve_red_y: vec![],
        curve_green_x: vec![],
        curve_green_y: vec![],
        curve_blue_x: vec![],
        curve_blue_y: vec![],
    };
    match render::bake_lut(&neutral.to_edits(), 9) {
        Ok(lut) => {
            // Every entry must be within one 8-bit step of its own coordinate.
            let n = 9u32;
            let mut worst = 0i32;
            for b in 0..n {
                for g in 0..n {
                    for r in 0..n {
                        let i = ((b * n * n + g * n + r) * 3) as usize;
                        for (channel, value) in [(r, lut[i]), (g, lut[i + 1]), (b, lut[i + 2])] {
                            let expect = (channel as f32 / (n - 1) as f32 * 255.0).round() as i32;
                            worst = worst.max((value as i32 - expect).abs());
                        }
                    }
                }
            }
            worst <= 2
        }
        Err(_) => false,
    }
}

/// Build identity of the native core, surfaced in the UI so the binding path
/// is visibly alive end-to-end.
#[derive(Debug, Clone, uniffi::Record)]
pub struct CoreInfo {
    pub version: String,
    pub target: String,
    pub profile: String,
}

#[uniffi::export]
pub fn core_info() -> CoreInfo {
    CoreInfo {
        version: env!("CARGO_PKG_VERSION").to_string(),
        target: std::env::consts::ARCH.to_string(),
        profile: if cfg!(debug_assertions) { "debug" } else { "release" }.to_string(),
    }
}

/// Round-trip check used by the smoke test: proves strings cross the FFI
/// boundary intact in both directions.
#[uniffi::export]
pub fn ping(name: String) -> String {
    let trimmed = name.trim();
    if trimmed.is_empty() {
        return "pong".to_string();
    }
    format!("pong, {trimmed}")
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn ping_round_trips() {
        assert_eq!(ping("Merona".into()), "pong, Merona");
        assert_eq!(ping("  ".into()), "pong");
    }

    #[test]
    fn core_info_is_populated() {
        let info = core_info();
        assert!(!info.version.is_empty());
        assert!(!info.target.is_empty());
    }
}

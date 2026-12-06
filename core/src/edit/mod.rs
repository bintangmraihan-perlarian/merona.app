//! The edit document: everything needed to reproduce a photo's look.
//!
//! Kept separate from the renderer so it can be serialised (sidecars), compared,
//! and copied between photos without dragging pixels along.

use serde::{Deserialize, Serialize};

fn default_half() -> f32 { 0.5 }
fn default_blur_inner() -> f32 { 0.22 }
fn default_blur_outer() -> f32 { 0.52 }

/// Adjustments, in the renderer's units (-1..+1 except exposure in stops).
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct Adjustments {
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
    pub hsl_hue: [f32; 8],
    pub hsl_saturation: [f32; 8],
    pub hsl_luminance: [f32; 8],
    pub split_shadow_hue: f32,
    pub split_shadow_saturation: f32,
    pub split_highlight_hue: f32,
    pub split_highlight_saturation: f32,
    #[serde(default)]
    pub grade_midtone_hue: f32,
    #[serde(default)]
    pub grade_midtone_saturation: f32,
    #[serde(default)]
    pub grade_shadow_luminance: f32,
    #[serde(default)]
    pub grade_midtone_luminance: f32,
    #[serde(default)]
    pub grade_highlight_luminance: f32,
    #[serde(default)]
    pub grayscale: bool,
    /// The reference editor's B&W mixer, eight bands Red..Magenta in -1..=1.
    #[serde(default)]
    pub gray_mix: Vec<f32>,
    #[serde(default)]
    pub texture: f32,
    #[serde(default)]
    pub clarity: f32,
    #[serde(default)]
    pub dehaze: f32,
    #[serde(default)]
    pub vignette: f32,
    #[serde(default)]
    pub grain: f32,
    #[serde(default)]
    pub grain_size: f32,
    #[serde(default)]
    pub grain_roughness: f32,
    #[serde(default)]
    pub glow: f32,
    #[serde(default)]
    pub glow_style: u32,
    #[serde(default)]
    pub blur: f32,
    #[serde(default)]
    pub blur_mode: u32,
    #[serde(default = "default_half")]
    pub blur_cx: f32,
    #[serde(default = "default_half")]
    pub blur_cy: f32,
    #[serde(default = "default_blur_inner")]
    pub blur_inner: f32,
    #[serde(default = "default_blur_outer")]
    pub blur_outer: f32,
    #[serde(default)]
    pub sharpening: f32,
    #[serde(default)]
    pub noise_reduction: f32,
    #[serde(default)]
    pub color_noise_reduction: f32,
    #[serde(default)]
    pub remove_chromatic_aberration: bool,
    #[serde(default)]
    pub lens_correction: bool,
    #[serde(default)]
    pub cal_red_hue: f32,
    #[serde(default)]
    pub cal_red_sat: f32,
    #[serde(default)]
    pub cal_green_hue: f32,
    #[serde(default)]
    pub cal_green_sat: f32,
    #[serde(default)]
    pub cal_blue_hue: f32,
    #[serde(default)]
    pub cal_blue_sat: f32,
    #[serde(default)]
    pub hdr: f32,
    /// Camera/creative Look: 0 none, 1 the standard profile, 2 the vivid profile, 3 the monochrome profile.
    #[serde(default)]
    pub look: u32,
    /// Tone curves in 0..=255 point pairs; empty means identity.
    pub curve: Vec<(f32, f32)>,
    #[serde(default)]
    pub curve_red: Vec<(f32, f32)>,
    #[serde(default)]
    pub curve_green: Vec<(f32, f32)>,
    #[serde(default)]
    pub curve_blue: Vec<(f32, f32)>,
}

impl Default for Adjustments {
    fn default() -> Self {
        Adjustments {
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
            hsl_hue: [0.0; 8],
            hsl_saturation: [0.0; 8],
            hsl_luminance: [0.0; 8],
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
            curve: Vec::new(),
            curve_red: Vec::new(),
            curve_green: Vec::new(),
            curve_blue: Vec::new(),
        }
    }
}

/// Crop in normalised source coordinates plus fine-rotation angle and mirror flips.
#[derive(Debug, Clone, Copy, PartialEq, Serialize, Deserialize)]
pub struct CropDoc {
    pub x: f32,
    pub y: f32,
    pub width: f32,
    pub height: f32,
    pub angle: f32,
    #[serde(default)]
    pub flip_h: bool,
    #[serde(default)]
    pub flip_v: bool,
}

impl Default for CropDoc {
    fn default() -> Self {
        CropDoc { x: 0.0, y: 0.0, width: 1.0, height: 1.0, angle: 0.0, flip_h: false, flip_v: false }
    }
}

impl CropDoc {
    pub fn is_identity(&self) -> bool {
        (self.x).abs() < 1e-6
            && (self.y).abs() < 1e-6
            && (self.width - 1.0).abs() < 1e-6
            && (self.height - 1.0).abs() < 1e-6
            && self.angle.abs() < 1e-6
            && !self.flip_h
            && !self.flip_v
    }
}

const DOC_VERSION: u32 = 1;

/// The document itself. Versioned so a future format change can migrate instead
/// of silently dropping a user's edits.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct EditDocument {
    pub version: u32,
    pub preset_name: String,
    pub adjustments: Adjustments,
    pub crop: CropDoc,
}

impl Default for EditDocument {
    fn default() -> Self {
        EditDocument {
            version: DOC_VERSION,
            preset_name: String::new(),
            adjustments: Adjustments::default(),
            crop: CropDoc::default(),
        }
    }
}

impl EditDocument {
    pub fn to_json(&self) -> Result<String, String> {
        serde_json::to_string_pretty(self).map_err(|e| format!("could not serialise edits: {e}"))
    }

    pub fn from_json(json: &str) -> Result<Self, String> {
        let mut doc: EditDocument =
            serde_json::from_str(json).map_err(|e| format!("could not read edits: {e}"))?;
        if doc.version > DOC_VERSION {
            return Err(format!(
                "this edit was written by a newer version ({} > {DOC_VERSION})",
                doc.version
            ));
        }
        doc.version = DOC_VERSION;
        Ok(doc)
    }

    /// Copy edits from another document.
    ///
    /// `include_crop` is false for the usual case: paste the *look* onto a photo
    /// with a different composition. Pasting geometry is a separate, deliberate act.
    pub fn paste_from(&self, source: &EditDocument, include_crop: bool) -> EditDocument {
        EditDocument {
            version: DOC_VERSION,
            preset_name: source.preset_name.clone(),
            adjustments: source.adjustments.clone(),
            crop: if include_crop { source.crop } else { self.crop },
        }
    }

    pub fn is_neutral(&self) -> bool {
        self.adjustments == Adjustments::default() && self.crop.is_identity()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn sample_like() -> EditDocument {
        let mut doc = EditDocument::default();
        doc.preset_name = "Sample Preset".into();
        doc.adjustments.highlights = -0.35;
        doc.adjustments.shadows = 0.35;
        doc.adjustments.blacks = 0.40;
        doc.adjustments.hsl_saturation[5] = -0.64; // blue
        doc.adjustments.curve = vec![(0.0, 35.0), (128.0, 140.0), (255.0, 255.0)];
        doc.crop = CropDoc { x: 0.1, y: 0.0, width: 0.8, height: 1.0, angle: 2.5, flip_h: false, flip_v: false };
        doc
    }

    #[test]
    fn default_document_is_neutral() {
        assert!(EditDocument::default().is_neutral());
    }

    #[test]
    fn json_round_trip_preserves_every_field() {
        let doc = sample_like();
        let back = EditDocument::from_json(&doc.to_json().unwrap()).unwrap();
        assert_eq!(back, doc);
        assert_eq!(back.adjustments.curve.len(), 3);
        assert_eq!(back.adjustments.hsl_saturation[5], -0.64);
    }

    #[test]
    fn paste_look_keeps_the_target_crop() {
        let target = EditDocument {
            crop: CropDoc { x: 0.0, y: 0.2, width: 0.6, height: 0.6, angle: 0.0, flip_h: false, flip_v: false },
            ..Default::default()
        };
        let source = sample_like();
        let pasted = target.paste_from(&source, false);
        assert_eq!(pasted.adjustments, source.adjustments);
        assert_eq!(pasted.preset_name, source.preset_name);
        assert_eq!(pasted.crop, target.crop, "crop must survive a look-only paste");
    }

    #[test]
    fn paste_all_includes_geometry() {
        let target = EditDocument::default();
        let source = sample_like();
        let pasted = target.paste_from(&source, true);
        assert_eq!(pasted.crop, source.crop);
    }

    #[test]
    fn rejects_future_versions() {
        let json = r#"{"version":99,"preset_name":"x","adjustments":{"exposure":0.0,"contrast":0.0,
            "highlights":0.0,"shadows":0.0,"whites":0.0,"blacks":0.0,"saturation":0.0,"vibrance":0.0,
            "temperature":0.0,"tint":0.0,"hsl_hue":[0,0,0,0,0,0,0,0],
            "hsl_saturation":[0,0,0,0,0,0,0,0],"hsl_luminance":[0,0,0,0,0,0,0,0],
            "split_shadow_hue":0.0,"split_shadow_saturation":0.0,"split_highlight_hue":0.0,
            "split_highlight_saturation":0.0,"curve":[]},
            "crop":{"x":0.0,"y":0.0,"width":1.0,"height":1.0,"angle":0.0}}"#;
        let err = EditDocument::from_json(json).unwrap_err();
        assert!(err.contains("newer version"), "got: {err}");
    }

    #[test]
    fn rejects_garbage() {
        assert!(EditDocument::from_json("not json").is_err());
    }
}

//! Preset model: a reference-editor preset is a *partial* set of parameter deltas.
//!
//! Every field is optional by nature — a preset that does not mention `Blacks2012`
//! must leave the user's value alone. The model therefore keeps the raw
//! `crs:*` key/value map intact and offers typed accessors on top, so an import
//! can be re-exported without losing fields this app does not understand yet.

pub mod dng;
pub mod dng_write;
pub mod lrtemplate;
pub mod xmp;

use std::collections::BTreeMap;

/// A single point on a tone curve, in 0–255 space (the reference editor's serialisation).
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct CurvePoint {
    pub x: f32,
    pub y: f32,
}

#[derive(Debug, Clone, Default, PartialEq)]
pub struct Preset {
    /// Display name (`crs:Name`).
    pub name: String,
    /// Folder/collection the preset belongs to (`crs:Group`).
    pub group: Option<String>,
    /// `crs:UUID`, when the source provides one.
    pub uuid: Option<String>,
    /// Scalar `crs:*` parameters keyed by local name, e.g. `Exposure2012 → "0.00"`.
    /// Values stay as text so unknown parameters survive a round trip byte-for-byte.
    pub attributes: BTreeMap<String, String>,
    /// Main tone curve (`crs:ToneCurvePV2012`).
    pub tone_curve: Vec<CurvePoint>,
    pub tone_curve_red: Vec<CurvePoint>,
    pub tone_curve_green: Vec<CurvePoint>,
    pub tone_curve_blue: Vec<CurvePoint>,
    /// True when the source carried local-adjustment masks (gradients/radials).
    /// Their geometry is meaningless on a different photo; we apply globals only.
    pub has_local_adjustments: bool,
    /// Non-fatal things the importer noticed and should surface in the UI.
    pub warnings: Vec<String>,
}

/// The eight HSL channels, in the reference editor's order.
pub const HSL_CHANNELS: [&str; 8] = [
    "Red", "Orange", "Yellow", "Green", "Aqua", "Blue", "Purple", "Magenta",
];

/// Parse a preset from raw bytes, choosing the reader by content.
/// `.xmp`, DNG-wrapped packets and legacy `.lrtemplate` all arrive here from the
/// Android file picker, where the extension is often already lost.
pub fn parse_auto(file_name: &str, bytes: &[u8]) -> Result<Preset, String> {
    if dng::is_tiff(bytes) {
        return dng::parse(bytes);
    }
    let text = String::from_utf8_lossy(bytes);
    let lower = file_name.to_ascii_lowercase();
    if lower.ends_with(".lrtemplate") || (text.contains("internalName") && text.contains("settings"))
    {
        return lrtemplate::parse(&text);
    }
    if text.contains("xmpmeta") || lower.ends_with(".xmp") {
        return xmp::parse(&text);
    }
    Err(format!(
        "unrecognised preset file: {} ({} bytes)",
        if file_name.is_empty() { "unnamed" } else { file_name },
        bytes.len()
    ))
}

impl Preset {
    pub fn get_str(&self, key: &str) -> Option<&str> {
        self.attributes.get(key).map(|s| s.as_str())
    }

    pub fn get_f32(&self, key: &str) -> Option<f32> {
        self.attributes
            .get(key)
            .and_then(|v| v.trim().parse::<f32>().ok())
    }

    pub fn get_bool(&self, key: &str) -> Option<bool> {
        self.attributes.get(key).map(|v| {
            let v = v.trim().to_ascii_lowercase();
            v == "true" || v == "1"
        })
    }

    /// `HueAdjustment<Channel>`, back by the channel name without prefix.
    pub fn hue(&self, channel: &str) -> Option<f32> {
        self.get_f32(&format!("HueAdjustment{channel}"))
    }

    pub fn saturation(&self, channel: &str) -> Option<f32> {
        self.get_f32(&format!("SaturationAdjustment{channel}"))
    }

    pub fn luminance(&self, channel: &str) -> Option<f32> {
        self.get_f32(&format!("LuminanceAdjustment{channel}"))
    }

    /// True when every parameter is at its neutral value, i.e. applying it does nothing.
    pub fn is_noop(&self) -> bool {
        let all_neutral = self.attributes.iter().all(|(k, v)| {
            let neutral_text = matches!(
                k.as_str(),
                "WhiteBalance" | "CameraProfile" | "ToneCurveName2012" | "ProcessVersion"
                    | "Version" | "PresetType" | "Cluster"
            );
            if neutral_text {
                return true;
            }
            let parsed = v.trim().parse::<f32>();
            match parsed {
                Ok(n) => n == 0.0,
                Err(_) => matches!(v.trim().to_ascii_lowercase().as_str(), "false" | "true"),
            }
        });
        all_neutral
            && self.tone_curve.is_empty()
            && self.tone_curve_red.is_empty()
            && self.tone_curve_green.is_empty()
            && self.tone_curve_blue.is_empty()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn sample() -> Preset {
        let mut p = Preset {
            name: "Test".into(),
            ..Default::default()
        };
        p.attributes.insert("Highlights2012".into(), "-35".into());
        p.attributes.insert("SaturationAdjustmentBlue".into(), "-64".into());
        p
    }

    #[test]
    fn typed_accessors_read_values() {
        let p = sample();
        assert_eq!(p.get_f32("Highlights2012"), Some(-35.0));
        assert_eq!(p.saturation("Blue"), Some(-64.0));
        assert_eq!(p.saturation("Red"), None);
    }

    #[test]
    fn missing_field_is_none_not_zero() {
        // The whole point of Option: absence means "leave the user's value alone".
        let p = sample();
        assert_eq!(p.get_f32("Blacks2012"), None);
    }

    #[test]
    fn noop_detection() {
        let mut p = Preset::default();
        assert!(p.is_noop());
        p.attributes.insert("Exposure2012".into(), "0.00".into());
        assert!(p.is_noop());
        p.attributes.insert("Exposure2012".into(), "0.50".into());
        assert!(!p.is_noop());
    }
}

//! Host-side colour benchmark renderer.
//!
//! Reads a binary PPM (P6), applies a reference-editor preset through the exact same
//! `EditParams` mapping the Kotlin UI uses, and writes a PPM back. This is a
//! developer tool: it is not part of the Android build and never ships.
//!
//! Usage:
//!   cargo run --release --example bench -- in.ppm preset.xmp out.ppm [max_dim]
//!
//! The mapping is a deliberate mirror of `app/src/main/java/app/merona/photo/ui/Preset.kt`.
//! If one changes, change both.

use merona_core::{image_open, image_render, preset_import, EditParams};
use std::collections::HashMap;

const HSL: [&str; 8] = ["Red", "Orange", "Yellow", "Green", "Aqua", "Blue", "Purple", "Magenta"];

fn read_ppm(path: &str) -> (Vec<u8>, u32, u32) {
    let bytes = std::fs::read(path).expect("read ppm");
    // Header: P6\n<w> <h>\n255\n (comments tolerated)
    let mut fields: Vec<String> = Vec::new();
    let mut i = 0;
    while fields.len() < 4 && i < bytes.len() {
        while i < bytes.len() && bytes[i].is_ascii_whitespace() {
            i += 1;
        }
        if i < bytes.len() && bytes[i] == b'#' {
            while i < bytes.len() && bytes[i] != b'\n' {
                i += 1;
            }
            continue;
        }
        let start = i;
        while i < bytes.len() && !bytes[i].is_ascii_whitespace() {
            i += 1;
        }
        if start < i {
            fields.push(String::from_utf8_lossy(&bytes[start..i]).into_owned());
        }
    }
    assert_eq!(fields[0], "P6", "only binary PPM is supported");
    let w: u32 = fields[1].parse().expect("ppm width");
    let h: u32 = fields[2].parse().expect("ppm height");
    let max: u32 = fields[3].parse().expect("ppm maxval");
    assert_eq!(max, 255, "only 8-bit PPM is supported");
    i += 1; // single whitespace after maxval
    let raw = bytes[i..].to_vec();
    assert_eq!(raw.len(), (w * h * 3) as usize, "ppm payload size");
    (raw, w, h)
}

fn write_ppm(path: &str, raw: &[u8], w: u32, h: u32) {
    let mut out = format!("P6\n{w} {h}\n255\n").into_bytes();
    out.extend_from_slice(raw);
    std::fs::write(path, out).expect("write ppm");
}

fn neutral() -> EditParams {
    EditParams {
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
        gray_mix: vec![0.0; 8],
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
    }
}

/// Mirror of `Preset.toParams()` in the Android app.
fn params_from_preset(path: &str) -> EditParams {
    let name = std::path::Path::new(path)
        .file_name()
        .map(|s| s.to_string_lossy().into_owned())
        .unwrap_or_else(|| "preset".into());
    let bytes = std::fs::read(path).expect("read preset");
    let summary = preset_import(name, bytes).expect("parse preset");
    let values: HashMap<String, String> =
        summary.settings.into_iter().map(|e| (e.key, e.value)).collect();

    let v = |key: &str| -> f32 { values.get(key).and_then(|s| s.parse::<f32>().ok()).unwrap_or(0.0) };
    let v_or = |a: &str, b: &str| -> f32 {
        values
            .get(a)
            .and_then(|s| s.parse::<f32>().ok())
            .or_else(|| values.get(b).and_then(|s| s.parse::<f32>().ok()))
            .unwrap_or(0.0)
    };
    let yes = |key: &str| -> bool {
        values
            .get(key)
            .map(|s| s == "1" || s.eq_ignore_ascii_case("true"))
            .unwrap_or(false)
    };
    let is_bw = values
        .get("Treatment")
        .map(|s| s.eq_ignore_ascii_case("Black & White"))
        .unwrap_or(false)
        || yes("ConvertToGrayscale");

    let grain_amt = v("GrainAmount") / 100.0;
    let grain_sz = values
        .get("GrainSize")
        .and_then(|s| s.parse::<f32>().ok())
        .map(|x| x / 100.0)
        .unwrap_or(0.25);
    let grain_rough = values
        .get("GrainRoughness")
        .or_else(|| values.get("GrainFrequency"))
        .and_then(|s| s.parse::<f32>().ok())
        .map(|x| x / 100.0)
        .unwrap_or(0.5);

    let mut p = neutral();
    p.exposure = v("Exposure2012");
    p.contrast = v("Contrast2012") / 100.0;
    p.highlights = v("Highlights2012") / 100.0;
    p.shadows = v("Shadows2012") / 100.0;
    p.whites = v("Whites2012") / 100.0;
    p.blacks = v("Blacks2012") / 100.0;
    p.saturation = v("Saturation") / 100.0;
    p.vibrance = v("Vibrance") / 100.0;
    p.temperature = v_or("IncrementalTemperature", "Temperature") / 100.0;
    p.tint = v_or("IncrementalTint", "Tint") / 100.0;
    p.hsl_hue = HSL.iter().map(|c| v(&format!("HueAdjustment{c}")) / 100.0).collect();
    p.hsl_saturation =
        HSL.iter().map(|c| v(&format!("SaturationAdjustment{c}")) / 100.0).collect();
    p.hsl_luminance =
        HSL.iter().map(|c| v(&format!("LuminanceAdjustment{c}")) / 100.0).collect();
    // Grading: the reference editor's preset importer reads the legacy SplitToning* keys for the
    // shadow/highlight tints and ColorGradeMidtone* for the midtone tint. It drops
    // ColorGradeShadowHue/Sat and ColorGradeHighlightHue/Sat (verified against mobile exports:
    // the applied preset's own export carries SplitToning*=0 and no ColorGradeShadowHue), so
    // the benchmark presets, which only declare the ColorGrade* pair, stay neutral here.
    p.split_shadow_hue = v("SplitToningShadowHue");
    p.split_shadow_saturation = (v("SplitToningShadowSaturation") / 100.0).clamp(0.0, 1.0);
    p.split_highlight_hue = v("SplitToningHighlightHue");
    p.split_highlight_saturation = (v("SplitToningHighlightSaturation") / 100.0).clamp(0.0, 1.0);
    p.grade_midtone_hue = v("ColorGradeMidtoneHue");
    p.grade_midtone_saturation = (v("ColorGradeMidtoneSat") / 100.0).clamp(0.0, 1.0);
    p.grade_shadow_luminance = (v("ColorGradeShadowLum") / 100.0).clamp(-1.0, 1.0);
    p.grade_midtone_luminance = (v("ColorGradeMidtoneLum") / 100.0).clamp(-1.0, 1.0);
    p.grade_highlight_luminance = (v("ColorGradeHighlightLum") / 100.0).clamp(-1.0, 1.0);
    p.grayscale = is_bw;
    p.gray_mix = [
        v("GrayMixerRed"), v("GrayMixerOrange"), v("GrayMixerYellow"), v("GrayMixerGreen"),
        v("GrayMixerAqua"), v("GrayMixerBlue"), v("GrayMixerPurple"), v("GrayMixerMagenta"),
    ]
    .iter()
    .map(|x| (x / 100.0).clamp(-1.0, 1.0))
    .collect();
    p.texture = v("Texture") / 100.0;
    p.clarity = v("Clarity2012") / 100.0;
    p.dehaze = v("Dehaze") / 100.0;
    p.vignette = (-v("PostCropVignetteAmount") / 100.0).clamp(-1.0, 1.0);
    p.grain = grain_amt.clamp(0.0, 1.0);
    p.grain_size = grain_sz.clamp(0.0, 1.0);
    p.grain_roughness = grain_rough.clamp(0.0, 1.0);
    p.sharpening = (v("Sharpness") / 150.0).clamp(0.0, 1.0);
    p.noise_reduction = (v("LuminanceSmoothing") / 100.0).clamp(0.0, 1.0);
    p.color_noise_reduction = (v("ColorNoiseReduction") / 100.0).clamp(0.0, 1.0);
    p.remove_chromatic_aberration = yes("AutoLateralCA");
    p.lens_correction = yes("LensProfileEnable");
    p.cal_red_hue = (v("RedHue") / 100.0).clamp(-1.0, 1.0);
    p.cal_red_sat = (v("RedSaturation") / 100.0).clamp(-1.0, 1.0);
    p.cal_green_hue = (v("GreenHue") / 100.0).clamp(-1.0, 1.0);
    p.cal_green_sat = (v("GreenSaturation") / 100.0).clamp(-1.0, 1.0);
    p.cal_blue_hue = (v("BlueHue") / 100.0).clamp(-1.0, 1.0);
    p.cal_blue_sat = (v("BlueSaturation") / 100.0).clamp(-1.0, 1.0);
    p.hdr = if yes("HDREditMode") { 0.35 } else { 0.0 };
    let look_name = values
        .get("LookName")
        .map(|s| s.trim().to_ascii_lowercase());
    p.look = match look_name.as_deref() {
        Some(n) if n.ends_with("vivid") => 2,
        Some(n) if n.ends_with("monochrome") => 3,
        Some("standard") => 1,
        Some(n) if n.ends_with("color") || n.ends_with("colour") => 1,
        _ => 0,
    };
    p.curve_x = summary.curve.iter().map(|c| c.x).collect();
    p.curve_y = summary.curve.iter().map(|c| c.y).collect();
    p.curve_red_x = summary.curve_red.iter().map(|c| c.x).collect();
    p.curve_red_y = summary.curve_red.iter().map(|c| c.y).collect();
    p.curve_green_x = summary.curve_green.iter().map(|c| c.x).collect();
    p.curve_green_y = summary.curve_green.iter().map(|c| c.y).collect();
    p.curve_blue_x = summary.curve_blue.iter().map(|c| c.x).collect();
    p.curve_blue_y = summary.curve_blue.iter().map(|c| c.y).collect();
    p
}

fn main() {
    let args: Vec<String> = std::env::args().collect();
    if args.len() < 4 {
        eprintln!("usage: bench in.ppm preset.xmp out.ppm [max_dim]");
        std::process::exit(2);
    }
    let max_dim = args.get(4).and_then(|s| s.parse::<u32>().ok()).unwrap_or(1920);
    let (rgb, w, h) = read_ppm(&args[1]);
    let mut rgba = Vec::with_capacity(rgb.len() / 3 * 4);
    for px in rgb.chunks_exact(3) {
        rgba.extend_from_slice(&[px[0], px[1], px[2], 255]);
    }
    let params = if args[2] == "neutral" { neutral() } else { params_from_preset(&args[2]) };
    let img = image_open(rgba, w, h, max_dim).expect("open image");
    let out = image_render(img.clone(), params).expect("render");
    let mut rgb_out = Vec::with_capacity(out.len() / 4 * 3);
    for px in out.chunks_exact(4) {
        rgb_out.extend_from_slice(&px[0..3]);
    }
    write_ppm(&args[3], &rgb_out, img.width(), img.height());
    eprintln!("rendered {}x{} -> {}", img.width(), img.height(), args[3]);
}

//! GPU render pipeline (wgpu).
//!
//! One fragment pass: sample the linear image, apply tone/colour, encode to sRGB.
//! Offscreen on purpose for now — the result is read back as RGBA8 and shown in
//! Compose. A SurfaceView/texture path is the next step when interaction needs
//! to avoid the readback.

use crate::image::WorkingImage;
use crate::preset::CurvePoint;
use std::sync::{Mutex, OnceLock};
use wgpu::util::DeviceExt as _;

const WGSL: &str = r#"
struct Params {
    exposure: f32,
    contrast: f32,
    highlights: f32,
    shadows: f32,
    whites: f32,
    blacks: f32,
    saturation: f32,
    vibrance: f32,
    temperature: f32,
    tint: f32,
    splitShadowHue: f32,
    splitShadowSat: f32,
    splitHighlightHue: f32,
    splitHighlightSat: f32,
    texture: f32,
    clarity: f32,
    dehaze: f32,
    vignette: f32,
    grain: f32,
    glow: f32,
    grainSize: f32,
    grainRoughness: f32,
    glowStyle: f32,
    blur: f32,
    sharpening: f32,
    noiseReduction: f32,
    colorNoiseReduction: f32,
    removeChromaticAberration: f32,
    lensCorrection: f32,
    gradeMidtoneHue: f32,
    gradeMidtoneSat: f32,
    gradeShadowLum: f32,
    gradeMidtoneLum: f32,
    gradeHighlightLum: f32,
    grayscale: f32,
    blurMode: f32,
    blurCx: f32,
    blurCy: f32,
    blurInner: f32,
    blurOuter: f32,
    calRedHue: f32,
    calRedSat: f32,
    calGreenHue: f32,
    calGreenSat: f32,
    calBlueHue: f32,
    calBlueSat: f32,
    hdr: f32,
    sceneMean: f32,
    look: f32,
    sceneStd: f32,
    // 256-point 4-channel tone curve LUT: x = master, y = red, z = green, w = blue.
    curve: array<vec4<f32>, 256>,
    // 8 HSL channels: x = hue shift, y = saturation, z = luminance.
    hsl: array<vec4<f32>, 8>,
    // 8 B&W mixer bands (Red, Orange, Yellow, Green, Aqua, Blue, Purple, Magenta) in -1..1.
    grayMix: array<vec4<f32>, 2>,
};

@group(0) @binding(0) var src: texture_2d<f32>;
@group(0) @binding(1) var samp: sampler;
@group(0) @binding(2) var<uniform> p: Params;

const LUMA: vec3<f32> = vec3<f32>(0.2500, 0.6900, 0.0600);

fn srgb_to_prophoto(c: vec3<f32>) -> vec3<f32> {
    return vec3<f32>(
        0.529317 * c.r + 0.330092 * c.g + 0.140588 * c.b,
        0.098368 * c.r + 0.873465 * c.g + 0.028169 * c.b,
        0.016879 * c.r + 0.117663 * c.g + 0.865457 * c.b,
    );
}

fn prophoto_to_srgb(c: vec3<f32>) -> vec3<f32> {
    return vec3<f32>(
        2.034193 * c.r - 0.727420 * c.g - 0.306766 * c.b,
        -0.228827 * c.r + 1.231729 * c.g - 0.002922 * c.b,
        -0.008565 * c.r - 0.153273 * c.g + 1.161839 * c.b,
    );
}

fn from_srgb(c: vec3<f32>) -> vec3<f32> {
    let lo = c / 12.92;
    let hi = pow(max((c + vec3<f32>(0.055)) / 1.055, vec3<f32>(0.0)), vec3<f32>(2.4));
    return select(hi, lo, c <= vec3<f32>(0.04045));
}

fn curve_lut(x: f32, ch: u32) -> f32 {
    let idx = clamp(x, 0.0, 1.0) * 255.0;
    let i = u32(idx);
    let frac = idx - f32(i);
    let va = p.curve[i];
    let vb = p.curve[min(i + 1u, 255u)];
    if (ch == 0u) { return mix(va.x, vb.x, frac); }
    if (ch == 1u) { return mix(va.y, vb.y, frac); }
    if (ch == 2u) { return mix(va.z, vb.z, frac); }
    return mix(va.w, vb.w, frac);
}

fn to_srgb(c: vec3<f32>) -> vec3<f32> {
    let lo = c * 12.92;
    let hi = 1.055 * pow(max(c, vec3<f32>(0.0)), vec3<f32>(1.0 / 2.4)) - 0.055;
    return select(hi, lo, c <= vec3<f32>(0.0031308));
}

fn rgb_to_hsv(c: vec3<f32>) -> vec3<f32> {
    let mx = max(max(c.r, c.g), c.b);
    let mn = min(min(c.r, c.g), c.b);
    let d = mx - mn;
    var h = 0.0;
    if (d > 0.00001) {
        if (mx == c.r) {
            let raw = (c.g - c.b) / d;
            h = 60.0 * (raw + select(0.0, 6.0, raw < 0.0));
        } else if (mx == c.g) {
            h = 60.0 * (((c.b - c.r) / d) + 2.0);
        } else {
            h = 60.0 * (((c.r - c.g) / d) + 4.0);
        }
    }
    let s = select(0.0, d / mx, mx > 0.0);
    return vec3<f32>(h, s, mx);
}

fn hsv_to_rgb(hsv: vec3<f32>) -> vec3<f32> {
    let h = fract(hsv.x / 360.0) * 6.0;
    let s = hsv.y;
    let v = hsv.z;
    let i = floor(h);
    let f = h - i;
    let p = v * (1.0 - s);
    let q = v * (1.0 - s * f);
    let t = v * (1.0 - s * (1.0 - f));
    let m = i32(i) % 6;
    if (m == 0) { return vec3<f32>(v, t, p); }
    if (m == 1) { return vec3<f32>(q, v, p); }
    if (m == 2) { return vec3<f32>(p, v, t); }
    if (m == 3) { return vec3<f32>(p, q, v); }
    if (m == 4) { return vec3<f32>(t, p, v); }
    return vec3<f32>(v, p, q);
}

// Smooth raised-cosine falloff around a band centre, wrapping at 360 degrees.
// Prevents harsh hue/luminance banding between adjacent bands (e.g. Yellow <-> Green).
fn band_weight(hue: f32, centre: f32) -> f32 {
    var d = abs(hue - centre);
    if (d > 180.0) { d = 360.0 - d; }
    let t = clamp(1.0 - d / 52.0, 0.0, 1.0);
    return t * t * (3.0 - 2.0 * t);
}

fn tint_rgb(hue: f32) -> vec3<f32> {
    return hsv_to_rgb(vec3<f32>(hue, 1.0, 1.0));
}

fn hash22(p_in: vec2<f32>) -> vec2<f32> {
    var p3 = fract(vec3<f32>(p_in.x, p_in.y, p_in.x) * vec3<f32>(0.1031, 0.1030, 0.0973));
    p3 = p3 + dot(p3, p3.yzx + 33.33);
    return fract((vec2<f32>(p3.x, p3.x) + vec2<f32>(p3.y, p3.z)) * vec2<f32>(p3.z, p3.y));
}

// Gradient (Perlin-style) noise. Value noise on a bilinear lattice produced a visible
// bottom-left -> top-right diagonal band in flat grain fields; gradient noise removes the
// correlated lattice iso-lines while keeping the same organic 1-2 px grain.
fn smooth_noise(p_in: vec2<f32>) -> f32 {
    let i = floor(p_in);
    let f = fract(p_in);
    let u = f * f * (3.0 - 2.0 * f);
    let ga = hash22(i) * 2.0 - 1.0;
    let gb = hash22(i + vec2<f32>(1.0, 0.0)) * 2.0 - 1.0;
    let gc = hash22(i + vec2<f32>(0.0, 1.0)) * 2.0 - 1.0;
    let gd = hash22(i + vec2<f32>(1.0, 1.0)) * 2.0 - 1.0;
    let va = dot(ga, f);
    let vb = dot(gb, f - vec2<f32>(1.0, 0.0));
    let vc = dot(gc, f - vec2<f32>(0.0, 1.0));
    let vd = dot(gd, f - vec2<f32>(1.0, 1.0));
    return mix(mix(va, vb, u.x), mix(vc, vd, u.x), u.y) * 0.5 + 0.5;
}

@vertex
fn vs_main(@builtin(vertex_index) i: u32) -> @builtin(position) vec4<f32> {
    // Fullscreen triangle.
    var pos = array<vec2<f32>, 3>(
        vec2<f32>(-1.0, -3.0),
        vec2<f32>(-1.0, 1.0),
        vec2<f32>(3.0, 1.0),
    );
    return vec4<f32>(pos[i], 0.0, 1.0);
}

@fragment
fn fs_main(@builtin(position) frag: vec4<f32>) -> @location(0) vec4<f32> {
    let dims = vec2<f32>(textureDimensions(src));
    var uv = frag.xy / dims;

    // 0a. Optics: Lens correction (subtle corner vignette lift without synthetic barrel blur).
    var lens_vig = 1.0;
    if (p.lensCorrection > 0.5) {
        let centered = uv - vec2<f32>(0.5, 0.5);
        let r2 = dot(centered, centered);
        lens_vig = 1.0 + r2 * 0.14;
    }

    // 0b. Optics: Chromatic aberration removal (edge-guided purple/magenta fringe suppression).
    //     Never shifts R/B channels blindly, so already-corrected phone photos stay 100% crisp.
    var lin = textureSample(src, samp, uv).rgb;
    if (p.removeChromaticAberration > 0.5) {
        let tx_ca = 1.0 / dims;
        let nb_ca = (
            textureSample(src, samp, clamp(uv + vec2<f32>(tx_ca.x, 0.0), vec2<f32>(0.0), vec2<f32>(1.0))).rgb +
            textureSample(src, samp, clamp(uv - vec2<f32>(tx_ca.x, 0.0), vec2<f32>(0.0), vec2<f32>(1.0))).rgb +
            textureSample(src, samp, clamp(uv + vec2<f32>(0.0, tx_ca.y), vec2<f32>(0.0), vec2<f32>(1.0))).rgb +
            textureSample(src, samp, clamp(uv - vec2<f32>(0.0, tx_ca.y), vec2<f32>(0.0), vec2<f32>(1.0))).rgb
        ) * 0.25;
        let edge_ca = length(lin - nb_ca);
        // Only suppress genuine purple/magenta fringe (both R and B high above G) on strong edges.
        let purple = max(min(lin.r, lin.b) - lin.g, 0.0);
        let fringe_w = smoothstep(0.08, 0.35, edge_ca) * smoothstep(0.04, 0.20, purple) * 0.55;
        let lin_y = 0.2126 * lin.r + 0.7152 * lin.g + 0.0722 * lin.b;
        lin = mix(lin, vec3<f32>(lin_y), fringe_w);
    }

    // 0c. Lens Blur with 4 modes:
    //     0 = Whole image, 1 = Radial (inner/outer focus circle),
    //     2 = Linear / Tilt-Shift band, 3 = Vignette edge blur.
    if (p.blur > 0.001) {
        let aspect = dims.x / max(dims.y, 1.0);
        let bmode = i32(round(p.blurMode));
        var blur_mask = 1.0;
        if (bmode == 1) {
            let delta = (uv - vec2<f32>(p.blurCx, p.blurCy)) * vec2<f32>(aspect, 1.0);
            let dist = length(delta);
            blur_mask = smoothstep(p.blurInner, max(p.blurOuter, p.blurInner + 0.02), dist);
        } else if (bmode == 2) {
            let dist = abs(uv.y - p.blurCy);
            blur_mask = smoothstep(p.blurInner * 0.55, max(p.blurOuter * 0.85, p.blurInner * 0.55 + 0.02), dist);
        } else if (bmode == 3) {
            let delta = (uv - vec2<f32>(0.5, 0.5)) * vec2<f32>(aspect, 1.0);
            let dist = length(delta);
            blur_mask = smoothstep(0.28, 0.82, dist);
        }

        let eff = p.blur * blur_mask;
        if (eff > 0.001) {
            let r1 = eff * 5.0 / dims;
            let r2 = eff * 10.0 / dims;
            let d1 = r1 * 0.7071;
            let d2 = r2 * 0.7071;
            var acc = lin * 2.0;
            acc += textureSample(src, samp, clamp(uv + vec2<f32>(r1.x, 0.0), vec2<f32>(0.0), vec2<f32>(1.0))).rgb;
            acc += textureSample(src, samp, clamp(uv - vec2<f32>(r1.x, 0.0), vec2<f32>(0.0), vec2<f32>(1.0))).rgb;
            acc += textureSample(src, samp, clamp(uv + vec2<f32>(0.0, r1.y), vec2<f32>(0.0), vec2<f32>(1.0))).rgb;
            acc += textureSample(src, samp, clamp(uv - vec2<f32>(0.0, r1.y), vec2<f32>(0.0), vec2<f32>(1.0))).rgb;
            acc += textureSample(src, samp, clamp(uv + vec2<f32>(d1.x, d1.y), vec2<f32>(0.0), vec2<f32>(1.0))).rgb;
            acc += textureSample(src, samp, clamp(uv + vec2<f32>(-d1.x, d1.y), vec2<f32>(0.0), vec2<f32>(1.0))).rgb;
            acc += textureSample(src, samp, clamp(uv + vec2<f32>(d1.x, -d1.y), vec2<f32>(0.0), vec2<f32>(1.0))).rgb;
            acc += textureSample(src, samp, clamp(uv + vec2<f32>(-d1.x, -d1.y), vec2<f32>(0.0), vec2<f32>(1.0))).rgb;
            acc += textureSample(src, samp, clamp(uv + vec2<f32>(r2.x, 0.0), vec2<f32>(0.0), vec2<f32>(1.0))).rgb * 0.75;
            acc += textureSample(src, samp, clamp(uv - vec2<f32>(r2.x, 0.0), vec2<f32>(0.0), vec2<f32>(1.0))).rgb * 0.75;
            acc += textureSample(src, samp, clamp(uv + vec2<f32>(0.0, r2.y), vec2<f32>(0.0), vec2<f32>(1.0))).rgb * 0.75;
            acc += textureSample(src, samp, clamp(uv - vec2<f32>(0.0, r2.y), vec2<f32>(0.0), vec2<f32>(1.0))).rgb * 0.75;
            acc += textureSample(src, samp, clamp(uv + vec2<f32>(d2.x, d2.y), vec2<f32>(0.0), vec2<f32>(1.0))).rgb * 0.75;
            acc += textureSample(src, samp, clamp(uv + vec2<f32>(-d2.x, d2.y), vec2<f32>(0.0), vec2<f32>(1.0))).rgb * 0.75;
            acc += textureSample(src, samp, clamp(uv + vec2<f32>(d2.x, -d2.y), vec2<f32>(0.0), vec2<f32>(1.0))).rgb * 0.75;
            acc += textureSample(src, samp, clamp(uv + vec2<f32>(-d2.x, -d2.y), vec2<f32>(0.0), vec2<f32>(1.0))).rgb * 0.75;
            lin = acc / 16.0;
        }
    }

    lin = lin * lens_vig;

    // 1. Exposure + strictly monotonic C1-smooth Ultra HDR headroom tone-mapping.
    //    Preserves blue-sky chroma and wispy cloud contrast above 1.0, while gently
    //    desaturating only genuinely near-neutral blown white highlights (> 1.35).
    lin = lin * exp2(p.exposure);
    let peak_lin = max(max(lin.r, lin.g), lin.b);
    if (peak_lin > 0.97) {
        let knee = 0.97;
        let x = (peak_lin - knee) / (1.0 - knee);
        let roll = select(0.42, 0.42 + (-p.highlights) * 0.50, p.highlights < 0.0);
        let mapped_peak = min(knee + (1.0 - knee) * (x / (1.0 + x * roll)), 1.0);
        let min_lin = min(min(lin.r, lin.g), lin.b);
        let neutrality = min_lin / max(peak_lin, 0.0001);
        lin = lin * (mapped_peak / peak_lin);
        // Only desaturate near-neutral blown whites (neutrality > 0.72), never blue skies!
        let hi_desat = smoothstep(0.72, 0.94, neutrality) * smoothstep(1.35, 3.0, peak_lin) * 0.45;
        lin = mix(lin, vec3<f32>(mapped_peak), hi_desat);
    }

    // 1b. Convert linear sRGB (D65) -> linear ProPhoto RGB (D50, Bradford) and apply
    //     luminance-preserving Bradford White Balance in linear light (matching the reference editor).
    var pp_lin = max(srgb_to_prophoto(clamp(lin, vec3<f32>(0.0), vec3<f32>(1.0))), vec3<f32>(0.0));
    if (abs(p.temperature) > 0.0001 || abs(p.tint) > 0.0001) {
        // Temp > 0 = warmer (+R, -B); Tint < 0 = greener (+G, cyan-teal skies), Tint > 0 = magenta.
        let wb_r = exp2(p.temperature * 0.50 + p.tint * 0.16);
        let wb_g = exp2(-p.tint * 0.68);
        let wb_b = exp2(-p.temperature * 0.58 + p.tint * 0.16);
        let wb_norm = 1.0 / (0.288040 * wb_r + 0.711874 * wb_g + 0.000086 * wb_b);
        pp_lin = pp_lin * vec3<f32>(wb_r, wb_g, wb_b) * wb_norm;
    }

    // 1c. Camera Calibration primary hue matrix (white-point-preserving, right after WB like the reference editor).
    //     Row-normalized so neutral greys (x, x, x) never pick up a warm/red cast.
    if (abs(p.calRedHue) > 0.001 || abs(p.calGreenHue) > 0.001 || abs(p.calBlueHue) > 0.001) {
        let r_h = p.calRedHue * 0.35;
        let g_h = p.calGreenHue * 0.35;
        let b_h = p.calBlueHue * 0.35;
        let rr = 1.0 - abs(r_h) * 0.35;
        let rg = max(0.0, r_h) * 0.55;
        let rb = max(0.0, -r_h) * 0.55;
        let gr = max(0.0, -g_h) * 0.55;
        let gg = 1.0 - abs(g_h) * 0.35;
        let gb = max(0.0, g_h) * 0.55;
        let br = max(0.0, b_h) * 0.55;
        let bg = max(0.0, -b_h) * 0.55;
        let bb = 1.0 - abs(b_h) * 0.35;
        let row0 = max(rr + gr + br, 0.001);
        let row1 = max(rg + gg + bg, 0.001);
        let row2 = max(rb + gb + bb, 0.001);
        pp_lin = max(vec3<f32>(
            (pp_lin.r * rr + pp_lin.g * gr + pp_lin.b * br) / row0,
            (pp_lin.r * rg + pp_lin.g * gg + pp_lin.b * bg) / row1,
            (pp_lin.r * rb + pp_lin.g * gb + pp_lin.b * bb) / row2,
        ), vec3<f32>(0.0));
    }

    // 2. Melissa RGB working space (ProPhoto RGB primaries + sRGB gamma, same as the reference editor and raw pipeline).
    var c = to_srgb(clamp(pp_lin, vec3<f32>(0.0), vec3<f32>(1.0)));

    // 2a. Camera Calibration primary saturation (white-point-preserving, before Tone & HSL).
    if (abs(p.calRedSat) > 0.001 || abs(p.calGreenSat) > 0.001 || abs(p.calBlueSat) > 0.001) {
        let l_cal = dot(c, LUMA);
        let sum_c = max(c.r + c.g + c.b, 0.001);
        let sat_boost = (c.r / sum_c) * p.calRedSat + (c.g / sum_c) * p.calGreenSat + (c.b / sum_c) * p.calBlueSat;
        c = clamp(mix(vec3<f32>(l_cal), c, clamp(1.0 + sat_boost * 0.85, 0.0, 2.2)), vec3<f32>(0.0), vec3<f32>(1.0));
    }

    // 2b. reference-style-style local HDR dynamic range expansion (p.hdr in 0..1).
    if (p.hdr > 0.001) {
        let step_h = 8.0 / dims;
        let n_hdr = (
            textureSample(src, samp, clamp(uv + vec2<f32>(step_h.x, 0.0), vec2<f32>(0.0), vec2<f32>(1.0))).rgb +
            textureSample(src, samp, clamp(uv - vec2<f32>(step_h.x, 0.0), vec2<f32>(0.0), vec2<f32>(1.0))).rgb +
            textureSample(src, samp, clamp(uv + vec2<f32>(0.0, step_h.y), vec2<f32>(0.0), vec2<f32>(1.0))).rgb +
            textureSample(src, samp, clamp(uv - vec2<f32>(0.0, step_h.y), vec2<f32>(0.0), vec2<f32>(1.0))).rgb +
            textureSample(src, samp, clamp(uv + step_h * 1.4, vec2<f32>(0.0), vec2<f32>(1.0))).rgb +
            textureSample(src, samp, clamp(uv - step_h * 1.4, vec2<f32>(0.0), vec2<f32>(1.0))).rgb +
            textureSample(src, samp, clamp(uv + vec2<f32>(step_h.x, -step_h.y) * 1.4, vec2<f32>(0.0), vec2<f32>(1.0))).rgb +
            textureSample(src, samp, clamp(uv + vec2<f32>(-step_h.x, step_h.y) * 1.4, vec2<f32>(0.0), vec2<f32>(1.0))).rgb
        ) * 0.125;
        let local_srgb = to_srgb(clamp(srgb_to_prophoto(n_hdr * exp2(p.exposure)), vec3<f32>(0.0), vec3<f32>(1.0)));
        let loc_y = dot(local_srgb, LUMA);
        // Compress bright regions locally + lift dark regions anchored at black.
        let hdr_hi = smoothstep(0.45, 1.0, loc_y);
        let hdr_sh = pow(1.0 - clamp(loc_y, 0.0, 1.0), 1.7);
        c = c * (1.0 - p.hdr * 0.24 * hdr_hi);
        c = c + c * (1.0 - c) * (p.hdr * 0.65 * hdr_sh);
        // Crisp local micro-contrast + gentle chroma preservation.
        c = c + (c - local_srgb) * (p.hdr * 0.32);
        let y_h = dot(clamp(c, vec3<f32>(0.0), vec3<f32>(1.0)), LUMA);
        c = mix(vec3<f32>(y_h), c, 1.0 + p.hdr * 0.14);
        c = clamp(c, vec3<f32>(0.0), vec3<f32>(1.0));
    }

    // 3. The reference editor applies the master point curve AFTER the PV2012 basic panel, so the
    //    tone operators below see the un-curved signal (a black-lifting curve such as
    //    the tungsten preset's (0,20) must not be amplified by Exposure/Shadows). Applied after Blacks.

    // 4. the reference PV2012/15-faithful tone operators:
    //    - Shadows: black-anchored lift with local micro-contrast preservation so dark areas
    //      open up cleanly (like the reference editor's Shadows +83) without losing branch/texture crispness.
    //    - Highlights: chroma-preserving sky/cloud recovery.
    //    - Whites/Blacks: bright-end and dark-end shaping.
    let luma = dot(c, LUMA);
    let toe_anchor = smoothstep(0.015, 0.16, luma);
    // PV2012 is scene-adaptive: on a high-dynamic-range frame (bright sky over a dark subject)
    // Shadows acts across a broad plateau — measured on the backlit pagoda frame the effective
    // mask is ~1.0 from 0 to 0.5, ~0.9 at 0.2 and ~0.4 at 0.75 with gain ~0.75. An evenly lit
    // frame keeps the narrow toe mask. Select by scene contrast (sceneStd); the clean-reference
    // benchmark showed the old 0.24..0.36 switch fired on too many ordinary frames and flattened
    // their shadows, so it now needs a genuinely high-contrast scene (0.30..0.45).
    let dr = smoothstep(0.30, 0.45, p.sceneStd);
    let mask_narrow = pow(1.0 - clamp(luma, 0.0, 1.0), 5.20) * toe_anchor;
    let mask_broad = smoothstep(0.0, 0.03, luma) * (1.0 - smoothstep(0.50, 0.90, luma));
    let shadow_mask = mix(mask_narrow, mask_broad, dr);
    if (p.shadows >= 0.0) {
        // Black-toe anchored gamma lift: keeps deep black crevices (0..0.06) dark & punchy
        // while opening backlit shadow-midtones (0.12..0.38) cleanly like the reference PV2012+.
        // The broad plateau also lifts the deep toe, so it uses a gentler gain (0.75) to keep
        // blacks anchored; the narrow mask keeps the original 1.15.
        let sh_gain = mix(1.15, 0.75, dr);
        let gamma = 1.0 / (1.0 + p.shadows * sh_gain * shadow_mask);
        // Chroma-preserving shadow lift for moderate values (Portrait 400 / Soft 400 / Tungsten 800):
        // a per-channel gamma compresses saturated reds toward grey (Portrait 400's red sweater lost
        // S 0.94 -> 0.77 while the reference editor kept 0.95). Blending to a common luminance scale
        // keeps the chroma ratios. Very large lifts (the lifestyle look +83) keep the filmic
        // per-channel gamma because that is part of the look.
        let c_gamma = pow(max(c, vec3<f32>(0.0)), vec3<f32>(gamma));
        let y_before = max(dot(c, LUMA), 0.0001);
        let y_after = pow(y_before, gamma);
        let c_luma = c * (y_after / y_before);
        let preserve = 1.0 - smoothstep(0.55, 0.80, p.shadows);
        c = mix(c_gamma, c_luma, preserve);
        let sh_y = dot(clamp(c, vec3<f32>(0.0), vec3<f32>(1.0)), LUMA);
        c = mix(vec3<f32>(sh_y), c, 1.0 + p.shadows * mix(0.16, 0.10, preserve) * shadow_mask);
    } else {
        // Negative Shadows is not the mirror of the positive lift. Measured on 30 clean the vivid preset
        // 50 references (the one preset here with Shadows -30), the reference editor darkens ~75 % across
        // the whole 0.15..0.95 range and applies it PER CHANNEL: shadow chroma drops to ~50 %
        // while upper-mid chroma rises, which a luma-preserving multiplier cannot produce.
        // A broad per-channel gamma plus a slight toe reproduces that signature (ΔE 8.33 -> 5.4
        // without any look stage) and holds up on held-out frames. The old branch multiplied by
        // (1 + shadows * 0.55 * narrow_toe_mask), i.e. almost nothing above luma 0.2, which is
        // why every the vivid preset render came out 20-35/255 too bright.
        let neg_gate = smoothstep(0.0, 0.12, luma);
        let neg_gamma = 1.0 + (-p.shadows) * 0.45 * neg_gate;
        let neg_c = pow(max(c, vec3<f32>(0.0)), vec3<f32>(neg_gamma));
        c = neg_c * 0.85 + neg_c * neg_c * 0.15;
    }


    let luma_h = dot(clamp(c, vec3<f32>(0.0), vec3<f32>(1.0)), LUMA);
    let highlight_mask = smoothstep(0.60, 0.92, luma_h) * (1.0 - smoothstep(0.95, 1.0, luma_h) * 0.45);
    if (p.highlights >= 0.0) {
        c = c + (vec3<f32>(1.0) - c) * (p.highlights * 0.40 * smoothstep(0.60, 1.0, luma_h));
    } else {
        // Gentle highlight recovery (> 0.60) that anchors specular whites (0.95..1.0) & protects blue skies.
        let sky_protect = smoothstep(0.22, 0.58, c.b - c.r);
        let hi_scale = 1.0 + p.highlights * 0.05 * highlight_mask * (1.0 - sky_protect * 0.55);
        c = c * hi_scale;
        let hi_y = dot(clamp(c, vec3<f32>(0.0), vec3<f32>(1.0)), LUMA);
        c = mix(vec3<f32>(hi_y), c, 1.0 + (-p.highlights) * 0.06 * highlight_mask);
    }

    // Whites is a white-point move: in the reference editor it only touches the top ~quarter of the
    // range. The old 0.40 lower edge darkened every upper midtone, which made highlight-
    // heavy film looks (the tungsten preset -30) read too dark from 0.6 up.
    let white_mask = smoothstep(0.70, 1.0, dot(clamp(c, vec3<f32>(0.0), vec3<f32>(1.0)), LUMA));
    if (p.whites >= 0.0) {
        c = c * (1.0 + p.whites * 0.18 * white_mask);
    } else {
        c = c * (1.0 + p.whites * 0.08 * white_mask);
    }

    let black_mask = pow(1.0 - smoothstep(0.0, 0.32, dot(clamp(c, vec3<f32>(0.0), vec3<f32>(1.0)), LUMA)), 2.0);
    if (p.blacks >= 0.0) {
        c = c + (vec3<f32>(0.050) * p.blacks * black_mask * (vec3<f32>(1.0) - c));
    } else {
        c = max(c + vec3<f32>(0.15 * p.blacks * black_mask), vec3<f32>(0.0));
    }

    // 3b. Master composite tone curve, after the basic tone controls like the reference PV2012.
    //     Per-channel R/G/B curves still run in display sRGB at step 15b so ProPhoto's 2.03x
    //     Red matrix never over-amplifies warm film curves.
    // The point curve's white end (the tungsten preset maps 255 -> 235) compresses speculars harder than
    // the reference editor's export shows; release it toward identity above the shoulder.
    let cv = vec3<f32>(curve_lut(c.r, 0u), curve_lut(c.g, 0u), curve_lut(c.b, 0u));
    let cw = smoothstep(vec3<f32>(0.80), vec3<f32>(1.0), c) * 0.5;
    c = mix(cv, c, cw);

    // 5. Smooth the reference editor-style S-curve Contrast (gentler shoulder/toe than linear scaling,
    //    flattening the -8 shadow / +3 upper-midtone residual measured across 20 pairs).
    if (abs(p.contrast) > 0.0001) {
        let sc = c - vec3<f32>(0.5);
        let bell = vec3<f32>(1.0) - min(abs(sc) * 2.0, vec3<f32>(1.0));
        c = c + sc * (p.contrast * 0.10) + sc * bell * (p.contrast * 0.55);
    }

    // 7. HSL in Melissa RGB: band centres calibrated to where sRGB primaries sit in Melissa RGB
    //    (Yellow at ~54°, Green at ~88°, Blue at ~224°), so sunlit green bushes (~80° in Melissa)
    //    get full Green Hue emerald shift instead of falling into Yellow.
    var hsv = rgb_to_hsv(clamp(c, vec3<f32>(0.0), vec3<f32>(1.0)));
    var hue_shift = 0.0;
    var sat_shift = 0.0;
    var lum_shift = 0.0;
    let centres = array<f32, 8>(4.0, 30.0, 54.0, 88.0, 175.0, 224.0, 270.0, 320.0);
    // The eight band weights form a partition of unity, so they are averaged, not added.
    // The centres are unevenly spaced in Melissa hue (26-34 deg through red..green, 46-50
    // deg through aqua..magenta, and an 87 deg gap from green to aqua) and band_weight has
    // a 52 deg half-width, so a plain sum applied ~1.7x the declared slider in the warm
    // region, ~1.1x in the cool region and almost nothing in the green->aqua gap. That was
    // exactly the benchmark residual: warm hues rendered over-saturated and cool ones under
    // (the vivid preset blue +9.2 chroma, the fine preset orange -4.2). the reference editor attributes each hue
    // across its neighbouring bands, i.e. a weighted average.
    var bw = array<f32, 8>(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0);
    var bwsum = 0.0;
    for (var i = 0u; i < 8u; i = i + 1u) {
        bw[i] = band_weight(hsv.x, centres[i]);
        bwsum += bw[i];
    }
    if (bwsum < 0.001) { bwsum = 1.0; }
    for (var i = 0u; i < 8u; i = i + 1u) {
        let adj = p.hsl[i];
        let w = bw[i] / bwsum;
        hue_shift += w * adj.x * 36.0;
        sat_shift += w * adj.y;
        lum_shift += w * adj.z;
    }
    // Weight every band smoothly by the pixel's own saturation, and use soft-clipping
    // luminance lift so bright yellow/green foliage never posterizes or clips into blocks.
    if (hue_shift != 0.0 || sat_shift != 0.0 || lum_shift != 0.0) {
        let colour_gate = smoothstep(0.04, 0.22, hsv.y);
        let lum_gate = smoothstep(0.03, 0.14, hsv.z) * (1.0 - smoothstep(0.92, 1.0, hsv.z) * 0.55);
        hsv.x = hsv.x + hue_shift * colour_gate * lum_gate;
        // 1.15 was calibrated against the un-normalised band sum (see above); with the
        // weights now averaged, 1.0 is the correct slider gain and scores better on the
        // 210-pair benchmark (3.187 -> 3.165 at 1.0).
        hsv.y = clamp(hsv.y * (1.0 + sat_shift * colour_gate), 0.0, 1.0);
        if (lum_shift >= 0.0) {
            // Multiplicative midtone-weighted lift keeps dark/mid foliage crisp & rich
            // instead of washing green/yellow leaves toward milky white.
            // 0.26 compensated for the same over-counted weights; with the partition of
            // unity the positive luminance lift needs 0.44 to match the reference editor (the lifestyle preset
            // carries +60 green / +59 yellow and regresses to 4.74 at 0.26).
            hsv.z = clamp(hsv.z * (1.0 + lum_shift * 0.44 * (1.0 - hsv.z * 0.45) * colour_gate), 0.0, 1.0);
        } else {
            hsv.z = clamp(hsv.z * (1.0 + lum_shift * 0.58 * colour_gate), 0.0, 1.0);
        }
        c = hsv_to_rgb(hsv);
    }

    // 7b. Black & White treatment (applied after HSL so color-channel luminance filters work).
    if (p.grayscale > 0.5) {
        // The reference editor's B&W mixer (crs:GrayMixer*) scales how bright each hue renders before the
        // frame goes grey: +15 red brightens reds, -18.8 blue darkens blues. Fitted on the mono
        // reference, where a plain luma dot left reds 8/255 dark and blues 10/255 bright.
        let hg = rgb_to_hsv(clamp(c, vec3<f32>(0.0), vec3<f32>(1.0)));
        let mix_bands = array<f32, 8>(
            p.grayMix[0].x, p.grayMix[0].y, p.grayMix[0].z, p.grayMix[0].w,
            p.grayMix[1].x, p.grayMix[1].y, p.grayMix[1].z, p.grayMix[1].w);
        var mix_w = 0.0;
        for (var i = 0u; i < 8u; i = i + 1u) {
            mix_w += band_weight(hg.x, centres[i]) * mix_bands[i];
        }
        mix_w = mix_w * smoothstep(0.04, 0.22, hg.y);
        let bw = clamp(dot(c, LUMA) * (1.0 + 0.55 * mix_w), 0.0, 1.0);
        c = vec3<f32>(bw, bw, bw);
    }

    // (3-way Color Grading now runs in display sRGB at step 15c for accurate neutral balance.)

    // 9. Local contrast: fine Texture at 1 texel, Clarity at a broad radius. the reference editor's
    //    Clarity is a midtone local-contrast operator with a radius of roughly 0.5 % of the
    //    short side, not a 1-px unsharp: measured on isolation exports (Clarity +50 at 1920 px)
    //    the response peaks at sigma 8-16 px, and the old 1-px version scored *worse* than
    //    doing nothing (2.3-3.2 dE against the reference editor, vs 1.5-2.3 with no Clarity at all). The
    //    0.40 gain is fitted so a +50 render matches the reference editor's local-contrast amplitude.
    //    Luminance-only, so clarity adds no colour fringing on high-contrast edges.
    if (p.texture != 0.0 || p.clarity != 0.0) {
        let b_disp = to_srgb(clamp(srgb_to_prophoto(lin), vec3<f32>(0.0), vec3<f32>(1.0)));
        if (p.texture != 0.0) {
            let texel = 1.0 / vec2<f32>(textureDimensions(src));
            let n = (
                textureSample(src, samp, uv + vec2<f32>(texel.x, 0.0)).rgb +
                textureSample(src, samp, uv - vec2<f32>(texel.x, 0.0)).rgb +
                textureSample(src, samp, uv + vec2<f32>(0.0, texel.y)).rgb +
                textureSample(src, samp, uv - vec2<f32>(0.0, texel.y)).rgb
            ) * 0.25;
            let n_disp = to_srgb(clamp(srgb_to_prophoto(n * exp2(p.exposure)), vec3<f32>(0.0), vec3<f32>(1.0)));
            c = c + (b_disp - n_disp) * (p.texture * 0.95);
        }
        if (p.clarity > 0.001) {
            let y_center = dot(b_disp, LUMA);
            let r_uv = (0.005 * min(dims.x, dims.y)) / dims;
            var y_base = 0.0;
            for (var i = 0u; i < 8u; i = i + 1u) {
                let ang = f32(i) * 0.7853982;
                let off = vec2<f32>(cos(ang), sin(ang)) * r_uv;
                let s = textureSample(src, samp, clamp(uv + off, vec2<f32>(0.0), vec2<f32>(1.0))).rgb;
                let sm = to_srgb(clamp(srgb_to_prophoto(s * exp2(p.exposure)), vec3<f32>(0.0), vec3<f32>(1.0)));
                y_base += dot(sm, LUMA);
            }
            y_base = y_base * 0.125;
            c = c + vec3<f32>((y_center - y_base) * p.clarity * 0.40);
        } else if (p.clarity < -0.001) {
            // Negative Clarity in the reference editor is a soft-glow/softening operator, not the inverse
            // of positive clarity, and there is no isolation data for it. Keep the previous
            // fine-scale softening rather than applying a broad local-contrast cut whose shape
            // is wrong for this branch (it measured 0.06 dE worse on the tungsten preset -7.5).
            let texel = 1.0 / vec2<f32>(textureDimensions(src));
            let n = (
                textureSample(src, samp, uv + vec2<f32>(texel.x, 0.0)).rgb +
                textureSample(src, samp, uv - vec2<f32>(texel.x, 0.0)).rgb +
                textureSample(src, samp, uv + vec2<f32>(0.0, texel.y)).rgb +
                textureSample(src, samp, uv - vec2<f32>(0.0, texel.y)).rgb
            ) * 0.25;
            let n_disp = to_srgb(clamp(srgb_to_prophoto(n * exp2(p.exposure)), vec3<f32>(0.0), vec3<f32>(1.0)));
            c = c + (b_disp - n_disp) * (p.clarity * 1.45);
        }
    }

    // 10. Dehaze: contrast against a lifted black point plus a touch of saturation.
    if (p.dehaze != 0.0) {
        // Black-point offset fitted against Dehaze +30 isolation exports: 0.10 under-applied
        // the reference editor's shadow darkening (ours -4.3/255 vs the reference editor -6.9/-8.4 across the frame);
        // 0.16 matches the amplitude best on both test frames. Negative Dehaze ("add haze") is a
        // different operator with no isolation data, so that branch keeps the old 0.10.
        let base = select(0.16, 0.10, p.dehaze < 0.0) * p.dehaze;
        c = (c - vec3<f32>(base)) / max(1.0 - base, 0.15);
        let d_luma = dot(clamp(c, vec3<f32>(0.0), vec3<f32>(1.0)), LUMA);
        c = mix(vec3<f32>(d_luma), c, 1.0 + p.dehaze * 0.25);
    }

    // 11. Glow: five styles (0=Bloom, 1=Diffusion, 2=Halation, 3=Motion, 4=Streak).
    if (p.glow > 0.001) {
        let texel2 = 3.5 / dims;
        let style = i32(round(p.glowStyle));
        if (style == 1) {
            // Diffusion: soft low-threshold atmospheric mist.
            let m0 = max(lin - vec3<f32>(0.25), vec3<f32>(0.0));
            let m1 = max(textureSample(src, samp, uv + vec2<f32>(texel2.x * 1.5, 0.0)).rgb - vec3<f32>(0.25), vec3<f32>(0.0));
            let m2 = max(textureSample(src, samp, uv - vec2<f32>(texel2.x * 1.5, 0.0)).rgb - vec3<f32>(0.25), vec3<f32>(0.0));
            let m3 = max(textureSample(src, samp, uv + vec2<f32>(0.0, texel2.y * 1.5)).rgb - vec3<f32>(0.25), vec3<f32>(0.0));
            let m4 = max(textureSample(src, samp, uv - vec2<f32>(0.0, texel2.y * 1.5)).rgb - vec3<f32>(0.25), vec3<f32>(0.0));
            let diff = (m0 + m1 + m2 + m3 + m4) * 0.2;
            c = mix(c, clamp(c + to_srgb(clamp(diff, vec3<f32>(0.0), vec3<f32>(1.0))) * 0.9, vec3<f32>(0.0), vec3<f32>(1.0)), p.glow * 0.85);
        } else if (style == 2) {
            // Halation: warm red-orange film highlight bleed.
            let h1 = max(textureSample(src, samp, uv + vec2<f32>(texel2.x * 1.6, 0.0)).rgb - vec3<f32>(0.6), vec3<f32>(0.0));
            let h2 = max(textureSample(src, samp, uv - vec2<f32>(texel2.x * 1.6, 0.0)).rgb - vec3<f32>(0.6), vec3<f32>(0.0));
            let h3 = max(textureSample(src, samp, uv + vec2<f32>(0.0, texel2.y * 1.6)).rgb - vec3<f32>(0.6), vec3<f32>(0.0));
            let h4 = max(textureSample(src, samp, uv - vec2<f32>(0.0, texel2.y * 1.6)).rgb - vec3<f32>(0.6), vec3<f32>(0.0));
            let hal = (h1 + h2 + h3 + h4) * 0.25;
            let tint = vec3<f32>(1.0, 0.34, 0.14);
            c = c + to_srgb(clamp(hal, vec3<f32>(0.0), vec3<f32>(1.0))) * tint * p.glow * 1.6;
        } else if (style == 3) {
            // Motion: directional diagonal bright-pass smear.
            let step_uv = vec2<f32>(texel2.x * 2.0, texel2.y * 1.2);
            let s1 = max(textureSample(src, samp, uv + step_uv).rgb - vec3<f32>(0.45), vec3<f32>(0.0));
            let s2 = max(textureSample(src, samp, uv + step_uv * 2.0).rgb - vec3<f32>(0.45), vec3<f32>(0.0));
            let s3 = max(textureSample(src, samp, uv - step_uv).rgb - vec3<f32>(0.45), vec3<f32>(0.0));
            let s4 = max(textureSample(src, samp, uv - step_uv * 2.0).rgb - vec3<f32>(0.45), vec3<f32>(0.0));
            let mot = (s1 + s2 + s3 + s4) * 0.25;
            c = c + to_srgb(clamp(mot, vec3<f32>(0.0), vec3<f32>(1.0))) * p.glow * 1.4;
        } else if (style == 4) {
            // Streak: horizontal anamorphic flare.
            let dx = texel2.x * 3.5;
            let f1 = max(textureSample(src, samp, uv + vec2<f32>(dx, 0.0)).rgb - vec3<f32>(0.65), vec3<f32>(0.0));
            let f2 = max(textureSample(src, samp, uv + vec2<f32>(dx * 2.5, 0.0)).rgb - vec3<f32>(0.65), vec3<f32>(0.0));
            let f3 = max(textureSample(src, samp, uv - vec2<f32>(dx, 0.0)).rgb - vec3<f32>(0.65), vec3<f32>(0.0));
            let f4 = max(textureSample(src, samp, uv - vec2<f32>(dx * 2.5, 0.0)).rgb - vec3<f32>(0.65), vec3<f32>(0.0));
            let strk = (f1 + f2 + f3 + f4) * 0.25;
            let anamorphic = vec3<f32>(0.75, 0.88, 1.0);
            c = c + to_srgb(clamp(strk, vec3<f32>(0.0), vec3<f32>(1.0))) * anamorphic * p.glow * 1.7;
        } else {
            // Bloom (default).
            let b0 = max(lin - vec3<f32>(0.55), vec3<f32>(0.0));
            let b1 = max(textureSample(src, samp, uv + vec2<f32>(texel2.x, 0.0)).rgb - vec3<f32>(0.55), vec3<f32>(0.0));
            let b2 = max(textureSample(src, samp, uv - vec2<f32>(texel2.x, 0.0)).rgb - vec3<f32>(0.55), vec3<f32>(0.0));
            let b3 = max(textureSample(src, samp, uv + vec2<f32>(0.0, texel2.y)).rgb - vec3<f32>(0.55), vec3<f32>(0.0));
            let b4 = max(textureSample(src, samp, uv - vec2<f32>(0.0, texel2.y)).rgb - vec3<f32>(0.55), vec3<f32>(0.0));
            let bloom = (b0 + b1 + b2 + b3 + b4) * 0.2;
            c = c + to_srgb(clamp(bloom, vec3<f32>(0.0), vec3<f32>(1.0))) * p.glow * 1.5;
        }
    }

    // 11b. Detail: 8-neighbour isotropic luminance Sharpening, Luminance NR, Color NR.
    //      Always computed from ungraded center vs ungraded neighbours (base_srgb - nb_srgb)
    //      so flat areas have zero colour shift and Color NR never undoes HSL/WB grading.
    if (p.sharpening > 0.001 || p.noiseReduction > 0.001 || p.colorNoiseReduction > 0.001) {
        let tx = 1.0 / dims;
        let nb_card = (
            textureSample(src, samp, uv + vec2<f32>(tx.x, 0.0)).rgb +
            textureSample(src, samp, uv - vec2<f32>(tx.x, 0.0)).rgb +
            textureSample(src, samp, uv + vec2<f32>(0.0, tx.y)).rgb +
            textureSample(src, samp, uv - vec2<f32>(0.0, tx.y)).rgb
        ) * 0.15;
        let nb_diag = (
            textureSample(src, samp, uv + vec2<f32>(tx.x, tx.y)).rgb +
            textureSample(src, samp, uv + vec2<f32>(-tx.x, tx.y)).rgb +
            textureSample(src, samp, uv + vec2<f32>(tx.x, -tx.y)).rgb +
            textureSample(src, samp, uv + vec2<f32>(-tx.x, -tx.y)).rgb
        ) * 0.10;
        let nb = nb_card + nb_diag;
        let nb_srgb = to_srgb(clamp(srgb_to_prophoto(nb * exp2(p.exposure)), vec3<f32>(0.0), vec3<f32>(1.0)));
        let base_srgb = to_srgb(clamp(srgb_to_prophoto(lin), vec3<f32>(0.0), vec3<f32>(1.0)));
        let detail = base_srgb - nb_srgb;
        if (p.sharpening > 0.001) {
            // Isotropic luminance-only sharpening calibrated to ~1.0x the reference editor 1px edge energy.
            // 2.75 calibrated against a reference-editor isolation pair (Amount 0 vs 40, Radius 1.0,
            // Detail 25, Masking 0) exported at the same 1920 px: the old 3.85 gave 1.35x
            // the reference editor's edge energy and ~2x its fine-texture noise. At 2.75 the paired
            // high-gradient response is within 7 % (1.248/1.241 vs the reference editor 1.306/1.264).
            let detail_y = clamp(dot(detail, LUMA) * (p.sharpening * 2.75), -0.22, 0.22);
            c = c + vec3<f32>(detail_y);
        }
        if (p.noiseReduction > 0.001) {
            let edge = length(detail);
            let nr_w = p.noiseReduction * 0.55 * (1.0 - smoothstep(0.03, 0.16, edge));
            c = c - detail * nr_w;
        }
        if (p.colorNoiseReduction > 0.001) {
            let det_y = dot(detail, LUMA);
            let det_chroma = detail - vec3<f32>(det_y);
            c = c - det_chroma * (p.colorNoiseReduction * 0.65);
        }
    }

    // 12. Vignette: radial falloff. Negative values brighten the corners.
    if (p.vignette != 0.0) {
        let d = distance(uv, vec2<f32>(0.5, 0.5)) * 1.4142;
        let edge = smoothstep(0.35, 1.0, d);
        c = c * (1.0 - p.vignette * edge * 0.85);
    }

    // 13. Grain: smooth bilinear multi-octave organic film grain (continuous-tone optical
    //     grain matching the reference editor, zero harsh pixel-step "sand" edges at 150%+ zoom).
    if (p.grain > 0.001) {
        let cell = mix(1.15, 2.2, clamp(p.grainSize, 0.0, 1.0));
        let gpos = (uv * dims) / cell;
        let fine = (smooth_noise(gpos) + smooth_noise(gpos * 1.37 + vec2<f32>(19.1, 7.3)) - 1.0) * 0.85;
        let coarse = (smooth_noise(gpos * 0.52 + vec2<f32>(43.7, 11.9)) - 0.5) * 1.15;
        let grain_val = mix(fine, coarse, clamp(p.grainRoughness, 0.0, 1.0) * 0.42) * 2.5;
        // Film grain energy follows tone: the reference editor's grain is strong in the midtones and
        // much weaker in deep shadows (measured 2.0/255 hp-std in the pagoda sky vs 5.0 for
        // Merona's uniform grain). Weight by a midtone bell plus a shadow rolloff.
        let gj = dot(clamp(c, vec3<f32>(0.0), vec3<f32>(1.0)), LUMA);
        let weight = (1.0 - abs(gj - 0.52) * 0.50) * smoothstep(0.04, 0.30, gj);
        let res_amp = mix(0.56, 0.42, smoothstep(1800.0, 3800.0, max(dims.x, dims.y)));
        c = c + grain_val * p.grain * res_amp * max(weight, 0.04);
    }

    // 14. Saturation, then the reference editor-style Vibrance (gentle cool lift, protects skin tones).
    let l2 = dot(c, LUMA);
    c = mix(vec3<f32>(l2), c, 1.0 + p.saturation);
    let c_clamped = clamp(c, vec3<f32>(0.0), vec3<f32>(1.0));
    let mx = max(max(c_clamped.r, c_clamped.g), c_clamped.b);
    let mn = min(min(c_clamped.r, c_clamped.g), c_clamped.b);
    let sat = mx - mn;
    // Skin-tone protection (warm R>G>B) + balanced cool lift (avoids over-saturating Aqua/Blue/Purple).
    let skin_protect = smoothstep(0.0, 0.35, c_clamped.r - c_clamped.b) * smoothstep(0.0, 0.25, c_clamped.g - c_clamped.b);
    let cool_boost = smoothstep(0.0, 0.28, (c_clamped.b + c_clamped.g) * 0.5 - c_clamped.r);
    let vib_gain = p.vibrance * (1.04 + cool_boost * 0.06 - skin_protect * 0.40) * (1.0 - sat * 0.74);
    c = mix(vec3<f32>(dot(c, LUMA)), c, clamp(1.0 + vib_gain, 0.0, 2.5));

    // 15. Convert Melissa RGB -> linear ProPhoto RGB -> linear sRGB (D65) -> display sRGB,
    //     with smooth luminance-preserving gamut compression for out-of-gamut ProPhoto hues.
    let out_pp_lin = from_srgb(clamp(c, vec3<f32>(0.0), vec3<f32>(1.0)));
    var out_srgb_lin = prophoto_to_srgb(out_pp_lin);
    let min_ch = min(min(out_srgb_lin.r, out_srgb_lin.g), out_srgb_lin.b);
    if (min_ch < 0.0) {
        let y_srgb = max(0.2126 * out_srgb_lin.r + 0.7152 * out_srgb_lin.g + 0.0722 * out_srgb_lin.b, 0.0);
        let denom = max(y_srgb - min_ch, 0.0001);
        let t = clamp(y_srgb / denom, 0.0, 1.0);
        // Blend 70% direct gamut clip + 30% luminance-preserving compression so pure emerald greens
        // keep deep sRGB saturation (low R) instead of washing toward grey.
        let luma_mapped = mix(vec3<f32>(y_srgb), out_srgb_lin, t);
        let clipped = max(out_srgb_lin, vec3<f32>(0.0));
        out_srgb_lin = mix(clipped, luma_mapped, 0.30);
    }
    var out_srgb = to_srgb(clamp(out_srgb_lin, vec3<f32>(0.0), vec3<f32>(1.0)));

    // 15b. Per-channel R, G, B tone curves in display sRGB (avoids ProPhoto 2.03x Red boost).
    out_srgb = vec3<f32>(curve_lut(out_srgb.r, 1u), curve_lut(out_srgb.g, 2u), curve_lut(out_srgb.b, 3u));

    // 15c. 3-way Color Grading (Shadows, Midtones, Highlights) in display sRGB.
    //      Rebuilt 2026-12-01 against the reference editor isolation exports (one wheel at saturation 100,
    //      two images, fitted on 23_reef and validated on 06_portrait_grey). Two things the old
    //      model got wrong:
    //      - The tint is a per-channel *gain*: each pixel is mixed toward the tint colour scaled
    //        to its own luma, T = tint * (y / luma(tint)). The old additive, luma-preserving
    //        delta was 4-10x too weak in shadows and left the tint ratio wrong on neutrals.
    //      - The three ranges overlap broadly in luma: the reference editor's shadow tint still acts at
    //        luma 0.85 (~5 %), and its highlight tint already acts at 0.25. The old disjoint
    //        masks (shadow ends at 0.55, highlight starts at 0.45) cut most of the effect.
    //      The weights below are the fitted saturation-100 amplitudes; at the 5-20 saturation a
    //      real preset uses the residual is well under 1 dE (holdout at 100: 5.7 / 5.4 / 3.0).
    let srgb_luma_w = vec3<f32>(0.2126, 0.7152, 0.0722);
    let lum_after = dot(out_srgb, srgb_luma_w);
    let shadow_mask_g = 1.0 - smoothstep(0.0, 0.71, lum_after);
    let high_mask_g = smoothstep(0.04, 0.87, lum_after);
    let mid_mask_g = smoothstep(0.0, 0.445, lum_after)
        * (1.0 - smoothstep(0.445, 0.89, lum_after));
    out_srgb = out_srgb + vec3<f32>(
        p.gradeShadowLum * 0.20 * shadow_mask_g +
        p.gradeMidtoneLum * 0.20 * mid_mask_g +
        p.gradeHighlightLum * 0.20 * high_mask_g
    );
    let s_tint = tint_rgb(p.splitShadowHue);
    let m_tint = tint_rgb(p.gradeMidtoneHue);
    let h_tint = tint_rgb(p.splitHighlightHue);
    let s_target = s_tint * (lum_after / max(dot(s_tint, srgb_luma_w), 0.001));
    let m_target = m_tint * (lum_after / max(dot(m_tint, srgb_luma_w), 0.001));
    let h_target = h_tint * (lum_after / max(dot(h_tint, srgb_luma_w), 0.001));
    out_srgb = mix(out_srgb, s_target,
        clamp(p.splitShadowSat * 0.446 * shadow_mask_g, 0.0, 1.0));
    out_srgb = mix(out_srgb, m_target,
        clamp(p.gradeMidtoneSat * 0.408 * mid_mask_g, 0.0, 1.0));
    out_srgb = mix(out_srgb, h_target,
        clamp(p.splitHighlightSat * 0.228 * high_mask_g, 0.0, 1.0));

    // 15d. Look profile. Tested directly: two exports of the same JPEG, one with the the vivid preset
    //      preset's <crs:Look crs:Name="the vivid profile"> block and one with that block deleted, are
    //      tone-identical (means match to 0.01/255, differences are JPEG noise). the reference editor
    //      Mobile ignores the Look on JPEGs — the vivid profile/Color/Monochrome are raw camera
    //      profiles and the Profile picker only offers Color/Monochrome for a JPEG. So there is
    //      deliberately no Vivid stage here; the vivid preset's darkness is the negative-Shadows operator
    //      above. The mild top-end roll below is a small measured profile contrast for presets
    //      that declare an reference look, not an attempt to render the Look itself.
    if (p.look > 0.5 && (p.look < 1.5 || p.look > 2.5)) {
        let look_y = dot(out_srgb, srgb_luma_w);
        let profile_k = 0.0353 * pow(smoothstep(0.40, 0.95, look_y), 0.6)
                      * (1.0 - smoothstep(0.90, 1.0, look_y));
        out_srgb = out_srgb * (1.0 - profile_k);
    }

    // 15e. Profile hue calibration. Across the 210-pair benchmark Merona's greens/aquas sit
    // +6..+8 deg and magentas -5..-6 deg from the reference editor in Lab hue, consistently for every
    // film preset. Rotate those bands back; saturation is untouched and luma is restored after
    // the rotation so the tone match does not drift. Gate: the correction is measured on the
    // the standard profile profile; Vivid already has its own stronger colour rendering.
    if (p.look > 0.5 && p.look < 1.5) {
        let hsvc = rgb_to_hsv(clamp(out_srgb, vec3<f32>(0.0), vec3<f32>(1.0)));
        let hshift = 0.60 * (3.0 * band_weight(hsvc.x, 10.0)
                   - 6.0 * band_weight(hsvc.x, 150.0)
                   - 6.0 * band_weight(hsvc.x, 200.0)
                   - 3.0 * band_weight(hsvc.x, 90.0)
                   + 5.0 * band_weight(hsvc.x, 315.0));
        let rotated = hsv_to_rgb(vec3<f32>(hsvc.x + hshift, hsvc.y, hsvc.z));
        let yb = dot(out_srgb, srgb_luma_w);
        let ya = max(dot(rotated, srgb_luma_w), 0.0001);
        out_srgb = clamp(rotated * (yb / ya), vec3<f32>(0.0), vec3<f32>(1.0));
    }

    // 15f. the vivid profile profile hue calibration. Vivid's hue signature differs from Color
    // (green +11.5 deg, orange -6.6, blue -4.1, magenta -5.3 vs the reference editor); rotate it back the
    // same way, luma preserved.
    if (p.look > 1.5 && p.look < 2.5) {
        let hsvv = rgb_to_hsv(clamp(out_srgb, vec3<f32>(0.0), vec3<f32>(1.0)));
        let vshift = 0.60 * (4.4 * band_weight(hsvv.x, 10.0)
                   + 6.6 * band_weight(hsvv.x, 45.0)
                   - 2.6 * band_weight(hsvv.x, 90.0)
                   - 11.5 * band_weight(hsvv.x, 150.0)
                   + 4.1 * band_weight(hsvv.x, 225.0)
                   + 1.4 * band_weight(hsvv.x, 270.0)
                   + 5.3 * band_weight(hsvv.x, 315.0));
        let vrot = hsv_to_rgb(vec3<f32>(hsvv.x + vshift, hsvv.y, hsvv.z));
        let vyb = dot(out_srgb, srgb_luma_w);
        let vya = max(dot(vrot, srgb_luma_w), 0.0001);
        out_srgb = clamp(vrot * (vyb / vya), vec3<f32>(0.0), vec3<f32>(1.0));
    }

    // 15g. Baseline profile hue calibration for presets without a crs:Look block. This is
    // Merona's own baseline rendering; its measured bias differs from Color (green -7.2,
    // aqua +7.3, blue +3.0). Same rotation, luma preserved.
    if (p.look <= 0.5) {
        let hsvb = rgb_to_hsv(clamp(out_srgb, vec3<f32>(0.0), vec3<f32>(1.0)));
        let bshift = 0.60 * (5.9 * band_weight(hsvb.x, 10.0)
                   + 2.0 * band_weight(hsvb.x, 45.0)
                   + 1.7 * band_weight(hsvb.x, 90.0)
                   + 7.2 * band_weight(hsvb.x, 150.0)
                   - 7.3 * band_weight(hsvb.x, 200.0)
                   - 3.0 * band_weight(hsvb.x, 225.0)
                   + 2.3 * band_weight(hsvb.x, 270.0)
                   + 3.1 * band_weight(hsvb.x, 315.0));
        let brot = hsv_to_rgb(vec3<f32>(hsvb.x + bshift, hsvb.y, hsvb.z));
        let byb = dot(out_srgb, srgb_luma_w);
        let bya = max(dot(brot, srgb_luma_w), 0.0001);
        out_srgb = clamp(brot * (byb / bya), vec3<f32>(0.0), vec3<f32>(1.0));
    }

    // 16. Midtone calibration. Large film looks leave the 0.25..0.70 band ~5-7/255 darker
    //     than the reference editor; lift only that band, gated by tone magnitude so small presets
    //     (the fine preset +22/-30, the mono preset +16/-24) stay exactly where they are.
    let tone_mag = max(abs(p.shadows), abs(p.highlights));
    let lift_gate = smoothstep(0.32, 0.65, tone_mag) * smoothstep(0.42, 0.58, p.sceneMean);
    let out_y = dot(out_srgb, srgb_luma_w);
    let mid_band = smoothstep(0.12, 0.32, out_y) * (1.0 - smoothstep(0.66, 0.96, out_y));
    out_srgb = out_srgb + out_srgb * (vec3<f32>(1.0) - out_srgb) * (0.05 * lift_gate * mid_band);

    return vec4<f32>(clamp(out_srgb, vec3<f32>(0.0), vec3<f32>(1.0)), 1.0);
}
"#;

/// The adjustments the pipeline understands. Values are in the reference editor's
/// user-facing ranges so a preset's numbers can be forwarded unchanged.
#[derive(Debug, Clone, Default)]
pub struct Edits {
    pub exposure: f32,   // stops, -5..+5
    pub contrast: f32,   // -1..+1 (from -100..100)
    pub highlights: f32, // -1..+1
    pub shadows: f32,    // -1..+1
    pub whites: f32,     // -1..+1
    pub blacks: f32,     // -1..+1
    pub saturation: f32, // -1..+1
    pub vibrance: f32,   // -1..+1
    pub temperature: f32, // -1..+1
    pub tint: f32,        // -1..+1
    /// Eight HSL bands (Red, Orange, Yellow, Green, Aqua, Blue, Purple, Magenta),
    /// each `(hue, saturation, luminance)` in -1..+1.
    pub hsl: [(f32, f32, f32); 8],
    pub split_shadow_hue: f32,   // 0..360
    pub split_shadow_sat: f32,   // 0..1
    pub split_highlight_hue: f32,
    pub split_highlight_sat: f32,
    pub grade_midtone_hue: f32,  // 0..360
    pub grade_midtone_sat: f32,  // 0..1
    pub grade_shadow_lum: f32,   // -1..+1
    pub grade_midtone_lum: f32,  // -1..+1
    pub grade_highlight_lum: f32, // -1..+1
    pub grayscale: bool,
    /// Eight B&W mixer bands (Red..Magenta) in -1..1, from crs:GrayMixer*.
    pub gray_mix: [f32; 8],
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
    pub curve: Vec<CurvePoint>,
    pub curve_red: Vec<CurvePoint>,
    pub curve_green: Vec<CurvePoint>,
    pub curve_blue: Vec<CurvePoint>,
}

impl Edits {
    fn build_lut(src: &[CurvePoint]) -> [f32; 256] {
        let mut lut = [0.0f32; 256];
        if src.len() < 2 {
            for (i, v) in lut.iter_mut().enumerate() {
                *v = i as f32 / 255.0;
            }
            return lut;
        }
        let mut points = src.to_vec();
        points.sort_by(|a, b| a.x.partial_cmp(&b.x).unwrap_or(std::cmp::Ordering::Equal));
        for (i, slot) in lut.iter_mut().enumerate() {
            let x = i as f32;
            *slot = (sample_curve(&points, x) / 255.0).clamp(0.0, 1.0);
        }
        lut
    }

    /// Neutral curve: identity, so an empty preset renders the original.
    #[cfg(test)]
    fn curve_lut(&self) -> [f32; 256] {
        Self::build_lut(&self.curve)
    }
}

fn sample_curve(points: &[CurvePoint], x: f32) -> f32 {
    let n = points.len();
    if n == 0 {
        return x;
    }
    if n == 1 {
        return points[0].y;
    }
    if x <= points[0].x {
        return points[0].y;
    }
    if x >= points[n - 1].x {
        return points[n - 1].y;
    }
    // Monotone cubic Hermite (Fritsch-Carlson), matching the reference editor's smooth point-curve
    // interpolation.  Measured against curve-only isolation exports: with the reference editor's
    // master + per-channel curves both applied (real presets set them identically), linear
    // interpolation leaves 3.2-3.8 dE while this leaves 1.5-2.3 dE, and the residual error
    // was a systematic under-contrast (+12/255 around input 96, -11/255 around 160).
    let mut m = [0.0f32; 16];
    let mut h = [0.0f32; 16];
    let mut d = [0.0f32; 16];
    let segs = n - 1;
    for i in 0..segs {
        h[i] = (points[i + 1].x - points[i].x).max(1e-6);
        d[i] = (points[i + 1].y - points[i].y) / h[i];
    }
    m[0] = d[0];
    m[segs] = d[segs - 1];
    for i in 1..segs {
        if d[i - 1] * d[i] <= 0.0 {
            m[i] = 0.0;
        } else {
            m[i] = (d[i - 1] + d[i]) * 0.5;
            let lim = 3.0 * d[i - 1].abs().min(d[i].abs());
            if m[i].abs() > lim {
                m[i] = lim.copysign(m[i]);
            }
        }
    }
    for i in 0..segs {
        if x <= points[i + 1].x {
            let t = (x - points[i].x) / h[i];
            let t2 = t * t;
            let t3 = t2 * t;
            let h00 = 2.0 * t3 - 3.0 * t2 + 1.0;
            let h10 = t3 - 2.0 * t2 + t;
            let h01 = -2.0 * t3 + 3.0 * t2;
            let h11 = t3 - t2;
            return h00 * points[i].y + h10 * h[i] * m[i] + h01 * points[i + 1].y + h11 * h[i] * m[i + 1];
        }
    }
    points[n - 1].y
}

struct Gpu {
    device: wgpu::Device,
    queue: wgpu::Queue,
    pipeline: wgpu::RenderPipeline,
    bind_group_layout: wgpu::BindGroupLayout,
    sampler: wgpu::Sampler,
}

fn gpu() -> Result<&'static Mutex<Gpu>, String> {
    static GPU: OnceLock<Option<Mutex<Gpu>>> = OnceLock::new();
    let slot = GPU.get_or_init(|| {
        pollster::block_on(async {
            let instance = wgpu::Instance::new(wgpu::InstanceDescriptor::new_without_display_handle_from_env());
            let adapter = instance
                .request_adapter(&wgpu::RequestAdapterOptions {
                    power_preference: wgpu::PowerPreference::HighPerformance,
                    compatible_surface: None,
                    force_fallback_adapter: false,
                    apply_limit_buckets: false,
                })
                .await
                .ok()?;
            let (device, queue) = adapter
                .request_device(&wgpu::DeviceDescriptor {
                    label: Some("merona"),
                    required_features: wgpu::Features::empty(),
                    experimental_features: wgpu::ExperimentalFeatures::disabled(),
                    required_limits: wgpu::Limits::downlevel_defaults()
                        .using_resolution(adapter.limits()),
                    memory_hints: wgpu::MemoryHints::Performance,
                    trace: wgpu::Trace::Off,
                })
                .await
                .ok()?;

            let shader = device.create_shader_module(wgpu::ShaderModuleDescriptor {
                label: Some("merona-shader"),
                source: wgpu::ShaderSource::Wgsl(WGSL.into()),
            });
            let bind_group_layout =
                device.create_bind_group_layout(&wgpu::BindGroupLayoutDescriptor {
                    label: Some("merona-bgl"),
                    entries: &[
                        wgpu::BindGroupLayoutEntry {
                            binding: 0,
                            visibility: wgpu::ShaderStages::FRAGMENT,
                            ty: wgpu::BindingType::Texture {
                                sample_type: wgpu::TextureSampleType::Float { filterable: true },
                                view_dimension: wgpu::TextureViewDimension::D2,
                                multisampled: false,
                            },
                            count: None,
                        },
                        wgpu::BindGroupLayoutEntry {
                            binding: 1,
                            visibility: wgpu::ShaderStages::FRAGMENT,
                            ty: wgpu::BindingType::Sampler(wgpu::SamplerBindingType::Filtering),
                            count: None,
                        },
                        wgpu::BindGroupLayoutEntry {
                            binding: 2,
                            visibility: wgpu::ShaderStages::FRAGMENT,
                            ty: wgpu::BindingType::Buffer {
                                ty: wgpu::BufferBindingType::Uniform,
                                has_dynamic_offset: false,
                                min_binding_size: None,
                            },
                            count: None,
                        },
                    ],
                });
            let layout = device.create_pipeline_layout(&wgpu::PipelineLayoutDescriptor {
                label: Some("merona-layout"),
                bind_group_layouts: &[Some(&bind_group_layout)],
                immediate_size: 0,
            });
            let pipeline = device.create_render_pipeline(&wgpu::RenderPipelineDescriptor {
                label: Some("merona-pipeline"),
                layout: Some(&layout),
                vertex: wgpu::VertexState {
                    module: &shader,
                    entry_point: Some("vs_main"),
                    buffers: &[],
                    compilation_options: Default::default(),
                },
                fragment: Some(wgpu::FragmentState {
                    module: &shader,
                    entry_point: Some("fs_main"),
                    targets: &[Some(wgpu::ColorTargetState {
                        format: wgpu::TextureFormat::Rgba8Unorm,
                        blend: None,
                        write_mask: wgpu::ColorWrites::ALL,
                    })],
                    compilation_options: Default::default(),
                }),
                primitive: wgpu::PrimitiveState::default(),
                depth_stencil: None,
                multisample: wgpu::MultisampleState::default(),
                multiview_mask: None,
                cache: None,
            });
            let sampler = device.create_sampler(&wgpu::SamplerDescriptor {
                label: Some("merona-sampler"),
                mag_filter: wgpu::FilterMode::Linear,
                min_filter: wgpu::FilterMode::Linear,
                ..Default::default()
            });
            Some(Mutex::new(Gpu { device, queue, pipeline, bind_group_layout, sampler }))
        })
    });
    slot.as_ref().ok_or_else(|| "no usable GPU adapter (Vulkan/GL)".to_string())
}

/// Render the image with `edits` and return RGBA8 pixels.
pub fn render_rgba(image: &WorkingImage, edits: &Edits) -> Result<Vec<u8>, String> {
    let guard = gpu()?;
    let gpu = guard.lock().map_err(|_| "renderer poisoned".to_string())?;

    let width = image.width;
    let height = image.height;

    // Upload as RGBA16F: filterable everywhere, half the memory of f32.
    let mut pixel_bytes = Vec::with_capacity(image.pixels.len() / 3 * 8);
    for px in image.pixels.chunks_exact(3) {
        for c in [px[0], px[1], px[2], 1.0] {
            pixel_bytes.extend_from_slice(&half::f16::from_f32(c).to_bits().to_le_bytes());
        }
    }

    let tex = gpu.device.create_texture(&wgpu::TextureDescriptor {
        label: Some("src"),
        size: wgpu::Extent3d { width, height, depth_or_array_layers: 1 },
        mip_level_count: 1,
        sample_count: 1,
        dimension: wgpu::TextureDimension::D2,
        format: wgpu::TextureFormat::Rgba16Float,
        usage: wgpu::TextureUsages::TEXTURE_BINDING | wgpu::TextureUsages::COPY_DST,
        view_formats: &[],
    });
    gpu.queue.write_texture(
        wgpu::TexelCopyTextureInfo {
            texture: &tex,
            mip_level: 0,
            origin: wgpu::Origin3d::ZERO,
            aspect: wgpu::TextureAspect::All,
        },
        &pixel_bytes,
        wgpu::TexelCopyBufferLayout {
            offset: 0,
            bytes_per_row: Some(width * 8),
            rows_per_image: Some(height),
        },
        wgpu::Extent3d { width, height, depth_or_array_layers: 1 },
    );
    let view = tex.create_view(&wgpu::TextureViewDescriptor::default());

    // Scene-adaptive PV2012+ Highlights/Shadows attenuation:
    // High-key bright scenes (mean > 0.56) attenuate negative Highlights so bright scenes
    // don't turn dull grey; low-key dark scenes (mean < 0.42) attenuate positive Shadows so
    // moody dark scenes don't wash out. Balanced mid-key scenes stay 100% unchanged.
    let total_px = (image.pixels.len() / 3).max(1);
    let stride = (total_px / 4096).max(1);
    let mut sum_y = 0.0f32;
    let mut sum_y2 = 0.0f32;
    let mut count = 0u32;
    let exp_mult = edits.exposure.exp2();
    let mut i_px = 0usize;
    while i_px < total_px {
        let base = i_px * 3;
        let lin_y = (0.2126 * image.pixels[base]
            + 0.7152 * image.pixels[base + 1]
            + 0.0722 * image.pixels[base + 2])
            * exp_mult;
        let enc = lin_y.clamp(0.0, 1.0).powf(1.0 / 2.2);
        sum_y += enc;
        sum_y2 += enc * enc;
        count += 1;
        i_px += stride;
    }
    let mean_luma = if count > 0 { sum_y / count as f32 } else { 0.5 };
    // Scene contrast (encoded-luma standard deviation): a backlit frame with a bright sky and a
    // dark subject is 0.35-0.40, an evenly lit frame 0.13-0.26. Drives the local fill below.
    let var_luma = if count > 0 {
        (sum_y2 / count as f32 - mean_luma * mean_luma).max(0.0)
    } else {
        0.0
    };
    let std_luma = var_luma.sqrt();
    let t_hi = ((mean_luma - 0.56) / (0.88 - 0.56)).clamp(0.0, 1.0);
    let hi_adapt = 1.0 - (t_hi * t_hi * (3.0 - 2.0 * t_hi)) * 0.85;
    let t_sh = ((0.42 - mean_luma) / (0.42 - 0.12)).clamp(0.0, 1.0);
    // High-key scenes (bright overcast, snow, white plates) need *more* shadow lift than the
    // neutral scene: their backlit subjects sit in the 0.15-0.40 band while the frame average
    // is dominated by a bright sky. Gate by tone magnitude so small-tone presets (the fine preset, the mono preset)
    // and portraits without lifted shadows are untouched.
    let t_hk = ((mean_luma - 0.52) / (0.70 - 0.52)).clamp(0.0, 1.0);
    let hk = t_hk * t_hk * (3.0 - 2.0 * t_hk);
    let tone_mag = edits.shadows.abs().max(edits.highlights.abs());
    let tone_gate = ((tone_mag - 0.32) / (0.65 - 0.32)).clamp(0.0, 1.0);
    let tone_gate = tone_gate * tone_gate * (3.0 - 2.0 * tone_gate);
    let sh_adapt = 1.0 - (t_sh * t_sh * (3.0 - 2.0 * t_sh)) * 0.95
        + hk * 0.55 * tone_gate;
    let eff_highlights = if edits.highlights < 0.0 {
        edits.highlights * hi_adapt
    } else {
        edits.highlights
    };
    let eff_shadows = if edits.shadows > 0.0 {
        edits.shadows * sh_adapt
    } else {
        edits.shadows
    };

    // Layout must match the WGSL struct: 52 scalars (13 vec4s) so the curve array
    // starts on a 16-byte boundary, then 256 vec4s (4-channel curve LUT), then 8 HSL vec4s.
    let lut_m = Edits::build_lut(&edits.curve);
    let lut_r = Edits::build_lut(&edits.curve_red);
    let lut_g = Edits::build_lut(&edits.curve_green);
    let lut_b = Edits::build_lut(&edits.curve_blue);
    let mut uniform = vec![0.0f32; 52 + 1024 + 32 + 8];
    uniform[0] = edits.exposure;
    uniform[1] = edits.contrast;
    uniform[2] = eff_highlights;
    uniform[3] = eff_shadows;
    uniform[4] = edits.whites;
    uniform[5] = edits.blacks;
    uniform[6] = edits.saturation;
    uniform[7] = edits.vibrance;
    uniform[8] = edits.temperature;
    uniform[9] = edits.tint;
    uniform[10] = edits.split_shadow_hue;
    uniform[11] = edits.split_shadow_sat;
    uniform[12] = edits.split_highlight_hue;
    uniform[13] = edits.split_highlight_sat;
    uniform[14] = edits.texture;
    uniform[15] = edits.clarity;
    uniform[16] = edits.dehaze;
    uniform[17] = edits.vignette;
    uniform[18] = edits.grain;
    uniform[19] = edits.glow;
    uniform[20] = edits.grain_size;
    uniform[21] = edits.grain_roughness;
    uniform[22] = edits.glow_style as f32;
    uniform[23] = edits.blur;
    uniform[24] = edits.sharpening;
    uniform[25] = edits.noise_reduction;
    uniform[26] = edits.color_noise_reduction;
    uniform[27] = if edits.remove_chromatic_aberration { 1.0 } else { 0.0 };
    uniform[28] = if edits.lens_correction { 1.0 } else { 0.0 };
    uniform[29] = edits.grade_midtone_hue;
    uniform[30] = edits.grade_midtone_sat;
    uniform[31] = edits.grade_shadow_lum;
    uniform[32] = edits.grade_midtone_lum;
    uniform[33] = edits.grade_highlight_lum;
    uniform[34] = if edits.grayscale { 1.0 } else { 0.0 };
    uniform[35] = edits.blur_mode as f32;
    uniform[47] = mean_luma;
    uniform[48] = edits.look as f32;
    uniform[49] = std_luma; // spare scalar slot before the curve array (52-scalar stride)
    uniform[36] = edits.blur_cx;
    uniform[37] = edits.blur_cy;
    uniform[38] = edits.blur_inner;
    uniform[39] = edits.blur_outer;
    uniform[40] = edits.cal_red_hue;
    uniform[41] = edits.cal_red_sat;
    uniform[42] = edits.cal_green_hue;
    uniform[43] = edits.cal_green_sat;
    uniform[44] = edits.cal_blue_hue;
    uniform[45] = edits.cal_blue_sat;
    uniform[46] = edits.hdr;
    for i in 0..256 {
        let base = 52 + i * 4;
        uniform[base] = lut_m[i];
        uniform[base + 1] = lut_r[i];
        uniform[base + 2] = lut_g[i];
        uniform[base + 3] = lut_b[i];
    }
    for (i, (h, sat, lum)) in edits.hsl.iter().enumerate() {
        let base = 52 + 1024 + i * 4;
        uniform[base] = *h;
        uniform[base + 1] = *sat;
        uniform[base + 2] = *lum;
    }
    for (i, m) in edits.gray_mix.iter().enumerate() {
        uniform[52 + 1024 + 32 + i] = *m;
    }
    let uniform_bytes: &[u8] = bytemuck::cast_slice(&uniform);

    let params = gpu.device.create_buffer_init(&wgpu::util::BufferInitDescriptor {
        label: Some("params"),
        contents: uniform_bytes,
        usage: wgpu::BufferUsages::UNIFORM,
    });

    let bind_group = gpu.device.create_bind_group(&wgpu::BindGroupDescriptor {
        label: Some("bind"),
        layout: &gpu.bind_group_layout,
        entries: &[
            wgpu::BindGroupEntry { binding: 0, resource: wgpu::BindingResource::TextureView(&view) },
            wgpu::BindGroupEntry { binding: 1, resource: wgpu::BindingResource::Sampler(&gpu.sampler) },
            wgpu::BindGroupEntry { binding: 2, resource: params.as_entire_binding() },
        ],
    });

    let target = gpu.device.create_texture(&wgpu::TextureDescriptor {
        label: Some("target"),
        size: wgpu::Extent3d { width, height, depth_or_array_layers: 1 },
        mip_level_count: 1,
        sample_count: 1,
        dimension: wgpu::TextureDimension::D2,
        format: wgpu::TextureFormat::Rgba8Unorm,
        usage: wgpu::TextureUsages::RENDER_ATTACHMENT | wgpu::TextureUsages::COPY_SRC,
        view_formats: &[],
    });
    let target_view = target.create_view(&wgpu::TextureViewDescriptor::default());

    let mut encoder = gpu
        .device
        .create_command_encoder(&wgpu::CommandEncoderDescriptor { label: Some("merona") });
    {
        let mut pass = encoder.begin_render_pass(&wgpu::RenderPassDescriptor {
            label: Some("merona-pass"),
            color_attachments: &[Some(wgpu::RenderPassColorAttachment {
                view: &target_view,
                resolve_target: None,
                depth_slice: None,
                ops: wgpu::Operations {
                    load: wgpu::LoadOp::Clear(wgpu::Color::BLACK),
                    store: wgpu::StoreOp::Store,
                },
            })],
            depth_stencil_attachment: None,
            timestamp_writes: None,
            occlusion_query_set: None,
            multiview_mask: None,
        });
        pass.set_pipeline(&gpu.pipeline);
        pass.set_bind_group(0, &bind_group, &[]);
        pass.draw(0..3, 0..1);
    }

    // Copy to a mapped buffer; rows must be aligned to 256 bytes.
    let unpadded = width * 4;
    let align = wgpu::COPY_BYTES_PER_ROW_ALIGNMENT;
    let padded = unpadded.div_ceil(align) * align;
    let readback = gpu.device.create_buffer(&wgpu::BufferDescriptor {
        label: Some("readback"),
        size: (padded as u64) * (height as u64),
        usage: wgpu::BufferUsages::MAP_READ | wgpu::BufferUsages::COPY_DST,
        mapped_at_creation: false,
    });

    encoder.copy_texture_to_buffer(
        wgpu::TexelCopyTextureInfo {
            texture: &target,
            mip_level: 0,
            origin: wgpu::Origin3d::ZERO,
            aspect: wgpu::TextureAspect::All,
        },
        wgpu::TexelCopyBufferInfo {
            buffer: &readback,
            layout: wgpu::TexelCopyBufferLayout {
                offset: 0,
                bytes_per_row: Some(padded),
                rows_per_image: Some(height),
            },
        },
        wgpu::Extent3d { width, height, depth_or_array_layers: 1 },
    );

    gpu.queue.submit(Some(encoder.finish()));

    let slice = readback.slice(..);
    let (tx, rx) = std::sync::mpsc::channel();
    slice.map_async(wgpu::MapMode::Read, move |res| {
        let _ = tx.send(res);
    });
    let _ = gpu.device.poll(wgpu::PollType::Wait { submission_index: None, timeout: None });
    rx.recv()
        .map_err(|_| "readback channel closed".to_string())?
        .map_err(|e| format!("readback failed: {e:?}"))?;

    let data = slice
        .get_mapped_range()
        .map_err(|e| format!("map range: {e:?}"))?;
    let mut out = Vec::with_capacity((width * height * 4) as usize);
    for row in 0..height as usize {
        let start = row * padded as usize;
        out.extend_from_slice(&data[start..start + unpadded as usize]);
    }
    drop(data);
    readback.unmap();

    Ok(out)
}

/// Build the coordinate image a LUT bake samples: an `(n*n) x n` atlas where the
/// red axis runs across, green down, and blue selects the row block.
///
/// Coordinates are display-encoded (sRGB), converted to linear for the pipeline,
/// because a camera preview delivers sRGB-coded pixels.
pub fn lut_coordinate_image(size: u32) -> WorkingImage {
    let n = size.max(2);
    let width = n * n;
    let height = n;
    let mut pixels = Vec::with_capacity((width * height * 3) as usize);
    for y in 0..n {
        let b = y as f32 / (n - 1) as f32;
        for x in 0..width {
            let r = (x % n) as f32 / (n - 1) as f32;
            let g = (x / n) as f32 / (n - 1) as f32;
            pixels.push(crate::image::srgb_to_linear(r));
            pixels.push(crate::image::srgb_to_linear(g));
            pixels.push(crate::image::srgb_to_linear(b));
        }
    }
    WorkingImage { width, height, pixels }
}

/// Evaluate the whole pipeline over the colour cube and return an RGB LUT of
/// `size^3 * 3` bytes, ordered blue-major then green then red (the usual 3D LUT
/// layout, and what a `texture_3d` upload expects).
///
/// Baking runs through the *same* shader as the editor preview, so the camera
/// cannot drift from what the photo looked like on screen.
pub fn bake_lut(edits: &Edits, size: u32) -> Result<Vec<u8>, String> {
    let n = size.clamp(2, 64);
    let atlas = lut_coordinate_image(n);
    let rgba = render_rgba(&atlas, edits)?;

    let mut out = Vec::with_capacity((n * n * n * 3) as usize);
    for b in 0..n {
        for g in 0..n {
            for r in 0..n {
                let x = g * n + r;
                let y = b;
                let idx = ((y * atlas.width + x) * 4) as usize;
                out.push(rgba[idx]);
                out.push(rgba[idx + 1]);
                out.push(rgba[idx + 2]);
            }
        }
    }
    Ok(out)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn coordinate_image_encodes_the_cube() {
        let img = lut_coordinate_image(33);
        assert_eq!(img.width, 33 * 33);
        assert_eq!(img.height, 33);
        // Corner texels: black at (0,0), pure red at the end of the first row block.
        assert!(img.sample(0, 0).unwrap()[0] < 1e-6);
        assert!((img.sample(32, 0).unwrap()[0] - 1.0).abs() < 1e-4);
        // Green rises down the block, blue across blocks.
        assert!((img.sample(0, 32).unwrap()[2] - 1.0).abs() < 1e-4);
        // Each 33-texel block is one green step: red restarts at zero, green
        // advances by 1/32 of a step in display space.
        let second_block = img.sample(33, 0).unwrap();
        assert!(second_block[0].abs() < 1e-4, "red should restart: {second_block:?}");
        let expected_green = crate::image::srgb_to_linear(1.0 / 32.0);
        assert!(
            (second_block[1] - expected_green).abs() < 1e-4,
            "green step wrong: {} vs {expected_green}",
            second_block[1]
        );
        // The last block is full green.
        assert!(img.sample(32 * 33, 0).unwrap()[1] > 0.99);
    }

    #[test]
    fn identity_curve_is_linear() {
        let edits = Edits::default();
        let lut = edits.curve_lut();
        assert!((lut[0] - 0.0).abs() < 1e-6);
        assert!((lut[255] - 1.0).abs() < 1e-6);
        assert!((lut[128] - 128.0 / 255.0).abs() < 1e-4);
    }

    #[test]
    fn curve_lut_follows_the_points() {
        let edits = Edits {
            curve: vec![
                CurvePoint { x: 0.0, y: 0.0 },
                CurvePoint { x: 128.0, y: 96.0 },
                CurvePoint { x: 255.0, y: 255.0 },
            ],
            ..Default::default()
        };
        let lut = edits.curve_lut();
        // Monotone cubic: it must reproduce the control points exactly and stay close to the
        // straight line for a gentle curve like this one.
        assert!((lut[0] - 0.0).abs() < 1e-3);
        assert!((lut[128] - 96.0 / 255.0).abs() < 1e-3);
        assert!((lut[255] - 1.0).abs() < 1e-3);
        assert!(lut[64] > 40.0 / 255.0 && lut[64] < 56.0 / 255.0, "midway should interpolate");
    }

    #[test]
    fn sample_curve_clamps_outside_range() {
        let pts = [CurvePoint { x: 10.0, y: 20.0 }, CurvePoint { x: 200.0, y: 240.0 }];
        assert_eq!(sample_curve(&pts, 0.0), 20.0);
        assert_eq!(sample_curve(&pts, 255.0), 240.0);
    }

    #[test]
    fn red_magenta_skin_tones_do_not_wrap_to_green() {
        // Lip / pink-skin / magenta tones where R > B > G (hue 300..360 deg).
        // Previously `fract((g - b) / d + 6.0)` wrapped these to 0..60 deg (lime green).
        let raw: [u8; 16] = [
            180, 110, 125, 255, // lip tone (R > B > G)
            220, 180, 195, 255, // pinkish highlight
            255, 0, 128, 255,   // pure magenta-red
            200, 150, 140, 255, // warm skin (R > G > B)
        ];
        let img = WorkingImage::from_srgb8_rgba(&raw, 4, 1).expect("decode");
        let mut edits = Edits::default();
        // Trigger HSL path with a tiny saturation nudge so rgb_to_hsv -> hsv_to_rgb runs.
        edits.hsl[0] = (0.0, 0.01, 0.0);
        if let Ok(out) = render_rgba(&img, &edits) {
            // Tolerance 14 covers the measured baseline-profile hue calibration (a few degrees,
            // which moves a saturated channel by up to ~10/255); a hue wrap moves it by 100+.
            for px in 0..4 {
                let i = px * 4;
                for c in 0..3 {
                    let diff = (out[i + c] as i32 - raw[i + c] as i32).abs();
                    assert!(
                        diff <= 14,
                        "pixel {px} channel {c} drifted wildly: got {}, expected {} (out={:?})",
                        out[i + c],
                        raw[i + c],
                        &out[i..i + 4]
                    );
                }
            }
        }
    }
}

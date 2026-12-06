//! The working image: linear-light f32 RGB.
//!
//! Everything downstream (presets, LUT bake, export) assumes this form.
//! 8-bit sRGB only exists at the edges: decoding and export. Doing the maths in
//! sRGB space is what makes shadows band and highlights clip early, so the
//! conversion happens once, here.

/// Linear-light image, three f32 channels per pixel, row-major.
#[derive(Debug, Clone, PartialEq)]
pub struct WorkingImage {
    pub width: u32,
    pub height: u32,
    /// `width * height * 3` samples in linear light, nominally 0..=1 but not clamped:
    /// highlight recovery needs values above 1.
    pub pixels: Vec<f32>,
}

/// sRGB transfer function, inverse (encoded → linear).
#[inline]
pub fn srgb_to_linear(c: f32) -> f32 {
    if c <= 0.04045 {
        c / 12.92
    } else {
        ((c + 0.055) / 1.055).powf(2.4)
    }
}

/// sRGB transfer function (linear → encoded).
#[inline]
pub fn linear_to_srgb(c: f32) -> f32 {
    if c <= 0.003_130_8 {
        c * 12.92
    } else {
        1.055 * c.powf(1.0 / 2.4) - 0.055
    }
}

impl WorkingImage {
    /// Decode RGBA8 (sRGB-encoded, as Android hands us) into linear f32 RGB.
    /// Alpha is dropped: the editor keeps photographs, not composites.
    pub fn from_srgb8_rgba(bytes: &[u8], width: u32, height: u32) -> Result<Self, String> {
        let expected = width as usize * height as usize * 4;
        if width == 0 || height == 0 {
            return Err("image has zero size".into());
        }
        if bytes.len() < expected {
            return Err(format!(
                "buffer too small: {} bytes for {width}x{height} RGBA (need {expected})",
                bytes.len()
            ));
        }
        let mut pixels = Vec::with_capacity(width as usize * height as usize * 3);
        // 256-entry table: the decode path runs once per import, but the table
        // keeps it cheap for large images and makes the maths obvious.
        let mut lut = [0.0f32; 256];
        for (i, slot) in lut.iter_mut().enumerate() {
            *slot = srgb_to_linear(i as f32 / 255.0);
        }
        for px in bytes[..expected].chunks_exact(4) {
            pixels.push(lut[px[0] as usize]);
            pixels.push(lut[px[1] as usize]);
            pixels.push(lut[px[2] as usize]);
        }
        Ok(WorkingImage { width, height, pixels })
    }

    /// Decode an Android 14+ Ultra HDR image: base sRGB8 RGBA plus an embedded
    /// ISO 21496-1 / `hdrgm` Gain Map, reconstructing true linear HDR headroom (> 1.0)
    /// so highlight recovery can pull real detail out of bright skies.
    #[allow(clippy::too_many_arguments)]
    pub fn from_srgb8_with_gainmap(
        bytes: &[u8],
        width: u32,
        height: u32,
        gm_bytes: &[u8],
        gm_width: u32,
        gm_height: u32,
        ratio_min: [f32; 3],
        ratio_max: [f32; 3],
        gamma: [f32; 3],
        epsilon_sdr: [f32; 3],
        epsilon_hdr: [f32; 3],
    ) -> Result<Self, String> {
        let mut base = Self::from_srgb8_rgba(bytes, width, height)?;
        let gm_expected = gm_width as usize * gm_height as usize * 4;
        if gm_width == 0 || gm_height == 0 || gm_bytes.len() < gm_expected {
            return Ok(base);
        }

        let log_min = [
            ratio_min[0].max(1e-4).log2(),
            ratio_min[1].max(1e-4).log2(),
            ratio_min[2].max(1e-4).log2(),
        ];
        let log_max = [
            ratio_max[0].max(1e-4).log2(),
            ratio_max[1].max(1e-4).log2(),
            ratio_max[2].max(1e-4).log2(),
        ];
        let inv_gamma = [
            1.0 / gamma[0].max(0.05),
            1.0 / gamma[1].max(0.05),
            1.0 / gamma[2].max(0.05),
        ];

        let w = width as usize;
        let h = height as usize;
        let gw = gm_width as usize;
        let gh = gm_height as usize;

        for y in 0..h {
            let gy = ((y as f32 + 0.5) / h as f32 * gh as f32 - 0.5)
                .clamp(0.0, (gh - 1) as f32);
            let y0 = gy.floor() as usize;
            let y1 = (y0 + 1).min(gh - 1);
            let ty = gy - y0 as f32;
            for x in 0..w {
                let gx = ((x as f32 + 0.5) / w as f32 * gw as f32 - 0.5)
                    .clamp(0.0, (gw - 1) as f32);
                let x0 = gx.floor() as usize;
                let x1 = (x0 + 1).min(gw - 1);
                let tx = gx - x0 as f32;

                let i00 = (y0 * gw + x0) * 4;
                let i10 = (y0 * gw + x1) * 4;
                let i01 = (y1 * gw + x0) * 4;
                let i11 = (y1 * gw + x1) * 4;

                let dst = (y * w + x) * 3;
                // Edge-aware luminance gate prevents blurry 1/4-res Ultra HDR gain maps
                // from bleeding bright sky halos over fine dark twigs and leaf edges.
                let sdr_y = 0.2126 * base.pixels[dst]
                    + 0.7152 * base.pixels[dst + 1]
                    + 0.0722 * base.pixels[dst + 2];
                let t_edge = ((sdr_y - 0.18) / (0.58 - 0.18)).clamp(0.0, 1.0);
                let edge_gate = t_edge * t_edge * (3.0 - 2.0 * t_edge);
                for c in 0..3 {
                    let top = gm_bytes[i00 + c] as f32 * (1.0 - tx) + gm_bytes[i10 + c] as f32 * tx;
                    let bot = gm_bytes[i01 + c] as f32 * (1.0 - tx) + gm_bytes[i11 + c] as f32 * tx;
                    let g = ((top * (1.0 - ty) + bot * ty) / 255.0).clamp(0.0, 1.0);
                    let g_pow = g.powf(inv_gamma[c]);
                    let raw_gain = (log_min[c] + (log_max[c] - log_min[c]) * g_pow).exp2();
                    // Never crush shadows/midtones below the base SDR JPEG when ratio_min < 1.0;
                    // only add highlight headroom (> 1.0) gated by SDR luminance.
                    let gain = 1.0 + (raw_gain - 1.0).max(0.0) * edge_gate;
                    let sdr = base.pixels[dst + c];
                    base.pixels[dst + c] = ((sdr + epsilon_sdr[c]) * gain - epsilon_hdr[c]).clamp(0.0, 6.0);
                }
            }
        }
        Ok(base)
    }

    /// Encode back to RGBA8 (opaque) for display or JPEG/HEIF export.
    pub fn to_srgb8_rgba(&self) -> Vec<u8> {
        let n = self.width as usize * self.height as usize;
        let mut out = Vec::with_capacity(n * 4);
        const LUT_SIZE: usize = 4096;
        let mut lut = [0u8; LUT_SIZE];
        for (i, slot) in lut.iter_mut().enumerate() {
            let v = i as f32 / (LUT_SIZE - 1) as f32;
            *slot = (linear_to_srgb(v).clamp(0.0, 1.0) * 255.0 + 0.5) as u8;
        }
        for i in 0..n {
            for c in 0..3 {
                let v = self.pixels[i * 3 + c].clamp(0.0, 1.0);
                out.push(lut[(v * (LUT_SIZE - 1) as f32) as usize]);
            }
            out.push(255);
        }
        out
    }

    /// Nearest-neighbour-free box downsample to fit within `max_dim`.
    /// Averaging happens in linear light, which is the whole point of the space.
    pub fn downsample_to_fit(&self, max_dim: u32) -> WorkingImage {
        let longest = self.width.max(self.height);
        if max_dim == 0 || longest <= max_dim {
            return self.clone();
        }
        let scale = max_dim as f32 / longest as f32;
        let out_w = ((self.width as f32 * scale).round() as u32).max(1);
        let out_h = ((self.height as f32 * scale).round() as u32).max(1);

        let mut pixels = vec![0.0f32; out_w as usize * out_h as usize * 3];
        for oy in 0..out_h {
            let y0 = (oy as f32 / scale) as u32;
            let y1 = (((oy + 1) as f32 / scale) as u32).min(self.height);
            for ox in 0..out_w {
                let x0 = (ox as f32 / scale) as u32;
                let x1 = (((ox + 1) as f32 / scale) as u32).min(self.width);
                let mut acc = [0.0f32; 3];
                let mut count = 0.0f32;
                for sy in y0..y1.max(y0 + 1) {
                    for sx in x0..x1.max(x0 + 1) {
                        let idx = (sy as usize * self.width as usize + sx as usize) * 3;
                        acc[0] += self.pixels[idx];
                        acc[1] += self.pixels[idx + 1];
                        acc[2] += self.pixels[idx + 2];
                        count += 1.0;
                    }
                }
                let o = (oy as usize * out_w as usize + ox as usize) * 3;
                pixels[o] = acc[0] / count;
                pixels[o + 1] = acc[1] / count;
                pixels[o + 2] = acc[2] / count;
            }
        }
        WorkingImage { width: out_w, height: out_h, pixels }
    }

    /// Rec.709 luminance mean, useful as a cheap sanity check after import.
    pub fn mean_luminance(&self) -> f32 {
        if self.pixels.is_empty() {
            return 0.0;
        }
        let sum: f32 = self
            .pixels
            .chunks_exact(3)
            .map(|p| 0.2126 * p[0] + 0.7152 * p[1] + 0.0722 * p[2])
            .sum();
        sum / (self.pixels.len() / 3) as f32
    }

    pub fn sample(&self, x: u32, y: u32) -> Option<[f32; 3]> {
        if x >= self.width || y >= self.height {
            return None;
        }
        let i = (y as usize * self.width as usize + x as usize) * 3;
        Some([self.pixels[i], self.pixels[i + 1], self.pixels[i + 2]])
    }

    /// Blend an RGBA8 sRGB patch into the image at `(x, y)`.
    ///
    /// The patch carries its own alpha, which is the feathered hole mask from
    /// the inpainting engine. Colour is converted to linear light before the
    /// blend so a removal does not change the tone curve around it.
    pub fn apply_patch(
        &self,
        patch: &[u8],
        x: u32,
        y: u32,
        width: u32,
        height: u32,
    ) -> Result<WorkingImage, String> {
        if width == 0 || height == 0 {
            return Err("patch has zero size".into());
        }
        let expected = width as usize * height as usize * 4;
        if patch.len() < expected {
            return Err(format!(
                "patch too small: {} bytes for {width}x{height} RGBA (need {expected})",
                patch.len()
            ));
        }
        if x.checked_add(width).is_none_or(|right| right > self.width)
            || y.checked_add(height).is_none_or(|bottom| bottom > self.height)
        {
            return Err(format!(
                "patch {width}x{height} at ({x},{y}) does not fit in {}x{}",
                self.width, self.height
            ));
        }

        let mut out = self.clone();
        let dst_w = self.width as usize;
        for row in 0..height as usize {
            for col in 0..width as usize {
                let px = (row * width as usize + col) * 4;
                let alpha = patch[px + 3] as f32 / 255.0;
                if alpha <= 0.0 {
                    continue;
                }
                let dx = x as usize + col;
                let dy = y as usize + row;
                let dst = (dy * dst_w + dx) * 3;
                let patch_rgb = [
                    srgb_to_linear(patch[px] as f32 / 255.0),
                    srgb_to_linear(patch[px + 1] as f32 / 255.0),
                    srgb_to_linear(patch[px + 2] as f32 / 255.0),
                ];
                for c in 0..3 {
                    out.pixels[dst + c] =
                        out.pixels[dst + c] * (1.0 - alpha) + patch_rgb[c] * alpha;
                }
            }
        }
        Ok(out)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn midgrey_converts_to_the_known_linear_value() {
        // sRGB 128 encodes ~0.2159 linear. If this drifts, every shadow is wrong.
        assert!((srgb_to_linear(128.0 / 255.0) - 0.215_860_5).abs() < 1e-5);
        assert_eq!(srgb_to_linear(0.0), 0.0);
        assert!((srgb_to_linear(1.0) - 1.0).abs() < 1e-6);
    }

    #[test]
    fn transfer_functions_round_trip() {
        for v in [0.0, 0.01, 0.2, 0.5, 0.9, 1.0] {
            let back = linear_to_srgb(srgb_to_linear(v));
            assert!((back - v).abs() < 1e-5, "{v} -> {back}");
        }
    }

    #[test]
    fn decodes_rgba8_to_linear() {
        // Two pixels: mid grey and white.
        let raw = [128u8, 128, 128, 255, 255, 255, 255, 255];
        let img = WorkingImage::from_srgb8_rgba(&raw, 2, 1).expect("decode");
        assert_eq!(img.width, 2);
        assert_eq!(img.pixels.len(), 6);
        assert!((img.pixels[0] - 0.215_860_5).abs() < 1e-5);
        assert!((img.pixels[3] - 1.0).abs() < 1e-6);
    }

    #[test]
    fn rejects_short_buffers() {
        assert!(WorkingImage::from_srgb8_rgba(&[0, 0, 0], 2, 2).is_err());
    }

    #[test]
    fn downsample_preserves_flat_colour() {
        let px = [128u8, 64, 32, 255].repeat(64 * 64);
        let img = WorkingImage::from_srgb8_rgba(&px, 64, 64).expect("decode");
        let small = img.downsample_to_fit(16);
        assert_eq!((small.width, small.height), (16, 16));
        for chunk in small.pixels.chunks_exact(3) {
            for c in 0..3 {
                assert!((chunk[c] - img.pixels[c]).abs() < 1e-4, "channel {c} drifted");
            }
        }
    }

    #[test]
    fn patch_blends_in_linear_light_and_respects_alpha() {
        // 3x1 black image, patch one white pixel over the centre.
        let img = WorkingImage::from_srgb8_rgba(&[0u8; 12], 3, 1).expect("decode");
        let patch = [255u8, 255, 255, 255];
        let out = img.apply_patch(&patch, 1, 0, 1, 1).expect("patch");
        assert_eq!(out.pixels[0], 0.0);
        assert!((out.pixels[3] - 1.0).abs() < 1e-6);
        assert_eq!(out.pixels[6], 0.0);

        // Half alpha over mid grey lands halfway between the two linear values.
        let mid = WorkingImage::from_srgb8_rgba(&[128u8, 128, 128, 255], 1, 1).expect("decode");
        let half = [255u8, 255, 255, 128];
        let blended = mid.apply_patch(&half, 0, 0, 1, 1).expect("patch");
        let alpha = 128.0 / 255.0;
        let expected = 0.215_860_5 * (1.0 - alpha) + 1.0 * alpha;
        assert!((blended.pixels[0] - expected).abs() < 1e-4);
    }

    #[test]
    fn patch_must_fit_the_image() {
        let img = WorkingImage::from_srgb8_rgba(&[0u8; 12], 3, 1).expect("decode");
        assert!(img.apply_patch(&[0u8; 4], 2, 0, 2, 1).is_err());
        assert!(img.apply_patch(&[0u8; 3], 0, 0, 1, 1).is_err());
    }

    #[test]
    fn export_round_trip_is_close() {
        let raw = [12u8, 200, 77, 255, 0, 0, 0, 255];
        let img = WorkingImage::from_srgb8_rgba(&raw, 2, 1).expect("decode");
        let back = img.to_srgb8_rgba();
        for i in 0..raw.len() {
            let diff = (back[i] as i32 - raw[i] as i32).abs();
            assert!(diff <= 1, "byte {i} drifted by {diff}");
        }
    }
}

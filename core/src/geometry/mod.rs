//! Non-destructive geometry: crop rectangle plus fine rotation.
//!
//! Crop is expressed in normalised coordinates of the *source* image, and the
//! rotation happens about the crop centre. Everything is resampled bilinearly in
//! linear light, so a 0.1° rotation does not shift the image's brightness.

use crate::image::WorkingImage;

/// Crop rectangle in normalised source coordinates (0..=1) and a rotation in
/// degrees, applied about the rectangle's centre.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Crop {
    pub x: f32,
    pub y: f32,
    pub width: f32,
    pub height: f32,
    pub angle: f32,
}

impl Default for Crop {
    fn default() -> Self {
        Crop { x: 0.0, y: 0.0, width: 1.0, height: 1.0, angle: 0.0 }
    }
}

impl Crop {
    pub fn is_identity(&self) -> bool {
        (self.x).abs() < 1e-6
            && (self.y).abs() < 1e-6
            && (self.width - 1.0).abs() < 1e-6
            && (self.height - 1.0).abs() < 1e-6
            && self.angle.abs() < 1e-6
    }

    pub fn clamped(&self) -> Crop {
        let width = self.width.clamp(0.001, 1.0);
        let height = self.height.clamp(0.001, 1.0);
        Crop {
            x: self.x.clamp(0.0, 1.0 - width),
            y: self.y.clamp(0.0, 1.0 - height),
            width,
            height,
            angle: self.angle.rem_euclid(360.0),
        }
    }
}

/// Largest centred crop of `source` matching `aspect` (width / height).
pub fn crop_for_aspect(source_width: u32, source_height: u32, aspect: f32) -> Crop {
    if aspect <= 0.0 || source_width == 0 || source_height == 0 {
        return Crop::default();
    }
    let src_aspect = source_width as f32 / source_height as f32;
    if src_aspect > aspect {
        // Too wide: trim the sides.
        let w = aspect / src_aspect;
        Crop { x: (1.0 - w) / 2.0, y: 0.0, width: w, height: 1.0, angle: 0.0 }
    } else {
        // Too tall: trim top and bottom.
        let h = src_aspect / aspect;
        Crop { x: 0.0, y: (1.0 - h) / 2.0, width: 1.0, height: h, angle: 0.0 }
    }
}

/// Bilinear sample in normalised source coordinates.
fn sample_bilinear(img: &WorkingImage, u: f32, v: f32) -> [f32; 3] {
    if u < 0.0 || v < 0.0 || u > 1.0 || v > 1.0 {
        return [0.0, 0.0, 0.0];
    }
    let fx = (u * (img.width - 1) as f32).clamp(0.0, (img.width - 1) as f32);
    let fy = (v * (img.height - 1) as f32).clamp(0.0, (img.height - 1) as f32);
    let x0 = fx.floor() as u32;
    let y0 = fy.floor() as u32;
    let x1 = (x0 + 1).min(img.width - 1);
    let y1 = (y0 + 1).min(img.height - 1);
    let tx = fx - x0 as f32;
    let ty = fy - y0 as f32;

    let at = |x: u32, y: u32| -> [f32; 3] {
        let i = (y as usize * img.width as usize + x as usize) * 3;
        [img.pixels[i], img.pixels[i + 1], img.pixels[i + 2]]
    };
    let p00 = at(x0, y0);
    let p10 = at(x1, y0);
    let p01 = at(x0, y1);
    let p11 = at(x1, y1);

    let mut out = [0.0f32; 3];
    for c in 0..3 {
        let top = p00[c] + (p10[c] - p00[c]) * tx;
        let bottom = p01[c] + (p11[c] - p01[c]) * tx;
        out[c] = top + (bottom - top) * ty;
    }
    out
}

/// Lossless horizontal and/or vertical mirror flip.
pub fn flip(img: &WorkingImage, horizontal: bool, vertical: bool) -> WorkingImage {
    if !horizontal && !vertical {
        return img.clone();
    }
    let w = img.width as usize;
    let h = img.height as usize;
    let mut pixels = vec![0.0f32; w * h * 3];
    for y in 0..h {
        let ny = if vertical { h - 1 - y } else { y };
        for x in 0..w {
            let nx = if horizontal { w - 1 - x } else { x };
            let src = (y * w + x) * 3;
            let dst = (ny * w + nx) * 3;
            pixels[dst] = img.pixels[src];
            pixels[dst + 1] = img.pixels[src + 1];
            pixels[dst + 2] = img.pixels[src + 2];
        }
    }
    WorkingImage { width: img.width, height: img.height, pixels }
}

/// Lossless 90-degree clockwise rotation (`turns` mod 4), swapping width and height
/// for odd turns.
pub fn rotate_90(img: &WorkingImage, turns: u32) -> WorkingImage {
    let t = turns % 4;
    if t == 0 {
        return img.clone();
    }
    let w = img.width as usize;
    let h = img.height as usize;
    let (out_w, out_h) = if t % 2 == 1 { (h, w) } else { (w, h) };
    let mut pixels = vec![0.0f32; out_w * out_h * 3];
    for y in 0..h {
        for x in 0..w {
            let (nx, ny) = match t {
                1 => (h - 1 - y, x),         // 90° CW
                2 => (w - 1 - x, h - 1 - y), // 180°
                3 => (y, w - 1 - x),         // 270° CW
                _ => (x, y),
            };
            let src = (y * w + x) * 3;
            let dst = (ny * out_w + nx) * 3;
            pixels[dst] = img.pixels[src];
            pixels[dst + 1] = img.pixels[src + 1];
            pixels[dst + 2] = img.pixels[src + 2];
        }
    }
    WorkingImage { width: out_w as u32, height: out_h as u32, pixels }
}

/// Produce the cropped/rotated image. Output keeps the crop's aspect ratio and
/// automatically zooms in during fine rotation so no empty black corners outside
/// the source image are ever included inside the crop frame.
pub fn apply(img: &WorkingImage, crop: &Crop) -> WorkingImage {
    let crop = crop.clamped();
    if crop.is_identity() {
        return img.clone();
    }

    let out_w = ((img.width as f32 * crop.width).round() as u32).max(1);
    let out_h = ((img.height as f32 * crop.height).round() as u32).max(1);

    // Work in source *pixels* so a degree is a degree on non-square images.
    let src_w = img.width as f32;
    let src_h = img.height as f32;
    let centre_px = ((crop.x + crop.width / 2.0) * src_w, (crop.y + crop.height / 2.0) * src_h);
    let crop_px_w = crop.width * src_w;
    let crop_px_h = crop.height * src_h;

    let theta = crop.angle.to_radians();
    let (sin_t, cos_t) = theta.sin_cos();

    // Auto-fill zoom: shrink the rotated sampling box so all four corners stay
    // strictly inside [0, src_w] x [0, src_h] (the reference editor-style constrained crop).
    let half_rx = 0.5 * (crop_px_w * cos_t.abs() + crop_px_h * sin_t.abs());
    let half_ry = 0.5 * (crop_px_w * sin_t.abs() + crop_px_h * cos_t.abs());
    let avail_x = centre_px.0.min(src_w - centre_px.0).max(0.5);
    let avail_y = centre_px.1.min(src_h - centre_px.1).max(0.5);
    let inv_scale = if half_rx > 1e-4 && half_ry > 1e-4 {
        (avail_x / half_rx).min(avail_y / half_ry).min(1.0)
    } else {
        1.0
    };

    let mut pixels = Vec::with_capacity((out_w * out_h * 3) as usize);
    for oy in 0..out_h {
        let dy = ((oy as f32 + 0.5) / out_h as f32 - 0.5) * crop_px_h * inv_scale;
        for ox in 0..out_w {
            let dx = ((ox as f32 + 0.5) / out_w as f32 - 0.5) * crop_px_w * inv_scale;

            // Inverse clockwise rotation (screen coords: +x right, +y down):
            // matches Compose graphicsLayer { rotationZ = angle }.
            let rx = dx * cos_t + dy * sin_t;
            let ry = -dx * sin_t + dy * cos_t;

            let sx = ((centre_px.0 + rx) / src_w).clamp(0.0, 1.0);
            let sy = ((centre_px.1 + ry) / src_h).clamp(0.0, 1.0);
            pixels.extend_from_slice(&sample_bilinear(img, sx, sy));
        }
    }

    WorkingImage { width: out_w, height: out_h, pixels }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Horizontal gradient: 0.0 at the left edge, 1.0 at the right.
    fn gradient(width: u32, height: u32) -> WorkingImage {
        let mut pixels = Vec::with_capacity((width * height * 3) as usize);
        for _y in 0..height {
            for x in 0..width {
                let v = x as f32 / (width - 1) as f32;
                pixels.extend_from_slice(&[v, v, v]);
            }
        }
        WorkingImage { width, height, pixels }
    }

    #[test]
    fn identity_crop_changes_nothing() {
        let img = gradient(64, 32);
        let out = apply(&img, &Crop::default());
        assert_eq!(out.width, img.width);
        assert_eq!(out.pixels, img.pixels);
    }

    #[test]
    fn half_crop_keeps_the_left_half() {
        let img = gradient(100, 10);
        let crop = Crop { x: 0.0, y: 0.0, width: 0.5, height: 1.0, angle: 0.0 };
        let out = apply(&img, &crop);
        assert_eq!(out.width, 50);
        assert_eq!(out.height, 10);
        // Left edge is still dark, right edge of the crop is mid-grey.
        assert!(out.sample(0, 5).unwrap()[0] < 0.02);
        assert!((out.sample(49, 5).unwrap()[0] - 0.49).abs() < 0.05);
    }

    #[test]
    fn rotation_reorients_the_gradient() {
        let img = gradient(80, 40);
        let crop = Crop { angle: 90.0, ..Default::default() };
        let out = apply(&img, &crop);
        assert_eq!(out.width, 80);
        assert_eq!(out.height, 40);
        // Auto-fill zooms in 2x on an 80x40 rotated 90 deg so corners never turn black;
        // the horizontal gradient still runs vertically with a clear top-to-bottom span.
        let top = out.sample(40, 1).unwrap()[0];
        let bottom = out.sample(40, 38).unwrap()[0];
        assert!(bottom > top + 0.2, "90° CW rotation should put bright right edge at bottom: top={top}, bottom={bottom}");
    }

    #[test]
    fn aspect_crop_trims_the_long_side() {
        let crop = crop_for_aspect(1400, 932, 1.0);
        assert!((crop.width - (932.0 / 1400.0)).abs() < 1e-3);
        assert!((crop.width - 0.6657).abs() < 1e-3);
        assert_eq!(crop.height, 1.0);
        assert!((crop.x - (1.0 - crop.width) / 2.0).abs() < 1e-6);
    }

    #[test]
    fn aspect_crop_trims_the_tall_side() {
        let crop = crop_for_aspect(1000, 2000, 16.0 / 9.0);
        assert_eq!(crop.width, 1.0);
        assert!(crop.height < 0.3);
    }

    #[test]
    fn clamped_crop_stays_in_bounds() {
        let crop = Crop { x: 0.9, y: 0.9, width: 0.5, height: 0.5, angle: -30.0 }.clamped();
        assert!(crop.x + crop.width <= 1.0 + 1e-6);
        assert!(crop.y + crop.height <= 1.0 + 1e-6);
        assert!((crop.angle - 330.0).abs() < 1e-3);
    }

    #[test]
    fn rotated_crop_fills_frame_without_black_corners() {
        // Non-black flat image: rotating 15 degrees should auto-zoom so corners stay filled.
        let img = WorkingImage { width: 40, height: 40, pixels: vec![0.5; 40 * 40 * 3] };
        let out = apply(&img, &Crop { x: 0.0, y: 0.0, width: 1.0, height: 1.0, angle: 15.0 });
        assert!(out.sample(0, 0).unwrap()[0] > 0.45, "corner should be filled, not black");
        assert!(out.sample(39, 39).unwrap()[0] > 0.45, "corner should be filled, not black");
    }

    #[test]
    fn rotate_90_swaps_dimensions() {
        let img = gradient(40, 20);
        let r = rotate_90(&img, 1);
        assert_eq!((r.width, r.height), (20, 40));
    }

    #[test]
    fn flip_horizontal_reverses_gradient() {
        let img = gradient(40, 10);
        let f = flip(&img, true, false);
        assert!(f.sample(0, 5).unwrap()[0] > 0.95);
        assert!(f.sample(39, 5).unwrap()[0] < 0.05);
    }
}

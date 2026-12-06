//! Writing a DNG-wrapped preset. This is the only format the reference editor imports.
//!
//! The container is a small uncompressed RGB TIFF with DNG tags and the XMP
//! packet in tag 700. It is not a photograph anyone will edit; it exists so that
//! The reference editor's importer accepts it and reads the settings off it, which is
//! exactly what commercial preset packs ship.

/// Seconds-per-unit for a few unit types; only DNG's own set is needed here.
const TYPE_BYTE: u16 = 1;
const TYPE_ASCII: u16 = 2;
const TYPE_SHORT: u16 = 3;
const TYPE_LONG: u16 = 4;
const TYPE_RATIONAL: u16 = 5;
const TYPE_SRATIONAL: u16 = 10;

struct Entry {
    tag: u16,
    kind: u16,
    count: u32,
    data: Vec<u8>,
}

impl Entry {
    fn shorts(tag: u16, values: &[u16]) -> Entry {
        let mut data = Vec::with_capacity(values.len() * 2);
        for v in values {
            data.extend_from_slice(&v.to_le_bytes());
        }
        Entry { tag, kind: TYPE_SHORT, count: values.len() as u32, data }
    }

    fn longs(tag: u16, values: &[u32]) -> Entry {
        let mut data = Vec::with_capacity(values.len() * 4);
        for v in values {
            data.extend_from_slice(&v.to_le_bytes());
        }
        Entry { tag, kind: TYPE_LONG, count: values.len() as u32, data }
    }

    fn ascii(tag: u16, text: &str) -> Entry {
        let mut data = text.as_bytes().to_vec();
        data.push(0); // TIFF strings are NUL-terminated
        Entry { tag, kind: TYPE_ASCII, count: data.len() as u32, data }
    }

    fn rationals(tag: u16, values: &[(u32, u32)]) -> Entry {
        let mut data = Vec::with_capacity(values.len() * 8);
        for (n, d) in values {
            data.extend_from_slice(&n.to_le_bytes());
            data.extend_from_slice(&d.to_le_bytes());
        }
        Entry { tag, kind: TYPE_RATIONAL, count: values.len() as u32, data }
    }

    fn srationals(tag: u16, values: &[(i32, i32)]) -> Entry {
        let mut data = Vec::with_capacity(values.len() * 8);
        for (n, d) in values {
            data.extend_from_slice(&n.to_le_bytes());
            data.extend_from_slice(&d.to_le_bytes());
        }
        Entry { tag, kind: TYPE_SRATIONAL, count: values.len() as u32, data }
    }

    fn undefined(tag: u16, bytes: Vec<u8>) -> Entry {
        let count = bytes.len() as u32;
        Entry { tag, kind: TYPE_BYTE, count, data: bytes }
    }
}

/// Build a DNG carrying `xmp` as its preset payload.
///
/// `size` is the edge of the embedded placeholder image: small on purpose, it
/// only needs to be a picture the reference editor will open.
pub fn build(xmp: &str, size: u32, date_time: &str) -> Vec<u8> {
    let size = size.clamp(8, 512);
    // A neutral mid-grey field, so the placeholder is not mistaken for a photo.
    let mut pixels = Vec::with_capacity((size * size * 3) as usize);
    for _ in 0..(size * size) {
        pixels.extend_from_slice(&[0x80, 0x80, 0x80]);
    }

    let mut entries = vec![
        Entry::longs(254, &[1]),                 // NewSubfileType: reduced resolution
        Entry::longs(256, &[size]),              // ImageWidth
        Entry::longs(257, &[size]),              // ImageLength
        Entry::shorts(258, &[8, 8, 8]),          // BitsPerSample
        Entry::shorts(259, &[1]),                // Compression: none
        Entry::shorts(262, &[2]),                // Photometric: RGB
        Entry::longs(273, &[0]),                 // StripOffsets (filled in below)
        Entry::shorts(277, &[3]),                // SamplesPerPixel
        Entry::longs(278, &[size]),              // RowsPerStrip
        Entry::longs(279, &[0]),                 // StripByteCounts (filled in below)
        Entry::shorts(284, &[1]),                // PlanarConfiguration: chunky
        Entry::rationals(282, &[(72, 1)]),       // XResolution
        Entry::rationals(283, &[(72, 1)]),       // YResolution
        Entry::shorts(296, &[2]),                // ResolutionUnit: inch
        Entry::ascii(305, "Merona"),              // Software
        Entry::ascii(306, date_time),            // DateTime
        Entry::undefined(700, xmp.as_bytes().to_vec()), // XMLPacket: the preset
        // DNG identity.
        Entry::shorts(50706, &[1, 4, 0, 0]),     // DNGVersion 1.4
        Entry::shorts(50707, &[1, 1, 0, 0]),     // DNGBackwardVersion 1.1
        Entry::ascii(50708, "Merona Preset Carrier"), // UniqueCameraModel
        // Identity colour matrix (sRGB-ish, D65). Required by the DNG spec.
        Entry::srationals(
            50721,
            &[(3, 1), (0, 1), (0, 1), (0, 1), (4, 1), (0, 1), (0, 1), (0, 1), (2, 1)],
        ),
        Entry::shorts(50778, &[21]),             // CalibrationIlluminant1: D65
    ];

    entries.sort_by_key(|e| e.tag);
    let count = entries.len();
    let ifd_size = 2 + count * 12 + 4;
    let mut data_offset = 8 + ifd_size;

    // Two-pass: compute where the pixel strip and the out-of-line values land.
    let pixel_len = pixels.len() as u32;
    let pixel_offset = data_offset as u32;
    data_offset += pixels.len();

    // Align value blocks to 2 bytes, which is what every TIFF reader expects.
    if data_offset % 2 == 1 {
        data_offset += 1;
    }

    let mut value_offsets: Vec<Option<u32>> = Vec::with_capacity(count);
    for e in &entries {
        if e.data.len() > 4 {
            value_offsets.push(Some(data_offset as u32));
            data_offset += e.data.len();
            if data_offset % 2 == 1 {
                data_offset += 1;
            }
        } else {
            value_offsets.push(None);
        }
    }

    let mut out = Vec::with_capacity(data_offset);
    out.extend_from_slice(b"II"); // little endian
    out.extend_from_slice(&42u16.to_le_bytes());
    out.extend_from_slice(&8u32.to_le_bytes()); // IFD0 offset

    out.extend_from_slice(&(count as u16).to_le_bytes());
    for (i, e) in entries.iter().enumerate() {
        out.extend_from_slice(&e.tag.to_le_bytes());
        out.extend_from_slice(&e.kind.to_le_bytes());
        out.extend_from_slice(&e.count.to_le_bytes());

        // StripOffsets / StripByteCounts point at the pixel data.
        let special = match e.tag {
            273 => Some(pixel_offset),
            279 => Some(pixel_len),
            _ => None,
        };
        match special {
            Some(v) => out.extend_from_slice(&v.to_le_bytes()),
            None => match value_offsets[i] {
                Some(offset) => out.extend_from_slice(&offset.to_le_bytes()),
                None => {
                    let mut inline = e.data.clone();
                    inline.resize(4, 0);
                    out.extend_from_slice(&inline);
                }
            },
        }
    }
    out.extend_from_slice(&0u32.to_le_bytes()); // no next IFD

    debug_assert_eq!(out.len(), 8 + ifd_size);
    out.extend_from_slice(&pixels);
    while out.len() % 2 == 1 {
        out.push(0);
    }
    for (i, e) in entries.iter().enumerate() {
        if let Some(_offset) = value_offsets[i] {
            out.extend_from_slice(&e.data);
            while out.len() % 2 == 1 {
                out.push(0);
            }
        }
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::preset::{dng, xmp, Preset};

    const SAMPLE: &str = include_str!("../../testdata/sample-preset.xmp");

    #[test]
    fn written_dng_is_a_tiff_and_carries_the_packet() {
        let preset = xmp::parse(SAMPLE).expect("parse");
        let packet = xmp::to_xmp(&preset);
        let bytes = build(&packet, 64, "2026:11:24 20:00:00");

        assert!(dng::is_tiff(&bytes), "output is not a TIFF container");
        let extracted = dng::extract_xmp(&bytes).expect("tag 700");
        assert!(extracted.contains("crs:Highlights2012"));
        assert!(extracted.contains("Sample Preset"));
    }

    #[test]
    fn written_dng_round_trips_into_a_preset() {
        let preset = xmp::parse(SAMPLE).expect("parse");
        let bytes = build(&xmp::to_xmp(&preset), 32, "2026:11:24 20:00:00");
        let reopened = dng::parse(&bytes).expect("reparse");
        assert_eq!(reopened.name, preset.name);
        assert_eq!(reopened.get_f32("Highlights2012"), Some(-35.0));
        assert_eq!(reopened.tone_curve, preset.tone_curve);
    }

    /// The IFD must stay sorted and the offsets must be consistent; a reader
    /// that trusts the tags will fail loudly if either slips.
    #[test]
    fn ifd_entries_are_sorted_and_addressable() {
        let bytes = build("<x:xmpmeta/>", 16, "2026:11:24 20:00:00");
        let count = u16::from_le_bytes(bytes[8..10].try_into().unwrap()) as usize;
        let mut last = 0u16;
        for i in 0..count {
            let at = 10 + i * 12;
            let tag = u16::from_le_bytes(bytes[at..at + 2].try_into().unwrap());
            assert!(tag > last, "tags out of order at {i}");
            last = tag;
        }
        // StripOffsets must point inside the buffer.
        for i in 0..count {
            let at = 10 + i * 12;
            let tag = u16::from_le_bytes(bytes[at..at + 2].try_into().unwrap());
            if tag == 273 {
                let offset = u32::from_le_bytes(bytes[at + 8..at + 12].try_into().unwrap());
                assert!((offset as usize) < bytes.len());
            }
        }
    }

    #[test]
    fn empty_preset_still_produces_a_container() {
        let p = Preset::default();
        let bytes = build(&xmp::to_xmp(&p), 16, "2026:11:24 20:00:00");
        assert!(dng::is_tiff(&bytes));
        assert!(dng::extract_xmp(&bytes).is_ok());
    }
}

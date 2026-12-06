//! Minimal TIFF/DNG reader: pulls the XMP packet out of tag 700.
//!
//! The reference editor cannot import `.xmp`, so commercial preset packs ship a
//! throwaway DNG (~184×256 JPEG) whose metadata carries the real preset. This
//! reader does not decode the image at all — only the TIFF directory walk needed
//! to find that packet.

use super::{xmp, Preset};

const TAG_XMP: u16 = 700; // 0x02BC XMLPacket
const TYPE_BYTE: u16 = 1;
const TYPE_ASCII: u16 = 2;
const TYPE_UNDEFINED: u16 = 7;

#[derive(Debug, Clone, Copy, PartialEq)]
enum Endian {
    Little,
    Big,
}

impl Endian {
    fn u16(self, b: &[u8], at: usize) -> Option<u16> {
        let s: [u8; 2] = b.get(at..at + 2)?.try_into().ok()?;
        Some(match self {
            Endian::Little => u16::from_le_bytes(s),
            Endian::Big => u16::from_be_bytes(s),
        })
    }

    fn u32(self, b: &[u8], at: usize) -> Option<u32> {
        let s: [u8; 4] = b.get(at..at + 4)?.try_into().ok()?;
        Some(match self {
            Endian::Little => u32::from_le_bytes(s),
            Endian::Big => u32::from_be_bytes(s),
        })
    }
}

fn type_size(t: u16) -> usize {
    match t {
        TYPE_BYTE | TYPE_ASCII | TYPE_UNDEFINED => 1,
        3 => 2,  // SHORT
        4 => 4,  // LONG
        5 => 8,  // RATIONAL
        6 => 1,  // SBYTE
        8 => 2,  // SSHORT
        9 => 4,  // SLONG
        10 => 8, // SRATIONAL
        11 => 4, // FLOAT
        12 => 8, // DOUBLE
        _ => 1,
    }
}

/// True when the buffer looks like a TIFF/DNG container.
pub fn is_tiff(bytes: &[u8]) -> bool {
    bytes.len() > 8
        && (bytes.starts_with(b"II*\0") || bytes.starts_with(b"MM\0*") || bytes.starts_with(b"II+\0"))
}

/// Extract the XMP packet (TIFF tag 700) from a DNG/TIFF buffer.
pub fn extract_xmp(bytes: &[u8]) -> Result<String, String> {
    if bytes.len() < 8 {
        return Err("file too small to be a TIFF".into());
    }
    let endian = match &bytes[0..2] {
        b"II" => Endian::Little,
        b"MM" => Endian::Big,
        _ => return Err("not a TIFF container (bad byte order mark)".into()),
    };

    let mut offset = endian
        .u32(bytes, 4)
        .ok_or("truncated TIFF header")? as usize;

    // Walk the IFD chain; XMP normally lives in IFD0 but some writers use IFD1.
    for _ in 0..8 {
        if offset == 0 || offset + 2 > bytes.len() {
            break;
        }
        let count = endian.u16(bytes, offset).ok_or("truncated IFD")? as usize;
        let entries_start = offset + 2;

        for i in 0..count {
            let entry = entries_start + i * 12;
            if entry + 12 > bytes.len() {
                break;
            }
            let tag = endian.u16(bytes, entry).ok_or("bad tag")?;
            if tag != TAG_XMP {
                continue;
            }
            let field_type = endian.u16(bytes, entry + 2).ok_or("bad type")?;
            let value_count = endian.u32(bytes, entry + 4).ok_or("bad count")? as usize;
            let len = value_count * type_size(field_type);

            let data: &[u8] = if len <= 4 {
                bytes
                    .get(entry + 8..entry + 8 + len)
                    .ok_or("inline XMP out of bounds")?
            } else {
                let at = endian.u32(bytes, entry + 8).ok_or("bad offset")? as usize;
                bytes.get(at..at + len).ok_or("XMP offset out of bounds")?
            };

            let text = String::from_utf8_lossy(data).into_owned();
            if !text.trim().is_empty() && text.contains("crs:") {
                return Ok(text);
            }
        }

        // Next IFD.
        let next_at = entries_start + count * 12;
        offset = endian.u32(bytes, next_at).ok_or("truncated IFD chain")? as usize;
    }

    // Fallback: scan ALL <x:xmpmeta>...</x:xmpmeta> blocks in the file (e.g. SubIFDs,
    // trailing XMP, or Motion Photo DNGs with multiple XMP packets) and pick the one
    // carrying the raw pipeline Settings (`crs:`).
    let mut fallback_any: Option<String> = None;
    let mut search_from = 0;
    while let Some(rel_start) = find_subslice(&bytes[search_from..], b"<x:xmpmeta") {
        let start = search_from + rel_start;
        if let Some(rel_end) = find_subslice(&bytes[start..], b"</x:xmpmeta>") {
            let end = start + rel_end + b"</x:xmpmeta>".len();
            let text = String::from_utf8_lossy(&bytes[start..end]).into_owned();
            if text.contains("crs:") {
                return Ok(text);
            }
            if fallback_any.is_none() && !text.trim().is_empty() {
                fallback_any = Some(text);
            }
            search_from = end;
        } else {
            break;
        }
    }
    if let Some(text) = fallback_any {
        return Ok(text);
    }

    Err("no XMP packet (tag 700) found in this DNG".into())
}

fn find_subslice(haystack: &[u8], needle: &[u8]) -> Option<usize> {
    if needle.is_empty() || needle.len() > haystack.len() {
        return None;
    }
    haystack.windows(needle.len()).position(|w| w == needle)
}

/// Parse a DNG-wrapped preset.
pub fn parse(bytes: &[u8]) -> Result<Preset, String> {
    let packet = extract_xmp(bytes)?;
    let mut preset = xmp::parse(&packet)?;
    preset.warnings.push("imported from a DNG-wrapped preset".into());
    // DNG writers replace the camera profile with the embedded one, so a preset
    // imported from a DNG can render differently from its .xmp twin.
    if preset.get_str("CameraProfile") == Some("Embedded") {
        preset
            .warnings
            .push("this DNG preset references an embedded camera profile".into());
    }
    Ok(preset)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::preset::{dng_write, xmp};

    const XMP: &str = include_str!("../../testdata/sample-preset.xmp");

    /// Build the DNG fixture in memory from the sanitized XMP. The parser must see a
    /// packet whose CameraProfile is "Embedded", so patch that one field first.
    fn sample_dng() -> Vec<u8> {
        let mut preset = xmp::parse(XMP).expect("xmp");
        preset
            .attributes
            .insert("CameraProfile".into(), "Embedded".into());
        dng_write::build(&xmp::to_xmp(&preset), 64, "2026:12:06 00:00:00")
    }

    #[test]
    fn recognises_tiff_container() {
        let bytes = sample_dng();
        assert!(is_tiff(&bytes));
        assert!(!is_tiff(b"<?xml version=\"1.0\"?>"));
    }

    #[test]
    fn extracts_the_packet() {
        let packet = extract_xmp(&sample_dng()).expect("xmp");
        assert!(packet.contains("crs:Highlights2012"));
        assert!(packet.contains("Sample Preset"));
    }

    #[test]
    fn dng_parses_to_the_same_preset_as_the_xmp() {
        let from_dng = parse(&sample_dng()).expect("dng");
        let from_xmp = xmp::parse(XMP).expect("xmp");
        assert_eq!(from_dng.name, from_xmp.name);
        assert_eq!(from_dng.get_f32("Highlights2012"), Some(-35.0));
        assert_eq!(from_dng.get_f32("Blacks2012"), Some(40.0));
        assert!(from_dng.attributes.len() >= from_xmp.attributes.len());
        // Compare the *look* — every numeric adjustment — not the container
        // metadata (profile, preset type, UUID), which differs by design: the DNG
        // rewrites CameraProfile to "Embedded".
        let mut compared = 0;
        for (k, v) in &from_xmp.attributes {
            if v.trim().parse::<f32>().is_err() {
                continue;
            }
            let a = from_dng.get_f32(k);
            let b = v.trim().parse::<f32>().ok();
            assert_eq!(a, b, "numeric field {k} differs");
            compared += 1;
        }
        assert!(compared > 50, "expected to compare the full adjustment set, got {compared}");
        assert_eq!(from_dng.tone_curve, from_xmp.tone_curve);
        assert_eq!(from_dng.get_str("CameraProfile"), Some("Embedded"));
        assert!(from_dng.warnings.iter().any(|w| w.contains("embedded camera profile")));
    }

    #[test]
    fn rejects_non_tiff() {
        assert!(extract_xmp(b"not a tiff at all").is_err());
    }
}

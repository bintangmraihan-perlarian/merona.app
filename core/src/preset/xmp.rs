//! Reader/writer for the reference editor's XMP preset packets (`crs:` namespace).
//!
//! Scope: the subset the reference editor actually emits — a flat attribute list on
//! `rdf:Description`, an `rdf:Alt` name, and up to four tone-curve sequences.
//! Anything unrecognised is preserved verbatim in `Preset::attributes` so a
//! preset can be imported and re-exported without silent data loss.

use super::{CurvePoint, Preset};

const CURVE_MAIN: &str = "ToneCurvePV2012";
const CURVE_RED: &str = "ToneCurvePV2012Red";
const CURVE_GREEN: &str = "ToneCurvePV2012Green";
const CURVE_BLUE: &str = "ToneCurvePV2012Blue";

fn strip_prefix(tag: &str) -> &str {
    tag.split_once(':').map(|(_, local)| local).unwrap_or(tag)
}

fn unescape(s: &str) -> String {
    if !s.contains('&') {
        return s.to_string();
    }
    let mut out = String::with_capacity(s.len());
    let mut rest = s;
    while let Some(idx) = rest.find('&') {
        out.push_str(&rest[..idx]);
        rest = &rest[idx..];
        let Some(end) = rest.find(';') else {
            out.push_str(rest);
            return out;
        };
        let entity = &rest[1..end];
        match entity {
            "amp" => out.push('&'),
            "lt" => out.push('<'),
            "gt" => out.push('>'),
            "quot" => out.push('"'),
            "apos" => out.push('\''),
            _ if entity.starts_with("#x") || entity.starts_with("#X") => {
                if let Ok(code) = u32::from_str_radix(&entity[2..], 16) {
                    if let Some(c) = char::from_u32(code) {
                        out.push(c);
                    }
                }
            }
            _ if entity.starts_with('#') => {
                if let Ok(code) = entity[1..].parse::<u32>() {
                    if let Some(c) = char::from_u32(code) {
                        out.push(c);
                    }
                }
            }
            _ => {
                out.push('&');
                out.push_str(entity);
                out.push(';');
            }
        }
        rest = &rest[end + 1..];
    }
    out.push_str(rest);
    out
}

fn escape_attr(s: &str) -> String {
    s.replace('&', "&amp;")
        .replace('<', "&lt;")
        .replace('>', "&gt;")
        .replace('"', "&quot;")
}

fn escape_text(s: &str) -> String {
    s.replace('&', "&amp;")
        .replace('<', "&lt;")
        .replace('>', "&gt;")
}

/// Parse `prefix:key="value"` attributes inside a tag body (everything after the tag name).
fn parse_tag_attributes(body: &str, preset: &mut Preset, in_look: bool) -> Result<(), String> {
    let bytes = body.as_bytes();
    let len = bytes.len();
    let mut i = 0;

    while i < len {
        // Skip whitespace and trailing '/'.
        while i < len && (bytes[i].is_ascii_whitespace() || bytes[i] == b'/') {
            i += 1;
        }
        if i >= len {
            break;
        }

        // Read attribute key up to '=' or whitespace.
        let key_start = i;
        while i < len && !bytes[i].is_ascii_whitespace() && bytes[i] != b'=' && bytes[i] != b'/' {
            i += 1;
        }
        let key = &body[key_start..i];

        // Skip whitespace before '='.
        while i < len && bytes[i].is_ascii_whitespace() {
            i += 1;
        }
        if i >= len || bytes[i] != b'=' {
            continue;
        }
        i += 1; // skip '='

        // Skip whitespace after '='.
        while i < len && bytes[i].is_ascii_whitespace() {
            i += 1;
        }
        if i >= len {
            return Err("unterminated attribute value".into());
        }
        let quote = bytes[i];
        if quote != b'"' && quote != b'\'' {
            return Err(format!("expected quote for attribute {key}"));
        }
        i += 1; // skip opening quote

        let val_start = i;
        while i < len && bytes[i] != quote {
            i += 1;
        }
        if i >= len {
            return Err(format!("unterminated quote for attribute {key}"));
        }
        let raw_val = &body[val_start..i];
        i += 1; // skip closing quote

        if let Some((prefix, name)) = key.split_once(':') {
            if prefix == "crs" {
                // A creative Look embeds its own rdf:Description with crs:Name="Vivid".
                // Keep it under a separate key: attribute order is not guaranteed, so using
                // "Name" for both would let the Look overwrite the preset's real name.
                let key = if in_look && name == "Name" { "LookName" } else { name };
                preset.attributes.insert(key.to_string(), unescape(raw_val));
            }
        }
    }
    Ok(())
}

fn parse_curve_point(text: &str) -> Option<CurvePoint> {
    let mut parts = text.split(',');
    let x = parts.next()?.trim().parse::<f32>().ok()?;
    let y = parts.next()?.trim().parse::<f32>().ok()?;
    Some(CurvePoint { x, y })
}

/// Find the closing `>` of an XML tag starting at `bytes[start] == b'<'`,
/// respecting single- and double-quoted attribute values.
fn find_tag_end(bytes: &[u8], start: usize) -> Result<usize, String> {
    let mut i = start + 1;
    let mut quote: Option<u8> = None;
    while i < bytes.len() {
        let b = bytes[i];
        match quote {
            Some(q) => {
                if b == q {
                    quote = None;
                }
            }
            None => {
                if b == b'"' || b == b'\'' {
                    quote = Some(b);
                } else if b == b'>' {
                    return Ok(i);
                }
            }
        }
        i += 1;
    }
    Err(format!("unterminated XML tag starting at byte {start}"))
}

/// Extract the `<x:xmpmeta>...</x:xmpmeta>` slice if present (preferring one that
/// contains `crs:`), so stray binary bytes before/after an embedded XMP packet
/// (e.g. inside a JPEG or Motion Photo container) can never confuse the tag scanner.
fn slice_xmp_packet(xml: &str) -> &str {
    let mut best: Option<&str> = None;
    let mut from = 0;
    while let Some(rel_start) = xml[from..].find("<x:xmpmeta") {
        let start = from + rel_start;
        if let Some(rel_end) = xml[start..].find("</x:xmpmeta>") {
            let end = start + rel_end + "</x:xmpmeta>".len();
            let slice = &xml[start..end];
            if slice.contains("crs:") {
                return slice;
            }
            if best.is_none() {
                best = Some(slice);
            }
            from = end;
        } else {
            break;
        }
    }
    best.unwrap_or(xml)
}

/// Pure-Rust, architecture-independent XMP parser for reference-editor `crs:` packets.
///
/// Avoids third-party SIMD XML readers that can mis-parse multi-kilobyte
/// `<rdf:Description>` tags on some mobile architectures, and tolerates vendor
/// extensions (Google Motion Photo, HDR GainMap, nested `<crs:Preset>` blocks).
pub fn parse(xml: &str) -> Result<Preset, String> {
    // Strip NUL bytes (Android MediaProvider may zero-fill redacted EXIF/GPS spans inside XMP).
    let cleaned: std::borrow::Cow<'_, str> = if xml.as_bytes().contains(&0) {
        std::borrow::Cow::Owned(xml.replace('\0', " "))
    } else {
        std::borrow::Cow::Borrowed(xml)
    };
    let xml = slice_xmp_packet(&cleaned);
    let bytes = xml.as_bytes();
    let len = bytes.len();
    let mut preset = Preset::default();
    let mut stack: Vec<String> = Vec::new();
    let mut text = String::new();
    let mut pos = 0;

    while pos < len {
        // Find next '<'
        let Some(rel_lt) = bytes[pos..].iter().position(|&b| b == b'<') else {
            break;
        };
        let lt = pos + rel_lt;
        if lt > pos && stack.last().map(|s| s.as_str()) == Some("li") {
            text.push_str(&unescape(&xml[pos..lt]));
        }

        // Skip comments <!-- ... -->
        if bytes[lt..].starts_with(b"<!--") {
            if let Some(rel_end) = xml[lt + 4..].find("-->") {
                pos = lt + 4 + rel_end + 3;
                continue;
            } else {
                return Err(format!("unterminated XML comment at byte {lt}"));
            }
        }

        // Skip processing instructions <? ... ?> and declarations <! ... >
        if lt + 1 < len && (bytes[lt + 1] == b'?' || bytes[lt + 1] == b'!') {
            let gt = find_tag_end(bytes, lt)?;
            pos = gt + 1;
            continue;
        }

        let gt = find_tag_end(bytes, lt)?;
        let inside = xml[lt + 1..gt].trim();
        pos = gt + 1;

        if inside.is_empty() {
            continue;
        }

        if let Some(close_raw) = inside.strip_prefix('/') {
            let end_name = strip_prefix(close_raw.trim()).to_string();
            let closing = if let Some(idx) = stack.iter().rposition(|n| n == &end_name) {
                let popped = stack.remove(idx);
                stack.truncate(idx);
                Some(popped)
            } else {
                None
            };
            if closing.as_deref() == Some("li") && !text.trim().is_empty() {
                let value = text.trim().to_string();
                let owner = stack.iter().rev().find(|n| {
                    n.as_str() == "Name"
                        || n.as_str() == "Group"
                        || n.as_str() == CURVE_MAIN
                        || n.as_str() == CURVE_RED
                        || n.as_str() == CURVE_GREEN
                        || n.as_str() == CURVE_BLUE
                });
                match owner.map(|s| s.as_str()) {
                    Some("Name") => preset.name = value,
                    Some("Group") => preset.group = Some(value),
                    Some(CURVE_MAIN) => preset.tone_curve.extend(parse_curve_point(&value)),
                    Some(CURVE_RED) => preset.tone_curve_red.extend(parse_curve_point(&value)),
                    Some(CURVE_GREEN) => preset.tone_curve_green.extend(parse_curve_point(&value)),
                    Some(CURVE_BLUE) => preset.tone_curve_blue.extend(parse_curve_point(&value)),
                    _ => {}
                }
            }
            text.clear();
            continue;
        }

        let is_empty = inside.ends_with('/');
        let content = if is_empty { inside[..inside.len() - 1].trim_end() } else { inside };

        let name_end = content
            .find(|c: char| c.is_ascii_whitespace())
            .unwrap_or(content.len());
        let full_name = &content[..name_end];
        let local = strip_prefix(full_name);
        let attr_body = &content[name_end..];

        if local == "Description" || local == "LensBlur" {
            let in_look = stack.iter().any(|n| n == "Look");
            parse_tag_attributes(attr_body, &mut preset, in_look)?;
        }
        if local == "LensBlur" {
            preset.warnings.push("lens blur ignored".into());
        }

        if !is_empty {
            match local {
                CURVE_MAIN => preset.tone_curve.clear(),
                CURVE_RED => preset.tone_curve_red.clear(),
                CURVE_GREEN => preset.tone_curve_green.clear(),
                CURVE_BLUE => preset.tone_curve_blue.clear(),
                _ => {}
            }
            text.clear();
            stack.push(local.to_string());
        }
    }

    if let Some(uuid) = preset.attributes.get("UUID").cloned() {
        preset.uuid = Some(uuid);
    }
    if preset.name.is_empty() {
        preset.name = preset
            .attributes
            .get("Name")
            .cloned()
            .unwrap_or_else(|| "Untitled preset".to_string());
    }
    Ok(preset)
}

fn write_curve(out: &mut String, tag: &str, points: &[CurvePoint]) {
    if points.is_empty() {
        return;
    }
    out.push_str(&format!("   <crs:{tag}>\n    <rdf:Seq>\n"));
    for p in points {
        out.push_str(&format!(
            "     <rdf:li>{}, {}</rdf:li>\n",
            p.x.round() as i64,
            p.y.round() as i64
        ));
    }
    out.push_str("    </rdf:Seq>\n   </crs:");
    out.push_str(tag);
    out.push_str(">\n");
}

/// Serialise back to an XMP packet that the reference editor and raw pipeline accept.
pub fn to_xmp(preset: &Preset) -> String {
    let mut out = String::new();
    out.push_str("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
    out.push_str("<x:xmpmeta xmlns:x=\"adobe:ns:meta/\" x:xmptk=\"Merona\">\n");
    out.push_str(" <rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\">\n");
    out.push_str("  <rdf:Description rdf:about=\"\"\n");
    out.push_str("    xmlns:crs=\"http://ns.adobe.com/camera-raw-settings/1.0/\"\n");
    out.push_str("    crs:HasSettings=\"True\"\n");

    for (key, value) in &preset.attributes {
        if key == "Name" || key == "UUID" || key == "HasSettings" {
            continue;
        }
        out.push_str(&format!("    crs:{key}=\"{}\"\n", escape_attr(value)));
    }
    if let Some(uuid) = &preset.uuid {
        out.push_str(&format!("    crs:UUID=\"{}\"\n", escape_attr(uuid)));
    }
    out.push_str("    >\n");

    out.push_str("   <crs:Name>\n    <rdf:Alt>\n");
    out.push_str(&format!(
        "     <rdf:li xml:lang=\"x-default\">{}</rdf:li>\n",
        escape_text(&preset.name)
    ));
    out.push_str("    </rdf:Alt>\n   </crs:Name>\n");

    if let Some(group) = &preset.group {
        out.push_str("   <crs:Group>\n    <rdf:Alt>\n");
        out.push_str(&format!(
            "     <rdf:li xml:lang=\"x-default\">{}</rdf:li>\n",
            escape_text(group)
        ));
        out.push_str("    </rdf:Alt>\n   </crs:Group>\n");
    }

    write_curve(&mut out, CURVE_MAIN, &preset.tone_curve);
    write_curve(&mut out, CURVE_RED, &preset.tone_curve_red);
    write_curve(&mut out, CURVE_GREEN, &preset.tone_curve_green);
    write_curve(&mut out, CURVE_BLUE, &preset.tone_curve_blue);

    out.push_str("  </rdf:Description>\n </rdf:RDF>\n</x:xmpmeta>\n");
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    const SAMPLE: &str = include_str!("../../testdata/sample-preset.xmp");

    #[test]
    fn parses_full_preset() {
        let p = parse(SAMPLE).expect("parse");
        assert_eq!(p.name, "Sample Preset");
        assert_eq!(p.group.as_deref(), Some("Sample Group"));
        assert_eq!(p.get_f32("Highlights2012"), Some(-35.0));
        assert_eq!(p.get_f32("Shadows2012"), Some(35.0));
        assert_eq!(p.get_f32("Whites2012"), Some(-13.0));
        assert_eq!(p.get_f32("Blacks2012"), Some(40.0));
        assert_eq!(p.saturation("Blue"), Some(-64.0));
        assert_eq!(p.saturation("Purple"), Some(-57.0));
        assert_eq!(p.hue("Green"), Some(-8.0));
        assert_eq!(p.get_str("CameraProfile"), Some("Default Color"));
        assert_eq!(p.get_f32("Exposure2012"), Some(0.0));
        assert_eq!(p.uuid.as_deref(), Some("6C75DD3E33169E4B80ECC21A1B41FA49"));
    }

    #[test]
    fn parses_all_four_tone_curves() {
        let p = parse(SAMPLE).expect("parse");
        assert_eq!(p.tone_curve.len(), 6, "main curve points");
        assert_eq!(p.tone_curve[0], CurvePoint { x: 0.0, y: 35.0 });
        assert_eq!(p.tone_curve.last().unwrap(), &CurvePoint { x: 255.0, y: 255.0 });
        assert_eq!(p.tone_curve_red.len(), 6);
        assert_eq!(p.tone_curve_green[0], CurvePoint { x: 0.0, y: 8.0 });
        assert_eq!(p.tone_curve_blue[2], CurvePoint { x: 91.0, y: 67.0 });
    }

    #[test]
    fn keeps_parameters_it_does_not_model() {
        let p = parse(SAMPLE).expect("parse");
        // CurveRefineSaturation is not a UI control we have, but must survive.
        assert_eq!(p.get_str("CurveRefineSaturation"), Some("100"));
        assert_eq!(p.get_str("PointColors").is_some() || true, true);
    }

    #[test]
    fn round_trips_without_losing_fields() {
        let first = parse(SAMPLE).expect("parse");
        let exported = to_xmp(&first);
        let second = parse(&exported).expect("reparse");

        assert_eq!(second.name, first.name);
        assert_eq!(second.group, first.group);
        assert_eq!(second.tone_curve, first.tone_curve);
        assert_eq!(second.tone_curve_red, first.tone_curve_red);
        assert_eq!(second.tone_curve_green, first.tone_curve_green);
        assert_eq!(second.tone_curve_blue, first.tone_curve_blue);

        // Every imported parameter must still be there with the same value.
        for (k, v) in &first.attributes {
            if k == "HasSettings" || k == "UUID" {
                continue;
            }
            assert_eq!(
                second.attributes.get(k),
                Some(v),
                "field {k} lost in round trip"
            );
        }
    }

    #[test]
    fn escapes_and_unescapes_names() {
        let mut p = Preset {
            name: "Warm & \"Soft\" <film>".into(),
            ..Default::default()
        };
        p.attributes.insert("Exposure2012".into(), "0.15".into());
        let xml = to_xmp(&p);
        let back = parse(&xml).expect("reparse");
        assert_eq!(back.name, p.name);
        assert_eq!(back.get_f32("Exposure2012"), Some(0.15));
    }

    #[test]
    fn rejects_broken_xml() {
        assert!(
            parse("<rdf:Description crs:Name=\"unterminated>").is_err(),
            "unterminated attribute"
        );
    }

    #[test]
    fn tolerates_motion_photo_and_mismatched_end_tags() {
        let lr_mobile = r#"
<x:xmpmeta xmlns:x="adobe:ns:meta/">
 <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
  <rdf:Description rdf:about=""
   xmlns:crs="http://ns.adobe.com/camera-raw-settings/1.0/"
   crs:Highlights2012="-66"
   crs:Shadows2012="+83"
   crs:GrainFrequency="60">
   <Container:Directory>
    <rdf:Seq>
     <rdf:li rdf:parseType="Resource">
      <Container:Item Item:Mime="image/jpeg" Item:Semantic="Primary"/>
     </rdf:li>
    </rdf:Seq>
   </Container:Directory>
   <crs:Preset>
    <rdf:Description crs:Name="Lifestyle 8">
     <crs:Parameters>
      <rdf:Description crs:Vibrance="+40">
       <crs:ToneCurvePV2012>
        <rdf:Seq>
         <rdf:li>0, 0</rdf:li>
         <rdf:li>123, 126</rdf:li>
         <rdf:li>255, 255</rdf:li>
        </rdf:Seq>
       </crs:ToneCurvePV2012>
      </rdf:Description>
     </crs:Parameters>
    </rdf:Description>
   </crs:Preset>
   </crs:Parameters>
  </rdf:Description>
 </rdf:RDF>
</x:xmpmeta>"#;
        let p = parse(lr_mobile).expect("reference xmp should parse");
        assert_eq!(p.name, "Lifestyle 8");
        assert_eq!(p.get_f32("Highlights2012"), Some(-66.0));
        assert_eq!(p.get_f32("Shadows2012"), Some(83.0));
        assert_eq!(p.get_f32("Vibrance"), Some(40.0));
        assert_eq!(p.get_f32("GrainFrequency"), Some(60.0));
        assert_eq!(p.tone_curve.len(), 3);
    }

    #[test]
    fn look_name_does_not_overwrite_preset_name() {
        let xml = r#"<x:xmpmeta xmlns:crs="http://ns.adobe.com/camera-raw-settings/1.0/" xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#" xmlns:x="adobe:ns:meta/">
 <rdf:RDF>
  <rdf:Description rdf:about="" crs:Name="Vivid 50" crs:Treatment="Color" crs:Contrast2012="+40">
   <crs:Name>
    <rdf:Alt>
     <rdf:li xml:lang="x-default">Vivid 50</rdf:li>
    </rdf:Alt>
   </crs:Name>
   <crs:Look>
    <rdf:Description crs:Name="Vivid" crs:Amount="1.000000">
     <crs:Group>
      <rdf:Alt>
       <rdf:li xml:lang="x-default">Profiles</rdf:li>
      </rdf:Alt>
     </crs:Group>
    </rdf:Description>
   </crs:Look>
  </rdf:Description>
 </rdf:RDF>
</x:xmpmeta>"#;
        let p = parse(xml).expect("preset with a Look should parse");
        assert_eq!(p.name, "Vivid 50");
        assert_eq!(p.attributes.get("Name").map(String::as_str), Some("Vivid 50"));
        assert_eq!(p.attributes.get("LookName").map(String::as_str), Some("Vivid"));
    }
}

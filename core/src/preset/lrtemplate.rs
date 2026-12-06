//! Reader for legacy `.lrtemplate` presets (the legacy 4–7 era).
//!
//! The file is a Lua table literal: `s = { id = "", value = { settings = { … } } }`.
//! Values inside `settings` use the same names as the modern XMP packet, which is
//! what makes this small parser enough — we read the scalars and note the presence
//! of the mask tables, whose geometry cannot be reused on another photo.

use super::Preset;

#[derive(Debug, Clone, PartialEq)]
pub enum LuaValue {
    Str(String),
    Num(f64),
    Bool(bool),
    Table(Vec<(String, LuaValue)>),
}

impl LuaValue {
    fn get(&self, key: &str) -> Option<&LuaValue> {
        match self {
            LuaValue::Table(entries) => entries.iter().find(|(k, _)| k == key).map(|(_, v)| v),
            _ => None,
        }
    }

    fn as_table(&self) -> Option<&[(String, LuaValue)]> {
        match self {
            LuaValue::Table(entries) => Some(entries.as_slice()),
            _ => None,
        }
    }
}

struct Cursor<'a> {
    src: &'a [u8],
    pos: usize,
}

impl<'a> Cursor<'a> {
    fn new(src: &'a str) -> Self {
        Cursor { src: src.as_bytes(), pos: 0 }
    }

    fn peek(&self) -> Option<u8> {
        self.src.get(self.pos).copied()
    }

    fn bump(&mut self) -> Option<u8> {
        let c = self.peek();
        if c.is_some() {
            self.pos += 1;
        }
        c
    }

    fn skip_trivia(&mut self) {
        loop {
            match self.peek() {
                Some(c) if c.is_ascii_whitespace() => {
                    self.pos += 1;
                }
                Some(b'-') if self.src.get(self.pos + 1) == Some(&b'-') => {
                    while let Some(c) = self.bump() {
                        if c == b'\n' {
                            break;
                        }
                    }
                }
                _ => break,
            }
        }
    }

    fn expect(&mut self, expected: u8) -> Result<(), String> {
        self.skip_trivia();
        match self.bump() {
            Some(c) if c == expected => Ok(()),
            other => Err(format!(
                "expected '{}' at byte {}, found {:?}",
                expected as char,
                self.pos,
                other.map(|c| c as char)
            )),
        }
    }

    fn ident(&mut self) -> Result<String, String> {
        self.skip_trivia();
        let start = self.pos;
        while let Some(c) = self.peek() {
            if c.is_ascii_alphanumeric() || c == b'_' {
                self.pos += 1;
            } else {
                break;
            }
        }
        if self.pos == start {
            return Err(format!("expected identifier at byte {}", self.pos));
        }
        Ok(String::from_utf8_lossy(&self.src[start..self.pos]).into_owned())
    }

    fn string(&mut self) -> Result<String, String> {
        self.expect(b'"')?;
        let mut out = String::new();
        loop {
            match self.bump() {
                None => return Err("unterminated string".into()),
                Some(b'"') => return Ok(out),
                Some(b'\\') => match self.bump() {
                    Some(b'n') => out.push('\n'),
                    Some(b't') => out.push('\t'),
                    Some(c) => out.push(c as char),
                    None => return Err("unterminated escape".into()),
                },
                Some(c) => out.push(c as char),
            }
        }
    }

    fn number(&mut self) -> Result<f64, String> {
        self.skip_trivia();
        let start = self.pos;
        if self.peek() == Some(b'-') || self.peek() == Some(b'+') {
            self.pos += 1;
        }
        while let Some(c) = self.peek() {
            if c.is_ascii_digit() || c == b'.' || c == b'e' || c == b'E' || c == b'-' || c == b'+' {
                self.pos += 1;
            } else {
                break;
            }
        }
        let text = String::from_utf8_lossy(&self.src[start..self.pos]).into_owned();
        text.parse::<f64>()
            .map_err(|_| format!("bad number {text:?} at byte {start}"))
    }

    fn value(&mut self) -> Result<LuaValue, String> {
        self.skip_trivia();
        match self.peek() {
            Some(b'{') => self.table(),
            Some(b'"') => self.string().map(LuaValue::Str),
            Some(c) if c.is_ascii_digit() || c == b'-' || c == b'+' => self.number().map(LuaValue::Num),
            Some(_) => {
                let word = self.ident()?;
                Ok(match word.as_str() {
                    "true" => LuaValue::Bool(true),
                    "false" => LuaValue::Bool(false),
                    other => return Err(format!("unexpected token {other:?}")),
                })
            }
            None => Err("unexpected end of input".into()),
        }
    }

    fn table(&mut self) -> Result<LuaValue, String> {
        self.expect(b'{')?;
        let mut entries: Vec<(String, LuaValue)> = Vec::new();
        let mut positional = 0usize;
        loop {
            self.skip_trivia();
            match self.peek() {
                Some(b'}') => {
                    self.pos += 1;
                    break;
                }
                None => return Err("unterminated table".into()),
                Some(b'{') => {
                    // Positional entry (array element), e.g. inside correction lists.
                    let value = self.table()?;
                    entries.push((format!("[{positional}]"), value));
                    positional += 1;
                }
                _ => {
                    // Look ahead: `name =` is a keyed entry, anything else is a
                    // positional array value (legacy tone curves are flat number
                    // lists: 0, 35, 25, 44, ...).
                    let keyed = if self.peek() == Some(b'[') {
                        self.pos += 1;
                        let s = self.string()?;
                        self.expect(b']')?;
                        Some(s)
                    } else {
                        let save = self.pos;
                        match self.ident() {
                            Ok(word) => {
                                self.skip_trivia();
                                if self.peek() == Some(b'=') {
                                    Some(word)
                                } else {
                                    self.pos = save;
                                    None
                                }
                            }
                            Err(_) => {
                                self.pos = save;
                                None
                            }
                        }
                    };

                    match keyed {
                        Some(key) => {
                            self.expect(b'=')?;
                            let value = self.value()?;
                            entries.push((key, value));
                        }
                        None => {
                            let value = self.value()?;
                            entries.push((format!("[{positional}]"), value));
                            positional += 1;
                        }
                    }
                }
            }
            self.skip_trivia();
            if self.peek() == Some(b',') {
                self.pos += 1;
            }
        }
        Ok(LuaValue::Table(entries))
    }
}

/// Format a number the way the reference editor does, without a trailing `.0` on integers.
fn format_number(n: f64) -> String {
    if n.fract() == 0.0 && n.abs() < 1e15 {
        format!("{}", n as i64)
    } else {
        let mut s = format!("{n:.6}");
        while s.ends_with('0') {
            s.pop();
        }
        if s.ends_with('.') {
            s.pop();
        }
        s
    }
}

/// Parse a `.lrtemplate` file.
pub fn parse(src: &str) -> Result<Preset, String> {
    let mut cursor = Cursor::new(src);
    // The file is `s = { … }`; tolerate anything before the first '{'.
    while let Some(c) = cursor.peek() {
        if c == b'{' {
            break;
        }
        cursor.pos += 1;
    }
    let root = cursor.table()?;

    let mut preset = Preset::default();

    if let Some(name) = root
        .get("title")
        .or_else(|| root.get("internalName"))
        .and_then(as_string)
    {
        preset.name = name;
    }

    let settings = root
        .get("value")
        .and_then(|v| v.get("settings"))
        .ok_or_else(|| "no value.settings table in preset".to_string())?;

    let entries = settings
        .as_table()
        .ok_or_else(|| "settings is not a table".to_string())?;

    for (key, value) in entries {
        match value {
            LuaValue::Num(n) => {
                preset.attributes.insert(key.clone(), format_number(*n));
            }
            LuaValue::Bool(b) => {
                preset.attributes.insert(key.clone(), b.to_string());
            }
            LuaValue::Str(s) => {
                preset.attributes.insert(key.clone(), s.clone());
            }
            LuaValue::Table(inner) => {
                if inner.is_empty() {
                    continue;
                }
                match key.as_str() {
                    "GradientBasedCorrections" | "CircularGradientBasedCorrections" => {
                        preset.has_local_adjustments = true;
                    }
                    "ToneCurvePV2012" | "ToneCurvePV2012Red" | "ToneCurvePV2012Green"
                    | "ToneCurvePV2012Blue" => {
                        if let Some(points) = curve_from_flat_list(inner) {
                            match key.as_str() {
                                "ToneCurvePV2012" => preset.tone_curve = points,
                                "ToneCurvePV2012Red" => preset.tone_curve_red = points,
                                "ToneCurvePV2012Green" => preset.tone_curve_green = points,
                                _ => preset.tone_curve_blue = points,
                            }
                        }
                    }
                    _ => {}
                }
            }
        }
    }

    if preset.has_local_adjustments {
        preset.warnings.push(
            "preset contains local adjustments (gradients/radials) - applied globally only".into(),
        );
    }
    if preset.name.is_empty() {
        preset.name = "Untitled preset".into();
    }
    Ok(preset)
}

/// Legacy curves are a flat `x, y, x, y, …` number list; pair them up.
fn curve_from_flat_list(entries: &[(String, LuaValue)]) -> Option<Vec<super::CurvePoint>> {
    let numbers: Vec<f32> = entries
        .iter()
        .filter_map(|(_, v)| match v {
            LuaValue::Num(n) => Some(*n as f32),
            _ => None,
        })
        .collect();
    if numbers.len() < 4 || numbers.len() % 2 != 0 {
        return None;
    }
    Some(
        numbers
            .chunks_exact(2)
            .map(|p| super::CurvePoint { x: p[0], y: p[1] })
            .collect(),
    )
}

fn as_string(v: &LuaValue) -> Option<String> {
    match v {
        LuaValue::Str(s) if !s.is_empty() => Some(s.clone()),
        _ => None,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const LRT: &str = include_str!("../../testdata/sample-preset.lrtemplate");

    #[test]
    fn parses_legacy_preset() {
        let p = parse(LRT).expect("parse");
        assert_eq!(p.name, "Sample Preset");
        assert_eq!(p.get_f32("Highlights2012"), Some(-35.0));
        assert_eq!(p.get_f32("Shadows2012"), Some(35.0));
        assert_eq!(p.get_f32("Blacks2012"), Some(40.0));
    }

    #[test]
    fn converts_legacy_flat_curves() {
        let p = parse(LRT).expect("parse");
        assert_eq!(p.tone_curve.len(), 6, "flat x,y list becomes 6 points");
        assert_eq!(p.tone_curve[0], super::super::CurvePoint { x: 0.0, y: 35.0 });
        assert_eq!(p.tone_curve[1], super::super::CurvePoint { x: 25.0, y: 44.0 });
    }

    #[test]
    fn detects_local_adjustment_masks() {
        let p = parse(LRT).expect("parse");
        assert!(p.has_local_adjustments, "gradient/circular masks must be flagged");
        assert!(p.warnings.iter().any(|w| w.contains("local adjustments")));
    }

    #[test]
    fn parses_tiny_table() {
        let v = parse("s = { title = \"T\", value = { settings = { Exposure2012 = -0.25, ConvertToGrayscale = false } } }")
            .expect("parse");
        assert_eq!(v.name, "T");
        assert_eq!(v.get_f32("Exposure2012"), Some(-0.25));
        assert_eq!(v.get_bool("ConvertToGrayscale"), Some(false));
    }

    #[test]
    fn rejects_missing_settings() {
        assert!(parse("s = { id = \"x\" }").is_err());
    }

    #[test]
    fn formats_numbers_without_noise() {
        assert_eq!(format_number(35.0), "35");
        assert_eq!(format_number(-0.25), "-0.25");
        assert_eq!(format_number(1.5), "1.5");
    }
}

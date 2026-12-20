//! The downloaded data, read into the few fields the catalog needs.
//!
//! FDC (FoodData Central JSON downloads: Foundation, SR Legacy, FNDDS "Survey"): per food the id, the
//! description, the energy in kcal/100 g and the household portions. CIQUAL 2025 (the Excel file, unzipped):
//! per food the code, the English name and the energy in kcal/100 g, column "Energy, Regulation EU No
//! 1169/2011 (kcal/100g)" (CIQUAL 2025 documentation, section 3.3.6).

use serde::Deserialize;
use std::collections::BTreeMap;
use std::fs;
use std::path::Path;

/// One household portion of an FDC food: its label (see [`portion_label`]), the amount the label is for and the
/// gram weight of that amount.
#[derive(Debug, Clone, PartialEq)]
pub struct Portion {
    pub label: String,
    pub amount: f64,
    pub gram_weight: f64,
}

#[derive(Debug, Clone, PartialEq)]
pub struct FdcFood {
    pub id: u64,
    pub dataset: &'static str,
    pub description: String,
    /// kcal/100 g and the FDC nutrient number it was read from; None when the food has no energy value.
    pub kcal: Option<(f64, &'static str)>,
    pub portions: Vec<Portion>,
}

#[derive(Debug, Clone, PartialEq)]
pub enum CiqualValue {
    Number(f64),
    /// "-": "When an average content is unknown, a dash appears" (CIQUAL 2025 documentation 3.2.2).
    Missing,
    /// "traces": detected but not quantified (3.2.3).
    Traces,
}

#[derive(Debug, Clone, PartialEq)]
pub struct CiqualFood {
    pub code: u32,
    pub name: String,
    pub kcal: CiqualValue,
}

#[derive(Debug, Default)]
pub struct Data {
    pub fdc: BTreeMap<u64, FdcFood>,
    pub ciqual: BTreeMap<u32, CiqualFood>,
}

// ---------------------------------------------------------------- FDC

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct RawFood {
    pub fdc_id: u64,
    pub description: String,
    #[serde(default)]
    pub food_nutrients: Vec<RawNutrientValue>,
    #[serde(default)]
    pub food_portions: Vec<RawPortion>,
}

#[derive(Deserialize)]
pub struct RawNutrientValue {
    pub nutrient: RawNutrient,
    pub amount: Option<f64>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct RawNutrient {
    pub number: Option<String>,
    pub unit_name: Option<String>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct RawPortion {
    pub amount: Option<f64>,
    pub measure_unit: Option<RawMeasureUnit>,
    pub modifier: Option<String>,
    pub portion_description: Option<String>,
    pub gram_weight: Option<f64>,
}

#[derive(Deserialize)]
pub struct RawMeasureUnit {
    pub name: Option<String>,
}

/// The energy rule: FDC nutrient 208 ("Energy", kcal); if absent (Foundation Foods), 958 ("Energy (Atwater
/// Specific Factors)"), then 957 ("Energy (Atwater General Factors)"). Returns the value and the number used.
pub fn pick_energy(nutrients: &[RawNutrientValue]) -> Option<(f64, &'static str)> {
    for number in ["208", "958", "957"] {
        let hit = nutrients.iter().find(|n| {
            n.nutrient.number.as_deref() == Some(number) && n.nutrient.unit_name.as_deref() == Some("kcal") && n.amount.is_some()
        });
        if let Some(n) = hit {
            return Some((n.amount.unwrap(), number));
        }
    }
    None
}

/// The label a catalog source names a portion by: FNDDS's `portionDescription` (e.g. "1 cup"); otherwise the
/// measure unit name unless "undetermined", then the modifier, joined by ", " (SR Legacy "cup", Foundation
/// "tablespoon"). The label's amount is `amount`, 1 when absent.
pub fn portion_label(p: &RawPortion) -> String {
    if let Some(d) = p.portion_description.as_deref().map(str::trim).filter(|d| !d.is_empty()) {
        return d.to_string();
    }
    let unit = p.measure_unit.as_ref().and_then(|u| u.name.as_deref()).map(str::trim).filter(|n| !n.is_empty() && *n != "undetermined");
    let modifier = p.modifier.as_deref().map(str::trim).filter(|m| !m.is_empty());
    [unit, modifier].into_iter().flatten().collect::<Vec<_>>().join(", ")
}

pub fn fdc_food(raw: RawFood, dataset: &'static str) -> FdcFood {
    FdcFood {
        id: raw.fdc_id,
        dataset,
        kcal: pick_energy(&raw.food_nutrients),
        portions: raw
            .food_portions
            .iter()
            .map(|p| Portion { label: portion_label(p), amount: p.amount.unwrap_or(1.0), gram_weight: p.gram_weight.unwrap_or(0.0) })
            .collect(),
        description: raw.description,
    }
}

#[derive(Deserialize)]
struct FoundationFile {
    #[serde(rename = "FoundationFoods")]
    foods: Vec<RawFood>,
}
#[derive(Deserialize)]
struct SrFile {
    #[serde(rename = "SRLegacyFoods")]
    foods: Vec<RawFood>,
}
#[derive(Deserialize)]
struct SurveyFile {
    #[serde(rename = "SurveyFoods")]
    foods: Vec<RawFood>,
}

fn read(path: &Path) -> Result<String, String> {
    fs::read_to_string(path).map_err(|e| format!("{}: {e}", path.display()))
}

impl Data {
    /// Reads the three unzipped FDC JSON files and the unzipped CIQUAL Excel directory.
    pub fn load(foundation: &Path, sr: &Path, survey: &Path, ciqual_xlsx_dir: &Path) -> Result<Data, String> {
        let mut d = Data::default();
        let f: FoundationFile = serde_json::from_str(&read(foundation)?).map_err(|e| format!("{}: {e}", foundation.display()))?;
        let s: SrFile = serde_json::from_str(&read(sr)?).map_err(|e| format!("{}: {e}", sr.display()))?;
        let v: SurveyFile = serde_json::from_str(&read(survey)?).map_err(|e| format!("{}: {e}", survey.display()))?;
        for (foods, name) in [(f.foods, "foundation"), (s.foods, "sr_legacy"), (v.foods, "survey")] {
            for raw in foods {
                let food = fdc_food(raw, name);
                if d.fdc.insert(food.id, food).is_some() {
                    return Err(format!("fdc id repeated across files ({name})"));
                }
            }
        }
        for c in read_ciqual(ciqual_xlsx_dir)? {
            d.ciqual.insert(c.code, c);
        }
        Ok(d)
    }
}

// ---------------------------------------------------------------- CIQUAL

/// A CIQUAL energy cell: decimal comma number, "-" or "traces"; anything else is an error.
pub fn parse_ciqual_value(cell: &str) -> Result<CiqualValue, String> {
    let c = cell.trim();
    match c {
        "-" => Ok(CiqualValue::Missing),
        "traces" => Ok(CiqualValue::Traces),
        _ if !c.is_empty() && c.chars().all(|ch| ch.is_ascii_digit() || ch == ',') && c.matches(',').count() <= 1 => {
            c.replace(',', ".").parse().map(CiqualValue::Number).map_err(|_| format!("unparsed CIQUAL value {cell:?}"))
        }
        _ => Err(format!("unparsed CIQUAL value {cell:?}")),
    }
}

/// The cells of the first worksheet, as rows of (column letters, text).
fn xlsx_rows(dir: &Path) -> Result<Vec<Vec<(String, String)>>, String> {
    use quick_xml::events::Event;
    use quick_xml::Reader;

    let shared_text = read(&dir.join("xl/sharedStrings.xml"))?;
    let mut shared = Vec::new();
    let mut r = Reader::from_str(&shared_text);
    let (mut in_si, mut in_t, mut cur) = (false, false, String::new());
    loop {
        match r.read_event().map_err(|e| format!("sharedStrings.xml: {e}"))? {
            Event::Start(e) if e.name().as_ref() == b"si" => { in_si = true; cur.clear(); }
            Event::End(e) if e.name().as_ref() == b"si" => { in_si = false; shared.push(cur.clone()); }
            Event::Empty(e) if e.name().as_ref() == b"si" => shared.push(String::new()),
            Event::Start(e) if e.name().as_ref() == b"t" => in_t = in_si,
            Event::End(e) if e.name().as_ref() == b"t" => in_t = false,
            Event::Text(t) if in_t => cur.push_str(&t.xml10_content().map_err(|e| format!("sharedStrings.xml: {e}"))?),
            Event::GeneralRef(g) if in_t => {
                let name = String::from_utf8_lossy(g.as_ref()).to_string();
                cur.push_str(match name.as_str() { "amp" => "&", "lt" => "<", "gt" => ">", "quot" => "\"", "apos" => "'", _ => "" });
            }
            Event::Eof => break,
            _ => {}
        }
    }

    let sheet = read(&dir.join("xl/worksheets/sheet1.xml"))?;
    let mut r = Reader::from_str(&sheet);
    let mut rows = Vec::new();
    let mut row: Vec<(String, String)> = Vec::new();
    let (mut col, mut is_shared, mut in_v, mut val) = (String::new(), false, false, String::new());
    loop {
        match r.read_event().map_err(|e| format!("sheet1.xml: {e}"))? {
            Event::Start(e) if e.name().as_ref() == b"row" => row.clear(),
            Event::End(e) if e.name().as_ref() == b"row" => rows.push(std::mem::take(&mut row)),
            Event::Start(e) if e.name().as_ref() == b"c" => {
                col.clear(); is_shared = false; val.clear();
                for a in e.attributes().flatten() {
                    let v = String::from_utf8_lossy(&a.value).to_string();
                    match a.key.as_ref() {
                        b"r" => col = v.chars().take_while(|c| c.is_ascii_alphabetic()).collect(),
                        b"t" => is_shared = v == "s",
                        _ => {}
                    }
                }
            }
            Event::End(e) if e.name().as_ref() == b"c" => {
                let text = if is_shared {
                    let i: usize = val.trim().parse().map_err(|_| format!("sheet1.xml: bad shared index {val:?}"))?;
                    shared.get(i).cloned().ok_or_else(|| format!("sheet1.xml: shared index {i} out of range"))?
                } else { val.clone() };
                row.push((col.clone(), text));
            }
            Event::Start(e) if e.name().as_ref() == b"v" => in_v = true,
            Event::End(e) if e.name().as_ref() == b"v" => in_v = false,
            Event::Text(t) if in_v => val.push_str(&t.xml10_content().map_err(|e| format!("sheet1.xml: {e}"))?),
            Event::Eof => break,
            _ => {}
        }
    }
    Ok(rows)
}

fn squash(s: &str) -> String {
    s.split_whitespace().collect::<Vec<_>>().join(" ")
}

pub fn read_ciqual(dir: &Path) -> Result<Vec<CiqualFood>, String> {
    let rows = xlsx_rows(dir)?;
    let header = rows.first().ok_or("CIQUAL sheet is empty")?;
    let find = |pred: &dyn Fn(&str) -> bool| -> Result<String, String> {
        let hits: Vec<_> = header.iter().filter(|(_, t)| pred(&squash(t))).collect();
        match hits.as_slice() {
            [(c, _)] => Ok(c.clone()),
            _ => Err(format!("CIQUAL header: {} matching columns", hits.len())),
        }
    };
    let code_col = find(&|t| t == "alim_code")?;
    let name_col = find(&|t| t == "alim_nom_eng")?;
    let kcal_col = find(&|t| t.starts_with("Energy, Regulation EU No 1169") && t.contains("kcal"))?;
    let mut out = Vec::new();
    for (i, row) in rows.iter().enumerate().skip(1) {
        let get = |c: &str| row.iter().find(|(k, _)| k == c).map(|(_, v)| v.as_str()).unwrap_or("");
        let code: u32 = get(&code_col).trim().parse().map_err(|_| format!("CIQUAL row {}: code {:?}", i + 1, get(&code_col)))?;
        let kcal = parse_ciqual_value(get(&kcal_col)).map_err(|e| format!("CIQUAL row {} (code {code}): {e}", i + 1))?;
        out.push(CiqualFood { code, name: get(&name_col).to_string(), kcal });
    }
    Ok(out)
}

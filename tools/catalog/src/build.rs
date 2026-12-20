//! The catalog source (hand-written, `tools/catalog/source/`) and the build of `foods.json` from it and the data.
//!
//! Rules of architecture/tracking.md section 1 ("Yemek"):
//! - `kcalBasis`: `fdc:<id>` or `ciqual:<code>` (the source's kcal/100 g as is), or `recipe:<food key>` with
//!   `kcalPer100g = 100 · Σ(m_i · e_i / 100) / Σ m_i` over the recipe's items (`estimated: true`).
//! - `gramsBasis`: `fdc_portion:<id>/<label>` (the portion's gram weight / its amount), `container:<unit>`
//!   (`grams = V · g_cup / c`, `g_cup` the food's FDC cup portion per 1 cup, `c` the cup volume of the source's
//!   meta file; the cup portion used is written as `cupBasis`), or `estimate:<name>` (a named estimate).
//! - Ranges: container volume 1-1000 ml, unit grams 1-2000, kcal/100 g 0-900.
//! - Names are unique after folding (`fold`); an alias may be shared by several foods but must not fold
//!   to another food's name.
//! - Every FDC id and CIQUAL code carries the source's own description; a different description is an error,
//!   so an id that exists but names another food fails the build.
//! - Output: foods sorted by key, sources, units and categories in the meta file's order, kcal rounded to one
//!   decimal and grams to whole grams (half away from zero), two-space JSON, LF, trailing newline.

use crate::data::{CiqualValue, Data, FdcFood};
use crate::fold::fold;
use serde_json::{json, Map, Value};
use std::collections::BTreeMap;
use serde::Deserialize;
use std::fmt;
use std::fs;
use std::path::Path;

#[derive(Debug, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct Meta {
    pub version: u32,
    pub cup: Cup,
    pub sources: Vec<SourceInfo>,
    pub units: Vec<UnitDef>,
    pub categories: Vec<CategoryDef>,
}

/// The volume of FDC's "cup" household measure (ml) and why that value.
#[derive(Debug, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct Cup {
    pub ml: f64,
    pub basis: String,
    pub why: String,
}

#[derive(Debug, Deserialize, serde::Serialize)]
#[serde(deny_unknown_fields)]
pub struct SourceInfo {
    pub id: String,
    pub name: String,
    pub license: String,
    pub version: String,
    pub citation: String,
}

#[derive(Debug, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct UnitDef {
    pub key: String,
    pub name: String,
    /// "container" (with `ml`) or "piece".
    pub kind: String,
    pub ml: Option<f64>,
}

#[derive(Debug, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct CategoryDef {
    pub key: String,
    pub name: String,
}

#[derive(Debug, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct FoodFile {
    pub category: String,
    pub foods: Vec<FoodDef>,
}

#[derive(Debug, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct FoodDef {
    pub key: String,
    pub name: String,
    #[serde(default)]
    pub aliases: Vec<String>,
    pub kcal: KcalDef,
    pub units: Vec<UnitUse>,
    /// Why this source record or recipe (kept in the source file only).
    #[serde(default)]
    pub note: Option<String>,
}

/// Exactly one of: `fdc` + `desc`, `ciqual` + `desc`, or `recipe` + `basis`.
#[derive(Debug, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct KcalDef {
    pub fdc: Option<u64>,
    pub ciqual: Option<u32>,
    pub desc: Option<String>,
    pub recipe: Option<Vec<Ingredient>>,
    /// For a recipe: where its grams come from, or "tahmin: ..." (a named estimate).
    pub basis: Option<String>,
}

#[derive(Debug, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct Ingredient {
    pub fdc: Option<u64>,
    pub ciqual: Option<u32>,
    pub desc: String,
    pub g: f64,
}

/// Exactly one of `portion`, `container` or `estimate`.
#[derive(Debug, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct UnitUse {
    pub unit: String,
    #[serde(default)]
    pub default: bool,
    pub portion: Option<PortionRef>,
    pub container: Option<PortionRef>,
    pub estimate: Option<Estimate>,
}

/// An FDC portion named by its label (`data::portion_label`).
#[derive(Debug, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct PortionRef {
    pub fdc: u64,
    pub desc: String,
    pub portion: String,
}

#[derive(Debug, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct Estimate {
    pub name: String,
    pub grams: f64,
    pub why: String,
}

#[derive(Debug)]
pub struct CatalogSource {
    pub meta: Meta,
    /// (file name, content), in file name order.
    pub files: Vec<(String, FoodFile)>,
}

impl CatalogSource {
    /// Reads `<dir>/meta.json` and every `<dir>/foods/*.json`.
    pub fn load(dir: &Path) -> Result<CatalogSource, String> {
        let meta_path = dir.join("meta.json");
        let meta: Meta = serde_json::from_str(&fs::read_to_string(&meta_path).map_err(|e| format!("{}: {e}", meta_path.display()))?)
            .map_err(|e| format!("{}: {e}", meta_path.display()))?;
        let mut names: Vec<_> = fs::read_dir(dir.join("foods"))
            .map_err(|e| format!("{}/foods: {e}", dir.display()))?
            .filter_map(|e| e.ok().map(|e| e.file_name().to_string_lossy().to_string()))
            .filter(|n| n.ends_with(".json"))
            .collect();
        names.sort();
        let mut files = Vec::new();
        for n in names {
            let p = dir.join("foods").join(&n);
            let f: FoodFile = serde_json::from_str(&fs::read_to_string(&p).map_err(|e| format!("{}: {e}", p.display()))?)
                .map_err(|e| format!("{}: {e}", p.display()))?;
            files.push((n, f));
        }
        Ok(CatalogSource { meta, files })
    }
}

#[derive(Debug, Clone, PartialEq)]
pub struct BuildError {
    /// The food key ("" for the meta file).
    pub food: String,
    pub message: String,
}

impl fmt::Display for BuildError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        if self.food.is_empty() { write!(f, "{}", self.message) } else { write!(f, "{}: {}", self.food, self.message) }
    }
}

/// Builds the text of `foods.json`, or every problem found.
pub fn build(src: &CatalogSource, data: &Data) -> Result<String, Vec<BuildError>> {
    let mut errors = Vec::new();
    let mut err = |food: &str, message: String| errors.push(BuildError { food: food.to_string(), message });
    let meta = &src.meta;

    if !(meta.cup.ml > 0.0 && meta.cup.ml <= 1000.0) || meta.cup.basis.is_empty() || meta.cup.why.is_empty() {
        err("", format!("cup: ml {} must be in 0-1000 with a basis and a why", meta.cup.ml));
    }
    let mut units: BTreeMap<&str, &UnitDef> = BTreeMap::new();
    let mut units_out = Map::new();
    for u in &meta.units {
        if !key_ok(&u.key) { err("", format!("unit key {:?} must match [a-z0-9_]+", u.key)); }
        if units.insert(&u.key, u).is_some() { err("", format!("unit {} repeated", u.key)); }
        let mut o = Map::new();
        o.insert("name".into(), json!(u.name));
        o.insert("kind".into(), json!(u.kind));
        match (u.kind.as_str(), u.ml) {
            ("container", Some(ml)) if (1.0..=1000.0).contains(&ml) => { o.insert("ml".into(), json!(ml)); }
            ("container", ml) => err("", format!("unit {}: container volume {ml:?} must be 1-1000 ml", u.key)),
            ("piece", None) => {}
            (k, _) => err("", format!("unit {}: kind {k:?} with ml {:?}", u.key, u.ml)),
        }
        units_out.insert(u.key.clone(), Value::Object(o));
    }
    let mut categories = BTreeMap::new();
    let mut categories_out = Vec::new();
    for (i, c) in meta.categories.iter().enumerate() {
        if !key_ok(&c.key) { err("", format!("category key {:?} must match [a-z0-9_]+", c.key)); }
        if categories.insert(c.key.as_str(), ()).is_some() { err("", format!("category {} repeated", c.key)); }
        categories_out.push(json!({"key": c.key, "name": c.name, "order": i + 1}));
    }

    let mut foods: BTreeMap<String, Value> = BTreeMap::new();
    let mut folded: BTreeMap<String, (String, String)> = BTreeMap::new();
    let mut aliases: Vec<(String, String)> = Vec::new();
    for (file_name, file) in &src.files {
        if !categories.contains_key(file.category.as_str()) {
            err("", format!("{file_name}: unknown category {}", file.category));
        }
        for f in &file.foods {
            let k = f.key.as_str();
            if !key_ok(k) { err(k, "key must match [a-z0-9_]+".into()); }
            if foods.contains_key(k) { err(k, format!("key {k} repeated")); }
            if f.name.trim().is_empty() { err(k, "empty name".into()); }
            let fname = fold(&f.name);
            match folded.get(&fname) {
                Some((prev, _)) => err(k, format!("name {:?} folds like {:?} ({fname})", f.name, prev)),
                None => { folded.insert(fname, (f.name.clone(), f.key.clone())); }
            }
            if f.aliases.iter().any(|a| a.trim().is_empty()) { err(k, "empty alias".into()); }
            aliases.extend(f.aliases.iter().map(|a| (f.key.clone(), a.clone())));

            let kcal = match food_kcal(f, data) {
                Ok(v) => Some(v),
                Err(es) => { for e in es { err(k, e); } None }
            };
            if let Some((kc, _, _)) = &kcal {
                if !(0.0..=900.0).contains(kc) { err(k, format!("kcal/100 g {kc} outside 0-900")); }
            }

            let mut units_food = Vec::new();
            let defaults = f.units.iter().filter(|u| u.default).count();
            if defaults != 1 { err(k, format!("{defaults} default units")); }
            if f.units.is_empty() { err(k, "no units".into()); }
            for u in &f.units {
                match unit_grams(u, &units, meta.cup.ml, data) {
                    Ok((g, basis, cup)) => {
                        if !(1.0..=2000.0).contains(&g) { err(k, format!("unit {}: grams {g} outside 1-2000", u.unit)); }
                        let mut o = Map::new();
                        o.insert("unit".into(), json!(u.unit));
                        o.insert("grams".into(), json!(g.round() as u32));
                        o.insert("gramsBasis".into(), json!(basis));
                        if let Some(c) = cup { o.insert("cupBasis".into(), json!(c)); }
                        o.insert("default".into(), json!(u.default));
                        units_food.push(Value::Object(o));
                    }
                    Err(e) => err(k, e),
                }
            }

            if let Some((kc, basis, estimated)) = kcal {
                let mut o = Map::new();
                o.insert("key".into(), json!(f.key));
                o.insert("name".into(), json!(f.name));
                o.insert("aliases".into(), json!(f.aliases));
                o.insert("category".into(), json!(file.category));
                o.insert("kcalPer100g".into(), json!(round1(kc)));
                o.insert("kcalBasis".into(), json!(basis));
                o.insert("estimated".into(), json!(estimated));
                o.insert("units".into(), Value::Array(units_food));
                foods.insert(f.key.clone(), Value::Object(o));
            }
        }
    }
    // an alias may be shared by several foods (a search shows them all) but must not be another food's name
    for (key, alias) in &aliases {
        if let Some((_, other)) = folded.get(&fold(alias)) {
            if other != key {
                err(key, format!("alias {alias:?} is the name of {other}"));
            }
        }
    }
    if !errors.is_empty() {
        return Err(errors);
    }
    let out = json!({
        "version": meta.version,
        "sources": meta.sources,
        "units": Value::Object(units_out),
        "categories": categories_out,
        "foods": foods.into_values().collect::<Vec<_>>(),
    });
    let mut text = serde_json::to_string_pretty(&out).expect("serializable");
    text.push('\n');
    Ok(text)
}

fn key_ok(k: &str) -> bool {
    !k.is_empty() && k.chars().all(|c| c.is_ascii_lowercase() || c.is_ascii_digit() || c == '_')
}

/// One decimal, half away from zero.
fn round1(x: f64) -> f64 {
    (x * 10.0).round() / 10.0
}

fn fdc_food<'a>(data: &'a Data, id: u64, desc: &str) -> Result<&'a FdcFood, String> {
    let f = data.fdc.get(&id).ok_or_else(|| format!("fdc:{id} is not in the data"))?;
    if f.description != desc {
        return Err(format!("fdc:{id} is {:?}, not {:?}", f.description, desc));
    }
    Ok(f)
}

fn fdc_kcal(data: &Data, id: u64, desc: &str) -> Result<f64, String> {
    fdc_food(data, id, desc)?.kcal.map(|(k, _)| k).ok_or_else(|| format!("fdc:{id} has no energy value"))
}

fn ciqual_kcal(data: &Data, code: u32, desc: &str) -> Result<f64, String> {
    let c = data.ciqual.get(&code).ok_or_else(|| format!("ciqual:{code} is not in the data"))?;
    if c.name != desc {
        return Err(format!("ciqual:{code} is {:?}, not {:?}", c.name, desc));
    }
    match c.kcal {
        CiqualValue::Number(v) => Ok(v),
        ref other => Err(format!("ciqual:{code} energy is {other:?}")),
    }
}

/// (kcal/100 g, kcalBasis, estimated)
fn food_kcal(f: &FoodDef, data: &Data) -> Result<(f64, String, bool), Vec<String>> {
    let k = &f.kcal;
    let forms = [k.fdc.is_some(), k.ciqual.is_some(), k.recipe.is_some()].iter().filter(|x| **x).count();
    if forms != 1 {
        return Err(vec!["kcal needs exactly one of fdc, ciqual, recipe".into()]);
    }
    if let Some(items) = &k.recipe {
        let mut es = Vec::new();
        if k.basis.as_deref().map(str::trim).unwrap_or("").is_empty() { es.push("a recipe needs a basis".into()); }
        if k.desc.is_some() { es.push("a recipe has no desc".into()); }
        if items.is_empty() { es.push("an empty recipe".into()); }
        let (mut sum_m, mut sum_me) = (0.0, 0.0);
        for it in items {
            if !(it.g > 0.0) { es.push(format!("recipe item {:?}: grams {} must be > 0", it.desc, it.g)); }
            let e = match (it.fdc, it.ciqual) {
                (Some(id), None) => fdc_kcal(data, id, &it.desc),
                (None, Some(c)) => ciqual_kcal(data, c, &it.desc),
                _ => Err(format!("recipe item {:?} needs exactly one of fdc, ciqual", it.desc)),
            };
            match e {
                Ok(e) => { sum_m += it.g; sum_me += it.g * e / 100.0; }
                Err(e) => es.push(e),
            }
        }
        if !es.is_empty() { return Err(es); }
        return Ok((100.0 * sum_me / sum_m, format!("recipe:{}", f.key), true));
    }
    let desc = match &k.desc { Some(d) => d, None => return Err(vec!["kcal needs desc".into()]) };
    if k.basis.is_some() { return Err(vec!["basis is for recipes".into()]); }
    if let Some(id) = k.fdc {
        return fdc_kcal(data, id, desc).map(|v| (v, format!("fdc:{id}"), false)).map_err(|e| vec![e]);
    }
    let c = k.ciqual.unwrap();
    ciqual_kcal(data, c, desc).map(|v| (v, format!("ciqual:{c}"), false)).map_err(|e| vec![e])
}

/// Grams per 1 of the labelled portion.
fn portion_grams(food: &FdcFood, label: &str) -> Result<f64, String> {
    let hits: Vec<_> = food.portions.iter().filter(|p| p.label == label).collect();
    let p = match hits.as_slice() {
        [] => return Err(format!("fdc:{} has no portion labelled {label:?}", food.id)),
        [p] => *p,
        _ => return Err(format!("fdc:{} has {} portions labelled {label:?}", food.id, hits.len())),
    };
    if !(p.gram_weight > 0.0) {
        return Err(format!("fdc:{} portion {label:?} has gram weight 0", food.id));
    }
    if !(p.amount > 0.0) {
        return Err(format!("fdc:{} portion {label:?} has amount {}", food.id, p.amount));
    }
    Ok(p.gram_weight / p.amount)
}

/// (grams, gramsBasis, cupBasis)
fn unit_grams(u: &UnitUse, units: &BTreeMap<&str, &UnitDef>, cup_ml: f64, data: &Data) -> Result<(f64, String, Option<String>), String> {
    let def = units.get(u.unit.as_str()).ok_or_else(|| format!("unknown unit {}", u.unit))?;
    let forms = [u.portion.is_some(), u.container.is_some(), u.estimate.is_some()].iter().filter(|x| **x).count();
    if forms != 1 {
        return Err(format!("unit {} needs exactly one of portion, container, estimate", u.unit));
    }
    if let Some(p) = &u.portion {
        if def.kind == "container" { return Err(format!("{} is a container: use the container rule", u.unit)); }
        let g = portion_grams(fdc_food(data, p.fdc, &p.desc)?, &p.portion)?;
        return Ok((g, format!("fdc_portion:{}/{}", p.fdc, p.portion), None));
    }
    if let Some(c) = &u.container {
        if def.kind != "container" { return Err(format!("{} is not a container", u.unit)); }
        let cup = portion_grams(fdc_food(data, c.fdc, &c.desc)?, &c.portion)?;
        let ml = def.ml.unwrap_or(0.0);
        return Ok((ml * cup / cup_ml, format!("container:{}", u.unit), Some(format!("fdc:{}/{}", c.fdc, c.portion))));
    }
    let e = u.estimate.as_ref().unwrap();
    if e.name.trim().is_empty() || e.why.trim().is_empty() {
        return Err(format!("unit {}: an estimate needs a name and a why", u.unit));
    }
    Ok((e.grams, format!("estimate:{}", e.name), None))
}

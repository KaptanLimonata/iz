//! iz-catalog build <source dir> <data dir> <out file>
//! iz-catalog lookup <data dir> <word>...
//!
//! <data dir> holds the unzipped downloads: the three FDC JSON files and `ciqual_xlsx/` (the unzipped CIQUAL
//! Excel file). See tools/catalog/README.md.

use iz_catalog::{build, CatalogSource, Data};
use std::path::{Path, PathBuf};
use std::process::ExitCode;

const FOUNDATION: &str = "FoodData_Central_foundation_food_json_2026-10-29.json";
const SR: &str = "FoodData_Central_sr_legacy_food_json_2018-04.json";
const SURVEY: &str = "surveyDownload.json";
const CIQUAL_DIR: &str = "ciqual_xlsx";

fn load(dir: &Path) -> Result<Data, String> {
    Data::load(&dir.join(FOUNDATION), &dir.join(SR), &dir.join(SURVEY), &dir.join(CIQUAL_DIR))
}

fn main() -> ExitCode {
    let args: Vec<String> = std::env::args().collect();
    match args.get(1).map(String::as_str) {
        Some("build") if args.len() == 5 => {
            let src = match CatalogSource::load(Path::new(&args[2])) { Ok(s) => s, Err(e) => { eprintln!("{e}"); return ExitCode::FAILURE; } };
            let data = match load(Path::new(&args[3])) { Ok(d) => d, Err(e) => { eprintln!("{e}"); return ExitCode::FAILURE; } };
            match build(&src, &data) {
                Ok(text) => {
                    if let Err(e) = std::fs::write(PathBuf::from(&args[4]), text) { eprintln!("{}: {e}", args[4]); return ExitCode::FAILURE; }
                    ExitCode::SUCCESS
                }
                Err(errors) => {
                    for e in &errors { eprintln!("{e}"); }
                    eprintln!("{} problem(s); nothing written", errors.len());
                    ExitCode::FAILURE
                }
            }
        }
        Some("lookup") if args.len() >= 4 => {
            let data = match load(Path::new(&args[2])) { Ok(d) => d, Err(e) => { eprintln!("{e}"); return ExitCode::FAILURE; } };
            let words: Vec<String> = args[3..].iter().map(|w| w.to_lowercase()).collect();
            let hit = |s: &str| { let l = s.to_lowercase(); words.iter().all(|w| l.contains(w.as_str())) };
            for f in data.fdc.values().filter(|f| hit(&f.description)) {
                let kcal = f.kcal.map(|(k, n)| format!("{k} kcal ({n})")).unwrap_or_else(|| "no kcal".into());
                let portions: Vec<String> = f.portions.iter().map(|p| format!("{:?} x{} = {} g", p.label, p.amount, p.gram_weight)).collect();
                println!("fdc:{} [{}] {:?} | {} | {}", f.id, f.dataset, f.description, kcal, portions.join("; "));
            }
            for c in data.ciqual.values().filter(|c| hit(&c.name)) {
                println!("ciqual:{} {:?} | {:?}", c.code, c.name, c.kcal);
            }
            ExitCode::SUCCESS
        }
        _ => {
            eprintln!("usage: iz-catalog build <source dir> <data dir> <out file> | iz-catalog lookup <data dir> <word>...");
            ExitCode::FAILURE
        }
    }
}

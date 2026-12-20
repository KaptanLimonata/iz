//! districts ADMIN2_GEOJSON TRACKING_JSON OUT_BIN
//!
//! Reads COD-AB Türkiye's admin-2 GeoJSON (only as data, given by argument), simplifies every district with
//! tracking.json's `location.simplifyMeters`, writes districts.bin and prints a summary: districts, provinces, points
//! before and after, the largest district area difference and the districts over 2 %, the file size and its FNV-1a
//! digest (two runs must print the same digest).

use std::{env, fs, process::ExitCode};

fn fnv1a(bytes: &[u8]) -> u64 {
    let mut h: u64 = 0xcbf29ce484222325;
    for b in bytes {
        h ^= *b as u64;
        h = h.wrapping_mul(0x100000001b3);
    }
    h
}

fn main() -> ExitCode {
    let args: Vec<String> = env::args().collect();
    if args.len() != 4 {
        eprintln!("usage: districts ADMIN2_GEOJSON TRACKING_JSON OUT_BIN");
        return ExitCode::from(2);
    }
    let run = || -> Result<(), String> {
        let geo = fs::read_to_string(&args[1]).map_err(|e| format!("{}: {e}", args[1]))?;
        let tolerance = districts::simplify_meters(&fs::read_to_string(&args[2]).map_err(|e| format!("{}: {e}", args[2]))?)?;
        let (ds, valid_from) = districts::read_geojson(&geo)?;
        let polys: Vec<_> = ds.iter().map(|d| districts::simplify(d, tolerance as f64)).collect();
        let points = |p: &Vec<Vec<districts::Ring>>| p.iter().flatten().map(|r| r.len()).sum::<usize>();
        let before: usize = ds.iter().map(|d| points(&d.polygons)).sum();
        let after: usize = polys.iter().map(points).sum();
        let mut worst = (0.0f64, String::new());
        let mut over = Vec::new();
        for (d, p) in ds.iter().zip(&polys) {
            let a = districts::area_m2(&d.polygons);
            let b = districts::area_m2(p);
            let rel = ((b - a) / a).abs();
            if rel > worst.0 {
                worst = (rel, d.district_code.clone());
            }
            if rel > 0.02 {
                over.push(format!("{} {:.2}%", d.district_code, rel * 100.0));
            }
        }
        let bytes = districts::encode(&ds, &polys, &valid_from, tolerance);
        fs::write(&args[3], &bytes).map_err(|e| format!("{}: {e}", args[3]))?;
        let provinces: std::collections::BTreeSet<_> = ds.iter().map(|d| &d.province_code).collect();
        println!("districts {} provinces {} valid_from {}", ds.len(), provinces.len(), valid_from);
        println!("simplifyMeters {} points {} -> {}", tolerance, before, after);
        println!("largest area difference {:.3}% ({}); over 2%: {}", worst.0 * 100.0, worst.1, if over.is_empty() { "none".to_string() } else { over.join(", ") });
        println!("size {} bytes, fnv1a {:016x}", bytes.len(), fnv1a(&bytes));
        Ok(())
    };
    match run() {
        Ok(()) => ExitCode::SUCCESS,
        Err(e) => {
            eprintln!("{e}");
            ExitCode::FAILURE
        }
    }
}

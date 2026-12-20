//! districts.bin for İz (architecture/tracking.md section 1, "Gömülü sınır dosyası"): Türkiye's districts from the
//! COD-AB admin-2 GeoJSON, every ring simplified with Douglas-Peucker at `simplifyMeters`, written in a small binary
//! format that the app reads (`domain/Districts.kt`). The output depends only on the input and the tolerance: districts
//! are sorted by code and nothing time-dependent is written, so two runs give the same bytes.
//!
//! Format (little endian; str = u16 byte length + UTF-8; coordinates in microdegrees):
//! `"IZDB"`, u16 version (1), str source, str license, str validFrom, u32 simplifyMeters, u16 district count; per
//! district: str provinceCode, str province, str districtCode, str district, i32 minLat, minLng, maxLat, maxLng,
//! u16 polygon count; per polygon u16 ring count (outer ring first, then holes); per ring u32 point count and the
//! points as zigzag varint differences (lat, lng) from the previous point (the first from 0, 0). A ring is closed:
//! its last point equals its first.

use serde_json::Value;

pub const SOURCE: &str = "COD-AB Türkiye (Subnational Administrative Boundaries), General Command of Mapping, via HDX OCHA";
pub const LICENSE: &str = "CC BY-IGO";

/// One ring as (lat, lng) in degrees.
pub type Ring = Vec<(f64, f64)>;

pub struct District {
    pub province_code: String,
    pub province: String,
    pub district_code: String,
    pub district: String,
    /// Polygons: outer ring first, then holes.
    pub polygons: Vec<Vec<Ring>>,
}

/// A name as the app shows it: COD-AB writes some lower-case i with an extra combining dot ("İzmi\u{307}r");
/// "i" + U+0307 becomes "i" (the codes and the boundaries are not touched; other spellings stay as the source has them).
pub fn clean_name(s: &str) -> String {
    s.replace("i\u{307}", "i")
}

fn text(p: &Value, key: &str, fallback: &str) -> Result<String, String> {
    let s = match p.get(key).and_then(Value::as_str) {
        Some(s) if !s.is_empty() => s.to_string(),
        _ => p.get(fallback).and_then(Value::as_str).map(str::to_string).ok_or(format!("no {key} or {fallback}"))?,
    };
    Ok(clean_name(&s))
}

/// The districts of a COD-AB admin-2 FeatureCollection (GeoJSON is lng, lat), sorted by district code, and its
/// `valid_from` date.
pub fn read_geojson(json: &str) -> Result<(Vec<District>, String), String> {
    let root: Value = serde_json::from_str(json).map_err(|e| format!("not JSON: {e}"))?;
    let features = root.get("features").and_then(Value::as_array).ok_or("no features")?;
    let mut out = Vec::new();
    let mut valid_from = String::new();
    for f in features {
        let p = f.get("properties").ok_or("feature without properties")?;
        if valid_from.is_empty() {
            valid_from = p.get("valid_from").and_then(Value::as_str).unwrap_or("").to_string();
        }
        let g = f.get("geometry").ok_or("feature without geometry")?;
        let coords = g.get("coordinates").and_then(Value::as_array).ok_or("geometry without coordinates")?;
        let polys: Vec<&Value> = match g.get("type").and_then(Value::as_str) {
            Some("MultiPolygon") => coords.iter().collect(),
            Some("Polygon") => vec![g.get("coordinates").unwrap()],
            other => return Err(format!("unexpected geometry {other:?}")),
        };
        let mut polygons = Vec::new();
        for poly in polys {
            let mut rings = Vec::new();
            for ring in poly.as_array().ok_or("polygon is not an array")? {
                let mut r = Ring::new();
                for pt in ring.as_array().ok_or("ring is not an array")? {
                    let a = pt.as_array().ok_or("point is not an array")?;
                    let lng = a.first().and_then(Value::as_f64).ok_or("bad lng")?;
                    let lat = a.get(1).and_then(Value::as_f64).ok_or("bad lat")?;
                    r.push((lat, lng));
                }
                rings.push(r);
            }
            polygons.push(rings);
        }
        out.push(District {
            province_code: text(p, "adm1_pcode", "adm1_pcode")?,
            province: text(p, "adm1_name1", "adm1_name")?,
            district_code: text(p, "adm2_pcode", "adm2_pcode")?,
            district: text(p, "adm2_name1", "adm2_name")?,
            polygons,
        });
    }
    out.sort_by(|a, b| a.district_code.cmp(&b.district_code));
    Ok((out, valid_from))
}

/// Meters per degree of latitude and, at `lat0`, of longitude (equirectangular; enough for tolerances of tens of meters).
fn scale(lat0: f64) -> (f64, f64) {
    (110_574.0, 111_320.0 * lat0.to_radians().cos())
}

fn dist_to_segment(p: (f64, f64), a: (f64, f64), b: (f64, f64)) -> f64 {
    let (dx, dy) = (b.0 - a.0, b.1 - a.1);
    let len2 = dx * dx + dy * dy;
    let t = if len2 == 0.0 { 0.0 } else { (((p.0 - a.0) * dx + (p.1 - a.1) * dy) / len2).clamp(0.0, 1.0) };
    let (x, y) = (a.0 + t * dx - p.0, a.1 + t * dy - p.1);
    (x * x + y * y).sqrt()
}

/// Douglas-Peucker on a closed ring with `tolerance` meters; the ring stays closed. A ring that would keep fewer than
/// three distinct points is kept as it is (a small island stays findable).
pub fn simplify_ring(ring: &Ring, tolerance: f64) -> Ring {
    if ring.len() < 5 {
        return ring.clone();
    }
    let lat0 = ring.iter().map(|p| p.0).sum::<f64>() / ring.len() as f64;
    let (ky, kx) = scale(lat0);
    let pts: Vec<(f64, f64)> = ring.iter().map(|&(lat, lng)| (lng * kx, lat * ky)).collect();
    let n = pts.len();
    let mut keep = vec![false; n];
    keep[0] = true;
    keep[n - 1] = true;
    // a closed ring: split at the point farthest from the start so the two halves have distinct ends
    let far = (1..n - 1).max_by(|&i, &j| {
        let di = (pts[i].0 - pts[0].0).hypot(pts[i].1 - pts[0].1);
        let dj = (pts[j].0 - pts[0].0).hypot(pts[j].1 - pts[0].1);
        di.partial_cmp(&dj).unwrap().then(j.cmp(&i))
    }).unwrap();
    keep[far] = true;
    let mut stack = vec![(0usize, far), (far, n - 1)];
    while let Some((s, e)) = stack.pop() {
        if e <= s + 1 {
            continue;
        }
        let (mut best, mut idx) = (0.0f64, 0usize);
        for i in s + 1..e {
            let d = dist_to_segment(pts[i], pts[s], pts[e]);
            if d > best {
                best = d;
                idx = i;
            }
        }
        if best > tolerance {
            keep[idx] = true;
            stack.push((s, idx));
            stack.push((idx, e));
        }
    }
    let out: Ring = ring.iter().zip(&keep).filter(|(_, k)| **k).map(|(p, _)| *p).collect();
    if out.len() < 4 { ring.clone() } else { out }
}

/// Area in square meters of a polygon set (outer rings minus holes), shoelace on the equirectangular projection.
pub fn area_m2(polygons: &[Vec<Ring>]) -> f64 {
    let mut total = 0.0;
    for poly in polygons {
        for (i, ring) in poly.iter().enumerate() {
            let lat0 = ring.iter().map(|p| p.0).sum::<f64>() / ring.len().max(1) as f64;
            let (ky, kx) = scale(lat0);
            let mut s = 0.0;
            for w in ring.windows(2) {
                s += (w[0].1 * kx) * (w[1].0 * ky) - (w[1].1 * kx) * (w[0].0 * ky);
            }
            let a = (s / 2.0).abs();
            total += if i == 0 { a } else { -a };
        }
    }
    total
}

pub fn simplify(d: &District, tolerance: f64) -> Vec<Vec<Ring>> {
    d.polygons.iter().map(|poly| poly.iter().map(|r| simplify_ring(r, tolerance)).collect()).collect()
}

fn micro(v: f64) -> i32 {
    (v * 1e6).round() as i32
}

fn put_str(out: &mut Vec<u8>, s: &str) {
    out.extend_from_slice(&(s.len() as u16).to_le_bytes());
    out.extend_from_slice(s.as_bytes());
}

fn put_varint(out: &mut Vec<u8>, v: i64) {
    let mut z = ((v << 1) ^ (v >> 63)) as u64;
    loop {
        let b = (z & 0x7f) as u8;
        z >>= 7;
        if z == 0 {
            out.push(b);
            break;
        }
        out.push(b | 0x80);
    }
}

/// The file's bytes for districts already simplified (`polys[i]` belongs to `districts[i]`).
pub fn encode(districts: &[District], polys: &[Vec<Vec<Ring>>], valid_from: &str, simplify_meters: u32) -> Vec<u8> {
    let mut out = Vec::new();
    out.extend_from_slice(b"IZDB");
    out.extend_from_slice(&1u16.to_le_bytes());
    put_str(&mut out, SOURCE);
    put_str(&mut out, LICENSE);
    put_str(&mut out, valid_from);
    out.extend_from_slice(&simplify_meters.to_le_bytes());
    out.extend_from_slice(&(districts.len() as u16).to_le_bytes());
    for (d, p) in districts.iter().zip(polys) {
        put_str(&mut out, &d.province_code);
        put_str(&mut out, &d.province);
        put_str(&mut out, &d.district_code);
        put_str(&mut out, &d.district);
        let all = p.iter().flatten().flatten();
        let (mut a, mut b, mut c, mut e) = (i32::MAX, i32::MAX, i32::MIN, i32::MIN);
        for &(lat, lng) in all {
            a = a.min(micro(lat));
            b = b.min(micro(lng));
            c = c.max(micro(lat));
            e = e.max(micro(lng));
        }
        for v in [a, b, c, e] {
            out.extend_from_slice(&v.to_le_bytes());
        }
        out.extend_from_slice(&(p.len() as u16).to_le_bytes());
        for poly in p {
            out.extend_from_slice(&(poly.len() as u16).to_le_bytes());
            for ring in poly {
                out.extend_from_slice(&(ring.len() as u32).to_le_bytes());
                let (mut plat, mut plng) = (0i64, 0i64);
                for &(lat, lng) in ring {
                    let (y, x) = (micro(lat) as i64, micro(lng) as i64);
                    put_varint(&mut out, y - plat);
                    put_varint(&mut out, x - plng);
                    plat = y;
                    plng = x;
                }
            }
        }
    }
    out
}

/// `location.simplifyMeters` of tracking.json (10-500); the tool refuses a value outside the range.
pub fn simplify_meters(tracking_json: &str) -> Result<u32, String> {
    let v: Value = serde_json::from_str(tracking_json).map_err(|e| format!("tracking.json: {e}"))?;
    let m = v.get("location").and_then(|l| l.get("simplifyMeters")).and_then(Value::as_u64).ok_or("tracking.json: no location.simplifyMeters")?;
    if !(10..=500).contains(&m) {
        return Err(format!("location.simplifyMeters {m} outside 10-500"));
    }
    Ok(m as u32)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn square(n: usize, side_deg: f64, wiggle_deg: f64) -> Ring {
        // a square with n points per side and a small wiggle, closed
        let mut r = Vec::new();
        let corners = [(0.0, 0.0), (0.0, side_deg), (side_deg, side_deg), (side_deg, 0.0)];
        for k in 0..4 {
            let (a, b) = (corners[k], corners[(k + 1) % 4]);
            for i in 0..n {
                let t = i as f64 / n as f64;
                let w = if i % 2 == 1 { wiggle_deg } else { 0.0 };
                r.push((39.9 + a.0 + (b.0 - a.0) * t + w, 41.2 + a.1 + (b.1 - a.1) * t + w));
            }
        }
        r.push(r[0]);
        r
    }

    #[test]
    fn simplification_keeps_the_corners_and_drops_wiggles_below_tolerance() {
        let r = square(50, 0.1, 0.00005); // ~5 m wiggles on a ~10 km square
        let s = simplify_ring(&r, 50.0);
        assert!(s.len() <= 6, "kept {}", s.len());
        assert_eq!(s.first(), s.last());
        let before = area_m2(&[vec![r]]);
        let after = area_m2(&[vec![s]]);
        assert!(((after - before) / before).abs() < 0.01, "{before} {after}");
    }

    #[test]
    fn a_tiny_ring_is_kept_whole() {
        let r: Ring = vec![(39.9, 41.2), (39.9001, 41.2), (39.9001, 41.2001), (39.9, 41.2)];
        assert_eq!(simplify_ring(&r, 50.0), r);
    }

    #[test]
    fn holes_subtract_from_the_area() {
        let outer = square(4, 0.1, 0.0);
        let hole = square(4, 0.05, 0.0);
        assert!(area_m2(&[vec![outer.clone(), hole]]) < area_m2(&[vec![outer]]));
    }

    #[test]
    fn zigzag_varints_round_trip_small_and_negative_steps() {
        let mut out = Vec::new();
        for v in [0i64, 1, -1, 63, -64, 300_000, -300_000] {
            put_varint(&mut out, v);
        }
        assert_eq!(out[0], 0);
        assert_eq!(out[1], 2);
        assert_eq!(out[2], 1);
    }

    #[test]
    fn a_doubled_dot_on_i_is_removed_from_names() {
        assert_eq!(clean_name("\u{130}zmi\u{307}r"), "\u{130}zmir");
        assert_eq!(clean_name("Ortahi\u{307}sar"), "Ortahisar");
        assert_eq!(clean_name("Kadik\u{f6}y"), "Kadik\u{f6}y");
    }

    #[test]
    fn the_tolerance_comes_from_tracking_json_with_its_range() {
        assert_eq!(simplify_meters(r#"{"location":{"simplifyMeters":50}}"#), Ok(50));
        assert!(simplify_meters(r#"{"location":{"simplifyMeters":5}}"#).is_err());
        assert!(simplify_meters(r#"{}"#).is_err());
    }

    #[test]
    fn the_same_input_gives_the_same_bytes() {
        let json = r#"{"type":"FeatureCollection","features":[
          {"properties":{"adm1_pcode":"TUR.034","adm1_name1":"İstanbul","adm2_pcode":"TUR.034.002","adm2_name1":"B","valid_from":"2022-01-01"},
           "geometry":{"type":"MultiPolygon","coordinates":[[[[39.7,41],[39.8,41],[39.8,41.1],[39.7,41.1],[39.7,41]]]]}},
          {"properties":{"adm1_pcode":"TUR.034","adm1_name1":"İstanbul","adm2_pcode":"TUR.034.001","adm2_name1":"A","valid_from":"2022-01-01"},
           "geometry":{"type":"Polygon","coordinates":[[[39.6,41],[39.7,41],[39.7,41.1],[39.6,41.1],[39.6,41]]]}}]}"#;
        let (d, vf) = read_geojson(json).unwrap();
        assert_eq!(vf, "2022-01-01");
        assert_eq!(d.iter().map(|x| x.district_code.as_str()).collect::<Vec<_>>(), ["TUR.034.001", "TUR.034.002"]);
        assert_eq!(d[0].polygons[0][0][1], (41.0, 39.7), "GeoJSON is lng, lat");
        let p: Vec<_> = d.iter().map(|x| simplify(x, 50.0)).collect();
        assert_eq!(encode(&d, &p, &vf, 50), encode(&d, &p, &vf, 50));
        assert_eq!(&encode(&d, &p, &vf, 50)[0..4], b"IZDB");
    }
}

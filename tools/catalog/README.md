# iz-catalog

Builds İz's food catalog `foods.json` (architecture/tracking.md section 1, "Yemek") from the hand-written
catalog source (`source/`) and the downloaded FDC and CIQUAL data. The same input gives byte-identical output.

- `source/meta.json`: catalog version, the cup volume rule, the two sources (licence, version, citation),
  units (container volumes in ml are the named estimates of tracking.md) and categories.
- `source/foods/<category>.json`: the foods of one category. Every FDC id and CIQUAL code carries the source's
  own description; the build fails when it differs, so an id that names another food is caught.
- `src/`: the generator (Rust, std + serde, serde_json, quick-xml; builds offline from the local cargo cache).
- `tests/catalog.rs`: the rules (unit conversion, recipe kcal, missing and mismatched ids, energy precedence,
  CIQUAL markers, ranges, folding, byte-identical output).

## Data

The approved downloads live outside git in `local/developer/catalog/downloads/`
with their sha256 in `local/developer/catalog/downloads.sha256`. The generator reads them unzipped:

```
cd local/developer/catalog
mkdir -p data/ciqual_xlsx
(cd data && for z in ../downloads/FoodData_Central_*.zip; do unzip -o -q "$z"; done)
(cd data/ciqual_xlsx && unzip -o -q ../../downloads/Table_Ciqual_2025_ENG_2025_11_03.xlsx)
```

## Commands

```
cd tools/catalog
CARGO_TARGET_DIR=../../local/developer/catalog/target cargo test --offline --release
CARGO_TARGET_DIR=../../local/developer/catalog/target cargo build --offline --release
cd ../../local/developer/catalog
target/release/iz-catalog.exe build ../../../tools/catalog/source data foods.json
target/release/iz-catalog.exe lookup data lentil soup     # search FDC descriptions and CIQUAL names
```

`build` prints every problem and writes nothing when there is one.

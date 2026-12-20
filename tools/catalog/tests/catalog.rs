use iz_catalog::build::{CatalogSource, FoodFile, Meta};
use iz_catalog::data::{self, RawFood, RawPortion};
use iz_catalog::fold::fold;
use iz_catalog::{build, CiqualFood, CiqualValue, Data, FdcFood, Portion};

fn meta() -> Meta {
    serde_json::from_str(
        r#"{
        "version": 3,
        "cup": {"ml": 240, "basis": "estimate:test_cup", "why": "test"},
        "sources": [{"id": "fdc", "name": "FDC", "license": "CC0", "version": "t", "citation": "c"}],
        "units": [
            {"key": "tabak", "name": "Tabak", "kind": "container", "ml": 300},
            {"key": "adet", "name": "Adet", "kind": "piece"},
            {"key": "dilim", "name": "Dilim", "kind": "piece"}
        ],
        "categories": [{"key": "a", "name": "A"}, {"key": "b", "name": "B"}]
    }"#,
    )
    .unwrap()
}

fn file(category: &str, foods: &str) -> FoodFile {
    serde_json::from_str(&format!(r#"{{"category": "{category}", "foods": {foods}}}"#)).unwrap()
}

fn src(foods: &str) -> CatalogSource {
    CatalogSource { meta: meta(), files: vec![("a.json".into(), file("a", foods))] }
}

fn data() -> Data {
    let mut d = Data::default();
    let p = |label: &str, amount: f64, g: f64| Portion { label: label.into(), amount, gram_weight: g };
    d.fdc.insert(1, FdcFood { id: 1, dataset: "sr_legacy", description: "Pasta, cooked".into(), kcal: Some((158.0, "208")),
        portions: vec![p("cup", 1.0, 140.0), p("oz", 1.0, 28.35)] });
    d.fdc.insert(2, FdcFood { id: 2, dataset: "foundation", description: "Hummus".into(), kcal: Some((243.0, "958")),
        portions: vec![p("tablespoon", 2.0, 33.9), p("slice", 1.0, 0.0), p("piece", 1.0, 10.0), p("piece", 1.0, 12.0)] });
    d.fdc.insert(3, FdcFood { id: 3, dataset: "foundation", description: "No energy".into(), kcal: None, portions: vec![] });
    d.ciqual.insert(10, CiqualFood { code: 10, name: "Bread".into(), kcal: CiqualValue::Number(250.0) });
    d.ciqual.insert(11, CiqualFood { code: 11, name: "Unknown".into(), kcal: CiqualValue::Missing });
    d
}

fn ok(foods: &str) -> serde_json::Value {
    let text = build(&src(foods), &data()).unwrap_or_else(|e| panic!("{e:?}"));
    serde_json::from_str(&text).unwrap()
}

fn errors(foods: &str) -> String {
    match build(&src(foods), &data()) {
        Ok(_) => panic!("built, expected an error"),
        Err(e) => e.iter().map(|e| e.to_string()).collect::<Vec<_>>().join("\n"),
    }
}

const PASTA_KCAL: &str = r#""kcal": {"fdc": 1, "desc": "Pasta, cooked"}"#;

// ---------------------------------------------------------------- units

#[test]
fn container_grams_follow_the_cup_rule() {
    let j = ok(&format!(r#"[{{"key": "makarna", "name": "Makarna", {PASTA_KCAL},
        "units": [{{"unit": "tabak", "default": true, "container": {{"fdc": 1, "desc": "Pasta, cooked", "portion": "cup"}}}}]}}]"#));
    let u = &j["foods"][0]["units"][0];
    // 300 ml · 140 g / 240 ml = 175 g
    assert_eq!(u["grams"], 175);
    assert_eq!(u["gramsBasis"], "container:tabak");
    assert_eq!(u["cupBasis"], "fdc:1/cup");
    assert_eq!(u["default"], true);
}

#[test]
fn portion_grams_are_divided_by_the_portion_amount() {
    let j = ok(r#"[{"key": "humus", "name": "Humus", "kcal": {"fdc": 2, "desc": "Hummus"},
        "units": [{"unit": "adet", "default": true, "portion": {"fdc": 2, "desc": "Hummus", "portion": "tablespoon"}}]}]"#);
    let u = &j["foods"][0]["units"][0];
    // 33.9 g for 2 tablespoons: 16.95 g, rounded half away from zero
    assert_eq!(u["grams"], 17);
    assert_eq!(u["gramsBasis"], "fdc_portion:2/tablespoon");
}

#[test]
fn estimate_grams_are_kept_with_their_name() {
    let j = ok(&format!(r#"[{{"key": "makarna", "name": "Makarna", {PASTA_KCAL},
        "units": [{{"unit": "dilim", "default": true, "estimate": {{"name": "test_slice", "grams": 30, "why": "w"}}}}]}}]"#));
    assert_eq!(j["foods"][0]["units"][0]["grams"], 30);
    assert_eq!(j["foods"][0]["units"][0]["gramsBasis"], "estimate:test_slice");
}

#[test]
fn a_zero_gram_or_ambiguous_or_missing_portion_fails() {
    let e = errors(r#"[{"key": "humus", "name": "Humus", "kcal": {"fdc": 2, "desc": "Hummus"},
        "units": [{"unit": "adet", "default": true, "portion": {"fdc": 2, "desc": "Hummus", "portion": "slice"}},
                  {"unit": "dilim", "portion": {"fdc": 2, "desc": "Hummus", "portion": "piece"}},
                  {"unit": "tabak", "container": {"fdc": 2, "desc": "Hummus", "portion": "cup"}}]}]"#);
    assert!(e.contains("gram weight 0"), "{e}");
    assert!(e.contains("2 portions labelled \"piece\""), "{e}");
    assert!(e.contains("no portion labelled \"cup\""), "{e}");
}

#[test]
fn a_container_rule_on_a_piece_unit_and_a_portion_on_a_container_unit_fail() {
    let e = errors(&format!(r#"[{{"key": "makarna", "name": "Makarna", {PASTA_KCAL},
        "units": [{{"unit": "adet", "default": true, "container": {{"fdc": 1, "desc": "Pasta, cooked", "portion": "cup"}}}},
                  {{"unit": "tabak", "portion": {{"fdc": 1, "desc": "Pasta, cooked", "portion": "oz"}}}}]}}]"#));
    assert!(e.contains("adet is not a container"), "{e}");
    assert!(e.contains("tabak is a container"), "{e}");
}

#[test]
fn exactly_one_default_unit() {
    let none = errors(&format!(r#"[{{"key": "m", "name": "M", {PASTA_KCAL},
        "units": [{{"unit": "tabak", "container": {{"fdc": 1, "desc": "Pasta, cooked", "portion": "cup"}}}}]}}]"#));
    assert!(none.contains("0 default units"), "{none}");
}

#[test]
fn unit_grams_out_of_range_fail() {
    let e = errors(&format!(r#"[{{"key": "m", "name": "M", {PASTA_KCAL},
        "units": [{{"unit": "dilim", "default": true, "estimate": {{"name": "big", "grams": 2500, "why": "w"}}}}]}}]"#));
    assert!(e.contains("grams 2500"), "{e}");
}

// ---------------------------------------------------------------- kcal

#[test]
fn recipe_kcal_is_the_weighted_mean_and_estimated() {
    // 100 · (200 · 158 / 100 + 50 · 250 / 100) / 250 = 176.4
    let j = ok(r#"[{"key": "tarif", "name": "Tarif", "kcal": {"recipe": [
            {"fdc": 1, "desc": "Pasta, cooked", "g": 200}, {"ciqual": 10, "desc": "Bread", "g": 50}],
            "basis": "tahmin: test"},
        "units": [{"unit": "dilim", "default": true, "estimate": {"name": "s", "grams": 30, "why": "w"}}]}]"#);
    let f = &j["foods"][0];
    assert_eq!(f["kcalPer100g"], 176.4);
    assert_eq!(f["kcalBasis"], "recipe:tarif");
    assert_eq!(f["estimated"], true);
}

#[test]
fn source_kcal_is_taken_as_is_and_not_estimated() {
    let j = ok(r#"[{"key": "ekmek", "name": "Ekmek", "kcal": {"ciqual": 10, "desc": "Bread"},
        "units": [{"unit": "dilim", "default": true, "estimate": {"name": "s", "grams": 30, "why": "w"}}]}]"#);
    assert_eq!(j["foods"][0]["kcalPer100g"], 250.0);
    assert_eq!(j["foods"][0]["kcalBasis"], "ciqual:10");
    assert_eq!(j["foods"][0]["estimated"], false);
}

#[test]
fn an_id_missing_from_the_source_fails() {
    let e = errors(r#"[{"key": "x", "name": "X", "kcal": {"fdc": 99, "desc": "Pasta, cooked"},
        "units": [{"unit": "dilim", "default": true, "estimate": {"name": "s", "grams": 30, "why": "w"}}]}]"#);
    assert!(e.contains("fdc:99 is not in the data"), "{e}");
    let e = errors(r#"[{"key": "x", "name": "X", "kcal": {"ciqual": 77, "desc": "Bread"},
        "units": [{"unit": "dilim", "default": true, "estimate": {"name": "s", "grams": 30, "why": "w"}}]}]"#);
    assert!(e.contains("ciqual:77 is not in the data"), "{e}");
}

#[test]
fn an_id_whose_description_differs_fails() {
    let e = errors(r#"[{"key": "x", "name": "X", "kcal": {"fdc": 1, "desc": "Pasta, dry"},
        "units": [{"unit": "dilim", "default": true, "estimate": {"name": "s", "grams": 30, "why": "w"}}]}]"#);
    assert!(e.contains("fdc:1 is \"Pasta, cooked\", not \"Pasta, dry\""), "{e}");
}

#[test]
fn a_food_without_energy_or_with_a_missing_ciqual_value_fails() {
    let e = errors(r#"[{"key": "x", "name": "X", "kcal": {"fdc": 3, "desc": "No energy"},
        "units": [{"unit": "dilim", "default": true, "estimate": {"name": "s", "grams": 30, "why": "w"}}]},
        {"key": "y", "name": "Y", "kcal": {"ciqual": 11, "desc": "Unknown"},
        "units": [{"unit": "dilim", "default": true, "estimate": {"name": "s", "grams": 30, "why": "w"}}]}]"#);
    assert!(e.contains("fdc:3 has no energy value"), "{e}");
    assert!(e.contains("ciqual:11 energy is Missing"), "{e}");
}

#[test]
fn a_recipe_needs_its_basis_and_one_kcal_form() {
    let e = errors(r#"[{"key": "x", "name": "X", "kcal": {"recipe": [{"fdc": 1, "desc": "Pasta, cooked", "g": 100}]},
        "units": [{"unit": "dilim", "default": true, "estimate": {"name": "s", "grams": 30, "why": "w"}}]},
        {"key": "y", "name": "Y", "kcal": {"fdc": 1, "ciqual": 10, "desc": "Pasta, cooked"},
        "units": [{"unit": "dilim", "default": true, "estimate": {"name": "s", "grams": 30, "why": "w"}}]}]"#);
    assert!(e.contains("x: a recipe needs a basis"), "{e}");
    assert!(e.contains("y: kcal needs exactly one of fdc, ciqual, recipe"), "{e}");
}

// ---------------------------------------------------------------- catalog checks

#[test]
fn keys_categories_and_folded_names_are_checked() {
    let unit = r#""units": [{"unit": "dilim", "default": true, "estimate": {"name": "s", "grams": 30, "why": "w"}}]"#;
    let e = errors(&format!(r#"[{{"key": "corba", "name": "Çorba", {PASTA_KCAL}, {unit}}},
        {{"key": "corba", "name": "Başka", {PASTA_KCAL}, {unit}}},
        {{"key": "Corba2", "name": "CORBA", {PASTA_KCAL}, {unit}}},
        {{"key": "k", "name": "K", {PASTA_KCAL}, "units": [{{"unit": "kase", "default": true, "estimate": {{"name": "s", "grams": 3, "why": "w"}}}}]}}]"#));
    assert!(e.contains("key corba repeated"), "{e}");
    assert!(e.contains("Corba2: key must match [a-z0-9_]+"), "{e}");
    assert!(e.contains("name \"CORBA\" folds like \"Çorba\" (corba)"), "{e}");
    assert!(e.contains("unknown unit kase"), "{e}");
    let mut s = src("[]");
    s.files.push(("z.json".into(), file("zz", "[]")));
    let e = build(&s, &data()).unwrap_err();
    assert!(e.iter().any(|e| e.message.contains("unknown category zz")), "{e:?}");
}

#[test]
fn an_alias_that_is_another_food_s_name_fails() {
    let unit = r#""units": [{"unit": "dilim", "default": true, "estimate": {"name": "s", "grams": 30, "why": "w"}}]"#;
    let e = errors(&format!(r#"[{{"key": "baget", "name": "Baget", {PASTA_KCAL}, {unit}}},
        {{"key": "tavuk_baget", "name": "Tavuk baget", "aliases": ["BAGET"], {PASTA_KCAL}, {unit}}}]"#));
    assert!(e.contains("tavuk_baget: alias \"BAGET\" is the name of baget"), "{e}");
    // the same alias on two foods is allowed: a search shows both
    ok(&format!(r#"[{{"key": "siyah", "name": "Siyah zeytin", "aliases": ["zeytin"], {PASTA_KCAL}, {unit}}},
        {{"key": "yesil", "name": "Yeşil zeytin", "aliases": ["zeytin"], {PASTA_KCAL}, {unit}}}]"#));
}

#[test]
fn folding_follows_the_turkish_rule() {
    assert_eq!(fold("  ÇORBA  İçli   Işık "), "corba icli isik");
    assert_eq!(fold("Şöğüt âîû"), "sogut aiu");
}

// ---------------------------------------------------------------- output

#[test]
fn output_is_byte_identical_and_independent_of_file_order() {
    let a = r#"[{"key": "b_food", "name": "B", "kcal": {"ciqual": 10, "desc": "Bread"},
        "units": [{"unit": "dilim", "default": true, "estimate": {"name": "s", "grams": 30, "why": "w"}}]}]"#;
    let b = r#"[{"key": "a_food", "name": "A", "kcal": {"fdc": 1, "desc": "Pasta, cooked"},
        "units": [{"unit": "tabak", "default": true, "container": {"fdc": 1, "desc": "Pasta, cooked", "portion": "cup"}}]}]"#;
    let s1 = CatalogSource { meta: meta(), files: vec![("1.json".into(), file("a", a)), ("2.json".into(), file("b", b))] };
    let s2 = CatalogSource { meta: meta(), files: vec![("2.json".into(), file("b", b)), ("1.json".into(), file("a", a))] };
    let t1 = build(&s1, &data()).unwrap();
    let t2 = build(&s1, &data()).unwrap();
    let t3 = build(&s2, &data()).unwrap();
    assert_eq!(t1, t2);
    assert_eq!(t1, t3);
    assert!(t1.ends_with("}\n") && !t1.contains('\r'));
    let j: serde_json::Value = serde_json::from_str(&t1).unwrap();
    assert_eq!(j["version"], 3);
    assert_eq!(j["foods"][0]["key"], "a_food");
    assert_eq!(j["categories"][1]["order"], 2);
    assert_eq!(j["units"]["tabak"]["ml"], 300.0);
    assert_eq!(j["units"]["adet"]["kind"], "piece");
    assert_eq!(j["sources"][0]["license"], "CC0");
}

// ---------------------------------------------------------------- data rules

#[test]
fn energy_prefers_208_then_atwater_specific_then_general() {
    let f = |json: &str| -> RawFood { serde_json::from_str(json).unwrap() };
    let n = |num: &str, unit: &str, v: f64| format!(r#"{{"nutrient": {{"number": "{num}", "unitName": "{unit}"}}, "amount": {v}}}"#);
    let food = |ns: Vec<String>| f(&format!(r#"{{"fdcId": 1, "description": "d", "foodNutrients": [{}]}}"#, ns.join(",")));
    let all = food(vec![n("957", "kcal", 100.0), n("958", "kcal", 110.0), n("208", "kcal", 120.0), n("268", "kJ", 500.0)]);
    assert_eq!(data::pick_energy(&all.food_nutrients), Some((120.0, "208")));
    let atwater = food(vec![n("957", "kcal", 100.0), n("958", "kcal", 110.0)]);
    assert_eq!(data::pick_energy(&atwater.food_nutrients), Some((110.0, "958")));
    let general = food(vec![n("957", "kcal", 100.0), n("268", "kJ", 500.0)]);
    assert_eq!(data::pick_energy(&general.food_nutrients), Some((100.0, "957")));
    let none = food(vec![n("268", "kJ", 500.0)]);
    assert_eq!(data::pick_energy(&none.food_nutrients), None);
}

#[test]
fn portion_labels_per_dataset() {
    let p = |json: &str| -> RawPortion { serde_json::from_str(json).unwrap() };
    // FNDDS
    assert_eq!(data::portion_label(&p(r#"{"measureUnit": {"name": "undetermined"}, "modifier": "10205", "portionDescription": "1 cup", "gramWeight": 246}"#)), "1 cup");
    // SR Legacy
    assert_eq!(data::portion_label(&p(r#"{"amount": 1.0, "measureUnit": {"name": "undetermined"}, "modifier": "cup", "gramWeight": 140}"#)), "cup");
    // Foundation
    assert_eq!(data::portion_label(&p(r#"{"amount": 2.0, "measureUnit": {"name": "tablespoon"}, "modifier": "", "gramWeight": 33.9}"#)), "tablespoon");
    assert_eq!(data::portion_label(&p(r#"{"amount": 1.0, "measureUnit": {"name": "steak"}, "modifier": "raw", "gramWeight": 200}"#)), "steak, raw");
}

#[test]
fn ciqual_cells() {
    assert_eq!(data::parse_ciqual_value("255"), Ok(CiqualValue::Number(255.0)));
    assert_eq!(data::parse_ciqual_value("49,9"), Ok(CiqualValue::Number(49.9)));
    assert_eq!(data::parse_ciqual_value("-"), Ok(CiqualValue::Missing));
    assert_eq!(data::parse_ciqual_value("traces"), Ok(CiqualValue::Traces));
    assert!(data::parse_ciqual_value("< 0,5").is_err());
}

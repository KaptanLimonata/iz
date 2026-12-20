/* İz 2 · Takımyıldız preview: sample data (seeded, in memory).
   Every value here is an example, not the user's data. Location stays are invented, never read from a
   real Timeline file. */
(function () {
  "use strict";
  let seed = 20261217;
  const rnd = () => ((seed = (seed * 16807) % 2147483647) / 2147483647);
  const pick = (a) => a[Math.floor(rnd() * a.length)];
  const D = (day, h, m) => new Date(2026, 11, day, h, m); // December 2026
  let nid = 1;
  const id = () => "r" + nid++;

  // ------------------------------------------------------------------ fields
  // kind: session (start/end), mood (instant colour), water (instant ml), daily (one value a day),
  // location (daily place + imported points), passive (İz collects; read-only).
  const FIELDS = [
    { k: "sleep", name: "Uyku", kind: "session", x: 128, y: 252, s: 15, c: "#d4ceff", g: "rgba(190,180,255,.55)", run: "Yatıyorsun", startL: "Yattım", endL: "Kalktım" },
    { k: "mood", name: "Ruh hali", kind: "mood", x: 292, y: 190, s: 12, c: "#e6e3ff", g: "rgba(230,227,255,.4)" },
    { k: "water", name: "Su", kind: "water", x: 322, y: 352, s: 9, c: "#a6e0ff", g: "rgba(140,210,255,.5)" },
    { k: "reading", name: "Kitap", kind: "session", x: 52, y: 418, s: 9, c: "#ffeccc", g: "rgba(255,225,180,.45)", run: "Okuyorsun", startL: "Başla", endL: "Bitir" },
    { k: "meal", name: "Yemek", kind: "session", x: 200, y: 452, s: 9, c: "#ffd0c2", g: "rgba(255,190,170,.45)", run: "Yiyorsun", startL: "Başla", endL: "Bitir" },
    { k: "sport", name: "Spor", kind: "session", x: 334, y: 500, s: 9, c: "#c4ffe2", g: "rgba(170,255,215,.42)", run: "Spordasın", startL: "Başla", endL: "Bitir" },
    { k: "work", name: "Çalışma", kind: "session", x: 42, y: 556, s: 9, c: "#d3e6ff", g: "rgba(190,215,255,.45)", run: "Çalışıyorsun", startL: "Başla", endL: "Bitir" },
    { k: "location", name: "Konum", kind: "location", x: 262, y: 604, s: 8, c: "#ffe3f1", g: "rgba(255,200,230,.4)" },
    { k: "shower", name: "Duş", kind: "session", x: 0, y: 0, s: 8, c: "#cfeaff", g: "rgba(180,225,255,.45)", run: "Duştasın", startL: "Başla", endL: "Bitir" },
    { k: "hobby", name: "Hobiler", kind: "session", x: 196, y: 348, s: 9, c: "#f4d4ff", g: "rgba(235,195,255,.45)", run: "Hobiyle uğraşıyorsun", startL: "Başla", endL: "Bitir" },
    { k: "chores", name: "Ev işi", kind: "session", x: 0, y: 0, s: 8, c: "#e6f0cc", g: "rgba(220,235,190,.42)", run: "Ev işindesin", startL: "Başla", endL: "Bitir" },
    { k: "weight", name: "Kilo", kind: "weight", x: 0, y: 0, s: 8, c: "#ece6ff", g: "rgba(220,210,255,.42)", unit: "kg" },
    { k: "coffee", name: "Kahve", kind: "daily", x: 0, y: 0, s: 7, c: "#f3dcc4", g: "rgba(240,210,180,.4)", unit: "fincan", custom: true, type: "Sayı" },
    // passive constellation, lower sky
    { k: "screen", name: "Ekran süresi", kind: "passive", x: 70, y: 700, s: 5, c: "#dcd8f5", g: "rgba(200,195,255,.4)", unit: "dk" },
    { k: "steps", name: "Adım", kind: "passive", x: 300, y: 690, s: 5, c: "#e2f5d8", g: "rgba(210,245,200,.4)", unit: "adım" },
    { k: "notif", name: "Bildirim", kind: "passive", x: 330, y: 790, s: 5, c: "#dcd8f5", g: "rgba(200,195,255,.4)", unit: "bildirim" },
  ];

  // Links drawn on the sky: only the relations named in architecture/tracking.md bölüm 8.
  // the four relations of bölüm 8. One sky line per pair; day_rhythm shares the Uyku-Ruh hali pair and has
  // no line of its own (line: false): it opens from the field pages and from the bottom of morning_sleep.
  const LINKS = [
    { a: "sleep", b: "mood", id: "morning_sleep", name: "Sabah rengi ve gece" },
    { a: "sleep", b: "mood", id: "day_rhythm", name: "Uyku ve günün ritmi", line: false },
    { a: "screen", b: "sleep", id: "screen_sleep", name: "Son ekran ve uykuya geçiş" },
    { a: "steps", b: "location", id: "steps_places", name: "Adım ve yerler" },
  ];

  // ------------------------------------------------------------------ food catalog (sample; the real one is foods.json)
  // units: container volumes are the named estimates of tracking.md bölüm 1 (örnek), pieces are counted.
  const UNITS = { tabak: "tabak", kase: "kase", bardak: "su bardağı", buyuk: "büyük tabak", adet: "adet", dilim: "dilim", kasik: "yemek kaşığı" };
  const CATS = ["Çorbalar", "Sebze yemekleri", "Kuru baklagiller", "Et ve tavuk", "Pilav ve makarna", "Hamur işleri", "Kahvaltılıklar", "Salatalar", "Tatlılar", "Meyveler", "İçecekler"];
  const ALIASES = { makarna: ["spagetti", "erişte", "penne"], mercimek_corbasi: ["mercimek", "kırmızı mercimek"], pilav: ["pirinç"], izgara_kofte: ["köfte"], cay: ["demli çay"], ayran: ["yoğurt içeceği"], lahmacun: ["lahmacun dürüm"], tavuk_gogsu: ["tavuk"], sutlac: ["sütlü tatlı"] };
  const F_ = (key, name, cat, kcal100, units) => ({ key, name, cat, kcal100, aliases: ALIASES[key] || [], units: units.map(([u, g]) => ({ u, g })) });
  const CATALOG = [
    F_("mercimek_corbasi", "Mercimek çorbası", "Çorbalar", 56, [["kase", 250], ["tabak", 300]]),
    F_("ezogelin", "Ezogelin çorbası", "Çorbalar", 60, [["kase", 250], ["tabak", 300]]),
    F_("yayla", "Yayla çorbası", "Çorbalar", 52, [["kase", 250]]),
    F_("taze_fasulye", "Zeytinyağlı taze fasulye", "Sebze yemekleri", 72, [["tabak", 220], ["kase", 180]]),
    F_("imam_bayildi", "İmam bayıldı", "Sebze yemekleri", 110, [["tabak", 250], ["adet", 180]]),
    F_("ispanak", "Ispanak yemeği", "Sebze yemekleri", 65, [["tabak", 230]]),
    F_("kuru_fasulye", "Kuru fasulye", "Kuru baklagiller", 105, [["tabak", 280], ["kase", 230]]),
    F_("nohut", "Nohut yemeği", "Kuru baklagiller", 120, [["tabak", 270]]),
    F_("izgara_kofte", "Izgara köfte", "Et ve tavuk", 240, [["adet", 40], ["tabak", 200]]),
    F_("tavuk_sote", "Tavuk sote", "Et ve tavuk", 145, [["tabak", 250], ["buyuk", 380]]),
    F_("tavuk_gogsu", "Izgara tavuk göğsü", "Et ve tavuk", 165, [["adet", 150]]),
    F_("pilav", "Pirinç pilavı", "Pilav ve makarna", 160, [["tabak", 180], ["buyuk", 280], ["kasik", 15]]),
    F_("bulgur_pilavi", "Bulgur pilavı", "Pilav ve makarna", 135, [["tabak", 180]]),
    F_("makarna", "Makarna", "Pilav ve makarna", 158, [["tabak", 280], ["buyuk", 420]]),
    F_("lahmacun", "Lahmacun", "Hamur işleri", 260, [["adet", 120]]),
    F_("pide", "Kıymalı pide", "Hamur işleri", 245, [["adet", 300], ["dilim", 75]]),
    F_("borek", "Su böreği", "Hamur işleri", 280, [["dilim", 120]]),
    F_("yumurta", "Haşlanmış yumurta", "Kahvaltılıklar", 155, [["adet", 50]]),
    F_("beyaz_peynir", "Beyaz peynir", "Kahvaltılıklar", 260, [["dilim", 30]]),
    F_("zeytin", "Zeytin", "Kahvaltılıklar", 145, [["adet", 4], ["kasik", 15]]),
    F_("ekmek", "Ekmek", "Kahvaltılıklar", 265, [["dilim", 30]]),
    F_("coban", "Çoban salata", "Salatalar", 45, [["kase", 200], ["tabak", 250]]),
    F_("sutlac", "Sütlaç", "Tatlılar", 130, [["kase", 200]]),
    F_("baklava", "Baklava", "Tatlılar", 430, [["dilim", 40]]),
    F_("elma", "Elma", "Meyveler", 52, [["adet", 180]]),
    F_("muz", "Muz", "Meyveler", 89, [["adet", 120]]),
    F_("ayran", "Ayran", "İçecekler", 36, [["bardak", 200]]),
    F_("cay", "Çay (şekersiz)", "İçecekler", 1, [["bardak", 100]]),
  ];
  // the user's catalog rows (tracking.md bölüm 1, "kullanıcının katalog satırları"): an edit of a built-in food and an added food.
  const USER_FOODS = [
    { baseKey: "makarna", key: "makarna", name: "Makarna", cat: "Pilav ve makarna", kcal100: 158, units: [{ u: "tabak", g: 320 }, { u: "buyuk", g: 420 }], by: "user" },
    { baseKey: null, key: "u_manti", name: "Ev mantısı", cat: "Hamur işleri", kcal100: null, kcalPerUnit: { tabak: 620 }, units: [{ u: "tabak", g: null }], by: "user" },
  ];
  const food = (key) => USER_FOODS.find((f) => f.key === key) || CATALOG.find((f) => f.key === key);
  const item = (key, u, q) => {
    const f = food(key), un = f.units.find((x) => x.u === u) || f.units[0];
    const g = un.g == null ? null : Math.round(q * un.g);
    const kcal = f.kcalPerUnit ? Math.round(q * f.kcalPerUnit[un.u]) : Math.round((g * f.kcal100) / 100);
    return { key, name: f.name, u: un.u, q, g, kcal };
  };

  // ------------------------------------------------------------------ location stays (il, ilçe and how long)
  const HOME = ["Kayseri", "Tepebaşı"], OFFICE = ["Kayseri", "Odunpazarı"];
  function stays(day, trip, weekday) {
    const at = (h, m) => new Date(day.getFullYear(), day.getMonth(), day.getDate(), h, m), out = [];
    const add = ([il, ilce], a, b) => out.push({ start: a, end: b, il, ilce, by: "system", src: "import", note: "" });
    if (trip) { add(HOME, at(0, 0), at(9, 10)); add(trip, at(10, 30), at(19, 40)); add(HOME, at(21, 0), at(23, 59)); }
    else if (weekday) { add(HOME, at(0, 0), at(8, 50)); add(OFFICE, at(9, 15), at(17, 40)); add(HOME, at(18, 5), at(23, 59)); }
    else add(HOME, at(0, 0), at(23, 59));
    return out;
  }

  // ------------------------------------------------------------------ records
  const R = {}; FIELDS.forEach((f) => (R[f.k] = []));
  const PASSIVE = { steps: [], screen: [], notif: [] };
  const LATENCY = {}; // wake day (dayKey) -> minutes (from the watch, derived)
  const dayKey = (d) => d.getFullYear() + "-" + (d.getMonth() + 1) + "-" + d.getDate();

  for (let day = 1; day <= 17; day++) {
    // sleep: bed the evening before (or after midnight), wake on `day`
    const bedLate = rnd() < 0.45;
    const bed = bedLate ? D(day, Math.floor(rnd() * 2), Math.floor(rnd() * 60)) : D(day - 1, 22 + Math.floor(rnd() * 2), Math.floor(rnd() * 60));
    const wake = D(day, 6 + Math.floor(rnd() * 3), Math.floor(rnd() * 60));
    if (day === 9) R.sleep.push({ id: id(), start: bed, end: null, flagged: true, by: "user", src: "manual", note: "" });
    else R.sleep.push({ id: id(), start: bed, end: wake, by: "user", src: "manual", note: "" });
    if (day !== 9) LATENCY[dayKey(D(day, 0, 0))] = 6 + Math.floor(rnd() * 34);
    if (day === 12) R.sleep.push({ id: id(), start: D(12, 15, 10), end: D(12, 15, 52), by: "claude", src: "manual", note: "Öğleden sonra şekerleme" });

    // mood: four rhythm slots, a few missing
    let v = rnd() * 1.2 - 0.4, a = rnd() * 1.2 - 0.6;
    [9 * 60 + 30, 13 * 60 + 30, 17 * 60 + 30, 21 * 60 + 30].forEach((t, i) => {
      if (rnd() < 0.14 || (day === 17 && i === 3)) return;
      v = Math.max(-1, Math.min(1, v + rnd() * 0.5 - 0.25)); a = Math.max(-1, Math.min(1, a + rnd() * 0.6 - 0.32));
      R.mood.push({ id: id(), start: D(day, Math.floor((t + rnd() * 30) / 60), Math.floor((t + rnd() * 30) % 60)), slot: i, mood: [v, a], by: "user", src: "manual", note: rnd() < 0.15 ? pick(["yorgun", "huzurlu", "gergin", "odaklı", "neşeli"]) : "" });
    });

    // water
    const nW = 4 + Math.floor(rnd() * 4);
    for (let i = 0; i < nW; i++) R.water.push({ id: id(), start: D(day, 8 + Math.floor((i * 13) / nW), Math.floor(rnd() * 60)), ml: pick([200, 200, 330, 500]), by: day === 16 && i === 2 ? "claude" : "user", src: "manual", note: "" });

    // meals
    [[8, [["yumurta", "adet", 2], ["beyaz_peynir", "dilim", 2], ["ekmek", "dilim", 2], ["cay", "bardak", 2]]],
     [13, pick([[["mercimek_corbasi", "kase", 1], ["pilav", "tabak", 1]], [["tavuk_sote", "tabak", 1], ["bulgur_pilavi", "tabak", 1]], [["kuru_fasulye", "tabak", 1], ["pilav", "tabak", 1], ["ayran", "bardak", 1]], [["makarna", "tabak", 1], ["coban", "kase", 1]]])],
     [19, pick([[["izgara_kofte", "adet", 5], ["coban", "kase", 1]], [["taze_fasulye", "tabak", 1], ["ekmek", "dilim", 1]], [["lahmacun", "adet", 2], ["ayran", "bardak", 1]], [["u_manti", "tabak", 1]]])]].forEach(([h, its], i) => {
      const st = D(day, h, Math.floor(rnd() * 50));
      R.meal.push({ id: id(), start: st, end: new Date(st.getTime() + (15 + Math.floor(rnd() * 25)) * 60000), items: its.map(([k, u, q]) => item(k, u, q)), by: day === 15 && i === 1 ? "claude" : "user", src: "manual", note: "" });
    });

    // reading, work, sport
    if (rnd() < 0.7) { const st = D(day, 22, Math.floor(rnd() * 40)); R.reading.push({ id: id(), start: st, end: new Date(st.getTime() + (20 + Math.floor(rnd() * 40)) * 60000), by: "user", src: "manual", note: "" }); }
    if (day % 7 !== 0 && day % 7 !== 6) {
      const a1 = D(day, 9, 30 + Math.floor(rnd() * 30)); R.work.push({ id: id(), start: a1, end: new Date(a1.getTime() + (140 + Math.floor(rnd() * 40)) * 60000), by: "user", src: "manual", note: "" });
      const a2 = D(day, 13, 30 + Math.floor(rnd() * 20)); R.work.push({ id: id(), start: a2, end: new Date(a2.getTime() + (120 + Math.floor(rnd() * 80)) * 60000), by: "user", src: "manual", note: "" });
    }
    if (day % 2 === 0) { const st = D(day, 18, Math.floor(rnd() * 30)); R.sport.push({ id: id(), start: st, end: new Date(st.getTime() + (40 + Math.floor(rnd() * 30)) * 60000), by: day === 14 ? "claude" : "user", src: "manual", note: day === 14 ? "Koşu, park yolu" : "" }); }

    if (day % 2 === 1 || day === 16) { const st = D(day, 7, 50 + Math.floor(rnd() * 8)); R.shower.push({ id: id(), start: st, end: new Date(st.getTime() + (8 + Math.floor(rnd() * 9)) * 60000), by: "user", src: "manual", note: "" }); }
    if (day % 3 === 1) R.weight.push({ id: id(), start: D(day, 8, 5), kg: Math.round((72.4 - day * 0.04 + (rnd() - 0.5) * 0.6) * 10) / 10, by: "user", src: "manual", note: "" });
    // daily: location place, coffee
    stays(D(day, 0, 0), day === 6 || day === 7 ? ["Konya", "Selçuklu"] : null, day % 7 !== 0 && day % 7 !== 6).forEach((x) => R.location.push({ id: id(), ...x }));
    R.coffee.push({ id: id(), start: D(day, 12, 0), value: 1 + Math.floor(rnd() * 3), by: "user", src: "manual", note: "" });

    // hobby: one draw a day decides the evening session and its length (one field, no kinds)
    const hb = rnd();
    if (hb < 0.45) { const st = D(day, 20, Math.floor(hb * 130)); R.hobby.push({ id: id(), start: st, end: new Date(st.getTime() + (30 + Math.floor(hb * 200)) * 60000), by: "user", src: "manual", note: "" }); }
    // passive, one value per day
    PASSIVE.steps.push([D(day, 0, 0), 3000 + Math.floor(rnd() * 9000)]);
    PASSIVE.screen.push([D(day, 0, 0), 120 + Math.floor(rnd() * 200), 40 + Math.floor(rnd() * 60)]);
    PASSIVE.notif.push([D(day, 0, 0), 40 + Math.floor(rnd() * 90)]);
  }
  // ------------------------------------------------------------------ history: 18 August to 30 November (second stream)
  let seed2 = 7031;
  const r2 = () => ((seed2 = (seed2 * 16807) % 2147483647) / 2147483647);
  const p2 = (a) => a[Math.floor(r2() * a.length)];
  const HIST = { steps: [], screen: [], notif: [] };
  for (let d = new Date(2026, 7, 18); d < new Date(2026, 11, 1); d = new Date(d.getFullYear(), d.getMonth(), d.getDate() + 1)) {
    const Y = d.getFullYear(), M = d.getMonth(), Dd = d.getDate(), at = (h, m) => new Date(Y, M, Dd, h, m);
    const autumn = M >= 9 ? 1 : 0; // a slightly later rhythm from October on
    if (r2() > 0.05) {
      const bed = r2() < 0.4 + autumn * 0.15 ? at(Math.floor(r2() * 2), Math.floor(r2() * 60)) : new Date(Y, M, Dd - 1, 22 + Math.floor(r2() * 2), Math.floor(r2() * 60));
      R.sleep.push({ id: id(), start: bed, end: at(6 + Math.floor(r2() * 3), Math.floor(r2() * 60)), by: "user", src: "manual", note: "" });
      LATENCY[dayKey(d)] = 6 + Math.floor(r2() * 34);
    }
    if (r2() < 0.12) { const st = at(15, Math.floor(r2() * 40)); R.sleep.push({ id: id(), start: st, end: new Date(st.getTime() + (25 + Math.floor(r2() * 40)) * 60000), by: "user", src: "manual", note: "" }); }
    let v = r2() * 1.2 - 0.4 + (M === 8 ? 0.15 : 0), a = r2() * 1.2 - 0.6;
    [9 * 60 + 30, 13 * 60 + 30, 17 * 60 + 30, 21 * 60 + 30].forEach((t, i) => {
      if (r2() < 0.15) return;
      v = Math.max(-1, Math.min(1, v + r2() * 0.5 - 0.25)); a = Math.max(-1, Math.min(1, a + r2() * 0.6 - 0.32));
      R.mood.push({ id: id(), start: at(Math.floor(t / 60), t % 60 + Math.floor(r2() * 25)), slot: i, mood: [v, a], by: "user", src: "manual", note: "" });
    });
    for (let i = 0, n = 3 + Math.floor(r2() * 5); i < n; i++) R.water.push({ id: id(), start: at(8 + Math.floor((i * 13) / n), Math.floor(r2() * 60)), ml: p2([200, 200, 330, 500]), by: "user", src: "manual", note: "" });
    [[8, [["yumurta", "adet", 2], ["ekmek", "dilim", 2], ["cay", "bardak", 2]]], [13, p2([[["mercimek_corbasi", "kase", 1], ["pilav", "tabak", 1]], [["makarna", "tabak", 1]], [["kuru_fasulye", "tabak", 1], ["pilav", "tabak", 1]]])], [19, p2([[["izgara_kofte", "adet", 5], ["coban", "kase", 1]], [["tavuk_sote", "tabak", 1], ["bulgur_pilavi", "tabak", 1]], [["lahmacun", "adet", 2], ["ayran", "bardak", 1]]])]].forEach(([h, its]) => {
      if (r2() < 0.1) return;
      const st = at(h, Math.floor(r2() * 50));
      R.meal.push({ id: id(), start: st, end: new Date(st.getTime() + (15 + Math.floor(r2() * 25)) * 60000), items: its.map(([k, u, q]) => item(k, u, q)), by: "user", src: "manual", note: "" });
    });
    const sess = (k, h, m0, len) => { const st = at(h, m0); R[k].push({ id: id(), start: st, end: new Date(st.getTime() + len * 60000), by: "user", src: "manual", note: "" }); };
    if (r2() < 0.6) sess("reading", 22, Math.floor(r2() * 40), 20 + Math.floor(r2() * 40));
    if (d.getDay() % 6 !== 0) { sess("work", 9, 30 + Math.floor(r2() * 30), 140 + Math.floor(r2() * 40)); sess("work", 13, 30 + Math.floor(r2() * 20), 120 + Math.floor(r2() * 80)); }
    if (r2() < 0.45 - autumn * 0.15) sess("sport", 18, Math.floor(r2() * 30), 40 + Math.floor(r2() * 30));
    if (r2() < 0.6) sess("shower", 7, 50 + Math.floor(r2() * 8), 8 + Math.floor(r2() * 9));
    if (r2() < 0.25) sess("chores", 11, Math.floor(r2() * 40), 25 + Math.floor(r2() * 60));
    stays(d, r2() < 0.06 ? p2([["Konya", "Selçuklu"], ["Kayseri", "Sivrihisar"], ["Kayseri", "Alpu"]]) : null, d.getDay() % 6 !== 0).forEach((x) => R.location.push({ id: id(), ...x }));
    if (r2() < 0.7) R.coffee.push({ id: id(), start: at(12, 0), value: 1 + Math.floor(r2() * 3), by: "user", src: "manual", note: "" });
    if (Dd % 3 === 0) R.weight.push({ id: id(), start: at(8, 5), kg: Math.round((74.0 - (d - new Date(2026, 7, 18)) / 86400000 * 0.012 + (r2() - 0.5) * 0.6) * 10) / 10, by: "user", src: "manual", note: "" });
    HIST.steps.push([at(0, 0), 3000 + Math.floor(r2() * 9000) + (autumn ? 0 : 1500)]);
    HIST.screen.push([at(0, 0), 120 + Math.floor(r2() * 200), 40 + Math.floor(r2() * 60)]);
    HIST.notif.push([at(0, 0), 40 + Math.floor(r2() * 90)]);
    const hh = r2();
    if (hh < 0.4) sess("hobby", 20, Math.floor(hh * 140), 30 + Math.floor(hh * 220));
  }
  Object.keys(HIST).forEach((k) => PASSIVE[k].unshift(...HIST[k]));
  // December chores: a few sessions on the second stream
  [3, 7, 10, 14].forEach((day) => { const st = D(day, 11, Math.floor(r2() * 40)); R.chores.push({ id: id(), start: st, end: new Date(st.getTime() + (30 + Math.floor(r2() * 50)) * 60000), by: "user", src: "manual", note: "" }); });

  // Claude's traces: an edit of one of the user's records and two deletions, each with its bridge operation id.
  const sl = R.sleep.find((r) => r.end && r.end.getDate() === 14);
  sl.edit = { by: "claude", at: D(16, 18, 20), op: "r-8f2c", before: { start: new Date(sl.start.getTime() - 25 * 60000), end: new Date(sl.end) } };
  const TRACE = [
    { kind: "edit", field: "sleep", at: D(16, 18, 20), op: "r-8f2c", what: "14 Aralık uykusu: yatış 25 dk ileri alındı" },
    { kind: "delete", field: "water", at: D(15, 21, 4), op: "r-77a1", what: "15 Aralık 14:20 · 330 ml su" },
    { kind: "delete", field: "meal", at: D(13, 9, 41), op: "r-51c0", what: "12 Aralık 23:10 · Baklava, 2 dilim" },
  ];
  // an imported sleep (from the text file) and the running state
  R.sleep.push({ id: id(), start: D(1, 0, 40), end: D(1, 7, 55), by: "system", src: "import", note: "" });
  Object.values(R).forEach((list) => list.sort((p, q) => q.start - p.start));

  // sleep stages of the last night (from the watch)
  const NIGHT = { stages: [] };
  ["hafif", "derin", "hafif", "REM", "hafif", "derin", "hafif", "REM", "uyanık", "hafif", "REM"].forEach((s) => NIGHT.stages.push([s, 20 + Math.floor(rnd() * 50)]));

  const PROFILE = { birth: new Date(1996, 5, 1), heightCm: 174 }; // örnek
  Object.values(R).forEach((list) => list.sort((p, q) => q.start - p.start));
  // Watch sleep (the manual session is time in bed; the sleep itself comes from the watch): on about
  // 85 % of the main sleeps, starting after the latency and ending a few minutes before getting up; awake
  // minutes inside. Third stream, so nothing above moves. The most recent night always has it.
  let seed3 = 9157;
  const r3 = () => ((seed3 = (seed3 * 16807) % 2147483647) / 2147483647);
  R.sleep.forEach((r, i) => {
    if (!r.end || (r.end - r.start) / 60000 < 180) return;
    if (i > 0 && r3() < 0.15) return;
    const lat = LATENCY[dayKey(r.end)] != null ? LATENCY[dayKey(r.end)] : 10 + Math.floor(r3() * 20);
    r.watch = { start: new Date(r.start.getTime() + lat * 60000), end: new Date(r.end.getTime() - (3 + Math.floor(r3() * 12)) * 60000), awake: 6 + Math.floor(r3() * 24) };
  });
  // Night details for the relation screens, on a fourth stream so nothing above moves: night movement
  // (events) and screen use in bed after "Yattım" (minutes; pressing "Yattım" turns the screen on, so the last
  // screen-off is at or after bed time).
  let seed4 = 8086;
  const r4 = () => ((seed4 = (seed4 * 16807) % 2147483647) / 2147483647);
  R.sleep.forEach((r) => {
    if (!r.end || (r.end - r.start) / 60000 < 180) return;
    r.motion = 2 + Math.floor(r4() * 12);
    const lat = r.watch ? (r.watch.start - r.start) / 60000 : 30;
    r.inBedScreen = r4() < 0.55 && lat >= 10 ? Math.min(Math.round(lat) - 4, 5 + Math.floor(r4() * 40)) : 0;
  });
  window.IzData = { FIELDS, LINKS, R, PASSIVE, PEDIT: {}, LATENCY, NIGHT, rnd, newId: id, D, UNITS, CATS, CATALOG, USER_FOODS, food, item, TRACE, PROFILE, dayKey };
})();

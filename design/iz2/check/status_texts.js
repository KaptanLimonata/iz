// : compares the designer's Durum sentences (design/iz2/status_texts.json) with the developer's
// (android/app/src/main/assets/status_texts.json), checks keys 1:1, placeholders kept and no digits in mood
// sentences, and writes the review table design/iz2/status_texts.md. Run: node design/iz2/check/status_texts.js
// REMOVED names the keys the design drops on purpose; the developer's file may still hold them until its slice
// removes them, and the table marks them for removal.
"use strict";
const fs = require("fs");
const path = require("path");
const ROOT = path.join(__dirname, "..", "..", "..");
const dev = JSON.parse(fs.readFileSync(path.join(ROOT, "android/app/src/main/assets/status_texts.json"), "utf8"));
const des = JSON.parse(fs.readFileSync(path.join(__dirname, "..", "status_texts.json"), "utf8"));
const keys = (o) => Object.keys(o).filter((k) => !k.startsWith("_"));
const kd = keys(dev), ks = keys(des);
// the pulse is not in İz, so the Durum has no sleep pulse measure (status.md bölüm 2)
const REMOVED = { "sleep_heart_rate-": "pulse not in İz", "sleep_heart_rate+": "pulse not in İz" };
const missing = kd.filter((k) => !ks.includes(k) && !REMOVED[k]), extra = ks.filter((k) => !kd.includes(k));
const ph = (t) => (t.match(/\{[^}]+\}/g) || []).sort().join(",");
const phDiff = kd.filter((k) => ks.includes(k) && ph(dev[k]) !== ph(des[k]));
const moodDigits = ks.filter((k) => k.startsWith("mood_") && (/\d/.test(des[k]) || /\{miktar\}/.test(des[k])));
const WHY = {
  usual: "kısa ve sakin; değişmedi",
  learning: "uygulama seni tanıyor; aynı bilgi, daha sıcak",
  "sleep_duration-": "uyku saatten gelir, yatakta süre değil; 'saate göre' bunu söyler",
  "sleep_duration+": "aynı",
  "waketime-": "kalkış sabahın ölçüsü: 'gece' yerine 'sabah'",
  "waketime+": "aynı",
  "bedtime-": "değişmedi",
  "bedtime+": "değişmedi",
  "sleep_latency-": "söz dizimi: 'uykuya … çabuk daldın'",
  "sleep_latency+": "değişmedi",
  "night_motion-": "parantez yerine iki nokta; 'olay' yerine 'hareket'",
  "night_motion+": "aynı; 'çok hareket ettin' yerine 'kıpırdadın' (yatakta dönmek)",
  "mood_valence-": "değişmedi; rakam ve miktar yok",
  "mood_valence+": "değişmedi; rakam ve miktar yok",
  "mood_arousal-": "değişmedi; rakam ve miktar yok",
  "mood_arousal+": "değişmedi; rakam ve miktar yok",
  "steps-": "'adım az attın' yerine 'daha az adım attın'",
  "steps+": "aynı",
  "sport_minutes-": "'daha az' akıcılık için",
  "sport_minutes+": "aynı",
  "water-": "'daha az' akıcılık için",
  "water+": "aynı",
  "screen_time-": "'ekrana' öne alındı: 'ekrana her zamankinden … daha az baktın'",
  "screen_time+": "aynı",
  "notifications-": "'bildirim az geldi' yerine 'daha az bildirim geldi'",
  "notifications+": "aynı",
  "no_data.no_records": "'Henüz' kaydın geleceğini söyler",
  "no_data.health_connect": "izin tek bir veri için de eksik olabilir: 'bu veriyi'",
  "no_data.usage_access": "değişmedi",
  "no_data.notification_access": "değişmedi",
  "no_data.no_watch": "değişmedi",
};
let md = `# Durum cümleleri: designer önerisi

Bu tablo \`node design/iz2/check/status_texts.js\` ile üretilir. Sol sütun developer'ın önerisi (\`android/app/src/main/assets/status_texts.json\`), orta sütun Takımyıldız'ın diliyle önerilen metin (\`design/iz2/status_texts.json\`, aynı anahtarlar ve yer tutucular). Kural \`architecture/status.md\` bölüm 5'tedir ve değişmez: {pencere} gün ya da gece sayısı, {miktar} yuvarlanmış fark, {gun} öğrenme için gereken gün. Ruh hali cümleleri hiç miktar ve rakam taşımaz.

**Dil:** ikinci tekil kişi, kısa, yargısız; tıbbi yorum yok, yalnız kullanıcının kendi her zamankinden hangi yöne ayrıldığı. Cümle yalnız konuşan ölçüyü anar (lead kararı, 2026-12-18): yatakta geçen süre Durum'un ölçüsü değildir; Dinlenme'nin ölçüleri saatin uyku süresi, kalkış, yatış, uykuya dalma ve gece hareketidir.

| Anahtar | Bugünkü (developer) | Önerilen | Neden |
|---|---|---|---|
`;
kd.forEach((k) => (md += REMOVED[k] ? `| \`${k}\` | ${dev[k]} | **çıkar** | nabız İz'de yok (${REMOVED[k]}); Durum'da uyku nabzı ölçüsü yok |\n` : `| \`${k}\` | ${dev[k]} | ${des[k] === dev[k] ? "aynı" : "**" + des[k] + "**"} | ${WHY[k] || ""} |\n`));
md += `
**Örnek:** \`sleep_duration-\`, pencere 3, miktar "1 saat" → "Son 3 gecede saate göre her zamankinden 1 saat az uyudun."; \`mood_valence-\`, pencere 3 → "Son 3 günde kendini her zamankinden kötü hissettin."
`;
fs.writeFileSync(path.join(__dirname, "..", "status_texts.md"), md);
const changed = kd.filter((k) => !REMOVED[k] && des[k] !== dev[k]).length, removed = kd.filter((k) => REMOVED[k]);
console.log(`keys: developer ${kd.length}, designer ${ks.length}; missing ${JSON.stringify(missing)}, extra ${JSON.stringify(extra)}; placeholders differ ${JSON.stringify(phDiff)}; mood sentences with digits or {miktar} ${JSON.stringify(moodDigits)}; changed ${changed}; to remove from the developer's file ${JSON.stringify(removed)}`);
process.exit(missing.length || extra.length || phDiff.length || moodDigits.length ? 1 : 0);

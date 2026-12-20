// Builds the hand-off tokens (tokens.json) and the screen list (screens.md) from the preview's own sources,
// and checks every CSS-based token against the rule it comes from in constellation/style.css.
// Run from anywhere: node design/iz2/handoff/build.js   (exit code 1 if any token does not match)
"use strict";
const fs = require("fs");
const path = require("path");
const IZ2 = path.join(__dirname, "..");
const C = path.join(IZ2, "constellation");
const read = (f) => fs.readFileSync(f, "utf8");

// ---------------------------------------------------------------- sources
global.window = {};
require(path.join(C, "data.js"));
require(path.join(C, "inventory.js"));
const { FIELDS, LINKS } = window.IzData;
const css = read(path.join(C, "style.css"));
const app = read(path.join(C, "app.js"));
const core = read(path.join(IZ2, "common", "core.js"));

// CSS rules: selector -> concatenated bodies (a selector may appear in several rules)
const rules = {};
css.replace(/\/\*[\s\S]*?\*\//g, "").replace(/([^{}]+)\{([^{}]*)\}/g, (_, sel, body) => {
  sel.split(",").map((x) => x.trim().replace(/\s+/g, " ")).forEach((s) => (rules[s] = (rules[s] || "") + ";" + body));
  return "";
});
const checks = [];
// A CSS token: value is taken as written in the rule; the check fails if selector or declaration is missing.
function cssv(selector, prop, value) {
  const body = rules[selector] || "";
  const decl = new RegExp("(^|;|\\s)" + prop.replace(/[-]/g, "\\-") + "\\s*:\\s*" + value.replace(/[.*+?^${}()|[\]\\]/g, "\\$&") + "\\s*(;|$|!)");
  checks.push({ src: `style.css ${selector} { ${prop}: ${value} }`, ok: decl.test(body) });
  return value;
}
// A JS token: the literal must occur in the given source text.
function jsv(name, text, literal, value) {
  checks.push({ src: `${name}: ${literal}`, ok: text.includes(literal) });
  return value === undefined ? literal : value;
}
const evalBlock = (text, start) => {
  const i = text.indexOf(start);
  if (i < 0) throw new Error("not found: " + start);
  let j = text.indexOf("{", i), depth = 0, k = j;
  for (; k < text.length; k++) { if (text[k] === "{") depth++; if (text[k] === "}" && --depth === 0) break; }
  return Function('"use strict"; return (' + text.slice(j, k + 1) + ");")();
};

// ---------------------------------------------------------------- tokens
const font = (sel, family, weight, size, line) => ({ family, weight, sizeSp: size, lineHeight: line || null, css: cssv(sel, "font", `${weight} ${size}px${line ? "/" + line : ""} "${family}", sans-serif`) });
const size = (sel, sz) => ({ sizeSp: parseFloat(cssv(sel, "font-size", sz + "px")) });
const tokens = {
  _about: "İz 2 · Takımyıldız tasarım belirteçleri. Birim: önizlemenin 1 birimi = 1 dp (ekran 407 × 904 dp; 13T için 1220 × 2712 px / 3,0, ölçülmedi). Yazı boyutları sp. Renkler #RRGGBB ya da rgba(). Her değer önizlemenin kaynağından üretilir: node design/iz2/handoff/build.js.",
  screen: { widthDp: 407, heightDp: 904 },
  color: {
    ink: cssv(".screen", "--ink", "#05040a"),
    text: cssv(".screen", "color", "#ecebf5"),
    textDim: cssv(".screen", "--dim", "rgba(236,235,245,.52)"),
    textFaint: cssv(".screen", "--faint", "rgba(236,235,245,.32)"),
    panel: cssv(".screen", "--panel", "#0e0c1a"),
    panelRaised: cssv(".screen", "--panel2", "#141128"),
    hairline: cssv(".screen", "--line", "rgba(220,215,255,.09)"),
    accent: cssv(".screen", "--lav", "#cfc8ff"),
    claude: cssv(".screen", "--claude", "#f6c9a8"),
    pageBackground: cssv(".page", "background", "#06050c"),
    sheetBackground: cssv(".sheet", "background", "#110e20"),
    scrim: cssv(".scrim", "background", "rgba(2,1,8,.6)"),
    warnText: cssv(".warn", "color", "#ffd9a8"),
    warnFill: cssv(".warn", "background", "rgba(255,200,140,.07)"),
    danger: cssv(".act.danger", "color", "#ffb4bd"),
    skyTop: jsv("app.js sky", app, '"#08061a"', "#08061a"), skyMid: jsv("app.js sky", app, '"#05040b"', "#05040b"), skyBottom: jsv("app.js sky", app, '"#030308"', "#030308"),
    nebulaViolet: jsv("app.js sky", app, '"rgba(90,70,190,.16)"', "rgba(90,70,190,.16)"), nebulaCyan: jsv("app.js sky", app, '"rgba(40,110,150,.10)"', "rgba(40,110,150,.10)"),
    pageSkyDim: jsv("app.js sky", app, '"rgba(6,5,12,.62)"', "rgba(6,5,12,.62)"),
  },
  fields: Object.fromEntries(FIELDS.map((f) => [f.k, { name: f.name, kind: f.kind, color: f.c, glow: f.g, coreDp: f.s, xDp: f.x || null, yDp: f.y || null }])),
  links: LINKS.map((l) => ({ id: l.id, a: l.a, b: l.b, name: l.name, skyLine: l.line !== false })),
  moodPalette: {
    rule: "hue = 135 · (valence + 1) / 2 derece; saturation 0,85; value = 0,40 + 0,60 · (arousal + 1) / 2; Mood.kt MoodPalette ile aynı",
    hue: jsv("core.js moodRgb", core, "const h = (135 * (v + 1)) / 2;", [0, 135]),
    saturation: jsv("core.js moodRgb", core, "const s = 0.85;", 0.85),
    value: jsv("core.js moodRgb", core, "const val = 0.4 + (0.6 * (a + 1)) / 2;", [0.4, 1.0]),
  },
  typography: {
    families: { text: "Barlow", display: "Barlow Condensed", files: ["fonts/Barlow-Regular.ttf (400)", "fonts/Barlow-SemiBold.ttf (600)", "fonts/BarlowCondensed-SemiBold.ttf (600)"] },
    brand: font(".brand", "Barlow Condensed", 600, 26, 1),
    pageTitle: font(".ph h1", "Barlow Condensed", 600, 24, 1.05),
    sheetTitle: font(".sheet h2", "Barlow Condensed", 600, 24, 1.1),
    heroValue: font(".hero .big", "Barlow Condensed", 600, 30, 1.05),
    sectionTitle: font(".sec h2", "Barlow Condensed", 600, 15, 1),
    dayHeader: font(".dayh", "Barlow Condensed", 600, 12.5, 1),
    starName: font(".star .label b", "Barlow Condensed", 600, 14, 1.1),
    starValue: size(".star .label span", "11.5"),
    statValue: font(".kv b", "Barlow Condensed", 600, 19, 1.1),
    dimensionName: font(".dimrow .m b", "Barlow Condensed", 600, 16),
    moodQuestion: font("#mood .ask", "Barlow Condensed", 600, 22, 1.2),
    rowTitle: size(".rec .m b", "15"),
    rowMeta: size(".rec .m span", "12"),
    note: size(".note", "12.5"),
    chip: size(".chip", "13.5"),
    pill: font(".pill", "Barlow", 600, 14.5, 1),
    actionButton: font(".act", "Barlow", 600, 16, 1),
    input: { sizeSp: 16, css: cssv(".inp", "font", '16px "Barlow", sans-serif') },
    numbers: { css: cssv(".rec .m b", "font-variant-numeric", "tabular-nums"), note: "saat ve süreler eşit genişlikli rakamla" },
  },
  spacing: {
    pagePadding: cssv(".pc", "padding", "4px 18px 40px"),
    headerPadding: cssv(".ph", "padding", "40px 10px 6px 4px"),
    cardPadding: cssv(".card", "padding", "14px"),
    sheetPadding: cssv(".sheet", "padding", "10px 20px 22px"),
    sheetInset: cssv(".sheet", "left", "8px"),
    rowPadding: cssv(".rec", "padding", "12px 6px 12px 4px"),
    actionsGap: cssv(".acts", "gap", "8px"),
    statsGap: cssv(".kv", "gap", "8px"),
    sectionMargin: cssv(".sec", "margin", "6px 0 22px"),
  },
  radius: {
    card: cssv(".card", "border-radius", "18px"), pill: cssv(".pill", "border-radius", "18px"), action: cssv(".act", "border-radius", "18px"),
    option: cssv(".opt", "border-radius", "18px"), chip: cssv(".chip", "border-radius", "18px"), sheet: cssv(".sheet", "border-radius", "28px"),
    input: cssv(".inp", "border-radius", "16px"), timeChip: cssv(".tchip", "border-radius", "16px"), preset: cssv(".presets button", "border-radius", "16px"), stat: cssv(".kv div", "border-radius", "14px"),
  },
  touch: {
    iconButton: cssv(".ibtn", "width", "44px"), row: cssv(".rec", "min-height", "52px"), action: cssv(".act", "min-height", "48px"), pill: cssv(".pill", "min-height", "44px"),
    chip: cssv(".chip", "min-height", "42px"), timeChip: cssv(".tchip", "min-height", "48px"), star: cssv(".star", "width", "76px"), stepperButton: cssv(".stepper button", "width", "48px"),
  },
  glow: {
    _note: "Işıma gölge bulanıklığı değil radyal gradyandır: Compose'da drawCircle + Brush.radialGradient (renk → saydam). s = yıldızın çekirdek çapı (fields.*.coreDp).",
    star: cssv(".star .core", "box-shadow", "0 0 calc(var(--s) * 1.4) calc(var(--s) * .45) var(--g), 0 0 calc(var(--s) * 5) calc(var(--s) * 1.2) var(--g2)"),
    starRunning: cssv(".star.running .core", "box-shadow", "0 0 34px 12px var(--g), 0 0 90px 30px var(--g2)"),
    mainPill: cssv(".pill.main", "box-shadow", "0 0 26px -6px var(--c, var(--lav))"),
    mainAction: cssv(".act", "box-shadow", "0 0 30px -6px var(--c, var(--lav))"),
    outerGlowAlpha: jsv("app.js buildHome", app, '.replace(/[\\d.]+\\)$/, ".16)")', 0.16),
  },
  motion: {
    _easing: { standard: "cubic-bezier(.16,1,.3,1)", gather: "cubic-bezier(.5,0,.75,0)", fly: "cubic-bezier(.6,0,.2,1)" },
    pageEnter: { opacityMs: 320, transformMs: 420, fromScale: 1.04, css: cssv(".page", "transition", "opacity .32s ease, transform .42s cubic-bezier(.16,1,.3,1)") },
    pageExit: { opacityMs: 200, transformMs: 220, toScale: 0.98, css: cssv(".page.out", "transition-duration", ".2s, .22s") },
    sheet: { ms: 420, css: cssv(".sheet", "transition", "transform .42s cubic-bezier(.16,1,.3,1)") },
    holdToAct: { ms: jsv("app.js wireStar", app, "}, 700);", 700), note: "yıldıza basılı tutma; 0,7 sn ışık toplanır" },
    gather: { ms: 700, css: cssv(".star.charging .dust", "animation", "gather .7s cubic-bezier(.5,0,.75,0) forwards") },
    runningSpikes: { ms: 24000, css: cssv(".star.running .spikes", "animation", "turn 24s linear infinite"), note: "tek sürekli animasyon; yalnız ekran açıkken" },
    nightFalls: { ms: 1600, css: cssv(".night", "transition", "opacity 1.6s ease") },
    dawn: { ms: 3200, css: cssv(".dawn.go", "animation", "dawn 3.2s ease-out") },
    ripple: { ms: 900, css: cssv(".star .ripple.go", "animation", "ripple .9s ease-out") },
    starBorn: { ms: 1400, css: cssv(".star.born .core", "animation", "born 1.4s cubic-bezier(.16,1,.3,1)") },
    moodOpen: { opacityMs: 450, transformMs: 600, css: cssv("#mood", "transition", "opacity .45s ease, transform .6s cubic-bezier(.16,1,.3,1)") },
    moodFly: { ms: 800, css: cssv("#pick.fly", "transition", "transform .8s cubic-bezier(.6,0,.2,1), opacity .8s") },
    holdConfirm: { ms: [1400, 1600], css: cssv(".hold.on .fillh", "transition", "width var(--t, 1.4s) linear"), note: "geri alınamaz işlerde basılı tutarak onay" },
    switch: { ms: 300, css: cssv(".sw::after", "transition", "transform .3s cubic-bezier(.16,1,.3,1), background .25s, box-shadow .25s") },
    whisper: { ms: [250, 300], css: cssv(".whisper", "transition", "opacity .25s, transform .3s cubic-bezier(.16,1,.3,1)") },
    reducedMotion: "Android 'Animasyonları kaldır' açıkken hareketler kısa geçişe iner; renk ve parlaklık değişimleri kalır.",
  },
  haptics: {},
  sounds: {},
  durum: {},
  placement: {},
};

// haptics from app.js -> VibrationEffect.createWaveform(timings, amplitudes, -1); the first pair is a zero delay
const H = evalBlock(app, "Iz.haptics = {");
Object.entries(H).forEach(([k, p]) => {
  const timings = [0].concat(p.map((x) => x[0])), amplitudes = [0].concat(p.map((x, i) => (i % 2 ? 0 : x[1])));
  tokens.haptics[k] = { timings, amplitudes, kotlin: `VibrationEffect.createWaveform(longArrayOf(${timings.join(", ")}), intArrayOf(${amplitudes.join(", ")}), -1)` };
});
checks.push({ src: "app.js Iz.haptics (" + Object.keys(H).length + " desen)", ok: Object.keys(H).length >= 12 });

// sounds: the OGG files and their moments
const MOMENT = { tap: "dokunuş", tick: "basılı tutma başlangıcı, renk alanında gezinme, çark, onay dolarken", open: "sayfa, alt sayfa, bildirim çubuğu açılışı", back: "geri, kapat, geri al", save: "kayıt eklendi ya da güncellendi, kalem eklendi, izin verildi", delete: "kayıt silindi, basılı tutarak onaylanan silme", reject: "uyku sürerken kilitli alan, geçersiz form", done: "içe aktarma bitti, dışa aktarma paylaşıldı, yeni yıldız doğdu", start: "oturum başladı", end: "oturum bitti", mood: "ruh hali kaydedildi", notify: "bildirim, ses ayarının deneme sesi" };
const QUIET = jsv("core.js QUIET", core, 'const QUIET = new Set(["tap", "tick", "open", "back"]);', ["tap", "tick", "open", "back"]);
fs.readdirSync(path.join(__dirname, "sounds")).filter((f) => f.endsWith(".ogg")).sort().forEach((f) => {
  const k = f.replace(".ogg", "");
  tokens.sounds[k] = { file: "sounds/" + f, bytes: fs.statSync(path.join(__dirname, "sounds", f)).size, moment: MOMENT[k], touchSound: QUIET.includes(k) };
});
tokens.sounds._play = "SoundPool, AudioAttributes USAGE_MEDIA (telefonun medya ses düzeyi) × İz'in ses ayarı. 'Dokunuş sesleri' kapalıyken touchSound=true olanlar çalmaz.";

// Durum states from app.js STATES (architecture/status.md bölüm 4)
const S = evalBlock(app, "const STATES = {");
Object.entries(S).forEach(([k, v]) => (tokens.durum[k] = v.learn ? { ring: "dashed", note: "öğreniyor" } : v.none ? { ring: "solid", note: "veri yok" } : { color: "#" + v.c.map((x) => x.toString(16).padStart(2, "0")).join(""), brightness: v.l, alpha: +(0.4 + v.l * 0.6).toFixed(3), glowRadiusDp: +(6 + v.l * 22).toFixed(1), glowSpreadDp: +(1 + v.l * 8).toFixed(1) }));

// placement rule numbers from app.js
const band = evalBlock(app, "const BAND = {");
tokens.placement = { band, linkGapDp: jsv("app.js LINK_GAP", app, "const LINK_GAP = 40;", 40), rule: "design/iz2/README.md 'Yeni yıldızın yeri'" };

fs.writeFileSync(path.join(__dirname, "tokens.json"), JSON.stringify(tokens, null, 2) + "\n");

// ---------------------------------------------------------------- screens.md
const TRANS = [
  ["Gök", "Alan sayfası", "yıldıza dokunma", "pageEnter (sayfa %104'ten küçülerek belirir)"],
  ["Gök", "asıl eylem (oturum, su, kahve, ruh hali, kilo, kalış)", "yıldıza 0,7 sn basılı tutma", "gather, sonra start/end sesi ve titreşimi"],
  ["Gök", "Bağ ekranı", "bağ çizgisine dokunma", "pageEnter"],
  ["Alan sayfası", "Bağ ekranı", "'Bağlar' satırı", "pageEnter"],
  ["Sabah rengi ve gece", "Uyku ve günün ritmi", "ekranın altındaki satır", "pageEnter"],
  ["Gök", "Ayarlar", "ayar simgesi", "pageEnter"],
  ["Gök", "Durum", "'Durum' düğmesi", "pageEnter"],
  ["Gök", "Yeni alan", "boş 'Yeni alan' yıldızı", "pageEnter; oluşunca göğe dönüş ve starBorn"],
  ["Gök", "Bildirim çubuğu", "üst kenardan aşağı çekme", "sistem"],
  ["Ruh hali bildirimi", "Ruh hali girişi", "bildirime dokunma", "moodOpen"],
  ["Ruh hali girişi", "Gök", "Kaydet", "moodFly (renk ruh hali yıldızına uçar)"],
  ["Alan sayfası", "Kayıtlar", "'Kayıtlar' ya da liste simgesi", "pageEnter"],
  ["Alan sayfası", "Düzenleyici (alt sayfa)", "'Elle ekle'", "sheet"],
  ["Alan sayfası", "Aralık seç (alt sayfa)", "aralık çubuğu 'Aralık seç'", "sheet"],
  ["Kayıtlar", "Düzenleyici (alt sayfa)", "satıra dokunma", "sheet"],
  ["Düzenleyici", "Silme onayı (alt sayfa)", "'Sil'", "sheet; silinince 'geri al' fısıltısı (whisper)"],
  ["Yemek sayfası / yemek bitince", "Yemek girişi", "'Elle ekle' ya da oturum bitişi", "pageEnter"],
  ["Yemek girişi", "Katalog", "'Katalogdan ekle'", "pageEnter"],
  ["Katalog", "Birim ve miktar (alt sayfa)", "yemeğe dokunma", "sheet; 'Ekle' ile yemek girişine dönüş"],
  ["Ayarlar", "İçe aktar, Dışa aktar, Verileri sil, Yemek kataloğu, Bilgisayarla eşitleme, Claude köprüsü, İzinler, Alanlar", "satır", "pageEnter"],
  ["bilgisayardaki eşleştirme (USB, pair yazması)", "Bilgisayarla eşitleme (durum değişir)", "İz açıkken deneme turunun sonucu", "fısıltı; done sesi ve save titreşimi ya da reject sesi ve back titreşimi"],
  ["İçe aktar", "Dosya seçici (sistem) → Önizleme → İlerleme → Bitti", "seçenek, dosya, 'Ekle' ya da basılı tutarak 'Değiştir'", "pageEnter, holdConfirm"],
  ["İzinler", "Açıklama → sistemin izin ekranı", "eksik izin satırı, 'Devam'", "pageEnter, sistem"],
  ["herhangi bir sayfa", "bir önceki", "geri oku", "pageExit (back sesi)"],
];
const scr = window.IZ_SCREENS;
let md = "# Ekranlar ve geçişler\n\nBu dosya `node design/iz2/handoff/build.js` ile üretilir. Ekran listesi önizlemenin envanteridir (`constellation/inventory.js`); görüntüler bu dışa aktarımda yoktur; her ekran önizlemede `constellation/index.html#run=<kimlik>`.\n\n## Geçişler\n\n| Nereden | Nereye | Nasıl | Hareket (tokens.json motion) |\n|---|---|---|---|\n";
md += TRANS.map((t) => `| ${t.join(" | ")} |`).join("\n") + "\n\n## Ekranlar (" + scr.length + ")\n\n| Grup | Ekran | Kimlik | Kapsadığı iş |\n|---|---|---|---|\n";
md += scr.map((s) => `| ${s.group} | ${s.title} | \`${s.id}\` | ${s.covers} |`).join("\n") + "\n";
fs.writeFileSync(path.join(__dirname, "screens.md"), md);

// ---------------------------------------------------------------- report
const bad = checks.filter((c) => !c.ok);
console.log(`tokens.json: ${Object.keys(tokens).length} groups; checks ${checks.length - bad.length}/${checks.length} match the preview sources`);
console.log(`haptics ${Object.keys(tokens.haptics).length}, sounds ${Object.keys(tokens.sounds).length - 1}, durum states ${Object.keys(tokens.durum).length}, fields ${FIELDS.length}, screens ${scr.length}`);
bad.forEach((c) => console.log("MISMATCH " + c.src));
process.exit(bad.length ? 1 : 0);

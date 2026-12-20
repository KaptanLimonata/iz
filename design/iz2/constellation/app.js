/* İz 2 · Takımyıldız: the whole app as a clickable preview.
   Plain script for file://. State lives in memory (IzData); every add, edit and delete changes it.
   Gesture rule of the sky: tap opens the field's page, press-and-hold does the field's main action. */
(function () {
  "use strict";
  const $ = (s, r) => (r || document).querySelector(s);
  const $$ = (s, r) => [...(r || document).querySelectorAll(s)];
  const screen = $("#screen");
  const { FIELDS, LINKS, R, PASSIVE, PEDIT, LATENCY, NIGHT, D, dayKey } = IzData;
  const byK = Object.fromEntries(FIELDS.map((f) => [f.k, f]));
  const pad2 = (n) => String(n).padStart(2, "0");
  const hhmm = Iz.hhmm;
  const AY = ["Oca", "Şub", "Mar", "Nis", "May", "Haz", "Tem", "Ağu", "Eyl", "Eki", "Kas", "Ara"];
  const AYLAR = ["Ocak", "Şubat", "Mart", "Nisan", "Mayıs", "Haziran", "Temmuz", "Ağustos", "Eylül", "Ekim", "Kasım", "Aralık"];
  const shortDay = (d) => d.getDate() + " " + AY[d.getMonth()];
  const longDay = (d) => d.getDate() + " " + AYLAR[d.getMonth()];
  const durTxt = (min) => { min = Math.round(min); const h = Math.floor(min / 60); return h ? h + " sa " + pad2(min % 60) + " dk" : min + " dk"; };
  const mins = (a, b) => (b - a) / 60000;
  const mealKcal = (r) => (r.items || []).reduce((t, it) => t + (it.kcal || 0), 0);
  const mealWhat = (r) => (r.items || []).map((it) => it.name).join(", ");
  const itemLine = (it) => `${String(it.q).replace(".", ",")} ${IzData.UNITS[it.u] || it.u} ${it.name.toLocaleLowerCase("tr")}${it.g ? " ≈ " + it.g + " g" : ""} ≈ ${it.kcal} kcal`;
  // A day value of a field the user defined, by its type (tracking.md bölüm 1, "Günlük").
  const dayFmt = (f, v) => f.type === "Süre" ? durTxt(v) : f.type === "Puan" ? v + " / 5" : f.type === "Evet/Hayır" ? (v ? "yapıldı" : "yapılmadı") : f.type === "Seçim" ? String(v) : v + " " + f.unit;
  const sameDay = (a, b) => a.getFullYear() === b.getFullYear() && a.getMonth() === b.getMonth() && a.getDate() === b.getDate();
  const esc = (t) => String(t).replace(/[&<>"]/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" })[c]);

  const st = {
    running: {},
    perms: { notifications: true, exact: true, activity: false, activityDenied: false, usage: false, notifAccess: false, hc: { steps: true, sleep: true, bg: false } },
    askedActivity: true, // the preview starts as an app in use; flow "fresh" shows the first-launch ask
    moodNotif: true,
    bridge: { last: new Date(2026, 11, 17, 16, 40) },
    extraRows: 0,
  };
  window.IzState = st;

  Iz.sounds("sounds/", ["tap", "tick", "open", "back", "save", "delete", "reject", "done", "start", "end", "mood", "notify"]);
  // [ms, amplitude] pairs, odd entries are pauses (README "Titreşim").
  Iz.haptics = {
    tap: [[8, 60]], tick: [[4, 40]], open: [[12, 80]], back: [[6, 40]], charge: [[10, 50]],
    save: [[14, 120], [40, 0], [22, 170]],
    delete: [[40, 200], [60, 0], [18, 90]],
    done: [[20, 120], [50, 0], [20, 160], [50, 0], [40, 230]],
    start: [[18, 90], [70, 0], [26, 160], [70, 0], [60, 255]],
    end: [[60, 220], [90, 0], [26, 120], [90, 0], [14, 60]],
    mood: [[30, 150], [50, 0], [120, 60]],
    notify: [[40, 180], [120, 0], [40, 180]],
    reject: [[14, 200], [50, 0], [14, 200]],
    holdfill: [[10, 40]],
  };
  const fx = (name) => { Iz.play(name); Iz.haptic(name); };
  // Every delayed UI step goes through later(), so a reset (desk button) cancels what an earlier path left pending.
  const timers = new Set();
  const later = (fn, ms) => { const t = setTimeout(() => { timers.delete(t); fn(); }, ms); timers.add(t); return t; };

  // ================================================================== sky
  let skyURL = "";
  (function sky() {
    const cv = $("#sky"), c = cv.getContext("2d");
    const g = c.createLinearGradient(0, 0, 0, 904);
    g.addColorStop(0, "#08061a"); g.addColorStop(0.55, "#05040b"); g.addColorStop(1, "#030308");
    c.fillStyle = g; c.fillRect(0, 0, 407, 904);
    const neb = (x, y, r, col) => { const n = c.createRadialGradient(x, y, 0, x, y, r); n.addColorStop(0, col); n.addColorStop(1, "rgba(0,0,0,0)"); c.fillStyle = n; c.fillRect(0, 0, 407, 904); };
    neb(300, 170, 260, "rgba(90,70,190,.16)"); neb(60, 560, 240, "rgba(40,110,150,.10)"); neb(250, 820, 200, "rgba(120,80,170,.08)");
    let s = 977; const r = () => ((s = (s * 16807) % 2147483647) / 2147483647);
    for (let i = 0; i < 420; i++) {
      const x = r() * 407, y = r() * 904, m = Math.pow(r(), 3);
      c.fillStyle = `rgba(${220 + r() * 35},${215 + r() * 30},255,${0.15 + m * 0.7})`;
      c.beginPath(); c.arc(x, y, 0.3 + m * 1.1, 0, 7); c.fill();
    }
    const d = document.createElement("canvas"); d.width = 407; d.height = 904;
    const dc = d.getContext("2d"); dc.drawImage(cv, 0, 0); dc.fillStyle = "rgba(6,5,12,.62)"; dc.fillRect(0, 0, 407, 904);
    skyURL = d.toDataURL("image/jpeg", 0.8);
  })();

  // ================================================================== placement rule for new stars
  // README "Yeni yıldızın yeri". Candidates: a hex lattice over the sky band; a candidate is free when
  // its star and label boxes clear every placed star and label; the free candidate farthest from its
  // nearest star wins (ties: higher, then more to the left). No free candidate: the band grows a row.
  // The band starts below the Durum button and ends where a label (50 below its star) would reach the passive title at 640.
  const BAND = { x0: 44, x1: 363, y0: 196, y1: 584, row: 58, col: 74, minDist: 70 };
  let passiveShift = 0;
  const labelW = (f) => Math.max(46, f.name.length * 7.4 + 14);
  const boxes = (f) => {
    const w = labelW(f), extra = f.kind === "mood" ? 48 : 0;
    return [{ x0: f.x - 14, x1: f.x + 14, y0: f.y - 14, y1: f.y + 14 }, { x0: f.x - w / 2, x1: f.x + w / 2, y0: f.y + 16, y1: f.y + 50 + extra }];
  };
  const hit = (a, b) => a.x0 < b.x1 && b.x0 < a.x1 && a.y0 < b.y1 && b.y0 < a.y1;
  // Distance from a point to a segment: a new star must keep off the link lines (they are touch targets).
  const segDist = (x, y, a, b) => { const dx = b[0] - a[0], dy = b[1] - a[1], t = Math.max(0, Math.min(1, ((x - a[0]) * dx + (y - a[1]) * dy) / (dx * dx + dy * dy))); return Math.hypot(x - a[0] - t * dx, y - a[1] - t * dy); };
  const LINK_GAP = 40; // a star's touch box reaches 38 from its centre
  const linkSegs = () => LINKS.filter((l) => l.line !== false).map((l) => [byK[l.a], byK[l.b]]).filter(([a, b]) => a && b && a.x && b.x).map(([a, b]) => [[a.x, a.y + (a.kind === "passive" ? passiveShift : 0)], [b.x, b.y + (b.kind === "passive" ? passiveShift : 0)]]);
  function placeStar(nf) {
    const placed = FIELDS.filter((f) => f.kind !== "passive" && f !== nf && f.x);
    for (;;) {
      let best = null;
      for (let r = 0; BAND.y0 + r * BAND.row <= BAND.y1; r++) {
        const y = BAND.y0 + r * BAND.row;
        for (let x = BAND.x0 + (r % 2 ? BAND.col / 2 : 0); x <= BAND.x1; x += BAND.col) {
          const c = { x, y, name: nf.name, kind: nf.kind };
          const cb = boxes(c);
          let ok = !linkSegs().some(([a, b]) => segDist(x, y, a, b) < LINK_GAP), md = 1e9;
          for (const p of placed) {
            const d = Math.hypot(p.x - x, p.y - y); md = Math.min(md, d);
            if (d < BAND.minDist) { ok = false; break; }
            const pb = boxes(p);
            if (cb.some((a) => pb.some((b) => hit(a, b)))) { ok = false; break; }
          }
          if (ok && (!best || md > best.md + 0.5)) best = { x, y, md };
        }
      }
      if (best) { nf.x = best.x; nf.y = best.y; return best; }
      BAND.y1 += BAND.row; passiveShift += BAND.row;
    }
  }
  FIELDS.filter((f) => f.kind !== "passive" && !f.x).forEach(placeStar);
  const addStar = { k: "_add", name: "Yeni alan", kind: "add", s: 0 };
  function placeAddStar() { addStar.x = 0; addStar.y = 0; placeStar(addStar); }

  // ================================================================== home
  const homeIn = $("#homeIn");
  function passiveY(f) { return f.y + passiveShift; }
  function lastMood() { const m = R.mood.find((r) => sameDay(r.start, Iz.clock) || (wakeDay() && r.start >= wakeDay())); return m ? m.mood : null; }
  function wakeDay() { const s = R.sleep.find((r) => isMain(r) && r.end <= Iz.clock); return s ? s.end : null; }
  function todayRhythm() {
    const W = wakeDay();
    const list = R.mood.filter((r) => W && r.start >= W).slice().reverse();
    const out = [null, null, null, null];
    list.forEach((r) => { if (r.slot != null && r.slot < 4) out[r.slot] = r.mood; });
    return out;
  }
  function todayWater() { return R.water.filter((r) => sameDay(r.start, Iz.clock)).reduce((s, r) => s + r.ml, 0); }
  // A corrected passive day keeps the source value beside it; the shown value is the correction.
  const pkey = (k, x) => k + "|" + dayKey(x[0]);
  const pv = (k, x) => (PEDIT[pkey(k, x)] ? PEDIT[pkey(k, x)].v : x[1]);
  function passiveToday(k) { const a = PASSIVE[k][PASSIVE[k].length - 1]; return [a[0], pv(k, a), a[2]]; }
  function subText(f) {
    const run = st.running[f.k];
    if (run) return f.run + " · " + hhmm(run) + "'den beri";
    if (st.running.sleep && f.k !== "sleep" && f.kind !== "passive") return "uykudan sonra";
    if (f.k === "sleep") { const s = R.sleep.find(isMain); return s ? "yatakta " + durTxt(bedMin(s)) : ""; }
    if (f.kind === "mood") return todayRhythm().some(Boolean) ? "bugünün ritmi" : "bugün henüz yok";
    if (f.kind === "water") return todayWater().toLocaleString("tr-TR") + " ml";
    if (f.kind === "location") { const l = R.location.find((r) => r.start <= Iz.clock) || R.location[0]; return l ? l.ilce + ", " + l.il : ""; }
    if (f.kind === "weight") { const w = R.weight[0]; return w ? w.kg.toLocaleString("tr-TR") + " kg" : "ölçüm yok"; }
    if (f.kind === "daily") { const c = R[f.k].find((r) => sameDay(r.start, Iz.clock)); return c ? dayFmt(f, c.value) : "bugün yok"; }
    if (f.kind === "passive") {
      const v = passiveToday(f.k);
      if (f.k === "screen") return durTxt(v[1]);
      return v[1].toLocaleString("tr-TR");
    }
    const today = R[f.k].filter((r) => sameDay(r.start, Iz.clock) && r.end).reduce((s, r) => s + mins(r.start, r.end), 0);
    if (f.k === "meal") return R.meal.filter((r) => sameDay(r.start, Iz.clock)).length + " öğün";
    return today ? "bugün " + durTxt(today) : "bugün yok";
  }

  function buildHome() {
    placeAddStar();
    homeIn.style.minHeight = 904 + passiveShift + "px";
    const all = FIELDS.concat([addStar]);
    const pos = (f) => [f.x, f.kind === "passive" ? passiveY(f) : f.y];
    let svg = `<svg width="407" height="${904 + passiveShift}">`;
    LINKS.filter((l) => l.line !== false).forEach((l) => {
      const [x1, y1] = pos(byK[l.a]), [x2, y2] = pos(byK[l.b]);
      svg += `<line data-link="${l.id}" x1="${x1}" y1="${y1}" x2="${x2}" y2="${y2}"/><line class="hit" data-hit="${l.id}" x1="${x1}" y1="${y1}" x2="${x2}" y2="${y2}"/>`;
    });
    $("#links").innerHTML = svg + "</svg>";
    $("#links").style.height = 904 + passiveShift + "px";
    $("#stars").innerHTML = all.map((f) => {
      const [x, y] = pos(f);
      return `<div class="star${f.kind === "passive" ? " passive" : ""}${f.kind === "add" ? " addstar" : ""}" data-k="${f.k}" style="left:${x}px;top:${y}px;--s:${f.s}px;--c:${f.c || "#fff"};--g:${f.g || "rgba(255,255,255,.3)"};--g2:${(f.g || "rgba(0,0,0,0)").replace(/[\d.]+\)$/, ".16)")}">
        <div class="spikes"><i></i><i></i><i></i><i></i></div>
        ${Array.from({ length: 10 }, (_, i) => `<span class="dust" style="--a:${i * 36}deg;animation-delay:${(i % 5) * 0.04}s"></span>`).join("")}
        <div class="ripple"></div><div class="core"></div>
        <div class="label"><b>${esc(f.name)}</b><span></span>${f.k === "sleep" ? '<span class="l2"></span>' : ""}</div>
        ${f.kind === "mood" ? '<div class="rhythm"><i></i><i></i><i></i><i></i></div>' : ""}
      </div>`;
    }).join("");
    const pt = $("#passiveTitle"); pt.style.top = 640 + passiveShift + "px";
    $$(".star").forEach(wireStar);
    $$("#links line.hit").forEach((l) => l.addEventListener("click", () => { fx("open"); push("link", { id: l.dataset.hit }); }));
    renderHome();
  }

  function renderHome() {
    $("#today").textContent = Iz.dateText(Iz.clock);
    const sleeping = !!st.running.sleep;
    screen.classList.toggle("sleeping", sleeping);
    FIELDS.forEach((f) => {
      const el = $(`.star[data-k="${f.k}"]`);
      if (!el) return;
      el.classList.toggle("running", !!st.running[f.k]);
      el.classList.toggle("locked", sleeping && f.k !== "sleep" && f.kind !== "passive");
      $(".label span", el).textContent = subText(f);
      const s2 = $(".label span.l2", el);
      if (s2) { const sl = R.sleep.find(isMain); s2.textContent = st.running.sleep || !sl ? "" : sl.watch ? "uyku " + durTxt(asleepMin(sl)) : "uyku: saat verisi yok"; }
      if (f.kind === "mood") {
        const m = lastMood();
        el.style.setProperty("--c", m ? Iz.moodCss(m[0], m[1]) : "transparent");
        el.style.setProperty("--g", m ? Iz.moodCss(m[0], m[1], 0.55) : "rgba(0,0,0,0)");
        el.style.setProperty("--g2", m ? Iz.moodCss(m[0], m[1], 0.16) : "rgba(0,0,0,0)");
        $(".core", el).classList.toggle("hollow", !m);
        const rh = todayRhythm();
        $$(".rhythm i", el).forEach((d, i) => { const q = rh[i]; d.style.background = q ? Iz.moodCss(q[0], q[1]) : "transparent"; d.style.borderColor = q ? "transparent" : "rgba(236,235,245,.3)"; });
      }
    });
    const lit = (k) => !!st.running[k] || byK[k].kind === "passive" || (k === "mood" && todayRhythm().some(Boolean)) || R[k].some((r) => sameDay(r.start, Iz.clock));
    $$("#links line[data-link]").forEach((l) => { const L = LINKS.find((x) => x.id === l.dataset.link); l.classList.toggle("lit", lit(L.a) && lit(L.b)); });
    const ad = $('.star[data-k="_add"]'); if (ad) $(".label span", ad).textContent = "";
  }

  let whisperT = null;
  function whisper(html, ms) {
    const w = $("#whisper"); w.innerHTML = "<span>" + html + "</span>"; w.classList.add("on");
    clearTimeout(whisperT); whisperT = later(() => w.classList.remove("on"), ms || 2400);
  }

  function wireStar(el) {
    const k = el.dataset.k;
    let holdT = null, held = false, down = false;
    el.addEventListener("pointerdown", (e) => {
      e.preventDefault(); held = false; down = true;
      if (k === "_add") return;
      const f = byK[k];
      if (f.kind === "passive") return;
      if (st.running.sleep && k !== "sleep") return;
      el.classList.add("charging"); Iz.play("tick"); Iz.haptic("charge");
      holdT = later(() => { held = true; el.classList.remove("charging"); mainAction(k, el); }, 700);
    });
    const cancel = () => { clearTimeout(holdT); el.classList.remove("charging"); };
    el.addEventListener("pointerleave", () => { cancel(); down = false; });
    el.addEventListener("pointerup", () => {
      cancel();
      if (!down || held) return;
      down = false;
      if (k === "_add") { fx("open"); return push("newField"); }
      const f = byK[k];
      if (st.running.sleep && k !== "sleep" && f.kind !== "passive") { fx("reject"); return whisper("Uyku sürerken " + f.name.toLowerCase() + " kaydedilmez"); }
      fx("open"); push("field", { k });
    });
  }

  function ripple(k) { const r = $(`.star[data-k="${k}"] .ripple`); if (!r) return; r.classList.remove("go"); void r.offsetWidth; r.classList.add("go"); }
  function mainAction(k) {
    const f = byK[k];
    if (f.kind === "session") return st.running[k] ? endSession(k) : startSession(k);
    if (f.kind === "mood") return openMood();
    if (f.kind === "water") { addWater(200); return; }
    if (f.kind === "daily" && f.type === "Evet/Hayır") {
      let c = R[k].find((r) => sameDay(r.start, Iz.clock));
      if (!c) { c = { id: IzData.newId(), start: new Date(Iz.clock), value: 0, by: "user", src: "manual", note: "" }; R[k].unshift(c); }
      c.value = c.value ? 0 : 1; fx(c.value ? "save" : "back"); ripple(k); refresh();
      return whisper(f.name + ": bugün " + (c.value ? "yapıldı" : "yapılmadı"));
    }
    if (f.kind === "daily" && f.type !== "Sayı") { const c = R[k].find((r) => sameDay(r.start, Iz.clock)); return editSheet(k, c ? c.id : null); }
    if (f.kind === "daily") {
      let c = R[k].find((r) => sameDay(r.start, Iz.clock));
      if (c) c.value++; else { c = { id: IzData.newId(), start: new Date(Iz.clock), value: 1, by: "user", src: "manual", note: "" }; R[k].unshift(c); }
      fx("save"); ripple(k); refresh();
      whisper("1 " + f.unit + " eklendi <u data-undo>geri al</u>", 3000);
      $("#whisper [data-undo]").onclick = () => { c.value--; if (!c.value) R[k].splice(R[k].indexOf(c), 1); fx("back"); refresh(); $("#whisper").classList.remove("on"); };
      return;
    }
    if (f.kind === "location") return editSheet("location", null);
    if (f.kind === "weight") return editSheet("weight", null);
  }
  function addWater(ml) {
    const rec = { id: IzData.newId(), start: new Date(Iz.clock), ml, by: "user", src: "manual", note: "" };
    R.water.unshift(rec); fx("save"); ripple("water"); refresh();
    whisper(ml + " ml su eklendi <u data-undo>geri al</u>", 3200);
    $("#whisper [data-undo]").onclick = () => { R.water.splice(R.water.indexOf(rec), 1); fx("back"); refresh(); $("#whisper").classList.remove("on"); };
  }

  function startSession(k) {
    if (k === "sleep") Object.keys(st.running).forEach((o) => endQuiet(o));
    st.running[k] = new Date(Iz.clock);
    fx("start"); Iz.log("oturum başladı · " + byK[k].name); refresh();
    if (k === "sleep" && !st.askedActivity) { st.askedActivity = true; later(askActivity, 1400); }
  }
  // : the activity permission is asked at the first "Yattım"; refused, sleep goes on with significant motion only.
  function askActivity() {
    openSheet(`<h2>Gece adımlarını da kaydedeyim mi?</h2><div class="meta">Fiziksel aktivite izni</div><div class="note" style="margin-top:12px;font-size:14px">Uyku sürerken telefonun adım olaylarını da kaydedersem gece kalktığın anlar uykunun içinde görünür. Yalnız uyku sürerken, yalnız olayın zamanı; veri yalnız senin bilgisayarına gider.</div><div class="row2"><button class="act ghost" data-act="later">Şimdi değil</button><button class="act" data-act="go">Devam</button></div>`, (sh) => {
      fx("open");
      $("[data-act=later]", sh).addEventListener("click", () => { closeSheet(); Iz.play("back"); whisper("Gece yalnız telefonun büyük hareketleriyle kaydedilecek", 3200); });
      $("[data-act=go]", sh).addEventListener("click", () => { closeSheet(); systemPerm("activity", true); });
    });
  }
  function endQuiet(k) {
    const from = st.running[k]; delete st.running[k];
    if (mins(from, Iz.clock) < 1) return null; // mis-tap rule (tracking.md bölüm 2): same minute is deleted
    const rec = { id: IzData.newId(), start: from, end: new Date(Iz.clock), by: "user", src: "manual", note: "" };
    if (k === "meal") rec.items = [];
    R[k].unshift(rec); return rec;
  }
  function endSession(k) {
    const rec = endQuiet(k);
    if (!rec) {
      // tracking.md bölüm 2: ended within the same minute -> mis-tap, deleted; said quietly, not celebrated
      Iz.play("back"); Iz.haptic("tap"); refresh();
      Iz.log("oturum bitti · " + byK[k].name + " · aynı dakika, silindi");
      return whisper("Aynı dakika içinde bitti: yanlış dokunuş sayıldı, kaydedilmedi", 3200);
    }
    fx("end");
    if (k === "sleep") { const d = $("#dawn"); d.classList.remove("go"); void d.offsetWidth; d.classList.add("go"); }
    Iz.log("oturum bitti · " + byK[k].name + " · " + durTxt(mins(rec.start, rec.end)));
    refresh();
    if (k === "meal") later(() => editSheet("meal", rec.id), 500);
  }

  // ================================================================== page stack
  const stack = [];
  const SCREENS = {};
  function push(name, params) {
    const el = document.createElement("div");
    el.className = "page"; el.dataset.screen = name;
    $("#stack").appendChild(el);
    const pg = { name, params: params || {}, el };
    stack.push(pg);
    renderPage(pg);
    requestAnimationFrame(() => requestAnimationFrame(() => el.classList.add("in")));
    return pg;
  }
  function pop(silent) {
    const pg = stack.pop(); if (!pg) return;
    if (!silent) fx("back");
    pg.el.classList.remove("in"); pg.el.classList.add("out");
    later(() => pg.el.remove(), 260);
    refresh();
  }
  function home() { while (stack.length) { const pg = stack.pop(); pg.el.remove(); } closeSheet(); closeMood(); refresh(); }
  function renderPage(pg) {
    const s = SCREENS[pg.name](pg.params, pg);
    const scroll = pg.el.querySelector(".pc") ? pg.el.querySelector(".pc").scrollTop : 0;
    pg.el.innerHTML = `<div class="pbg" style="background-image:url(${skyURL})"></div>
      <header class="ph"><button class="ibtn" data-back aria-label="Geri">${ICON.back}</button><h1>${s.title}${s.sub ? `<small>${s.sub}</small>` : ""}</h1><div class="pr">${s.right || ""}</div></header>
      <div class="pc">${s.body}</div>`;
    $("[data-back]", pg.el).addEventListener("click", () => pop());
    if (s.mount) s.mount(pg.el, pg);
    pg.el.querySelector(".pc").scrollTop = scroll;
  }
  function refresh() { renderHome(); stack.forEach(renderPage); }

  const ICON = {
    back: '<svg viewBox="0 0 24 24"><path d="M15 5l-7 7 7 7" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"/></svg>',
    gear: '<svg viewBox="0 0 24 24"><circle cx="12" cy="12" r="3.2" fill="none" stroke="currentColor" stroke-width="1.4"/><path d="M12 2.8v3M12 18.2v3M2.8 12h3M18.2 12h3M5.5 5.5l2.1 2.1M16.4 16.4l2.1 2.1M5.5 18.5l2.1-2.1M16.4 7.6l2.1-2.1" stroke="currentColor" stroke-width="1.4" stroke-linecap="round"/></svg>',
    plus: '<svg viewBox="0 0 24 24"><path d="M12 5v14M5 12h14" stroke="currentColor" stroke-width="1.6" stroke-linecap="round"/></svg>',
    list: '<svg viewBox="0 0 24 24"><path d="M8 7h11M8 12h11M8 17h11" stroke="currentColor" stroke-width="1.5" stroke-linecap="round"/><circle cx="4.5" cy="7" r="1.2" fill="currentColor"/><circle cx="4.5" cy="12" r="1.2" fill="currentColor"/><circle cx="4.5" cy="17" r="1.2" fill="currentColor"/></svg>',
  };
  const fieldVars = (f) => `--c:${f.c};--g:${f.g};--g2:${f.g.replace(/[\d.]+\)$/, ".16)")}`;
  const SPARK = '<svg class="spark" viewBox="0 0 10 10"><path d="M5 0C5.5 3.3 6.7 4.5 10 5C6.7 5.5 5.5 6.7 5 10C4.5 6.7 3.3 5.5 0 5C3.3 4.5 4.5 3.3 5 0Z" fill="currentColor"/></svg>';
  const editMark = (r) => r.edit ? `<span class="by-claude" title="Claude düzeltti" aria-label="Claude düzeltti">${SPARK}</span>` : "";
  const byMark = (r) => r.edit ? editMark(r) : r.by === "claude" ? `<span class="by-claude" title="Claude ekledi" aria-label="Claude ekledi">${SPARK}</span>` : r.src === "import" ? "içe aktarıldı" : "";

  // ================================================================== charts (inline SVG, no namespace needed in HTML)
  function lineChart(vals0, color, fmt, h) {
    h = h || 130;
    const wk = weekly(vals0), vals = wk.vals;
    if (vals.length < 2) return `<div class="empty">Bu aralıkta veri yok.</div>`;
    const W = 371, pad = 14, max = Math.max(...vals.map((v) => v[1])) * 1.1 || 1;
    const X = (i) => pad + (i * (W - 2 * pad)) / (vals.length - 1), Y = (v) => h - 22 - (v / max) * (h - 44);
    let s = `<svg class="chart" viewBox="0 0 ${W} ${h}" height="${h}">`;
    s += `<polyline points="${vals.map((v, i) => X(i) + "," + Y(v[1])).join(" ")}" fill="none" stroke="${color}" stroke-opacity=".45" stroke-width="1"/>`;
    vals.forEach((v, i) => { const last = i === vals.length - 1; s += `<circle cx="${X(i)}" cy="${Y(v[1])}" r="${last ? 4.5 : 2.6}" fill="${color}" style="filter:drop-shadow(0 0 ${last ? 6 : 3}px ${color})"/>`; });
    const mi = vals.reduce((b, v, i) => (v[1] > vals[b][1] ? i : b), 0);
    s += `<text x="${X(mi)}" y="${Y(vals[mi][1]) - 9}" text-anchor="middle">${fmt(vals[mi][1])}</text>`;
    s += `<text x="${X(0)}" y="${h - 4}" text-anchor="start">${vals[0][0]}</text><text x="${X(vals.length - 1)}" y="${h - 4}" text-anchor="end">${vals[vals.length - 1][0]}</text>`;
    if (wk.weekly) s += `<text x="${W / 2}" y="${h - 4}" text-anchor="middle">haftalık ortalama</text>`;
    return s + "</svg>";
  }
  const MAIN_SLEEP = 180; // tracking.md bölüm 4 mainSleepMinutes (örnek 180); shorter sleeps are naps
  const isMain = (r) => r.end && mins(r.start, r.end) >= MAIN_SLEEP;
  // "Yattım"/"Kalktım" is time in bed; the sleep itself (and its stages) comes from the watch.
  const bedMin = (r) => mins(r.start, r.end);
  const asleepMin = (r) => (r.watch ? mins(r.watch.start, r.watch.end) - (r.watch.awake || 0) : null);
  // (tracking.md "Telafi uykusu"): a main sleep that starts at least RECOVERY_H hours after the previous
  // completed sleep ended is a recovery sleep; it stays out of the averages and is shown apart.
  const RECOVERY_H = 24;
  const isRecovery = (r) => {
    if (!isMain(r)) return false;
    const prev = R.sleep.find((o) => o !== r && o.end && o.end <= r.start);
    return !!prev && mins(prev.end, r.start) >= RECOVERY_H * 60;
  };
  function nightBeams(pg) {
    // y axis: 20:00 at the top to 12:00 at the bottom (16 h); a night is a beam from bed to wake.
    const W = 371, H = 230, top = 10, bot = 196, x0 = 30;
    const Y = (d) => { let h = d.getHours() + d.getMinutes() / 60; if (h < 12) h += 24; return top + ((h - 20) / 16) * (bot - top); };
    let nights = R.sleep.filter((r) => (isMain(r) || r.flagged) && inRange(pg, r.end || r.start)).reverse();
    if (!nights.length) return `<div class="empty">Bu aralıkta uyku yok.</div>`;
    let weeklyB = false;
    if (nights.length > WEEKLY_AFTER) {
      // one beam per week: mean bed and wake on the noon-based axis, mean latency
      weeklyB = true;
      const noon = (d) => (d.getHours() * 60 + d.getMinutes() - 720 + 1440) % 1440, full = nights.filter((r) => r.end), wk = [];
      for (let i = 0; i < full.length; i += 7) {
        if (!full.slice(i, i + 7).some((r) => !isRecovery(r))) continue;
        const g = full.slice(i, i + 7).filter((r) => !isRecovery(r)), b = g.reduce((t, r) => t + noon(r.start), 0) / g.length, e = g.reduce((t, r) => t + noon(r.end), 0) / g.length;
        const at = (m) => new Date(2026, 0, 1, 12, Math.round(m));
        const lats = g.map((r) => LATENCY[dayKey(r.end)]).filter((v) => v != null);
        const ws = g.filter((r) => r.watch), wb = ws.length ? ws.reduce((t, r) => t + noon(r.watch.start), 0) / ws.length : null, we = ws.length ? ws.reduce((t, r) => t + noon(r.watch.end), 0) / ws.length : null;
        wk.push({ start: at(b), end: at(e), label: g[0].end, lat: lats.length ? lats.reduce((t, v) => t + v, 0) / lats.length : null, wk: ws.length ? { start: at(wb), end: at(we) } : null });
      }
      nights = wk;
    }
    const cw = (W - x0 - 6) / nights.length, bw = Math.max(2, Math.min(6, cw * 0.55));
    let s = `<svg class="chart" viewBox="0 0 ${W} ${H}" height="${H}"><defs><linearGradient id="bm" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#d4ceff" stop-opacity=".25"/><stop offset="1" stop-color="#d4ceff" stop-opacity=".95"/></linearGradient></defs>`;
    [["22", 22], ["02", 26], ["06", 30], ["10", 34]].forEach(([t, h]) => { const y = top + ((h - 20) / 16) * (bot - top); s += `<line x1="${x0}" x2="${W}" y1="${y}" y2="${y}" stroke="rgba(220,215,255,.07)"/><text x="0" y="${y + 4}">${t}</text>`; });
    nights.forEach((r, i) => {
      const cx = x0 + cw * i + cw / 2, y1 = Y(r.start);
      if (!r.end) { s += `<line x1="${cx}" x2="${cx}" y1="${y1}" y2="${y1 + 50}" stroke="#ffd9a8" stroke-dasharray="3 3" stroke-width="2"/><text x="${cx}" y="${H - 18}" text-anchor="middle" style="fill:#ffd9a8">?</text>`; }
      else {
        const y2 = Y(r.end);
        // in bed: a faint beam; asleep (watch): the bright beam inside it; no watch: the faint beam only
        s += `<rect x="${cx - bw / 2}" y="${y1}" width="${bw}" height="${y2 - y1}" rx="${bw / 2}" fill="rgba(212,206,255,.16)" stroke="rgba(212,206,255,.3)" stroke-width=".6"/>`;
        const w = r.label ? r.wk : r.watch;
        if (w) s += `<rect x="${cx - bw / 2}" y="${Y(w.start)}" width="${bw}" height="${Y(w.end) - Y(w.start)}" rx="${bw / 2}" fill="url(#bm)"/>`;
        s += `<circle cx="${cx}" cy="${y2}" r="3" fill="#fff" style="filter:drop-shadow(0 0 4px #d4ceff)"/>`;
        if (!r.label && isRecovery(r)) s += `<circle cx="${cx}" cy="${y1 - 7}" r="2.6" fill="#ffd9a8"/>`;
      }
      const lab = weeklyB ? r.label : r.end || r.start;
      if (i % Math.max(2, Math.ceil(nights.length / 8)) === 0 || i === nights.length - 1) s += `<text x="${cx}" y="${H - 4}" text-anchor="middle">${weeklyB ? shortDay(lab) : lab.getDate()}</text>`;
    });
    if (weeklyB) s += `<text x="${W - 4}" y="10" text-anchor="end">haftalık</text>`;
    return s + "</svg>";
  }
  function rhythmGrid(pg) {
    const rows = [], days = rangeDays(pg).reverse();
    if (days.length <= 31) days.forEach((day) => {
      const slots = [null, null, null, null]; onDay(R.mood, day).forEach((r) => r.slot != null && (slots[r.slot] = r.mood));
      rows.push([shortDay(day), slots]);
    });
    else for (let i = 0; i < days.length; i += 7) {
      // a week per row: the mean colour of each rhythm slot over the week's days
      const acc = [[], [], [], []];
      days.slice(i, i + 7).forEach((day) => onDay(R.mood, day).forEach((r) => r.slot != null && acc[r.slot].push(r.mood)));
      rows.push([shortDay(days[Math.min(i + 6, days.length - 1)]) + "+", acc.map((l) => (l.length ? [l.reduce((t, m) => t + m[0], 0) / l.length, l.reduce((t, m) => t + m[1], 0) / l.length] : null))]);
    }
    return '<div class="card" style="padding:10px 14px">' + rows.map(([d, sl]) => {
      const got = sl.filter(Boolean), av = got.length ? [got.reduce((s, m) => s + m[0], 0) / got.length, got.reduce((s, m) => s + m[1], 0) / got.length] : null;
      return `<div style="display:flex;align-items:center;gap:12px;height:30px"><span style="width:44px;font-size:12px;color:var(--dim)">${d}</span>${sl.map((m) => `<i style="width:16px;height:16px;border-radius:50%;${m ? `background:${Iz.moodCss(m[0], m[1])};box-shadow:0 0 10px ${Iz.moodCss(m[0], m[1], 0.5)}` : "border:1px dashed rgba(236,235,245,.2)"}"></i>`).join('<b style="width:14px;height:1px;background:rgba(220,215,255,.12)"></b>')}<span style="flex:1"></span>${av ? `<i title="günün ortalama rengi" style="width:22px;height:22px;border-radius:50%;background:${Iz.moodCss(av[0], av[1])}"></i>` : ""}</div>`;
    }).join("") + "</div>";
  }
  function avgMood(pg) {
    const list = R.mood.filter((r) => inRange(pg, r.start));
    if (!list.length) return [0, 0];
    return [list.reduce((s, r) => s + r.mood[0], 0) / list.length, list.reduce((s, r) => s + r.mood[1], 0) / list.length];
  }
  function stagesBar() {
    const tot = NIGHT.stages.reduce((s, x) => s + x[1], 0);
    const col = { hafif: "rgba(207,200,255,.45)", derin: "#8f84ff", REM: "#d4ceff", "uyanık": "#ffd9a8" };
    return `<div style="display:flex;height:16px;border-radius:8px;overflow:hidden">${NIGHT.stages.map(([s, m]) => `<i style="width:${(m / tot) * 100}%;background:${col[s]}"></i>`).join("")}</div>
      <div style="display:flex;gap:12px;margin-top:8px;font-size:11.5px;color:var(--dim)">${Object.entries(col).map(([k, c]) => `<span><i style="display:inline-block;width:8px;height:8px;border-radius:50%;background:${c};margin-right:5px"></i>${k}</span>`).join("")}</div>`;
  }

  // ================================================================== field page
  const onDay = (list, d) => list.filter((r) => sameDay(r.start, d));
  // ------------------------------------------------------------------ date range of a chart
  const TODAY0 = new Date(2026, 11, 17);
  function earliest() { let m = TODAY0; Object.values(R).forEach((l) => l.forEach((r) => { if (r.start < m) m = r.start; })); return new Date(m.getFullYear(), m.getMonth(), m.getDate()); }
  function rangeOf(pg) { return (pg && pg.params.range) || { from: new Date(2026, 11, 4), to: TODAY0, label: "14 gün" }; }
  function rangeDays(pg) { const { from, to } = rangeOf(pg), out = []; for (let d = new Date(from); d <= to; d = new Date(d.getFullYear(), d.getMonth(), d.getDate() + 1)) out.push(d); return out; }
  function rangeVals(pg, fn) { return rangeDays(pg).map((d) => [shortDay(d), fn(d)]); }
  // A range longer than WEEKLY_AFTER days draws one point per week (the mean of its days, empty days left out).
  const WEEKLY_AFTER = 45;
  function weekly(vals) {
    if (vals.length <= WEEKLY_AFTER) return { vals, weekly: false };
    const out = [];
    for (let i = 0; i < vals.length; i += 7) { const w = vals.slice(i, i + 7), got = w.filter((v) => v[1]); out.push([w[0][0], got.length ? got.reduce((t, v) => t + v[1], 0) / got.length : 0]); }
    return { vals: out, weekly: true };
  }
  const inRange = (pg, d) => { const { from, to } = rangeOf(pg); return d >= from && d < new Date(to.getFullYear(), to.getMonth(), to.getDate() + 1); };
  function rangeBar(pg) {
    const r = rangeOf(pg);
    return `<div class="chips rangebar">${["14 gün", "30 gün", "Hepsi"].map((t) => `<button class="chip${r.label === t ? " on" : ""}" data-range="${t}">${t}</button>`).join("")}<button class="chip${r.custom ? " on" : ""}" data-range="custom">${r.custom ? shortDay(r.from) + " – " + shortDay(r.to) : "Aralık seç"}</button></div>`;
  }
  function wireRange(el, pg) {
    $$("[data-range]", el).forEach((b) => b.addEventListener("click", () => {
      const t = b.dataset.range;
      if (t === "custom") return rangeSheet(pg);
      fx("tick");
      const n = t === "14 gün" ? 14 : t === "30 gün" ? 30 : null;
      pg.params.range = { from: n ? new Date(2026, 11, 17 - n + 1) : earliest(), to: TODAY0, label: t };
      renderPage(pg);
    }));
  }
  function rangeSheet(pg) {
    const r = rangeOf(pg), d = { from: new Date(r.from), to: new Date(r.to) };
    openSheet(`<h2>Aralık seç</h2><div class="meta">Grafik ve analiz bu günleri gösterir</div><div class="fld"><label>Başlangıç</label><button class="tchip" data-tchip="s"><span class="v"></span><em>değiştir</em></button>${wheelHtml("s", true)}</div><div class="fld"><label>Bitiş</label><button class="tchip" data-tchip="e"><span class="v"></span><em>değiştir</em></button>${wheelHtml("e", true)}</div><div data-warn></div><div class="row2"><button class="act" data-act="ok">Göster</button></div>`, (sh) => {
      fx("open");
      const w = () => ($("[data-warn]", sh).innerHTML = d.from > d.to ? `<div class="warn">Başlangıç bitişten sonra olamaz.</div>` : "");
      wireWheel(sh, "s", () => d.from, (v) => { d.from = v; w(); }, true);
      wireWheel(sh, "e", () => d.to, (v) => { d.to = v; w(); }, true);
      $("[data-act=ok]", sh).addEventListener("click", () => { if (d.from > d.to) return fx("reject"); pg.params.range = { from: d.from, to: d.to, custom: true, label: "custom" }; closeSheet(); fx("save"); renderPage(pg); });
    });
  }
  function linksOf(k) {
    const ls = LINKS.filter((l) => l.a === k || l.b === k);
    if (!ls.length) return "";
    return `<div class="sec"><h2>Bağlar<span>öteki alanlarla</span></h2><div class="linkchips">${ls.map((l) => `<button class="linkchip" data-link="${l.id}"><span class="pair"><i style="color:${byK[l.a].c};background:${byK[l.a].c}"></i><b></b><i style="color:${byK[l.b].c};background:${byK[l.b].c}"></i></span><span>${l.name}</span><em>›</em></button>`).join("")}</div></div>`;
  }

  SCREENS.field = ({ k }, pg) => {
    const f = byK[k], run = st.running[k];
    let hero = "", acts = "", body = "";
    const editable = f.kind !== "passive";
    const main = (label, act) => `<button class="pill main" data-main="${act}" style="--c:${f.c}">${label}</button>`;
    const common = (editable ? `<button class="pill" data-act="add">Elle ekle</button>` : "") + `<button class="pill" data-act="records">Kayıtlar</button>`;
    // A field the user defined keeps its day controls even with no records, so its empty state is the field page itself.
    const noData = f.kind === "daily" ? false : editable ? !R[k].length : !PASSIVE[k].some((x) => x[1]);
    if (noData) {
      hero = `<div class="big">Henüz kayıt yok</div><div class="sub">${f.kind === "passive" ? "İz topladıkça burada görünür" : "Yıldıza basılı tut ya da elle ekle"}</div>`;
      acts = (f.kind === "session" ? main(run ? f.endL : f.startL, "toggle") : f.kind === "mood" ? main("Rengini seç", "mood") : "") + (editable ? `<button class="pill" data-act="add">Elle ekle</button>` : "");
      body = `<div class="card"><div class="empty" style="padding:26px 0">Kayıt geldikçe ${f.name.toLowerCase()} burada ışık olarak birikir.</div></div>`;
    } else if (f.k === "sleep") {
      const last = R.sleep.find(isMain) || R.sleep[0];
      if (run) hero = `<div class="big">${f.run}</div><div class="sub">${hhmm(run)}'den beri · ${durTxt(mins(run, Iz.clock))} yatakta</div>`;
      else if (!last.end) hero = `<div class="big">Kalkış girilmedi</div><div class="sub">Son yatış ${hhmm(last.start)}</div>`;
      else hero = `<div class="big">${last.watch ? "Uyku " + durTxt(asleepMin(last)) : "Yatakta " + durTxt(bedMin(last))}</div><div class="sub">${last.watch ? "Yatakta " + durTxt(bedMin(last)) + " · " : "Uyku: saat verisi yok · "}${hhmm(last.start)} → ${hhmm(last.end)}</div>`;
      acts = main(run ? f.endL : f.startL, "toggle") + common;
      const inR = R.sleep.filter((r) => inRange(pg, r.end || r.start));
      const main3 = inR.filter(isMain), rec = main3.filter(isRecovery), full = main3.filter((r) => !isRecovery(r)), naps = inR.filter((r) => r.end && !isMain(r));
      const avgOf = (l, fn) => (l.length ? l.reduce((t, r) => t + fn(r), 0) / l.length : null);
      const bedAvg = avgOf(full, bedMin), wfull = full.filter((r) => r.watch), sleepAvg = avgOf(wfull, asleepMin);
      const lats = wfull.map((r) => mins(r.start, r.watch.start));
      const sum = (l) => l.reduce((t, r) => t + bedMin(r), 0);
      body += `<div class="sec"><h2>Geceler<span>soluk ışın yatakta · parlak ışın uyku (saat)</span></h2>${rangeBar(pg)}<div class="card">${nightBeams(pg)}<div class="note" style="margin-top:6px">Soluk ışın "Yattım"dan "Kalktım"a yatakta geçen süredir; içindeki parlak ışın saatin ölçtüğü uykudur. Parlak ışını olmayan gece saat verisi yoktur. Turuncu nokta: telafi uykusu. Kesik çizgi: kalkışı girilmemiş yarım oturum. Şekerlemeler ışın olmaz.</div></div></div>`;
      body += `<div class="kv"><div><b>${sleepAvg != null ? durTxt(sleepAvg) : "—"}</b><span>uyku, ortalama (saat)</span></div><div><b>${bedAvg != null ? durTxt(bedAvg) : "—"}</b><span>yatakta, ortalama</span></div><div><b>${lats.length ? Math.round(lats.reduce((a, b) => a + b, 0) / lats.length) + " dk" : "—"}</b><span>dalma süresi</span></div></div>
        <div class="kv" style="margin-top:8px"><div><b>${rec.length}${rec.length ? " · " + durTxt(sum(rec)) : ""}</b><span>telafi uykusu</span></div><div><b>${naps.length}${naps.length ? " · " + durTxt(sum(naps)) : ""}</b><span>şekerleme</span></div><div><b>${inR.filter((r) => r.flagged).length}</b><span>yarım oturum</span></div></div>
        <div class="note" style="margin-top:8px">Ortalamalara yalnız ana uykular girer. ${MAIN_SLEEP / 60} saatten kısa uyku şekerlemedir; önceki uyanıştan en az ${RECOVERY_H} saat sonra yatılan uyku telafi uykusudur. İkisi ayrı sayılır, kayıtları silinmez. Saat verisi olmayan geceler uyku ortalamasına girmez.</div>`;
      body += `<div class="sec" style="margin-top:22px"><h2>Son gece, saatten<span>Health Connect · Mi Fitness</span></h2><div class="card">${last.watch ? `${stagesBar()}<div class="note" style="margin-top:12px">Saat ${hhmm(last.watch.start)}'te uykuya daldığını, ${hhmm(last.watch.end)}'de uyandığını ölçtü; gece ${last.watch.awake} dk uyanık. Gece hareketi: 02:14 ve 05:40'ta telefon hareket etti.</div>` : `<div class="empty" style="padding:18px 0">Saat verisi yok: bu gece saatten uyku kaydı gelmedi.</div>`}</div></div>`;
    } else if (f.kind === "mood") {
      const rh = todayRhythm(), av = avgMood(pg);
      hero = `<div style="display:flex;gap:10px">${rh.map((m) => `<i style="width:26px;height:26px;border-radius:50%;${m ? `background:${Iz.moodCss(m[0], m[1])};box-shadow:0 0 14px ${Iz.moodCss(m[0], m[1], 0.6)}` : "border:1px dashed rgba(236,235,245,.3)"}"></i>`).join("")}</div><div class="sub" style="margin-top:8px">Bugünün ritmi · ${rh.filter(Boolean).length} / 4 ölçüm</div>`;
      acts = main("Rengini seç", "mood") + `<button class="pill" data-act="records">Kayıtlar</button>`;
      body += `<div class="sec"><h2>Günlerin ritmi<span>sağda günün ortalama rengi</span></h2>${rangeBar(pg)}${rhythmGrid(pg)}</div>`;
      body += `<div class="sec"><h2>Aralığın ortalama rengi</h2><div class="card" style="display:flex;align-items:center;gap:16px"><i style="width:56px;height:56px;border-radius:50%;background:${Iz.moodCss(av[0], av[1])};box-shadow:0 0 30px ${Iz.moodCss(av[0], av[1], 0.5)}"></i><div class="note">Sayı yok, yalnız renk. Ölçümler kalkıştan 1,5 saat sonra başlar, dört kez, dörder saat arayla.</div></div></div>`;
    } else if (f.kind === "water") {
      const vals = rangeVals(pg, (d) => onDay(R.water, d).reduce((s, r) => s + r.ml, 0));
      hero = `<div class="big">${todayWater().toLocaleString("tr-TR")} ml</div><div class="sub">Bugün · ${R.water.filter((r) => sameDay(r.start, Iz.clock)).length} kez</div>`;
      acts = `<div class="presets" style="width:100%">${[200, 330, 500].map((ml) => `<button data-ml="${ml}" style="--c:${f.c}">${ml} ml</button>`).join("")}</div>` + common;
      body += `<div class="sec"><h2>Günler</h2>${rangeBar(pg)}<div class="card">${lineChart(vals, f.c, (v) => v.toLocaleString("tr-TR") + " ml")}</div></div><div class="note">Yıldıza basılı tutmak 200 ml ekler.</div>`;
    } else if (f.k === "meal") {
      const today = R.meal.filter((r) => sameDay(r.start, Iz.clock));
      hero = `<div class="big">${today.length} öğün</div><div class="sub">Bugün · yaklaşık ${today.reduce((t, r) => t + mealKcal(r), 0).toLocaleString("tr-TR")} kcal</div>`;
      acts = main(run ? f.endL : f.startL, "toggle") + common;
      body += `<div class="sec"><h2>Bugün</h2>${today.map((r) => `<button class="rec" data-rec="${r.id}" style="${fieldVars(f)}"><span class="g"><i></i></span><span class="m"><b>${hhmm(r.start)} · ${esc(mealWhat(r) || "ne yendiği yok")}</b><span>${(r.items || []).map(itemLine).join(" · ") || "kalem yok"}${r.by === "claude" ? " · " + byMark(r) : ""}</span></span><span class="r">${mealKcal(r)} kcal</span></button>`).join("")}</div>`;
      body += `<div class="sec"><h2>Kalori<span>katalogdan; katalog dışı kalem senin tahminin</span></h2>${rangeBar(pg)}<div class="card">${lineChart(rangeVals(pg, (d) => onDay(R.meal, d).reduce((t, r) => t + mealKcal(r), 0)), f.c, (v) => v.toLocaleString("tr-TR") + " kcal")}</div></div>`;
    } else if (f.kind === "session") {
      const vals = rangeVals(pg, (d) => onDay(R[k], d).reduce((s, r) => s + mins(r.start, r.end), 0));
      const tod = onDay(R[k], TODAY0).reduce((s, r) => s + mins(r.start, r.end), 0), wk = R[k].filter((r) => mins(r.start, Iz.clock) < 7 * 1440 && r.end).reduce((s, r) => s + mins(r.start, r.end), 0);
      hero = run ? `<div class="big">${f.run}</div><div class="sub">${hhmm(run)}'den beri · ${durTxt(mins(run, Iz.clock))}</div>` : `<div class="big">${tod ? durTxt(tod) : "Bugün yok"}</div><div class="sub">Bu hafta ${durTxt(wk)}</div>`;
      acts = main(run ? f.endL : f.startL, "toggle") + common;
      body += `<div class="sec"><h2>Günler</h2>${rangeBar(pg)}<div class="card">${lineChart(vals, f.c, (v) => durTxt(v))}</div></div>`;
    } else if (f.kind === "weight") {
      const last = R.weight[0];
      hero = `<div class="big">${last.kg.toLocaleString("tr-TR")} kg</div><div class="sub">Son ölçüm · ${Iz.dateText(last.start)}</div>`;
      acts = main("Tartıldım", "weigh") + common;
      const pts = R.weight.filter((r) => inRange(pg, r.start)).slice().reverse();
      body += `<div class="sec"><h2>Ölçümler</h2>${rangeBar(pg)}<div class="card">${pts.length > 1 ? lineChart(pts.map((r) => [shortDay(r.start), r.kg]), f.c, (v) => v.toLocaleString("tr-TR") + " kg") : `<div class="empty">Bu aralıkta tek ölçüm var ya da hiç yok.</div>`}</div></div><div class="note">Kilo ölçümle girilir; boy ve doğum tarihi Ayarlar › Benim bilgilerim'dedir.</div>`;
    } else if (f.kind === "location") {
      const now = R.location.find((r) => r.start <= Iz.clock) || R.location[0];
      const inR = R.location.filter((r) => r.end && inRange(pg, r.start)), tot = {};
      inR.forEach((r) => { const key = r.il + "|" + r.ilce; tot[key] = (tot[key] || 0) + mins(r.start, r.end); });
      const rows = Object.entries(tot).sort((a, b) => b[1] - a[1]), max = rows.length ? rows[0][1] : 1, ils = {};
      rows.forEach(([key, m]) => { const il = key.split("|")[0]; ils[il] = (ils[il] || 0) + m; });
      hero = `<div class="big">${esc(now.ilce)}, ${esc(now.il)}</div><div class="sub">Şu an · ${hhmm(now.start)}'den beri</div>`;
      acts = main("Kalınan yer ekle", "place") + common;
      body += `<div class="sec"><h2>Kaldığın yerler<span>il ve ilçe, toplam süre</span></h2>${rangeBar(pg)}<div class="card">${rows.map(([key, m]) => { const [il, ilce] = key.split("|"); return `<div class="stayrow"><span class="sn"><b>${esc(ilce)}</b><span>${esc(il)}</span></span><span class="sb"><i style="width:${Math.max(3, (m / max) * 100)}%"></i></span><span class="st">${durTxt(m)}</span></div>`; }).join("") || `<div class="empty">Bu aralıkta kalış yok.</div>`}</div></div>`;
      body += `<div class="sec"><h2>İllere göre</h2><div class="card">${Object.entries(ils).sort((a, b) => b[1] - a[1]).map(([il, m]) => `<div class="sumrow"><span>${esc(il)}</span><b>${durTxt(m)}</b></div>`).join("")}</div></div>`;
      body += `<div class="note">Kalışlar telefondan dışa aktardığın Google Zaman Çizelgesi'nden gelir; harita yok.</div><div class="acts" style="margin-top:12px"><button class="pill" data-act="importTimeline">Zaman Çizelgesi'ni içe aktar</button></div>`;
    } else if (f.kind === "daily") {
      const c = R[k].find((r) => sameDay(r.start, Iz.clock));
      hero = `<div class="big">${c ? dayFmt(f, c.value) : "Bugün yok"}</div><div class="sub">Bugün · senin alanın (${f.type})</div>`;
      if (f.type === "Puan") acts = `<div class="presets" style="width:100%;--c:${f.c}">${[1, 2, 3, 4, 5].map((v) => `<button data-rate="${v}" class="${c && c.value >= v ? "on" : ""}">${v}</button>`).join("")}</div>` + common;
      else if (f.type === "Seçim") acts = `<div class="chips" style="width:100%;flex-wrap:wrap;margin:0">${(f.options || []).map((o) => `<button class="chip${c && c.value === o ? " on" : ""}" data-choice="${esc(o)}">${esc(o)}</button>`).join("")}</div>` + common;
      else acts = main(f.type === "Evet/Hayır" ? (c && c.value ? "Yapılmadı say" : "Bugün yapıldı") : f.type === "Süre" ? "Süre gir" : "+1 " + f.unit, "inc") + common;
      if (f.type === "Evet/Hayır" || f.type === "Seçim") {
        body += `<div class="sec"><h2>Günler</h2>${rangeBar(pg)}<div class="card">${rangeVals(pg, (d) => onDay(R[k], d)[0]).reverse().slice(0, 31).map(([d, r]) => `<div style="display:flex;align-items:center;gap:12px;height:28px"><span style="width:48px;font-size:12px;color:var(--dim)">${d}</span>${f.type === "Evet/Hayır" ? `<i style="width:10px;height:10px;border-radius:50%;${r && r.value ? `background:${f.c};box-shadow:0 0 8px ${f.c}` : "border:1px dashed rgba(236,235,245,.25)"}"></i>` : `<span style="font-size:13.5px">${r ? esc(r.value) : "—"}</span>`}</div>`).join("")}</div></div>`;
      } else body += `<div class="sec"><h2>Günler</h2>${rangeBar(pg)}<div class="card">${lineChart(rangeVals(pg, (d) => (onDay(R[k], d)[0] || { value: 0 }).value), f.c, (v) => dayFmt(f, v))}</div></div>`;
      body += `<div class="acts"><button class="pill" data-act="fieldSettings">Alanın ayarları</button></div>`;
    } else if (f.kind === "passive") {
      const v = PASSIVE[k].filter((x) => inRange(pg, x[0])).map((x) => [x[0], pv(k, x), x[2]]);
      const src = { steps: "Health Connect · Mi Fitness (saat ve telefon)", screen: "Telefonun kullanım verisi", notif: "Bildirim erişimi; yalnız sayı, metin saklanmaz" }[k];
      const fmt = { steps: (x) => x.toLocaleString("tr-TR"), screen: (x) => durTxt(x), notif: (x) => x + "" }[k];
      const t = passiveToday(k);
      hero = `<div class="big">${fmt(t[1])}</div><div class="sub">Bugün${k === "screen" ? " · " + t[2] + " kez açıldı" : ""}</div>`;
      acts = `<button class="pill" data-act="records">Günlere göre</button>`;
      body += `<div class="ro"><i class="dotmark"></i>İz bunu kendisi toplar: ${src}. Yanlış bir günü "Günlere göre"den düzeltebilirsin.</div>`;
      body += `<div class="sec"><h2>Günler</h2>${rangeBar(pg)}<div class="card">${v.length > 1 ? lineChart(v.map((x) => [shortDay(x[0]), x[1]]), f.c, fmt) : `<div class="empty">Bu aralıkta veri yok.</div>`}</div></div>`;
      if (k === "screen") body += `<div class="sec"><h2>Yatmadan önce</h2><div class="card note">Dün gece ekran son kez 00:58'de kapandı, 01:12'de yattın: araya 14 dk girdi.</div></div>`;
    }
    body += linksOf(k);
    if (editable) body += `<div class="acts"><button class="pill" data-act="csv">CSV olarak dışa aktar</button></div>`;
    return {
      title: f.name, sub: f.custom ? "Senin alanın" : f.kind === "passive" ? "Kendiliğinden" : "",
      right: `<button class="ibtn" data-act="records" aria-label="Kayıtlar">${ICON.list}</button>`,
      body: `<div class="hero" style="${fieldVars(f)}"><div class="orb"><i></i></div><div>${hero}</div></div><div class="acts">${acts}</div>${body}`,
      mount(el) {
        $$("[data-act=records]", el).forEach((b) => b.addEventListener("click", () => { fx("open"); push("records", { k }); }));
        $$("[data-act=add]", el).forEach((b) => b.addEventListener("click", () => editSheet(k, null)));
        $$("[data-act=csv]", el).forEach((b) => b.addEventListener("click", () => { fx("open"); push("export", { only: k }); }));
        $$("[data-act=importTimeline]", el).forEach((b) => b.addEventListener("click", () => openPicker("timeline")));
        $$("[data-act=fieldSettings]", el).forEach((b) => b.addEventListener("click", () => fieldSheet(k)));
        $$("[data-main]", el).forEach((b) => b.addEventListener("click", () => {
          const m = b.dataset.main;
          if (m === "toggle") { if (st.running.sleep && k !== "sleep") { fx("reject"); return whisper("Uyku sürerken başlamaz"); } st.running[k] ? endSession(k) : startSession(k); }
          if (m === "mood") openMood();
          if (m === "place") editSheet("location", null);
          if (m === "inc") mainAction(k);
          if (m === "weigh") editSheet("weight", null);
        }));
        $$("[data-ml]", el).forEach((b) => b.addEventListener("click", () => addWater(+b.dataset.ml)));
        const setToday = (v) => { let c = R[k].find((r) => sameDay(r.start, Iz.clock)); if (!c) { c = { id: IzData.newId(), start: new Date(Iz.clock), value: v, by: "user", src: "manual", note: "" }; R[k].unshift(c); } else c.value = v; fx("save"); refresh(); whisper(f.name + ": " + dayFmt(f, v)); };
        $$("[data-rate]", el).forEach((b) => b.addEventListener("click", () => setToday(+b.dataset.rate)));
        $$("[data-choice]", el).forEach((b) => b.addEventListener("click", () => setToday(b.dataset.choice)));
        $$("[data-rec]", el).forEach((b) => b.addEventListener("click", () => editSheet(k, b.dataset.rec)));
        $$("[data-link]", el).forEach((b) => b.addEventListener("click", () => { fx("open"); push("link", { id: b.dataset.link }); }));
        wireRange(el, pg);

      },
    };
  };

  // ================================================================== records list
  SCREENS.records = ({ k, filter }) => {
    const f = byK[k];
    if (f.kind === "passive") {
      const fmt = { steps: (v, x) => v.toLocaleString("tr-TR") + " adım", screen: (v, x) => durTxt(v) + " · " + x[2] + " kez açıldı", notif: (v) => v + " bildirim" }[k];
      return { title: f.name, sub: "Günlere göre", body: `<div class="ro"><i class="dotmark"></i>İz bunu kendisi toplar. Bir güne dokunup değeri düzeltebilirsin; kaynağın değeri saklanır, istediğinde ona dönersin.</div>` + PASSIVE[k].slice().reverse().map((x) => { const e = PEDIT[pkey(k, x)]; return `<button class="rec" data-pday="${dayKey(x[0])}" style="${fieldVars(f)}"><span class="g"><i></i></span><span class="m"><b>${Iz.dateText(x[0])}</b>${e ? `<span class="edited">düzeltildi · kaynak ${fmt(x[1], x)}</span>` : ""}</span><span class="r">${fmt(pv(k, x), x)}</span></button>`; }).join(""),
        mount(el) { $$("[data-pday]", el).forEach((b) => b.addEventListener("click", () => passiveSheet(k, PASSIVE[k].find((x) => dayKey(x[0]) === b.dataset.pday)))); } };
    }
    filter = filter || "all";
    const all = R[k];
    const has = { claude: all.some((r) => r.by === "claude" || r.edit), import: all.some((r) => r.src === "import") };
    const list = all.filter((r) => filter === "all" || (filter === "mine" && r.by === "user" && !r.edit) || (filter === "claude" && (r.by === "claude" || r.edit)) || (filter === "import" && r.src === "import"));
    let body = `<div class="chips">${[["all", "Tümü"], ["mine", "Benim"]].concat(has.claude ? [["claude", ""]] : []).concat(has.import ? [["import", "İçe aktarılan"]] : []).map(([id, t]) => `<button class="chip${filter === id ? " on" : ""}" data-filter="${id}"${id === "claude" ? ' aria-label="Claude" title="Claude"' : ""}>${id === "claude" ? SPARK.replace('class="spark"', 'class="spark" style="width:12px;height:12px;color:' + (filter === id ? "#05040a" : "var(--claude)") + '"') : ""}${t}</button>`).join("")}</div>`;
    let lastDay = null;
    list.forEach((r) => {
      const day = r.start.getDate() + "-" + r.start.getMonth();
      if (day !== lastDay) { body += `<div class="dayh">${Iz.dateText(r.start)}</div>`; lastDay = day; }
      body += recRow(f, r);
    });
    if (!list.length) body += `<div class="empty">Bu süzgeçte kayıt yok.</div>`;
    return {
      title: f.name + " kayıtları", sub: all.length + " kayıt",
      right: `<button class="ibtn" data-act="add" aria-label="Elle ekle">${ICON.plus}</button>`,
      body,
      mount(el, pg) {
        $$("[data-filter]", el).forEach((b) => b.addEventListener("click", () => { fx("tap"); pg.params.filter = b.dataset.filter; renderPage(pg); }));
        $$("[data-rec]", el).forEach((b) => b.addEventListener("click", () => editSheet(k, b.dataset.rec)));
        $("[data-act=add]", el).addEventListener("click", () => editSheet(k, null));
      },
    };
  };
  function recRow(f, r, withField) {
    const by = byMark(r);
    const meta = (t) => `<span>${[withField ? f.name : "", t, by, r.note ? esc(r.note) : ""].filter(Boolean).join(" · ")}</span>`;
    let g = `<span class="g"><i></i></span>`, m = "", right = "";
    if (f.kind === "session") {
      if (!r.end) { g = `<span class="g half"><i></i></span>`; m = `<b>${hhmm(r.start)} → <span class="halfnote" style="display:inline">kalkış girilmedi</span></b>${meta("yarım oturum, süreye girmez")}`; }
      else {
        const sl = f.k === "sleep" ? [r.watch ? "uyku " + durTxt(asleepMin(r)) : !isMain(r) ? "" : "uyku: saat verisi yok", isRecovery(r) ? "telafi uykusu" : !isMain(r) ? "şekerleme" : ""].filter(Boolean).join(" · ") : "";
        m = `<b>${hhmm(r.start)} → ${hhmm(r.end)}${sameDay(r.start, r.end) ? "" : " <span style='display:inline;color:var(--faint);font-size:12px'>ertesi gün</span>"}</b>${meta(f.k === "meal" ? esc(mealWhat(r) || "ne yendiği yok") : sl)}`;
        right = f.k === "meal" ? mealKcal(r) + " kcal" : f.k === "sleep" ? durTxt(mins(r.start, r.end)) + "<small> yatakta</small>" : durTxt(mins(r.start, r.end));
      }
    } else if (f.kind === "mood") {
      g = `<span class="g sw"><i style="background:${Iz.moodCss(r.mood[0], r.mood[1])};--g:${Iz.moodCss(r.mood[0], r.mood[1], 0.5)}"></i></span>`;
      m = `<b>${hhmm(r.start)}</b>${meta(r.slot != null ? r.slot + 1 + ". ölçüm" : "ara ölçüm")}`;
    } else if (f.kind === "water") { m = `<b>${r.ml} ml</b>${meta(hhmm(r.start))}`; }
    else if (f.kind === "location") { m = `<b>${esc(r.ilce)}, ${esc(r.il)}</b>${meta(hhmm(r.start) + " → " + (r.end ? hhmm(r.end) : "sürüyor"))}`; right = r.end ? durTxt(mins(r.start, r.end)) : ""; }
    else if (f.kind === "weight") { m = `<b>${r.kg.toLocaleString("tr-TR")} kg</b>${meta(hhmm(r.start))}`; }
    else if (f.kind === "daily") { m = `<b>${esc(dayFmt(f, r.value))}</b>${meta("")}`; }
    return `<button class="rec" data-rec="${r.id}" style="${fieldVars(f)}">${g}<span class="m">${m}</span><span class="r">${right}</span></button>`;
  }

  // ================================================================== sheet + edit
  function openSheet(html, mount) {
    const sh = $("#sheet"); sh.innerHTML = '<div class="grab"></div>' + html;
    sh.classList.add("on"); $("#scrim").classList.add("on");
    if (mount) mount(sh);
  }
  function closeSheet() { $("#sheet").classList.remove("on"); $("#scrim").classList.remove("on"); }
  $("#scrim").addEventListener("click", () => { closeSheet(); Iz.play("back"); });

  function wheelHtml(id, dateOnly) {
    const days = []; for (let d = 0; d < (dateOnly ? 400 : 21); d++) { const x = new Date(2026, 11, 17 + 1 - d); days.push(shortDay(x) + (dateOnly && x.getFullYear() !== 2026 ? " " + x.getFullYear() : "")); }
    return `<div class="wheel" data-wheel="${id}"><div class="col" data-c="d">${days.map((t) => `<div>${t}</div>`).join("")}</div>${dateOnly ? "" : `<div class="col" data-c="h">${Array.from({ length: 24 }, (_, i) => `<div>${pad2(i)}</div>`).join("")}</div><div class="col" data-c="m">${Array.from({ length: 60 }, (_, i) => `<div>${pad2(i)}</div>`).join("")}</div>`}</div>`;
  }
  function wireWheel(root, id, get, set, dateOnly) {
    const chip = $(`[data-tchip="${id}"]`, root), wh = $(`[data-wheel="${id}"]`, root);
    const show = () => { const d = get(); $(".v", chip).textContent = d ? (dateOnly ? longDay(d) + " " + d.getFullYear() : shortDay(d) + " · " + hhmm(d)) : "girilmedi"; };
    show();
    chip.addEventListener("click", () => {
      fx("tap");
      const on = !wh.classList.contains("on");
      $$(".wheel", root).forEach((w) => w.classList.remove("on")); $$(".tchip", root).forEach((c) => c.classList.remove("open"));
      if (!on) return;
      wh.classList.add("on"); chip.classList.add("open");
      const d = get() || new Date(Iz.clock);
      const di = Math.round((new Date(2026, 11, 18) - new Date(d.getFullYear(), d.getMonth(), d.getDate())) / 86400000);
      [["d", di], ["h", d.getHours()], ["m", d.getMinutes()]].forEach(([c, i]) => { const col = $(`[data-c="${c}"]`, wh); if (!col) return; col.scrollTop = i * 40; mark(col, i); });
    });
    const mark = (col, i) => $$("div", col).forEach((x, j) => x.classList.toggle("sel", j === i));
    let tm = null;
    $$(".col", wh).forEach((col) => col.addEventListener("scroll", () => {
      clearTimeout(tm);
      tm = later(() => {
        const idx = (c) => { const col = $(`[data-c="${c}"]`, wh); return col ? Math.round(col.scrollTop / 40) : 0; };
        const di = idx("d"), h = idx("h"), m = idx("m");
        $$(".col", wh).forEach((c) => mark(c, Math.round(c.scrollTop / 40)));
        set(new Date(2026, 11, 18 - di, h, m)); show(); Iz.play("tick");
      }, 90);
    }));
  }

  function passiveSheet(k, x) {
    const f = byK[k], key = pkey(k, x), e = PEDIT[key], step = { steps: 100, screen: 5, notif: 1 }[k], unit = { steps: "adım", screen: "dk ekran", notif: "bildirim" }[k];
    const d = { v: e ? e.v : x[1] };
    const src = { steps: "Health Connect · Mi Fitness", screen: "telefonun kullanım verisi", notif: "bildirim erişimi" }[k];
    openSheet(`<h2>${f.name} · ${Iz.dateText(x[0])}</h2><div class="meta">Kaynak (${src}): ${x[1].toLocaleString("tr-TR")} ${unit}</div>
      <div class="fld"><label>Düzeltilmiş değer</label><div class="stepper"><button data-dv="${-step * 10}">−−</button><button data-dv="${-step}">−</button><b data-val style="min-width:110px">${d.v.toLocaleString("tr-TR")}</b><button data-dv="${step}">+</button><button data-dv="${step * 10}">++</button></div></div>
      <div class="note" style="margin-top:10px">Düzeltme yalnız bu günün değerini değiştirir; grafikler ve Durum düzeltilmiş değeri kullanır, kaynağın değeri silinmez.</div>
      <div class="row2"><button class="act" data-act="save" style="--c:${f.c}">Kaydet</button></div>${e ? `<div class="row2" style="margin-top:8px"><button class="act ghost" data-act="revert">Kaynağın değerine dön (${x[1].toLocaleString("tr-TR")})</button></div>` : ""}`, (sh) => {
      fx("open");
      $$("[data-dv]", sh).forEach((b) => b.addEventListener("click", () => { d.v = Math.max(0, d.v + +b.dataset.dv); $("[data-val]", sh).textContent = d.v.toLocaleString("tr-TR"); fx("tick"); }));
      $("[data-act=save]", sh).addEventListener("click", () => { if (d.v === x[1]) delete PEDIT[key]; else PEDIT[key] = { v: d.v, at: new Date(Iz.clock), by: "user" }; closeSheet(); fx("save"); refresh(); whisper(d.v === x[1] ? "Kaynağın değeri geçerli" : "Değer düzeltildi"); });
      const r = $("[data-act=revert]", sh); if (r) r.addEventListener("click", () => { delete PEDIT[key]; closeSheet(); fx("back"); refresh(); whisper("Kaynağın değerine dönüldü"); });
    });
  }

  function overlapWarn(k, rec, s, e) {
    if (!s || !e) return "";
    const others = [];
    const check = (kk) => R[kk].forEach((o) => { if (o === rec || !o.end) return; if (o.start < e && s < o.end) others.push([kk, o]); });
    check(k);
    if (k === "sleep") ["meal", "reading"].forEach(check); else if (["meal", "reading"].includes(k)) check("sleep");
    if (!others.length) return "";
    const [kk, o] = others[0];
    return `<div class="warn">Bu aralık ${longDay(o.start)} ${hhmm(o.start)} → ${hhmm(o.end)} ${byK[kk].name.toLowerCase()} kaydıyla çakışıyor${kk === "sleep" || k === "sleep" ? " (uyku sürerken yemek ve kitap başlamaz)" : ""}. Kayıt yine de alınır.</div>`;
  }

  function editSheet(k, id) {
    if (k === "meal") { fx("open"); return push("meal", { id }); }
    const f = byK[k];
    const rec = id ? R[k].find((r) => r.id === id) : null;
    const isNew = !rec;
    const d = rec ? { ...rec } : { start: new Date(Iz.clock), end: f.kind === "session" ? new Date(Iz.clock) : null, note: "", by: "user", src: "manual" };
    if (isNew && f.kind === "session") d.start = new Date(Iz.clock.getTime() - (k === "sleep" ? 480 : 45) * 60000);
    if (isNew && f.kind === "water") d.ml = 200;
    if (isNew && f.kind === "daily") d.value = f.type === "Seçim" ? (f.options || [""])[0] : f.type === "Süre" ? 30 : f.type === "Puan" ? 3 : 1;
    if (isNew && f.kind === "location") Object.assign(d, { il: "Kayseri", ilce: "", end: new Date(Iz.clock), start: new Date(Iz.clock.getTime() - 120 * 60000) });
    if (isNew && f.kind === "weight") d.kg = R.weight[0] ? R.weight[0].kg : 75;
    if (isNew && f.kind === "mood") d.mood = null;
    let html = `<h2>${isNew ? (f.kind === "weight" ? "Tartıldım" : "Elle ekle") : "Kaydı düzenle"}</h2><div class="meta">${f.name}${rec ? " · " + Iz.dateText(rec.start) : ""}</div>`;
    if (f.kind === "session") {
      html += `<div class="fld"><label>${k === "sleep" ? "Yatış" : "Başlangıç"}</label><button class="tchip" data-tchip="s"><span class="v"></span><em>değiştir</em></button>${wheelHtml("s")}</div>`;
      html += `<div class="fld"><label>${k === "sleep" ? "Kalkış" : "Bitiş"}</label><button class="tchip" data-tchip="e"><span class="v"></span><em>değiştir</em></button>${wheelHtml("e")}</div><div data-warn></div>`;
    } else if (f.kind === "water") {
      html += `<div class="fld"><label>Miktar</label><div class="presets" style="--c:${f.c}">${[200, 330, 500].map((ml) => `<button data-ml="${ml}" class="${d.ml === ml ? "on" : ""}">${ml} ml</button>`).join("")}</div></div><div class="fld"><label>Saat</label><button class="tchip" data-tchip="s"><span class="v"></span><em>değiştir</em></button>${wheelHtml("s")}</div>`;
    } else if (f.kind === "mood") {
      html += `<div class="fld"><label>Renk</label><div class="minifield" data-mf><canvas width="80" height="40"></canvas><span class="dot" style="display:none"></span></div></div><div class="fld"><label>Saat</label><button class="tchip" data-tchip="s"><span class="v"></span><em>değiştir</em></button>${wheelHtml("s")}</div>`;
    } else if (f.kind === "weight") {
      html += `<div class="fld"><label>Kilo (kg)</label><div class="stepper"><button data-kg="-1">−1</button><button data-kg="-0.1">−</button><b data-val style="min-width:96px">${d.kg.toLocaleString("tr-TR")}</b><button data-kg="0.1">+</button><button data-kg="1">+1</button></div></div><div class="fld"><label>Saat</label><button class="tchip" data-tchip="s"><span class="v"></span><em>değiştir</em></button>${wheelHtml("s")}</div>`;
    } else if (f.kind === "location") {
      const ilces = [...new Set(R.location.map((r) => r.ilce + ", " + r.il))].slice(0, 6);
      html += `<div class="fld"><label>İl</label><input class="inp" data-in="il" value="${esc(d.il || "")}" placeholder="il"></div><div class="fld"><label>İlçe</label><input class="inp" data-in="ilce" value="${esc(d.ilce || "")}" placeholder="ilçe"></div><div class="chips" style="margin-top:8px;flex-wrap:wrap">${ilces.map((p) => `<button class="chip" data-place="${esc(p)}">${esc(p)}</button>`).join("")}</div>
        <div class="fld"><label>Geliş</label><button class="tchip" data-tchip="s"><span class="v"></span><em>değiştir</em></button>${wheelHtml("s")}</div><div class="fld"><label>Ayrılış</label><button class="tchip" data-tchip="e"><span class="v"></span><em>değiştir</em></button>${wheelHtml("e")}</div><div data-warn></div>`;
    } else if (f.kind === "daily") {
      if (f.type === "Puan") html += `<div class="fld"><label>Puan</label><div class="presets" style="--c:${f.c}">${[1, 2, 3, 4, 5].map((v) => `<button data-set="${v}" class="${d.value >= v ? "on" : ""}">${v}</button>`).join("")}</div></div>`;
      else if (f.type === "Evet/Hayır") html += `<div class="fld"><label>Bugün</label><div class="presets" style="--c:${f.c}"><button data-set="1" class="${d.value ? "on" : ""}">Yapıldı</button><button data-set="0" class="${d.value ? "" : "on"}">Yapılmadı</button></div></div>`;
      else if (f.type === "Seçim") html += `<div class="fld"><label>Seçim</label><div class="chips" style="flex-wrap:wrap">${(f.options || []).map((o) => `<button class="chip${d.value === o ? " on" : ""}" data-set="${esc(o)}">${esc(o)}</button>`).join("")}</div></div>`;
      else html += `<div class="fld"><label>${f.type === "Süre" ? "Süre (dakika)" : f.unit}</label><div class="stepper"><button data-step="${f.type === "Süre" ? -5 : -1}">−</button><b data-val>${d.value}</b><button data-step="${f.type === "Süre" ? 5 : 1}">+</button></div></div>`;
    }
    html += `<div class="fld"><label>Not</label><input class="inp" data-in="note" maxlength="40" value="${esc(d.note || "")}" placeholder="${f.kind === "mood" ? "tek kelime, istersen" : "istersen"}"></div>`;
    if (rec && rec.edit) html += `<div class="warn" style="background:rgba(246,201,168,.06);box-shadow:inset 0 0 0 1px rgba(246,201,168,.25);color:var(--claude)">${SPARK} Claude düzeltti · ${longDay(rec.edit.at)} ${hhmm(rec.edit.at)} · işlem ${rec.edit.op}<br><span style="color:var(--dim)">Önceki hâli: ${hhmm(rec.edit.before.start)} → ${hhmm(rec.edit.before.end)}. Geri almak için Claude'a "${rec.edit.op} işlemini geri al" de ya da bilgisayarda köprüden geri al.</span></div>`;
    if (rec) html += `<div class="byline">${rec.by === "claude" ? '<span class="by-claude"><svg class="spark" viewBox="0 0 10 10"><path d="M5 0C5.5 3.3 6.7 4.5 10 5C6.7 5.5 5.5 6.7 5 10C4.5 6.7 3.3 5.5 0 5C3.3 4.5 4.5 3.3 5 0Z" fill="currentColor"/></svg>Claude ekledi</span> · köprüden, ' + longDay(st.bridge.last) : rec.src === "import" ? "Dosyadan içe aktarıldı" : "Sen ekledin"}</div>`;
    html += `<div class="row2"><button class="act" data-act="save" style="--c:${f.c}">Kaydet</button></div>`;
    if (rec) html += `<div class="row2" style="margin-top:8px"><button class="act danger" data-act="del">Sil</button></div>`;
    openSheet(html, (sh) => {
      fx("open");
      const warn = () => { const w = $("[data-warn]", sh); if (!w) return; let t = overlapWarn(k, rec, d.start, d.end); if (d.end && d.start >= d.end) t = `<div class="warn">Bitiş başlangıçtan sonra olmalı.</div>`; w.innerHTML = t; };
      if ($('[data-tchip="s"]', sh)) wireWheel(sh, "s", () => d.start, (v) => { d.start = v; warn(); });
      if ($('[data-tchip="e"]', sh)) wireWheel(sh, "e", () => d.end, (v) => { d.end = v; warn(); });
      warn();
      $$("[data-ml]", sh).forEach((b) => b.addEventListener("click", () => { d.ml = +b.dataset.ml; $$("[data-ml]", sh).forEach((x) => x.classList.toggle("on", x === b)); fx("tap"); }));
      $$("[data-step]", sh).forEach((b) => b.addEventListener("click", () => { d.value = Math.max(0, d.value + +b.dataset.step); $("[data-val]", sh).textContent = d.value; fx("tap"); }));
      $$("[data-kg]", sh).forEach((b) => b.addEventListener("click", () => { d.kg = Math.max(20, Math.min(300, Math.round((d.kg + +b.dataset.kg) * 10) / 10)); $("[data-val]", sh).textContent = d.kg.toLocaleString("tr-TR"); fx("tap"); }));
      $$("[data-set]", sh).forEach((b) => b.addEventListener("click", () => { const v = b.dataset.set; d.value = f.type === "Seçim" ? v : +v; $$("[data-set]", sh).forEach((x) => x.classList.toggle(x.classList.contains("chip") ? "on" : "on", f.type === "Puan" ? +x.dataset.set <= d.value : x === b)); fx("tap"); }));
      $$("[data-place]", sh).forEach((b) => b.addEventListener("click", () => { const [ilce, il] = b.dataset.place.split(", "); $("[data-in=il]", sh).value = il; $("[data-in=ilce]", sh).value = ilce; fx("tap"); }));
      const mf = $("[data-mf]", sh);
      if (mf) {
        Iz.paintMoodField($("canvas", mf));
        const dot = $(".dot", mf);
        const show = () => { if (!d.mood) return; dot.style.display = "block"; dot.style.left = ((d.mood[0] + 1) / 2) * 100 + "%"; dot.style.top = ((1 - d.mood[1]) / 2) * 100 + "%"; dot.style.setProperty("--pc", Iz.moodCss(d.mood[0], d.mood[1])); };
        show();
        let dn = false;
        const at = (e) => { const r = mf.getBoundingClientRect(); d.mood = [Math.max(-1, Math.min(1, ((e.clientX - r.left) / r.width) * 2 - 1)), Math.max(-1, Math.min(1, 1 - ((e.clientY - r.top) / r.height) * 2))]; show(); };
        mf.addEventListener("pointerdown", (e) => { dn = true; mf.setPointerCapture(e.pointerId); at(e); Iz.play("tick"); });
        mf.addEventListener("pointermove", (e) => dn && at(e));
        mf.addEventListener("pointerup", () => (dn = false));
      }
      $("[data-act=save]", sh).addEventListener("click", () => {
        if (d.end && d.start >= d.end) { fx("reject"); return; }
        if (f.kind === "mood" && !d.mood) { fx("reject"); return whisper("Önce bir renk seç"); }
        $$("[data-in]", sh).forEach((i) => (d[i.dataset.in] = i.dataset.in === "kcal" ? (+i.value || null) : i.value));
        if (f.kind === "location" && !(d.il && d.ilce)) { fx("reject"); return whisper("İl ve ilçe yaz"); }
        if (isNew) { d.id = IzData.newId(); R[k].unshift(d); } else Object.assign(rec, d, { flagged: d.end ? false : rec.flagged });
        R[k].sort((p, q) => q.start - p.start);
        closeSheet(); fx("save"); ripple(k); refresh();
        whisper(isNew ? "Kayıt eklendi" : "Kayıt güncellendi");
      });
      const del = $("[data-act=del]", sh);
      if (del) del.addEventListener("click", () => confirmDelete(k, rec));
    });
  }

  function confirmDelete(k, rec) {
    const f = byK[k];
    openSheet(`<h2>Bu kayıt silinsin mi?</h2><div class="meta">${f.name} · ${Iz.dateText(rec.start)} · ${hhmm(rec.start)}${rec.end ? " → " + hhmm(rec.end) : ""}</div><div class="note" style="margin-top:12px">Silinen kayıt birkaç saniye içinde geri alınabilir.</div><div class="row2"><button class="act ghost" data-act="no">Vazgeç</button><button class="act danger" data-act="yes">Sil</button></div>`, (sh) => {
      fx("open");
      $("[data-act=no]", sh).addEventListener("click", () => { closeSheet(); Iz.play("back"); });
      $("[data-act=yes]", sh).addEventListener("click", () => {
        const i = R[k].indexOf(rec); R[k].splice(i, 1);
        closeSheet(); fx("delete"); refresh();
        whisper("Kayıt silindi <u data-undo>geri al</u>", 4000);
        $("#whisper [data-undo]").onclick = () => { R[k].splice(i, 0, rec); fx("save"); refresh(); $("#whisper").classList.remove("on"); };
      });
    });
  }

  // ================================================================== system UI mocks (drawn by Android)
  const sys = $("#sys");
  function sysShow(html, mount) { sys.innerHTML = html; sys.classList.add("on"); if (mount) mount(sys); }
  function sysHide() { sys.classList.remove("on"); sys.innerHTML = ""; }
  const FILES = {
    sleep: [["TXT", "uyku.txt", "12 KB · İndirilenler"]],
    timeline: [["JSON", "Zaman çizelgesi.json", "25 MB · İndirilenler"]],
    backup: [["ZIP", "iz-yedek-2026-12-10.zip", "3,1 MB · İndirilenler"], ["JSON", "iz-yedek-2026-11-02.json", "820 KB · İndirilenler"]],
  };
  function openPicker(type) {
    fx("open");
    sysShow(`<div class="full"><div class="bar"><button data-act="x">×</button><span>Dosya seç</span></div>${FILES[type].map(([t, n, m], i) => `<button class="file" data-file="${i}"><span class="fi">${t}</span><span>${n}<br><small style="color:#9a9aa4;font-size:12.5px">${m}</small></span></button>`).join("")}</div>`, (s) => {
      $("[data-act=x]", s).addEventListener("click", () => { sysHide(); Iz.play("back"); });
      $$("[data-file]", s).forEach((b) => b.addEventListener("click", () => { sysHide(); push("importPreview", { type, file: FILES[type][+b.dataset.file][1] }); }));
    });
  }
  function shareSheet(name) {
    sysShow(`<div class="dimbg" data-act="x"></div><div class="share"><div style="font-size:15px">${name}</div><div style="font-size:12.5px;color:#9a9aa4;margin-top:4px">Paylaş</div><div class="apps">${["Dosyalara kaydet", "Uygulamayla paylaş", "Yakındaki cihaz", "Kopyala"].map((t, i) => `<button data-app="${i}"><i></i>${t}</button>`).join("")}</div></div>`, (s) => {
      $("[data-act=x]", s).addEventListener("click", () => { sysHide(); Iz.play("back"); });
      $$("[data-app]", s).forEach((b) => b.addEventListener("click", () => { sysHide(); fx("done"); whisper(name + " · " + b.textContent.toLowerCase()); }));
    });
  }

  // ================================================================== import
  SCREENS.import = () => ({
    title: "İçe aktar", sub: "Dosyadan İz'e",
    body: [["sleep", "Uyku metni", "Uyku defterin (.txt). Gün kaymaları ve yarım oturumlar kendiliğinden çözülür.", "sleep"], ["timeline", "Google Zaman Çizelgesi", "Telefondan dışa aktardığın dosya (.json); kalışlar il ve ilçe olarak girer.", "location"], ["backup", "Yedekten geri yükle", "İz'in tam yedeği (.zip ya da .json). Şimdiki verinin yerine geçer.", "mood"]]
      .map(([t, n, d, fk]) => `<button class="opt" data-imp="${t}" style="${fieldVars(byK[fk])}"><span class="og"><i></i></span><span class="ot"><b>${n}</b><span>${d}</span></span><span class="chev">›</span></button>`).join("") + `<div class="note" style="margin-top:10px">Dosya, sistemin dosya seçicisiyle açılır; İz izin istemez.</div>`,
    mount(el) { $$("[data-imp]", el).forEach((b) => b.addEventListener("click", () => openPicker(b.dataset.imp))); },
  });
  SCREENS.importPreview = ({ type, file }, pg) => {
    const S = {
      sleep: [["Bulunan blok", "256"], ["Tam oturum", "237"], ["Yarım oturum (kalkış ya da yatış yok)", "2", 1], ["Kendiliğinden çözülen gün kayması", "14"], ["Okunamayan satır", "1", 1], ["Zaten İz'de olan", "231"]],
      timeline: [["Ziyaret", "2.219"], ["Yol", "6.320"], ["Etkinlik", "2.348"], ["İl ve ilçe kalışı", "3.140"], ["Aralık", "8 Mar 2025 – 17 Ara 2026"], ["Zaten İz'de olan", "0"]],
      backup: [["Yedeğin tarihi", file.includes("12-10") ? "10 Aralık 2026" : "2 Kasım 2026"], ["Alan", "13"], ["Kayıt", "4.812"], ["Yemek kalemi", "1.240"]],
    }[type];
    const restore = type === "backup";
    const p = pg.params;
    if (p.phase === "done") return {
      title: "İçe aktarıldı", sub: file,
      body: `<div class="illus">${[[200, 70, 14], [120, 110, 6], [280, 120, 7], [160, 40, 5], [240, 30, 4]].map(([x, y, s]) => `<i style="left:${x}px;top:${y}px;width:${s}px;height:${s}px;background:#d4ceff;box-shadow:0 0 ${s * 2}px ${s / 2}px rgba(190,180,255,.6)"></i>`).join("")}</div><h2 class="cond" style="font-size:26px;text-align:center">${restore ? "Yedek geri yüklendi" : p.mode === "replace" ? "Kayıtlar değiştirildi" : "Yeni kayıtlar eklendi"}</h2><div class="note" style="text-align:center;margin-top:6px">${restore ? "13 alan, 4.812 kayıt." : type === "timeline" ? "Kalışlar Konum alanında il ve ilçe olarak." : "Aynı olan kayıtlar atlandı."}</div><div class="row2" style="margin-top:30px"><button class="act" data-act="home">Göğe dön</button></div>`,
      mount(el) { $("[data-act=home]", el).addEventListener("click", () => { fx("back"); home(); }); },
    };
    if (p.phase === "run") return {
      title: "Aktarılıyor", sub: file,
      body: `<div class="progress"><i></i></div><div class="note">${restore ? "Şimdiki veri yedekle değiştiriliyor…" : "Kayıtlar okunuyor ve ekleniyor…"}</div>`,
      mount(el) { requestAnimationFrame(() => ($(".progress i", el).style.width = "100%")); later(() => { p.phase = "done"; fx("done"); renderPage(pg); }, 1700); },
    };
    return {
      title: restore ? "Geri yükleme" : "İçe aktarma önizlemesi", sub: file,
      body: `<div class="card">${S.map(([a, b, bad]) => `<div class="sumrow${bad ? " bad" : ""}"><span>${a}</span><b>${b}</b></div>`).join("")}</div>`
        + (type === "sleep" ? `<div class="note" style="margin-top:12px">Okunamayan satır: “3 Mrt kalkma 08.15 ertesi” (ay adı tanınmadı). Yarım oturumlar süreye girmez.</div>` : "")
        + (restore ? `<div class="warn" style="margin-top:16px">Geri yükleme şimdiki bütün verinin yerine geçer. Önce bugünkü verinin yedeğini almak isteyebilirsin.</div><div class="acts" style="margin-top:12px"><button class="pill" data-act="exportFirst">Önce yedek al</button></div><div class="row2"><button class="act danger hold" data-hold="replace" style="--t:1.4s"><i class="fillh"></i><span>Basılı tut: geri yükle</span></button></div>`
          : `<div class="sec" style="margin-top:20px"><h2>Var olan kayıtlarla ne olsun?</h2></div><div class="row2" style="margin-top:0"><button class="act" data-act="add">Ekle</button></div><div class="note" style="margin-top:8px">Ekle: aynı kayıtlar atlanır, yenileri eklenir.</div><div class="row2"><button class="act danger hold" data-hold="replace" style="--t:1.4s"><i class="fillh"></i><span>Basılı tut: değiştir</span></button></div><div class="note" style="margin-top:8px">Değiştir: bu alanın bütün kayıtları silinir, dosyadakiler yüklenir.</div>`),
      mount(el) {
        const go = (mode) => { p.mode = mode; p.phase = "run"; renderPage(pg); };
        const a = $("[data-act=add]", el); if (a) a.addEventListener("click", () => { fx("tap"); go("add"); });
        const ef = $("[data-act=exportFirst]", el); if (ef) ef.addEventListener("click", () => { fx("open"); push("export", {}); });
        wireHold($("[data-hold]", el), () => go("replace"));
      },
    };
  };
  // Press and hold to confirm a destructive action (same gesture as igniting a star).
  function wireHold(btn, done) {
    if (!btn) return;
    let t = null, tk = null;
    const ms = parseFloat(getComputedStyle(btn).getPropertyValue("--t")) * 1000 || 1400;
    btn.addEventListener("pointerdown", () => {
      btn.classList.add("on"); Iz.haptic("holdfill"); Iz.play("tick");
      tk = setInterval(() => (btn.isConnected ? Iz.play("tick") : clearInterval(tk)), 350);
      t = later(() => { clearInterval(tk); btn.classList.remove("on"); fx("delete"); done(); }, ms);
    });
    const stop = () => { clearTimeout(t); clearInterval(tk); btn.classList.remove("on"); };
    btn.addEventListener("pointerup", stop); btn.addEventListener("pointerleave", stop);
  }

  // ================================================================== export
  SCREENS.export = (params, pg) => {
    const sel = pg.params.sel || (pg.params.sel = new Set(params.only ? [params.only] : []));
    const editable = FIELDS.filter((f) => f.kind !== "passive");
    return {
      title: "Dışa aktar", sub: "Dosyaya ya da başka bir uygulamaya",
      body: `<button class="opt" data-act="full" style="${fieldVars(byK.sleep)}"><span class="og"><i></i></span><span class="ot"><b>Tam yedek</b><span>Bütün alanlar, kayıtlar, yemek kalemleri, katalog satırların ve bilgilerin. Telefon değişince geri yüklenir.</span></span><span class="chev">›</span></button>
        <div class="sec" style="margin-top:22px"><h2>CSV<span>alan başına bir dosya, Excel'de açılır</span></h2>
        <div class="chips" style="flex-wrap:wrap">${editable.concat(FIELDS.filter((f) => f.kind === "passive")).map((f) => `<button class="chip${sel.has(f.k) ? " on" : ""}" data-sel="${f.k}">${f.name}</button>`).join("")}</div>
        <button class="act" data-act="csv" ${sel.size ? "" : 'style="opacity:.35"'}>${sel.size ? sel.size + " alanı CSV yap" : "Alan seç"}</button></div>
        <div class="note">Ruh hali CSV'sinde renk koordinatı da bulunur (analiz için); uygulamada sayı gösterilmez.</div>`,
      mount(el) {
        $("[data-act=full]", el).addEventListener("click", () => { fx("tap"); run(el, "iz-yedek-2026-12-17.zip"); });
        $$("[data-sel]", el).forEach((b) => b.addEventListener("click", () => { fx("tick"); sel.has(b.dataset.sel) ? sel.delete(b.dataset.sel) : sel.add(b.dataset.sel); renderPage(pg); }));
        $("[data-act=csv]", el).addEventListener("click", () => { if (!sel.size) return fx("reject"); fx("tap"); run(el, sel.size === 1 ? byK[[...sel][0]].name.toLowerCase() + "-2026-12-17.csv" : "iz-csv-2026-12-17.zip"); });
      },
    };
  };
  function run(el, name) {
    openSheet(`<h2>Hazırlanıyor</h2><div class="meta">${name}</div><div class="progress"><i></i></div>`, (sh) => {
      requestAnimationFrame(() => ($(".progress i", sh).style.width = "100%"));
      later(() => { closeSheet(); shareSheet(name); }, 1300);
    });
  }

  // ================================================================== settings
  SCREENS.settings = () => {
    const W = wakeDay() || new Date(2026, 11, 17, 7, 52);
    const t = (m) => hhmm(new Date(W.getTime() + m * 60000));
    const p = st.perms, pc = [p.activity, p.usage, p.notifAccess, p.hc.steps && p.hc.sleep && p.hc.bg].filter((x) => !x).length;
    return {
      title: "Ayarlar",
      body: `<div class="sec"><h2>Veri</h2>
        <button class="opt" data-go="import"><span class="og"><i></i></span><span class="ot"><b>İçe aktar</b><span>Uyku ve konum metni, Zaman Çizelgesi, yedek</span></span><span class="chev">›</span></button>
        <button class="opt" data-go="export"><span class="og"><i></i></span><span class="ot"><b>Dışa aktar</b><span>Tam yedek ya da CSV</span></span><span class="chev">›</span></button>
        <button class="opt" data-go="dataDelete"><span class="og"><i style="background:#ffb4bd;box-shadow:0 0 10px 2px rgba(255,160,170,.5)"></i></span><span class="ot"><b>Verileri sil</b><span>Bir alanın ya da hepsinin kayıtları</span></span><span class="chev">›</span></button></div>
        <div class="sec"><h2>Ses ve titreşim</h2><div class="card">
        <div class="set"><div class="row"><b>Ses</b></div><p>İz'in sesleri telefonun medya ses düzeyiyle birlikte çalar; bu ayar onun üstüne İz'in kendi düzeyidir.</p><div class="vol" id="vol"><div class="track"></div><div class="fill"></div><div class="knob"></div></div></div>
        <div class="set"><button class="row" data-sw="taps"><b>Dokunuş sesleri</b><span class="sw${Iz.settings.taps ? " on" : ""}"></span></button><p>Kapalıyken yalnız önemli anlar ses verir: oturum, ruh hali, bildirim, kayıt.</p></div>
        <div class="set"><button class="row" data-sw="haptics"><b>Titreşim</b><span class="sw${Iz.settings.haptics ? " on" : ""}"></span></button></div></div></div>
        <div class="sec"><h2>Hatırlatmalar</h2><div class="card">
        <div class="set"><button class="row" data-sw="moodNotif"><b>Ruh hali bildirimleri</b><span class="sw${st.moodNotif ? " on" : ""}"></span></button><p>Kalkıştan 1,5 saat sonra başlar, dört kez, dörder saat arayla. Uyku sürerken gelmez; bir saat içinde zaten ölçtüysen o bildirim atlanır.</p>
        <div class="rhythmline"><b class="ln"></b>${[0, 90, 330, 570, 810].map((m, i) => `<i class="${i ? "" : "w"}" style="left:${4 + (m / 810) * 90}%"></i><span class="${i ? "" : "up"}" style="left:${4 + (m / 810) * 90}%">${i ? t(m) : "kalkış " + t(0)}</span>`).join("")}</div></div>
        <div class="set"><div class="row"><b>Uyku kartı</b><span class="val">her zaman</span></div><p>Uyku sürerken bildirim çubuğunda kapanmayan kart; kaydırılırsa geri gelir.</p></div></div></div>
        <div class="sec"><h2>Sen</h2>
        <button class="opt" data-act="profile"><span class="og"><i></i></span><span class="ot"><b>Benim bilgilerim</b><span>Doğum tarihi ${longDay(IzData.PROFILE.birth)} ${IzData.PROFILE.birth.getFullYear()} · boy ${IzData.PROFILE.heightCm} cm (örnek)</span></span><span class="chev">›</span></button>
        <button class="opt" data-go="catalog" style="${fieldVars(byK.meal)}"><span class="og"><i></i></span><span class="ot"><b>Yemek kataloğu</b><span>Eklediğin ve düzenlediğin yemekler</span></span><span class="chev">›</span></button></div>
        <div class="sec"><h2>Bilgisayar</h2>${syncRow()}${duetRow()}
        <button class="opt" data-go="bridge" style="--c:var(--claude);--g:rgba(246,201,168,.5)"><span class="og"><i></i></span><span class="ot"><b>Claude köprüsü</b><span>Claude'un eklediği, düzelttiği ve sildiği kayıtlar</span></span><span class="chev">›</span></button></div>
        <div class="sec"><h2>Uygulama</h2>
        <button class="opt" data-go="permissions"><span class="og"><i></i></span><span class="ot"><b>İzinler</b><span>${pc ? pc + " izin eksik" : "hepsi verildi"}</span></span><span class="chev">›</span></button>
        <button class="opt" data-go="fields"><span class="og"><i></i></span><span class="ot"><b>Alanlar</b><span>Yeni alan, sıra, arşiv</span></span><span class="chev">›</span></button></div>
        <div class="note" style="text-align:center;margin-top:10px">İz 2 · veri bu telefonda ve yalnız senin bilgisayarında; İz başka hiçbir yere bağlanmaz.<br>Yazı tipleri: Barlow, IBM Plex (SIL Open Font License).</div>`,
      mount(el, pg) {
        const vol = $("#vol", el);
        const setVol = (v) => { Iz.settings.volume = Math.max(0, Math.min(1, v)); $(".fill", vol).style.width = Iz.settings.volume * 100 + "%"; $(".knob", vol).style.left = Iz.settings.volume * 100 + "%"; };
        setVol(Iz.settings.volume);
        let vd = false; const vAt = (e) => { const r = vol.getBoundingClientRect(); setVol((e.clientX - r.left) / r.width); };
        vol.addEventListener("pointerdown", (e) => { vd = true; vol.setPointerCapture(e.pointerId); vAt(e); });
        vol.addEventListener("pointermove", (e) => vd && vAt(e));
        vol.addEventListener("pointerup", () => { vd = false; Iz.play("notify"); Iz.log("ses düzeyi · %" + Math.round(Iz.settings.volume * 100)); });
        $$("[data-sw]", el).forEach((b) => b.addEventListener("click", () => {
          const k = b.dataset.sw;
          if (k === "moodNotif") st.moodNotif = !st.moodNotif; else Iz.settings[k] = !Iz.settings[k];
          fx("tap"); renderPage(pg);
        }));
        $$("[data-go]", el).forEach((b) => b.addEventListener("click", () => { fx("open"); push(b.dataset.go); }));
        $("[data-act=profile]", el).addEventListener("click", profileSheet);
      },
    };
  };

  // ================================================================== permissions
  const PERM = {
    activity: { name: "Fiziksel aktivite", why: "Uyku sürerken telefonun gece adımlarını kaydetmek için. Gece kalktığın anlar uykunun içinde görünür.", keep: "Yalnız uyku sürerken, adım olayının zamanı. Veri yalnız senin bilgisayarına gider.", field: "sleep" },
    usage: { name: "Kullanım verisi erişimi", why: "Ekran süresini ve telefonun kaç kez açıldığını saymak için. Telefon bunları zaten kaydeder; İz yalnız okur.", keep: "Günlük toplam ekran süresi ve açılma sayısı. Uygulama adları saklanmaz.", field: "screen" },
    notifAccess: { name: "Bildirim erişimi", why: "Günde kaç bildirim geldiğini saymak için.", keep: "Yalnız sayı. Bildirimin metni ve uygulamanın adı saklanmaz; izin metinleri görme gücü verse de İz onları okumaz.", field: "notif" },
    hc: { name: "Health Connect", why: "Saatinin adım ve uyku verisini okumak için (Mi Fitness yazar, İz okur). Arka planda okuma izniyle İz açık değilken de okur.", keep: "Adım ve saatin uyku kaydı. İz Health Connect'e yazmaz.", field: "steps" },
  };
  SCREENS.permissions = () => {
    const p = st.perms;
    const row = (k, name, ok, txt, denied) => `<button class="opt" data-perm="${k}" ${k ? "" : "disabled"}><span class="og"><i style="${ok ? "" : "background:#ffd9a8;box-shadow:0 0 10px 2px rgba(255,217,168,.5)"}"></i></span><span class="ot"><b>${name}</b><span>${txt}</span></span><span class="set"><span class="val ${ok ? "ok" : "no"}">${ok ? "verildi" : denied ? "reddedildi" : "verilmedi"}</span></span></button>`;
    const hc = p.hc;
    return {
      title: "İzinler", sub: "Ne için gerektiği, neyin saklandığı",
      body: row("", "Bildirimler", p.notifications, "Uyku kartı ve ruh hali bildirimleri") + row("", "Tam zamanlı alarmlar", p.exact, "Ruh hali bildirimleri dakikasında gelsin diye")
        + row("activity", PERM.activity.name, p.activity, p.activityDenied ? "Reddedildi: gece yalnız büyük hareketler kaydediliyor" : "Gece adımları (uyku sürerken)", p.activityDenied) + row("usage", PERM.usage.name, p.usage, "Ekran süresi ve açılma sayısı")
        + row("notifAccess", PERM.notifAccess.name, p.notifAccess, "Günlük bildirim sayısı")
        + `<button class="opt" data-perm="hc"><span class="og"><i style="${hc.steps && hc.sleep && hc.bg ? "" : "background:#ffd9a8;box-shadow:0 0 10px 2px rgba(255,217,168,.5)"}"></i></span><span class="ot"><b>Health Connect</b><span>Adım ${hc.steps ? "✓" : "✗"} · Uyku ${hc.sleep ? "✓" : "✗"} · Arka planda ${hc.bg ? "✓" : "✗"}</span></span><span class="set"><span class="val ${hc.steps && hc.sleep && hc.bg ? "ok" : "no"}">${hc.steps && hc.sleep && hc.bg ? "verildi" : "kısmen"}</span></span></button>`,
      mount(el) { $$("[data-perm]", el).forEach((b) => b.dataset.perm && b.addEventListener("click", () => { fx("open"); push("perm", { k: b.dataset.perm }); })); },
    };
  };
  SCREENS.perm = ({ k }) => {
    const P = PERM[k], f = byK[P.field];
    return {
      title: P.name,
      body: `<div class="illus" style="${fieldVars(f)}">${[[190, 70, 16], [110, 120, 6], [290, 110, 7], [150, 30, 4], [250, 40, 5]].map(([x, y, s], i) => `<i style="left:${x}px;top:${y}px;width:${s}px;height:${s}px;background:${i ? "#dcd8f5" : f.c};box-shadow:0 0 ${s * 2}px ${s / 2}px ${f.g}"></i>`).join("")}</div>
        <div class="sec"><h2>Neden</h2><div class="note" style="font-size:14px">${P.why}</div></div>
        <div class="sec"><h2>Ne saklanır</h2><div class="note" style="font-size:14px">${P.keep}</div></div>
        <div class="row2"><button class="act" data-act="go">Devam</button></div><div class="row2" style="margin-top:8px"><button class="act ghost" data-act="later">Şimdi değil</button></div>
        <div class="hint">Devam'dan sonraki ekran Android'indir.</div>`,
      mount(el) {
        $("[data-act=later]", el).addEventListener("click", () => pop());
        $("[data-act=go]", el).addEventListener("click", () => { fx("tap"); systemPerm(k); });
      },
    };
  };
  function granted(k) { sysHide(); fx("save"); pop(true); refresh(); whisper(PERM[k].name + " · izin verildi"); }
  function systemPerm(k, fromSleep) {
    if (k === "activity") return sysShow(`<div class="dimbg"></div><div class="dlg"><div class="ic"></div><h3>İz'in fiziksel aktivitenize erişmesine izin verilsin mi?</h3><div class="b"><button data-a="1">İzin ver</button><button data-a="0">İzin verme</button></div></div>`, (s) => $$("[data-a]", s).forEach((b) => b.addEventListener("click", () => {
      if (b.dataset.a === "1") { st.perms.activity = true; st.perms.activityDenied = false; if (fromSleep) { sysHide(); fx("save"); whisper("Gece adımları da kaydedilecek"); } else granted(k); }
      else { st.perms.activityDenied = true; sysHide(); Iz.play("back"); if (!fromSleep) pop(true); refresh(); whisper("Gece yalnız büyük hareketlerle kaydedilecek; izni Ayarlar › İzinler'den verebilirsin", 3600); }
    })));
    if (k === "usage" || k === "notifAccess") {
      const t = k === "usage" ? "Kullanım verisi erişimi" : "Bildirim erişimi";
      return sysShow(`<div class="full"><div class="bar"><button data-a="x">‹</button><span>${t}</span></div><div class="item"><span class="appic"><i></i></span><span>İz<small>${k === "usage" ? "İzin verilmedi" : "Bildirimleri okuyamaz"}</small></span><span class="tg" data-a="t"></span></div><div class="item" style="opacity:.5"><span class="appic" style="background:#2a2a34"></span><span>Saat<small>İzin verilmedi</small></span><span class="tg"></span></div></div>`, (s) => {
        $("[data-a=x]", s).addEventListener("click", () => { sysHide(); Iz.play("back"); });
        $("[data-a=t]", s).addEventListener("click", (e) => {
          e.currentTarget.classList.add("on");
          if (k === "usage") { st.perms.usage = true; later(() => granted(k), 500); return; }
          s.insertAdjacentHTML("beforeend", `<div class="dimbg"></div><div class="dlg"><h3>İz'in bildirimlere erişmesine izin verilsin mi?</h3><div class="b"><button data-a="ok">İzin ver</button><button data-a="no">İzin verme</button></div></div>`);
          $("[data-a=ok]", s).addEventListener("click", () => { st.perms.notifAccess = true; granted(k); });
          $("[data-a=no]", s).addEventListener("click", () => { sysHide(); Iz.play("back"); });
        });
      });
    }
    if (k === "hc") {
      const h = { ...st.perms.hc };
      return sysShow(`<div class="hc"><h3>İz'in Health Connect'te şunlara erişmesine izin verilsin mi?</h3>${[["steps", "Adım"], ["sleep", "Uyku"], ["bg", "Arka planda okuma"]].map(([kk, n]) => `<div class="item"><span>${n}</span><span class="tg${h[kk] ? " on" : ""}" data-t="${kk}"></span></div>`).join("")}<div class="b"><button data-a="no">İptal</button><button class="p" data-a="ok">İzin ver</button></div></div>`, (s) => {
        $$("[data-t]", s).forEach((t) => t.addEventListener("click", () => { h[t.dataset.t] = !h[t.dataset.t]; t.classList.toggle("on", h[t.dataset.t]); }));
        $("[data-a=no]", s).addEventListener("click", () => { sysHide(); Iz.play("back"); });
        $("[data-a=ok]", s).addEventListener("click", () => { st.perms.hc = h; granted(k); });
      });
    }
  }

  // ================================================================== data delete
  SCREENS.dataDelete = (params, pg) => {
    const sel = pg.params.sel;
    const opts = FIELDS.map((f) => `<button class="chip${sel === f.k ? " on" : ""}" data-sel="${f.k}">${f.name}</button>`).join("") + `<button class="chip${sel === "all" ? " on" : ""}" data-sel="all" style="${sel === "all" ? "background:#ffb4bd" : "color:#ffb4bd"}">Tüm veriler</button>`;
    const what = sel === "all" ? "Bütün alanların bütün kayıtları silinir; hazır alanlar boş olarak kalır, senin alanların da silinir." : sel ? `${byK[sel].name} alanının ${byK[sel].kind === "passive" ? "toplanmış bütün verisi" : R[sel].length + " kaydı"} silinir; alan kalır.` : "";
    return {
      title: "Verileri sil",
      body: `<div class="sec"><h2>Ne silinsin</h2><div class="chips" style="flex-wrap:wrap">${opts}</div></div>`
        + (sel ? `<div class="warn">${what} Geri alınamaz.</div><div class="acts" style="margin-top:12px"><button class="pill" data-act="exp">Önce yedek al</button></div><div class="row2"><button class="act danger hold" data-hold="1" style="--t:1.6s"><i class="fillh"></i><span>Basılı tut: sil</span></button></div>` : `<div class="note">Bir alan ya da “Tüm veriler” seç.</div>`),
      mount(el) {
        $$("[data-sel]", el).forEach((b) => b.addEventListener("click", () => { fx("tick"); pg.params.sel = b.dataset.sel; renderPage(pg); }));
        const ex = $("[data-act=exp]", el); if (ex) ex.addEventListener("click", () => { fx("open"); push("export", {}); });
        wireHold($("[data-hold]", el), () => {
          const ks = sel === "all" ? FIELDS.map((f) => f.k) : [sel];
          if (sel === "all") { FIELDS.filter((f) => f.custom).forEach((f) => { FIELDS.splice(FIELDS.indexOf(f), 1); delete byK[f.k]; delete R[f.k]; }); buildHome(); }
          ks.filter((k) => byK[k] || R[k]).forEach((k) => { if (R[k]) R[k].length = 0; if (PASSIVE[k]) PASSIVE[k].forEach((x) => { x[1] = 0; if (x[2] != null) x[2] = 0; }); });
          Object.keys(st.running).forEach((k) => ks.includes(k) && delete st.running[k]);
          Iz.log("veri silindi · " + (sel === "all" ? "tümü" : byK[sel].name));
          pop(true); whisper(sel === "all" ? "Bütün veriler silindi" : byK[sel].name + " kayıtları silindi");
        });
      },
    };
  };

  // ================================================================== fields
  SCREENS.fields = () => ({
    title: "Alanlar", sub: "Gökteki yıldızlar",
    right: `<button class="ibtn" data-act="new" aria-label="Yeni alan">${ICON.plus}</button>`,
    body: FIELDS.map((f) => `<button class="opt" data-f="${f.k}" style="${fieldVars(f)}"><span class="og"><i></i></span><span class="ot"><b>${esc(f.name)}</b><span>${{ session: "Oturum", mood: "Anlık · renk", water: "Anlık · ml", daily: "Günlük · " + (f.type || ""), location: "Günlük yer ve içe aktarılan noktalar", passive: "Kendiliğinden" }[f.kind]}${f.custom ? " · senin alanın" : ""}</span></span><span class="chev">›</span></button>`).join("")
      + `<div class="row2"><button class="act" data-act="new">Yeni alan</button></div>`,
    mount(el) {
      $$("[data-act=new]", el).forEach((b) => b.addEventListener("click", () => { fx("open"); push("newField"); }));
      $$("[data-f]", el).forEach((b) => b.addEventListener("click", () => fieldSheet(b.dataset.f)));
    },
  });
  function fieldSheet(k) {
    const f = byK[k];
    openSheet(`<h2>${esc(f.name)}</h2><div class="meta">${f.custom ? "Senin alanın · " + f.type : "Hazır alan"}</div>`
      + (f.custom ? `<div class="fld"><label>Ad</label><input class="inp" data-in="name" value="${esc(f.name)}"></div><div class="fld"><label>Birim</label><input class="inp" data-in="unit" value="${esc(f.unit || "")}"></div><div class="note" style="margin-top:10px">Tür kayıt girildikten sonra değişmez.</div><div class="row2"><button class="act" data-act="save">Kaydet</button></div><div class="row2" style="margin-top:8px"><button class="act ghost" data-act="archive">Arşivle (gökten kalkar, kayıtlar kalır)</button></div>`
        : `<div class="note" style="margin-top:12px">Hazır alanın adı ve türü değişmez. Kayıtlarını silmek için Ayarlar › Verileri sil.</div><div class="row2"><button class="act ghost" data-act="close">Tamam</button></div>`), (sh) => {
      fx("open");
      const c = $("[data-act=close]", sh); if (c) c.addEventListener("click", () => { closeSheet(); Iz.play("back"); });
      const s = $("[data-act=save]", sh); if (s) s.addEventListener("click", () => { f.name = $("[data-in=name]", sh).value || f.name; f.unit = $("[data-in=unit]", sh).value; closeSheet(); fx("save"); buildHome(); refresh(); });
      const a = $("[data-act=archive]", sh); if (a) a.addEventListener("click", () => { FIELDS.splice(FIELDS.indexOf(f), 1); delete byK[k]; closeSheet(); fx("delete"); home(); buildHome(); whisper(f.name + " arşivlendi"); });
    });
  }
  SCREENS.newField = (params, pg) => {
    const p = pg.params; p.type = p.type || "Sayı";
    const TYPES = [["Sayı", "Bir sayı ve birimi (fincan, kg)"], ["Süre", "Gün başına bir süre"], ["Puan", "1-5 arası"], ["Evet/Hayır", "Yapıldı mı"], ["Seçim", "Kendi seçeneklerin"]];
    return {
      title: "Yeni alan", sub: "Gökte kendi yerine doğar",
      body: `<div class="fld" style="margin-top:0"><label>Ad</label><input class="inp" data-in="name" value="${esc(p.name || "")}" placeholder="örnek: Meditasyon"></div>
        <div class="fld"><label>Tür</label>${TYPES.map(([t, d]) => `<button class="opt${p.type === t ? " sel" : ""}" data-type="${t}" style="min-height:56px;padding:12px 14px"><span class="ot"><b>${t}</b><span>${d}</span></span></button>`).join("")}</div>
        ${p.type === "Sayı" ? `<div class="fld"><label>Birim</label><input class="inp" data-in="unit" value="${esc(p.unit || "")}" placeholder="örnek: dakika, sayfa"></div>` : ""}
        ${p.type === "Seçim" ? `<div class="fld"><label>Seçenekler</label><input class="inp" data-in="options" value="${esc(p.options || "")}" placeholder="virgülle: ev, ofis, kafe"></div>` : ""}
        <div class="note" style="margin-top:12px">Süre ölçen şeyler (başlat ve bitir) için hazır oturum alanları vardır; yeni oturum alanı mimarinin ayrı bir kararıdır.</div>
        <div class="row2"><button class="act" data-act="create">Göğe ekle</button></div>`,
      mount(el) {
        const keep = () => $$("[data-in]", el).forEach((i) => (p[i.dataset.in] = i.value));
        $$("[data-type]", el).forEach((b) => b.addEventListener("click", () => { keep(); p.type = b.dataset.type; fx("tick"); renderPage(pg); }));
        $("[data-act=create]", el).addEventListener("click", () => {
          keep();
          if (!p.name) { fx("reject"); return whisper("Bir ad yaz"); }
          const opts = (p.options || "").split(",").map((x) => x.trim()).filter(Boolean);
          if (p.type === "Seçim" && opts.length < 2) { fx("reject"); return whisper("En az iki seçenek yaz"); }
          createField(p.name, p.type, p.unit, opts);
        });
      },
    };
  };
  const PALETTE = ["#f3dcc4", "#d8f0ff", "#ffe0f0", "#e8ffd8", "#fff3c4", "#e0e4ff", "#ffd8d0", "#d4fff4"];
  function createField(name, type, unit, options) {
    const c = PALETTE[FIELDS.filter((f) => f.custom).length % PALETTE.length];
    const k = "u" + FIELDS.length + "_" + Math.floor(IzData.rnd() * 1e4);
    const nf = { k, name, kind: "daily", type, unit: unit || (type === "Süre" ? "dk" : type === "Puan" ? "puan" : type === "Evet/Hayır" ? "kez" : ""), options: options || [], s: 7, c, g: "rgba(230,220,255,.4)", custom: true, x: 0, y: 0 };
    placeStar(nf);
    FIELDS.splice(FIELDS.findIndex((f) => f.kind === "passive"), 0, nf); byK[k] = nf; R[k] = [];
    home(); buildHome();
    const el = $(`.star[data-k="${k}"]`); el.classList.add("born");
    fx("done"); Iz.log("yeni alan · " + name + " · yer " + nf.x + "," + nf.y);
    later(() => { el.scrollIntoView({ block: "center", behavior: "smooth" }); }, 50);
    whisper(esc(name) + " gökte doğdu");
    return nf;
  }


  // ================================================================== meal entry with the catalog
  // The catalog values are samples ("örnek"); the real catalog comes from  (foods.json + user_foods).
  const UN = IzData.UNITS;
  function foods() {
    const out = [];
    IzData.CATALOG.forEach((c) => { const u = IzData.USER_FOODS.find((x) => x.baseKey === c.key); if (!(u && u.hidden)) out.push(u ? { ...u, aliases: u.aliases || c.aliases, edited: true, base: c } : c); });
    IzData.USER_FOODS.filter((u) => !u.baseKey).forEach((u) => out.push({ ...u, mine: true }));
    return out;
  }
  function calc(fd, u, q, gOverride) {
    const un = fd.units.find((x) => x.u === u) || fd.units[0];
    const g = gOverride != null ? gOverride : un.g == null ? null : Math.round(q * un.g);
    const kcal = fd.kcalPerUnit && gOverride == null ? Math.round(q * fd.kcalPerUnit[un.u]) : g == null ? 0 : Math.round((g * (fd.kcal100 || 0)) / 100);
    return { key: fd.key, name: fd.name, u: un.u, q, g, kcal, gEdited: gOverride != null };
  }
  const qTxt = (q) => String(q).replace(".", ",");
  // Search folds Turkish letters (ı→i, ş→s, ğ→g, ü→u, ö→o, ç→c, â→a) on both sides and matches names and synonyms.
  const fold = (t) => t.toLocaleLowerCase("tr").replace(/ı/g, "i").replace(/ş/g, "s").replace(/ğ/g, "g").replace(/ü/g, "u").replace(/ö/g, "o").replace(/ç/g, "c").replace(/[âà]/g, "a").replace(/î/g, "i").replace(/û/g, "u");
  // Frequent foods (örnek rule, the real one is the architect's): items of the last 30 days counted by food; ties by the most recent use.
  function frequent(n) {
    const cnt = {}, last = {}, from = new Date(Iz.clock.getTime() - 30 * 86400000);
    R.meal.forEach((m) => m.start >= from && (m.items || []).forEach((it) => { if (!it.key || it.key.startsWith("x_")) return; cnt[it.key] = (cnt[it.key] || 0) + 1; if (!last[it.key] || m.start > last[it.key]) last[it.key] = m.start; }));
    const fs = foods();
    return Object.keys(cnt).sort((a, b) => cnt[b] - cnt[a] || last[b] - last[a]).map((k) => fs.find((f) => f.key === k)).filter(Boolean).slice(0, n);
  }
  SCREENS.meal = ({ id }, pg) => {
    const p = pg.params;
    if (!p.d) { const r = id && R.meal.find((x) => x.id === id); p.d = r ? { ...r, items: (r.items || []).map((it) => ({ ...it })) } : { start: new Date(Iz.clock.getTime() - 20 * 60000), end: new Date(Iz.clock), items: [], by: "user", src: "manual", note: "" }; p.rec = r || null; }
    const d = p.d, tot = d.items.reduce((t, it) => t + it.kcal, 0);
    return {
      title: p.rec ? "Yemek" : "Yemek ekle", sub: p.rec ? Iz.dateText(p.rec.start) : "Yendikten sonra da girilebilir",
      body: `<div class="fld" style="margin-top:0"><label>Başlangıç</label><button class="tchip" data-tchip="s"><span class="v"></span><em>değiştir</em></button>${wheelHtml("s")}</div>
        <div class="fld"><label>Bitiş</label><button class="tchip" data-tchip="e"><span class="v"></span><em>değiştir</em></button>${wheelHtml("e")}</div><div data-warn></div>
        <div class="sec" style="margin-top:20px"><h2>Ne yendi<span>${d.items.length} kalem</span></h2>${d.items.map((it, i) => `<div class="rec" style="${fieldVars(byK.meal)}"><span class="g"><i></i></span><span class="m"><b>${esc(it.name)}</b><span>${qTxt(it.q)} ${UN[it.u] || it.u}${it.g ? " ≈ " + it.g + " g" : ""}${it.key && it.key.startsWith("x_") ? " · katalog dışı, tahminin" : ""}</span></span><span class="r">${it.kcal} kcal</span><button class="ibtn" data-rm="${i}" aria-label="Kalemi çıkar">×</button></div>`).join("") || `<div class="empty" style="padding:18px 0">Henüz kalem yok.</div>`}
        <div class="sumrow" style="border:0"><span>Toplam</span><b>≈ ${tot.toLocaleString("tr-TR")} kcal</b></div></div>
        <div class="acts"><button class="pill main" data-act="pick" style="--c:${byK.meal.c}">Katalogdan ekle</button><button class="pill" data-act="off">Katalogda yok</button></div>
        <div class="fld"><label>Not</label><input class="inp" data-in="note" value="${esc(d.note || "")}" placeholder="istersen"></div>
        ${p.rec && p.rec.by === "claude" ? `<div class="byline"><span class="by-claude">${SPARK}Claude ekledi</span> · köprüden</div>` : ""}
        <div class="row2"><button class="act" data-act="save" style="--c:${byK.meal.c}">Kaydet</button></div>${p.rec ? `<div class="row2" style="margin-top:8px"><button class="act danger" data-act="del">Sil</button></div>` : ""}`,
      mount(el) {
        const warn = () => { $("[data-warn]", el).innerHTML = d.start >= d.end ? `<div class="warn">Bitiş başlangıçtan sonra olmalı.</div>` : overlapWarn("meal", p.rec, d.start, d.end); };
        wireWheel(el, "s", () => d.start, (v) => { d.start = v; warn(); });
        wireWheel(el, "e", () => d.end, (v) => { d.end = v; warn(); });
        warn();
        $$("[data-rm]", el).forEach((b) => b.addEventListener("click", () => { d.items.splice(+b.dataset.rm, 1); fx("back"); renderPage(pg); }));
        $("[data-act=pick]", el).addEventListener("click", () => { fx("open"); push("foodPick", { draft: d, mealPg: pg }); });
        $("[data-act=off]", el).addEventListener("click", () => offCatalog(d, pg));
        $("[data-in=note]", el).addEventListener("input", (e) => (d.note = e.target.value));
        $("[data-act=save]", el).addEventListener("click", () => {
          if (d.start >= d.end) return fx("reject");
          if (!d.items.length) { fx("reject"); return whisper("En az bir kalem ekle"); }
          if (p.rec) Object.assign(p.rec, d); else { d.id = IzData.newId(); R.meal.unshift(d); }
          R.meal.sort((a, b) => b.start - a.start);
          fx("save"); pop(true); refresh(); whisper(p.rec ? "Yemek güncellendi" : "Yemek eklendi · ≈ " + tot + " kcal");
        });
        const del = $("[data-act=del]", el); if (del) del.addEventListener("click", () => { pop(true); confirmDelete("meal", p.rec); });
      },
    };
  };
  SCREENS.foodPick = (params, pg) => {
    const p = pg.params; p.cat = p.cat || "Tümü";
    const all = foods().filter((f) => p.cat === "Tümü" || f.cat === p.cat);
    const preview = (f) => { const u = f.units[0]; const it = calc(f, u.u, 1); return `1 ${UN[u.u]}${it.g ? " ≈ " + it.g + " g" : ""} ≈ ${it.kcal} kcal`; };
    const rowHtml = (f, cls) => `<button class="rec ${cls || ""}" data-food="${f.key}" data-fold="${esc(fold([f.name].concat(f.aliases || []).join(" | ")))}" style="${fieldVars(byK.meal)}"><span class="g"><i></i></span><span class="m"><b>${esc(f.name)}${f.edited ? ' <span style="display:inline;font-size:11.5px;color:var(--lav)">· düzenlendi</span>' : f.mine ? ' <span style="display:inline;font-size:11.5px;color:var(--lav)">· senin</span>' : ""}</b><span>${f.cat} · ${preview(f)}</span><span class="alias" hidden></span></span><span class="chev">›</span></button>`;
    const fr = p.cat === "Tümü" ? frequent(6) : [];
    return {
      title: "Katalog", sub: "Örnek değerler · gerçek katalog foods.json'dan",
      body: `<input class="inp" data-q placeholder="Yemek ara: makarna, cay, spagetti…" autocomplete="off">
        <div class="chips" style="margin-top:10px">${["Tümü"].concat(IzData.CATS).map((c) => `<button class="chip${p.cat === c ? " on" : ""}" data-cat="${c}">${c}</button>`).join("")}</div>
        ${fr.length ? `<div class="sec freq"><h2>Sık kullanılanlar<span>son 30 gün</span></h2>${fr.map((f) => rowHtml(f, "fr")).join("")}</div><div class="sec allh"><h2>Bütün yemekler</h2></div>` : ""}
        ${all.map((f) => rowHtml(f, "all")).join("")}<div class="empty" data-none hidden>Bulunamadı. "Katalogda yok" ile kendin ekle.</div>`,
      mount(el) {
        const q = $("[data-q]", el);
        const apply = () => {
          const t = fold(q.value.trim());
          $$(".freq, .allh", el).forEach((x) => (x.hidden = !!t));
          let n = 0;
          $$(".rec.all", el).forEach((b) => {
            const parts = b.dataset.fold.split(" | "), ok = !t || parts.some((x) => x.includes(t));
            b.hidden = !ok; if (ok) n++;
            const al = $(".alias", b), via = t && !parts[0].includes(t) ? parts.slice(1).find((x) => x.includes(t)) : null;
            al.hidden = !via; if (via) al.textContent = "eşanlam: " + via;
          });
          $$(".rec.fr", el).forEach((b) => (b.hidden = !!t));
          $("[data-none]", el).hidden = n > 0;
        };
        q.addEventListener("input", apply);
        $$("[data-cat]", el).forEach((b) => b.addEventListener("click", () => { p.cat = b.dataset.cat; fx("tick"); renderPage(pg); }));
        $$("[data-food]", el).forEach((b) => b.addEventListener("click", () => itemSheet(foods().find((f) => f.key === b.dataset.food), p.draft, p.mealPg)));
      },
    };
  };
  function itemSheet(fd, draft, mealPg) {
    const st2 = { u: fd.units.find((x) => x.default) ? fd.units.find((x) => x.default).u : fd.units[0].u, q: 1, g: null };
    const draw = (sh) => {
      const it = calc(fd, st2.u, st2.q, st2.g);
      $("[data-prev]", sh).innerHTML = `${qTxt(st2.q)} ${UN[st2.u]} ${fd.name.toLocaleLowerCase("tr")}${it.g ? ` ≈ <b>${it.g} g</b>` : ""} ≈ <b>${it.kcal} kcal</b>`;
      $("[data-qv]", sh).textContent = qTxt(st2.q);
      $$("[data-u]", sh).forEach((b) => b.classList.toggle("on", b.dataset.u === st2.u));
    };
    openSheet(`<h2>${esc(fd.name)}</h2><div class="meta">${fd.cat}${fd.edited ? " · senin düzenlemen" : ""} · örnek değer</div>
      <div class="fld"><label>Birim</label><div class="presets" style="--c:${byK.meal.c};flex-wrap:wrap">${fd.units.map((u) => `<button data-u="${u.u}">${UN[u.u]}</button>`).join("")}</div></div>
      <div class="fld"><label>Miktar</label><div class="stepper"><button data-dq="-0.25">−</button><b data-qv></b><button data-dq="0.25">+</button><button class="pill" data-dq="1" style="width:auto;border-radius:18px">+1</button></div></div>
      <div class="fld"><label>Gram (isteğe bağlı, tartıldıysa)</label><input class="inp" data-g inputmode="numeric" placeholder="boş: birimden hesaplanır"></div>
      <div class="card" style="margin-top:14px;font-size:15px" data-prev></div>
      <div class="row2"><button class="act" data-act="add" style="--c:${byK.meal.c}">Ekle</button></div>`, (sh) => {
      fx("open"); draw(sh);
      $$("[data-u]", sh).forEach((b) => b.addEventListener("click", () => { st2.u = b.dataset.u; fx("tick"); draw(sh); }));
      $$("[data-dq]", sh).forEach((b) => b.addEventListener("click", () => { st2.q = Math.max(0.25, Math.min(20, st2.q + +b.dataset.dq)); fx("tick"); draw(sh); }));
      $("[data-g]", sh).addEventListener("input", (e) => { const v = parseInt(e.target.value, 10); st2.g = v >= 1 && v <= 3000 ? v : null; draw(sh); });
      $("[data-act=add]", sh).addEventListener("click", () => {
        draft.items.push(calc(fd, st2.u, st2.q, st2.g)); closeSheet(); fx("save");
        const top = stack[stack.length - 1]; if (top && top.name === "foodPick") pop(true);
        renderPage(mealPg); whisper(fd.name + " eklendi");
      });
    });
  }
  function offCatalog(draft, mealPg) {
    const st2 = { u: "tabak", q: 1 };
    openSheet(`<h2>Katalogda olmayan yemek</h2><div class="meta">Kalori senin tahminin</div>
      <div class="fld"><label>Ad</label><input class="inp" data-in="name" placeholder="örnek: teyzemin sarması"></div>
      <div class="fld"><label>Birim</label><div class="chips" style="flex-wrap:wrap">${Object.entries(UN).map(([k, n]) => `<button class="chip${k === "tabak" ? " on" : ""}" data-u="${k}">${n}</button>`).join("")}</div></div>
      <div class="fld"><label>Miktar</label><div class="stepper"><button data-dq="-0.25">−</button><b data-qv>1</b><button data-dq="0.25">+</button></div></div>
      <div class="fld"><label>Tahmini kalori (bu miktarın)</label><input class="inp" data-in="kcal" inputmode="numeric" placeholder="kcal"></div>
      <div class="set" style="border:0;padding:14px 0 0"><button class="row" data-keep><b style="font-weight:400;font-size:14.5px">Kataloğuma da ekle</b><span class="sw on"></span></button></div>
      <div class="row2"><button class="act" data-act="add" style="--c:${byK.meal.c}">Ekle</button></div>`, (sh) => {
      fx("open"); let keep = true;
      $$("[data-u]", sh).forEach((b) => b.addEventListener("click", () => { st2.u = b.dataset.u; $$("[data-u]", sh).forEach((x) => x.classList.toggle("on", x === b)); fx("tick"); }));
      $$("[data-dq]", sh).forEach((b) => b.addEventListener("click", () => { st2.q = Math.max(0.25, st2.q + +b.dataset.dq); $("[data-qv]", sh).textContent = qTxt(st2.q); fx("tick"); }));
      $("[data-keep]", sh).addEventListener("click", () => { keep = !keep; $("[data-keep] .sw", sh).classList.toggle("on", keep); fx("tap"); });
      $("[data-act=add]", sh).addEventListener("click", () => {
        const name = $("[data-in=name]", sh).value.trim(), kcal = parseInt($("[data-in=kcal]", sh).value, 10);
        if (!name || !(kcal >= 0 && kcal <= 5000)) { fx("reject"); return whisper("Ad ve tahmini kalori gerekli"); }
        const key = "x_" + Math.floor(IzData.rnd() * 1e6);
        draft.items.push({ key, name, u: st2.u, q: st2.q, g: null, kcal });
        if (keep) IzData.USER_FOODS.push({ baseKey: null, key: "u" + key, name, cat: "Benim yemeklerim", kcal100: null, kcalPerUnit: { [st2.u]: Math.round(kcal / st2.q) }, units: [{ u: st2.u, g: null }], by: "user" });
        closeSheet(); fx("save"); renderPage(mealPg); whisper(name + " eklendi" + (keep ? ", kataloğunda da" : ""));
      });
    });
  }

  // ================================================================== catalog management
  SCREENS.catalog = (params, pg) => {
    const p = pg.params; p.cat = p.cat || "Tümü";
    const list = IzData.CATALOG.map((c) => { const u = IzData.USER_FOODS.find((x) => x.baseKey === c.key); return u ? { ...u, edited: true, base: c } : c; }).concat(IzData.USER_FOODS.filter((u) => !u.baseKey).map((u) => ({ ...u, mine: true })));
    const shown = list.filter((f) => p.cat === "Tümü" || (p.cat === "Benim" ? f.mine || f.edited : f.cat === p.cat));
    return {
      title: "Yemek kataloğu", sub: "Örnek katalog · senin eklediklerin ve düzenlediklerin",
      right: `<button class="ibtn" data-act="new" aria-label="Yemek ekle">${ICON.plus}</button>`,
      body: `<div class="chips">${["Tümü", "Benim"].concat(IzData.CATS).map((c) => `<button class="chip${p.cat === c ? " on" : ""}" data-cat="${c}">${c}</button>`).join("")}</div>
        ${shown.map((f) => `<button class="rec" data-food="${f.key}" style="${fieldVars(byK.meal)}"><span class="g${f.hidden ? " half" : ""}"><i></i></span><span class="m"><b>${esc(f.name)}</b><span>${f.cat}${f.edited ? " · düzenlendi" : f.mine ? " · senin" : ""}${f.hidden ? " · gizli" : ""} · ${f.kcal100 != null ? f.kcal100 + " kcal/100 g" : "birim başına kalori"}</span></span><span class="chev">›</span></button>`).join("")}
        <div class="row2"><button class="act" data-act="new">Yemek ekle</button></div>`,
      mount(el) {
        $$("[data-cat]", el).forEach((b) => b.addEventListener("click", () => { p.cat = b.dataset.cat; fx("tick"); renderPage(pg); }));
        $$("[data-act=new]", el).forEach((b) => b.addEventListener("click", () => { fx("open"); push("foodEdit", {}); }));
        $$("[data-food]", el).forEach((b) => b.addEventListener("click", () => { fx("open"); push("foodEdit", { key: b.dataset.food }); }));
      },
    };
  };
  SCREENS.foodEdit = ({ key }, pg) => {
    const p = pg.params;
    const base = key && IzData.CATALOG.find((c) => c.key === key);
    const user = key && IzData.USER_FOODS.find((u) => u.key === key || u.baseKey === key);
    if (!p.d) { const src = user || base; p.d = src ? JSON.parse(JSON.stringify(src)) : { name: "", cat: IzData.CATS[0], kcal100: null, units: [{ u: "tabak", g: 250 }] }; p.perUnit = !!(p.d.kcalPerUnit); }
    const d = p.d;
    return {
      title: base ? d.name || base.name : key ? d.name : "Yemek ekle", sub: base ? (user ? "Hazır yemek · senin düzenlemen" : "Hazır yemek") : "Senin yemeğin",
      body: `${base && user ? `<div class="ro"><i class="dotmark"></i><span>Varsayılan: ${base.kcal100} kcal/100 g · ${base.units.map((u) => UN[u.u] + " " + u.g + " g").join(", ")}</span></div>` : ""}
        <div class="fld" style="margin-top:0"><label>Ad</label><input class="inp" data-in="name" value="${esc(d.name)}"></div>
        <div class="fld"><label>Kategori</label><div class="chips" style="flex-wrap:wrap">${IzData.CATS.concat(["Benim yemeklerim"]).map((c) => `<button class="chip${d.cat === c ? " on" : ""}" data-cat="${c}">${c}</button>`).join("")}</div></div>
        <div class="fld"><label>Kalori</label><div class="chips"><button class="chip${p.perUnit ? "" : " on"}" data-pu="0">100 gramda</button><button class="chip${p.perUnit ? " on" : ""}" data-pu="1">birim başına</button></div>
        ${p.perUnit ? "" : `<input class="inp" data-in="kcal100" inputmode="numeric" value="${d.kcal100 ?? ""}" placeholder="kcal / 100 g">`}</div>
        <div class="fld"><label>Birimler ve porsiyon</label>${d.units.map((u, i) => `<div style="display:flex;gap:8px;margin-bottom:8px;align-items:center"><span class="tchip" style="flex:0 0 120px">${UN[u.u]}</span><input class="inp" data-ug="${i}" inputmode="numeric" value="${u.g ?? ""}" placeholder="${p.perUnit ? "gram (isteğe bağlı)" : "gram"}">${p.perUnit ? `<input class="inp" data-uk="${i}" inputmode="numeric" value="${(d.kcalPerUnit || {})[u.u] ?? ""}" placeholder="kcal">` : ""}</div>`).join("")}
        <div class="chips" style="flex-wrap:wrap">${Object.entries(UN).filter(([k]) => !d.units.some((u) => u.u === k)).map(([k, n]) => `<button class="chip" data-addu="${k}">+ ${n}</button>`).join("")}</div></div>
        <div class="row2"><button class="act" data-act="save">Kaydet</button></div>
        ${base && user ? `<div class="row2" style="margin-top:8px"><button class="act ghost" data-act="reset">Varsayılana dön</button></div>` : ""}
        ${base ? `<div class="row2" style="margin-top:8px"><button class="act ghost" data-act="hide">${user && user.hidden ? "Yeniden göster" : "Seçimde gizle"}</button></div>` : ""}
        <div class="note" style="margin-top:10px">Değişiklik yalnız bundan sonraki kayıtlara uygulanır; eski yemeklerin kalorisi değişmez.</div>`,
      mount(el) {
        const keep = () => { d.name = $("[data-in=name]", el).value; const k1 = $("[data-in=kcal100]", el); if (k1) d.kcal100 = k1.value === "" ? null : +k1.value; $$("[data-ug]", el).forEach((i) => (d.units[+i.dataset.ug].g = i.value === "" ? null : +i.value)); $$("[data-uk]", el).forEach((i) => { d.kcalPerUnit = d.kcalPerUnit || {}; d.kcalPerUnit[d.units[+i.dataset.uk].u] = +i.value || 0; }); };
        $$("[data-cat]", el).forEach((b) => b.addEventListener("click", () => { keep(); d.cat = b.dataset.cat; fx("tick"); renderPage(pg); }));
        $$("[data-pu]", el).forEach((b) => b.addEventListener("click", () => { keep(); p.perUnit = b.dataset.pu === "1"; if (p.perUnit) d.kcalPerUnit = d.kcalPerUnit || {}; else delete d.kcalPerUnit; fx("tick"); renderPage(pg); }));
        $$("[data-addu]", el).forEach((b) => b.addEventListener("click", () => { keep(); d.units.push({ u: b.dataset.addu, g: null }); fx("tick"); renderPage(pg); }));
        $("[data-act=save]", el).addEventListener("click", () => {
          keep();
          const bad = !d.name || (!p.perUnit && !(d.kcal100 >= 0 && d.kcal100 <= 900)) || (!p.perUnit && d.units.some((u) => !(u.g >= 1 && u.g <= 2000)));
          if (bad) { fx("reject"); return whisper(p.perUnit ? "Ad gerekli" : "Ad, 100 gramdaki kalori (0-900) ve her birimin gramı (1-2000) gerekli"); }
          if (base) { const row = { ...d, baseKey: base.key, key: base.key, by: "user" }; if (user) Object.assign(user, row); else IzData.USER_FOODS.push(row); }
          else if (user) Object.assign(user, d); else IzData.USER_FOODS.push({ ...d, baseKey: null, key: "u_" + Math.floor(IzData.rnd() * 1e6), by: "user" });
          fx("save"); pop(true); whisper(d.name + " kaydedildi");
        });
        const r = $("[data-act=reset]", el); if (r) r.addEventListener("click", () => { IzData.USER_FOODS.splice(IzData.USER_FOODS.indexOf(user), 1); fx("back"); pop(true); whisper(base.name + " varsayılana döndü"); });
        const h = $("[data-act=hide]", el); if (h) h.addEventListener("click", () => { if (user) user.hidden = !user.hidden; else IzData.USER_FOODS.push({ ...JSON.parse(JSON.stringify(base)), baseKey: base.key, hidden: true, by: "user" }); fx("tap"); pop(true); whisper(base.name + (user && !user.hidden ? " yeniden görünür" : " seçimde gizlendi")); });
      },
    };
  };

  // ================================================================== my details
  function profileSheet() {
    const P = IzData.PROFILE, d = { birth: new Date(P.birth), h: P.heightCm };
    openSheet(`<h2>Benim bilgilerim</h2><div class="meta">Tek değer, kayıt değil · örnek</div>
      <div class="fld"><label>Doğum tarihi</label><input class="inp" data-in="birth" value="${pad2(d.birth.getDate())}.${pad2(d.birth.getMonth() + 1)}.${d.birth.getFullYear()}" placeholder="gg.aa.yyyy"></div>
      <div class="fld"><label>Boy (cm)</label><div class="stepper"><button data-dh="-1">−</button><b data-hv>${d.h}</b><button data-dh="1">+</button></div></div>
      <div class="note" style="margin-top:12px">Kilo bir kayıttır: gökteki Kilo yıldızından girilir.</div>
      <div class="row2"><button class="act" data-act="save">Kaydet</button></div>`, (sh) => {
      fx("open");
      $$("[data-dh]", sh).forEach((b) => b.addEventListener("click", () => { d.h = Math.max(100, Math.min(230, d.h + +b.dataset.dh)); $("[data-hv]", sh).textContent = d.h; fx("tick"); }));
      $("[data-act=save]", sh).addEventListener("click", () => {
        const m = $("[data-in=birth]", sh).value.match(/^(\d{1,2})\.(\d{1,2})\.(\d{4})$/);
        if (!m) { fx("reject"); return whisper("Doğum tarihini gg.aa.yyyy yaz"); }
        P.birth = new Date(+m[3], +m[2] - 1, +m[1]); P.heightCm = d.h; closeSheet(); fx("save"); refresh(); whisper("Bilgilerin kaydedildi");
      });
    });
  }

  // ================================================================== Durum (states from architecture/status.md bölüm 4, sentences bölüm 5)
  // Colour and brightness of a state (designer's mapping): warm and dim for the low steps, cool and bright for the good ones.
  const STATES = {
    "belirgin iyi": { l: 1, c: [246, 244, 255] }, "iyi": { l: 0.8, c: [226, 222, 255] }, "olağan": { l: 0.56, c: [214, 210, 234] },
    "düşük": { l: 0.36, c: [255, 199, 158] }, "belirgin düşük": { l: 0.2, c: [255, 159, 120] }, "öğreniyor": { learn: true }, "veri yok": { none: true },
  };
  const stCol = (st, a) => `rgba(${STATES[st].c.join(",")},${a == null ? 1 : a})`;
  const orb = (st, size) => {
    const S = STATES[st]; size = size || 18;
    if (S.learn) return `<span class="sorb" style="width:${size}px;height:${size}px;border:1.4px dashed rgba(236,235,245,.5)"></span>`;
    if (S.none) return `<span class="sorb" style="width:${size}px;height:${size}px;border:1.4px solid rgba(236,235,245,.22)"></span>`;
    return `<span class="sorb" style="width:${size}px;height:${size}px;background:${stCol(st)};opacity:${0.4 + S.l * 0.6};box-shadow:0 0 ${6 + S.l * 22}px ${1 + S.l * 8}px ${stCol(st, 0.2 + S.l * 0.45)}"></span>`;
  };
  // Example states (örnek); the calculation is architecture/status.md.
  const DIMS = [
    { name: "Dinlenme", st: "düşük", dir: "aşağı", why: "Son 3 gecede saate göre her zamankinden 1 saat az uyudun." },
    { name: "Ritim", st: "olağan", dir: null, why: "Her zamanki gibi." },
    { name: "Hareket", st: "belirgin düşük", dir: "aşağı", why: "Son 3 günde her zamankinden 3.000 daha az adım attın." },
    { name: "Denge", st: "iyi", dir: "aşağı", why: "Son 3 günde ekrana her zamankinden yarım saat daha az baktın." },
  ];
  const GENERAL = { st: "düşük", why: "Son 3 günde her zamankinden 3.000 daha az adım attın." };
  function dayState(d) {
    // example history of the general state, seeded by the day; the first four weeks of records are still "öğreniyor"
    if (d < new Date(2026, 8, 15)) return "öğreniyor";
    const x = Math.sin(d.getFullYear() * 0.31 + d.getMonth() * 3.7 + d.getDate() * 1.9) * 0.5 + Math.sin(d.getDate() * 0.7) * 0.5;
    return x > 0.55 ? "belirgin iyi" : x > 0.2 ? "iyi" : x > -0.25 ? "olağan" : x > -0.6 ? "düşük" : "belirgin düşük";
  }
  SCREENS.status = (params, pg) => {
    const G = STATES[GENERAL.st], clear = G.l || 0.5, days = rangeDays(pg);
    const arrow = (d) => (d === "yukarı" ? "▲" : d === "aşağı" ? "▼" : "");
    let strip;
    if (days.length <= 45) strip = days.map((d) => `<span class="dcell" title="${shortDay(d)}">${orb(dayState(d), 11)}</span>`).join("");
    else { strip = ""; for (let i = 0; i < days.length; i += 7) { const w = days.slice(i, i + 7).map(dayState), known = w.filter((x) => STATES[x].l != null); const avg = known.length ? known.reduce((t, x) => t + STATES[x].l, 0) / known.length : null; const st = avg == null ? "öğreniyor" : Object.keys(STATES).filter((k) => STATES[k].l != null).sort((a, b) => Math.abs(STATES[a].l - avg) - Math.abs(STATES[b].l - avg))[0]; strip += `<span class="dcell">${orb(st, 11)}</span>`; } }
    return {
      title: "Durum", sub: "Örnek durum · hesap architecture/status.md",
      body: `${rangeBar(pg)}<div class="card statsky"><canvas width="355" height="190" class="skyc"></canvas><div class="skylabel">${orb(GENERAL.st, 14)}<span><b>Genel durum: ${GENERAL.st}</b><br>${GENERAL.why}</span></div></div>
        <div class="sec" style="margin-top:18px">${DIMS.map((x) => `<div class="dimrow">${orb(x.st)}<span class="m"><b>${x.name} <em>${x.st}${x.dir ? " " + arrow(x.dir) : ""}</em></b><span>${x.why}</span></span></div>`).join("")}</div>
        <div class="sec"><h2>Günlere göre genel durum<span>${days.length > 45 ? "haftalık" : shortDay(days[0]) + " – " + shortDay(days[days.length - 1])}</span></h2><div class="card daystrip">${strip}</div></div>
        <div class="sec"><h2>Hâller</h2><div class="card legend">${Object.keys(STATES).map((k) => `<span>${orb(k, 12)}${k}</span>`).join("")}</div></div>
        <div class="note">Sayı ya da puan yok: hâl ışığın rengiyle ve gücüyle görünür. Ok, konuşan ölçünün her zamankinden hangi yöne ayrıldığını gösterir. Ruh halinden gelen cümle hiç miktar taşımaz.</div>`,
      mount(el) {
        wireRange(el, pg);
        const c = $("canvas.skyc", el).getContext("2d"), w = 355, h = 190;
        const g = c.createLinearGradient(0, 0, 0, h); g.addColorStop(0, "#0a0820"); g.addColorStop(1, "#05040c"); c.fillStyle = g; c.fillRect(0, 0, w, h);
        let sd = 311; const r = () => ((sd = (sd * 16807) % 2147483647) / 2147483647);
        for (let i = 0; i < 160; i++) { const m = Math.pow(r(), 3); c.fillStyle = `rgba(230,226,255,${(0.15 + m * 0.8) * (0.3 + clear)})`; c.beginPath(); c.arc(r() * w, r() * h, 0.3 + m * 1.3, 0, 7); c.fill(); }
        for (let i = 0; i < 14; i++) { const x = r() * w, y = r() * h, rad = 30 + r() * 70, gg = c.createRadialGradient(x, y, 0, x, y, rad); gg.addColorStop(0, `rgba(40,36,60,${(1 - clear) * 0.75})`); gg.addColorStop(1, "rgba(40,36,60,0)"); c.fillStyle = gg; c.fillRect(0, 0, w, h); }
        DIMS.forEach((x, i) => {
          const cx = 40 + i * ((w - 80) / (DIMS.length - 1)), cy = 62 + Math.sin(i * 1.3) * 22, S = STATES[x.st];
          if (S.learn || S.none) { c.strokeStyle = "rgba(236,235,245,.45)"; c.setLineDash(S.learn ? [3, 3] : []); c.beginPath(); c.arc(cx, cy, 6, 0, 7); c.stroke(); c.setLineDash([]); }
          else { const gg = c.createRadialGradient(cx, cy, 0, cx, cy, 10 + S.l * 22); gg.addColorStop(0, stCol(x.st)); gg.addColorStop(1, stCol(x.st, 0)); c.fillStyle = gg; c.fillRect(cx - 40, cy - 40, 80, 80); }
          c.fillStyle = "rgba(236,235,245,.6)"; c.font = "11px Barlow"; c.textAlign = "center"; c.fillText(x.name, cx, cy + 32);
        });
      },
    };
  };

  // ================================================================== Claude bridge
  SCREENS.bridge = () => {
    const all = [];
    FIELDS.forEach((f) => (R[f.k] || []).forEach((r) => r.by === "claude" && all.push([f, r])));
    all.sort((a, b) => b[1].start - a[1].start);
    return {
      title: "Claude köprüsü", sub: "Bilgisayardaki köprü, Tailscale ya da USB ile",
      body: `<div class="card" style="--c:var(--claude)"><div style="display:flex;align-items:center;gap:12px"><span class="by-claude" style="font-size:15px"><svg class="spark" viewBox="0 0 10 10"><path d="M5 0C5.5 3.3 6.7 4.5 10 5C6.7 5.5 5.5 6.7 5 10C4.5 6.7 3.3 5.5 0 5C3.3 4.5 4.5 3.3 5 0Z" fill="currentColor"/></svg>Claude</span><span class="note">${syncInfo().lastOk ? "Bilgisayarla son eşitleme " + relWhen(syncInfo().lastOk) : "Bilgisayarla henüz eşitlenmedi"}</span></div>
        <div class="note" style="margin-top:10px">Claude İz'i okuyabilir, kayıt ekleyebilir, senin kayıtlarını da düzeltip silebilir. Eklediği ya da düzelttiği her kayıt bu işareti taşır. Ruh hali ekleyemez.</div></div>
        <div class="sec" style="margin-top:20px"><h2>Claude'un düzelttiği ve sildiği<span>geri alma köprüden</span></h2>${IzData.TRACE.map((t) => `<div class="rec" style="${fieldVars(byK[t.field])}"><span class="g${t.kind === "delete" ? " half" : ""}"><i></i></span><span class="m"><b>${t.kind === "delete" ? "Sildi" : "Düzeltti"} · ${esc(t.what)}</b><span>${longDay(t.at)} ${hhmm(t.at)} · işlem ${t.op}</span></span></div>`).join("")}<div class="note" style="margin-top:10px">Her düzeltme ve silmeden önce köprü kaydın eski hâlini bilgisayarda yedekler. Geri almak için Claude'a işlem kimliğiyle "geri al" de ya da bilgisayarda köprünün geri alma komutunu çalıştır.</div></div>
        <div class="sec" style="margin-top:20px"><h2>Claude'un eklediği kayıtlar<span>${all.length}</span></h2>${all.map(([f, r]) => recRow(f, r, true).replace('data-rec="', 'data-k="' + f.k + '" data-rec="')).join("")}</div>`,
      mount(el) { $$("[data-rec]", el).forEach((b) => b.addEventListener("click", () => editSheet(b.dataset.k, b.dataset.rec))); },
    };
  };

  // ================================================================== sync with the computer (claude-bridge.md bölüm 7)
  // İz never probes the network; it only knows its pairing and the outcome of its own rounds. The view reads five
  // facts: pairedAt (null = unpaired), lastOk (last successful round), lastTry and its outcome ("ok", "net" = no
  // connection: name not resolved, refused or timed out; "key" = HTTP 401; "http" = any other refusal, with its
  // code), nextTry (the scheduled retry). Stale = lastOk older than SYNC_STALE_H. No notification.
  // st.syncState (preview desk only) picks one of the cases below; the real app derives the same from the facts.
  const SYNC_STALE_H = 24; // tracking.json bridge.syncStaleHours (örnek; the key is the architect's to add)
  const SYNC_HOST = "ev-bilgisayari"; // the first label of the paired name, from the pairing store (örnek)
  const relWhen = (d) => { const y = new Date(Iz.clock); y.setDate(y.getDate() - 1); return (sameDay(d, Iz.clock) ? "bugün" : sameDay(d, y) ? "dün" : longDay(d)) + " " + hhmm(d); };
  function syncInfo() {
    const S = st.syncState || "ok", now = Iz.clock.getTime(), ago = (m) => new Date(now - m * 60000);
    const c = { unpaired: [null, null, null, null], never: [ago(1), null, null, null], never_fail: [ago(38), null, ago(4), "net"],
      ok: [ago(1590), ago(6), ago(6), "ok"], ok_fail: [ago(1590), ago(52), ago(3), "net"], stale: [ago(4400), ago(2974), ago(12), "net"],
      rejected: [ago(1590), ago(95), ago(2), "key"], error: [ago(1590), ago(40), ago(1), "http"] }[S];
    let [pairedAt, lastOk, lastTry, outcome] = c;
    if (st.syncJust) { pairedAt = ago(0); lastTry = outcome ? ago(0) : null; if (lastOk) lastOk = ago(0); } // the pairing moment: paired and tried just now
    const staleH = lastOk ? (now - lastOk.getTime()) / 3600000 : pairedAt ? (now - pairedAt.getTime()) / 3600000 : 0;
    const failing = outcome && outcome !== "ok";
    const nextTry = failing && outcome !== "key" ? new Date(lastTry.getTime() + (outcome === "net" ? (S === "stale" ? 30 : 5) : 5) * 60000) : null;
    const stale = !!pairedAt && staleH >= SYNC_STALE_H;
    const level = !pairedAt ? "off" : outcome === "key" ? "bad" : stale || failing ? "warn" : lastOk ? "ok" : "wait";
    return { S, pairedAt, lastOk, lastTry, outcome, code: outcome === "http" ? 413 : null, nextTry, stale, staleH, failing, level };
  }
  const sinceTxt = (h) => h >= 48 ? Math.floor(h / 24) + " gündür" : h >= 24 ? "1 gündür" : Math.max(1, Math.floor(h)) + " saattir";
  const NET_TXT = "Telefonda Tailscale kapalı olabilir ya da bilgisayar kapalı veya uykuda.";
  // Title and sentence of each case: the row shows the short line, the screen both.
  function syncWords(i) {
    if (!i.pairedAt) return { head: "Eşleşmedi", line: "USB ile bir kez eşleştirilir", text: "Bu telefon henüz bir bilgisayarla eşleşmedi. Veri yalnız bu telefonda duruyor." };
    if (i.outcome === "key") return { head: "Bilgisayar eşleşmeyi kabul etmiyor", line: "yeniden eşleştirmek gerekiyor", text: "Bilgisayarda telefon yolu kapatıldı ya da başka bir eşleştirme yapıldı; bu telefonun anahtarı geçmiyor. Yeniden eşleştirince eşitleme kaldığı yerden sürer, veri İz'de bekliyor." };
    if (!i.lastOk && !i.failing) return { head: "Eşleşti, ilk tur bekleniyor", line: "eşleşti; ilk tur birkaç dakika içinde", text: "İlk eşitleme birkaç dakika içinde olur. Telefonda Tailscale açık olmalı." };
    if (i.outcome === "http") return { head: "Son tur tamamlanmadı", line: "son deneme bilgisayarda hata verdi", text: `Bilgisayardaki köprü turu reddetti (hata ${i.code}); ayrıntısı köprünün kaydında. İz yeniden deniyor, veri İz'de bekliyor.` };
    if (!i.lastOk) return { head: "Eşleşti, henüz eşitlenmedi", line: "bilgisayara henüz ulaşılamadı", text: `Bilgisayara henüz ulaşılamadı. ${NET_TXT} Veri İz'de bekliyor; ulaşınca hepsi gider.` };
    if (i.stale) return { head: sinceTxt(i.staleH).replace(/^./, (x) => x.toLocaleUpperCase("tr")) + " eşitlenmedi", line: sinceTxt(i.staleH) + " eşitlenmedi · son deneme ulaşamadı", text: `Son deneme bilgisayara ulaşamadı. ${NET_TXT} Veri İz'de bekliyor; ulaşınca o anki tam yedek gider, arada kalan bir şey kaybolmaz.` };
    if (i.failing) return { head: "Son deneme ulaşamadı", line: "son deneme bilgisayara ulaşamadı", text: `Son deneme bilgisayara ulaşamadı. ${NET_TXT} İz birkaç dakika sonra yeniden dener.` };
    return { head: "Eşitlendi", line: "Tailscale üzerinden", text: "Veri bilgisayarında güncel. Claude'un yazdıkları her turda gelir." };
  }
  const SYNC_DOT = { ok: "--c:#c4ffe2;--g:rgba(196,255,226,.45)", wait: "--c:rgba(236,235,245,.55);--g:rgba(236,235,245,.25)", warn: "--c:#ffd9a8;--g:rgba(255,217,168,.5)", bad: "--c:#ffb4bd;--g:rgba(255,160,170,.5)", off: "--c:rgba(236,235,245,.35);--g:rgba(236,235,245,.12)" };
  function syncRow() {
    const i = syncInfo(), w = syncWords(i);
    const when = !i.pairedAt ? "eşleşmedi" : i.lastOk ? relWhen(i.lastOk) : "henüz yok";
    return `<button class="opt sy-row" data-go="sync" data-sync="${i.level}" style="${SYNC_DOT[i.level]}"><span class="og"><i></i></span><span class="ot"><b>Bilgisayarla son eşitleme: <em>${when}</em></b><span>${w.line}</span></span><span class="chev">›</span></button>`;
  }
  // Two stars, the phone and the computer; the line between them is the state (solid, broken or absent).
  function syncPair(level) {
    const line = level === "off" ? "" : `<line class="sy-l" x1="62" y1="34" x2="218" y2="34"/>`;
    return `<svg class="sy-pair" viewBox="0 0 280 74" aria-hidden="true">${line}<circle class="sy-s" cx="46" cy="34" r="7"/><circle class="sy-s sy-pc" cx="234" cy="34" r="7"/><text x="46" y="68">telefon</text><text x="234" y="68">bilgisayar</text></svg>`;
  }
  SCREENS.sync = () => {
    const i = syncInfo(), w = syncWords(i);
    const row = (k, v, cls) => `<div class="set"><div class="row"><b>${k}</b><span class="val${cls ? " " + cls : ""}">${v}</span></div></div>`;
    const tryTxt = i.lastTry ? relWhen(i.lastTry) + " · " + (i.outcome === "ok" ? "tamam" : i.outcome === "key" ? "anahtar geçmedi" : i.outcome === "http" ? "hata " + i.code : "ulaşamadı") : "henüz yok";
    const rows = !i.pairedAt ? "" : row("Son eşitleme", i.lastOk ? relWhen(i.lastOk) : "henüz yok", i.stale ? "no" : i.lastOk ? "ok" : "")
      + row("Son deneme", tryTxt, i.failing ? "no" : "") + (i.nextTry ? row("Sonraki deneme", hhmm(i.nextTry)) : "")
      + row("Eşleşme", SYNC_HOST + " · " + longDay(i.pairedAt));
    const steps = [
      "Telefonda Tailscale açık ve bilgisayarla aynı hesapta olsun.",
      "Telefonu USB ile bilgisayara tak.",
      "Bilgisayarda köprünün eşleştirme komutu çalışır (phone pair). İz adresi ve anahtarı oradan alır; burada bir şey yazman gerekmez.",
      "İz hemen bir deneme turu yapar; sonucu bu ekranda görünür.",
    ];
    const pairSec = !i.pairedAt
      ? `<div class="sec" style="margin-top:20px"><h2>Eşleştirme<span>bir kez, USB ile</span></h2><div class="card"><ol class="sy-steps">${steps.map((s) => `<li>${s}</li>`).join("")}</ol></div></div>`
      : `<div class="sec" style="margin-top:20px"><h2>Eşleştirme</h2><div class="note">${SYNC_HOST} ile eşleşti (${longDay(i.pairedAt)} ${hhmm(i.pairedAt)}). Yeniden eşleştirmek için telefonu USB ile tak ve eşleştirme komutunu yeniden çalıştır; eski anahtar o anda geçersiz olur.</div></div>`;
    return {
      title: "Bilgisayarla eşitleme", sub: "Tailscale üzerinden, yalnız senin bilgisayarın",
      body: `<div class="card sy-hero" data-sync="${i.level}">${syncPair(i.level)}<b class="sy-head">${w.head}</b><p class="note">${w.text}</p></div>
        ${rows ? `<div class="sec" style="margin-top:20px"><h2>Durum</h2><div class="card">${rows}</div></div>` : ""}${pairSec}
        <div class="sec" style="margin-top:20px"><h2>Ne gider, ne gelir</h2><div class="note">Her turda verinin tam yedeği ve son günlerin özeti bilgisayarına gider; Claude'un eklediği, düzelttiği ve sildiği kayıtlar dönüşte gelir. Tur, bir değişiklikten 2 dk sonra, İz açıkken dakikada bir, arka planda yarım saatte bir olur. Telefonda Tailscale kapalıyken veri İz'de bekler. Bildirim gelmez.</div></div>`,
    };
  };
  // The pairing arrives from the computer (USB, the pair write); if İz is open it says so and the screen follows.
  function syncPaired(ok) {
    st.syncState = "never"; st.syncJust = true; refresh(); Iz.play("tick");
    later(() => { st.syncState = ok ? "ok" : "never_fail"; refresh(); Iz.play(ok ? "done" : "reject"); Iz.haptic(ok ? "save" : "back");
      whisper(ok ? "Bilgisayarla eşleşti · deneme turu tamam" : "Eşleşti · deneme turu bilgisayara ulaşamadı", 3200); }, 900);
  }

  // ================================================================== Claude connection (claude-bridge.md bölüm 7 "Claude bağlantısı İz'de")
  // İz never reaches the internet: on/off is a request that rides the next sync round, the bridge opens or closes
  // Tailscale Funnel and the answer carries the real state. The view derives from the sync facts (paired, level,
  // stale, last successful round) and the Duet facts: open, funnel ("on" | "off" | "unknown"), the address present,
  // seenAt (the round that last brought the duet part; null = never), lastAccessAt, the pending request (want, at)
  // and the last result code. Base state, first match: UNPAIRED, PENDING, UNKNOWN, OPEN, CLOSED; an error code other
  // than "done" sits beside the base state until the next tap (not in UNPAIRED); stale = the sync is stale.
  // st.duetState (preview desk only) picks one of the fact sets below; the real app reads them from SyncStore.
  const DUET_REQ_H = 24; // tracking.json bridge.duetRequestHours (örnek)
  const DUET_KEY_HEAD = "Ab3x"; // the first four characters of the key (örnek); the full address never enters the page
  function duetFacts() {
    const S = st.duetState || "open", now = Iz.clock.getTime(), ago = (m) => new Date(now - m * 60000);
    const open = { open: true, funnel: "on", url: true, access: ago(95) }, closed = { open: false, funnel: "off", url: false, access: ago(2950) };
    const f = {
      open, closed, unknown: { unknown: true },
      tunnel: { open: true, funnel: "off", url: false, access: ago(2950) },
      pending_on: { ...closed, want: "on", reqAt: ago(1) }, pending_off: { ...open, want: "off", reqAt: ago(1) },
      pending_key: { ...closed, want: "on", reqAt: ago(14) },
      err_tailscale: { ...closed, result: "tailscale" }, err_ranges: { ...closed, result: "ranges" }, err_funnel: { ...closed, result: "funnel" },
      err_expired: { ...closed, result: "expired" }, err_unsupported: { unknown: true, result: "unsupported" },
    }[S] || open;
    return { ...f, ...(st.duet || {}) };
  }
  function duetInfo() {
    const s = syncInfo(), f = duetFacts();
    const seenAt = !s.pairedAt || f.unknown ? null : s.lastOk || s.pairedAt;
    const base = !s.pairedAt ? "unpaired" : f.want ? "pending" : !seenAt ? "unknown" : f.open && f.funnel === "on" && f.url ? "open" : "closed";
    const err = base !== "unpaired" && f.result && f.result !== "done" ? f.result : null;
    return { ...f, base, err, seenAt, stale: base !== "unpaired" && !!seenAt && s.stale, sync: s, tunnel: base === "closed" && f.open };
  }
  const DUET_ERR = {
    tailscale: ["Tailscale", "Bilgisayarda Tailscale çalışmıyor ya da oturumu kapalı; köprü son isteği uygulayamadı. Tailscale bilgisayarda açılınca yeniden dene."],
    ranges: ["kurulum eksik", "Köprünün ayarında Claude'un adres aralıkları yok. Bilgisayarda kurulum komutu (setup) bir kez çalışınca buradan açılır."],
    funnel: ["Funnel", "Bilgisayar Funnel komutunu çalıştıramadı; ayrıntısı köprünün kaydında. Bilgisayardaki kurulum ve kapatma komutları yine çalışır."],
    expired: ["süresi doldu", `Açma isteği ${DUET_REQ_H} saat içinde bilgisayara ulaşamadı ve düştü; günler sonra kendiliğinden açılmasın diye. Hâlâ istiyorsan yeniden aç.`],
    unsupported: ["köprü eski", "Bilgisayardaki köprü bu ayarı tanımıyor. Köprü güncellenince bağlantı buradan açılıp kapanır; o zamana kadar bilgisayardaki komutlarla."],
  };
  // Title, the row's word and line, and the screen's sentence of each state.
  function duetWords(i) {
    const s = i.sync, reach = s.level === "bad" ? "Bilgisayar eşleşmeyi kabul etmiyor; istek yeniden eşleştirmeden sonra gider." : s.failing ? "Bilgisayara şu an ulaşılamıyor; istek ulaşınca uygulanır." : "İstek bir sonraki eşitleme turunda bilgisayara gider.";
    if (i.base === "unpaired") return { word: "eşleşmedi", line: "önce bilgisayarla eşitleme kurulur", head: "Eşleşmedi", text: "Claude bağlantısı bilgisayarın üzerinden çalışır. Bu telefon bilgisayarla eşleşince buradan açılıp kapanır." };
    if (i.base === "pending") {
      const on = i.want === "on";
      return { word: on ? "açılıyor" : "kapanıyor", line: s.level === "bad" ? "bekliyor · yeniden eşleştirmek gerekiyor" : "istek bilgisayara gidiyor", head: on ? "Açılıyor" : "Kapanıyor", text: reach };
    }
    if (i.base === "unknown") return { word: "bilinmiyor", line: "bilgi bilgisayardan henüz gelmedi", head: "Bilgi yok", text: "Bağlantının hâli bilgisayardan henüz gelmedi. Bir eşitleme turu getirir; aç ya da kapat da bilgisayara sorar." };
    if (i.base === "open") return { word: "açık", line: i.access ? "son erişim " + relWhen(i.access) : "Claude henüz bağlanmadı", head: "Açık", text: "Claude internetten bilgisayarındaki köprüye bağlanabilir; adresi bilen herkes de. Kullanmadığında kapatabilirsin." };
    if (i.tunnel) return { word: "kapalı", line: "tünel kapalı", head: "Kapalı", text: "Köprü açık ama bilgisayardaki tünel (Tailscale Funnel) kapalı; Claude internetten ulaşamaz. Aç, tüneli yeniden kurar." };
    return { word: "kapalı", line: "Claude internetten ulaşamaz", head: "Kapalı", text: "Claude internetten bilgisayarına ulaşamaz. Açınca bağlantı adresi buraya gelir." };
  }
  const DUET_DOT = { open: "--c:var(--claude);--g:rgba(246,201,168,.5)", closed: "--c:rgba(236,235,245,.45);--g:rgba(236,235,245,.16)", pending: "--c:rgba(236,235,245,.55);--g:rgba(236,235,245,.25)", unknown: "--c:rgba(236,235,245,.55);--g:rgba(236,235,245,.25)", unpaired: "--c:rgba(236,235,245,.35);--g:rgba(236,235,245,.12)", err: "--c:#ffd9a8;--g:rgba(255,217,168,.5)" };
  function duetRow() {
    const i = duetInfo(), w = duetWords(i);
    const line = i.err ? "son istek uygulanamadı · " + DUET_ERR[i.err][0] : w.line + (i.stale ? " · bilgi eski" : "");
    return `<button class="opt sy-row du-row" data-go="duet" data-duet="${i.base}"${i.err ? ` data-err="${i.err}"` : ""} style="${DUET_DOT[i.err ? "err" : i.base]}"><span class="og"><i></i></span><span class="ot"><b>Claude bağlantısı: <em>${w.word}</em></b><span>${line}</span></span><span class="chev">›</span></button>`;
  }
  // The computer and Claude; the line between them is the tunnel (solid: open; dashed: a request on its way;
  // dotted: not known; none: closed or unpaired).
  function duetPair() {
    return `<svg class="sy-pair" viewBox="0 0 280 74" aria-hidden="true"><line class="sy-l" x1="62" y1="34" x2="218" y2="34"/><circle class="sy-s sy-pc" cx="46" cy="34" r="7"/><circle class="sy-s du-c" cx="234" cy="34" r="7"/><text x="46" y="68">bilgisayar</text><text x="234" y="68">Claude</text></svg>`;
  }
  SCREENS.duet = () => {
    const i = duetInfo(), w = duetWords(i), s = i.sync;
    const row = (k, v, cls) => `<div class="set"><div class="row"><b>${k}</b><span class="val${cls ? " " + cls : ""}">${v}</span></div></div>`;
    const staleTxt = i.stale ? ` Bu bilgi ${relWhen(i.seenAt)} tarihli; ${sinceTxt(s.staleH)} eşitlenmedi, şimdiki hâl farklı olabilir.` : "";
    const btn = (want, label) => `<button class="pill${want === "on" ? " main" : ""}" data-want="${want}" style="--c:var(--claude)">${label}</button>`;
    const acts = i.base === "unpaired" ? `<button class="pill" data-go="sync">Bilgisayarla eşitleme</button>`
      : i.base === "unknown" ? btn("on", "Bağlantıyı aç") + btn("off", "Kapat")
      : (s.level === "bad" && i.base === "pending" ? `<button class="pill" data-go="sync">Bilgisayarla eşitleme</button>` : "") + ((i.base === "open" || i.want === "on") && i.want !== "off" ? btn("off", i.want === "on" ? "Vazgeç, kapalı kalsın" : "Bağlantıyı kapat")
      : btn("on", i.want === "off" ? "Vazgeç, açık kalsın" : "Bağlantıyı aç"));
    const err = i.err ? `<div class="card du-err" data-err="${i.err}"><b>Son istek uygulanamadı</b><p class="note">${DUET_ERR[i.err][1]}</p></div>` : "";
    const addr = i.base === "open" ? `<div class="sec" style="margin-top:20px"><h2>Bağlantı adresi<span>claude.ai'de bağlayıcıya</span></h2><div class="card du-addr"><code>${SYNC_HOST}…/mcp/${DUET_KEY_HEAD}…</code><button class="pill" data-copy>Kopyala</button></div><div class="note" style="margin-top:8px">Adres anahtarı taşır; ekranda kısaltılmış görünür, Kopyala tam adresi alır. Adresi bilen İz'ine ulaşır, kimseyle paylaşma.</div></div>` : "";
    const rows = i.base === "unpaired" ? "" : (i.base === "pending" ? row(i.want === "on" ? "Açma isteği" : "Kapatma isteği", relWhen(i.reqAt) + " · bekliyor") : "")
      + (i.access !== undefined && i.base !== "unknown" ? row("Son erişim", i.access ? relWhen(i.access) : "henüz yok") : "")
      + row("Bilgisayardan son bilgi", i.seenAt ? relWhen(i.seenAt) : "henüz yok", i.stale ? "no" : "");
    return {
      title: "Claude bağlantısı", sub: "Claude internetten bilgisayarındaki köprüye bağlanır",
      body: `<div class="card sy-hero du-hero" data-duet="${i.base}"${i.err ? ` data-err="${i.err}"` : ""}${i.stale ? " data-stale" : ""}>${duetPair()}<b class="sy-head">${w.head}</b><p class="note">${w.text}${staleTxt}</p><div class="du-acts">${acts}</div></div>${err}
        ${addr}${rows ? `<div class="sec" style="margin-top:20px"><h2>Durum</h2><div class="card">${rows}</div></div>` : ""}
        <div class="sec" style="margin-top:20px"><h2>Nasıl çalışır</h2><div class="note">İz internete çıkmaz: aç ve kapat bir istektir, bir sonraki eşitleme turunda bilgisayarına gider; köprü tüneli açar ya da kapatır, sonucu sonraki tur getirir. Açma isteği ${DUET_REQ_H} saat içinde ulaşmazsa düşer; kapatma isteği ulaşana kadar bekler. Son erişim yalnız Claude'un başarılı bağlantılarını sayar.</div></div>`,
      mount(el) {
        $$("[data-want]", el).forEach((b) => b.addEventListener("click", () => duetTap(b.dataset.want)));
        $$("[data-go]", el).forEach((b) => b.addEventListener("click", () => { fx("open"); push(b.dataset.go); }));
        $$("[data-copy]", el).forEach((b) => b.addEventListener("click", () => { fx("tap"); whisper("Bağlantı adresi panoya alındı", 2400); }));
      },
    };
  };
  // A tap writes the request and starts a round at once (Sync.now); the answer applies it. In the preview the round
  // reaches the computer when the sync is healthy, otherwise the request waits.
  function duetTap(want) {
    const f = duetFacts();
    st.duet = { ...f, want, reqAt: new Date(Iz.clock), result: null }; refresh(); fx("tap");
    const s = syncInfo();
    if (s.level === "bad" || s.failing) return whisper("İstek bekliyor · bilgisayara ulaşılınca gider", 2600);
    later(() => {
      st.duet = want === "on" ? { open: true, funnel: "on", url: true, access: f.access || null, result: "done" } : { open: false, funnel: "off", url: false, access: f.access || null, result: "done" };
      refresh(); Iz.play("done"); Iz.haptic("save"); whisper(want === "on" ? "Claude bağlantısı açıldı" : "Claude bağlantısı kapandı", 2800);
    }, 900);
  }

  // ================================================================== links (the four relations of tracking.md bölüm 8)
  // A day's relations hang on the main sleep whose getting-up falls on that day; sleep length is the watch's sleep
  // a night without the watch says "saat verisi yok" and a recovery sleep stays out of groups
  // and averages. Mood is colour only: elements carrying mood are data-mood and hold no digits. No
  // sentence claims a cause. st.linkState (preview desk only: "empty", "nowatch", "noperm") shows each screen as
  // it looks without its records, without the watch or without the permission.
  const NONCAUSAL = `<div class="note small">Birlikte görülenler; biri ötekinin sebebi demek değildir.</div>`;
  const lsec = (h, span, inner) => `<div class="sec"><h2>${h}${span ? `<span>${span}</span>` : ""}</h2>${inner}</div>`;
  const lcard = (inner) => `<div class="card">${inner}</div>`;
  const quiet = (text, action) => `<div class="card quiet"><div class="note" data-empty>${text}</div>${action ? `<button class="pill small" data-lact="${action[1]}">${action[0]}</button>` : ""}</div>`;
  const PERMTXT = { hc_sleep: "Health Connect'te uyku verisini okuma izni yok.", hc_steps: "Health Connect'te adım verisini okuma izni yok.", usage: "Kullanım verisi erişimi yok: son ekranın saati bilinmiyor." };
  const permCard = (k) => quiet(PERMTXT[k], [k === "usage" ? "Erişimi aç" : "İzni aç", "perm"]);
  const mdot = (m, size) => m ? `<i class="md" data-mood style="width:${size}px;height:${size}px;background:${Iz.moodCss(m[0], m[1])};box-shadow:0 0 8px ${Iz.moodCss(m[0], m[1], 0.55)}"></i>` : `<i class="md none" data-mood style="width:${size}px;height:${size}px"></i>`;
  const meanMood = (ms) => { const xs = ms.filter(Boolean); return xs.length ? [xs.reduce((s, m) => s + m[0], 0) / xs.length, xs.reduce((s, m) => s + m[1], 0) / xs.length] : null; };
  const meanOf = (xs) => xs.reduce((s, x) => s + x, 0) / xs.length;
  const MIN_GROUP = 3, LOOKED_MIN = 2; // tracking.json relations.minGroupNights, screenLookedMinutes (örnek)

  // One day as the relation screens read it, with the preview state applied.
  function linkDay(id, d) {
    const S = st.linkState, r = R.sleep.find((x) => isMain(x) && sameDay(x.end, d));
    const noWatch = S === "nowatch" || (S === "noperm" && ["morning_sleep", "day_rhythm"].includes(id));
    const noNight = S === "empty" && ["day_rhythm", "screen_sleep"].includes(id);
    let night = null;
    if (r && !noNight) {
      const w = noWatch ? null : r.watch;
      night = { bed: r.start, inBed: bedMin(r), recovery: isRecovery(r), motion: r.motion || 0, inBedScreen: r.inBedScreen || 0,
        screenOff: new Date(r.start.getTime() + (1 + (r.inBedScreen || 0)) * 60000),
        watch: w ? { start: w.start, asleep: asleepMin(r), latency: mins(r.start, w.start) } : null };
      night.A = 1 + night.inBedScreen; // minutes on screen in [bed, falling asleep), the "Yattım" press included
      if (night.watch) night.afterOff = Math.max(0, mins(night.screenOff, w.start)); // K
    }
    const mood = [null, null, null, null];
    if (!(S === "empty" && id === "morning_sleep")) onDay(R.mood, d).forEach((x) => x.slot != null && (mood[x.slot] = x.mood));
    const st0 = PASSIVE.steps.find((p) => sameDay(p[0], d));
    const steps = S === "noperm" && id === "steps_places" ? null : st0 ? st0[1] : null;
    const raw = S === "empty" && id === "steps_places" ? [] : R.location.filter((x) => x.end && sameDay(x.start, d)).sort((a, b) => a.start - b.start);
    let road = 0; for (let i = 1; i < raw.length; i++) road += Math.max(0, mins(raw[i - 1].end, raw[i].start));
    const by = {}; raw.forEach((x) => { const k = x.ilce + ", " + x.il; by[k] = (by[k] || 0) + mins(x.start, x.end); });
    const stays = Object.entries(by).map(([k, m]) => ({ k, m })).sort((a, b) => b.m - a.m);
    return { d, night, mood, steps, stays, road };
  }
  const firstMood = (x) => x.mood.find(Boolean) || null;
  const asleepOf = (x) => x.night && x.night.watch ? x.night.watch.asleep : null;
  const nightLabel = (x) => !x.night ? `<span class="faint">sabahladın</span>` : x.night.watch ? `<span>${durTxt(x.night.watch.asleep)}</span>` : `<span class="faint">saat verisi yok</span>`;
  // the night as a ray: the faint head is the time to fall asleep, the bright body the watch's sleep; ten hours fill it
  function ray(x, w) {
    if (!x.night) return `<span class="ray" style="width:${w}px"></span>`;
    const sc = (m) => Math.min(w, (m / 600) * w), N = x.night;
    if (!N.watch) return `<span class="ray" style="width:${w}px"><i class="bed" style="width:${sc(N.inBed)}px"></i></span>`;
    return `<span class="ray" style="width:${w}px"><i class="lat" style="width:${sc(N.watch.latency)}px"></i><i class="sl" style="left:${sc(N.watch.latency)}px;width:${Math.min(sc(N.watch.asleep), w - sc(N.watch.latency))}px"></i>${N.recovery ? `<em class="recov" title="telafi uykusu" style="left:${Math.min(w, sc(N.watch.latency) + sc(N.watch.asleep)) - 3}px"></em>` : ""}</span>`;
  }

  const LINKVIEW = {};
  LINKVIEW.morning_sleep = (days, shown, more) => {
    const S = st.linkState;
    let body = "";
    const H = "Gecenin uykusuna göre sabah rengi";
    if (S === "noperm") body += lsec(H, "", permCard("hc_sleep"));
    else if (S === "nowatch") body += lsec(H, "", quiet("Saat verisi yok: uyku süresi saatten gelir. Bu aralıkta saatten uyku kaydı gelmedi."));
    else if (!days.some(firstMood)) body += lsec(H, "", quiet("Bu aralıkta sabah ölçümü yok."));
    else {
      const G = [["6 saatten az", (m) => m < 360], ["6-7 saat", (m) => m >= 360 && m < 420], ["7 saat ve üstü", (m) => m >= 420]];
      const use = days.filter((x) => x.night && x.night.watch && !x.night.recovery && firstMood(x)), out = days.length - use.length;
      body += lsec(H, "saatin uykusu · ilk ölçüm", lcard(`<div class="groups3">${G.map(([lab, f]) => {
        const g = use.filter((x) => f(x.night.watch.asleep)), m = meanMood(g.map(firstMood)), ok = g.length >= MIN_GROUP;
        return `<div class="g3"><div class="lorb${ok ? "" : " few"}" data-mood style="${ok ? `background:${Iz.moodCss(m[0], m[1])};box-shadow:0 0 30px 6px ${Iz.moodCss(m[0], m[1], 0.45)}` : ""}"></div><b>${lab}</b><div class="dots" data-mood>${g.map((x) => mdot(firstMood(x), 7)).join("")}</div>${ok ? "" : `<div class="faint small">az sabah</div>`}</div>`;
      }).join("")}</div>${out ? `<div class="note small">${out} gün gruplara girmedi: saat verisi olmayan gece, telafi uykusu, gecesi olmayan gün ya da sabah ölçümü olmayan gün.</div>` : ""}${NONCAUSAL}`));
    }
    if (S !== "noperm") body += lsec("Gece gece", "uyku · o sabahın ilk rengi", lcard(shown.map((x) => `<div class="lrow"><span class="lday">${shortDay(x.d)}</span>${ray(x, 112)}<span class="lval">${nightLabel(x)}</span>${mdot(firstMood(x), 13)}</div>`).join("") + more + `<div class="note small">Parlak ışın saatin uykusu, soluk başı uykuya dalma; turuncu nokta telafi uykusu, ortalamaya girmez. Kesikli halka: o sabah ölçüm yok. Tarih kalkışın günüdür.</div>`));
    return body + lsec("Aynı iki alanın öteki bağı", "", linkChips(["day_rhythm"]));
  };
  LINKVIEW.day_rhythm = (days, shown, more, pg) => {
    const S = st.linkState, H = "Gece ve ertesi gün";
    if (S === "noperm") return lsec(H, "", permCard("hc_sleep"));
    if (!days.some((x) => x.night)) return lsec(H, "", quiet("Bu aralıkta uyku kaydı yok."));
    const sort = pg.params.sort || "date";
    const list = sort === "sleep" ? [...shown].sort((p, q) => (asleepOf(q) ?? -1) - (asleepOf(p) ?? -1)) : shown;
    const ticks = (x) => `<span class="ticks">${x.night ? Array.from({ length: Math.min(12, x.night.motion) }, () => "<i></i>").join("") : ""}</span>`;
    let body = lsec(H, `<span class="chips mini"><button class="chip${sort === "date" ? " on" : ""}" data-sort="date">Tarihe göre</button><button class="chip${sort === "sleep" ? " on" : ""}" data-sort="sleep">Uykuya göre</button></span>`,
      lcard(list.map((x) => `<div class="lrow tall"><span class="lday">${shortDay(x.d)}</span><span class="lstack">${ticks(x)}${ray(x, 92)}</span><span class="lval">${nightLabel(x)}</span><span class="four" data-mood>${x.mood.map((m) => mdot(m, 11)).join("")}</span></div>`).join("") + more + `<div class="note small">Işın: saatin uykusu, soluk başı uykuya dalma süresi; üstteki çentikler gece hareketi. Noktalar: günün dört ölçümü. Tarih kalkışın günüdür.</div>`));
    const known = days.filter((x) => asleepOf(x) != null && !x.night.recovery).sort((p, q) => asleepOf(p) - asleepOf(q));
    // tracking.md bölüm 8: the shortest and the longest third, shown when a third reaches minGroupNights (örnek 3)
    if (Math.floor(known.length / 3) >= MIN_GROUP) {
      const third = Math.floor(known.length / 3), line = (lab, g) => `<div class="lrow"><span class="llab">${lab}</span><span class="four" data-mood>${[0, 1, 2, 3].map((i) => mdot(meanMood(g.map((x) => x.mood[i])), 16)).join("")}</span></div>`;
      body += lsec("Kısa ve uzun gecelerden sonra", "dört ölçümün ortalama rengi", lcard(line(`En kısa ${third} gece`, known.slice(0, third)) + line(`En uzun ${third} gece`, known.slice(-third)) + `<div class="note small">Gruplar saatin uykusuna göre; saat verisi olmayan gece ve telafi uykusu girmez.</div>${NONCAUSAL}`));
    } else if (S === "nowatch") body += lsec("Kısa ve uzun gecelerden sonra", "", quiet("Saat verisi yok: geceler uzunluğa göre ayrılamıyor."));
    return body;
  };
  LINKVIEW.steps_places = (days, shown, more) => {
    const S = st.linkState, maxS = 14000;
    let body = S === "noperm" ? lsec("Adım", "", permCard("hc_steps")) : "";
    body += lsec("Gün gün", "adım · günün yerleri", lcard(shown.map((x) => `<div class="lrow two"><span class="lday">${shortDay(x.d)}</span><span class="lcol">${x.steps != null ? `<span class="lline"><i class="lbar steps" style="width:${Math.min(150, (x.steps / maxS) * 150)}px"></i><span class="lv">${x.steps.toLocaleString("tr-TR")}</span></span>` : `<span class="lline faint small">adım yok</span>`}<span class="places">${x.stays.length ? x.stays.map((s) => `${esc(s.k)} ${durTxt(s.m)}`).join(" · ") + (x.road ? ` · yolda ${durTxt(x.road)}` : "") : `<span class="faint">kalış yok</span>`}</span></span></div>`).join("") + more));
    if (S === "empty") body += lsec("İlçeye göre adım", "", quiet("Bu aralıkta kalış yok. Kalışlar Zaman Çizelgesi'nden ya da elle eklenir.", ["Zaman Çizelgesi'ni içe aktar", "import"]));
    else if (S !== "noperm") {
      const by = {}; days.forEach((x) => { if (!x.stays.length || x.steps == null) return; const top = x.stays[0]; (by[top.k] = by[top.k] || []).push(x.steps); });
      const list = Object.entries(by).map(([k, v]) => [k, meanOf(v), v.length]).sort((p, q) => q[1] - p[1]);
      body += lsec("İlçeye göre adım", "günün en uzun kalınan ilçesi", lcard(list.map(([k, m, n]) => `<div class="lrow two"><span class="lcol"><span class="lline"><b class="place">${esc(k)}</b></span><span class="lline"><i class="lbar steps" style="width:${Math.min(190, (m / maxS) * 190)}px"></i><span class="lv">ort. ${Math.round(m).toLocaleString("tr-TR")}</span><span class="faint small">${n} gün</span></span></span></div>`).join("") + NONCAUSAL));
    }
    return body;
  };
  LINKVIEW.screen_sleep = (days, shown, more) => {
    // tracking.md bölüm 8 asks for the last screen event before sleep: pressing "Yattım" turns the screen on, so the
    // last screen-off before falling asleep (watch) is used, not the last one before bed time.
    const S = st.linkState;
    if (S === "noperm") return lsec("Son ekran", "", permCard("usage"));
    const nights = days.filter((x) => x.night);
    if (!nights.length) return lsec("Son ekran", "", quiet("Bu aralıkta uyku kaydı yok."));
    let body = "";
    const w = nights.filter((x) => x.night.watch && !x.night.recovery);
    if (w.length >= 4) {
      const inBed = w.filter((x) => x.night.A >= LOOKED_MIN), aft = meanOf(w.map((x) => x.night.afterOff)), ib = meanOf(w.map((x) => x.night.A));
      body += lsec("Ekran ve uyku", "ortalama", lcard(`<div class="lrow two"><span class="lcol"><span class="lline">Ekran kapandıktan uykuya dalana kadar</span><span class="lline"><i class="lbar lat" style="width:${Math.min(170, (aft / 45) * 170)}px"></i><span class="lv">${durTxt(aft)}</span><span class="faint small">${w.length} gece</span></span></span></div>` +
        `<div class="lrow two"><span class="lcol"><span class="lline">Yattıktan sonra ekranda geçen süre</span><span class="lline"><i class="lbar gap" style="width:${Math.min(170, (ib / 45) * 170)}px"></i><span class="lv">${durTxt(ib)}</span><span class="faint small">ekrana baktığın ${inBed.length} / ${w.length} gece</span></span></span></div>` +
        `<div class="note small">"Yattım"a basmak da ekranı açar; son ekran, uykuya dalmadan önceki son kapanıştır. Telafi uykusu ve saat verisi olmayan gece girmez.</div>`));
    } else if (!w.length) body += lsec("Ekran ve uyku", "", quiet("Saat verisi yok: uykuya dalış anı saatten gelir."));
    return body + lsec("Gece gece", "yatakta ekran · ekrandan uykuya", lcard(shown.map((x) => {
      if (!x.night) return `<div class="lrow"><span class="lday">${shortDay(x.d)}</span><span class="faint small">sabahladın</span></div>`;
      // without the watch there is no falling asleep, so neither A nor K exists (tracking.md bölüm 8)
      const N = x.night, top = "yatış " + hhmm(N.bed) + (N.watch ? " · ekran kapandı " + hhmm(N.screenOff) + " · uyku " + hhmm(N.watch.start) : "");
      if (!N.watch) return `<div class="lrow two"><span class="lday">${shortDay(x.d)}</span><span class="lcol"><span class="lline small faint">${top}</span><span class="lline"><span class="faint small">saat yok</span></span></span></div>`;
      return `<div class="lrow two"><span class="lday">${shortDay(x.d)}</span><span class="lcol"><span class="lline small faint">${top}</span><span class="lline">${N.A >= LOOKED_MIN ? `<i class="lbar gap" style="width:${Math.min(80, N.A * 2)}px"></i><span class="lv">${durTxt(N.A)}</span>` : `<span class="faint small">ekrana bakmadın</span>`}<i class="lbar lat" style="width:${Math.min(80, N.afterOff * 2)}px"></i><span class="lv">${durTxt(N.afterOff)}</span></span></span></div>`;
    }).join("") + more + `<div class="note small">Açık çizgi: yattıktan sonra ekranda geçen süre. Mor çizgi: ekran kapandıktan uykuya dalana kadar (saatten). Tarih kalkışın günüdür.</div>`));
  };
  function linkChips(ids) {
    return `<div class="linkchips">${ids.map((id) => { const l = LINKS.find((x) => x.id === id); return `<button class="linkchip" data-link="${l.id}"><span class="pair"><i style="color:${byK[l.a].c};background:${byK[l.a].c}"></i><b></b><i style="color:${byK[l.b].c};background:${byK[l.b].c}"></i></span><span>${l.name}</span><em>›</em></button>`; }).join("")}</div>`;
  }
  SCREENS.link = ({ id }, pg) => {
    const L = LINKS.find((l) => l.id === id), A = byK[L.a], B = byK[L.b];
    const days = rangeDays(pg).map((d) => linkDay(id, d)), shown = [...days].reverse().slice(0, 31);
    const more = days.length > 31 ? `<div class="note small">Aralığın son 31 günü; daha eskisi için aralığı daralt.</div>` : "";
    return {
      title: L.name, sub: A.name + " · " + B.name,
      body: `<div class="lk"><div class="pairhead"><i style="background:${A.c};box-shadow:0 0 14px 4px ${A.g}"></i><b style="background:linear-gradient(90deg,${A.c},${B.c})"></b><i style="background:${B.c};box-shadow:0 0 14px 4px ${B.g}"></i></div>` + rangeBar(pg) + LINKVIEW[id](days, shown, more, pg) + `</div>`,
      mount(el) {
        wireRange(el, pg);
        $$("[data-sort]", el).forEach((b) => b.addEventListener("click", () => { pg.params.sort = b.dataset.sort; fx("tick"); renderPage(pg); }));
        $$("[data-link]", el).forEach((b) => b.addEventListener("click", () => { fx("open"); push("link", { id: b.dataset.link }); }));
        $$("[data-lact]", el).forEach((b) => b.addEventListener("click", () => { fx("open"); push(b.dataset.lact === "perm" ? "permissions" : "import"); }));
      },
    };
  };

  // ================================================================== mood entry (full screen nebula)
  const BANDM = { x0: 8, x1: 399, y0: 130, y1: 800 };
  const bandPoint = (x, y) => [Math.max(-1, Math.min(1, ((x - BANDM.x0) / (BANDM.x1 - BANDM.x0)) * 2 - 1)), Math.max(-1, Math.min(1, 1 - ((y - BANDM.y0) / (BANDM.y1 - BANDM.y0)) * 2))];
  (function paintField() {
    const c = $("#field"), ctx = c.getContext("2d"), w = c.width, h = c.height, img = ctx.createImageData(w, h);
    for (let j = 0; j < h; j++) for (let i = 0; i < w; i++) {
      const [r, g, b] = Iz.moodRgb(...bandPoint(-30 + (i * 467) / (w - 1), -30 + (j * 964) / (h - 1)));
      const k = (j * w + i) * 4; img.data[k] = r; img.data[k + 1] = g; img.data[k + 2] = b; img.data[k + 3] = 255;
    }
    ctx.putImageData(img, 0, 0);
    const n = $("#neb").getContext("2d"); let s = 4241; const r = () => ((s = (s * 16807) % 2147483647) / 2147483647);
    for (let i = 0; i < 26; i++) { const x = r() * 407, y = r() * 904, rad = 40 + r() * 160, g = n.createRadialGradient(x, y, 0, x, y, rad); g.addColorStop(0, `rgba(5,4,12,${0.08 + r() * 0.2})`); g.addColorStop(1, "rgba(5,4,12,0)"); n.fillStyle = g; n.fillRect(0, 0, 407, 904); }
    for (let i = 0; i < 260; i++) { const m = Math.pow(r(), 3); n.fillStyle = `rgba(255,255,255,${0.2 + m * 0.7})`; n.beginPath(); n.arc(r() * 407, r() * 904, 0.3 + m * 1.2, 0, 7); n.fill(); }
  })();
  let pick = null, lastTick = null, dragging = false;
  function openMood() {
    pick = null; $("#pick").classList.remove("on", "fly"); $("#pick").style.transform = "";
    $("#save").classList.remove("on"); $("#note").value = ""; $("#ask").style.opacity = 1;
    $("#mood").classList.add("on"); fx("open");
  }
  function closeMood() { $("#mood").classList.remove("on"); }
  function place(e) {
    const r = screen.getBoundingClientRect(), sc = r.width / 407;
    const x = Math.max(BANDM.x0, Math.min(BANDM.x1, (e.clientX - r.left) / sc)), y = Math.max(BANDM.y0, Math.min(BANDM.y1, (e.clientY - r.top) / sc));
    pick = bandPoint(x, y);
    const p = $("#pick"); p.style.left = x + "px"; p.style.top = y + "px";
    p.style.setProperty("--pc", Iz.moodCss(pick[0], pick[1])); $("#save").style.setProperty("--pc", Iz.moodCss(pick[0], pick[1])); p.classList.add("on");
    if (!lastTick || Math.hypot(x - lastTick[0], y - lastTick[1]) > 46) { Iz.play("tick"); Iz.haptic("tick"); lastTick = [x, y]; }
  }
  $("#mood").addEventListener("pointerdown", (e) => { if (e.target.closest(".save, .x")) return; dragging = true; $("#ask").style.opacity = 0; place(e); });
  window.addEventListener("pointermove", (e) => dragging && place(e));
  window.addEventListener("pointerup", () => { if (dragging) { dragging = false; $("#save").classList.add("on"); } });
  $("#moodX").addEventListener("click", () => { Iz.play("back"); closeMood(); });
  $("#saveBtn").addEventListener("click", () => {
    if (!pick) return;
    const rh = todayRhythm(); let slot = rh.findIndex((m) => !m); if (slot < 0) slot = null;
    R.mood.unshift({ id: IzData.newId(), start: new Date(Iz.clock), slot, mood: pick, by: "user", src: "manual", note: $("#note").value });
    fx("mood"); Iz.log("ruh hali kaydedildi" + ($("#note").value ? " · not: " + $("#note").value : ""));
    const p = $("#pick"), star = byK.mood; p.classList.add("fly");
    p.style.transform = `translate(${star.x - parseFloat(p.style.left)}px, ${star.y - parseFloat(p.style.top)}px) scale(.25)`;
    $("#save").classList.remove("on");
    later(() => { closeMood(); refresh(); ripple("mood"); }, 650);
  });

  // ================================================================== header, shade, desk
  $("#gear").innerHTML = ICON.gear;
  $("#statusChip").addEventListener("click", () => { fx("open"); push("status"); });
  $("#gear").addEventListener("click", () => { fx("open"); push("settings"); });
  Iz.statusBar(screen);
  Iz.shade.build(screen);
  Iz.shade.cards = () => Object.keys(st.running).map((k) => {
    const f = byK[k];
    return { id: k, ongoing: true, accent: f.c, colorized: k === "sleep" ? "#221c45" : null, when: hhmm(st.running[k]),
      title: k === "sleep" ? "Şu anda yatıyorsun" : f.run, text: hhmm(st.running[k]) + "'den beri · " + Iz.span(st.running[k], Iz.clock),
      actions: [{ label: f.endL, run: () => { endSession(k); Iz.shade.render(); } }] };
  });
  Iz.tick.push(() => { renderHome(); });

  const toTime = (h, m) => { const d = new Date(Iz.clock); if (d.getHours() >= 12 && h < 12) d.setDate(d.getDate() + 1); d.setHours(h, m); Iz.setClock(d); };
  const SNAP = { USER_FOODS: structuredClone(IzData.USER_FOODS), PROFILE: structuredClone(IzData.PROFILE), R: structuredClone(R), PASSIVE: structuredClone(PASSIVE), FIELDS: FIELDS.map((f) => ({ ...f })), BAND: { ...BAND }, shift: passiveShift, st: structuredClone({ perms: st.perms, moodNotif: st.moodNotif, askedActivity: st.askedActivity }) };
  function reset() {
    Object.keys(R).forEach((k) => delete R[k]); Object.entries(structuredClone(SNAP.R)).forEach(([k, v]) => (R[k] = v));
    Object.entries(structuredClone(SNAP.PASSIVE)).forEach(([k, v]) => (PASSIVE[k] = v));
    Object.keys(PEDIT).forEach((k) => delete PEDIT[k]);
    IzData.USER_FOODS.length = 0; structuredClone(SNAP.USER_FOODS).forEach((u) => IzData.USER_FOODS.push(u));
    Object.assign(IzData.PROFILE, structuredClone(SNAP.PROFILE));
    FIELDS.length = 0; SNAP.FIELDS.forEach((f) => FIELDS.push({ ...f }));
    Object.keys(byK).forEach((k) => delete byK[k]); FIELDS.forEach((f) => (byK[f.k] = f));
    Object.assign(BAND, SNAP.BAND); passiveShift = SNAP.shift;
    st.running = {}; Object.assign(st, structuredClone(SNAP.st)); st.linkState = null; st.syncState = null; st.syncJust = false; st.duetState = null; st.duet = null;
    timers.forEach((t) => clearTimeout(t)); timers.clear();
    while (stack.length) stack.pop().el.remove();
    closeSheet(); closeMood(); sysHide(); Iz.shade.close();
    const hu = $(".headsup"); if (hu) hu.classList.remove("on");
    $("#whisper").classList.remove("on"); $("#home").scrollTop = 0;
    Iz.setClock(new Date(2026, 11, 17, 23, 38));
    buildHome();
  }
  window.IzApp = {
    st, push, pop, home, refresh, reset, startSession, endSession, openMood, createField, placeStar, FIELDS, BAND,
    flows: {
      morning: () => { toTime(7, 52); Iz.log("saat 07:52"); },
      // The story passes through a night: the sleep runs (or is laid down) until 07:52, then 09:30 brings the first rhythm notification.
      ritim: () => {
        const start = st.running.sleep || new Date(Iz.clock);
        delete st.running.sleep; Object.keys(st.running).forEach((k) => endQuiet(k));
        const d = new Date(Iz.clock); if (d.getHours() >= 12) d.setDate(d.getDate() + 1); d.setHours(7, 52);
        R.sleep.unshift({ id: IzData.newId(), start, end: new Date(d), by: "user", src: "manual", note: "" });
        d.setHours(9, 30); Iz.setClock(d); refresh(); Iz.log("gece: " + hhmm(start) + " → 07:52, saat 09:30");
        Iz.headsUp(screen, { id: "ritim", accent: "#d4ceff", title: "Şimdi hangi renktesin?", text: "Günün ilk ölçümü", when: "şimdi" }, openMood);
      },
      later: () => { Iz.advance(45); Iz.log("saat " + hhmm(Iz.clock)); },
      fresh: () => { st.askedActivity = false; st.perms.activity = false; Iz.log("ilk kullanım: izin henüz sorulmadı"); },
      shade: () => Iz.shade.open(),
      // preview desk only: show the relation screens without their records, without the watch or without the permission
      linkEmpty: () => { st.linkState = "empty"; refresh(); }, linkNoWatch: () => { st.linkState = "nowatch"; refresh(); }, linkNoPerm: () => { st.linkState = "noperm"; refresh(); },
      // preview desk only: the cases of the computer sync row and the pairing moment
      ...Object.fromEntries(["unpaired", "never", "never_fail", "ok", "ok_fail", "stale", "rejected", "error"].map((k) => ["sync_" + k, () => { st.syncState = k; st.syncJust = false; refresh(); }])),
      syncPair: () => syncPaired(true), syncPairFail: () => syncPaired(false),
      // preview desk only: the fact sets of the Claude connection; key and stale ride the sync cases
      ...Object.fromEntries(["open", "closed", "unknown", "tunnel", "pending_on", "pending_off", "pending_key", "err_tailscale", "err_ranges", "err_funnel", "err_expired", "err_unsupported", "stale"].map((k) => ["duet_" + k, () => {
        st.duetState = k === "stale" ? "open" : k; st.duet = null; if (k === "pending_key") st.syncState = "rejected"; if (k === "stale") st.syncState = "stale"; refresh(); }])),
    },
  };
  buildHome(); Iz.fit();
})();

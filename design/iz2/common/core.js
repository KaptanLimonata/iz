/* Shared preview core for the three İz directions.
   Plain script (no modules) so it runs from file:// without a server. Provides: the phone frame
   and desk wiring, the scenario clock, sound playback from the generated WAV files, the haptic
   log (a computer cannot vibrate), the palette C mood colour and the notification shade mock. */
(function () {
  "use strict";

  const Iz = (window.Iz = {});

  // ------------------------------------------------------------------ scenario clock
  // The preview runs on a fixed story clock so every run and every screenshot looks the same.
  Iz.clock = new Date(2026, 11, 17, 23, 38);
  Iz.tick = [];
  const pad2 = (n) => String(n).padStart(2, "0");
  Iz.hhmm = (d) => pad2(d.getHours()) + ":" + pad2(d.getMinutes());
  Iz.setClock = (d) => { Iz.clock = new Date(d); Iz.tick.forEach((f) => f()); };
  Iz.advance = (min) => Iz.setClock(Iz.clock.getTime() + min * 60000);
  setInterval(() => Iz.advance(1), 60000);
  const AYLAR = ["Ocak", "Şubat", "Mart", "Nisan", "Mayıs", "Haziran", "Temmuz", "Ağustos", "Eylül", "Ekim", "Kasım", "Aralık"];
  const GUNLER = ["Pazar", "Pazartesi", "Salı", "Çarşamba", "Perşembe", "Cuma", "Cumartesi"];
  Iz.dateText = (d) => d.getDate() + " " + AYLAR[d.getMonth()] + " " + GUNLER[d.getDay()];
  /** "7 sa 52 dk" style duration between two dates. */
  Iz.span = (a, b) => {
    const m = Math.max(0, Math.round((b - a) / 60000));
    const h = Math.floor(m / 60);
    return h ? h + " sa " + pad2(m % 60) + " dk" : m + " dk";
  };

  // ------------------------------------------------------------------ settings
  Iz.settings = { volume: 0.7, taps: true, haptics: true };
  const QUIET = new Set(["tap", "tick", "open", "back"]);

  // ------------------------------------------------------------------ desk log
  Iz.log = (text, cls) => {
    const box = document.querySelector(".desk .log");
    if (!box) return;
    const line = document.createElement("div");
    line.className = cls || "";
    line.textContent = Iz.hhmm(Iz.clock) + "  " + text;
    box.prepend(line);
    while (box.children.length > 60) box.lastChild.remove();
  };

  // ------------------------------------------------------------------ sound
  // Plain <audio> elements: fetch() and decodeAudioData are blocked on file://, audio elements are not.
  const pools = {};
  Iz.sounds = (base, names) => {
    names.forEach((n) => {
      // Short, frequent sounds may overlap (three elements); long ones restart (one element). Fewer elements
      // means fewer parallel loads: Chrome queues media loads, and 48 of them delayed the first sounds.
      pools[n] = (QUIET.has(n) ? [0, 1, 2] : [0]).map(() => {
        const a = new Audio(base + n + ".wav");
        a.preload = "auto";
        return a;
      });
    });
  };
  // First touch: start every sound once, muted, and stop it again. Chrome buffers a file only after a
  // play() (preload stops at metadata), so without this the first sounds of a session arrive late or not at all.
  let warmed = false;
  const warm = () => {
    if (warmed) return; warmed = true;
    Object.values(pools).forEach((pool) => [pool[0]].forEach((a) => {
      a.muted = true; a._claimed = false;
      const p = a.play();
      // if Iz.play took this element meanwhile, leave it playing
      const back = () => { if (!a._claimed) { a.pause(); a.currentTime = 0; } a.muted = false; };
      if (p && p.then) p.then(back, () => (a.muted = false)); else back();
    }));
  };
  window.addEventListener("pointerdown", warm, { capture: true, once: true });
  window.addEventListener("keydown", warm, { capture: true, once: true });
  Iz.lastAudio = null;
  Iz.play = (name) => {
    const pool = pools[name];
    if (!pool) return;
    if (QUIET.has(name) && !Iz.settings.taps) return;
    if (Iz.settings.volume <= 0) return;
    const a = pool.find((x) => (x.paused || x.ended) && !x.muted) || pool.find((x) => x.paused || x.ended) || pool[0];
    a.muted = false; a._claimed = true;
    a.volume = Iz.settings.volume;
    try { a.currentTime = 0; } catch (e) { /* not loaded yet */ }
    const p = a.play();
    if (p && p.catch) p.catch(() => {});
    Iz.lastAudio = a;
    if (!QUIET.has(name) || name === "open") Iz.log("ses · " + name, "snd");
  };

  // ------------------------------------------------------------------ haptics
  // Patterns are [ms, amplitude 0-255] pairs alternating on/off; amplitude is the
  // VibrationEffect.createWaveform amplitude. The page defines Iz.haptics = { name: pattern }.
  Iz.haptics = {};
  Iz.haptic = (name) => {
    const p = Iz.haptics[name];
    if (!p || !Iz.settings.haptics) return;
    const text = p.map(([ms, amp], i) => (i % 2 ? "·" + ms + "ms" : ms + "ms@" + amp)).join(" ");
    Iz.log("titreşim · " + name + " · " + text, "hap");
    const phone = document.querySelector(".phone");
    const total = p.reduce((s, [ms]) => s + ms, 0);
    if (phone) {
      phone.classList.add("buzz");
      clearTimeout(Iz._buzz);
      Iz._buzz = setTimeout(() => phone.classList.remove("buzz"), Math.max(60, total));
    }
    if (navigator.vibrate) navigator.vibrate(p.map(([ms]) => ms));
  };

  // ------------------------------------------------------------------ mood colour, palette C
  // Same mapping as android/.../domain/Mood.kt MoodPalette: hue 0..135 by valence,
  // saturation 0.85, value 0.40..1.00 by arousal. Inputs in -1..1. Never shown as numbers.
  Iz.moodRgb = (valence, arousal) => {
    const v = Math.max(-1, Math.min(1, valence));
    const a = Math.max(-1, Math.min(1, arousal));
    const h = (135 * (v + 1)) / 2;
    const s = 0.85;
    const val = 0.4 + (0.6 * (a + 1)) / 2;
    const hh = (h % 360) / 60;
    const i = Math.floor(hh) % 6;
    const f = hh - Math.floor(hh);
    const p = val * (1 - s), q = val * (1 - s * f), t = val * (1 - s * (1 - f));
    const [r, g, b] = [[val, t, p], [q, val, p], [p, val, t], [p, q, val], [t, p, val], [val, p, q]][i];
    return [Math.round(r * 255), Math.round(g * 255), Math.round(b * 255)];
  };
  Iz.moodCss = (v, a, alpha) => {
    const [r, g, b] = Iz.moodRgb(v, a);
    return alpha == null ? `rgb(${r},${g},${b})` : `rgba(${r},${g},${b},${alpha})`;
  };
  /** Paints the full valence x arousal field into a canvas (x: valence, y: arousal up). */
  Iz.paintMoodField = (canvas) => {
    const w = canvas.width, h = canvas.height;
    const ctx = canvas.getContext("2d");
    const img = ctx.createImageData(w, h);
    for (let y = 0; y < h; y++) {
      for (let x = 0; x < w; x++) {
        const [r, g, b] = Iz.moodRgb((x / (w - 1)) * 2 - 1, 1 - (y / (h - 1)) * 2);
        const k = (y * w + x) * 4;
        img.data[k] = r; img.data[k + 1] = g; img.data[k + 2] = b; img.data[k + 3] = 255;
      }
    }
    ctx.putImageData(img, 0, 0);
  };

  // ------------------------------------------------------------------ phone frame fit
  Iz.fit = () => {
    const wrap = document.querySelector(".phone-wrap");
    if (!wrap) return;
    const side = window.innerWidth > 780 ? 360 : 16;
    const s = Math.min(1, (window.innerHeight - 24) / 924, (window.innerWidth - side) / 427);
    wrap.style.transform = "scale(" + Math.max(0.45, s) + ")";
    wrap.style.margin = (-(1 - s) * 924) / 2 + "px " + (-(1 - s) * 427) / 2 + "px";
  };
  window.addEventListener("resize", () => Iz.fit());

  // ------------------------------------------------------------------ status bar
  Iz.statusBar = (screen) => {
    const bar = document.createElement("div");
    bar.className = "statusbar";
    bar.innerHTML = '<span class="t"></span><span class="icons"><span class="sig"></span><span class="bat"></span></span>';
    screen.appendChild(bar);
    const punch = document.createElement("div");
    punch.className = "punch";
    screen.appendChild(punch);
    const g = document.createElement("div");
    g.className = "gesture-bar";
    screen.appendChild(g);
    const upd = () => (bar.querySelector(".t").textContent = Iz.hhmm(Iz.clock));
    Iz.tick.push(upd);
    upd();
  };

  // ------------------------------------------------------------------ notification shade
  // The card is drawn by the system. What the app controls (Android 15 NotificationCompat):
  // small icon, accent colour (setColor), colorized background for a foreground-service
  // notification (setColorized), title, text, up to three action buttons, ongoing flag.
  const FOOT = '<svg viewBox="0 0 24 24"><path fill="currentColor" d="M8 3c1.7 0 2.6 2 2.4 4.3-.2 2.3-1.3 3.9-2.8 3.9S5.3 9.5 5.5 7.2C5.6 4.9 6.4 3 8 3Zm-.6 9.6c1.4 0 2.3.9 2.2 2.2l-.2 1.6c-.1 1.1-1 1.8-2 1.6-1-.1-1.7-1-1.6-2l.1-1.6c.1-1 .7-1.8 1.5-1.8ZM16 6c1.6 0 2.5 1.9 2.3 4.2-.2 2.3-1.3 3.9-2.8 3.9s-2.4-1.7-2.2-4C13.5 7.8 14.4 6 16 6Zm-.7 9.6c1.4 0 2.3.9 2.2 2.2l-.2 1.6c-.1 1.1-1 1.8-2 1.6-1-.1-1.7-1-1.6-2l.1-1.6c.1-1 .7-1.8 1.5-1.8Z"/></svg>';
  Iz.cardHtml = (c) => {
    const bg = c.colorized ? `background:${c.colorized};` : "";
    const actions = (c.actions || []).map((a, i) => `<button data-i="${i}" style="${c.colorized ? "background:rgba(255,255,255,.18)" : `color:${c.accent}`}">${a.label}</button>`).join("");
    return `<div class="ncard${c.colorized ? " colorized" : ""}" style="${bg}" data-id="${c.id}">
      <div class="nc-head"><span class="nc-icon" style="background:${c.accent};color:#000">${FOOT}</span><span>İz</span><span>·</span><span>${c.when || "şimdi"}</span></div>
      <div class="nc-title">${c.title}</div><div class="nc-text">${c.text}</div>
      ${actions ? `<div class="nc-actions">${actions}</div>` : ""}</div>`;
  };
  Iz.shade = {
    el: null,
    cards: () => [],
    build(screen) {
      const el = document.createElement("div");
      el.className = "shade";
      el.innerHTML = '<div class="sh-dim"></div><div class="sh-panel"><div class="sh-clock"></div><div class="sh-date"></div><div class="sh-tiles"><i></i><i></i><i></i><i></i><i></i><i></i><i></i><i></i></div><div class="sh-list"></div><div class="sh-grip"></div></div>';
      screen.appendChild(el);
      this.el = el;
      el.querySelector(".sh-dim").addEventListener("click", () => this.close());
      el.querySelector(".sh-grip").addEventListener("click", () => this.close());
      const zone = document.createElement("div");
      zone.className = "pull-zone";
      zone.title = "Bildirim çubuğunu aşağı çek";
      screen.appendChild(zone);
      let y0 = null;
      zone.addEventListener("pointerdown", (e) => { y0 = e.clientY; });
      window.addEventListener("pointerup", (e) => { if (y0 != null && e.clientY - y0 > 20) this.open(); y0 = null; });
      zone.addEventListener("click", () => this.open());
      Iz.tick.push(() => this.isOpen() && this.render());
    },
    isOpen() { return this.el && this.el.classList.contains("open"); },
    render() {
      this.el.querySelector(".sh-clock").textContent = Iz.hhmm(Iz.clock);
      this.el.querySelector(".sh-date").textContent = Iz.dateText(Iz.clock);
      const list = this.el.querySelector(".sh-list");
      const cards = this.cards();
      list.innerHTML = cards.length ? cards.map(Iz.cardHtml).join("") : '<div style="color:rgba(255,255,255,.5);text-align:center;padding:18px;font:13px Plex Sans">Bildirim yok</div>';
      list.querySelectorAll(".ncard").forEach((node, k) => {
        const c = cards[k];
        node.querySelectorAll(".nc-actions button").forEach((b) => b.addEventListener("click", (e) => {
          e.stopPropagation();
          c.actions[+b.dataset.i].run(node);
        }));
        // Swipe the card sideways: an ongoing card comes back (setDeleteIntent, tracking.md bölüm 3).
        let x0 = null;
        node.addEventListener("pointerdown", (e) => { x0 = e.clientX; });
        node.addEventListener("pointerup", (e) => {
          if (x0 != null && Math.abs(e.clientX - x0) > 40) {
            node.classList.add("leave");
            if (c.ongoing) setTimeout(() => { node.classList.remove("leave"); node.classList.add("swipe-back"); Iz.log("kart kaydırıldı, geri geldi"); }, 420);
            else if (c.dismiss) setTimeout(() => c.dismiss(), 300);
          } else if (c.open) { c.open(); }
          x0 = null;
        });
      });
    },
    open() { this.render(); this.el.classList.add("open"); Iz.play("open"); Iz.haptic("open"); },
    close() { this.el.classList.remove("open"); },
  };

  /** Heads-up notification sliding in from the top; tap runs `onTap`. */
  Iz.headsUp = (screen, card, onTap) => {
    let el = screen.querySelector(".headsup");
    if (!el) {
      el = document.createElement("div");
      el.className = "headsup";
      screen.appendChild(el);
    }
    el.innerHTML = Iz.cardHtml(card);
    el.querySelectorAll(".nc-actions button").forEach((b) => b.addEventListener("click", (e) => {
      e.stopPropagation(); el.classList.remove("on"); card.actions[+b.dataset.i].run();
    }));
    el.onclick = () => { el.classList.remove("on"); onTap && onTap(); };
    requestAnimationFrame(() => el.classList.add("on"));
    Iz.play("notify");
    Iz.haptic("notify");
    clearTimeout(Iz._hu);
    Iz._hu = setTimeout(() => el.classList.remove("on"), 6000);
  };

  /** Wires desk buttons: <button data-flow="name"> calls flows[name](). */
  Iz.desk = (flows) => {
    document.querySelectorAll("[data-flow]").forEach((b) => b.addEventListener("click", () => {
      const f = flows[b.dataset.flow];
      if (f) f();
    }));
  };
})();

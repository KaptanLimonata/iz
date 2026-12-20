# -*- coding: utf-8 -*-
"""Generates design/previews.html: four visual directions for the İz app,
each showing the same two screens (home + sleep detail) built from the given data files.
Usage (from the repository root): python tools/make_previews.py SLEEP_TXT LOCATION_TXT
(the diary formats of tools/sleep_parse.py and tools/location_parse.py)."""
import sys, html, math
from datetime import date, datetime, timedelta
from collections import Counter
sys.path.insert(0, "tools")
from sleep_parse import parse as parse_sleep, build_sessions
from location_parse import parse as parse_loc, expand

TODAY = date(2026, 9, 11)
TR_MONTHS = ["Ocak","Şubat","Mart","Nisan","Mayıs","Haziran","Temmuz","Ağustos","Eylül","Ekim","Kasım","Aralık"]
TR_MON3 = ["Oca","Şub","Mar","Nis","May","Haz","Tem","Ağu","Eyl","Eki","Kas","Ara"]

# ---------- data ----------
if len(sys.argv) != 3:
    sys.exit("usage: python tools/make_previews.py SLEEP_TXT LOCATION_TXT")
SLEEP_TXT, LOCATION_TXT = sys.argv[1], sys.argv[2]
days, problems, repairs = parse_sleep(open(SLEEP_TXT, encoding="utf-8").read())
sessions, anomalies, conflicts, open_bed = build_sessions(days)
by_wake = {w.date(): (b, w) for b, w in sessions}

def hm(hours):
    m = int(round(hours * 60))
    return f"{m//60} sa {m%60:02d} dk" if m % 60 else f"{m//60} sa"
def dur(b, w): return (w - b).total_seconds() / 3600

last30 = sessions[-30:]
avg30 = sum(dur(b, w) for b, w in last30) / len(last30)
def circ_mean(mins):
    x = sum(math.cos(2*math.pi*t/1440) for t in mins)/len(mins)
    y = sum(math.sin(2*math.pi*t/1440) for t in mins)/len(mins)
    return (math.atan2(y, x)/(2*math.pi)*1440) % 1440
bed_avg = circ_mean([b.hour*60+b.minute for b, w in last30])
wake_avg = circ_mean([w.hour*60+w.minute for b, w in last30])
fmt_min = lambda m: f"{int(m)//60:02d}:{int(m)%60:02d}"
longest30 = max(last30, key=lambda s: dur(*s))
last_b, last_w = sessions[-1]
last_dur = dur(last_b, last_w)

# 14-day chart window (by wake date)
win = [TODAY - timedelta(days=14 - i) for i in range(14)]  # Aug 28 .. Sep 10
AXIS_START_H, AXIS_SPAN = 20, 20  # 20:00 previous day .. 16:00
def offs(dt, wake_date):
    origin = datetime.combine(wake_date - timedelta(days=1), datetime.min.time()).replace(hour=AXIS_START_H)
    return (dt - origin).total_seconds()/3600

def sleep_chart_svg():
    W, H = 328, 176; L, R, T, B = 36, 6, 8, 22
    pw, ph = W - L - R, H - T - B
    col = pw / 14
    out = [f'<svg class="sleepchart" viewBox="0 0 {W} {H}" role="img" aria-label="Son 14 gün uyku çubukları">']
    for k in range(0, AXIS_SPAN + 1, 4):
        y = T + ph * k / AXIS_SPAN
        lab = f"{(AXIS_START_H + k) % 24:02d}:00"
        out.append(f'<line class="grid" x1="{L}" x2="{W-R}" y1="{y:.1f}" y2="{y:.1f}"/>')
        out.append(f'<text class="ylab" x="{L-6}" y="{y+3.5:.1f}" text-anchor="end">{lab}</text>')
    for i, d in enumerate(win):
        cx = L + col * (i + .5)
        s = by_wake.get(d)
        if s:
            b, w = s
            y1 = T + ph * offs(b, d) / AXIS_SPAN; y2 = T + ph * offs(w, d) / AXIS_SPAN
            cls = "bar last" if i == 13 else "bar"
            out.append(f'<rect class="{cls}" x="{cx-6:.1f}" y="{y1:.1f}" width="12" height="{y2-y1:.1f}"/>')
        else:
            out.append(f'<text class="gap" x="{cx:.1f}" y="{T+ph/2:.1f}" text-anchor="middle">—</text>')
        lab = TR_MON3[d.month-1] if d.day == 1 else str(d.day)
        out.append(f'<text class="xlab" x="{cx:.1f}" y="{H-6}" text-anchor="middle">{lab}</text>')
    out.append('</svg>')
    return "\n".join(out)

def spark_bars(values, w=120, h=34, gap=3):
    """small bar sparkline; None = gap"""
    n = len(values); bw = (w - gap*(n-1)) / n; mx = max(v for v in values if v is not None)
    out = [f'<svg class="spark" viewBox="0 0 {w} {h}" preserveAspectRatio="none">']
    for i, v in enumerate(values):
        x = i*(bw+gap)
        if v is None:
            out.append(f'<rect class="sp-gap" x="{x:.1f}" y="{h-3}" width="{bw:.1f}" height="3"/>'); continue
        bh = max(3, h * v / mx); cls = "sp last" if i == n-1 else "sp"
        out.append(f'<rect class="{cls}" x="{x:.1f}" y="{h-bh:.1f}" width="{bw:.1f}" height="{bh:.1f}"/>')
    out.append('</svg>'); return "".join(out)

def spark_line(values, w=120, h=34):
    mn, mx = min(values), max(values); rng = (mx - mn) or 1
    pts = [(i*w/(len(values)-1), h-4 - (h-8)*(v-mn)/rng) for i, v in enumerate(values)]
    d = "M" + " L".join(f"{x:.1f} {y:.1f}" for x, y in pts)
    area = d + f" L{w} {h} L0 {h} Z"
    lx, ly = pts[-1]
    return (f'<svg class="spark" viewBox="0 0 {w} {h}" preserveAspectRatio="none"><path class="sp-area" d="{area}"/>'
            f'<path class="sp-line" d="{d}" vector-effect="non-scaling-stroke"/><circle class="sp-dot" cx="{lx:.1f}" cy="{ly:.1f}" r="2.6"/></svg>')

sleep14 = [dur(*by_wake[d]) if d in by_wake else None for d in win]

# location
blocks, _ = parse_loc(open(LOCATION_TXT, encoding="utf-8").read(), TODAY)
ldays = expand(blocks)
first = min(ldays); seq = []; lastp = None; travel_idx = []
d = first
while d <= TODAY:
    pl = ldays.get(d)
    if pl:
        if len(pl) > 1: travel_idx.append((d-first).days)
        lastp = pl[-1]
    seq.append(lastp); d += timedelta(days=1)
city_days = Counter(seq)
segs = []
for i, p in enumerate(seq):
    if segs and segs[-1][0] == p: segs[-1][2] += 1
    else: segs.append([p, i, 1])
cur_city = seq[-1]; cur_day_n = segs[-1][2]; cur_start = TODAY - timedelta(days=cur_day_n-1)
YEAR_DAYS = 365
# the three most-visited places get the strongest ribbon tones
TOP3 = [p for p, _ in city_days.most_common(3)]
CITY_ALPHA = dict(zip(TOP3, (1.0, .55, .3)))
CITY_FOOT = " · ".join(f"{p} {city_days[p]}" for p in TOP3) + " gün"
def ribbon_svg(w=328, h=14):
    out = [f'<svg class="ribbon" viewBox="0 0 {w} {h}" preserveAspectRatio="none">']
    out.append(f'<rect class="rb-rest" x="0" y="0" width="{w}" height="{h}"/>')
    for p, i, n in segs:
        x = w*i/YEAR_DAYS; ww = w*n/YEAR_DAYS
        out.append(f'<rect class="rb" x="{x:.2f}" y="0" width="{ww:.2f}" height="{h}" style="opacity:{CITY_ALPHA.get(p,.4)}"/>')
    for i in travel_idx:
        x = w*(i+.5)/YEAR_DAYS
        out.append(f'<line class="rb-tick" x1="{x:.2f}" x2="{x:.2f}" y1="0" y2="{h}"/>')
    out.append('</svg>'); return "".join(out)

# example data for the generic types (marked as example on the page)
weight = [79.6,79.5,79.7,79.4,79.3,79.4,79.1,79.0,79.2,78.9,78.8,78.9,78.7,78.8,78.6,78.7,78.5,78.6,78.4,78.5,78.3,78.4,78.6,78.4,78.3,78.5,78.4,78.2,78.3,78.4]
mood7 = [6,7,8,6,7,8,7]
read7 = [25,40,0,55,30,35,42]
habit7 = [1,1,1,1,1,0,0]  # Pzt..Paz, today Cuma

# ---------- markup ----------
def esc(s): return html.escape(s, quote=True)

FOOT_PATH = ("M50 30 C60 30 68 36 69 44 C70 52 63 56 62 62 C61 68 61 72 60 78 C59 86 54 90 48 90 "
             "C42 90 37 86 36 78 C35 70 34 66 34 60 C33 54 31 50 31 44 C32 36 40 30 50 30 Z")
TOES = [(62,19,6.5),(51.5,15.5,4.4),(42.5,16.5,3.9),(35,20,3.5),(29.5,25.5,3.1)]
def foot_symbol(id_):
    body = [f'<path d="{FOOT_PATH}"/>'] + [f'<circle cx="{x}" cy="{y}" r="{r}"/>' for x,y,r in TOES]
    return f'<symbol id="{id_}" viewBox="0 0 100 100">{"".join(body)}</symbol>'
SYMBOLS = f'<svg width="0" height="0" style="position:absolute" aria-hidden="true">{foot_symbol("foot")}</svg>'
ICON_BODY = {
 "a": '<use href="#foot" class="ic-fg" x="16" y="15" width="68" height="68" transform="rotate(-14 50 50)"/>',
 "b": ('<use href="#foot" class="ic-fg" x="10" y="34" width="46" height="46" transform="rotate(-18 33 57)"/>'
       '<g transform="translate(100 0) scale(-1 1)"><use href="#foot" class="ic-fg" x="10" y="12" width="46" height="46" transform="rotate(-18 33 35)"/></g>'),
 "c": '<use href="#foot" class="ic-fg ic-outline" x="16" y="15" width="68" height="68" transform="rotate(-14 50 50)"/>',
}
def foot_icons(variants=("a","b","c")):
    return "".join(f'<figure class="appicon-wrap"><svg class="appicon" viewBox="0 0 100 100" aria-label="İkon {v.upper()}">'
                   f'<rect class="ic-bg" x="0" y="0" width="100" height="100" rx="24"/>{ICON_BODY[v]}</svg>'
                   f'<figcaption>İkon {v.upper()}</figcaption></figure>' for v in variants)

date_label = f"{TODAY.day} {TR_MONTHS[TODAY.month-1]} {TODAY.year}, Cuma"
gear = '<svg viewBox="0 0 24 24" class="glyph"><circle cx="12" cy="12" r="3.2"/><path d="M12 2.5v3M12 18.5v3M2.5 12h3M18.5 12h3M5.3 5.3l2.1 2.1M16.6 16.6l2.1 2.1M5.3 18.7l2.1-2.1M16.6 7.4l2.1-2.1"/></svg>'
back = '<svg viewBox="0 0 24 24" class="glyph"><path d="M15 5l-7 7 7 7"/></svg>'
pen = '<svg viewBox="0 0 24 24" class="glyph"><path d="M4 20h4l10-10-4-4L4 16v4zM13 7l4 4"/></svg>'

def bigval(hours):
    return f'{int(hours)}<small>sa</small> {int(round((hours%1)*60)):02d}<small>dk</small>'

def home_screen():
    week = ["Pzt","Sal","Çar","Per","Cum","Cmt","Paz"]
    dots = "".join(f'<span class="dot{" on" if v else ""}{" today" if i==4 else ""}"><i></i>{w}</span>' for i,(v,w) in enumerate(zip(habit7, week)))
    since = f"{cur_start.day} {TR_MONTHS[cur_start.month-1]}'tan beri"
    return f'''
<div class="screen home">
  <div class="statusbar"><span>12:41</span><span class="sb">●●● ▮</span></div>
  <header class="apphead">
    <div class="brand"><svg class="brand-ic" viewBox="0 0 100 100"><use href="#foot" transform="rotate(-14 50 50)"/></svg><span class="wordmark">İz</span></div>
    <div class="hdate">{date_label}</div>
    <button class="ibtn" aria-label="Ayarlar">{gear}</button>
  </header>
  <main class="cards">
    <article class="card sleep">
      <div class="chead"><span class="ctitle">Uyku</span><span class="cmeta">Dün gece</span></div>
      <div class="crow"><div class="cval">{bigval(last_dur)}</div>{spark_bars(sleep14)}</div>
      <div class="cfoot"><span>Ort. {hm(avg30)} · 30 gün</span><button class="quick">Yattım</button></div>
    </article>
    <article class="card location">
      <div class="chead"><span class="ctitle">Konum</span><span class="cmeta">{cur_day_n}. gün</span></div>
      <div class="crow"><div class="cval text">{cur_city}</div><div class="cside">{since}</div></div>
      {ribbon_svg()}
      <div class="cfoot"><span>{CITY_FOOT}</span></div>
    </article>
    <article class="card number">
      <div class="chead"><span class="ctitle">Kilo</span><span class="cmeta">Bugün</span></div>
      <div class="crow"><div class="cval">78,4<small>kg</small></div>{spark_line(weight)}</div>
      <div class="cfoot"><span>−0,6 kg bu ay</span></div>
    </article>
    <article class="card habit">
      <div class="chead"><span class="ctitle">Spor</span><span class="cmeta">Bu hafta</span></div>
      <div class="dots">{dots}</div>
      <div class="cfoot"><span>5 gün seri · Eylül 9/11</span></div>
    </article>
    <article class="card rating">
      <div class="chead"><span class="ctitle">Ruh hali</span><span class="cmeta">Bugün</span></div>
      <div class="crow"><div class="cval">7<small>/10</small></div>{spark_bars(mood7, w=90)}</div>
      <div class="cfoot"><span>Ort. 7,0 bu hafta</span></div>
    </article>
    <article class="card duration">
      <div class="chead"><span class="ctitle">Okuma</span><span class="cmeta">Bugün</span></div>
      <div class="crow"><div class="cval">42<small>dk</small></div>{spark_bars(read7, w=90)}</div>
      <div class="cfoot"><span>3 sa 47 dk bu hafta</span></div>
    </article>
  </main>
  <button class="fab" aria-label="Kayıt ekle">+</button>
</div>'''

def detail_screen():
    rows = []
    for b, w in sessions[-5:][::-1]:
        rows.append(f'<div class="srow"><span class="sd">{w.day} {TR_MON3[w.month-1]}</span><span class="st">{b:%H:%M} → {w:%H:%M}</span><span class="sv">{hm(dur(b,w))}</span></div>')
    return f'''
<div class="screen detail">
  <div class="statusbar"><span>12:41</span><span class="sb">●●● ▮</span></div>
  <header class="apphead sub"><button class="ibtn" aria-label="Geri">{back}</button><span class="htitle">Uyku</span><button class="ibtn" aria-label="Düzenle">{pen}</button></header>
  <section class="hero">
    <div class="hlabel">Dün gece · {last_w.day} {TR_MONTHS[last_w.month-1]}</div>
    <div class="hval">{bigval(last_dur)}</div>
    <div class="hsub">{last_b:%H:%M} yattım · {last_w:%H:%M} kalktım</div>
  </section>
  <div class="segmented"><span class="on">14 gün</span><span>30 gün</span><span>Yıl</span></div>
  <section class="chart">{sleep_chart_svg()}</section>
  <section class="kpis">
    <div><b>{fmt_min(bed_avg)}</b><span>Ort. yatış</span></div>
    <div><b>{fmt_min(wake_avg)}</b><span>Ort. kalkış</span></div>
    <div><b>{hm(dur(*longest30))}</b><span>En uzun</span></div>
  </section>
  <section class="slist">{"".join(rows)}</section>
  <div class="actions"><button class="btn primary">Yattım</button><button class="btn ghost">Kalktım</button></div>
</div>'''

HOME = home_screen(); DETAIL = detail_screen()

STYLES = [
 dict(id="editoryal", n=1, name="Editoryal", tag="Dizgili bir defter",
      desc="Kart yok; ince çizgilerle ayrılmış satırlar ve serif rakamlar. Kağıt hissi, ama krem-sarı değil: hafif yeşilimsi, soğuk bir fildişi. Vurgu renkleri baskı mürekkebi gibi kısık. Açık ve koyu (mürekkep zemin) temaları olur.",
      fonts="Newsreader (başlık, rakam) + Public Sans (metin)",
      swatches=[("#F2F3EE","zemin"),("#1C211E","mürekkep"),("#3F4A7E","uyku"),("#8A5A2B","konum"),("#5D6E37","sayı"),("#2E6B6A","süre")]),
 dict(id="gece", n=2, name="Gece", tag="Gece paneli",
      desc="Lacivert-siyah zemin, hafif ışıldayan tek vurgu (ay ışığı leylak), eş aralıklı (monospace) rakamlar. Bir gözlem aletinin ekranı gibi: sessiz, hassas, karanlıkta okunur. Tek tema (koyu); OLED ekranda pil dostu.",
      fonts="IBM Plex Sans (metin) + IBM Plex Mono (rakam)",
      swatches=[("#0C0F15","zemin"),("#E8EAF0","metin"),("#B4A0FF","uyku"),("#5EEAD4","konum"),("#F9A8D4","sayı"),("#93C5FD","süre")]),
 dict(id="yumusak", n=3, name="Yumuşak", tag="Renk tonlu kutular",
      desc="Her istatistiğin kendi pastel tonunda, geniş yuvarlatılmış kutusu var; ana ekran iki sütun. Yuvarlak uçlu yazı, yastık gibi çubuklar. Samimi ve sıcak, ama şekerleme değil: koyu erik rengi düğmeler ciddiyeti korur. Açık tema öncelikli, koyu türevi mümkün.",
      fonts="Outfit (başlık, rakam) + Nunito (metin)",
      swatches=[("#F8F6F2","zemin"),("#2A2735","metin"),("#E8E4F7","uyku tonu"),("#DDEFE6","konum tonu"),("#FCE8DF","sayı tonu"),("#5B4B8A","düğme")]),
 dict(id="mono", n=4, name="Mono", tag="İsviçre ızgarası",
      desc="Beyaz, siyah, soğuk gri; tek turuncu vurgu yalnızca 'şu an' olanı işaretler. Dar kesilmiş büyük rakamlar, harf aralıklı küçük başlıklar, keskin köşeler. En az süs, en çok bilgi. Açık ve koyu (ters çevrilmiş) temaları olur.",
      fonts="Archivo (tek aile; rakamlar dar kesim)",
      swatches=[("#FFFFFF","zemin"),("#111111","mürekkep"),("#FF4A1A","vurgu"),("#6B6E73","ikincil"),("#DADCE0","çizgi"),("#111111","uyku")]),
]

def style_section(s):
    sw = "".join(f'<span class="sw"><i style="background:{c}"></i>{esc(l)}</span>' for c, l in s["swatches"])
    return f'''
<section class="style" id="stil-{s["n"]}" data-style="{s["id"]}">
  <div class="sinfo">
    <div class="eyebrow">Stil {s["n"]}</div>
    <h2>{s["name"]}</h2>
    <p class="tag">{s["tag"]}</p>
    <p class="desc">{s["desc"]}</p>
    <div class="fonts">{s["fonts"]}</div>
    <div class="swatches">{sw}</div>
    <div class="icons">{foot_icons()}</div>
  </div>
  <div class="phones">
    <div class="phone" data-style="{s["id"]}">{HOME}</div>
    <div class="phone" data-style="{s["id"]}">{DETAIL}</div>
  </div>
</section>'''

CSS = open("tools/previews.css", encoding="utf-8").read()
nav = " ".join(f'<a href="#stil-{s["n"]}">Stil {s["n"]} · {s["name"]}</a>' for s in STYLES)
page = f'''<title>İz Stil Önizlemeleri</title>
<link rel="preconnect" href="https://fonts.googleapis.com"><link rel="preconnect" href="https://fonts.gstatic.com" crossorigin>
<link rel="stylesheet" href="https://fonts.googleapis.com/css2?family=Newsreader:ital,opsz,wght@0,6..72,400;0,6..72,500;0,6..72,600;1,6..72,400&family=Public+Sans:wght@400;500;600&family=IBM+Plex+Sans:wght@300;400;500;600&family=IBM+Plex+Mono:wght@400;500&family=Outfit:wght@400;500;600;700&family=Nunito:wght@400;600;700&family=Archivo:wdth,wght@62..125,400;62..125,500;62..125,600;62..125,700;62..125,800&display=swap">
<style>{CSS}</style>
{SYMBOLS}
<div class="page">
  <header class="intro">
    <div class="intro-brand"><svg class="intro-ic" viewBox="0 0 100 100"><use href="#foot" transform="rotate(-14 50 50)"/></svg><h1>İz</h1></div>
    <p class="lede">Dört stil, aynı iki ekran: <b>ana ekran</b> ve <b>uyku detayı</b>. Uyku ve konum sayıları verilen dosyalardan; Kilo, Spor, Ruh hali ve Okuma örnek veridir. Her stilin altında üç ikon varyantı var: A dolu, B çift iz, C çizgi.</p>
    <nav class="jump">{nav}</nav>
  </header>
  {"".join(style_section(s) for s in STYLES)}
  <footer class="outro">Ekranlar 360×780 dp ölçeğinde, gerçek telefon boyutuna yakın. Sayılar: son gece {hm(last_dur)}, 30 günlük ortalama {hm(avg30)}, ort. yatış {fmt_min(bed_avg)}, ort. kalkış {fmt_min(wake_avg)}; şu an {cur_city}, {cur_day_n}. gün.</footer>
</div>
'''
open("design/previews.html", "w", encoding="utf-8").write(page)
print("written design/previews.html", len(page), "bytes")

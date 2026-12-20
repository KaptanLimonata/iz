""" check of the relation screens in the approved constellation (python design/iz2/check/relations.py).
Python because the check drives Chromium through Playwright, as verify.py does; speed does not matter here.
verify.py shoots each relation screen with data (shots/link_<id>.png). This check opens every relation screen
in every no-data state the desk offers (IzApp.flows.linkEmpty, linkNoWatch, linkNoPerm), screenshots it as
shots/link_<id>_<state>.png and records: console and page errors, non-file requests, elements leaving the
screen sideways, text wider than its own box, tap targets under 40 units, digits inside mood elements
(data-mood), causal wording, and that the state says what is missing in its own words. Then the touch paths:
range, sort, the morning screen's row to the rhythm screen, back; and the sky: three lines, none for
day_rhythm. Writes local/designer/verify055_relations.json."""
import json, pathlib, re
from playwright.sync_api import sync_playwright

ROOT = pathlib.Path(__file__).resolve().parents[3]
IZ2 = ROOT / "design" / "iz2"
SHOTS = IZ2 / "shots"
URL = (IZ2 / "constellation" / "index.html").as_uri()
STATES = {"morning_sleep": ["empty", "nowatch", "noperm"], "day_rhythm": ["empty", "nowatch", "noperm"], "steps_places": ["empty", "noperm"],
          "screen_sleep": ["empty", "nowatch", "noperm"]}
FLOW = {"empty": "linkEmpty", "nowatch": "linkNoWatch", "noperm": "linkNoPerm"}
CAUSAL = re.compile(r"çünkü|yüzünden|sayesinde|etkil|etkisi|neden ol|yol aç|iyi gel|kötü gel|bozuyor|artırıyor|azaltıyor|sağlıyor", re.I)
STATE_TEXT = {"empty": re.compile(r"kayıt yok|kaydı yok|ölçümü yok|kalış yok"), "nowatch": re.compile(r"saat verisi yok|saat yok"), "noperm": re.compile(r"izni yok|erişimi yok")}

CHECK = r"""() => {
  const scr = document.querySelector('#screen').getBoundingClientRect(), k = scr.width / 407;
  const page = document.querySelector('#stack .page:last-child');
  const vis = (el) => { const r = el.getBoundingClientRect(), cs = getComputedStyle(el); return r.width > 0 && r.height > 0 && cs.display !== 'none' && cs.visibility !== 'hidden'; };
  const out = [], small = [];
  page.querySelectorAll('.pc *').forEach((el) => { if (!vis(el) || el.closest('svg') || el.closest('.chips:not(.mini)')) return; const r = el.getBoundingClientRect();
    if (r.right > scr.right + 1 || r.left < scr.left - 1) out.push(String(el.className.baseVal ?? el.className) + ' ' + Math.round((r.left - scr.left) / k) + '..' + Math.round((r.right - scr.left) / k)); });
  page.querySelectorAll('.lk .lrow *, .lk .g3 *, .lk .sec h2 *').forEach((el) => { if (vis(el) && !el.closest('svg') && el.clientWidth > 0 && el.scrollWidth > el.clientWidth + 1) out.push('clip ' + el.textContent.trim().slice(0, 24)); });
  page.querySelectorAll('.lk button').forEach((el) => { if (!vis(el)) return; const r = el.getBoundingClientRect(), w = r.width / k, h = r.height / k;
    if (w < 40 || h < 40) small.push(el.textContent.trim().slice(0, 20) + ' ' + Math.round(w) + 'x' + Math.round(h)); });
  const said = [...page.querySelectorAll('[data-empty], .faint')].map((e) => e.textContent.trim()).join(' | ');
  return { title: page.querySelector('.ph h1').firstChild.textContent, text: page.innerText, out: out.slice(0, 8), small: [...new Set(small)].slice(0, 8),
           moodDigits: [...page.querySelectorAll('[data-mood]')].map((e) => e.textContent).filter((t) => /\d/.test(t)), said };
}"""

report = {"screens": {}, "paths": {}, "errors": [], "requests": []}
with sync_playwright() as p:
    br = p.chromium.launch()
    ctx = br.new_context(viewport={"width": 1400, "height": 1000}, offline=True)
    ctx.on("request", lambda r: None if r.url.startswith(("file:", "data:")) else report["requests"].append(r.url))
    page = ctx.new_page()
    page.on("console", lambda m: m.type == "error" and report["errors"].append(m.text))
    page.on("pageerror", lambda e: report["errors"].append(str(e)))
    page.goto(URL); page.wait_for_timeout(600)

    def tap(sel):
        loc = page.locator(sel).first; loc.scroll_into_view_if_needed(timeout=4000); b = loc.bounding_box()
        page.mouse.click(b["x"] + b["width"] / 2, b["y"] + b["height"] / 2); page.wait_for_timeout(400)
    top = lambda: page.evaluate("(() => { const h = document.querySelector('#stack .page:last-child .ph h1'); return h ? h.firstChild.textContent : 'home'; })()")

    # every relation (with data too, for the text checks) and every no-data state
    for rid, states in STATES.items():
        for st in ["data"] + states:
            page.evaluate("IzApp.reset()"); page.wait_for_timeout(200)
            if st != "data": page.evaluate(f"IzApp.flows.{FLOW[st]}()")
            page.evaluate(f"IzApp.push('link', {{ id: '{rid}' }})"); page.wait_for_timeout(700)
            r = page.evaluate(CHECK)
            if st != "data": page.locator("#screen").screenshot(path=str(SHOTS / f"link_{rid}_{st}.png")); r["shot"] = f"shots/link_{rid}_{st}.png"
            r["causal"] = CAUSAL.findall(r.pop("text"))
            r["state_said"] = st == "data" or bool(STATE_TEXT[st].search(r["said"]))
            r["ok"] = not r["out"] and not r["small"] and not r["moodDigits"] and not r["causal"] and r["state_said"]
            r.pop("said")
            report["screens"][f"{rid}_{st}"] = r

    # touch paths with the real mouse, from the sky
    page.evaluate("IzApp.reset()"); page.wait_for_timeout(300)
    tap("#links [data-hit=morning_sleep]"); a = top()
    tap("#stack .page:last-child [data-range='30 gün']")
    rows = page.evaluate("[...document.querySelectorAll('#stack .page:last-child .sec')].find((s) => s.querySelector('h2').textContent.startsWith('Gece gece')).querySelectorAll('.lrow').length")
    tap("#stack .page:last-child [data-link=day_rhythm]"); b = top()
    tap("#stack .page:last-child [data-sort=sleep]")
    vals = page.evaluate("[...document.querySelectorAll('#stack .page:last-child .lrow.tall .lval')].map((e) => e.textContent)")
    mins_ = [int(h or 0) * 60 + int(m or 0) for h, m in (re.match(r"(?:(\d+) sa)?\s*(?:(\d+) dk)?", v).groups() for v in vals if re.match(r"\d", v))]
    tap("#stack .page:last-child [data-back]"); c = top()
    tap("#stack .page:last-child [data-back]"); page.wait_for_timeout(500); d = top()
    report["paths"] = {"sky_line_opens": a, "range_30_rows": rows, "row_opens_rhythm": b, "sort_by_sleep_descending": len(mins_) > 5 and mins_ == sorted(mins_, reverse=True),
                       "back": [c, d], "sky_lines": page.evaluate("[...document.querySelectorAll('#links line[data-link]')].map((l) => l.dataset.link)")}
    br.close()

bad = [k for k, v in report["screens"].items() if not v["ok"]]
P = report["paths"]
paths_ok = (P["sky_line_opens"] == "Sabah rengi ve gece" and P["range_30_rows"] == 30 and P["row_opens_rhythm"] == "Uyku ve günün ritmi" and P["sort_by_sleep_descending"]
            and P["back"] == ["Sabah rengi ve gece", "home"] and sorted(P["sky_lines"]) == ["morning_sleep", "screen_sleep", "steps_places"])
report["summary"] = {"screens": len(report["screens"]), "shots": sum(1 for v in report["screens"].values() if "shot" in v), "bad": bad,
                     "errors": report["errors"], "requests": report["requests"], "paths_ok": paths_ok}
(ROOT / "local" / "designer" / "verify055_relations.json").write_text(json.dumps(report, ensure_ascii=False, indent=1), encoding="utf-8")
print(json.dumps(report["summary"], ensure_ascii=False))
print("paths", json.dumps(P, ensure_ascii=False))
raise SystemExit(0 if not bad and not report["errors"] and not report["requests"] and paths_ok else 1)

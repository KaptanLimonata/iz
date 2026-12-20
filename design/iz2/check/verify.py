""" check (design/iz2/check/verify.py; run from anywhere: python design/iz2/check/verify.py [ids]).
For every entry of design/iz2/constellation/inventory.js: fresh offline file:// page,
walk the touch path with real mouse input, screenshot the phone screen as shots/<id>.png, record
console errors, page errors, non-file requests, sounds played (and that audio advanced), elements
leaving the screen horizontally and small tap targets. Then a 20-field sky stress test for the
placement rule (no star or label overlaps). Writes local/designer/verify011.json."""
import json, pathlib, sys
from playwright.sync_api import sync_playwright

ROOT = pathlib.Path(__file__).resolve().parents[3]
IZ2 = ROOT / "design" / "iz2"
SHOTS = IZ2 / "shots"
SHOTS.mkdir(exist_ok=True)
URL = (IZ2 / "constellation" / "index.html").as_uri()
only = sys.argv[1:]

HOOK = "window.__played=[];(function(){const o=Iz.play;Iz.play=function(n){__played.push(n);return o(n)}})()"
CHECK = r"""() => {
  const scr = document.querySelector('#screen').getBoundingClientRect();
  const k = scr.width / 407;
  const vis = (el) => { const r = el.getBoundingClientRect(); const cs = getComputedStyle(el);
    return r.width > 0 && r.height > 0 && cs.visibility !== 'hidden' && cs.display !== 'none' && +cs.opacity > 0.05 &&
      r.bottom > scr.top && r.top < scr.bottom; };
  const out = [], small = [];
  const layer = document.querySelector('#sys.on') || document.querySelector('.shade.open') || document.querySelector('#sheet.on') ||
    document.querySelector('#mood.on') || document.querySelector('#stack .page:last-child') || document.querySelector('#home');
  layer.querySelectorAll('*').forEach((el) => {
    if (!vis(el) || el.closest('.chips') || el.closest('svg') || el.closest('.wheel')) return;
    const r = el.getBoundingClientRect();
    if (r.right > scr.right + 1 || r.left < scr.left - 1) out.push((el.className || el.tagName) + ' ' + Math.round(r.left - scr.left) + '..' + Math.round(r.right - scr.left));
  });
  [...layer.querySelectorAll('button, [data-hit], .star'), ...document.querySelectorAll('#whisper.on u')].forEach((el) => {
    if (!vis(el) || el.closest('.wheel')) return;
    const r = el.getBoundingClientRect(); const w = r.width / k, h = r.height / k;
    if (w < 40 || h < 40) small.push((el.dataset.k || el.dataset.act || el.textContent.trim().slice(0, 18) || el.className) + ' ' + Math.round(w) + 'x' + Math.round(h));
  });
  const a = Iz.lastAudio;
  return { out: out.slice(0, 8), small: [...new Set(small)].slice(0, 12), played: window.__played,
           audio: a ? [a.src.split('/').pop(), a.currentTime] : null };
}"""


SIG = r"""() => { const top = document.querySelector('#stack .page:not(.out):last-child');
  const on = (s, c) => { const e = document.querySelector(s); return !!(e && e.classList.contains(c)); };
  return [top ? top.dataset.screen : 'home', document.querySelectorAll('#stack .page:not(.out)').length, on('#sheet', 'on'), on('#sys', 'on'),
          on('#mood', 'on'), on('.shade', 'open'), on('.headsup', 'on'), document.querySelector('#screen').classList.contains('sleeping')].join('|'); }"""


def run_steps(page, steps):
    box = page.locator("#screen").bounding_box()
    for step in steps:
        kind, _, arg = step.partition(":")
        if kind == "wait":
            page.wait_for_timeout(int(arg)); continue
        if kind == "flow":
            page.evaluate(f"IzApp.flows.{arg}()"); page.wait_for_timeout(250); continue
        parts = arg.split(":")
        sel = parts[0].replace("@", "#stack .page:last-child ", 1) if parts[0].startswith("@") else parts[0]
        loc = page.locator(sel).first
        loc.wait_for(state="attached", timeout=4000)
        if kind not in ("drag", "wheel"):
            loc.scroll_into_view_if_needed(timeout=4000)
        b = loc.bounding_box()
        cx, cy = b["x"] + b["width"] / 2, b["y"] + b["height"] / 2
        if kind == "tap":
            page.mouse.click(cx, cy); page.wait_for_timeout(380)
        elif kind == "hold":
            page.mouse.move(cx, cy); page.mouse.down(); page.wait_for_timeout(int(parts[1])); page.mouse.up(); page.wait_for_timeout(300)
        elif kind == "type":
            loc.fill(":".join(parts[1:]))
        elif kind == "wheel":
            page.mouse.move(cx, cy); page.mouse.wheel(0, float(parts[1])); page.wait_for_timeout(400)
        elif kind == "drag":
            x0, y0, x1, y1 = [float(v) for v in parts[1].split(",")]
            page.mouse.move(b["x"] + b["width"] * x0, b["y"] + b["height"] * y0); page.mouse.down()
            for i in range(1, 13):
                t = i / 12
                page.mouse.move(b["x"] + b["width"] * (x0 + (x1 - x0) * t), b["y"] + b["height"] * (y0 + (y1 - y0) * t)); page.wait_for_timeout(25)
            page.mouse.up(); page.wait_for_timeout(200)


report = {"screens": {}, "errors": [], "requests": []}
with sync_playwright() as p:
    br = p.chromium.launch()
    ctx = br.new_context(viewport={"width": 1280, "height": 960}, offline=True)
    page = ctx.new_page()
    page.on("console", lambda m: report["errors"].append(f"{m.type}: {m.text}") if m.type == "error" else None)
    page.on("pageerror", lambda e: report["errors"].append("pageerror: " + str(e)))
    page.on("request", lambda r: report["requests"].append(r.url) if not r.url.startswith(("file:", "data:")) else None)
    page.goto(URL); page.wait_for_timeout(500)
    inv = page.evaluate("IZ_SCREENS.map(s => ({id: s.id, title: s.title, covers: s.covers, steps: s.steps, expect: s.expect || null}))")
    for s in inv:
        if only and s["id"] not in only:
            continue
        page.goto("about:blank"); page.goto(URL); page.wait_for_timeout(450)
        page.evaluate(HOOK)
        rec = {"title": s["title"], "covers": s["covers"]}
        try:
            run_steps(page, s["steps"])
            page.wait_for_timeout(250)
            rec.update(page.evaluate(CHECK))
            if s["expect"]:
                rec["expect"] = bool(page.evaluate("() => { try { return !!(" + s["expect"] + "); } catch (e) { return false; } }"))
            page.locator("#screen").screenshot(path=str(SHOTS / f"{s['id']}.png"))
            rec["shot"] = f"{s['id']}.png"
            rec["sig"] = page.evaluate(SIG)
            # back to the sky by touch: close a sheet via its scrim, then the back arrows
            if page.evaluate("!!document.querySelector('#sys.on')"):
                rec["back_home"] = "system screen open (closed by its own controls)"
            else:
                if page.evaluate("document.querySelector('#sheet').classList.contains('on')"):
                    page.mouse.click(*(lambda b: (b["x"] + 200, b["y"] + 60))(page.locator("#screen").bounding_box())); page.wait_for_timeout(450)
                if page.evaluate("document.querySelector('#mood').classList.contains('on')"):
                    page.locator("#moodX").click(); page.wait_for_timeout(400)
                if page.evaluate("document.querySelector('.shade').classList.contains('open')"):
                    page.locator(".shade .sh-grip").click(); page.wait_for_timeout(400)
                n = 0
                while page.evaluate("document.querySelectorAll('#stack .page:not(.out)').length") and n < 8:
                    page.locator("#stack .page:not(.out)").last.locator("[data-back]").click(); page.wait_for_timeout(330); n += 1
                rec["back_home"] = page.evaluate("document.querySelectorAll('#stack .page:not(.out)').length === 0")
                rec["played_after_back"] = page.evaluate("window.__played.slice(-1)[0] || ''")
        except Exception as e:  # noqa: BLE001
            rec["fail"] = str(e).splitlines()[0]
        report["screens"][s["id"]] = rec

    # desk pass: the buttons the user clicks (in-place reset + synthetic path), compared with the mouse path
    report["desk"] = {}
    for s in inv:
        if only and s["id"] not in only:
            continue
        page.goto("about:blank"); page.goto(URL); page.wait_for_timeout(450)
        try:
            page.locator(f'.desk [data-run="{s["id"]}"]').click()
            for _ in range(80):
                if page.evaluate("window.__run") in ("done", "fail"):
                    break
                page.wait_for_timeout(200)
            page.wait_for_timeout(450)
            st = page.evaluate("window.__run")
            sig = page.evaluate(SIG)
            want = report["screens"].get(s["id"], {}).get("sig")
            report["desk"][s["id"]] = {"run": st, "same": sig == want, "sig": sig, "want": want}
            if s["expect"]:
                report["desk"][s["id"]]["expect"] = bool(page.evaluate("() => { try { return !!(" + s["expect"] + "); } catch (e) { return false; } }"))
        except Exception as e:  # noqa: BLE001
            report["desk"][s["id"]] = {"run": "error", "err": str(e).splitlines()[0]}

    if not only:
        # overlapping desk runs: a second button 400 ms after the first must leave exactly the second screen
        report["overlap"] = []
        for a, b in [("food_added", "settings"), ("card", "field_sleep"), ("restore_done", "status"), ("perm_first_sleep", "two_sessions")]:
            page.goto("about:blank"); page.goto(URL); page.wait_for_timeout(450)
            page.locator(f'.desk [data-run="{a}"]').click(); page.wait_for_timeout(400)
            page.locator(f'.desk [data-run="{b}"]').click()
            for _ in range(80):
                if page.evaluate("window.__run") in ("done", "fail"):
                    break
                page.wait_for_timeout(200)
            page.wait_for_timeout(2600)  # longer than any pending timer of the first path
            got = page.evaluate(SIG)
            report["overlap"].append({"first": a, "second": b, "same": got == report["screens"][b]["sig"], "got": got, "want": report["screens"][b]["sig"]})

        # stars keep off the link lines (a finger on a line must not land on a star): star centre to line distance
        page.goto("about:blank"); page.goto(URL); page.wait_for_timeout(450)
        report["star_line"] = page.evaluate(r"""() => {
          const out = [];
          const lines = [...document.querySelectorAll('#links line[data-link]')].map((l) => ({ id: l.dataset.link, a: [+l.getAttribute('x1'), +l.getAttribute('y1')], b: [+l.getAttribute('x2'), +l.getAttribute('y2')] }));
          const L = Object.fromEntries(IzData.LINKS.map((l) => [l.id, [l.a, l.b]]));
          document.querySelectorAll('#stars .star').forEach((s) => {
            const x = parseFloat(s.style.left), y = parseFloat(s.style.top);
            lines.forEach((l) => {
              if (L[l.id].includes(s.dataset.k)) return;
              const dx = l.b[0] - l.a[0], dy = l.b[1] - l.a[1], t = Math.max(0, Math.min(1, ((x - l.a[0]) * dx + (y - l.a[1]) * dy) / (dx * dx + dy * dy)));
              const d = Math.hypot(x - l.a[0] - t * dx, y - l.a[1] - t * dy);
              if (d < 40) out.push(s.dataset.k + '~' + l.id + ' ' + Math.round(d));
            });
          });
          return out;
        }""")

        # empty data: hold-delete everything, then open every field page and link; expect no page error
        page.goto("about:blank"); page.goto(URL); page.wait_for_timeout(450)
        n0 = len(report["errors"])
        run_steps(page, ["tap:#gear", "tap:@[data-go=dataDelete]", "tap:@[data-sel=all]", "hold:@[data-hold]:1900", "wait:500", "tap:@[data-back]", "wait:400"])
        keys = page.evaluate("IzApp.FIELDS.map(f => f.k)")
        opened = 0
        for k in keys:
            run_steps(page, [f"tap:.star[data-k={k}]", "wait:450"])
            opened += page.evaluate("document.querySelectorAll('#stack .page:not(.out)').length")
            page.locator("#stack .page:not(.out)").last.locator("[data-back]").click(); page.wait_for_timeout(350)
        page.locator("#screen").screenshot(path=str(SHOTS / "empty_sky.png"))
        run_steps(page, ["tap:.star[data-k=sleep]", "wait:450"])
        page.locator("#screen").screenshot(path=str(SHOTS / "empty_field_sleep.png"))
        report["empty"] = {"fields": len(keys), "pages_opened": opened, "new_errors": report["errors"][n0:]}

        # stress: 12 more fields on the sky -> 21 stars above the passive band
        page.goto("about:blank"); page.goto(URL); page.wait_for_timeout(450)
        names = ["Meditasyon", "Kilo", "Okunan sayfa", "Dil çalışması", "Gitar", "Vitamin", "Yürüyüş notu", "Ağrı", "Kafein", "Sosyal", "Günlük", "Sigara"]
        for n in names:
            page.evaluate(f"IzApp.createField({json.dumps(n)}, 'Sayı', 'kez')")
        page.wait_for_timeout(1600)
        stress = page.evaluate(r"""() => {
          const els = [...document.querySelectorAll('#stars .star:not(.passive)')];
          const boxes = [];
          els.forEach((s) => { const c = s.querySelector('.core').getBoundingClientRect(); const l = s.querySelector('.label b').getBoundingClientRect();
            const rh = s.querySelector('.rhythm'); boxes.push([s.dataset.k, c, l, rh ? rh.getBoundingClientRect() : null]); });
          const hit = (a, b) => a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom;
          const bad = [];
          for (let i = 0; i < boxes.length; i++) for (let j = i + 1; j < boxes.length; j++) {
            const A = [boxes[i][1], boxes[i][2], boxes[i][3]].filter(Boolean), B = [boxes[j][1], boxes[j][2], boxes[j][3]].filter(Boolean);
            if (A.some((a) => B.some((b) => hit(a, b)))) bad.push(boxes[i][0] + '/' + boxes[j][0]);
          }
          return { stars: els.length, overlaps: bad, band: IzApp.BAND.y1 };
        }""")
        page.evaluate("document.querySelector('#home').scrollTop = 0")
        page.locator("#screen").screenshot(path=str(SHOTS / "stress_21_stars.png"))
        page.evaluate("document.querySelector('#home').scrollTop = 400")
        page.wait_for_timeout(300)
        page.locator("#screen").screenshot(path=str(SHOTS / "stress_21_stars_lower.png"))
        report["stress"] = stress
    br.close()

out = ROOT / "local" / "designer" / ("verify011.json" if not only else "verify011_partial.json")
out.write_text(json.dumps(report, ensure_ascii=False, indent=1), encoding="utf-8")
fails = {k: v["fail"] for k, v in report["screens"].items() if "fail" in v}
print("screens:", len(report["screens"]), "shots:", sum(1 for v in report["screens"].values() if "shot" in v))
print("fails:", fails)
print("errors:", report["errors"][:10], "requests:", report["requests"][:5])
for k, v in report["screens"].items():
    if v.get("out") or v.get("small"):
        print(" ", k, "out:", v.get("out"), "small:", v.get("small"))
print("stress:", report.get("stress"))
print("back_home not true:", {k: v.get("back_home") for k, v in report["screens"].items() if v.get("back_home") is not True})
print("desk not same:", {k: (v.get("run"), v.get("sig"), v.get("want")) for k, v in report.get("desk", {}).items() if not v.get("same")})
print("empty:", report.get("empty"))
print("expect not true:", {k: v.get("expect") for k, v in report["screens"].items() if "expect" in v and not v["expect"]}, "desk:", {k: v.get("expect") for k, v in report.get("desk", {}).items() if "expect" in v and not v["expect"]})
print("overlap:", [(o["first"], o["second"], o["same"]) for o in report.get("overlap", [])])
print("star_line (< 40):", report.get("star_line"))
print("back sound played:", sum(1 for v in report["screens"].values() if v.get("played_after_back") == "back"))

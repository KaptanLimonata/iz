"""Sound in real, headed Chrome (autoplay rules apply there, unlike headless). Five fresh pages, idle:
a click on a desk button (the first touch of the page) plays a path; the start sound's onset is the time
from Iz.play("start") to the element's currentTime > 0, and 2 s later the element must still be playing
(the first-touch warm-up must not stop a sound that a real play took). Then #run=<id> straight from the
address bar: no user activation, so silence until a first touch is expected."""
import json, pathlib, statistics
from playwright.sync_api import sync_playwright

URL = (pathlib.Path(__file__).resolve().parent.parent / "constellation" / "index.html").as_uri()
HOOK = r"""window.__t = {}; (function () { const o = Iz.play; Iz.play = function (n) { const r = o(n); if (n === 'start') { const a = Iz.lastAudio, t0 = performance.now();
  window.__t.el = a; const poll = () => { if (a.currentTime > 0) window.__t.onset = performance.now() - t0; else if (performance.now() - t0 < 5000) setTimeout(poll, 15); }; poll(); } return r; }; })()"""
out = {"onset_ms": [], "still_playing_2s": []}
with sync_playwright() as p:
    br = p.chromium.launch(channel="chrome", headless=False)
    for i in range(5):
        pg = br.new_page(viewport={"width": 1280, "height": 960})
        pg.goto(URL); pg.wait_for_timeout(900)
        pg.evaluate(HOOK)
        pg.locator('.desk [data-run="session_running"]').click()
        for _ in range(80):
            if pg.evaluate("window.__t.onset !== undefined"):
                break
            pg.wait_for_timeout(50)
        out["onset_ms"].append(round(pg.evaluate("window.__t.onset ?? -1")))
        pg.wait_for_timeout(2000)
        out["still_playing_2s"].append(pg.evaluate("window.__t.el ? !window.__t.el.paused && window.__t.el.currentTime > 1.5 : false"))
        pg.close()
    pg2 = br.new_page(viewport={"width": 1280, "height": 960})
    pg2.goto(URL + "#run=session_running"); pg2.wait_for_timeout(3500)
    out["address_bar_run"] = pg2.evaluate("[window.__run, Iz.lastAudio ? Iz.lastAudio.src.split('/').pop() : null, Iz.lastAudio ? Iz.lastAudio.currentTime : null]")
    br.close()
out["onset_median_ms"] = statistics.median(out["onset_ms"])
print(json.dumps(out))

"""Prototype parser for the user's sleep.txt format.
Goal: validate the session-pairing algorithm on real data and report anomalies.
Format per day block:
    <d> <Month> <yyyy>
    Kalkma: HH.MM | (önceki gün: HH.MM) | (önceki gün HH.MM)
    Yatma:  HH.MM | (ertesi gün: HH.MM)
Tolerates typos in month names and stray parentheses.
"""
import re, sys, unicodedata
from datetime import date, datetime, timedelta
from collections import Counter

MONTHS = ["ocak","subat","mart","nisan","mayis","haziran","temmuz","agustos","eylul","ekim","kasim","aralik"]

def fold(s):
    s = s.replace("ı","i").replace("İ","i").replace("ş","s").replace("ğ","g").replace("ü","u").replace("ö","o").replace("ç","c").replace("û","u").replace("â","a")
    s = unicodedata.normalize("NFKD", s)
    return "".join(c for c in s if not unicodedata.combining(c)).lower()

def month_index(word):
    w = fold(word)
    if w in MONTHS: return MONTHS.index(w)+1
    # fuzzy: same letters multiset & same first letter (handles "Ağsutos")
    for i,m in enumerate(MONTHS):
        if sorted(m)==sorted(w) and m[0]==w[0]: return i+1
    def lev(a,b):
        prev=list(range(len(b)+1))
        for i,ca in enumerate(a,1):
            cur=[i]
            for j,cb in enumerate(b,1):
                cur.append(min(prev[j]+1,cur[j-1]+1,prev[j-1]+(ca!=cb)))
            prev=cur
        return prev[-1]
    best=min(range(12), key=lambda i: lev(MONTHS[i],w))
    if lev(MONTHS[best],w)<=2: return best+1
    return None

DATE_RE = re.compile(r"^\s*(\d{1,2})\s+(\S+)\s+(\d{4})\s*$")
TIME_RE = re.compile(r"(\d{1,2})[.: ](\d{2})(?!\d)")

def parse(text):
    days = []   # (date, wake_dt|None, bed_dt|None, raw)
    cur = None
    problems = []
    for ln, raw in enumerate(text.splitlines(), 1):
        line = raw.strip()
        if not line: continue
        m = DATE_RE.match(line)
        if m:
            mi = month_index(m.group(2))
            if mi is None:
                problems.append((ln, f"ay tanınmadı: {line}")); cur=None; continue
            try:
                cur = {"date": date(int(m.group(3)), mi, int(m.group(1))), "wake": None, "bed": None, "ln": ln}
            except ValueError:
                problems.append((ln, f"geçersiz tarih: {line}")); cur=None; continue
            days.append(cur); continue
        if cur is None:
            problems.append((ln, f"tarihsiz satır: {line}")); continue
        f = fold(line)
        tm = TIME_RE.search(line)
        if tm is None:
            problems.append((ln, f"saat yok: {line}")); continue
        hh, mm = int(tm.group(1)), int(tm.group(2))
        if not (0<=hh<=23 and 0<=mm<=59):
            problems.append((ln, f"geçersiz saat: {line}")); continue
        off = 0
        if "ertesi" in f: off += 1
        if "sonraki" in f: off += 1
        if "onceki" in f: off -= 1
        if "onceki" in f and f.count("onceki")>1: off -= 1
        d = cur["date"] + timedelta(days=off)
        dt = datetime.combine(d, datetime.min.time()).replace(hour=hh, minute=mm)
        if f.startswith("k"):
            cur["wake"] = dt; cur["wake_off"] = off
        elif f.startswith("y"):
            cur["bed"] = dt; cur["bed_off"] = off
        else:
            problems.append((ln, f"tanınmayan satır: {line}"))
    # infer missing "ertesi gün" when bed earlier than wake on same day
    repairs=[]
    for d in days:
        if d["wake"] and d["bed"] and d["bed"] <= d["wake"]:
            n=0
            while d["bed"] <= d["wake"]:
                d["bed"] += timedelta(days=1); d["bed_off"]=d.get("bed_off",0)+1; n+=1
            repairs.append((d["date"], f"yatış {n} gün ileri alındı (kalkıştan sonra olmalı)"))
    # repair spurious "ertesi gün": bed annotated +1 but next block's wake lies before it and after the un-annotated bed
    for i in range(len(days)-1):
        d, n = days[i], days[i+1]
        if d["bed"] and d.get("bed_off",0)==1 and n["wake"] and n["wake"] < d["bed"]:
            cand = d["bed"] - timedelta(days=1)
            if (d["wake"] is None or cand > d["wake"]) and cand < n["wake"]:
                d["bed"] = cand; d["bed_off"]=0; repairs.append((d["date"], "yatıştaki fazladan 'ertesi gün' kaldırıldı"))
    return days, problems, repairs

def build_sessions(days):
    events = {}  # dt -> kind
    conflicts = []
    for d in days:
        for kind in ("wake","bed"):
            dt = d[kind]
            if dt is None: continue
            if dt in events and events[dt]!=kind: conflicts.append((dt, events[dt], kind))
            events[dt]=kind
    seq = sorted(events.items())
    sessions=[]; anomalies=[]
    open_bed=None
    for dt,kind in seq:
        if kind=="bed":
            if open_bed is not None: anomalies.append(("iki yatış üst üste", open_bed, dt))
            open_bed=dt
        else:
            if open_bed is None: anomalies.append(("yatışsız kalkış", dt, None))
            else:
                sessions.append((open_bed, dt)); open_bed=None
    return sessions, anomalies, conflicts, open_bed

if __name__=="__main__":
    text=open(sys.argv[1],encoding="utf-8").read()
    days, problems, repairs = parse(text)
    sessions, anomalies, conflicts, open_bed = build_sessions(days)
    print("onarımlar:", repairs)
    print(f"gün bloğu: {len(days)}  ilk: {days[0]['date']}  son: {days[-1]['date']}")
    print(f"ayrıştırma sorunları: {len(problems)}")
    for p in problems: print("  satır", p[0], ":", p[1])
    print(f"oturum: {len(sessions)}  anomali: {len(anomalies)}  çakışma: {len(conflicts)}  açık yatış: {open_bed}")
    for a in anomalies: print("  ", a)
    for c in conflicts: print("  çakışma", c)
    durs=[(w-b).total_seconds()/3600 for b,w in sessions]
    print(f"süre ort: {sum(durs)/len(durs):.2f} sa  min: {min(durs):.2f}  max: {max(durs):.2f}")
    long=[(b,w,(w-b).total_seconds()/3600) for b,w in sessions if (w-b).total_seconds()/3600>16]
    print(f"16 saatten uzun oturum: {len(long)}")
    for b,w,h in long[:20]: print(f"   {b} -> {w}  {h:.1f} sa")
    # last 14 sessions
    print("son 14 oturum (yatış -> kalkış, süre):")
    for b,w in sessions[-14:]:
        print(f"   {b:%d %b %H:%M} -> {w:%d %b %H:%M}  {(w-b).total_seconds()/3600:.2f} sa")
    # averages last 30 sessions
    last=sessions[-30:]
    import statistics
    def circ_mean_minutes(times):
        import math
        xs=[math.cos(2*math.pi*t/1440) for t in times]; ys=[math.sin(2*math.pi*t/1440) for t in times]
        ang=math.atan2(sum(ys)/len(ys), sum(xs)/len(xs))
        m=(ang/(2*math.pi))*1440
        return m%1440
    bed_m=circ_mean_minutes([b.hour*60+b.minute for b,w in last]); wake_m=circ_mean_minutes([w.hour*60+w.minute for b,w in last])
    print(f"son 30: ort süre {statistics.mean([(w-b).total_seconds()/3600 for b,w in last]):.2f} sa, ort yatış {int(bed_m)//60:02d}:{int(bed_m)%60:02d}, ort kalkış {int(wake_m)//60:02d}:{int(wake_m)%60:02d}")
    last7=sessions[-7:]
    print(f"son 7: ort süre {statistics.mean([(w-b).total_seconds()/3600 for b,w in last7]):.2f} sa")
    # monthly averages
    bym=Counter(); cnt=Counter()
    for b,w in sessions:
        k=(w.year,w.month); bym[k]+=(w-b).total_seconds()/3600; cnt[k]+=1
    for k in sorted(bym): print(f"   {k[0]}-{k[1]:02d}: {bym[k]/cnt[k]:.2f} sa ({cnt[k]} oturum)")

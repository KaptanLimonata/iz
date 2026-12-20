"""Prototype parser for location.txt: blocks of '<date>' or '<date> - <date>' or '<date> -' (open) followed by place lines."""
import re, sys
from datetime import date, timedelta
from collections import Counter, OrderedDict
sys.path.insert(0, "tools")
from sleep_parse import month_index, DATE_RE

RANGE_RE = re.compile(r"^\s*(\d{1,2})\s+(\S+)\s+(\d{4})\s*-\s*(?:(\d{1,2})\s+(\S+)\s+(\d{4}))?\s*$")

def pdate(d,m,y):
    mi=month_index(m); return date(int(y),mi,int(d)) if mi else None

def parse(text, today):
    blocks=[]; cur=None; problems=[]
    for ln,raw in enumerate(text.splitlines(),1):
        line=raw.strip()
        if not line: continue
        m=RANGE_RE.match(line) or DATE_RE.match(line)
        if m:
            g=m.groups()
            start=pdate(g[0],g[1],g[2])
            end = pdate(g[3],g[4],g[5]) if len(g)>3 and g[3] else (today if len(g)>3 else start)
            if start is None or end is None: problems.append((ln,line)); cur=None; continue
            cur={"start":start,"end":end,"places":[],"ln":ln}; blocks.append(cur); continue
        if cur is None: problems.append((ln,line)); continue
        cur["places"].append(line)
    return blocks, problems

def expand(blocks):
    """day -> ordered places; explicit entries from blocks; overlapping days merge routes."""
    days=OrderedDict()
    for b in blocks:
        d=b["start"]
        while d<=b["end"]:
            if d in days:
                # merge: keep order, avoid duplicate consecutive
                for p in b["places"]:
                    if not days[d] or days[d][-1]!=p: days[d].append(p)
            else: days[d]=list(b["places"])
            d+=timedelta(days=1)
    return days

if __name__=="__main__":
    today=date(2026,9,11)
    text=open(sys.argv[1],encoding="utf-8").read()
    blocks,problems=parse(text,today)
    print("blok:",len(blocks),"sorun:",problems)
    days=expand(blocks)
    first=min(days); last=max(days)
    print("gün aralığı:",first,"->",last,"kayıtlı gün:",len(days))
    # carry-forward for gaps
    d=first; lastplace=None; per_city=Counter(); travel=0; missing=[]
    while d<=today:
        if d in days:
            pl=days[d]
            if len(pl)>1: travel+=1
            for p in pl: per_city[p]+=1
            lastplace=pl[-1]
        else:
            missing.append(d); per_city[lastplace]+=1
        d+=timedelta(days=1)
    print("boşluk (carry-forward) gün:",len(missing), missing[:5])
    print("yolculuk günü:",travel)
    for c,n in per_city.most_common(): print(f"  {c}: {n} gün")
    # current stay
    d=today; cur=days.get(today,[lastplace])[-1]
    start=today
    while start-timedelta(days=1)>=first:
        prev=start-timedelta(days=1)
        pl=days.get(prev)
        if pl is None: start=prev; continue
        if pl[-1]==cur: start=prev
        else: break
    print("şu an:",cur,"başlangıç:",start,"gün:",(today-start).days+1)
    # stays (segments)
    segs=[]; d=first; curp=None; segstart=None
    while d<=today:
        pl=days.get(d); p=pl[-1] if pl else curp
        if p!=curp:
            if curp: segs.append((curp,segstart,d-timedelta(days=1)))
            curp=p; segstart=d
        d+=timedelta(days=1)
    segs.append((curp,segstart,today))
    print("konaklama sayısı:",len(segs))
    for s in segs: print(f"  {s[0]:16s} {s[1]} -> {s[2]}  ({(s[2]-s[1]).days+1} gün)")

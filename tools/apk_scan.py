# The release check of a release APK; run from the project root:
#   python tools/apk_scan.py dist/iz-vX.Y.apk [--src DIR] [--deps FILE] [--emulator SERIAL] [--places FILE]
# Part 0 is the personal-data scan (dated lines, and with --places the place names of a location diary in the
# tools/location_parse.py format: every line without a digit is a place name). Parts 1-6 are the six criteria of
# architecture/claude-bridge.md section 7, "Sürüm denetimi" (v0.5 on):
#   1. the APK's permissions equal tools/apk_expect/permissions.txt
#   2. the manifest names a networkSecurityConfig; it permits no cleartext and trusts no user authority
#   3. network classes appear in --src (default android/app/src/main) only in the sync client's file
#   4. the release runtime dependencies equal tools/apk_expect/dependencies.txt (--deps: a saved
#      `gradlew :app:dependencies --configuration releaseRuntimeClasspath` output; else gradle is run)
#   5. no tailnet name, no emulator host address, no 100.x.y.z address, and http:// only to tools/apk_expect/http_hosts.txt
#   6. with --emulator: the dynamic measurement (scripted by --emulator; else reported as not run)
# Exit code 0 only when part 0 finds nothing and every criterion that ran passed.
import os, re, struct, subprocess, sys, zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
EXPECT = os.path.join(ROOT, "tools", "apk_expect")
SYNC_CLIENT = "kotlin/io/github/kaptanlimonata/iz/sync/SyncClient.kt"   # the one place a connection opens (section 7, "İz'de")

args = sys.argv[1:]
def option(name):
    if name in args:
        i = args.index(name); v = args[i + 1]; del args[i:i + 2]; return v
    return None
src_dir = option("--src") or os.path.join(ROOT, "android", "app", "src", "main")
deps_file = option("--deps")
emulator = option("--emulator")
places_file = option("--places")
apk = args[0]

z = zipfile.ZipFile(apk)
names = z.namelist()
blob = {n: z.read(n) for n in names}
failed = []

# ------------------------------------------------------------------ 0. personal data (diary place names, dated lines)
print("== 0. personal data")
places = set()
if places_file:
    for line in open(places_file, encoding="utf-8"):
        s = line.strip()
        if s and not re.search(r"\d", s):
            places.add(s)
else:
    print("no --places file: place names not scanned")
print("entries:", len(names))
print("non-code files of interest:", [n for n in names if n.endswith((".txt", ".json", ".csv")) or n.startswith("assets/")])
needles = sorted(places) + ["1 Ocak 2026", "Ocak 2026", "sleep.txt", "location.txt"]
hits = {k: [n for n, b in blob.items() if k.encode("utf-8") in b] for k in needles}
print("places in diary:", len(places))

# assets/districts.bin is public reference data (, lead decision): Türkiye's 81 provinces and 973 districts from
# COD-AB (HDX, CC BY-IGO), written only by tools/districts. A needle found there is reported apart and not counted as a
# finding only when every occurrence lies inside a province or district name field of the file; anywhere else in it,
# and in every other file, it is a finding.
DISTRICTS = "assets/districts.bin"
def name_spans(b):
    """Byte ranges of the province and district name fields (format: tools/districts/src/lib.rs)."""
    if b[:4] != b"IZDB": return None
    pos = 6
    def s():
        nonlocal pos
        n = struct.unpack_from("<H", b, pos)[0]; start = pos + 2; pos = start + n; return (start, pos)
    s(); s(); s(); pos += 4
    count = struct.unpack_from("<H", b, pos)[0]; pos += 2
    spans = []
    for _ in range(count):
        spans += [s() for _ in range(4)]
        pos += 16
        polys = struct.unpack_from("<H", b, pos)[0]; pos += 2
        for _ in range(polys):
            rings = struct.unpack_from("<H", b, pos)[0]; pos += 2
            for _ in range(rings):
                n = struct.unpack_from("<I", b, pos)[0]; pos += 4
                for _ in range(2 * n):
                    while b[pos] & 0x80: pos += 1
                    pos += 1
    return spans if pos == len(b) else None
def only_in_names(b, needle, spans):
    i = b.find(needle)
    while i >= 0:
        if not any(a <= i and i + len(needle) <= e for a, e in spans): return False
        i = b.find(needle, i + 1)
    return True
spans = name_spans(blob[DISTRICTS]) if DISTRICTS in blob else None

# assets/foods.json is the public food catalog (tracking.md section 1, "Yemek"): a needle there is
# reference data only when every occurrence lies inside a string literal that is a food's own name or one of its
# aliases ("Ankara simidi"); in any other field, key or file it is a finding.
FOODS = "assets/foods.json"
def food_spans(b):
    """Byte ranges of the string literals in foods.json that are a food's name or alias (keys excluded)."""
    import json
    try: data = json.loads(b.decode("utf-8"))
    except (UnicodeDecodeError, ValueError): return None
    names = set()
    for f in data.get("foods", []) if isinstance(data, dict) else []:
        if isinstance(f.get("name"), str): names.add(f["name"])
        names.update(a for a in f.get("aliases", []) if isinstance(a, str))
    out, i = [], 0
    for m in re.finditer(rb'"((?:[^"\\]|\\.)*)"(\s*:)?', b):
        if m.group(2): continue                      # a key, not a value
        try: text = json.loads(b'"' + m.group(1) + b'"')
        except ValueError: continue
        if text in names: out.append((m.start(1), m.end(1)))
    return out
fspans = food_spans(blob[FOODS]) if FOODS in blob else None
reference, findings = {}, {}
for k, files in hits.items():
    for f in files:
        if f == DISTRICTS and spans is not None and only_in_names(blob[f], k.encode("utf-8"), spans):
            reference.setdefault(k, []).append(f)
        elif f == FOODS and fspans is not None and only_in_names(blob[f], k.encode("utf-8"), fspans):
            reference.setdefault(k, []).append(f)
        else:
            findings.setdefault(k, []).append(f)
if DISTRICTS in blob:
    print("districts.bin parsed:", spans is not None, "(name fields: %d)" % (len(spans) if spans else 0))
if FOODS in blob:
    print("foods.json parsed:", fspans is not None, "(food name and alias literals: %d)" % (len(fspans) if fspans else 0))
# counts only: the needles are the diary's place names
per_file = {}
for files in reference.values():
    for f in files: per_file[f] = per_file.get(f, 0) + 1
print("public reference data (COD-AB names in %s, food names in %s; not findings): %d needle(s) %s" % (DISTRICTS, FOODS, len(reference), per_file))
print("needles found in apk:", findings or "none")
if findings: failed.append(0)

# ------------------------------------------------------------------ aapt2 (the SDK's newest build-tools)
def aapt2():
    sdk = os.environ.get("ANDROID_HOME") or os.path.join(os.environ.get("LOCALAPPDATA", ""), "Android", "Sdk")
    tools = os.path.join(sdk, "build-tools")
    versions = sorted(os.listdir(tools), key=lambda v: [int(p) if p.isdigit() else 0 for p in re.split(r"[.-]", v)])
    exe = os.path.join(tools, versions[-1], "aapt2.exe" if os.name == "nt" else "aapt2")
    return exe
AAPT2 = aapt2()
def dump(*a):
    return subprocess.run([AAPT2, "dump", *a, apk], capture_output=True, text=True, encoding="utf-8", check=True).stdout

def report(n, ok, lines):
    print("== %d. %s" % (n, "PASS" if ok else "FAIL"))
    for l in lines: print("   " + l)
    if not ok: failed.append(n)

def expected(name):
    """The lines of a list in tools/apk_expect/, each without its trailing "# reason"."""
    with open(os.path.join(EXPECT, name), encoding="utf-8") as f:
        return {l.split("#", 1)[0].strip() for l in f if l.split("#", 1)[0].strip()}

# ------------------------------------------------------------------ 1. permissions
perms = set(re.findall(r"uses-permission(?:-sdk-23)?: name='([^']+)'", dump("permissions")))
want = expected("permissions.txt")
report(1, perms == want, ["permissions: %d, expected: %d" % (len(perms), len(want))]
       + ["missing: " + p for p in sorted(want - perms)] + ["not in the list: " + p for p in sorted(perms - want)])

# ------------------------------------------------------------------ 2. network security config
manifest = dump("xmltree", "--file", "AndroidManifest.xml")
m = re.search(r"networkSecurityConfig\(0x[0-9a-f]+\)=@(0x[0-9a-f]+)", manifest)
lines, ok = [], m is not None
if not m:
    lines.append("the application names no networkSecurityConfig")
else:
    rid = m.group(1)
    res = dump("resources")
    # "resource 0x7f150000 xml/network_security_config" then "() (file) res/xx.xml type=XML"
    block = re.search(r"resource %s (\S+)\s*\n\s*\(\) \(file\) (\S+)" % rid, res)
    if not block:
        ok = False; lines.append("resource %s not found" % rid)
    else:
        cfg = dump("xmltree", "--file", block.group(2))
        lines.append("%s in %s" % (block.group(1), block.group(2)))
        clear = re.findall(r"cleartextTrafficPermitted(?:\(0x[0-9a-f]+\))?=(\S+)", cfg)
        user = re.search(r'src(?:\(0x[0-9a-f]+\))?="?user', cfg) is not None
        lines.append("cleartextTrafficPermitted: %s; user authority: %s" % (clear or "unset", user))
        # aapt2 prints a true boolean as 0xffffffff and false as 0x0 (also "true"/"false" in some versions)
        if any(v.lower().strip('"') in ("0xffffffff", "true") for v in clear) or not clear or user: ok = False
report(2, ok, lines)

# ------------------------------------------------------------------ 3. one connection place in the source
TOKENS = ["java.net.", "javax.net.", "HttpURLConnection", "URLConnection", "Socket", "okhttp", "ktor", "WebView", "DownloadManager"]
where = {}
for dirpath, _, files in os.walk(src_dir):
    for f in files:
        p = os.path.join(dirpath, f)
        try: text = open(p, encoding="utf-8").read()
        except (UnicodeDecodeError, OSError): continue
        rel = os.path.relpath(p, src_dir).replace("\\", "/")
        for t in TOKENS:
            if t in text: where.setdefault(rel, set()).add(t)
outside = {f: sorted(t) for f, t in where.items() if f != SYNC_CLIENT}
report(3, not outside, ["%s: %s" % (f, ", ".join(sorted(t))) for f, t in sorted(where.items())] or ["no file names a network class"])

# ------------------------------------------------------------------ 4. release runtime dependencies
if deps_file:
    tree = open(deps_file, encoding="utf-8", errors="replace").read()
else:
    android = os.path.join(ROOT, "android")
    gradlew = os.path.join(android, "gradlew.bat" if os.name == "nt" else "gradlew")
    tree = subprocess.run([gradlew, "-q", ":app:dependencies", "--configuration", "releaseRuntimeClasspath"], cwd=android,
                          capture_output=True, text=True, encoding="utf-8", errors="replace", shell=os.name == "nt").stdout
deps = set()
for line in tree.splitlines():
    mm = re.search(r"[+\\]--- ([\w.\-]+:[\w.\-]+)(?::([\w.\-]+))?(?: -> ([\w.\-]+))?", line)
    if mm and "project " not in line:
        deps.add("%s:%s" % (mm.group(1), mm.group(3) or mm.group(2) or ""))
want = expected("dependencies.txt")
report(4, bool(deps) and deps == want, ["dependencies: %d, expected: %d" % (len(deps), len(want))]
       + ["not in the list: " + d for d in sorted(deps - want)] + ["missing: " + d for d in sorted(want - deps)])

# ------------------------------------------------------------------ 5. names and addresses in the APK
TAILNET = "." + "ts" + ".net"          # split so this file does not hold the name it looks for
EMULATOR_HOST = "10.0.2." + "2"
lines, ok = [], True
def both(s):
    return [s.encode("utf-8"), s.encode("utf-16-le")]
for needle in (TAILNET, EMULATOR_HOST):
    files = sorted(n for n, b in blob.items() if any(x in b for x in both(needle)))
    lines.append("%s: %s" % (needle, files or "none"))
    if files: ok = False
# tailnet addresses are 100.x.y.z (section 7); any dotted address starting 100. counts
cgnat = re.compile(rb"(?<![0-9.])100\.\d{1,3}\.\d{1,3}\.\d{1,3}(?![0-9])")
tailnet_ip = sorted({n for n, b in blob.items() if cgnat.search(b) or cgnat.search(b.replace(b"\x00", b""))})
lines.append("100.x.y.z addresses: %s" % (tailnet_ip or "none"))
if tailnet_ip: ok = False
hosts = {}
for n, b in blob.items():
    for raw in (b, b.replace(b"\x00", b"")):
        for h in re.findall(rb"http://([A-Za-z0-9.\-]+)", raw):
            hosts.setdefault(h.decode("ascii", "replace"), set()).add(n)
allowed = expected("http_hosts.txt")
for h in sorted(hosts):
    lines.append("http:// %s: %d file(s)%s" % (h, len(hosts[h]), "" if h in allowed else "  <- not allowed"))
    if h not in allowed: ok = False
report(5, ok, lines)

# ------------------------------------------------------------------ 6. the dynamic measurement on the emulator
def dynamic(serial):
    """Installs the APK on the emulator and measures İz's traffic while a monkey walks the app (150 random events, not
    every screen): unpaired, then paired to a synthetic tailnet name the emulator cannot resolve. The judge is the
    system's per-uid traffic counter (`dumpsys netstats --poll`, then `detail`): unpaired its bytes must not move;
    paired they must move and every byte must carry the system DNS tag (0xffffff82): the name's lookup is İz's one
    network act. İz's own `pair` read must say the name did not resolve. Reported, not judged: sockets seen in
    /proc/net (DNS sockets live milliseconds) and the emulator's capture (on API 35 it held no packets).
    İz is unpaired again after."""
    import secrets, time, base64
    sdk = os.environ.get("ANDROID_HOME") or os.path.join(os.environ.get("LOCALAPPDATA", ""), "Android", "Sdk")
    adb = os.path.join(sdk, "platform-tools", "adb.exe" if os.name == "nt" else "adb")
    def run(*a, stdin=None):
        return subprocess.run([adb, "-s", serial, *a], input=stdin, capture_output=True, text=True, encoding="utf-8", errors="replace").stdout
    pkg = re.search(r"package: name='([^']+)'", dump("badging")).group(1)
    lines, ok = [], True
    out = run("install", "-r", apk)
    lines.append("install: " + (out.strip().splitlines() or ["?"])[-1])
    uid = re.search(r"package:%s uid:(\d+)" % re.escape(pkg), run("shell", "pm", "list", "packages", "-U", pkg))
    if not uid: return False, lines + ["no uid for " + pkg]
    uid = uid.group(1)
    def traffic():
        """(all bytes, DNS-tagged bytes) the system counted for İz's uid so far."""
        run("shell", "dumpsys", "netstats", "--poll")
        total = dns = 0; tag = None
        for row in run("shell", "dumpsys", "netstats", "detail").splitlines():
            m = re.search(r"\buid=(-?\d+) set=\S+ tag=(0x[0-9a-f]+)", row)
            if m: tag = m.group(2) if m.group(1) == uid else None; continue
            if row.strip().startswith(("ident=", "mStatsFactory", "Dev stats", "Xt stats", "Uid stats", "UidTag stats")): tag = None
            b = re.search(r"\brb=(\d+) rp=\d+ tb=(\d+)", row)
            if b and tag is not None:
                n = int(b.group(1)) + int(b.group(2))
                if tag == "0x0": total += n
                elif tag == "0xffffff82": dns += n
        return total, dns
    def sockets(seconds, events, first=None):
        """İz's sockets seen while a monkey walks the app; [first] runs once the watch has begun (DNS sockets live a moment)."""
        seen = set()
        import threading
        stop = threading.Event()
        def watch():
            while not stop.is_set():
                for f in ("tcp", "tcp6", "udp", "udp6"):
                    for row in run("shell", "cat", "/proc/net/" + f).splitlines()[1:]:
                        col = row.split()
                        if len(col) > 7 and col[7] == uid: seen.add("%s %s -> %s" % (f, col[1], col[2]))
                time.sleep(0.2)
        w = threading.Thread(target=watch); w.start()
        time.sleep(1)
        if first: first()
        run("shell", "monkey", "-p", pkg, "-c", "android.intent.category.LAUNCHER", "1")
        mk = subprocess.Popen([adb, "-s", serial, "shell", "monkey", "-p", pkg, "--pct-syskeys", "0", "--throttle", "250", str(events)],
                              stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        time.sleep(seconds)
        mk.wait()
        stop.set(); w.join()
        return seen
    import tempfile
    pcap = os.path.join(tempfile.gettempdir(), "iz_apk_scan_capture.pcap")
    if os.path.exists(pcap): os.remove(pcap)
    run("emu", "network", "capture", "start", pcap)
    run("shell", "am", "force-stop", pkg)
    unpair = '{"unpair":true}'
    run("shell", "content", "write", "--uri", "content://%s.bridge/pair" % pkg, stdin=unpair)
    t0 = traffic()
    before = sockets(45, 150)
    t1 = traffic()
    lines.append("unpaired, 150 monkey events: bytes counted for uid %s %+d (DNS %+d); sockets seen %d %s" % (uid, t1[0] - t0[0], t1[1] - t0[1], len(before), sorted(before) or ""))
    if t1[0] != t0[0] or before: ok = False
    name = "iz-scan-%s.tailnet-test" % secrets.token_hex(3) + TAILNET
    key = base64.urlsafe_b64encode(secrets.token_bytes(32)).decode().rstrip("=")
    pair = lambda: run("shell", "content", "write", "--uri", "content://%s.bridge/pair" % pkg, stdin='{"host":"%s","port":8443,"key":"%s"}' % (name, key))
    after = sockets(75, 150, first=pair)   # the trial round at once, then the in-front round every 60 s
    t2 = traffic()
    state = run("shell", "content", "read", "--uri", "content://%s.bridge/pair" % pkg)
    resolved_not = ("resolve host" in state and name in state)
    run("shell", "content", "write", "--uri", "content://%s.bridge/pair" % pkg, stdin=unpair)
    time.sleep(2)
    run("emu", "network", "capture", "stop")
    data = open(pcap, "rb").read() if os.path.exists(pcap) else b""
    qname = b"".join(bytes([len(l)]) + l.encode() for l in name.split("."))
    queries = data.count(qname)
    dns = {x for x in after if x.endswith(":0035")}
    other = after - dns
    moved, moved_dns = t2[0] - t1[0], t2[1] - t1[1]
    lines.append("paired to a synthetic name: bytes counted %+d, of them DNS-tagged %+d" % (moved, moved_dns))
    if moved <= 0 or moved != moved_dns: ok = False
    lines.append("sockets seen: %d DNS (port 53), %d other %s" % (len(dns), len(other), sorted(other) or ""))
    lines.append("DNS packets naming it in the emulator's capture: %d (capture %d bytes; reported, not judged)" % (queries, len(data)))
    lines.append("the app's pair read after the rounds: the name did not resolve: %s" % resolved_not)
    if other or not resolved_not: ok = False
    return ok, lines

if emulator:
    ok6, lines6 = dynamic(emulator)
    report(6, ok6, lines6)
else:
    print("== 6. not run (give --emulator SERIAL)")

print("RESULT:", "PASS" if not failed else "FAIL %s" % failed)
sys.exit(1 if failed else 0)

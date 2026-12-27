"""Patches the APK directly: nothing is decompiled or recompiled."""
import struct, zipfile, zlib, hashlib
OLD, NEW = "com.motorola.launcher3", "com.motorola.launcherg"

def parse(b):
    n, styles, flags, start, _ = struct.unpack_from("<IIIII", b, 16)
    psize = struct.unpack_from("<I", b, 12)[0]
    utf8 = bool(flags & 256); S = []
    def ln(p, w):
        if w == 1:
            v = b[p]; return (((v & 127) << 8 | b[p+1]), p+2) if v & 128 else (v, p+1)
        v = struct.unpack_from("<H", b, p)[0]
        if v & 0x8000: return ((v & 0x7fff) << 16 | struct.unpack_from("<H", b, p+2)[0]), p+4
        return v, p+2
    for i in range(n):
        p = 8 + start + struct.unpack_from("<I", b, 36 + 4*i)[0]
        if utf8:
            _, p = ln(p, 1); size, p = ln(p, 1); S.append(b[p:p+size].decode("utf8", "surrogatepass"))
        else:
            size, p = ln(p, 2); S.append(b[p:p+2*size].decode("utf-16le", "surrogatepass"))
    assert styles == 0, "styled strings not supported"
    return S, utf8, flags, psize

def build(b, S, utf8, flags, psize):
    data, offs = bytearray(), []
    def ln8(v): return bytes([v]) if v < 128 else bytes([128 | v >> 8, v & 255])
    for s in S:
        offs.append(len(data))
        units = len(s.encode("utf-16le", "surrogatepass")) // 2
        if utf8:
            e = s.encode("utf8", "surrogatepass"); data += ln8(units) + ln8(len(e)) + e + b"\0"
        else:
            data += struct.pack("<H", units) + s.encode("utf-16le", "surrogatepass") + b"\0\0"
    data += b"\0" * (-len(data) % 4)
    start = 28 + 4*len(S)
    pool = struct.pack("<HHIIIIII", 1, 28, start + len(data), len(S), 0, flags & ~1, start, 0)
    pool += struct.pack("<%dI" % len(S), *offs) + data
    body = pool + b[8+psize:]
    return struct.pack("<HHI", 3, 8, 8 + len(body)) + body

def elements(b, S):
    o = 8
    while o < len(b):
        t, _, size = struct.unpack_from("<HHI", b, o)
        if t == 0x102:
            tag = S[struct.unpack_from("<I", b, o+20)[0]]
            attrs = {}
            for i in range(struct.unpack_from("<H", b, o+28)[0]):
                _, name, raw = struct.unpack_from("<III", b, o+36+20*i)
                if raw != 0xffffffff: attrs[S[name]] = raw
            yield tag, attrs
        o += size

def rename(s):
    return s.replace(OLD, NEW, 1) if OLD in s else NEW + "." + s


src = zipfile.ZipFile("moto.apk")
b = src.read("AndroidManifest.xml")
S, utf8, flags, psize = parse(b)
perms, auths, joined = {}, {}, {}
for tag, a in elements(b, S):
    if tag == "permission": perms[S[a["name"]]] = rename(S[a["name"]])
    if "authorities" in a:
        old = S[a["authorities"]]
        for x in old.split(";"): auths[x] = rename(x)
        joined[old] = ";".join(rename(x) for x in old.split(";"))

wanted = {n: n for n in [*perms, *auths, OLD] if n.startswith(OLD)}

def table(data):
    count, off = struct.unpack_from("<II", data, 0x38)
    pos, strs = [], []
    for i in range(count):
        p = struct.unpack_from("<I", data, off + 4*i)[0]
        while data[p] & 128: p += 1
        p += 1
        pos.append(p); strs.append(bytes(data[p:data.index(0, p)]))
    return pos, strs

dexes = {n: bytearray(src.read(n)) for n in src.namelist() if n.startswith("classes") and n.endswith(".dex")}
tables = {n: table(d) for n, d in dexes.items()}
used = {x for _, t in tables.values() for x in t}

def variants(old):
    for i in range(len(old) - 1, 3, -1):
        if old[i] == ".": continue
        for c in "abcdefghijklmnopqrstuvwxyz0123456789_":
            if c == old[i] or (old[i-1] == "." and not c.isalpha()): continue
            yield old[:i] + c + old[i+1:]

for old in sorted(wanted, key=len):
    spots = []
    for form in (old.encode(), b"content://" + old.encode()):
        for n, (pos, strs) in tables.items():
            if form in strs: spots.append((n, strs.index(form), form))
    def fits(new):
        for n, i, form in spots:
            strs = tables[n][1]
            val = form.replace(old.encode(), new.encode())
            if val in used or (i and not strs[i-1] < val) or (i+1 < len(strs) and not val < strs[i+1]): return False
        return new not in wanted.values()
    base = wanted.get(OLD, OLD)
    preferred = [base + old[len(OLD):]] if old != OLD and base != OLD else []
    new = next(v for v in [*preferred, *variants(old)] if v != old and fits(v))
    wanted[old] = new
    for n, i, form in spots:
        pos, strs = tables[n]
        val = form.replace(old.encode(), new.encode())
        dexes[n][pos[i]:pos[i] + len(form)] = val
        strs[i] = val; used.add(val)

LABEL = "Glass Moto"
# Methods that call system-only APIs: (class, method). Each becomes "return-void".
STUBS = [("Lcom/android/launcher3/compat/ApplicationInfoCompat;", "setEnableOnBackInvokedCallback")]

def uleb(d, o):
    r = s = 0
    while True:
        c = d[o]; o += 1; r |= (c & 127) << s; s += 7
        if c < 128: return r, o

def stub(d, strs, cls, name):
    tn, to, _, _, _, _, mn, mo, cn, co = struct.unpack_from("<10I", d, 0x40)
    typ = lambda i: strs[struct.unpack_from("<I", d, to + 4*i)[0]]
    hits = 0
    for i in range(cn):
        c, data = struct.unpack_from("<I", d, co + 32*i)[0], struct.unpack_from("<I", d, co + 32*i + 24)[0]
        if not data or typ(c) != cls.encode(): continue
        o, n = data, []
        for _ in range(4):
            v, o = uleb(d, o); n.append(v)
        for _ in range(2 * (n[0] + n[1])): _, o = uleb(d, o)
        for count in n[2:]:
            m = 0
            for _ in range(count):
                diff, o = uleb(d, o); m += diff
                _, o = uleb(d, o); code, o = uleb(d, o)
                _, proto, nm = struct.unpack_from("<HHI", d, mo + 8*m)
                if code and strs[nm] == name.encode():
                    ret = struct.unpack_from("<I", d, struct.unpack_from("<I", d, 0x4c)[0] + 12*proto + 4)[0]
                    assert typ(ret) == b"V", "only void methods can be stubbed"
                    size = struct.unpack_from("<I", d, code + 12)[0]
                    d[code+16 : code+16+2*size] = b"\x0e\x00" + b"\x00\x00" * (size - 1)
                    hits += 1
    return hits

found = {s: 0 for s in STUBS}
for n, d in dexes.items():
    for key in STUBS: found[key] += stub(d, tables[n][1], *key)
assert all(found.values()), found
print("stubbed:", found)

for n, d in dexes.items():
    if d != src.read(n):
        d[12:32] = hashlib.sha1(d[32:]).digest()
        struct.pack_into("<I", d, 8, zlib.adler32(d[12:]))

names = {**wanted}
for old, val in joined.items():
    names[old] = ";".join(wanted.get(x, rename(x)) for x in old.split(";"))
auths = {k: wanted.get(k, v) for k, v in auths.items()}
def relabel(m):
    T, u, fl, ps = parse(m)
    o, app, spots = 8, None, []
    while o < len(m):
        t, _, size = struct.unpack_from("<HHI", m, o)
        if t == 0x102 and T[struct.unpack_from("<I", m, o+20)[0]] in ("application", "activity", "activity-alias"):
            for i in range(struct.unpack_from("<H", m, o+28)[0]):
                p = o + 36 + 20*i
                if T[struct.unpack_from("<I", m, p+4)[0]] == "label":
                    val = struct.unpack_from("<I", m, p+16)[0]
                    if T[struct.unpack_from("<I", m, o+20)[0]] == "application": app = val
                    spots.append((p, val))
        o += size
    out = bytearray(m)
    for p, val in spots:
        if val == app:
            struct.pack_into("<I", out, p+8, len(T))
            struct.pack_into("<HBBI", out, p+12, 8, 0, 3, len(T))
    return build(bytes(out), T + [LABEL], u, fl, ps)

manifest = relabel(build(b, [names.get(x, x) for x in S], utf8, flags, psize))
print("new package:", names[OLD])
for k, v in wanted.items(): print(" ", k, "->", v)

with zipfile.ZipFile("unsigned.apk", "w") as out:
    for info in src.infolist():
        name = info.filename
        if name.startswith("META-INF/") and name.endswith((".SF", ".RSA", ".DSA", ".EC", "MANIFEST.MF")): continue
        data = src.read(name)
        if name == "AndroidManifest.xml": data = manifest
        elif name in dexes: data = bytes(dexes[name])
        elif name.startswith("res/") and data[:4] == b"\x03\x00\x08\x00":
            T, u, fl, ps = parse(data) if struct.unpack_from("<I", data, 20)[0] == 0 else ([], 0, 0, 0)
            R = [auths.get(s, s) for s in T]
            if R != T: data = build(data, R, u, fl, ps)
        out.writestr(info, data)
print("unsigned.apk ready")

"""Patches the binary manifest/xml directly, so resources are never recompiled."""
import struct, pathlib, re
OLD, NEW = "com.motorola.launcher3", "com.glassmoto.launcher"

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

root = pathlib.Path("work")
mf = root / "AndroidManifest.xml"
b = mf.read_bytes()
S, utf8, flags, psize = parse(b)
mapping = {}
auth_index = []
for tag, a in elements(b, S):
    if tag == "permission": mapping[S[a["name"]]] = rename(S[a["name"]])
    if "authorities" in a: auth_index.append(a["authorities"])
    if tag in ("application", "activity", "service", "receiver", "provider", "activity-alias"):
        for key in ("name", "targetActivity"):
            if key in a and (S[a[key]].startswith(".") or "." not in S[a[key]]):
                print("WARNING relative class name:", S[a[key]])
auths = {}
for i in auth_index:
    for x in S[i].split(";"): auths[x] = rename(x)
    mapping[S[i]] = ";".join(auths[x] for x in S[i].split(";"))
mapping.update(auths)
mapping[OLD] = NEW
mf.write_bytes(build(b, [mapping.get(s, s) for s in S], utf8, flags, psize))

# Same authorities in binary xml resources and in code
for f in root.glob("res/**/*.xml"):
    x = f.read_bytes()
    if x[:4] != b"\x03\x00\x08\x00": continue
    try: T, u, fl, ps = parse(x)
    except AssertionError: continue
    R = [auths.get(s, s) for s in T]
    if R != T: f.write_bytes(build(x, R, u, fl, ps))
for f in root.glob("smali*/**/*.smali"):
    s = f.read_text(errors="ignore"); t = s
    for a, n in auths.items():
        t = t.replace(f'"{a}"', f'"{n}"').replace(f"content://{a}", f"content://{n}")
    if t != s: f.write_text(t)
print("renamed:", len(mapping), "authorities:", auths)

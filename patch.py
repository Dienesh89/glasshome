import re, pathlib
OLD, NEW = "com.motorola.launcher3", "com.glassmoto.launcher"
root = pathlib.Path("work")
mf = root / "AndroidManifest.xml"
x = mf.read_text()

# Own permissions and provider authorities must differ from the installed Moto launcher
perms = re.findall(r'<permission\s[^>]*?android:name="([^"]+)"', x)
auths = [a for g in re.findall(r'android:authorities="([^"]+)"', x) for a in g.split(";") if not a.startswith("@")]
def rename(s):
    return s.replace(OLD, NEW, 1) if OLD in s else NEW + "." + s
for p in sorted(set(perms), key=len, reverse=True):
    x = x.replace(f'"{p}"', f'"{rename(p)}"')
amap = {a: rename(a) for a in set(auths)}
x = re.sub(r'android:authorities="([^"]+)"',
           lambda m: 'android:authorities="%s"' % ";".join(amap.get(a, a) for a in m[1].split(";")), x)
x = re.sub(r'\s(android:sharedUserId|android:sharedUserLabel|coreApp)="[^"]*"', "", x)
x = re.sub(r'(<uses-(?:native-)?library\s[^>]*?)android:required="true"', r'\1android:required="false"', x)
mf.write_text(x)

# Point code and xml at the new authorities
for f in list(root.glob("smali*/**/*.smali")) + list(root.glob("res/xml*/*.xml")):
    s = f.read_text(errors="ignore"); t = s
    for a, b in amap.items():
        t = t.replace(f'"{a}"', f'"{b}"').replace(f"content://{a}", f"content://{b}")
    if t != s: f.write_text(t)

y = root / "apktool.yml"
s = y.read_text()
s = re.sub(r"renameManifestPackage:.*", f"renameManifestPackage: {NEW}", s)
if "renameManifestPackage" not in s: s += f"\npackageInfo:\n  renameManifestPackage: {NEW}\n"
y.write_text(s)
print("permissions:", len(perms), "authorities:", amap)

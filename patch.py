import pathlib, re, sys

OLD, NEW, NAME = "com.motorola.launcher3", "com.glasshome.launcher", "Glass Home"
root = pathlib.Path(sys.argv[1])
manifest = root / "AndroidManifest.xml"
xml = manifest.read_text()

# Only authorities, permissions and the app id are renamed. Java class names stay.
names = {OLD}
for tag in re.findall(r"<(?:uses-)?permission\b[^>]*>", xml):
    names.update(n for n in re.findall(r'android:name="([^"]+)"', tag) if n.startswith(OLD + "."))
for value in re.findall(r'android:authorities="([^"]+)"', xml):
    names.update(n for n in value.split(";") if n.startswith(OLD))
new = lambda n: NEW + n[len(OLD):]

xml = xml.replace('package="%s"' % OLD, 'package="%s"' % NEW)
for attr in ("authorities", "permission", "readPermission", "writePermission"):
    xml = re.sub(r'android:%s="([^"]+)"' % attr,
                 lambda m: 'android:%s="%s"' % (attr, ";".join(new(p) if p in names else p for p in m[1].split(";"))), xml)
xml = re.sub(r"<(?:uses-)?permission\b[^>]*>",
             lambda m: re.sub(r'android:name="([^"]+)"', lambda a: 'android:name="%s"' % (new(a[1]) if a[1] in names else a[1]), m[0]), xml)

# App name: the application and every HOME activity.
def relabel(block):
    head, rest = block.split(">", 1)
    closing = head.endswith("/")
    head = head.rstrip("/")
    head = re.sub(r'\s+android:label="[^"]*"', "", head) + ' android:label="%s"' % NAME
    return head + ("/" if closing else "") + ">" + rest

xml = re.sub(r"<application\b[^>]*>", lambda m: relabel(m[0]), xml)
xml = re.sub(r"<(activity|activity-alias)\b[^>]*(?<!/)>.*?</\1>",
             lambda m: relabel(m[0]) if "android.intent.category.HOME" in m[0] else m[0], xml, flags=re.S)

add = ""
for cls, res, label in (("ClockWidget", "glass_clock", "Glass Clock"), ("DateWidget", "glass_date", "Glass Date"),
                        ("PanelWidget", "glass_panel", "Glass Panel")):
    add += f'''
        <receiver android:name="com.glasshome.widget.{cls}" android:label="{label}" android:exported="true">
            <intent-filter><action android:name="android.appwidget.action.APPWIDGET_UPDATE"/></intent-filter>
            <meta-data android:name="android.appwidget.provider" android:resource="@xml/{res}_info"/>
        </receiver>'''
add += '''
        <activity android:name="com.glasshome.widget.SettingsActivity" android:label="Glass Settings" android:exported="true"
            android:theme="@android:style/Theme.DeviceDefault">
            <intent-filter><action android:name="android.intent.action.MAIN"/><category android:name="android.intent.category.LAUNCHER"/></intent-filter>
        </activity>
'''
assert "</application>" in xml
manifest.write_text(xml.replace("</application>", add + "    </application>"))

# The same exact strings in code and resources, so nothing talks to the original Moto launcher.
count = 0
for f in root.glob("smali*/**/*.smali"):
    text = f.read_text()
    out = re.sub(r'(const-string(?:/jumbo)? [vp]\d+, |\.field [^\n]*String; = |value = )"([^"\n]*)"',
                 lambda m: m[1] + '"%s"' % (new(m[2]) if m[2] in names else m[2]), text)
    out = out.replace('"content://%s.' % OLD, '"content://%s.' % NEW)
    if out != text:
        f.write_text(out); count += 1
for f in list(root.glob("res/values*/strings.xml")) + list(root.glob("res/xml*/*.xml")):
    text = f.read_text()
    out = text.replace('targetPackage="%s"' % OLD, 'targetPackage="%s"' % NEW)
    for n in names:
        out = out.replace(">%s<" % n, ">%s<" % new(n))
    if out != text:
        f.write_text(out)
print("renamed", len(names), "names;", count, "smali files changed")

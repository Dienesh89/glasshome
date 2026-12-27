#!/usr/bin/env bash
set -euo pipefail
: "${ANDROID_HOME:?}"
BT=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)
JAR="$ANDROID_HOME/platforms/android-35/android.jar"
rm -rf work && mkdir -p work/classes work/dex
cat apk/launcher.apk.part* > work/launcher.apk
[ -f apktool.jar ] || curl -fL -o apktool.jar https://github.com/iBotPeaches/Apktool/releases/download/v2.11.1/apktool_2.11.1.jar
java -jar apktool.jar d work/launcher.apk -o work/app
python3 patch.py work/app
cp -r overlay/res/. work/app/res/
java -jar apktool.jar b work/app -o work/unsigned.apk
javac --release 17 -cp "$JAR" -d work/classes src/com/glasshome/widget/*.java
"$BT/d8" --min-api 35 --lib "$JAR" --output work/dex $(find work/classes -name '*.class')
n=2; while unzip -l work/unsigned.apk | grep -q " classes$n.dex$"; do n=$((n+1)); done
cp work/dex/classes.dex work/classes$n.dex
(cd work && zip -q unsigned.apk classes$n.dex)
"$BT/zipalign" -f -p 4 work/unsigned.apk work/aligned.apk
[ -f sign.keystore ] || keytool -genkeypair -keystore sign.keystore -storepass android -keypass android -alias glass -keyalg RSA -validity 10000 -dname CN=GlassHome
"$BT/apksigner" sign --ks sign.keystore --ks-pass pass:android --out GlassHome.apk work/aligned.apk
echo "Built GlassHome.apk"

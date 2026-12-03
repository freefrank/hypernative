#!/bin/bash
# Builds and signs the LSPosed module APK. Usage: ./build.sh
set -euo pipefail
cd "$(dirname "$0")"
# Paths are for Termux + proot (Manjaro) on-device builds; override via environment.
J=${JAVA_BIN:-/usr/lib/jvm/java-17-openjdk/bin}          # javac/java/keytool (JDK 17+)
T=${TERMUX_PREFIX:-/data/data/com.termux/files/usr}       # provides zipalign, apksigner.jar
ZIPALIGN=${ZIPALIGN:-$T/bin/zipalign}
APKSIGNER_JAR=${APKSIGNER_JAR:-$T/share/java/apksigner.jar}
ANDROID_JAR=${ANDROID_JAR:-/root/dl-libs/android-30.jar}  # any platform android.jar (API 30 used)
XPOSED_JAR=${XPOSED_JAR:-/root/dl-libs/xposed-api-82.jar} # de.robv.android.xposed:api:82 (compile only)
R8=${R8_JAR:-/root/dl-r8/r8-8.5.35.jar}                   # com.android.tools:r8 (for D8)
PY=${PYTHON:-/root/venv-axml/bin/python}                  # python with `pip install pyaxml lxml`
KEYSTORE=${KEYSTORE:-debug.keystore}                      # generated on first build if missing
KS_PASS=${KS_PASS:-android}

rm -rf out && mkdir -p out/cls out/dex
$J/javac -encoding UTF-8 --release 8 -nowarn -cp "$ANDROID_JAR:$XPOSED_JAR" -d out/cls $(find src -name '*.java')
$J/java -cp "$R8" com.android.tools.r8.D8 --release --min-api 30 \
    --lib "$ANDROID_JAR" --classpath "$XPOSED_JAR" --output out/dex $(find out/cls -name '*.class')

# Termux aapt cannot resolve android: attrs, so compile the manifest with pyaxml.
$PY -I mkmanifest.py AndroidManifest.xml out/AndroidManifest.bin
$PY -I - <<'EOF'
import zipfile
with zipfile.ZipFile("out/unsigned.apk", "w") as z:
    z.write("out/AndroidManifest.bin", "AndroidManifest.xml", zipfile.ZIP_DEFLATED)
    z.write("out/dex/classes.dex", "classes.dex", zipfile.ZIP_DEFLATED)
    z.writestr("assets/xposed_init", "pro.dotslash.hypernative.Hook\n", zipfile.ZIP_DEFLATED)
EOF
"$ZIPALIGN" -f 4 out/unsigned.apk out/aligned.apk

[ -f "$KEYSTORE" ] || $J/keytool -genkeypair -keystore "$KEYSTORE" -storepass "$KS_PASS" -keypass "$KS_PASS" \
    -alias key -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=hypernative" >/dev/null 2>&1
$J/java -jar "$APKSIGNER_JAR" sign --ks "$KEYSTORE" --ks-pass "pass:$KS_PASS" \
    --out out/hypernative.apk out/aligned.apk
echo "built: $(pwd)/out/hypernative.apk"

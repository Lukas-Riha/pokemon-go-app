#!/usr/bin/env bash
# Sestaví aplikaci bez Gradlu. Potřebuje ANDROID_HOME, JDK, KLIC (soubor .p12) a KLIC_HESLO.
set -euo pipefail
cd "$(dirname "$0")"
V=${VERZE:-1}
BT="$ANDROID_HOME/build-tools/36.0.0"
JAR="$ANDROID_HOME/platforms/android-36/android.jar"
rm -rf out; mkdir -p out/gen out/tridy out/dex
"$BT/aapt2" compile --dir res -o out/res.zip
"$BT/aapt2" link -I "$JAR" --manifest AndroidManifest.xml --java out/gen --min-sdk-version 26 --target-sdk-version 34 --version-code "$V" --version-name "1.$V" -o out/zaklad.apk out/res.zip
javac -encoding UTF-8 --release 11 -classpath "$JAR" -d out/tridy $(find src out/gen -name '*.java')
"$BT/d8" --release --lib "$JAR" --min-api 26 --output out/dex $(find out/tridy -name '*.class')
(cd out/dex && zip -q ../zaklad.apk classes.dex)
"$BT/zipalign" -f 4 out/zaklad.apk out/zarovnany.apk
"$BT/apksigner" sign --ks "$KLIC" --ks-type PKCS12 --ks-pass env:KLIC_HESLO --out out/navigace.apk out/zarovnany.apk
"$BT/apksigner" verify --print-certs out/navigace.apk

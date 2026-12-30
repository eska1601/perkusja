#!/bin/bash
# Buduje APK bez Gradle. Ubuntu 24.04: apt install aapt apksigner zipalign dalvik-exchange kotlin android-sdk-platform-23 openjdk-11-jdk-headless
# Klucz podpisu: KEYSTORE (domyślnie ../../perkusja-klucz.jks) i hasło w KEYPASS. Klucza nie dodawaj do repo.
set -euo pipefail
cd "$(dirname "$0")"
export JAVA_HOME=${JAVA_HOME:-/usr/lib/jvm/java-11-openjdk-amd64}
JAR=/usr/lib/android-sdk/platforms/android-23/android.jar
KS=${KEYSTORE:-../../perkusja-klucz.jks}; OUT=build; rm -rf $OUT; mkdir -p $OUT/assets $OUT/cls
cp ../index.html ../test.html assets/shim.js $OUT/assets/
kotlinc src/pl/perkusja/*.kt -cp $JAR -no-jdk -jvm-target 1.6 -d $OUT/cls 2>&1 | grep -v -E '^(Picked up|OpenJDK)' || true
test -f $OUT/cls/pl/perkusja/MainActivity.class
STD=$(ls /usr/share/java/kotlin-stdlib-1*.jar | head -1)
dalvik-exchange --dex --min-sdk-version=24 --output=$OUT/classes.dex $OUT/cls "$STD"
aapt package -f -M AndroidManifest.xml -S res -A $OUT/assets -I $JAR -0 arsc -F $OUT/raw.apk
(cd $OUT && zip -q -X raw.apk classes.dex)
zipalign -f -p 4 $OUT/raw.apk $OUT/aligned.apk
apksigner sign --ks "$KS" --ks-pass env:KEYPASS --out $OUT/perkusja.apk $OUT/aligned.apk
apksigner verify --verbose $OUT/perkusja.apk | head -5

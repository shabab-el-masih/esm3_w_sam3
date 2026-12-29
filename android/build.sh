#!/bin/bash
set -e
APK=/workspace/apk
BT=/workspace/android/android-14
PLAT=/workspace/android/android-34/android.jar
ECJ=/workspace/android/ecj.jar
cd $APK
rm -rf build gen
mkdir -p build/classes build/dex gen

echo "== aapt2 compile"
$BT/aapt2 compile --dir res -o build/res.zip

echo "== aapt2 link"
$BT/aapt2 link -o build/app.ap_ -I "$PLAT" --manifest AndroidManifest.xml -R build/res.zip \
  --java gen --min-sdk-version 21 --target-sdk-version 34 --auto-add-overlay

echo "== compile (ecj)"
find $APK/gen -name "*.java" > build/genfiles.txt
find $APK/src -name "*.java" >> build/genfiles.txt
java -jar $ECJ -source 1.8 -target 1.8 -nowarn -bootclasspath "$PLAT" -d build/classes @build/genfiles.txt 2>&1 | tail -5
ls build/classes/com/hfz/ketabak/ | head -3

echo "== d8"
$BT/d8 --lib "$PLAT" --min-api 21 --output build/dex $(find $APK/build/classes -name "*.class")
ls -l build/dex/classes.dex

echo "== package"
cp build/app.ap_ build/unsigned.apk
cd $APK/build/dex && zip -q -X -0 $APK/build/unsigned.apk classes.dex && cd $APK
cd $APK && zip -q -X -9 $APK/build/unsigned.apk assets/index.html

echo "== entries"
unzip -lv $APK/build/unsigned.apk | grep -E "resources.arsc|classes.dex|index.html"

echo "== zipalign"
$BT/zipalign -f -p 4 build/unsigned.apk build/aligned.apk
ls -l build/aligned.apk
echo OK

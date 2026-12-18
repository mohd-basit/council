#!/bin/bash
# Builds and signs the app without Gradle. Needs the Android SDK (build-tools 35, platform android-35) and JDK 17.
#   ANDROID_HOME   your SDK folder
#   KEYSTORE, KEY_ALIAS, KEYSTORE_PASS_FILE   optional; without them a debug key is made in ~/.android
set -e
cd "$(dirname "$0")"
SDK=${ANDROID_HOME:?set ANDROID_HOME}; T=$SDK/build-tools/35.0.0; JAR=$SDK/platforms/android-35/android.jar
O=build; rm -rf $O; mkdir -p $O/gen $O/classes $O/dex
$T/aapt2 compile --dir res -o $O/res.zip
$T/aapt2 link -I $JAR --manifest AndroidManifest.xml -o $O/unsigned.apk $O/res.zip --java $O/gen
javac --release 11 -nowarn -cp $JAR -d $O/classes $(find src $O/gen -name '*.java')
$T/d8 --lib $JAR --min-api 26 --output $O/dex $(find $O/classes -name '*.class')
cp $O/unsigned.apk $O/w.apk; (cd $O/dex && zip -q ../w.apk classes.dex)
$T/zipalign -f 4 $O/w.apk $O/a.apk
if [ -z "$KEYSTORE" ]; then
  KEYSTORE=$HOME/.android/debug.keystore; KEY_ALIAS=androiddebugkey
  [ -f "$KEYSTORE" ] || keytool -genkeypair -keystore "$KEYSTORE" -alias androiddebugkey -storepass android -keypass android -keyalg RSA -validity 10000 -dname "CN=Android Debug"
  PASS=(--ks-pass pass:android)
else
  PASS=(--ks-pass file:$KEYSTORE_PASS_FILE)
fi
$T/apksigner sign --ks "$KEYSTORE" --ks-key-alias "$KEY_ALIAS" "${PASS[@]}" --out $O/app.apk $O/a.apk
echo "Built $O/app.apk"

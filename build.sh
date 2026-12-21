#!/bin/bash
# Build on Debian/Ubuntu: aapt zipalign apksigner dalvik-exchange android-sdk-platform-23 default-jdk
set -e
cd "$(dirname "$0")"
J=/usr/lib/android-sdk/platforms/android-23/android.jar
rm -rf out; mkdir -p out/c release
mkdir -p out/gen; aapt package -f -m -J out/gen -M app/AndroidManifest.xml -S app/res -I $J
javac -nowarn -source 8 -target 8 -cp $J -d out/c app/src/x/*.java out/gen/com/scripting404/apkexplorer/R.java
dalvik-exchange --dex --output=out/classes.dex out/c
aapt package -f -M app/AndroidManifest.xml -S app/res -I $J -F out/u.apk
(cd out && aapt add u.apk classes.dex >/dev/null)
zipalign -f 4 out/u.apk out/a.apk
K=${KEYSTORE:-$HOME/apkx.keystore}
[ -f "$K" ] || keytool -genkeypair -keystore "$K" -storepass android -keypass android -alias k -keyalg RSA -validity 10000 -dname CN=Scripting404
apksigner sign --ks "$K" --ks-pass pass:android --out release/ApkExplorer.apk out/a.apk
rm -f release/*.idsig; rm -rf out

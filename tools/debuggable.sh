#!/usr/bin/env bash
# Pakai: bash tools/debuggable.sh NetherSX2.apk
set -e
apktool d -s -f "$1" -o aether
sed -i 's/ android:debuggable="[a-z]*"//; s/<application /<application android:debuggable="true" /' aether/AndroidManifest.xml
apktool b aether -o mod.apk
zipalign -f -p 4 mod.apk aligned.apk
[ -f my.jks ] || keytool -genkey -v -keystore my.jks -keyalg RSA -validity 10000 -alias k
apksigner sign --ks my.jks --out nethersx2-debug.apk aligned.apk

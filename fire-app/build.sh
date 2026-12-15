#!/bin/bash
# Builds fire-sftp.apk. Needs: JDK, Android build-tools 34 + platform 34, adb (to pull web assets) or ./web-assets present.
set -euo pipefail
cd "$(dirname "$0")"
export JAVA_HOME=/opt/homebrew/opt/openjdk; export PATH=$JAVA_HOME/bin:$PATH
SDK=/opt/homebrew/share/android-commandlinetools
BT=$SDK/build-tools/34.0.0; JAR=$SDK/platforms/android-34/android.jar
BIN=${SFTPGO_BIN:?set SFTPGO_BIN to the static armv7 sftpgo binary}
CREDS=../fire-server-credentials.txt
OUT=build; rm -rf $OUT; mkdir -p $OUT/classes $OUT/stage/lib/armeabi-v7a $OUT/assets
# assets: web.zip (templates+static) and creds
[ -d web-assets/templates ] || { mkdir -p web-assets; adb pull /data/local/tmp/sftpgo/templates web-assets/ >/dev/null; adb pull /data/local/tmp/sftpgo/static web-assets/ >/dev/null; }
(cd web-assets && zip -qr ../$OUT/assets/web.zip templates static)
printf 'userpw=%s\nadminpw=%s\n' \
  "$(sed -n 's/^user fire password: //p' $CREDS)" \
  "$(sed -n 's/.*(user: admin) password: //p' $CREDS)" > $OUT/assets/creds.properties
grep -q 'userpw=.' $OUT/assets/creds.properties && grep -q 'adminpw=.' $OUT/assets/creds.properties
# compile java -> dex
javac --release 8 -nowarn -cp $JAR -d $OUT/classes src/com/local/firesftp/*.java
$BT/d8 --release --min-api 21 --lib $JAR --output $OUT/stage $(find $OUT/classes -name '*.class')
# manifest + assets -> base apk
$BT/aapt2 link -o $OUT/base.apk --manifest AndroidManifest.xml -I $JAR -A $OUT/assets \
  --min-sdk-version 21 --target-sdk-version 22 --version-code 1 --version-name 1.0
cp "$BIN" $OUT/stage/lib/armeabi-v7a/libsftpgo.so
(cd $OUT/stage && zip -qr ../base.apk classes.dex lib)
$BT/zipalign -f -p 4 $OUT/base.apk $OUT/aligned.apk
[ -f debug.keystore ] || keytool -genkeypair -keystore debug.keystore -storepass android -keypass android \
  -alias firesftp -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=firesftp" >/dev/null 2>&1
$BT/apksigner sign --ks debug.keystore --ks-pass pass:android --key-pass pass:android --out fire-sftp.apk $OUT/aligned.apk
ls -la fire-sftp.apk

#!/usr/bin/env bash
# Build build/intuitile-launcher.apk. "./build.sh install" also installs it over adb.
set -euo pipefail
cd "$(dirname "$0")"
# javac, java and keytool come from JAVA_HOME when set, otherwise from PATH
if [[ -n ${JAVA_HOME:-} ]]; then PATH="$JAVA_HOME/bin:$PATH"; fi
SDK=${ANDROID_HOME:-$HOME/Android/Sdk}
BT=$SDK/build-tools/35.0.0
JAR=$SDK/platforms/android-35/android.jar

rm -rf build
mkdir -p build/classes build/test build/dex
javac -encoding UTF-8 -d build/test src/dev/intuitile/launcher/{Pins,Sort,Format,Palette,Marks,Symbols,Names,Saved,Pending,Web,Layout,Drawing,Backup,Pages,Find,Hosts,Screen,Ssh}.java test/*.java
java -cp build/test dev.intuitile.launcher.PinsTest
java -cp build/test dev.intuitile.launcher.SortTest
java -cp build/test dev.intuitile.launcher.FormatTest
java -cp build/test dev.intuitile.launcher.PaletteTest
java -cp build/test dev.intuitile.launcher.MarksTest
java -cp build/test dev.intuitile.launcher.SymbolsTest
java -cp build/test dev.intuitile.launcher.NamesTest
java -cp build/test dev.intuitile.launcher.SavedTest
java -cp build/test dev.intuitile.launcher.PendingTest
java -cp build/test dev.intuitile.launcher.WebTest
java -cp build/test dev.intuitile.launcher.LayoutTest
java -cp build/test dev.intuitile.launcher.BackupTest
java -cp build/test dev.intuitile.launcher.PagesTest
java -cp build/test dev.intuitile.launcher.FindTest
java -cp build/test dev.intuitile.launcher.HostsTest
java -cp build/test dev.intuitile.launcher.ScreenTest
java -cp build/test dev.intuitile.launcher.SshTest

"$BT/aapt2" compile --dir res -o build/res.zip
"$BT/aapt2" link -I "$JAR" --manifest AndroidManifest.xml -A assets -o build/unaligned.apk build/res.zip
javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options -classpath "$JAR:$BT/core-lambda-stubs.jar" -d build/classes src/dev/intuitile/launcher/*.java
"$BT/d8" --release --min-api 21 --lib "$JAR" --output build/dex $(find build/classes -name '*.class')
(cd build/dex && zip -q ../unaligned.apk classes.dex)
"$BT/zipalign" -f 4 build/unaligned.apk build/intuitile-launcher.apk
# local signing key: keep it, updates must be signed with the same one
[[ -f signing.keystore ]] || keytool -genkeypair -keystore signing.keystore -storepass android -keypass android \
    -alias launcher -keyalg RSA -keysize 2048 -validity 10000 -dname CN=bspwn
"$BT/apksigner" sign --ks signing.keystore --ks-pass pass:android build/intuitile-launcher.apk
"$BT/apksigner" verify build/intuitile-launcher.apk
ls -lh build/intuitile-launcher.apk

if [[ ${1:-} == install ]]; then
    adb install --no-incremental -r build/intuitile-launcher.apk
    # some phones drop the default home app on update
    adb shell cmd package set-home-activity dev.intuitile.launcher/.Main
    # updating kills the app and leaves the stock launcher in front: go home again
    adb shell input keyevent KEYCODE_HOME
fi

#!/usr/bin/env bash
# Gradle を使わずに API 1 (Android 1.0) 対応 APK を作る。
# 必要: ANDROID_HOME, ANDROID_JAR (API 3 の android.jar), JDK 11
set -euo pipefail
cd "$(dirname "$0")"

BT="$ANDROID_HOME/build-tools/${BUILD_TOOLS_VERSION:-34.0.0}"
OUT=build
KS=debug.keystore

# targetSdkVersion 属性は API 4 で追加されたため、aapt には新しい android.jar を使う。
# Java のコンパイルと dex 化は API 3 の ANDROID_JAR のまま。
AAPT_JAR="$(ls "$ANDROID_HOME"/platforms/android-*/android.jar | sort -V | tail -n 1)"

# PATH 上の javac は新しい JDK のことがあるので、JAVA_HOME (JDK 11) を優先する
if [ -n "${JAVA_HOME:-}" ]; then export PATH="$JAVA_HOME/bin:$PATH"; fi
javac -version

rm -rf "$OUT"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex"

# 1. R.java を生成
"$BT/aapt" package -f -m -J "$OUT/gen" -M AndroidManifest.xml -S res -I "$AAPT_JAR"

# 2. Java 6 互換でコンパイル
find src "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
javac -encoding UTF-8 -source 1.6 -target 1.6 \
  -bootclasspath "$ANDROID_JAR" -d "$OUT/classes" @"$OUT/sources.txt"

# API 1 の android.jar は配布されていないため、API 3 でコンパイルした後に
# 参照先がすべて API 1 に存在するかを確認する
API_VERSIONS="$(ls "$ANDROID_HOME"/platforms/android-*/data/api-versions.xml | sort -V | tail -n 1)"
python3 -I check_api.py "$API_VERSIONS" 1 "$(command -v javap)" "$OUT/classes"

# 3. dex に変換
find "$OUT/classes" -name '*.class' > "$OUT/classes.txt"
"$BT/d8" --min-api 1 --lib "$ANDROID_JAR" --output "$OUT/dex" @"$OUT/classes.txt"

# 4. APK にまとめる
"$BT/aapt" package -f -M AndroidManifest.xml -S res -I "$AAPT_JAR" -F "$OUT/unsigned.apk"
(cd "$OUT/dex" && "$BT/aapt" add ../unsigned.apk classes.dex)
"$BT/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

# 5. デバッグ署名 (古い端末向けに SHA1withRSA の証明書と v1 署名)
if [ ! -f "$KS" ]; then
  keytool -genkeypair -keystore "$KS" -storepass android -keypass android \
    -alias androiddebugkey -keyalg RSA -keysize 2048 -sigalg SHA1withRSA \
    -validity 10000 -dname "CN=Android Debug,O=Android,C=US"
fi
"$BT/apksigner" sign --ks "$KS" --ks-pass pass:android --key-pass pass:android \
  --min-sdk-version 1 --v1-signing-enabled true --v2-signing-enabled true \
  --out "$OUT/controller-legacy.apk" "$OUT/aligned.apk"
"$BT/apksigner" verify --min-sdk-version 1 "$OUT/controller-legacy.apk"
echo "OK: $OUT/controller-legacy.apk"

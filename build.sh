#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
sdk="${MATEBRIDGE_TOOLCHAIN:-$PWD/toolchain}"
if [[ -z "${JAVA_HOME:-}" && -d "$sdk/amazon-corretto-17.jdk/Contents/Home" ]]; then export JAVA_HOME="$sdk/amazon-corretto-17.jdk/Contents/Home"; fi
if [[ -n "${JAVA_HOME:-}" ]]; then export PATH="$JAVA_HOME/bin:$PATH"; fi
if [[ -n "${ANDROID_HOME:-}" ]]; then
    platform="$ANDROID_HOME/platforms/android-35/android.jar"
    bt="$ANDROID_HOME/build-tools/${BUILD_TOOLS_VERSION:-35.0.0}"
else
    platform="$sdk/android-35/android.jar"
    bt="$sdk/android-15"
fi
[[ -f "$platform" && -x "$bt/d8" ]] || { echo '需要 Android 35 平台和 Build Tools。请设置 ANDROID_HOME。'; exit 1; }
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
mkdir -p "$out/classes" "$out/dex" "$out/assets/licenses"
cp third-party/ZXing-LICENSE.txt "$out/assets/licenses/ZXing.txt"
zxing="$sdk/zxing.jar"
if [[ ! -f "$zxing" ]]; then
    zxing="$out/zxing.jar"
    curl -fsSL --retry 2 https://repo.maven.apache.org/maven2/com/google/zxing/core/3.5.3/core-3.5.3.jar -o "$zxing"
fi
[[ "$(shasum -a 256 "$zxing" | cut -d' ' -f1)" = 8d8064c1636fdaef7189dd9055c7d59950a8940a12f2293956446ec3c109fd82 ]] || exit 1
javac -encoding UTF-8 --release 8 -cp "$platform:$zxing" -d "$out/classes" src/phone/bridge/*.java
jar cf "$out/app.jar" -C "$out/classes" .
"$bt/d8" --release --min-api 26 --lib "$platform" --output "$out/dex" "$out/app.jar" "$zxing"
"$bt/aapt2" link --manifest AndroidManifest.xml -I "$platform" -A "$out/assets" -o "$out/app.apk"
(cd "$out/dex" && zip -q "$out/app.apk" classes.dex)
"$bt/zipalign" -f 4 "$out/app.apk" "$out/aligned.apk"
keys="${MATEBRIDGE_SIGNING_DIR:-$PWD/.signing}"
umask 077
mkdir -p "$keys"
if [[ ! -e "$keys/local.p12" ]]; then
    openssl rand -hex 24 > "$keys/pass"
    keytool -genkeypair -alias mate -keyalg RSA -keysize 3072 -validity 3650 -dname 'CN=MateBridge' -keystore "$keys/local.p12" -storepass:file "$keys/pass"
fi
"$bt/apksigner" sign --ks "$keys/local.p12" --ks-pass "file:$keys/pass" --out "$out/MateBridge.apk" "$out/aligned.apk"
"$bt/apksigner" verify --verbose "$out/MateBridge.apk"
mkdir -p dist
mv "$out/MateBridge.apk" dist/MateBridge-Android-0.7.0.apk

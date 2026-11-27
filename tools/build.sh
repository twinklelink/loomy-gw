#!/usr/bin/env bash
# 构建 APK（无需 Gradle）：javac → d8 → aapt → zipalign → apksigner
#
# 依赖：
#   JDK 17+、Android build-tools（aapt/d8/zipalign/apksigner）、android.jar
# 可用环境变量覆盖：
#   ANDROID_JAR       默认 $ANDROID_HOME/platforms/android-34/android.jar
#   BUILD_TOOLS       默认 $ANDROID_HOME/build-tools/34.0.0
#   KEYSTORE/SIGN_PASS 默认使用 debug.keystore（首次运行自动生成）
set -e
cd "$(dirname "$0")/.."
: "${ANDROID_JAR:=${ANDROID_HOME:-$HOME/android-sdk}/platforms/android-34/android.jar}"
: "${BUILD_TOOLS:=${ANDROID_HOME:-$HOME/android-sdk}/build-tools/34.0.0}"
: "${KEYSTORE:=debug.keystore}"
: "${SIGN_PASS:=android}"

[ -f "$ANDROID_JAR" ] || { echo "找不到 android.jar：$ANDROID_JAR"; exit 1; }

# 每个工具优先用 PATH 里的可执行文件，找不到（或架构不对无法运行）再回落到 BUILD_TOOLS
runs_here() { "$1" >/dev/null 2>&1; [ $? -ne 126 ]; }
pick() {
    local cand
    for cand in "$(type -P "$1" 2>/dev/null)" "$BUILD_TOOLS/$1"; do
        [ -n "$cand" ] && [ -x "$cand" ] || continue
        runs_here "$cand" && { echo "$cand"; return; }
    done
    echo "$1"
}
D8=${D8:-$(pick d8)}
AAPT=${AAPT:-$(pick aapt)}
ZIPALIGN=${ZIPALIGN:-$(pick zipalign)}
APKSIGNER=${APKSIGNER:-$(pick apksigner)}
for t in "$D8" "$AAPT" "$ZIPALIGN" "$APKSIGNER"; do
    [ -x "$t" ] || { echo "找不到工具：$t"; exit 1; }
done

rm -rf build && mkdir -p build/classes
javac -nowarn --release 8 -cp "$ANDROID_JAR" -d build/classes $(find src -name '*.java')

"$D8" --lib "$ANDROID_JAR" --release --min-api 24 --output build \
    $(find build/classes -name '*.class')

"$AAPT" package -f -M AndroidManifest.xml -S res -I "$ANDROID_JAR" -F build/base.apk
(cd build && "$AAPT" add base.apk classes.dex >/dev/null \
    && "$ZIPALIGN" -f 4 base.apk aligned.apk)

if [ ! -f "$KEYSTORE" ]; then
    keytool -genkeypair -keystore "$KEYSTORE" -storepass "$SIGN_PASS" -alias androiddebugkey \
        -keypass "$SIGN_PASS" -keyalg RSA -keysize 2048 -validity 10000 \
        -dname "CN=Android Debug,O=Android,C=US" >/dev/null 2>&1
    echo "已生成 $KEYSTORE"
fi

"$APKSIGNER" sign --ks "$KEYSTORE" --ks-pass "pass:$SIGN_PASS" \
    --key-pass "pass:$SIGN_PASS" --out loomy-gw.apk build/aligned.apk
echo "→ loomy-gw.apk"

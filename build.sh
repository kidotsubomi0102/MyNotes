#!/bin/bash
# MyNotes 国服版 —— 无 Gradle 手工构建：aapt2 link -> javac -> d8 -> 打 dex -> zipalign -> apksigner
# 执行 `bash build.sh`，按清单版本生成 MyNotes<版本号>.apk
set -e

# JDK 17+（d8 / apksigner 需要；javac 用 -source/-target 8 兼容旧安卓）
# d8 不能用 Java 8 跑，所以这里主动探测 17，忽略环境里可能存在的旧 JAVA_HOME
JAVA17=""
for c in "/c/Users/13542/.jdks/ms-17.0.15" "/c/Program Files/Java/jdk-17" \
         "/c/Program Files/Eclipse Adoptium/jdk-17" "$JAVA_HOME"; do
  if [ -x "$c/bin/javac" ]; then
    V=$("$c/bin/java" -version 2>&1 | head -1)
    case "$V" in *\"1.8\"*|*\"9.\"*|*\"10.\"*) ;; *) JAVA17="$c"; break;; esac
  fi
done
[ -z "$JAVA17" ] && { echo "未找到 JDK 17+，请设置 JAVA_HOME 指向 JDK 17 后重试"; exit 1; }
export JAVA_HOME="$JAVA17"
export PATH="$JAVA_HOME/bin:$PATH"
echo "使用 JDK: $JAVA_HOME"

# 所有依赖相对本脚本定位，方便整包搬到别处继续开发
SELF_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -W)"
ROOT="$(cd "$SELF_DIR/.." && pwd -W)"
# 优先用包内自带的精简 SDK；没有则退回上级 tools/sdk
if [ -f "$SELF_DIR/sdk/android-14/aapt2.exe" ]; then
  SDK="$SELF_DIR/sdk"
else
  SDK="$ROOT/tools/sdk"
fi
BT="$SDK/android-14"
AJ="$SDK/android-36/android.jar"
OUT="$SELF_DIR/build"

cd "$SELF_DIR"
VERSION=$(python -c 'import xml.etree.ElementTree as ET; print(ET.parse("AndroidManifest.xml").getroot().attrib["{http://schemas.android.com/apk/res/android}versionName"], end="")')
NAME="MyNotes$VERSION"
mkdir -p "$OUT/classes" "$OUT/dex"

echo "[1/5] aapt2 link"
mkdir -p "$OUT/generated"
"$BT/aapt2.exe" compile --dir res -o "$OUT/resources.zip"
# Keep the MN icon IDs separate from the old MY artwork on in-place upgrades.
"$BT/aapt2.exe" link -o "$OUT/base.apk" -I "$AJ" --manifest AndroidManifest.xml \
  --stable-ids tools/mn-icon-ids.txt -A assets --java "$OUT/generated" "$OUT/resources.zip"

echo "[2/5] javac"
find src build/generated -name "*.java" > "$OUT/sources.txt"
LIB_CP=$(find "$SELF_DIR/libs" -name "*.jar" | tr '\n' ';')
javac -source 8 -target 8 -encoding UTF-8 -nowarn \
  -classpath "$AJ;$LIB_CP" -d "$OUT/classes" @"$OUT/sources.txt" > "$OUT/javac.log" 2>&1 || {
    echo "javac 失败："; cat "$OUT/javac.log"; exit 1; }
echo "  class 文件 $(find "$OUT/classes" -name '*.class' | wc -l) 个"

echo "[3/5] d8"
"$JAVA_HOME/bin/jar" cf "$OUT/classes.jar" -C "$OUT/classes" .
LIB_JARS=$(find "$SELF_DIR/libs" -name "*.jar" | tr '\n' ' ')
"$BT/d8.bat" --lib "$AJ" --min-api 26 --release --output "$OUT/dex" \
  "$OUT/classes.jar" $LIB_JARS > "$OUT/d8.log" 2>&1 || { cat "$OUT/d8.log"; exit 1; }
if [ ! -f "$OUT/dex/classes.dex" ]; then echo "d8 失败："; cat "$OUT/d8.log"; exit 1; fi

echo "[4/5] 打包 dex + native libs"
python - "$OUT" "$SELF_DIR" <<'PY'
import sys, zipfile, shutil, os
out, home = sys.argv[1], sys.argv[2]
src = os.path.join(out, "base.apk")
dst = os.path.join(out, "app-unsigned.apk")
shutil.copy(src, dst)
with zipfile.ZipFile(dst, "a", zipfile.ZIP_DEFLATED) as z:
    z.write(os.path.join(out, "dex", "classes.dex"), "classes.dex")
    jni = os.path.join(home, "jniLibs")
    if os.path.isdir(jni):
        for abi in sorted(os.listdir(jni)):
            so = os.path.join(jni, abi, "libconscrypt_jni.so")
            if os.path.isfile(so):
                z.write(so, "lib/%s/libconscrypt_jni.so" % abi)
print("  classes.dex + native libs 已打入 APK")
PY

echo "[5/5] zipalign + 签名"
"$BT/zipalign.exe" -f 4 "$OUT/app-unsigned.apk" "$OUT/app-aligned.apk"
KEYSTORE_PATH="${MY_KEYSTORE:-$SELF_DIR/debug.keystore}"
if [ ! -f "$KEYSTORE_PATH" ]; then
  keytool -genkeypair -v -keystore "$KEYSTORE_PATH" \
    -alias androiddebugkey -storepass android -keypass android \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=MyNotes,OU=Dev,O=Dev,L=SH,ST=SH,C=CN" >/dev/null 2>&1
  echo "  已生成调试签名"
fi
"$BT/apksigner.bat" sign --ks "$KEYSTORE_PATH" \
  --ks-pass pass:android --ks-key-alias androiddebugkey --key-pass pass:android \
  --out "$SELF_DIR/$NAME.apk" "$OUT/app-aligned.apk"

ls -lh "$SELF_DIR/$NAME.apk"
echo "构建完成：$SELF_DIR/$NAME.apk"

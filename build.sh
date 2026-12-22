#!/bin/bash
# ============================================================
# AsterPets 构建脚本
#
#   aapt2 -> javac(+libs) -> R8(压缩) -> 打包 assets -> zipalign -> apksigner(v1+v2+v3)
#
# 依赖可以用环境变量覆盖（CI / 本地路径不同时）：
#   ANDROID_JAR     android.jar 路径（默认找 $SDK_DIR/android-33.jar 或 $ANDROID_HOME）
#   BUILD_TOOLS     构建工具目录（默认自动探测）
#   R8              r8.jar 路径（默认 tools/r8.jar，缺失时自动下载）
#   KEYSTORE        keystore 路径（默认 tools/aster_keystore.jks）
# ============================================================
set -e
cd "$(dirname "$0")"

# ---- 定位 Android SDK ----
# 优先用环境变量，其次常见位置，最后用项目内的 sdk/ 目录
SDK_DIR=${SDK_DIR:-}
if [ -z "$SDK_DIR" ]; then
  for c in "$ANDROID_HOME" "$ANDROID_SDK_ROOT" "$HOME/Android/Sdk" /usr/lib/android-sdk; do
    [ -n "$c" ] && [ -d "$c" ] && { SDK_DIR="$c"; break; }
  done
fi
[ -z "$SDK_DIR" ] && SDK_DIR=/workspace/sdk   # 兜底（本机开发环境）

# ---- 定位 build-tools ----
BT=${BUILD_TOOLS:-}
if [ -z "$BT" ]; then
  # 优先选版本号最大的
  BT=$(ls -d "$SDK_DIR"/build-tools/*/ /usr/lib/android-sdk/build-tools/*/ 2>/dev/null \
       | sort -V | tail -1 | sed 's:/$::')
fi
if [ -z "$BT" ] || [ ! -x "$BT/aapt2" ]; then
  echo "!! 找不到 build-tools（aapt2）。请设置 BUILD_TOOLS=/path/to/build-tools/xx.x.x"
  exit 1
fi

# ---- r8：优先项目内，缺失则下载 ----
R8=${R8:-}
if [ -z "$R8" ]; then
  for c in tools/r8.jar "$SDK_DIR/r8.jar"; do
    [ -f "$c" ] && { R8="$c"; break; }
  done
fi
if [ -z "$R8" ] || [ ! -f "$R8" ]; then
  echo "[deps] 下载 r8 ..."
  mkdir -p tools
  timeout 300 curl -sS -L -o tools/r8.jar \
    https://storage.googleapis.com/r8-releases/raw/main/r8.jar || true
  R8=tools/r8.jar
fi
if [ ! -f "$R8" ]; then echo "缺少 r8.jar"; exit 1; fi
OUT=build

# ---- 版本号：单一来源 VERSION 文件 ----
# 遵循 SemVer 2.0.0：
#   0.x.y  = 初始开发阶段（API 不稳定）
#   -alpha.N = 预发布标识，N 为同一版本内的构建序号
# 改版本只改 VERSION 文件，AndroidManifest 会自动同步。
VER_NAME=$(head -n1 VERSION 2>/dev/null | tr -d '[:space:]')
if [ -z "$VER_NAME" ]; then echo "缺少 VERSION 文件"; exit 1; fi

# versionCode 必须单调递增，由版本号推导：MAJOR*10000 + MINOR*100 + PATCH*1
# alpha 序号不计入（同一版本内多次构建保持同一 code，方便覆盖安装）
VBASE=${VER_NAME%%-*}                 # 0.9.0
VB_MAJOR=$(echo "$VBASE" | cut -d. -f1)
VB_MINOR=$(echo "$VBASE" | cut -d. -f2)
VB_PATCH=$(echo "$VBASE" | cut -d. -f3)
AUTO_CODE=$(( VB_MAJOR * 10000 + VB_MINOR * 100 + VB_PATCH ))

# versionCode 必须严格递增，否则系统拒绝覆盖安装。
# 记录历史最大值，取 max(自动值, 历史值+1)。
# 格式：<versionName> <versionCode>
CODE_FILE=.version_code
PREV_NAME=""
PREV_CODE=22          # 旧方案最后用到 22，从这起步避免倒退
if [ -f "$CODE_FILE" ]; then
  PREV_NAME=$(awk '{print $1}' "$CODE_FILE" 2>/dev/null)
  _pc=$(awk '{print $2}' "$CODE_FILE" 2>/dev/null | tr -dc '0-9')
  [ -n "$_pc" ] && PREV_CODE=$_pc
fi

if [ -n "$VER_CODE" ]; then
  :                                   # 显式指定则尊重
elif [ "$VER_NAME" = "$PREV_NAME" ]; then
  VER_CODE=$PREV_CODE                 # 同版本重建：沿用，方便覆盖安装
else
  VER_CODE=$AUTO_CODE                 # 新版本：用推导值
  [ "$VER_CODE" -le "$PREV_CODE" ] && VER_CODE=$(( PREV_CODE + 1 ))
fi
echo "$VER_NAME $VER_CODE" > "$CODE_FILE"

# ---- 变体：正式版 / debug 版 ----
# ASTER_DEBUG=1 时产出「可共存」的调试包：
#   - 包名加 .debug 后缀（不会顶掉正式版，两个能同时装）
#   - android:debuggable=true（adb 能连、能看 logcat）
#   - 版本名加 -debug 后缀
#   - 应用名加「Debug」后缀（桌面上一眼能分清）
#   - 代码里检测到 FLAG_DEBUGGABLE 会自动开 WebView 远程调试
#     （chrome://inspect 能看到 JS 报错 / canvas 状态）
ASTER_DEBUG=${ASTER_DEBUG:-0}
if [ "$ASTER_DEBUG" = "1" ]; then
  VARIANT="debug"
  PKG_SUFFIX=".debug"
  VER_SUFFIX="-debug"
  DEBUG_FLAG="--debug-mode"          # 往 manifest 写 android:debuggable="true"
  APK_NAME="Aster-v${VER_NAME}-debug.apk"
else
  VARIANT="release"
  PKG_SUFFIX=""
  VER_SUFFIX=""
  DEBUG_FLAG=""
  APK_NAME="Aster-v${VER_NAME}.apk"
fi
echo "[ver] $VER_NAME (code $VER_CODE) [$VARIANT]"

# ---- android.jar ----
AJAR=${AJAR:-}
if [ -z "$AJAR" ]; then
  for c in "$SDK_DIR/android-33.jar" "$SDK_DIR/platforms/android-33/android.jar" \
           "$ANDROID_HOME/platforms/android-33/android.jar" /tmp/plat33/android-13/android.jar; do
    [ -f "$c" ] && { AJAR="$c"; break; }
  done
fi
if [ -z "$AJAR" ] || [ ! -f "$AJAR" ]; then
  echo "[deps] 下载 android.jar ..."
  mkdir -p "$SDK_DIR"
  tmpz=$(mktemp -d)
  if curl -sS -L --max-time 300 -o "$tmpz/p.zip" \
      https://dl.google.com/android/repository/platform-33_r02.zip; then
    (cd "$tmpz" && unzip -o -q p.zip android-13/android.jar \
      && mv android-13/android.jar "$SDK_DIR/android-33.jar")
  fi
  rm -rf "$tmpz"
  AJAR="$SDK_DIR/android-33.jar"
fi
if [ ! -f "$AJAR" ]; then echo "缺少 android.jar（下载失败）"; exit 1; fi

# ---- 签名密钥（丢了就无法覆盖安装，必须持久化）----
KS=${ASTER_KS:-}
if [ -z "$KS" ]; then
  for c in tools/aster_keystore.jks "$SDK_DIR/aster_keystore.jks" "$HOME/.aster_keystore.jks"; do
    [ -f "$c" ] && { KS="$c"; break; }
  done
fi
KS_PASS=${ASTER_KS_PASS:-aster123456}
KS_ALIAS=${ASTER_KS_ALIAS:-aster}
if [ -z "$KS" ] || [ ! -f "$KS" ]; then
  echo "[deps] 生成签名密钥 ..."
  mkdir -p "$SDK_DIR"
  keytool -genkeypair -keystore "$SDK_DIR/aster_keystore.jks" \
    -alias "$KS_ALIAS" -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass "$KS_PASS" -keypass "$KS_PASS" \
    -dname "CN=Aster, OU=Pet, O=Laevatain, L=CN, ST=CN, C=CN" >/dev/null 2>&1
  KS="$SDK_DIR/aster_keystore.jks"
fi

# 只清当前变体的产物，保留另一个变体的 APK
# （否则「先 build 正式版、再 build debug 版」会把正式版删掉）
rm -rf $OUT/compiled $OUT/gen $OUT/classes $OUT/dex $OUT/*.idsig
rm -f "$OUT/$APK_NAME"
mkdir -p $OUT/compiled $OUT/gen $OUT/classes $OUT/dex

echo "[1/7] aapt2 compile"
$BT/aapt2 compile --dir res -o $OUT/compiled/res.zip

echo "[2/7] aapt2 link"
# 把 VERSION 同步进 manifest（构建时临时生成，不改源文件）
sed -e "s/android:versionCode=\"[0-9]*\"/android:versionCode=\"$VER_CODE\"/" \
    -e "s/android:versionName=\"[^\"]*\"/android:versionName=\"${VER_NAME}${VER_SUFFIX}\"/" \
    AndroidManifest.xml > $OUT/AndroidManifest.xml

# ---- debug 变体：改包名 + 改应用名 + 全限定类名 ----
#
# 包名改成 com.laevatain.aster.debug 后，manifest 里的 ".MainActivity"
# 这种「相对名」会被解析成 com.laevatain.aster.debug.MainActivity ——
# 但类其实还在 com.laevatain.aster 包里，启动会 ClassNotFoundException。
# 所以必须同时把四个组件的 android:name 换成全限定名。
#
# 注意 aapt2 的 --rename-manifest-package 不能解决这个问题（它只改
# package 属性），所以这里直接改 manifest 文本。
if [ "$ASTER_DEBUG" = "1" ]; then
  sed -i \
    -e "s/package=\"com\.laevatain\.aster\"/package=\"com.laevatain.aster.debug\"/" \
    -e "s/android:name=\"\.MainActivity\"/android:name=\"com.laevatain.aster.MainActivity\"/" \
    -e "s/android:name=\"\.AboutActivity\"/android:name=\"com.laevatain.aster.AboutActivity\"/" \
    -e "s/android:name=\"\.PetService\"/android:name=\"com.laevatain.aster.PetService\"/" \
    -e "s/android:name=\"\.PreviewService\"/android:name=\"com.laevatain.aster.PreviewService\"/" \
    -e "s|android:label=\"@string/app_name\"|android:label=\"@string/app_name_debug\"|" \
    -e "s|android:networkSecurityConfig=\"@xml/network_security_config\"|android:networkSecurityConfig=\"@xml/network_security_config_debug\"|" \
    $OUT/AndroidManifest.xml
fi

$BT/aapt2 link -o $OUT/base.apk \
  --manifest $OUT/AndroidManifest.xml \
  -I $AJAR \
  --java $OUT/gen \
  --custom-package com.laevatain.aster \
  --min-sdk-version 26 --target-sdk-version 30 \
  --version-code $VER_CODE --version-name "${VER_NAME}${VER_SUFFIX}" \
  $DEBUG_FLAG \
  $OUT/compiled/res.zip

echo "[3/7] javac"
LIBS=$(ls libs/*.jar | tr '\n' ':')
set -o pipefail
javac -source 8 -target 8 -encoding UTF-8 -bootclasspath $AJAR -classpath "$AJAR:$LIBS" \
  -d $OUT/classes $(find src $OUT/gen -name '*.java') 2>&1 | grep -v -E "obsolete|bootstrap|Xlint|警告|warning" || true
set +o pipefail

# 真正判断编译结果（上一步的 grep 会吞掉退出码）
if [ ! -f $OUT/classes/com/laevatain/aster/MainActivity.class ]; then
  echo "!! javac 失败：MainActivity.class 未生成"; exit 1
fi
# 再确认所有源文件都编译出了对应 class（防止部分类编译失败）
MISSING=0
for f in $(find src -name '*.java'); do
  cls=$(basename "$f" .java)
  if ! find $OUT/classes -name "$cls.class" | grep -q .; then
    echo "!! 缺少 class: $cls (来自 $f)"; MISSING=1
  fi
done
if [ $MISSING -ne 0 ]; then echo "!! 编译不完整"; exit 1; fi

echo "[4/7] R8 (压缩 + dex)"
# 用 R8 做「无用代码消除 + dex 输出」，但**不混淆**（-dontobfuscate）。
# 项目是开源的，混淆只会让看堆栈、提 issue、二次开发变麻烦。
# 注意：输出目录必须事先存在，否则 R8 报 Invalid output。
mkdir -p $OUT/dex
R8_OK=1
java -cp $R8 com.android.tools.r8.R8 \
  --release \
  --min-api 26 --lib $AJAR --output $OUT/dex \
  --pg-conf proguard-rules.pro \
  --pg-map-output $OUT/mapping.txt \
  $(find $OUT/classes -name '*.class') libs/*.jar > $OUT/r8.log 2>&1 || R8_OK=0

if [ $R8_OK -ne 1 ] || [ ! -f $OUT/dex/classes.dex ]; then
  echo "!! R8 失败，回退到 d8"
  grep -E "^Error|^Warning" $OUT/r8.log | head -5
  rm -f $OUT/dex/classes.dex
  java -cp $R8 com.android.tools.r8.D8 \
    --min-api 26 --lib $AJAR --output $OUT/dex \
    $(find $OUT/classes -name '*.class') libs/*.jar 2>&1 | tail -6
else
  echo "  压缩完成，dex $(du -h $OUT/dex/classes.dex | cut -f1)"
fi

echo "[5/7] package assets + classes.dex"
cp $OUT/base.apk $OUT/unsigned.apk
# 同时打包目录条目：aapt 默认不写目录，会让 AssetManager.list() 对子目录返回空
find assets -type d | sort > /tmp/aster_dirs.txt
find assets -type f | sort > /tmp/aster_assets.txt
# 分批发给 aapt，避免命令行过长
split -l 40 /tmp/aster_assets.txt /tmp/aster_assets_part_
for f in /tmp/aster_assets_part_*; do
  $BT/aapt add $OUT/unsigned.apk $(cat $f | tr '\n' ' ') >/dev/null 2>&1 || true
done
# 目录条目：aapt add 传目录路径会写入以 / 结尾的条目
$BT/aapt add $OUT/unsigned.apk $(sed 's|$|/|' /tmp/aster_dirs.txt | tr '\n' ' ') >/dev/null 2>&1 || true

# 许可证原文一并打进 APK（assets/licenses/）
# Spine Runtimes License (c) 明确要求「再分发时必须附带许可证与版权声明」，
# 应用内「关于 → 第三方许可证」会直接读这里的文本。
# 源文件就是仓库根目录的 licenses/，不额外维护副本。
LICSTAGE=$OUT/licstage
rm -rf "$LICSTAGE"
mkdir -p "$LICSTAGE/assets/licenses"
cp licenses/*.txt "$LICSTAGE/assets/licenses/" 2>/dev/null || true
APKABS="$PWD/$OUT/unsigned.apk"
if [ -n "$(ls -A "$LICSTAGE/assets/licenses" 2>/dev/null)" ]; then
  ( cd "$LICSTAGE" \
    && find assets -type f | sort > /tmp/aster_lic.txt \
    && split -l 40 /tmp/aster_lic.txt /tmp/aster_lic_part_ \
    && for f in /tmp/aster_lic_part_*; do
         $BT/aapt add "$APKABS" $(cat "$f" | tr '\n' ' ') >/dev/null 2>&1 || true
       done \
    && $BT/aapt add "$APKABS" assets/licenses/ >/dev/null 2>&1 || true )
  echo "  已打包许可证文本 $(ls "$LICSTAGE/assets/licenses" | wc -l | tr -d ' ') 份 → assets/licenses/"
fi

(cd $OUT/dex && $BT/aapt add ../unsigned.apk classes.dex 2>&1 | tail -1)

echo "[6/7] zipalign"
$BT/zipalign -f 4 $OUT/unsigned.apk $OUT/aligned.apk

echo "[7/7] sign (v1+v2+v3)"
if [ ! -f "$KS" ]; then
  keytool -genkeypair -keystore "$KS" -alias "$KS_ALIAS" -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass "$KS_PASS" -keypass "$KS_PASS" -dname "CN=Aster, OU=Pet, O=Laevatain, L=Local, ST=Local, C=CN" 2>&1 | tail -1
fi
$BT/apksigner sign --ks "$KS" --ks-pass pass:"$KS_PASS" --key-pass pass:"$KS_PASS" --ks-key-alias "$KS_ALIAS" \
  --min-sdk-version 26 --max-sdk-version 34 \
  --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true --v4-signing-enabled false \
  --out $OUT/$APK_NAME $OUT/aligned.apk 2>&1 | tail -2

echo "[verify]"
# 用 21 验证，确认 v1/v2/v3 三种签名都真实存在（安装时 26+ 只用 v2/v3）
$BT/apksigner verify --verbose --min-sdk-version 21 $OUT/$APK_NAME 2>&1 | head -6
V1=$($BT/apksigner verify --min-sdk-version 21 $OUT/$APK_NAME >/dev/null 2>&1 && echo ok || echo fail)
echo "signature check: $V1"
ls -la $OUT/$APK_NAME
echo DONE

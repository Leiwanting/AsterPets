#!/bin/bash
# ============================================================
# 下载构建所需的第三方依赖
#
# 用法：bash tools/fetch-deps.sh
#
# 下载内容：
#   libs/commons-compress-1.12.jar   解压 zip/7z/tar/gz/bz2/xz
#   libs/xz-1.9.jar                  xz 支持
#   libs/slf4j-api-1.7.36.jar        commons-compress 的日志接口
#   libs/junrar-android.jar          RAR / RAR5 支持（Android 适配版）
#   tools/r8.jar                     R8 编译器（压缩 + dex）
# ============================================================
set -e
cd "$(dirname "$0")/.."

MAVEN=https://repo1.maven.org/maven2
mkdir -p libs tools

fetch() {
  local url="$1" out="$2" name="$3"
  if [ -f "$out" ]; then
    echo "  [跳过] $name 已存在"
    return 0
  fi
  echo "  [下载] $name"
  if ! curl -sS -L --max-time 300 -o "$out.tmp" "$url"; then
    echo "  !! 下载失败: $url"
    rm -f "$out.tmp"
    return 1
  fi
  mv "$out.tmp" "$out"
}

echo "== 下载 Java 依赖 =="
fetch "$MAVEN/org/apache/commons/commons-compress/1.12/commons-compress-1.12.jar" \
      libs/commons-compress-1.12.jar "commons-compress 1.12" || true

fetch "$MAVEN/org/tukaani/xz/1.9/xz-1.9.jar" \
      libs/xz-1.9.jar "xz 1.9" || true

fetch "$MAVEN/org/slf4j/slf4j-api/1.7.36/slf4j-api-1.7.36.jar" \
      libs/slf4j-api-1.7.36.jar "slf4j-api 1.7.36" || true

# junrar 官方版依赖 java.nio.file（Android 5 没有），需要用 Android 适配版。
# 这里优先从项目的 Release 下载；失败则提示手动放置。
if [ ! -f libs/junrar-android.jar ]; then
  echo "  [提示] junrar-android.jar 需要 Android 适配版"
  echo "         官方 junrar 依赖 java.nio.file，Android 8+ 可直接用官方版："
  echo "         $MAVEN/com/github/junrar/junrar/7.5.5/junrar-7.5.5.jar"
  fetch "$MAVEN/com/github/junrar/junrar/7.5.5/junrar-7.5.5.jar" \
        libs/junrar-android.jar "junrar 7.5.5（官方版）" || true
fi

echo "== 下载 R8 =="
fetch "https://storage.googleapis.com/r8-releases/raw/main/r8.jar" \
      tools/r8.jar "R8" || true

echo
echo "== 检查结果 =="
ok=1
for f in libs/commons-compress-1.12.jar libs/xz-1.9.jar libs/slf4j-api-1.7.36.jar \
         libs/junrar-android.jar tools/r8.jar; do
  if [ -f "$f" ]; then
    echo "  ✓ $f ($(du -h "$f" | cut -f1))"
  else
    echo "  ✗ $f 缺失"
    ok=0
  fi
done

if [ $ok -eq 0 ]; then
  echo
  echo "部分依赖缺失，请手动下载放到对应位置。"
  exit 1
fi
echo
echo "全部依赖就绪，现在可以运行 bash build.sh"

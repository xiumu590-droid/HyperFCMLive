#!/bin/bash
# HyperOS_FCM_Live (OS4 适配版) 离线构建脚本
# 依赖已全部缓存在本机；离线也能构建（--offline）。
set -e
cd "$(dirname "$0")"
export JAVA_HOME=/root/workspace/jdk21
export PATH=$JAVA_HOME/bin:$PATH
export ANDROID_HOME=/root/workspace/android-sdk
export ANDROID_SDK_ROOT=$ANDROID_HOME

OFFLINE=""
# 网络不可用时加 --offline（依赖都已在 ~/.gradle/caches）
if ! timeout 5 python3 -c "import urllib.request;urllib.request.urlopen('https://dl.google.com',timeout=4)" 2>/dev/null; then
  OFFLINE="--offline"
fi

./gradlew $OFFLINE --no-daemon \
  -Pandroid.aapt2FromMavenOverride=/root/workspace/x86root/bin/aapt2 \
  assembleDebug assembleRelease

echo "=== 产物 ==="
ls -la HyperFCMLive/build/outputs/apk/*/*.apk

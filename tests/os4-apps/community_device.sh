#!/usr/bin/env bash
# 用 JDK 17 以上版本核对社区机型字段。只在主机执行，不连接设备。
set -euo pipefail
here="$(cd -- "$(dirname -- "$0")" && pwd)"
lib="$here/../../library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook"
tmp="$(mktemp -d)"
mkdir -p "$tmp/community"
trap 'rm -f -- "$tmp"/community/*.class "$tmp/DeviceModify.java"; rmdir -- "$tmp/community" "$tmp"' EXIT
grep -Fq 'initHook(new DeviceModify(), PrefsBridge.getBoolean("community_device_modify"))' "$lib/app/Community.java"
# 仅将依赖替换为同名本地替身。保留完整的配置处理、条件分支与回调。
sed -e '/^package /d' -e '/^import /d' -e '1i package community;\nimport java.lang.reflect.Method;' \
    "$lib/rules/community/DeviceModify.java" > "$tmp/DeviceModify.java"
javac --release 17 -encoding UTF-8 -d "$tmp" "$tmp/DeviceModify.java" "$here/CommunityDeviceTest.java"
java -ea -cp "$tmp" community.CommunityDeviceTest

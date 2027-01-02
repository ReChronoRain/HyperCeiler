#!/usr/bin/env bash
# SPDX-License-Identifier: AGPL-3.0-or-later
# 在主机上核对微信手动翻译范围、两版小爱接口和设置资源。
set -euo pipefail
cd "$(dirname "$0")"
src=../../library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/voiceassist
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT

# 仅声明两版语言类型，避免随仓库保存第三方组件。
printf 'package zq1\nclass h\n' > "$work/zq1.kt"
printf 'package zs0\nclass f\n' > "$work/zs0.kt"
"${KOTLINC:-kotlinc}" "$work/zq1.kt" "$work/zs0.kt" PolicyTest.kt WeChatApiTest.kt ResourceTest.kt \
    "$src/WeChatTranslationPolicy.kt" "$src/WeChatTranslationApi.kt" -include-runtime -d "$work/test.jar"
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -jar "$work/test.jar"

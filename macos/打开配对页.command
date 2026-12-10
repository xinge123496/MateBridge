#!/bin/bash
set -eu
page="$HOME/Library/Application Support/MateBridge/.pairing/配对.html"
if ! /bin/launchctl print "gui/$(id -u)/io.github.matebridge.host" >/dev/null 2>&1 || [[ ! -s "$page" ]]; then
    echo "请先运行「安装并启动.command」，等待配对页生成。"; exit 1
fi
/usr/bin/open "$page"

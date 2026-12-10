#!/bin/bash
set -euo pipefail
umask 077
cd "$(dirname "$0")"
if [[ "$(uname -m)" != "arm64" || "$(sw_vers -productVersion | cut -d. -f1)" -lt 13 ]]; then
    echo "此包适用于运行 macOS 13 或更高版本的 Apple 芯片 Mac。"; exit 1
fi
case "${1:-}" in ""|--no-open) ;; *) echo "用法：安装并启动.command [--no-open]"; exit 1;; esac
base="$HOME/Library/Application Support/MateBridge"
mkdir -p "$base/releases"
if [[ -f "$HOME/Library/LaunchAgents/local.matebridge.host.plist" ]]; then
    echo "此账户已有桌面版 MateBridge。请使用原安装的配对页面，已有的服务和密钥会继续使用。"; exit 1
fi
echo "正在校验安装文件…"
(cd 支持文件 && /usr/bin/shasum -a 256 -c SHA256SUMS >/dev/null)
stage=$(/usr/bin/mktemp -d "$base/releases/0.7.0.XXXXXXXX")
cleanup() {
    if [[ -d "$stage" && ! "$stage" -ef "$base/current" ]]; then /bin/rm -rf "$stage"; fi
}
trap cleanup EXIT
/usr/bin/tar -xzf 支持文件/deps/python.tar.gz -C "$stage"
export PYTHONNOUSERSITE=1
"$stage/python/bin/python3" -I 支持文件/install.py "$PWD/支持文件" "$stage" "$@"

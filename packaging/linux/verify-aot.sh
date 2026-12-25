#!/usr/bin/env bash
set -euo pipefail

# 解包最终安装包并以严格模式启动，确认 AOT 缓存在安装后仍然有效
DEB_PATH="${1:-}"
APPIMAGE_PATH="${2:-}"

if [ ! -f "$DEB_PATH" ] || [ ! -f "$APPIMAGE_PATH" ]; then
  echo "用法: $0 <deb路径> <AppImage路径>" >&2
  exit 1
fi

DEB_PATH="$(realpath "$DEB_PATH")"
APPIMAGE_PATH="$(realpath "$APPIMAGE_PATH")"
WORK_DIR="$(mktemp -d)"
trap 'rm -rf "$WORK_DIR"' EXIT

probe() {
  if ! JAVA_TOOL_OPTIONS="-XX:AOTMode=on" "$2" --aot-probe; then
    echo "$1 安装后 AOT 缓存失效" >&2
    exit 1
  fi
  echo "$1 安装后 AOT 缓存有效"
}

dpkg-deb -x "$DEB_PATH" "$WORK_DIR/deb"
probe deb "$WORK_DIR/deb/opt/melodia/bin/Melodia"

chmod +x "$APPIMAGE_PATH"
(cd "$WORK_DIR" && "$APPIMAGE_PATH" --appimage-extract > /dev/null)
probe AppImage "$WORK_DIR/squashfs-root/usr/lib/melodia/bin/Melodia"

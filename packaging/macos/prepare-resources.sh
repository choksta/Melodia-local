#!/bin/bash
set -euo pipefail

archive=$1
icon=$2
out=$3
arch=$4

case "$arch" in
    arm64|x86_64) ;;
    *) echo "不支持的架构：$arch" >&2; exit 1 ;;
esac

rm -rf "$out/lib" "$out/Melodia.iconset"
mkdir -p "$out/lib" "$out/Melodia.iconset"

# libfftools-ffi 与 libvorbisfile 未被保留的 dylib 引用；其余库均被 libavcodec/libavfilter/libavformat 直接链接
tar -xzf "$archive" --exclude='*/libfftools-ffi.dylib' --exclude='*/libvorbisfile.dylib' -C "$out/lib" --strip-components=1

# 将第三方构建目录替换为相对搜索路径，避免依赖开发机
for lib in libmpv libfreetype; do
    file="$out/lib/$lib.dylib"
    flags=()
    while read -r rpath; do
        if [[ "$rpath" == /nix/store/* ]]; then
            flags+=(-delete_rpath "$rpath")
        fi
    done < <(otool -l "$file" | awk '/cmd LC_RPATH/ {getline; getline; print $2}')
    install_name_tool ${flags[@]+"${flags[@]}"} -add_rpath @loader_path "$file"
    codesign --force --sign - "$file"
done

# 系统播放卡片、媒体键与深浅色监听
source_dir="$(dirname "$0")/../../desktopApp/native-src/macos"
xcrun clang -fobjc-arc -dynamiclib -arch "$arch" -mmacosx-version-min=12.0 -O2 \
    -framework Foundation -framework AppKit -framework MediaPlayer \
    -install_name @rpath/libmelodia_macos.dylib \
    "$source_dir/MacOsBridge.m" -o "$out/lib/libmelodia_macos.dylib"
codesign --force --sign - "$out/lib/libmelodia_macos.dylib"

# 沿用桌面端的图标
for size in 16 32 128 256 512; do
    sips -z "$size" "$size" "$icon" --out "$out/Melodia.iconset/icon_${size}x${size}.png" >/dev/null
    double=$((size * 2))
    sips -z "$double" "$double" "$icon" --out "$out/Melodia.iconset/icon_${size}x${size}@2x.png" >/dev/null
done
iconutil -c icns "$out/Melodia.iconset" -o "$out/Melodia.icns"

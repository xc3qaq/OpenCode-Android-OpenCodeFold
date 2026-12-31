#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
source scripts/common.sh

mode="${1:-debug}"
if [[ "$mode" == "-h" || "$mode" == "--help" || "$mode" == "help" ]]; then
    exec bash scripts/build.sh help
fi
if [[ $# -gt 1 ]]; then
    echo "未知多余参数: ${*:2}（用法见 .\build.cmd --help）" >&2
    exit 1
fi

ensure_windows_symlinks "$PWD"
require_jdk17
require_commands make patch curl python3 tar bsdtar gzip zstd sha256sum git
if [[ "$mode" == "test" ]]; then
    require_commands node
fi

resolve_sdk_dir "$PWD"
ensure_android_sdk_components "$ANDROID_HOME" false

work="$PWD/.native"
mkdir -p "$work"

if [[ "$mode" == "test" ]] && \
    [[ -f "$work/apk/lib/arm64-v8a/libopencode_desktop.so" ]] && \
    [[ -f "$work/apk/assets/tools.tgz" ]] && \
    [[ -d "$work/rune/crates/rune/android/src/main/java" ]]; then
    export PATH="$JAVA_HOME/bin:$PATH"
    exec bash scripts/build.sh test
fi

require_commands rustup.exe cargo.exe

if [[ -n "${ANDROID_NDK_HOME:-}" ]]; then
    export ANDROID_NDK_HOME="$(to_posix_path "$ANDROID_NDK_HOME")"
else
    detected_ndk=$(find_sdk_ndk_28 "$ANDROID_HOME")
    if [[ -n "$detected_ndk" ]]; then
        export ANDROID_NDK_HOME="$detected_ndk"
    else
        export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/28.2.13676358"
    fi
fi

export NDK_BIN="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/windows-x86_64/bin"
if [[ ! -x "$NDK_BIN/clang.exe" ]]; then
    echo "缺少 Android NDK r28 工具链: $NDK_BIN/clang.exe（请安装 ndk;28.2.13676358 或设置 ANDROID_NDK_HOME）" >&2
    exit 1
fi

export PATH="$JAVA_HOME/bin:$NDK_BIN:$PATH"
export RUSTUP_HOME="$work/rustup" CARGO_HOME="$work/cargo"
export RUSTUP_TOOLCHAIN="1.101.0-x86_64-pc-windows-msvc"

if ! rustup.exe toolchain list | grep -q "^${RUSTUP_TOOLCHAIN}"; then
    rustup.exe toolchain install "$RUSTUP_TOOLCHAIN" --no-self-update --profile minimal --target aarch64-linux-android
elif ! rustup.exe target list --installed --toolchain "$RUSTUP_TOOLCHAIN" | grep -qx "aarch64-linux-android"; then
    rustup.exe target add --toolchain "$RUSTUP_TOOLCHAIN" aarch64-linux-android
fi

exec bash scripts/build.sh "$mode"

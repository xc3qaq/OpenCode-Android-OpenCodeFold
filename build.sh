#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
source scripts/common.sh

mode="${1:-debug}"
if [[ "$mode" == "-h" || "$mode" == "--help" || "$mode" == "help" ]]; then
    exec bash scripts/build.sh help
fi
if [[ $# -gt 1 ]]; then
    echo "未知多余参数: ${*:2}（用法见 ./build.sh --help）" >&2
    exit 1
fi

require_jdk17
require_commands java javac python3 curl tar bsdtar gzip unzip patch make zstd sha256sum git
if [[ "$mode" == "test" ]]; then
    require_commands node
fi

resolve_sdk_dir "$PWD"
ensure_android_sdk_components "$ANDROID_HOME" true

root_dir="$PWD"
work="$root_dir/.native"
mkdir -p "$work"

if [[ "$mode" == "test" ]] && \
    [[ -f "$work/apk/lib/arm64-v8a/libopencode_desktop.so" ]] && \
    [[ -f "$work/apk/assets/tools.tgz" ]] && \
    [[ -d "$work/rune/crates/rune/android/src/main/java" ]]; then
    export PATH="$JAVA_HOME/bin:$PATH"
    exec bash scripts/build.sh test
fi

if [[ -n "${ANDROID_NDK_HOME:-}" ]]; then
    if [[ ! -d "$ANDROID_NDK_HOME" ]]; then
        echo "ANDROID_NDK_HOME 目录不存在: $ANDROID_NDK_HOME" >&2
        exit 1
    fi
else
    detected_ndk=$(find_sdk_ndk_28 "$ANDROID_HOME")
    if [[ -n "$detected_ndk" ]]; then
        export ANDROID_NDK_HOME="$detected_ndk"
    else
        export ANDROID_NDK_HOME="$work/android-ndk-r28c"
    fi
fi

export RUSTUP_HOME="$work/rustup" CARGO_HOME="$work/cargo"
export RUSTUP_TOOLCHAIN="1.101.0"
export PATH="$CARGO_HOME/bin:$JAVA_HOME/bin:$PATH"

(
    cd "$work"
    source "$root_dir/scripts/fetch.sh"
    if [[ ! -d "$ANDROID_NDK_HOME" ]]; then
        fetch https://dl.google.com/android/repository/android-ndk-r28c-linux.zip ndk.zip dfb20d396df28ca02a8c708314b814a4d961dc9074f9a161932746f815aa552f
        unzip -qo ndk.zip
    fi
    if [[ ! -x "$CARGO_HOME/bin/cargo" ]]; then
        fetch https://static.rust-lang.org/rustup/archive/1.29.4/x86_64-unknown-linux-gnu/rustup-init rustup-init dd881cd289f588cae10e098b675fe77e2dc66cba7246a2ef2381f33a0f363c13
        chmod +x rustup-init
        ./rustup-init -y --no-modify-path --profile minimal --default-toolchain "$RUSTUP_TOOLCHAIN" --target aarch64-linux-android
    fi
)

if ! "$CARGO_HOME/bin/rustup" toolchain list | grep -q "^${RUSTUP_TOOLCHAIN}"; then
    "$CARGO_HOME/bin/rustup" toolchain install "$RUSTUP_TOOLCHAIN" --no-self-update --profile minimal --target aarch64-linux-android
elif ! "$CARGO_HOME/bin/rustup" target list --installed --toolchain "$RUSTUP_TOOLCHAIN" | grep -qx "aarch64-linux-android"; then
    "$CARGO_HOME/bin/rustup" target add --toolchain "$RUSTUP_TOOLCHAIN" aarch64-linux-android
fi

exec bash scripts/build.sh "$mode"

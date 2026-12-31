#!/bin/bash

is_windows_msys() {
    [[ "${OSTYPE:-}" == msys* || "${OSTYPE:-}" == cygwin* || "$(uname -s)" == MINGW* || "$(uname -s)" == MSYS* ]]
}

to_posix_path() {
    local p="${1:-}"
    [[ -n "$p" ]] || return 0
    if is_windows_msys && command -v cygpath >/dev/null 2>&1; then
        cygpath -u "$p"
    else
        printf '%s\n' "$p"
    fi
}

build_jobs() {
    if [[ -n "${CARGO_BUILD_JOBS:-}" ]]; then
        printf '%s\n' "$CARGO_BUILD_JOBS"
        return
    fi
    local n=4
    if command -v nproc >/dev/null 2>&1; then
        n=$(nproc)
    fi
    if (( n > 6 )); then
        n=6
    fi
    printf '%s\n' "$n"
}

require_commands() {
    local missing=()
    local cmd
    for cmd in "$@"; do
        command -v "$cmd" >/dev/null 2>&1 || missing+=("$cmd")
    done
    if (( ${#missing[@]} > 0 )); then
        echo "缺少必需工具: ${missing[*]}（请检查 guide/build.md）" >&2
        return 1
    fi
}

is_jdk17_home() {
    local dir="$1"
    [[ -x "$dir/bin/javac" ]] || return 1
    local version_line
    version_line=$("$dir/bin/javac" -version 2>&1 | head -n 1 || true)
    [[ "$version_line" =~ (^|[[:space:]])17(\.|$|[[:space:]]) ]]
}

require_jdk17() {
    local java_home="${JAVA_HOME:-}"
    if [[ -n "$java_home" ]]; then
        java_home=$(to_posix_path "$java_home")
        if [[ ! -x "$java_home/bin/javac" ]]; then
            echo "JAVA_HOME 无效（未找到 $java_home/bin/javac），请配置 JDK 17" >&2
            return 1
        fi
        if ! is_jdk17_home "$java_home"; then
            local ver
            ver=$("$java_home/bin/javac" -version 2>&1 | head -n 1 || true)
            echo "当前 JAVA_HOME 为 '$ver'，本项目要求 JDK 17" >&2
            return 1
        fi
        export JAVA_HOME="$java_home"
        return 0
    fi

    if command -v javac >/dev/null 2>&1; then
        local javac_bin
        javac_bin=$(readlink -f "$(command -v javac)" 2>/dev/null || command -v javac)
        local candidate
        candidate=$(dirname "$(dirname "$javac_bin")")
        if is_jdk17_home "$candidate"; then
            export JAVA_HOME="$candidate"
            return 0
        fi
    fi

    echo "请设置 JAVA_HOME 指向 JDK 17" >&2
    return 1
}

read_local_sdk_dir() {
    local prop_file="$1"
    [[ -f "$prop_file" ]] || return 0
    local raw
    raw=$(sed -n 's/^sdk\.dir=//p' "$prop_file" | tr -d '\r' | tail -n 1)
    [[ -n "$raw" ]] || return 0
    raw=${raw//\\:/:}
    raw=${raw//\\\\/\\}
    to_posix_path "$raw"
}

resolve_sdk_dir() {
    local root_dir="$1"
    local sdk_dir="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
    if [[ -n "$sdk_dir" ]]; then
        sdk_dir=$(to_posix_path "$sdk_dir")
    else
        sdk_dir=$(read_local_sdk_dir "$root_dir/local.properties")
    fi
    if [[ -z "$sdk_dir" || ! -d "$sdk_dir" ]]; then
        echo "请设置 ANDROID_HOME 或在 local.properties 中指定有效的 sdk.dir" >&2
        return 1
    fi
    export ANDROID_HOME="$sdk_dir"
    export ANDROID_SDK_ROOT="$sdk_dir"
}

ensure_android_sdk_components() {
    local sdk_dir="$1"
    local auto_install="${2:-false}"
    local jar="$sdk_dir/platforms/android-37.1/android.jar"
    local build_tools="$sdk_dir/build-tools/36.0.0"
    if [[ -f "$jar" && -d "$build_tools" ]]; then
        return 0
    fi
    if [[ "$auto_install" == "true" ]]; then
        local sdkmanager_bin
        sdkmanager_bin=$(find "$sdk_dir/cmdline-tools" -type f -name "sdkmanager" 2>/dev/null | sort | tail -n 1 || true)
        if [[ -n "$sdkmanager_bin" ]]; then
            printf 'y\n%.0s' {1..50} | JAVA_HOME="$JAVA_HOME" "$sdkmanager_bin" --sdk_root="$sdk_dir" --licenses >/dev/null || true
            JAVA_HOME="$JAVA_HOME" "$sdkmanager_bin" --sdk_root="$sdk_dir" "platforms;android-37.1" "build-tools;36.0.0"
            return 0
        fi
    fi
    echo "Android SDK 缺少 platforms;android-37.1 或 build-tools;36.0.0（当前 SDK: $sdk_dir）" >&2
    return 1
}

find_sdk_ndk_28() {
    local sdk_dir="$1"
    [[ -d "$sdk_dir/ndk" ]] || return 0
    find "$sdk_dir/ndk" -mindepth 1 -maxdepth 1 -type d -name "28.*" 2>/dev/null | sort | tail -n 1 || true
}

ensure_windows_symlinks() {
    local root_dir="$1"
    export MSYS=winsymlinks:nativestrict
    mkdir -p "$root_dir/tmp"
    local probe_dir
    probe_dir=$(mktemp -d -p "$root_dir/tmp" symlinks-XXXXXX)
    local ok=0
    if ln -s "$probe_dir" "$probe_dir/link" 2>/dev/null && [[ -L "$probe_dir/link" ]]; then
        ok=1
    fi
    rm -rf "$probe_dir"
    if (( ok == 0 )); then
        echo "当前 Windows 账户无法创建符号链接，请开启「Windows 开发人员模式」（见 guide/build.md）" >&2
        return 1
    fi
}

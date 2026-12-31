#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
source scripts/common.sh

mode="${1:-debug}"
usage() {
    cat <<'EOF'
用法:
  Linux:   ./build.sh [debug|release|prepare|test|help]
  Windows: .\build.cmd [debug|release|prepare|test|help]

模式:
  debug    准备依赖、编译桌面引擎并构建签名调试包（默认）
  release  准备依赖、编译桌面引擎、构建 Release 包并做 16KB 页对齐校验
           若同时设置 RELEASE_KEYSTORE 与 RELEASE_ALIAS，则自动签名并生成 .sha256
  prepare  仅拉取上游源码、打补丁、编译 tawcroot 并生成运行环境工具包
  test     运行 JS 桥接测试与 Android 端口单元测试（io.github.xc3qaq.opencodefold.port.*）
  help     显示此帮助信息

常用环境变量:
  JAVA_HOME          JDK 17 根目录
  ANDROID_HOME       Android SDK 根目录（也可通过 local.properties 的 sdk.dir 指定）
  ANDROID_NDK_HOME   Android NDK r28 目录（可选，默认自动探测或下载 r28c）
  OC_VERSION_NAME    应用版本名（默认 1.0.0-alpha）
  OC_VERSION_CODE    应用版本号（默认 2031）
  CARGO_BUILD_JOBS   Rust / C 并行编译数（默认不超过 6）
  OC_CARGO_PROFILE   设为 release 时使用 cargo --release（默认按 strip 后 dev 配置编译）
  RELEASE_KEYSTORE   Release 签名密钥库路径（可选）
  RELEASE_ALIAS      Release 签名密钥别名（可选）
EOF
}

case "$mode" in
    -h|--help|help)
        usage
        exit 0
        ;;
    debug|release|prepare|test)
        ;;
    *)
        echo "不支持的构建模式: $mode（可选: debug, release, prepare, test）" >&2
        exit 1
        ;;
esac

work="$PWD/.native"
mkdir -p "$work"

prepare_inputs=(scripts/prepare.sh scripts/fetch.sh scripts/android.patch scripts/tls.py scripts/runtime.sh scripts/tools.py android/src/main/assets/runtime.json)
runtime_inputs=(scripts/runtime.sh scripts/tools.py android/src/main/assets/runtime.json)

inputs_hash() {
    sha256sum "$@" | sha256sum | cut -d ' ' -f1
}

refresh_runtime() {
    local stamp="$work/runtime-inputs.sha256"
    local cur
    cur=$(inputs_hash "${runtime_inputs[@]}")
    if [[ ! -s "$work/apk/assets/runtime-hashes.json" ]] || \
        [[ ! -s "$work/apk/assets/tools.tgz" ]] || \
        [[ ! -f "$stamp" ]] || \
        [[ "$(cat "$stamp")" != "$cur" ]] || \
        ! cmp -s android/src/main/assets/runtime.json "$work/apk/assets/runtime.json"; then
        bash scripts/runtime.sh
        printf '%s\n' "$cur" > "$stamp"
    fi
}

run_tests() {
    require_commands node
    node --test android/src/test/js/*.test.mjs
    ./gradlew :app:testDebugUnitTest --tests 'io.github.xc3qaq.opencodefold.port.*'
}

if [[ "$mode" == "test" ]] && \
    [[ -f "$work/apk/lib/arm64-v8a/libopencode_desktop.so" ]] && \
    [[ -f "$work/apk/assets/tools.tgz" ]] && \
    [[ -d "$work/rune/crates/rune/android/src/main/java" ]]; then
    refresh_runtime
    run_tests
    exit 0
fi

if is_windows_msys; then
    ndk_bin="${NDK_BIN:-$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/windows-x86_64/bin}"
    if [[ ! -x "$ndk_bin/clang.exe" ]]; then
        echo "未找到 Windows NDK 工具链: $ndk_bin/clang.exe" >&2
        exit 1
    fi
    export PATH="$ndk_bin:$PATH"
    export CC_aarch64_linux_android="$ndk_bin/clang.exe"
    export CXX_aarch64_linux_android="$ndk_bin/clang++.exe"
    export CFLAGS_aarch64_linux_android="--target=aarch64-linux-android30"
    export CXXFLAGS_aarch64_linux_android="$CFLAGS_aarch64_linux_android"
    export CARGO_TARGET_AARCH64_LINUX_ANDROID_RUSTFLAGS="-C link-arg=$CFLAGS_aarch64_linux_android"
    target_clang="$work/target-clang"
    printf '%s\n' '#!/bin/bash' "cygpath -u \"\$(\"$ndk_bin/clang.exe\" --target=aarch64-linux-android30 \"\$@\")\"" > "$target_clang"
    chmod +x "$target_clang"
else
    ndk_bin="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin"
    if [[ ! -x "$ndk_bin/aarch64-linux-android30-clang" ]]; then
        echo "未找到 Linux NDK 工具链: $ndk_bin/aarch64-linux-android30-clang" >&2
        exit 1
    fi
    export PATH="$ndk_bin:$PATH"
    export CC_aarch64_linux_android="aarch64-linux-android30-clang"
    export CXX_aarch64_linux_android="aarch64-linux-android30-clang++"
    target_clang=$(command -v "$CC_aarch64_linux_android")
fi

export AR_aarch64_linux_android="llvm-ar"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$CC_aarch64_linux_android"

export CARGO_TARGET_DIR="$work/target"
if [[ ! -d "$CARGO_TARGET_DIR" && -d "$work/opencode/packages/desktop/target" ]]; then
    mv "$work/opencode/packages/desktop/target" "$CARGO_TARGET_DIR"
fi

prepare_stamp="$work/prepare-inputs.sha256"
prepare_hash=$(inputs_hash "${prepare_inputs[@]}")
if [[ ! -f "$work/opencode/packages/desktop/Cargo.toml" ]] || \
    [[ ! -f "$work/rune/scripts/check_android_so.py" ]] || \
    [[ ! -f "$work/apk/assets/tools.tgz" ]] || \
    [[ ! -f "$work/apk/lib/arm64-v8a/libtawcroot.so" ]] || \
    [[ ! -f "$prepare_stamp" ]] || \
    [[ "$(cat "$prepare_stamp")" != "$prepare_hash" ]]; then
    bash scripts/prepare.sh
    printf '%s\n' "$prepare_hash" > "$prepare_stamp"
    printf '%s\n' "$(inputs_hash "${runtime_inputs[@]}")" > "$work/runtime-inputs.sha256"
else
    refresh_runtime
fi

if [[ "$mode" == "prepare" ]]; then
    exit 0
fi

export GHOSTTY_VT_CACHE_DIR="$work/ghostty" ZIG_GLOBAL_CACHE_DIR="$work/zig-cache"
export CARGO_PROFILE_DEV_DEBUG=0 CARGO_INCREMENTAL=0
export CARGO_BUILD_JOBS="${CARGO_BUILD_JOBS:-$(build_jobs)}"

desktop="$work/opencode/packages/desktop"
cargo_args=(build -p opencode-desktop --lib --no-default-features --features browser --target aarch64-linux-android)
cargo_profile_dir="debug"
if [[ "${OC_CARGO_PROFILE:-}" == "release" ]]; then
    cargo_args+=(--release)
    cargo_profile_dir="release"
fi

(cd "$desktop" && cargo "${cargo_args[@]}")

lib="libopencode_desktop.so"
built_so="$CARGO_TARGET_DIR/aarch64-linux-android/$cargo_profile_dir/$lib"
python3 "$work/rune/scripts/check_android_so.py" \
    --so "$built_so" \
    --clang "$target_clang" \
    --nm "$(command -v llvm-nm)" \
    --readelf "$(command -v llvm-readelf)" \
    --require-symbol JNI_OnLoad \
    --max-tls-keys 24
llvm-strip --strip-unneeded -o "$work/apk/lib/arm64-v8a/$lib" "$built_so"

if [[ "$mode" == "test" ]]; then
    run_tests
    exit 0
fi

bash scripts/apk.sh "$mode"

#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
source scripts/common.sh

mode="${1:-debug}"
version="${OC_VERSION_NAME:-1.0.0-alpha}"
work="$PWD/.native"
mkdir -p "$work/apk" build

if [[ "$mode" == "debug" ]]; then
    mkdir -p .android
    key="$PWD/.android/debug.keystore"
    if [[ ! -f "$key" ]]; then
        keytool -genkeypair -noprompt -keystore "$key" -storepass android -keypass android \
            -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=OpenCode Debug"
    fi
    ./gradlew :app:assembleDebug
    out_apk="build/OpenCodeFold-v${version}-arm64-v8a-debug.apk"
    cp mobile/app/build/outputs/apk/debug/app-debug.apk "$work/apk/signed.apk"
    cp "$work/apk/signed.apk" "$out_apk"
    echo "Debug APK 已生成: $out_apk"
    exit 0
fi

if [[ "$mode" == "release" ]]; then
    ./gradlew :app:assembleRelease
    unsigned_src="mobile/app/build/outputs/apk/release/app-release-unsigned.apk"
    unsigned_out="build/OpenCodeFold-v${version}-arm64-v8a-unsigned.apk"
    cp "$unsigned_src" "$unsigned_out"

    mapping_src="mobile/app/build/outputs/mapping/release/mapping.txt"
    if [[ -f "$mapping_src" ]]; then
        cp "$mapping_src" "build/OpenCodeFold-v${version}-mapping.txt"
    fi

    resolve_sdk_dir "$PWD"
    tools="$ANDROID_HOME/build-tools/36.0.0"
    "$tools/zipalign" -c -P 16 4 "$unsigned_out"

    if [[ -n "${RELEASE_KEYSTORE:-}" && -n "${RELEASE_ALIAS:-}" ]]; then
        ks_path=$(to_posix_path "$RELEASE_KEYSTORE")
        if [[ ! -f "$ks_path" ]]; then
            echo "未找到 Release 密钥库: $ks_path" >&2
            exit 1
        fi
        ks_arg="$ks_path"
        apksigner_bin="$tools/apksigner"
        if is_windows_msys; then
            ks_arg=$(cygpath -w "$ks_path")
            if [[ -f "$tools/apksigner.bat" ]]; then
                apksigner_bin="$tools/apksigner.bat"
            fi
        fi
        signed_out="build/OpenCodeFold-v${version}-arm64-v8a.apk"
        sign_args=(sign --ks "$ks_arg" --ks-key-alias "$RELEASE_ALIAS" --out "$signed_out")
        if [[ -n "${RELEASE_KS_PASS:-}" ]]; then
            sign_args+=(--ks-pass "env:RELEASE_KS_PASS")
        fi
        if [[ -n "${RELEASE_KEY_PASS:-}" ]]; then
            sign_args+=(--key-pass "env:RELEASE_KEY_PASS")
        fi
        "$apksigner_bin" "${sign_args[@]}" "$unsigned_out"
        "$apksigner_bin" verify --verbose --print-certs "$signed_out"
        "$tools/aapt" dump badging "$signed_out" | grep -E '^(package:|application-label:|native-code:)'
        (cd build && sha256sum "${signed_out##*/}" > "${signed_out##*/}.sha256")
        echo "已签名 Release APK: $signed_out"
    else
        echo "未签名 Release APK 已生成（16KB 对齐校验通过）: $unsigned_out"
    fi
    exit 0
fi

echo "scripts/apk.sh 不支持的模式: $mode" >&2
exit 1

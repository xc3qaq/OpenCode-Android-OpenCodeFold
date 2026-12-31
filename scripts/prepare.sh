#!/bin/bash
set -euo pipefail
root_dir=$(cd "$(dirname "$0")/.." && pwd)
cd "$root_dir"
source scripts/common.sh

mkdir -p .native
cd .native
source "$root_dir/scripts/fetch.sh"

fetch https://codeload.github.com/anomalyco/opencode/tar.gz/0bca64a044e2313bc4120aabb9b7eef995dcee1c opencode.tgz 320b15612a28c8e218cf9ff7ebb17127c6017576ff44a728e083296d988740b9
fetch https://codeload.github.com/anomalyco/rune/tar.gz/68bbb641ccfa3d4f0539004b57fbacc8cc7c52cd rune.tgz 293a0685623afcb275658c2c22672e08494761bf06678c8ef1befeba006a5569
fetch https://codeload.github.com/wmww/tawc/tar.gz/dbbb0028b95c229b61c32f65f5d3138e68b210e1 tawc.tgz fd5239f7bc72e36de7cbbceee1defe556f3ef87d89bf4b710f903dcaf24102c3
fetch https://github.com/BurntSushi/ripgrep/releases/download/16.0.0/ripgrep-16.0.0-aarch64-unknown-linux-gnu.tar.gz rg.tgz 0b0bddcfaf42be1f3c56bf929d70defd1a2d96f2577aecbd7029a3734ddb4740
fetch https://ports.ubuntu.com/ubuntu-ports/dists/noble/main/binary-arm64/Packages.xz main.xz 4a1901e6124fb0a111f5dffc8f5c14474f449e2ecfa71f2eaf0b29917edb53f9
fetch https://codeload.github.com/anomalyco/psychoscript/tar.gz/8e22e3f360341c831c7483b6fa3589da310fd180 psychoscript.tgz 8486305e85e22ff8b84adc6d2f842ee9806eca164dbc46aed19209f31e79ce7e

for repo in opencode rune tawc psychoscript; do
    rm -rf "$repo"
    mkdir -p "$repo"
    tar xf "$repo.tgz" --strip-components=1 -C "$repo"
done

patch -p0 < "$root_dir/scripts/android.patch"
python3 ../scripts/tls.py

mkdir -p apk/lib/arm64-v8a apk/assets
jobs=$(build_jobs)
if is_windows_msys; then
    make -C tawc/tawcroot -j"$jobs" ABI=aarch64 CC="clang.exe --target=aarch64-linux-android29" READELF=llvm-readelf STRIP=llvm-strip tawcroot
else
    make -C tawc/tawcroot -j"$jobs" ABI=aarch64 CC=aarch64-linux-android29-clang READELF=llvm-readelf STRIP=llvm-strip tawcroot
fi
cp tawc/build/tawcroot-aarch64/libtawcroot.so apk/lib/arm64-v8a/

bash "$root_dir/scripts/runtime.sh"

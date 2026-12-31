# OpenCode Fold 发布指南

## 构建与测试

在仓库根目录操作。按 [本地构建指南](build.md) 准备 Linux x86_64 或 Windows x64 构建环境（运行测试另需 Node.js 22 或更高版本）。构建脚本会自动拉取并准备 Rune 源码、原生库和运行资源。

Linux：

```bash
./build.sh test
./build.sh release
```

Windows (PowerShell)：

```powershell
.\build.cmd test
.\build.cmd release
```

默认版本为 `1.0.0-alpha`（`2031`）。后续发布时在构建前设置环境变量 `OC_VERSION_NAME` 和递增的 `OC_VERSION_CODE`。调试包使用独立包名和本地调试密钥，Release 默认输出未签名包 `build/OpenCodeFold-v<版本>-arm64-v8a-unsigned.apk`（含 R8 映射文件 `build/OpenCodeFold-v<版本>-mapping.txt`），并自动运行 `zipalign -c -P 16 4` 完成 16KB 页对齐校验。

## 签名与校验

使用保存在仓库外的正式密钥。设置 `RELEASE_KEYSTORE` 为密钥库路径、`RELEASE_ALIAS` 为密钥别名。如果在运行 `release` 前提前设置好这两个环境变量（以及可选的密码环境变量 `RELEASE_KS_PASS` / `RELEASE_KEY_PASS`），构建脚本会自动完成签名、证书校验、`aapt` 检查并生成 `.sha256` 校验文件：

```bash
export OC_VERSION_NAME=1.0.0
export OC_VERSION_CODE=2032
export RELEASE_KEYSTORE=/path/to/release.jks
export RELEASE_ALIAS=opencodefold
./build.sh release
```

如需对已生成的未签名包手动签名（Linux 示例）：

```bash
set -eu
tools="$ANDROID_HOME/build-tools/36.0.0"
unsigned="build/OpenCodeFold-v${OC_VERSION_NAME:-1.0.0-alpha}-arm64-v8a-unsigned.apk"
apk="build/OpenCodeFold-v${OC_VERSION_NAME:-1.0.0-alpha}-arm64-v8a.apk"
"$tools/zipalign" -c -P 16 4 "$unsigned"
"$tools/apksigner" sign --ks "$RELEASE_KEYSTORE" --ks-key-alias "$RELEASE_ALIAS" --out "$apk" "$unsigned"
"$tools/apksigner" verify --verbose --print-certs "$apk"
"$tools/aapt" dump badging "$apk" | grep -E '^(package:|application-label:|native-code:)'
(cd build && sha256sum "${apk##*/}" > "${apk##*/}.sha256")
```

## 发布前检查

- 核对应用名 OpenCode Fold、包名 `io.github.xc3qaq.opencodefold`、版本号、arm64-v8a 和签名证书指纹。
- 在测试设备验证全新安装、首次下载、两套界面切换、本机服务、通知、设备权限和桌面图标。已有正式版时验证覆盖升级及数据保留。
- 复核 [已知限制](README.md#使用限制)、[品牌](branding/README.md) 和 [第三方许可](../NOTICE.md)。自有代码授权另行确定。
- 发布说明列出系统要求、变更和已知问题。仅附签名 APK 与对应校验文件。私下保留 R8 映射文件、签名密钥和备份。

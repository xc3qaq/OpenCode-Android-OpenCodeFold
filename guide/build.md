# 本地构建

Linux 与 Windows x64 共享同一套规范化的构建入口与产物目录，无需 WSL、Docker 或项目预编译包。

## 统一构建命令

| 模式 | Linux x86_64 | Windows x64 (PowerShell) | 说明 |
| --- | --- | --- | --- |
| Debug（默认） | `./build.sh` 或 `./build.sh debug` | `.\build.cmd` 或 `.\build.cmd debug` | 准备依赖、编译桌面引擎并输出调试包 |
| Release | `./build.sh release` | `.\build.cmd release` | 输出 Release 包并校验 16KB 页对齐；配置签名变量时自动签名 |
| Test | `./build.sh test` | `.\build.cmd test` | 运行 JS 桥接测试与 `io.github.xc3qaq.opencodefold.port.*` 单元测试 |
| Prepare | `./build.sh prepare` | `.\build.cmd prepare` | 仅拉取并修补上游源码、编译 `tawcroot` 与运行环境工具包 |
| Help | `./build.sh --help` | `.\build.cmd --help` | 查看完整参数与环境变量说明 |

产物统一输出到仓库根目录的 `build/`：

- 调试包：`build/OpenCodeFold-v<版本>-arm64-v8a-debug.apk`
- Release 未签名包：`build/OpenCodeFold-v<版本>-arm64-v8a-unsigned.apk`（含 `build/OpenCodeFold-v<版本>-mapping.txt`）
- Release 已签名包（设置 `RELEASE_KEYSTORE` 与 `RELEASE_ALIAS` 时生成）：`build/OpenCodeFold-v<版本>-arm64-v8a.apk` 及 `.sha256`

> [!NOTE]
> 构建脚本在启动时会统一校验 JDK 17、Android SDK、NDK 与必需命令行工具。首次构建会自动缓存下载的上游源码、运行环境包和工具链至 `.native/`；当 `scripts/android.patch`、`scripts/tls.py`、`scripts/runtime.sh`、`scripts/tools.py` 或 `android/src/main/assets/runtime.json` 发生变更时，脚本会自动重跑准备流程。

## Windows x64

在 PowerShell 或 CMD 中从源码构建 ARM64 APK。编译使用 Windows 版 Rust、NDK 和 JDK，MSYS2 提供 Bash、Make 和打包工具。

1. 将项目放在较短、无空格的路径，例如 `C:\fold`。解压源码和打包运行库需要创建符号链接，请确保已启用 **Windows 开发人员模式**（脚本会在开始前自动检测权限）。
2. 安装 **JDK 17**、[Rustup](https://rustup.rs/) 和 Visual Studio Build Tools 的「使用 C++ 的桌面开发」工作负载（包含 MSVC x64 工具与 Windows SDK）。
3. 在 Android SDK Manager 中安装 `platforms;android-37.1`、`build-tools;36.0.0` 和 `ndk;28.2.13676358`（r28c）。
4. 安装 [MSYS2](https://www.msys2.org/)，在 MSYS2 终端安装以下工具：

```bash
pacman -S --needed make patch curl python bsdtar tar gzip zstd git
```

重新打开 PowerShell，在项目根目录按本机实际路径设置环境变量后运行（`ANDROID_HOME` 也可改为写入 `local.properties` 的 `sdk.dir`；`MSYS2_ROOT` 默认为 `C:\msys64`）：

```powershell
$env:JAVA_HOME = 'C:\Java\jdk-17'
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
.\build.cmd
```

脚本会自动检测 SDK 中的 NDK r28、按需安装 Rust `1.101.0-x86_64-pc-windows-msvc` 与 `aarch64-linux-android` 目标并编译。保留项目里的 `.android\debug.keystore` 以便调试包覆盖安装。

## Linux x86_64

在 Linux x86_64 上构建，需要 **JDK 17**、Android SDK（`platforms;android-37.1`、`build-tools;36.0.0`，缺且存在 `sdkmanager` 时脚本会自动接受许可并安装）、Node.js 22+（运行 `test` 时需要），以及以下系统命令：`python3`、`curl`、`tar`、`bsdtar`、`gzip`、`unzip`、`patch`、`make`、`zstd`、`sha256sum`、`git`。

设置 `JAVA_HOME` 和 `ANDROID_HOME`（或在 `local.properties` 写 `sdk.dir`）后运行：

```bash
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/path/to/android-sdk
./build.sh
adb install -r build/OpenCodeFold-v1.0.0-alpha-arm64-v8a-debug.apk
```

- NDK 会优先复用 `ANDROID_NDK_HOME` 或 SDK 中已安装的 `ndk/28.*`，未找到时自动下载 NDK r28c 到 `.native/`；Rust `1.101.0` 会自动隔离安装到 `.native/`。
- 保留本机 `.android/debug.keystore` 才能对调试包进行覆盖安装。
- Desktop 上游改动集中在 `scripts/android.patch` 和 `scripts/tls.py`，构建时应用到临时源码；Mobile 接入代码位于 `mobile/app` 与 `android/`。

## 常用环境变量

- `OC_VERSION_NAME` / `OC_VERSION_CODE`：覆盖默认版本 `1.0.0-alpha`（`2031`）。
- `ANDROID_NDK_HOME`：手动指定 NDK r28 路径。
- `CARGO_BUILD_JOBS`：限制或指定并行编译数（默认不超过 6）。
- `OC_CARGO_PROFILE=release`：可选在编译桌面引擎时启用 Cargo `--release`（默认沿用已验证的 `CARGO_PROFILE_DEV_DEBUG=0` + `llvm-strip`）。

## 目录结构

```
android/    启动器、OOBE、本地前台服务、设备工具桥接、双界面路由（标准 src/main 与 src/test 布局）
mobile/     官方 OpenCode Mobile 源码，统一由根目录 Gradle 构建
scripts/    双平台构建脚本、上游补丁与 TLS 适配
guide/      README 图文素材与开发/发布指南
licenses/   第三方许可证
```

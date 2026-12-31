<p align="center"><b>简体中文</b> · <a href="README.en.md">English</a></p>

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="guide/assets/hero-zh-dark.webp">
    <img src="guide/assets/hero-zh-light.webp" width="100%" alt="OpenCode Fold：把 OpenCode 装进口袋">
  </picture>
</p>

<p align="center"><b>OpenCode 的非官方 Android 移植版</b><br>在手机本地运行官方 Desktop（Rune）、Mobile 与 Linux ARM64 服务。</p>

<p align="center"><a href="#start"><b>安装与上手</b></a> · <a href="guide/build.md">从源码构建</a> · <a href="guide/README.md">架构与文档</a></p>

<br>

<h3 align="center">Desktop 与 Mobile，同在一个应用</h3>

<p align="center">Desktop 由 Rune 原生渲染，Mobile 原生并行；两者启动后同连本地回环服务，项目与会话实时同步。</p>

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="guide/assets/dual-splash-zh-dark.gif">
    <img src="guide/assets/dual-splash-zh-light.gif" width="100%" alt="OpenCode Desktop（Rune）与 OpenCode Mobile 双端冷启动像素字标绘制与同步进入界面动画">
  </picture>
</p>

<br>

<h3 align="center">装好就能选，长按图标随时切</h3>

<p align="center">首次引导最后一步可左右滑动预览双界面；日后只需长按桌面图标进入「设置 → 界面」，随时切回另一端。</p>

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="guide/assets/f-switch-zh-dark.webp">
    <img src="guide/assets/f-switch-zh-light.webp" width="100%" alt="长按桌面图标点设置、进入原生界面设置页选择 OpenCode Desktop 或 Mobile 的三步切换流程">
  </picture>
</p>

<br>

<h3 align="center">本地 Ubuntu 服务，免 Root 免 Termux</h3>

<p align="center">首次启动部署 ARM64 Ubuntu 24.04 与 OpenCode、Git、ripgrep，可选官方源或国内镜像并做 SHA-256 校验；服务仅监听 <code>127.0.0.1</code> 并使用每次安装独立生成的随机口令鉴权。</p>

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="guide/assets/f-runtime-zh-dark.webp">
    <img src="guide/assets/f-runtime-zh-light.webp" width="100%" alt="原生运行环境设置页、127.0.0.1 回环心跳卡片与本地运行特性标签">
  </picture>
</p>

<br>

<h3 align="center">手机与 Linux 容器直接互通文件</h3>

<p align="center">容器内通过 <code>/sdcard</code> 读写手机存储；Android 系统「文件」与外部编辑器也可经侧边栏「OpenCode Fold」入口直开 <code>/workspace</code> 工程目录。</p>

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="guide/assets/f-storage-zh-dark.webp">
    <img src="guide/assets/f-storage-zh-light.webp" width="100%" alt="Android 系统文件侧边栏中的 OpenCode Fold 入口、容器根目录下的 sdcard 和 workspace，以及直接打开的容器工程">
  </picture>
</p>

<br>

<h3 align="center">三级设备权限桥接，后台做完实时提醒</h3>

<p align="center">默认在容器内执行命令，按需开启 Android 命令桥：<code>device_shell</code> 以普通应用权限运行，<code>device_shizuku</code> 借 Shizuku 提供完整 Shell（依激活方式而定），<code>device_root</code> 经 <code>su</code> 执行，三者默认全关。前台服务配合唤醒锁保活，任务完成会在通知栏提示会话标题与耗时，点按直达。</p>

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="guide/assets/f-android-zh-dark.webp">
    <img src="guide/assets/f-android-zh-light.webp" width="100%" alt="设备权限开关页面、后台任务完成通知卡片与三档工具及后台保活特性">
  </picture>
</p>

<br>

<a id="start"></a>

## 安装与上手

运行要求为 **Android 11+** 与 **ARM64** 设备。

1. **构建安装包**：按[本地构建指南](guide/build.md)在 **Linux x86_64**（`./build.sh`）或 **Windows x64**（`.\build.cmd`）从源码一键构建 Debug / Release APK 或运行测试；后续预编译包将发布在 [Releases](https://github.com/xc3qaq/OpenCode-Android-OpenCodeFold/releases)。
2. **引导安装运行环境**：按提示开启所有文件访问、通知、后台运行（忽略电池优化）与悬浮窗权限，自选官方源或国内镜像，自动安装 Ubuntu、OpenCode、Git 与 ripgrep（官方源较慢时会自动提示切换镜像）。
3. **选择界面进入**：安装完成后可左右滑动实时预览 Desktop 与 Mobile，点一下即可进入。两者默认连接本机回环服务；模型请求是否联网取决于你使用的提供商。

<details>
<summary><b>怎么切换界面、重装环境或管理设备权限？</b></summary>
<br>

长按桌面上的 **OpenCode Fold** 图标，点 **设置**。

<img src="android/src/main/res/raw/settings_guide.gif" width="360" alt="长按 OpenCode Fold 桌面图标，点击设置，进入设置首页">

- **界面**：在 OpenCode Desktop 与 OpenCode Mobile 之间切换，点「保存并打开」立即生效。
- **运行环境**：查看容器空间占用或切换下载源。重装会清除容器内的项目、会话和凭据，请先备份。
- **设备权限**：[设备权限命令桥](guide/device-tools.md)提供应用权限、Shizuku 与 Root 三档开关，默认全部关闭；开启后对本机所有项目生效，调用时不再逐条询问。

</details>

<details>
<summary><b>项目文件放在哪里？</b></summary>
<br>

- 手机「内部存储」目录里的项目，在 OpenCode 中直接从容器内挂载的 <code>/sdcard</code> 打开。
- 依赖软链接或可执行权限的仓库，建议克隆到容器内的 <code>/workspace</code>（<code>/sdcard</code> 底层为 Android FUSE，不支持软链接与 <code>chmod</code>）。在支持系统文件选择器的 Android 编辑器里，从侧边栏选 **OpenCode Fold** → <code>workspace</code> 即可直接读写。

</details>

<details>
<summary><b>已知限制与注意</b></summary>
<br>

- 部分厂商系统在息屏或切后台后可能会暂停子进程，回到前台后自动恢复；应用已通过前台服务、唤醒锁与悬浮窗尽量保持后台运行。
- Android 11、12 下动态配色与部分语音听写能力存在系统版本差异，桌面端内置浏览器引擎与 Office 预览当前未随包集成。
- 工具开关仅约束 OpenCode Fold 暴露的三条设备命令通道，请只对可信项目开启设备访问。

更多技术细节见[移植原理与限制](guide/README.md)。

</details>

## 文档

- [首次启动与运行环境](guide/oobe.md) — 权限说明、下载源与冷启动机制
- [移植原理与使用限制](guide/README.md) — 架构说明与已知系统边界
- [Android 命令桥接](guide/device-tools.md) — 应用权限、Shizuku 与 Root 三档桥接详情
- [从源码构建](guide/build.md) — 本地交叉编译与构建环境准备
- [测试、签名与发布](guide/release.md) — 单元测试、APK 签名与核验清单
- [品牌与图标](guide/branding/README.md) — 应用命名与图标规范

---

<p align="center"><sub>非官方社区移植项目 · <a href="NOTICE.md">开源致谢</a></sub><br><sub>基于 <a href="https://github.com/anomalyco/opencode">OpenCode</a>、<a href="https://github.com/anomalyco/opencode-mobile">OpenCode Mobile</a> 与 <a href="https://github.com/anomalyco/rune">Rune</a></sub></p>

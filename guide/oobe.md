# 首次启动与运行环境

## 流程

1. 欢迎页显示上游字标和非官方身份，用户点击「开始使用」后进入权限页。
2. 权限页列出「所有文件访问」「通知」「后台运行（忽略电池优化）」「悬浮窗」四项，需全部开启后才能点「下一步」（未全部开启时按钮显示剩余项数并禁用，返回键直接退回桌面，无法跳过进入配置）。
3. 配置页展示 ARM64 运行环境、下载量、预计安装占用、可用空间和下载源。用户主动选择下载源并下载安装。
4. 安装页显示当前步骤、进度、传输量与速度。进度下方的动图演示如何长按桌面图标进入应用设置，首页包含界面、运行环境和设备权限。点击「查看日志」可查看步骤记录。完成后进入 OOBE 最后一步「选择界面」。
5. 「选择界面」可点选顶部的 Desktop 或 Mobile，也可左右滑动切换预览。Desktop 使用 Rune 实时渲染，Mobile 使用只读的新会话视图。点击预览卡片或底部的「进入」按钮即可保存并打开所选界面。Mobile 会自动连接本机服务。

<a id="settings"></a>

## 打开应用设置

长按桌面上的 **OpenCode Fold** 图标，点 **设置**。

<img src="../android/src/main/res/raw/settings_guide.gif" width="360" alt="长按 OpenCode Fold 桌面图标，点击设置，进入设置首页">

- **界面**　选择 Desktop 或 Mobile，点「保存并打开」。
- **运行环境**　查看容器占用和可用空间，切换下载源。重装会清空容器内的项目、会话和凭据，请先备份。
- **设备权限**　管理[设备 Shell、Shizuku 和 Root](device-tools.md)，三项默认关闭。

<details>
<summary>设置快捷方式与本机连接原理</summary>


软件主页和主功能界面保持官方原版，不在其中加入自定义按钮。切换界面通过长按桌面 OpenCode Fold 图标的应用快捷方式「设置」（`android/src/main/res/xml/foldcode_shortcuts.xml` 静态 App Shortcut，Android 7.1+）进入原生 `SettingsActivity`，在「界面」中选择 Desktop 或 Mobile 后点「保存并打开」写入 `ui_mode` 并回到主流程打开所选界面。快捷方式 intent 只使用 `io.github.xc3qaq.opencodefold.action.SETTINGS` action（隐式 intent 匹配 `SettingsActivity` 的 intent-filter），不硬编码包名，因此任意 applicationId 包名都能解析。

Mobile 界面通过 `io.github.xc3qaq.opencodefold.action.CONNECT_LOCAL` 拉起 `ai.opencode.app.MainActivity`。`MainActivity` 收到该 action 后先启动 `LocalServer` 前台服务，并在后台线程轮询直到 `/api/info` 使用当前持久化密码鉴权返回 200，再向 Mobile store 发送 `LocalServerConnect`，因此即使冷启动 Mobile 或服务尚未就绪也能自动连上，不会连到旧端口或残留密码。通知栏前台服务通知与任务完成通知的点击 PendingIntent 都经 `UiMode.mainPendingIntent` 按当前 `ui_mode` 分发。

</details>

## 内部存储与后台运行

开启「所有文件访问」后，启动服务会把 `/storage/emulated/0` 绑定到容器内 `/sdcard`，未开启时不挂载该项；容器默认工作目录固定为 `/workspace` 不变。`/sdcard` 底层是 Android FUSE，不支持创建软链接和硬链接，`chmod` 改文件权限不生效；Git 仓库内如需记录可执行位可用 `git update-index --chmod=+x <文件>`。

后台保活由 `LocalServer` 前台服务常驻 `PARTIAL_WAKE_LOCK`（服务销毁时释放），并在获得「悬浮窗」权限后挂一个 1×1 全透明、不可触摸不抢焦点的悬浮窗（每 3 秒自检，权限撤销后自动移除）以规避部分系统（如 ColorOS Hans）的后台冻结。所有保活均为标准 Android 机制，不针对特定 ROM 写特殊逻辑。

任务完成通知由 `CompletionNotifier` 订阅本地服务 `/api/event` 的 `session.execution.succeeded` 事件实现：通过 `ActivityLifecycleCallbacks` 统计全应用处于 resumed 状态的 Activity 数，仅当应用内无前台 Activity（Desktop 或 Mobile 切后台均可）或屏幕熄灭、且已授予通知权限时，在「任务通知」（`task`）渠道发出通知，正文取会话标题，点击经 `UiMode.mainPendingIntent` 返回当前所选界面；断流每 2 秒自动重连，事件按 `id` 去重。

欢迎页仅展示官方字标与底部非官方说明，主按钮与后续页底部锚点一致。页面切换使用短距离位移和淡入，字标带轻微缩放入场，下载源选中背景随点击滑动，进度条平滑更新。界面使用上游 `rune-theme-opencode` 的暗色 token 与 Inter、IBM Plex Mono 字体，并遵循系统动画设置。

首版使用 Kotlin 原生界面，便于在 Rust 库和本地服务就绪前独立处理下载、文件选择和错误恢复。Rune 继续承担 OpenCode 主界面。后续若改为 Rune 启动页，需要调整当前先启动服务、再加载桌面库的顺序。

## 冷启动与进入主界面

首次安装、更新和重装时显示进度页。运行环境无需更新时，`Launch` 播放一次官方 Desktop 字标描边动画（8 段路径，1000ms，`ease-out`）。描完服务还未就绪时，下方显示 `Loading...`。服务进程在 60 秒内没有输出启动信息时显示超时错误，可重试。

APK 内的 Desktop 和 Rune 引擎以 Zstd -19 压缩。首次启动本地服务时，后台将引擎解压到应用私有的免备份目录，校验 SHA-256 后原子替换。旧版代码缓存中的引擎会迁移到该目录。后续冷启动校验并复用只读文件，仅在文件缺失或哈希不符时重新解压。引擎解压后占用约 214 MiB，独立于 Ubuntu 运行环境。

Desktop 的启动层与首帧交接层使用相同的底部导航和缩放设置，按当前窗口安全区、系统文字大小及上游 `wordmark_rect` 的网格定位。首页首帧出现后，交接层在 300ms 内淡出。直接从预览卡片进入时跳过这两层。

## 覆盖安装后的更新

新版 APK 首次启动时会逐项比对 Ubuntu、Git、OpenCode CLI 和内置工具包的 SHA-256。旧版没有安装记录时，先在设备上核对已解压的文件。切换下载源不会触发更新。

需要联网更新时，启动页按「已安装版本 → 目标版本」列出变更组件和预计下载量。旧版缺少版本记录时显示「未记录」。版本号相同但归档哈希变化时仍需更新。选择下载源并点击「立即更新」后才会下载。返回可退出，更新完成前无法进入主界面。仅 APK 内置资源变化时自动处理。

只有变更或缺失的组件才会进入更新流程。例如，仅 OpenCode CLI 变化时，只下载并解压该包。内置工具包直接从 APK 解压。更新保留项目、会话、用户配置和界面选择。安装和更新共用横向进度条，标题区分当前操作。更新时不显示首次安装的引导动图，本地服务就绪后自动进入原来的主界面。

更新中断后，重新打开应用即可继续。下载源支持 Range 时可续传，解压未完成的组件会从已校验的包重新解压。文件替换中断时，应用会先合并剩余文件，再记录该组件的哈希并核对当前 APK。失败时可以重试，无需重装容器。

## 来源

| 组件 | 官方源（默认） | 国内加速 |
| --- | --- | --- |
| Ubuntu Base 24.04.5 ARM64 | Ubuntu CD Image | 中国科学技术大学开源软件镜像站 |
| Git 2.43.0 ARM64 | Ubuntu Ports | 中国科学技术大学开源软件镜像站 |
| OpenCode CLI 2.7.0 | npm 官方源 `@opencode/cli-linux-arm64` | npmmirror 上的同一官方 npm 包 |

国内加速由用户选择并记住。OpenCode 官方 npm 包内的 `package/bin/opencode` 与 GitHub Release 二进制字节一致，npmmirror 与 npmjs 的 tarball 也完全一致。国内加速下载失败时自动回退 npm 官方源重试，不经过第三方代理。两条路线均按 APK 内同一份[版本清单](../android/src/main/assets/runtime.json)校验大小和 SHA-256。镜像只提供公开的安装文件，不接收模型凭据或项目。Git 使用 Ubuntu 自带的 dpkg-deb 解包。ripgrep、证书和依赖库随 APK 的工具包提供。

设备时区为中国大陆（`Asia/Shanghai`、`Asia/Urumqi`）且系统语言地区为 `zh-CN` 时，若选择「官方源」下载，安装器监测低速与网络异常：到第 30s 时最近 25s 平均速率及最近 5s 速率均不超过 1 MiB/s，且窗口内累计断流停滞（单次无数据 ≥1.5s 计入）≥5s 或超时/重连事件 ≥1 次，弹出换源提示。选择「是，更换镜像源」切换到国内加速并复用相同哈希的已下载分片继续安装；选择「不，就这样继续」继续原线路，本次安装不再提示。

下载约 154.5 MiB，运行环境解压后约 384 MiB。首次安装为文件系统和临时文件预留额外空间。网络中断可重试，支持 Range 的下载源可续传。错误返回配置页，可换源或重试。

## 数据边界

首次安装在私有 stage 目录准备文件，再重命名为 ubuntu。Android SELinux 禁止在应用私有目录创建硬链接，而官方 Ubuntu Base 包含 `perl` 与 `gunzip` 的 2 个硬链接；安装器按清单 `links` 字段在解包时跳过对应条目，完成后复制为权限一致的独立文件，同时严格检查 `tar` 退出码。OpenCode 组件从 npm 包解出 `package/bin/opencode` 并去掉两级目录前缀放入 `usr/local/bin`。安装成功清理下载包。项目放在私有 Documents 中，运行时绑定到 Ubuntu 内相同路径。卸载会清除本地数据。

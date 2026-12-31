# OpenCode Fold 移植记录

OpenCode Fold 将官方 OpenCode Desktop（Rune）与官方 OpenCode Mobile 合并移植到 Android（应用名 OpenCode Fold，正式版包名 `io.github.xc3qaq.opencodefold`，调试版追加 `.debug`），保留两套界面的官方交互。用户在手机上运行官方 Linux ARM64 服务，无需 PC、Root 或外部 Termux。OOBE 最后一步可选默认界面，之后长按桌面图标用应用快捷方式「设置」切换。模型是否需要联网由提供商决定。

- [Android 命令桥接](device-tools.md)
- [测试、签名与发布](release.md)
- [产品定位、品牌与图标](branding/README.md)
- [首次启动和运行环境](oobe.md)
- [上游版本和第三方开源项目](../NOTICE.md)

## 工作原理

```mermaid
flowchart LR
  subgraph ui["两套界面"]
    D["OpenCode Desktop"]
    M["OpenCode Mobile"]
  end
  S["OpenCode 服务 2.7.0<br/>Ubuntu 24.04 容器<br/>只监听回环地址"]
  B["Bash · Git · ripgrep"]
  F["/sdcard"]
  T["Android Shell 命令桥接（可选）"]
  P["模型提供商"]
  D --> S
  M --> S
  S --> B
  S --> F
  S --> T
  S -.-> P
  classDef ui fill:#e8f7ee,stroke:#3ddc84,color:#1f2328
  classDef core fill:#1f2328,stroke:#3ddc84,stroke-width:2px,color:#ffffff
  class D,M ui
  class S core
```

## 使用限制

- 部分系统在息屏或切换应用后会暂停后台任务，回到前台后恢复。
- Android 11 和 12 跟随系统语言，Mobile 界面的内置听写和部分着色器动效需要 Android 13，可使用输入法语音输入。Android 11 使用固定配色和系统音频路由，不接入 AppSearch。
- 当前包未启用桌面端的内置插件预编译、Office 预览、性能监视和开发示例，未集成桌面浏览器引擎。Ubuntu 更新和已安装根文件系统的自动迁移还未实现。
- `/sdcard` 底层是 Android FUSE，不支持创建软链接和硬链接，`chmod` 改文件权限不生效。Git 仓库内如需记录可执行位，可用 `git update-index --chmod=+x <文件>`。

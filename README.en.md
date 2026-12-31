<p align="center"><a href="README.md">简体中文</a> · <b>English</b></p>

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="guide/assets/hero-en-dark.webp">
    <img src="guide/assets/hero-en-light.webp" width="100%" alt="OpenCode Fold: OpenCode, folded for Android">
  </picture>
</p>

<p align="center"><b>An unofficial Android port of OpenCode</b><br>Run the official Desktop (via Rune), Mobile, and a local Linux ARM64 server directly on Android.</p>

<p align="center"><a href="#start"><b>Get started</b></a> · <a href="guide/build.md">Build guide (中文)</a> · <a href="guide/README.md">Docs (中文)</a></p>

<br>

<h3 align="center">Desktop and Mobile in one app</h3>

<p align="center">OpenCode Desktop renders natively on Android via Rune alongside OpenCode Mobile. Both connect to the same local loopback server, keeping workspaces and sessions synced.</p>

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="guide/assets/dual-splash-en-dark.gif">
    <img src="guide/assets/dual-splash-en-light.gif" width="100%" alt="Cold launch animation of OpenCode Desktop via Rune and OpenCode Mobile sharing the local 127.0.0.1 server">
  </picture>
</p>

<br>

<h3 align="center">Pick on first launch, switch anytime</h3>

<p align="center">Swipe through live previews at the end of onboarding, or long-press the launcher icon later to open Settings → Interface and swap frontends.</p>

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="guide/assets/f-switch-en-dark.webp">
    <img src="guide/assets/f-switch-en-light.webp" width="100%" alt="Three-step flow: long-press the launcher icon for Settings, open Interface, and pick Desktop or Mobile">
  </picture>
</p>

<br>

<h3 align="center">Local Ubuntu runtime, no root or Termux</h3>

<p align="center">First launch deploys ARM64 Ubuntu 24.04, OpenCode, Git, and ripgrep with SHA-256 verified downloads from official or mirror sources, binding strictly to <code>127.0.0.1</code> with a per-install password.</p>

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="guide/assets/f-runtime-en-dark.webp">
    <img src="guide/assets/f-runtime-en-light.webp" width="100%" alt="Runtime settings, 127.0.0.1 loopback heartbeat card, and local environment highlights">
  </picture>
</p>

<br>

<h3 align="center">Shared storage across Android and Ubuntu</h3>

<p align="center">Read phone files inside Linux under <code>/sdcard</code>, and open or edit <code>/workspace</code> repositories directly from the Android Files sidebar via <strong>OpenCode Fold</strong>.</p>

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="guide/assets/f-storage-en-dark.webp">
    <img src="guide/assets/f-storage-en-light.webp" width="100%" alt="OpenCode Fold entry in Android Files drawer, container root showing sdcard and workspace, and repository opened directly">
  </picture>
</p>

<br>

<h3 align="center">Three-tier Android command bridge &amp; task alerts</h3>

<p align="center">When tasks need host access beyond Linux, an Android bridge provides three opt-in tiers—all off by default: <code>device_shell</code> (regular app permissions), <code>device_shizuku</code> (full Shell via Shizuku, depending on how it is activated), and <code>device_root</code> (superuser via <code>su</code>). A foreground service and wake lock keep background tasks running, posting a tap-to-open alert with session title and duration when finished.</p>

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="guide/assets/f-android-en-dark.webp">
    <img src="guide/assets/f-android-en-light.webp" width="100%" alt="Device permission toggles, task completion notification cards, and opt-in bridge highlights">
  </picture>
</p>

<br>

<a id="start"></a>

## Get started

Requires **Android 11+** and an **ARM64** device.

1. **Build the APK**: Follow the [local build guide (中文)](guide/build.md) to build Debug / Release APKs or run tests on **Linux x86_64** (`./build.sh`) and **Windows x64** (`.\build.cmd`), or track [Releases](https://github.com/xc3qaq/OpenCode-Android-OpenCodeFold/releases) for upcoming prebuilt packages.
2. **Set up the runtime**: Allow all-files access, notifications, battery exemption, and overlay permission as prompted. Choose the official source or a mirror, and Fold deploys Ubuntu, OpenCode, Git, and ripgrep (offering a mirror switch if downloads stall).
3. **Pick your interface**: Swipe to preview Desktop and Mobile live, then tap either one to launch. Both connect to the local loopback server automatically; network usage depends on your model provider.

<details>
<summary><b>How do I switch interfaces, reinstall, or manage device access?</b></summary>
<br>

Long-press the **OpenCode Fold** icon on your home screen and tap **Settings (设置)**. (Fold’s native settings screens are currently in Simplified Chinese.)

<img src="android/src/main/res/raw/settings_guide.gif" width="360" alt="Long-press the OpenCode Fold icon and tap Settings">

- **Interface (界面)** — Pick OpenCode Desktop or OpenCode Mobile, then tap Save and open (保存并打开).
- **Runtime (运行环境)** — Check container disk usage or switch download sources. Back up your projects, sessions, and credentials before reinstalling, which erases container data.
- **Device permissions (设备权限)** — [The device bridge](guide/device-tools.md) offers three toggles (regular app permission, Shizuku, and root), all off by default. Once enabled, they apply across all local projects without per-command prompts.

</details>

<details>
<summary><b>Where should I keep my projects?</b></summary>
<br>

- Projects in your phone’s internal storage can be opened directly from <code>/sdcard</code> mounted inside the container.
- Clone repos that need symlinks or executable permissions into <code>/workspace</code> (<code>/sdcard</code> sits on Android FUSE and does not support symlinks or <code>chmod</code>). In Android editors using the system file picker, choose **OpenCode Fold** → <code>workspace</code> to edit directly.

</details>

<details>
<summary><b>Limitations and notes</b></summary>
<br>

- Some vendor ROMs may pause child processes when the screen turns off or the app is backgrounded, resuming when you return; Fold uses a foreground service, wake lock, and overlay to keep local tasks running.
- On Android 11 and 12, dynamic theming and built-in voice dictation have system-level differences. The desktop browser engine and Office preview are not bundled.
- Permission toggles govern only the three bridges exposed by OpenCode Fold. Enable device access only for trusted projects.

See [How it works and limitations](guide/README.md) for architecture details (in Chinese).

</details>

## Docs

- [First launch & runtime](guide/oobe.md) (in Chinese)
- [How it works & limitations](guide/README.md) (in Chinese)
- [Android command bridge](guide/device-tools.md) — App permission, Shizuku &amp; root bridge details (in Chinese)
- [Build from source](guide/build.md) (in Chinese)
- [Testing, signing & release](guide/release.md) (in Chinese)
- [Branding & icon spec](guide/branding/README.md) (in Chinese)

---

<p align="center"><sub>Unofficial community port · <a href="NOTICE.md">Credits</a></sub><br><sub>Built with <a href="https://github.com/anomalyco/opencode">OpenCode</a>, <a href="https://github.com/anomalyco/opencode-mobile">OpenCode Mobile</a>, and <a href="https://github.com/anomalyco/rune">Rune</a></sub></p>

<div align="center">
  <img src="docs/icon.png" width="76" height="76" alt="开机直达" />
  <h1>开机直达</h1>
  <p>专为海信电视第三方桌面打造的原生开机助手 · 免 Root · 零第三方依赖 · 无广告</p>
  <p>
    <a href="https://thesadboy.github.io/TVBootDirect/"><strong>项目官网 & 动效预览</strong></a>
    &nbsp;·&nbsp;
    <a href="https://github.com/thesadboy/TVBootDirect/releases/latest"><strong>下载最新 APK</strong></a>
    &nbsp;·&nbsp;
    <a href="https://github.com/thesadboy/TVBootDirect/issues">问题反馈</a>
  </p>
</div>

---

## 实测适配机型

本应用未硬编码任何特定桌面或包名，通用适配各类第三方电视桌面与普通 Android TV 应用（**目前实测桌面软件：GenTV**）。目前已实测通过的机型：

| 机型 | 系统版本 | 实测状态 |
| :--- | :--- | :--- |
| **海信 98U7N** | VIDAA · Android 11 | 冷启动、待机唤醒、主页键与开机过渡动画均正常 |
| **海信 65U7Q** | VIDAA · Android 14 | 受限设置放行、进程拦截解除、冷启/待机/主页键均正常 |

---

## 核心特性

- **TV 左右双栏控制台**：左侧固定状态与设置栏，右侧 2 列应用网格异步加载、滚动流畅；当前开机目标自动置顶，桌面类应用自动识别并标出 `桌面` / `桌面 · 已停用` 角标。
- **冷启、待机与主页键全打通**：覆盖断电重启、日常待机唤醒（STR）与遥控器主页键，不再闪回自带桌面；普通应用设为目标时不影响系统默认桌面。
- **本机 ADB 一键配置**：通过电视本机 `127.0.0.1:5555` 自动开启无障碍、放行 Android 13/14 受限设置（`ACCESS_RESTRICTED_SETTINGS`）、解除海信 Android 14 开机进程拦截（`persist.vt.hi_intercept_proc=0`）。
- **防杀加固与掉线自愈**：自动加入电池优化白名单并去重系统无障碍配置；若无障碍意外被系统关闭，下次开机或进入应用时自动静默恢复。
- **可选开机过渡动画**：
  - 独立开关控制，默认禁用、不接管开机，仅在选定目标且开启开关时启用；
  - 内置 6 套 60fps 暗色纯代码动效（流光星环、极光律动、律动声波、静谧涟漪、无极流光、极简呼吸）与扫光流光文字；
  - 支持自定义提示文字（默认「正在启动」，留空仅显示纯动画）与应用内实时预览。
- **应用管理与安全停用保护**：支持通过本机 ADB 快捷停用/启用应用，停用桌面类应用时提供二次风险确认防误触；Android 13+ 支持为其他侧载应用一键解锁「受限设置（无障碍/按键）」。
- **应用内检查更新**：界面展示当前版本号，支持拉取 GitHub Releases 新版本与更新日志，一键下载并通过系统原生 `PackageInstaller` 调起更新安装。
- **极简原生实现**：纯 Java + Android SDK 编写，不监听全局遥控器按键（避免方向键连跳），无常驻轮询、无联网统计。

---

## 工作原理

| 场景 | 实现方式 |
| :--- | :--- |
| **冷启动直达** | `BootAccessibilityService`（仅声明 `typeWindowStateChanged`，不拦截按键）在开机解锁后拉起目标应用 |
| **开机过渡动画** | `DirectBootHomeActivity`（`directBootAware=true`）在解锁前展示暗色过渡动效，解锁瞬间无缝切换目标 |
| **待机唤醒（STR）** | 自动同步海信原生属性 `persist.sys.boot.source_pkg` |
| **遥控器主页键** | 目标为第三方桌面（含 `CATEGORY_HOME`）时，自动对齐系统默认 HOME 与 `persist.vt.use_home_pkg` |

---

## 快速上手

> [!IMPORTANT]
> **第 1 步是稳定运行的关键**：海信系统在重启或内存清理时可能强杀未加入自启白名单的应用，导致无障碍被系统关闭。如果曾卸载重装本应用，需重新在小聚助手中开启一次。

### 1. 在海信「小聚助手」开启开机自启动
1. 打开电视自带的 **小聚助手 → 权限管理 / 开机自启动管理**；
2. 找到 **开机直达**，开启 **开机自启动** 并允许后台运行（如目标桌面也需要保活，可一并开启）；
3. 日常尽量避免使用「小聚助手」的一键加速强杀本应用。

### 2. 开启电视 ADB 调试
打开「开机直达」。若顶部显示 `ADB 调试：未开启`，点击 **开启调试模式** 跳转系统开发者选项并打开 USB / 网络调试。

### 3. 一键开启无障碍服务
点击 **一键开启无障碍**，电视弹出调试授权框时用遥控器勾选 **「一律允许」** 并确认。应用会自动完成无障碍开启、受限设置放行与白名单加固。

### 4. 选择目标应用与过渡动画
1. 在应用列表中选中你的第三方桌面或任意应用，点击 **「★ 设为开机直达目标」**；
2. 点击顶部 **「开机过渡动画」**，可随时开关动效、切换 6 套动画、自定义提示文字并实时预览；
3. 如需还原默认，点击 **「取消开机直达」** 即可自动清理相关属性。

---

## 卸载与还原

- **推荐方式**：由于海信的待机唤醒与默认桌面属于系统持久属性，直接卸载不会自动清空（不会导致变砖或进不了桌面，但待机唤醒/主页键可能仍指向原目标）。如需彻底恢复出厂行为，请**先在应用内点击「取消开机直达」，再卸载本应用**。
- **已直接卸载后的手动还原**：可在系统设置中重新选择海信自带桌面，或通过 ADB 执行：
  ```bash
  adb shell "setprop persist.sys.boot.source_pkg ''; setprop persist.vt.use_home_pkg ''; setprop persist.vt.hi_intercept_proc 1"
  ```
- **关于 ADB 调试开关**：全部配置完成后，冷启动、待机唤醒、主页键与开机过渡动画均已持久化，**关闭 ADB 调试仍可照常使用**；仅无障碍掉线自愈、更换/取消目标及停用/启用应用时依赖本机 ADB。
- **停用自带桌面提醒**：若曾手动停用海信自带桌面（如聚好看），在卸载第三方桌面或本应用前请务必先重新启用自带桌面（列表内标记为 `桌面 · 已停用`）。

---

## 本地构建

```bash
# 编译 Debug / Release APK
./gradlew assembleDebug
./gradlew assembleRelease

# 通过 ADB 安装到电视
adb install -r app/build/outputs/apk/release/app-release.apk
```

<details>
<summary>关于 Release 签名与自动化发布（开发者参考）</summary>

- **本地签名**：在项目根目录放置 `keystore.properties`（已加入 `.gitignore`）及 `app/release.keystore` 即可使用固定签名，未配置时自动回退 debug 签名。
- **GitHub Actions**：在仓库 **Settings → Secrets and variables → Actions** 配置 `KEYSTORE_BASE64`、`KEYSTORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD` 后，推送 `v*` 标签即自动构建并发布 Release APK。

</details>

# 开机直达 (`com.local.tvboot`)

极简、零第三方依赖的原生 Android TV 开机直达工具，**主要面向海信电视（VIDAA / Android TV，已实测兼容 Android 11 `MT9653` 与 Android 14 `MT9655`）使用第三方 Launcher（电视桌面）的场景**，实现冷启动、待机唤醒与主页键全链路直达指定第三方桌面（也支持其他任意可启动应用）。

## 适用场景与核心机制

在海信 VIDAA 电视（尤其是 Android 11 ~ Android 14 新固件）上，使用第三方桌面通常存在多重系统限制：
1. 系统默认桌面受 `persist.vt.use_home_pkg` 保护，重启后容易被海信原生桌面抢占；
2. Android 13/14 默认拒绝侧载应用的 `ACCESS_RESTRICTED_SETTINGS`（受限设置），导致无障碍服务写入失败；
3. 海信 Android 14 固件在开机阶段会通过 `VtInterceptApp` 拦截第三方进程启动，且部分机型在重启或待机清理时会强杀未加入自启白名单的应用；
4. 第三方桌面通常不支持 `directBootAware`，冷启动解锁前的几秒容易闪过系统内置页或会议/信号源兜底页。

本应用通过 **极简原生无障碍 + 海信原生系统属性同步 + DirectBoot 过渡页** 组合解决上述问题：
- **冷启动拉起**：通过 `BootAccessibilityService`（仅声明 `typeWindowStateChanged`，不拦截任何按键与窗口事件）在开机解锁后自动拉起目标应用；
- **DirectBoot 过渡页**：通过 `DirectBootHomeActivity`（`directBootAware=true`）在解锁前呈现简洁可爱的小电视「正在启动」加载动画，解锁瞬间无缝切换目标应用；
- **待机唤醒（STR）直达**：自动同步海信原生 `persist.sys.boot.source_pkg`，日常按电源键待机再开机时由系统原生直达目标应用；
- **桌面主页键直达**：当目标应用本身是第三方桌面（声明了 `CATEGORY_HOME`）时，自动对齐系统默认桌面与 `persist.vt.use_home_pkg`，按遥控器 Home 键直接回到目标桌面（无需开启第三方按键无障碍，避免 Android 14 方向键连跳问题）。

## 主要功能

- **通用应用 / 桌面选择**：自动扫描电视上所有可启动应用（兼容 `LEANBACK_LAUNCHER` 与 `LAUNCHER`），遥控器选中即可设为开机直达目标、取消目标或立即启动（无硬编码特定桌面，通用适配各类第三方桌面与普通应用）。
- **一键开启无障碍与防杀加固**：
  - 实时检测 `ADB 调试` 与 `无障碍自启` 状态，支持一键跳转开发者选项；
  - 通过本机 `127.0.0.1:5555` ADB 自动完成：
    - Android 13+ 自动放行 `ACCESS_RESTRICTED_SETTINGS` 受限设置；
    - 解除海信 Android 14 开机第三方进程拦截（`persist.vt.hi_intercept_proc=0`）；
    - 加入系统 Doze 电池优化白名单、放行 `RUN_IN_BACKGROUND` / `RUN_ANY_IN_BACKGROUND`、设置活跃桶为 `active`；
    - 写入 `enabled_accessibility_services` 时自动去重并回读校验；
  - **自动自愈恢复**：记住用户已开启无障碍的意图，开机广播或再次打开应用时若检测到无障碍被系统关闭且本机 ADB 可用，自动静默拉回。
- **应用操作菜单增强**：
  - 支持通过本机 ADB 快捷 **启用 / 禁用** 列表中的应用；
  - Android 13+ 菜单内提供 **「🔓 允许受限设置（无障碍/按键）」**，可为其他侧载应用一键解除系统受限设置拦截。
- **按需启用的 DirectBoot 开机过渡页**：内置简洁可爱的小电视「正在启动」动画（`DirectBootHomeActivity`），**默认处于禁用状态、不接管开机**；仅在设置开机直达目标后自动启用，取消目标后自动禁用，解锁瞬间无缝切换至目标应用。
- **极简原生架构**：纯 Java 编写，零 AndroidX / Kotlin / 第三方库依赖，无常驻后台轮询。

## 使用步骤（重要）

首次安装后，请按以下步骤配置：

### 1. 在海信「小聚助手」中开启开机自启动与权限管理（关键步骤）
为了防止海信系统在重启或内存清理时对本应用执行强行停止（`force-stop`），导致无障碍服务被系统关闭：
1. 打开电视自带的 **小聚助手**；
2. 进入 **权限管理 / 开机自启动管理**；
3. 找到 **开机直达**，开启 **开机自启动**，并在权限管理中允许相关后台/运行权限（如目标第三方桌面也需要后台保活，可一并开启）；
4. 平时尽量避免在「小聚助手」中对本应用执行一键强杀；**如果曾卸载重装本应用，需重新在小聚助手中开启一次开机自启动**。

### 2. 开启 ADB 调试与一键无障碍
1. 打开电视上的 **开机直达**；
2. 若顶部显示 `ADB 调试：未开启`，点击 **开启调试模式** 打开系统开发者选项中的 ADB 调试开关；
3. 点击 **一键开启无障碍**，电视弹出调试授权框时用遥控器勾选 **「一律允许」** 并确认，等待提示开启成功。

### 3. 设置开机直达目标
1. 在下方应用列表中选中你的第三方电视桌面（Launcher）或其他希望开机直达的应用；
2. 点击 **「★ 设为开机直达目标」**，应用会自动启用 `DirectBootHomeActivity` 过渡页，并同步开机、待机唤醒与桌面主页键配置；
3. 如需还原默认行为，点击 **「取消开机直达」**，应用会自动禁用过渡页并清理同步的系统属性。

## 注意事项与卸载还原

- **卸载前的推荐操作**：由于海信原生待机唤醒（`persist.sys.boot.source_pkg`）和默认桌面（`persist.vt.use_home_pkg`）属于系统持久属性，**直接卸载本应用不会自动清空这些属性**（不会导致变砖或黑屏，系统仍可正常进入原目标或自带桌面，但待机唤醒/主页键可能仍指向原目标）。如需彻底还原海信出厂行为，请**先在应用内点击「取消开机直达」，再卸载本应用**。
- **已直接卸载后的手动还原**：若已直接卸载并希望恢复默认，可在电视系统设置中重新选择海信自带桌面，或通过 ADB 执行：
  ```bash
  adb shell "setprop persist.sys.boot.source_pkg ''; setprop persist.vt.use_home_pkg ''; setprop persist.vt.hi_intercept_proc 1"
  ```
- **禁用系统应用提示**：如果曾手动禁用海信自带桌面（如聚好看），在卸载第三方桌面或本应用前，请务必先重新启用系统自带桌面，避免系统无可用桌面。

## 编译与发布

```bash
# 编译 Debug APK
./gradlew assembleDebug

# 编译 Release APK（配置 keystore.properties 后使用固定签名，否则回退 debug 签名）
./gradlew assembleRelease

# 通过 ADB 安装到电视
adb install -r app/build/outputs/apk/release/app-release.apk
```

### 固定签名与 GitHub Actions 自动 Release
- 本地构建：在项目根目录放置 `keystore.properties`（已被 `.gitignore` 忽略）及 `app/release.keystore` 即可使用固定 Release 签名。
- GitHub Actions：在仓库 **Settings → Secrets and variables → Actions** 中配置 `KEYSTORE_BASE64`、`KEYSTORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD`，推送 `v*` 标签即可自动构建并发布统一签名的 Release APK，支持后续版本直接覆盖升级。

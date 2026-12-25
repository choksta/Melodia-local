<div align="center">
  <img src="docs/images/cover.png" alt="Melodia" />

参考 Spotify UI 构建的现代化第三方音乐客户端，支持网易云音乐、酷狗音乐与 QQ 音乐账号。

[![GitHub Release](https://img.shields.io/github/v/release/choksta/Melodia-local?style=flat-square&color=blue)](https://github.com/choksta/Melodia-local/releases)
[![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B-green?style=flat-square)](https://github.com/choksta/Melodia-local/releases)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.x-purple?style=flat-square)](https://kotlinlang.org)
[![License](https://img.shields.io/badge/License-GPLv3-green?style=flat-square)](LICENSE)

[上游官网](https://shuigongyu.github.io/Melodia/) · [插件格式](https://shuigongyu.github.io/Melodia/docs/plugin-format/) · [皮肤格式](https://shuigongyu.github.io/Melodia/docs/skin-format/)
</div>

---

## 关于本仓库

本仓库是 [ShuiGongYU/Melodia](https://github.com/ShuiGongYU/Melodia) 的一个修改版本，遵循上游的 **GNU GPL v3.0** 许可证发布。

- 上游自 2026-12 起由 MIT License 更换为 GNU GPL v3.0，本仓库同步采用同一许可证（见 [LICENSE](LICENSE)）
- 项目的主体设计、功能与代码版权均归原作者所有，本仓库仅在其基础上做了少量与本地使用相关的调整
- 按 GPL v3 要求，本仓库的分发同样开源，任何人可获取、修改并再分发本仓库代码（需保留同一许可证）
- 本仓库不是官方发布渠道，所发布内容不代表原作者的立场，也不构成对原项目的替代
- 若需要官方版本、桌面端安装包或最新功能，建议优先访问[上游仓库](https://github.com/ShuiGongYU/Melodia)
- 每次更新的具体改动见 [Releases](https://github.com/choksta/Melodia-local/releases)

## 与上游的差异

本仓库当前同步至上游 `main` `4606bc6a`（v2.7.1 `a5870a9c` 之后 17 个提交，2026-12-25 同步），并在此基础上保留了下列改动。上游的功能、架构、使用说明与构建文档均原样沿用，此处不再重复。

### 发布与更新

| 改动 | 说明 |
|---|---|
| **独立包名** | 使用 `com.choksta.melodia`，可与官方版本并存安装，互不覆盖 |
| **更新检查** | 更新源指向本仓库的 Releases；检测到新版本后展示更新说明，点「前往下载」用浏览器打开该版本对应的 Release 页面，由用户自行下载安装（不再应用内下载，也不需要「安装未知应用」权限）。手动检查时设置页副标题显示「正在检查…」，完成后提示「当前已是最新版本」或失败原因 |
| **版本号形式** | 采用 `2.1.58` 这种语义化形式，版本号、APK 文件名与应用内显示保持三处一致 |
| **发版校验** | 构建前比对签名证书指纹与历史记录，并校验版本号严格递增；不满足时构建失败，不会发布无法覆盖安装的安装包 |
| **更新日志** | 支持手写的用户视角说明（`.github/release-notes/<tag>.md`），未提供时按提交记录自动生成 |

### 播放与音频

| 改动 | 说明 |
|---|---|
| **PCM 均衡器** | 不调用系统 `AudioEffect`，改为在解码后的 PCM 数据上执行均衡运算。切换预设或开关音效时不再产生瞬态噪声；提供 12 档预设、五段手动调节与独立低音增强，抬升类预设自动进行曲线峰值预衰减，配合 2 ms 预读限压器避免削波 |
| **私人 FM** | 侧栏与底栏均可进入，不设独立页面，直接复用全屏播放页；底栏入口为可选的「动作项」（非路由页，默认不展示，需在「底栏自定义」中开启，底栏可见项上限 5 个）；来源条显示「私人 FM」，控制条左侧为「不喜欢」，右侧为「换一批」 |
| **切歌交叉淡化** | 相邻曲目重叠过渡，时长可调；与硬件音频解码互斥，避免两台播放器争用同一卸载通道 |
| **上一首行为分离** | 状态栏、播控中心、耳机线控、桌面小组件、DLNA 与远程控制器点「上一首」直接切歌；播放页内的按钮保留「先回本曲开头」（可在设置关闭）。原因：外部控制器看不到「回到开头」这个中间态，只会表现为「按了没反应」 |
| **拔出耳机暂停** | 有线耳机拔出、蓝牙断开或耳机收回充电盒时暂停播放。同时监听系统广播与输出设备变化（部分机型不发送广播），仅在已无可用收听设备时触发，切换不同耳机不会误中断；可在设置中关闭 |
| **均衡器唯一化** | 只保留本地自研 PCM 均衡器（设置 → 播放 →「音效调节」，播放页「更多」里也有调节弹层）。上游 v2.7.0 的五段参量均衡器入口已从设置与搜索索引移除并强制关闭（`eq_enabled=false`），不再作用于音频；2.1.75 曾把旧曲线迁入上游均衡器，升级后首次启动会自动还原回「音效调节」（本次还原为「电子」预设曲线 600/350/-150/200/500 毫贝） |

### 界面与交互

| 改动 | 说明 |
|---|---|
| **侧边栏实现** | 改用 Material3 `ModalNavigationDrawer`，过渡时长收敛至 150 ms；菜单跳转不再回退到首页，动画进行中亦可响应点击 |
| **主题切换入口** | 在侧栏「设置和隐私」上方提供一键切换深浅主题 |
| **播放页过渡** | 切歌时封面横向推入，歌名与歌手交叉淡入；等待缓冲时在大播放按钮外圈显示转环，便于区分「已下达播放指令」与「尚未出声」 |
| **搜索框配色** | 修正发现页搜索框前景与背景取色反转的问题 |
| **更新日志排版** | 应用内展示前对 Markdown 语法做纯文本化处理，避免标题符号、表格竖线等原样显示；不影响 Releases 页面本身的排版 |
| **关于页** | 独立关于页已移除，设置中保留「检查更新」入口 |

### 性能与体积

| 项目 | 情况 |
|---|---|
| 安装包体积 | 移除冗余资源后由 20.95 MB 降至 18.52 MB；上游 v2.5.0 用纯 Kotlin 重写 X25519 并移除 BouncyCastle 后降到 8.93 MB；当前 2.1.78 为 9.83 MB（后续同步 MV 背景、均衡器等组件所致） |
| 手动切歌出声延迟 | 由 1.0~1.3 秒降至 0.19 秒 |
| 冷启动 | 移除起播路径上的同步磁盘读取，避免阻塞出声；2026-12-23 实测基线：冷启动约 132 ms、首页空闲 0 帧/3s 且 CPU ≈0.2%（常驻雷达扫光动画改一次性扫光），详见 [AGENTS.md](AGENTS.md)「性能基线」 |

## 截图预览

以下截图取自上游版本，界面与本仓库基本一致。

### 手机

<div align="center">
  <img src="docs/screenshots/home.webp" width="19%" alt="首页" />
  <img src="docs/screenshots/library.webp" width="19%" alt="音乐库" />
  <img src="docs/screenshots/player.webp" width="19%" alt="播放器" />
  <img src="docs/screenshots/lyrics.webp" width="19%" alt="歌词" />
  <img src="docs/screenshots/profile.webp" width="19%" alt="个人主页" />
</div>

### 平板

<div align="center">
  <img src="docs/screenshots/tablet-portrait-home.webp" width="32%" alt="平板竖屏首页" />
  <img src="docs/screenshots/tablet-portrait-panel.webp" width="32%" alt="平板竖屏播放侧栏" />
</div>
<div align="center">
  <img src="docs/screenshots/tablet-landscape-panel.webp" width="32%" alt="平板横屏播放侧栏" />
  <img src="docs/screenshots/tablet-fullscreen-lyrics.webp" width="32%" alt="平板全屏播放页歌词" />
  <img src="docs/screenshots/tablet-fullscreen-info.webp" width="32%" alt="平板全屏播放页歌曲信息" />
</div>

### 桌面端

<div align="center">
  <img src="docs/screenshots/desktop-home.webp" width="49%" alt="桌面端首页" />
  <img src="docs/screenshots/desktop-library.webp" width="49%" alt="桌面端音乐库" />
</div>
<div align="center">
  <img src="docs/screenshots/desktop-lyrics.webp" width="32%" alt="桌面端歌词" />
  <img src="docs/screenshots/desktop-artist.webp" width="32%" alt="桌面端歌手页" />
  <img src="docs/screenshots/desktop-library-compact.webp" width="32%" alt="桌面端音乐库（紧凑）" />
</div>

---

## 下载与反馈

本仓库仅发布 **Android APK**，不提供 Windows 桌面端安装包（如需桌面端，请参照下方「构建与开发」自行编译，或使用上游发布的安装包）。

- **安装包下载**：前往 [Releases](https://github.com/choksta/Melodia-local/releases) 获取最新 APK
- **更新检查**：设置 → 关于与更新 → 检查更新；发现新版本后点「前往下载」会打开该版本对应的 Release 页面
- **问题与建议**：[Issues](https://github.com/choksta/Melodia-local/issues)
- **安装说明**：包名为 `com.choksta.melodia`，可与官方版本并存安装；覆盖安装不会清除已有数据

---

## 插件与皮肤

插件系统、皮肤系统及其规范均来自上游项目，本仓库同步支持。规范文档随仓库一同维护：

- **插件仓库**：[ShuiGongYU/melodia-plugins](https://github.com/ShuiGongYU/melodia-plugins)
- **在线浏览与下载**：<https://shuigongyu.github.io/melodia-plugins/>
- **插件规范**：[docs/plugin-format.md](docs/plugin-format.md)，目录格式见 [docs/plugin-catalog.md](docs/plugin-catalog.md)
- **皮肤规范**：[docs/skin-format.md](docs/skin-format.md)

上游官网的源码同样同步在本仓库 `site/` 目录下，本仓库未对其进行部署。

---

## 项目架构

项目以三个主模块为核心：网易云、酷狗与 QQ 音乐接口、加密、数据仓储与大部分 ViewModel 只在 `shared` 中维护一份，Android 与桌面端各自负责界面和平台能力；另有插件接口与基线配置文件两个辅助模块：

| 模块 | 类型 | 职责 |
|---|---|---|
| `shared` | Kotlin Multiplatform（Android + 桌面 JVM） | 数据模型、网络与原生加密（网易云、酷狗、QQ 音乐）、多平台账号与统一数据模型、各业务域 `data` / `domain`、跨平台 ViewModel 与展示逻辑、播放器抽象 `PlaybackController` 及心动模式 / 漫游 / 私人FM 等特殊播放控制 |
| `app` | Android 应用 | Jetpack Compose 界面、Media3 播放、下载、本地音乐、识曲、悬浮与系统歌词、预见式返回等 Android 专属能力 |
| `desktopApp` | Compose Desktop 应用（Windows） | 桌面窗口与界面、libmpv 播放、托盘、系统媒体控制（SMTC）与全局快捷键、桌面歌词、插件运行时；系统能力经平台接口接入 |
| `plugin-api` / `plugin-sample` | Kotlin JVM 库 / 示例插件 | 插件对外接口与数据模型，以及一个可直接参考的示例插件 |
| `baselineprofile` | Android 测试模块 | 生成 Baseline Profile，优化 Android 冷启动与滚动性能 |

代码按**业务域（Feature-Driven）**组织：`core` 承载全局共享基础设施与通用能力，`feature` 下每个业务域自持 `data` / `domain` / `ui` 结构。依赖方向单向收敛——`feature` 依赖 `core`，`core` 不反向依赖 `feature`，各业务域之间解耦且无循环依赖；`app` 与 `desktopApp` 都依赖 `shared`，两者互不依赖。

```text
shared/src/
├── commonMain/kotlin/com/lin0721/linmusic/
│   ├── core/                    # 共享基础能力
│   │   ├── api · auth · network · model · preferences · format   # 接口、鉴权、加密网络、模型、偏好与格式化
│   │   ├── kugou/ · qq/ · platform/   # 酷狗/QQ 音乐协议与接口、多平台账号与统一数据仓储
│   │   ├── player/              # PlaybackController 抽象、播放队列，心动模式 / 漫游 / 私人FM 控制器
│   │   ├── source/ · offline/ · cache/   # 音源路由与外部音源、离线可播判断、元数据缓存与离线回退
│   │   ├── plugin/              # 插件扩展点注册与宿主接口
│   │   └── listentogether/ · deeplink/ · share/ · …   # 一起听、链接解析、分享卡片等跨端通用能力
│   ├── feature/                 # 各业务域的 data / domain、跨平台 ViewModel（ui）与展示逻辑（presentation）
│   └── di/                      # 网络与仓储的 Koin 模块，两端共用
├── androidMain/                 # Context 相关实现（DataStore 落盘、网络状态、音乐库偏好等）
├── desktopMain/                 # 桌面 JVM 平台实现（日志、设备信息等）
└── desktopTest/                 # shared 的单元测试（在 JVM 上运行）

app/src/main/java/com/lin0721/linmusic/
├── MelodiaApplication.kt        # 应用程序入口：Koin 依赖注入初始化与 Coil 预热
├── MainActivity.kt              # 单 Activity 架构：系统窗口适应与悬浮窗权限引导
├── MelodiaApp.kt                # 顶层组合：导航骨架编排与播放器图层联动
├── MelodiaNavHost.kt            # 核心路由分发与平滑转场动画配置
├── MelodiaOverlays.kt           # 全屏播放器底栏、底部弹窗与全局反馈浮层
├── MelodiaNavigationState.kt    # 自定义导航回退栈管理与参数上下文恢复
├── NavFrameRegistry.kt          # 按栈帧持有页面 ViewModel，返回时恢复页面现场
├── MelodiaPlayerSheetState.kt   # 全屏播放器展开/收起手势状态机
├── MelodiaSidebarState.kt       # 侧边栏抽屉滑动状态机
├── core/                        # Android 专属基础能力（Media3 播放引擎、下载、本地音乐扫描、Material 3 主题与组件、预见式返回、车机适配等）
├── di/                          # Android 侧 Koin 模块（Local, Player, Download, Update, ViewModel 等）
└── feature/                     # 各业务域的 Compose 界面与 Android 专属 ViewModel（本地音乐、云盘、识曲、下载管理等）

desktopApp/src/main/kotlin/com/lin0721/linmusic/desktop/
├── Main.kt                      # 应用入口：Koin 初始化、主窗口、托盘、全局快捷键与桌面歌词窗口
├── di/                          # Koin 模块、按系统选择平台实现、构造界面所需的依赖集合
├── app/                         # 启动基础设施：日志、崩溃处理、单实例、数据目录、缓存迁移、窗口位置
├── data/                        # 桌面偏好（含音乐库快捷入口）、音乐库偏好、下载、图片加载等数据层实现
├── platform/                    # 系统能力接口（媒体会话、全局热键、开机自启、窗口效果、网页登录、系统对话框）
│   ├── windows/                 # Windows 实现：Win32 热键、SMTC 桥接、DWM 窗口样式、注册表
│   └── fallback/                # 尚未适配系统的空实现，界面据此隐藏对应入口
├── player/                      # libmpv 的 JNA 绑定与 PlaybackController 实现
├── plugin/                      # 原生插件宿主与 LX 脚本插件运行时
└── ui/
    ├── shell/                   # 应用壳：界面状态、两侧栏布局、路由到页面的注册表、标题栏与播放栏接线
    ├── navigation/              # 浏览器式返回栈与按栈帧保存页面现场
    ├── components/ · track/     # 通用组件与歌曲行、歌曲操作
    ├── library/                 # 音乐库侧栏（收起 / 默认 / 放大三态）与快捷入口
    ├── home/ · playlist/ · …    # 按功能分包的页面（歌手、搜索、播客、个人主页、私信、一起听、设置等）
    └── player/ · nowplaying/ · lyricsview/ · miniplayer/  # 播放条与队列、正在播放侧栏、全屏歌词、迷你播放器

desktopApp/native-src/
├── smtc/                        # SMTC 桥接 DLL 源码（C++/WinRT，CMake 构建）
└── installer/                   # 安装与卸载程序源码（CMake 构建）
```

桌面端界面只依赖平台接口与 `shared` 中的 ViewModel：依赖在 `Main.kt` 构造一次后显式向下传递，界面层不直接访问 Koin；接入新的桌面系统时，只需在 `platform/` 下补一套接口实现并在 `di/PlatformModule.kt` 中按系统选择。

---

## 统一错误处理

Repository 边界统一产出 Kotlin `Result<T>`，异常类型抽象为领域错误模型 `AppError`（包括网络中断、风控拦截、鉴权过期、数据解析失败及业务错误码）。UI 表现层针对不同错误语义分流呈现对应的重试引导或提示。

---

## 构建与开发

### 环境要求

- **JDK**：Java 21（推荐 Eclipse Temurin 21）
- **Gradle**：9.3+（项目内置 Gradle Wrapper 9.3.1）
- **Android Gradle Plugin (AGP)**：9.1.1+
- **Android SDK**：Compile / Target SDK 36，Min SDK 26（Android 8.0+）
- **IDE**：Android Studio Ladybug（2024.2.1）或更高版本
- **桌面端（仅在需要运行或打包时）**：
  - 64 位 Windows 10 及以上
  - `libmpv-2.dll`：使用定制的精简音频版（[mpv-winbuild-cmake](https://github.com/ShuiGongYU/mpv-winbuild-cmake) 的 `AUDIO_ONLY` 构建），运行或打包前由 Gradle 按 `gradle.properties` 中固定的 Release 自动下载到 `desktopApp/native/` 并校验 SHA256（不入库）；也可单独执行 `./gradlew :desktopApp:downloadLibmpv`
  - SMTC 桥接 DLL 由 Gradle 在运行与打包前自动调用 CMake 编译，需安装 CMake 与 Visual Studio（含「使用 C++ 的桌面开发」工作负载及 Windows 10/11 SDK）；本地缺少时跳过编译，运行时退回全局媒体键（发版构建传 `-PrequireSmtc=true`，编译失败则直接终止）
  - 打包安装程序需安装 [WiX Toolset 3.14](https://github.com/wixtoolset/wix3/releases) 并将其 `bin` 目录加入 `PATH`（用于生成内嵌在 `setup.exe` 中的 MSI），安装与卸载程序同样由 CMake 编译；打包所用 JDK 21 由 Gradle 工具链自动下载

### 常用命令

- **Android 调试构建**：
  ```bash
  ./gradlew :app:assembleDebug
  ```
- **运行单元测试**（`shared` 的测试跑在桌面 JVM 目标上）：
  ```bash
  ./gradlew :app:testDebugUnitTest :shared:desktopTest :desktopApp:test
  ```
- **构建 Android Release 安装包**：
  ```bash
  ./gradlew :app:assembleRelease
  ```
- **运行桌面端**：
  ```bash
  ./gradlew :desktopApp:run
  ```
- **打包桌面端**（发布版启用 ProGuard 裁剪，产物位于 `desktopApp/build/compose/binaries/main-release/`）：
  ```bash
  ./gradlew :desktopApp:packageReleaseZip :desktopApp:packageReleaseSetup
  ```

### 混淆与签名说明

- **代码裁剪与混淆**：`release` 构建已开启 R8 压缩与混淆保护。项目对 Retrofit 接口与 `@Serializable` 数据传输类配置了显式 Keep 规则，确保混淆后的运行安全。
- **签名机制**：签名材料从版本控制外部注入（读取 `local.properties` 或 CI 环境变量）。若未配置正式签名，将自动回退为 Debug 签名，确保本地可编译出可运行的 APK。完整签名配置请参阅 [RELEASE_SIGNING.md](RELEASE_SIGNING.md)。
- **发布流程**：日常发版走本地脚本 `python .github/scripts/publish_local.py <tag>`（工作区检查 → 构建 → 签名指纹门禁 → 建 Release → 上传 APK）。两条上游流水线（`ci.yml` / `release.yml`）已于 2026-12-16 停用自动触发，只在 Actions 页手动触发（`workflow_dispatch`）；要恢复自动触发把 `on: push` 段加回即可。

---

## 致谢

本项目建立在下列开源项目与参考资料之上，谨向作者与维护者表示感谢：

- [NeteaseCloudMusicApi](https://github.com/binaryify/NeteaseCloudMusicApi) - 网易云音乐 API 分析与实现参考
- [api-enhanced](https://github.com/NeteaseCloudMusicApiEnhanced/api-enhanced) - 增强接口与加密逻辑参考
- [KuGouMusicApi](https://github.com/MakcRe/KuGouMusicApi) - 酷狗音乐接口、签名与加密参考
- [qq-music-api](https://github.com/Rain120/qq-music-api) - QQ 音乐接口参考
- [Mei](https://github.com/ljyh223/Mei) - QQ 音乐歌词解析参考
- [AMLL 歌词库](https://github.com/amll-dev/amll-ttml-db) - TTML 逐字歌词、对唱与背景和声歌词来源
- [SPlayer](https://github.com/SPlayer-Dev/SPlayer) - 现代流媒体架构设计启发
- [Spotify](https://spotify.com) - 移动端流媒体交互范式与 UI/UX 体验灵感
- [node-vibrant](https://github.com/Vibrant-Colors/node-vibrant) - 取色算法参考
- [SuperLyric](https://github.com/HChenX/SuperLyric) - 系统级实时歌词协议与 AIDL 规范
- [LyricInfo](https://github.com/limczhh/LyricInfo) - 蓝牙/系统歌词协议规范
- [Lyricon](https://github.com/proify/Lyricon) - 词幕协议广播规范
- [Compose Multiplatform](https://github.com/JetBrains/compose-multiplatform) - 跨平台共享层与桌面端界面框架
- [Media3](https://github.com/androidx/media) - Android 端播放内核
- [mpv](https://github.com/mpv-player/mpv) - 桌面端音频播放内核 libmpv
- [media-kit](https://github.com/media-kit/media-kit) - 精简的纯音频 libmpv 构建
- [JNA](https://github.com/java-native-access/jna) - 桌面端调用 libmpv 与 Win32 接口
- [libusb](https://github.com/libusb/libusb) - USB 音频独占输出
- [TagLib](https://github.com/Kyant0/taglib) - 本地音乐标签读写
- [Retrofit](https://github.com/square/retrofit) - 网络接口定义
- [OkHttp](https://github.com/square/okhttp) - 网络请求
- [Koin](https://github.com/InsertKoinIO/koin) - 依赖注入
- [Coil](https://github.com/coil-kt/coil) - 图片加载
- [Haze](https://github.com/chrisbanes/haze) - 毛玻璃模糊效果

---

## 免责声明

1. 本项目用于个人技术交流与 Android 现代原生架构的学习研究。
2. 本项目不包含商业目的，不提供任何形式的商业变现或增值服务。
3. 软件中调用的所有音频及元数据均来源于公开网络接口，版权归原权利人所有。请在下载安装后 24 小时内删除，请勿用于任何商业用途。

# AGENTS.md

个人维护的 Melodia fork（Android 音乐播放器），上游 [`ShuiGongYU/Melodia`](https://github.com/ShuiGongYU/Melodia)。
改动清单见 [README.md](README.md)「与上游的差异」，不在这里重复。

## 硬约束

- **签名**：发布必须用本机 `~/.android/debug.keystore`，证书 SHA-256
  `0D:32:1B:9D:A9:99:04:08:58:8E:3D:A5:B2:1E:E8:F1:DE:B4:3E:11:96:A2:44:3E:F5:D6:1A:30:09:2E:00:7C`。
  换签名会让已安装用户 `INSTALL_FAILED_UPDATE_INCOMPATIBLE`，必须卸载重装、丢登录态。
  改签名前先用 `apksigner verify --print-certs` 比对已发布 APK 的指纹。
- **包名** `com.choksta.melodia`，namespace 仍是 `com.lin0721.linmusic`（刻意不动，避免全量冲突）。
- **分支**：本地是 `local/main-new`，推远端要显式 `HEAD:main`。

## 发版

```bash
./gradlew :app:compileDebugKotlin :app:compileReleaseKotlin   # 两个变体都要过
python .github/scripts/publish_local.py v2.1.NN               # 构建+门禁+建 Release+上传
```

- 先写 `.github/release-notes/<tag>.md`（用户视角，功能分块），否则走自动生成、质量差很多。
- 产物已构建好时用 `--skip-build <tag>` 复用，12~20 秒完成；全量约 4~5 分钟。
- versionCode = `(MAJOR*10000+MINOR*100+PATCH)*100+99`；Release 正文必须含 `<!-- versionCode=N -->`，缺了客户端会丢弃这条更新。
- 一律发正式 Release（`prerelease: false`），否则 `/releases/latest` 停在旧版。
- 桌面端不维护，不用跑 `:desktopApp:*`。

## 网络

- `github.com:443` 经常不通，`api.github.com` 通。拉上游若失败：
  `git remote set-url upstream https://gh-proxy.org/https://github.com/ShuiGongYU/Melodia.git`
- 手动下载 GitHub Release 资源（curl 等）走 API 端点 + `Accept: application/octet-stream`，
  不要依赖 `browser_download_url`（应用内更新已改为跳转 Release 页，不走下载）。
- MIUI 拦截 `adb install`，需 root：`push /data/local/tmp` → `chmod 644` → `su -c 'pm install -r -d'`，
  且要 `MSYS_NO_PATHCONV=1`。

## 技术栈与目录

Kotlin Multiplatform + Compose；播放层 media3/ExoPlayer（自研 PCM 均衡器注入 AudioProcessor）；Koin；Retrofit。
`app/` Android UI，`shared/` 跨平台核心，`desktopApp/` 桌面端（不维护），`plugin-api/` 与 `site/` 为插件与官网。

## 性能基线（2026-12-23，2.1.76 / fe082c2f）

- 冷启动 `am start -W`：128~137 ms（系统 Displayed 109~131 ms）。**别往主线程加 `runBlocking` 读/写 DataStore**
  （2.1.75 旧音效迁移 runBlocking 在 onCreate 里，2.1.76 挪 `appScope`(IO) 后中位 135→132ms）
- 首页空闲：**0 帧/3s、CPU ≈0.2%**。优化前「为你推荐 / 私人雷达」的 `infiniteRepeatable` 扫光
  让首页空闲也满刷新率重绘（RenderThread 30%、整进程 ~55% 单核，5s 白烧 2.8s CPU）。
  **别在常驻页面加无限动画**；`isOnScreen` 门控对首屏可见卡片无效。装饰动画用「首次可见跑一次就停」
- 滑动帧：p50 5ms / p90 5ms / p99 9ms，janky 0.5%（`dumpsys gfxinfo` + `input swipe`）
- 内存 PSS：冷启后首页空闲 ~157 MB（播放页等状态下测到过 200 MB），未见泄漏、无无界缓存
- 测量方法：`/proc/<pid>/stat` 的 $14+$15 差值算 CPU；`dumpsys gfxinfo <pkg>` 两次读数算帧差；
  `am start -W` 连跑 4 次取中位。adb 用 `-s fe082c2f`（另一台 `192.168.2.131:5555` PKJ110 别碰）
- UI 自动化不稳：操作期间设备多次被切到 `me.hyliu.fluent_reader_lite`（疑似用户在用手机）；
  关键结论用 datastore 数值 / logcat / 进程指标佐证，别只靠截图
- 已知遗留：`baselineprofile/.../BaselineProfileGenerator.kt` 的 `packageName` 写死 `com.lin0721.linmusic`
  （本仓库包名是 `com.choksta.melodia`），生成器跑不通；现役 profile 是 `app/src/main/baseline-prof.txt`
  与 `startup-prof.txt`（打进 APK 的 `assets/dexopt/baseline.prof`）

## CI 状态：2026-12-16 已停用自动触发

`.github/workflows/release.yml` 与 `ci.yml` 是上游流水线，已于 2026-12-16 按用户授权改为
**只保留 `workflow_dispatch`**（Actions 页手动触发）：

- `release.yml` 原先推 tag 时自动跑，用 Actions Secrets 的 keystore 重新构建并覆盖同一个 Release，
  与本地脚本重复 → 已停
- `ci.yml` 原先 push/PR 时自动跑测试与编译检查 → 已停（以本地构建 + 装机验证为准）
- 要恢复自动触发：把对应 `push:` / `pull_request:` 段加回 `on:`（写法见 git 历史）

## 上游

`ed0fda27` → `3804db0d`（`main`，v2.7.0-beta.2 之后）已同步（2026-12-23 16:00）。上游 2026-12 改名 `rinchao0721` → `ShuiGongYU`，
许可证由 MIT 改为 **GPL v3**（本仓库同步采用）。

- 截至 2026-12-23 17:40 上游 `main` 已到 `2429ec1a`（`3804db0d` 之后多了 `efc9c6b2 feat(aiguide) 自定义接口 API Key 选填 #416`
  与 `2429ec1a 更新 README 支持账号说明`，**未同步**）
- 已给上游开 issue [#417](https://github.com/ShuiGongYU/Melodia/issues/417)：首页雷达扫光常驻掉 CPU（2026-12-23 17:40，等回复）。
  若认可，PR 要从 upstream `main` 拉干净分支只带 `HomeForYouSection.kt` 的 `RadarCardVisual` 改动，**不能**从 `local/main-new` 提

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

## CI 状态：2026-12-16 已停用自动触发

`.github/workflows/release.yml` 与 `ci.yml` 是上游流水线，已于 2026-12-16 按用户授权改为
**只保留 `workflow_dispatch`**（Actions 页手动触发）：

- `release.yml` 原先推 tag 时自动跑，用 Actions Secrets 的 keystore 重新构建并覆盖同一个 Release，
  与本地脚本重复 → 已停
- `ci.yml` 原先 push/PR 时自动跑测试与编译检查 → 已停（以本地构建 + 装机验证为准）
- 要恢复自动触发：把对应 `push:` / `pull_request:` 段加回 `on:`（写法见 git 历史）

## 上游

`ed0fda27` → `6482c67d`（`main`，v2.6.0-beta.2 之后）已同步。上游 2026-12 改名 `rinchao0721` → `ShuiGongYU`，
许可证由 MIT 改为 **GPL v3**（本仓库同步采用）。

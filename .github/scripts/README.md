# 调试与发版流程

## 调试阶段：本地构建，不要推 tag

正式发版走 `publish_local.py`（本地构建 + 签名门禁 + 建 Release），全量 4~5 分钟、
复用产物时 12~20 秒。仓库里的两条 CI 流水线已于 2026-12-16 停用自动触发（只留手动），
见 [AGENTS.md](../../AGENTS.md)。

本地构建快得多，而且**签名与 Release 完全一致**（都是 `~/.android/debug.keystore`），
所以本地的包和 GitHub 上的包可以互相覆盖安装，装哪个都不冲突、不丢数据。

```bash
# 1. 构建（增量通常 1~2 分钟；改了 Gradle 配置才需要全量 4~5 分钟）
./gradlew :app:assembleDebug -PreleaseVersionCode=2017999

# 2. 装机（MIUI 拦截普通 adb install，需要 root）
MSYS_NO_PATHCONV=1 adb push app/build/outputs/apk/debug/*.apk /data/local/tmp/x.apk
MSYS_NO_PATHCONV=1 adb shell "su -c 'chmod 644 /data/local/tmp/x.apk && pm install -r -d /data/local/tmp/x.apk'"
```

`-PreleaseVersionCode` 一定要比手机上已装的大，否则装完 App 会一直提示"有新版本"
（它比较的是 versionCode，而 debug 包默认是 1）。

debug 包没有 R8 混淆和资源压缩，体积比 release 大，但**交互行为、布局、动画与 release 一致**，
调 UI 完全够用。只有涉及混淆/裁剪的问题（比如反射、序列化）才必须用 release 包验证。

## 定稿阶段：一条命令发版

```bash
python .github/scripts/publish_local.py v2.1.NN
```

脚本依次执行：工作区干净检查 → `assembleRelease` → apksigner 指纹门禁 → 推 tag →
建/更新 Release → 上传 APK。产物已构建好时加 `--skip-build` 复用，12~20 秒完成；
全量约 4~5 分钟。

## 发版前的三条硬要求

1. **签名必须是 `~/.android/debug.keystore`**（指纹 `0D:32:1B:9D:…:00:7C`）。
   换任何别的 keystore 都会让已安装用户无法覆盖升级，必须先卸载。
   本地脚本与 CI 各有一道指纹门禁，不一致直接失败。
2. **tag 用纯版本号 `v2.1.NN`**，versionCode = `(MAJOR*10000 + MINOR*100 + PATCH)*100 + 99`
   （v2.1.79 → 2017999）。MINOR 与 PATCH 必须小于 100。
3. **Release 正文必须有 `<!-- versionCode=N -->` 标记**。客户端按它判定版本，
   缺了整条 release 会被丢弃。`publish_local.py` 会自动写入，手写日志时别删。

更新日志：放一份 `.github/release-notes/<tag>.md`（用户视角、功能分块），存在则优先使用；
否则用 `gen_release_notes.py` 从 commit 自动生成——功能型版本必须手写，否则「新增一整个音效系统」
会被压成一行标题。

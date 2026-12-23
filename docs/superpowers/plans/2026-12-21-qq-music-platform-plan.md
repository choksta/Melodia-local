# QQ 音乐平台接入规划（Issue #259）

## 目标与范围

- QQ 音乐按酷狗同等深度接入：登录、会员状态、个人歌单/收藏、日推与首页发现、官方播放链接、红心与歌单编辑、评论。
- 双端对齐酷狗：Android 与桌面端都接入，提供「启用 QQ 音乐平台」开关。
- 第一期登录方式：QQ 扫码、微信扫码（Web 协议）。第二期：手机号验证码（Android 协议）；QQ 音乐 App 扫码不做。
- 播放：登录态下走 `music.vkey.GetVkey.UrlGetVkey` 官方链接，取不到时回退插件源（`tx`）。

已确认的决策：

| 决策 | 结论 |
|---|---|
| 8 个 `Platform*Router` 接入方式 | 先重构为按平台注册表分发（`Map<MusicPlatform, Repo>` + 统一启用态） |
| QQ 搜索 | 新建 `QqPlatformSearchRepository` 走 Unified 模型；旧 `QQSearchProvider` 仅保留给歌词/评论/匹配用 |

## 协议参考

| 来源 | 许可证 | 用途 |
|---|---|---|
| [L-1124/QQMusicApi](https://github.com/L-1124/QQMusicApi)（Python） | GPL-3.0 | 主参考：登录、comm 组装、vkey、业务接口 |
| [jinzhongjia/QQMusicApi-rs](https://github.com/jinzhongjia/QQMusicApi-rs)（Rust） | GPL-3.0 | 副参考：类型结构、日推 `dirid=202` |

与本项目 GPL-3.0 兼容，移植后在 `OpenSourceCredits` 补致谢。

## 现状要点

- `MusicPlatform.QQ` 已存在，`TrackId.qq(songMid)` 规范串为 `qq:<songmid>`，搜索/分享/深链/历史已在用，接入后格式不变，无需迁移。
- 已表驱动：`PlatformPlaybackRouter`、`PlatformSessionRegistry`；QQ 注册即生效。`DownloadUrlResolver.platformResolver` 取不到链接时返回 null，自然回退插件源。
- 硬编码两平台：8 个 `Platform*Router`（Library/Playlist/Search/Artist/Album/Comment/Discover/Cloud）；酷狗启用态判断散落在 `KugouModule`、`PluginModule`（`isPlatformEnabled`）、`RepositoryModule`（`SongQualityCache.platformFetcher`）。
- 酷狗专属、需泛化：`SessionMonitor`（失效检测与冷却只认酷狗）、`KugouLoginViewModel`（`activeAccountOf(KUGOU)` 写死）、`PlatformAuthProvider.createQrLogin()`（无扫码类型参数）。
- 已有 QQ 只读组件：`QqLyricsClient`、`QQCommentApi`/`QQPlatformCommentRepository`、`QQSearchProvider`、`LinkPreviewResolver.resolveQqSong`。

## 协议设计（第一期 Web 协议）

### 请求层

- 统一 POST `https://u.y.qq.com/cgi-bin/musicu.fcg`，body `{comm, req_0, req_1, ...}`，支持多请求合并。
- Web `comm`：`ct=24`、`cv`、`g_tk`（`hash33(musickey, 5381)`）、`uin`；Cookie：`uin`、`qqmusic_uin`、`qm_keyst`、`qqmusic_key`。
- 签名通道 `musics.fcg?sign=zzc...&_=<ms>`（`zzc_sign`：SHA1 大写 hex 取位 + 异或表 + Base64 去符号），仅个别接口需要。
- 业务码：`0` 成功；`1000/104401/104400` 凭证失效；`20271` 验证码错误；`20277/20278/20450` 账号受限；`20279` 设备超限；`104604` 频率限制。

### QQ 扫码

1. `GET ssl.ptlogin2.qq.com/ptqrshow?appid=716027609&daid=383&pt_3rd_aid=100497308...` → PNG 字节 + Cookie `qrsig`
2. 轮询 `GET ssl.ptlogin2.qq.com/ptqrlogin?ptqrtoken=hash33(qrsig)...`，解析 `ptuiCB('code',...,'url')`：`66` 等待、`67` 已扫待确认、`68` 拒绝、`65` 过期、`0` 成功
3. 成功后从 url 取 `uin`、`ptsigx` → `GET ssl.ptlogin2.graph.qq.com/check_sig`（不跟随重定向）取 `p_skey`
4. `POST graph.qq.com/oauth2.0/authorize`（`client_id=100497308`，`g_tk=hash33(p_skey,5381)`）→ 302 `Location` 中取 `code`
5. CGI `QQConnectLogin.LoginServer.QQLogin {code}`，`comm.tmeLoginType=2` → 凭证

### 微信扫码

1. `GET open.weixin.qq.com/connect/qrconnect?appid=wx48db31d50e334801...` → 正则取 `uuid`；`GET open.weixin.qq.com/connect/qrcode/{uuid}` → JPEG 字节
2. 长轮询 `GET lp.open.weixin.qq.com/connect/l/qrconnect?uuid=...`（超时约 35s，超时视为等待中）→ `window.wx_errcode=...;window.wx_code='...'`：`408` 等待、`404` 已扫待确认、`403` 拒绝、`402` 过期、`405` 成功
3. CGI `music.login.LoginServer.Login {code, strAppid}`，`comm.tmeLoginType=1` → 凭证

### 凭证与续期

- 凭证字段：`musicid`、`str_musicid`、`musickey`、`refresh_key`、`refresh_token`、`access_token`、`openid`、`unionid`、`login_type`、`keyExpiresIn`、`musickeyCreateTime`、`encryptUin`，存入 `StoredAccount.credentials`。
- 续期：`music.login.LoginServer.Login {..., refresh_key, loginMode=2}`，按 `login_type` 组装参数。
- 校验：`music.UserInfo.userInfoServer.GetLoginUserInfo`；退出：`music.login.LoginServer.Logout`。
- 会员：`VipLogin.VipLoginInter.vip_login_base`。

### 播放链接

- `music.vkey.GetVkey.UrlGetVkey {uin, filename[], guid, songmid[], songtype[], ctx=0}`；`filename = 前缀 + mediaMid + 扩展名`。
- 只用明文格式，不接 `EncryptedSongFileType`（mflac/mgg 需解密，另行讨论见 #381）：

| UnifiedAudioQuality | 文件类型（降级顺序） |
|---|---|
| 母带 / Hi-Res | `AI00.flac` → `F000.flac` |
| 无损 | `F000.flac` |
| 极高 | `M800.mp3` → `O800.ogg` |
| 标准 | `M500.mp3` → `C400.m4a` |

- `purl` 为空即该档无权限，按表逐档降级；全部为空返回失败，由 `DownloadUrlResolver` 回退插件源。
- vkey 请求使用桌面参数（`ct=19`、`cv=2201`），`sip` 实测为空，拼接域名取响应 `sip`，缺省 `https://isure.stream.qqmusic.qq.com/`（待阶段 3 用实际链接核对）。

## 业务接口映射

参考实现位于 L-1124/QQMusicApi 的 `qqmusic_api/modules/`：`search.py`、`user.py`、`songlist.py`、`singer.py`、`album.py`、`recommend.py`、`comment.py`、`song.py`、`login.py`；日推见 QQMusicApi-rs 的 `crates/qqmusic-api/src/modules/recommend.rs`。接口均以 `module.method` 的完整形式列出。

| 仓库 / 能力 | 接口 |
|---|---|
| Search | `music.search.SearchCgiService.DoSearchForQQMusicMobile`（单曲/歌手/专辑/歌单）、`music.smartboxCgi.SmartBoxCgi.GetSmartBoxResult`、`music.musicsearch.HotkeyService.GetHotkeyForQQMusicMobile` |
| Library | 自建歌单 `music.musicasset.PlaylistBaseRead.GetPlaylistByUin`；我喜欢 `music.srfDissInfo.DissInfo.CgiGetDiss dirid=201`；收藏歌单 `music.musicasset.PlaylistFavRead.CgiGetPlaylistFavInfo`；收藏专辑 `music.musicasset.AlbumFavRead.CgiGetAlbumFavInfo`；关注歌手 `music.concern.RelationList.GetFollowSingerList` |
| Playlist | 详情 `music.srfDissInfo.DissInfo.CgiGetDiss`；建/删 `music.musicasset.PlaylistBaseWrite.AddPlaylist/DelPlaylist`；改名/改简介 `music.musicasset.PlaylistBaseWrite.EditPlaylist`（先读原资料再整体提交）；增/删/排序歌曲 `music.musicasset.PlaylistDetailWrite.AddSonglist/DelSonglist/SeqSonglist`；收藏 `music.musicasset.PlaylistFavWrite.FavPlaylist/CancelFavPlaylist` |
| 红心同步 | `PlaylistDetailWrite.AddSonglist/DelSonglist` 作用于 `dirid=201` |
| Artist | `music.musichallSinger.SingerInfoInter.GetSingerDetail`、`musichall.song_list_server.GetSingerSongList`、`music.musichallAlbum.AlbumListServer.GetAlbumList`、`music.SimilarSingerSvr.GetSimilarSingerList` |
| Album | `music.musichallAlbum.AlbumInfoServer.GetAlbumDetail`、`music.musichallAlbum.AlbumSongList.GetAlbumSongList`、`music.musicasset.AlbumFavWrite.FavAlbum/CancelFavAlbum` |
| Discover | 日推 `music.srfDissInfo.aiDissInfo.uniform_get_Dissinfo dirid=202`；私人电台 `music.radioProxy.MbTrackRadioSvr.get_radio_track`；推荐歌单 `music.playlist.PlaylistSquare.GetRecommendFeed`；新歌 `newsong.NewSongServer`；新碟 `newalbum.NewAlbumServer`；首页卡片 `music.recommend.RecommendFeed.get_recommend_feed` |
| Comment | 读：沿用并扩展 `QQPlatformCommentRepository`（`music.globalComment.CommentRead`）；写：`music.globalComment.CommentWriteServer.AddComment/DelComment` |
| Cloud | 参考实现无云盘接口，不注册，`supportsCloudDisk=false` |

## 分阶段计划

每阶段独立 PR，主会话负责编译、测试验收与代码审核。

### 阶段 0：协议验证（已完成，脚本未入库）

Python 标准库脚本实测结论（2026-12-21）：

- QQ 扫码、微信扫码两条 Web 协议链路均跑通，凭证字段与上文一致（另含 `nick`、`logo` 可直接用于昵称头像）；两种登录的 `loginType` 分别为 2、1。
- 登录后 `VipLogin.VipLoginInter.vip_login_base` 正常返回，会员标识在 `identity.vip`。
- vkey 公共参数对结果有影响（免费曲目实测）：Web `ct=24` 最高只返回 128/AAC；桌面 `ct=19`（`cv=2201`，不带 QIMEI）可返回 320/OGG/128/AAC。vkey 一律用桌面参数，不用 Web 参数。
- 付费曲目在非会员账号下两种参数均无 `purl`（桌面参数 `result=22`，Web 参数 `result=104003`）。
- 响应 `sip` 为空，需客户端内置默认 CDN 域名。
- **未验证**：会员账号能否取到付费曲目与 FLAC。暂无会员号，第一期按桌面参数实现，拿不到链接统一回退插件源；上线后用会员号补验，若仍拿不到再评估 Android 协议前移。
- 公开搜索接口 `search_for_qq_cp` 已返回空，获取 songmid 改用 `smartbox_new.fcg`，歌曲详情用 `pf_song_detail_svr.get_song_detail_yqq`。

### 阶段 1：路由注册表重构（行为不变）

- 新增 `PlatformEnablement`：`suspend fun isEnabled(platform): Boolean`，内部读 `kugouPlatformEnabled`（阶段 5 再加 `qqPlatformEnabled`），网易云恒为 true。
- 8 个 `Platform*Router` 构造参数改为 `repositories: Map<MusicPlatform, Platform*Repository>` + `enablement`；`route()` 统一为「查表 → 启用检查 → 未注册返回 `UnsupportedOperationException`」。`PlatformPlaylistRouter` 的 `externalStore`、`PlatformCommentRouter` 的 `qq` 只读仓库纳入表中。
- `KugouModule` 拆为平台无关的 `platformRouterModule` + `kugouModule`，各平台模块只注册自己的仓库。
- `PluginModule.isPlatformEnabled`、`RepositoryModule.platformFetcher`、`KugouModule.isKugouEnabled` 改用 `PlatformEnablement`。
- 回归：`PlatformRoutersTest`、`PlatformDiscoverAndCloudRouterTest`、`KugouParity*Test` 全绿，网易云与酷狗行为零变化。

### 阶段 2：QQ 网络与鉴权层

新增 `core/qq` 包，按 `core/kugou` 的分层命名：

- `QqConfig`（UA、ct/cv、appid 常量）、`QqCgiClient`（musicu/musics 合并请求、comm 组装、Cookie、业务码映射为 `AppError`）、`QqSigner`（`zzc_sign`、`hash33`）
- `QqAuthDtos`、`QqAuthService`（QQ 扫码、微信扫码、续期、校验、退出、用户资料、会员）
- `QqAuthProvider : PlatformAuthProvider`，登录/续期成功后 `upsertPlatformAccount(QQ)`
- 契约泛化：
  - `PlatformAuthProvider.createQrLogin(method: QrLoginMethod = QrLoginMethod.DEFAULT)`，`QrLoginMethod` 含 `DEFAULT/QQ/WECHAT`（第二期加 `APP`）；网易云、酷狗忽略参数。
  - `SessionMonitor`：失效检测与冷却从写死酷狗改为遍历 `PlatformSessionRegistry`，由 provider 声明 `isSessionInvalid(error)`；酷狗现有失效码逻辑迁入 `KugouAuthProvider`。
  - `KugouLoginViewModel` 泛化为 `PlatformLoginViewModel(platform)`，酷狗沿用，QQ 第一期只开放扫码方式。
- `PlatformSessionRegistry` 注册 `QqAuthProvider`；新增 `qqModule`。
- 测试：签名/hash33 固定向量、`ptuiCB` 与 `wx_errcode` 解析、凭证落盘、续期、失效码映射（MockWebServer）。

### 阶段 3：播放

- `QqPlaybackService`：vkey 请求、音质映射与逐档降级、`sip` 拼接；歌曲详情 `music.pf_song_detail_svr` 取文件尺寸以计算可用音质。
- `QqPlaybackProvider : PlatformPlaybackProvider`：`resolvePlayback`、`getLyrics`（复用 `QqLyricsClient`）、`getQualityLevels`；注册到 `PlatformPlaybackRouter`。
- `UnifiedAudioQuality.fromCode` 增加 QQ 映射。
- 测试：音质降级、无权限回退返回失败、未登录路径。

### 阶段 4：QQ 平台仓库

- `QqPlaylistService`、`QqSearchService`、`QqArtistService`、`QqAlbumService`、`QqDiscoverService`、`QqLikeService`、`QqCommentService`
- `QqPlatform{Search,Library,Playlist,Artist,Album,Discover,Comment}Repository` 注册进阶段 1 的路由表；`QQPlatformCommentRepository` 并入 `QqPlatformCommentRepository`。
- 搜索页 QQ Tab 从 `QQSearchProvider` 外部链路切换到平台链路；`SongLinkPlayback`、`LinkPreviewResolver` 的 QQ 分支改走 Unified 模型。
- `PlatformCapabilities.QQ` 按实际能力更新（`supportsQrLogin`、`supportsDailyRecommend`、`supportsPersonalFm`、`supportsLikeSync`、`supportsPlaylistCreateEdit`、`supportsCommentSend` 等）。
- `SongLikeRepositoryImpl` 接入 QQ 红心同步。
- 测试：各 DTO 解析、分页、`QqParitySharedTest`（对照 `KugouParitySharedTest`）。

### 阶段 5：双端界面

采用统一实现：酷狗界面与共享逻辑改为按平台参数化，QQ 与酷狗共用一套，不新建 `Qq*ViewModel` 或 QQ 专属页面。分四个 PR，每个都同时覆盖 Android 与桌面端。

共同约束：

- 平台差异只由 `PlatformCapabilities`（能力）、`PlatformEnablement`（开关）和平台文案决定，业务与界面不再直接比较 `MusicPlatform.KUGOU`；确属酷狗协议的特例（客户端模式、概念版领会员、风控验证）保留。
- 可浏览平台由一处清单声明，5-1 只含网易云与酷狗，5-2 加入 QQ。
- 已落盘的标识保持兼容：`kugou_daily`、`kugou_rank:`、偏好键名、播放历史中的平台键。
- `qqPlatformEnabled` 默认开启。关闭时 QQ 搜索、评论只读、插件播放与当前版本一致。

#### 5-1 通用化（行为不变）

- `PlatformEnablement` 增加可观察接口，替换各处直接读取的 `kugouPlatformEnabled`。
- `KugouLoginViewModel` → `PlatformLoginViewModel(platform)`；`KugouMusicViewModel`、`KugouCategoryPlaylistsViewModel`、`KugouFollowNewViewModel`、`KugouProfileViewModel` 及对应双端页面改为平台参数化。
- 歌单、音乐库、收藏、歌手、播放器、私人 FM、最近播放、搜索、首页、评论中写死酷狗的分支改为按平台处理。
- `HomeViewModel` 的 `kugou*` 状态字段收拢为按平台区分的状态。
- 回归：现有酷狗与网易云测试断言不变，新增以 QQ 为参数的共享逻辑测试。
- 双端界面中按酷狗写死的入口与展示不在本 PR 改动，随 5-2 至 5-4 对应功能一并改为按平台处理。

#### 5-2 登录和设置

- `qqPlatformEnabled` 接入设置页与 `PlatformEnablement`；关闭时评论只读等旧链路继续可用。
- 登录组件支持 QQ/微信扫码切换；按能力隐藏手机登录。
- 多平台账号管理、引导页登录入口、侧栏账号与个人页，相关界面改为按平台处理。
- 合并前实测 QQ 扫码与微信扫码登录。

#### 5-3 音乐库和评论

- QQ 自建/收藏歌单、收藏专辑、红心、最近播放，以及建歌单、加歌、排序、删除入口。
- 音乐库、歌单、歌手、云盘界面与播放、下载、投屏中写死酷狗的判断逐处核对后改为按平台处理；播放器的歌手卡片与关注补 QQ 实现。
- 评论改用 `CommentRead` 新接口，按 `IsSelf` 判断本人评论，开放点赞、发表、回复、删除。
- 红心失败回滚按编辑序号只撤销对应的一次操作。
- 补歌词换行还原、`dir_show==2` 断言；复验收藏歌单封面、专辑顺序、删除评论子码。

#### 5-4 首页

- 首页与搜索界面改为按平台处理，移除搜索层保留的酷狗转发属性。
- 平台切换沿用现有样式增加 QQ；日推、电台、推荐歌单、新歌新碟、排行榜、歌单分类。
- `QqPlatformDiscoverRepository` 补齐排行榜（`ToplistInfoServer.GetAll/GetDetail`）、分类（`PlaylistSquare.GetAllTag`）与分类歌单；推荐流卡片解析修正。
- QQ 无云盘与关注歌手新作品，隐藏对应入口。
- `OpenSourceCredits` 增加 QQMusicApi 致谢；`qqPlatformEnabled` 改为默认开启。

### 阶段 6（第二期）：手机验证码登录

QQ 音乐 App 扫码不做。不引入新依赖，不模拟设备指纹。

**实测结论（2026-12-23，真实手机号）**

- 身份只需 `ct=11`、`cv=v=20090008`、`chid=10003505`、`tmeAppID=qqmusic`、`OpenUDID=udid=<随机 ID>`、`os_ver=14`、`phonetype=Android`，UA 为 `QQMusic 20090008(android 14)`；不带网页端 `comm` 字段、Cookie、QIMEI 与会话。发送与登录须用同一随机 ID。
- 发送：`music.login.LoginServer/SendPhoneAuthCode`，参数 `tmeAppid=qqmusic`、`areaCode=86`、`phoneNo`，`comm` 加 `tmeLoginMethod=3`。首次返回 `20276` 与 `securityURL`。
- 人机验证：打开 `securityURL`，页面调用 `Music.client.open('ui','setSecureVerificationStatus',{status})`，`0` 通过，`1` 用户关闭；不返回票据，通过后原样重发即可。
- 登录：`Login`，参数 `code`、`loginMode=1`、`phoneNo`，`comm` 再加 `tmeLoginType=0`；返回 `loginType=2`，安卓端身份与应用内的网页端身份续期均已实测成功。
- 业务码：`20274` 手机号未绑定 QQ 音乐账号；`20271` 验证码错误；`20279` 设备数超限；`100001`、`104604` 过于频繁；`104400` 手机号无效（不能当作登录失效处理）。

**人机验证组件（扩展酷狗现有实现）**

- `KugouCaptchaBroker` 改为平台通用的验证桥，请求分两类：腾讯滑块（酷狗，返回票据）与网页验证（QQ，只返回是否通过）。双端各保留一套弹窗/窗口，按请求类型加载内容。
- 酷狗的并发合并、取消冷却、超时行为不变；QQ 由用户主动触发，不受冷却影响也不产生冷却。两个平台同时请求时排队，不互相顶掉。
- 登录界面关闭或协程取消时，验证窗口随之关闭。
- 验证链接含手机号：不写日志；只接受 `https` 且域名为 `qq.com` 及其子域，主框架跳转同样限制。

**登录流程与界面**

- `20276` → 弹出验证 → 通过后重发一次；仍为 `20276` 时提示改用扫码。取消、超时、无可用浏览器分别提示。
- QQ 登录先分“扫码 / 手机号”，扫码内再选 QQ 或微信；酷狗、网易云界面不变。
- 手机号、验证码、凭据不写日志。

## 风险

| 风险 | 应对 |
|---|---|
| 会员账号能否取到付费曲目/FLAC 未验证（手头无会员号） | 先按桌面参数实现并回退插件源；上线后补验，必要时 Android 协议前移 |
| 接口风控/参数变动 | 版本常量集中在 `QqConfig`；失败统一回退插件源 |
| 阶段 1 重构波及面大 | 独立 PR，行为零变化，现有路由与酷狗测试兜底 |
| QQ 搜索切换链路影响现有搜索/深链 | 阶段 4 回归搜索、分享、深链、播放历史 |
| 加密音频格式 | 本期不支持，降级到明文格式；后续讨论见 #381 |

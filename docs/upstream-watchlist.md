# 上游观察名单

规则见 `docs/SOP-上游跟踪与发版.md` 第 1.0 节。一条一行：`sha` + 主题 + 不跟/缓跟理由 + 复查条件。

## 当前基线

- `upstream_baseline: 2982dacd`（2026-12-31 复核；`09187695`、`e131b6ec`、`fae61c2b` 三条 1.0.39 跟完，`b04609c7`、`9825154b` 两条 1.0.51 跟完，`e5af4bed` 1.0.53 跟完。基线之后新增三条：`2982dacd`、`678616c8` 不跟（官网/README），见下表）
- 复核方式：`gh api repos/ingriddaleusag-dotcom/Koreplay/commits?per_page=N`（本轮本机代理不可用，`git fetch upstream` 走不通，改用 GitHub API 直连逐条核对）；`H:\up-fresh` 镜像头落后（`9b06ae7`），不能用来判断上游最新状态
- 注：上游上一次对 `main` 做过强制推送（`+ 2102ad2...9245fc1`），但 `9245fc1` 仍以 `2102ad2` 为祖先，本仓历史未被牵连

## 基线之后、尚未跟的提交

| sha | 主题 | 处置 | 理由 / 复查条件 |
| --- | --- | --- | --- |
| `9245fc1` | 修复听书插件独立升级时与旧版界面的章节解析兼容问题 | 两半都已跟（B7 → 1.0.29 代码侧；B8-B → 1.0.31 打包侧） | 代码侧：audio 不再依赖宿主 `DrpyReadingSite.chapterFlag`，改本地 `substringBefore` 解析。打包侧：同一条提交还改了 `classCapability`，把 `reading.data.ReadingSource` 与 `data.EpisodeReading/ReadingPosition/ReadingResponse` 判给 host（B8-B 照抄，含 4 条断言）；它的 `R$font→ui / 其他 R$→host` 两条在 B8-C（1.0.32）已跟（先前判定「扩展无 R 类 import」有误：zhuiju 的 `RecommendDesign.kt` 确实只用 `R.font.style2_inter_*`，归属后随 ui 一起解析） |
| `658be0f` | 百变 Emby 通透轮播玻璃视差与分区卡片，修滑动卡顿与海报居中黑块 | 已跟（1.0.35，B10） | 只动 `ui/home/rfw/**` 与 `.rfwtxt` 模板。**单独跟它会缺 `RfwGlass.kt`**：它的父链上还有 `49e437a`（竖屏 + 液态玻璃，新增 `RfwGlass.kt` 289 行），两提交必须同批。本批 12 文件 + 模板 + 测试全量按 blob 取，changed 仅 ui 两 ABI。真机验证见 SOP 附七 |
| `49e437a` | 百变Emby通透风格支持竖屏，升级液态玻璃与深色动态取色 | 已跟（1.0.35，B10） | 与 `658be0f` 同批：新增 `RfwGlass.kt`、改 `RfwMorph/RfwPeek/RfwSkins/RfwWidgets/RfwCarouselScene/RfwSchema/RfwHomeContent` 与模板 381 行。本仓此前停在它的父提交 `f39b168` 状态（32 文件里 28 个字节一致），所以是「快进两提交」而不是「挑着搬」 |
| `6471e70` | 重构官网页面、院线海报墙、TMDB 详情页 | 不跟 | 只动 `website/**`，与客户端无关 |
| `678616c8` | 在项目和官网说明页展示下载统计与 Star 增长趋势 | 不跟 | 只动 `README.md` 与 `website/README.md`，与客户端无关 |
| `2982dacd` | Switch stats cards to custom domain and add PC repo card | 不跟 | 官网统计卡片换自定义域名 + 加 PC 仓库卡，只动站点资源（API 未返回 app 侧文件）；与客户端无关 |
| `e5af4bed` | 插件市场支持按目录配置异步上报下载次数 | 已跟（1.0.53，B15） | market 层 4 文件照抄：`MarketCatalog.statsEndpoint`、`parseMarketCatalog` 只收 https 且长度 ≤ 2048、独立 5s `statsCalls` 通道、信封后 `reportDownload` 异步发，payload 仅 `id/kind/version/abi`。两处适配：本仓 `catalog` 可空但 129 行早退后已可推断非空（写法与上游一致），测试夹具改中性地址。**目录不下发 `statsEndpoint` 时零请求，行为与 1.0.52 等价**；要真产生数据需市场仓 catalog 加字段 + 一个 https 接收端（见 SOP 附十四） |
| `2ccb93e` | 移动端按播放返回链接自动打开小说或漫画阅读器 | 已跟（1.0.33） | 扩展侧 15 文件中 12 个此前已随 7576b0c1 落过；本批只补宿主侧三件（DetailUiState.reading / DetailViewModel 的 Read 分支与 readingResume / MobileRoot 覆盖层）。单测 4/4，真机零 Rejected；端到端待真源（无 return novel:// 的站源），见 SOP 附六 |

## 本轮（39f7256 → 2102ad2，14 提交 / 78 文件 / +5880−1507）分批处置

| 批次 | 版本 | 内容 | 处置 |
| --- | --- | --- | --- |
| B1 | 1.0.23 | 音乐页外挂字幕（427220c/13cce8b/ea0cbb4） | 已跟，已发版 |
| B2 | 1.0.25 | 短剧归类口径 + category 中文键（4184cfe 系） | 已跟，已发版 |
| B3 | 1.0.26 | 站源健康 + 聚合搜索（d34e6e8/16b2fd1/0734ae0/50176c8） | 已跟，已发版 |
| B4 | 1.0.27 | 阅读·漫画·听书全类型站源 + 请求头透传（b443272/b9639b3） | 已跟，已发版 |
| B5 | 1.0.28 | ext/audio 听书整包（14 文件） | 已跟，随 1.0.28 发版 |
| B6 | 1.0.28 | 短剧协议文档口径 + reading README + MusicSubtitleDeviceTest | 已跟，随 1.0.28 发版 |
| B7 | 1.0.29 | 听书章节解析本地化 + 阅读/漫画边界（9245fc1 代码侧） | 已跟，已发版 |
| B8-A | 1.0.30 | 发布链治理：host-only 发布、扩展复用判定（SOP 附三） | 已跟，已发版 |
| B8-B | 1.0.31 | 包边界：reading 协议层判 host + ui 独立计数（SOP 附四） | 已跟，已发版 |
| B8-C | 1.0.32 | 包边界：`R$font`→ui、其余 `R`/`R$*`→host + 更新日志生成器 `$` 转义（SOP 附五） | 已跟，已发版；changed 仅 ui |
| B9 | 1.0.33 | 播放返回自动开小说/漫画阅读器（上游 `2ccb93e`，SOP 附六） | 已跟，已发版 |
| B10 | 1.0.35 | 首页液态玻璃视差与分区卡片（上游 `49e437a` + `658be0f`，SOP 附七） | 已跟，已发版 |
| B11-A | 1.0.36 | 依赖安全升级：gson 2.10.1→2.15.0、jsoup 1.14.1→1.24.1、commons-io 2.11.0→2.22.0、zxing core 3.3.0→3.6.0；`upstream-audit.yml` 的 setup-python/upload-artifact 归一到 v7（SOP 附八） | 已发版；changed ui + novel + quickjs（依赖改动使两扩展符号面失效，必须同批装）。**修正**：其中 **gson 2.15.0 已在 1.0.37 回退到 2.10.1**（`1822b377`，根因 R14：Gson≥2.11 对匿名 `TypeToken` 加严 → Hawk 列表解码全线 `Converter failed`）；现解析值仍是 2.10.1，此项**永不再试**，除非先重写 Hawk 那层调用 |
| B12 | 1.0.36 | 设备 `no_backup/plugins/` 旧包清理：9 个 1.0.1/1.0.2/1.0.3 级运行时插件走市场更新升到 1.0.27，插件管理「版本状态：全部为最新」 | 已完成；comic 1.0.30 号段归一化按既定口径等其下次真实内容变化 |
| B11-B | — | androidx/coil 补丁档（activity-compose 1.13.1 / lifecycle-compose 2.11.1 / coil3 3.7.0）+ compileSdkMinor 1 | **不跟**：改动宿主导出符号面，supported-ui 1.0.8 缺 10 个符号（jsoup Element / compose LazyDsl），计划阶段门禁拦截；需 UI 协议迁移，与「不强制更新插件」口径冲突（SOP 附九）。**2026-12-30 本地复现结案**（SOP 附十二）：`tools/dev/check-supported-ui.py` 在 coil3 3.7.0 + `compileSdkMinor 1` 的本地包上原样复现「10 missing」并点全名字，根因是 coil-compose 3.7.0 把 compose 抬到 1.13.x、重载签名变（多 `OverscrollEffect` / `FontFamily$Resolver` 形参），**不是 coil 自身缺符号**；单升宿主无解，故维持不跟。迁移的后果、发布前置与回滚路径见 `docs/audit/ui-protocol-migration-impact.md`（结论：先补落难页解释，再谈协议迁移）。**2026-12-31 落难页已落地 1.0.52**（SOP 附十三，`acceptance-1.0.52.json`）：被拒/缺失原因摊开展示 + 一键直达市场；同时纠正「留旧 ui 必被拒」——ui 1.0.17/1.0.18 对新宿主预检 PASS、真机可正常进首页 |
| B11-D | — | pyramid ujson 5.11.0→6.1.0 | **不跟**：Chaquopy 17 强制 `--only-binary=:all:`，Android 包只来自 chaquo.com/pypi-13.1，该索引 ujson 最高 5.11.0；锁 6.1.0 直接 ResolutionImpossible（雷区清单 R13） |

## 1.0.51 周期（`e131b6ec` → `9825154b`，两条）

| 批次 | 版本 | 内容 | 处置 |
| --- | --- | --- | --- |
| B13 | 1.0.51 | 设置页自适应搜索入口（上游 `9825154b`，29 文件 / +1308−324）：`SettingsSearch.kt` + `SettingsSearchCatalog.kt` + `SettingsScreen.kt` 重写，各设置页加 `settingsSearchAnchor` 锚点，`MobileExtension.SettingsEntry.searchLinks`，`MobileRoot` 搜索导航与返回栈 | 已跟（提交 `b5315ea5`）。裁剪口径：本仓**无**「AI 字幕」「开源贡献者」两个页面，删除对应 `page(...)` 与索引项；`PlaybackSettingScreen.kt` 里上游给「清除共享记录」「播放失败自动换源」加的锚点因本仓无该功能整 hunk 丢弃；补「局域网遥控」索引（文案按本仓 `LanRemoteScreen.kt` 实际标题核对）。另修 `TmdbInlineUiTest` 早前的 `GlobalPlayerSession` 签名失配 |
| B14 | 1.0.51 | 收藏页自定义改名 + 推送视频 TMDB 匹配 + 推送弹窗自定义名称（上游 `b04609c7`，19 文件 / +1557−106）：`FavoriteRenameDialog`、`PushTitlePolicy`、`MovieCollect` 改名落库、`MobileRoot` 收藏三路路由（`FavoriteTmdbRoute`）、`PushDialog` 自定义名称 | 已跟（提交 `5836d776`）。裁剪口径：本仓**无**「换海报」功能，整段删 `onChangeCover` 链路（`SelectionDock` / `FavoriteHeroMoreButton` 菜单只留改名 / 匹配 TMDB / 取消收藏）；`libraryDisplayTitle` 取自上游 `LibraryPosterStyle.kt` 同名实现，单独落 `LibraryDisplayTitle.kt`（本仓没有该文件其余成员，不整包搬入）。推送弹窗「自定义名称」已于 2026-12-30 真机验通（验收单 c12，见 `docs/audit/push-custom-name-verify.md`：名称 `PushNameTest` 一路到播放标题 / 迷你播放器 / 弹幕注入）。**推送占位标题 → 先弹手动搜索**（`FavoriteTmdbRoute.PromptPushSearch`）也已真机验通（验收单 c14，见 `docs/audit/push-placeholder-prompt-verify.md`）：判定不在播放页，而在「从收藏点开这条推送」时——直链视频标题就是 URL，同样命中 `isGenericPushTitle`；弹出的是 `pushManualPrompt` 变体「关联 TMDB 影视信息 / 直接播放 / 搜索 TMDB」，搜索框强制为空、「直接播放」直接进详情。口径按上游保留（三把开关可关）。附核对结论：`data/PushTitlePolicy.kt` 与 `ui/tmdb/TmdbSheets.kt` 与上游 `9825154b` **逐字节相同**，`MobileRoot` 的 `favoriteTmdbRoute()` / `shouldResolveFavoriteTmdb()` 行行对应。 |

**发版状态**：Release `v1.0.51` 已出（CI run `52724059657` success，资产 APK + ui 1.0.51 + zhuiju 1.0.29 + nodeprojects 1.0.28），市场仓 `market-1.0.51` 已同步（run `52727815765` success，7 个资产 + catalog.json 指向 1.0.51）；验收单 `docs/audit/acceptance-1.0.51.json` 现 **c1–c14 全 pass、3 项 pending**，已随 Release 上传（同日补 c12 推送自定义名称、c13 TMDB 匹配、c14 推送占位标题引导，共三次 clobber 重传）。

**B14 附带依赖核对（espresso-core 3.7.0）**：上游 `b04609c7` 给 app-mobile 加了 `androidTestImplementation espresso-core:3.7.0` + `androidx.test:runner:1.7.0`（上游 `9825154b` build.gradle:316-319 同样四行，我们是逐行跟的）。核对结论：**与 supported-ui 门禁无关**——`:app-mobile:dependencies --configuration universalReleaseRuntimeClasspath`（1452 行 / androidx 744 条）里 `espresso`、`androidx.test` 命中 0；已发布 1.0.51 APK 的两个 dex 里无 `Landroidx/test/espresso/…;` 类型描述符，唯一命中是 media3 `ParsableByteArray.isRunningInTest()` 的资源探测字面量 `"androidx/test/espresso/Espresso.class"`；`compileUniversalDebugAndroidTestKotlin` 1m22s BUILD SUCCESSFUL。门禁钉的是 **ui 插件产物的 sha256 + 宿主导出集**，测试框架坐标不进 release dex，动不了导出面。详见 `docs/audit/pending-closeout-1.0.51.md`。

**TMDB 验证**：c13 把「匹配 TMDB」链路在官方包上跑通了——Access Token + API 代理 `http://127.0.0.1:18080`（PC 转发器经 7890 出网，`adb reverse` 打通）、搜索「寻龙记 45745」、TMDB 详情、封面回写全通；用例 A（自定义名 `Sintel`）标题保留只换封面，用例 B（无名称、URL 当标题，泛化）标题被回写成「寻龙记」。详见 `docs/audit/tmdb-match-verify.md`。Token 只在设备与临时验证里，**不入仓库**。顺带确认「自动刮削」也在真机上跑通（`/3/search/tv?query=<短剧名>` 批量 200）。

**版本号种子**：`tools/plugin-api/versions.json` 已整体对齐到 v1.0.51 已发布基线（此前 ui 还是 1.0.36 等老种子，导致本地构建产出「版本更低」的假象）。语义上「声明==已发布」会被忽略、不影响发版；comic 1.0.30 / novel 1.0.30 也因此不再需要「归一到低号」——降号被发布侧单调性禁止、纯抬号被 `check_version_only_republish` 拦，本框架下没有降号的执行形态。对齐后本地 `assembleUniversalRelease` 复验通过（5m28s / BUILD SUCCESSFUL），产出的 14 个插件 `pluginVersion` 与基线逐一致（ui 1.0.51、zhuiju 1.0.29、nodeprojects 1.0.28、quickjs 1.0.28、comic/novel 1.0.30、audio 1.0.3，其余 1.0.27），不再需要 `-PmobileReleaseVersionFile` 绕。


| 主题类型 | 处置 | 理由 |
| --- | --- | --- |
| `audio/comic/novel` 读宿主 `reading.ui.*` 小件（`ReadingFullscreen` / `AudioWaveBars` / `ReadingCoverPlaceholder` / `ReadingDomain` / `readableName` / `rememberCoverColors`） | 缓跟（与上游同构，不改） | 2026-12-30 复核：上游 `ext/audio/AudioFullscreen.kt` 与本仓逐字相同，`AudioMiniBar.kt` 亦同时 import 上述 6 个 `reading.ui` 符号。补充量化（同日二次核对）：`ReadingFullscreen` 本身只是**状态桥**（`set`/`isActive`/`anyActive`/`setNavHidden`/`isNavHidden`/`shouldHideHostNav` 六法）；真正的重量是 audio 的 7 个界面（AudioHomeScreen 17 / AudioDetailScreen 20 / AudioPlayerScreen 10 / AudioHistoryScreen 12 / AudioTabScreen 6 / AudioVinylStage 2 / AudioMiniBar 6）合计 import **40+ 个** `reading.ui` 设计包符号。这些类已由 `classCapability()` 判给 **host**，插件包内无 ui 代码（R15），运行时由宿主 dex 解析。要拆需抬 `hostApi` 的 ui 协议 → 老 audio/novel 插件按 `binaryContracts` 判 incompatible（真机 `Validated N-2 / Loaded 少 2 项`），即强制插件同批更新，与「不强制更新插件」冲突；只挪状态桥 + 留 shim 不破二进制但收益近零。复查条件：上游把这份设计包抽成协议层，或下一次必须抬 ui 协议时顺手做 |
| 上游「新增接口即激活」（R16 原行为） | 不跟（本仓已改「新增只进列表」） | 见 `docs/audit/api-line-persist-verify.md` 第二节：实测新增即激活会打断当前页面并弹「切换失败」。本仓只保留两种情况自动激活：无当前接口、编辑当前接口 |
| 3D 书架、黑胶播放页、仿真翻页等阅读 UI 重构 | 缓跟 | 依赖完整 reading 栈，先有功能再谈视觉 |
| 上游把 29 个 `.so` 放回 git 索引 | 不跟 | 与本仓原生库归档策略冲突 |
| 上游自有站点/域名、Trakt 账号配置 | 不跟 | 品牌与凭据必须是自己的 |
| TLS 严格校验放宽 / 按域名放行 / 签名 guard 可轮换 | 不跟 | 降低安全基线 |
| 市场仓历史重写 / 可写市场仓 PAT 进主仓 secret | 不跟 | 违反凭据最小化 |
| 上游缺 `ci.yml` 的发布口径 | 不跟 | 本仓已有发布链与门禁 |
| 上游 README 品牌口径 | 不跟 | 品牌是「视界」 |
| 猫源 `https://9280.kstore.vip/cat/index.js.md5` | 不进仓库 / 不进站点白名单；仅作真机测试接口 | 来源不可控，不能进代码与市场。但 2026-12-30 已在 1.0.51 官方包上做端到端冒烟（Node 服务启动、首页分类、详情、内联播放、短剧频道、冷启持久化全通），见 `docs/audit/cat9280-node-source-verify.md` |


## 复核备忘（2026-12-29，B8-B 期）

- 复核方式：`git show origin/main:<path>`，不要看本地 `main` 分支——本仓 `H:\up-fresh` 的本地 `main` 停在 `9b06ae7`，比 `origin/main` 落后 5 个提交，误读会得出「上游有新提交」的错误结论。
- 上游版本语义实证：`v2.0.0-build.3` = APK 1.0.22 + ui 1.0.25（ui 高于本体 3 个号），同批只附 audio/comic/novel 1.0.1；`build.2` = 1.0.21 + ui 1.0.23 + media3 1.0.10 + quickjs 1.0.3 + zhuiju 1.0.13；`build.23` = 1.0.20 + ui 1.0.22 + media3 1.0.9。结论：ui 与本体各算一套号，每次只发内容真变了的组件。
- 上游插件身份定义（`docs/player-plugin-release.md` 原文）：「无引用关系的 UI/扩展实现、应用版本、更新日志、发布脚本和整包 R8 输出不属于播放器输入」。即插件身份来自源码 import 闭包、复用判定来自运行时合同，不看包字节。
- 未跟且已确认不跟：`mobile-protection.gradle` 里的 `acceptsSignedGuardChanges: true`（放开签名轮换）。

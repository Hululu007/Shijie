upstream_baseline: 39f7256 2026-12-29（导航批 nav-refine 融入点，发版 1.0.21）
previous_baseline: 5e9759f 2026-12-29（1.0.20 发版基线）；9b06ae7 2026-12-28（第三批 3a 开工点）

# 与上游 Koreplay 的差异台账（Divergence Ledger）

上游：`ingriddaleusag-dotcom/Koreplay`，跟踪镜像 `H:\up-fresh`（浅克隆，`git cat-file -p HEAD:<path>` 取权威内容）。
本仓：`H:\Koreplay`（Android 端「视界」，`applicationId com.freeplay.mobile`）。

## 一、移植规则（防屎山）

1. **引擎层不做手改**：`ui/player/**`、`data/DetailViewModel.kt`、`data/DetailUiState.kt` 等上游事实源文件一律整份覆盖，不在其中做局部手改，避免下次合并再冲突。
2. **本地差异集中托管**：本地独有的页面、导航、品牌文案集中在少数 UI 文件（`ui/MobileRoot.kt` 等），且必须在本台账登记。
3. **临时降级必须留痕**：任何为编译而做的空实现/占位，都要在台账“临时降级”表里登记，并写明接回版本。
4. **取上游内容不用 raw.githubusercontent**：该域名会返回陈旧 CDN 内容（实测 21 个文件里 18 个与权威体积不符），只走 `H:\up-fresh` 或 `git cat-file`。
5. **每次移植后过三道闸**：`tools/ci/check-consistency.py`、8 个 `tools/ci/test-*.py`、`:app-mobile:compileUniversalDebugKotlin`。

## 二、当前本地独有差异（MobileRoot.kt，共 56 块 / 200 行）

| 类别 | 内容 | 处置 |
| --- | --- | --- |
| 品牌与文案 | 「视界 本体」「界面插件」等中文文案，tab 名 | 永久保留（品牌必须是自己的） |
| 页面与导航 | `Page` 枚举含 `SpecialSources`/`LanRemote`/`Changelog`/`WallpaperSetting`/`CacheManage`；`navigationItems`、`shortDramaAvailable`、`visibleTabs` 本地实现 | 保留（1.0.17 特殊源归类依赖） |
| TMDB 栈 | 本地 `TmdbNavigationOverlay` / `TmdbStackHost` 实现 | 待评估：上游已并入全局播放栈，第四批统一 |
| 内联播放器 | 页面内自建 `PlayerSession` + `PlayerHost`，`onDispose` 里 `release()` | **本轮要替换**为上游 `GlobalPlayerSession` + `GlobalPlayerRuntime` + `MiniPlayerHost` |
| 生命周期 | `detailVm.close()`、`navForward`、`openingItem` 等本地时序 | 保留，逐块对齐上游语义 |

## 三、临时降级（必须接回）

| 位置 | 降级内容 | 现状 | 接回版本 |
| --- | --- | --- | --- |
| `ui/player/GlobalPlayerRuntime.kt`、`PlayerSession.kt` | VPM 上报：`VpmRuntime` / `PlaybackSession.Event` 改为本地 `VpmEvent` 空实现 | 编译通过，功能空缺 | 第四批（VPM + AI） |
| `ui/MobileRoot.kt` | 全局会话/小窗/跨站续播尚未接线，`GlobalPlayerRuntime` 等目前无调用点 | 新功能不生效 | 第三批 3a 收尾 |
| `PlayerSession.saveToGallery` | 仍用 `koreplay_` 前缀与 `Pictures/Koreplay` 目录 | 品牌残留 | 第三批收尾一并改 |

## 四、明确不跟上游

- 上游把 29 个 `.so` 放回 git 索引（本仓已 `git rm --cached` + LFS/Release 资产归档）。
- 上游无 `ci.yml`、dependabot、issue 模板。

## 五、待办（按顺序）

1. `MobileRoot.kt` 播放接线：`LocalGlobalTmdbInline` provider + `GlobalPlayerRuntime`/`GlobalTmdbInlineRuntime` + `MiniPlayerHost` + `PlaybackPrefs.crossAreaMini` 分支，内联播放改走全局会话。
2. 接线后真机验小窗、跨站续播、失败自动换源，再升 1.0.18 发版。
3. 第四批 VPM 接回 `VpmEvent` 占位；reading 全集、听书单列一批。

## 六、上游增量审查：`2ccb93e..5e9759f`（3 个提交，26 文件，+475/−68）

审查方式：先 `git diff --stat` 看变更面 → 正则扫危险面（`Runtime.exec`/`System.load`/`addJavascriptInterface`/无障碍/录音/短信/通讯录/明文 http）**全部 0 命中** → 逐文件读 diff。唯一外联是上游自己的 `Koreplay-site` raw，与既有站点一致；唯一新增文件 `tools/ci/verify-upgrade.py`。

上游这批的核心是一件事：**把「native guard 可以轮换」写进协议**（签名清单认证 `guardSha256` + GCM 把它当 AAD），于是删掉运行时的 guard 摘要比对，并配套改了插件兼容判定与发布闸。

### 跟（可直接吸收）

| 文件 | 内容 | 理由 |
| --- | --- | --- |
| `plugins/manager/PluginCompatibility.kt` `checkSymbols` | 类符号缺失时允许「新增接口」：`C|` 开头且旧接口是超集即兼容 | 修真实 bug：旧插件 import 的类新增接口不该判不兼容。需与我们 `verify-protection.py` 的 `missing_symbols` 语义对齐 |
| `ui/adaptive/WindowLayout.kt` | 补 `tabContentPadding()` / `bottomNavClearance(portrait)` 的 `@Deprecated(HIDDEN)` 桥 | 已发布旧插件按 JVM 描述符链接这些签名；我们亲身踩过「旧 ui 插件仍在设备上」 |
| `ui/theme/SystemBarIcons.kt` | `@JvmName("getEffective")` 的 `Boolean?` 兼容 getter | 同上，旧 ui 插件链接原始 getter 描述符 |
| `proguard-rules.pro` | 4 条 `-keepclassmembers`（`SystemBarIcons.getEffective`、`CollectionsKt.minus`、`TmdbApi.getXxxImages$default`、`WindowLayoutKt` 两个方法） | 配合上面三条桥，防止 R8 裁掉旧插件依赖的描述符 |
| `res/values-v31/styles.xml`、`values-night-v31/styles.xml` | `windowSplashScreenAnimatedIcon` 指向 `@mipmap/ic_launcher_foreground` | Android 12+ 启动图标缺失的视觉修复 |
| `tools/ci/package-apk.py` | 新增 `EXPECTED_HOST_VERSION` 与 APK `versionName` 的比对 | 更早失败（打包时就报），不用等 15 分钟构建完才被拦 |

### 改造后跟（借思路，不照抄）

| 上游做法 | 我们的做法 |
| --- | --- |
| `tools/ci/verify-upgrade.py`：用**固定 SHA 的 SDK 契约快照** + 从市场 catalog 与 Release 资产拉**全部 46 个历史插件包**，逐个对新本体做兼容校验，少一个就失败 | 值得学的正是这一层「旧插件全量回归闸」，我们目前完全没有。做法要按我们的目录改：源改成本仓 `H:\Koreplay-market` 的 `catalog.json` 与 `mine` 的 Release 资产，数量断言改成「基线里登记的全部插件」而不是硬编码 46。计划与第四批一起做 |
| `tools/ci/plugin-reuse.py` 新增 `check_rolling_upgrade()`：对 `(已发布, 本次选中)` 与 `(本次选中, 已发布)` 两种安装顺序都验证依赖符号 | 我们是「包指纹复用 + guard 固定」，同样存在「用户先更新插件再更新本体」的顺序问题，值得照这个双向思路补一条闸 |

### 不跟

| 文件 | 内容 | 不跟理由 |
| --- | --- | --- |
| `bootstrap/CapabilityBootstrap.java` | 删除运行时 `guardDigest()` 比对，改为只校验 `guardSha256` 是 64 位十六进制 | 这是把安全边界放宽。我们的模型是「固定 guard（1.0.8 那两份）+ 插件必须与本体同源 guard」，跟了等于自废校验 |
| `plugins/PluginPackageInstaller.kt`、`PluginCompatibility.checkGuard` | 删除安装期的 guard 匹配检查 | 同上 |
| `tools/ci/mobile-release.py`、`verify-protection.py`、`market-compatibility.py`、`plugin-reuse.py` 的 `acceptsSignedGuardChanges` 分支 | 允许 guard 轮换后复用旧包、放宽 UI 兼容检查 | 与我们的 `KOREPLAY_OLLVM` 固定 guard 流程冲突；我们宁可强制重封 |
| `plugins/market/MarketModels.kt`、`MarketRepository.kt`、`MarketViewModel.kt` | 市场目录新增 `currentEntries`、`incompatibleHostVersions`、`acceptsSignedGuardChanges` | 属于上游 catalog schema 演进；我们的 catalog 格式已单独成篇，不能跟着漂 |
| `.github/workflows/release.yml`（+83） | 独立 SDK 构建与 DEX 依赖核验步骤 | 我们发布链已定型（含 5 个内嵌 test + guard 校验）；只借鉴思路，不合并工作流 |
| `app-mobile/build.gradle` | `versionName` 1.6.0 → 2.0.0 | 上游自己的版本节奏；我们的版本由发布基线 +1 决定（SOP 第 14 条） |

**结论**：这批增量安全面干净、无后门特征；`跟`6 项属于兼容性修复（低风险、可直接做），`改造后跟`2 项属于发布闸补强（第四批做），`不跟`6 项全部是上游放宽 guard 与自家发布链。

### 落地记录（2026-12-28）

| 项 | 状态 | 提交 |
| --- | --- | --- |
| `checkSymbols` 允许类新增接口 + 发布闸同口径（`verify-protection.missing_symbols`、`mobile-release`） | 已完成，含单测 `oldUiAndExtensionAcceptAddedInterfacesButRejectRemovedOnes`（10/10 通过） | `1a8399ca` |
| `WindowLayout` / `SystemBarIcons` 描述符桥 + 4 条 R8 keep | 已完成 | `2df86353` |
| Android 12+ 启动图标 | 已完成 | `8485fafc` |
| `package-apk.py` 提前校验 `EXPECTED_HOST_VERSION` | 已完成 | `b802ac06` |

两项「改造后跟」按计划留到第四批：旧插件全量回归闸、`check_rolling_upgrade` 双向顺序校验。

## 七、第三批 3b（阅读全集）落地记录（2026-12-28）

上游 `5e9759f` 的阅读域相对本仓落后很多，本轮按「整域对齐」处理，不是逐行摘抄：

| 范围 | 处理 | 依据 |
| --- | --- | --- |
| `reading/data/*` | 基本一致，仅 `ReadingSource` 增 `episodeBook` 绑定（`@Transient`） | 逐文件 `--numstat` 只有 +1 |
| `reading/ui/*` 13 个文件 | 全量取上游：`ReadingDesign.kt`（设计令牌 + `ReadingDomain`）、`ReadingBookshelf3D.kt`（书架 3D）、`ReadingAudioAlbumShelf.kt`（听书专辑架）、`ReadingKit`/`ReadingHomeKit`/`ReadingShelfScreen`/`ReadingSearchScreen`/`ReaderControls`/`ReaderSheet`/`ReadingTocDrawer`/`DownloadCenterScreen`/`ReadingFullscreen`/`ReadingFilterBar` | 本地版全部是旧版；`ReadingFilterBar` 本地只是早期版式注释，上游新版带 `domain` 参数 |
| `ext/novel/**` | 全量取上游，含新增 `ui/NovelPageTurnEngine.kt`（翻页引擎） | 本地落后 ~1400 行 |
| `ext/comic/**` | 全量取上游 | 本地落后 ~1800 行 |
| 宿主契约 | `MobileExtension.kt` 增 `readingPositions`、`episodeReaders`；新增 `data/EpisodeReading.kt`（`ReadingPosition`/`readingKey`/`readingTarget`/`EpisodeReading`） | 插件登记阅读位置与「把某一集当书读」的入口 |
| `README.md` | 工作区有，但本仓 `.gitignore` 忽略 `*.md`，故不入库 | 与既有约定一致 |

**本轮不做（留 3b-2 / 听书批）**：

- `DetailViewModel` 的 `ResolveOutcome.Read`（`novel://`/`pics://` 播放地址转成 `EpisodeReading`）+ `DetailState.reading` + `closeReading`：需要动 `MobileRoot`（本地已偏离上游 1 384 行，含刚验收过的 3a 播放栈），单独一轮做、单独验收。
- `ext/audio/**`（14 个文件，听书插件）：按既定安排单独一批。
- `plugin.properties` 文案取上游版本（`title=小说` / `description=小说书架、分类与搜索…`）。

## 8. 3b 首跑被发布门禁拦住：老 ui 依赖的 material 图标被 R8 裁掉

1.0.19 第一次 dispatch（Run 29，`52309453805`）在 `Build, compare, version and publish changed packages`
里被 `check_installed_ui` 拦下：

```
ValueError: Host upgrade breaks released UI 1.0.18 (arm64-v8a): Missing required binary interface.
UI -> host: 18 missing; ...
```

**根因**：ui 插件里的阅读/播放界面从本体取 Compose material 图标类。3b 把 `reading/ui/**`
换成上游版本后，本体与 ui 侧都不再引用这 9 个类，R8 整包裁剪把它们删了：

| 类 | 老 ui 1.0.18 要的符号 |
| --- | --- |
| `androidx.compose.material.icons.automirrored.outlined.ArrowBackKt` | 类 + `getArrowBack` |
| `filled.BookmarkKt` / `filled.PauseKt` / `filled.PlayArrowKt` | 类 + getter |
| `outlined.CheckKt` / `ChevronLeftKt` / `ChevronRightKt` / `CloseKt` / `FilterAltKt` | 类 + getter |

**为什么不用 proguard `-keep`**：实测 `-keep class ... { *; }` 会把 `<init>` 一起保住，
类形状变成 `public final`（`0x11`），而 R8 正常裁剪这类只有静态成员的 facade 时产出的是
`public abstract`（`0x401`，门禁记为 `1025`）。老包导入清单记的是后者，形状对不上仍旧判缺符号。
只保 getter（`-keep ... { public static *** getX(...); }`）实测仍是 `0x11`，一样不行。

**落地做法**：新增 `app-mobile/src/main/java/com/github/tvbox/osc/mobile/plugins/ReleasedUiIconBridge.kt`，
一个 `@Keep` 的、永不调用的 `releasedUiIconBridge()` 列出这 9 个图标。它只提供可达性，
不给图标类打 keep，R8 照旧把它们裁成 `0x401` 形状——与老 ui 记录的符号完全一致。
本地复验：`missing count: 0`，类形状全部 `1025`。

**纪律（写进 SOP 第 9 节）**：任何「整批替换 UI 代码」的批次，发版前必须本地
`assembleUniversalRelease` + 用 `verify-protection.py` 比对**已发布**的 ui 包导入表，
确认 `missing_symbols` 为空再 dispatch；缺图标按门禁列出的清单往 `ReleasedUiIconBridge.kt` 补一行。

## 10. 导航批 nav-refine 落地记录（2026-12-29，发版 1.0.21）

上游 `5e9759f → 39f7256` 只有 2 个提交、10 个文件（+768/−232）：`a0ede2e` 只动上游 `release.yml`
（验证包加密取回，属上游自有发布链，**不跟**），`39f7256` 是本次主体——「修高通透液态玻璃导航栏白底
+ 统一整改导航设置项」，9 个 Kotlin 文件。

| 范围 | 处理 | 依据 |
| --- | --- | --- |
| `ui/navigation/CustomNavigation.kt`、`NavGlassSurface.kt` | **整份取上游 head** | 两者本地与上游基线 blob 逐字节相同（`e2060627` / `633109ce`），可直接覆盖，不产生手改 |
| `ui/settings/NavigationSettingScreen.kt`、`NavigationSettingsControls/Items/Panels.kt`、`ui/theme/NavigationConfig.kt` | **整份取上游 head** | 同上（`b73daf39` / `cc2a16d6` / `7f6f7a41` / `9a95f74e` / `eb9048d1`），四文件 + 新单测 `NavigationConfigTest.kt`（`b2f678d5`） |
| `ui/MobileRoot.kt` | **手工 splice 三处**（本文件本地已偏离，不能整份覆盖）：`NavPosition.SIDE -> true`；`railEdgeGap`(非 DOCKED 8dp) 计入 `railSize`；`systemBarsIgnoringVisibility.only(WindowInsetsSides.Vertical)` + start/end padding 加 `railEdgeGap` | 与台账第一节「引擎层整份覆盖、本地差异集中托管」一致 |
| `.github/workflows/release.yml`（上游 `a0ede2e`） | 不跟 | 上游验证包加密取回属其自有基础设施，与本仓 `mobile-release.py` 链无交集 |

技术要点（排障参考）：`NavGlassSurface` 签名由 `RoundedCornerShape` 放宽为 `Shape` 并新增
`dockedEdge: NavDockedEdge`（贴边只画朝内容一侧的描边/亮线，取消 shadow）；新增 `lightGradient`
（与 hazeGlass 的 `BiasAlignment(cos,sin)` 同向，即「白底」修复）；`navMarkerSpace` 改为
`indicatorInsetDp.coerceAtMost(10) + thickness + 2`、栏高常数 20dp→14dp；磨砂模式不再读隐藏的边缘折射参数。

**验证**：`:app-mobile:compileUniversalReleaseKotlin` 通过；`NavigationConfigTest` 通过（
`testUniversalDebugUnitTest --tests "*NavigationConfigTest*"`）；`check-consistency.py` 通过；
真机 OPPO R11 见 `docs/audit/acceptance-1.0.21.json`。

**验收暴露的三个问题（均建 issue，不阻塞发版）**：

| issue | 现象 | 归属 |
| --- | --- | --- |
| #24 | 「始终侧栏」竖屏下内容区右侧被裁切（横屏正常） | 上游 `SIDE -> true` 让竖屏进入 `shellLandscape` 分支，内容宽度未扣 `railSize` |
| #23 | 切换导航预设/离开导航设置页后，小说·漫画扩展 Tab 从底栏消失，重启恢复 | 既有重组时序缺陷：`MobileRoot.kt:223` 直接读 `registry.navTabs`，非快照状态 |
| #25 | 插件管理页显示 ui v1.0.22 / python v1.0.2，与包内 `pluginVersion`（1.0.21 / 1.0.3）不一致 | 展示层取值来源待查 |



## 11. 导航项注册响应性批（2026-12-29，发版 1.0.22）

**问题归属更正**：1.0.21 验收时新建的三个 issue 里，只有 #23 是真缺陷。

| issue | 当时的判断 | 本版结论 |
| --- | --- | --- |
| #23 扩展 Tab 消失、重启恢复 | 真实 | **真实**：`Tab.all` 的 `by lazy` 静态快照 + 注册表是普通 `ArrayList`；已修 |
| #24 始终侧栏竖屏内容右侧裁切 | 真实 | **误判**：`v1021_ac.png` 逐行测最右非背景像素 x=1031（宽 1080）→ 右留白 48 px≈18 dp；左留白 8 dp（`railEdgeGap`）+16 dp，左右只差 8 dp 的浮动 rail 预留间隙；「第三张海报被切」在无 rail 截图里同样存在（横向 peek） |
| #25 插件管理页版本号不一致 | 真实 | **误判**：复测 `m1/m2.png` 显示 1.0.21 / 1.0.3，与 `plugin.json` 一致（原读数来自缩略图认字） |

**改动（4 个文件，+39/−12）**

- `extension/MobileExtension.kt`：`navTabsVersion`（`mutableStateOf`）+ `notifyNavTabsChanged()`；`navTab()` 自增。
- `ui/MobileRoot.kt`：`Tab.all` 由 `by lazy` 改现算 getter，并读 `navTabsVersion` 订阅变化。
- `ext/zhuiju/settings/RecommendSettingScreen.kt`：`RecommendStore.enabled` setter 通知导航重算。
- `ext/zhuiju/trakt/TraktAuth.kt`：`init()` 订阅自身 `state`，连接状态变化转发通知。

**版本**：`hostVersion`/`plugins.ui` → 1.0.22，`extensions.zhuiju` → 1.0.2（`app-mobile/build.gradle` versionName 同步）。

**真机验收（OPPO R11 / Android 13）**：冷启动 `Loaded [...]` 14 项、`cache hits 0, rebuilt 14`；
底栏扩展项在位；追剧推荐关→「推荐」当帧消失、开→当帧回归（双向、全程不重启）；
关掉后等 3 s 硬重启仍为关；经典磨砂/液态玻璃/分离按钮切换即时生效；更新日志与「关于 视界」显示 1.0.22。
详见 `docs/audit/acceptance-1.0.22.json`。

**遗留**：`ZhuijuFollowStore.all()` 非快照（周历 Tab 不随追更数量即时出现）；
Hawk `apply()` 落盘延迟（1 s 内杀进程可能丢写，验收等 3 s）；设备 plugins 目录仍有旧包残留。

**发布资产核验（发版后补记）**：`v1.0.22` 11 个资产 sha256 与 `SHA256SUMS` 逐项一致
（APK `4e512596…` 17 160 451 B；ui arm64 `fb3b8961…` 5 709 725 B；zhuiju arm64 `fede28bc…` 638 350 B）。
把 Release 上的 APK 与 ui 1.0.22 / zhuiju 1.0.2 装回机器后复测：`Validated 13 plugins`、
`Loaded [...]` 14 项、底栏扩展项在位、追剧推荐开关双向即时生效（无重启），
`dumpsys package` 显示 versionName=1.0.22 / versionCode=1000022。市场收录 `market-1.0.22`
（catalog：host 1.0.22 / ui 1.0.22 / zhuiju 1.0.2 / python 1.0.3）。

upstream_baseline: 9b06ae7 2026-12-28（第三批 3a 开工点）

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


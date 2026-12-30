# B9 阅读器端到端验收记录（1.0.36 / 真机）

- 时间：2026-12-30 00:36–00:40
- 版本：host 1.0.36 + ui 1.0.36（线上正式版，非 debug 包）
- 设备：OPPO R11 / Android 13 / 1080×1920（`192.168.0.169:43351`）
- 站源：`tools/mock-reading-source.py`（PC `192.168.0.124:8899`，type=1 `/cms`，选集地址即 `novel://`）

## 结论：通过（B9 端到端成立）

| 步骤 | 观察 | 判定 |
| --- | --- | --- |
| 首页加载 mock 站源 | `[本地阅读测试|mockread] 解析结果 classes=1 list=1`，卡片「本地测试小说 2 章」 | 通过 |
| 点卡片 | 直接进入**小说阅读器**（非播放器），标题「第一章 / 第一章正文」，底栏 目录·排版·夜间·听书，页码 1/1 · 1/2 | 通过 |
| 左滑翻页 | 进「第二章 / 第二章正文」，页脚「— 本书已读至最新章节 —」，页码 2/2 | 通过（`EpisodeReading.load()` 续章走 `getPlay` 并校验 `readingKind` 正常） |

即：`SourceViewModel.getPlay()` 对 type=0/1 直出 `url` → `DetailViewModel` 按 `novel://` 前缀判 `readingKind=novel` → `ResolveOutcome.Read(EpisodeReading)` → 阅读器，链路真机可用。

## 同批发现的缺陷（新，需单独立项）

**接口配置 → 新增接口：条目写入不生效（列表恒为空，冷启丢失）。**

- 复现：设置 → 接口配置（空态「暂无接口配置」）→ 添加接口 → 名称 `B9local` + 链接 `http://192.168.0.124:8899/api.json` → 点「添加」。弹窗关闭并回到列表，**列表仍显示「暂无接口配置」**；连续 3 次（含重启 App 后）均如此。
- 影响面：进程内激活是生效的（切换失败后点首页「重试」能加载到新站源并正常出内容），但冷启后回落到内置默认源，等于自定义接口完全留不下来；同时「切换接口」抽屉同样为空。这也解释了该设备一直是「零接口配置」状态。
- 代码定位（已读）：
  - `app-mobile/.../ui/settings/ApiEditDialog.kt:submit()` → 校验通过即 `onConfirm(name,url)`，逻辑本身正常。
  - `ApiConfigViewModel.save()`（:254）→ `writeLines{}`（:371，`Hawk.put(API_LINE_LIST, ...)` + `refresh()`）→ `activate()`。
  - `activate()` 先 `Hawk.put(API_URL, target)` 再 `loadConfig`；失败时 `restorePrevious()`。
  - `ApiConfigScreen.kt` 列表直接取 `vm.lines`，空态条件为 `lines.isEmpty()`。
  - 设备 `Hawk2.xml` 中 `api_url` / `api_history` 等键存在且可写（其它设置能持久化），故不是 Hawk 整体失效；怀疑点在 `HistoryHelper.buildApiLine()` 产出的行格式与 `readLines()` 反解不匹配（或写到列表后立刻被某处重写），需在 `writeLines` 前后打点确认。
- 已排除：不是 supported-ui/插件问题；不是 mock 源格式问题（同一 api.json 经「重试」可正常解析出声）。

## 收尾状态

- 设备已恢复：冷启回到内置默认源、首页/推荐内容正常；本次未在设备上留下不可用接口（列表为空即无残留条目）。
- mock 源脚本用完即停，不常驻。

## 2026-12-30 复验（1.0.38，含漫画 pics:// 首次真机）

**目的**：B9 上线后只在 1.0.36 跑过小说链路，漫画 `pics://` 从未真机验过；本轮在 1.0.38 补验，并顺带复查「新增接口不落库」是否已修。

**mock 源扩容**：`tools/mock-reading-source.py` 增加 `本地测试漫画`（`vod_play_url = 第一话$pics://.../img/c1p1.png&&.../c1p2.png#第二话$pics://.../c2p1.png`），并让 `/img/*.png` 现画纯色 PNG（c1p1 蓝 / c1p2 绿 / c2p1 红，720×1080），便于肉眼判页。同一接口 `/cms` 同时出小说与漫画两本，减少站源切换变量。

**结论**
1. 接口持久化已修：新增 `mockread` → 弹窗关闭后列表出现该条目并标「当前使用」，冷启后仍在，接口配置页只剩 `mockread` + `CatV3cms`。（对照上文 R14 缺陷，`writeLines` 路径已生效。）
2. 小说链路（1.0.38）：`/cms` 详情 → 选集 → 自动进小说阅读器，且按 `readingPositions` 续读到「第二章」（2/2）；返回详情后「正在播放 第二章 · 阅读」「选集 第二章」——`closeReading(index)` 回填正确。
3. 漫画链路（1.0.38，首次通过）：搜索「comic」→ 点 `本地测试漫画` → 直接进漫画阅读器：标题「本地测试漫画」、右上「1/2」、底部「1/2 页」，第一页为蓝色 PNG（c1p1）→ 下一话翻到「第二话」红色 PNG（c2p1），目录面板显示「共 2 项」且第二话打勾 → 退出后再次进入**直接落在第二话（2/2）**，漫画进度也走 `readingPositions`。说明 `pics://` 在 `parsePlayUrl` 侧按 `&&` 切页、图片直连加载、`episodeBook.load` 与章节切换均正常。
4. 未变项：`novel://` / `pics://` 之外的普通播放链路未受影响；15 插件冷启全量命中缓存（cache hits 15）。

## 同批复验发现的新缺陷（需单独立项）

**首页轮播卡片点开后打开的是第一本，不是当前显示的那本。**（真机 1.0.38，mock 源 2 部内容）

- 复现 A（精选）：首页 · 精选 → 轮播停在「本地测试小说」（指示点第 1 个亮）→ 左滑到「本地测试漫画」（第 2 个点亮，画面确为漫画卡片）→ 点卡片中部 → **打开的是「本地测试小说」详情**，并续读到第二章。
- 复现 B（图书）：切「图书」分组 → 左滑让「本地测试漫画」居中 → 点卡片中部 → 同样打开小说详情。
- 对照：搜索「comic」→ 点「本地测试漫画」结果 → 正确进漫画阅读器。故问题局限在首页主题轮播的「点击取项」环节，不在详情/阅读器/插件链路。
- 已读代码：`RfwHomeContent.kt:598` `onOpenRecommend = { index -> currentState.recommend.getOrNull(index) }`；`RfwHomeData.kt:323` `"recommend" to recommend.mapIndexed { i, v -> item(v, i) }`；`RfwPeek.kt:628` `actual(page) = ((page % count) + count) % count`；`RfwCarouselScene.kt:36` `initial = 1_000_000 - (1_000_000 % count)`。
- 现状判断：主题事件 `openRecommend` 携带的 `index` 与 `state.recommend` 的顺序/页码映射存在偏移嫌疑（2 项时表现为恒取第 0 项），尚未定位到具体一行；**先记录不改**，避免把猜测写进代码。
- 下一批建议做法：在 `openRecommend` 入口临时打点（index + recommend 名单顺序 + pager.currentPage/settledPage），用 3 本以上 mock 书区分「恒取 0」还是「整体错位」，再决定改 `RfwHomeContent` 映射还是 `RfwPeek` 的 index 传递。

## 收尾状态（本轮）

- mock 源已停，设备上 `mockread` 接口已删除，`CatV3cms` 恢复为当前使用；设备不留测试条目。

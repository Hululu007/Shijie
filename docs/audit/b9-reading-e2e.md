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

# 接口配置条目「冷启后消失」对照实验 + 三条欠项收口（1.0.50）

时间：2026-12-30 15:33–15:38（设备 OPPO R11，`f8ebca71`，APK 1.0.39 线上版 + ui 本地构建版）
批次：`feat/batch-1050`（→ 1.0.50）
结论先说：**「纯 http 行冷启后消失」已不复现**（R14 收口后持久化正常）；R16 口径定稿并落地；`audio → reading.ui.ReadingFullscreen` 判定为「与上游同构、非缺陷」；#8 依赖批维持不跟结论。

## 一、接口配置条目冷启后消失：对照实验（本次唯一新增取证）

疑点复查（代码侧，行号以 1.0.39 树为准）：
- `data/ApiConfigViewModel.kt`：`readLines()/writeLines()` 走 `HawkConfig.API_LINE_LIST`（`ArrayList<String>`），`save()` 里 `original == null` 时置顶插入；
- `ui/settings/ApiConfigScreen.kt` 第 153 行起 `syncLocalScripts()`：进入页面即调 `vm.syncLocalScriptSources(activateIfAvailable = true)`；
- `ApiConfigViewModel.syncLocalScriptSources()` 第 239–245 行：仅当本地脚本目录 `readable == true && total == 0` 时，把**本地脚本聚合行**从列表里删掉（聚合 URL = `LocalScriptSourceStore.aggregateApi()`）。纯 http/node 行不经过这条分支。

真机对照（三步，均为同一台设备同一次启动周期）：

| 步骤 | 操作 | 取证 |
| --- | --- | --- |
| 1 | 接口配置 → `+` 新增 `probe1040` / `http://192.168.0.124:3011/tvbox/probe1040.json`，点「添加」 | `y1`–`y3` 弹窗与输入；`y4` 添加后列表置顶出现 probe1040，同时弹「切换失败 加载失败，检查地址或网络」（**新增即激活**，见第二节） |
| 2 | 关闭弹窗 → `am force-stop` → 冷启 → 回设置 → 接口配置 | `y5` 冷启首页正常（猫源V3 仍在用）；`y10` probe1040 **仍在列表首位**，CatV3 / cat9280 均在 |
| 3 | 三点菜单 → 删除 probe1040 → 二次确认「删除接口」 | `y11`–`y13` 删除完成，列表恢复 CatV3 / cat9280 / 猫源V3（当前使用） |

判定：
1. **纯 http 行冷启持久化通**（与 1.0.37 验收单 c7 的结论一致：`新增 v1037ok → 冷启 → 5 条全在`）。历史上观察到的「冷启后消失」主因是 R14（Hawk 集合泛型 + Gson 2.15.0 静默读失败），1.0.37 降 Gson 到 2.10.1 后已修。
2. 仍存在的唯一消失路径是**本地脚本聚合行**：`Koreplay/peekpro_sources` 目录可读但为空（`total == 0`）时被剪掉。这是既定设计（没有 .py/.js 时聚合行没有意义），与上游同代码，不视为缺陷；如果用户把脚本挪走/清空，聚合行消失属预期。
3. 设备上此前的「动漫共和国」条目在 1.0.39 周期内已不在列表，属于用户手动删除/该源失效清理，与冷启无关（本次实验未复现任何被动删除）。

## 二、R16 口径（新增接口是否自动激活）：定稿并落地

事实（改动前，本仓与上游 `9825154b` 的 `ApiConfigViewModel.save()` 完全一致）：
`if (original == null || wasActive) activate(...)` —— 新增一条接口会**立刻切为当前接口**，正在看的列表/正在播的视频被打断；地址不可达时直接弹「切换失败」（本次 `y4` 实测复现）。

口径定稿：**新增只进列表，点一下才切换**；仅以下两种情况自动激活：
1. 当前还没有任何接口（首装/清空后第一条），否则首页没有可用接口；
2. 编辑的正是当前正在用的那条（地址变了必须跟着切，否则当前地址与列表对不上）。

实现（1 行判定抽成可测函数，2 处文案）：
- `data/ApiConfigViewModel.kt` 新增 `internal fun shouldActivateOnSave(original, activeUrl, targetUrl)`，`save()` 改调它；新增分支注释写明「只进列表」。
- `ui/settings/ApiConfigScreen.kt`：新增成功 Toast 由「已添加接口」→「已添加接口，点一下切换」。
- `ui/settings/ApiEditDialog.kt`：新增态副标题追加「添加后先存进列表，点一下卡片才会切为当前接口」。
- 单测 `data/ApiSaveActivationTest.kt`：4 条断言（有当前接口不切 / 无当前接口切 / 编辑当前接口切 / 编辑备用行不切）。

**偏离上游的说明**：上游此处是「新增即激活」，本仓有意改成「新增不打扰」。改动只在 `save()` 一个判定，回滚只需还原该函数与两处文案；SOP 附十记录理由与验收口径。

## 三、`audio` 仍 import `reading.ui.ReadingFullscreen`：与上游同构，关闭

核对方式：`git show upstream/main:...ext/audio/AudioFullscreen.kt`、`...ext/audio/ui/AudioMiniBar.kt`。
结果：上游 `AudioFullscreen.kt` **逐字相同**（同样是
`ReadingFullscreen.isActive(TAG)` / `set` / `setNavHidden` / `shouldHideHostNav`），
`AudioMiniBar.kt` 更是同时 import `ReadingFullscreen / AudioWaveBars / ReadingCoverPlaceholder / ReadingDomain / readableName / rememberCoverColors` 六个 `reading.ui` 符号。

判定：这不是本仓的架构尾巴，而是上游既有的「扩展读宿主 UI 小件」写法；而且这些类已按 `classCapability()` 判给 **host**，插件包里没有 ui 代码（R15），运行时由宿主 dex 解析。要拆只能自造一套状态桥 + 宿主导航协议，属于**产品级重构**，与「不强制更新插件」的口径冲突。处置：**不跟改，登记为长期项**，等上游拆了再跟。

## 四、#8 依赖批：维持既有结论（有硬理由，不是拖延）

`docs/upstream-watchlist.md` 已有逐条理由，本次复核后仍成立：
- `ujson 5.11.0 → 6.1.0`（B11-D）：Chaquopy 17 强制 `--only-binary=:all:`，Android 包只来自 `chaquo.com/pypi-13.1`，该索引 ujson 最高 5.11.0；锁 6.1.0 直接 ResolutionImpossible（雷区 R13）。**不跟**。
- androidx/coil 补丁档（B11-B，activity-compose 1.13.1 / lifecycle-compose 2.11.1 / coil3 3.7.0 + compileSdkMinor）：会改宿主导出符号面，`supported-ui 1.0.8` 缺 10 个符号（jsoup Element / compose LazyDsl），计划阶段门禁拦截。**部分跟**（coil3 3.7.0、compileSdk 37.1 已落；activity/lifecycle 回退）。
- `org.json:json:20261213` 已是当前最新（`app-mobile/build.gradle:328`，testImplementation）；`javax.servlet:javax.servlet-api:4.0.1` 为 `core` 的 compileOnly（`core/build.gradle:77`），无运行时影响，不需要动。
- `pyramid` 的 `install "ujson"` 不固定版本，由 Chaquopy 索引解析，等价于上一条。

处置：**不单独立项做全量 gradle 大扫**——27 项里能动的都是补丁档、而且每项都要过一次「插件符号面」门禁，属于「一批一项、逐项验证」的节奏；本批不动依赖，避免把发版批和依赖批混在一起。

## 五、comic / novel 版本号归一：按既定口径继续等

`comic 1.0.30` / `novel 1.0.29` 是历史批次遗留的高号。本批（1.0.50）不碰 `ext/comic/**`、`ext/novel/**` 任何文件，因此它们的产物字节不变、按发布规划**不发新版**。归一动作留到它们下次真有内容变化时一并做（口径见 `docs/SOP-上游跟踪与发版.md` 附三：插件身份来自源码 import 闭包 + 运行时合同，不看包字节）。

## 取证清单（`C:\Users\Administrator\AppData\Local\Temp\`）

- `y1`–`y3`：新增接口弹窗、名称、地址输入
- `y4`：添加后置顶 + 「切换失败」弹窗（R16 证据）
- `y5`：冷启后首页正常
- `y10`：冷启后接口配置，probe1040 仍在（持久化证据）
- `y11`–`y13`：三点菜单、删除二次确认、删除后恢复 3 条

## 六、1.0.52 官方发布包复验（2026-12-31，设备 `f8ebca71`）

背景：第五节那次对照实验跑在 1.0.39 线上包 + ui 本地构建版上。1.0.52（Release 里的 R8 官方包 + 市场装 ui 1.0.52）发版后，把同一实验在新包上整轮重做，确认 R14 修复在发布形态下仍然生效，同时补测「编辑」这条写入路径。

| 步骤 | 操作 | 取证 |
| --- | --- | --- |
| 1 | 冷启 → 设置 → 接口配置 | `01` 基线三条：CatV3 / cat9280（当前使用）/ 猫源V3 |
| 2 | 右上 `+` 新增 `probeA` = `http://127.0.0.1:1/__probe__.json` | `02`–`03` 置顶出现第 4 条，**「当前使用」仍是 cat9280**（R16 口径生效：新增不抢当前） |
| 3 | `am force-stop` → 冷启 → 回接口配置 | `04` 四条全在，probeA 仍在首位 |
| 4 | probeA 三点 → 编辑，改名 `probeB2` → 保存 → 冷启 | `05`–`06` 改名后冷启仍在，仍未抢当前接口 |
| 5 | probeB2 三点 → 删除 → 二次确认「确定要删除接口"probeB2"吗?」→ 删除 | `07`–`08` 回到三条基线 |

Hawk 落盘对照（`/data/data/com.freeplay.mobile/shared_prefs/Hawk2.xml`，root 直取）：

| 时点 | 字节数 |
| --- | --- |
| 实验前 | 202481 |
| 新增 probeA 后 | 202541（+60） |
| 删除 probeB2 后 | 202481（与实验前同长） |

写入与移除在落盘层面完全对称、无残留，说明 `API_LINE_LIST` 的读写都不是「只在内存里成功」。

判定：
1. **「接口配置条目冷启后消失」在 1.0.52 官方包上不复现**：新增与编辑两条写入路径都过冷启。主因仍是 R14（Gson 2.15.0 × Hawk 集合解码静默失败），当前 `core/build.gradle:90` 钉 `com.google.code.gson:gson:2.10.1`。
2. **不重造坏包做对照侧**：对照侧证据已由 1.0.36→1.0.37 真机 + `HawkConverter.toList` 的 JVM 复刻（`IllegalArgumentException: TypeToken type argument must not contain a type variable`，`GsonBuildConfig.VERSION=2.15.0`）闭合，见 `r14-hawk-gson.md`。
3. 仍成立的一条**被动剪除**路径：本地脚本聚合行在 `Koreplay/peekpro_sources` 可读但为空（`total == 0`）时被 `syncLocalScriptSources` 剪掉，与上游同代码、属既定设计。
4. **未覆盖**：备份恢复路径（`LocalBackupManager.restoreFile` 以 `replacePreferences` = `clear()` + 写回整体替换 `Hawk2`，随后 `rebindPreferences()` 重新 `Hawk.init`）。这是「备份即快照」的设计语义；本次设备上没有 `.korebackup` 文件，未做真机恢复取证，若后续要收口需先导出一份再恢复对照。

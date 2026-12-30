# B10 首页液态玻璃视差 · 帧率量化基线

- 采集日期：2026-12-30
- 应用版本：1.0.37（`com.freeplay.mobile`）
- 设备：OPPO R11（qcom，横屏 1920×1080，`ro.build.version.sdk=36`，ROM 报 Android 16）
- 采集手段：`adb shell dumpsys gfxinfo com.freeplay.mobile`（先 `reset`，结束后取汇总与直方图）

## 1. 口径

每轮固定 24 次手势：12 次上滑（`swipe 960 1500 960 500 220`）+ 12 次下滑（`swipe 960 600 960 1600 220`），每次间隔 260 ms，结束后静置 2 s 再取数。同一条件采两轮看可复现性。

首页当前形态：横屏左置玻璃导航胶囊 + 顶部 hero 轮播（大图/剧照）+ 分类胶囊行 + 海报行。玻璃导航走 `RfwGlass.kt` 的 `rfwGlassSurface`，`SDK_INT >= 33` 时启用真实折射（`RefractionProfile.Edge`、`refractionDisplacement 14–20dp`、`HazePerformanceMode.Default`）。

## 2. 数据

| 场景 | 帧数 | 卡顿帧 | 卡顿率 | p50 | p90 | p95 | p99 | Missed Vsync |
|---|---|---|---|---|---|---|---|---|
| 首页滚动 R1 | 355 | 157 | 44.2% | 61 ms | 89 ms | 117 ms | 250 ms | 52 |
| 首页滚动 R2 | 317 | 125 | 39.4% | 61 ms | 69 ms | 85 ms | 133 ms | 40 |
| 首页静止 12 s | 19 | 13 | 68.4% | 133 ms | 250 ms | — | 350 ms | 0 |
| 详情页滚动（对照） | 72 | 16 | 22.2% | 32 ms | 73 ms | — | 113 ms | 0 |

直方图（R1）主体落在 48–69 ms 区间：48 ms=20、53 ms=56、57 ms=57、61 ms=58、65 ms=57、69 ms=29，即绝大多数帧稳定卡在「3–4 帧」一档，而不是偶发长尾。

## 3. 结论

1. **两轮可复现**：p50 两轮都是 61 ms（≈16 fps 上限），卡顿率 39–44%，说明不是采样噪声，是首页稳态性能水位。
2. **首页显著差于详情页**：同为滚动，首页 p50 61 ms vs 详情页 32 ms，卡顿率 39–44% vs 22%。差在首页独有的 hero 大图 + 玻璃导航叠加。
3. **静止也贵**：11 秒内只出 19 帧（轮播切页驱动的重绘），但每帧 p50 133 ms——单帧合成成本就超过 8 帧预算，说明首屏玻璃/模糊合成路径本身重，不只是手势期间的问题。
4. **长尾存在但非主因**：p99 250 ms、Missed Vsync 52，属偶发掉帧，优化优先级低于主分布。

## 4. 对照条件的缺口（记录为方法限制）

原计划用「同手势在频道/小说/漫画页」做对照，实测这三个 Tab 当前都是空态（无直播源、无小说源、无漫画源），滚动不产生帧，无法作为对照。最终对照改用详情页（有海报/剧集列表、无玻璃导航与 hero 轮播）。若后续要给对照补更强证据，需先配好直播源或小说源，再重跑同一手势脚本。

## 5. 建议的回归门禁初值（本机口径）

- 首页滚动：卡顿率 ≤ 25%，p90 ≤ 60 ms
- 首页静止：单帧 p50 ≤ 70 ms

当前水位（39–44% / 69–89 ms / 133 ms）均不达标，可作为 B10 优化批次的验收基准。

## 6. 下一步可做的 A/B（待选，均属代码批次，不与本基线混做）

1. `HazePerformanceMode.Default` → `HighPerformance`（`RfwGlass.kt:176/198`），看主分布是否从 61 ms 降到 40 ms 量级；
2. 降折射参数（`refractionDisplacement` 20dp→10dp、`refractionHeightFraction` 0.28–0.30→0.18），确认「折射强度」是否是主成本；
3. hero 大图按容器尺寸降采样（当前按原图解码），分离「大图解码/上传」与「玻璃合成」各自的份额；
4. 导航玻璃从滚动内容里独立分层（避免每帧重取 backdrop）。

每项单独一批，改完用本文件第 1 节同一手势脚本复测，直接与第 2 节数值对比。

## 7. 复现命令

```powershell
$adb="D:\Android\Sdk\platform-tools\adb.exe"; $d="192.168.0.169:43351"
& $adb -s $d shell "dumpsys gfxinfo com.freeplay.mobile reset" | Out-Null
for ($i=0; $i -lt 12; $i++) { & $adb -s $d shell input swipe 960 1500 960 500 220; Start-Sleep -Milliseconds 260 }
for ($i=0; $i -lt 12; $i++) { & $adb -s $d shell input swipe 960 600 960 1600 220; Start-Sleep -Milliseconds 260 }
Start-Sleep -Seconds 2
& $adb -s $d shell "dumpsys gfxinfo com.freeplay.mobile" | Select-String -Pattern "Total frames|Janky frames:|50th percentile|90th percentile|95th percentile|99th percentile|Number Missed Vsync"
```

## 8. B10-A 实测：`Clear` 三参数对齐上游（1.0.38 观感批次）

改动（仅 `RfwGlass.kt` 的 `Clear` 通道，均取自上游 `9b06ae7`）：模糊上限 22→16dp（兜底 14→9、下限 6→5）、折射 0.68→0.84、折射位移 14→20dp。其余本地改进（暗色恒定画布、白点提亮、无底部压暗、边缘亮线）保持不动。333 单测 0 失败。

| 条件 | 帧数 | 卡顿率 | p50 | p90 | p95 | p99 | Missed Vsync |
|---|---|---|---|---|---|---|---|
| 1.0.37 基线 R1 | 355 | 44.2% | 61 ms | 89 | 117 | 250 | 52 |
| 1.0.37 基线 R2 | 317 | 39.4% | 61 ms | 69 | 85 | 133 | 40 |
| 1.0.38 改动 R1 | 374 | 41.7% | 61 ms | 73 | 97 | 133 | 37 |
| 1.0.38 改动 R2 | 373 | 42.9% | 61 ms | 77 | 105 | 150 | 51 |

**结论：玻璃参数不是首页瓶颈。** 折射强度上调 24%、位移上调 43%、模糊上限下调 27%，p50 仍然一模一样停在 61 ms，卡顿率与各分位都在两轮噪声带内。若 AGSL 折射是主要成本，这个幅度的变化一定会体现在 p50 上。

**同轮踩到的方法坑**：改包后首次复测，应用恢复到「推荐」页而不是「首页」，于是 264 帧 / p50 57 ms 那组数据其实是「推荐」页的，差点当成首页改善写进结论。首页与推荐是两套布局（推荐=双列玻璃卡、首页=hero 轮播 + 玻璃导航），必须每次先截屏确认当前 Tab 再 reset。这条已补进流程（雷区 R19）。

**发版口径**：本批按「观感对齐上游」发 1.0.38（2026-12-30 经用户确认），不承诺任何性能收益；性能线按第 9/10 节结论收口。

## 9. 归因探针：玻璃不是首页 61 ms 的成本（2026-12-30）

第 6 节三条候选按「改一处、构一次、同一手势复测」做成三组探针，全部同一台机器、同一手势脚本、同一分辨率（1920×1080 横屏），每组两轮。

| 探针 | 改动 | 轮次 | 帧数 | 卡顿率 | p50 | p90 | p99 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 基线 1.0.37 | 无 | R1/R2 | 355/317 | 44.2%/39.4% | 61/61 | 89/69 | 117/133 |
| B10-A 参数批 | Clear 折射 0.84、位移 20dp、模糊上限 16dp | R1/R2 | 374/373 | 41.7%/42.9% | 61/61 | 73/77 | 133/150 |
| 关 RFW 玻璃 | `asHazeSource=false` + `backdropSource=null` | R1/R2 | 343/360 | 43.4%/43.3% | 61/61 | 81/81 | 150/150 |
| 玻璃全关 | 上一条 + 导航 `LiquidGlass` 回落纯色 | R1/R2 | 375/393 | 44.0%/42.5% | 61/61 | 85/77 | 150/129 |

结论（证据闭合）：

1. **p50 在四组里恒为 61 ms**，卡顿率也都在 39–44% 之间。玻璃的参数强度、离屏采样、乃至「有没有玻璃」都不改变主分布 —— 第 6 节 1、2 两项可以正式关闭，不必再做 `HighPerformance` 或降折射的性能实验（同时这也是雷区 R17 的实测支撑）。
2. hero 降采样那条在代码层已不成立（`RfwPeek.kt` 的 `T4ImageView` 本来就按 `rememberConstraintsSizeResolver` 解码，只有模糊氛围图用 96px、调色板用 160px），加上本轮实测，可以确认这条路没有收益空间。
3. 61 ms ≈ 约 4 个 vsync 的固定步长，而详情页（无侧栏、无轮播）是 32 ms ≈ 2 个 vsync。差异呈整倍数关系，更像「每帧多了一到两次全屏合成」，而不是「某个 shader 慢了」。

## 10. 侧栏画面延伸：上游同款结构，不改（2026-12-30 修正）

`RfwHomeContentInner`（`RfwHomeContent.kt:213-218`）在 `hasRail` 时给内容层套了

```kotlin
Modifier.fillMaxSize().padding(start = rail, end = endRail).clipToBounds()
    .drawWithContent {
        extensionLayer.record { this@drawWithContent.drawContent() }
        drawLayer(extensionLayer)
    }
```

即每帧先把整个首页（轮播 + 卡片行 + 图片）录进一个离屏 `GraphicsLayer`，再把该图层画一遍；`RailExtension`（同文件 `:265-299`）又对这个图层做一次 36dp 的 `Modifier.blur`（RenderEffect，API 31+，本机 SDK 36 走模糊分支）。

**修正**：起初把这里当成「我们自己的实现」准备优化，核查上游 HEAD `9b06ae7` 后推翻 —— `git grep RailExtension` 命中上游 `RfwHomeContent.kt:252/254/267`，`rememberGraphicsLayer` / `record { drawContent() }` / `drawLayer` / `Modifier.blur(36.dp, …)` 全部存在，行号只差 1（我们的文件在该段前后有本地增补），该段代码逐行一致。也就是说这是**上游自带的侧栏延伸效果**，不是我们引入的成本。

进一步核对全文件差异（`git diff --no-index` 上游 blob vs 本地），`RfwHomeContent.kt` 与上游的 14 处差异只集中在两件事，且都是我们更省的方向：

1. 调色板预取：`RfwPalette.cached(url)` 先命中缓存再决定是否 `extract`，并把邻页预取从 ±1 扩到 ±1/±2 且跳过已缓存；
2. 去掉逐帧 `animateColorAsState(canvasTarget, tween(550))`，改用稳定 `canvasTarget` + `remember(...)` 稳定 `RfwPeekHost`，注释写明是为了避免每次换页触发 550 ms 全树重组与 Haze 着色器重建。

因此：**61 ms 是「上游这套首页结构 + 这台 2017 年 R11」的合成成本**，在不动上游设计的前提下没有合规的优化空间。按「参考上游、禁止凭空捏造」的纪律，本条收口为「不优化」，也不再提「录一次全屏再模糊」的改法 —— 那需要改上游的侧栏延伸设计，属自创批次，必须先由用户明确立项，不能夹在性能批里顺手做。

若将来真要动，三条候选（仅备查，**不执行**）：

1. 侧栏条带低频刷新：滚动中画纯色/静态 tint，停手 120–200 ms 后再录一帧做延伸；
2. 延伸层用低分辨率快照（1/3 尺寸录制再放大 + 模糊），录制与模糊面积降到 1/9；
3. 只录可见区顶部一条，把 `record` 范围从整屏缩到条带宽度。

## 11. 本轮方法教训（已并入雷区 R19/R20）

- 复测前必须用截图确认 Tab（R19）。
- 设备上同时存在上游包 `com.koreplay.mobile` 时，两个包的主 Activity 同名（`com.github.tvbox.osc.mobile.MainActivity`），`monkey -p`、屏幕坐标、`dumpsys gfxinfo <pkg>` 都可能落到错的那个包上；量测前必须显式 `am start -n com.freeplay.mobile/...` 并 `dumpsys activity activities | grep ResumedActivity` 核对包名（R20）。
- 该机 `accelerometer_rotation` 会被应用写回 1，方向锁用 `wm user-rotation lock 1` 才稳；一旦变成竖屏，侧栏会变成底部导航，`RailExtension` 不参与合成，侧栏相关实验必须在横屏下做。

## 12. 发版与归档（1.0.38）

- 合并：`git merge --no-ff feat/batch-b10a` → `69d23c89`；`hostVersion` 声明抬到 1.0.38 → `79565e0f`；分支已删。
- CI：`release.yml` run 52665453178 success，8 件资产（APK 17275072B、ui 双 ABI 5708123/5707799）下载核对于 `H:\dl\r1038`。
- 真机：`install -r` 覆盖升级成功（versionName=1.0.38）；ui 插件推入后冷启 `Validated 14 plugins in 1611 ms, pair checks 194 ms`、`Loaded [...] in 4648 ms`，无「不兼容」行；推荐页与首页渲染正常，无升级横幅。
- 验收：`acceptance.json` + `acceptance-1.0.38.json` 已上传 Release `v1.0.38`（9 条 checks 全 pass，含设备残留清理与市场门禁两项）。
- 市场：首次 dispatch（52668237533）因缺 `acceptance.json` 按门禁跳过、catalog 仍为 1.0.37；上传后重跑（52669600925）success，`catalog.json` `updatedAt=2026-12-30T03:16:52Z`，host 与 ui 均为 1.0.38，其余 13 项版本不变。
- 顺带收尾：#4 脚手架实测写入 `docs/插件开发思路与架构.md` 第 10 节（`3a35a6cb`）；Hawk 集合读写门禁单测（`51c26eb8`，gson 2.11.0 反向验证 4/5 变红）——两个提交均已推 main。
- 设备清理：接口配置删 `v1037ok`/`CatV3`/`R14fixed`（`B9probe` 一并消失），仅保留在用 `CatV3cms`；`Hawk2.xml` 删 `b9_probe_list`，属主/权限/SELinux 上下文已还原，冷启后插件全量加载（cache hits 15, rebuilt 0）。

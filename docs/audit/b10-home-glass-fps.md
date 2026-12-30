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

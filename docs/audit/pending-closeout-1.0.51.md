# 1.0.51 尾账四项核对（espresso 依赖 / #8 依赖批 / audio 解耦 / comic·novel 归一）

- 日期：2026-12-30 20:05–20:40
- 基线：本体 1.0.51（`766a6f03` 起，本轮提交前头 `67f17f45`）
- 性质：核对与定档，不改产品代码；唯一新证据是依赖树、发布包 dex 扫描与 androidTest 编译

## 一、`b04609c7` 新增的 espresso-core 3.7.0：与 supported-ui 门禁**无关**，结案

### 现状

`app-mobile/build.gradle:360-363`：

```
androidTestImplementation platform('androidx.compose:compose-bom:2026.09.00')
androidTestImplementation 'androidx.compose.ui:ui-test-junit4'
androidTestImplementation 'androidx.test.espresso:espresso-core:3.7.0'
androidTestImplementation 'androidx.test:runner:1.7.0'
```

引入提交 `5836d776`（B14 移植批）。上游 `9825154b` 的 `app-mobile/build.gradle:316-319` 是**同样的四行**，版本也一样——不是我们自己拍的，是逐行跟过来的。

### 三条硬证据

1. **不进 release 运行时**：`:app-mobile:dependencies --configuration universalReleaseRuntimeClasspath`（1452 行、其中 androidx 条目 744 条）里 `espresso` / `androidx.test` 命中 **0**。`androidTestImplementation` 只进测试变体，release 组件根本看不到它。
2. **不进发布包**：对已发布 `v1.0.51` 的 APK（`H:\dl\r1051\Shijie_Mobile_1.0.51-universal.apk`）扫 `classes.dex` / `classes2.dex`：
   - `Landroidx/test/espresso/…;`（dex 类型描述符）→ **无**
   - `androidx.test.espresso`（包名字符串）→ **无**
   - `espresso-core` → **无**
   - 唯一的 `androidx/test/espresso` 命中是 media3 `ParsableByteArray.isRunningInTest()` 里的**资源探测字面量** `"androidx/test/espresso/Espresso.class"`（`third_party/media3/.../ParsableByteArray.java:1018`），是字符串常量，不是类。
3. **androidTest 侧能编译**：`compileUniversalDebugAndroidTestKotlin` BUILD SUCCESSFUL（1m22s，257 tasks），compileSdk 37 / minSdk 26 下 espresso 3.7.0 的 AAR 元数据没有拦。

### 与门禁的关系（关键）

`supported-ui.json` 钉的是**发布出去的 ui 插件产物**（现为 `market-1.0.8` 的 ui 1.0.8，两 ABI 的 sha256），`restore-release-baseline.supported_ui()` 拉包后对每个 ABI 跑 `check_installed_ui(..., pinned=True)`：要求**宿主导出集覆盖 ui 插件的 import 集** + `libmobile_guard.so` 摘要一致。它看的是 host 侧 dex 的导出符号面，跟「哪个测试框架坐标在编译期存在」没有任何交集——espresso 连 release dex 都进不去，更谈不上改变导出集。

「唯一否决权」这句话（SOP 附九/十）仍然成立，但适用对象是**会改变宿主导出面的依赖**（androidx / coil / R8 保留规则），espresso 不在此列。结论：**不存在未核对的牵连，此项关闭。**

## 二、#8 依赖批：刷新一次权威清单，按档定处置

用仓库自带 `tools/dev/audit_dep_metadata.py`（maven-metadata.xml 权威源，非 solr）重跑，与本仓声明版本对照：

| 依赖 | 本仓声明 | 实际解析 | 最新稳定 | 档 | 处置 |
|---|---|---|---|---|---|
| jsoup | 1.24.1 | 1.24.1 | 查询失败（`repo1` SSL EOF） | 纯 Java，且是 **ui 导入面**（`Lorg/jsoup/nodes/Element;`） | 不动：已新于常见版本，动它就是动协议面 |
| commons-io | 2.22.0 | 2.22.0 | 2.22.0 | 纯 Java | 已最新 |
| gson | 2.10.1 | 2.10.1 | 2.15.0 | 纯 Java（`core` 的 `api`） | **禁止再试**：B11-A 抬到 2.15.0 直接踩 R14（Gson≥2.11 对匿名 `TypeToken` 加严 → Hawk `toList/toSet/toMap` 全部 `Converter failed`，接口配置/搜索历史/直播线路集体读不出），`1822b377` 已回退；要升必须先重写 Hawk 那层调用或换存储层 |
| ktor-client-android | 3.1.0 | 3.1.0 | **3.6.3** | 纯 Kotlin | 理论可试，但**实际也冻住**：`coil-network-ktor3:3.6.3` 自己就声明 `ktor-client-core:3.1.0`，单升 ktor 等于让按 3.1 编译的 coil 网络层跑在 3.6 上；要动必须 coil 同批，而 coil 档被门禁钉死 |
| okio | 2.8.0 | **3.18.1**（被 ktor/coil 传递抬到 3.x） | 3.19.0 | 纯 Java/Kotlin | 不动：实际解析已在 3.x，申报的 2.8.0 只是下限，改它不改变产物 |
| org.json | 20261213 | 20261213 | 20261213 | 纯 Java（test） | 已最新（上游 20160810） |
| zxing core | 3.6.0 | 3.6.0 | 3.6.0 | 纯 Java | 已最新 |
| appcompat | 1.3.0 | 1.3.0 | 1.8.0 | androidx | 不跟：门禁档（导出面） |
| media | 1.2.1 | 1.2.1 | 1.8.0 | androidx | 不跟：门禁档 |
| room-runtime | 2.3.0 | 2.3.0 | 2.8.5 | androidx（+编译器链） | 不跟：门禁档且动 annotationProcessor 链 |
| activity-compose | 1.13.0 | 1.13.0 | 1.13.1（stable） | androidx | 不跟：1.0.37 实测撞门禁后回退，勿再试 |
| navigation-compose | 2.10.2 | 2.10.2 | 2.10.2 | androidx | 已最新 |
| lifecycle-runtime-compose | 2.11.0 | 2.11.0 | 2.11.1 | androidx | 不跟：同 1.0.37 回退 |
| androidx.test:runner | 1.7.0 | 1.7.0 | 1.8.0-alpha04 | 测试 | 稳在 1.7.0（alpha 不用） |
| coil3 | 3.6.3 | 3.6.3 | 3.7.0 | androidx 生态 | 不跟：1.0.37/1.0.51 两次实测撞门禁 |
| ujson（Python） | 5.11.0 | 5.11.0 | 6.1.0（PyPI） | Chaquopy 索引 | 不跟：R13，chaquo 索引最高 5.11.0 |
| javax.servlet-api | 4.0.1 | — | — | `compileOnly` | 不动：无运行时 |

「27 项」的真相：那是**本仓自身待升级面**的粗口径（含 gradle 插件 / 平台 / SDK 等非库项），不是照抄上游清单。本次逐条对照「声明版本 + 实际解析版本 + 依赖耦合」三条后，**没有任何一项可单独升**：gson 是 R14 已知雷（升了要重写 Hawk 那层）、ktor 被 coil 的 3.1.0 声明绑住、okio 实际解析已在 3.x、androidx/coil 撞 `supported-ui` 门禁、ujson 被 Chaquopy 索引锁死、其余已最新或仅 compileOnly。**#8 由此从「维持不跟」升级为「无单独可执行项」**——不是拖延，是每条都有硬约束。

处置：本批**不改版本**。哪天要动，最小可行组合是「coil + ktor 同批」，那一批必然要过 `check_installed_ui(pinned=True)`，也就是说它本质上是一次 UI 协议迁移，需单独立项、预留 CI 试跑与真机复验成本。

## 三、`audio → reading.ui.*`：拆的成本比"抄上游"贵得多

先纠正一个容易误判的点：`reading/ui/ReadingFullscreen.kt` 里是个**状态桥**（`object`，6 个方法：`set/isActive/anyActive/setNavHidden/isNavHidden/shouldHideHostNav`，用 `mutableStateMapOf` 让宿主收导航栏与听书悬浮条），**不是**阅读器界面。真正的重量在别处：

- `AudioFullscreen.kt:3` 只是这一个状态桥；
- 但 `AudioHomeScreen`（17 个）、`AudioDetailScreen`（20 个）、`AudioPlayerScreen`（10 个）、`AudioHistoryScreen`（12 个）、`AudioTabScreen`（6 个）、`AudioVinylStage`（2 个）、`AudioMiniBar`（6 个）合计 import 了 **40+ 个 `reading.ui` 符号**：`ReadingCover` / `ReaderSheet` / `ReaderChoice` / `ReaderTheme` / `ReadingTocDrawer` / `ReadingSearchScreen` / `ReadingShelfScreen` / `DownloadCenterScreen` / `AudioWaveBars` / `readingAccent` / `readingCardContainer` …

也就是说 audio 的听书界面**整层皮**都长在宿主阅读设计包上（与上游同构：上游 `ext/audio/AudioFullscreen.kt` 与本仓逐字相同，`AudioMiniBar` 也 import 同一批）。要"彻底断开"只有两条路：

1. **协议层收口**：把这些小件抽成可在插件侧编译的 `protocol/reading-design`（设计令牌 + 无状态 composable）。代价是抬 `hostApi` 的 ui 协议，老 audio/novel 插件按 `binaryContracts` 直接判 incompatible 掉（真机表现为 `Validated N-2 / Loaded 少 2 项`），即**强制同批更新插件**——与既定「不强制三件同批装」口径正面冲突。
2. **只挪状态桥 + 留 shim**：`protocol/ReadingFullscreenState` 承接真实状态，`reading/ui/ReadingFullscreen` 保留成一行委托。老插件继续用旧符号，不破二进制；但**收益接近于零**（audio 依旧 import 40+ 个 ui 符号），且多一层双状态。
3. 若只想要"插件包内无 ui 代码"这条边界（R15）：它已经由 `classCapability()` 满足——这些类判给 **host**，插件打包时不复制 ui 源码，运行时由宿主 dex 解析。**当前并不违规。**

结论：维持「长期缓跟」。触发条件写死为两条之一：上游把这份设计包抽成协议层；或下一次必须抬 ui 协议时顺手做（那时强制更新已有正当理由）。

## 四、comic / novel 版本号归一：仍按「等真实内容变化」

- 归一的**可执行形态**已在 1.0.51 落地：`tools/plugin-api/versions.json` 种子整体对齐已发布基线（comic 1.0.30 / novel 1.0.30），降号在框架里没有执行路径（发布侧单调性 + `check_version_only_republish`）。
- 号段本身（comic 1.0.30 / novel 1.0.30 是历史批次留下的高号）不动：只在下一次它们**真有内容变化**时，由 `bump()` 自然出新号，届时再看要不要一并整理。

## 结论

| 项 | 结论 | 依据 |
|---|---|---|
| espresso-core 3.7.0 vs supported-ui | **无关联，结案** | release 依赖树 0 命中、发布包 dex 无类、androidTest 可编译、门禁只看宿主导出面 |
| #8 依赖批 | **无单独可执行项**（gson R14 / ktor 绑 coil / androidx 撞门禁 / ujson R13 / okio 已解析 3.x / 其余已最新） | 刷新后的 17 项清单 + 实际解析树 + SOP 附九门禁口径 |
| audio 解耦 | **长期缓跟**，附三条路线与成本 | 40+ 符号面 + 抬协议即强制插件同批更新 |
| comic·novel 归一 | **已完成可执行形态**，等真实内容变化 | versions.json 种子已对齐 1.0.51 基线 |

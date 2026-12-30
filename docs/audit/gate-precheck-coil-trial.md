# 依赖批次本地门禁预检（`check-supported-ui`）与 coil 3.7.0 复现

日期：2026-12-30　分支：`feat/dev-gate-precheck`　影响面：仅开发工具 + 文档，不含应用代码

## 要解决的问题

SOP 附九（B11-B）留的尾巴：`supported-ui` 兼容底线只在 CI 发布计划阶段（`tools/ci/mobile-release.py:230 check_installed_ui(pinned=True)`）才判，本地评估一次要「跑 CI → 红 → 撤回」，且当时只留下「10 missing」这个数字，符号名一个没落地。后果是每往后碰 androidx / coil / compose 依赖，都得重复这轮烧 CI 的流程，还说不清到底缺什么。

## 补的东西

`tools/dev/check-supported-ui.py`：把同一段判定搬到本机，输入一份已封装的 APK，输出逐 ABI 的四类比对。

- 宿主一侧读 `assets/koreplay/protection.json`（导出面 `pluginSystem.exports`、导入面 `imports`、资源面、`lib/<abi>/libmobile_guard.so` 摘要）；要连签名一起验就加 `--certificate-sha256`，走 `verify_protection()`。
- 钉住一侧取 `tools/plugin-api/supported-ui.json`（UI 1.0.8 两 ABI），由 `restore-release-baseline.supported_ui()` 下载/校验后缓存到 `dist/supported-ui/`，用宿主的 `signerSha256` 验包。
- 比对实现直接复用 `tools/ci/verify-protection.py` 的 `missing_symbols()` / `interface_symbols()`，与 CI 同一份代码，不存在「两套判定口径」。
- `--self-test`：从宿主导出面里挖掉一个「钉住 UI 真的需要」的符号，要求工具如实报出并置退出码 1 —— 防工具自身假绿。
- 恒按 `pinned=True` 口径比；若宿主 `apis["ui"]` 已抬过钉住 UI 的 `pluginApi`，多打一行 note 提示「只有显式 UI 协议迁移才允许」。

用法（Windows 本机，需代理下钉住 UI）：

```powershell
$env:HTTPS_PROXY="http://127.0.0.1:7890"
python tools\dev\check-supported-ui.py <universalRelease APK> --self-test
```

## 证据一：不假红（对已发布包）

| 输入 | 结果 |
| --- | --- |
| `H:\dl\r1051\Shijie_Mobile_1.0.51-universal.apk` | 两 ABI 四行全 ok，`verdict: PASS` |
| `H:\dl\r1037\Shijie_Mobile_1.0.37-universal.apk` | `verdict: PASS` |

1.0.51 与 CI 对该版本的放行结论一致（CI run `52724059657` success），说明工具不会把已发版的宿主判成违规。

## 证据二：不假绿（自检挖符号）

`--self-test` 挖掉 `C|Landroid/support/v4/media/MediaMetadataCompat$Builder;|17|…`（钉住 UI 真需要的导出）后：

```
  ok    ui -> host, host -> ui, resources, native guard
  ok    self-test drops one required export and reports it (C|Landroid/support/v4/media/MediaMetadataCompat$Builder;|17|…)
```

首轮版本曾挖到一个 UI 根本没用到的 `PlayerUtils.stringForTime`，工具不报错 → 自检判红，随后改成「只挖 UI 需要的符号」。这一步本身就是「自检要能自证」的用例。

## 证据三：coil 3.7.0 复现（把附九的 10 个符号点全名）

试用批 `feat/batch-gate-coil-trial`（已被删除，改动只有两处）：4 条 `io.coil-kt.coil3:*` 3.6.3→3.7.0、`compileSdkMinor 1`（coil 3.7.0 的 AAR 元数据要求 API 37.1）。

- 本地 `:app-mobile:assembleUniversalRelease` **BUILD SUCCESSFUL in 10m 59s**（414 tasks，38 executed）；产物 `Shijie_Mobile_release-universal.apk` **17430825B**（1.0.51 官方包 17279168B），留档 `H:\tmp-acc\coil37_trial.apk`，日志 `H:\tmp-acc\coil_trial.log`。
- 预检：**两 ABI 均 `UI -> host: 10 missing`，`verdict: FAIL`（退出码 1）**，符号名为：

| # | 符号 | 归属 |
| --- | --- | --- |
| 1 | `C\|Lorg/jsoup/nodes/Element;\|1\|Lorg/jsoup/nodes/Node;\|` | jsoup 类形状（父类/接口/标志位） |
| 2 | `M\|Landroidx/compose/foundation/lazy/LazyDslKt;->LazyColumn(…OverscrollEffect…)\|9` | compose foundation 重载 |
| 3 | `LazyDslKt;->LazyRow(…OverscrollEffect…)` | 同上 |
| 4 | `LazyGridDslKt;->LazyVerticalGrid(…OverscrollEffect…)` | 同上 |
| 5 | `PagerKt;->HorizontalPager--8jOkeI(…OverscrollEffect…)` | compose foundation pager |
| 6 | `PagerKt;->VerticalPager--8jOkeI(…OverscrollEffect…)` | 同上 |
| 7 | `SnapshotStateKt;->collectAsState(StateFlow…)` | compose runtime |
| 8 | `TextMeasurer;->measure-wNUYSr0$default(…)` | compose ui-text |
| 9 | `TextMeasurer;->measure-xDpz5zY$default(…FontFamily$Resolver…)` | 同上 |
| 10 | `DialogProperties;-><init>(…DefaultConstructorMarker)` | compose ui |

判定：**缺的不是 coil 自己的符号，而是 compose 1.13.x 的新重载签名换掉了旧的**。钉住的 ui 1.0.8 编译在旧 compose 上，调用的是旧重载；宿主换 compose 后旧重载不存在 → 它在运行期就会 NoSuchMethodError，所以门禁拒收是正确判据。这条同时解释了为什么 `activity-compose 1.13.1` / `lifecycle 2.11.1` 补丁档会一起红：同一组 compose 符号。

依赖侧的直接证据（Gradle module metadata，非推测）：`io.coil-kt.coil3:coil-compose-core:3.7.0` 声明的依赖就是 `org.jetbrains.compose.foundation:foundation:1.13.0` 与 `kotlin-stdlib:2.5.0`；`coil-compose:3.7.0` 只多带 `coil` 与 `coil-compose-core`。也就是说 compose foundation 1.13.0 是 coil 3.7.0 的**硬依赖**，不是我们的 BOM 顺手抬上去的——想只升 coil 而不动 compose，没有可行路径。

处置：**维持不跟 coil 3.7.0**。要升只有一条路——显式 UI 协议迁移（抬 `apis["ui"]` + 同批重发 ui 包 + 强制全体更新），与「不强制更新插件」既有口径冲突，需要单独拍板。试用分支已删，gradle 改动已 `checkout --` 回退，工作树回到 main。

## 复跑成本

预检本身 3 秒内出结果（钉住 UI 已缓存后）；唯一的成本是「做出一个候选包」的那次 `assembleUniversalRelease`（本次 10m59s）。也就是说：依赖批次的评估成本从「一次 CI + 一次撤回」降到「一次本地构建」。

## 相关

- SOP 附十二（判据与用法）、附九（B11-B 原始拦截记录）
- `docs/upstream-watchlist.md` B11-B 行（已补本地复现结案）

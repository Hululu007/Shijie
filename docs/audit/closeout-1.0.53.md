# 1.0.53 后复盘：12 条缺陷逐条结案

日期：2026-12-31。这一轮把"我列出的 12 条"逐条落到结论上，分三种：**已修**（代码已改、可验证）、**已结案**（不是缺陷或前提已变）、**待你拍板**（没有上游做法可抄，动了就是我方自研，且带强制同批更新的代价）。

## 一、已修（提交 `dc4e0c32`，Verify success）

| # | 问题 | 处置 | 判据 |
|---|---|---|---|
| 2 | 本地 `1d1e3750` 未推 | 已推，远端 main 到 `dc4e0c32` | `git log` 与远端一致 |
| 3 | `versions.json` 的 `plugins.ui` 写 1.0.51、实际发 1.0.53 | 回写为 1.0.53（种子对齐已发布基线，同 `6eb7854c` 的动作）；`check-consistency.py` 新增 `check_acceptance_gate()` 把门禁本身钉住 | `python tools/ci/check-consistency.py` 通过 |
| 10 | 工作区 3 个未跟踪 `acceptance*.json` 副本 | `.gitignore` 加 `/acceptance.json`、`/acceptance-*.json`；3 个副本已删 | `git status` 干净 |
| 11 | 市场收录缺验收单会 `skip=true` 静默跳过 | `release.yml` 新增 `Require acceptance record`：缺文件 / `version` 与文件名不符 / `checks` 为空 / 任一项 `pass != true` → 发布前失败；并在 `Publish release assets` 里 `cp` 成 `acceptance.json` 随 Release 发 | YAML 解析通过，步骤顺序在 publish 之前 |
| 12 | 真机验收靠手记坐标 | 新增 `tools/dev/ui-tap.py`：本机 `adb shell uiautomator dump` 失败，但 `adb exec-out uiautomator dump /dev/tty` 可用，XML 直接到 stdout（尾部有一行 `UI hierchary dumped to: /dev/tty`，需截到 `</hierarchy>`） | 实测 `--text 设置` → `bounds=(914,1820,973,1862)` → `(943,1841)` |

关于 12 顺带一句澄清：`gh`（GitHub CLI）与设备 UI 自动化无关，它只能操作仓库/Release/Workflow；设备侧一直是 `adb`。真正解决"记坐标"的是 `uiautomator dump /dev/tty` 这条路径，不需要装 Appium/uiautomator2。

## 二、已结案（前提变了或本来就不是缺陷）

| # | 原提法 | 结论 |
|---|---|---|
| 1 | 底部导航 6 项 vs 更早 7 项 | 你自己在设置里 DIY 改过，**不是缺陷**，成因即"用户改过"。此前已用 1.0.52 降级对照排除与本批相关，现在这条彻底关闭。 |
| 4 | `statsEndpoint` 上线 | **不启用**。字段开关在市场目录侧，将来要开只需改一行 catalog 再跑市场 workflow，不必发客户端版本。已在 SOP 附十四记下口径。 |
| 6 | `comic` / `novel` 版本号归一 | 本仓两者**同为 1.0.30**，已相等；上游 `tools/plugin-api/versions.json` 是占位种子（全部 `1.0.0`，发布时由 CI 覆盖），没有可对齐的实际版本号。**无待办**。 |

## 三、待你拍板（没有上游做法可抄）

这三条之前之所以一直"缓跟"，不是因为难，而是因为**上游自己也没做**，照抄无从抄起；真做就是我方自研，并且都带"强制插件同批更新"的代价。

### #5 `audio` 仍 import `reading.ui.ReadingFullscreen`

- 上游 `ext/audio/AudioFullscreen.kt` 与本仓**逐字相同**，`AudioMiniBar.kt` 同样 import 那 6 个小件；audio 的 7 个界面合计引用 **40+ 个** `reading.ui` 设计包符号。
- 这些类由 `classCapability()` 判给 **host**，插件包里没有 ui 代码（R15），运行时由宿主 dex 解析。
- 要真拆：必须抬 `hostApi` 的 ui 协议 → 老 audio/novel 插件按 `binaryContracts` 判 **incompatible**（真机表现为 `Validated N-2 / Loaded 少 2 项`），即**强制插件同批更新**，与"不强制更新插件"的口径冲突。
- 只挪状态桥（6 个方法）+ 留 shim 不破二进制，但收益近零（重量在 40+ 个设计符号上）。

### #7 #8 依赖批（`ujson 5.11→6.1` / `javax.servlet 4.0` / `org.json` / 27 项 gradle）

逐项核对（实测 `core/build.gradle`、`pyramid/build.gradle`，并对比上游 `2982dacd`）：

| 项 | 本仓 | 上游 | 结论 |
|---|---|---|---|
| `javax.servlet` | `4.0.1` | `3.1.0` | **本仓已比上游新**，你说的"4.0"已经达成，无待办 |
| `org.json` | 运行时用 Android 内建；测试 `org.json:json:20261213` | 同 | 无独立升级空间，无待办 |
| `ujson` | Chaquopy `install "ujson"`（当前 5.11） | 同 | 硬约束：Chaquopy 17 只收 `--only-binary`，索引最高 5.11。要上 6.1 只能升 Chaquopy 主版本（大迁移） |
| 27 项 gradle | **已清理**（`2d5af110`，2026-12-31） | 同 | 原记「27 项」是估值；`--warning-mode all` 起底实测 **48 条**，本仓脚本 37 处已改 `propName = value`，余 10 条 = Chaquopy 插件内部 9 + picasso 传递依赖 1，均有根因（SOP 附十六） |

### #8 `gson ≥ 2.11` 这颗雷

- 上游 `core/build.gradle` 也是 **`gson:2.10.1`**，与本仓相同 —— 上游同样只是绕开。
- 根因在 **Hawk 2.0.1 这个二进制库内部**：`HawkConverter.toList/toSet/toMap` 用 `new TypeToken<List<T>>() {}` 未绑定泛型，gson ≥2.11 构造 `TypeToken` 时就抛 `JsonIOException`，异常被 Hawk facade 吞掉后回落默认值。仓库侧没有可改的源码（`HawkConverter` 在 jar 里，测试是借同包直接 new 出来的）。
- 所以"根因修复"只有一条路：**fork / vendor Hawk 源码**（把 `com.orhanobut.hawk` 搬进仓库，改 `TypeToken.getParameterized`），代价是第三方源码入库 + 混淆/签名要过一遍，且无上游依据。
- 现状防护已到位：`HawkConverterContainerTest`（`51c26eb8`）在 gson ≥2.11 下会红，谁抬 gson 立刻被拦。

### #9 UI 协议迁移（`apis.ui` → 2）+ coil3 3.7.0

- 上游：`versions.json` 的 `plugins.ui.api = 1`、`coil-compose 3.6.3`、`compose-bom 2026.09.00`、`activity-compose 1.13.0`、`lifecycle 2.11.0` —— **与本仓逐项相同**。上游没有做协议迁移，也没有 coil3 3.7.0。
- 真要上：抬 `plugins.ui.api=2` 只是改个数字，宿主必须同时真的提供 v2 契约（coil3 3.7.0 要 compose foundation 1.13，当前 ui 在 1.13 面缺 10 个符号）；老 ui（`pluginApi=1`）会被 `verify-protection.py` 判不匹配 → **强制 ui 同批更新**，1.0.53 刚做的兜底页只能救"没装/被拒"，救不了"装了但被判不兼容"的体验落差。

## 四、建议顺序

1. ~~27 项 gradle 清理~~ **已完成**（`2d5af110`）：本仓脚本弃用警告归零（48 → 10 条，剩余全在插件与第三方传递依赖），构建 5m04s、单测 369 例 0 失败、真机 v1.0.53 十四项运行中全绿。升 Gradle 10 只剩两个外部阻塞：Chaquopy 17 的多段式坐标、picasso 2.71828 的 support 传递依赖。
2. fork Hawk：只在你确实要升 gson 时才值得，否则"钉版本 + 门禁测试"已经够。
3. #5 / #9：等你愿意接受"某个版本起强制插件同批更新"再动，两者应合批（都要抬 ui 协议）。

## 附：本轮验证记录

- `python tools/ci/check-consistency.py` → 通过（末行新增"验收单门禁"字样）
- `release.yml` YAML 解析 → 28 个 step，`Require acceptance record` 位于 `Publish release assets` 之前
- `tools/dev/ui-tap.py --list` / `--text 设置 --dry-run` → 正常，按文本命中
- push `dc4e0c32` → Verify run success

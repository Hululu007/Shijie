# 1.0.55 结项：不发版，整批回退

日期 2026-12-31。结论先写：**1.0.55 没有发出去，也不该发**。本批的 compose 1.13 + coil 3.7.0
升级打破了宿主导出接口面，与「本体升级不强制插件升级」这条框架承诺正面冲突。

## 一、失败点（硬证据）

`Release run 52951368455`（`workflow_dispatch`，`expected_host_version=1.0.55`）：
`prepare` 成功，`Build incremental universal release` 失败。APK 已签名通过
（`Koreplay-mobile-universal-v1.0.55.apk` 17,537,436B），随后卡在
`mobile-release.py:238 check_installed_ui`：

```
Host upgrade breaks released UI 1.0.8 (arm64-v8a): Missing required binary interface.
UI -> host: 15 missing; C|Landroidx/compose/foundation/shape/CornerBasedShape;|1025|...,
C|Landroidx/compose/ui/graphics/SolidColor;|17|..., C|Lorg/jsoup/nodes/Element;|1|...
```

## 二、为什么抬 apis.ui 救不了

`check_installed_ui` 第一段：

```python
if not pinned and system["apis"]["ui"] > contract["pluginApi"]:
    return  # An explicit UI protocol migration can require updating both.
```

非 pinned 路径认「显式协议迁移」，但 `reuse_context` 遍历 `supported_ui` 钉子时传的是
`pinned=True`，该路径**永不放行**。这是设计，不是缺陷：supported-ui 钉子表达的是
「用户手上那份 ui 必须还能加载」。

改钉子同样走不通：`restore-release-baseline.supported_ui()` 取包顺序是
`published/`（上一版 Release 资产）→ `url`（市场 raw）。1.0.55 的 ui 没进过任何 Release，
`market-1.0.55` 也不存在，死锁。

## 三、上游是怎么维持这条承诺的（真机实测，非推测）

OPPO R11（`f8ebca71`）上同时装着本仓 `com.freeplay.mobile` 与上游 `com.koreplay.mobile`。
从后者 `su -c cp` 拉出 `base.apk` 与 `no_backup/plugins/ui-arm64-v8a.koreplugin` 解出：

| 项 | 上游 2.0.0 |
|---|---|
| `pluginSystem.apis.ui` | 1 |
| `hostApi` / `extensionApi` | 1 / 1 |
| exports 解压长度 | 22,300,829 字符 |
| `LazyDslKt` / `LazyGridDslKt` | 5 / 8 |
| `PagerKt` / `SnapshotStateKt` / `PullToRefreshKt` | 74 / 156 / 33 |
| `CornerBasedShape` / `SolidColor` / `jsoup` | 88 / 17 / 2925 |
| compose / coil / compileSdk | bom 2026.09.00（1.12.1）/ 3.6.3 / 37 |

本体版本号从 1.x 跳到 2.0.0，**对外接口面一个符号没动**。插件版本是独立序列：
本体 2.0.0、ui **1.0.27**、media3 1.0.6、quickjs 1.0.2、zhuiju 1.0.7；
`supported-ui.json` 钉最老在册的 ui 1.0.12（低于真机 1.0.27）。

结论：上游用「不做破坏性依赖升级」维持承诺，而非兼容层或协议迁移。

## 四、本批实际做了什么

| 提交 | 内容 |
|---|---|
| `36e59f15` | 回退 1.0.55（revert `b495997b` + `82b8b78b`），7 文件 -280 行 |
| `a51d51cd` | SOP 附十九：接口面不变原则 + 三条准入约束 + 重开条件 |
| `7e92f397` | 一致性校验更正（见下） |
| 待提交 | dependabot gradle 段补禁区 + 本结项记录 |

`7e92f397` 修的是真问题：`check-consistency.py` 的 docstring 写着 ui 版本「不得高于本体」，
实现里从来没有这条断言，同一函数第 128 行的行内注释写的恰是相反的事实。声明与事实脱节。
同时删掉从未被调用的 `version_key()`，补上 ui 版本三段式格式校验（市场收录、复用判定、
`bump()` 都按三段式比较）。正负例已验：`1.0.53` 通过，`1.0` 被拦并给出下游影响说明。

**顺带更正一处误判**：先前判断「我们的插件版本跟着本体走，属于待修的结构性问题」是错的，
来源是 1.0.55 那批手工把 8 个插件一起 bump 造成的表象。解耦早已落地：

- `mobile-release.py:calculate_plan` 按内容指纹分账：本体只看 `hostFingerprint`，
  每个插件只看自己的 `fingerprint`（`contentSha256` + `compatibility`），没变的进
  `reused_plugins` 复用
- `check_version_only_republish` 反向拦「只抬版本号不改内容」，除非
  `ALLOW_VERSION_ONLY_REPUBLISH=1` 并说明理由
- `declared_versions` 以已发布版本为基线，声明低于线上时忽略

## 五、验收数据（2026-12-31）

| 项 | 结果 |
|---|---|
| `check-consistency.py` | 通过（10 组断言） |
| `test-mobile-release.py` | 22 项通过 |
| `testUniversalDebugUnitTest` | 66 类 / 374 例 / 0 失败 / 0 错误 / 0 跳过 |
| `testIndependentPluginBoundary` | 通过（BUILD SUCCESSFUL in 5m30s） |
| CI `Verify` @ `36e59f15`（回退） | success |
| CI `Verify` @ `a51d51cd`（SOP） | success |
| CI `Verify` @ `7e92f397`（一致性） | success |
| APK 重编 | 17,283,264B，sha256 `c991f63c3c30bc89ddc363cf5529bc118a7086c6e9d24353d0456f2ac6fae25a`，与 1.0.53 原版同字节 |

真机还原（`f8ebca71`）：降级装 1.0.53，14 个插件全部换回 1.0.53 构建产物
（owner `u0_a148:u0_a148`、chmod 600）。冷启
`CapabilityBootstrap: Loaded [python, webpages, quickjs, ijk, demo, node, media3, zhuiju, java, ui, host, audio, nodeprojects, comic, novel] in 4566 ms`；
环境自检「应用 1.0.53（1000053）/ 安装包 14 个 / 15 个 scope 全加载 / 无被拒段」；
首页沙丘 3、今日剧集精选、底部五项导航正常。
截图：`C:\Users\Administrator\Doubao\chats\2026-12-31\3-回退1.0.53-基线\`。

## 六、dependabot 禁区（本批加固）

`dependabot.yml` 的 pip 段早已用带事故注释的 `ignore` 管住 ujson 6.1 / cssselect 1.6，
gradle 段一条没有。而开着的 `PR #30`（gradle-minor-patch，20 个升级）就挂着
`compose-bom 2026.12.00`、`gson 2.15.0`、`kotlin 2.5.0` —— 合并即重蹈 1.0.55 覆辙。

已补三条：

- `androidx.compose:compose-bom` `>=2026.11`
- `androidx.compose.material3:material3` `>=1.5`
- `com.google.code.gson:gson` `>=2.11`

## 七、遗留

1. `allowed` 之外的依赖升级（chaquopy 17.2、haze 2.3、kotlin 2.5、ktor 3.6.3）未评估，
   是否也踩接口面未知，需要逐个跑 `tools/dev/check-supported-ui.py` 才知道。
2. 实验成果保留在 `experiment/compose-1.13-coil-3.7`（compose 1.13 + coil 3.7 + compileSdk 37.1
   三门槛全打通、material3 `Slider` 3 文件 15 处迁移已完成）。重开条件见 SOP 附十九第六节。
3. `hostApi` 仍为 1。若将来真要做破坏性迁移，语义上应抬 2，但那要连所有插件的
   `hostApiMin/Max` 一起动，属于单独议题。
4. `Dependabot Updates` 在 `36e59f15` 上报 failure，原因是 updater 容器内访问
   `chaquo.com` / `4thline.org` / `jitpack.io` 收到 403/404 后退出 1，非本仓门禁问题。

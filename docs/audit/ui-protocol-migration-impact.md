# UI 协议迁移的两个后果：老 ui 用户会看到什么、发布侧卡在哪、怎么回滚

日期：2026-12-30　性质：只做核对与结论，不改代码　前置：`docs/audit/gate-precheck-coil-trial.md`（本地预检已证明 coil 3.7.0 必须连 compose 一起抬）

## 一、现状机制（全部按代码核对，不含推测）

### 1. `ui` 是本体的一个"可选组件"，不是内置包

- `versions.json` 里 `ui` 与 java/python/node/quickjs/media3/ijk 同列在 `plugins`（`tools/plugin-api/versions.json:5-11`，`api: 1`），ui 当前 1.0.51。
- `tools/mobile-protection.gradle:277-339` 的 `capability()`：`com.github.tvbox.osc.mobile.*` 几乎全部业务类、所有 `assets/**`、`R$font`、`androidx.media3.ui.*` 都判给 `ui`。**宿主只剩安装器/引导壳**。
- 运行时只从设备目录装：`CapabilityBootstrap.java:183` 读 `noBackupFilesDir/plugins/<id>-<abi>.koreplugin`。全仓没有任何代码去读 `assets/koreplay/plugins/*.kpg`（grep 命中 0），APK 里的那份只是完整性锚点。
- 结论：**ui 一直是"出包外分发"的**，首次装完 APK 必须再装 ui 插件，否则进的是宿主的文件浏览器。这不是新问题。

### 2. 老 ui 被拒的判定链

```
PluginCompatibility.check(plugin, catalog)          PluginCompatibility.kt:29-31
  require(system.apis.ui == plugin.compatibility.pluginApi)
        → 失败文案「此插件接口版本不受本体支持」
CapabilityBootstrap.java:186-198  validate 抛异常 → pluginFailures["ui"] = 文案
MainActivity.kt:232-235   !hasCapability("ui") → showFileBrowser()
MainActivity.kt:249-258   uiPlugin == null → showFileBrowser()
```

另有 `hostApiMin/hostApiMax` 区间判定（`PluginCompatibility.kt:16-20`）与符号面判定（同文件 34-36），失败文案分别是「插件接口与本体不兼容，请更新本体或此插件」「插件需要的本体接口不可用…」。

### 3. 落难时用户看到的是文件浏览器，且**没有任何一句解释**

`MainActivity.kt:334-374`：`showFileBrowser()` 渲染 `FileBrowserScreen`，顶部仅在 `market.homeUpdates.isNotEmpty()` 时挂一条「插件有新版本」提示（`PluginUpdateNotice`，349-356）。被拒原因只写进 `pluginFailures`，只在插件管理页的 `RuntimeSelfCheck` 里看得到（`RuntimeSelfCheck.kt:33-41`）。也就是说：**用户升级本体后界面消失，看到的是一棵树状文件列表，没有"界面插件版本不匹配，请更新"这句话**。

### 4. 市场是手动安装，没有自动补齐

`MarketViewModel.kt:125 install(entry, version)` 只能由用户点按钮触发；`pluginMarket.refresh()`（`MainActivity.kt:230`）只拉目录。市场侧可以列同一插件的多行版本并标注兼容性（`market-compatibility.py` 按宿主做配对标注、`PluginMarketScreen.kt:525` 用 `state.compatibility(it)` 过滤推荐版本），所以"降级回旧 ui"这条路在市场侧是通的。

## 二、老 ui 用户的实际表现（三种情形，逐一推演到代码）

| 情形 | 触发 | 实际结果 |
| --- | --- | --- |
| 只升本体、没更新 ui | 安装 1.0.52（apis ui=2）时设备里是 ui 1.0.51 | ui 被拒 → `hasCapability("ui")=false` → 文件浏览器；`pluginFailures["ui"]`=「此插件接口版本不受本体支持」；业务界面全无，需自行进插件管理/市场装 ui 2.x |
| 更新了 ui、本体还是老的 | ui 2.x 装到 apis ui=1 的本体上 | 同样 `require` 失败（`apis.ui`(1) ≠ `pluginApi`(2)）→ 文件浏览器。**两向互斥，没有兼容窗口** |
| 本体与 ui 同批到位 | 两个都更新 | 正常。旧 ui 1.0.8 与 ui 2.x 共用同一个 `libmobile_guard.so`（guard 源码不变则 sha 不变，且 guard sha 进插件 AAD），不构成额外阻断 |

补充：`pluginFailures` 的文案是给插件管理页看的，文件浏览器页不会主动跳出去；`market.homeUpdates` 依赖"已装过某插件"的比较，ui 被拒时列表里是否出现提示不稳定（未真机验证，不作结论）。

## 三、发布侧约束（这一批到底被什么卡着）

1. **pinned 门禁**：`mobile-release.py:230-255 check_installed_ui(pinned=True)`，出包前必须拿 `supported-ui.json` 钉住的 UI（现 `release: market-1.0.8` / `version: 1.0.8` / 两个 ABI 的 sha256）去撞新宿主的导出面，缺一个符号就拒发。这就是 B11-B / coil 3.7.0 被拦的位置。
2. **迁移的合法出口写在代码里**：同函数 234-235 行，`pinned=False` 时若 `system.apis["ui"] > contract["pluginApi"]` 直接 return —— 即"显式 UI 协议迁移"允许老 ui 不再兼容。`reuse_context` 对基线里的 `prior_ui` 走的就是 `pinned=False`（286-308 行）。
3. **所以迁移批必须同时做三件事**：`versions.json` 的 `plugins.ui.api` 抬到 2；ui 插件自身按新协议重编重发；`supported-ui.json` 的 `release/version/sha256/url` 切到新 ui 那一次市场发布。少一件，pinned 门禁会自己拦自己。
4. **一致性断言**：`check-consistency.py:107-119` 要求 `ui.api` 不得低于 `hostApi`，且「接口契约升版必须同时迁移 ui 并抬其版本」；`hostVersion` 与 `versionName` 必须相等。
5. **版本号纪律**：版本号不得含数字 4（`mobile-release.py:49-60 bump()`），1.0.51 之后是 1.0.52。

## 四、回滚路径（必须说清，因为不可"git revert 了事"）

- 协议是**双向强校验**：升上去以后再回退宿主（apis ui 回到 1），**已经装了 ui 2.x 的用户同样会落到文件浏览器**，直到他们把 ui 降回 1.0.8。回滚不是一次代码动作，是"宿主回退 + 市场保留旧行 + 用户手动降级"的三段式。
- 因此回滚可用的前提是：市场目录里 ui 的旧版本行（1.0.8 / 1.0.51）**不能被删**，且 `supported-ui.json` 能指回旧的 `market-1.0.8`（pin 是 sha256 级，不会被新发布覆盖）。
- 原生 guard 不参与版本比较之外的额外阻断：guard sha 相同即可，回退不会造出"解不开的插件"。

## 五、建议方案

**结论：现在不迁，但先补两块"低风险、独立可发"的前置。** 理由按收益/代价排：

1. **收益侧薄**：coil 3.6.3→3.7.0 没有用户可感的功能够我们换；3.7.0 的唯一实际收益是版本号跟上，而代价是全体用户的一次强制插件更新 + 双向不可回退。
2. **痛点真实但可先修**：真正让人不敢迁的不是协议本身，而是**落难页不解释**。这个洞今天就在（任何被拒的 ui 都掉进同一棵树状文件列表），修它和协议迁移无关。
3. **顺序**：先修解释页 → 再谈协议。

### 前置 A（建议先做，独立一批，不破任何兼容）

- `MainActivity.showFileBrowser()` 顶部加一条不可忽略的提示：若 `pluginFailures["ui"]` 存在，直接显示原因（如「此插件接口版本不受本体支持」）+ 一句「请到 插件管理 → 市场 更新界面插件」，并给一个直达按钮（复用 `openPluginManager()` / `openPluginMarket()`，`MainActivity.kt:399-409` 已有）。
- 判据：真机复现"装 1.0.51 本体 + 留 1.0.8 ui"（或用当前包把 ui 手动降一档），确认提示出现且按钮直达市场 ui 行。

### 前置 B（市场侧，零代码或极小改动）

- 市场 catalog 长期保留 ui 的 1.0.8 / 1.0.51 行并带兼容标注，保证任何回滚/降级有落点（`market-compatibility.py` 已支持标注）。

### 迁移批（等真有功能需求再开）

前置清单：① 前置 A 已发版并被用户拿到（至少一版间隔）；② `versions.json` ui.api→2 + ui 重编重发；③ `supported-ui.json` 切到新 ui 的市场发布（release/version/sha256/url 四处）；④ 宿主与 ui 同一批发；⑤ 验收单必须含"老 ui 落难页"用例与"ui 2.x 装回老本体"用例；⑥ 发布说明写明"本次必须同步更新界面插件"。

## 六、判据（往后照此办）

1. 任何要抬 `apis.*` 的批次，必须先答"落难页说不说得清"，再答"值不值得"。
2. 协议升版一律双向互斥，验收必须双向测（新 ui→老本体、老 ui→新本体），只测一个方向等于没测。
3. 市场永不删旧版本行——这是回滚的唯一落点。
4. 本地预检（`tools/dev/check-supported-ui.py`）只回答"新宿主还能不能装旧 ui"，它不回答"用户看得懂吗"，两句是两回事。

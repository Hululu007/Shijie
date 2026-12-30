# R14 定性报告：接口配置列表不可读（Gson 2.15.0 × Hawk 2.0.1）

- 版本：1.0.36 现象 → 1.0.37 修复
- 日期：2026-12-30
- 结论：**B11-A 把 Gson 抬到 2.15.0 造成的线上回归**。Hawk 2.0.1 的集合类型解码在 Gson ≥ 2.11 下全线失效；回退到上游同款 2.10.1 即恢复，数据零迁移。

## 1. 现象

设置 → 接口配置 → 添加接口 → 填名称与链接 → 「添加」：弹窗关闭、提示「已添加接口」，但列表恒为空；冷启后仍空，首页回落到内置默认源。同一链接经首页「重试」可以正常加载内容，说明链接与网络都没问题。

## 2. 证据链（按取得顺序）

| 步骤 | 手段 | 结果 |
| --- | --- | --- |
| 1 | `ApiConfigViewModel` 插写文件探针 | `submit` → `save` 都被执行，`wasActive=false` |
| 2 | `writeLines` 里加 raw dump | `wl put=true n=1 rb=0 rawLen=125 head=java.lang.String##1V@AQL...` |
| 3 | 独立 key 自测 `b9_probe_list` | `selfPut=true selfRaw=null`，说明不是本条目问题 |
| 4 | 打开 Hawk 内部日志（`setLogInterceptor`） | `Fetched from storage` → `Deserialized` → `Decrypted to : ["A\tB"]` → **`Converter failed`** |
| 5 | JVM 单测复刻 `HawkConverter.toList` | 未绑定泛型 `object : TypeToken<List<T>>()` → `IllegalArgumentException: TypeToken type argument must not contain a type variable`；绑定具体类型与 raw `ArrayList::class.java` 均 OK；`GsonBuildConfig.VERSION=2.15.0` |

关键含义：**加密写入没问题、解密没问题，坏在「解密后的 JSON 反序列化回 List」这一步**，异常被 `DefaultHawkFacade.get` 吞掉后返回默认值，于是表现为「写得进、读不出、不报错」。

## 3. 为什么只有列表坏

`Hawk` 的值分两类：标量直接存取，不走 `Converter`；集合/对象走 `HawkConverter`，其中 `toList/toSet/toMap` 都用 `new TypeToken<List<T>>(){}.getType()` 这种「方法泛型未绑定」的写法。Gson 自 2.11 起对此直接抛异常。因此字符串键（`api_url` 等）读写正常，而 `API_LINE_LIST`、`SEARCH_HISTORY`、`LIVE_API_HISTORY`、`API_HISTORY` 等所有列表键集体失效。

## 4. 修复

`core/build.gradle`：`gson:2.15.0` → `gson:2.10.1`（与上游 `core/build.gradle` 同值）。

- 为什么不用「把列表 JSON 化存成字符串」：会牵动 `ApiConfig.java` / `HistoryHelper.java` / `HomeViewModel` / `NodeJsApiStore` / `LiveConfigStore` / `RfwThemeStore` / `BackupPreferences` 7+ 处，还要写旧数据迁移；回退依赖版本是一行、格式不变、旧数据直接可读。
- 为什么不是「Hawk 换库」：Hawk 2.0.1 与上游一致，换库属架构级改动，不在本次范围。

## 5. 真机验证（1.0.37，OPPO R11 / Android 13）

1. 装 1.0.37 APK + 同批 `ui-arm64-v8a.koreplugin`，冷启 `Loaded [...] 15 组件（rebuilt 15）`。
2. 进接口配置：1.0.36 时代写入却读不出的 `B9probe` **自动现身**并标「当前使用」→ 证明旧数据不需要迁移。
3. 点右上「+」新增 `R14fixed`（`.../spider.js`）：列表**立刻出现**该条目（R14 修复）。
4. `am force-stop` 后冷启 → 再进接口配置：**两条都在**，`B9probe` 仍是当前使用（持久化通过）。
5. 副作用观察（既有设计，见雷区 R16）：新增会顺带激活；链接不是可加载站源时弹「切换失败」。

## 6. 遗留

- 设备 `no_backup/plugins/` 与 Hawk 里各留一条测试条目（`B9probe` / `R14fixed` / `b9_probe_list` 键），不影响功能，下次清设备时一并清。
- `b9_probe_list` 这个 key 是排查期自测写入的，属测试残留。

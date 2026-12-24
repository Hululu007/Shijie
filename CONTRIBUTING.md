# 参与 视界 开发

面向要新增插件、扩展、运行时或播放内核的贡献者。这里是入门路径和提交前的硬性检查；**规则本身**以两份文件为准，冲突时按它们执行：

- [`docs/插件开发思路与架构.md`](docs/插件开发思路与架构.md) — 为什么这样设计、开发时怎么沿架构走
- [`tools/plugin-api/维护说明.txt`](tools/plugin-api/维护说明.txt) — 不许违反的硬规则（构建与发布脚本会自动校验）

独立开发（不依赖本仓）走 [Shijie Plugin SDK](https://github.com/fandouniuniune-prog/shijie-plugin-sdk)；本文件讲主项目内的流程，两者共用同一套入口契约和签发要求。

## 一、三条铁律

1. **产物不许手改。** `plugin.json`、`plugin.sig`、`payload.kpg` 只能由 `tools/package-mobile.ps1` 或 CI 生成，手工编辑必然过不了签名与摘要校验。
2. **接口只增不改。** `com.github.tvbox.osc.mobile.extension` 一旦发布，不能删除、改名、改签名。需要不兼容变更时提升 `tools/plugin-api/versions.json` 的 `extensionApi`，并重新发布所有扩展。
3. **依赖方向单向。** 本体、界面插件、其他扩展都不得引用扩展里的类（打包会以 `must not reference extension` 失败）；扩展可以引用本体与界面插件的公开类，这些引用会记进 imports。

## 二、新增一个插件（主项目内）

1. 先判断归属：能独立安装、独立更新的业务做成**扩展**；通用能力（运行时、播放器、界面）才是**内置插件**，内置插件增删属于系统级变化，需要显式迁移。
2. 建目录 `app-mobile/src/main/java/com/github/tvbox/osc/mobile/ext/<id>/`，`<id>` 只用小写字母和数字，且终身稳定。**这一步别手敲**：

   ```powershell
   python tools/new-plugin.py --id myext --title "我的插件" --description "一句话说明"
   ```

   它会按下面的规矩生成 `PluginEntry.kt`、`plugin.properties`，并在 `versions.json` 的 `extensions` 里登记两个 ABI 的 `1.0.0`（漏这一步等于没打包这个插件）。`--dry-run` 可先看要动什么，`--self-test` 自检。
3. 写入口类，完整类名固定、无参构造：

   ```kotlin
   package com.github.tvbox.osc.mobile.ext.<id>

   class PluginEntry : MobileExtension {
       override fun register(registry: ExtensionRegistry) {
           // 只在这里登记 settingsEntry / page / navTab / detailTab / tmdbAction / playbackListener / playSource
       }
   }
   ```

4. 写 `plugin.properties`，`title` 与 `description` 会进签名清单，插件管理页和官网都读它。
5. 首次发布前在 `tools/plugin-api/versions.json` 的 `extensions` 里登记两个 ABI 的 `1.0.0`。
6. Debug 包验证功能（debug 不拆插件，源码里的扩展全部加载）。
7. 跑第四节命令，再出正式包。

不允许的做法：给宿主页面加“如果装了某扩展就显示”的分支、让界面插件写死扩展 id、通过反射访问宿主私有类。缺的能力先沉淀成公开 API，再由宿主实现。

## 三、命名与目录速查

| 项 | 规则 |
| --- | --- |
| 扩展 id | `[a-z][a-z0-9-]{0,39}`，稳定不变 |
| 目录 | `app-mobile/src/main/java/com/github/tvbox/osc/mobile/ext/<id>/` |
| 入口类 | `com.github.tvbox.osc.mobile.ext.<id>.PluginEntry` |
| 元数据 | 主项目内 `plugin.properties`；SDK 内根目录 `plugin.json` |
| 安装包 | `<id>-<abi>.koreplugin`，包内固定三件：`plugin.json` / `plugin.sig` / `payload.kpg` |
| 设备安装位置 | `/data/data/com.freeplay.mobile/no_backup/plugins/`（应用私有，只能经应用内导入） |
| 版本文档 | `tools/plugin-api/versions.json` + `dist/versions.json` |
| 资源编号 | `tools/plugin-api/resource-ids.txt`，只增不删、不重排 |

### 哪些 `koreplay` 字样必须留着

品牌已统一为「视界」，但下面这些是**功能性标识**，改名会破坏兼容或在用户设备上失联，一律不动：

| 标识 | 位置 | 改名的后果 |
| --- | --- | --- |
| `.koreplugin` 扩展名 | 打包、市场 catalog、安装器 | 已装插件和市场里全部旧包失效 |
| `koreplay.mobile.backup` | `data/backup/LocalBackupManager.kt` 的 `FORMAT` | 旧备份无法导入 |
| `koreplay_local_script_sources` | Hawk 键（站源与备份） | 用户已添加的站源/备份条目全部读不到 |
| `assets/koreplay/protection.*` | 封装产物路径与 `CapabilityBootstrap` | 封装校验找不到载荷，安装即失败 |
| `freeplay` / `freeplay-debug` | `build.gradle` 的 `deepLinkScheme` + 站点回调页 | Trakt「返回应用」跳转断链 |

其余纯装饰的残留（类名、注释、测试里的包名字符串）应改成视界自己的命名，例如测试 provider 用 `com.freeplay.mobile.*`。

## 四、提交前必须跑完

```powershell
# 1. Debug 包，先验页面、导航、详情、播放
.\gradlew.bat :app-mobile:assembleUniversalDebug

# 2. 边界测试：真实 DEX 验共享类传递依赖、空本体不依赖 ui、多实现共存
.\gradlew.bat :app-mobile:testIndependentPluginBoundary --offline

# 3. 发布结构与保护校验
python tools/ci/test-mobile-release.py
python tools/ci/test-protection.py
python tools/ci/check-consistency.py       # 版本四处 / Trakt 回调三处 / 市场地址 / 包名
python tools/ci/test-sync-market.py        # 市场同步的标签与版本选择
python tools/ci/test-publish-market.py     # 市场目录改写 + 包走 Release 资产
python tools/new-plugin.py --self-test     # 新增插件脚手架自测

# 4. 出正式包（同时生成更新日志、按内容指纹决定谁升版）
& 'tools\package-mobile.ps1'
```

推 main 和每个 PR 都会跑 `.github/workflows/ci.yml`（上面这些校验脚本），不用等发版才发现纪律问题。

**插件市场不靠主仓推**：`release.yml` 只负责发主仓 Release（含 `versions.json` 资产）。市场仓 `Shijie-market` 的 `sync-from-main` 工作流每小时三次（`:07` / `:27` / `:47`）自己来取，用市场仓自己的 `GITHUB_TOKEN` 发布成 `market-<版本>` 并上传包体。为什么反过来：主仓的 `GITHUB_TOKEN` 无权跨仓触发工作流，要么配一个能写市场仓的 PAT（等于把凭据放在主仓 secret 里），要么让市场仓自己拉——选了后者，不需要任何 PAT。

**代价是定时的可靠性只能按尽力而为算**：2026-12-24 实测 `:17` 这个整点连续三次（15:17 / 16:17 / 17:17 UTC）都没投递，`event:schedule` 零条、工作流未禁用、`githubstatus` 上 Actions 正常。所以每小时留三次；发版后两小时还没出现 `market-<版本>`，就按“定时掉了”处理，去市场仓手动 Run workflow 补一次。

因此“主仓发完了市场还是空的”最多存在约二十分钟到一小时，且只要定时真跑起来就不会静默：市场仓那次运行会红。要立刻同步，去市场仓手动 Run workflow。手工 `tools\publish-market.ps1` / `tools/ci/sync-market.py` 只在市场挂掉时人工补发。

本机没有配 wrapper 时可把 `.\gradlew.bat` 换成 `& 'H:\_gradle_dist\gradle-9.6.0\bin\gradle.bat'`；PowerShell 脚本务必用 pwsh 直接 `&` 调用，`powershell -File` 会因 UTF-8 中文解析失败。

真机回归顺序：安装 → 重启加载 → **只更新这一个插件**（确认其余插件内容摘要不变）→ 卸载。

## 五、谁该升版

| 变化 | 升什么 |
| --- | --- |
| 本体代码变化 | 只升 `hostVersion`（`app-mobile/build.gradle` 的 `versionName`） |
| 某个插件内容变化 | 只升该插件该 ABI 的版本；其余不动 |
| 新扩展首次出现 | 从 `1.0.0` 开始，不要求迁移 |
| 接口不兼容变化 | 升 `extensionApi` 或对应插件 `api`，并全量重发受影响组件 |
| 无内容变化 | 不重复发布二进制 |

判定依据是插件清单里的 `contentSha256`（逐类摘要 + 非 DEX 文件摘要），与 DEX 布局无关。注意：更新日志 `ChangelogData` 属于界面插件，**只改本体的提交也会让 ui 升一版**，这是设计如此，不是 bug。

## 六、构建与发布环境（不要改）

- Temurin JDK `21.0.13+9`
- `SOURCE_DATE_EPOCH=0`、`PYTHONHASHSEED=0`（消除 `.pyc` 时间戳与集合序列化顺序漂移）
- 打 `jsonpath` wheel 固定 `pip==26.2`、`setuptools==84.1.0`，关闭构建隔离

这些参数一旦漂移，会出现“没改代码但插件版本上涨”的假更新。

## 七、安装被拒时先看这条表

| 提示 | 含义 |
| --- | --- |
| 插件包结构无效 | ZIP 内不只是 `plugin.json`/`plugin.sig`/`payload.kpg`，或含重复条目 |
| 不支持的插件格式 | `schema` 不是 1~2（当前正式格式为 schema 2） |
| 插件不适用于此软件 | `applicationId` 不是 `com.freeplay.mobile` |
| 插件与本体版本不匹配 | 构建 variant（flavor）不符 |
| 插件不是官方发行版本 | 签名证书 SHA-256 与当前发行证书不一致（换过签名会全量报这个） |
| 插件签名无效 | `plugin.sig` 与 `plugin.json` 不匹配，或被手工改过 |
| 插件编号无效 | id 不符合 `[a-z][a-z0-9-]{0,39}` |

## 八、相关文档

- [插件架构与开发](docs/插件开发思路与架构.md) · [API 维护规则](tools/plugin-api/维护说明.txt)
- [开发构建与发布](docs/开发构建与发布.md) · [签名轮换与 assetlinks 同步](docs/开发构建与发布.md)
- [播放器插件增量发布](docs/player-plugin-release.md) · [混淆与构建说明](docs/混淆与构建说明.md)
- [代码与资源来源](docs/代码与资源来源.md) — 第三方组件来源与许可
- [首页 DIY 主题开发](docs/首页DIY主题开发文档.md) · [Node.js 项目管理器](docs/移动端Node项目管理器.md)

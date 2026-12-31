# SOP：上游跟踪、审核与发版

适用范围：从 `ingriddaleusag-dotcom/Koreplay`（上游）把修复与新功能带入 `H:\Koreplay`（本仓「视界」），并完成审核、验证、发版、市场收录。
状态：**已固化，按此执行**。任何偏离必须在 `docs/UPSTREAM-DIVERGENCE.md` 登记原因。

## 0. 五条不可破的规则

1. **引擎层整份覆盖，不在其中手改**（`ui/player/**`、`data/DetailViewModel.kt`、`data/DetailUiState.kt`）。
2. **取上游内容只走 `H:\up-fresh`**（`git sparse-checkout add` + `git checkout HEAD`，或 `git cat-file -p HEAD:<path>`）。**禁止 `raw.githubusercontent.com`**——它返回陈旧 CDN 内容（实测 21 个文件里 18 个体积不符）。
3. **临时降级必须登记**（台账第三节），不登记等于隐瞒。
4. **一次提交一个主题**：`feat(player)` / `fix(detail)` / `docs` / `chore(ci)`，禁止“整批一个 commit”。
5. **不可见改动不发版**：先接线让功能真实生效，再升版本号。

## 1. 流水线（A → E，逐段过闸）

### 0. 批次基线（先钉住，再开工）

上游平均每月上百次提交，**不按提交跟，按批次跟**。每批开工前先钉一个上游 `sha` 作为基线：

- 基线写在 `docs/UPSTREAM-DIVERGENCE.md` 第一行 `upstream_baseline: <sha> <日期>`；
- **批内冻结**：批次进行中上游再推什么都不看，避免边做边漂；
- 批次完成（发版 + 验收 + 市场收录）后，把基线前移到下一批要跟的最新点。

**过滤规则（决定跟不跟）**

| 类别 | 判据（看提交主题 + 涉及目录） | 处置 |
| --- | --- | --- |
| 必跟 | 崩溃、播放失败、数据/进度丢失、安全、授权 | 本批立即跟 |
| 排队跟 | 与路线图重合（reading / VPM / 小窗 / 续播） | 排进对应批次 |
| 缓跟 | 纯 UI 重构（书架、主题、布局） | 进观察名单，等动机 |
| 不跟 | 品牌命名、`.so` 回 git、上游自有站点/域名 | 直接排除，写进台账第四节 |

暂不跟的提交登记到 `docs/upstream-watchlist.md`（一条一行：sha + 主题 + 不跟理由 + 复查条件）。

### A. 拉取与变化面

```powershell
cd H:\up-fresh; git fetch --deepen=200 origin main    # 需要提交历史时才加深
git log --oneline -20                                 # 读提交主题，判断影响面
git diff --stat HEAD~1 HEAD                           # 变化面清单
```

出口条件：能列出「本次上游改了哪些目录、哪些是我们也改过的文件（冲突面）」。

### B. 审核（详见第 2 节）

出口条件：`docs/audit/<上游commit>.md` 已写，结论为「可跟 / 部分跟 / 不跟」并逐条给依据。

### C. 移植

```powershell
cd H:\up-fresh; git sparse-checkout add '/<path>'; git checkout HEAD
Copy-Item 'H:\up-fresh\<path>' 'H:\Koreplay\<path>' -Force
```

出口条件：`git diff --stat` 只包含本批预期文件；本地独有改动没被覆盖（对照台账第二节 56 块）。

### D. 验证（三闸，缺一不可）

```powershell
$py='C:\Users\Administrator\AppData\Local\Programs\Python\Python310\python.exe'
& $py H:\Koreplay\tools\ci\check-consistency.py                       # 必须“一致性检查通过”
Get-ChildItem H:\Koreplay\tools\ci\test-*.py | % { & $py $_.FullName } # 8 个，必须全 0 退出

$env:JAVA_HOME='D:\reverse-tools\jdk-21.0.12.1+1'; $env:ANDROID_HOME='D:\Android\Sdk'; $env:GRADLE_USER_HOME='D:\gradle-home'
& 'D:\gradle-setup\gradle-9.6.0\bin\gradle.bat' -p H:\Koreplay :app-mobile:compileUniversalDebugKotlin `
  -PpythonExe=$py --console=plain *> H:\build-<批号>.log
```

出口条件：三条全绿；`H:\build-<批号>.log` 留档（作为下一批的回归基线）。

#### D'：真机验收的前置——界面是插件，不是 APK

界面代码（`ui/MobileRoot.kt`、`ui/detail/*`、`ui/player/*` 等）跑在 **`ui-<abi>-v<ver>.koreplugin`** 里，装 APK 只换宿主，不会替换已安装的界面插件。2026-12-28 踩过一次：连续两次打 1.0.19 装 APK，设备上一直是 14:24 那份旧 ui 插件，验证结论全错。

装完 APK 必须先确认插件也换了，再谈验收：

```powershell
$adb='D:\Android\Sdk\platform-tools\adb.exe'
& $adb shell su -c "ls -l /data/data/com.freeplay.mobile/no_backup/plugins/ui-arm64-v8a.koreplugin"   # 时间戳必须是本次构建
# 不一致就手动换成构建产物（同签名，可直接覆盖）
& $adb push H:\Koreplay\app-mobile\build\outputs\mobile-plugins\universalRelease\ui\arm64-v8a\ui-arm64-v8a.koreplugin /sdcard/ui-new.koreplugin
& $adb shell su -c "cp /sdcard/ui-new.koreplugin /data/data/com.freeplay.mobile/no_backup/plugins/ui-arm64-v8a.koreplugin && chown u0_a148:u0_a148 /data/data/com.freeplay.mobile/no_backup/plugins/ui-arm64-v8a.koreplugin && chmod 600 /data/data/com.freeplay.mobile/no_backup/plugins/ui-arm64-v8a.koreplugin"
& $adb shell am force-stop com.freeplay.mobile   # 必须重启进程，插件在启动时加载
```

排障技巧：release 包里 `Log.*` 会被保护流程改写/吞掉，**用 `Toast` 做临时探针**（`Toast.makeText(...).show()`）比读 logcat 可靠；探针用完必须删干净再发版。

### E. 发版与市场

1. 升版本（`build.gradle` + `tools/plugin-api/versions.json`；`bump()` 跳过含 4 的版本）→ 重跑 D 的 `check-consistency.py`。
2. 还原构建噪声后再提交：`git checkout -- app-mobile/.../ui/settings/ChangelogData.kt`。
3. 推送：远端名是 **`mine`**（没有 `origin`）：`git push mine HEAD:main`。
4. 浏览器 dispatch `release.yml`（`tag=v1.0.X`，`expected_host_version` 留空；移动视口下用 `pressKey('Tab')` 逐格 + `Enter`）。
5. 验产物：APK 大小 + `sha256` 与 `SHA256SUMS` 一致；`adb install -r`；版本号 / 更新日志 / 首页三处核对。
6. **真机验收**（外观 + 功能 + 不回退）：通过后用浏览器往该 Release **上传 `acceptance.json`**（内容见下）。这是对外分发的开关。
7. 市场：带 `acceptance.json` 才会被收录——cron 会在下一次 tick 自动收，等不到就手动 dispatch `sync-from-main.yml`（**2 小时兜底**，超时手补：补包 → 补 `catalog.json` 条目 → 推市场仓）。
8. 归档：本批提交哈希、build 日志、真机截图、市场 `updatedAt` 写入 `docs/audit/` 对应报告。

**`acceptance.json` 模板**（最小字段，客户端/CI 都只认“存在 + version 匹配”）：

```json
{
  "version": "1.0.18",
  "acceptedAt": "2026-12-28T10:35:00+08:00",
  "device": "OPPO_R11 / lineage_R11 / Android 13",
  "checks": ["安装覆盖升级", "首页起播", "小窗", "跨站续播", "失败自动换源", "插件市场 14 项"],
  "acceptedBy": "@fandouniuniune-prog"
}
```

> 为什么要有这一步：2026-12-28 的 1.0.17 在真机验收前就被市场 cron 自动收录（`market-1.0.17`），
> 用户已能在市场拿到未验收版本。上游的做法是 Release 先出、市场同步只允许人工 dispatch、
> 官网只发布“不带安装链接”的版本元数据。我们保留 cron 自愈，但用 `acceptance.json` 当门禁，
> 效果等价：**验收之后才对外分发**。

## 2. 审核分层（L0→L4，能跑必跑，跑不了要写明原因）

| 层 | 工具 | 回答什么问题 | 何时跑 |
| --- | --- | --- | --- |
| L0 变化面 | `git diff --stat` / `--numstat` | 改了哪些文件、新增哪些依赖与权限 | 每次拉取，必跑 |
| L1 密钥历史 | `gitleaks --all-history` | 历史里是否提交过密钥（只扫 HEAD 会漏） | 每次拉取，必跑 |
| L2 源码语义 | **CodeQL**（`java-kotlin`, `build-mode: none`, `security-extended`） | 敏感数据（通讯录/短信/录音/定位/IMEI）有没有流向网络（source→sink） | 每次拉取，必跑 |
| L2' 模式规则 | Semgrep 自定义规则 | `Runtime.exec` / `System.load` / `addJavascriptInterface` / 无障碍 / 麦克风 / 短信通讯录 / OkHttp 日志劫持 | 每次拉取，必跑（秒级） |
| L3 APK | MobSF（静态） | 导出组件、明文流量、硬编码密钥、证书链、三方 SDK | 每次发版后，扫 Release APK |
| L4 动态 | Camille（Frida，需 root 设备）/ AppShark | 运行时真的读了什么、隐私政策同意前读没读 | 每批一次抽检；上游新增权限/SDK 时必跑 |

**域名与 IP 复核**（人工，不可省）：把本轮新增/改动的全部 URL 聚合，只允许「自有仓库 / 自有 pages / 网盘官方 API / OpenAI / DeepSeek / Trakt」。出现未知域或 `https://user@host` 形式，一律判“不跟”。

## 3. 审核报告模板（`docs/audit/<上游commit前7位>-<日期>.md`）

```markdown
# 审核报告 <上游commit前7位> <日期>
## 变化面
- 文件数 / 新增 / 删除 / 冲突面（我们也改过的文件）
## 结论
可跟 / 部分跟 / 不跟（逐条列“不跟”的项与理由）
## L1 密钥
- 0 条 / N 条（列 文件:行，说明是否测试代码）
## L2 CodeQL
- security-extended 告警数、按严重度分组、是否含 source→sink 链路
## L2' Semgrep
- 各规则命中数（exec / load / jsInterface / 无障碍 / 麦克风 / 短信通讯录 / OkHttp 日志）
## L3 MobSF（如已发版）
- 导出组件数、明文流量、硬编码密钥、证书有效期
## 域名/IP
- 新增域名清单 + 判定（允许 / 不允许）
## 权限与依赖
- manifest 权限 diff；依赖 diff（新增 jar/aar 及用途）
## 落地动作
- 跟进了哪些文件、做了哪些临时降级（与台账同步）
```

## 4. 门禁与断言（机器判定，不靠记性）

- `tools/ci/check-consistency.py`：版本三处一致、Trakt 回调域名、市场 base url、`applicationId` 未变、固定 guard、原生库归档、pyramid 版本。
- 8 个 `tools/ci/test-*.py`：插件 API 契约、资源 id、新组件补条目等。
- 编译闸：`:app-mobile:compileUniversalDebugKotlin` 必须 SUCCESS。
- 插件 ABI 闸：非“插件边界”改动时，`ui` 双 ABI 版本不得变化。

## 5. 血泪清单（已踩过的坑，别再踩）

0. **发版别再用浏览器点弹窗**：本机已装 GitHub CLI（`C:\Users\Administrator\Tools\gh\bin\gh.exe`，已写入用户 PATH）。首次登录要过 GitHub 的 sudo 验证（passkey / 验证器 App / 邮箱验证码），之后直接
   `gh workflow run release.yml -f expected_host_version=1.0.18 -f bootstrap_baseline=false -R fandouniuniune-prog/Shijie`
   再 `gh run list --workflow release.yml -L 3`、`gh run watch <id>` 看结果；日志 `gh run view <id> --log`。内置浏览器只剩“看页面”的用处（且当前视口常为 0x0，坐标点击不可用）。
1. 用 `origin` 推送会 fatal —— 远端叫 **`mine`**。
2. 用 `raw.githubusercontent.com` 取上游会拿到旧内容 —— 只用 `H:\up-fresh`。
3. 整份覆盖会冲掉手工补丁（VPM 占位、`DetailUiState` 字段）—— 覆盖后必须立刻编译，报错即补丁丢了。
4. `ChangelogData.kt` 每次本地编译会被重写 —— 提交前 `git checkout --`。
5. `am start -n com.freeplay.mobile/.ui.MainActivity` 会失败 —— 用 `adb shell monkey -p com.freeplay.mobile -c android.intent.category.LAUNCHER 1`。
6. 移动视口下 GitHub dispatch 弹窗控件常不可见 —— `pressKey('Tab')` 逐格 + `Enter`。
7. Release 资产是扁平名（`ui-<abi>-<ver>.koreplugin`），不是仓库目录形式。
8. `bootstrap_baseline` 是**手填 `true`**，不是勾选框（勾选状态读不出来）。
9. 改发布链的 dependabot PR（gradle-actions / upload-artifact）**必须有真发版才算验证**，不能盲合后挂账。
10. 市场 cron 很稀疏（不是每小时），等不到就按 2 小时兜底手补。
11. **发版 ≠ 验收 ≠ 对外分发**：1.0.17 曾在验收前被市场 cron 自动收录（market-1.0.17）。现在由 `acceptance.json` 门禁拦住，别再绕过它直接手补 catalog。
12. **装 APK 不等于换了界面**：界面在 `ui-*.koreplugin` 里，插件版本没变设备就继续跑旧界面（1.0.19 连错两轮）。验收前先核插件时间戳，见 D'。
13. **小窗有了不代表能点**：`PlayerSurface` 是 AndroidView，触摸不冒泡到 Compose 卡片，点小窗会穿透打到下层卡片上。小窗画面的手势层不能删（`MiniPlayerHost` 的 `detectTapGestures`）。
14. **版本号不是你想要多少就是多少**：发布计划 = 已发布基线的 `hostVersion`/插件版本各 +1（`bump()`，跳过含 4 的数字），仓库里的 `versionName` 与 `tools/plugin-api/versions.json` 必须**等于这个结果**。1.0.18 当年没真发布出去（最新 Release 仍是 1.0.17），仓库却抬到了 1.0.19，Run 27 因此在 publish 前被 `expected_host_version` 挡下：计划产出 1.0.18、输入要求 1.0.19。判断下一个版本号的唯一可靠办法：看 GitHub Releases 里最新一个产品 Release 的 tag，再 +1。

## 6. 回滚与降级

- 单批回滚：按提交粒度 `git revert <sha>`（这就是“一次提交一个主题”的价值）。
- 功能级降级：用设置项/`PlaybackPrefs` 关闭，不删代码；并在台账“临时降级”表登记接回版本。
- 发版失败：不覆盖已有 tag，改用新版本号重发；`expected_host_version` 用于防错版本发布。

## 7. 关联文档

- `docs/UPSTREAM-DIVERGENCE.md`：本地差异与临时降级台账
- `docs/播放模块化方案.md`：`:player` 模块化四步走
- `docs/市场目录格式.md`、`docs/插件包与版本清单.md`、`docs/source-protocol/源协议现状与缺口.md`
- `.github/workflows/upstream-audit.yml`：L2/L2'/L1 的自动化载体

## 8. 本机（Windows 工作站）构建环境三条硬规矩

本节记录 2026-12-28 实测踩到的坑，避免下次重跑一遍才发现：

1. **必须传 Python 解释器**：走 `:app-mobile:*` 任何带 `pyramid` 的任务，都要
   `-PpythonExe='C:\Users\Administrator\AppData\Local\Programs\Python\Python310\python.exe'`，
   否则 Chaquopy 报 `[python3] is not a valid Python 3.10 command`（本机 PATH 上没有 `python3` 这个名字）。
2. **Gradle 9.6.0 分发从镜像取**：`services.gradle.org` 在本机会卡在 0 字节。
   用腾讯镜像 `https://mirrors.cloud.tencent.com/gradle/gradle-9.6.0-bin.zip`，
   解包进 `~/.gradle/wrapper/dists/gradle-9.6.0-bin/<hash>/gradle-9.6.0/`，直接调 `gradle.bat`，
   不要指望 wrapper 自己装（它会不断重下、写坏 `.part`）。
3. **`~/.gradle` 被句柄锁住时换 Gradle Home**：出现
   `Unable to delete directory ...\caches\9.6.0\groovy-dsl\...` 时，用
   `-g H:\gradle-home`，并把 `caches\modules-2`、`caches\transforms`、`caches\jdks`、`wrapper`
   用 `mklink /J` 软链回原目录复用缓存——不要清空用户级缓存，也不要改项目配置。

例行验证命令（Kotlin 编译 + 插件兼容单测，约 8 分钟）：

```powershell
& "$env:USERPROFILE\.gradle\wrapper\dists\gradle-9.6.0-bin\*\gradle-9.6.0\bin\gradle.bat" `
  -g H:\gradle-home -PpythonExe='C:\Users\Administrator\AppData\Local\Programs\Python\Python310\python.exe' `
  :app-mobile:testUniversalDebugUnitTest --tests "*PluginCompatibilityTest*" --console=plain
```

## 9. 换 UI 代码的预检（3b 教训，2026-12-28）

发布门禁 `check_installed_ui` 会比较「已发布 ui 包记录的宿主导入表」和「新本体的导出表」。
整批替换 UI 代码（比如这次把 `reading/ui/**` 换成上游版本）会让一批只在老 UI 用到的
material 图标类不再被任何代码引用，R8 整包裁剪把它们删掉，门禁立刻报 `Missing required binary interface`。

固定动作，dispatch 之前做完：

1. 本地 `:app-mobile:assembleUniversalRelease`（见第 8 节三条硬规矩）。
2. 用 `tools/ci/verify-protection.py` 读出本地包的 `pluginSystem.exports`，与
   `H:/dl/r1018/ui-arm64-v8a-v1.0.18.koreplugin` 这类**已发布**包的
   `compatibility.imports.host` 做 `missing_symbols` 比对，必须为空。
3. 缺的图标类往 `app-mobile/.../plugins/ReleasedUiIconBridge.kt` 的
   `releasedUiIconBridge()` 里补一行——只做可达性锚点，**不要**用 proguard `-keep`
   （`-keep` 会把类形状固定成 `public final` `0x11`，老包记的是 `public abstract` `0x401`，形状对不上照样不合格）。

顺带一条：这一步比等 CI 跑 8 分钟再失败要快，而且能直接拿到完整缺口清单（CI 日志会截断长行）。

## 10. 扩展插件与第三方源的两条硬规矩（1.0.19 教训，2026-12-28）

### 10.1 扩展插件「内容变了就必须抬插件版本」

`extensions.novel` / `extensions.comic` 在 3b 里内容整批换过（160 665 B → 249 486 B），
但 `tools/plugin-api/versions.json` 里版本号仍是 `1.0.1`。后果：已装 1.0.18 的设备升级到 1.0.19 时，
安装器按版本号判断「不必替换」，旧插件继续留着，而它 import 的 ui 符号已被 3b 换掉：

```
E CapabilityBootstrap: Rejected installed extension novel
E CapabilityBootstrap: java.lang.IllegalArgumentException: 插件需要的本体接口不可用，请更新此插件或本体
    at PluginCompatibility.checkSymbols
```

规矩：

1. 任何扩展插件只要产物变了，`versions.json` 里对应插件版本 **必须 +1**（即便只是内部重构）。
2. 发布前跑一遍设备侧确认：`CapabilityBootstrap` 日志里不应出现 `Rejected installed extension <id>`；
   插件列表里 `<id>` 的版本号应是本次抬上去的版本。
3. 版本号不动而内容动的提交，视为发布缺陷，不进 release。

### 10.2 门禁必须同时校验扩展包的 imports

`mobile-release.py: check_installed_ui` 只比对「已发布 ui 包 imports ↔ 新本体 exports」，
扩展插件（novel / comic / audio …）没进这条链路，所以 10.1 的断裂发布前看不出来。

固定动作：对本次构建产出的**每个**扩展 koreplugin 调 `verify_plugin_package`，
用新本体 `pluginSystem.exports` 做 `missing_symbols`，非空即 fail；诊断与第 9 节同口径
（缺什么补可达性锚点，不用 `-keep`）。

### 10.3 第三方源的三个一票否决项

审核第三方「接口/源」时，出现下列任一形态直接判 **不跟**（不进默认配置、不进市场目录、不写向导推荐位）：

1. **远端可执行 bundle**：源只是引导壳，`require`/`eval` 一个远端的 JS/py 包。
2. **完整性靠同通道下发的校验值**：url 与 md5 由同一个配置响应给出（尤其配置是明文 HTTP），
   等于没有签名，替换即可通过。
3. **可执行代码伪装成资源**：JS bundle 托管成 `.jpg/.png/.txt` 之类。

参考判例：`docs/audit/catpaw-20261228.md`（猫源：引导壳 + 明文 HTTP 配置 + md5 同通道 + 6.8 MB 兜底 bundle 伪装 jpg）。

## 11. 版本号是操作员声明，不是推导结果（1.0.20 教训，2026-12-28）

1.0.19 的教训不是「忘了一次抬版本」，而是**流水线没有抬版本的入口**：内容没变时
`calculate_plan` 不会 bump，想重发一个包就只能改代码凑指纹，这是错的。

现在的口径（`mobile-release.py: declared_versions`）：

1. `tools/plugin-api/versions.json` 是**声明**。某项声明的版本高于已发布版本时，
   即使内容一个字节没变，也按声明重发（`changedPlugins` 强制包含该项、`requiresRebuild=true`）；
   本体 `hostVersion` 同理（`hostChanged=true`，APK 会重出）。
2. 声明的版本低于已发布版本时**忽略该声明**：仓库里的种子值本来就会落后于线上
   （已发布版本以 Release 资产里的 ersions.json 为准），既不重发也不降级。
   2026-12-28 Run 31 就是因为把落后的 python 1.0.1 当笔误直接 fail，白跑 11 分钟。
3. 因此修「同版本不同内容」的固定三步：抬 `versions.json` → 该版本就是本次发布版本 →
   真机确认插件版本号变成新号、`CapabilityBootstrap` 无 `Rejected`。
4. `publish()` 侧新增两条硬门禁：
   - 本次构建的每个包必须能被**新本体**加载（`check_plugin_compatibility`，扩展不再豁免）；
   - 已发布组件若内容变了而版本号没抬，直接 fail（提示去抬 `versions.json`）；
   - 已发布的旧包若在新本体上加载不了，就不允许复用，强制重建。

## 12. gh CLI 是发版主通道（2026-12-29 起，替代手点弹窗）

浏览器点 popup 的坐标在移动视口下全是负值，元素索引每次刷新都变，一轮调试能耗掉半小时。
现在 `gh` 已装并登录（`C:\Users\Administrator\Tools\gh\bin\gh.exe`，2.108.0，scope `repo workflow read:org`），
发版/市场一律走 CLI。

**本机三条硬前提**

1. 本机直连 `github.com:443` 会被 reset/timeout，`gh` 与 `curl` 都必须显式走本地代理：
   `$env:HTTPS_PROXY="http://127.0.0.1:7890"`（WinHTTP 是 no proxy，系统代理只对浏览器生效）。
2. `curl` 下载 Release 资产要 `--ssl-no-revoke`；`release-assets.githubusercontent.com` 断连时用
   `https://gh-proxy.com/` 前缀 + `-C -` 断点续传，最后必须与 `SHA256SUMS` 逐项比对。
3. 登录用设备码流（client_id `178c6fc778ccc68e1d6a`），`sudo` 那一步必须本人点
   （passkey 在这台机器上报 partial support，用验证器 App 或邮件码）。token 落 `keyring`，
   不要再把 token 写进脚本或仓库。

**发版四条命令**

```powershell
$env:HTTPS_PROXY="http://127.0.0.1:7890"
$gh="C:\Users\Administrator\Tools\gh\bin\gh.exe"
& $gh workflow run release.yml --repo fandouniuniune-prog/Shijie -f expected_host_version=1.0.X
& $gh run list --repo fandouniuniune-prog/Shijie --workflow release.yml --limit 3
& $gh run watch <run-id> --repo fandouniuniune-prog/Shijie --exit-status
& $gh workflow run 466761238 --repo fandouniuniune-prog/Shijie-market   # 市场同步，不必等 cron
```

**验收门禁的两个坑（1.0.20 踩过）**

1. 市场只认文件名**恰好** `acceptance.json`。`gh release upload <file>#acceptance.json` 这种改名写法
   不生效，资产会叫 `acceptance-1.0.20.json` 而被门禁忽略；正确做法是把模板文件复制成字面量
   `acceptance.json` 再上传，上传后 `gh release view --json assets` 核对名字。
2. 验收判据要覆盖**升级路径**：只装 APK、不手工推插件，看
   `CapabilityBootstrap: cache hits 0, rebuilt N` 与 `Loaded [...]` 是否含扩展、有无
   `Rejected installed extension`。手工推包通过不算通过——1.0.19 正是这么漏掉的。

**dependabot 分档（长期）**：`pyramid/` 的 patch 级（requirements-lock 单行）核对 CI 绿即可合并；
改 `gradle/actions`、`upload-artifact`、`setup-android`、`setup-python` 这类**发布链自身**的，
必须攒到下一次真发版跑绿才算验过，不单独合。

## 13. `plugins/` 目录是活的，不要当缓存清（2026-12-29 实测）

1. `capabilities/plugin-v2/cache` **不是**插件包的独立副本：它由 `no_backup/plugins/*.koreplugin`
   现算出来，包删了缓存也跟着废。清掉 `plugins/` 后重启，`CapabilityBootstrap` 只剩 `core`，
   界面退化成「文件管理 / 插件管理」空壳，底栏消失（issue #18）。
2. APK 只带 `assets/koreplay/core.kpg`，**没有随包发布任何 `.koreplugin`**，所以不存在
   「删了让本体从 APK 自愈」这条路。
3. 恢复流程（已跑通）：按市场 `catalog.json` 的 `arm64-v8a` 条目下载 13 个包 → 校验 `sha256`
   → `adb push` 到 `/data/local/tmp/pl` → `su -c cp` 到 `plugins/` → `chown u0_a148:u0_a148`
   / `chmod 600` → `am force-stop` + 重启 → 看 `Loaded [...]` 是否回到 14 项。
   脚本：`H:\tmp-gh\getplugins.py`（按目录取 URL，自动走 gh-proxy 与断点续传）。
4. 想「清干净点」只允许删 `*.token` 与被替换掉的同名旧包；不要 `rm -rf plugins/*`。

## 14. 导航/布局类批次的真机验收清单（2026-12-29，1.0.21 定稿）

导航壳（`MobileRoot` + `CustomNavigation` + `NavigationConfig`）改动的验收，编译绿只是入场券。
固定跑这 8 步，每步留一张截图，缺一张不算过：

1. **冷启动首屏**：底栏在你的默认形态下渲染，选中态胶囊/标记不歪、不压字。
2. **扩展 Tab 在位**：小说/漫画 是否仍在底栏（这是最容易在重组中丢的项）。
3. **导航设置页**：设置 → 个性化 → 底部导航栏，六个「快速套用」预设的预览卡全部渲染。
4. **逐预设切换**：液态玻璃 / 经典磨砂 / 简洁通栏 / 紧凑悬浮 各切一次，每次都回主界面看一眼实际栏，不能只看预览卡。
5. **五个面板全开一遍**：导航项目、外形与尺寸、图标与选中、材质与玻璃、配色。重点看「材质与玻璃」的浅/深两套玻璃能否分别进编辑。
6. **位置切换**：`导航位置` 三项都试，**竖屏 + 横屏各一遍**（本轮 `NavPosition.SIDE -> true` 让竖屏也进侧栏分支；issue #24 曾按截图判成「竖屏内容右侧裁切」，1.0.22 逐像素测量推翻：右留白 48 px≈18 dp，属误判，见 §15）。
7. **贴边与非贴边**：`贴底通栏`（DOCKED，取消阴影、只画朝内容一侧描边）与 `悬浮胶囊`（非贴边，8dp `railEdgeGap` + 阴影）各看一眼。
8. **浅底与深底**：浅色页面（设置页白底）与彩色海报页各看一次液态玻璃，确认无白底整块、无颗粒脏边。

**两条纪律（本轮新增）**

1. **声明版本抬了就必须推对应插件包**。1.0.21 把 `versions.json` 的 `hostVersion` 与 `plugins.ui`
   都抬到 1.0.21，设备上却还是 1.0.20 的 ui 包 —— 只装 APK 会让「声明 > 已装」处于不一致状态。
   跟版本声明的插件包要和 APK 一起推（本轮推了 ui 1.0.21 与 python 1.0.3），
   推完照旧 `force-stop` → 冷启动 → 看 `cache hits 0, rebuilt 14` 与 `Loaded [...]` 14 项。
2. **上游改「常量/枚举语义」的提交，验收必须覆盖被语义波及的所有模式**。`NavPosition.SIDE -> true`
   这种一行改动把竖屏拉进横屏布局分支，编译器不会报警，只有真机切位置才看得见。

**上游批次的判定口径（本轮范例）**：`a0ede2e` 只动上游自己的 `release.yml`（验证包加密取回），
属其发布基础设施 → 不跟；`39f7256` 的 9 个 Kotlin 文件里 8 个与本仓基线 blob 逐字节相同
→ 整份覆盖，只有 `MobileRoot.kt` 手工 splice。判定成本很低：先 `git hash-object` 比 blob，
再决定「整份取」还是「splice」。


## 15. 导航项注册的响应性（1.0.22 批）

**症状口径**：扩展 Tab（推荐/小说/漫画/计算器/网页）会在某些时机从底栏整体消失，冷启动才恢复。

**根因（两条，都属「状态不是快照」）**

1. `Tab.all`（`ui/MobileRoot.kt` 伴生对象）用 `by lazy` 缓存了 `builtins + registry.navTabs`。
   插件是运行期注册的，首帧组合很可能早于注册完成；一旦先被读，缓存里就没有扩展项，
   且 `ExtensionRegistry.tabs` 是普通 `ArrayList`，没有任何可观察信号，永远不会重组。
2. 扩展 Tab 的可见性来自 `NavTab.visible` 这类普通 lambda（如 `{ RecommendStore.enabled }`、
   `{ TraktAuth.isConnected || ... }`）。开关/授权变了不触发重组，底栏要等下一次其它原因的重组才更新，
   表现为「改了设置得重启」。

**修法（最小面，不引入新状态层）**

- `ExtensionRegistry` 加 `navTabsVersion`（`mutableStateOf(Int)`），`navTab()` 与
  `notifyNavTabsChanged()` 都自增。
- `Tab.all` 从 `by lazy` 改成每次现算的 getter，并在 getter 里读一次 `navTabsVersion` 订阅注册变化。
- 可见性会变的两个入口调 `notifyNavTabsChanged()`：`RecommendStore.enabled` 的 setter、
  `TraktAuth.init()` 里订阅自身 `state` 后转发。

**验收判据（可复现，不靠感觉）**

1. 冷启动 → 底栏扩展项在位（`Loaded [...]` 14 项、`cache hits 0, rebuilt 14`）。
2. 设置 → 个性化 → 追剧推荐：关掉 → 返回，**当帧**「推荐」消失、「网页」从「更多」升到主栏；
   再开 → 当帧回到第二位。全程不重启。
3. 关掉后等 3 s 再 `am force-stop` 硬重启：仍保持关闭（区分「状态没通知」与「写入没落盘」）。
4. 顺手记：Hawk 写 `apply()` 有落盘延迟，**关掉后 1 s 内杀进程有权丢写**，验收一律等 3 s。

**同类隐患（本版未动，记在案）**：`ZhuijuFollowStore.all()` 仍是普通集合，
追更数量从 0 变 1 不会即时把「周历」Tab 顶出来 —— 要修就照上面第三条同样挂 `notifyNavTabsChanged()`。

---

## 附：B1–B6 全批执行记录（2026-12-29，39f7256 → 2102ad2）

上游 14 提交 / 78 文件 / +5880−1507，拆成六批独立分支、逐批编译+真机验收+发版+市场收录：

| 批次 | 版本 | 分支 | 内容 | 市场标签 |
| --- | --- | --- | --- | --- |
| B1 | 1.0.23 | — | 音乐页外挂字幕 | market-1.0.23（缺，见下） |
| B2 | 1.0.25 | feat/batch-shortdrama | 短剧归类正则 + category 中文键 | market-1.0.25 |
| B3 | 1.0.26 | feat/batch-source-health | 站源健康 + 聚合搜索 | market-1.0.26 |
| B4 | 1.0.27 | feat/batch-reading | 阅读/漫画/听书全类型站源 + headers 透传 | market-1.0.27 |
| B5 | 1.0.28 | feat/batch-audio | ext/audio 听书扩展（14 文件） | market-1.0.28 |
| B6 | 1.0.28 | feat/batch-audio | 短剧协议文档 + reading README + androidTest | market-1.0.28 |

### 三次踩坑与固化

1. **版本号含数字 4**：`bump()` 规定版本号任何位置不得含 4，1.0.23 之后是 1.0.25。当时误发 1.0.24，CI 在发布前拦住（`Host version must remain 1.0.24, but the release plan produced 1.0.25`）。
   → 固化：发版前先跑一次 `bump()` 心算，或直接读脚本；分支内 host/ui 版本号必须与 dispatch 的 `expected_host_version` 一致。
2. **合并 B3/B4/B5 到 main 时 `app-mobile/build.gradle` 与 `versions.json` 必然冲突**：两边都改了版本号。
   → 固化：冲突一律 `git checkout --theirs`（取分支侧，即更高版本），合并后必须用 python 校验 `hostVersion / plugins.ui / extensions.*` 四张表都对，尤其不能把 java/node/quickjs/media3/ijk 与 extensions 的版本一起改掉（曾因全局替换把 7 个组件写成 1.0.27）。
3. **新引入扩展在发布链上 KeyError**：`mobile-release.py` 的 `declared_versions()` 只 catch 了「声明版本取不到」，没 catch「已发布版本取不到」，首次引入 `audio` 时 `component_versions(current,'audio')` 抛 `KeyError: 'audio'`，整个 release 在 verify 之后失败。
   → 已修：已发布版本缺失时按 `0.0.0` 处理（新扩展声明即生效）。以后再新增扩展不必改脚本。

### 真机验收口径（本批新增）

- **插件只在自身代码变化时才换**：本体升版不要求重发 ui 或扩展包。发布规划按内容指纹判断，指纹没变就复用已发布资产；「旧 ui 能否装进新本体」由 `mobile-release.py::check_installed_ui` 出包前实测（hostApi 范围 + 符号面 + guard 摘要），不靠版本号硬对齐。只有这两条同时成立才必须换插件：①该组件自己的代码/导出面变了；②`hostApi` 或 `extensionApi` 抬了。
- 历史上「本体 APK + ui + 扩展三件同批装」是一条治症状的做法：当时每版都手工把 `plugins.ui` 抬到与本体同号，`declared_versions()` 一旦看到「声明版本 > 已发布版本」就强制重发，包内清单又写着 `builtWithHostVersion`，于是所有插件都成了本体的影子。1.0.30 起改回来了：`plugins.ui` / `extensions.*` 是插件自己的语义版本，`check-consistency.py` 只断言「ui 不得高于本体」「接口契约版本不得落后于 hostApi」，`publish-market.py` 只在「同版本却又发了 ui 包」时告警。
- 仍然成立的一条：报「X 与 Y 插件接口不兼容，请更新受影响的插件」时，是 `PluginCompatibility.checkPair()` 拿 consumer 声明的符号去比 provider 的 exports 形状，说明确实有一方导出的接口被别人用着。真因要么是 consumer 不该依赖那个 provider（应走 host 稳定契约），要么是 provider 该保接口；**别再用"整批重装"盖过去**，先看「设置 → 插件管理」的错误行定位到具体一对包。
- 冷启判定：`logcat -s CapabilityBootstrap:*` 看 `Validated N plugins` 与 `Loaded [...]` 两项，N 应等于「内置插件数 + 扩展插件数」，缺一即为不兼容或被拒。
- 手推插件到 `no_backup/plugins/` 后必须 `chown` 到应用 uid（`u0_a148`）且 `chmod 600`，否则校验读不到包。

### 市场收录缺口

- `market-1.0.23` 未生成：当时 v1.0.23 的 Release 还没挂 `acceptance.json`，门禁按设计跳过；后续 1.0.25 起的 catalog 已覆盖该版本内容，因此不回填（回填会把 catalog 写回旧版本）。

---

## 附二：B7（1.0.29）执行记录

| 批次 | 版本 | 分支 | 内容 | 上游对照 |
| --- | --- | --- | --- | --- |
| B7 | 1.0.29 | `feat/batch-audio-compat` | 听书插件自解析章节 flag，兼容旧版界面独立升级 | `9245fc1`（2 文件 / +18−1） |

### 改动面

- `ext/audio/data/AudioRepository.kt`：`track()` 不再调用宿主 `DrpyReadingSite.chapterFlag`，改为本插件内 `internal fun chapterFlag(id) = id.substringBefore("|||", "")`；注释写明「旧版 UI 未导出 chapterFlag」的兼容动因。
- 新增 `ext/audio/.../AudioChapterFlagTest.kt`：四种形态（带线路+多段、空线路、纯 URL、空串）与宿主实现逐字对齐。
- `tools/plugin-api/versions.json`：`hostVersion` 与 `plugins.ui` → 1.0.29，`extensions.audio` → 1.0.2；其余组件版本一字未动（合并后按老规矩逐表校验）。
- `app-mobile/build.gradle`：`versionName '1.0.29'`。

### 为什么单独成批

这条是上游在 15:16 才补的兼容修复，正好命中我们 1.0.28 真机遇到的「audio 与 ui 插件接口不兼容」场景：当时靠同批换包解决，根因是 audio 依赖了宿主才有的符号。少这一行，未来任何时候单独升级 audio 都会再炸一次。改动只有 1 个函数 + 1 个测试，风险可控，先发。

### 凭据固化（本轮新增，写进纪律）

- 本机 SSH key 对主仓**只有读权限**：`git ls-remote` 能过，`git push` 报 `Please make sure you have the correct access rights and the repository exists`。不要再把这条误判成网络或代理问题。
- 固化做法：`gh auth setup-git` 后把远端改成 HTTPS（`https://github.com/fandouniuniune-prog/Shijie.git`），凭据走 gh 的 helper；仓库本地 `git config http.proxy http://127.0.0.1:7890`。**不要在远端 URL 里塞 token**。
- 首次推送偶发 `schannel: failed to receive handshake`，同命令重试即过，属于代理抖动，不是权限问题。

### 发版与市场

- Release `v1.0.29`：run `52474113672` 成功（prepare + Build incremental universal release 全绿）；7 项资产（APK + ui 2 ABI + audio 2 ABI + 三份清单）SHA256 逐项比对 ALL_OK。
- 市场：`sync-from-main.yml` run `52477170520`（22 s）成功，标签 `market-1.0.29` 已生成；catalog 15 个组件，`host 1.0.29 / ui 1.0.29 / audio 1.0.2`。
- 真机：安装 1.0.29 → `Validated 14 plugins` / `Loaded [... audio ...]` / `rebuilt 15`；插件管理显示「本体 v1.0.29、界面 v1.0.29、听书 v1.0.2」；听书起播 `00:12 / 07:34、2/1181` 播放态正常。

---

## 附三：B8-A（1.0.30）发布链治理记录

| 项 | 值 |
| --- | --- |
| 版本 | 1.0.30（只抬 hostVersion；ui 仍 1.0.29、audio 仍 1.0.2） |
| 分支 | `feat/host-only-release`（d03a9533 + f156508a） |
| 发布 | run 52479260333 success（首个 52478861182 被一致性检查拦下后取消） |
| 市场 | run 52483535924 success，tag market-1.0.30，catalog host 1.0.30 / ui 1.0.30 / audio 1.0.2 |
| 复用 | release.json：`changedPlugins=2`（仅 ui 两 ABI）、`reusedPlugins=26` |
| 真机 | 只装 APK：Validated 14 / Loaded 15 / rebuilt 15；本体 v1.0.30 配界面 v1.0.29、听书 v1.0.2 全绿 |

### 三条治理改动

1. `check-consistency.py`：删掉「ui 必须与本体同号」，改为「ui 不得高于本体」+「ui 接口契约不得落后 hostApi」。原规则是「三件同批装」的来源。
2. `mobile-release.py`：新增 `check_version_only_republish()`——抬了版本号但内容指纹没变的组件会让 plan 直接失败，确需重发（修「同版本不同内容」事故）时设 `ALLOW_VERSION_ONLY_REPUBLISH=1` 并在提交信息写明原因。配套 3 个单测。
3. `publish-market.py`：只在「同版本却又发了包」时告警，不再逼 ui 随本体每版抬号。

### 仍然存在的耦合（B8-B 待做）

- `changedPlugins=2` 说明 ui 每次仍被重发，原因是**更新日志 `ChangelogData.kt` 由 `tools/gen-changelog.ps1` 临时生成、编译进 ui 包**，任何带提交的发布都会改它。把 `ChangelogData` 与 `reading/data/**` 协议层一并拨到 `host`（`classCapability()` 白名单）后，ui 才会真正不随本体动，扩展也不再 import ui。

---

## 附四：B8-B（1.0.31）包边界治理记录

| 项 | 值 |
| --- | --- |
| 版本 | host 1.0.31 / ui 1.0.31 / audio 1.0.3 / comic 1.0.29 / novel 1.0.28 |
| 分支 | `feat/batch-host-reading`（e8d7e00d） |
| 发布 | run 52486219699 success；市场 run 52490391827 success |
| 复用 | changed 8 包（audio/comic/novel/ui 各 2 ABI），reused 20 包（zhuiju 等全部不动） |
| 真机 | 冷启 Loaded 15 / rebuilt 15，零 Rejected；插件管理「本体 v1.0.31 · 界面 v1.0.31 · 14 项运行中」；听书 01 集 00:16/09:52 正常 |

### 本批改了什么

1. `classCapability()` 增加上游 `9245fc1` 的阅读归属规则：`reading.data.ReadingSource`、`data.EpisodeReading`、`data.ReadingPosition`、`data.ReadingResponse` → `host`，并写 4 条断言进 `testIndependentPluginBoundary`。
2. `check-consistency.py` 删掉「ui 不得高于本体」。依据是上游实证（APK 1.0.22 配 ui 1.0.25）：ui 与本体各算一套号，ui 只受 `api` 不得落后 `hostApi` 约束。
3. 未跟 `R$font→ui / 其他 R$→host`（本仓扩展无 R 类 import），未跟 `acceptsSignedGuardChanges`（签名轮换，既定不跟）。

### 判据（往后照此办）

- 组件重发只看内容指纹，不看版本号人情：`release.json` 的 `changedPlugins` 就是清单。
- 想「只发 ui」时直接抬 `plugins.ui`，不用动 `hostVersion`；想「只发本体」时抬 `hostVersion`，ui 原样复用。
- 搬类跨 ui/host 边界属于破坏性变更：必须同批重发所有 import 它的组件，否则老包会在启动时报「接口不兼容」。本批就是这样做的（audio/comic/novel 三个一起发）。

## 附五：B8-C（1.0.32）R 资源归属 + 发布链转义

| 项 | 值 |
| --- | --- |
| 版本 | host 1.0.32 / ui 1.0.32 / audio 1.0.3 / comic 1.0.29 / novel 1.0.28 / zhuiju 1.0.27 |
| 分支 | `feat/batch-r-resource`（1923d621），发布链修复 b25f3d0e |
| 发布 | 首轮 run 52495728363 失败；修复后 run 52498910857 success |
| 复用 | changed 2 包（仅 ui 两 ABI），reused 26 包（扩展全部不动，判定 `unchanged-inputs-compatible-published-package`） |
| 真机 | 冷启 Loaded 15 / rebuilt 15，零 Rejected；插件管理「本体 v1.0.32 · 界面 v1.0.32 · 14 项运行中」；zhuiju 推荐页字体渲染正常 |

### 本批改了什么

1. `classCapability()` 在扩展规则之后插入上游两条 R 规则：`R$font` → `ui`，`R` 与其余 `R$*` → `host`，并写 2 条断言（`R$style`→host、`R$font`→ui）。
2. 发布链补转义：`app-mobile/build.gradle` 的 `syncChangelog` 与 `tools/gen-changelog.ps1` 都加 `.Replace('$','\$')`。

### 附四 §3 的更正

`R$font→ui / 其他 R$→host` 这两条**应当跟**。附四写「本仓扩展无 R 类 import」是错的：`ext/zhuiju/recommend/ui/RecommendDesign.kt` 确实 `import ...mobile.R` 且只用 `R.font.style2_inter_400/500/600/700/800`，与上游同文件同名同用法。归属后 `R$font` 仍在 ui，zhuiju 旧包复用即可解析，无需重发 —— 这也是本批 `changedPlugins` 只有 ui 的原因。

### 判据（往后照此办）

- **提交信息是发布输入**：`syncChangelog` 把 git 提交标题拼进 Kotlin 字符串，`$`、`"`、`\` 都必须转义。任何新提交信息里出现 `$`（如 `R$font`）都会在编译期炸成 `Unresolved reference`，且报错位置指向生成文件、看上去像业务代码问题。发布前若失败在 `ChangelogData.kt`，先怀疑生成器转义，不要怀疑业务代码。
- 提交信息里写类名时优先用 `R.font` 形式，或确认生成器已转义，再把 `R$xxx` 写进标题。
- 包边界批次只发受影响包：本轮只动 `classCapability()`，实测只有 ui 需要重发，26 项扩展全部"输入未变 + 契约兼容"复用 —— 说明扩展确实不消费 `R$*`（除 zhuiju 的 `R$font`，而它留在 ui）。

## 附六：B9（1.0.33）播放返回 novel/pics 自动进阅读器

| 项 | 值 |
| --- | --- |
| 版本 | host 1.0.33 / ui 1.0.33 / audio 1.0.3 / comic 1.0.30 / novel 1.0.29 / zhuiju 1.0.27 |
| 上游 | `2ccb93e`（EpisodeReading 接入） |
| 分支 | `feat/batch-episode-reading`（2e105be9）→ main b3a0cd0e |
| 发布 | run 52510230721 success；changed 6 包（ui/comic/novel 各两 ABI），reused 20 包 |
| 真机 | 冷启 `Validated 14 plugins in 1605 ms`、`Loaded [15 组件] in 4357 ms`，零 Rejected；插件管理 本体 1.0.33 / 界面 1.0.33 / 小说 1.0.29 / 漫画 1.0.30 |
| 单测 | `EpisodeReadingTest` 4/4 |

### 本批改了什么

上游 15 个文件里，扩展侧（`EpisodeReading.kt`、`ReadingPosition`、两个 Reader 的 `onChapterChanged`、`Comic/NovelRepository.episodeBook`、模型、`PluginEntry.episodeReaders`）此前已在 `7576b0c1` 落过。本批只补宿主侧三件：

1. `DetailUiState.reading: EpisodeReading?`；
2. `DetailViewModel`：`ResolveOutcome.Read`、`readingResume`（无播放记录时用 `registry.readingPositions` 反查章节）、`readingKind(playUrl)` 判据（`novel://`/`pics://`）、`closeReading(index)`、以及拒绝把混入的视频地址当地址读；
3. `MobileRoot`：`Page.Detail` 分支末尾把阅读器铺在详情页之上（`LaunchedEffect` 先 `session?.pause()`），而不是上游那种整段替换 —— 本仓 MobileRoot 比上游多 1 300+ 行播放栈，覆盖层语义等价、回退安全。

### 两个机制实证（写进认知）

- **不需要抬 `extensionApi`**：`tools/mobile-protection.gradle::binaryContracts` 导出的是成员级符号（`C|类|flags|父类|接口`、`M|方法`、`F|字段`），`checkSymbols(imports.host, system.exports)` 按成员比。所以新增插件要用宿主成员时，新包自动只兼容新 host（`market-compatibility.json`：comic 1.0.30 对 host 1.0.32=incompatible、对 1.0.33=passed），老包继续兼容老 host。抬 API 号只在**删改已有符号**时才必要。
- **「只装 APK 看 rebuilt」作升级判据**：插件目录里的包按指纹命中缓存，本体换新后插件若需要重编会在冷启日志里显示 `rebuilt N`（而不是 `cache hits N`）。本批 `rebuilt 15` 属正常（插件目录被覆盖安装后缓存失效）。

### 未完成 / 下批

- 阅读器端到端（播放页真的把 `novel://` 交给小说阅读器）**未真机验证**：现网没有返回 `novel://` 的站源，本地 mock（`tools/mock-reading-source.py`）的 JS 源形态没被 echo 运行时接受（报「源没有导出爬虫对象」），下次改用 type=1 + `/cms` 站源形态再验。功能正确性目前由单测 4/4 + 零 Rejected 支撑。
- ②③④（首页玻璃视差、27 项依赖升级、旧包清理 + 版本号归一化）未动。

### 判据（往后照此办）

- 判「要不要抬 `extensionApi`」看符号：只加成员 → 不抬；删改既有成员 → 抬，并同批重发所有消费方。
- 判「插件要不要重发」看 `release.json.changedPlugins` + `market-compatibility.json` 的 hostChecks，不看版本号人情。
- 想验阅读类链路，先确认有没有真源会返回 `novel://` / `pics://`；不要再临时造 mock JS 源，优先 type=1 JSON-CMS。

## 附七：B10（1.0.35）首页液态玻璃视差与分区卡片

| 项 | 值 |
| --- | --- |
| 版本 | host 1.0.35 / ui 1.0.35 / audio 1.0.3 / comic 1.0.30 / novel 1.0.29 / zhuiju 1.0.27 |
| 上游 | `49e437a`（竖屏 + 液态玻璃，新增 `RfwGlass.kt`）+ `658be0f`（轮播视差 + 分区卡片 + 滑动卡顿 + 海报居中黑块） |
| 分支 | `feat/batch-rfw-glass`（7ca5a199）→ main 28c0689a；版本修复 f46db1bb |
| 发布 | 首轮 run 52522510194 **失败**（版本号预检），修正后 run 52526311863 success；changed 2 包（仅 ui 两 ABI），reused 26 |
| 真机 | 冷启 `Validated 14 plugins in 1636 ms`、`Loaded [15 组件] in 4345 ms`，零 Rejected；插件管理 本体 1.0.35 / 界面 1.0.35 / 14 项运行中 |
| 单测 | `RfwThemeKitTest` 19/19；包边界断言通过 |

### 跟法（这次摸出来的通用套路）

1. **先确认上游链上有没有中间提交**：`49e437a` 是 `658be0f` 的祖先，单独跟后者会缺 `RfwGlass.kt`（`git ls-tree` 会告诉你它新增了文件）。`merge-base --is-ancestor` 一次就能定先后。
2. **判定本仓落后在哪一点**：拿本地文件 hash 去比候选提交的父提交 `git rev-parse <rev>:<path>`。本批 32 个 rfw 文件里 28 个与 `f39b168`（`49e437a^`）字节一致 → 说明是「快进两提交」，不是「挑着搬」。
3. **按 blob 取，不靠工作区**：`H:\up-fresh` 的 rfw 工作区只剩 10 个文件（稀疏/不完整），`git checkout <rev> -- path` 也补不出来。可复现的做法是 `git cat-file blob <rev>:<path>` 逐文件写盘，写完用 `git hash-object` 回校（脚本：`tools/dev/pull_rfw_658be0f.py`，输出 `mismatch: none`）。
4. **自有改动单独重放**：本仓在这批文件里只有两处品牌差异（`KoreplayTheme`→`ShijieTheme` 注释、`T4`→`视界` 占位）。上游文件覆盖后 grep 一遍 `Koreplay|TVBox|T4` 再补，比手工 merge 稳。

### 版本号规则（这次踩到的坑）

`tools/ci/mobile-release.py::bump()` **跳过含数字 4 的号**：1.0.33 的下一号是 1.0.35，不是 1.0.34。本批手写声明 1.0.34，CI 在发布前 `Host version must remain 1.0.34, but the release plan produced 1.0.35` 直接停住，**未产出任何资产**——这是好的失败方式（拦在发布前），但它浪费了一轮 20 分钟的构建。

已补门禁：`tools/ci/check-consistency.py` 现在会检查 hostVersion、ui 各 ABI、所有扩展版本里**不得出现数字 4**，报错直接给出「bump() 会算出什么号」。反例 1.0.34 实测被拦、正例 1.0.35 通过。

### 判据（往后照此办）

- 跟视觉批次前先跑 `merge-base --is-ancestor A B`：目标提交若有未跟的祖先也改了同目录，就把两个一起当一批，不要单跟。
- 本地文件与上游「字节一致 / 自有改动」先分清楚：一致的直接覆盖，有差异的覆盖后按 grep 重放自有改动；不要对不齐的树做手工 merge。
- 版本号手写取值一律按 `bump()` 的规则推（跳过含 4），改完先跑 `check-consistency.py` 再 push。
- 性能类提交（滑动卡顿）只做主观验证时，验收单里要写清「未量化」，不要写成已验证。

### 未完成

- 「滑动卡顿」未做 gfxinfo 帧数据对比（主观顺滑、无白屏掉帧）。
- B9 阅读器端到端仍未验（见附六）。
- 设备 10 项旧扩展包清理与 comic/novel 版本号归一化属 B12。

## 附八：B11-A（1.0.36）依赖安全升级与「插件符号面」实证

| 项 | 值 |
| --- | --- |
| 版本 | host 1.0.36 / ui 1.0.36 / novel 1.0.30 / quickjs 1.0.28 / audio 1.0.3 / comic 1.0.30 |
| 分支 | `feat/batch-b11a`（f07cf077）→ main 803ebf72 |
| 发布 | run 52540191309 success；changed 6 包（ui / novel / quickjs 各两 ABI），reused 22 |
| 升级 | core: gson 2.10.1→2.15.0、jsoup 1.14.1→1.24.1（CVE-2021-37714）、commons-io 2.11.0→2.22.0（CVE-2024-47554）；app-mobile: zxing core 3.3.0→3.6.0 |
| 发布链 | `upstream-audit.yml` 的 setup-python v5→v7、upload-artifact v6→v7（全仓 action 版本至此一致） |
| 真机 | 只装 APK：`Validated 12 plugins`、Loaded 13 组件（**novel / quickjs 被丢弃**）；补装三包后：`Validated 14 plugins`、Loaded 15 组件、零 Rejected；插件管理 14 项运行中、版本状态「全部为最新」 |

### 「27 项依赖」到底该怎么盘

1. `dependabot/alerts` 在本仓是 **403（未启用）**，此路不通；solrsearch（`search.maven.org`）索引会返回比实际更旧的「最新版」（把 coil 报成 3.2.0、commons-io 报成 20030203.000550），不能当依据。
2. 权威口径：`https://repo1.maven.org/maven2/<g>/<a>/maven-metadata.xml`（androidx 走 `https://dl.google.com/dl/android/maven2/...`）。脚本 `tools/dev/audit_dep_metadata.py`，记得带 `$env:HTTPS_PROXY`。
3. 先和上游对齐再判「落后」：本仓 org.json 20261213 已新于上游 20160810、javax.servlet 4.0.1 新于上游 3.1.0 —— 所谓 27 项是本仓自身的待升级面，不是照抄上游清单。

### 依赖升级会改插件符号面（本批最重要的实证）

宿主依赖（jsoup / gson 等被插件间接引用的库）一升级，`tools/mobile-protection.gradle::binaryContracts` 会把老插件判为 `incompatible` 并**直接不加载**：日志表现是 `Validated N-2`、`Loaded [...]` 少两项，没有 crash、没有 Rejected 行。本批 novel 1.0.29 与 quickjs 1.0.27 就是这样被丢掉的。

因此：

- 「依赖批次」天然属于「本体 + 受影响扩展同批装」，**不是**版本号空转；但只装 APK 时应用**不会**自动从市场补装，需要手工进插件市场更新（本批即为手工补齐）。
- 出包后先看 `market-compatibility.json` 的 `hostChecks`：显示 `incompatible` 的插件就是必须同批推的清单，不用猜。
- ui 反过来是「向后兼容」的：ui 1.0.35 对 host 1.0.36 仍 `passed`，所以「界面插件必须跟着抬版」只在 ui 内容真变时成立。

### 判据（往后照此办）

- 依赖批次先按「纯 Java 库 / androidx / 跨大版本」分三档：纯 Java 库（无 compileSdk 牵连）可一批；androidx 抬版先本地试构建，被 AAR 元数据要求 `compileSdk X` 拦下就整档剥离、另立批次。
- 升级前先 `grep` 引用面（jsoup 10 处、gson 142 处、commons-io 1 处、zxing 2 处），按引用面估回归成本。
- 依赖批次的真机验收必须**先只装 APK 看 `Validated N`**，再按 `market-compatibility.json` 补齐，两次日志都留档；只看补齐后的 15 组件会漏掉「谁被丢了」。
- `plugins/` 的旧包走市场更新路径清理（插件管理 → 插件市场 → 更新），不要手工 `cp` 覆盖：本批 9 个 1.0.1/1.0.2/1.0.3 级包全部走市场升到 1.0.27，UI 显示「安装成功」，重启后「版本状态：全部为最新」。

## 附九：B11-B 未落地——supported-ui 兼容底线阻断 androidx/coil 补丁升级

### 事实（两次 CI 都被同一门禁拦下）

1.0.37 试图一起升 activity-compose 1.13.1 / lifecycle-compose 2.11.1 / coil3 3.7.0，并为此补上 `compileSdkMinor 1`（compose ui 1.13.x 的 AAR 元数据要求 API 37.1）、`release.yml` 同装 `platforms;android-37.1`。本地 `checkUniversalReleaseAarMetadata` 通过、333 项单测全绿、一致性检查九项通过，CI 构建也**成功出包**（17,439,017 bytes，签名校验通过），但卡在计划阶段的 `reuse_context -> check_installed_ui(pinned=True)`：

```
ValueError: Host upgrade breaks released UI 1.0.8 (arm64-v8a): Missing required binary interface.
UI -> host: 10 missing; C|Lorg/jsoup/nodes/Element;|1|Lorg/jsoup/nodes/Node;|,
M|Landroidx/compose/foundation/lazy/LazyDslKt;->LazyColumn(...)V|9, ...LazyRow(...)V|9
```

第二次把 activity-compose / lifecycle-compose 回退到 1.0.36 的版本、只留 coil 3.7.0，**仍然同样 10 个符号缺失**；`dependencyInsight` 已确认 compose `ui-android` 与 `foundation-android` 都仍是 1.13.0，与 1.0.36 完全一致。即：在 compose 版本没动的前提下，唯一剩下的变量是 coil 3.7.0，最可能的直接原因是它带进来的 R8 保留规则（consumer-rules）改变了宿主导出集（连带 jsoup `Element` 字段与 `LazyDsl` 重载一起从 APK 的导出集里消失）。

### 这条门禁是什么

`tools/plugin-api/supported-ui.json` 用 sha256 钉住一个**必须一直能加载**的老 ui（现为 `market-1.0.8` 的 ui 1.0.8，两个 ABI）。每次发版，`restore-release-baseline.supported_ui()` 会把这两个包拉下来，逐个对它做 `check_installed_ui(..., pinned=True)`：宿主导出集必须仍然覆盖它的 import 集，且 `libmobile_guard.so` 的 sha256 必须一致。它的含义是「老用户手里那张界面插件，装上新本体后不能变白屏」。1.0.36 是能过的，1.0.37 过不了。

### 结论与处置

- androidx / coil 这一档（activity-compose、lifecycle-compose、coil3）**当前不可升**：它们会改动宿主导出符号面，而兼容底线的处置口径是「显式 UI 协议迁移」——即把 `hostApi` 的 ui 协议抬版、让老 ui 合法失效、并要求用户同批更新 ui。这与用户「不要每次都强制更新插件」的口径冲突，因此**不做**，本轮不发布 1.0.37。
- 处置动作：`git checkout c73c5cc2 -- .github/workflows/release.yml app-mobile/build.gradle tools/plugin-api/versions.json` 全量撤回，`git diff --stat c73c5cc2 HEAD` 为空即证明树与 1.0.36 完全一致；撤回 commit `2c5345ce`。
- 顺带保留的经验（下次要升时必须先做）：`compileSdkMinor 1` 这个写法 AGP 9.3 认、能用（本地已验证）；`release.yml` 的 `sdkmanager` 行必须同批加 `'platforms;android-37.1'`，否则云上只在 37.0 上编译会直接失败。

### 判据（对「依赖升级」这一类的通用修正）

- 依赖升级的**唯一否决权**在 `supported-ui.json` 的钉住包，而不是本地构建是否通过。本地全绿 + CI 出包成功，仍可能在计划阶段被它拦下；所以依赖批次必须预留「一次 CI 试跑」的成本，不能按「本地过了就发」。
- 这条判据只覆盖**会改变宿主导出面的依赖**（androidx / compose / coil / 带 R8 `consumer-rules` 的 AAR）。**测试专用坐标**（`androidTestImplementation` 的 espresso / runner / compose-ui-test）不在此列：它们不进 release dex，动不了导出集，核对方式是 `dependencies --configuration universalReleaseRuntimeClasspath` 命中 0 + 发布包 dex 无类描述符即可，不必为它们预留 CI 试跑（1.0.51 的 espresso-core 3.7.0 即此例，见 `docs/audit/pending-closeout-1.0.51.md`）。
- 看 `Missing required binary interface` 的明细（`UI -> host: N missing`）就够了：那里列出的就是「你动了宿主导出面」的证据。若明细里出现 compose 的 `LazyDsl` 这类 UI 宿主符号，说明这批依赖实质上是一次 UI 协议变更，要么按协议迁移办，要么整档放弃。
- 想验证「到底是谁动的」，别只看直接依赖版本：用 `dependencyInsight` 查 `ui-android` / `foundation-android` 的**解析结果**，解析一致还要考虑 R8 保留规则（`consumer-rules`）带来的间接影响——本批就是后者。

## 附十：B13（1.0.50）接口列表口径与三条欠项收口

### 版本号：1.0.40 这个号是发不出去的

`check-consistency.py` 直接拦：`hostVersion 的版本号是 1.0.40，含数字 4`。`mobile-release.py` 的 `bump()` 会跳过任何含 4 的号，`bump("1.0.39")` 的实际结果是 **1.0.50**（40–49 全部被跳）。所以「1.0.39 的下一版」在口头上叫 1.0.40，落到号上必须是 **1.0.50**；写版本号前先算一遍 bump，别直接 +1。

### R16 口径定稿：新增接口只进列表，点一下才切换

实测（`docs/audit/api-line-persist-verify.md`）：改动前新增一条地址不可达的接口，会立刻 activate → 打断当前页面并弹「切换失败」。处置：

- 自动激活只剩两种情形：①当前没有任何接口；②编辑的正是当前在用那条（地址变了必须跟着切）。
- 判定抽成 `ApiConfigViewModel.shouldActivateOnSave(original, activeUrl, targetUrl)`，单测 `ApiSaveActivationTest` 4 条。
- 文案同步：Toast「已添加接口，点一下切换」、新增弹窗副标题说明「添加后先存进列表」。
- 判据：凡是「改动用户当前上下文」的默认行为，先问「用户下一步想不想被切走」；上游怎么做只是参考，不是免责。

### 接口配置条目冷启后消失：结案

- 纯 http / node 行**不复现**（`probe1040` 新增 → force-stop → 冷启 → 仍在，`y10` 取证）；R14 修掉后持久化本来就通。
- 唯一仍会消失的是**本地脚本聚合行**：`Koreplay/peekpro_sources` 可读但为空（`total == 0`）时被剪，属既定设计。
- 判据：「条目消失」类问题先分「哪一类行」——聚合行、node 行、http 行的写入路径不同，别用一个结论覆盖。

### `audio → reading.ui.*`：跟上游，不拆

上游 `ext/audio/AudioFullscreen.kt` 与本仓逐字相同，`AudioMiniBar` 也 import 同一批 `reading.ui` 小件。这些类已判给 host，插件包内无 ui 代码（R15）。拆它等于自造状态桥 + 宿主导航协议，属产品级重构，登记为长期项。

### #8 依赖批：结论不变，不做全量扫

ujson 6.1 被 Chaquopy 索引锁死（R13）；androidx/coil 档被 `supported-ui.json` 钉住包拦（附九）；`org.json:json:20261213` 已最新、`javax.servlet-api:4.0.1` 仅 compileOnly。依赖批次按「一批一项 + 一次 CI 试跑」推进，不和发版批混。

2026-12-30 复核补充（`docs/audit/pending-closeout-1.0.51.md` 二）：把「声明版本 / 实际解析版本 / 依赖耦合」三条一起看，**没有任何一项能单独升**。

- `gson 2.10.1 → 2.15.0` 是 **R14 的原始触发点**（`1822b377` 已回退），Dependabot 提示不能照抄；要升必须先重写 Hawk 的 `toList/toSet/toMap` 或换存储层。
- `ktor-client-android 3.1.0 → 3.6.3` 看着是纯 Kotlin，但 `coil-network-ktor3:3.6.3` 自己声明 `ktor-client-core:3.1.0`——单升 ktor 就是让按 3.1 编译的 coil 网络层跑在 3.6 上。要动必须 coil 同批，而 coil 档被门禁钉死，于是 ktor 一起冻。
- `okio` 申报 2.8.0、实际解析已是 **3.18.1**（ktor/coil 传递抬版），改申报值不改变产物，纯数字游戏。
- 因此 #8 的正确定档是「**无单独可执行项**」，不是「拖延」；真要动，最小可行组合是「coil + ktor 同批」，那本质是一次 UI 协议迁移。

## 附十一：1.0.51（上游 9825154b / b04609c7 两条同步 + 合并发版）

### 两条提交的跟法

- 基线：本轮 `git fetch upstream` 后 `upstream/main = 9825154b`，`b04609c7` 是其父提交，两条跟完后上游无欠跟。判断「是否已在树里」一律比 blob（`git rev-parse main:<path>` vs `upstream/main:<path>`），镜像 `H:\up-fresh` HEAD 停 `9b06ae7`，不能用来看最新状态。
- 两树无共同祖先，只能 `git show <hash> -- <path>` 出补丁后 `git apply --reject`。逐文件先用 blob 判三类：SAME / NEW → `git checkout <hash> -- <path>`（保 LF，别用管道写文件，会变 CRLF）；DIFF → 单独出 patch 再手并 `.rej`。
- 坑：对已部分应用的文件重复跑 `git apply --reject`，会把几乎所有文件写成 `.rej`（假冲突）。正确顺序是 `git checkout -- .` + 删掉 `.rej` + 删掉新增未跟踪文件，然后只跑一次。

### 裁剪口径（本仓没有的东西一律不伪造）

- 本仓无「AI 字幕」「开源贡献者」两页 → 对应 `page(...)`、`SettingsSearchCatalog` 索引项、imports 全部删；`"关于 Koreplay"` 改回 `"关于 视界"`；同时补本仓独有的「局域网遥控」索引（允许局域网访问 / 配对码 / 访问地址）。
- 本仓无「清除共享记录」「播放失败自动换源」→ `PlaybackSettingScreen` 的两个锚点 hunk 整段丢弃。
- 本仓无「换海报」→ `LibraryWide` 的 `onChangeCover` 形参、菜单项、调用全删，管理 dock 只留 改名 / 匹配 TMDB / 取消收藏。
- 上游 `FavoriteRenameDialog` 依赖 `libraryDisplayTitle`，实现落在上游 `ui/library/LibraryPosterStyle.kt`，本仓**没有这个文件**；只把这一个函数 + 6 个 file-private Regex 剪出成 `LibraryDisplayTitle.kt`（46 行），其余（`libraryPosterTone` / `LibraryFallbackPoster`）不搬，避免与既有兜底海报冲突。

### 验证与发版事实

- 本地：`assembleUniversalRelease` 7m15s 通过；62 suites / 360 tests / 0 failures（1.0.50 为 60/350）；`compileUniversalDebugAndroidTestKotlin` 通过（顺手修了早已编译不过的 `TmdbInlineUiTest`：本仓 `TmdbDetailWithPlay` 多一个 `globalPlayer`，且 `LocalContext.current` 不能在 `remember{}` 里读）。
- CI：release.yml run `52724059657` 结论 **success**，Release `v1.0.51` 资产 = APK 17279168B + ui 1.0.51（两 ABI）+ zhuiju 1.0.29 + nodeprojects 1.0.28 + versions.json / release.json / market-compatibility.json / SHA256SUMS。
- 官方包回装：`adb install -r` 官方 APK + push 官方 ui / zhuiju / nodeprojects 后冷启，「Validated 14 plugins in 1614 ms, pair checks 198 ms」「Loaded [...] in 4203 ms」，无 Rejected；竖屏设置页搜索钮在、`tmdb` 22 项结果在（c11）。

### 两条新经验

- **本地包与 CI 包不是逐字节相同**（都是 17279168B，SHA256 不同），差异来自打包时间戳。验收单必须写清哪条用本地包、哪条用官方包；别再拿「大小一样」当同一份产物。
- **扩展换版本号要能说清是内容变**：本批 zhuiju / nodeprojects 都换包，不是空转，是 `PluginEntry` 真加了 `SettingsEntry.searchLinks`（扩展自有设置项要能被设置搜索索引到）。反例是本仓 `ChangelogData.kt`：由 `gen-changelog.ps1` 每次构建重写，提交前必须 `git checkout --` 掉，否则「版本号空转」的假象就是这么来的。

## 附十二：依赖批次的前置门禁预检（本地复现 `check_installed_ui`，不用先跑 CI）

### 为什么补这一件

附九留了个作业：B11-B 的阻断只在 CI 的发布计划阶段才看得见，本地只能靠「跑一次 CI → 红 → 撤回」，一轮半小时起步，而且拿不到完整缺口清单（当时只知道「10 missing」，姓名没落地）。`tools/dev/check-supported-ui.py` 把这段判定搬到本机：**先用一份已封装的 APK 比符号面，再决定要不要真的抬依赖**。

### 怎么用

```powershell
$env:HTTPS_PROXY="http://127.0.0.1:7890"
python tools\dev\check-supported-ui.py <某个 universalRelease APK> [--self-test] [--certificate-sha256 <发布证书>] [--ui <指定 UI 包>]
```

- 输入：APK 里的 `assets/koreplay/protection.json`（宿主导出面 / 导入面 / 资源面 / 原生 guard 摘要）+ `tools/plugin-api/supported-ui.json` 钉住的 UI 1.0.8 两个 ABI（首次会下到 `dist/supported-ui/`，之后按 sha256 复用）。
- 输出：逐 ABI 打 `UI -> host` / `host -> UI` / `UI resources` / `native guard` 四行，缺口全列（不再只报个数）；结尾 `verdict: PASS/FAIL`，FAIL 时退出码 1，可直接当门禁判定用。
- `--self-test`：从宿主导出面里挖掉一个「钉住 UI 真的需要」的符号，验证工具能把缺口报出来（防工具自身假绿）。
- 判定口径与 `tools/ci/mobile-release.py:230 check_installed_ui(pinned=True)` 一致：恒按 pinned 比，不看 `apis["ui"]` 是否抬过；抬过会多打一行 note，提示「只有显式 UI 协议迁移才允许」。

### 已验证据

- `H:\dl\r1051\Shijie_Mobile_1.0.51-universal.apk`：四行全 ok，两 ABI `verdict: PASS` —— 与 CI 对该版本的结论一致（不假红）。
- `H:\dl\r1037\Shijie_Mobile_1.0.37-universal.apk`：`verdict: PASS`，说明工具对「已发布但号段更早」的宿主也成立。
- `--self-test`：挖掉 `C|Landroid/support/v4/media/MediaMetadataCompat$Builder;|…` 后 `UI -> host: 1 missing` 被如实报出，退出码 1。
- **coil3 3.7.0 试用包（决定性一条）**：`feat/batch-gate-coil-trial` 上只改两处（4 条 coil 依赖 3.6.3→3.7.0、`compileSdkMinor 1`），`assembleUniversalRelease` 10m59s 过（APK 17430825B，存 `H:\tmp-acc\coil37_trial.apk`），预检立刻复现 CI 的结论：两 ABI 均 `UI -> host: 10 missing`，且把附九那「10 个」全部点了名：

  | # | 缺口 | 归属 |
  | --- | --- | --- |
  | 1 | `C\|Lorg/jsoup/nodes/Element;\|1\|Lorg/jsoup/nodes/Node;\|` | jsoup 类形状（父类/接口/标志位） |
  | 2–6 | `LazyDslKt.LazyColumn` / `LazyRow`、`LazyGridDslKt.LazyVerticalGrid`、`PagerKt.HorizontalPager--8jOkeI` / `VerticalPager--8jOkeI` | compose foundation 重载签名（多出 `OverscrollEffect` 形参） |
  | 7 | `SnapshotStateKt.collectAsState(StateFlow,…)` | compose runtime |
  | 8–9 | `TextMeasurer.measure-wNUYSr0$default` / `measure-xDpz5zY$default` | compose ui-text（多了 `FontFamily$Resolver`） |
  | 10 | `DialogProperties.<init>(…DefaultConstructorMarker)` | compose ui（构造签名） |

  即：**不是 coil 自己少了符号，而是 coil-compose 3.7.0 把 compose 抬到 1.13.x，重载签名变了**——钉住的 ui 1.0.8 是按旧 compose 编译的，它调用的旧重载在新宿主上不存在。这也解释了为什么 `activity-compose` / `lifecycle` 补丁档会连带红（同一组 compose 符号）。依赖侧硬证据：`coil-compose-core:3.7.0` 的 module metadata 直接要求 `org.jetbrains.compose.foundation:foundation:1.13.0`，不是我们的 BOM 顺手抬的，所以「只升 coil、不动 compose」这条捷径不存在。
- 结论与附九一致：**只升宿主无解**，要升 coil 3.7.0 必须连同 ui 包走显式协议迁移（同批重发 ui + 强制全体更新）；不迁移就继续钉 3.6.3。

### 判据（往后照此办）

1. 任何「会动到宿主导出/导入符号面」的依赖升级（androidx、coil、ktor、compose 系），**先本地预检，再谈 CI**：本地 FAIL 就不要开分支去撞 CI。
2. 预检 FAIL 且缺口落在钉住 UI 需要的符号上 → 结论只有两条：放弃升级，或者走显式 UI 协议迁移（抬 `apis["ui"]` + 同时重发 ui 包，强制全体更新）。没有第三条「只升宿主」的路。
3. 预检通过但 CI 仍红 → 差异只可能在「计划阶段的其他判定」（指纹、payload、复用），此时再跑 CI，别反复试依赖。


## 附十三：界面插件兜底页（1.0.52）

### 为何补

ui 是出包外分发（`CapabilityBootstrap.java:183` 只从 `noBackupFilesDir/plugins/<id>-<abi>.koreplugin` 装），装完 APK 首启必然先落到宿主文件浏览器。而 `MainActivity.showFileBrowser()` 过去只给一棵文件树（外加可选的更新提示），**被拒原因一个字都不显示**——用户既不知道"业务界面为什么没了"，也不知道下一步去哪。

### 改了什么

- 新增 `app-mobile/src/main/java/com/github/tvbox/osc/mobile/plugins/manager/UiPluginMissingNotice.kt`。放 `plugins/manager/` 是硬要求：`tools/mobile-protection.gradle` 的 `classCapability()` 把 `plugins.*` 判给 host，否则会踩"installer 闭包不得 import ui"的断言。
- `MainActivity.showFileBrowser()` 顶部按 `!CapabilityBootstrap.hasCapability("ui")` 条件插入提示条，文案取 `CapabilityBootstrap.pluginFailures()["ui"]`；按钮两个：`openPluginMarket()` / `openPluginManager()`。
- 文案归一（`uiPluginNoticeReason()`）：校验层自己写的中文原样展示；引擎抛的英文原文套中文壳并保留原文——`zip END header not found` → 「界面插件加载失败（zip END header not found）。请到插件市场重新下载安装」。绝不写死某一句原因。
- 单测 `app-mobile/src/test/java/.../plugins/manager/UiPluginNoticeTest.kt`：5 例，覆盖「中文原样」「trim」「未安装兜底」「空白兜底」「其他插件失败不串台」「英文加壳」。

### 真机证据（1.0.52；`-s f8ebca71`；2026-12-31）

1. 正常装齐（ui 1.0.51）：业务首页正常，提示条不出现；logcat `Loaded [... ui ...]`。
2. 删掉 ui 文件：提示条「界面插件未就绪 / 尚未安装界面插件」；点「前往插件市场」直达市场，本体显示「已安装 v1.0.52」，「界面」分类里 ui 1.0.51 可直接「获取」。自救闭环完整。
3. 截断包（取 ui 1.0.51 前 2MB，模拟下载中断）：提示条如实显示引擎原文 `zip END header not found` —— 这正是加中文壳的直接动因。

### 一处纠正（推翻本 SOP 附十/迁移分析里的验收假设）

**"留旧 ui 就会被拒"不成立（未迁移协议时）。** 用 `tools/dev/check-supported-ui.py` 对新宿主跑 ui 1.0.17 / 1.0.18：两 ABI 均 `PASS`（`UI -> host`、`host -> UI`、资源、guard 四项全 ok）；真机把 ui 换成 1.0.18 也能正常进业务首页。所以兜底页的真实触发面是：

- 未安装界面插件；
- 包损坏（下载中断、拷贝截断）；
- 签名 / guard / 完整性校验失败；
- **未来显式协议迁移之后**装旧 ui（`apis["ui"]` 不等即拒）。

验收用例按这四条写，别再用"留个旧 ui 试试"当拒绝态。

### 判据

1. 兜底页只解释、不自动修复，也不猜原因；原因永远读 `pluginFailures` 原文。
2. 任何抬 `apis.*` 的批次，先确认这一页在真机上说得清，再谈迁移。
3. 中英文混杂的失败面一律"中文结论 + 原文括注"，保留证据与可操作性。

### 发版落点（1.0.52）

- 提交：`7eec39bf`（feat/batch-ui-fallback）、`00478713`（fix/batch-scaffold-selftest，main 上 Verify 长期红的唯一真失败）。
- CI：`release.yml` run 52872208115 success（14m33s），产出 Release `v1.0.52`（APK 17283264B，sha256 `9b1c37a0…`，ui 两 ABI 1.0.52，versions.json hostVersion 1.0.52）。
- 验收单：`docs/audit/acceptance-1.0.52.json`（7 条检查全 pass），已随 `acceptance.json` 上传 Release。
- 市场：workflow run 52876783404 success，产出 `market-1.0.52`（APK + ui 双 ABI）。**注意顺序**：市场 sync 有验收门禁，Release 没有 `acceptance.json` 时本次直接 skip，先传验收单再触发。

## 附十四：B15（1.0.53）市场下载次数异步上报

### 为什么跟

上游 `e5af4bed` 把"插件被下载了多少次"做成了一个纯客户端动作：装本体前的准备阶段、插件安装成功后，各发一次匿名计数请求。对我们有用是因为市场仓现在**完全没有下载量数据**，靠 GitHub Release 的 `download_count` 只能看到整包下载，看不出哪个插件/哪个版本/哪个 ABI 有人装。这段代码全在 `plugins/market/`（host scope），不碰 ui 协议、不碰插件导出面，也不改变任何安装判定，风险面很窄。

### 改了什么（对齐上游四文件）

1. `MarketModels.kt`：`MarketCatalog` 加 `val statsEndpoint: String = ""`（默认空 = 不上报，老目录零影响）。
2. `MarketRepository.kt`：
   - `parseMarketCatalog()` 解析 `statsEndpoint`：`optionalString` → 长度 ≤ 2048 → `HttpUrl.parse` 成功且 `isHttps` 才留，否则一律空串。目录里写错/写 http/写乱七八糟都不会让整个 catalog 解析失败。
   - `MarketNetwork` 拆出第二条 `statsCalls` 通道：连接/读/写各 5s、`followRedirects(false)`，与业务下载用的 20s/45s 通道隔离——统计首包慢或端点挂掉，不会拖住安装、也不会占住业务连接池。
   - `reportDownload()`：`enqueue` 异步发，回调里只关响应，`runCatching` 吞掉一切；payload 只有 `{id, kind, version, abi}` 四个字段，不含设备号、账号、IP 之外的任何标识。
3. `MarketViewModel.kt`：在 `entry.kind == "host"` 的准备完成点、`else` 插件安装成功点各调一次 `repository.reportDownload(current.catalog.statsEndpoint, entry, version)`。
4. 新增 `MarketStatsTest.kt`（3 例）：合法 https 端点被解析；缺失 / http / 非法端点都退化成空串且目录照常解析；`reportDownload` 对空串与 http 不发请求，对 https 发 `POST` 且 body 恰好四个字段。

### 与上游的两处小差异（都是适配，不是改设计）

- **`current.catalog` 的可空性**：本仓 `PluginMarketState.catalog: MarketCatalog?` 可空。`install()` 里第 129 行 `if (current.catalog?.entries?.none { … } != false) return` 之后 Kotlin 已能推断非空，所以直接写 `current.catalog.statsEndpoint` 与上游完全一致（编译期若推断不成立会直接报错，不会静默走到 NPE）。
- **测试夹具地址**：上游用自己站点的 catalog 地址，本仓改成 `https://example.com/market/catalog.json` 这类中性地址——夹具只当相对链接基准，断言不依赖主机名，同时避免把上游域名写进我们的测试。

### 判据

1. 上报永远是"尽力而为"：任何失败（DNS、超时、5xx、证书）都不得影响安装流程，也不得进 UI 错误面。
2. 端点只能由**目录**下发，且必须 https；不接受 App 内写死、也不接受 http 回落。
3. payload 只允许 `id/kind/version/abi` 四项。以后要加字段，先想清楚是不是在收集用户标识——默认不加。
4. 没下发 `statsEndpoint` 的目录行为必须与 1.0.52 完全一致（零请求）。这条是"能不能安全跟上游"的分界线。

### 上线前置（服务端，不在本次发版范围）

客户端跟完只是"有能力上报"。真正产生数据还差两步，都不在本仓：市场目录 JSON 要加 `statsEndpoint` 字段（`Shijie-market` 的 catalog 生成侧），以及一个接收端（Cloudflare Worker / 任意 https 端点，按 `id+version+abi` 累加）。在目录没下发之前，1.0.53 的行为与 1.0.52 逐字节等价——这也意味着**本次改动可以独立验收"零副作用"**。

**口径已定（2026-12-31，用户决定）：不启用。** 市场目录不加 `statsEndpoint`，也不搭接收端。理由是这个字段的开关在目录侧、不在客户端，将来要开只需改一行 catalog 再跑市场 workflow，不必再发客户端版本；眼下没有统计需求，就不引入一个要维护的端点。能力保留、默认关闭，`1.0.52` 与 `1.0.53` 在这条路径上行为相同。

## 附十五：发版门禁与验收工具（1.0.53 之后补的四条）

1.0.53 发完复盘时发现四个环节都只靠人记，一旦记漏就是"看起来跑了其实没生效"。四条都已改成由代码盯：

### 一、验收单：从"记得上传"变成"不发就红"

`release.yml` 在 `Publish release assets` 之前新增 `Require acceptance record` 步骤：

- 按 `${RELEASE_TAG#v}` 定位 `docs/audit/acceptance-<version>.json`，文件不存在直接 `exit 1`；
- 解析 JSON，`version` 必须与文件名一致，`checks` 不能为空，任一项 `pass != true` 就 `exit 1`；
- 然后在发布步骤里 `cp` 成 `acceptance.json` 放进 `release_dir`，随 Release 一起发。

以前这一步是人工 `gh release upload <文件> --clobber`，漏一次的表现是市场仓 `sync-from-main` 取不到验收单 → `skip=true` **静默**跳过，主仓和市场仓都不报错，只是 `market-<版本>` 不出现。现在缺验收单在构建阶段就失败。

### 二、`check-consistency.py` 把这条门禁本身也钉住

新增 `check_acceptance_gate()`：断言 `release.yml` 里同时存在「按版本号检查验收单」「把验收单拷成 acceptance.json 随资产发」「校验 pass 字段」三处逻辑。防止哪天改 workflow 时被顺手删掉，又退回人工记忆。

### 三、`versions.json` 的 ui 版本回写为已发布基线

`plugins.ui.versions` 从 `1.0.51` 改为 `1.0.53`。这不是"给插件升版本号"，而是把**种子**对齐到已发布状态（与 1.0.51 那轮的 `6eb7854c`「versions 种子对齐已发布基线」同一动作）。

要理解这个字段的语义：ui 的版本是插件自己的语义版本，由 `mobile-release.py` 的内容指纹在构建期自动抬号，**不要求等于本体版本**（上游实证 APK 1.0.22 配 ui 1.0.25）。但仓库里这一份是上次的已知状态，长期不写回就会出现"文件写 1.0.51、实际发的是 1.0.53"，`check-consistency.py` 不校验这一项（它只校验 hostVersion 与 versionName 相等、ui 不低于 hostApi），于是脱节可以一直存在。发版后把种子写回实际发布值即可。

### 四、真机验收改用按文本定位：`tools/dev/ui-tap.py`

坐标硬编码的根因是 `adb shell uiautomator dump` 在这台机器上一直失败。实测换一条路径就能用：

```
adb exec-out uiautomator dump /dev/tty
```

XML 会直接打到 stdout（尾部带一行 `UI hierchary dumped to: /dev/tty`，原文拼写如此，必须截到 `</hierarchy>` 为止）。于是新增：

```
python tools/dev/ui-tap.py --list                  # 列出当前页所有带文字的控件与坐标
python tools/dev/ui-tap.py --text 设置 --dry-run     # 只打印命中位置
python tools/dev/ui-tap.py --text 设置               # 按文本点击
python tools/dev/ui-tap.py --desc 前往插件市场       # 按 content-desc
python tools/dev/ui-tap.py --text 详情 --index 2     # 同名多个时取第 3 个
```

实测「设置」定位到 `bounds=(914,1820,973,1862) -> (943,1841)`，与手动记录一致。以后验收不再依赖记坐标，版式一改也不会整批失效。

### 五、`acceptance*.json` 进 `.gitignore`

根目录的 `acceptance.json` 只是 `gh release upload` 用的副本，源文件在 `docs/audit/`。过去它长期以「未跟踪文件」状态躺在工作区，`git add .` 很容易顺手带进提交。现在 `/acceptance.json` 与 `/acceptance-*.json` 直接被忽略，副本仍可生成但进不了索引。
## 附十六：Gradle 10 兼容清理（12 条清单的 #7 落地）

### 一、先把清单起底，再动手

12 条清单里记的是「27 项 gradle 未动」，这是当时的估值。用标准入口实测一遍：

```
gradle ... --warning-mode all --console=plain help
```

`help` 只走配置阶段，不编译，16 秒出全量弃用清单：**实际 48 条**，分三类。

| 类别 | 条数 | 归属 |
| --- | --- | --- |
| Groovy 属性空间赋值（`propName value`） | 38 | 本仓脚本 34 + `third_party/media3/module.gradle` 3 |
| 依赖多段式坐标（multi-string notation） | 9 | Chaquopy 17 插件内部 |
| `android.enableJetifier=true` | 1 | 传递依赖 picasso 2.71828 |

### 二、已迁移的 37 处

统一改成 `propName = value`：

- `build.gradle`（10）：7 处 `maven { url "..." }` 单行形式、2 处块内 `url "http://4thline.org/m2"`（buildscript 与 allprojects 各一）、1 处 `maven { url "https://chaquo.com/maven" }`
- `core/build.gradle`（5）：`namespace`、`buildConfig`、`multiDexEnabled`、`checkReleaseBuilds`、`abortOnError`
- `app-mobile/build.gradle`（14）：`namespace`、`multiDexEnabled`、`includeInApk/includeInBundle`、`v1/v2SigningEnabled`、`compose`、`buildConfig`、`cmake version`、`useLegacyPackaging`、`shrinkResources`、`signingConfig`、`checkReleaseBuilds`、`abortOnError`
- `player` / `pyramid` / `quickjs` 各 1–2 处：`namespace`、`python version`、`buildConfig`
- `third_party/media3/module.gradle`（3）：`namespace`（拼接表达式）、`buildFeatures { buildConfig }`、`cmake version`

**不能一起改的写法**：`compileSdk 37`、`minSdk 26`、`targetSdk 28`、`dimension "mode"`、`flavorDimensions "a", "b"` 形态相同，但它们是 AGP DSL 的**方法调用**，不是属性赋值。加了 `=` 会变成给不存在的属性赋值，直接报错。这一条是本轮最容易踩的坑，改动只针对警告里点名的那 15 个属性名。

### 三、剩下 10 条，逐条给根因（都不属于本仓脚本）

**1）9 条 multi-string，全部来自 Chaquopy 17 插件。** 触发点在 `pyramid/build.gradle` 的 `install "ujson"`：插件在配置期自己以四段式坐标注册依赖，例如：

```
com.chaquo.python.runtime:chaquopy_java:17.0.0@jar
com.chaquo.python:target:3.10.19-0:stdlib-pyc@zip
com.chaquo.python.runtime:chaquopy:17.0.0:3.10-arm64-v8a@so
```

本仓没有这些声明可改。要消除只有两条路：升 Chaquopy（17 是当前在用的版本，升级面大）或去掉 ujson（`pyramid` 里的 `--only-binary` 硬限决定索引最高只到 5.11，没有 6.x 可换）。**结论：留观，跟随 Chaquopy 上游。**

**2）1 条 jetifier，根因链已查清。** `gradle.properties` 里那条注释「暂时保留：XXPermissions 13.6 仍引用 support 库，待升级后移除」**已经过期**——全仓 grep `xxpermission` 只剩这行注释本身，依赖早就不在了。真正的引用方是：

```
core/build.gradle:91  api 'com.squareup.picasso:picasso:2.71828'
  └── com.android.support:support-annotations:27.1.0   -> androidx.annotation:annotation:1.10.0
  └── com.android.support:exifinterface:27.1.0         -> androidx.exifinterface:exifinterface:1.4.2
```

`gradle :app-mobile:dependencies --configuration universalReleaseRuntimeClasspath` 实测全图 1432 行，命中 support 的仅此两处，都挂在 picasso 下，当前靠 jetifier 重写成 androidx 坐标。

要关 jetifier 得先去掉 picasso 的 support 传递依赖，也就是升到 picasso 3.x（androidx 原生）。但 picasso 3.x 连带 okhttp 4.x，而本仓网络层钉的是 okhttp 3.12.11（`core/build.gradle:88`），会牵连 OkGo/下载器/播放器一整片。**结论：不在语法批里混做，单独立项。** 现有 3 个使用点（`core/.../picasso/MyOkhttpDownLoader.java`、`RoundTransformation.java`、`util/OkGoHelper.java`）是把成本估清楚的最小样本。

### 四、验证记录（本机实测）

- `--warning-mode all help`：修前 48 条 → 修后 **10 条**，其中带 `Build file '...': line N` 定位的**本仓脚本命中为 0**
- 完整构建 `assembleUniversalRelease` + `testUniversalDebugUnitTest` + `compileUniversalDebugAndroidTestKotlin`：**5m 04s，BUILD SUCCESSFUL**
- 单测：**64 类 / 369 例 / 0 失败 / 0 错误**，与 1.0.53 基线一致
- 产物 APK：**17283264B**（与 1.0.53 同尺寸），sha256 `2dc6f57dc7a8ae2e4fd38a07ebc98aa22c25f67275439273747f01e653a85f14`。尺寸不变说明语法迁移没改产物构成；sha256 变化来自打包时间戳，不是内容差异。
- 真机（`f8ebca71`，`install -r -d`）：`lastUpdateTime` 13:40:01、本体 **v1.0.53**、**14 项运行中**、市场缓存 15712B、logcat 无 FATAL/ANR
- 版本号**不升**：本批没有功能变化，按「没加功能不升版本号」口径只推 main，不进 Release、不动市场仓

验收过程本身也验证了附十五的 `ui-tap.py`：`--text 设置` → 下滑两次 → `--text 插件管理` 全程按文本定位，没有用任何硬编码坐标。

## 附十七：AI 字幕接线批（2026-12-31）

上游 `2982dacd` 早就有 AI 字幕，本仓只缺配置页与接线，导致 `AiSubtitlePrefs.serverUrl` 没有任何写入点、`config.ready` 恒为 false，播放器里的「AI 字幕」单元格永远显示「未配置」。本批把它补齐。

### 一、改了 6 处（3 个新文件 + 3 个旧文件）

| 位置 | 改动 |
| --- | --- |
| `ui/settings/AiSubtitleSettingScreen.kt` | 新增，取上游原文（23059B，落盘后随仓库转 CRLF 为 23625B） |
| `ui/MobileRoot.kt` `Page` 枚举 | `PlaybackSetting` 之后插 `AiSubtitle` |
| `ui/MobileRoot.kt` 路由 | 新增 `Page.AiSubtitle -> WallpaperBackground { AiSubtitleSettingScreen(onBack = Page.Tabs) }` |
| `ui/MobileRoot.kt` 返回键白名单 | 条件里加 `page == Page.AiSubtitle` |
| `ui/settings/SettingsScreen.kt` | `import aiSubtitleSummary` + `import Icons.Rounded.Translate`，「播放」分组加一行入口 |
| `ui/settings/SettingsSearchCatalog.kt` | 加 `Page.AiSubtitle to links(...)` 一组搜索词 |
| `src/test/.../AiSubtitleHttpTest.kt`、`AiSubtitleServiceTest.kt` | 新增，取上游原文 |

上游 `MobileRoot.kt:1475-1480` 那处 `"host.settings"` 映射**没有跟**——它属于 VPM 的 hostKey 表，本仓没有 VPM，跟了就是悬空引用。

### 二、这一批真正的坑：界面在插件里，装 APK 不等于换界面

现象：APK 装完、进程重启，设置页「播放」分组仍然只有「播放设置 / 弹幕外观」，`AiSubtitleSettingScreen` 像是没编进去。

判定过程（可复用）：

1. `adb shell dumpsys package com.freeplay.mobile | grep lastUpdateTime` → 确认 APK 确实是新的（14:10:36）
2. `/proc/<pid>/maps` 里只有 `base.apk`，没有外挂 apk → 排除"另装一套壳"
3. `ls /data/data/com.freeplay.mobile/no_backup/plugins/` → **`ui-arm64-v8a.koreplugin` 5.8MB，时间戳是上一批的 11:30**
4. 决定性对照：把 `ui-arm64-v8a.koreplugin` 改名 → 冷启 → 界面直接变成「**界面插件未就绪 / 业务界面由界面插件提供**」。证明 `ui/MobileRoot`、`ui/settings/*`、`ui/detail/*` 全部跑在 ui 插件里。

结论与附 D' 一致，但这次给出了一条**一句话判据**：只要改的是 `ui/` 下的代码，装完 APK 必须再做一次插件替换，否则看到的是旧界面。

```powershell
$adb='D:\Android\Sdk\platform-toolsdb.exe'
& $adb push H:\Koreplay\app-mobile\build\outputs\mobile-plugins\universalRelease\ui\arm64-v8a\ui-arm64-v8a.koreplugin /sdcard/ui-new.koreplugin
& $adb shell su -c "cp /sdcard/ui-new.koreplugin /data/data/com.freeplay.mobile/no_backup/plugins/ui-arm64-v8a.koreplugin && chown u0_a148:u0_a148 /data/data/com.freeplay.mobile/no_backup/plugins/ui-arm64-v8a.koreplugin && chmod 600 /data/data/com.freeplay.mobile/no_backup/plugins/ui-arm64-v8a.koreplugin"
& $adb shell am force-stop com.freeplay.mobile
```

替换后同一台设备立刻出现「AI 字幕」入口。**APK 与 ui 插件必须来自同一次构建**，混用会出现「本体有跳转、插件没页面」或反过来。

### 三、「测试连接」成功分支怎么在没有真 Key 的情况下验

用 PC 侧 OpenAI 兼容 mock + `adb reverse`，比拿假 Key 换 401 更有信息量：

1. PC 起一个 `POST /v1/chat/completions` 的 mock，返回 `choices[0].message.content` 为 JSON 数组字符串（`["你好，这是字幕测试。"]`）——AI 字幕期望的就是这个形状
2. `adb reverse tcp:8123 tcp:8123`，设备侧填 `http://127.0.0.1:8123/v1`
3. 点「测试连接」→ 界面出现「**连接成功：你好，这是字幕测试。**」，mock 侧同时收到 1 条请求

顺带确认了本地 HTTP 明文可用（页面 hint 也写了"本地 HTTP 服务也可用"）。

### 四、控件定位（`uiautomator dump` 上的三条经验）

- **开关**不是文字节点：解析 `checkable="true"` 的节点拿 bounds，点它中心；开关状态直接从 `checked` 读，比看截图猜可靠
- **页面底部主按钮**（保存配置）与正文里同名文字会打架（intro 里就有"点底部『保存配置』"），用 `text == "保存配置" and bounds.bottom > 1650` 过滤
- **输入框**没有 text 属性（placeholder 不进语义树）：点 hint 文本 bounds 的下方约 60px 即命中输入框，再用 `input text` 写入

### 五、遗留风险（下批发版前必须处理）

1. **ui 插件内容变了，但 `plugin.json` 的 `pluginVersion` 还是 `1.0.53`**。同号不同内容，市场与客户端按版本号判"已最新"，用户装不到新界面。下批发版必须抬版本；版本号不得含数字 4，所以 `1.0.54` 不合规，按 `bump()` 口径实际应出 **1.0.55**。
2. 播放器内「AI 字幕」单元格（`ModernPlayerSettings.kt:137-156`）**未做真机验证**：详情页内联播放只有「弹幕搜索 / 关闭弹幕 / 收藏」三个图标，没有播放器设置面板入口。该单元格的副标题同样依赖 `config.ready`，而设置页摘要已从「已开启 · 未配置」变为「已开启 · 简体中文」，说明 `ready == true` 成立；面板本身留给全屏播放器路径再验。
3. 本批对齐的是 VPM 不跟、`statsEndpoint` 不启用的既定口径，不涉及新增自研能力。

### 六、验证数据（本次实测）

- `compileUniversalDebugKotlin`：**51s 通过**，仅 2 条上游自带的 `Condition is always 'true'` 警告（`AiSubtitleSettingScreen.kt:467/515`），原文不动
- 单测：**66 类 / 374 例 / 0 失败 / 0 错误**（基线 64 类 369 例，新增 2 类 5 例）
- `assembleUniversalRelease`：**4m36s 成功**，APK **17283264B**，sha256 `8a4d6b2d89c0abfec6311677ddcd0b9892c3a068277d3a203233534d0cdd561b`
- 真机（`f8ebca71`）：入口「AI 字幕 · 已关闭」→ 进页 14 条文本渲染正常 → 填 mock 地址「连接成功」→ 开开关保存后摘要「已开启 · 简体中文」→ 清理回「已关闭」
- 证据截图：`C:\Users\Administrator\Doubao\chats\2026-12-31\1.0.54-AI字幕-验收证据\`


---

## 附十八：阅读全屏状态下沉宿主契约包（#5，2026-12-31）

### 一、这根"架构尾巴"的真身

账面写法是"audio 仍 import reading.ui.ReadingFullscreen"，实测比这更宽：

- `com.github.tvbox.osc.mobile.reading.ui.*` 全部由 `tools/mobile-protection.gradle:333`
  （`name.startsWith('com.github.tvbox.osc.mobile.')` → `ui`）判给 **ui 插件**；
- 引用方共 **4 个文件**：`ext/audio/AudioFullscreen.kt`、`ext/audio/ui/AudioMiniBar.kt`、
  `ext/comic/ComicFullscreen.kt`、`ext/novel/NovelFullscreen.kt`；宿主 ui 侧**无任何引用者**；
- 之所以能活到今天：`seal` 的硬检查（`mobile-protection.gradle:798-802`）只拦
  **扩展引用扩展**，`ui` 是内置插件（`plugins.ui`）不在 `extensions` 里，于是放行。

后果两条，都真：ui 内容一变，三个扩展就被 `PluginCompatibility.checkPair` 判"接口不兼容"；
ui 插件没装时，扩展直接 `NoClassDefFoundError`。而 ui 恰恰是可选项。

### 二、为什么不能"直接改 scope"

把 `reading.ui` 整体判 host 会一次性破掉所有已发布扩展：老扩展的
`compatibility.imports['ui']` 里带着这些符号，新 ui 的 `exports` 里就没了，
`checkPair` 立刻失败。那等于抬协议 + 强制同批，与"不强制三件同批装"的口径冲突。

### 三、采用的解法：垫片法（零协议破坏）

| 文件 | 处理 |
| --- | --- |
| `extension/ReadingFullscreen.kt` | **新建**，真实现落在这里。`extension.` 前缀由 `classCapability:305` 判 **host**，随本体发布 |
| `reading/ui/ReadingFullscreen.kt` | 退化为**只转发不持状态**的垫片，类名 / 访问标记 / 方法签名一字不改 |
| 4 个扩展文件 | `import` 改指 `extension` 包 |
| `app-mobile/proguard-rules.pro` | `-keep class ...reading.ui.ReadingFullscreen { public *; }` |
| `tools/mobile-protection.gradle` | 新增两条归属断言（extension→host、垫片→ui） |

老扩展二进制仍链 `reading.ui.ReadingFullscreen` → 命中垫片 → 转发到 host 同一份状态；
新扩展直接链 host。**两边是同一个 object**，不会出现两份 map。

### 四、两个必须记住的坑

1. **R8 会删掉垫片**。改完第一次构建，`ui` 的 `exports` 里搜不到垫片：宿主里没有本地调用者，
   R8 就当死代码删了。删掉的后果不是"少一个类"，而是老扩展被拒装（校验失败）或运行时崩。
   必须显式 `-keep`，口径与 `proguard-rules.pro:291`（"Released UI 1.0.12 calls these host
   methods even when the current UI no longer does."）完全一致。
2. **ui 插件必须与本体同批**。状态从 ui 迁到 host，旧 ui 插件（真实现、自持 map）+ 新本体
   = 两份 map：新 audio 写 host，老 comic/novel 写 ui，宿主导航栏读 host → 全屏时不收导航栏。
   这跟"改 ui/ 代码必须 APK+ui 同批替换"是同一条规矩。

### 五、验证方法（可复用）

**1) 产物契约对拍**（不用上真机，秒级）

```powershell
python H:\tmp-acc\verify2.py          # 解 plugin.json 的 imports/exports（base64+gzip）
```

判定三件事：扩展的 `imports` 里 `ReadingFullscreen` 是否已从 `ui` 迁到 `host`；
`ui` 的 `exports` 是否仍有 `C|Lcom/github/tvbox/osc/mobile/reading/ui/ReadingFullscreen;|17|...`；
新扩展 `imports[host]` 是否含 `extension/ReadingFullscreen`。

**2) 老插件对拍**（真机现装包 vs 新 ui exports）

```powershell
python H:\tmp-acc\verify_device_compat.py
```

从 `/data/data/com.freeplay.mobile/no_backup/plugins/` 用 `adb exec-out "su -c 'cat ...'"` 拉出
**改前编译的** audio/comic/novel/ui 四个包，解析老扩展 `imports['ui']`，照搬
`PluginCompatibility.checkSymbols` 的判定逐一比对新的 `ui.exports`。本轮结果：
audio 145 / comic 140 / novel 145 个符号（其中 ReadingFullscreen 6 / 5 / 5 个）**全部通过**。

**3) 运行时看"已加载"**（比进阅读器更直接）

插件管理 → 环境自检，"已加载"那一行是最终判据：任何一个插件被判不兼容就不会出现在列表里。
本轮：`已加载 audio,comic,demo,host,ijk,java,media3,node,nodeprojects,novel,python,quickjs,ui,webpages,zhuiju`
—— 三个扩展都是**改前的旧二进制**，照样通过。

### 六、验证数据（本次实测）

- `compileUniversalDebugKotlin`：23s 通过
- `assembleUniversalRelease`：4m16s 成功（APK 17283264B）
- 单测：66 类 / 374 例 / 0 失败 / 0 错误（与 AI 字幕批基线一致，无回归）
- `:app-mobile:testIndependentPluginBoundary`：**通过**（这条门禁不在 `assemble` 链上，必须显式跑）
- `check-consistency.py`：通过
- 真机（`f8ebca71`，OPPO R11 / Android 16 / API 36）：装新本体 + 新 ui 插件，保留旧
  audio 1.0.3 / comic 1.0.30 / novel 1.0.30 → 插件管理 14 项"全部为最新 / 14 项运行中"、
  环境自检 15 个 scope 全加载、冷启无 `NoClassDefFound` 与兼容报错
- 证据截图：`C:\Users\Administrator\Doubao\chats\2026-12-31\1.0.53-ReadingFullscreen-验收证据\`

### 七、没验到的（如实记）

**进阅读器/听书播放器观察导航栏是否真的收起**这一步没做：本仓听书/漫画/小说的入口依赖内容源，
真机上没有可点击的书目，本轮只验到"扩展被接受并加载"。逻辑层面这是同一个 object 的搬移，
转发调用逐字同名，风险很低；等有源时补一次即可（进听书或漫画详情页，看底部导航栏是否收起）。

### 八、剩下的同类尾巴（未处理）

扩展对 `reading.ui` 的依赖**远不止这一个类**：audio 引用了 40+ 符号，横跨
`ReadingKit` / `ReadingDesign` / `ReaderSheet` / `ReadingSearchScreen` / `ReadingShelfScreen` /
`ReadingTocDrawer` / `ReadingHomeKit` / `ReadingAudioAlbumShelf` 共 8 个文件；
comic / novel 同样如此。本次只切了"状态"这一根（它是唯一跨插件共享可变状态的），
其余是纯 UI 组件的编译期复用，要彻底解耦得整体把 `reading.ui` 判 host 并抬 ui 协议——
那才是真正的 breaking 改动，与 #9（`apis.ui`→2 + coil3）应合并评估，不能拆着做。

---

## 附十九、#9 可行性实测：compose 1.13 + coil 3.7.0 + compileSdk 37.1（2026-12-31）

### 一、这一批要回答的问题

清单 #9 写的是"UI 协议迁移（`apis.ui`→2）没做，coil3 3.7.0 因此进不来"。本轮把"是不是这样"
用实测拆开：**结论是这句话的因果说反了**。coil 3.7.0 进不来的真门槛是 `compileSdk`，
`apis.ui` 版本号不构成门槛，它只是契约语义的标记。

### 二、三个真门槛（都是实测出来的，不是读文档猜的）

1. **compose 必须 1.13.0**：`coil-compose-core-3.7.0.module` 的 `metadataApiElements` 变体硬要
   `org.jetbrains.compose.foundation:foundation 1.13.0`（3.6.3 只要 1.12.0）。本仓原 `compose-bom
   2026.09.00` → compose 1.12.1。换成 `2026.11.01`（compose 1.13.0 / material3 1.5.0）正好满足。
   `2026.12.00` 是 1.13.1，也可用，没选。
2. **compileSdk 必须 37.1**：这一条最初完全没在账面上。coil 3.7.0 的 AAR metadata 要求
   `compileSdk 37.1+`，本仓 `compileSdk 37`（= android-37.0）会在 `checkUniversalDebugAarMetadata`
   阶段报 14 条 issue 直接失败。本地 `D:\Android\Sdk\platforms\android-37.1` 已装，无需下载。
3. **material3 1.5.0 改了 `Slider` 签名**：受控 `value` 版不再接受 `thumb`/`track`，只认
   `state: SliderState`。全仓受影响 **3 个文件、15 条错误**：
   `ui/player/MediaScrubber.kt:34`、`ui/shortdrama/ShortDramaStyle.kt:365`、`ui/trailer/TrailerTimeline.kt:49`。
   新签名（javap 实测）：`SliderState(value, steps, trackRange)`、`rememberSliderState(float, int, range)`、
   `Slider(state, onValueChange, …, thumb: @Composable (SliderState)->Unit, track: @Composable (SliderState)->Unit)`。
   注意 **`track` 的 lambda 旧新都收 `SliderState`，`track = { state -> … }` 原样不用改**。

### 三、`compileSdk 37.1` 的正确写法（踩过）

`compileSdk 37.1` **不被 AGP 9.3 接受**：Groovy 把它当 double，AGP 报「does not specify `compileSdk`」。
`compileSdkVersion "android-37.1"` 才被认。本轮只改了 `app-mobile`，`core`/`player`/`pyramid`/`quickjs`
保持 `compileSdk 37`——library 模块低于 consumer 是允许的，构建与单测都过了，不必一起抬。

### 四、3 个文件的迁移手法（统一）

```kotlin
val sliderState = rememberSliderState(fraction, 0, 0f..1f)
SideEffect { if (sliderState.value != fraction) sliderState.value = fraction }
Slider(state = sliderState, …)   // 其余参数（colors / track / thumb / onValueChangeFinished）不动
```

`SideEffect` 那行是为了让"播放时钟推进"能反向写回滑块；拖动期间外部值与 `pending` 是同一个值，
不会和用户输入打架。`valueRange` 参数并入 `rememberSliderState` 的 `trackRange`。

### 五、**决定性发现：旧 ui 插件会被启动校验直接拒掉**

这是本轮最有价值的一条，也把"ui 必须与本体同批"从经验升级成机制：

- 装新本体（compose 1.13）**保留旧的 ui 插件**（5825538B，compose 1.12.1 编译）→ 冷启
  `E CapabilityBootstrap: Rejected installed plugin ui`
  `java.lang.IllegalArgumentException: 插件需要的本体接口不可用，请更新此插件或本体`
  栈：`PluginCompatibility.checkSymbols(SourceFile:61)` ← `check(:34)` ←
  `PluginPackageInstaller.validate(:222)` ← `CapabilityBootstrap.install(:186)` ←
  `MobileApp.attachBaseContext(:44)`
- 界面随之显示「**界面插件未就绪**／插件需要的本体接口不可用，请更新此插件或本体」，
  下面一行还写清了恢复路径：「到插件市场安装或更新与本体同版本的界面插件后，重开应用即可恢复」。
- 换成同批编译的新 ui 插件（5828851B）→ 再冷启，`Rejected` 消失、首页正常渲染。

**为什么是符号而不是 api 号**：`PluginCompatibility.check` 有两道关——`apis[id] == pluginApi`
（版本号相等）和 `checkSymbols(plugin.imports.host, host.exports)`（逐符号比对）。compose 升级改了
宿主对外导出的 compose 类签名，ui 插件的 `imports.host` 里旧签名就找不到了，于是栽在第二道。
也就是说：**不抬 `apis.ui` 也拦得住**，抬 `apis.ui`→2 的意义只是把报错换成更准确的
「此插件接口版本不受本体支持」。所以 #9 里的"协议迁移"是**语义整理**，不是"让 coil 进得来"的前置。

### 六、扩展插件完全无感（同一份日志里的另一半）

同一段冷启日志：
`I CapabilityBootstrap: Loaded [node, media3, python, java, ui, host, quickjs, ijk] in 2735 ms (cache hits 7, rebuilt 1; …)`

`rebuilt 1` 就是 ui，其余 6 个直接命中缓存。真机上的 audio 1.0.3 / comic 1.0.30 / novel 1.0.30
全是**改前二进制**（`reading.ui` 那根尾巴已经用垫片法切过，符号集合未变），一个都没被拒。
**结论：这批的连带成本只落在 ui 插件上，扩展不必重发。**

### 七、验证数据（本次实测，全绿）

| 环节 | 结果 |
|---|---|
| `:app-mobile:compileUniversalDebugKotlin` | 4m15s，0 错误，193 警告 |
| `:app-mobile:testUniversalDebugUnitTest` | 3m8s，**66 类 / 374 例 / 0 失败 / 0 错误** |
| `:app-mobile:assembleUniversalRelease` | 8m33s 成功，APK **17537436B**（旧 17283264B，+254KB） |
| `:app-mobile:testIndependentPluginBoundary` | 通过 |
| `tools/ci/check-consistency.py` | 通过 |
| ui 插件产物 | arm64 5828851B（旧 5825538B） |

真机（`f8ebca71` / Android 16 / API 36）逐项点过：

- 冷启首页正常（雪梨4K 源 20 部内容在）
- 详情页正常；TMDB 未匹配弹窗 → 跳过 → 正常进详情
- **播放器进度条拖动生效**：`00:01/03:46` → 拖到约 1/3 → `02:35/07:46`，seek 落地、画面切到长版片源
- 设置页正常（接口配置 / AI 字幕「已关闭」/ 弹幕外观 全部在位）
- 短剧页正常（竖屏短剧播放、推荐/剧场/百度短剧/历史 tab 齐全）
- 全程无 `FATAL EXCEPTION` / `NoSuchMethodError` / `NoClassDefFoundError` / `VerifyError`

证据：`C:\Users\Administrator\Doubao\chats\2026-12-31\1.0.55-compose1.13-验收证据\`（7 张）

### 八、要落地必须同批做的动作（顺序不能乱）

1. `apis.ui` 抬到 2（`tools/plugin-api/versions.json` 的 `plugins.ui.api`）——语义整理，与升级同批
2. `versionName` 出 **1.0.55**（1.0.54 含数字 4 不合规）
3. **APK + ui 插件必须同一批装**：只换本体 = 界面"插件未就绪"；只换 ui 插件 = 符号反向不匹配
4. 发版后市场收录（workflow `466761238`）+ 验收单 `acceptance-1.0.55.json`

### 九、没验到的（如实记）

- `trailer/TrailerTimeline.kt` 的三段绘制**没在真机点开过**：预览页入口依赖特定内容源的预告片，
  本轮首页内容没有。逻辑上是与 `MediaScrubber` 同一套迁移，且编译期类型全对，风险低。
- `shortdrama/ShortDramaStyle.kt` 的细滑块**没单独点开过**：短剧页正常播放，但这个样式面板的
  Slider 是另一处调用，未逐一触发。
- coil 3.7.0 的**实际加载行为**（图片解码、SVG/GIF、网络加载）只验到"首页海报正常显示"这一层，
  没有逐格式压测。

### 十、当前状态与下一步

改动落在 `experiment/compose-1.13-coil-3.7` 分支（4 个文件：`app-mobile/build.gradle` +
3 个 Slider 迁移）。**未提交进 main，未发版**——因为一旦合入，所有用户的 ui 插件必须同步更新，
否则界面打不开，这是发版决策而不是代码决策。

真机现在是"1.0.53 的版本号 + compose 1.13 的实际内容"，属于实验态，不要在这个状态上录验收单。
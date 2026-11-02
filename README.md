# Koreplay

> [!CAUTION]
> **本项目以 GNU Affero General Public License v3.0（AGPL-3.0）授权。修改、打包、二次分发或以网络服务方式提供本项目及其衍生作品，必须完整履行 AGPL-3.0 的全部义务。**
>
> 分发本项目（含编译后的 APK、改名版本及任何衍生作品）时，须同时满足以下要求，缺一不可：
>
> 1. **保留声明**：完整保留 [LICENSE](LICENSE)、[NOTICE](NOTICE) 以及源码中的版权、作者与来源标注，不得删除、隐藏、替换或改写。
> 2. **提供源码**：随分发提供完整的对应源码，或提供有效的书面获取方式；源码须包含你所作的全部修改。
> 3. **网络服务条款**：以网络服务形式向他人提供本软件功能时，须向该服务的使用者提供获取对应源码的途径。
> 4. **标明改动**：对原作的修改须明确标注，修改内容与时间应可追溯。
> 5. **同许可分发**：衍生作品整体仍须以 AGPL-3.0 授权，不得附加额外限制，不得转为闭源许可或私有分发。
> 6. **上游权利**：TV 端代码来自 [TVBoxOS](https://github.com/q215613905/TVBoxOS)，版权归上游作者及贡献者所有，分发时须一并保留其版权与许可声明。
> 7. **第三方组件**：ExoPlayer、IjkPlayer、doikki、QuickJS、Chaquopy、Node.js 等组件遵循各自许可，须同时履行相应义务。
>
> 仅在自有设备上自行编译使用，不构成分发。修改版不得使用 Koreplay 名称、图标或发布渠道暗示其为官方版本；本项目的官方发布仅以本仓库为准。对许可适用范围存疑时，应先取得权利人书面许可再行分发。未按上述要求实施的打包与再分发行为由实施者自行承担全部法律责任，本项目不予认可。

**基于 TVBoxOS 的 Android 原生移动客户端，仓库保留上游 TV 端。**

Koreplay 的开发工作聚焦于 Android 手机与平板：使用 Kotlin 与 Jetpack Compose 构建原生触控界面，复用 TVBoxOS 的接口协议、站源扩展和播放组件，并集成应用内 Node.js 运行时。

> [!IMPORTANT]
> **TV 端沿用上游 TVBoxOS，我们未对 TV 端的功能、界面和交互做任何修改。**
>
> 本文介绍的 TV 端能力均来自上游项目，归原作者及贡献者所有。Koreplay 的新增开发集中在移动端及其配套适配，不将上游 TV 端能力作为本项目的原创成果。

<p>
  <img src="https://img.shields.io/badge/platform-Android%20TV%20%7C%20Android-3ddc84" alt="平台：Android TV 与 Android">
  <img src="https://img.shields.io/badge/UI-Views%20%7C%20Jetpack%20Compose-4285f4" alt="界面：Views 与 Jetpack Compose">
  <img src="https://img.shields.io/badge/license-AGPL--3.0-blue" alt="许可证：AGPL-3.0">
</p>

## 免责声明

> [!WARNING]
> **使用前请阅读：本项目仅提供媒体客户端、协议适配与播放能力，不提供、托管或分发影视及直播内容，也不提供可用的影视源。**
>
> - **内容与接口来源**：点播、直播内容及播放地址均由用户自行配置的第三方接口提供。项目作者不对第三方内容、接口或服务的合法性、准确性、安全性及可用性作出保证。
> - **使用范围**：请仅接入你有权访问的内容与服务，并遵守所在地区适用法律及相关服务条款。不得利用本项目侵犯他人著作权或其他合法权益，也不得用于绕过 DRM、付费墙及其他访问控制。
> - **第三方风险**：第三方接口及 JAR、JavaScript、Python、Node.js 扩展由其提供者维护。使用者应自行判断其可信度，妥善保护账号与隐私，并依法承担自身使用行为产生的责任。
> - **软件保证**：本项目按现状提供，不承诺第三方接口持续可用，也不保证适配所有设备、媒体格式或扩展。软件担保与责任限制以 [LICENSE](LICENSE) 中的条款为准。

[功能与平台](#功能与平台) · [开始使用](#开始使用) · [接口与扩展](#接口与扩展) · [写源文档](#接口与扩展) · [项目架构](#项目架构) · [从源码构建](#从源码构建) · [开发与贡献](#开发与贡献) · [常见问题](#常见问题) · [项目来源与许可](#项目来源与许可)

## 功能与平台

### 媒体浏览与播放

| 能力 | 说明 |
| --- | --- |
| 站源管理 | 接口切换、多站源、分类与筛选、站内及跨源搜索 |
| 内容浏览 | 详情、播放线路、剧集选择、播放历史与收藏 |
| 播放内核 | ExoPlayer、IJK；共享播放器层包含 HLS、DASH、RTSP、RTMP 等媒体协议适配 |
| 播放控制 | 倍速、画面比例、音轨、字幕、弹幕、外部播放器与 DLNA 投屏入口 |
| 直播 | 直播接口、频道分组与线路切换；节目单与回看依赖接口提供对应数据 |
| 扩展运行 | JSON/XML 接口、JAR 爬虫、QuickJS 脚本、可选 Python 运行时；移动端另提供 Node.js 宿主 |

媒体格式的实际可播性取决于所选内核、设备解码能力与接口返回的数据。共享播放器和协议代码不代表两个客户端已接入全部相同功能。

### 客户端差异

| 维度 | TV 客户端 | 移动客户端 |
| --- | --- | --- |
| 开发归属 | 沿用上游 TVBoxOS，功能、界面与交互未修改 | 本项目开发的原生移动端与配套适配 |
| 使用场景 | Android TV、电视盒子、大屏遥控器操作 | Android 手机与平板、触控操作 |
| 界面实现 | Android Views、焦点与遥控器导航 | Kotlin、Jetpack Compose、Material 3 |
| 配置入口 | 设置 → 配置地址 | 设置 → 接口配置；直播有独立配置入口 |
| 普通接口与脚本 | JSON/XML、JAR、QuickJS；Python 按构建变体启用 | JSON/XML、JAR、QuickJS；Python 按构建变体启用 |
| 内嵌 Node.js | 未集成移动端 Node.js 宿主 | 接口识别、运行文件管理、本地服务与配置页面 |
| 网页解析 | 保留 WebView 解析流程 | 当前点播流程尚未接入 `parse=1` 网页解析 |
| 平台能力 | TV 播放控制与专用原生组件 | 画中画、后台播放、主题与壁纸、可配置的 TMDB 元数据 |

移动端 APK 会剔除 TV 专用的 P2P 与迅雷原生库。需要这些组件或网页解析的接口，应结合客户端能力选择使用方式。

## 开始使用

### 1. 选择客户端与构建变体

电视和盒子使用 `app-tv`，手机和平板使用 `app-mobile`。移动端最低 Android 8.0（API 26）；TV 端最低版本随变体变化，见[构建变体](#构建变体)。

- **普通接口、JAR 或 JavaScript 站源**：选择 `java` 系列。
- **需要 Python 站源**：选择 `python` 系列，它在普通能力基础上增加 Python 运行时。
- **需要应用内 Node.js**：选择移动客户端；Node.js 不要求启用 Python 变体。
- **设备架构**：`32` 对应 ARM32，`64` 对应 ARM64，无数字后缀同时打包两种 ARM ABI。

构建变体中的 `java` 是运行时组合名称，仍包含 QuickJS；移动端的 `java` 变体也包含 Node.js。首次本地开发可按[构建 Debug 包](#构建-debug-包)生成安装包。

### 2. 添加自己的接口

**移动端**：打开「设置 → 接口配置」，点击右上角「新增接口」，填写线路名称与接口链接，保存后选择该接口。普通配置和 Node.js 接口使用同一个列表管理。直播订阅从「设置 → 直播配置」添加。

**TV 端**：打开设置页的「配置地址」，在「点播」输入框填写配置链接；需要独立直播配置时填写「直播」输入框。确认后由应用重新加载配置。

### 3. 选择站源并播放

配置加载完成后，选择站源、分类或搜索结果，进入详情页选择线路与剧集。直播则在频道列表中选择分组和频道。首次排查接口时，先确认站源列表能正常加载，再验证分类、详情与播放，便于区分配置、站源和媒体地址问题。

## 接口与扩展

> [!TIP]
> **移动端自有的写源扩展已单独成文，接入前请先阅读对应文档：**
>
> | 扩展能力 | 对应文档 |
> | --- | --- |
> | 详情页选集副标题与剧照、线路关联详情 | **[选集增强字段（点击查看）](docs/source-protocol/选集增强字段.md)** |
> | 图文与视频一体的详情页 | **[图文视频详情（点击查看）](docs/source-protocol/图文视频详情.md)** |
> | 短剧页签的剧场、分类、详情与播放 | **[短剧源协议（点击查看）](docs/source-protocol/短剧源协议.md)** |
> | 短剧评论、弹幕、剧评与影人数据 | **[短剧详情扩展与互动（点击查看）](docs/source-protocol/短剧详情扩展与互动.md)** |
> | HTTP 直连短剧源（`type=4`）的完整请求与返回 | **[短剧 HTTP 接口协议（点击查看）](docs/source-protocol/短剧HTTP接口协议.md)** |

### TVBox 风格配置

配置文件描述站源及其扩展参数。以下为单个 JSON 站源的最小结构；`example.com` 是占位地址，需要替换为你自己的服务。应用的「接口链接」应指向这份配置文件，`sites[].api` 才是站源的服务入口。

```json
{
  "sites": [
    {
      "key": "example",
      "name": "示例站源",
      "type": 1,
      "api": "https://example.com/api.php/provide/vod/"
    }
  ]
}
```

| 字段 | 用途 |
| --- | --- |
| `sites` | 站源列表；每项需包含 `key`、`type`、`api`，`name` 用于显示 |
| `sites[].type` | 站源类型，例如 `0` 为 XML 接口、`1` 为 JSON 接口 |
| `sites[].ext` / `sites[].jar` | 站源扩展参数与站源指定的 JAR |
| `spider` | 配置级 JAR 爬虫入口 |
| `parses` / `flags` | 播放解析服务及适用线路标识，是否执行取决于客户端播放流程 |
| `lives` | 直播配置；不使用直播时可省略 |
| `rules` | 媒体嗅探、匹配及过滤规则 |
| `doh` | DNS over HTTPS 配置 |

示例只包含必要字段。当前解析器在处理 `lives` 时会读取选中的配置项，因此无直播配置时应省略该字段，不要填入空数组。

字段处理以 [ApiConfig.java](core/src/main/java/com/github/tvbox/osc/api/ApiConfig.java) 为准，内容接口的请求与结果适配见 [SourceViewModel.java](core/src/main/java/com/github/tvbox/osc/viewmodel/SourceViewModel.java)。

### 扩展运行时

| 扩展方式 | 承载位置 | 使用条件 |
| --- | --- | --- |
| JAR 爬虫 | `core` 的 Spider 加载与调用机制 | 站源提供兼容的 JAR 和入口配置 |
| JavaScript | `quickjs` 与 `core` 脚本桥接 | 使用兼容的 QuickJS 站源协议 |
| Python | `pyramid` 与 `core/src/python` | 安装 `python`、`python32` 或 `python64` 变体 |
| Node.js | `app-mobile` 的原生桥与运行服务 | 使用符合应用约定的 Node 接口入口 |

QuickJS 站源与 Node.js 接口使用不同的加载流程，不能仅凭 `.js` 文件扩展名互换。移动端还提供自定义站源与本地 `.py` / `.js` 文件导入入口；导入 Python 脚本仍要求 APK 含 Python 运行时。

移动端在上述标准协议之外补充了若干自有写源字段与短剧协议，均以独立文档约定：[选集增强字段](docs/source-protocol/选集增强字段.md)、[图文视频详情](docs/source-protocol/图文视频详情.md)、[短剧源协议](docs/source-protocol/短剧源协议.md)、[短剧详情扩展与互动](docs/source-protocol/短剧详情扩展与互动.md)。这些字段由移动端解析，TV 端忽略。

### 移动端 Node.js 接口

远程 Node 接口通过以 `index.js.md5` 结尾的地址识别，识别时忽略查询参数与片段。例如：

```text
https://example.com/node/index.js.md5
```

选择接口后，应用会校验并按需下载同目录下的 `index.js`，准备配置和运行文件，启动本地服务，再将返回的站源接入首页。接口的配置页面通过应用内 WebView 打开。

运行文件按接口分别缓存，支持缓存时长设置与清理；默认在启动时检查远端 MD5。源码入口为 [app-mobile/.../node](app-mobile/src/main/java/com/github/tvbox/osc/mobile/node)，运行脚本位于 [assets/nodejs](app-mobile/src/main/assets/nodejs)。

## 项目架构

客户端负责平台交互，`core` 统一处理配置、站源与媒体数据，播放内核和脚本运行时由独立模块提供。移动端 Node.js 宿主属于 `app-mobile`，通过站源适配接入共享核心。

```mermaid
flowchart TB
    TV["app-tv · 大屏与遥控器交互"] --> CORE["core · 配置、站源、数据与播放编排"]
    MOBILE["app-mobile · Compose 触控界面"] --> CORE
    CORE --> PLAYER["player · ExoPlayer / IJK"]
    CORE --> JS["quickjs · JavaScript 运行时"]
    CORE -. "python 系列变体" .-> PY["pyramid · Python 运行时"]
    MOBILE --> NODE["内嵌 Node.js · 原生桥与本地服务"]
```

| 目录 | 职责与开发入口 |
| --- | --- |
| [app-tv/](app-tv) | 上游 TVBoxOS 客户端，保留原有页面、焦点导航、播放控制与遥控器交互 |
| [app-mobile/](app-mobile) | Compose 页面、界面状态与 ViewModel、移动播放会话、Node.js 宿主 |
| [core/](core) | 配置解析、站源调用、内容模型、历史与收藏存储、共享直播与 DLNA 等组件 |
| [player/](player) | 播放器抽象、渲染视图、ExoPlayer 与 IJK 实现 |
| [quickjs/](quickjs) | QuickJS 封装与 JavaScript 调用桥 |
| [pyramid/](pyramid) | Chaquopy 集成、Python 运行文件与依赖 |
| [tools/](tools) | Node 构建、运行时测试、设备截图与发布包归档脚本 |

`core/src/normal` 提供不带 Python 的实现，`core/src/python` 提供 Python 桥接；Gradle 按所选变体切换源码与依赖。调整共享协议或播放器时，需要同时考虑两个客户端的调用路径。

## 从源码构建

### 环境准备

从仓库根目录执行构建，使用项目附带的 Gradle Wrapper。下表对应当前仓库配置；插件版本分别由 [build.gradle](build.gradle) 与 [gradle-wrapper.properties](gradle/wrapper/gradle-wrapper.properties) 管理。

| 工具 | 配置与要求 |
| --- | --- |
| JDK | 通过 Android Studio 的 Gradle JDK 或 `JAVA_HOME` 配置；打包脚本提供 JBR 17 回退路径，Java 源码编译目标为 11 |
| Android SDK | 所有模块 `compileSdk = 37`，需要安装对应 SDK Platform |
| Gradle / AGP | Wrapper `9.6.0` / Android Gradle Plugin `9.3.0` |
| Kotlin / Compose 编译插件 | `2.4.21`，由根构建脚本声明 |
| NDK / CMake | 构建移动端 Node 原生桥需要 NDK 与 CMake `3.22.1`；项目未显式锁定 NDK 版本 |
| Python | 仅 Python 变体需要宿主解释器及 Python 依赖；Chaquopy 插件为 `17.0.0` |
| 桌面 Node.js | 运行 `tools` 中的 Node 测试或维护脚本时需要；普通 APK 构建使用仓库内预编译运行库 |

用 Android Studio 打开仓库根目录，完成 SDK 配置；命令行环境也可以在根目录的 `local.properties` 中设置本机 SDK 路径：

```properties
sdk.dir=C:/Android/Sdk
```

将示例路径替换为实际安装位置，并确认 Gradle 使用的 JDK。首次构建需要下载 Wrapper、Maven 依赖及所选变体的相关依赖。

以下命令使用 **Windows PowerShell**。macOS / Linux 将 `.\gradlew.bat` 替换为 `./gradlew`，并按本机环境调整路径。

### 构建 Debug 包

选择与你的测试设备 ABI 对应的变体。以下示例面向 ARM64：

```powershell
# 手机和平板
.\gradlew.bat :app-mobile:assembleJava64Debug

# Android TV 与电视盒子
.\gradlew.bat :app-tv:assembleJava64Debug
```

Debug 包使用调试签名，可直接安装测试。移动端 Debug 包名为 `com.koreplay.mobile.debug`，可与正式包并存。设备已通过 ADB 连接时，也可使用 `:app-mobile:installJava64Debug` 或 `:app-tv:installJava64Debug` 直接构建并安装。

### 构建变体

两个应用模块使用相同的 `mode` 变体名称，组合规则为 `<flavor><Debug|Release>`：

| Flavor | 打包 ABI | TV minSdk | 移动端 minSdk | Python |
| --- | --- | --- | --- | --- |
| `java` | `armeabi-v7a` + `arm64-v8a` | 19 | 26 | — |
| `java32` | `armeabi-v7a` | 19 | 26 | — |
| `java64` | `arm64-v8a` | 21 | 26 | — |
| `python` | `armeabi-v7a` + `arm64-v8a` | 24 | 26 | 包含 |
| `python32` | `armeabi-v7a` | 24 | 26 | 包含 |
| `python64` | `arm64-v8a` | 24 | 26 | 包含 |

以上为应用模块声明的兼容范围；原生依赖、Python 依赖和设备能力仍需在目标变体上验证。当前应用变体仅打包 ARM ABI，请使用匹配的设备或系统镜像验证。

TV 正式包名为 `com.koreplay.tv`，`targetSdk = 28`；移动端正式包名为 `com.koreplay.mobile`，`targetSdk = 36`。`targetSdk` 与最低可安装版本是不同配置。

### Python 变体

构建 Python 变体时，显式指定本机解释器，避免使用仓库配置中的机器相关默认路径：

```powershell
.\gradlew.bat :app-mobile:assemblePython64Debug "-PpythonExe=C:/path/to/python.exe"
```

宿主解释器需要与 Chaquopy 使用的 Python 版本匹配。当前模块未显式指定目标 Python 版本，应以实际插件配置及构建诊断为准。依赖列表见 [pyramid/build.gradle](pyramid/build.gradle)；如 `jsonpath` 等依赖需要本地 wheel，可追加 `"-PpyWheelDir=C:/path/to/wheels"`。

### Release 与签名

```powershell
# TV / 移动端，包含 ARM32 与 ARM64
.\gradlew.bat :app-tv:assembleJavaRelease
.\gradlew.bat :app-mobile:assembleJavaRelease

# 移动端，仅 ARM64
.\gradlew.bat :app-mobile:assembleJava64Release
```

两个客户端均从根目录 `keystore.properties` 读取发布签名。该文件与密钥文件不应提交到仓库，配置格式如下：

```properties
storeFile=/path/to/release.jks
storePassword=YOUR_STORE_PASSWORD
keyAlias=YOUR_KEY_ALIAS
keyPassword=YOUR_KEY_PASSWORD
```

`storeFile` 可以使用绝对路径或相对仓库根目录的路径。缺少 `keystore.properties` 时仍会生成 Release APK，但产物未签名，需要完成签名后才能安装或分发。

### 在 GitHub Actions 一键发布

打开仓库 **Actions → Build and release APK → Run workflow**，选择分支后运行。每次都会并行构建手机端的以下四个 Release APK，全部通过校验后统一发布到同一个 GitHub Release。

| 安装包 | 架构 | 运行时 |
| --- | --- | --- |
| `java32` | ARM32（`armeabi-v7a`） | Java / QuickJS / Node.js |
| `java64` | ARM64（`arm64-v8a`） | Java / QuickJS / Node.js |
| `python32` | ARM32（`armeabi-v7a`） | 上述能力 + Python |
| `python64` | ARM64（`arm64-v8a`） | 上述能力 + Python |

| 参数 | 用途 |
| --- | --- |
| `tag` | 可留空，自动生成 `v<应用版本>-build.<运行序号>`；自定义标签不能与已有标签重复 |
| `prerelease` | 是否将该 Release 标记为预发布 |

工作流会使用 JDK 21、Android API 37、Build Tools 36.0.0、NDK 28.2.13676358 和 CMake 3.22.1；Python 变体另配置宿主 Python 3.10，并预先构建 `jsonpath` 的通用 wheel。流程执行真正的 Release 构建及压缩，验证 APK 签名、包名、版本、ABI、Python 运行时及非 Debug 状态，再核对四个包的签名和版本一致。任意一个包失败都不会发布不完整的 Release。

四个 APK 使用同一套发布签名。APK 同时保存在 Actions Artifacts（14 天）与 Release；Release 另附对应源码 ZIP、`LICENSE`、`NOTICE`、构建信息及 `SHA256SUMS`。

首次配置或将仓库 Fork 到其他账号时，在 **Settings → Secrets and variables → Actions** 添加以下仓库 Secrets：

| Secret | 内容 |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | 发布 keystore 文件的 Base64 内容 |
| `ANDROID_KEYSTORE_PASSWORD` | keystore 密码 |
| `ANDROID_KEY_ALIAS` | 签名密钥别名 |
| `ANDROID_KEY_PASSWORD` | 签名密钥密码 |

同一个应用应长期使用同一套签名密钥，并在仓库外备份密钥和密码，以便后续版本覆盖安装。缺少签名配置时工作流会明确失败；密钥仅在构建期间恢复到运行器临时目录，任务结束后清理，不会进入构建产物或 Release。

标签只用于标识一次发布，不会修改 Gradle 中的 `versionName` 和 `versionCode`。发布新版前应在对应应用的 `build.gradle` 中更新这两个值。构建失败时不会发布 Release，修复后可重新运行；已有发布不会被覆盖。

### 构建产物与原生运行库

| 客户端 | APK 输出位置 |
| --- | --- |
| TV | `app-tv/build/outputs/apk/<flavor>/<buildType>/Koreplay_<buildType>-<flavor>.apk` |
| 移动端 | `app-mobile/build/outputs/apk/<flavor>/<buildType>/Koreplay_Mobile_<buildType>-<flavor>.apk` |

[tools/package-py64.ps1](tools/package-py64.ps1) 可构建移动端 `python64Release`，并将产物按版本与架构归档到 `dist/`；支持 `-JavaHome` 指定 JDK、`-NoBuild` 仅归档已有产物。

移动端打包的 `libnode.so` 位于 `app-mobile/src/main/jniLibs/`，已随仓库提供。普通应用构建只需编译原生桥，无需自行编译 Node。当前 ARM64 库移除了 ICU，依赖 `Intl` 的脚本需要相应运行库支持；备用完整 ICU 库及替换说明见 [prebuilt/libnode/README.md](app-mobile/prebuilt/libnode/README.md)。自建脚本为 [tools/build-libnode.sh](tools/build-libnode.sh)，面向 Linux / WSL。

## 开发与贡献

### 验证入口

按改动涉及的模块与 ABI 选择任务，下面以双 ARM ABI 的 `javaDebug` 为例：

```powershell
# 移动端 Kotlin 编译检查
.\gradlew.bat :app-mobile:compileJavaDebugKotlin

# 两端 APK 构建
.\gradlew.bat :app-mobile:assembleJavaDebug :app-tv:assembleJavaDebug

# 移动端设备测试，需要连接兼容的 Android 设备
.\gradlew.bat :app-mobile:connectedJavaDebugAndroidTest

# Node 运行时缓存测试，在桌面 Node.js 环境执行
node --test tools/node-runtime-cache.test.cjs
```

现有设备测试位于 [app-mobile/src/androidTest](app-mobile/src/androidTest)，覆盖详情数据与滚动、内容链接、文章详情，以及 Node 集成、配置导航和冷启动。Node 测试覆盖启动 HTTP 缓存、缓存失效、敏感请求绕过与脚本字节码缓存。自动化测试之外，播放、遥控器焦点、音轨、字幕和投屏等能力仍应在目标设备上验证。

### 提交改动

- **定位模块**：平台交互放在对应客户端；共享协议、数据与播放器改动应验证两端调用路径。Python 或 JNI 改动还需验证受影响的运行时与 ABI。
- **说明行为**：Issue 提供复现步骤、预期与实际结果、客户端、Android 版本、ABI、构建变体及版本或提交号。
- **给出证据**：Pull Request 说明改动原因、影响范围和实际执行的验证；界面改动附目标设备截图。
- **保护私密信息**：提交日志、配置或复现样例前，移除账号、Cookie、Token、私有接口地址和签名信息。

项目不接受用于绕过 DRM、付费墙或其他访问控制的改动。

## 常见问题

| 现象 | 排查方向 |
| --- | --- |
| 配置添加后没有站源 | 确认链接返回配置 JSON，且 `sites` 包含有效的 `key`、`type`、`api`；检查接口是否需要认证 |
| 提示“这一集需要网页解析，暂未接入” | 移动端当前未接入 `parse=1` 流程；确认站源能否返回可直接播放的地址 |
| Python 站源无法运行 | 确认安装的是 `python` 系列 APK；导入脚本不会为 `java` 变体补装 Python 运行时 |
| Node 接口未被识别或启动失败 | 检查入口是否为 `index.js.md5`，以及同目录的 `index.js`、认证和网络；查看应用显示的准备或启动错误 |
| ARM64 Node 脚本依赖 `Intl` | 当前打包库不含 ICU，按运行库说明评估切换完整 ICU 版本 |
| Release APK 无法安装 | 检查发布签名、设备 ABI、最低系统版本，以及是否与已安装包的签名冲突 |
| Python 构建失败 | 检查 `pythonExe`、Chaquopy 对应版本与依赖 wheel，必要时通过 `pyWheelDir` 提供本地依赖 |

## 项目来源与许可

Koreplay 复用了 [TVBoxOS](https://github.com/q215613905/TVBoxOS) 的协议、数据模型、扩展机制和播放相关实现。**TV 端沿用上游，本项目未修改其功能、界面和交互；相关成果归上游原作者及贡献者所有。** 本项目的开发工作包括原生移动客户端、为移动端接入所需的共享核心适配，以及配套构建与测试。

移动端的内容组织与交互设计参考作者的 Flutter 客户端 PeekPro。PeekPro 源码不在本仓库内，也不属于本仓库的授权范围。

本项目采用 **GNU Affero General Public License v3.0**，完整条款见 [LICENSE](LICENSE)，来源与版权说明见 [NOTICE](NOTICE)。ExoPlayer、IjkPlayer、doikki、QuickJS、Chaquopy 等第三方组件遵循各自许可证。

使用和分发本项目时，请遵守适用法律、接口服务条款及相关开源许可证。

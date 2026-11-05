# Koreplay

> 面向 Android 手机、平板与电视设备的媒体客户端。移动端采用可独立更新的本体与插件：本体统一支持 ARM32 和 ARM64，界面、运行时与播放组件按需安装。

[![平台](https://img.shields.io/badge/platform-Android%20%7C%20Android%20TV-3ddc84)](#功能与平台)
[![移动端界面](https://img.shields.io/badge/mobile-Kotlin%20%7C%20Compose-4285f4)](#功能与平台)
[![许可证](https://img.shields.io/badge/license-AGPL--3.0-blue)](LICENSE)

**Koreplay 是一个用于连接用户自有媒体接口并浏览、播放其内容的客户端。** 项目不自带影视源或媒体内容。移动端由本项目持续开发；TV 端保留 TVBoxOS 上游界面与交互，主要复用其既有实现。

> [!CAUTION]
> **本项目只提供客户端软件、协议适配与播放能力，不提供、托管或分发影视及直播内容，也不提供可用的影视源。** 内容、播放地址与第三方接口由用户自行配置。请只接入你有权访问的服务，并遵守当地法律和服务条款；不得使用本项目绕过 DRM、付费墙或其他访问控制。
>
> 第三方接口、JAR、JavaScript、Python、Node.js 扩展及其返回内容由各自提供者负责。使用前请自行判断可信度，并妥善保护账号、Cookie 和隐私信息。本项目按现状提供，不承诺第三方服务或所有设备、媒体格式持续可用。

> [!CAUTION]
> **本项目以 GNU Affero General Public License v3.0（AGPL-3.0）授权。** 修改、打包、二次分发，或以网络服务方式向他人提供本项目及其衍生作品时，请先阅读并完整遵守 [LICENSE](LICENSE) 的适用条款。
>
> 分发编译后的 APK、改名版本或衍生作品时，应保留许可证、[NOTICE](NOTICE) 及源码中的版权和来源声明；提供与所分发版本对应的完整源码（包括你的修改）；明确标记改动；并遵守 AGPL-3.0 对衍生作品和网络服务的源码提供要求。TV 端代码来自上游 [TVBoxOS](https://github.com/q215613905/TVBoxOS)，分发时还须保留上游适用的版权和许可声明。ExoPlayer、IjkPlayer、QuickJS、Chaquopy、Node.js 等第三方组件另有各自许可证。
>
> 修改版不得使用 Koreplay 名称、图标或官方发布渠道暗示其为官方版本。官方版本仅以本仓库关联的发布渠道为准。以上为项目提示，不替代对许可证原文及具体分发情形的审查。

> [!IMPORTANT]
> **TV 端沿用上游 TVBoxOS；本项目没有修改其功能、界面与交互。** Koreplay 的主要新增开发集中在 Android 移动端、插件化运行架构及为移动端所需的共享核心适配。上游 TV 端成果归原作者与贡献者所有。

[下载与版本](#下载与版本) · [功能与平台](#功能与平台) · [开始使用](#开始使用) · [接口与扩展](#接口与扩展) · [项目架构](#项目架构) · [构建与发布](#构建与发布) · [开发与贡献](#开发与贡献) · [常见问题](#常见问题) · [项目来源与许可](#项目来源与许可)

## 下载与版本

官方产品页：[Koreplay 官方下载与版本目录](https://ingriddaleusag-dotcom.github.io/Koreplay-site/)

移动端安装包由私有 GitHub Release 托管。公开产品页会显示最新本体和插件版本，但下载文件需要 Koreplay 仓库访问权限，并使用有权限的 GitHub 账号登录。没有仓库权限的访客可以浏览产品页，不能直接取得安装包。

移动端本体只有一个通用包，同时支持 ARM32（`armeabi-v7a`）和 ARM64（`arm64-v8a`）。界面、Java、Python、Node.js、QuickJS、Media3 和 IJK 各自作为独立插件发布；插件再按 ARM32、ARM64 分包。用户根据设备架构选择所需插件。每个组件维护自己的版本，更新本体通常不要求重装插件；只有实际变化的本体或插件才会出现在增量 Release 中。

## 功能与平台

### 媒体浏览与播放

| 能力 | 说明 |
| --- | --- |
| 站源与接口 | 管理用户自己的接口，浏览分类、搜索内容、查看详情与播放线路 |
| 播放 | 可安装 Media3（ExoPlayer）或 IJK 播放组件；实际能力取决于所选组件、设备解码能力和接口返回数据 |
| 扩展运行 | 支持 TVBox 风格 JSON/XML 配置、JAR 爬虫、QuickJS、可选 Python，以及移动端 Node.js 接口 |
| 移动端体验 | Kotlin 与 Jetpack Compose 原生触控界面；包含主题、播放及移动设备适配功能 |
| TV 端 | 沿用上游 TVBoxOS 的大屏界面、遥控器焦点导航与交互 |

客户端能力并不完全相同。移动端尚未接入 TV 端的所有流程，例如部分 `parse=1` 网页解析配置；请按目标客户端验证接口。

### 独立插件

| 插件 | 用途 |
| --- | --- |
| 界面（UI） | 提供移动端主界面 |
| Java | 提供 Java/JAR 扩展运行能力 |
| Python | 提供 Python 站源运行环境 |
| Node.js | 提供移动端 Node 接口运行服务 |
| QuickJS | 提供 QuickJS 脚本运行能力 |
| Media3 | 提供 Media3 / ExoPlayer 播放能力 |
| IJK | 提供 IJK 播放能力 |

插件在应用的插件管理中安装或更新。Android 原生 APK 本体本身不按 32/64 位拆分；按架构区分的是插件包。正式插件经过签名与完整性校验，并与本体接口版本进行兼容性检查。

## 开始使用

1. 从官方产品页获取移动端本体并安装。
2. 首次只有本体时，应用会以轻量文件管理界面启动；从隐藏的插件管理入口安装界面插件后即可进入常规主界面。
3. 在插件管理中，根据设备 ABI 安装需要的运行时和播放组件。常见接口扩展需要 Java/QuickJS；Python 站源需要 Python；Node 接口需要 Node.js；播放组件按使用需要选择。
4. 在移动端「设置 → 接口配置」添加你自己的配置地址，选择站源后浏览内容。直播接口在「设置 → 直播配置」管理。

TV 端使用上游的配置入口与交互方式。初次排查接口时，先确认配置加载和站源列表正常，再检查分类、详情及媒体地址。

## 接口与扩展

### TVBox 风格配置

配置文件描述站源及其扩展参数。下面是一个最小 JSON 示例；`example.com` 是占位地址，应替换成你自己的配置与服务地址。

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

`sites[].type` 常见值包括 `0`（XML）和 `1`（JSON）；`ext`、`jar` 可传递扩展参数，`spider` 可指定配置级 JAR 爬虫，`parses`、`flags` 描述播放解析服务与线路标识。直播配置使用 `lives`，媒体嗅探规则使用 `rules`，DoH 配置使用 `doh`。无直播配置时请省略 `lives` 字段，不要传空数组。字段解析以 [ApiConfig.java](core/src/main/java/com/github/tvbox/osc/api/ApiConfig.java) 为准。

### Koreplay 移动端写源格式

除 TVBox 兼容配置外，移动端还实现了额外的详情展示、短剧与互动数据字段。这些是 Koreplay 移动端扩展协议，TV 端不会解析；请按对应协议文档接入。

| 协议 | 用途 | 文档 |
| --- | --- | --- |
| 选集增强字段 | 选集副标题、剧照与线路关联详情 | [选集增强字段](docs/source-protocol/选集增强字段.md) |
| 图文视频详情 | 图文与视频组合的详情页 | [图文视频详情](docs/source-protocol/图文视频详情.md) |
| 短剧源协议 | 短剧剧场、分类、详情与播放 | [短剧源协议](docs/source-protocol/短剧源协议.md) |
| 短剧详情扩展与互动 | 评论、弹幕、剧评与影人数据 | [短剧详情扩展与互动](docs/source-protocol/短剧详情扩展与互动.md) |
| 短剧 HTTP 接口 | `type=4` 短剧源的请求与响应格式 | [短剧 HTTP 接口协议](docs/source-protocol/短剧HTTP接口协议.md) |

### 扩展运行方式

| 类型 | 使用说明 |
| --- | --- |
| JSON / XML | 由客户端直接按配置协议请求接口 |
| JAR 爬虫 | 由 Java 插件提供运行能力，具体入口由站源配置决定 |
| QuickJS | 使用独立 QuickJS 插件；其加载协议与 Node.js 接口不同 |
| Python | 安装 Python 插件后运行兼容的 Python 站源；仅导入脚本不会自动补装运行时 |
| Node.js | 移动端专用；通过符合约定的 `index.js.md5` 入口识别并管理接口文件 |

移动端 Node.js 接口的识别、下载、缓存和配置流程见 [Node.js 接口说明](app-mobile/src/main/java/com/github/tvbox/osc/mobile/node)。本地导入 `.py` 或 `.js` 文件仍需要相应插件，文件扩展名不能决定它使用 QuickJS 还是 Node.js。

## 项目架构

```mermaid
flowchart TB
    TV["app-tv · 上游 TV 客户端"] --> CORE["core · 配置、站源、数据与播放编排"]
    MOBILE["app-mobile · 移动端宿主与 Compose"] --> CORE
    MOBILE --> UI["UI 插件"]
    CORE --> JAVA["Java / JAR 插件"]
    CORE --> JS["QuickJS 插件"]
    CORE -. "按需安装" .-> PY["Python 插件"]
    MOBILE --> NODE["Node.js 插件"]
    CORE --> MEDIA["Media3 / IJK 播放插件"]
```

| 目录 | 职责 |
| --- | --- |
| [app-mobile/](app-mobile) | 移动端宿主、Compose 界面、插件管理与 Node.js 集成 |
| [app-tv/](app-tv) | TVBoxOS 上游 TV 客户端构建模块 |
| [core/](core) | 配置解析、站源调用、数据模型及共享业务逻辑 |
| [player/](player) | 播放器抽象及 ExoPlayer / IJK 实现 |
| [quickjs/](quickjs) | QuickJS 封装与脚本桥接 |
| [pyramid/](pyramid) | Python / Chaquopy 集成 |
| [tools/](tools) | 构建、插件校验、版本管理、测试与发布脚本 |
| [docs/source-protocol/](docs/source-protocol) | 移动端自有写源协议说明 |

本体与各插件通过稳定的插件 API 协作。组件版本独立管理，插件包按 ABI 独立生成；发布工具会比较上次基线，只归档有变化的组件。

## 构建与发布

开发环境、Debug 构建、本地增量打包及 GitHub Actions 发布步骤见[开发、构建与发布说明](docs/开发构建与发布.md)。移动端本地正式打包入口为 `tools/package-mobile.ps1`；GitHub Actions 的 **Build and release APK** 工作流负责正式 Release 发布与官网版本目录同步。

## 开发与贡献

- 平台交互放在对应客户端；共享协议、数据或播放器改动应检查 TV 与移动端调用路径。
- 插件 API、接口版本或资源 ID 发生改动时，请同时检查[插件 API 维护规则](tools/plugin-api/维护说明.txt)及插件兼容性测试。
- 提交问题时请给出复现步骤、客户端、Android 版本、ABI、安装的插件及版本，并移除账号、Cookie、Token 和私有接口地址。
- 界面改动请附目标设备截图；播放、音轨、字幕、投屏和遥控器操作应在目标设备验证。
- 不接受用于绕过 DRM、付费墙或其他访问控制的改动。

## 常见问题

| 现象 | 排查方向 |
| --- | --- |
| 首次打开只看到文件管理器 | 这是尚未安装界面插件时的初始界面；通过隐藏的插件管理入口安装 UI 插件 |
| Python 站源无法运行 | 确认已安装与设备 ABI 对应的 Python 插件，并检查脚本及依赖兼容性 |
| Node 接口未识别或启动失败 | 检查 `index.js.md5` 入口、同目录 `index.js`、网络与认证，并确认 Node 插件已安装 |
| 无法播放或缺少播放内核 | 检查已安装的 Media3 / IJK 插件、接口返回地址和设备解码能力 |
| 插件提示不兼容 | 检查本体 API、插件 API 与 ABI；从官方版本目录获取对应架构的官方包 |
| Release 文件无法下载 | 安装包位于私有仓库 Release；请使用有 Koreplay 仓库权限的 GitHub 账号登录 |
| 移动端提示需要网页解析 | 移动端当前未接入部分 `parse=1` 网页解析流程；确认站源能否直接返回可播放地址 |

## 项目来源与许可

本项目基于 [TVBoxOS](https://github.com/q215613905/TVBoxOS)，复用其协议、数据模型、扩展机制和播放相关实现。TV 端保留上游实现，版权归上游原作者及贡献者。移动端的内容组织与交互设计参考作者的 Flutter 客户端 PeekPro；PeekPro 源码不在本仓库，也不属于本仓库的授权范围。

本项目采用 [GNU Affero General Public License v3.0（AGPL-3.0）](LICENSE)。来源与版权说明见 [NOTICE](NOTICE)。ExoPlayer、IjkPlayer、doikki、QuickJS、Chaquopy、Node.js 等第三方组件遵循各自许可证；分发时请一并核对相应许可和声明。

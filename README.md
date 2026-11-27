# Koreplay

面向 Android 手机与平板的 TVBox 兼容媒体客户端。Koreplay 通过用户自行配置的接口浏览和播放媒体内容，采用原生触控界面；脚本运行时、播放内核及界面均以独立插件形式提供，可分别安装与更新。

[![平台](https://img.shields.io/badge/Android-8.0%2B-3ddc84)](#安装与使用)
[![界面](https://img.shields.io/badge/UI-Kotlin%20%7C%20Compose-4285f4)](#功能概览)
[![许可证](https://img.shields.io/badge/license-AGPL--3.0-blue)](LICENSE)

**官方网站：<https://ingriddaleusag-dotcom.github.io/Koreplay-site/>**

> [!CAUTION]
> Koreplay 仅为客户端软件，不提供、托管或分发任何影视及直播内容，亦不附带可用的站源。用户应仅接入其有权访问的服务，不得利用本项目绕过 DRM、付费墙或其他访问控制措施。详见[免责声明](#免责声明)。

> [!IMPORTANT]
> **Fork 或自行编译分发前，请先把 Trakt Client ID 换成你自己的。** 源码内置的 `DEFAULT_CLIENT_ID` 属于 Koreplay 官方应用，回调地址与 App Link 使用官方网站和官方签名；沿用它会共用官方应用的 API 额度，自行签名或改包名还可能影响 App Link 自动跳转或造成回调冲突。替换步骤见[替换为自己的 Trakt 应用](#替换为自己的-trakt-应用)。

[项目概述](#项目概述) · [下载与版本](#下载与版本) · [功能概览](#功能概览) · [追更与 Trakt](#追更与-trakt) · [插件](#插件) · [插件开发](#插件开发) · [首页主题开发](#首页主题开发) · [安装与使用](#安装与使用) · [接口配置](#接口配置) · [项目结构](#项目结构) · [构建与发布](#构建与发布) · [替换为自己的 Trakt 应用](#替换为自己的-trakt-应用) · [开发规范](#开发规范) · [反馈与贡献](#反馈与贡献) · [常见问题](#常见问题) · [来源与许可](#来源与许可)

## 项目概述

Koreplay 移动端为独立开发的原生客户端，基于 Kotlin 与 Jetpack Compose 从零实现，代码、导航及插件系统均为本项目编写；界面设计与交互源自作者的 Flutter 客户端 PeekPro。Media3 播放内核基于 Google 官方源码与 FongMi 维护的 Media3 分支，不属于本项目原创。各部分的来源详见[来源与许可](#来源与许可)。客户端通过共享的 `core` 模块兼容 [TVBoxOS](https://github.com/q215613905/TVBoxOS) 的配置协议与站源生态，可接入现有 TVBox 配置；具体站源的可用性取决于协议、所需插件及设备运行环境。

在兼容既有生态的基础上，Koreplay 提供以下扩展能力：

- **插件化发行。** 本体为单一通用 APK，同时支持 ARM32 与 ARM64 架构。界面、Java、QuickJS、Python、Node.js、Media3、IJK 均为独立插件，按需安装，版本各自独立。本体升级通常无需重新安装插件；每次发布仅包含发生变更的组件。
- **移动端扩展协议。** 在 TVBox 配置之外，新增选集剧照、图文详情、短剧剧场、评论与弹幕等字段定义，并支持 Node.js 接口。
- **扩展插件。** 追剧扩展提供推荐、追更周历与剧评，追更可连接用户自己的 Trakt 账号在多设备间双向同步；Node.js 项目管理器提供本地项目导入、npm 依赖安装、进程管理与日志，按需安装。

Koreplay 面向 Android 手机与平板。电视及机顶盒设备请使用 [TVBoxOS](https://github.com/q215613905/TVBoxOS)。

## 下载与版本

[Koreplay 官方网站](https://ingriddaleusag-dotcom.github.io/Koreplay-site/)为本项目唯一的官方产品页，提供以下内容：

- **版本目录。** 列出最新发布的本体及各插件版本，按 ARM32 与 ARM64 分别给出安装包、文件大小及 SHA-256 校验值，并说明如何确认设备架构。
- **安装指引。** 说明首次安装本体、安装界面插件及按接口类型选择运行时与播放插件的步骤。
- **界面一览。** 展示首页、详情、播放、周历及设置等主要界面。
- **追更 × Trakt。** 用可交互的骨架界面演示追更周历、追更卡、播放自动标记、Trakt 账号授权与离线同步；在网址后附加 `?trakt=card` 等参数可直接打开对应界面。
- **多套页面主题。** 页面外观可在多套主题间切换，下载内容不受影响；在网址后附加 `?theme=` 参数可直接打开指定主题。

官网版本目录由 GitHub Actions 发布工作流在每次正式发布后自动同步。安装包托管在 GitHub Release，直接下载即可；官网列出的文件名、大小与 SHA-256 与发布资产一一对应。

## 功能概览

| 类别 | 功能 |
| --- | --- |
| 内容浏览 | 首页分类与筛选、搜索、详情页、多线路选集；底部导航另含推荐、周历、直播、短剧页面 |
| 播放 | 支持 Media3（ExoPlayer）与 IJK 两种内核；提供倍速、片头片尾跳过、定时关闭、画中画、后台播放及 DLNA 投屏 |
| 弹幕 | 弹幕搜索与匹配；支持自定义配色、渐变、描边与字体，可导入 TTF / OTF 字体文件 |
| 播放地址解析 | 支持 `parse=1` 网页嗅探，以及网页、JSON、插件和聚合解析器；使用接口解析列表时可切换解析线路 |
| 个性化 | 提供经典与现代两套界面风格，支持主题、深色模式与壁纸背景；播放控件提供经典与影院两种样式 |
| 首页 DIY | 在「设置 → 个性化 → 首页DIY」选用或编写 `.rfwtxt` 首页主题，按接口、站源、分类、横竖屏、深浅色与时段设置生效规则；源码可实时预览与语法检查，兼容 PeekPro 主题 |
| 导航定制 | 在「设置 → 个性化 → 底部导航栏」配置布局、材质、图标、排序、入口显隐与启动页 |
| 设备适配 | 适配横竖屏及宽屏布局；默认横屏使用侧边栏，自定义导航可选择自动适配、始终底部或宽屏侧栏 |
| 追更与 Trakt | 连接自己的 Trakt 账号后，追更列表、观看进度与播出日历多设备双向同步；提供月历式追更周历、分季集格追更卡、播放到 85% 自动标记及离线待同步队列，详见[追更与 Trakt](#追更与-trakt) |
| 备份与恢复 | 在「设置 → 服务与存储」进行本地备份与恢复，保存接口、收藏、历史与设置 |
| Node.js 项目 | 安装项目管理器扩展后，可导入本地项目、安装 npm 依赖、配置启动方式、启动与停止进程、查看日志及执行命令 |

推荐、周历由追剧扩展插件提供：装上插件后，推荐在启用推荐功能后可用；周历安装后即可使用，在「设置 → 服务与存储 → 追更与剧评」连接 Trakt 后，排期与进度多设备同步。短剧页面在当前接口包含短剧源后可用。自定义导航可隐藏这些入口，或将入口收进「更多」。

## 追更与 Trakt

追剧扩展的追更以用户自己的 [Trakt](https://trakt.tv) 账号为唯一事实来源，本机只是它的离线缓存：在 Koreplay 里追更、取消追更、看完一集都会同步回 Trakt，在 Trakt 网页或其他 Trakt 客户端里做的改动也会拉回来。换手机、重装或多设备使用时，追更列表与观看进度保持一致；不连接 Trakt 时，追更照常在本机工作。

[官网](https://ingriddaleusag-dotcom.github.io/Koreplay-site/)上的「追更 × Trakt」区块用可交互的骨架界面演示了下面这些功能，在网址后附加 `?trakt=week`、`land`、`card`、`play` 或 `acct` 可直接打开对应界面。

| 能力 | 说明 |
| --- | --- |
| 账号连接 | 在外部浏览器中完成 OAuth 2.0 授权码 + PKCE 授权，应用看不到账号密码，安装包不含 Client Secret；浏览器无法跳回时可粘贴授权链接，电视盒子等无浏览器设备可使用设备码 |
| 追更周历 | 月历标出每天的更新集数，选中日期后按剧合并显示当天更新，点集号即可标记看过；「还没看」汇总已播出但未看的剧。横屏为左侧月历、右侧当天更新的两栏布局 |
| 追更卡 | 站源详情页「追更」页签与 TMDB 详情页共用：观看进度、下一集、分季集格（点按标记看过，长按标记到该集为止）以及接下来 4 期排期 |
| 播放自动标记 | 已追更、季集号匹配成功且时长不少于 60 秒的视频，播放到 85% 时自动标记看过，连接 Trakt 时通过观看历史同步；无法确定季集号的内容不上报 |
| 同步策略 | 本地优先读写，改动进入待同步队列按顺序推送，离线时累积、联网后重放，可合并的操作先行合并；拉取前先比对 `/sync/last_activities`，只获取有变化的数据；429 仅在 `Retry-After` 秒数不超过 10 秒时等待并重试一次（缺少或无法解析时按 2 秒），超过则不自动重试；420 账号上限明确提示且不自动重试 |
| 资料与时区 | 剧名、海报、剧照与集名取自 TMDB 中文资料，Trakt 只提供 ID、追更关系与进度；Trakt 的 UTC 播出时间换算为本地时间，Trakt 无排期时以 TMDB 逐集播出日期补充 |

入口位于「设置 → 服务与存储 → 追更与剧评」。国内直连 `api.trakt.tv` 不稳定时，可在同一页面填写自建的 Trakt 中转地址。授权令牌与同步状态只保存在本机，断开连接会清除本机令牌、尝试撤销远端授权，并保留本机追更记录；完整说明见 [Trakt 接入说明](https://ingriddaleusag-dotcom.github.io/Koreplay-site/trakt/) 与[隐私政策](https://ingriddaleusag-dotcom.github.io/Koreplay-site/privacy/)。

> [!NOTE]
> Koreplay uses Trakt but is not endorsed or certified by Trakt.（Koreplay 使用 Trakt 服务，但未获得 Trakt 的背书或认证。）Trakt 功能仅用于管理用户本人的待看列表、观看记录、进度与播出日历。

## 插件

| 插件 | 适用场景 |
| --- | --- |
| 界面 | 浏览与播放所需。未安装时应用提供文件管理与插件管理入口 |
| Java | 运行 JAR 爬虫站源 |
| QuickJS | 运行 JavaScript 爬虫站源 |
| Python | 运行 Python 站源 |
| Node.js | 运行以 `index.js.md5` 为入口的 Node 接口；新版运行时还为项目管理器提供独立进程执行与内置 npm |
| Media3 | 使用 Exo 内核播放；短剧功能依赖此插件 |
| IJK | 使用 IJK 内核播放 |
| 追剧（扩展） | 追剧推荐、追更周历、详情页追更与剧评、高级配置；未安装时设置页和底部导航都没有这些入口 |
| Node.js 项目管理器（扩展，`nodeprojects`） | 导入与运行本地 Node.js 项目、安装 npm 依赖、管理进程与日志；依赖界面插件及支持项目执行 API v1 的 Node.js 运行时 |

插件按 ABI 分为 ARM32（`armeabi-v7a`）与 ARM64（`arm64-v8a`）两种安装包，须与当前应用进程架构匹配，以插件管理页面右上角显示的架构为准。官方插件均经过签名；安装时校验完整性、ABI、本体接口及已安装插件间的接口兼容性，启动时还会检查扩展依赖。插件安装或移除后，须重新启动应用方可生效。

Node.js 项目管理器的入口为「设置 → 服务与存储 → Node.js 项目」，不占底部导航。首次使用须具备支持项目执行 API v1 的本体、新版 Node.js 运行时、界面插件和 `nodeprojects` 扩展。管理器关联用户选中的本机项目原目录；项目终端为命令运行面板，不提供交互式 TTY，桌面原生模块及系统工具也不保证在 Android 上可用。完整说明见[移动端 Node.js 项目管理器](docs/移动端Node项目管理器.md)。

## 插件开发

扩展插件支持两种开发方式，共用 `MobileExtension` / `ExtensionRegistry` 公开接口。独立 SDK 仓库：[ingriddaleusag-dotcom/plugin-sdk](https://github.com/ingriddaleusag-dotcom/plugin-sdk)，提供示例工程、逐项 API 文档，以及打包与签发工具。

| 方式 | 从哪里开始 | 开发与交付 |
| --- | --- | --- |
| 独立 SDK 开发 | [plugin-sdk 快速开始](https://github.com/ingriddaleusag-dotcom/plugin-sdk/blob/main/docs/01-快速开始.md) | 使用计算器 Demo、公开 API 和配套工具，不需要完整主应用源码；独立编译待签发包，提交官方签发后安装 |
| 在主项目内开发 | [插件开发思路与架构](docs/插件开发思路与架构.md) | 在 `app-mobile/src/main/java/com/github/tvbox/osc/mobile/ext/<id>/` 编写扩展，用 Debug 包调试，再由现有项目打包脚本生成正式插件包 |

**独立开发流程：** 克隆 SDK → 修改插件身份和业务代码 → 执行 `scripts/Build-Plugin.ps1` → 提交 `<id>-<version>.unsigned.zip` → 官方在可信 SDK 中校验、加密并签发 `.koreplugin` → 用户安装并重新打开应用。开发者编译不需要官方私钥；符合现有公开接口的扩展可单独更新，无需重新打包主应用。

**项目内开发流程：** 新建 `ext/<id>/`，提供 `PluginEntry.kt` 和 `plugin.properties` → 构建 `:app-mobile:assembleUniversalDebug` 调试 → 按[插件 API 维护规则](tools/plugin-api/维护说明.txt)登记版本并校验边界 → 使用 `tools/package-mobile.ps1` 或正式发布工作流生成签发包。该方式仍受支持，不要求把现有扩展迁出主项目。

SDK 提供[公开方法逐项说明](https://github.com/ingriddaleusag-dotcom/plugin-sdk/blob/main/docs/03-公开API逐项说明.md)、[能力与边界](https://github.com/ingriddaleusag-dotcom/plugin-sdk/blob/main/docs/04-能力与边界.md)、[多插件开发组织](https://github.com/ingriddaleusag-dotcom/plugin-sdk/blob/main/docs/09-多插件开发组织.md)以及[打包、签发与安装说明](https://github.com/ingriddaleusag-dotcom/plugin-sdk/blob/main/docs/05-打包签发与安装.md)，覆盖底部/侧边 Tab、设置入口、独立页面、详情与导航等接入点。当前通用 SDK 面向扩展插件；运行时、播放内核和宿主 API 的开发仍使用主项目流程。

**Node.js 项目管理器独立工程：** 本仓库另提供 `:app-mobile:exportNodeProjectsSdk` 导出任务，默认生成 `dist/nodeprojects-sdk/`，包含管理器源码、公开 API 二进制、依赖及打包模板。开发者在导出工程中执行 `preparePlugin` 生成待签发包，再由发行方使用正式 SDK 契约校验并签发；具体步骤见 [Node.js 项目管理器 SDK 说明](tools/nodeprojects-sdk/README.md)。

两种方式生成的正式插件均须匹配宿主签名信任、ABI、接口及依赖要求。独立编译不代表可以用任意第三方证书安装，待签发 ZIP 也不能直接改名为 `.koreplugin` 安装。用户只需要兼容应用和已签发插件包，不需要源码或编译环境。

## 首页主题开发

首页主题是 RFW 文本格式（`.rfwtxt`）的声明式界面文件：壳子提供接口、站源、分类、筛选、列表、分区、TMDB 素材与沉浸取色等数据，主题决定排版并通过事件调用壳子的动作。主题可在应用内新建、导入、编辑并实时预览，也可放入 `/sdcard/Koreplay/home_themes/` 后在首页DIY中扫描载入。

完整开发说明见[首页 DIY 主题开发文档](docs/首页DIY主题开发文档.md)，内容包括：

- 语法、数据契约 `data.home` 的全部字段、事件列表与参数取值格式
- `core.widgets` 与 `peek.home` 全部组件的参数和行为
- 壳子扩展能力：组件本地状态、原地变形面板、抽屉、二级分类页、分区首页、多风格与动态取色、下拉刷新、TMDB 字段
- 生效规则与优先级、编辑器与预览、语法检查、调试方法、与 PeekPro 的兼容性及常见问题

新增内置主题须登记到 `RfwThemeStore.BUILTIN_ORDER`，并通过 `RfwThemeKitTest`；文档中的完整示例同样由该测试校验。

## 安装与使用

**系统要求：** Android 8.0 及以上版本，ARM 架构设备。

1. 通过[官方网站](https://ingriddaleusag-dotcom.github.io/Koreplay-site/)获取本体及插件，下载权限要求见[下载与版本](#下载与版本)。
2. 首次启动时，应用显示文件管理界面。长按顶部「文件管理」标题，进入插件管理。
3. 按插件管理页面右上角显示的 ABI 安装界面插件，并根据需要安装运行时、播放及扩展插件。插件只能在本应用内的插件管理页面安装：选择本地 `.koreplugin` 文件（支持多选）或填写官方下载链接，安装前会显示文件名并等待确认。其他应用通过文件打开或分享传入的插件包一律不接受。
4. 重新启动应用，进入主界面。此后可通过「设置 → 其他 → 插件管理」管理插件。
5. 在「设置 → 接口配置」中添加配置地址并选择站源。直播源在「设置 → 直播配置」中管理。

TMDB 元数据功能需在「设置 → TMDB 配置」中填写自行申请的 API Read Access Token；应用不内置共享令牌。

## 接口配置

### TVBox 配置格式

最小配置示例如下，其中 `example.com` 为占位地址，使用时应替换为实际服务地址。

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

| 字段 | 说明 |
| --- | --- |
| `sites[].type` | 站源类型：`0` 为 XML，`1` 为 JSON，`3` 为爬虫，`4` 为 HTTP 接口 |
| `ext`、`jar` | 站源扩展参数及 JAR 地址 |
| `spider` | 配置级 JAR 爬虫 |
| `parses`、`flags` | 解析服务及线路标识 |
| `lives` | 直播配置。无直播源时应省略该字段，不应设置为空数组 |
| `rules`、`doh` | 媒体嗅探规则及 DoH 服务 |

字段解析规则以 [ApiConfig.java](core/src/main/java/com/github/tvbox/osc/api/ApiConfig.java) 的实现为准。播放结果由移动端 [MobilePlayResolver.kt](app-mobile/src/main/java/com/github/tvbox/osc/mobile/data/push/MobilePlayResolver.kt) 处理：支持 `parse=1` 网页嗅探，以及 `parses` 中的网页（`type=0`）、JSON（`type=1`）、插件（`type=2/3`）和聚合（`type=4`）解析器；插件解析还需相应运行时。网页嗅探只接受 HTTP / HTTPS 地址，实际能否得到可播放地址取决于页面、解析服务和运行环境。

播放结果通过 `jx=1` 或配置中的 VIP 线路标识使用解析列表时，播放器提供「解析线路」面板，可选择默认解析、配置中的指定解析器或直连。普通直连和单纯网页嗅探不会因此显示切换入口。

### 站源运行方式

| 站源类型 | 依赖插件 | 说明 |
| --- | --- | --- |
| JSON / XML | 无 | 客户端按协议直接请求 |
| JAR 爬虫 | Java | 入口由站源配置指定 |
| JavaScript | QuickJS | 加载协议与 Node.js 接口不同 |
| Python | Python | 导入 `.py` 脚本时不会自动安装运行时 |
| Node.js 接口 | Node.js | 移动端专有；配置地址的路径以 `index.js.md5` 结尾时识别为 Node 接口，允许带查询参数或片段 |

本地导入 `.js` 文件时，运行方式（QuickJS 或 Node.js）不由文件扩展名决定。Node 接口的识别、下载与缓存逻辑见 [app-mobile/…/mobile/node](app-mobile/src/main/java/com/github/tvbox/osc/mobile/node)。

### 移动端扩展协议

以下协议由 Koreplay 移动端定义，其他 TVBox 客户端不予解析。

| 协议 | 用途 |
| --- | --- |
| [选集增强字段](docs/source-protocol/选集增强字段.md) | 选集副标题、剧照及线路关联详情 |
| [图文视频详情](docs/source-protocol/图文视频详情.md) | 图文与视频组合的详情页 |
| [短剧源协议](docs/source-protocol/短剧源协议.md) | 短剧剧场、分类、详情与播放 |
| [短剧详情扩展与互动](docs/source-protocol/短剧详情扩展与互动.md) | 评论、弹幕、剧评及影人数据 |
| [短剧 HTTP 接口协议](docs/source-protocol/短剧HTTP接口协议.md) | `type=4` 短剧源的请求与响应格式 |

## 项目结构

```mermaid
flowchart TB
    HOST["app-mobile 本体<br/>启动 · 插件安装与校验 · 文件管理"] --> CORE["core<br/>配置解析 · 站源调用 · 播放编排"]
    HOST -->|加载| UI["界面插件<br/>主界面 · 内容浏览 · 播放页面"]
    HOST -->|按需加载| RT["运行时插件<br/>Java · QuickJS · Python · Node.js"]
    HOST -->|按需加载| PL["播放插件<br/>Media3 · IJK"]
    HOST -->|按需加载| EXT["扩展插件<br/>追剧 · Node.js 项目管理器等"]
    EXT -->|公开接口| UI
    EXT -->|按需调用| RT
```

| 目录 | 说明 |
| --- | --- |
| [app-mobile/](app-mobile) | 移动端本体、Compose 界面、插件管理及 Node.js 集成 |
| [core/](core) | 配置解析、站源调用、数据模型等共享逻辑 |
| [player/](player) | 播放器抽象层及 Media3 / IJK 播放封装 |
| [third_party/media3/](third_party/media3) | 移动端 Media3 播放内核源码，来源见[移动端播放内核来源](#移动端播放内核来源) |
| [quickjs/](quickjs) | QuickJS 封装与脚本桥接 |
| [pyramid/](pyramid) | Python（Chaquopy）集成 |
| [tools/](tools) | 构建、插件校验、版本管理、测试及发布脚本 |
| [docs/source-protocol/](docs/source-protocol) | 移动端扩展协议文档 |
| [docs/插件开发思路与架构.md](docs/插件开发思路与架构.md) | 插件化背景、架构、扩展开发和兼容性模型 |
| [docs/移动端Node项目管理器.md](docs/移动端Node项目管理器.md) | Node.js 项目管理器的安装、使用、限制与验收说明 |
| [docs/首页DIY主题开发文档.md](docs/首页DIY主题开发文档.md) | 首页 `.rfwtxt` 主题的语法、数据、事件、组件、扩展能力与调试 |
| [tools/nodeprojects-sdk/](tools/nodeprojects-sdk) | Node.js 项目管理器独立工程的导出与签发模板 |

本体与插件之间通过版本化的插件 API 协作。发布工具将本次构建产物与上一版本基线逐文件比对，仅对发生变更的组件递增版本号并纳入 Release。

## 构建与发布

```powershell
# 构建移动端开发调试包（适用于 ARM32 与 ARM64）
.\gradlew.bat :app-mobile:assembleUniversalDebug
```

Debug 包内置功能代码与源码中的扩展，使用 `.debug` 独立包名，可与正式版共存；它不使用正式版的插件拆分方式，也不接受官方发行 `.koreplugin` 的安装。正式本体与独立插件由本地打包脚本或发布工作流生成。

环境要求、本地增量打包（`tools/package-mobile.ps1`）、签名配置及 GitHub Actions 正式发布流程，参见[开发、构建与发布说明](docs/开发构建与发布.md)。

正式包带签名校验与代码保护，发布资产由 CI 自动完成封装与校验；本地与远端构建命令、签名配置参见[开发、构建与发布说明](docs/开发构建与发布.md)。

## 替换为自己的 Trakt 应用

> [!WARNING]
> 仓库内置的 Trakt Client ID（`TraktConfig.DEFAULT_CLIENT_ID`）属于 **Koreplay 官方应用**：它已通过 Trakt 的 Production 审核，回调地址与 App Link 绑定官方网站和官方签名，只供官方发行版使用。**Fork、改名或以任何形式自行编译并分发给他人时，必须替换为你自己注册的 Trakt 应用**，不得沿用官方 Client ID：
>
> - Trakt 按应用统计并限制 API 用量，你的用户会占用官方应用的额度，违规使用也会记在官方应用名下，可能导致官方应用被限流或吊销；
> - 官方回调页使用官方包名和 scheme，官方 App Link 的自动跳转依赖官方签名；自行签名或改包名时，可能无法自动跳回或与官方版争抢回调；
> - Trakt 的 API 使用条款要求每个应用以自己的身份接入，并自行承担对应的责任。
>
> 仅在本机调试本仓库源码、且安装包不交给他人使用时，可以暂用内置值。

### 1. 在 Trakt 注册应用

1. 登录 Trakt，打开 <https://trakt.tv/oauth/applications>，新建应用（New Application）。
2. 名称与描述填写你自己的项目信息。**Redirect URI** 填写你将托管回调页的 HTTPS 地址，例如 `https://<用户名>.github.io/<站点仓库>/trakt/callback/`，每行一个；设备码登录不需要回调地址。
3. 保存后复制 **Client ID**。Koreplay 只使用授权码 + PKCE 与设备码两种流程，不需要、也不应在代码或安装包中放置 Client Secret。
4. 准备公开分发前，按 Trakt 的要求提交应用审核，并在应用的「关于」页面与网站上注明 `<你的应用名> uses Trakt but is not endorsed or certified by Trakt.`；对外介绍时不要把 Trakt 功能与获取影视内容放在一起宣传。

### 2. 修改源码与网站

以下位置都写有官方应用的身份，须全部改为你自己的（路径中的 `…` 为 `app-mobile/src/main/java/com/github/tvbox/osc/mobile`）：

| 位置 | 需要修改的内容 |
| --- | --- |
| `…/ext/zhuiju/trakt/TraktConfig.kt` | `DEFAULT_CLIENT_ID` 改为你的 Client ID；`REDIRECT_URI` 改为你的回调地址（须与 Trakt 后台填写的完全一致，包括末尾的 `/`）；`USER_AGENT` 改为你的应用名 |
| `…/security/OAuthCallbackLinks.kt` | `HOST`、`PATH` 改为回调地址的域名与路径，否则回调会被安全校验拒绝 |
| `app-mobile/src/main/AndroidManifest.xml` | `OAuthCallbackActivity` 中 `autoVerify` App Link 的 `android:host` 与 `android:path` |
| `app-mobile/build.gradle` | `applicationId` 与 `manifestPlaceholders.deepLinkScheme`（正式版 `koreplay`、Debug 版 `koreplay-debug`），避免与官方版同时安装时争抢回调 |
| `website/trakt/callback/index.html` | 跳回应用使用的 scheme 与包名（`koreplay`、`koreplay-debug`、`com.koreplay.mobile`、`com.koreplay.mobile.debug`） |
| `website-domain/.well-known/assetlinks.json` | `package_name` 与你的签名证书 SHA-256 指纹；该文件必须位于回调域名根路径的 `/.well-known/` 下 |
| `.github/workflows/deploy-site.yml` | `PUBLIC_SITE_REPOSITORY` 与 App Links 仓库地址，或改用你自己的网站托管方式 |
| `app-mobile/src/test/…/security/OAuthCallbackLinksTest.kt` | 测试中的回调地址 |

回调地址必须是你能控制的 HTTPS 页面：Trakt 授权后会把 `code` 与 `state` 带到该地址，再由静态回调页转交给应用。不要把回调指向 Koreplay 官方网站。如果同时发布自己的网站，还应替换网站中的 Trakt 接入说明、隐私政策与支持链接。

### 3. 验证

- 构建 `:app-mobile:assembleUniversalDebug`，在「设置 → 服务与存储 → 追更与剧评」中分别走通浏览器授权、粘贴授权链接和设备码三种连接方式；
- 运行单元测试，确认 `OAuthCallbackLinksTest` 通过；
- 安装正式签名包后，执行 `adb shell pm get-app-links <你的包名>` 确认 App Link 已验证。未验证时授权会经由静态回调页跳回，仍可完成登录。

## 开发规范

- `core`、`player`、`quickjs` 与 `pyramid` 提供移动端使用的配置解析、运行时及播放基础能力；面向移动端的变体为 `universal` 和 Media3。
- 修改插件 API、接口版本或资源 ID 前，须阅读[插件开发思路与架构](docs/插件开发思路与架构.md)和[插件 API 维护规则](tools/plugin-api/维护说明.txt)，并执行插件兼容性测试。
- 提交问题时，请注明复现步骤、Android 版本、ABI、已安装插件及其版本，并移除账号、Cookie、Token 及私有接口地址等敏感信息。TV 端相关问题请提交至[上游项目](https://github.com/q215613905/TVBoxOS)。
- 界面相关改动须附目标设备截图；播放、音轨、字幕及投屏功能须经真机验证。
- 本项目不接受任何用于绕过 DRM、付费墙或其他访问控制措施的改动。

## 反馈与贡献

遇到缺陷、兼容性问题或有功能建议，欢迎在 [GitHub Issues](https://github.com/ingriddaleusag-dotcom/Koreplay/issues) 提交。请尽量附上应用与插件版本、Android 版本、设备 ABI、复现步骤及经过脱敏的相关日志；不要公开账号、Cookie、Token 或私有接口地址。

欢迎通过 [Pull Request](https://github.com/ingriddaleusag-dotcom/Koreplay/pulls) 参与共同开发。较大的功能改动建议先开 Issue 讨论目标与实现范围；提交 PR 时请说明改动动机、主要内容和验证方式，并运行与改动相关的检查。构建命令见[开发、构建与发布说明](docs/开发构建与发布.md)。

## 常见问题

| 现象 | 原因及处理方法 |
| --- | --- |
| 启动后仅显示文件管理界面 | 未安装界面插件。长按「文件管理」标题进入插件管理并安装 |
| 插件安装后未生效 | 插件在应用重新启动后加载 |
| 提示插件不兼容 | 检查插件 ABI、本体接口及插件间接口兼容性；以插件管理页显示的 ABI 选择官方包，并按提示更新相关组件 |
| 官方插件无法安装到 Debug 包 | Debug 包内置功能与源码扩展，不接受官方发行插件；插件安装测试须使用兼容的正式版 |
| Python 站源无法运行 | 确认已安装与应用进程 ABI 对应的 Python 插件，并检查脚本及其依赖的兼容性 |
| Node 接口无法识别或启动失败 | 配置地址的路径须以 `index.js.md5` 结尾，且同一目录下须存在 `index.js`；同时检查网络、认证状态及 Node.js 插件安装情况 |
| 无法播放 | 检查已安装的播放插件、接口返回的播放地址及设备解码能力；可在播放设置中切换内核 |
| 网页或解析服务未返回播放地址、解析超时 | 已支持 `parse=1`；检查原页面、解析服务、请求头及所需运行时。使用接口解析列表时可在「解析线路」中切换解析器，也可尝试其他播放线路 |
| 底部导航缺少推荐、周历或短剧页面 | 推荐和周历须先安装追剧扩展插件；之后推荐在「设置 → 追剧推荐」中启用，周历安装后即可使用；短剧须当前接口包含短剧源。另检查「设置 → 个性化 → 底部导航栏」是否隐藏入口或收进「更多」 |
| 找不到「追更与剧评」「追剧推荐」 | 这两项由追剧扩展插件提供，安装后重新打开应用即可；壳子弹幕地址在「设置 → 弹幕外观」中填写 |
| 短剧页面提示需要 Exo 插件 | 短剧播放仅支持 Media3 内核，请安装 Media3 插件 |
| 找不到「Node.js 项目」或提示项目执行接口不可用 | 安装 `nodeprojects` 扩展及界面、Node.js 运行时插件后重新启动；项目执行 API 不可用时，按提示升级本体与 Node.js 运行时。入口位于「设置 → 服务与存储」 |
| 连接 Trakt 时浏览器没有跳回应用 | 部分浏览器会拦截跳转：在回调页点击「返回 Koreplay」，或复制地址栏中的链接后在「追更与剧评」页点「粘贴授权链接」；也可以改用设备码连接 |
| 提示「Trakt 账号的上限满了」 | 免费账号的待看列表等有数量上限，以 Trakt 返回的账号设置为准；在 Trakt 上清理待看列表或升级账号后重试，应用不会自动重试 |
| 某部剧提示「Trakt 未收录」、无法追更 | 追更的排期与进度以 Trakt 为准，Trakt 未收录的剧拿不到可靠的播出时间，暂时不能追更；可换用剧名其他写法重新搜索 |
| 自行编译版本的 Trakt 授权无法自动跳回 | 检查包名、scheme、签名与回调配置是否一致；分发时须替换为自己的 Trakt 应用，避免与官方版共用额度和回调，见[替换为自己的 Trakt 应用](#替换为自己的-trakt-应用) |
| 无法下载 Release 文件 | 先确认网络或代理能访问 GitHub；文件较大时建议用桌面浏览器下载，并核对官网给出的 SHA-256 |

## 来源与许可

本节列出仓库中非本项目原创的代码、二进制文件与设计，以及与其他项目存在相似之处的部分。文中的文件数量与相似度均为 2026-11-06 的核查结果，可通过仓库内的来源清单、哈希记录与 Git 历史复核。

### 来源总览

| 部分 | 来源 | 许可 | 本项目的工作 |
| --- | --- | --- | --- |
| 移动端代码（`app-mobile`） | 本项目以 Kotlin 编写；界面设计与交互移植自作者的 PeekPro | AGPL-3.0 | 全部代码、插件系统及移动端扩展协议 |
| 共享模块（`core`、`player`、`quickjs`、`pyramid`） | [TVBoxOS](https://github.com/q215613905/TVBoxOS) | AGPL-3.0 | 为 Koreplay 移动端适配修改 |
| Media3 播放内核（`third_party/media3`） | [AndroidX Media3](https://github.com/androidx/media) 1.11.1、[FongMi/media](https://github.com/FongMi/media) | Apache-2.0 | 导入、合并及 25 个适配文件 |
| FFmpeg、libplacebo 预编译库 | [FongMi/mpv-android](https://github.com/FongMi/mpv-android) 构建产物 | GPL-3.0+、LGPL-2.1+ | 未修改 |
| Node.js 运行时（`libnode.so`） | [Node.js](https://nodejs.org) v24.22.1 | MIT | ARM64 版本由本项目自行编译；ARM32 版本为预编译产物 |
| Node 配置中心前端库 | React、ReactDOM 18.2.0，antd 5.25.0，axios 0.26.0，dayjs 1.10.8 | MIT | 原样存放于 `assets/nodejs/web-libs`，版本与哈希见 `manifest.json` |
| 图标字体 `custom_icon.ttf` | PeekPro，由 Fontello 生成 | 见下文 | 原样复制 |
| TMDB 字标 `tmdb.svg` | TMDB 官方字标 | TMDB 商标 | 原样使用 |

### 移动端界面与 PeekPro

PeekPro 是本项目作者开发的 Flutter 媒体客户端，其源码不包含在本仓库中，也不在本仓库的授权范围内。Koreplay 移动端没有复制 PeekPro 的 Dart 源码，所有界面与业务代码均为 Kotlin 重新编写，但界面结构、控件尺寸、交互流程及部分业务逻辑按 PeekPro 移植：

- `app-mobile` 共 213 个 Kotlin / Java 源文件，其中 91 个在注释中注明了对应的 PeekPro 实现，28 个标注为移植或一比一移植。主要对照对象为首页 `mode_shell_pro.dart`、详情页 `t4_detail_view.dart`、设置页 `t4_my_view.dart`、接口配置 `t4_api_config_view.dart`，以及播放器控件 `t4_pro_player_*.dart`、`t4_osd_overlay.dart`。
- `assets/fonts/custom_icon.ttf` 直接取自 PeekPro，用于绘制弹幕开关图标。该字体由 Fontello 生成，字体内的版权信息为“original authors @ fluttericon.com, fontello.com”。
- Node 运行时的启动脚本参考了 PeekPro 的同名脚本：`service_manager.cjs` 与 `worker_entry.cjs` 为参考后重写，仍保留若干与原脚本相同的代码段，主要是 HTTP 控制服务、请求体读取与健康检查（相似度分别约为 26% 与 29%）；`run-bundle.cjs` 为重写，与原脚本的相似度约为 16%。

### 移动端播放内核来源

移动端的 Media3（ExoPlayer）播放内核位于 [third_party/media3/](third_party/media3)，由三部分源码组成：Google 官方 [AndroidX Media3](https://github.com/androidx/media) 1.11.1，FongMi 维护的 Media3 分支 [FongMi/media](https://github.com/FongMi/media)（固定于提交 [`3c2cbe8`](https://github.com/FongMi/media/tree/3c2cbe8ac742c2fe15eff52f03eeb3b1b648848d)），以及本项目的少量适配。FongMi/media 是 androidx/media 的分支，采用 Apache License 2.0。播放内核中的格式支持、解码与字幕增强均来自 FongMi/media，不属于本项目原创。

导入方式：以官方 1.11.1 源码为基线，以 1.11.0 为共同祖先，通过三方合并引入 FongMi/media 的改动，再应用本项目的适配补丁。导入脚本为 [tools/vendor_mobile_media3.py](tools/vendor_mobile_media3.py)，比较输入、源码清单与本地补丁存放于 [tools/media3-import/](tools/media3-import)。每个导入文件的 SHA-256 记录在 [upstream-manifest.json](third_party/media3/upstream-manifest.json) 中，可逐一核对。

`third_party/media3` 共纳入 1594 个文件，按来源划分如下（各类互不重叠）：

| 来源 | 文件 | 内容 |
| --- | --- | --- |
| AndroidX Media3 官方，未改动 | 1108 个 | 官方源码与资源。其中 222 个资源及构建规则文件取自 FongMi/media 提交，FongMi 未修改其内容 |
| FongMi/media 新增 | 275 个 | 123 个 Java 源文件、60 个 JNI C/C++ 与 CMake 文件、14 个预编译原生库、73 个渲染 SDK 头文件与静态库，以及少量资源 |
| FongMi/media 修改的官方文件 | 153 个 | 其中 144 个为 Java 源文件。13 个文件同时包含 1.11.1 的官方修复，经三方合并得到 |
| 本项目适配 | 25 个 | 7 个为对上述文件的修改，18 个为新增文件，详见下文 |
| 构建脚本与说明 | 33 个 | Gradle 构建脚本、来源清单与导入说明，由本项目编写 |

**来自 FongMi/media 的功能：**

- FFmpeg 音视频软件解码（`decoder_ffmpeg`），通过 libplacebo 以 GLES 输出视频；解码失败时可自动改用软件解码；
- 杜比视界规格识别、输出能力判断及兼容输出策略；
- ISO 光盘镜像播放，涵盖 UDF、BDMV / MPLS、DVD IFO 与 SACD，并支持标题与章节选择；
- PGS 图形字幕的多对象、裁切与调色板处理，以及增强的 ASS / SSA 字幕解析与样式渲染；
- 新增格式解析：ASF、RealMedia、DSF / DFF、MMT / TLV、M2TS，以及 TrueHD、DTS、LPCM、VC-1、AV3A 等码流读取；
- SMB 与 ISO 数据源、HLS 广告片段解析、磁盘预加载及播放调试视图。

上述代码随分支一并引入，并非全部由客户端启用。客户端实际调用的包括 FFmpeg 解码、杜比视界输出策略、ISO 播放与章节/标题选择、PGS 与 ASS 字幕。

**预编译原生库：** FFmpeg 共享库与 libplacebo 静态库直接使用 [FongMi/mpv-android](https://github.com/FongMi/mpv-android) 构建产物（提交 `99a60ad`），本项目未重新编译。FFmpeg 源码为 [FongMi/FFmpeg](https://github.com/FongMi/FFmpeg)（提交 `04482c8`），以 `--enable-gpl --enable-version3` 构建，按 GPL v3 或更高版本授权；libplacebo 源码为 [FongMi/libplacebo](https://github.com/FongMi/libplacebo)（提交 `04b3a09`），按 LGPL 2.1 或更高版本授权；dav1d 来自 [videolan/dav1d](https://github.com/videolan/dav1d) 官方仓库。完整构建来源与文件哈希记录在 [native-dependencies.properties](third_party/media3/libraries/decoder_ffmpeg/src/main/assets/licenses/mobile-media3/native-dependencies.properties) 中，相应许可证文本随 APK 一并分发。

**本项目的适配**（[local-adaptations.patch](tools/media3-import/local-adaptations.patch)）中，代码改动仅涉及 5 个 Java 源文件与 1 个布局文件：

- `PlayerView` 与 `exo_player_view.xml`：移除分支内置的弹幕模块耦合，改用客户端自有的弹幕实现；
- `SubtitleView`：新增 `clearCues`，用于切换或停止媒体时立即清除字幕；
- `MergingMediaSource` 与 `ExoPlayerImpl`：加载外挂字幕后仍可查询 ISO 的标题与章节；
- `MediaCodecAudioRenderer`：解决合并冲突，保留官方 1.11.1 的缓冲区保护，同时合入分支的音频时间偏移。

其余适配为新增的各模块 `AndroidManifest.xml`、许可证与来源说明文件，以及对 `NOTICE.libplacebo` 中提交号的更正。

**客户端播放层：** 播放内核之上的封装与界面由本项目编写。[player/src/media3/](player/src/media3) 共 8 个文件：`ExoMediaPlayer`、`ExoMediaSourceHelper`、`OkHttpDataSource`、`HlsErrorHandlingPolicy` 源自 TVBoxOS，并已迁移至 Media3 API；`MobileDecodeTrackSelector`、`MobilePlaybackDiagnostics`、`FfmpegSelfCheck`、`ShortDramaLoadControl` 为本项目新增。移动端播放界面（`app-mobile/.../ui/player`）的设计来源见[移动端界面与 PeekPro](#移动端界面与-peekpro)。


### 与 FongMi 项目的关系

本项目使用了 FongMi 的以下成果：

- **FongMi/media：** 构成移动端 Media3 播放内核的主体，详见上节。
- **FongMi/mpv-android、FongMi/FFmpeg、FongMi/libplacebo：** 提供 FFmpeg 与 libplacebo 预编译库及其对应源码。

本项目将自有代码与 FongMi 的 TV 客户端 [FongMi/TV](https://github.com/FongMi/TV)（提交 `305dff2`）进行了比对，结果如下：

- **播放层：** 比对对象为 `player/src/media3` 及移动端播放、弹幕、直播相关源码，与 FongMi/TV 中 93 个播放相关文件逐行比对，未发现复制的代码段。重合部分仅为 `isPlaying()`、遍历 `tracks.getGroups()` 等 Media3 API 的通用写法。`MobileDecodeTrackSelector` 与 FongMi/media 中 `DecodeTrackSelector` 的相似度约为 5%。
- **Node 接口：** `NodeSpider` 与 `NodeRuntime` 和 FongMi/TV 中同名类的相似度分别约为 17% 与 10%，不存在连续重合的代码段，两者实现的接口协议也不同。本项目使用的 `libnode.so` 与 FongMi/TV 中的文件不同。

以下代码随 TVBoxOS 基线引入，并非本项目添加：

- `core` 中的 DLNA 投屏与网络代理相关类与 FongMi/TV 中的同名类相似度较高：`DLNAServiceConfiguration`（约 86%）、`DLNACastService`（约 81%）、`OkHttpStreamClient`（约 65%）、`SocketHttpStreamServer`（约 43%）、`OkDns`（约 42%），以及 `OkProxySelector`、`ProxyAuthenticator`（约 36%）。除 `DLNACastManager` 有过一次修改外，本项目未改动这些文件。移动端的投屏面板调用了 `DLNACastManager`。
- `core/src/main/java/com/github/tvbox/osc/util/M3u8.java` 的文件头标注作者为 asdfgh 与 FongMi，并注明基于 FongMi/TV，该署名原样保留。

### Node.js 运行时

`libnode.so` 为 Node.js v24.22.1，由 Node 插件加载。ARM64 版本由本项目使用 [tools/build-libnode.sh](tools/build-libnode.sh) 从 Node.js 官方源码交叉编译，并关闭了 Intl 以减小体积。ARM32 版本为预编译产物：二进制内嵌的构建路径显示其由 nodejs-mobile 项目在 GitHub Actions 上编译，但仓库未记录具体的下载地址。`app-mobile/prebuilt/libnode/` 中的 ARM64 备用文件与 `jniLibs/x86_64` 中的文件同样为预编译产物，后者不会打入正式发布包。`node_bridge.cpp` 与 `assets/nodejs` 中的启动脚本由本项目编写，脚本的参考来源见[移动端界面与 PeekPro](#移动端界面与-peekpro)。

### 其他第三方组件与资源

- **Android 依赖：** Jetpack Compose、Haze、Coil、Ktor、OkHttp、Glide、DanmakuFlameMaster、Cling、QuickJS Wrapper、Chaquopy 等通过 Gradle 引入，许可证以各依赖的发布声明为准。
- **TVBoxOS 自带脚本库：** `core/src/main/assets/js/lib` 中的 cheerio、crypto-js 等随 TVBoxOS 基线引入。
- **TMDB：** 本产品使用 TMDB API，但未获得 TMDB 的认可或认证（This product uses the TMDB API but is not endorsed or certified by TMDB）。TMDB 字标的使用应遵守 TMDB 的品牌规范。

### 许可与分发
本项目采用 [GNU Affero General Public License v3.0](LICENSE) 授权，来源与版权声明见 [NOTICE](NOTICE)。分发编译后的 APK、更名版本或其他衍生作品，或以网络服务形式向他人提供上述作品时，应当：

- 保留 LICENSE、NOTICE 及源码中的版权与来源声明，包括上游 TVBoxOS 与 FongMi/media 的相关声明；
- 提供与所分发版本对应的完整源码（含全部修改），并明确标注改动内容；
- 遵守 AndroidX Media3、FongMi/media、FFmpeg、libplacebo、dav1d、IjkPlayer、doikki、QuickJS、Chaquopy、Node.js 等第三方组件各自的许可条款；分发 FFmpeg 与 libplacebo 二进制时，须按其许可证提供对应源码与构建材料。

修改版本不得使用 Koreplay 名称、图标或官方发布渠道，以免造成其为官方版本的误解。官方版本以本仓库关联的发布渠道为准。上述内容仅为提示，不能替代对许可证原文的审阅。

### 免责声明

Koreplay 仅提供客户端软件、协议适配及播放功能。媒体内容、播放地址及第三方接口均由用户自行配置。第三方接口及其 JAR、JavaScript、Python、Node.js 扩展与返回内容，由相应提供者承担责任；用户应自行评估其可信度，并妥善保护账号、Cookie 等隐私信息。本项目按“现状”提供，不对第三方服务的持续可用性及所有设备与媒体格式的兼容性作任何保证。

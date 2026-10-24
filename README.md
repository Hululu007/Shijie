# Koreplay

基于 [TVBoxOS](https://github.com/q215613905/TVBoxOS)（作者 jun）的二次开发版本，拆分为 TV 端与手机端两个客户端。
上游版权与许可（GPL-3.0，见 `LICENSE`）一并保留。

## 两个端，两条路线

| 端 | 定位 | 技术栈 |
|---|---|---|
| `app-tv` | **保留 TVBoxOS 原始架构**：经典遥控器交互、TV 焦点引擎、原有 View 体系原样保留并持续维护 | Java + View/XML |
| `app-mobile` | **PeekPro 的原生重构**：以 [PeekPro](https://github.com/peepro)（Flutter 版）的移动端交互为蓝本，用 Jetpack Compose 从零重写的一套纯原生界面 | Kotlin + Jetpack Compose + Material 3 |

`app-mobile` 不是套壳，也不是 WebView 混合：PeekPro 的首页信息流、详情页、
Pro 播放器控件（双行头部、dock 图标组、玻璃侧栏、锁定态）、弹幕搜索面板、
二级面板（倍速/画面/切换内核/弹幕设置/弹幕时延/选集）等界面与交互，
均按其源码逐项对照、用 Compose 原生实现；播放底层复用 `core`/`player`
（doikki + EXO/IJK），弹幕引擎 master.flame 与 TV 端同源。

两个端共用同一个 `core`：接口解析、站源切换、弹幕服务（内置 LogVar 协议 +
自定义接口）、DLNA 投屏、播放历史与配置存储都在这一层。

## 模块

| 模块 | 说明 |
|---|---|
| `core` | 全部与界面无关的逻辑 |
| `player` | doikki 播放器框架及其控制器 |
| `app-tv` | TV 端，applicationId `com.koreplay.tv` |
| `app-mobile` | 手机端，applicationId `com.koreplay.mobile`（debug 构建为 `com.koreplay.mobile.debug`，可与正式包共存） |

模块划分、构建方式、接入点详见 [`docs/项目结构.md`](docs/项目结构.md)。

## 移动端功能一览

- 首页：分类/筛选/样式三合一顶栏，海报网格与横幅流，接口与站源切换
- 详情页：简介/追更/剧评/推荐/快搜页签，播放源与选集
- 播放器：单实例全屏（切全屏不重播）、PeekPro 同款控件、手势（亮度/音量/快进/长按倍速）、
  画中画、DLNA 投屏、截图
- 弹幕：内置弹幕库自动匹配 + 手动搜索（LogVar 协议，支持自建接口）、实时样式调节、时延校正
- 字幕：内挂轨道选择 + 外挂字幕，字号/位置/颜色/时间轴

## 构建

需要 JDK 17。

```bash
./gradlew :app-tv:assembleJavaRelease            # TV 端
./gradlew :app-mobile:assembleJavaRelease        # 手机端（armeabi-v7a + arm64）
./gradlew :app-mobile:assembleJava64Release      # 手机端（仅 arm64）
```

release 签名读取项目根目录的 `keystore.properties`（不入库）。该文件缺失时 release 产出未签名包，debug 不受影响。

## 接口配置示例

<details>
<summary>TVBox 接口 JSON 字段说明（点开）</summary>

```json
{
  "spider": "./your.jar",
  "wallpaper": "./api/img",
  "sites": [],
  "parses": [],
  "lives": [],
  "rules": [],
  "doh": [
    { "name": "腾讯", "url": "https://doh.pub/dns-query" },
    { "name": "阿里", "url": "https://dns.alidns.com/dns-query" },
    { "name": "360", "url": "https://doh.360.cn/dns-query" }
  ]
}
```

常用字段：

```text
//sites  searchable  搜索开关    0:关闭 1:启用
//sites  filterable  首页可选    0:否 1:是
//sites  playerType  播放器类型  0:系统 1:IJK 2:EXO
//sites  采集接口类型 0:xml 1:json 3:jar 4:remote
//parses 解析类型    0:嗅探（自带播放器） 1:解析（返回直链）
//lives  直播参数    ua:用户自定义ua epg:节目网址 logo:台标网址
```

</details>

## 许可

本项目继承上游 GPL-3.0 协议，全部改动同样以 GPL-3.0 开源。
PeekPro 的界面设计作为参考来源在此致谢，实现均为 Kotlin/Compose 原生代码。

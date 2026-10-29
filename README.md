# Koreplay

Koreplay 是面向 Android TV、手机和平板的原生媒体客户端，兼容 TVBoxOS 接口协议，提供统一的数据层、播放能力和可扩展的站源运行时。

项目不内置影视内容、内容源列表或第三方账号服务。应用展示的内容来自用户自行配置的接口。

<p>
  <img src="https://img.shields.io/badge/platform-Android%20TV%20%7C%20Android-3ddc84" alt="Platform">
  <img src="https://img.shields.io/badge/license-AGPL--3.0-blue" alt="License">
  <img src="https://img.shields.io/badge/compileSdk-37-6f42c1" alt="compileSdk">
</p>

> [!WARNING]
> **免责声明**
>
> Koreplay 仅提供客户端、协议适配和播放能力，不托管、索引或分发任何影视及直播内容。应用中的内容、接口和播放地址均来自用户自行配置的第三方服务，项目作者不保证其合法性、准确性或可用性。使用者应遵守所在地区法律法规及相关服务条款，并自行承担使用第三方接口产生的责任。

## 能力

- TV 端与移动端双客户端，共享接口、数据和播放底座。
- 支持多站源、分类、筛选、搜索、详情、历史、收藏和直播。
- 支持 JSON/XML 接口、JAR 爬虫、JavaScript、Python 和 Node.js 扩展。
- 支持 ExoPlayer、IJK、HLS、DASH、RTSP、RTMP、字幕和弹幕。
- 支持线路切换、倍速、音轨、外部播放器、DLNA、画中画和后台播放。
- 移动端使用 Jetpack Compose，并内置 Node.js 运行时。

移动端界面参考 PeekPro 的内容组织和交互方向；TV 端保留面向大屏和遥控器的交互模型。两端使用同一套核心能力，各自维护平台界面。

## 架构

```text
app-tv ───────┐
              ├──> core ───> player
app-mobile ───┘       ├────> quickjs
                      └────> pyramid（Python flavor）
```

| 模块 | 作用 |
|---|---|
| `app-tv` | Android TV 客户端与大屏播放控制 |
| `app-mobile` | Compose 移动客户端与 Node.js 宿主 |
| `core` | 接口协议、站源、搜索、详情、播放编排、直播、弹幕、字幕和 DLNA |
| `player` | ExoPlayer、IJK 和播放器封装 |
| `quickjs` | JavaScript 扩展运行时 |
| `pyramid` | Python 扩展运行时 |
| `tools` | Node 运行时和构建辅助脚本 |

## 构建

需要 JDK 17、Android SDK 37。移动端 Node bridge 需要 NDK 和 CMake 3.22.1；Python flavor 还需要在 `gradle.properties` 中配置 `pythonExe`。

```bash
# TV 客户端
./gradlew :app-tv:assembleJavaRelease

# 移动端，双 ABI
./gradlew :app-mobile:assembleJavaRelease

# 移动端，仅 arm64-v8a
./gradlew :app-mobile:assembleJava64Release

# 移动端，启用 Python 扩展
./gradlew :app-mobile:assemblePython64Release
```

Windows PowerShell 将 `./gradlew` 替换为 `gradlew.bat`。APK 位于对应模块的 `build/outputs/apk/` 目录。

Release 签名从根目录的 `keystore.properties` 读取。该文件不应提交；缺少时仍可生成未签名的 Release APK。

## 接口配置

接口沿用 TVBox JSON 结构。下面只展示字段格式，不提供可用内容源：

```json
{
  "spider": "./spider.jar",
  "sites": [],
  "parses": [],
  "lives": [],
  "rules": [],
  "doh": []
}
```

`sites` 用于站源，`parses` 用于播放解析，`lives` 用于直播，`rules` 用于内容提取，`spider` 用于扩展入口，`doh` 用于 DNS over HTTPS 配置。

移动端可在同一列表中管理普通接口和 Node 接口，Node 接口由 URL 自动识别并在应用内启动本地服务。

## 兼容性

| 客户端 | applicationId | targetSdk | Java flavor | Python flavor |
|---|---|---:|---|---|
| TV | `com.koreplay.tv` | 28 | API 19（`java64` 为 API 21） | API 24 |
| 移动端 | `com.koreplay.mobile` | 36 | API 26 | API 26 |

| Flavor | ABI |
|---|---|
| `java` / `python` | `armeabi-v7a` + `arm64-v8a` |
| `java32` / `python32` | `armeabi-v7a` |
| `java64` / `python64` | `arm64-v8a` |

移动端不打包 TV 专用的 P2P 和迅雷点播原生库。移动端部分直播和 TV 专属交互仍在持续完善。

## 开发

常用检查命令：

```bash
./gradlew :app-mobile:compileJavaDebugKotlin
./gradlew :app-mobile:assembleJavaDebug
./gradlew :app-mobile:connectedJavaDebugAndroidTest
node --test tools/node-runtime-cache.test.cjs
```

涉及 `core`、播放器、JNI 或接口协议的改动，应同时验证 TV 和移动端对应 flavor。

## 贡献

提交 Issue 或 Pull Request 时，请提供复现步骤、客户端类型、Android 版本、ABI 和构建 flavor。日志与配置中请移除账号、Cookie、Token 等敏感信息。

项目不接受用于绕过 DRM、付费墙或其他访问控制的改动。

## 许可证

本项目以 [GNU Affero General Public License v3.0](LICENSE) 发布，来源与版权信息见 [`NOTICE`](NOTICE)。项目复用了 [TVBoxOS](https://github.com/q215613905/TVBoxOS) 的接口协议、数据模型、扩展机制和播放相关能力。

分发修改版本或基于本项目提供网络服务时，请遵守 AGPL-3.0 及第三方依赖各自的许可证要求。

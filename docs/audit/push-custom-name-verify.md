# 推送弹窗「自定义名称」真机验证记录

- 日期：2026-12-30 18:42–18:45
- 版本：官方 Release v1.0.51（`Shijie_Mobile_1.0.51-universal.apk`，17279168B）+ 官方 ui 1.0.51 / zhuiju 1.0.29 / nodeprojects 1.0.28
- 设备：OPPO R11 / arm64-v8a / 1080×1920 竖屏
- 测试接口：`cat9280`（Node.js 型，非必需；推送链路不依赖站源）

## 怎么把推送弹窗调出来

首页顶部动作行第 3 个图标（节点 / 搜索 / **推送** / 历史 / 收藏 / 九宫格 / 刷新，1080 宽下约 `x=667, y=325`）点击即弹「播放视频」对话框。

补充：`PushDialog` 的三条入口在代码里都成立——切到 `isPush` 站源（`MobileRoot.kt:1286`）、首页 `onPush` 回调（1299/1489）、导航快捷操作 `NavQuickAction.PUSH`（1421–1424）；本轮走的是图标入口，不需要改站源、也不需要把底部导航改成「快捷操作=推送」。

## 测试素材

`push_test.mp4`（sintel trailer，4,372,373B，52 秒）由 PC 的 `python -m http.server 18081 --directory H:\tmp-acc\media` 提供，`adb reverse tcp:18081 tcp:18081` 打通；设备侧 `curl -sSI http://127.0.0.1:18081/push_test.mp4` → `HTTP/1.0 200 OK`。

## 用例 A：填自定义名称（本轮主用例）

1. 点推送图标 → 弹「播放视频」，含「视频链接或分享内容 / 粘贴」「自定义名称（可选，默认推送播放）」两个输入框、「本地视频」、「播放」。
2. 链接框填 `http://127.0.0.1:18081/push_test.mp4`；名称框填 `PushNameTest`（填完后出现清除 ×）。
3. 点「播放」。

结果（全部符合预期）：

- 播放页标题栏：`PushNameTest · push_test.mp4`；详情卡大标题 `PushNameTest`，副标题是原始 URL，标签「推送」，线路 `Direct`，选集 `push_test.mp4`，播放走到 `00:06/00:52`，音画正常。
- logcat：`NodeJsSpider: danmu push: ...name=PushNameTest&episode=push_test.mp4`、`Koreplay-runtime: echo-danmu(frame) load title: PushNameTest, episode: push_test.mp4` —— 自定义名称一路传到播放标题与弹幕注入层，不是只在对话框里显示。
- 返回首页后迷你播放器仍显示 `PushNa...`（自定义名随会话保留）。

## 用例 B：不填自定义名称（对照组）

同一 URL、名称框留空 → 播放页标题退化为 URL 原文 `http://127.0.0.1:18081/push_test.mp4`（`load title: http://127.0.0.1:18081/push_test.mp4`），未出现「先弹手动搜索」。

结论（2026-12-30 20:00 修正）：空名称时标题确实退化为 URL 原文，但 **URL 本身也命中 `isGenericPushTitle`**（`http://` 前缀），所以 `PromptPushSearch` 并没有绕开；它只是不发生在**播放页**，而发生在**从收藏列表点开这条推送**时。上一版此处写「只对分享文案生效、本轮素材无法复现」是错的——当时只验了播放页，没走收藏入口。真机复现已通过，见 `docs/audit/push-placeholder-prompt-verify.md`（验收单 c14）。

## 结论

- 推送弹窗「自定义名称」链路在官方 1.0.51 上**端到端可用**：输入 → `onConfirm(content, customName)` → `playPush` → `name = customName.trim().ifBlank { DEFAULT_PUSH_TITLE }` → 播放页标题 / 迷你播放器 / 弹幕注入一致。
- 顺带把推送的视频通路验通（PC 本地 HTTP + `adb reverse`），以后复验推送相关功能不必再找推送站源。

## 复现步骤（下次照抄）

```
# PC 侧
python -m http.server 18081 --directory H:\tmp-acc\media
adb reverse tcp:18081 tcp:18081
# 设备侧
首页 → 动作行第 3 个图标（推送）→ 链接填 http://127.0.0.1:18081/push_test.mp4 → 名称填 PushNameTest → 播放
# 取证
adb logcat -d | findstr /c:"load title"
```

## 证据（本机截图，未入库）

`q1`=首页动作行（定位推送图标）→ `q2`=点推送弹「播放视频」空态 → `q3`=链接已填 → `q4`=名称填 `PushNameTest`（带清除 ×）→ `q5`=播放页 `PushNameTest · push_test.mp4` + 详情卡 → `q6`=重开弹窗（空字段 + 迷你播放器保留 `PushNa...`）→ `q7`=对照组不填名称，标题退化为 URL。

均在 `C:\Users\Administrator\AppData\Local\Temp\` 下。

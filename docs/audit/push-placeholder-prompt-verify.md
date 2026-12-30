# 推送占位标题 → 先弹「关联 TMDB 影视信息」真机验证记录

- 日期：2026-12-30 19:55–20:01
- 版本：官方 Release v1.0.51（`Shijie_Mobile_1.0.51-universal.apk`，17279168B）+ 官方 ui 1.0.51
- 设备：OPPO R11 / arm64-v8a / 1080×1920 竖屏（`-s f8ebca71`）
- 前置：TMDB 已配置（Access Token + API 代理 `http://127.0.0.1:18080`，PC 转发器 18080 → api.themoviedb.org 经 7890 出网，`adb reverse tcp:18080 tcp:18080`）
- 待验行为：上游 `b04609c7` 引入的 `FavoriteTmdbRoute.PromptPushSearch`——推送视频尚未匹配 TMDB 且标题仍是默认占位/泛化标题时，点开收藏条目先弹引导，而不是直接进 VOD 详情

## 为什么之前「复现不了」

c12 的对照组只看了**播放页标题**（退化为 URL）+ 迷你播放器，结论写成「占位标题分支不在这条路上」。实际判定点在**收藏条目被点开**时：`favoriteTmdbRoute()` 看的是收藏条目的 `name`，而直链视频的 `name` 就是 URL，`isGenericPushTitle("http://…")` 同样返回 true。所以不是不可复现，是**入口走错了**。

判定链（与上游 `9825154b` 逐行一致，本仓 `ui/MobileRoot.kt:269-284`）：

```
tmdbConfigured && integrationEnabled && sourceMatchEnabled   → 否则 OpenVod
id 空 / 含 msearch:                                          → OpenVod
非推送源                                                      → Resolve
已保存匹配                                                    → Resolve（秒开，不打扰）
!isGenericPushTitle(name)                                    → Resolve（正常片名自动匹配）
allowMatchPrompt ? PromptPushSearch : OpenVod                （= !silentSkipEnabled && isSourceMatchPromptEnabled）
```

## 测试素材与准备

- 第二条素材 `folk_flight.mp4`（4,372,373B，与 `push_test.mp4` 同内容不同文件名），同为 PC `http.server 18081` 提供，`adb reverse tcp:18081` 已通。
  - 为什么要换一条：`push_test.mp4` 那条收藏在 c13 里已经被匹配成「寻龙记」并写回标题/封面，`hasSavedMatch != null` 会直接走 `Resolve` 秒开，验不到 Prompt 分支。
- 收藏条目**按内容识别**（同 URL 不同名视为同一条），所以换文件名 = 换来一条干净的新条目。

## 用例 A：推送时不填名称 → 从收藏点开

1. 首页动作行第 3 个图标（推送，`x≈667,y≈325`）→「播放视频」。
2. 链接填 `http://127.0.0.1:18081/folk_flight.mp4`，**名称框留空**（占位文案即「自定义名称（可选，默认推送播放）」）。
3. 点「播放」→ 播放页标题栏 `http://127.0.0.1:18081/folk_flight.mp4 · folk_f…`，详情卡大标题为完整 URL，标签「推送」，线路 `Direct`，选集 `folk_flight.mp4`，进度 `00:07/00:52` 音画正常，封面为占位图（未刮削）。
4. 点爱心（`x≈1010,y≈750`）→ 变实心粉，收藏成功。
5. 返回首页 → 动作行「收藏」图标（`x≈832,y≈325`）→「我的收藏 · 2 部影片 · 来自 1 个站源」。
6. **点第一张海报（新条目，`x≈540,y≈600`）**。

结果（符合预期）：

- 底部弹出引导层：「**关联 TMDB 影视信息**」/「推送视频尚未关联 TMDB，可手动搜索绑定，或直接进入播放」/ 左「▶ 直接播放」· 右「🔍 搜索 TMDB」。
- 文案与按钮都是 `pushManualPrompt=true` 变体（普通匹配失败是「未找到匹配 / 跳过 / 手动搜索」），证明走的是 `PromptPushSearch` 分支而不是自动匹配后失败。

## 用例 B：点「搜索 TMDB」

- 进入「搜索 TMDB」面板：搜索框**为空**，占位「输入影视名称搜索…」，下方「输入片名并点击搜索开始匹配」，**没有**用 URL 当关键词自动搜。
- 对应 `TmdbSheets.kt:132` 的 `if (pushManualPrompt || isGenericPushTitle(title)) "" else title.trim()`，与上游同源。

## 用例 C：点「直接播放」

- 直接进入该推送条目的 VOD 详情/播放页：标题仍是 URL、标签「推送」、线路 `Direct`、选集 `folk_flight.mp4`、进度 `00:04/00:52` 继续播放，未触发 TMDB 关联。
- 对应 `onSkip` → `openVodDetail(item)`（上游注释即「跳过：直接进 VOD 详情页」）。

## 顺带确认

- 历史条目的「继续观看/迷你播放器」捷径**不弹**：`HistoryItem.inlineResumeRoute()` 里推送源且无已保存匹配直接 `return null`（本仓 `MobileRoot.kt:302-309`，与上游 328 起一致）——只有主动点开收藏条目才会引导。
- 开关兜底都在且默认开：`TmdbStore.isSourceMatchEnabled` / `isSourceMatchPromptEnabled` 默认 `true`，`silentSkipEnabled` 置真时整条 Prompt 退化为 `OpenVod`。

## 复现步骤（照抄）

```
# PC 侧
python -m http.server 18081 --directory H:\tmp-acc\media
adb reverse tcp:18081 tcp:18081
adb reverse tcp:18080 tcp:18080      # TMDB 已配置时可省
# 设备侧（1080×1920）
首页 → 推送(667,325) → 链接填 http://127.0.0.1:18081/folk_flight.mp4 → 名称留空 → 播放(822,1289)
→ 爱心(1010,750) → 返回 → 收藏(832,325) → 点第一张海报(540,600)
# 预期：底部「关联 TMDB 影视信息」；「直接播放」在 (290,1775)、「搜索 TMDB」在 (760,1775)
```

坐标坑（R20 再犯一次）：先按视觉比例估 `y≈2350` 点按钮，全是空点——截图是 1080×1920，实际按钮带在 `y≈1700–1850`。**先 screencap 再点，坐标从图里量（可用 System.Drawing 找主色 bbox），不要凭比例估。**

## 截图索引（`C:\Users\Administrator\AppData\Local\Temp\`）

- `r3` 推送弹窗空态（占位文案可见）/ `r4` 名称留空只填链接
- `r5` 播放页标题=URL（旧条目已匹配，未弹）
- `r8` 新条目 `folk_flight.mp4` 播放页 + 空心爱心 / `r9` 点后变实心
- `r10` 我的收藏 2 部影片（新条目无封面）
- `r11` **「关联 TMDB 影视信息」引导层（本条核心证据）**
- `r14` 搜索面板空关键词 / `r16` 返回引导层 / `r17` 直接播放进入详情

## 结论

`PromptPushSearch` 在官方 1.0.51 上**可复现且行为与上游一致**：仅对「推送源 + 无已保存匹配 + 泛化标题」的收藏条目生效，引导层文案/按钮为推送专用变体，「搜索 TMDB」不拿占位标题当关键词，「直接播放」直接进详情；历史捷径与自动路径均被 `allowMatchPrompt=false` / `inlineResumeRoute` 挡开。口径按上游保留（三把开关可关），1.0.51 的这条 pending 可以结案。

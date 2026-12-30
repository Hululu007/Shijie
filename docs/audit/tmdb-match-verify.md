# TMDB 匹配链路真机验证记录

- 日期：2026-12-30 19:23–19:40
- 版本：官方 Release v1.0.51（`Shijie_Mobile_1.0.51-universal.apk`，17279168B）+ 官方 ui 1.0.51 / zhuiju 1.0.29 / nodeprojects 1.0.28
- 设备：OPPO R11 / arm64-v8a / 1080×1920 竖屏
- 目的：补上 acceptance-1.0.51 里一直挂着「待配置 TMDB」的那条——B14 的收藏「匹配 TMDB」链路（改名 / 封面回写）真机复验

## 前置：通路与凭据

1. **凭据**：用户提供的 TMDB API Read Access Token（`eyJ...`，只存在设备 `Hawk2.xml` 与本次临时验证，**不入仓库、不写进任何文档**）。填法：设置 → 搜索 `tmdb` →「TMDB 配置」→ Access Token。
2. **API 代理**：设备直连 `api.themoviedb.org` 超时（`curl (28)`），故填 `http://127.0.0.1:18080`——`TmdbApi.apiUrl` 会把它补成 `<值>/3`，不是 HTTP 代理而是基址改写。
3. **通路**：PC 起 `H:\tmp-acc\tmdb_fwd.py`（18080 → `https://api.themoviedb.org`，经 FlClash `http://127.0.0.1:7890` 出网）+ `adb reverse tcp:18080 tcp:18080`。
4. **图片**：`image.tmdb.org` 设备本就可达，图片代理留空即用官方地址，海报/剧照正常显示。
5. 保存后 Toast「配置已保存」。

PC 侧同参数自测：`GET http://127.0.0.1:18080/3/search/movie?query=Sintel&language=zh-CN`（Bearer token）→ `200`，`total_results=1`，首条 `寻龙记 / 45745 / 2010-09-30`——与设备上看到的结果一致，说明转发器与凭据都没问题。

## 用例 A：自定义名称的收藏（非泛化标题）

1. 首页动作行推送图标 → 链接 `http://127.0.0.1:18081/push_test.mp4`、名称 `Sintel` → 播放 → 点爱心收藏。
2. 收藏 → 管理 → 全选 →「匹配 TMDB」（该药丸出现即说明 `isConfigured = true`）→ 搜索框已带 `Sintel` → 结果「寻龙记 电影 2010 ★7.3」→ 点结果进 TMDB 详情页。
3. 返回收藏：**封面换成 TMDB 海报，标题仍是我自己起的 `Sintel`**。

符合 B14 的 `PushTitlePolicy`：自定义标题不被 TMDB 标题覆盖，只回写封面与元数据。

## 用例 B：泛化标题的收藏（占位/URL 标题）

1. 同一条推送、**名称留空** → 标题退化为 URL（`http://127.0.0.1:18081/push_test.mp4`）→ 收藏。
2. 收藏 → 管理 → 全选 →「修改 TMDB 匹配」→ 搜索框为空（泛化标题不当关键词，符合预期）→ 手输 `Sintel` → 搜 → 点「寻龙记」→ 进 TMDB 详情页（2010-09-30 / 动画·奇幻 / 14 min / ★7.3 / 中文简介 / 剧照）。
3. 返回收藏：**标题被回写成「寻龙记」，封面换成 TMDB 海报**。

这就是 `mergeFavoriteTmdbMetadata` / `isGenericPushTitle` 的泛化标题分支，与 `androidTest/.../FavoritePushIntegrationTest.syncFavoriteFromTmdbMatchBackfillsGenericPushAndUpdatesOnRematch` 的断言一致，但这次是真机。

## 转发器命中记录（设备流量确实走代理）

`H:\tmp-acc\tmdb_fwd.err` 里这一段就是本轮的请求序列，全部 `200`：

```
"GET /3/search/multi?language=zh-CN&query=Sintel&page=1" 200
"GET /3/movie/45745/images" 200
"GET /3/movie/45745/credits?language=zh-CN" 200
"GET /3/movie/45745?language=zh-CN" 200
"GET /3/movie/45745/external_ids?language=zh-CN" 200
"GET /3/movie/45745/recommendations?language=zh-CN&page=1" 200
"GET /3/movie/45745/keywords?language=zh-CN" 200
"GET /3/movie/45745/similar?language=zh-CN&page=1" 200
```

同一文件更早一批是**自动刮削**在跑：`/3/search/tv?language=zh-CN&query=凡人修仙传：风起天南` / `她的引力` / `闪闪的儿科医生` / `胜意韶华` … 均 `200`，只有 `明星大侦探`（无季号）返回过一次 `502`（上游偶发，重试那条带季号的 `明星大侦探 第三季` 是 `200`）。即「自动刮削」这条也在真机上跑通了。

## 附带发现（值得记的行为）

- **收藏条目按内容识别**：同一推送 URL、不同名称，视为同一条目。第一轮收藏过 `Sintel`，第二轮用 URL 再推、点爱心时是**取消收藏**（收藏页随即变空），再点一次才重新加入。做同类验证时别被这个「空收藏」骗过去。
- 管理模式下单选 dock 的「匹配 TMDB」药丸位置随设备宽度不同，本轮竖屏实测在 `y≈1633`，与 1.0.51 验收单 notes 里那条「先 screencap 再点」的纪律一致。

## 结论

- 「匹配 TMDB」入口、TMDB 搜索、详情拉取、封面回写、泛化标题回写四个环节在官方 1.0.51 上**端到端可用**。
- 到此 1.0.51 的 pending 里「待配置 TMDB」那条可以结案；剩下仍开着的只有「推送占位标题 → 先弹手动搜索」的产品口径（需用户表态）与既定不跟项。

## 复现步骤（下次照抄）

```
# PC
python H:\tmp-acc\tmdb_fwd.py
adb reverse tcp:18080 tcp:18080
python -m http.server 18081 --directory H:\tmp-acc\media   # 推送测试视频
adb reverse tcp:18081 tcp:18081
# 设备
设置 → 搜索 tmdb → TMDB 配置 → Access Token=<token>、API 代理=http://127.0.0.1:18080 → 保存
首页推送图标 → 链接 http://127.0.0.1:18081/push_test.mp4（可填自定义名）→ 播放 → 爱心
收藏 → 管理 → 全选 → 匹配 TMDB → 搜索 → 点结果 → 返回看标题与封面
# 取证
type H:\tmp-acc\tmdb_fwd.err   （看 /3/... 的 200 序列）
```

## 证据（本机截图，未入库）

`t11`/`t12`=TMDB 配置页与凭据区 → `t16`=「配置已保存」→ `u9`=管理 dock 出现「匹配 TMDB」→ `u11`=搜索结果「寻龙记 2010 ★7.3」→ `u12`=TMDB 详情页（剧照 + 中文简介）→ `u13`=用例 A 结果（自定义名 `Sintel` 保留、封面已换成海报）→ `v4`=「修改 TMDB 匹配」空搜索框 → `v5`=搜索结果 → `v7`=用例 B 结果（标题回写成「寻龙记」、封面海报）。

均在 `C:\Users\Administrator\AppData\Local\Temp\` 下。

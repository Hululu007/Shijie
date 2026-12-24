## 改了什么

<!-- 一句话说明这个 PR 解决的问题；关联 issue 请写 Closes #xx -->

## 影响的组件与版本

| 组件 | 是否改动 | 版本处理 |
| --- | --- | --- |
| 本体（APK） | 是 / 否 | 升到 / 保持不变 |
| 界面插件 ui | 是 / 否 | 升到 / 保持不变 |
| 其他插件 / 扩展 | 列出改动的 id | 各自升到 |

## 自检（提交前跑一遍）

- [ ] `.\gradlew.bat :app-mobile:testIndependentPluginBoundary --offline`
- [ ] `python3 tools/ci/test-plugin-inputs.py && python3 tools/ci/test-plugin-reuse.py`
- [ ] `python3 tools/ci/test-release-metadata.py`
- [ ] 改到插件接口/资源 ID 时，已读 `tools/plugin-api/维护说明.txt` 并确认 `hostApi` / `extensionApi` 该不该升
- [ ] 新增插件时：目录、入口类、`plugin.properties` 命名符合 `CONTRIBUTING.md`，且没有反向引用扩展
- [ ] 包里没有带进密钥、明文载荷或本机绝对路径

## 验证方式

<!-- 真机型号 + 步骤；界面改动请附截图，播放相关请说明片源 -->

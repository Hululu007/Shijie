package com.github.tvbox.osc.mobile.ui.settings

// git 提交记录，由 syncChangelog 任务生成，作为更新日志数据
object ChangelogData {
    data class Entry(val hash: String, val date: String, val message: String)

    val entries: List<Entry> = listOf(
        Entry("f2af518", "2026-12-24", "chore(changelog): 生成更新日志时收敛第三方来源措辞"),
        Entry("b4fee1c", "2026-12-24", "fix(brand): 市场安装弹窗与更新提示显示「视界 本体」，Trakt 注释去掉第三方品牌"),
        Entry("91078a7", "2026-12-24", "docs(readme): Trakt 表里改为通用部署流程，去掉已删除的同步脚本引用"),
        Entry("c0f2646", "2026-12-24", "feat(brand): 应用名改为「视界」；重写 README、剔除第三方站点与相关 CI"),
        Entry("46bbbf5", "2026-12-23", "revert(mobile): 短剧侧栏恢复源驱动，无合格短剧站源时不占位；ui 插件升 1.0.5"),
        Entry("00a2ab6", "2026-12-23", "fix(mobile): 站源聚合写失败不再崩进程、侧栏短剧固定占位；修弹幕时钟缓冲后长时间不同步；升 1.0.5（ui 1.0.4）"),
        Entry("9f7bf8d", "2026-12-23", "feat(signing): 重签发行证书，清除证书主体里的第三方痕迹；升 1.0.4，全量插件随新密钥重封"),
        Entry("4926a78", "2026-12-23", "chore(release): 固化市场发版流程（钉标签地址 + publish-market 脚本 + 文档）"),
        Entry("a47b6cb", "2026-12-23", "feat(market): 市场目录请求附带 t= 时间戳，绕过 CDN 缓存即时拿到新版本；升 1.0.3"),
        Entry("c5e856a", "2026-12-23", "fix(security): 局域网遥控默认绑 127.0.0.1 + 6 位配对码鉴权；ui 插件版本升至 1.0.1"),
        Entry("53b66d9", "2026-12-23", "fix(upstream): 合入外部开源项目 4 处修复并升 1.0.1"),
        Entry("d5cc2cd", "2026-12-23", "test(market): 钉死 ABI 匹配规则，防止 32 位再次拿不到本体"),
        Entry("4a01874", "2026-12-23", "feat(tools): 新增图标生成脚本，市场目录写入 icon"),
        Entry("3eb81a7", "2026-12-23", "feat(market): 目录内置 mirrors、本体标 universal"),
        Entry("b4072e3", "2026-12-23", "docs(readme): 补国内加速目录地址 catalog-cn.json"),
        Entry("f673bcc", "2026-12-23", "fix(market): 输出目录提前创建并新增 -CatalogOnly"),
        Entry("b53b851", "2026-12-23", "docs(readme): 安装与市场链接改指自有仓库与 Koreplay-market"),
        Entry("b411df8", "2026-12-23", "feat(market): 支持 -FlatUrls 平铺布局，便于托管到 Release 资产或静态站"),
        Entry("cb5a200", "2026-12-23", "feat(settings): 更新日志收窄到自有版本线"),
        Entry("ecbdaa7", "2026-12-23", "feat(plugin): 并入 webpages 扩展，清除第三方品牌残留，落地自建插件市场"),
        Entry("1fcc37d", "2026-12-23", "fix(guard): 守卫包名改由 applicationId 注入 + RSA 缓冲扩容至 4096 位"),
        Entry("7a1e7f3", "2026-12-23", "merge: P1 品牌重制 Free / 本机服务加固 / 构建修复 并入主线"),
        Entry("539df94", "2026-12-23", "build: 正式版本号回归纯数字 1.0.0"),
        Entry("e60ae7e", "2026-12-23", "fix(build): 打通 Python 依赖安装（jsonpath wheel）并改用自有版本线 1.0.0"),
        Entry("d67ae5e", "2026-12-23", "feat(rebrand): 品牌改为 Free，包名 com.freeplay.mobile，全套新启动图标"),
        Entry("17a90db", "2026-12-23", "fix(security): 加固本机 9978 服务的来源校验与文件路径边界 (H-1/H-3)"),
        Entry("97c7999", "2026-12-23", "docs: 标注AGPL-3.0 归属与 Git LFS 说明"),
    )
}

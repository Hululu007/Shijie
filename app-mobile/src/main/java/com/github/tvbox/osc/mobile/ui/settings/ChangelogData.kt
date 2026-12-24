package com.github.tvbox.osc.mobile.ui.settings

// git 提交记录，由 syncChangelog 任务生成，作为更新日志数据
object ChangelogData {
    data class Entry(val hash: String, val date: String, val message: String)

    val entries: List<Entry> = listOf(
        Entry("6b9d042", "2026-12-24", "docs: 允许提交 CONTRIBUTING.md（解除 *.md 忽略）"),
        Entry("ccc25a2", "2026-12-24", "docs: 新增 CONTRIBUTING，收敛新插件接入流程与提交前检查"),
        Entry("005d0ef", "2026-12-24", "Trakt 改用已核准 Production 应用的 Client ID；版本 1.0.8"),
        Entry("356f605", "2026-12-24", "feat(trakt): 接入自有 Trakt 应用 Client ID；升 1.0.7；更新日志基线随历史重写同步并加健壮性判断"),
        Entry("18e4211", "2026-12-24", "feat(trakt): 接入自有 Trakt 应用（视界），回调走 Shijie-site"),
        Entry("388bc77", "2026-12-24", "chore(release): 新增签名轮换与 assetlinks 同步脚本，补迁移说明"),
        Entry("f04bba7", "2026-12-24", "feat(trakt): 回调域名迁到自有站点 Shijie-site（client id 待注册后补）"),
        Entry("387baab", "2026-12-24", "docs: 文档与 README 中的品牌名统一为「视界」，调试包名与主题目录按新值更新"),
        Entry("d409cf8", "2026-12-24", "chore(release): 1.0.6——仓库更名为 Shijie/Shijie-market、APK 产物名与外部目录改视界、WebDAV 备份名迁移"),
        Entry("985cef8", "2026-12-24", "chore(changelog): 生成更新日志时收敛第三方来源措辞"),
        Entry("28d1a44", "2026-12-24", "fix(brand): 市场安装弹窗与更新提示显示「视界 本体」，Trakt 注释去掉第三方品牌"),
        Entry("e1d9fa4", "2026-12-24", "docs(readme): Trakt 表里改为通用部署流程，去掉已删除的同步脚本引用"),
        Entry("a6e12e5", "2026-12-24", "feat(brand): 应用名改为「视界」；重写 README、剔除第三方站点与相关 CI"),
        Entry("6078b03", "2026-12-23", "revert(mobile): 短剧侧栏恢复源驱动，无合格短剧站源时不占位；ui 插件升 1.0.5"),
        Entry("a0f4981", "2026-12-23", "fix(mobile): 站源聚合写失败不再崩进程、侧栏短剧固定占位；修弹幕时钟缓冲后长时间不同步；升 1.0.5（ui 1.0.4）"),
        Entry("d558be6", "2026-12-23", "feat(signing): 重签发行证书，清除证书主体里的第三方痕迹；升 1.0.4，全量插件随新密钥重封"),
        Entry("d8ec4be", "2026-12-23", "chore(release): 固化市场发版流程（钉标签地址 + publish-market 脚本 + 文档）"),
        Entry("1919af2", "2026-12-23", "feat(market): 市场目录请求附带 t= 时间戳，绕过 CDN 缓存即时拿到新版本；升 1.0.3"),
        Entry("e62c517", "2026-12-23", "fix(security): 局域网遥控默认绑 127.0.0.1 + 6 位配对码鉴权；ui 插件版本升至 1.0.1"),
        Entry("04e0431", "2026-12-23", "fix(upstream): 合入外部开源项目 4 处修复并升 1.0.1"),
        Entry("815922d", "2026-12-23", "test(market): 钉死 ABI 匹配规则，防止 32 位再次拿不到本体"),
        Entry("1826b21", "2026-12-23", "feat(tools): 新增图标生成脚本，市场目录写入 icon"),
        Entry("bc42761", "2026-12-23", "feat(market): 目录内置 mirrors、本体标 universal"),
        Entry("3dc16f9", "2026-12-23", "docs(readme): 补国内加速目录地址 catalog-cn.json"),
        Entry("616f084", "2026-12-23", "fix(market): 输出目录提前创建并新增 -CatalogOnly"),
        Entry("63a944a", "2026-12-23", "docs(readme): 安装与市场链接改指自有仓库与 Koreplay-market"),
        Entry("4cccadc", "2026-12-23", "feat(market): 支持 -FlatUrls 平铺布局，便于托管到 Release 资产或静态站"),
        Entry("0c323ca", "2026-12-23", "feat(settings): 更新日志收窄到自有版本线"),
        Entry("b2f9ab6", "2026-12-23", "feat(plugin): 并入 webpages 扩展，清除第三方品牌残留，落地自建插件市场"),
        Entry("e3c714f", "2026-12-23", "fix(guard): 守卫包名改由 applicationId 注入 + RSA 缓冲扩容至 4096 位"),
        Entry("974464f", "2026-12-23", "merge: P1 品牌重制 Free / 本机服务加固 / 构建修复 并入主线"),
        Entry("32bbd04", "2026-12-23", "build: 正式版本号回归纯数字 1.0.0"),
        Entry("1f70d02", "2026-12-23", "fix(build): 打通 Python 依赖安装（jsonpath wheel）并改用自有版本线 1.0.0"),
        Entry("6f5ae1d", "2026-12-23", "feat(rebrand): 品牌改为 Free，包名 com.freeplay.mobile，全套新启动图标"),
        Entry("d910dca", "2026-12-23", "fix(security): 加固本机 9978 服务的来源校验与文件路径边界 (H-1/H-3)"),
        Entry("0819a3a", "2026-12-23", "docs: 标注AGPL-3.0 归属与 Git LFS 说明"),
    )
}

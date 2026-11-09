# Node.js 项目管理器独立开发工程

本目录是宿主导出的独立工程：只包含项目管理器自身源码、公开 API 的 JVM 二进制和编译依赖，不需要完整 Koreplay 源码。宿主 API 与 Node.js 运行时仍由安装在手机上的本体和运行时插件提供。

## 交付给插件开发者

发行方在宿主工程完成正式版构建后执行：

```powershell
./gradlew.bat :app-mobile:assembleUniversalRelease :app-mobile:exportNodeProjectsSdk
```

可通过 `-PnodeProjectsSdkOutput=<输出目录>` 改变导出位置。默认导出到 `dist/nodeprojects-sdk/`。把这个目录交给开发者即可；其中不含发行私钥、密码或主应用源码。重新导出会更新生成文件，请把开发者自己的修改保存在另一份独立目录中。

导出工程的结构：

```text
src/main/kotlin/    # 仅项目管理器插件源码
sdk/libs/          # 公开宿主 API 与 compileOnly 库
sdk/contracts.json # 正式宿主及运行时导出的二进制接口
sdk/libraries.json # 导出库来源与 SHA-256
sdk/tools/         # 与宿主 Kotlin 版本匹配的 R8/D8 编译器及校验值
plugin.json        # 本插件版本、依赖、能力、ABI
build.gradle       # 独立 Kotlin/Compose 编译、R8 裁剪与 DEX 转换
plugin-rules.pro   # 保留插件入口与稳定二进制名称的规则
seal-plugin.gradle # 待签发打包及发行方签发
gradlew.bat / gradlew / gradle/wrapper/
```

## 独立编译和打包

安装 JDK 21 和 Android SDK 平台 37。设置 `JAVA_HOME`、`ANDROID_HOME`，或在本目录 `local.properties` 中填写 `sdk.dir`。首次构建需下载 Gradle 与 Kotlin/Compose 编译插件；DEX 编译器随 SDK 提供。

```powershell
./gradlew.bat preparePlugin
```

有正式版 SDK 契约时，还可执行 `./gradlew.bat validatePluginContracts`，不需要签发凭据即可检查真实 DEX 调用的接口是否由宿主提供。

输出 `build/distribution/nodeprojects-<版本>.unsigned.zip`。它包含编译后的 DEX、插件声明和 SDK 契约，供发行方审核签发；它不是可安装包。开发者不需要发行凭据即可完成编写、编译和待签发打包。

所有 SDK 库都是 `compileOnly`，不会被打进扩展。对宿主的调用必须来自公开的 `com.github.tvbox.osc.mobile.extension`、`com.github.tvbox.osc.mobile.node.projects.api`。界面使用代码构建，当前模板不支持新增 Android XML 资源或原生库。新增第三方运行库需要由发行方扩展 SDK/打包契约，不能把不存在于宿主中的库误当作已安装。

独立工程按宿主规则保留二进制名称并裁剪插件入口无法到达的代码。正式版契约存在时，打包器还会将 Kotlin 门面类继承的静态调用解析到宿主实际导出的公开声明；不会改写普通类型引用，也不会放行宿主缺失或不可访问的成员。缺少正式契约时仍可生成待签发包，签发方会在检查前完成同样的解析。

## 官方独立签发

当前宿主只信任正式发行证书。发行方使用原有私有 `keystore.properties` 文件，在独立工程中执行：

```powershell
./gradlew.bat sealPlugin -PsigningProperties=C:/private/keystore.properties
```

发行方也可使用自己的 SDK 签发开发者提交的待签发包，不需要重新编译：

```powershell
./gradlew.bat sealPlugin -PunsignedBundle=C:/review/nodeprojects-1.0.0.unsigned.zip -PsigningProperties=C:/private/keystore.properties
```

此模式使用发行方本地 SDK 契约检查提交 DEX，不采用待签发包中附带的接口声明作为信任依据。

私有属性格式与宿主工程一致：`storeFile`、`storePassword`、`keyAlias`、`keyPassword`。相对的 `storeFile` 路径相对于属性文件所在目录。不要把此文件或密钥放进 SDK。

签发器读取真实 DEX 引用，核对 SDK 导出接口，使用原发行证书和密钥派生算法，生成两个可安装文件：

```text
build/distribution/nodeprojects-arm64-v8a.koreplugin
build/distribution/nodeprojects-armeabi-v7a.koreplugin
```

安装者只需要匹配版本的主应用、界面插件和 Node.js 运行时插件，以及这个 `.koreplugin` 文件。安装不要求源码、JDK、Gradle 或电脑。

## 版本与兼容性

每次修改扩展时更新 `plugin.json` 的 `pluginVersion`。签发使用 SDK 所绑定的宿主 API、扩展 API 和发行证书；符号校验失败时应升级 SDK 或调整调用，不应关闭校验。新增宿主或运行时能力时，先发布提供该能力的组件，之后扩展可独立升级。

`preparePlugin` 不要求本机有发行证书。`sealPlugin` 必须使用从正式版导出的 `sdk/contracts.json`，调试版的编译结果本身不能替代正式版二进制契约。推荐在另一目录或构建机中运行本独立工程，验证不再依赖宿主工作区。

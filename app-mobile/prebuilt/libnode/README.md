# prebuilt/libnode

这里放备用 libnode，**不在** `src/main/jniLibs` 下，不会被 AGP 打进 APK。

| 文件 | 来源 | 体积 |
| --- | --- | --- |
| `arm64-v8a/libnode.so` | 原版预编译 Node v24.22.1（完整 ICU，含 Intl） | 90.4 MB |

本地和 CI 均使用 `app-mobile/src/main/jniLibs/arm64-v8a/libnode.so`。Gradle 的 `verifyArm64Node` 在构建前逐字节核对该文件与本目录的完整 ICU 版本。
`armeabi-v7a` 仍是原版，没替换。

## x86_64 已移出仓库（省 92.5 MB）

`app-mobile/src/main/jniLibs/x86_64/libnode.so` 只在 x86_64 模拟器上跑 Node 时才需要，`app-mobile/build.gradle` 的 `abiFilters` 只有 `armeabi-v7a` / `arm64-v8a`，正式包和 CI 都不用它，所以已从仓库删除（这个文件进的是 Git LFS，留着会让每次全新 clone 多拉 92.5 MB）。x86_64 模拟器上 Node 相关能力会不可用，其余功能不受影响。

需要时按标签取回（`git checkout <标签> -- 路径` 会走 LFS smudge，拿到的是真实二进制）：

```
git checkout v1.0.8 -- app-mobile/src/main/jniLibs/x86_64/libnode.so
```

用完记得 `git rm --cached` 掉再提交，别把它推回去。

## 换回原版

```
cp app-mobile/prebuilt/libnode/arm64-v8a/libnode.so app-mobile/src/main/jniLibs/arm64-v8a/libnode.so
```

升级运行库时，请先在 ARM64 上验证 Intl 和 Unicode 属性正则，再同步更新两份文件。普通打包无需运行 `tools/build-libnode.sh`。

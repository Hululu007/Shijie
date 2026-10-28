# prebuilt/libnode

这里放备用 libnode，**不在** `src/main/jniLibs` 下，不会被 AGP 打进 APK。

| 文件 | 来源 | 体积 |
| --- | --- | --- |
| `arm64-v8a/libnode.so` | 原版预编译 Node v24.22.1（完整 ICU，含 Intl） | 90.4 MB |

当前打包用的是 `app-mobile/src/main/jniLibs/arm64-v8a/libnode.so`：同版本自建，去掉 ICU，67.0 MB。
`armeabi-v7a` / `x86_64` 仍是原版，没替换。

## 换回原版

```
cp app-mobile/prebuilt/libnode/arm64-v8a/libnode.so app-mobile/src/main/jniLibs/arm64-v8a/libnode.so
```

重新打包即可。原版带完整 Intl，APK 会比现在大 20 MB 左右（仍走压缩）。

## 换回自建版

```
tools/build-libnode.sh arm64 app-mobile/src/main/jniLibs
```

或者直接取回仓库里的版本：

```
git checkout -- app-mobile/src/main/jniLibs/arm64-v8a/libnode.so
```

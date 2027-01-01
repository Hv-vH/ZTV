# 安装、升级与发布

当前开发版本为 **Velune 1.0.0 Beta 1**，`versionCode = 9`。0.4.1 的发布包为 `versionCode = 8`。Beta 标识适用于两个交付包。升级版与独立预览版使用同一份播放逻辑和发布证书。

## 先选对包

| 现有安装 | 推荐文件 | 结果 |
| --- | --- | --- |
| 旧调试版、来源不明确或希望保留旧版 | `Velune-1.0.0-beta.1-preview.apk` | 安装「Velune 预览版」，与旧版共存 |
| 同证书的 0.4.1 正式版 | `Velune-1.0.0-beta.1.apk` | 沿用原包名更新，桌面名称变为 Velune |
| 已装独立预览版 | 带 `-preview.apk` 后缀的新包 | 只更新预览版 |
| 从源码参与开发 | `app-debug.apk` | 安装「Velune Dev」，与两个交付包分离 |

0.4.0 及更早的调试包与 0.4.1 的发布证书不同。Android 会拒绝不同签名的同包名更新。若提示签名冲突，先保留旧版并使用独立预览包。卸载任何版本都会清除它的本地数据。独立预览版与升级版不共享最后观看频道或站点存储。

下载或复制安装文件后，先在同目录核对校验值。macOS 使用 `shasum -a 256 -c SHA256SUMS`，Linux 可用 `sha256sum -c SHA256SUMS`。清单同时包含两个文件。只取一个文件时，单独计算 SHA‑256 与清单中的同名条目比较。

```sh
# 只选适用的一种安装方式，TV_SERIAL 设为已授权的目标设备
adb -s "$TV_SERIAL" install -r Velune-1.0.0-beta.1-preview.apk

# 已使用同一发布证书时才选择覆盖升级
adb -s "$TV_SERIAL" install -r Velune-1.0.0-beta.1.apk
```

## 维护者构建

| Gradle 变体 | 应用 ID | 签名策略 |
| --- | --- | --- |
| debug | `com.example.cztvtv.dev` | 本机调试签名 |
| preview | `com.example.cztvtv.preview` | 本机发布签名，缺少密钥时输出 unsigned |
| release | `com.example.cztvtv` | 继承 0.4.1 的发布签名，缺少密钥时输出 unsigned |

标准构建环境见[开发指南](DEVELOPMENT.md)。未配置签名时可以构建全部变体，只有 Debug 能直接安装。维护者从自己的安全备份恢复密钥和根目录的 `keystore.properties`。配置文件包含 `storeFile`、`keyAlias`、`storePassword` 与 `keyPassword` 四个字段，文件仅允许当前用户读取。密钥和密码应留在本地安全存储中。保持应用 ID、签名连续以及版本号递增，避免破坏旧用户的升级路径。

制作发布文件时从已提交的 Git 工作区重新构建。先提交应用代码和构建配置，再执行下列命令。交付工具会检查源码状态，并将两个 APK 中的 Git 版本与当前 HEAD 对照。若刚切换过大版本，建议另建干净工作区，避免历史编译缓存干扰。

```sh
./gradlew --rerun-tasks :core:test :app:lintDebug :app:lintPreview :app:lintRelease \
  :app:assembleDebug :app:assemblePreview :app:assembleRelease
node --test tools/*.test.mjs
python3 -m unittest discover -s tools -p 'test_*.py'
python3 tools/release.py
```

[交付工具](../tools/release.py) 从 Gradle 输出元数据读取版本，复制两个包到临时目录，核对签名、应用 ID、版本号、桌面入口、调试标志、权限、播放器脚本、字体资源与授权文本。任一包不通过检查时，先前的交付副本保持不变。通过后在 `build/releases/1.0.0-beta.1/` 生成两个 APK 和 `SHA256SUMS`。校验工具不会联网，也不读取密钥或签名密码。

[Android APK 签名验证](https://developer.android.com/tools/apksigner)须同时通过 v1、v2，且与 0.4.1 的证书 SHA‑256 一致。下面是公开证书指纹。

```text
F4:EE:15:AF:05:36:25:64:26:5C:6A:1A:A0:F7:4B:9F:17:ED:F1:E9:6F:3D:42:8F:82:B8:35:00:12:E7:4A:16
```

```sh
"$ANDROID_HOME/build-tools/35.0.0/apksigner" verify --verbose --print-certs \
  build/releases/1.0.0-beta.1/Velune-1.0.0-beta.1.apk
```

## 发布检查表

- [ ] 更新 `versionCode` 与 `versionName`，同步[版本记录](../CHANGELOG.md)、安装示例和[本次说明](releases/v1.0.0-beta.1.md)。
- [ ] 从干净的源码副本运行所有测试、三种构建和 Lint，确认未配置发布密钥时只产出未签名的 Preview 和 Release。
- [ ] 在维护者本机完成签名、证书与文件核验。核对权限仍然只有网络。
- [ ] 在可用的电视上验证预览包的桌面入口、直播、回看与返回、画质、遥控器、后台音频，以及官网限制和错误状态。升级测试只使用可安全更新的同证书安装。
- [ ] 检查发布说明、目标提交、版本标签和交付文件散列。Beta 使用预发布标记，公开前再次检查草稿。发布工作不由 CI 自动执行。

[返回首页](../README.md) · [性能与复现](PERFORMANCE.md)

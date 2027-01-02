# 安装、升级与发布

**Velune 1.1.0** · `versionCode = 12` · `com.example.cztvtv` · Android TV / Google TV API 23 及以上

[下载正式版 APK](https://github.com/Hv-vH/ZTV/releases/download/v1.1.0/Velune-1.1.0.apk) · [SHA256SUMS](https://github.com/Hv-vH/ZTV/releases/download/v1.1.0/SHA256SUMS) · [发行说明](releases/v1.1.0.md)

## 安装前

本次公开发布提供一个正式版 APK 和对应的校验文件。正式版沿用 0.4.1 发布签名。

| 电视上已有的版本 | 安装方式 |
| --- | --- |
| 首次安装 | 安装 `Velune-1.1.0.apk`，在桌面打开 Velune |
| 1.0.0、0.4.1 正式版或其他同证书、同包名的旧版本 | 直接覆盖安装，保留应用数据和上次观看的频道 |
| 早期同包名调试版，例如 0.1.1 | 签名冲突时需先卸载旧版，确认接受清除该版本本地数据后再操作 |
| Velune 预览版或 Velune Dev | 可独立安装正式版。确认能播放后，可单独移除预览版和开发版 |

独立变体不共享上次观看的频道或站点存储。卸载任何版本都会清除对应的应用数据。请勿关闭系统的签名验证。

## 核对文件与安装

将 APK 和校验文件放在同一目录。macOS 使用 `shasum -a 256 -c SHA256SUMS`，Linux 使用 `sha256sum -c SHA256SUMS`。核验通过后可从电视上的文件管理器安装，或对已授权的设备运行以下命令。

```sh
adb -s "$TV_SERIAL" install -r Velune-1.1.0.apk
```

## 维护者构建

| Gradle 变体 | 应用 ID | 签名策略 |
| --- | --- | --- |
| debug | `com.example.cztvtv.dev` | 本机调试签名 |
| preview | `com.example.cztvtv.preview` | 本机发布签名，缺少密钥时输出 unsigned |
| release | `com.example.cztvtv` | 继承 0.4.1 的发布签名，缺少密钥时输出 unsigned |

标准构建环境见[开发指南](DEVELOPMENT.md)。未配置签名时可以构建全部变体，只有 Debug 能直接安装。维护者从自己的安全备份恢复密钥和根目录的 `keystore.properties`。配置文件包含 `storeFile`、`keyAlias`、`storePassword` 与 `keyPassword` 四个字段，文件仅允许当前用户读取。密钥和密码应留在本地安全存储中。保持应用 ID、签名连续以及版本号递增，避免破坏旧用户的升级路径。

制作发布文件时从已提交的 Git 工作区重新构建。先提交应用代码和构建配置，再执行下列命令。交付工具会检查源码状态，并将每个待交付 APK 中的 Git 版本与当前 HEAD 对照。若刚切换过大版本，建议另建干净工作区，避免历史编译缓存干扰。

```sh
./gradlew --rerun-tasks :core:test :app:lintDebug :app:lintPreview :app:lintRelease \
  :app:assembleDebug :app:assembleDebugAndroidTest :app:assemblePreview :app:assembleRelease
node --test tools/*.test.mjs
python3 -m unittest discover -s tools -p 'test_*.py'
python3 tools/release.py --release-only
```

[交付工具](../tools/release.py) 从 Gradle 输出元数据读取版本，复制候选包到临时目录，核对签名、应用 ID、版本号、桌面入口、调试标志、权限、播放器脚本、字体资源与授权文本。全部通过后才会替换交付文件。工具不联网，也不读取私钥或签名密码。

使用 `--release-only` 会在 `build/releases/1.1.0/` 只生成 `Velune-1.1.0.apk` 和 `SHA256SUMS`。需要独立预览版时，省略该选项并使用单独的输出路径，例如 `python3 tools/release.py --output build/previews`。

若校验提示 Git 版本不匹配，可用 `unzip -p app/build/outputs/apk/release/app-release.apk META-INF/version-control-info.textproto` 查看构建记录。若分支引用已被 Git 打包且记录为 `NO_VALID_GIT_FOUND`，可在独立的本地克隆里用 `git switch --detach <提交号>` 检出相同提交，再重新构建、签名并校验。

[Android APK 签名验证](https://developer.android.com/tools/apksigner)须同时通过 v1、v2，且与 0.4.1 的证书 SHA‑256 一致。下面是公开证书指纹。

```text
F4:EE:15:AF:05:36:25:64:26:5C:6A:1A:A0:F7:4B:9F:17:ED:F1:E9:6F:3D:42:8F:82:B8:35:00:12:E7:4A:16
```

```sh
"$ANDROID_HOME/build-tools/35.0.0/apksigner" verify --verbose --print-certs \
  build/releases/1.1.0/Velune-1.1.0.apk
```

## 发布检查表

- [ ] 更新 `versionCode` 与 `versionName`，同步[版本记录](../CHANGELOG.md)、安装示例和[本次说明](releases/v1.1.0.md)。
- [ ] 从干净的源码副本运行所有测试、三种构建和 Lint，确认未配置发布密钥时只产出未签名的 Preview 和 Release。
- [ ] 在维护者本机完成签名、证书与文件核验。核对权限仍然只有网络。
- [ ] 在可用的电视上验证待发布 APK 的桌面入口、首帧与音轨、回看和进度条边界、画质、退出确认、后台释放以及官网受限提示。升级测试只使用可安全更新的同证书安装。
- [ ] 确认主分支 CI 通过、版本标签指向同一提交，核对发行说明、附件和 SHA-256。发布后重新下载文件，和本地交付及实机安装的 APK 比较。CI 不持有发布签名，也不自动发布。

[返回首页](../README.md) · [性能与复现](PERFORMANCE.md)

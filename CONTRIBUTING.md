# 参与 Velune

## 报告问题

请先看[遥控器指南](docs/REMOTE.md)，再通过[播放或遥控器问题模板](.github/ISSUE_TEMPLATE/playback.yml)记录现象。写下应用版本、安装类型、系统与 WebView 版本、频道、北京时间、按键顺序和预期结果。请注明同一时段的官方网页能否播放。

日志只需保留发生问题前后的状态与耗时。请移除设备地址、序列号、账户、Cookie、授权参数、完整网页请求和个人观看记录。公开截图应避开第三方节目画面。

## 修改代码

1. 从目标分支建立小分支。涉及播放、节目数据或遥控器逻辑时，先在 [core 测试](core/src/test/java/tv/ztv/core) 或 [播放器脚本测试](tools/player-script.test.mjs) 加入可复现的例子。
2. 保持频道编号与旧签名升级兼容。平台公开页面提供的能力和限制是边界，避免加入直链、凭证、第三方节目文件、绕过播放限制的逻辑或不必要的权限。
3. 运行下面的检查。无须发布密钥、电视或真实网络节目数据即可执行单元测试。首次构建需要下载工具链和依赖。
4. 提交时写清使用者能看到的变化、验证步骤、设备范围和未覆盖场景。性能改动请附上同口径数据。实机测试应在自己能控制并允许切换应用的电视上进行。

```sh
./gradlew :core:test :app:lintDebug :app:lintPreview :app:lintRelease \
  :app:assembleDebug :app:assemblePreview :app:assembleRelease
node --test tools/*.test.mjs
python3 -m unittest discover -s tools -p 'test_*.py'
git diff --check
```

请把本机 SDK、调试日志、录屏、安装包、签名文件和密码留在 Git 之外。字体调整应保留授权与修改说明。

[开发指南](docs/DEVELOPMENT.md) · [电视界面](docs/UI_DESIGN.md) · [性能测试](docs/PERFORMANCE.md) · [发布指南](docs/RELEASE.md)
